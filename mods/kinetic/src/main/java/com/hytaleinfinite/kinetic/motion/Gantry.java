package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSpans;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** A continuous lead screw has one clock, even with opposite-facing sections and multiple carriages. */
final class Gantry {
    private Gantry() {}

    static void setup() {
        KineticSpans.registerCorner(GANTRY, Gantry::outputs);
        KineticSpans.registerCorner(CARRIAGE, Gantry::socket);
        KineticSpans.registerCorner(MobileWorkshop.CAR, Gantry::socket);
    }

    /** A braked screw shares the actual motor budget with each perpendicular output. */
    private static LongList outputs(World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        var drive = LinearDrive.at(world, pos);
        if (drive == null || !drive.gantryOutput) return LongList.of();
        var cars = new LongArrayList(4);
        int axis = facing(world, pos).axis();
        for (Direction side : Direction.ALL) {
            if (side.axis() == axis) continue;
            long next = BlockPos.offset(pos, side);
            if (rides(world, next, side)) cars.add(next);
        }
        return cars;
    }

    private static LongList socket(World world, int x, int y, int z) {
        long car = BlockPos.pack(x, y, z);
        Direction side = facing(world, car);
        long pos = BlockPos.offset(car, side.opposite());
        if (!GANTRY.equals(id(world, pos)) || facing(world, pos).axis() == side.axis()) return LongList.of();
        var drive = LinearDrive.at(world, pos);
        return drive != null && drive.gantryOutput ? LongList.of(pos) : LongList.of();
    }

    static boolean shaft(World world, long pos, Direction axis) {
        return GANTRY.equals(id(world, pos)) && facing(world, pos).axis() == axis.axis();
    }

    static boolean rides(World world, long pos, Direction side) {
        String name = id(world, pos);
        return (CARRIAGE.equals(name) || MobileWorkshop.CAR.equals(name)) && facing(world, pos) == side;
    }

    private static Direction positive(World world, long pos) {
        Direction axis = facing(world, pos);
        return axis.sign() > 0 ? axis : axis.opposite();
    }

    private static long start(World world, long pos, Direction axis) {
        while (shaft(world, BlockPos.offset(pos, axis.opposite()), axis)) {
            pos = BlockPos.offset(pos, axis.opposite());
        }
        return pos;
    }

    static double displacement(World world, long car) {
        if (!GantryDisplays.hidden(world, car)) {
            return 0;
        }
        Direction side = facing(world, car);
        long socket = BlockPos.offset(car, side.opposite());
        if (!rides(world, car, side) || !GANTRY.equals(id(world, socket))) {
            return 0;
        }
        LinearDrive first = LinearDrive.at(world, start(world, socket, positive(world, socket)));
        long carrier = GantryDisplays.carrier(world, car);
        if (first != null && first.passage != null && first.passage.loads.containsKey(carrier)) {
            return first.passage.displacement(carrier);
        }
        return 0;
    }

    static boolean configure(World world, long pos, StopMode mode) {
        Direction axis = positive(world, pos);
        long base = start(world, pos, axis);
        for (long part = base; shaft(world, part, axis); part = BlockPos.offset(part, axis)) {
            if (LinearDrive.at(world, part) == null) return false;
        }
        for (long part = base; shaft(world, part, axis); part = BlockPos.offset(part, axis)) {
            var drive = LinearDrive.at(world, part);
            if (drive.stopMode == mode) continue;
            drive.stopMode = mode;
            changed(world, part);
        }
        return true;
    }

    /** Each face can have a different home, even on a screw that changes orientation halfway along. */
    static boolean placeAtRest(World world, long car) {
        var side = facing(world, car);
        long shaft = BlockPos.offset(car, side.opposite());
        var drive = LinearDrive.at(world, shaft);
        return drive != null && (drive.stopMode == StopMode.PLACE || drive.stopMode == StopMode.HOME
            && (drive.carriageTravel.length == 0 || drive.carriageTravel[side.ordinal()] == 0));
    }

    private static void advanceHome(World world, long from, long to, Direction side, int step) {
        var before = LinearDrive.at(world, from);
        var after = LinearDrive.at(world, to);
        if (before == null || after == null) return;
        int slot = side.ordinal();
        int travelled = before.carriageTravel.length == 0 ? 0 : before.carriageTravel[slot];
        if (travelled != 0) {
            before.carriageTravel[slot] = 0;
            changed(world, from);
        }
        if (after.carriageTravel.length == 0) after.carriageTravel = new int[6];
        after.carriageTravel[slot] = travelled + step;
        changed(world, to);
    }

    private record Socket(int section, Direction side) {}

    /** Only carriages in the same attached frame and on this continuous shaft share its clock. */
    private static final class Group {
        final LongSet partners = new LongOpenHashSet();
        final ArrayList<Socket> sockets = new ArrayList<>();
        boolean workshop;

