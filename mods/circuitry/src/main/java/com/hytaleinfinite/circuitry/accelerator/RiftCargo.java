package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.machine.MachineContact;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Deliver to the marker the creator established through this gate. Cargo never opens a world or loads a chunk. */
record RiftCargo(UUID id, String product, ItemStack stack, RiftLanding shape) {
    static void contact(World source, long pos, FieldRift gate, UUID owner, long deadline) {
        var marker = gate.cargoMarker(source, pos);
        var realm = RiftRealm.destination(gate.astral());
        if (marker == null || realm == RiftRealm.here(source)) return;
        var target = realm.loaded();
        if (target == null || HytaleServer.get().isShuttingDown()) return;
        var centre = FieldImpact.centre(pos);
        var low = new Vector3d(centre).sub(.5, .5, .5);
        var high = new Vector3d(centre).add(.5, .5, .5);
        for (var ref : Creatures.touching(source, low, high)) {
            var cargo = cargo(source, pos, ref);
            if (cargo != null) {
                cargo.send(source, pos, gate, owner, marker, target, deadline);
                return;
            }
        }
        for (var ref : DroppedItems.within(source, low, high)) {
            var cargo = cargo(source, pos, ref);
            if (cargo != null) {
                cargo.send(source, pos, gate, owner, marker, target, deadline);
                return;
            }
        }
    }

    /** The native Teleport system transfers the original holder with UNLOAD/LOAD. Never spawn a copy. */
    private void send(World source, long pos, FieldRift gate, UUID owner, Long marker, World target, long deadline) {
        var access = new RiftLanding.Access(owner, stack, product);
        if (!access.use(source, pos) || !gate.enabled(source, pos) || !marker.equals(gate.cargoMarker(source, pos))) return;
        long started = System.nanoTime();
        target.execute(() -> {
            if (!target.isAlive() || !source.isAlive() || target.getEntityStore().getRefFromUUID(id) != null) return;
            var at = shape.receive(target, marker, !ItemStack.isEmpty(stack));
            if (at == null || !shape.approve(target, at, access) || target.getEntityStore().getRefFromUUID(id) != null) return;
            var destination = target.getWorldConfig().getUuid();
            source.execute(() -> {
                if (source.getTick() >= deadline || System.nanoTime() - started >= TimeUnit.MILLISECONDS.toNanos(500)
                        || !gate.enabled(source, pos) || !marker.equals(gate.cargoMarker(source, pos))
                        || HytaleServer.get().isShuttingDown() || !target.isAlive()
                        || Universe.get().getWorld(destination) != target || !access.permitted(source, pos)) return;
                if (!source.getPlayerRefs().isEmpty() && FieldRift.touching(source, pos).stream()
                        .anyMatch(actor -> actor.getStore().getComponent(actor, Player.getComponentType()) != null)) return;
                var ref = source.getEntityStore().getRefFromUUID(id);
                if (ref == null || !equals(cargo(source, pos, ref))) return;
                var store = ref.getStore();
                var body = store.getComponent(ref, TransformComponent.getComponentType());
                var move = new Teleport(target, at, body.getRotation());
                if (ItemStack.isEmpty(stack)) {
                    // A wild animal's roaming centre belongs to the old terrain. Rebase it only after delivery.
                    var arrived = new CompletableFuture<Void>();
                    move.setOnComplete(arrived);
                    arrived.thenRunAsync(() -> {
                        var visitor = target.getEntityStore().getRefFromUUID(id);
                        if (visitor == null || !visitor.isValid()) return;
                        var npc = visitor.getStore().getComponent(visitor, NPCComponent.getComponentType());
                        if (npc != null && npc.requiresLeashPosition()) npc.setLeashPoint(at);
                    }, target);
                }
                store.putComponent(ref, Teleport.getComponentType(), move);
            });
        });
    }

    @Nullable private static RiftCargo cargo(World world, long pos, Ref<EntityStore> ref) {
        var identity = MachineContact.unclaimed(world, ref);
        if (identity == null) return null;
        var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
        if (Math.floor(at.x) != BlockPos.x(pos) || Math.floor(at.y) != BlockPos.y(pos) || Math.floor(at.z) != BlockPos.z(pos)) return null;
        var store = ref.getStore();
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        var item = store.getComponent(ref, ItemComponent.getComponentType());
        if (npc != null) {
            if (item != null || !MachineContact.wild(world, ref, npc, false)) return null;
            return new RiftCargo(identity.getUuid(), npc.getRoleName(), ItemStack.EMPTY, RiftLanding.traveller(ref));
        }
        if (item == null || !item.canPickUp() || item.isRemovedByPlayerPickup() || ItemStack.isEmpty(item.getItemStack())
                || store.getComponent(ref, PreventPickup.getComponentType()) != null
                || store.getComponent(ref, PickupItemComponent.getComponentType()) != null) return null;
        var stack = item.getItemStack();
        return new RiftCargo(identity.getUuid(), stack.getItemId(), stack, RiftLanding.traveller(ref));
    }
}
