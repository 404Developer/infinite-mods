package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.GateTransit;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailGates;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import org.joml.Vector3d;

/** Two real worlds with different directions, ticking independently. Keep all test reporting on the first. */
record WorldGateTests(SelfTest test, World world, int x, int y, int z, UUID owner) {
    private static final String GATE = "Ash Pass";
    private static final String PEER = "farshore";

    private long pos() { return BlockPos.pack(x, y, z); }

    void run(Runnable finish) {
        boolean resume = "gateResume".equals(System.getProperty("infinite.test"));
        test.when(() -> Universe.get().getWorld(PEER) != null, 260, () -> {
            var other = Universe.get().getWorld(PEER);
            if (!test.expect(other != null && other != world && !other.isInThread()
                    && !other.getWorldConfig().getUuid().equals(world.getWorldConfig().getUuid()),
                    "the rail gate test owns two independent worlds")) {
                finish.run();
                return;
            }
            if ("gateWake".equals(System.getProperty("infinite.test"))) {
                test.later(16, () -> cold(other, finish));
                return;
            }
            var prepared = PeerWorld.prepare(other, x, y, z, () -> resume || build(other, Direction.SOUTH));
            test.expect(resume || build(world, Direction.EAST), "lay the departure station and its approach");
            test.when(prepared::isDone, 420, () -> {
                if (!test.expect(prepared.getNow(false), "lay a receiving station on the other world's own thread")) {
                    finish.run();
                    return;
                }
                if (resume) test.later(9, () -> resume(other, finish));
                else test.later(9, () -> connect(other, finish));
            });
        });
    }

