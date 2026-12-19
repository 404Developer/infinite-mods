package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailPost;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.RailTickets;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.Arrays;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Measure real displacement, train ownership, stops and fuel on straight and curved main lines across twelve chunks. */
final class MainLineTests {
    // A 40 b/s run at 3 b/s² needs 263 blocks to accelerate, 40 at speed and room to brake.
    private static final int START = 4, BRAKE = 371;
    private static final ItemStack COAL = new ItemStack("Ingredient_Charcoal", 1);
    private static final ItemStack BOX = new ItemStack("Ingredient_Bar_Copper", 17).withMetadata("Freight", Codec.INTEGER, 95);
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private boolean scheduled;
    private final Run ordinary = new Run(0, 28), fast = new Run(8, 40);

    // Keep the new tracks clear of the lift shaft on row eight of the third chunk.
    private final Bend service = new Bend(-3, 14), express = new Bend(11, 20);

    MainLineTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void freeze(Runnable finish) {
        scheduled = true;
        prepare();
        test.step(66, this::layDescent);
        test.step(99, () -> {
            var hand = new SimpleItemContainer((short) 1);
            hand.setItemStackForSlot((short) 0, new ItemStack(Railways.WAGON));
            var result = RailOrders.use(world, x + 225, y - 8, z + 19, hand, (short) 0, false);
            test.expect(result == PLACED, "send an unscheduled wagon towards the signal above the descent · " + result);
        });
        for (int i = 59; i <= 109; i++) test.step(i, () -> {
            ordinary.observe();
            fast.observe();
        });
        test.step(110, () -> {
            test.log("Shutdown at " + ordinary.previous + " and " + fast.previous
                + " with " + fast.at(fast.pos).fuelDistance() + " blocks of fuel, phase " + fast.at(fast.pos).phase());
            test.expect(ordinary.pos > START && ordinary.pos < 30 && fast.pos > START && fast.pos < 30,
                "both trains are moving in the first section on shutdown");
            var type = ChunkStore.REGISTRY.getData().getResourceType("KineticTrains");
            var tickets = (RailTickets) world.getChunkStore().getStore().getResource(type);
            var data = RailTickets.CODEC.encode(tickets, new ExtraInfo());
            var copy = RailTickets.CODEC.decode(data, new ExtraInfo());
            test.expect(tickets.activeSections() == 2 && copy.activeSections() == 2
                && data.equals(RailTickets.CODEC.encode(tickets.clone(), new ExtraInfo())),
                "the two main lines share one section and the descending service saves just its own section");
            finish.run();
        });
    }

