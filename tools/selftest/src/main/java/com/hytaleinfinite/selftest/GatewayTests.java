package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.accelerator.RiftLanding;
import com.hytaleinfinite.circuitry.accelerator.RiftTransit;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import java.util.concurrent.CompletableFuture;
import org.bson.BsonDocument;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.joml.Vector3d;

/** A real portal trigger and a real world change. Keep the deterministic fitting site away from the beam lanes. */
record GatewayTests(SelfTest test, World world, PretendPlayer player, int x, int y, int z, Runnable abort) {
    @SuppressWarnings("unchecked")
    private static final ComponentType<EntityStore, AugmentProfile> AUGMENTS =
        (ComponentType<EntityStore, AugmentProfile>) EntityStore.REGISTRY.getData().getComponentType("CircuitryAugments");

    private long home() { return BlockPos.pack(x, y, z); }

    private void fit() {
        var state = BsonDocument.parse("{Implants:['gate','large','tiny','reach'], Paused:['tiny']}");
        state.append("Home", new BsonInt64(home())).append("HomeWorld", new BsonString(world.getWorldConfig().getUuid().toString()));
        var actor = player.ref().getReference();
        actor.getStore().putComponent(actor, AUGMENTS, AugmentProfile.CODEC.decode(state, new ExtraInfo()));
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private Vector3d feet() {
        var actor = player.ref().getReference();
        return actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition();
    }

    private boolean arrived() { return feet().distanceSquared(x + .5, y, z + .5) < .05; }

    void run(long gate, Runnable done) {
        var previous = Augmentations.profile(player.ref()).clone();
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) put(dx, -1, dz, "Rock_Stone");
        player.stand(x - 2.5, y, z - 7.5);
        fit();
        test.later(world.getTps(), () -> {
            var ref = player.ref().getReference();
            var shape = RiftLanding.traveller(ref);
            test.expect(shape.max().y >= 3.7 && shape.max().x > .5, "Colossus requires more than one cell across and three high");
            var states = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
            var saved = states.getMovementStates();
            var custom = new MovementStates();
            custom.passenger = true;
            states.setMovementStates(custom);
            test.expect(!RiftTransit.available(ref), "a passenger cannot start a Gateway or rift transfer");
            custom.passenger = false;
            custom.gliding = true;
            states.setMovementStates(custom);
            test.expect(!RiftTransit.available(ref), "a glider cannot start a transfer");
            states.setMovementStates(saved);
            put(0, 0, 0, "Deco_Fire");
            check(shape, "fire at the traveller's feet makes an otherwise clear landing unsafe", () -> {
                put(0, 0, 0, "air");
                put(0, 3, 0, "Rock_Stone");
                check(shape, "a roof inside the enlarged head space stops Gateway", () -> {
                    put(0, 3, 0, "air");
                    put(-1, -1, 0, "air");
                    check(shape, "a missing outer support stops Gateway", () -> {
                        put(-1, -1, 0, "Rock_Stone");
                        claims(shape, () -> local(gate, previous, done));
                    });
                });
            });
        });
    }

    private void check(RiftLanding shape, String message, Runnable next) {
        var landing = shape.gateway(world, home(), player.ref().getUuid());
        test.when(landing::isDone, 6 * world.getTps(), () -> {
            test.expect(landing.isDone() && !landing.isCompletedExceptionally() && landing.getNow(null) == null, message);
            next.run();
        });
    }

    private void claims(RiftLanding shape, Runnable next) {
        boolean[] seen = {false, false};
        var registration = MachinePermissions.register(c -> {
            if (c.world() == world && "Gateway".equals(c.product()) && c.kind() == MachinePermissions.Kind.USE
                    && c.x() == x + 1 && c.z() == z + 1 && player.ref().getUuid().equals(c.builder())) {
                if (c.y() == y - 1) seen[0] = true;
                if (c.y() == y + 3) {
                    seen[1] = true;
                    return Decision.DENY;
                }
            }
            return Decision.PASS;
        });
        check(shape, "a denied top corner blocks the whole landing", () -> {
            registration.close();
            test.expect(seen[0] && seen[1], "claims see every occupied level from support through the upper corner");
            next.run();
        });
    }

    private void open() {
        var ref = player.ref().getReference();
        ref.getStore().getComponent(ref, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(1, 0, .001));
        player.forgetMessages();
        CommandManager.get().handleCommand(player.ref(), "augment gate");
    }

    private boolean prompt() { return player.messages().stream().anyMatch(line -> line.contains("Step into the gateway")); }