    private boolean build(World where, Direction along) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == along).findFirst().orElseThrow();
        for (int d = -6; d <= 7; d++) {
            int bx = x + d * along.dx, bz = z + d * along.dz;
            for (int h = 4; h >= -1; h--) {
                if (Blocks.type(where, bx, y + h, bz) != BlockType.EMPTY) Blocks.place(where, bx, y + h, bz, "air", Direction.UP);
            }
            Blocks.place(where, bx, y - 1, bz, "Rock_Stone", Direction.UP);
            if (!Blocks.place(where, bx, y, bz, Railways.TRACK.get(d == 0 || d == -6 ? Rail.STOP : d == 4 ? Rail.POWERED : Rail.STRAIGHT), turn))
                return false;
        }
        return true;
    }

    private void on(World other, BooleanSupplier action, String label, Runnable next) {
        var answer = CompletableFuture.supplyAsync(action::getAsBoolean, other);
        test.when(answer::isDone, 90, () -> {
            test.expect(answer.getNow(false), label);
            next.run();
        });
    }

    private Rail rail(World where, int offset) {
        return Rail.at(where, x + (where == world ? offset : 0), y, z + (where == world ? 0 : offset));
    }

    private RailOrders.Result use(World where, int offset, ItemStack held, boolean crouch) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        return RailOrders.use(where, x + (where == world ? offset : 0), y, z + (where == world ? 0 : offset), hand, (short) 0, crouch);
    }

    private void creature(World other, Runnable finish) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack("Kinetic_Seat"));
        test.expect(use(world, 0, new ItemStack(Railways.WAGON), true) == RailOrders.Result.PARKED
            && RailRiders.fitting(world, x, y, z, hand, (short) 0), "equip a coach for a creature");
        var store = world.getEntityStore().getStore();
        var animal = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .32, z + .5), new Rotation3f());
        if (!test.expect(animal != null, "spawn a live animal beside the gate")) {
            finish.run();
            return;
        }
        var bird = animal.first();
        var id = store.getComponent(bird, UUIDComponent.getComponentType()).getUuid();
        test.later(13, () -> {
            test.expect(RailRiders.riding(world, bird) && use(world, 0, null, false) == RailOrders.Result.RELEASED,
                "release an occupied animal carriage");
            test.later(128, () -> {
                test.expect(world.getEntityStore().getRefFromUUID(id) == null && !rail(world, 0).occupied(),
                    "the first world no longer owns an animal or a wagon");
                on(other, () -> {
                    var arrival = other.getEntityStore().getRefFromUUID(id);
                    return arrival != null && RailRiders.riding(other, arrival) && rail(other, 4).occupied();
                }, "the original creature rides to the far brake", finish);
            });
        });
    }

    private void passenger(World other, Runnable finish) {
        boolean manual = "gateCab".equals(System.getProperty("infinite.test"));
        var visitor = new PretendPlayer();
        visitor.join();
        test.when(visitor::hasJoined, 350, () -> {
            if (!test.expect(visitor.hasJoined(), "connect a passenger at the first gate")) {
                finish.run();
                return;
            }
            test.later(15, () -> {
                var hand = new SimpleItemContainer((short) 1);
                hand.setItemStackForSlot((short) 0, new ItemStack("Kinetic_Seat"));
                test.expect(use(world, 0, new ItemStack(Railways.WAGON), true) == RailOrders.Result.PARKED
                    && RailRiders.fitting(world, x, y, z, hand, (short) 0), "equip a passenger wagon at the gate");
                if (manual) {
                    test.expect(RailRiders.fitting(world, x, y, z, hand, (short) 0)
                        && use(world, 0, new ItemStack(Railways.WAGON), false) == RailOrders.Result.COUPLED
                        && RailRiders.fitting(world, x - 1, y, z, hand, (short) 0), "seat the driver behind a coupled cab");
                    hand.setItemStackForSlot((short) 0, new ItemStack("Kinetic_Train_Controls"));
                    test.expect(RailRiders.fitting(world, x, y, z, hand, (short) 0), "fit the controls");
                }
                int chair = manual ? x - 1 : x;
                visitor.stand(chair + .5, y + 1, z + 1.5);
                visitor.nextWorld();
                var id = other.getWorldConfig().getUuid();
                test.expect(RailRiders.board(world, visitor.ref().getReference(), chair, y, z), "board the wagon");
                if (manual) test.expect(RailRiders.operate(world, x, y, z, 1), "drive the consist through the gate");
                test.when(() -> visitor.arrived(id), 260, () -> {
                    test.expect(visitor.arrived(id) && !rail(world, 0).occupied(), "transfer the live passenger with the train");
                    Runnable ride = () -> test.later(105, () -> on(other, () -> {
                        var player = visitor.ref();
                        return player != null && id.equals(player.getWorldUuid()) && player.getReference() != null
                            && RailRiders.riding(other, player.getReference()) && rail(other, 4).occupied();
                    }, "reboard the same seat and ride down the receiving track", finish));
                    if (!manual) ride.run();
                    else test.later(28, () -> on(other, () -> rail(other, 0).parked() && rail(other, -1).parked()
                            && RailRiders.command(other, x, y, z) == 0 && RailRiders.riding(other, visitor.ref().getReference())
                            && RailRiders.operate(other, x, y, z, 1),
                        "a manual crossing requires fresh input at the new cab before it moves", ride));
                });
            });
        });
    }

    private void freight(World other, Runnable finish) {
        var wagon = new ItemStack(Railways.WAGON);
        var first = new ItemStack("Ingredient_Bar_Iron", 11);
        var second = new ItemStack("Ingredient_Bar_Copper", 23);
        test.expect(use(world, 0, wagon, true) == RailOrders.Result.PARKED
            && use(world, -2, wagon, true) == RailOrders.Result.PARKED
            && use(world, 0, first, false) == RailOrders.Result.LOADED
            && use(world, -2, second, false) == RailOrders.Result.LOADED, "load two real wagons on the departure siding");
        SavedTrain.spaced(world, pos(), Direction.EAST, 3);
        test.expect(rail(world, -1).spacer() && RailDispatch.renameTrain(world, pos(), "Ash Express"),
            "keep a reserved gap in the named train");
        if ("gatePark".equals(System.getProperty("infinite.test"))) {
            test.expect(rail(world, 0).parked(), "park the loaded train until the next server boot");
            finish.run();
            return;
        }
        on(other, () -> use(other, -2, wagon, true) == RailOrders.Result.PARKED,
            "block just the rear landing in the receiving world", () -> {
            test.expect(use(world, 0, null, false) == RailOrders.Result.RELEASED, "release the interworld service");
            test.later(44, () -> {
                test.expect(first.equals(rail(world, 0).cargo()) && second.equals(rail(world, -2).cargo())
                    && rail(world, -1).spacer() && rail(world, 0).phase() == 0,
                    "the entire consist waits without spending cargo when the tail will not fit");
                on(other, () -> !rail(other, 0).occupied() && use(other, -2, null, true) == RailOrders.Result.RECOVERED,
                    "no partial delivery before the obstruction is removed", () -> {
                    test.when(() -> !rail(world, 0).occupied(), 150, () -> {
                        test.expect(!rail(world, 0).occupied() && !rail(world, -1).occupied() && !rail(world, -2).occupied(),
                            "the departure world releases every pivot and gap");
                        if ("gateFreeze".equals(System.getProperty("infinite.test"))) {
                            freeze(other, finish);
                            return;
                        }
                        crossing(other, finish);
                    });
                });
            });
        });
    }

    private void crossing(World other, Runnable finish) {
        test.expect(!WagonDisplays.shown(world, x - 2, y, z).isEmpty() && rail(world, -2).cargo() == null,
            "the departure tail stays visible without any second cargo");
        test.when(() -> !RailGates.status(world, pos()).equals("Train in transit"), 100, () -> {
            test.expect(!WagonDisplays.shown(world, x - 2, y, z).isEmpty(), "the last frame lingers during arrival");
            on(other, () -> rail(other, 0).occupied() && rail(other, -2).occupied()
                    && !WagonDisplays.shown(other, x, y, z).isEmpty()
                    && WagonDisplays.shown(other, x, y, z - 2).isEmpty(),
                "show the front before the tail with only one physical train", () -> test.later(85, () ->
                    on(other, () -> arrived(other), "arrive once at the brake with the exact name, cargo and gap", () -> {
                        test.expect(!rail(world, 0).occupied() && !RailGates.status(world, pos()).equals("Train in transit"),
                            "a receipt retires the saved transfer without bouncing back");
                        test.expect(WagonDisplays.shown(world, x - 2, y, z).isEmpty(), "clear the last departure view");
                        terminal(other, () -> new GateRouteTests(test, world, other, x, y, z + 9, owner).run(finish));
                    })));
        });
    }

    private void terminal(World other, Runnable finish) {
        test.expect(RailGates.configure(world, pos(), owner, false)
            && Blocks.place(world, x + 1, y, z, "air", Direction.UP), "end the departure line at the gate");
        on(other, () -> RailGates.configure(other, pos(), owner, false)
                && Blocks.place(other, x, y, z + 1, "air", Direction.UP)
                && RailDispatch.name(other, BlockPos.pack(x, y, z - 6), "Glass Dock"),
            "put the remote destination behind a terminal portal facing the opposite way",
            () -> test.later(5, () -> {
                test.expect(RailGates.configure(world, pos(), owner, true) && rail(world, 0).portal(),
                    "linking the end of a line pins its outlet");
                var copy = rail(world, 0).clone();
                test.expect(copy.portal() && Rail.CODEC.decode(Rail.CODEC.encode(copy, new ExtraInfo()), new ExtraInfo()).portal(),
                    "terminal geometry survives a rail save");
                var wagon = new ItemStack(Railways.WAGON);
                on(other, () -> RailGates.configure(other, pos(), owner, true) && rail(other, 0).portal()
                        && use(other, -1, wagon, true) == RailOrders.Result.PARKED,
                    "block only the first rail in front of the receiving portal", () -> {
                        var order = new RailSchedule(java.util.List.of(new RailSchedule.Visit(
                            "Glass Dock", RailSchedule.Action.VISIT, 0)), false);
                        var goods = new ItemStack("Ingredient_Bar_Copper", 31);
                        test.expect(use(world, -5, wagon, true) == RailOrders.Result.PARKED
                                && use(world, -5, wagon, false) == RailOrders.Result.COUPLED
                                && use(world, -5, goods, false) == RailOrders.Result.LOADED
                                && RailDispatch.program(world, BlockPos.pack(x - 5, y, z), order)
                                && use(world, -5, null, false) == RailOrders.Result.RELEASED,
                            "dispatch two wagons directly to the far station without a gate row");
                        test.when(() -> rail(world, 0).occupied(), 220, () -> test.later(27, () -> {
                            test.expect(goods.equals(rail(world, 0).cargo()) && rail(world, -1).index() == 1,
                                "the portal route reaches the correct end and waits for space for both cars");
                            on(other, () -> !rail(other, 0).occupied() && use(other, -1, null, true) == RailOrders.Result.RECOVERED,
                                "clear the portal approach without track on its far side", () -> {
                                    test.when(() -> !rail(world, 0).occupied() && !RailGates.status(world, pos()).equals("Train in transit"),
                                        160, () -> test.later(125, () -> on(other, () ->
                                                rail(other, -6).parked() && rail(other, -6).heading() == Direction.NORTH
                                                    && rail(other, -5).index() == 1 && goods.equals(rail(other, -6).cargo())
                                                    && !rail(other, 0).occupied() && rail(other, 4).occupied(),
                                            "emerge tail-first on the terminal cell and finish the far call with the same load",
                                            finish)));
                                });
                        }));
                    });
            }));
    }

    private void cold(World other, Runnable finish) {
        record Networks(Assemblies machines, EnergyNetworks power, KineticNetworks shafts) {
            static Networks read(World world) {
                return new Networks(Assemblies.of(world), EnergyNetworks.of(world), KineticNetworks.of(world));
            }
        }
        var before = new Networks[1];
        on(other, () -> {
            before[0] = Networks.read(other);
            return Blocks.sectionRef(other, x, y, z) == null;
        }, "no player or test code loads the receiving section", () -> {
            test.expect(RailGates.status(world, pos()).startsWith("Gate linked"), "discover a saved gate on sleeping track");
            if (!test.expect(!other.getWorldConfig().isDeleteOnRemove() && other.getPlayerCount() == 0,
                    "the temporary receiving world can be unloaded without deleting its rails")) {
                finish.run();
                return;
            }
            var id = other.getWorldConfig().getUuid();
            var unloaded = Universe.get().removeWorldAsync(PEER);
            test.when(unloaded::isDone, 600, () -> {
                test.expect(Boolean.TRUE.equals(unloaded.getNow(false)) && Universe.get().getWorld(id) == null
                    && RailGates.status(world, pos()).startsWith("Gate asleep"), "a saved pair survives a full world unload");
                test.expect(use(world, 0, null, false) == RailOrders.Result.RELEASED, "start the parked train after a cold restart");
                test.when(() -> Universe.get().getWorld(id) != null && !rail(world, 0).occupied()
                        && !RailGates.status(world, pos()).equals("Train in transit"), 900, () -> {
                    var reopened = Universe.get().getWorld(id);
                    if (!test.expect(reopened != null && reopened != other && !rail(world, 0).occupied(),
                            "reopen the saved world and release the train · " + RailGates.status(world, pos()))) {
                        finish.run();
                        return;
                    }
                    on(reopened, () -> {
                        var now = Networks.read(reopened);
                        return now.machines != before[0].machines && now.power != before[0].power && now.shafts != before[0].shafts;
                    }, "a reloaded world has fresh mechanical, electrical and assembly networks",
                        () -> test.later(85, () -> on(reopened, () -> rail(reopened, 0) != null && arrived(reopened),
                            "reach the brake at an unattended station with every item", finish)));
                });
            });
        });
    }

    private void freeze(World other, Runnable finish) {
        // Intervene after the destination preview and before the reserved dispatch interval ends.
        on(other, () -> RailGates.configure(other, pos(), owner, false) && !rail(other, 0).occupied(),
            "close the receiver after the train leaves but before installation", () -> test.later(28, () -> {
                test.expect(RailGates.status(world, pos()).equals("Train in transit") && !rail(world, 0).occupied()
                    && !RailGates.configure(world, pos(), owner, false), "the outbox keeps the train while its receiving gate is closed");
                finish.run();
            }));
    }

    private boolean arrived(World where) {
        int occupied = 0;
        for (int i = -6; i <= 7; i++) if (rail(where, i).occupied()) occupied++;
        var head = rail(where, 4);
        return occupied == 3 && head.heading() == Direction.SOUTH && head.length() == 3 && head.phase() == 0
            && new ItemStack("Ingredient_Bar_Iron", 11).equals(head.cargo()) && "Ash Express".equals(head.trainName())
            && rail(where, 3).spacer() && rail(where, 2).index() == 2
            && new ItemStack("Ingredient_Bar_Copper", 23).equals(rail(where, 2).cargo());
    }

    @SuppressWarnings("unchecked")
    private void resume(World other, Runnable finish) {
        var type = (com.hypixel.hytale.component.ResourceType<ChunkStore, GateTransit>)
            ChunkStore.REGISTRY.getData().getResourceType("KineticRailTransit");
        var store = world.getChunkStore().getStore();
        var outstanding = store.getResource(type).clone();
        test.expect(rail(world, 0).gate() && !rail(world, 0).occupied() && RailGates.status(world, pos()).equals("Train in transit"),
            "restart recovers the original gate and the pending transfer without a source copy");
        on(other, () -> !rail(other, 0).gate() && !rail(other, 0).occupied() && RailGates.configure(other, pos(), owner, true),
            "reopen the receiving gate in the second world", () -> {
            test.when(() -> !RailGates.status(world, pos()).equals("Train in transit"), 160, () -> {
                test.expect(RailGates.status(world, pos()).startsWith("Gate linked"), "the recovered delivery is acknowledged");
                test.later(90, () -> on(other, () -> arrived(other),
                    "all saved cargo and gaps reach the other world's brake after restart", () -> on(other, () -> {
                        var remote = other.getChunkStore().getStore();
                        var data = GateTransit.CODEC.encode(remote.getResource(type).clone(), new ExtraInfo()).asDocument();
                        // Simulate an unrelated stream of freight displacing the entire recent history.
                        data.remove("Received");
                        var copy = GateTransit.CODEC.decode(data, new ExtraInfo());
                        if (copy == null || data.getArray("LastInbound").size() != 1) return false;
                        remote.replaceResource(type, copy);
                        return true;
                    }, "the most recent receipt at this origin survives eviction of the short history", () -> {
                        // Put the exact old unacknowledged outbox back, as after a lost reply.
                        store.replaceResource(type, outstanding);
                        test.expect(RailGates.status(world, pos()).equals("Train in transit"), "replay the original saved dispatch ID");
                        test.later(45, () -> on(other, () -> arrived(other),
                            "a retried transfer cannot make a second consist on the now empty station", () -> {
                            test.expect(RailGates.status(world, pos()).startsWith("Gate linked"),
                                "a repeated receipt clears the replayed outbox");
                            finish.run();
                        }));
                    })));
            });
        });
    }

    private void connect(World other, Runnable finish) {
        test.expect(!RailGates.configure(world, pos(), owner, true) && RailDispatch.name(world, pos(), GATE)
            && RailGates.configure(world, pos(), owner, true) && RailGates.status(world, pos()).startsWith("Waiting"),
            "only an explicitly named station can become a gate");
        var stranger = UUID.randomUUID();
        on(other, () -> RailDispatch.name(other, pos(), GATE) && RailGates.configure(other, pos(), stranger, true)
                && RailGates.status(other, pos()).startsWith("Waiting"),
            "someone else's matching name cannot divert the train", () -> {
            test.expect(RailGates.status(world, pos()).startsWith("Waiting"), "both owners have isolated channels");
            on(other, () -> RailGates.configure(other, pos(), stranger, false)
                    && RailGates.configure(other, pos(), owner, true)
                    && RailGates.status(other, pos()).startsWith("Gate linked"),
                "the same operator links both worlds", () -> {
                long second = BlockPos.pack(x - 6, y, z);
                test.expect(RailGates.status(world, pos()).startsWith("Gate linked")
                    && RailDispatch.name(world, second, GATE) && RailGates.configure(world, second, owner, true)
                    && RailGates.status(world, pos()).startsWith("More than two"),
                    "an ambiguous third station closes the link");
                test.expect(RailGates.configure(world, second, owner, false)
                    && RailGates.status(world, pos()).startsWith("Gate linked"), "removing the extra gate restores the pair");
                if ("gateRide".equals(System.getProperty("infinite.test")) || "gateCab".equals(System.getProperty("infinite.test")))
                    passenger(other, finish);
                else if ("gatePet".equals(System.getProperty("infinite.test"))) creature(other, finish);
                else freight(other, finish);
            });
        });
    }
}
