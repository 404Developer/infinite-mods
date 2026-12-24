package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HealthRegenState;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Transfer the original entities while the owner is present, back home or logged out. */
record RiftCargoTests(SelfTest test, World source, World target, long gate, long marker, UUID owner) {
    private static final ItemStack SAMPLE = new ItemStack("Circuitry_Carbon_Dust", 7).withMetadata("Lot", Codec.INTEGER, 32);

    private static Vector3d feet(long pos) {
        return new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos), BlockPos.z(pos) + .5);
    }

    static void unarmed(SelfTest test, World source, long gate, Runnable next) {
        var drop = DroppedItems.spawn(source, feet(gate).add(0, .25, 0), new Vector3d(), SAMPLE);
        test.later(2 * source.getTps(), () -> {
            test.expect(drop != null && drop.isValid() && SAMPLE.equals(drop.getStore()
                    .getComponent(drop, ItemComponent.getComponentType()).getItemStack()),
                "a new gate cannot send a drop to the other entrance's authorized marker");
            if (drop != null && drop.isValid()) drop.getStore().removeEntity(drop, RemoveReason.REMOVE);
            next.run();
        });
    }

    static void closed(SelfTest test, World source, long gate, String realm, Runnable next) {
        var drop = DroppedItems.spawn(source, feet(gate).add(0, .25, 0), new Vector3d(), SAMPLE);
        test.later(2 * source.getTps(), () -> {
            test.expect(drop != null && drop.isValid() && Universe.get().getWorld(realm) == null,
                "a loose drop alone cannot wake " + realm + " or disappear through a closed route");
            if (drop != null && drop.isValid()) drop.getStore().removeEntity(drop, RemoveReason.REMOVE);
            next.run();
        });
    }

    /** A native veto on either world and a floor claim must survive an owner logout. */
    void guarded(Runnable done) {
        var drop = DroppedItems.spawn(source, feet(gate).add(0, .25, 0), new Vector3d(), SAMPLE);
        if (!test.expect(drop != null, "load a marked stack into the unattended gate")) {
            done.run();
            return;
        }
        var sender = new AtomicBoolean();
        var receiver = new AtomicBoolean();
        var floor = new AtomicBoolean();
        var denied = MachinePermissions.register(c -> {
            if (!c.action().equals(Accelerators.RIFT) || !owner.equals(c.builder()) || !SAMPLE.equals(c.hand())) {
                return MachinePermissions.Decision.PASS;
            }
            long site = BlockPos.pack(c.x(), c.y(), c.z());
            if (c.world() == source && site == gate) sender.set(true);
            if (c.world() == target && site == marker) receiver.set(true);
            if (c.world() == target && site == BlockPos.offset(marker, Direction.DOWN)) {
                floor.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        CanisterTests.FORBID.set(new Vector3i(BlockPos.x(gate), BlockPos.y(gate), BlockPos.z(gate)));
        test.when(sender::get, 5 * source.getTps(), () -> test.later(source.getTps(), () -> {
            test.expect(sender.get() && !receiver.get() && drop.isValid(), "native source protection sees the logged-out owner");
            var protectedMarker = CompletableFuture.runAsync(() -> CanisterTests.FORBID.set(
                new Vector3i(BlockPos.x(marker), BlockPos.y(marker), BlockPos.z(marker))), target);
            test.when(protectedMarker::isDone, 5 * source.getTps(), () -> {
                CanisterTests.FORBID.remove();
                test.when(receiver::get, 5 * source.getTps(), () -> test.later(source.getTps(), () -> {
                    test.expect(receiver.get() && !floor.get() && drop.isValid(),
                        "a native marker veto holds the original stack in the source world");
                    target.execute(CanisterTests.FORBID::remove);
                    test.when(floor::get, 5 * source.getTps(), () -> {
                        denied.close();
                        test.expect(floor.get() && drop.isValid(), "a protected floor prevents an otherwise safe cargo landing");
                        transfer(drop, false, done);
                    });
                }));
            });
        }));
    }

    void run(Runnable done) {
        var seen = new AtomicBoolean();
        var sourceDenied = new AtomicBoolean();
        var blockSource = new AtomicBoolean(true);
        var denied = MachinePermissions.register(c -> {
            if (!c.action().equals(Accelerators.RIFT) || !owner.equals(c.builder())
                    || c.kind() != MachinePermissions.Kind.USE || !SAMPLE.equals(c.hand())) return MachinePermissions.Decision.PASS;
            long site = BlockPos.pack(c.x(), c.y(), c.z());
            if (c.world() == source && site == gate && blockSource.get()) {
                sourceDenied.set(true);
                return MachinePermissions.Decision.DENY;
            }
            if (c.world() == target && site == marker) {
                seen.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var drop = DroppedItems.spawn(source, feet(gate).add(0, .25, 0), new Vector3d(), SAMPLE);
        if (!test.expect(drop != null, "drop a tagged stack in the lone rift")) {
            denied.close();
            done.run();
            return;
        }
        test.when(sourceDenied::get, 5 * source.getTps(), () -> test.later(6, () -> {
            test.expect(sourceDenied.get() && !seen.get() && drop.isValid(),
                "a source claim prevents the original stack from reaching the far marker");
            blockSource.set(false);
            test.when(seen::get, 5 * source.getTps(), () -> {
                denied.close();
                test.expect(seen.get() && drop.isValid() && SAMPLE.equals(drop.getStore()
                    .getComponent(drop, ItemComponent.getComponentType()).getItemStack()), "a claim at the receiving marker refuses the original drop");
                transfer(drop, false, () -> animals(done));
            });
        }));
    }

    private void surround(String block) {
        for (var dir : Direction.ALL) if (dir.dy == 0) for (int dy = 0; dy < 2; dy++) {
            test.place(BlockPos.x(gate) + dir.dx, BlockPos.y(gate) + dy, BlockPos.z(gate) + dir.dz, block, Direction.UP);
        }
    }

    private void animals(Runnable done) {
        surround("Rock_Stone");
        var store = source.getEntityStore().getStore();
        var tame = NPCPlugin.get().spawnNPC(store, "Tamed_Chicken", null, feet(gate), new Rotation3f()).first();
        test.later(source.getTps(), () -> {
            test.expect(tame.isValid() && "Tamed_Chicken".equals(store.getComponent(tame, NPCComponent.getComponentType()).getRoleName()),
                "a tamed animal inside a lone rift stays in its original world");
            if (tame.isValid()) store.removeEntity(tame, RemoveReason.REMOVE);
            var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, feet(gate), new Rotation3f()).first();
            var npc = store.getComponent(bird, NPCComponent.getComponentType());
            var other = UUID.randomUUID();
            npc.addReservation(other);
            test.later(source.getTps(), () -> {
                test.expect(bird.isValid() && npc.isReservedBy(other), "respect another player's reservation on otherwise eligible wildlife");
                if (bird.isValid()) {
                    var healing = new HealthRegenState();
                    healing.setRegenEnabled(false);
                    store.putComponent(bird, HealthRegenState.getComponentType(), healing);
                    store.getComponent(bird, EntityStatMap.getComponentType()).setStatValue(DefaultEntityStatTypes.getHealth(), 17);
                    store.putComponent(bird, InventoryComponent.Hotbar.getComponentType(), new InventoryComponent.Hotbar((short) 3));
                    store.getComponent(bird, InventoryComponent.Hotbar.getComponentType()).getInventory().setItemStackForSlot((short) 2, SAMPLE, false);
                    npc.removeReservation(other);
                }
                var blocked = new AtomicBoolean();
                var approved = new AtomicBoolean();
                var veto = MachinePermissions.register(c -> {
                    if (!Accelerators.RIFT.equals(c.action()) || !"Chicken".equals(c.product())
                            || !owner.equals(c.builder()) || c.kind() != MachinePermissions.Kind.USE) {
                        return MachinePermissions.Decision.PASS;
                    }
                    if (c.world() == source) approved.set(true);
                    if (c.world() == target) {
                        blocked.set(true);
                        return MachinePermissions.Decision.DENY;
                    }
                    return MachinePermissions.Decision.PASS;
                });
                test.when(blocked::get, source.getTps() * 4, () -> {
                    veto.close();
                    test.expect(approved.get(), "the gate submits the unreserved wildlife for travel under its own operator");
                    test.expect(blocked.get() && bird.isValid(),
                        "a wildlife claim sees the owner and the role before the animal leaves");
                    transfer(bird, true, () -> {
                        surround("air");
                        done.run();
                    });
                });
            });
        });
    }

    // Native cross-world moves enqueue LOAD in the receiving world. Its item index can
    // be a tick behind its UUID table. Neither clock is tied to the source world's TPS.
    private record Receipt(boolean original, double distanceSquared, boolean intact, boolean indexed,
                           int nearby, int entities, int units) {}

    private record Lot(int entities, int units) {}

    private static Lot lot(World world) {
        int[] result = new int[2];
        world.getEntityStore().getStore().forEachChunk(ItemComponent.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var stack = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                if (!ItemStack.isEmpty(stack) && SAMPLE.getItemId().equals(stack.getItemId())
                        && Integer.valueOf(32).equals(stack.getFromMetadataOrNull("Lot", Codec.INTEGER))) {
                    result[0]++;
                    result[1] += stack.getQuantity();
                }
            }
        });
        return new Lot(result[0], result[1]);
    }

    private Receipt receipt(UUID id) {
        var arrival = target.getEntityStore().getRefFromUUID(id);
        if (arrival == null || !arrival.isValid()) return null;
        var peer = arrival.getStore();
        var body = peer.getComponent(arrival, TransformComponent.getComponentType());
        var identity = peer.getComponent(arrival, UUIDComponent.getComponentType());
        var item = peer.getComponent(arrival, ItemComponent.getComponentType());
        var nearby = DroppedItems.within(target, feet(marker).sub(1, 1, 1), feet(marker).add(1, 1, 1));
        var totals = lot(target);
        return new Receipt(identity != null && id.equals(identity.getUuid()),
            body == null ? Double.POSITIVE_INFINITY : body.getPosition().distanceSquared(feet(marker)),
            item != null && SAMPLE.equals(item.getItemStack()), nearby.contains(arrival), nearby.size(), totals.entities(), totals.units());
    }

    private void awaitStack(UUID id, long deadline, Runnable next) {
        var pending = CompletableFuture.supplyAsync(() -> receipt(id), target);
        int remaining = Math.max(1, (int) (deadline - source.getTick()));
        test.when(pending::isDone, remaining, () -> {
            boolean finished = pending.isDone() && !pending.isCompletedExceptionally();
            Receipt seen = finished ? pending.getNow(null) : null;
            if (finished && (seen == null || !seen.indexed()) && source.getTick() < deadline) {
                awaitStack(id, deadline, next);
                return;
            }
            if (test.expect(seen != null && seen.original(), "the original UUID is loaded in the receiving world " + target.getName())) {
                test.expect(seen.distanceSquared() <= 1, "the stack lands at its marker, squared distance " + seen.distanceSquared());
                test.expect(seen.intact(), "the arrival retains all seven dust and its Lot tag");
                test.expect(seen.indexed() && seen.nearby() == 1, "one original stack is indexed at the landing " + seen);
                test.expect(seen.entities() == 1 && seen.units() == SAMPLE.getQuantity(),
                    "the receiving world has exactly one copy of the tagged lot " + seen);
            }
            test.expect(lot(source).entities() == 0, "no duplicate tagged lot remains anywhere in the source world");
            var cleanup = CompletableFuture.runAsync(() -> {
                var arrival = target.getEntityStore().getRefFromUUID(id);
                if (arrival != null && arrival.isValid()) arrival.getStore().removeEntity(arrival, RemoveReason.REMOVE);
            }, target);
            test.when(cleanup::isDone, source.getTps() * 5, () -> {
                test.expect(cleanup.isDone() && !cleanup.isCompletedExceptionally(), "remove the inspected arrival on its world thread");
                next.run();
            });
        });
    }

    private void transfer(Ref<EntityStore> ref, boolean animal, Runnable next) {
        var store = source.getEntityStore().getStore();
        var identity = ref.isValid() ? store.getComponent(ref, UUIDComponent.getComponentType()) : null;
        if (!test.expect(identity != null, "the waiting " + (animal ? "creature" : "item") + " retains its original identity")) {
            if (ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
            next.run();
            return;
        }
        var id = identity.getUuid();
        test.when(() -> !ref.isValid(), source.getTps() * 5, () -> {
            test.expect(!ref.isValid() && source.getEntityStore().getRefFromUUID(id) == null,
                "the original " + (animal ? "animal" : "stack") + " leaves exactly once and is absent at the source");
            if (ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
            if (!animal) {
                awaitStack(id, source.getTick() + 5L * source.getTps(), next);
                return;
            }
            test.later(5, () -> {
                var result = CompletableFuture.supplyAsync(() -> {
                    var arrival = target.getEntityStore().getRefFromUUID(id);
                    if (arrival == null || !arrival.isValid()) return false;
                    try {
                        var peer = arrival.getStore();
                        var position = peer.getComponent(arrival, TransformComponent.getComponentType()).getPosition();
                        if (position.distanceSquared(feet(marker)) > 1) return false;
                        var npc = peer.getComponent(arrival, NPCComponent.getComponentType());
                        return "Chicken".equals(npc.getRoleName())
                            && (!npc.requiresLeashPosition() || npc.getLeashPoint().distanceSquared(feet(marker)) <= 1)
                            && peer.getComponent(arrival, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth()).get() == 17
                            && SAMPLE.equals(peer.getComponent(arrival, InventoryComponent.Hotbar.getComponentType()).getInventory().getItemStack((short) 2));
                    } finally {
                        arrival.getStore().removeEntity(arrival, RemoveReason.REMOVE);
                    }
                }, target);
                test.when(result::isDone, source.getTps() * 5, () -> {
                    test.expect(result.isDone() && !result.isCompletedExceptionally() && result.getNow(false),
                        "the same wild animal arrives with its UUID, health, inventory and a local roaming centre");
                    next.run();
                });
            });
        });
    }
}