    void resume(Runnable finish) {
        test.step(0, () -> {
            test.expect(Blocks.sectionRef(world, x + BRAKE, y, z) == null,
                "the destination is unloaded on restart");
            test.expect(Blocks.sectionRef(world, x + 300, y - 9, z + 19) == null,
                "the downhill ramp is below an unloaded section boundary on restart");
            test.expect(Blocks.sectionRef(world, x + 321, y - 9, z + 19) == null,
                "the linked exit post also starts in its own sleeping section");
            var passed = new boolean[1];
            test.when(() -> {
                // Observe the actual release. The lamp can legitimately unload after the train clears it.
                var first = Rail.at(world, x + 228, y - 8, z + 19);
                if (!passed[0] && first != null && first.occupied()) {
                    passed[0] = true;
                    long mast = pack(x + 321, y - 9, z + 19);
                    var rail = Rail.at(world, x + 306, y - 9, z + 19);
                    if (!test.expect(rail != null && rail.kind() == Rail.SIGNAL && RailPost.linked(world, mast) == rail,
                            "the chain signal wakes the far exit post before taking its route")) {
                        test.log("Exit role " + (rail == null ? "absent" : rail.kind())
                            + ", post present " + (RailPost.at(world, mast) != null)
                            + ", section " + (Blocks.sectionRef(world, x + 321, y - 9, z + 19) != null));
                    }
                }
                return stopped(ordinary) && stopped(fast) && descentComplete();
            }, 1500, () -> {
                if (!test.expect(stopped(ordinary) && stopped(fast),
                        "the train service alone wakes both lines and reaches both named stations")) {
                    for (int i = 1; i <= BRAKE; i++) {
                        Rail r = fast.at(i);
                        if (r != null && r.occupied()) test.log("fuelled train stopped at " + i + ", phase " + r.phase());
                    }
                    finish.run();
                    return;
                }
                if (test.expect(descentComplete(), "an unattended signal sees a distant ramp one section below its approach")) {
                    test.expect(passed[0], "the wagon crossed the chain signal on its way down");
                    var empty = new SimpleItemContainer((short) 1);
                    RailOrders.use(world, x + 310, y - 9, z + 19, empty, (short) 0, false);
                    test.expect(RailOrders.use(world, x + 310, y - 9, z + 19, empty, (short) 0, false) == PARKED,
                        "park the descending service at the second lamp");
                } else {
                    var start = Rail.at(world, x + 227, y - 8, z + 19);
                    test.log("Descent approach occupied " + (start != null && start.occupied()) + ", lower section loaded "
                        + (Blocks.sectionRef(world, x + 300, y - 9, z + 19) != null)
                        + ", mast loaded " + (Blocks.sectionRef(world, x + 321, y - 9, z + 19) != null));
                }
                Rail lead = fast.at(BRAKE), follower = fast.at(BRAKE - 1);
                test.expect(lead.fuelDistance() > 1500 && lead.fuelDistance() < 3200 - BRAKE + START,
                    "a resumed service keeps its time debit while accelerating and braking · " + lead.fuelDistance());
                test.expect(follower != null && follower.index() == 1 && BOX.equals(follower.cargo()),
                    "a server restart retains the coupled follower and its marked freight");
                test.expect(COAL.equals(ordinary.at(BRAKE).cargo()),
                    "a server restart keeps charcoal in transit separate from fuel");
                var ref = Blocks.sectionRef(world, x + BRAKE, y, z);
                var section = ref.getStore().getComponent(ref, ChunkSection.getComponentType());
                test.expect(section.shouldKeepLoaded(), "an occupied service holds its destination section");
                for (int lane : new int[]{0, 8}) {
                    use(lane, BRAKE, null, false, PARKED);
                }
                test.later(5, () -> {
                    var type = ChunkStore.REGISTRY.getData().getResourceType("KineticTrains");
                    var tickets = (RailTickets) world.getChunkStore().getStore().getResource(type);
                    test.expect(tickets.activeSections() == 0 && !section.shouldKeepLoaded(),
                        "parking both trains releases their shared section");
                    finish.run();
                });
            });
        });
    }