        boolean atEnd(int last) {
            for (var socket : sockets) if (socket.section == last) return true;
            return false;
        }

        void advance(World world, LongList track, int step) {
            // Copy the leading home first. Adjacent mounts can trade the same physical shaft cell.
            sockets.sort(Comparator.comparingInt(socket -> -step * socket.section));
            for (var socket : sockets) {
                advanceHome(world, track.getLong(socket.section), track.getLong(socket.section + step), socket.side, step);
            }
        }
    }

    private static Group group(World world, long[] load, LongList track, int section, Direction side) {
        Group group = null;
        for (int i = 1; i < load.length; i++) {
            long part = load[i];
            String id = id(world, part);
            if (!CARRIAGE.equals(id) && !MobileWorkshop.CAR.equals(id)) continue;
            Direction face = facing(world, part);
            int other = track.indexOf(BlockPos.offset(part, face.opposite()));
            if (other < 0) continue;
            if (group == null) {
                group = new Group();
                group.sockets.add(new Socket(section, side));
            }
            group.partners.add(part);
            group.workshop |= MobileWorkshop.CAR.equals(id);
            group.sockets.add(new Socket(other, face));
        }
        return group;
    }

    static String reverse(World world, long pos) {
        Direction axis = positive(world, pos);
        pos = start(world, pos, axis);
        LinearDrive first = LinearDrive.at(world, pos);
        if (first == null) {
            return "waiting";
        }
        boolean reverse = !first.reverse;
        for (; shaft(world, pos, axis); pos = BlockPos.offset(pos, axis)) {
            LinearDrive drive = LinearDrive.at(world, pos);
            if (drive != null) {
                drive.reverse = reverse;
                drive.travel = 0;
                changed(world, pos);
            }
        }
        return reverse ? "reversed" : "normal";
    }

