package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Remember the builder's landing separately from the stack, until one successful placement. */
final class EjectorPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private record Mark(UUID world, long landing, long expires) {}
    private record Pending(PlaceBlockEvent event, long cell, long tick, Mark mark) {}
    private final Map<PlayerRef, Mark> marks = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<PlayerRef, Pending> pending = Collections.synchronizedMap(new WeakHashMap<>());

    EjectorPlacement() { super(PlaceBlockEvent.class); }

    @Override public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
    }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Nullable private Mark mark(PlayerRef player, World world) {
        var mark = marks.get(player);
        if (mark != null && (mark.expires < world.getTick() || !mark.world.equals(world.getWorldConfig().getUuid()))) {
            marks.remove(player);
            pending.remove(player);
            return null;
        }
        return mark;
    }

    @Nullable private static EjectorArc plan(World world, Vector3i at, long landing) {
        int dx = BlockPos.x(landing) - at.x, dz = BlockPos.z(landing) - at.z, rise = BlockPos.y(landing) - at.y;
        var front = Direction.of(Integer.signum(dx), 0, Integer.signum(dz));
        int distance = Math.abs(dx) + Math.abs(dz);
        return front == null || distance > HandlingUnit.RANGE || Math.abs(rise) > HandlingUnit.RISE ? null
            : new EjectorArc(world, at.x, at.y, at.z, front, distance, rise);
    }

    @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                 @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || KineticPlacement.planned(event) || !event.getChunkGrid().isMainChunkGrid()) return;
        var item = event.getItemInHand();
        var at = event.getTargetBlock();
        if (at == null || ItemStack.isEmpty(item) || !Handling.EJECTOR.equals(item.getBlockKey())) return;
        var player = chunk.getComponent(index, PlayerRef.getComponentType());
        var ref = chunk.getReferenceTo(index);
        var world = store.getExternalData().getWorld();
        var mark = mark(player, world);
        if (RoutingTools.crouching(buffer, ref)) {
            var anchor = KineticPlacement.clicked(world, buffer, ref, at);
            event.setCancelled(true);
            Blocks.resend(world, at.x, at.y, at.z);
            if (anchor == null || RoutingTools.player(world, buffer, ref, anchor) == null) {
                player.sendMessage(Message.raw("Aim at the landing block"));
                return;
            }
            long point = BlockPos.pack(anchor.x, anchor.y, anchor.z);
            pending.remove(player);
            if (mark != null && mark.landing == point) {
                marks.remove(player);
                player.sendMessage(Message.raw("Landing cleared"));
            } else {
                marks.put(player, new Mark(world.getWorldConfig().getUuid(), point, world.getTick() + 180L * world.getTps()));
                player.sendMessage(Message.raw("Landing " + BlockPos.toString(point) + " · Place in line or mark again to clear"));
            }
            return;
        }
        if (mark == null) return;
        var arc = plan(world, at, mark.landing);
        if (arc == null) {
            event.setCancelled(true);
            Blocks.resend(world, at.x, at.y, at.z);
            player.sendMessage(Message.raw("Place in line, 1–32 blocks away and up to 32 above or below the mark"));
            return;
        }
        if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) return;
        event.setRotation(ArmPlacement.facing(-arc.front().dx, -arc.front().dz));
        pending.put(player, new Pending(event, BlockPos.pack(at.x, at.y, at.z), world.getTick(), mark));
    }

    private void finish(PlayerRef player, World world, Pending place) {
        var at = place.event.getTargetBlock();
        if (place.event.isCancelled() || at == null || place.mark != mark(player, world)
            || place.cell != BlockPos.pack(at.x, at.y, at.z) || world.getTick() > place.tick + 2) {
            pending.remove(player);
            return;
        }
        var station = Handling.station(world, at.x, at.y, at.z);
        if (station == null || !Handling.EJECTOR.equals(station.id())) return;
        pending.remove(player);
        var arc = plan(world, at, place.mark.landing);
        if (arc == null || arc.front() != station.front()) return;
        player.sendMessage(Message.raw(Ejector.aim(station, place.mark.landing)));
        marks.remove(player);
    }

    void tick(World world) {
        boolean preview = world.getTick() % Math.max(1, world.getTps() / 2) == 0;
        if (!preview && pending.isEmpty()) return;
        for (var player : world.getPlayerRefs()) {
            var place = pending.get(player);
            if (place != null) finish(player, world, place);
            if (!preview) continue;
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) continue;
            var held = InventoryComponent.getItemInHand(ref.getStore(), ref);
            if (ItemStack.isEmpty(held)) continue;
            boolean wrench = WrenchInteraction.ID.equals(held.getItemId());
            var mark = Handling.EJECTOR.equals(held.getItemId()) ? mark(player, world) : null;
            if (!wrench && mark == null) continue;
            var block = WorkshopAim.find(world, ref, WorkshopAim.REACH);
            if (block == null) continue;
            EjectorArc arc;
            if (wrench) {
                var at = Handling.station(world, block.x, block.y, block.z);
                if (at == null || !Handling.EJECTOR.equals(at.id())) continue;
                arc = new EjectorArc(at, at.unit().distance, at.unit().rise);
            } else {
                var hit = BlockHit.of(world, ref.getStore(), ref, block);
                if (hit == null) continue;
                var origin = new Vector3i(block).add(hit.face().dx, hit.face().dy, hit.face().dz);
                arc = plan(world, origin, mark.landing);
                if (arc == null) {
                    ParticleUtil.spawnParticleEffect("Kinetic_Belt_Blocked",
                        new Vector3d(origin.x + .5, origin.y + .5, origin.z + .5), List.of(ref), ref.getStore());
                    continue;
                }
            }
            var hit = arc.trace(0, 1);
            String effect = !hit.unloaded() && hit.block() == arc.landing() ? "Kinetic_Belt_Route" : "Kinetic_Belt_Blocked";
            int steps = Math.min(48, 4 + arc.distance() + Math.abs(arc.rise()));
            var audience = List.of(ref);
            for (int i = 0; i <= steps; i++) {
                ParticleUtil.spawnParticleEffect(effect, arc.point((double) i / steps), audience, ref.getStore());
            }
        }
    }
}
