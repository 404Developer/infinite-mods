package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.mining.MiningBeam;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Two assembled lenses, kept idle until the shared visitor finishes the other physical tests. */
record LaserContactTests(SelfTest test, World world, int x, int y, int z) {
    private static final int STRAIGHT = 4;
    private static final int LOWER = 13;

    private static int height(int dx) { return dx == LOWER ? 2 : 3; }

    int schedule() {
        int ready = 3 * world.getTps() + 36;
        test.step(0, this::clear);
        test.step(6, this::place);
        test.step(14, () -> {
            for (int dx : new int[]{STRAIGHT, LOWER}) {
                put(dx, height(dx), 3, "Circuitry_Machine_Frame");
            }
        });
        test.step(ready, () -> {
            for (int dx : new int[]{STRAIGHT, LOWER}) {
                var machine = MiningMachines.at(world, x + dx, y + height(dx), z + 2);
                test.expect(Assemblies.idleState(world, x + dx, y + height(dx), z + 2) != null
                    && machine != null && machine.getAmount() == 0 && beam(dx) == null,
                    "the contact test lens at " + dx + " is assembled and dark without energy");
            }
        });
        return ready + 1;
    }

    private void clear() {
        for (int dx = 3; dx <= 20; dx++) {
            if (dx > 5 && dx < 12) {
                continue;
            }
            for (int dy = 5; dy >= 0; dy--) {
                for (int dz = 2; dz <= 27; dz++) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        put(dx, dy, dz, "air");
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String block) {
        test.place(x + dx, y + dy, z + dz, block, Direction.UP);
    }

    private void place() {
        for (int dx : new int[]{STRAIGHT, LOWER}) {
            put(dx, height(dx), 2, MiningMachines.LASER);
            // Each hit consumes its own target. Keep both beams live throughout the walk.
            for (int dz = 13; dz <= 26; dz++) put(dx, height(dx), dz, "Rock_Stone_Cobble");
        }
        for (int dx = 3; dx <= 5; dx++) put(dx, 2, 8, "Rock_Stone");
        put(STRAIGHT, 2, 27, "Rock_Stone");
        put(LOWER, 1, 7, "Rock_Stone");
        put(18, 1, 7, "Rock_Stone");
    }

    @Nullable
    private MiningBeam.Trace beam(int dx) {
        return MiningBeam.inspect(world, x + dx, y + height(dx), z + 2);
    }

    private void drain(int dx) {
        var machine = MiningMachines.at(world, x + dx, y + height(dx), z + 2);
        if (test.expect(machine != null && Assemblies.idleState(world, x + dx, y + height(dx), z + 2) != null,
                "the contact test lens at " + dx + " is still assembled")) {
            machine.setEnergy(0);
        }
    }

    /** Isolated half-second contact clock. Changing the live TPS must not change an already-paid wait. */
    void mixed(PretendPlayer player, Runnable next) {
        int rate = world.getTps();
        world.setTps(60);
        clear();
        place();
        test.later(6, () -> put(STRAIGHT, 3, 3, "Circuitry_Machine_Frame"));
        test.later(14, () -> test.when(() -> Assemblies.isReady(world, x + STRAIGHT, y + 3, z + 2),
            300, () -> {
                var ref = player.ref().getReference();
                var visit = new Visit(player, ref);
                if (visit.mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
                player.stand(x + STRAIGHT + 2.5, y + 3, z + 2.5);
                var head = MiningMachines.at(world, x + STRAIGHT, y + 3, z + 2);
                head.setEnergy(20_000);
                test.expect(QuarryWork.configure(world, x + STRAIGHT, y + 3, z + 2, player.ref(), QuarryWork.Action.START),
                    "start the mixed-rate contact beam");
                test.when(() -> beam(STRAIGHT) != null && !visit.body().hasSpawnProtection()
                        && ref.getStore().getComponent(ref, Invulnerable.getComponentType()) == null, 120, () -> {
                    visit.stats().maximizeStatValue(visit.health);
                    visit.beside(0);
                    test.when(() -> visit.lost() > 0, 60, () -> {
                        visit.checkLoss(5, "immediate contact at 60 TPS");
                        visit.mixed(0, 0, () -> {
                            drain(STRAIGHT);
                            player.stand(visit.position.x, visit.position.y, visit.position.z);
                            if (visit.body().getGameMode() != visit.mode) Player.setGameMode(ref, visit.mode, ref.getStore());
                            visit.stats().setStatValue(visit.health, visit.initial);
                            world.setTps(rate);
                            next.run();
                        });
                    });
                });
            }));
    }

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        var straight = MiningMachines.at(world, x + STRAIGHT, y + 3, z + 2);
        var second = MiningMachines.at(world, x + LOWER, y + 2, z + 2);
        if (!test.expect(straight != null && second != null && bounds != null && bounds.getBoundingBox() != null
                && stats != null && stats.get(DefaultEntityStatTypes.getHealth()) != null,
                "the visitor has a body and health for both Mining Laser tests")) {
            then.run();
            return;
        }
        var visit = new Visit(player, ref);
        var box = bounds.getBoundingBox();
        test.expect(box.min.x < -.1 && box.min.x > -.58 && box.max.x < .58,
            "both ends of the one-tick crossing clear the visitor's actual bounds");
        player.stand(x + 8.5, y + 3, z + 3.5);
        for (int dx : new int[]{STRAIGHT, LOWER}) {
            test.expect(QuarryWork.configure(world, x + dx, y + height(dx), z + 2, player.ref(), QuarryWork.Action.START),
                "the nearby owner starts the contact test laser at " + dx);
        }
        straight.setEnergy(straight.getCapacity());
        second.setEnergy(second.getCapacity());
        visit.start(-box.min.x, then);
    }

    private final class Visit {
        private final PretendPlayer player;
        private final Ref<EntityStore> ref;
        private final Store<EntityStore> store;
        private final int health = DefaultEntityStatTypes.getHealth();
        private final GameMode mode;
        private final Vector3d position;
        private final float initial;
        private boolean addedProtection;

        Visit(PretendPlayer player, Ref<EntityStore> ref) {
            this.player = player;
            this.ref = ref;
            store = ref.getStore();
            mode = body().getGameMode();
            position = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            initial = stats().get(health).get();
        }

        private Player body() {
            return store.getComponent(ref, Player.getComponentType());
        }

        private EntityStatMap stats() {
            return store.getComponent(ref, EntityStatMap.getComponentType());
        }

        private float lost() {
            var hp = stats().get(health);
            return hp.getMax() - hp.get();
        }

        private void mixed(int elapsed, int tick, Runnable then) {
            if (elapsed >= 120) {
                then.run();
                return;
            }
            int rate = switch (elapsed / 30) {
                case 0 -> 20;
                case 1 -> 60;
                case 2 -> 30;
                default -> tick % 3 == 0 ? 20 : tick % 3 == 1 ? 30 : 60;
            };
            world.setTps(rate);
            test.later(1, () -> {
                int time = elapsed + 60 / rate;
                checkLoss(time % 30 == 0 ? 5 : 0, "sustained beam at " + rate + " TPS · " + time + "/60 s");
                mixed(time, tick + 1, then);
            });
        }

        private void checkLoss(int expected, String label) {
            float lost = lost();
            boolean ok = Math.abs(lost - expected) < .01f;
            test.expect(ok, label + " (lost " + lost + " health)" + (ok ? "" : state()));
            stats().maximizeStatValue(health);
        }

        private String state() {
            var acknowledgments = player.ref().getTeleportAckTracker();
            return " mode=" + body().getGameMode() + " spawn=" + body().hasSpawnProtection()
                + " invulnerable=" + (store.getComponent(ref, Invulnerable.getComponentType()) != null)
                + " teleport=" + (store.getComponent(ref, Teleport.getComponentType()) != null)
                + " pending=" + (store.getComponent(ref, PendingTeleport.getComponentType()) != null)
                + " awaitingAck=" + (acknowledgments != null && !acknowledgments.isEmpty())
                + " at=" + store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
        }

        private void beside(double offset) {
            // Move on foot across the line. A teleport would invalidate the previous movement sample.
            store.getComponent(ref, TransformComponent.getComponentType())
                .setPosition(new Vector3d(x + STRAIGHT + .5 + offset, y + 3, z + 8.5));
        }

        void start(double reach, Runnable then) {
            if (mode != GameMode.Adventure) {
                Player.setGameMode(ref, GameMode.Adventure, store);
            }
            stats().maximizeStatValue(health);
            // Off both paths until the owner has left the controls.
            player.stand(x + 18.5, y + 2, z + 7.5);
            test.later(7, () -> {
                var direct = beam(STRAIGHT);
                var lower = beam(LOWER);
                test.expect(direct != null && !direct.quarry()
                        && direct.deposit() == BlockPos.pack(x + STRAIGHT, y + 3, z + 13)
                        && lower != null && !lower.quarry()
                        && lower.deposit() == BlockPos.pack(x + LOWER, y + 2, z + 13)
                        && lower.source().y < direct.source().y,
                    "both live traces end on the first physical block of the correct row");
                test.expect(body().getGameMode() == GameMode.Adventure && !body().hasSpawnProtection()
                        && store.getComponent(ref, Invulnerable.getComponentType()) == null,
                    "the Adventure visitor is vulnerable to ordinary environmental damage");
                boolean arrived = store.getComponent(ref, Teleport.getComponentType()) == null
                    && store.getComponent(ref, PendingTeleport.getComponentType()) == null;
                test.expect(arrived, "the visitor has finished teleporting before the walking checks"
                    + (arrived ? "" : state()));
                checkLoss(0, "standing clear of both beams is safe");
                player.stand(x + STRAIGHT + .5, y + 4, z + 10.5);
            });
            test.later(10, () -> {
                checkLoss(0, "a beam below the visitor's feet is safe");
                beside(reach + .09);
            });
            test.later(14, () -> {
                checkLoss(0, "the outer glow alone is safe");
                beside(reach - .04);
                contact(then);
            });
        }

        private void contact(Runnable then) {
            int half = Math.round(world.getTps() / 2f);
            test.later(2, () -> checkLoss(5, "the beam catches the edge of the visitor's body immediately"));
            test.later(half - 2, () -> checkLoss(0, "staying in the beam does not take health every tick"));
            test.later(half + 3, () -> {
                checkLoss(5, "continued contact costs another five after half a second");
                var lower = beam(LOWER);
                if (test.expect(lower != null, "the second ray is still active")) {
                    var middle = new Vector3d(lower.source()).lerp(lower.target(), .5);
                    player.stand(middle.x, y + 2, middle.z);
                } else {
                    beside(.6);
                }
            });
            test.later(2 * half - 2, () -> checkLoss(0, "a second lens respects the same player's cooldown"));
            test.later(2 * half + 3, () -> {
                checkLoss(5, "the lower ray hits a visitor standing a block lower");
                put(LOWER, 2, 5, "Circuitry_Machine_Frame");
            });
            test.later(3 * half + 6, () -> {
                var second = MiningMachines.at(world, x + LOWER, y + 2, z + 2);
                test.expect(beam(LOWER) == null && beam(STRAIGHT) != null && second != null
                        && (second.status() == MiningMachine.Status.BLOCKED || second.status() == MiningMachine.Status.PROTECTED) && second.getAmount() > 0,
                    "a protected frame stops only the obstructed ray");
                checkLoss(0, "no lingering damage beyond the cooldown after obstruction");
                player.stand(x + STRAIGHT + .5, y + 3, z + 27.5);
                crossing(half, then);
            });
        }

        private void crossing(int half, Runnable then) {
            test.later(4, () -> {
                checkLoss(0, "the visitor beyond the solid targets is safe");
                beside(.6);
            });
            test.later(7, () -> {
                checkLoss(0, "the visitor starts outside the straight ray");
                beside(-.6);
            });
            test.later(10, () -> {
                checkLoss(5, "one step across the ray registers even when both endpoints are clear");
                addedProtection = store.getComponent(ref, Invulnerable.getComponentType()) == null;
                if (addedProtection) {
                    store.addComponent(ref, Invulnerable.getComponentType(), Invulnerable.INSTANCE);
                }
                beside(0);
            });
            test.later(half + 15, () -> {
                test.expect(beam(STRAIGHT) != null && addedProtection && body().getGameMode() == GameMode.Adventure
                        && store.getComponent(ref, Invulnerable.getComponentType()) != null,
                    "the protected Adventure visitor remains in a live beam");
                checkLoss(0, "invulnerability is respected past the next damage interval");
                if (addedProtection) {
                    store.tryRemoveComponent(ref, Invulnerable.getComponentType());
                }
                Player.setGameMode(ref, GameMode.Creative, store);
            });
            test.later(2 * half + 20, () -> {
                test.expect(beam(STRAIGHT) != null && body().getGameMode() == GameMode.Creative,
                    "the visitor stays in a live beam in Creative");
                checkLoss(0, "Creative mode prevents laser contact damage");
                beside(.6);
                Player.setGameMode(ref, GameMode.Adventure, store);
                drain(STRAIGHT);
                drain(LOWER);
                restart(half, then);
            });
        }

        private void restart(int half, Runnable then) {
            test.later(5, () -> beside(0));
            test.later(half + 7, () -> {
                test.expect(beam(STRAIGHT) == null && body().getGameMode() == GameMode.Adventure,
                    "the drained lens is dark with the visitor back in Adventure");
                checkLoss(0, "walking through the former ray after power loss is safe");
                var port = EnergyLookup.find(world, x + STRAIGHT, y + 3, z + 2, Direction.EAST);
                int charge = MiningMachine.laserCost("Rock_Stone_Cobble");
                long added = port == null ? 0 : port.insert(charge, false);
                test.expect(added > 0 && added <= 1024, "the idle lens accepts a fresh charge up to its port limit");
                if (added < charge && port != null) test.later(1, () ->
                    test.expect(port.insert(charge - added, false) == charge - added, "the lens finishes charging for cobble"));
            });
            test.later(half + 12, () -> {
                test.expect(beam(STRAIGHT) != null, "the beam returns after recharging");
                checkLoss(5, "the same visitor is affected again when the beam returns");
                drain(STRAIGHT);
                player.stand(position.x, position.y, position.z);
                if (body().getGameMode() != mode) {
                    Player.setGameMode(ref, mode, store);
                }
                stats().setStatValue(health, initial);
            });
            test.later(half + 14, () -> {
                test.expect(beam(STRAIGHT) == null && beam(LOWER) == null,
                    "both contact test lenses are dark after the visitor leaves");
                then.run();
            });
        }
    }
}
