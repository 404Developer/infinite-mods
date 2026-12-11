package com.hytaleinfinite.api.assembly;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Shows each player, with a glowing outline, where the parts go that the machines near them still
 * need (see {@link Assembly}). For a while after they've placed a machine, or used it, all it
 * needs; and while they have a part in hand, wherever that one's needed. An outline's red where
 * something's in the way.
 */
final class AssemblyOutlines {
    /** The particle system that shows where something's in the way of a part. */
    static final String IN_THE_WAY = "Infinite_Outline_In_The_Way";

    /** How long a player sees all that a machine needs, after they've used it, in ticks. */
    private static final int WATCH = 450;
    /** How often outlines are drawn, in ticks: a little less than the particles last. */
    private static final int EVERY = 36;
    /** How soon they may be drawn again for a player who's just placed or used something. */
    private static final int AT_ONCE = 10;
    /** How near a machine a player has to be. */
    private static final double NEAR = 16;
    /** How long a block that's placed may take to turn up, in ticks. */
    private static final int PLACED = 2;

    private final Assemblies assemblies;
    private final World world;
    private final Map<PlayerRef, Watch> watches = new WeakHashMap<>();
    private final Queue<Placing> placings = new ArrayDeque<>();
    private long tick;

    AssemblyOutlines(Assemblies assemblies, World world) {
        this.assemblies = assemblies;
        this.world = world;
    }

    /** What a player's shown. */
    private static final class Watch {
        /** The machine they see all that's needed of, and until when. */
        private long machine;
        private long until = Long.MIN_VALUE;
        /** When they were last shown anything. */
        private long shown = Long.MIN_VALUE / 2;
    }

    /** A block that a player's placing. */
    private record Placing(PlayerRef player, PlaceBlockEvent event, long tick) {}

    /** Shows a player all that a machine needs, for a while. */
    void watch(@Nonnull PlayerRef player, long machine) {
        Watch watch = watches.computeIfAbsent(player, p -> new Watch());
        watch.machine = machine;
        watch.until = tick + WATCH;
        if (tick - watch.shown >= AT_ONCE) {
            watch.shown = Long.MIN_VALUE / 2;
        }
    }

    void tick(long now) {
        tick = now;
        for (Placing placing = placings.peek(); placing != null && tick - placing.tick >= PLACED; placing = placings.peek()) {
            placings.remove();
            placed(placing);
        }
        List<Long> unbuilt = assemblies.unbuilt();
        if (unbuilt.isEmpty()) {
            return;
        }
        for (PlayerRef player : world.getPlayerRefs()) {
            Watch watch = watches.computeIfAbsent(player, p -> new Watch());
            if (tick - watch.shown >= EVERY && draw(player, watch, unbuilt)) {
                watch.shown = tick;
            }
        }
    }

    /** A player has placed a block: shows what a machine needs, or what it still does. */
    private void placed(Placing placing) {
        Vector3i at = placing.event.getTargetBlock();
        BlockType type = placing.event.isCancelled() || at == null ? null : Blocks.type(world, at.x, at.y, at.z);
        Watch watch = watches.get(placing.player);
        if (Assembly.of(type) != null) {
            watch(placing.player, BlockPos.pack(at.x, at.y, at.z));
        } else if (AssemblyPart.of(type) != null && watch != null && tick <= watch.until) {
            watch(placing.player, watch.machine);
        }
    }

    /** Draws a player what there is for them to see; returns false if there's nothing. */
    private boolean draw(PlayerRef player, Watch watch, List<Long> machines) {
        Ref<EntityStore> entity = player.getReference();
        if (entity == null || !entity.isValid()) {
            return false;
        }
        Store<EntityStore> store = entity.getStore();
        TransformComponent transform = store.getComponent(entity, TransformComponent.getComponentType());
        if (transform == null || store.getExternalData().getWorld() != world) {
            return false;
        }
        Vector3d from = transform.getPosition();
        String held = null;
        boolean drawn = false;
        for (long machine : machines) {
            int x = BlockPos.x(machine);
            int y = BlockPos.y(machine);
            int z = BlockPos.z(machine);
            if (from.distance(x + 0.5, y + 0.5, z + 0.5) > NEAR) {
                continue;
            }
            boolean all = watch.machine == machine && tick <= watch.until;
            if (!all && held == null) {
                held = held(store, entity);
                if (held.isEmpty()) {
                    continue;
                }
            }
            for (Assemblies.Missing missing : assemblies.missing(x, y, z)) {
                if (all || missing.part().equals(held)) {
                    drawn |= draw(missing, entity, store);
                }
            }
        }
        return drawn;
    }

    private static boolean draw(Assemblies.Missing missing, Ref<EntityStore> entity, Store<EntityStore> store) {
        AssemblyPart part = AssemblyPart.of(BlockType.getAssetMap().getAsset(missing.part()));
        String outline = !missing.clear() ? IN_THE_WAY : part == null ? "" : part.outline();
        if (outline.isEmpty()) {
            return false;
        }
        long pos = missing.pos();
        Vector3d middle = new Vector3d(BlockPos.x(pos) + 0.5, BlockPos.y(pos) + 0.5, BlockPos.z(pos) + 0.5);
        ParticleUtil.spawnParticleEffect(outline, middle, List.of(entity), store);
        return true;
    }

    /** The id of the block that a player has in hand, or "". */
    private static String held(Store<EntityStore> store, Ref<EntityStore> entity) {
        ItemStack stack = InventoryComponent.getItemInHand(store, entity);
        String block = blockOf(stack);
        return block == null ? "" : block;
    }

    /** The id of the block that an item places, or null. */
    @Nullable
    static String blockOf(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) ? null : stack.getBlockKey();
    }

    /** Runs when a player places any block, before it's placed. */
    static final class PlacingSystem extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        PlacingSystem() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull PlaceBlockEvent event) {
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            String id = blockOf(event.getItemInHand());
            BlockType block = id == null ? null : BlockType.getAssetMap().getAsset(id);
            if (player != null && event.getChunkGrid().isMainChunkGrid() && (Assembly.of(block) != null || AssemblyPart.of(block) != null)) {
                AssemblyOutlines outlines = Assemblies.of(store.getExternalData().getWorld()).outlines();
                outlines.placings.add(new Placing(player, event, outlines.tick));
            }
        }
    }
}
