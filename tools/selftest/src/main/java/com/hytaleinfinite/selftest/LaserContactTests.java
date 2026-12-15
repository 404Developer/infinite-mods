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
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningBeam;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Two assembled lenses, kept idle until the shared visitor finishes the other physical tests. */
record LaserContactTests(SelfTest test, World world, int x, int y, int z) {
    private static final int STRAIGHT = 4;
    private static final int PLOT = 13;

    int schedule() {
        int ready = 3 * world.getTps() + 36;
        test.step(0, this::clear);
        test.step(6, this::place);
        test.step(14, () -> {
            for (int dx : new int[]{STRAIGHT, PLOT}) {
                put(dx, 3, 2, "Circuitry_Machine_Frame");
            }
        });
        test.step(ready, () -> {
            for (int dx : new int[]{STRAIGHT, PLOT}) {
                var machine = MiningMachines.at(world, x + dx, y + 3, z + 3);
                test.expect(Assemblies.idleState(world, x + dx, y + 3, z + 3) != null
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
                for (int dz = 2; dz <= 15; dz++) {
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
        put(STRAIGHT, 3, 3, MiningMachines.LASER);
        put(STRAIGHT, 3, 13, "Circuitry_Resource_Node_Iron");
        for (int dx = 3; dx <= 5; dx++) {
            put(dx, 2, 8, "Rock_Stone");
        }
        put(STRAIGHT, 2, 15, "Rock_Stone");
        put(PLOT, 3, 3, MiningMachines.LASER);
        for (int dx = 12; dx <= 20; dx++) {
            for (int dz = 4; dz <= 13; dz++) {
                if (dx == 12 || dx == 20 || dz == 4 || dz == 13) {
                    put(dx, 3, dz, WorkArea.MARKER);
                }
            }
        }
        put(19, 2, 12, "Circuitry_Resource_Node_Copper");
        put(16, 1, 7, "Rock_Stone");
        put(16, 1, 8, "Rock_Stone");
        put(18, 1, 7, "Rock_Stone");
    }

    @Nullable
    private MiningBeam.Trace beam(int dx) {
        return MiningBeam.inspect(world, x + dx, y + 3, z + 3);
    }

    private void drain(int dx) {
        var machine = MiningMachines.at(world, x + dx, y + 3, z + 3);
        if (test.expect(machine != null && Assemblies.idleState(world, x + dx, y + 3, z + 3) != null,
                "the contact test lens at " + dx + " is still assembled")) {
            machine.setEnergy(0);
        }
    }

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        var straight = MiningMachines.at(world, x + STRAIGHT, y + 3, z + 3);
        var plot = MiningMachines.at(world, x + PLOT, y + 3, z + 3);
        if (!test.expect(straight != null && plot != null && bounds != null && bounds.getBoundingBox() != null
                && stats != null && stats.get(DefaultEntityStatTypes.getHealth()) != null,
                "the visitor has a body and health for both Mining Laser tests")) {
            then.run();
            return;
        }
        var visit = new Visit(player, ref);
        var box = bounds.getBoundingBox();
        test.expect(box.min.x < -.1 && box.min.x > -.58 && box.max.x < .58,
            "both ends of the one-tick crossing clear the visitor's actual bounds");
        straight.setEnergy(straight.getCapacity());
        plot.setEnergy(plot.getCapacity());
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

        private void checkLoss(int expected, String label) {
            var hp = stats().get(health);
            float lost = hp.getMax() - hp.get();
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
            // Inside the plot ray's bounding rectangle, well clear of its diagonal.
            player.stand(x + 18.5, y + 2, z + 7.5);
            test.later(7, () -> {
                var direct = beam(STRAIGHT);
                var diagonal = beam(PLOT);
                test.expect(direct != null && !direct.quarry()
                        && direct.deposit() == BlockPos.pack(x + STRAIGHT, y + 3, z + 13)
                        && diagonal != null && diagonal.quarry()
                        && diagonal.deposit() == BlockPos.pack(x + 19, y + 2, z + 12)
                        && diagonal.target().y < diagonal.source().y && diagonal.target().x > diagonal.source().x + 5,
                    "both live traces end on the intended deposits, one across and down into the plot");
                test.expect(body().getGameMode() == GameMode.Adventure && !body().hasSpawnProtection()
                        && store.getComponent(ref, Invulnerable.getComponentType()) == null,
                    "the Adventure visitor is vulnerable to ordinary environmental damage");
                boolean arrived = store.getComponent(ref, Teleport.getComponentType()) == null
                    && store.getComponent(ref, PendingTeleport.getComponentType()) == null;
                test.expect(arrived, "the visitor has finished teleporting before the walking checks"
                    + (arrived ? "" : state()));
                checkLoss(0, "standing inside the plot bounds but clear of the beam is safe");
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
                var diagonal = beam(PLOT);
                if (test.expect(diagonal != null, "the plot ray is still active")) {
                    var middle = new Vector3d(diagonal.source()).lerp(diagonal.target(), .5);
                    player.stand(middle.x, y + 2, middle.z);
                } else {
                    beside(.6);
                }
            });
            test.later(2 * half - 2, () -> checkLoss(0, "a second lens respects the same player's cooldown"));
            test.later(2 * half + 3, () -> {
                checkLoss(5, "the angled ray hits a visitor standing a block lower");
                put(14, 3, 5, "Rock_Stone");
            });
            test.later(3 * half + 6, () -> {
                var plot = MiningMachines.at(world, x + PLOT, y + 3, z + 3);
                test.expect(beam(PLOT) == null && beam(STRAIGHT) != null && plot != null
                        && plot.status() == MiningMachine.Status.BLOCKED && plot.getAmount() > 0,
                    "a stone across the plot stops only the obstructed ray");
                checkLoss(0, "no lingering damage beyond the cooldown after obstruction");
                player.stand(x + STRAIGHT + .5, y + 3, z + 15.5);
                crossing(half, then);
            });
        }

        private void crossing(int half, Runnable then) {
            test.later(4, () -> {
                checkLoss(0, "the visitor beyond the iron node is safe");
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
                drain(PLOT);
                restart(half, then);
            });
        }

        private void restart(int half, Runnable then) {
            test.later(5, () -> beside(0));
            test.later(half + 7, () -> {
                test.expect(beam(STRAIGHT) == null && body().getGameMode() == GameMode.Adventure,
                    "the drained lens is dark with the visitor back in Adventure");
                checkLoss(0, "walking through the former ray after power loss is safe");
                var port = EnergyLookup.find(world, x + STRAIGHT, y + 3, z + 3, Direction.EAST);
                test.expect(port != null && port.insert(1024, false) == 1024, "a fresh charge reaches the idle lens");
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
                test.expect(beam(STRAIGHT) == null && beam(PLOT) == null,
                    "both contact test lenses are dark after the visitor leaves");
                then.run();
            });
        }
    }
}
