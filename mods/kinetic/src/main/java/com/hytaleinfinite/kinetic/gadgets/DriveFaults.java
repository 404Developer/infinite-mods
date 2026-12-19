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
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Only a fresh placement, a changed input or a rapid reversal can release a drive part.
 * Loading an old factory never breaks a drive. */
public final class DriveFaults implements Resource<EntityStore> {
    private static ResourceType<EntityStore, DriveFaults> type;
    private record Placement(Ref<EntityStore> builder, PlaceBlockEvent event, long tick, String block, Vector3i at) {}
    private final List<Placement> pending = new ArrayList<>();

    private record Fault(long pos, KineticNetworks.Network network, boolean flicker) {}

    /** Changes in magnitude while turning the same way do not count. */
    public static final class Reversals {
        private long last;
        private int score;

        public boolean changed(long tick, float before, float after, int limit) {
            if (limit <= 0 || Math.signum(before) == Math.signum(after)) return false;
            score = (int) Math.max(0, score - Math.max(0, tick - last)) + 5;
            last = tick;
            return score > limit;
        }
    }

    private final Long2ObjectOpenHashMap<Reversals> watching = new Long2ObjectOpenHashMap<>();
    private final List<Fault> faults = new ArrayList<>();

    public static void setup(KineticPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(DriveFaults.class, DriveFaults::new);
    }

    public static void start(KineticPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Observe());
        KineticNetworks.onChange((world, pos, front, before, after) -> {
            if (!KineticSettings.current().breakOnDriveFault()) return;
            var state = world.getEntityStore().getStore().getResource(type);
            if (before == null) {
                state.watching.remove(pos);
                return;
            }
            var network = after.network();
            boolean changed = (network.status() == KineticNetworks.Status.JAMMED
                    || network.status() == KineticNetworks.Status.TOO_FAST)
                && network.inputChanged(before.network(), pos);
            int limit = KineticSettings.current().speedChangeLimit();
            boolean switched = limit > 0 && Math.signum(before.speed()) != Math.signum(after.speed());
            if (!changed && !switched) return;
            var part = installed(world, pos);
            if (part == null || part.builder() == null) return;
            boolean flicker = switched && state.watching.computeIfAbsent(pos, p -> new Reversals())
                .changed(world.getTick(), before.speed(), after.speed(), limit);
            if (changed || flicker) state.faults.add(new Fault(pos, network, !changed));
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
            watching.long2ObjectEntrySet().removeIf(entry -> world.getTick() - entry.getValue().last >= entry.getValue().score
                || node(networks, entry.getLongKey()) == null);
        }
        if (pending.isEmpty() && faults.isEmpty()) return;
        var seen = new HashSet<KineticNetworks.Network>();
        for (int i = pending.size() - 1; i >= 0; i--) {
            Placement change = pending.get(i);
            if (change.tick >= world.getTick()) continue;
            var at = change.at;
            var node = networks.node(at.x, at.y, at.z);
            if (node == null && world.getTick() - change.tick < 3) continue;
            pending.remove(i);
            if (node == null || change.event.isCancelled() || !at.equals(change.event.getTargetBlock())
                    || !change.builder.isValid()) continue;
            long pos = BlockPos.pack(at.x, at.y, at.z);
            var part = ToolPlan.block(world, pos);
            if (part == null || !part.id().equals(change.block) || !eligible(part)) continue;
            var player = change.builder.getStore().getComponent(change.builder, PlayerRef.getComponentType());
            if (player == null) continue;
            watching.remove(pos);
            var placed = installed(world, pos);
            if (placed != null && placed.builder() == null) {
                boolean allowed = node.network().status() != KineticNetworks.Status.JAMMED
                    && node.network().status() != KineticNetworks.Status.TOO_FAST
                    && permit(world, change.builder, at, part, true);
                if (installed(world, pos) != placed || !part.equals(ToolPlan.block(world, pos))) continue;
                placed.installed(player.getUuid(), allowed ? site(world, pos, part) : null);
                BlockEntities.markChanged(world, at.x, at.y, at.z);
            }
            if (seen.add(node.network())) respond(world, pos, player.getUuid(), node.network(), false);
        }
        for (var fault : faults) {
            var node = node(networks, fault.pos);
            if (node == null || node.network() != fault.network || seen.contains(fault.network)) continue;
            var placed = installed(world, fault.pos);
            if (placed == null || placed.builder() == null) continue;
            if (respond(world, fault.pos, placed.builder(), fault.network, fault.flicker)) seen.add(fault.network);
        }
        faults.clear();
    }

    private static boolean eligible(ToolPlan.Block part) {
        return !part.empty() && part.id().startsWith("Kinetic_") && Gadgets.wrenchable(part.id())
            && !WrenchParts.mounted(part.id()) && KineticBlock.of(part.type()) != null;
    }

    private static KineticNetworks.Node node(KineticNetworks networks, long pos) {
        return networks.node(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static KineticBlock installed(World world, long pos) {
        return BlockEntities.get(KineticBlock.getComponentType(), world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static String site(World world, long pos, ToolPlan.Block part) {
        return world.getWorldConfig().getUuid() + "/" + pos + "/" + part.id() + "/" + part.rotation().index();
    }

    private static boolean permit(World world, Ref<EntityStore> builder, Vector3i at, ToolPlan.Block part, boolean preview) {
        if (!builder.isValid() || builder.getStore() != world.getEntityStore().getStore()) return false;
        var event = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(at), part.type());
        if (preview) BlockBreaks.consult(builder, event);
        else builder.getStore().invoke(builder, event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && event.getBlockType() == part.type()
            && builder.isValid();
    }

    private boolean respond(World world, long pos, UUID owner, KineticNetworks.Network network, boolean flicker) {
        if (flicker || network.status() == KineticNetworks.Status.JAMMED) return release(world, owner, pos);
        if (network.status() != KineticNetworks.Status.TOO_FAST) return false;
        long overspeed = network.firstTooFast();
        // Do not tear down a loaded machine if the drive input can be disconnected safely instead.
        return release(world, owner, overspeed) || overspeed != pos && release(world, owner, pos);
    }

    private boolean release(World world, UUID owner, long pos) {
        var part = ToolPlan.block(world, pos);
        if (part == null || !eligible(part)) return false;
        var networks = KineticNetworks.of(world);
        var air = new ToolPlan.Block(BlockType.EMPTY, RotationTuple.NONE);
        var edit = new ToolPlan.Edit(pos, part, air);
        var at = edit.at();
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(part.type())
                || networks.isCarried(at.x, at.y, at.z) || networks.isSwept(at.x, at.y, at.z)
                || !WrenchParts.allowed(world, edit)) return false;
        var placed = installed(world, pos);
        var builder = MachineOwners.player(world, owner);
        if (builder == null) {
            if (placed == null || !owner.equals(placed.builder()) || !placed.approved(site(world, pos, part))) return false;
        } else if (!permit(world, builder, at, part, false)) {
            if (placed != null && owner.equals(placed.builder()) && placed == installed(world, pos)) {
                placed.installed(owner, null);
                BlockEntities.markChanged(world, at.x, at.y, at.z);
            }
            return false;
        }
        if (!part.equals(ToolPlan.block(world, pos)) || installed(world, pos) != placed
                || !WrenchParts.allowed(world, edit) || !ToolEdits.write(world, edit, air)) return false;
        watching.remove(pos);
        DroppedItems.drop(world, at.x + .5, at.y + .5, at.z + .5, new ItemStack(part.id()));
        return true;
    }
}
