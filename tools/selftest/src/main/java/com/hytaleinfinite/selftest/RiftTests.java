package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldRift;
import com.hytaleinfinite.circuitry.accelerator.RiftLanding;
import com.hytaleinfinite.circuitry.accelerator.RiftTransit;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.augmentation.ReachActions;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.BsonDocument;
import org.bson.BsonString;

/** Exercise both directions with the real cross-world player handshake. */
record RiftTests(SelfTest test, World source, PretendPlayer player, Runnable finish) {
    private static final short SLOT = 4;
    private static final ItemStack CARGO = new ItemStack("Circuitry_Carbon_Dust", 13);

    void visit(long gate, boolean astral, Runnable next) {
        String name = astral ? "Circuitry_Astral" : "Circuitry_Thermal";
        var rift = Accelerators.rift(source, gate);
        if (!test.expect(rift != null && !rift.linked() && rift.astral() == astral && Universe.get().getWorld(name) == null,
                "one collision opens an unpaired " + name + " gate without starting an empty world")) {
            finish.run();
            return;
        }
        if (astral) {
            RiftCargoTests.closed(test, source, gate, name, () -> enter(gate, name, false, next));
            return;
        }
        int x = BlockPos.x(gate), y = BlockPos.y(gate), z = BlockPos.z(gate);
        test.place(x + 1, y, z, "Signals_Constant", Direction.UP);
        test.later(10, () -> {
            player.stand(x + .5, y, z + .5);
            test.later(12, () -> {
                test.expect(SignalInputs.level(source, x, y, z) > 0 && Universe.get().getWorld(name) == null
                    && source.getWorldConfig().getUuid().equals(player.ref().getWorldUuid()), "a signal disables a lone gate before terrain generation");
                var refused = new AtomicBoolean();
                var user = player.ref().getUuid();
                var claim = MachinePermissions.register(c -> {
                    if (c.world() == source && c.kind() == MachinePermissions.Kind.USE && Accelerators.RIFT.equals(c.action())
                            && user.equals(c.builder()) && BlockPos.pack(c.x(), c.y(), c.z()) == gate) {
                        refused.set(true);
                        return MachinePermissions.Decision.DENY;
                    }
                    return MachinePermissions.Decision.PASS;
                });
                test.place(x + 1, y, z, "air", Direction.UP);
                test.when(refused::get, 4 * source.getTps(), () -> {
                    claim.close();
                    test.expect(refused.get() && Universe.get().getWorld(name) == null,
                        "a player use claim prevents realm creation");
                    enter(gate, name, true, next);
                });
            });
        });
    }

    void revisit(long gate, Runnable next) {
        var universe = Universe.get();
        var name = "Circuitry_Thermal";
        var peer = universe.getWorld(name);
        if (!test.expect(peer != null && peer.getPlayerCount() == 0 && !peer.getWorldConfig().isDeleteOnRemove(),
                "the empty Thermal destination is persistent")) {
            finish.run();
            return;
        }
        var id = peer.getWorldConfig().getUuid();
        long seed = peer.getWorldConfig().getSeed();
        var unloaded = universe.removeWorldAsync(name);
        test.when(unloaded::isDone, source.getTps() * 30, () -> {
            if (!test.expect(Boolean.TRUE.equals(unloaded.getNow(false)) && universe.getWorld(id) == null
                    && universe.isWorldLoadable(name), "save and unload an empty destination")) {
                finish.run();
                return;
            }
            RiftCargoTests.closed(test, source, gate, name, () -> enter(gate, name, false, () -> {
                var reopened = universe.getWorld(id);
                test.expect(reopened != null && reopened != peer && reopened.getWorldConfig().getSeed() == seed,
                    "a second visit reopens the same saved world");
                next.run();
            }));
        });
    }

