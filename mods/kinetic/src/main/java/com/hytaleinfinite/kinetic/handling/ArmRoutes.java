package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Drafts belong to a builder and world. Only a verified placement replaces the default route. */
final class ArmRoutes {
    private record Draft(UUID world, Map<Long, Boolean> points, long expires) {}
    private record Pending(PlaceBlockEvent event, long cell, long tick, Draft draft) {}
    private final Map<PlayerRef, Draft> drafts = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<PlayerRef, Pending> pending = Collections.synchronizedMap(new WeakHashMap<>());

    @Nullable private Draft draft(PlayerRef player, World world) {
        var draft = drafts.get(player);
        if (draft != null && (!draft.world.equals(world.getWorldConfig().getUuid()) || draft.expires < world.getTick())) {
            drafts.remove(player);
            pending.remove(player);
            return null;
        }
        return draft;
    }

    private void update(World world, PlayerRef player, Map<Long, Boolean> points) {
        pending.remove(player);
        if (points.isEmpty()) drafts.remove(player);
        else drafts.put(player, new Draft(world.getWorldConfig().getUuid(), Map.copyOf(points),
            world.getTick() + 180L * world.getTps()));
    }

    void place(World world, PlayerRef player, CommandBuffer<EntityStore> buffer, Ref<EntityStore> ref,
               PlaceBlockEvent event, @Nullable Vector3i anchor) {
        var at = event.getTargetBlock();
        var draft = draft(player, world);
        long cell = BlockPos.pack(at.x, at.y, at.z);
        if (anchor != null && RoutingTools.crouching(buffer, ref) && RoutingTools.player(world, buffer, ref, anchor) != null) {
            long pos = BlockPos.pack(anchor.x, anchor.y, anchor.z);
            var port = MechanicalArm.target(world, anchor.x, anchor.y, anchor.z, cell, true);
            if (port != null || draft != null && draft.points.containsKey(pos)) {
                event.setCancelled(true);
                Blocks.resend(world, at.x, at.y, at.z);
                Map<Long, Boolean> points = draft == null ? new HashMap<>() : new HashMap<>(draft.points);
                var old = points.get(pos);
                if (port == null || Boolean.TRUE.equals(old)) {
                    points.remove(pos);
                    player.sendMessage(Message.raw("Target removed · " + points.size() + " selected"));
                } else if (old == null && points.size() >= ArmReach.COUNT) {
                    player.sendMessage(Message.raw("Every reachable position is already marked"));
                    return;
                } else {
                    boolean delivery = old != null || !port.canExtract();
                    points.put(pos, delivery);
                    player.sendMessage(Message.raw((delivery ? "Delivery" : "Pickup") + " · " + BlockPos.toString(pos)
                        + " · " + points.size() + " selected · Left-click to remove"));
                }
                update(world, player, points);
                return;
            }
        }
        if (draft == null) return;
        boolean hanging = Blocks.rotate(event.getRotation(), 0, 1, 0).y < 0;
        for (var entry : draft.points.entrySet()) {
            long point = entry.getKey();
            var port = MechanicalArm.target(world, BlockPos.x(point), BlockPos.y(point), BlockPos.z(point), cell, hanging);
            if (reachable(at, point) && port != null && (entry.getValue() || port.canExtract())) continue;
            event.setCancelled(true);
            Blocks.resend(world, at.x, at.y, at.z);
            player.sendMessage(Message.raw("Check " + BlockPos.toString(point) + (reachable(at, point)
                ? " · Item port unavailable" : " · Place less than five blocks from each target")));
            return;
        }
        if (Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) {
            pending.put(player, new Pending(event, cell, world.getTick(), draft));
        }
    }

    private static boolean reachable(Vector3i origin, long target) {
        double distance = origin.distanceSquared(BlockPos.x(target), BlockPos.y(target), BlockPos.z(target));
        return distance > 0 && distance < 25;
    }

    private boolean remove(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> ref,
                           @Nullable ItemStack held, @Nullable Vector3i at) {
        if (at == null || ItemStack.isEmpty(held) || !Handling.ARM.equals(held.getItemId())) return false;
        var player = RoutingTools.player(world, buffer, ref, at);
        if (player == null) return false;
        var draft = draft(player, world);
        if (draft == null) return false;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (RoutingTools.crouching(buffer, ref)) {
            update(world, player, Map.of());
            Blocks.resend(world, at.x, at.y, at.z);
            player.sendMessage(Message.raw("Arm route cleared"));
            return true;
        }
        if (!draft.points.containsKey(pos)) return false;
        var points = new HashMap<>(draft.points);
        points.remove(pos);
        update(world, player, points);
        Blocks.resend(world, at.x, at.y, at.z);
        player.sendMessage(Message.raw("Target removed · " + points.size() + " selected"));
        return true;
    }