    /** Keep the ramp beyond a stopped train's own look-ahead. Only the signal can wake its lower root. */
    private void layDescent() {
        boolean placed = true;
        for (int i = 224; i <= 311; i++) {
            int height = i < 300 ? y - 8 : y - 9;
            var front = i == 300 ? WEST : EAST;
            int kind = i == 224 ? Rail.STOP : i == 300 ? Rail.RAMP : i == 227 || i == 310 ? Rail.SIGNAL : Rail.STRAIGHT;
            var rotation = Arrays.stream(RotationTuple.VALUES)
                .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                    && Direction.of(Blocks.rotate(r, 0, 0, -1)) == front).findFirst().orElseThrow();
            test.place(x + i, height - 1, z + 19, "Rock_Stone", UP);
            placed &= Blocks.place(world, x + i, height, z + 19, Railways.TRACK.get(kind), rotation);
        }
        test.expect(placed, "lay a protected descent at the section seam");
        test.place(x + 321, y - 10, z + 19, "Rock_Stone", UP);
        test.place(x + 321, y - 9, z + 19, RailPost.LIGHT, UP);
        test.later(6, () -> {
            var empty = new SimpleItemContainer((short) 1);
            long track = pack(x + 306, y - 9, z + 19), mast = pack(x + 321, y - 9, z + 19);
            SavedTrain.signal(world, track, mast);
            test.expect(RailPost.linked(world, mast) != null
                && RailOrders.use(world, x + 227, y - 8, z + 19, empty, (short) 0, true) == CHAIN_POST,
                "guard the descent with a chain signal leading to a linked exit lamp");
            test.expect(RailOrders.use(world, x + 310, y - 9, z + 19, empty, (short) 0, false) == HOLD,
                "hold the final signal below the seam");
        });
    }

    private boolean descentComplete() {
        var end = Rail.at(world, x + 310, y - 9, z + 19);
        return end != null && end.occupied() && end.phase() == 0 && end.speed() == 0;
    }

    private boolean stopped(Run line) {
        Rail r = line.at(BRAKE);
        return r != null && r.occupied() && r.index() == 0 && r.phase() == 0 && r.speed() == 0;
    }

    private void prepare() {
        for (int i = 0; i <= (BRAKE + 3) / 32; i++) {
            int chunk = i;
            test.step(15 + 3 * i, () -> lay(chunk));
        }
        test.step(58, this::dispatch);
    }

    int tuning() {
        service.cap = 12;
        express.cap = 16;
        for (int i = 0; i < 6; i++) {
            int chunk = i;
            test.step(15 + 3 * i, () -> lay(chunk));
        }
        test.step(40, () -> {
            use(0, START, new ItemStack(Railways.WAGON), true, PARKED);
            use(0, START, COAL, true, FUELED);
            var paid = use(0, START, null, true, RECOVERED);
            use(0, START, paid, true, PARKED);
            test.expect(ordinary.at(START).fuelDistance() == 4096, "saved frame retains the configured charcoal range");
            use(0, START, COAL, true, FUELED);
            test.expect(COAL.equals(use(0, START, COAL, true, FUEL_FULL)) && ordinary.at(START).fuelDistance() == 8192,
                "overfilling a fully charged wagon leaves the last charcoal in hand");
            use(8, START, new ItemStack(CartWorks.FURNACE), true, PARKED);
            use(8, START, COAL.withQuantity(2), false, LOADED);
            use(8, START, null, false, RELEASED);
            service.start();
            express.start();
        });
        test.step(72, () -> {
            for (int i = START + 1; i < 20; i++) {
                var engine = fast.at(i);
                if (engine == null || !engine.occupied()) continue;
                double paid = engine.fuelDistance() + i - START + engine.phase() / 12d;
                test.expect(Math.abs(paid - 4096) < .0001 && COAL.equals(engine.cargo()),
                    "a moving furnace burns one charcoal at the same configured rate, got " + paid);
                return;
            }
            test.expect(false, "find the moving furnace cart");
        });
        for (int i = 41; i <= 731; i++) test.step(i, () -> {
            service.observe();
            express.observe();
        });
        test.step(732, () -> {
            service.finish();
            express.finish();
        });
        return 736;
    }

    int schedule() {
        new TrainLimitTests(test, world, x, y + 17, z).schedule(false);
        prepare();
        test.step(58, () -> { service.start(); express.start(); });
        for (int i = 59; i <= 781; i++) test.step(i, () -> {
            ordinary.observe();
            fast.observe();
            service.observe();
            express.observe();
        });
        test.step(782, () -> {
            ordinary.finish();
            fast.finish();
            service.finish();
            express.finish();
        });
        return new LongRouteTests(test, world, x, y + 8, z).schedule();
    }

    // A running line must keep its speed through green signals and an unrelated platform.
    private int mainTrack(int lane, int i) {
        if (i == BRAKE) return scheduled || lane == 0 ? Rail.STOP : Rail.POWERED;
        if (scheduled) return Rail.STRAIGHT;
        return switch (i - (lane == 0 ? 152 : 278)) {
            case 0 -> Rail.SWITCH;
            case 10 -> Rail.CROSSING;
            case 20 -> Rail.DETECTOR;
            case 30 -> Rail.SIGNAL;
            case 56 -> lane == 0 ? Rail.STOP : Rail.STRAIGHT;
            default -> Rail.STRAIGHT;
        };
    }

    private void lay(int chunk) {
        var rotation = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST)
            .findFirst().orElseThrow();
        boolean placed = true;
        for (int i = Math.max(1, chunk * 32); i < Math.min(32 * (chunk + 1), BRAKE + 4); i++) {
            for (int lane : new int[]{0, 8}) {
                test.place(x + i, y - 1, z + lane, "Rock_Stone", UP);
                if (!Blocks.isClear(Blocks.type(world, x + i, y, z + lane))) test.place(x + i, y, z + lane, "air", UP);
                int kind = mainTrack(lane, i);
                placed &= Blocks.place(world, x + i, y, z + lane, Railways.TRACK.get(kind), rotation);
            }
        }
        if (!scheduled) placed &= service.lay(chunk) && express.lay(chunk);
        test.expect(placed, "lay all main lines across chunk " + chunk);
    }

    private ItemStack use(int lane, int i, ItemStack item, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (!ItemStack.isEmpty(item)) hand.setItemStackForSlot((short) 0, item);
        var result = RailOrders.use(world, x + i, y, z + lane, hand, (short) 0, crouch);
        test.expect(expected == result, "main line " + lane + " at " + i + " expected " + expected + ", got " + result);
        return hand.getItemStack((short) 0);
    }

    private void dispatch() {
        var wagon = new ItemStack(Railways.WAGON, 1);
        use(0, START, wagon, true, PARKED);
        use(0, START, COAL, false, LOADED);
        test.expect(COAL.equals(ordinary.at(START).cargo()) && ordinary.at(START).fuelDistance() == 0,
            "loaded charcoal stays freight unless the operator asks for fuel");
        use(8, START, wagon, true, PARKED);
        var rest = use(8, START, COAL.withQuantity(3), true, FUELED);
        test.expect(COAL.withQuantity(2).equals(rest) && fast.at(START).fuelDistance() == 3200,
            "charging a parked wagon spends exactly one charcoal");
        var paid = use(8, START, null, true, RECOVERED);
        use(8, START, paid, true, PARKED);
        test.expect(fast.at(START).fuelDistance() == 3200, "a charged frame keeps its range after recovery");
        use(8, START, wagon, false, COUPLED);
        use(8, START - 1, BOX, false, LOADED);
        for (int lane : new int[]{0, 8}) {
            if (scheduled || lane == 0) {
                String station = "Terminus " + lane;
                var order = new RailSchedule(List.of(new RailSchedule.Visit(station, RailSchedule.Action.SIGNAL, 0)), false);
                test.expect(RailDispatch.name(world, pack(x + BRAKE, y, z + lane), station)
                    && RailDispatch.program(world, pack(x + START, y, z + lane), order),
                    "save a named route to the last chunk on line " + lane);
            }
        }
        use(0, START, null, false, RELEASED);
        use(8, START, null, false, RELEASED);
    }

    /** Two offsets across a main line. The return bend is inside the braking zone of the station. */
    private final class Bend {
        private static final int FIRST = 141, SECOND = 173, END = 191;
        private final int lane;
        private int cap;
        private int pos = START;
        private double entry, tail, approach, peak;
        private int slopes;
        private String fault = "";

        Bend(int lane, int cap) { this.lane = lane; this.cap = cap; }

        private int column(int i) { return i - (i > FIRST ? 1 : 0) - (i > SECOND ? 1 : 0); }
        private int row(int i) { return lane + (i > FIRST && i <= SECOND ? 1 : 0); }
        private int height(int i) { return i > 94 && i < 111 ? y + 1 : y; }
        private Rail at(int i) { return Rail.at(world, x + column(i), height(i), z + row(i)); }

        boolean lay(int chunk) {
            boolean placed = true;
            for (int i = 1; i <= END + 3; i++) {
                if (column(i) / 32 != chunk) continue;
                int px = x + column(i), pz = z + row(i);
                int kind = i == END ? (this == service ? Rail.STOP : Rail.POWERED)
                    : i == 94 || i == 111 ? Rail.RAMP
                    : i == FIRST || i == FIRST + 1 || i == SECOND || i == SECOND + 1 ? Rail.CURVE : Rail.STRAIGHT;
                Direction front = i == FIRST ? SOUTH : i == FIRST + 1 ? NORTH : i == SECOND || i == 111 ? WEST : EAST;
                var rotation = Arrays.stream(RotationTuple.VALUES)
                    .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                        && Direction.of(Blocks.rotate(r, 0, 0, -1)) == front).findFirst().orElseThrow();
                test.place(px, height(i) - 1, pz, "Rock_Stone", UP);
                placed &= Blocks.place(world, px, height(i), pz, Railways.TRACK.get(kind), rotation);
            }
            return placed;
        }

        void start() {
            var wagon = new ItemStack(Railways.WAGON, 1);
            use(lane, START, wagon, true, PARKED);
            if (this == express) use(lane, START, COAL, true, FUELED);
            use(lane, START, wagon, false, COUPLED);
            use(lane, START - 1, BOX, false, LOADED);
            if (this == service) {
                var order = new RailSchedule(List.of(new RailSchedule.Visit("Quay", RailSchedule.Action.SIGNAL, 0)), false);
                test.expect(RailDispatch.name(world, pack(x + column(END), y, z + lane), "Quay")
                    && RailDispatch.program(world, pack(x + START, y, z + lane), order),
                    "dispatch a two-car train to a station past the return bend");
            }
            use(lane, START, null, false, RELEASED);
        }

        void observe() {
            if (!fault.isEmpty()) return;
            int before = pos;
            while (pos <= before + 4 && (at(pos) == null || !at(pos).occupied() || at(pos).index() != 0)) pos++;
            if (pos > before + 4) {
                fault = "lost lead after " + before;
                return;
            }
            Rail head = at(pos), follower = at(pos - 1);
            if (follower == null || follower.index() != 1 || !BOX.equals(follower.cargo()) || follower.phase() != head.phase()) {
                fault = "lost the coupled wagon or its cargo at " + pos;
            }
            double speed = head.speed();
            if (pos == 94 || pos == 95 || pos == 111 || pos == 112) {
                if (speed != cap) fault = "expected " + cap + " on a grade at " + pos + ", reached " + speed;
                slopes |= 1 << (pos < 100 ? pos - 94 : pos - 109);
            }
            if (pos < FIRST) peak = Math.max(peak, speed);
            if (pos == FIRST) entry = Math.max(entry, speed);
            if (pos == FIRST + 2) tail = Math.max(tail, speed);
            if (pos == SECOND) approach = Math.max(approach, speed);
            if ((pos >= FIRST && pos <= FIRST + 2 || pos >= SECOND && pos <= SECOND + 2) && speed > cap + .0001) {
                fault = "exceeded " + cap + " at " + pos + " going " + speed;
            }
        }

        void finish() {
            if (!test.expect(fault.isEmpty(), "hold the curve limit for the whole consist " + cap + " " + fault)) return;
            test.expect(slopes == 15, "both carriages traverse both grades at the curve limit " + cap);
            test.expect(peak > cap && entry == cap && tail == cap,
                "brake from " + peak + " to " + cap + " through both cars, got " + entry + " and " + tail);
            if (this == service) test.expect(approach > 0 && approach < cap,
                "brake for the station before the second offset, approach " + approach);
            test.expect(pos == END && at(pos).phase() == 0 && at(pos).speed() == 0 && !at(pos + 1).occupied(),
                "centre the train after both bends on line " + lane + ", reached " + pos);
        }
    }

    private final class Run {
        private final int lane, limit;
        private int pos = START;
        private double previous = START, top, measured;
        private int ticksAtLimit, movingTicks;
        private double distanceAtLimit;
        private String fault = "";
        private boolean arrived;

        Run(int lane, int limit) { this.lane = lane; this.limit = limit; }
        Rail at(int i) { return Rail.at(world, x + i, y, z + lane); }

        void observe() {
            if (!fault.isEmpty()) return;
            int before = pos;
            while (pos <= before + 5 && (at(pos) == null || !at(pos).occupied() || at(pos).index() != 0)) pos++;
            if (pos > before + 5) {
                fault = "missing lead from " + before;
                return;
            }
            Rail head = at(pos);
            double now = pos + head.phase() / 12d;
            if (head.kind() == Rail.STOP && head.speed() > 0) {
                var passing = SignalReadings.read(world, x + pos, y, z + lane, SignalReadings.Kind.AUTO);
                if (passing == null || passing.level() != 0) fault = "passing traffic triggered the station comparator at " + pos;
            }
            if (now < previous || now - previous > limit / (double) world.getTps() + .084 || pos > BRAKE) {
                fault = "unexpected travel " + previous + " to " + now;
            }
            if (lane != 0) {
                if (now > previous) movingTicks++;
                Rail tail = at(pos - 1);
                if (tail == null || tail.index() != 1 || tail.phase() != head.phase() || !BOX.equals(tail.cargo())
                    || Math.abs(head.fuelDistance() - (3200 - 40.0 * movingTicks / world.getTps())) > 1e-6) {
                    fault = "lost a frame, cargo or fuel at " + now + " · " + movingTicks + " moving ticks, " + head.fuelDistance() + " left";
                }
            }
            if (pos > START + 2 && at(pos - 2).occupied()) fault = "abandoned a copy behind " + pos;
            if (!scheduled && (lane == 0 ? now >= 150 && now <= 210 : now >= 276 && now <= 312)
                && head.speed() != limit) fault = "speed dropped to " + head.speed() + " at " + now;
            top = Math.max(top, head.speed());
            if (head.speed() == limit && ticksAtLimit < world.getTps()) {
                distanceAtLimit += now - previous;
                if (++ticksAtLimit == world.getTps()) measured = distanceAtLimit;
            }
            previous = now;
            if (pos == BRAKE && head.phase() == 0 && head.speed() == 0) arrived = true;
        }

        void finish() {
            if (!test.expect(fault.isEmpty(), "continuous ownership at " + limit + " blocks/s " + fault)) return;
            test.expect(top == limit && Math.abs(measured - limit) < .084,
                "actual one-second travel at " + limit + " blocks/s, measured " + measured + ", peak " + top);
            test.expect(arrived && pos == BRAKE && at(pos).phase() == 0 && !at(pos + 1).occupied(),
                "train brakes exactly at its destination after a fast approach, stopped at " + previous);
            if (at(pos).kind() == Rail.STOP) {
                var stopped = SignalReadings.read(world, x + pos, y, z + lane, SignalReadings.Kind.AUTO);
                test.expect(stopped != null && stopped.level() == 15, "the station comparator reaches full strength at rest");
            }
            Rail copy = Rail.CODEC.decode(Rail.CODEC.encode(at(pos), new ExtraInfo()), new ExtraInfo());
            if (lane == 0) {
                test.expect(copy.fuelDistance() == 0 && COAL.equals(copy.cargo()), "normal service preserves coal as cargo");
            } else {
                test.expect(Math.abs(copy.fuelDistance() - (3200 - 40.0 * movingTicks / world.getTps())) < 1e-6
                        && at(pos).clone().fuelDistance() == copy.fuelDistance(),
                    "fuel charged once per moving tick for the whole train survives save, copy and stopped time");
            }
        }
    }
}
