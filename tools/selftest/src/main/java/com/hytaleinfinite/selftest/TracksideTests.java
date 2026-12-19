package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.kinetic.assembly.CarriedHand;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.RailReports;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailGrade;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailPost;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TimetablePage;
import com.hytaleinfinite.kinetic.rail.Trackside;
import com.hytaleinfinite.kinetic.rail.TrackLaying;
import com.hytaleinfinite.kinetic.rail.CurveRecovery;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;
import static com.hytaleinfinite.selftest.TrackBuilderTests.facing;

record TracksideTests(SelfTest test, World world, long corner) {
    private static final String STONE = "Rock_Stone";

    private Rail rail(long pos) { return Rail.at(world, x(pos), y(pos), z(pos)); }

    private void put(long p, String id, Direction face) {
        test.expect(Blocks.place(world, x(p), y(p), z(p), id, facing(face)), "trackside fixture " + id + " at " + BlockPos.toString(p));
    }

    private void clean() {
        for (int i = -7; i <= 5; i++) for (int j = -1; j <= 17; j++) {
            for (int h = 3; h >= -1; h--) {
                long p = offset(corner, i, h, j);
                if (Blocks.type(world, x(p), y(p), z(p)) != BlockType.EMPTY)
                    Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
            }
        }
    }

