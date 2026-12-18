package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Recheck a builder's new connection on the next solved tick. Loading an old factory never breaks a drive. */
public final class DriveFaults implements Resource<EntityStore> {
    private static ResourceType<EntityStore, DriveFaults> type;
    // Only simple, single-item parts. Never discard an inventory, fluids, attachments or a mobile load.
    private static final Set<String> SIMPLE = Set.of(
        "Kinetic_Shaft", "Kinetic_Cogwheel", "Kinetic_Large_Cogwheel", "Kinetic_Gearbox", "Kinetic_Encased_Shaft",
        "Kinetic_Encased_Cogwheel", "Kinetic_Encased_Large_Cogwheel", "Kinetic_Clutch", "Kinetic_Gearshift",
        "Kinetic_Chain_Drive", "Kinetic_Adjustable_Chain_Drive", "Kinetic_Speed_Gauge", "Kinetic_Stress_Gauge",
        "Kinetic_Hand_Crank", "Kinetic_Creative_Motor", "Kinetic_Rotation_Speed_Controller");

    private record Placement(Ref<EntityStore> builder, PlaceBlockEvent event, long tick, String block, Vector3i at) {}
    private final List<Placement> pending = new ArrayList<>();

    /** Only watch a part while it stays loaded and its original builder is available for protection checks. */
    private static final class Watch {
        final Ref<EntityStore> builder;
        final String block;
        long last;
        int score;

        Watch(Placement placement) {
            builder = placement.builder;
            block = placement.block;
            last = placement.tick;
        }

        boolean changed(long tick) {
            score = (int) Math.max(0, score - (tick - last)) + 5;
            last = tick;
            int limit = KineticSettings.current().speedChangeLimit();
            return limit > 0 && score > limit;
        }
    }

    private final Long2ObjectOpenHashMap<Watch> watching = new Long2ObjectOpenHashMap<>();
    private final LongArrayList flickering = new LongArrayList();

    public static void setup(KineticPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(DriveFaults.class, DriveFaults::new);
    }

    public static void start(KineticPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Observe());
        KineticNetworks.onChange((world, pos, front, before, after) -> {
            if (!KineticSettings.current().breakOnDriveFault()) return;
            var faults = world.getEntityStore().getStore().getResource(type);
            var watch = faults.watching.get(pos);
            if (watch == null) return;
            if (before == null || !watch.builder.isValid()) {
                faults.watching.remove(pos);
            } else if (before.speed() != after.speed() && watch.changed(world.getTick())) {
                faults.flickering.add(pos);
            }
        });
        WorldTicks.register(world -> world.getEntityStore().getStore().getResource(type).tick(world));
    }

    @Override public DriveFaults clone() { return new DriveFaults(); }

    private static final class Observe extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Observe() { super(PlaceBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (!KineticSettings.current().breakOnDriveFault() || event.isCancelled()
                    || !event.getChunkGrid().isMainChunkGrid()) return;
            var at = event.getTargetBlock();
            var held = event.getItemInHand();
            if (at == null || ItemStack.isEmpty(held)) return;
            String id = held.getBlockKey();
            if (id == null || KineticBlock.of(BlockType.getAssetMap().getAsset(id)) == null) return;
            var world = store.getExternalData().getWorld();
            if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) return;
            store.getResource(type).pending.add(new Placement(chunk.getReferenceTo(index), event,
                world.getTick(), id, new Vector3i(at)));
        }
    }

    private void tick(World world) {
        var networks = KineticNetworks.of(world);
        if (!watching.isEmpty() && world.getTick() % (5L * Math.max(1, world.getTps())) == 0) {
            watching.long2ObjectEntrySet().removeIf(entry -> !entry.getValue().builder.isValid()
                || node(networks, entry.getLongKey()) == null);
        }
        if (pending.isEmpty() && flickering.isEmpty()) return;
        var seen = new HashSet<KineticNetworks.Network>();
        for (int i = pending.size() - 1; i >= 0; i--) {
            Placement change = pending.get(i);
            if (change.tick >= world.getTick()) continue;
            pending.remove(i);
            var at = change.at;
            if (change.event.isCancelled() || !at.equals(change.event.getTargetBlock())) continue;
            var node = networks.node(at.x, at.y, at.z);
            if (node == null) continue;
            long pos = BlockPos.pack(at.x, at.y, at.z);
            var part = ToolPlan.block(world, pos);
            if (part == null || !part.id().equals(change.block)) continue;
            if (KineticSettings.current().speedChangeLimit() > 0 && SIMPLE.contains(change.block)) {
                watching.put(pos, new Watch(change));
            }
            if (!seen.add(node.network())) continue;
            switch (node.network().status()) {
                case JAMMED -> release(world, change.builder, pos);
                case TOO_FAST -> release(world, change.builder, node.network().firstTooFast());
                default -> { }
            }
        }
        for (int i = 0; i < flickering.size(); i++) {
            long pos = flickering.getLong(i);
            var watch = watching.get(pos);
            var node = node(networks, pos);
            if (watch == null || node == null || !seen.add(node.network())) continue;
            var part = ToolPlan.block(world, pos);
            if (part != null && part.id().equals(watch.block)) release(world, watch.builder, pos);
        }
        flickering.clear();
    }

    private static KineticNetworks.Node node(KineticNetworks networks, long pos) {
        return networks.node(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private void release(World world, Ref<EntityStore> builder, long pos) {
        watching.remove(pos);
        if (!builder.isValid() || builder.getStore() != world.getEntityStore().getStore()) return;
        var part = ToolPlan.block(world, pos);
        if (part == null || !SIMPLE.contains(part.id())) return;
        var networks = KineticNetworks.of(world);
        var air = new ToolPlan.Block(BlockType.EMPTY, RotationTuple.NONE);
        var edit = new ToolPlan.Edit(pos, part, air);
        var at = edit.at();
        if (networks.isCarried(at.x, at.y, at.z) || !WrenchParts.allowed(world, edit)) return;
        var event = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(at), part.type());
        builder.getStore().invoke(builder, event);
        if (event.isCancelled() || !at.equals(event.getTargetBlock()) || event.getBlockType() != part.type()
                || !builder.isValid() || !part.equals(ToolPlan.block(world, pos))
                || !WrenchParts.allowed(world, edit) || !ToolEdits.write(world, edit, air)) return;
        DroppedItems.drop(world, at.x + .5, at.y + .5, at.z + .5, new ItemStack(part.id()));
    }
}