    final class Damage extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Damage() { super(DamageBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
            if (!event.isCancelled() && event.getChunkGrid().isMainChunkGrid() && remove(store.getExternalData().getWorld(),
                    buffer, chunk.getReferenceTo(i), event.getItemInHand(), event.getTargetBlock())) event.setCancelled(true);
        }
    }

    final class Break extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Break() { super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            if (!event.isCancelled() && event.getChunkGrid().isMainChunkGrid() && remove(store.getExternalData().getWorld(),
                    buffer, chunk.getReferenceTo(i), event.getItemInHand(), event.getTargetBlock())) event.setCancelled(true);
        }
    }

    private void finish(World world, PlayerRef player, Pending placement) {
        var at = placement.event.getTargetBlock();
        if (at == null || placement.event.isCancelled() || placement.draft != draft(player, world)
                || placement.cell != BlockPos.pack(at.x, at.y, at.z) || world.getTick() > placement.tick + 2) {
            pending.remove(player);
            return;
        }
        var station = Handling.station(world, at.x, at.y, at.z);
        if (station == null || !Handling.ARM.equals(station.id())) return;
        pending.remove(player);
        var unit = station.unit();
        if (unit.stage != HandlingUnit.Stage.IDLE || unit.cargo != null) {
            player.sendMessage(Message.translation("kinetic.arm.busy"));
            return;
        }
        var inputs = new BitSet();
        var outputs = new BitSet();
        boolean belt = false;
        for (var entry : placement.draft.points.entrySet()) {
            long point = entry.getKey();
            int index = ArmReach.index(station, point);
            var port = MechanicalArm.target(world, BlockPos.x(point), BlockPos.y(point), BlockPos.z(point), station.pos(), station.vertical() < 0);
            if (index < 0 || port == null || !entry.getValue() && !port.canExtract()) {
                player.sendMessage(Message.translation("kinetic.arm.changed").param("point", BlockPos.toString(point)));
                return;
            }
            (entry.getValue() ? outputs : inputs).set(index);
            belt |= !entry.getValue() && port instanceof Belts.Grasp;
        }
        unit.inputs.clear();
        unit.outputs.clear();
        unit.inputs.or(inputs);
        unit.outputs.or(outputs);
        unit.watchingBelt = belt;
        unit.lastInput = unit.lastOutput = -1;
        station.save();
        drafts.remove(player);
        player.sendMessage(Message.raw("Arm set · " + inputs.cardinality() + " pickups · " + outputs.cardinality() + " deliveries"));
    }

    private static void outline(Ref<EntityStore> ref, long point, boolean delivery, boolean valid) {
        String effect = !valid ? "Infinite_Outline_In_The_Way" : delivery ? "Kinetic_Outline_Shaft" : "Kinetic_Blueprint_Outline";
        ParticleUtil.spawnParticleEffect(effect, new Vector3d(BlockPos.x(point) + .5, BlockPos.y(point) + .5, BlockPos.z(point) + .5),
            List.of(ref), ref.getStore());
    }

    void tick(World world) {
        boolean preview = world.getTick() % Math.max(1, world.getTps() / 2) == 0;
        if (!preview && pending.isEmpty()) return;
        for (var player : world.getPlayerRefs()) {
            var place = pending.get(player);
            if (place != null) finish(world, player, place);
            if (!preview) continue;
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) continue;
            var held = InventoryComponent.getItemInHand(ref.getStore(), ref);
            if (ItemStack.isEmpty(held)) continue;
            boolean wrench = WrenchInteraction.ID.equals(held.getItemId());
            var draft = Handling.ARM.equals(held.getItemId()) ? draft(player, world) : null;
            if (!wrench && draft == null) continue;
            var block = WorkshopAim.find(world, ref, WorkshopAim.REACH);
            if (wrench) {
                if (block == null) continue;
                var station = Handling.station(world, block.x, block.y, block.z);
                if (station == null || !Handling.ARM.equals(station.id())) continue;
                var unit = station.unit();
                unit.inputs.stream().forEach(i -> outline(ref, ArmReach.position(station, i), false, true));
                unit.outputs.stream().forEach(i -> outline(ref, ArmReach.position(station, i), true, true));
            } else {
                var hit = block == null ? null : BlockHit.of(world, ref.getStore(), ref, block);
                var origin = hit == null ? null : new Vector3i(block).add(hit.face().dx, hit.face().dy, hit.face().dz);
                draft.points.forEach((pos, delivery) -> outline(ref, pos, delivery, origin == null || reachable(origin, pos)));
            }
        }
    }
}