    void another(long first, long second, Runnable next) {
        var a = Accelerators.rift(source, first);
        var b = Accelerators.rift(source, second);
        if (!test.expect(a != null && b != null && !a.local() && !b.local() && a.astral() == b.astral()
                && a.cargoMarker(source, first) != null && b.cargoMarker(source, second) == null,
                "another portal to the same realm starts independently and has no borrowed cargo permission")) {
            next.run();
            return;
        }
        var original = a.cargoMarker(source, first);
        var realm = a.astral() ? "Circuitry_Astral" : "Circuitry_Thermal";
        player.stand(BlockPos.x(first) + 7.5, BlockPos.y(first), BlockPos.z(first) + 4.5);
        RiftCargoTests.unarmed(test, source, second, () -> enter(second, realm, false, () -> {
            test.expect(original.equals(a.cargoMarker(source, first)) && b.cargoMarker(source, second) != null
                    && !a.linked() && !b.linked(), "two independent freight routes remain available after returning from " + realm);
            next.run();
        }));
    }

    void escape(long gate, Runnable next) {
        var peer = Universe.get().getWorld("Circuitry_Astral");
        var id = peer.getWorldConfig().getUuid();
        var home = source.getWorldConfig().getUuid();
        player.nextWorld();
        player.stand(BlockPos.x(gate) + .5, BlockPos.y(gate), BlockPos.z(gate) + .5);
        test.when(() -> player.arrived(id), 20 * source.getTps(), () -> {
            if (!test.expect(player.arrived(id), "visit the Astral portal before its removal")) {
                finish.run();
                return;
            }
            test.place(BlockPos.x(gate), BlockPos.y(gate), BlockPos.z(gate), "air", Direction.UP);
            test.later(3 * source.getTps(), () -> {
                player.nextWorld();
                CommandManager.get().handleCommand(player.ref(), "fieldrift");
                test.when(() -> player.arrived(home), 25 * source.getTps(), () -> {
                    test.expect(player.arrived(home) && Accelerators.rift(source, gate) == null,
                        "a removed portal leaves a safe escape to the original world's spawn via /fieldrift");
                    // Let the server finish the native PlayerReady callbacks before disconnecting.
                    test.later(12, () -> {
                        var ref = player.ref() == null ? null : player.ref().getReference();
                        test.expect(ref != null && ref.isValid() && ref.getStore() == source.getEntityStore().getStore(),
                            "the returned traveller is active in the original world");
                        next.run();
                    });
                });
            });
        });
    }

    void offline(long gate) {
        var rift = Accelerators.rift(source, gate);
        var marker = rift == null ? null : rift.cargoMarker(source, gate);
        if (!test.expect(marker != null, "removing the first Astral portal preserves the second portal's cargo marker")) {
            finish.run();
            return;
        }
        var peer = Universe.get().getWorld("Circuitry_Astral");
        var owner = player.ref().getUuid();
        Universe.get().removePlayer(player.ref());
        test.when(() -> player.ref() == null, source.getTps() * 5, () -> {
            test.expect(player.ref() == null, "the gate owner has logged out of the server");
            dispatch(test, source, peer, gate, marker, owner, finish);
        });
    }

    /** The first server used the default test operator and left the second Astral gate open. */
    static void resume(SelfTest test, World source, long gate, Runnable finish) {
        var ready = PeerWorld.prepare(source, BlockPos.x(gate), BlockPos.y(gate), BlockPos.z(gate),
            () -> source.getPlayerCount() == 0);
        // The section future can finish one tick before its block entities are attached.
        test.when(() -> ready.isDone() && Universe.get().getWorld("Circuitry_Astral") != null
                && Accelerators.rift(source, gate) != null, 20 * source.getTps(), () -> {
            var rift = Accelerators.rift(source, gate);
            var marker = rift == null ? null : rift.cargoMarker(source, gate);
            var peer = Universe.get().getWorld("Circuitry_Astral");
            if (!test.expect(ready.isDone() && !ready.isCompletedExceptionally() && ready.getNow(false)
                    && peer != null && marker != null && rift.astral() && !rift.local(),
                    "the original entrance keeps its own freight destination across a server restart"
                        + " at " + BlockPos.toString(gate) + " rift " + rift + " marker " + marker + " realm " + peer)) {
                finish.run();
                return;
            }
            // The collapsed first Thermal gate is 21 blocks north of the final Astral entrance.
            RiftGrowthTests.resume(test, source, BlockPos.offset(gate, 0, 0, -21),
                () -> dispatch(test, source, peer, gate, marker, new UUID(0, 1), finish));
        });
    }

