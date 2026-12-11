package com.hytaleinfinite.api.world;

import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.tick.WorldTicks;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;

/**
 * Holds blocks still, each at one frame of its animation, for every player who sees them. So a
 * block with more looks than it could have states can have them in one animation instead, with
 * parts of its model shown or hidden at each frame: as a cable has its signs (see
 * {@link com.hytaleinfinite.api.energy.EnergyCable}).
 *
 * <p>The game tells players' games which frame just once, and one can miss it: a game that's sent
 * the chunk later, or that's still building the block's model. So it's told again, a few times in
 * the first second and every two seconds from then on.
 *
 * <p>The block's type, or its state, needs a {@code CustomModelAnimation}, with a
 * {@code CustomModelAnimationSpeed} of 0. A block has to be held again when its state changes, or
 * when its chunk is loaded again; and let go when it's gone. Call on the world's thread.
 */
public final class BlockFrames {
    /** How long after a block is held it's told again, in ticks; and how often from then on. */
    private static final int SOON = 3;
    private static final int LATER = 8;
    private static final int SETTLED = 30;
    private static final int EVERY = 60;

    private static final Map<World, BlockFrames> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    /** The frame a block is held at, and the tick it's been held since. */
    private record Held(float frame, long since) {}

    private final World world;
    private final Long2ObjectOpenHashMap<Held> held = new Long2ObjectOpenHashMap<>();
    /** Blocks in chunks just being sent to a player. Filled from any thread. */
    private final LongOpenHashSet sent = new LongOpenHashSet();
    private long tick;

    private BlockFrames(World world) {
        this.world = world;
    }

    @Nonnull
    public static BlockFrames of(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world, BlockFrames::new);
    }

    /** From the API plugin's start. */
    public static void start(@Nonnull JavaPlugin plugin) {
        plugin.getChunkStoreRegistry().registerSystem(new BlockFrameSync());
        WorldTicks.register(world -> of(world).tick());
    }

    /** Holds a block at a frame of its animation, from 0. */
    public void hold(int x, int y, int z, float frame) {
        held.put(BlockPos.pack(x, y, z), new Held(frame, tick));
        send(x, y, z, frame);
    }

    /** Lets a block go: one that's gone, or that changed to a state with no animation. */
    public void letGo(int x, int y, int z) {
        held.remove(BlockPos.pack(x, y, z));
    }

    /** The frame a block is held at, or -1 if it isn't held. */
    public float frame(int x, int y, int z) {
        Held block = held.get(BlockPos.pack(x, y, z));
        return block == null ? -1 : block.frame();
    }

    /** Notes that a player is being sent the chunk a block is in. Safe to call from any thread. */
    void sent(int x, int y, int z) {
        synchronized (sent) {
            sent.add(BlockPos.pack(x, y, z));
        }
    }

    private void tick() {
        tick++;
        synchronized (sent) {
            for (long pos : sent) {
                held.computeIfPresent(pos, (p, block) -> new Held(block.frame(), tick));
            }
            sent.clear();
        }
        for (Iterator<Long2ObjectMap.Entry<Held>> it = held.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
            Long2ObjectMap.Entry<Held> entry = it.next();
            Held block = entry.getValue();
            long age = tick - block.since();
            if (age != 0 && age != SOON && age != LATER && age % EVERY != SETTLED) {
                continue;
            }
            long pos = entry.getLongKey();
            if (!send(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), block.frame())) {
                it.remove();
            }
        }
    }

    /** Tells players' games which frame a block is held at. False if its chunk has unloaded. */
    private boolean send(int x, int y, int z, float frame) {
        if (Blocks.sectionRef(world, x, y, z) == null) {
            return false;
        }
        BlockAnimationModule animations = BlockAnimationModule.get();
        if (animations != null
            && animations.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, 0, frame)
            && BlockAnimations.afterChange(world, x, y, z)) {
            animations.setBlockAnimationPhase(world.getChunkStore(), x, y, z, frame);
            BlockAnimations.afterChange(world, x, y, z);
        }
        return true;
    }
}