    private void local(long gate, AugmentProfile previous, Runnable done) {
        open();
        test.when(this::prompt, 4 * world.getTps(), () -> {
            test.expect(prompt(), "an enlarged wearer opens Gateway with the normal command");
            player.stand(x + 3.5, y, z - 7.5);
            test.when(this::arrived, 3 * world.getTps(), () -> {
                test.expect(arrived(), "a full-size Colossus returns to a clear supported landing");
                // Keep the real profile's original size. Replacing it mid-effect misidentifies Colossus as natural.
                CommandManager.get().handleCommand(player.ref(), "augment combine-tiny");
                test.later(world.getTps(), () -> cross(gate, previous, done));
            });
        });
    }

    /** The command stops at obstacles. Only aim six blocks ahead where the simulated
     * visitor can actually stand at that distance, even over a forest or a cliff. */
    private Vector3d clearLane(World peer) {
        var origin = new Vector3d(feet()).add(0, 12, 0);
        int left = (int) Math.floor(origin.x), row = (int) Math.floor(origin.z);
        search:
        for (int rise = 0; rise < 32; rise++, origin.y++) {
            int bottom = (int) Math.floor(origin.y);
            for (int dx = 0; dx <= 6; dx++) {
                for (int dy = -1; dy <= 3; dy++) {
                    if (Blocks.type(peer, left + dx, bottom + dy, row) != BlockType.EMPTY
                            || Fluids.level(peer, left + dx, bottom + dy, row) != 0) continue search;
                }
            }
            return origin;
        }
        throw new IllegalStateException("No open Gateway test lane above the Astral landing");
    }

    private void cross(long gate, AugmentProfile previous, Runnable done) {
        var wearer = player.ref().getReference();
        var scale = wearer.getStore().getComponent(wearer, EntityScaleComponent.getComponentType());
        test.expect(scale != null && scale.getScale() == .25f, "combine Micro with Colossus before the realm crossing");
        var peer = Universe.get().getWorld("Circuitry_Astral");
        player.nextWorld();
        player.stand(BlockPos.x(gate) + .5, BlockPos.y(gate), BlockPos.z(gate) + .5);
        test.when(() -> player.arrived(peer.getWorldConfig().getUuid()), 30 * world.getTps(), () -> {
            if (!test.expect(player.arrived(peer.getWorldConfig().getUuid()), "a combined Micro and Colossus wearer reaches Star Heights")) {
                abort.run();
                return;
            }
            test.later(3 * world.getTps(), () -> {
                var prepared = CompletableFuture.supplyAsync(() -> {
                    var origin = clearLane(peer);
                    player.stand(origin.x, origin.y, origin.z);
                    open();
                    // The tiny wearer's feet can pass beneath an aperture centred on the server eye ray.
                    var actor = player.ref().getReference();
                    var look = TargetUtil.getLook(actor, actor.getStore());
                    return new Vector3d(look.getPosition()).fma(6, look.getDirection());
                }, peer);
                test.when(() -> prepared.isCompletedExceptionally() || prepared.isDone() && prompt(), 8 * world.getTps(), () -> {
                    if (!test.expect(prepared.isDone() && !prepared.isCompletedExceptionally() && prompt(),
                            prepared.isCompletedExceptionally() ? "Gateway test setup failed " + prepared.exceptionNow()
                                : "open Gateway to the original world while both size switches are on")) {
                        abort.run();
                        return;
                    }
                    var centre = prepared.getNow(null);
                    player.nextWorld();
                    peer.execute(() -> player.stand(centre.x, centre.y - .2, centre.z));
                    test.when(() -> player.arrived(world.getWorldConfig().getUuid()), 25 * world.getTps(), () -> {
                        if (!test.expect(player.arrived(world.getWorldConfig().getUuid()) && arrived(),
                                "Gateway returns a combined-size wearer across worlds to the correct fitting site")) {
                            abort.run();
                            return;
                        }
                        CommandManager.get().handleCommand(player.ref(), "augment large");
                        CommandManager.get().handleCommand(player.ref(), "augment tiny");
                        test.later(world.getTps(), () -> {
                            var actor = player.ref().getReference();
                            var natural = actor.getStore().getComponent(actor, EntityScaleComponent.getComponentType());
                            var shape = RiftLanding.traveller(actor);
                            test.expect((natural == null || natural.getScale() == 1) && shape.max().x < .5 && shape.max().y < 2,
                                "reset both switches and fit a one-block landing before the next gate, got " + shape);
                            actor.getStore().putComponent(actor, AUGMENTS, previous);
                            for (int dx = -1; dx <= 1; dx++)
                                for (int dz = -1; dz <= 1; dz++) put(dx, -1, dz, "air");
                            test.later(world.getTps(), done);
                        });
                    });
                });
            });
        });
    }
}
