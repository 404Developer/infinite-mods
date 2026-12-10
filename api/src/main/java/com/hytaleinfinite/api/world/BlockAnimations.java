package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationSection;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonInt64;

/**
 * Keeps players' games taking the animation speeds and angles code gives blocks through the game's
 * {@link BlockAnimationModule}.
 *
 * <p>The game counts the changes to each chunk section's block animations and sends the count
 * with each change, so players' games can drop changes that arrive late. But when the last
 * animated block in a section goes, the game drops the count with it, and the next block animated
 * there starts it again from 1. A player who saw the old count takes the new changes for late ones
 * and ignores them, so a machine rebuilt where one stood stays still for them. Call
 * {@link #afterChange} after every change: if the section's count went back, it is set past where
 * it was.
 */
public final class BlockAnimations {
    /**
     * How far past the last count seen here a section's is set: room for changes made since that
     * weren't seen here, as blocks broken.
     */
    static final long MARGIN = 1024;

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Map<World, Long2LongOpenHashMap> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private BlockAnimations() {}

    /**
     * Call on the world's thread after setting a block's animation speed or phase. Returns true if
     * its section's count had gone back and was set on: the section keeps its speeds but not the
     * phases just set, so set the block's phase again.
     */
    public static boolean afterChange(@Nonnull World world, int x, int y, int z) {
        BlockAnimationModule module = BlockAnimationModule.get();
        Ref<ChunkStore> ref = Blocks.sectionRef(world, x, y, z);
        if (module == null || ref == null) {
            return false;
        }
        Store<ChunkStore> store = world.getChunkStore().getStore();
        ComponentType<ChunkStore, BlockAnimationSection> type = module.getBlockAnimationSectionComponentType();
        BlockAnimationSection section = store.getComponent(ref, type);
        if (section == null) {
            return false;
        }
        Long2LongOpenHashMap seen = WORLDS.computeIfAbsent(world, w -> new Long2LongOpenHashMap());
        long key = BlockPos.pack(x >> ChunkUtil.BITS, y >> ChunkUtil.BITS, z >> ChunkUtil.BITS);
        long count = section.getRevision();
        boolean restarted = false;
        if (seen.containsKey(key) && count <= seen.get(key)) {
            long next = seen.get(key) + MARGIN;
            BlockAnimationSection moved = withCount(section, next);
            if (moved != null) {
                store.putComponent(ref, type, moved);
                count = next;
                restarted = true;
            }
        }
        seen.put(key, count);
        return restarted;
    }

    /** The section's animations as they are, counted from {@code count}; null if the game's format changed. */
    @Nullable
    private static BlockAnimationSection withCount(BlockAnimationSection section, long count) {
        try {
            BsonDocument document = BlockAnimationSection.CODEC.encode(section).asDocument();
            if (!document.containsKey("Revision")) {
                return null;
            }
            document.put("Revision", new BsonInt64(count));
            BlockAnimationSection moved = BlockAnimationSection.CODEC.decode(document);
            return moved != null && moved.getRevision() == count ? moved : null;
        } catch (RuntimeException e) {
            LOGGER.atWarning().withCause(e).log("Could not set a section's block animation count");
            return null;
        }
    }
}