    private static void dispatch(SelfTest test, World source, World peer, long gate, long marker, UUID owner, Runnable finish) {
        var ready = pin(peer, marker);
        test.when(ready::isDone, source.getTps() * 8, () -> {
            if (!test.expect(ready.isDone() && !ready.isCompletedExceptionally() && ready.getNow(false),
                    "the Astral destination is loaded without a player")) {
                finish.run();
                return;
            }
            var dispatch = new RiftCargoTests(test, source, peer, gate, marker, owner);
            dispatch.guarded(() -> dispatch.run(() -> {
                test.expect(Universe.get().getPlayer(owner) == null, "native permission checks keep the owner offline");
                finish.run();
            }));
        });
    }

    /** The floor and headroom can straddle a section boundary on generated terrain. */
    private static CompletableFuture<Boolean> pin(World peer, long marker) {
        int x = BlockPos.x(marker), y = BlockPos.y(marker), z = BlockPos.z(marker);
        var floor = PeerWorld.prepare(peer, x, y - 1, z, () -> peer.getPlayerCount() == 0);
        if (Math.floorDiv(y - 1, ChunkUtil.SIZE) == Math.floorDiv(y + 2, ChunkUtil.SIZE)) return floor;
        var ceiling = PeerWorld.prepare(peer, x, y + 2, z, () -> peer.getPlayerCount() == 0);
        return floor.thenCombine(ceiling, (a, b) -> a && b);
    }