    static void tick(World world, long base, LinearDrive first, LongSet claimed) {
        Direction axis = positive(world, base);
        // Starting at the low end means a carriage can never catch a second step on the next section.
        if (shaft(world, BlockPos.offset(base, axis.opposite()), axis)) {
            first.passage = null;
            return;
        }
        float rate = rpm(world, base) * facing(world, base).sign();
        boolean braked = false, manual = false, ready = true, servicing = false;
        StopMode mode = first.stopMode;
        LongArrayList track = new LongArrayList();
        for (long pos = base; shaft(world, pos, axis); pos = BlockPos.offset(pos, axis)) {
            track.add(pos);
            braked |= signal(world, pos);
            manual |= MotionControl.brakes(world, pos);
            LinearDrive drive = LinearDrive.at(world, pos);
            ready &= drive != null && rpm(world, pos) * facing(world, pos).sign() == rate;
            servicing |= drive != null && drive.servicing != 0;
            if (drive == null) continue;
            if (mode == StopMode.HOLD) mode = drive.stopMode;
            if (drive.carriageTravel.length != 0) {
                for (Direction side : Direction.ALL) {
                    if (drive.carriageTravel[side.ordinal()] == 0) continue;
                    long car = BlockPos.offset(pos, side);
                    if (loaded(world, car) && !rides(world, car, side)) {
                        drive.carriageTravel[side.ordinal()] = 0;
                        changed(world, pos);
                    }
                }
            }
        }
        boolean switched = false;
        for (long pos : track) {
            var drive = LinearDrive.at(world, pos);
            if (drive == null) continue;
            if (drive.stopMode != mode) {
                drive.stopMode = mode;
                changed(world, pos);
            }
            if (drive.gantryOutput == braked) continue;
            drive.gantryOutput = braked;
            KineticNetworks.of(world).markDirtyAround(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            switched = true;
        }
        // Let the power network release the tools before taking the next travel step.
        double distance = ready && !braked && !manual && !switched ? first.distance(rate, world.getTps()) : 0;
        int step = distance == 0 ? 0 : first.advance(rate, world.getTps());
        // Only a successful translation starts a passage. Blocked and docked cars stop at the endpoint.
        Passage previous = first.passage;
        if (previous != null && (step != 0 || !previous.advance(world, axis, track, distance, claimed))) {
            first.passage = null;
        }
        boolean starting = distance != 0 && previous == null && Math.abs(first.travel - distance) < 1e-9;
        if (step == 0 && !world.getPlayerRefs().isEmpty() && (starting || ((world.getTick() + base) & 7) == 0)) {
            // Fit either carriage while the brake is on. Starting then only changes position,
            // even if the first thing the player does is release a paused load button.
            for (long shaft : track) {
                for (Direction side : Direction.ALL) {
                    if (side.axis() == axis.axis()) continue;
                    long car = BlockPos.offset(shaft, side);
                    if (!claimed.contains(car) && rides(world, car, side) && !GantryDisplays.hidden(world, car)) {
                        boolean workshop = MobileWorkshop.CAR.equals(id(world, car));
                        long[] load = MotionGroup.carriage(world, car, shaft, workshop, GantryDisplays.parkedLoad(world, car));
                        if (load.length != 0 && supported(world, load, axis, true, track) && GantryDisplays.keepRig(world, load)) {
                            GantryDisplays.fit(world, load, axis);
                        }
                    }
                }
            }
        }
        if (distance == 0) {
            for (long pos : track) {
                LinearDrive drive = LinearDrive.at(world, pos);
                if (drive != null) {
                    drive.issue = null;
                    drive.status = manual ? MotionControl.STOP : braked ? "Signal brake" : "Stopped";
                }
            }
            return;
        }
        changed(world, base);
        if (step == 0 && !servicing) {
            return;
        }
        Direction way = distance > 0 ? axis : axis.opposite();
        // A stopped tool or a partial transfer must not repeat at every supporting carriage.
        LongSet visited = null;
        // Leading cars leave first. A moved car is never picked up again on this pass.
        for (int i = 0; i < track.size(); i++) {
            int index = way == axis ? track.size() - 1 - i : i;
            long pos = track.getLong(index);
            LinearDrive drive = LinearDrive.at(world, pos);
            int active = drive.servicing;
            if (step == 0 && active == 0) {
                continue;
            }
            drive.servicing = 0;
            drive.issue = null;
            drive.status = "Screw turning " + way;
            boolean moved = false, blocked = false;
            for (Direction side : Direction.ALL) {
                int bit = 1 << side.ordinal();
                if (side.axis() == axis.axis() || step == 0 && (active & bit) == 0) {
                    continue;
                }
                long car = BlockPos.offset(pos, side);
                if (!rides(world, car, side) || claimed.contains(car) || visited != null && visited.contains(car)) {
                    continue;
                }
                boolean workshop = MobileWorkshop.CAR.equals(id(world, car));
                long carrier = GantryDisplays.carrier(world, car);
                Load last = previous == null ? null : previous.loads.get(carrier);
                long[] prior = last != null ? last.cells : GantryDisplays.parkedLoad(world, carrier);
                var report = AssemblyIssue.watching(drive);
                long[] load = report.call(() -> MotionGroup.carriage(world, car, pos, workshop, prior));
                Group shared = group(world, load, track, index, side);
                if (shared != null) {
                    if (visited == null) visited = new LongOpenHashSet();
                    visited.addAll(shared.partners);
                }
                if (paused(world, load)) {
                    drive.status = MotionControl.STOP;
                    continue;
                }
                boolean end = i == 0 || shared != null && shared.atEnd(way == axis ? track.size() - 1 : 0);
                if (load.length == 0 || !report.call(() -> supported(world, load, way, end, track))) {
                    if (workshop) {
                        drive.status = "Check load, anchors and track";
                    } else {
                        blocked = true;
                    }
                    continue;
                }
                if (workshop || shared != null && shared.workshop || MotionGroup.tools(world, load)) {
                    if (!MotionGroup.supportedOnlyBy(world, load, car, LongSet.of(),
                            shared == null ? LongSet.of() : shared.partners)) {
                        drive.status = "Keep all working carriages on one continuous shaft";
                        continue;
                    }
                    var result = WorkshopStep.run(world, load, way, claimed, end, step != 0,
                        Math.abs(distance) * world.getTps());
                    drive.status = result.status();
                    if (result.servicing()) {
                        drive.servicing |= bit;
                    }
                    if (!result.moved()) {
                        continue;
                    }
                } else if (step == 0 || end) {
                    drive.status = "End of track";
                    continue;
                } else if (!report.call(() -> MotionGroup.move(world, load, way, claimed))) {
                    blocked = true;
                    continue;
                }
                // Both kinds of carriage have now landed their entire load, including any fitted boxes.
                long[] landed = MotionGroup.commit(world, load, way);
                if (shared == null) advanceHome(world, pos, track.getLong(index + step), side, step);
                else shared.advance(world, track, step);
                moved = true;
                if (first.passage == null) {
                    first.passage = new Passage(axis, first.travel - step, world.getTick());
                }
                first.passage.add(world, load, landed, side, index + step);
            }
            if (moved) {
                sound(world, pos);
            }
            if (blocked) {
                drive.status = "Carriage blocked";
            }
        }
    }

    /**
     * The screw pays for one whole move before a carriage leaves. Collision, tools and cargo
     * move together in that transaction. The picture follows one cell behind the winding,
     * including the fractional overshoot, so the next commit never resets its visible speed.
     */
    static final class Passage {
        private final Direction axis;
        private final Map<Long, Load> loads = new LinkedHashMap<>();
        private Long2DoubleOpenHashMap braking;
        private double offset;
        private long tick;

        Passage(Direction axis, double offset, long tick) {
            this.axis = axis;
            this.offset = offset;
            this.tick = tick;
        }

        private double displacement(long car) {
            return braking == null ? offset : braking.getOrDefault(car, offset);
        }

        void add(World world, long[] sources, long[] cells, Direction side, int section) {
            LongOpenHashSet vacated = new LongOpenHashSet(sources);
            String[] names = new String[cells.length];
            for (int i = 0; i < cells.length; i++) {
                vacated.remove(cells[i]);
                names[i] = id(world, cells[i]);
            }
            loads.put(cells[0], new Load(cells, names, vacated.toLongArray(), side, section));
            GantryDisplays.show(world, sources, cells, axis, offset);
        }

        boolean advance(World world, Direction current, LongArrayList track, double distance, LongSet claimed) {
            if (current != axis || world.getTick() != tick + 1) {
                return false;
            }
            tick++;
            // A brake or reversal forbids another advance but cannot undo a paid cargo transfer.
            // Finish that cell in at most six frames, even on loss of power at very low RPM.
            double speed = offset * distance < 0 ? Math.abs(distance) : Math.max(Math.abs(distance), 1.0 / 6);
            double remaining = Math.abs(offset) - speed;
            if (remaining <= 1e-9) {
                return false;
            }
            loads.values().removeIf(load -> {
                if (!load.intact(world, track, claimed)) return true;
                long car = load.cells[0];
                if ((braking == null || !braking.containsKey(car)) && !load.stopped(world)) return false;
                // A panel on just one load must not change the screw speed for all the others.
                double coast = Math.abs(displacement(car)) - Math.max(speed, 1.0 / 6);
                if (coast <= 1e-9) return true;
                if (braking == null) braking = new Long2DoubleOpenHashMap();
                braking.put(car, Math.copySign(coast, offset));
                return false;
            });
            offset = Math.copySign(remaining, offset);
            for (Load load : loads.values()) {
                for (long cell : load.cells) {
                    claimed.add(cell);
                }
                for (long cell : load.vacated) {
                    claimed.add(cell);
                }
                GantryDisplays.show(world, load.cells, load.cells, axis, displacement(load.cells[0]));
            }
            return !loads.isEmpty();
        }
    }

    /** Remember the committed shape. Rediscovering neighbours in flight could pick up new cargo. */
    private record Load(long[] cells, String[] names, long[] vacated, Direction side, int section) {
        boolean stopped(World world) {
            for (int i = 0; i < cells.length; i++) {
                if (CONTROL.equals(names[i]) && MotionControl.stopsLoad(world, cells[i])) return true;
            }
            return false;
        }

        boolean intact(World world, LongArrayList track, LongSet claimed) {
            // A failed display falls back to the placed load. Avoid respawning parts every frame.
            if (!GantryDisplays.hidden(world, cells[0]) || section >= track.size()
                || BlockPos.offset(track.getLong(section), side) != cells[0]
                || !rides(world, cells[0], side)) {
                return false;
            }
            for (int i = 0; i < cells.length; i++) {
                long cell = cells[i];
                if (claimed.contains(cell) || !names[i].equals(id(world, cell))) {
                    return false;
                }
            }
            // The trailing edge may have unloaded or been filled by another player.
            for (long cell : vacated) {
                if (claimed.contains(cell) || !empty(world, cell)) {
                    return false;
                }
            }
            return true;
        }
    }

    private static boolean supported(World world, long[] load, Direction way, boolean stopped, LongList track) {
        LongSet members = null;
        for (long part : load) {
            String name = id(world, part);
            if (CARRIAGE.equals(name) || MobileWorkshop.CAR.equals(name)) {
                Direction side = facing(world, part);
                long socket = BlockPos.offset(part, side.opposite());
                if (part != load[0] && MobileWorkshop.CAR.equals(name) && !track.contains(socket))
                    return AssemblyIssue.fail(world, part, "Work carriages need one continuous shaft");
                if (part != load[0] && GANTRY.equals(id(world, socket)) && facing(world, socket).axis() != side.axis()) {
                    if (members == null) members = new LongOpenHashSet(load);
                    if (members.contains(socket)) continue;
                }
                if (side.axis() == way.axis() || !shaft(world, socket, way))
                    return AssemblyIssue.fail(world, socket, "Missing carriage support");
                if (!stopped && !shaft(world, BlockPos.offset(socket, way), way)) {
                    return AssemblyIssue.fail(world, BlockPos.offset(socket, way), "Missing shaft ahead");
                }
            }
        }
        return true;
    }
}