    private void choose(PretendPlayer player, long p, String item) {
        var actor = player.ref().getReference();
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), new ItemStack(item), false);
        player.stand(x(p) + 2.5, y(p), z(p) + 2.5);
        test.expect(Trackside.select(world, player.ref(), p, false), "mark track in hand with " + item);
    }

    private void place(PretendPlayer player, long p, boolean cancelled, boolean veto) {
        var ref = player.ref().getReference();
        player.stand(x(p) + 2.5, y(p), z(p) + 2.5);
        var stack = InventoryComponent.getItemInHand(ref.getStore(), ref);
        var event = new PlaceBlockEvent(world.getChunkStore(), stack, new Vector3i(x(p), y(p), z(p)), RotationTuple.NONE);
        ref.getStore().invoke(ref, event);
        test.expect(event.isCancelled() == cancelled, "post placement checks the selected track and radius · " + BlockPos.toString(p));
        if (veto) event.setCancelled(true);
        if (!event.isCancelled()) put(p, stack.getItemId(), NORTH);
    }

    private void use(long p, String item, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (!item.isEmpty()) hand.setItemStackForSlot((short) 0, new ItemStack(item));
        var result = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, crouch);
        test.expect(result == expected, "posted rail " + expected + " got " + result);
    }

    private int signal(long p) {
        var source = SignalOutputs.source(Blocks.type(world, x(p), y(p), z(p)));
        return source == null ? -1 : source.sample(world, x(p), y(p), z(p)).level();
    }

    private com.hypixel.hytale.component.Ref<EntityStore> spawnKart(long p, double speed) {
        var store = world.getEntityStore().getStore();
        var entity = EntityStore.REGISTRY.newHolder();
        var start = new Vector3d(x(p) + .5, y(p) + .1, z(p) + .5);
        entity.addComponent(TransformComponent.getComponentType(), new TransformComponent(start, Rotation3f.ZERO));
        entity.addComponent(MinecartComponent.getComponentType(), new MinecartComponent("Rail_Kart"));
        entity.addComponent(Velocity.getComponentType(), new Velocity(new Vector3d(speed, 0, 0)));
        entity.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        return store.addEntity(entity, AddReason.SPAWN);
    }

    private void rollingKart(long p, Runnable then) {
        var store = world.getEntityStore().getStore();
        test.expect(CartWorks.configure(world, p, CartWorks.Program.CLAMP, true), "open the native through route");
        var through = spawnKart(p, 2);
        test.later(4, () -> {
            test.expect(through != null && through.isValid() && !rail(p).occupied(),
                "through traffic never captures a rolling kart");
            if (through != null && through.isValid()) store.removeEntity(through, RemoveReason.REMOVE);
            test.expect(CartWorks.configure(world, p, CartWorks.Program.CLAMP, false), "close the receiving clamp");
            var incoming = spawnKart(p, -2);
            test.later(6, () -> {
                var receiver = rail(p);
                test.expect(incoming != null && !incoming.isValid() && receiver.parked() && receiver.heading() == WEST
                    && new ItemStack("Rail_Kart").equals(receiver.frame()),
                    "a clear clamp automatically takes the inbound kart in its own direction");
                if (incoming != null && incoming.isValid()) store.removeEntity(incoming, RemoveReason.REMOVE);
                var hand = new SimpleItemContainer((short) 1);
                test.expect(RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, true) == RECOVERED
                    && new ItemStack("Rail_Kart").equals(hand.getItemStack((short) 0)) && !receiver.occupied(),
                    "recover only one original frame after automatic kart intake");
                then.run();
            });
        });
    }

    private void deployFrame(long p) {
        var cargo = ContainerPort.of(new SimpleItemContainer((short) 2));
        var kart = new ItemStack("Rail_Kart").withMetadata("Lot", com.hypixel.hytale.codec.Codec.INTEGER, 312);
        cargo.insert(kart, false);
        var arm = new Deployer();
        var action = CarriedHand.mounted(world, p, DOWN, arm, cargo, q -> true, () -> true);
        test.expect(action != null && action.run().getAsBoolean() && rail(p).parked() && arm.hand() == null
                && ItemStack.isEmpty(cargo.extract(1, s -> true, true)) && rail(p).frame().equals(kart),
            "a moving mechanical hand parks a paid native kart with its original metadata");
        cargo.insert(kart, false);
        test.expect(CarriedHand.mounted(world, p, DOWN, arm, cargo, q -> true, () -> true) == null
                && kart.equals(cargo.extract(1, s -> true, true)),
            "a hand will not spend another frame on the occupied rail");
        var hand = new SimpleItemContainer((short) 1);
        test.expect(RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, true) == RECOVERED
                && kart.equals(hand.getItemStack((short) 0)) && !rail(p).occupied(),
            "the rail returns exactly the frame placed by the mechanical hand");
    }

    private void nativeKart(PretendPlayer visitor, long p) {
        var store = world.getEntityStore().getStore();
        deployFrame(p);
        var cart = spawnKart(p, 2);
        if (!test.expect(cart != null && cart.isValid(), "a native minecart at the clamp")) return;
        try {
            test.expect(!CartWorks.receive(world, p, visitor.ref()) && cart.isValid() && !rail(p).occupied(),
                "a rolling kart stays on its native rail");
            store.putComponent(cart, Velocity.getComponentType(), new Velocity());
            var health = store.getComponent(cart, MinecartComponent.getComponentType());
            health.setNumberOfHits(1);
            test.expect(!CartWorks.receive(world, p, visitor.ref()) && cart.isValid(), "an injured kart cannot be exchanged for a fresh one");
            health.setNumberOfHits(0);
            store.putComponent(cart, MountedByComponent.getComponentType(), new MountedByComponent().withPassenger(visitor.ref().getReference()));
            test.expect(!CartWorks.receive(world, p, visitor.ref()) && cart.isValid(), "an occupied native kart is never disassembled");
            store.removeComponent(cart, MountedByComponent.getComponentType());
            test.expect(CartWorks.receive(world, p, visitor.ref()) && !cart.isValid() && rail(p).parked()
                && !CartWorks.receive(world, p, visitor.ref()), "capture exactly one stationary, empty kart on a clear clamp");
            var hand = new SimpleItemContainer((short) 1);
            test.expect(RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, true) == RECOVERED
                && new ItemStack("Rail_Kart").equals(hand.getItemStack((short) 0)) && !rail(p).occupied(),
                "recover the physical cart as a single native Rail Kart");
        } finally {
            if (cart.isValid()) store.removeEntity(cart, RemoveReason.REMOVE);
        }
    }

    private void nativeRail(PretendPlayer visitor, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var states = store.getComponent(actor, MovementStatesComponent.getComponentType()).getMovementStates();
        var mode = store.getComponent(actor, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, store);
        var clamp = new ItemStack(Railways.TRACK.get(ASSEMBLER));
        boolean crouch = states.crouching;
        long p = offset(corner, 0, 0, 5);
        put(offset(p, DOWN), STONE, NORTH);
        put(p, "Rail", EAST);
        test.later(4, () -> {
            bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), clamp, false);
            states.crouching = true;
            place(visitor, offset(p, UP), true, false);
            visitor.stand(x(p) + 12, y(p), z(p));
        });
        test.later(9, () -> {
            test.expect("Rail".equals(Blocks.type(world, x(p), y(p), z(p)).getId())
                && clamp.equals(InventoryComponent.getItemInHand(store, actor)), "leaving reach cancels the native rail fitting");
            states.crouching = true;
            place(visitor, offset(p, UP), true, false);
        });
        test.later(16, () -> {
            var type = Blocks.type(world, x(p), y(p), z(p));
            var rotation = Blocks.rotation(world, x(p), y(p), z(p));
            var nativePoints = type.getRailConfig(rotation.index());
            test.expect(rail(p) != null && rail(p).kind() == ASSEMBLER && rotation.equals(facing(EAST))
                && new ItemStack("Rail").equals(InventoryComponent.getItemInHand(store, actor)),
                "the compact clamp takes the original heading and returns the replaced Rail · " + type.getId());
            test.expect(nativePoints != null && nativePoints.points.length == 2
                && Math.abs(nativePoints.points[0].point.x() - nativePoints.points[1].point.x()) > .99,
                "the clamp exposes two native endpoints along its east-west axis");
            if (rail(p) != null) {
                use(p, "Rail_Kart", true, PARKED);
                use(p, "", true, RECOVERED);
                bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), null, false);
                nativeKart(visitor, p);
            }
            rollingKart(p, () -> fitPrograms(visitor, p, () -> {
                states.crouching = crouch;
                if (mode != GameMode.Adventure) Player.setGameMode(actor, mode, store);
                then.run();
            }));
        });
    }

    private void fitPrograms(PretendPlayer visitor, long p, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var states = store.getComponent(actor, MovementStatesComponent.getComponentType()).getMovementStates();
        var types = new int[]{STRAIGHT, POWERED, DETECTOR, SIGNAL, CONTROLLER};
        int elapsed = 0;
        for (int gauge = COMPACT; gauge <= WIDE; gauge++) {
            var ids = Railways.track(gauge);
            for (int i = 0; i < types.length; i++) {
                var input = ids.get(types[i]);
                var program = CartWorks.Program.values()[i];
                var clamp = new ItemStack(ids.get(ASSEMBLER));
                test.later(elapsed + 1, () -> put(p, input, EAST));
                test.later(elapsed + 4, () -> {
                    bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), clamp, false);
                    states.crouching = true;
                    place(visitor, offset(p, UP), true, false);
                });
                test.later(elapsed + 8, () -> {
                    var track = rail(p);
                    test.expect(track != null && track.kind() == ASSEMBLER && track.program() == program
                        && ids.get(ASSEMBLER).equals(Railways.track(track.gauge()).get(ASSEMBLER))
                        && Blocks.rotation(world, x(p), y(p), z(p)).equals(facing(EAST))
                        && new ItemStack(input).equals(InventoryComponent.getItemInHand(store, actor)),
                        "fit " + input + " and return it with program " + program + " · "
                            + (track == null ? "missing" : track.kind() + "/" + track.program()));
                });
                elapsed += 8;
            }
        }
        var wide = new ItemStack(Railways.WIDE_TRACK.get(ASSEMBLER));
        test.later(elapsed + 1, () -> put(p, Railways.TRACK.get(POWERED), EAST));
        test.later(elapsed + 4, () -> {
            bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), wide, false);
            states.crouching = true;
            place(visitor, offset(p, UP), true, false);
        });
        test.later(elapsed + 8, () -> {
            test.expect(rail(p).kind() == POWERED && wide.equals(InventoryComponent.getItemInHand(store, actor)),
                "a mismatched clamp never replaces the narrow powered line");
            then.run();
        });
    }

    private void diagonal(PretendPlayer visitor, Runnable then) {
        long start = offset(corner, -6, 0, 1), end = offset(corner, 2, 0, 8);
        long light = offset(corner, -2, 0, 4), stop = offset(corner, 1, 0, 7);
        long mast = offset(light, -3, 0, 1), station = offset(stop, 3, 0, 0);
        put(start, Railways.TRACK.get(STRAIGHT), EAST);
        put(offset(mast, DOWN), STONE, NORTH);
        put(offset(station, DOWN), STONE, NORTH);
        var stock = new SimpleItemContainer((short) 1);
        stock.setItemStackForSlot((short) 0, new ItemStack(Railways.TRACK.getFirst(), 8));
        var route = TrackLaying.lay(world, start, end, true, stock, TrackLaying.Shape.DIAGONAL, null, event -> {});
        if (!test.expect("built".equals(route.status()) && stock.isEmpty(), "build a diagonal platform approach · " + route)) {
            clean();
            then.run();
            return;
        }
        test.later(4, () -> {
            choose(visitor, stop, RailPost.STATION);
            place(visitor, station, false, false);
        });
        test.later(11, () -> {
            test.expect(RailDispatch.name(world, stop, "Orchard") && RailPost.linked(world, station) == rail(stop),
                "a Station Post names the diagonal rail under the train");
            int removed = CurveRecovery.remove(world, end, new ItemStack("Infinite_Wrench"), stock, event -> {});
            test.expect(removed == 1 && rail(stop) != null && rail(stop).kind() == STOP && rail(stop).flex().angled(),
                "lifting an approach leaves the diagonal station and link in place · " + removed);
            choose(visitor, light, RailPost.LIGHT);
            place(visitor, mast, false, false);
        });
        test.later(18, () -> {
            visitor.stand(x(corner) + 4.5, y(corner), z(corner) + 11.5);
            test.expect(rail(light).kind() == SIGNAL && RailGrade.step(world, light, EAST) == offset(light, 1, 0, 1),
                "a posted diagonal signal keeps its physical corner joint");
            var backwards = TrackLaying.route(world, stop, start, false, COMPACT, TrackLaying.Shape.DIAGONAL)
                .spans().get(light);
            test.expect(backwards != null && backwards.in() == EAST && rail(light).setFlex(world, light, backwards),
                "renew the bed from the far end of the diagonal");
            use(light, "", true, CHAIN_POST);
            use(light, "", true, ONE_WAY);
            test.expect(backwards != null && rail(light).setFlex(world, light, backwards),
                "a one-way signal still accepts the same steel laid against its arrow");
            use(light, "", false, HOLD);
            use(start, Railways.WAGON, true, PARKED);
            var order = new RailSchedule(List.of(new RailSchedule.Visit("Orchard", RailSchedule.Action.VISIT, 0)), false);
            test.expect(RailDispatch.program(world, start, order), "dispatch to the diagonal platform by its own name");
            use(start, "", false, RELEASED);
        });
        for (int i = 106; i <= 122; i++) {
            int tick = i;
            test.later(i, () -> {
                var held = rail(light);
                var train = new StringBuilder();
                for (int cell = -3; cell <= 3; cell++) {
                    Rail here = rail(offset(light, cell, 0, cell));
                    if (here != null && here.occupied()) train.append(cell).append(" phase ").append(here.phase())
                        .append(" speed ").append(here.speed());
                }
                test.expect(held.occupied() && held.phase() == 0 && held.speed() == 0 && held.mode()
                    && !rail(offset(light, 1, 0, 1)).occupied() && !rail(stop).occupied(),
                    "hold still at the red diagonal signal · tick " + tick + " · held " + held.mode() + " · " + train);
            });
        }
        test.later(123, () -> use(light, "", false, CLEAR));
        test.later(230, () -> {
            test.expect(rail(stop).parked() && signal(station) == 15 && rail(stop).flex().angled()
                    && "Flex".equals(Blocks.state(world, x(stop), y(stop), z(stop))),
                "arrive after the signal clears and keep the diagonal steel under the station");
            if (rail(stop).parked()) use(stop, "", true, RECOVERED);
            clean();
            test.later(5, then);
        });
    }

    void run(PretendPlayer visitor, Runnable then) {
        clean();
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var home = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte original = bar.getActiveSlot();
        if (original < 0) bar.setActiveSlot((byte) 0, ref, store);
        byte slot = bar.getActiveSlot();
        var before = bar.getInventory().getItemStack(slot);
        long detector = offset(corner, -5, 0, 0), ramp = offset(corner, 0, 0, 4);
        long station = offset(corner, 0, 0, 16), mast = offset(ramp, 3, 0, 0), beacon = offset(detector, 0, 0, 3);
        long mailbox = offset(station, 4, 0, -3);
        for (int i = -6; i < 0; i++) put(offset(corner, i, 0, 0), Railways.TRACK.get(STRAIGHT), EAST);
        put(corner, Railways.TRACK.get(CURVE), SOUTH);
        for (int i = 1; i < 8; i++) put(offset(corner, 0, i > 4 ? 1 : 0, i), Railways.TRACK.get(i == 4 ? RAMP : STRAIGHT), SOUTH);
        for (long p : new long[]{station, mast, beacon}) put(offset(p, DOWN), STONE, NORTH);
        long compare = offset(mast, SOUTH), indicator = offset(compare, SOUTH);
        put(offset(compare, DOWN), STONE, NORTH);
        put(offset(indicator, DOWN), STONE, NORTH);
        test.expect(Blocks.place(world, x(compare), y(compare), z(compare), "Signals_Comparator", SignalPlacement.along(0, 1)),
            "read a remote signal post away from its wire output");
        test.place(x(indicator), y(indicator), z(indicator), "Signals_Display", UP);
        long presence = offset(station, NORTH), stopped = offset(presence, NORTH);
        put(offset(presence, DOWN), STONE, NORTH);
        put(offset(stopped, DOWN), STONE, NORTH);
        test.expect(Blocks.place(world, x(presence), y(presence), z(presence), "Signals_Comparator", SignalPlacement.along(0, -1)),
            "read a Station Post away from the occupied rail and its right-hand output");
        test.place(x(stopped), y(stopped), z(stopped), "Signals_Display", UP);
        long depot = offset(station, WEST);
        test.place(x(depot), y(depot), z(depot), "Kinetic_Depot", UP);
        test.later(6, () -> {
            choose(visitor, corner, RailPost.STATION);
            place(visitor, offset(station, SOUTH), true, false);
            place(visitor, station, false, true);
        });
        test.later(10, () -> {
            test.expect(rail(corner).kind() == CURVE, "a post denied by another listener leaves the curve alone");
            place(visitor, station, false, false);
        });
        test.later(16, () -> {
            var post = RailPost.at(world, station);
            var saved = post == null ? null : RailPost.CODEC.decode(RailPost.CODEC.encode(post, new ExtraInfo()), new ExtraInfo());
            var road = Rail.CODEC.decode(Rail.CODEC.encode(rail(corner), new ExtraInfo()), new ExtraInfo());
            test.expect(saved != null && saved.clone().track(station) == corner && RailPost.linked(world, station) == rail(corner)
                && road.kind() == STOP && road.clone().shape() == CURVE && RailDispatch.name(world, corner, "Summit"),
                "a platform exactly sixteen blocks away retains its curve and station address after reload");
            test.expect(Railways.mailStop(world, mailbox) == corner,
                "mail five blocks from the remote post belongs to the linked track");
            bar.getInventory().setItemStackForSlot(slot, new ItemStack(RailDispatch.TIMETABLE), false);
            test.expect(TimetablePage.open(visitor.ref(), world, new Vector3i(x(station), y(station), z(station)), true) != null,
                "a timetable at the post can edit a stop beyond normal reach");
            choose(visitor, ramp, RailPost.LIGHT);
            place(visitor, mast, false, false);
        });
        test.later(22, () -> {
            test.expect(rail(ramp).kind() == SIGNAL && RailGrade.grade(world, ramp, SOUTH) == 1
                && RailGrade.joins(world, ramp, SOUTH, offset(ramp, 0, 1, 1)), "a signal on a slope keeps the uphill socket");
            use(ramp, "", false, HOLD);
            choose(visitor, detector, RailPost.OBSERVER);
            place(visitor, beacon, false, false);
        });
        test.later(30, () -> {
            test.expect(signal(mast) == 0 && SignalInputs.level(world, x(indicator), y(indicator), z(indicator)) == 15,
                "an unpowered post still gives a placed comparator its red aspect");
            test.expect(RailOrders.wrench(world, x(ramp), y(ramp), z(ramp), true) == RED_OUTPUT, "enable the remote lamp output");
            test.expect(signal(mast) == 15 && signal(station) == 0 && signal(beacon) == 0,
                "the red post alone produces a signal before the train arrives");
            use(detector, STONE, false, FILTERED);
            use(detector, Railways.WAGON, true, PARKED);
            test.expect(signal(beacon) == 0, "a freight post ignores an empty car");
            use(detector, STONE, false, LOADED);
            test.expect(signal(beacon) == 15, "a freight post reads a matching shipment");
            var order = new RailSchedule(List.of(new RailSchedule.Visit("Summit", RailSchedule.Action.UNLOAD, 0)), false);
            test.expect(RailDispatch.program(world, detector, order), "a linked platform can be the destination of a timetable");
            use(detector, "", false, RELEASED);
        });
        test.later(50, () -> {
            var arrivals = RailReports.arrivals(world, station, "", "");
            var passing = RailReports.passing(world, beacon);
            test.expect(arrivals != null && arrivals.number() == 1,
                "the station post lists the inbound train · " + arrivals);
            test.expect(passing != null && !passing.lines().isBlank(),
                "the detector remembers a train loaded directly on it · " + passing);
        });
        test.later(178, () -> {
            test.expect(rail(corner).parked() && rail(corner).heading() == SOUTH && signal(station) == 15
                && signal(beacon) == 0 && "Waiting".equals(Blocks.state(world, x(station), y(station), z(station))),
                "a loaded train takes the bend and parks at a station beyond the track");
            test.expect(SignalInputs.level(world, x(stopped), y(stopped), z(stopped)) == 15,
                "a comparator on the north side reads the train at rest at the remote post");
            if (rail(corner).parked()) {
                var stock = ItemLookup.find(world, x(depot), y(depot), z(depot), null);
                test.expect(stock != null && new ItemStack(STONE).equals(stock.extract(1, it -> true, false))
                    && rail(corner).cargo() == null, "a depot beside the remote station receives the original freight");
                use(corner, "", true, RECOVERED);
            }
            put(station, "air", NORTH);
            put(ramp, "air", NORTH);
        });
        test.later(186, () -> {
            test.expect(SignalInputs.level(world, x(stopped), y(stopped), z(stopped)) == 0,
                "removing a remote Station Post clears the comparator");
            test.expect(Railways.mailStop(world, mailbox) == mailbox,
                "removing a remote Station Post also releases its nearby mailboxes");
            test.expect(rail(corner).kind() == CURVE && rail(corner).name().isEmpty() && RailPost.linked(world, mast) == null
                && signal(mast) == 0 && SignalInputs.level(world, x(indicator), y(indicator), z(indicator)) == 0,
                "breaking either side releases the remote connection and turns off both outputs");
            clean();
            test.later(4, () -> diagonal(visitor, () -> nativeRail(visitor, () -> {
                bar.getInventory().setItemStackForSlot(slot, before, false);
                if (original < 0) bar.setActiveSlot(original, ref, store);
                visitor.stand(home.x, home.y, home.z);
                clean();
                test.later(4, then);
            })));
        });
    }
}