    /** Start each world with a real placement above the visitor's eye, before its clock catches up. */
    private boolean reach(World world) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var feet = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
        int x = (int) Math.floor(feet.x), y = (int) Math.floor(feet.y), z = (int) Math.floor(feet.z);
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var facing = new Rotation3f(head.getRotation());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var active = hotbar.getActiveSlot();
        if (!Augmentations.active(player.ref(), Implant.REACH)) return false;
        // A safe exit can be under a tree. Give the test a clear sight line to its backing
        // block without requiring seven empty cells above every real landing.
        var lane = new BlockType[6];
        for (int i = 0; i < lane.length; i++) {
            lane[i] = Blocks.type(world, x, y + 2 + i, z);
            if (lane[i] == null || lane[i] != BlockType.EMPTY && !lane[i].getId().startsWith("Plant_")) return false;
        }
        if (active < 0) hotbar.setActiveSlot((byte) 0, ref, store);
        short slot = hotbar.getActiveSlot();
        var bar = hotbar.getInventory();
        var previous = bar.getItemStack(slot);
        try {
            for (int i = 0; i < lane.length - 1; i++) {
                if (lane[i] != BlockType.EMPTY && !Blocks.place(world, x, y + 2 + i, z, "air", Direction.UP)) return false;
            }
            if (!Blocks.place(world, x, y + 7, z, "Rock_Stone", Direction.UP)) return false;
            head.setRotation(Rotation3f.lookAt(.001, 1, .001));
            bar.setItemStackForSlot(slot, new ItemStack("Wood_Hardwood_Planks", 2), false);
            return ReachActions.activate(world, player.ref(), true)
                && "Wood_Hardwood_Planks".equals(Blocks.type(world, x, y + 6, z).getId()) && bar.getItemStack(slot).getQuantity() == 1;
        } finally {
            head.setRotation(facing);
            bar.setItemStackForSlot(slot, previous, false);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            for (int i = 0; i < lane.length; i++) {
                if (Blocks.type(world, x, y + 2 + i, z) != lane[i]) {
                    Blocks.place(world, x, y + 2 + i, z, lane[i].getId(), Direction.UP);
                }
            }
        }
    }

    private void enter(long gate, String name, boolean obstruct, Runnable next) {
        var ref = player.ref().getReference();
        if (obstruct) {
            @SuppressWarnings("unchecked")
            var type = (ComponentType<EntityStore, AugmentProfile>) EntityStore.REGISTRY.getData().getComponentType("CircuitryAugments");
            var profile = AugmentProfile.CODEC.decode(BsonDocument.parse("{Implants:['reach']}"), new ExtraInfo());
            ref.getStore().putComponent(ref, type, profile);
            test.expect(reach(source), "use a fitted Reach implant just before crossing");
        }
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
        var previous = bar.getItemStack(SLOT);
        bar.setItemStackForSlot(SLOT, CARGO, false);
        if (obstruct) {
            // Only the initial Thermal landing is denied. A crossing must not try a nearby
            // unclaimed cell instead. Remove the veto after the refusal reaches the traveller.
            player.forgetMessages();
            var actor = player.ref().getUuid();
            var denied = new AtomicBoolean();
            var claim = MachinePermissions.register(c -> name.equals(c.world().getName()) && actor.equals(c.builder())
                && c.kind() == MachinePermissions.Kind.USE && Accelerators.RIFT.equals(c.action())
                && "Travel".equals(c.product()) && denied.compareAndSet(false, true)
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            test.when(() -> player.messages().stream().anyMatch(message -> message.contains("no safe landing")),
                    50 * source.getTps(), () -> {
                claim.close();
                test.expect(denied.get() && source.getWorldConfig().getUuid().equals(player.ref().getWorldUuid())
                        && player.messages().stream().anyMatch(message -> message.contains("no safe landing"))
                        && CARGO.equals(bar.getItemStack(SLOT)) && Accelerators.rift(source, gate).cargoMarker(source, gate) == null,
                    "a refused destination stops the crossing without redirecting the player, losing cargo or arming freight");
            });
        }
        player.nextWorld();
        player.stand(BlockPos.x(gate) + .5, BlockPos.y(gate), BlockPos.z(gate) + .5);
        test.when(() -> {
            var peer = Universe.get().getWorld(name);
            return peer != null && player.arrived(peer.getWorldConfig().getUuid());
        }, 75 * source.getTps(), () -> {
            var peer = Universe.get().getWorld(name);
            if (!test.expect(peer != null && peer != source && player.arrived(peer.getWorldConfig().getUuid()),
                    "one collision transfers the operator to " + name)) {
                finish.run();
                return;
            }
            test.later(15, () -> inspect(peer, gate, previous, obstruct, next));
        });
    }

    private void inspect(World peer, long gate, ItemStack previous, boolean obstruct, Runnable next) {
        var marker = CompletableFuture.supplyAsync(() -> {
            var ref = player.ref().getReference();
            if (ref == null || ref.getStore() != peer.getEntityStore().getStore()) return null;
            var trail = RiftTransit.of(ref);
            var at = trail == null ? null : trail.marker(peer);
            if (at == null || !at.equals(RiftTransit.CODEC.decode(RiftTransit.CODEC.encode(trail, new ExtraInfo()),
                    new ExtraInfo()).marker(peer))) return null;
            int x = BlockPos.x(at), y = BlockPos.y(at), z = BlockPos.z(at);
            var store = ref.getStore();
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body.getPosition().distanceSquared(x + .5, y, z + .5) > .1
                    || !CARGO.equals(store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory().getItemStack(SLOT))
                    || !Blocks.isClear(Blocks.type(peer, x, y, z)) || !Blocks.isClear(Blocks.type(peer, x, y + 1, z))
                    || Blocks.isClear(Blocks.type(peer, x, y - 1, z)) || Fluids.level(peer, x, y, z) > 0) return null;
            boolean reached = reach(peer);
            source.execute(() -> test.expect(reached, "Reach still works on arrival in " + peer.getName()));
            // Terrain five blocks east can be solid even when the marker itself is clear.
            // Wait outside pickup range on a dry, supported cell with room for this player.
            if (!stepClear(peer, RiftLanding.traveller(ref), x, y, z)) return null;
            return at;
        }, peer);
        test.when(marker::isDone, source.getTps() * 10, () -> {
            if (!test.expect(marker.isDone() && !marker.isCompletedExceptionally() && marker.getNow(null) != null,
                    "arrive on dry ground in " + peer.getName() + " with the same stack and a persistent personal return marker")) {
                finish.run();
                return;
            }
            long at = marker.getNow(null);
            Runnable more = obstruct ? () -> unattended(peer, gate, at, next) : next;
            Runnable returnTrip = () -> returnTrip(peer, gate, previous, obstruct, more, at);
            if (obstruct || Accelerators.rift(source, gate).astral())
                new RiftCargoTests(test, source, peer, gate, at, player.ref().getUuid()).run(returnTrip);
            else returnTrip.run();
        });
    }

    private boolean stepClear(World peer, RiftLanding shape, int x, int y, int z) {
        for (int r = 5; r <= 10; r++) {
            for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3, 4, -4}) {
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    var feet = shape.loaded(peer, x + dx, y + dy, z + dz);
                    if (feet != null) {
                        player.stand(feet.x, feet.y, feet.z);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void unattended(World peer, long gate, long marker, Runnable next) {
        var live = Accelerators.rift(source, gate);
        var data = FieldRift.CODEC.encode(live, new ExtraInfo()).asDocument();
        var restored = FieldRift.CODEC.decode(data, new ExtraInfo());
        test.expect(Long.valueOf(marker).equals(restored.cargoMarker(source, gate))
                && restored.cargoMarker(source, gate + 1) == null && restored.cargoMarker(peer, gate) == null,
            "a saved freight route remains bound to its original world and entrance");
        data.put("Owner", new BsonString(UUID.randomUUID().toString()));
        test.expect(FieldRift.CODEC.decode(data, new ExtraInfo()).cargoMarker(source, gate) == null,
            "a different owner cannot resume another operator's saved freight permission");
        // Keep the operator outside this test chicken's attention radius. Active NPC references must stay local.
        player.stand(BlockPos.x(gate) + 64.5, BlockPos.y(gate), BlockPos.z(gate) + 32.5);
        var ready = pin(peer, marker);
        test.when(ready::isDone, source.getTps() * 5, () -> {
            if (!test.expect(ready.isDone() && !ready.isCompletedExceptionally() && ready.getNow(false)
                    && source.getWorldConfig().getUuid().equals(player.ref().getWorldUuid()),
                    "keep the destination loaded with the gate owner back at home")) {
                next.run();
                return;
            }
            new RiftCargoTests(test, source, peer, gate, marker, player.ref().getUuid()).run(next);
        });
    }

    private void returnTrip(World peer, long gate, ItemStack previous, boolean obstruct, Runnable next, long at) {
        player.forgetMessages();
        CommandManager.get().handleCommand(player.ref(), "fieldrift");
        test.later(source.getTps() * 3, () -> {
            test.expect(player.messages().stream().anyMatch(text -> text.contains(BlockPos.toString(at))),
                "the traveller can find the return marker with /fieldrift");
            if (obstruct) test.place(BlockPos.x(gate), BlockPos.y(gate) + 1, BlockPos.z(gate) - 1, "Rock_Stone", Direction.UP);
            player.nextWorld();
            peer.execute(() -> {
                var ref = player.ref().getReference();
                boolean ready = ref != null && ref.isValid() && ref.getStore() == peer.getEntityStore().getStore()
                    && RiftTransit.available(ref);
                source.execute(() -> test.expect(ready, "the traveller is alive and free to return from " + peer.getName()));
                if (ready) player.stand(BlockPos.x(at) + .5, BlockPos.y(at), BlockPos.z(at) + .5);
            });
            if (obstruct) test.when(() -> player.messages().stream().anyMatch(text -> text.contains("no safe landing")),
                    source.getTps() * 4, () -> {
                test.expect(peer.getWorldConfig().getUuid().equals(player.ref().getWorldUuid())
                        && player.messages().stream().anyMatch(text -> text.contains("no safe landing")),
                    "refuse a cross-world return with blocked head space");
                test.place(BlockPos.x(gate), BlockPos.y(gate) + 1, BlockPos.z(gate) - 1, "air", Direction.UP);
            });
            returned(peer, gate, previous, next);
        });
    }

    private void returned(World peer, long gate, ItemStack previous, Runnable next) {
        var home = source.getWorldConfig().getUuid();
        test.when(() -> player.arrived(home), source.getTps() * 25, () -> {
            boolean arrived = player.arrived(home);
            if (!test.expect(arrived, "re-enter the marker to return from " + peer.getName()
                    + (arrived ? "" : " via " + BlockPos.toString(gate) + " · " + player.messages()))) {
                finish.run();
                return;
            }
            var ref = player.ref().getReference();
            var store = ref.getStore();
            var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
            var feet = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
            test.expect(CARGO.equals(bar.getItemStack(SLOT)) && feet.distanceSquared(BlockPos.x(gate) + .5,
                BlockPos.y(gate), BlockPos.z(gate) - .5) < .1, "return beside the source portal without item loss");
            bar.setItemStackForSlot(SLOT, previous, false);
            test.later(source.getTps() * 3, next);
        });
    }
}
