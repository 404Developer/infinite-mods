package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FieldContacts;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import java.util.Arrays;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** The placer owns a station even before its first page opens. Only a fresh placement can offer a block. */
final class ArcaneAccess extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private static final ScopedValue<PlaceBlockEvent> ARCHIVE_CELL = ScopedValue.newInstance();
    private ArcaneAccess() { super(PlaceBlockEvent.class); }

    static void setup(JavaPlugin plugin) {
        var registry = plugin.getEntityStoreRegistry();
        registry.registerSystem(new ArcaneAccess());
        registry.registerSystem(new Breaking());
        registry.registerSystem(new Damaging());
        Blocks.onReplaced(ArcaneAccess::replaced);
    }

    /** Invalidate an offer on a real replacement, including a second block with the same ID. */
    private static void replaced(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (y <= 0) return;
        var below = Blocks.withoutState(Blocks.type(world, x, y - 1, z));
        if (below == null) return;
        if ((ArcaneMachines.GRAND + "_Crown").equals(below.getId())) y--;
        else if (!ArcaneMachines.ARCHIVE.equals(below.getId())) return;
        var vault = ArcaneMachines.at(world, x, y - 1, z);
        if (vault != null) vault.offer = null;
    }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (ARCHIVE_CELL.isBound() && ARCHIVE_CELL.get() == event) return;
        var held = event.getItemInHand();
        var target = event.getTargetBlock();
        if (event.isCancelled() || target == null || !event.getChunkGrid().isMainChunkGrid() || ItemStack.isEmpty(held)) return;
        String id = held.getItemId();
        boolean stone = ArcaneMachines.STONES.containsKey(id);
        if (!stone && !ArcaneMachines.BLOCKS.contains(id) && !SoulMachines.BLOCKS.contains(id)) return;
        if (stone && !held.isStackableWith(new ItemStack(id))) return;
        var user = chunk.getComponent(index, PlayerRef.getComponentType());
        if (user == null) return;
        var world = store.getExternalData().getWorld();
        // A native placement can already be centred on the controller. Raise only a floor-level target.
        if (!FieldContacts.placing(event) && ArcaneMachines.GRAND.equals(id)) {
            var floor = Blocks.type(world, target.x, target.y - 1, target.z);
            boolean raised = floor != null && !Blocks.isClear(floor);
            if (raised) {
                target = new Vector3i(target).add(0, 2, 0);
                event.setTargetBlock(target);
            }
            if (!clearArchive(world, buffer, chunk.getReferenceTo(index), event, raised)) {
                event.setCancelled(true);
                return;
            }
        }
        int x = target.x, y = target.y, z = target.z;
        long beneath = stone ? Blocks.base(world, x, y - 1, z) : 0;
        if (stone && (BlockPos.x(beneath) != x || BlockPos.z(beneath) != z
                || ArcaneMachines.at(world, x, BlockPos.y(beneath), z) == null)) return;
        UUID uuid = user.getUuid();
        FieldContacts.afterPlacement(world, event, () -> {
            var placed = event.getTargetBlock();
            if (event.isCancelled() || placed == null || !placed.equals(x, y, z)
                    || stone && !held.equals(event.getItemInHand())) return;
            var block = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (block == null || !id.equals(block.getId())) return;
            if (stone) {
                ArcaneMachines.offer(world, x, BlockPos.y(beneath), z, uuid);
            } else if (SoulMachines.BLOCKS.contains(id)) {
                var machine = SoulMachines.at(world, x, y, z);
                if (machine != null && machine.claim(uuid)) BlockEntities.markChanged(world, x, y, z);
            } else {
                var machine = ArcaneMachines.at(world, x, y, z);
                if (machine != null && machine.claim(uuid)) BlockEntities.markChanged(world, x, y, z);
            }
        });
    }

    /** A single paid item fills 27 body and five crown cells. Native placement listeners must
     * be able to veto any of them even when the click originally targeted the floor. */
    private static boolean clearArchive(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> actor,
                                        PlaceBlockEvent event, boolean raised) {
        var controller = new Vector3i(event.getTargetBlock());
        var turn = event.getRotation();
        long root = BlockPos.pack(controller.x, controller.y, controller.z);
        var site = FieldFixtures.archiveSite(world, root, turn);
        if (site == null) return false;
        for (long pos : site) {
            if (pos == root && !raised) continue;
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var probe = new PlaceBlockEvent(event.getChunkGrid(), event.getItemInHand(), new Vector3i(x, y, z), turn);
            ScopedValue.where(ARCHIVE_CELL, probe).run(() -> buffer.invoke(actor, probe));
            if (probe.isCancelled() || !actor.isValid() || probe.getTargetBlock() == null
                    || !probe.getTargetBlock().equals(x, y, z) || !turn.equals(probe.getRotation())) return false;
        }
        return controller.equals(event.getTargetBlock()) && turn.equals(event.getRotation())
            && Arrays.equals(site, FieldFixtures.archiveSite(world, root, turn));
    }

    private static boolean protectedBlock(World world, Vector3i target, PlayerRef player, boolean withdrawingCrown) {
        if (target == null || player == null) return false;
        var type = Blocks.withoutState(Blocks.type(world, target.x, target.y, target.z));
        if (!withdrawingCrown && type != null && (ArcaneMachines.GRAND + "_Crown").equals(type.getId())) return true;
        long pos = Blocks.base(world, target.x, target.y, target.z);
        var machine = ArcaneMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (machine != null) return machine.owned() && !machine.owner(player.getUuid());
        var soul = SoulMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return soul != null && soul.owned() && !soul.owner(player.getUuid());
    }

    private static final class Breaking extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Breaking() { super(BreakBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            if (!event.getChunkGrid().isMainChunkGrid() || event.isCancelled()) return;
            var world = store.getExternalData().getWorld();
            var target = event.getTargetBlock();
            if (protectedBlock(world, target, chunk.getComponent(index, PlayerRef.getComponentType()),
                    FieldContacts.withdrawingCrown(event))) {
                event.setCancelled(true);
                Blocks.resend(world, target.x, target.y, target.z);
            } else if (target != null && event.getBlockType() != null && !BlockBreaks.consulting(event)
                    && SoulMachine.BLOOM.equals(Blocks.withoutState(event.getBlockType()).getId())) {
                SoulMachines.breakBloom(world, event, target.x, target.y, target.z);
            }
        }
    }

    private static final class Damaging extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Damaging() { super(DamageBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
            if (event.getChunkGrid().isMainChunkGrid() && !event.isCancelled()
                    && protectedBlock(store.getExternalData().getWorld(), event.getTargetBlock(),
                        chunk.getComponent(index, PlayerRef.getComponentType()), false)) {
                event.setCancelled(true);
            }
        }
    }
}
