package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.ints.Int2LongMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Wagon.HALF;

/** Clearance follows the same rail joints, axle heights and rigid carriage chords as the displays. */
final class WagonClearance {
    private static final double FLUSH = 1e-7;

    private WagonClearance() {}

    /** Check the physical frame before accepting payment, including the other car's overhang.
     * The rail being clicked may be empty while the wheels next door still occupy it. */
    static boolean fits(World world, long pos, Rail rail, Wagon wagon, long couplingEnd) {
        if (!rail.broad()) return true;
        var pose = WagonPose.at(world, pos, wagon);
        var footprint = new LongOpenHashSet();
        if (!RailContacts.gauge(footprint, RailPlatformShape.chassis(wagon, rail.gauge()), pose, pose)) return false;
        followGrade(world, new Track(pos, wagon.in, wagon.out, wagon.grade), footprint, wagon.extended);
        // On a grade two adjoining frames share a voxel at the joint. TrainFormation
        // checks the spacing to that one partner. All other cars still block placement.
        return (!wagon.extended || RailSpace.open(world, LongSet.of(pos), footprint))
            && !Railways.intersects(world, pos, couplingEnd, footprint);
    }

    /** A spacer has a route, but no physical footprint. Its successor still needs its route. */
    private record Track(long pos, Direction in, Direction out, int grade) {
        static Track of(Train.Car car) {
            var w = car.wagon();
            return new Track(car.pos(), w.in, w.out, w.grade);
        }

        WagonPose at(World world, double phase) {
            return WagonPose.at(world, pos, in, out, phase, grade);
        }
    }

    record Frame(WagonPose chassis, WagonPose body) {}

    private record Segment(Wagon wagon, Track primary, @Nullable Track buddy, int distance) {
        Frame at(World world, double phase) {
            var pose = primary.at(world, phase);
            return new Frame(pose, buddy == null ? pose.deck(wagon) : WagonPose.body(pose, buddy.at(world, phase), distance));
        }

        void append(World world, List<Frame> frames, int start, int end) {
            Frame a = at(world, start), b = at(world, end);
            if (frames.isEmpty() || !frames.getLast().equals(a)) frames.add(a);
            // A freeform span can curve between parallel end tangents, including on the
            // trailing pivot of a rigid deck. Use the same samples for tools and clearance.
            if (!parallel(a.chassis, b.chassis) || !parallel(a.body, b.body)
                || RailBends.flex(world, primary.pos) != null || buddy != null && RailBends.flex(world, buddy.pos) != null) {
                for (double p = start + .5; p < end; p += .5) frames.add(at(world, p));
            }
            frames.add(b);
        }
    }

    static LongSet own(Train train) {
        var own = new LongOpenHashSet(train.cars().size());
        for (var car : train.cars()) own.add(car.pos());
        return own;
    }

    enum Result {
        CLEAR(""), BODY("Wagon body blocked · Clear the space around the track"),
        PERSON("Player or animal on the track · Wait for the line to clear"),
        RIDER("Passenger blocked · Check the space above the deck");

        final String message;
        Result(String message) { this.message = message; }
    }

    /** Check a route without changing a platform reservation or a newly assembled train's status. */
    static boolean placement(Train train) { return check(train, null, null, true) == Result.CLEAR; }

    static Result inspect(Train train, @Nullable Direction nextExit, @Nullable TrainWorkshop workshop) {
        return check(train, nextExit, workshop, false);
    }

    private static Result check(Train train, @Nullable Direction nextExit, @Nullable TrainWorkshop workshop, boolean placing) {
        var cars = train.cars();
        var head = train.head();
        var world = train.world();
        int phase = head.wagon().phase;
        int end = phase < 0 ? Math.min(0, phase + train.pace()) : phase == 0 ? HALF : Math.min(HALF, phase + train.pace());
        if (placing || workshop != null && workshop.stationary()) end = phase;
        Track next = null;
        if (end == HALF && nextExit != null) {
            Direction out = head.wagon().out;
            long pos = RailGrade.step(world, head.pos(), out);
            if (!RailGrade.joins(world, head.pos(), out, pos)) return Result.BODY;
            next = new Track(pos, out.opposite(), nextExit, RailGrade.grade(world, pos, nextExit));
        }
        var tracks = new Track[cars.size()];
        for (int i = 0; i < tracks.length; i++) tracks[i] = Track.of(cars.get(i));
        var all = new LongOpenHashSet();
        var cells = new LongOpenHashSet();
        var footprint = new LongOpenHashSet();
        var frames = new ArrayList<Frame>(26);
        // An operating tool gets its normal obstruction checks before its stroke. Shunting,
        // placing, taking up couplers and lowering always need real space for the whole load.
        boolean crossing = !placing && workshop == null && KineticSettings.current().trainPassThroughBlocks()
            && (head.wagon().schedule != null || RailRiders.driven(train));
        var impact = !placing && workshop == null ? TrainImpact.moving(train) : null;
        var protectedCells = crossing ? new LongOpenHashSet() : null;
        var riders = crossing ? new LongOpenHashSet() : null;
        for (int i = 0; i < cars.size(); i++) {
            var car = cars.get(i);
            var w = car.wagon();
            if (w.spacer) continue;
            var sweep = RailRiders.withSeats(world, w);
            if (sweep != null && sweep.standing != 0) return Result.BODY;
            int distance = w.body == null ? 0 : w.buddy;
            int mate = i + distance;
            if (distance != 0 && (mate < 0 || mate >= tracks.length || cars.get(mate).wagon().spacer
                || cars.get(mate).wagon().buddy != -distance)) return Result.BODY;
            frames.clear();
            new Segment(w, tracks[i], distance == 0 ? null : tracks[mate], distance).append(world, frames, phase, end);
            if (next != null) {
                // Every follower takes the exact tile its predecessor vacates, including a switch or ramp.
                var ahead = i == 0 ? next : tracks[i - 1];
                var other = distance == 0 ? null : mate == 0 ? next : tracks[mate - 1];
                new Segment(w, ahead, other, distance).append(world, frames, -HALF, 0);
            }
            cells.clear();
            if (riders != null) riders.clear();
            if (sweep != null) {
                int count = w.body == null ? 1 : w.body.parts().size();
                if (workshop != null && !workshop.project(car, frames, sweep, count)) return Result.BODY;
                for (int j = 1; j < frames.size(); j++) {
                    if (!sweep(cells, sweep, count, frames.get(j - 1).body, frames.get(j).body, riders, null, w.workshop)) return Result.BODY;
                }
            }
            if (riders != null) cells.addAll(riders);
            var contact = RailContacts.inspect(train, car, frames, cells, riders, impact);
            if (contact != Result.CLEAR) return contact;
            // Keep a free-standing driver's panel accessible from the trackside.
            if (protectedCells != null) {
                boolean panel = w.fitting != null && RailSeat.CAB.equals(w.fitting.getItemId());
                protectedCells.addAll(panel ? cells : riders);
            }
            if (placing || car.rail().broad()) {
                footprint.clear();
                var chassis = RailPlatformShape.chassis(w, car.rail().gauge());
                for (int j = 1; j < frames.size(); j++) {
                    if (!RailContacts.gauge(footprint, chassis, frames.get(j - 1).chassis, frames.get(j).chassis)) return Result.BODY;
                }
                followGrade(world, tracks[i], footprint, w.extended);
                if (next != null) followGrade(world, i == 0 ? next : tracks[i - 1], footprint, w.extended);
                all.addAll(footprint);
            }
            all.addAll(cells);
        }
        if (workshop != null) return workshop.work(own(train), all) ? Result.CLEAR : Result.BODY;
        if (!all.isEmpty()) {
            var own = own(train);
            if (!RailSpace.open(world, own, all, protectedCells) || Railways.intersects(world, own, all)) return Result.BODY;
        }
        if (impact != null) impact.apply(train);
        return Result.CLEAR;
    }

    /**
     * The two chassis samples can straddle a step. The low sample projects into the
     * foundation of the next sleeper. Test those columns at the upper rail height.
     * This applies only to the chassis, never to carried blocks or people.
     */
    private static void followGrade(World world, Track track, LongSet footprint, boolean extended) {
        if (extended) {
            // A full bogie reaches two sleepers from its pivot. Follow only joined
            // sockets so a bridge above an unrelated line never clears that line.
            if (track.in == track.out.opposite()) liftFoundation(track.pos, track.out, footprint);
            followAxle(world, track.pos, track.in, footprint);
            followAxle(world, track.pos, track.out, footprint);
            return;
        }
        if (track.grade == 0) return;
        Direction up = track.grade > 0 ? track.out : track.in;
        long next = RailGrade.step(world, track.pos, up);
        if (y(next) != y(track.pos) + 1 || !RailGrade.joins(world, track.pos, up, next)) return;
        for (int side = -1; side <= 1; side++) {
            long support = offset(next, up.dz * side, -1, up.dx * side);
            if (footprint.remove(support)) footprint.add(offset(support, Direction.UP));
        }
    }

    private static void followAxle(World world, long pivot, Direction side, LongSet footprint) {
        long pos = pivot;
        for (int step = 0; step < 2; step++) {
            long next = RailGrade.step(world, pos, side);
            if (!RailGrade.joins(world, pos, side, next)) return;
            liftFoundation(next, side, footprint);
            pos = next;
        }
    }

    // The pitched projection can also dip below the level sleepers *behind* a ramp.
    // Keep the running level itself in the test, including both side lanes.
    private static void liftFoundation(long pos, Direction axis, LongSet footprint) {
        for (int lane = -1; lane <= 1; lane++) {
            long rail = offset(pos, axis.dz * lane, 0, axis.dx * lane);
            for (int dy = 1; dy <= 2; dy++) {
                if (footprint.remove(offset(rail, 0, -dy, 0))) footprint.add(rail);
            }
        }
    }

    /** Other consists test this wagon's current footprint, never a projected route. */
    static boolean intersects(World world, long pos, Wagon car, LongSet cells) {
        if (car.spacer || cells.isEmpty()) return false;
        var chassis = WagonPose.at(world, pos, car);
        var rail = Railways.at(world, pos);
        if (rail == null || RailContacts.chassisIntersects(chassis, car, rail.gauge(), cells)) return true;
        var sweep = RailRiders.withSeats(world, car);
        if (sweep == null) return false;
        var pose = car.body == null ? chassis : WagonPose.loadedBody(world, pos, car);
        if (pose == null) return false; // An unloaded partner has no displayed body.
        var occupied = new LongOpenHashSet();
        if (!sweep(occupied, sweep, car.body == null ? 1 : car.body.parts().size(), pose, pose, null, null, car.workshop)) return true;
        for (long cell : occupied) if (cells.contains(cell)) return true;
        return false;
    }

    private static boolean parallel(WagonPose a, WagonPose b) {
        return a.dx() == b.dx() && a.dz() == b.dz() && a.pitch() == b.pitch();
    }

    /** Three perpendicular unit axes of the actual tilted cell. */
    private record Basis(Vector3d right, Vector3d up, Vector3d front, double rx, double ry, double rz) {
        static Basis at(WagonPose p) {
            double c = Math.cos(p.pitch()), s = Math.sin(p.pitch());
            double sum = c + Math.abs(s);
            return new Basis(new Vector3d(p.dz(), 0, -p.dx()), new Vector3d(-s * p.dx(), c, -s * p.dz()),
                new Vector3d(c * p.dx(), s, c * p.dz()), .5 * (Math.abs(p.dz()) + sum * Math.abs(p.dx())),
                .5 * sum, .5 * (Math.abs(p.dx()) + sum * Math.abs(p.dz())));
        }

        double radius(Vector3d axis) {
            return .5 * (Math.abs(right.dot(axis)) + Math.abs(up.dot(axis)) + Math.abs(front.dot(axis)));
        }
    }

    /** Reject empty corners of the world-aligned bounds on each original body axis. */
    private record Axis(Vector3d unit, double first, double last) {
        static Axis of(Vector3d unit, Basis end) {
            double radius = .5 * (Math.abs(unit.x) + Math.abs(unit.y) + Math.abs(unit.z));
            return new Axis(unit, radius + .5, radius + end.radius(unit));
        }

        boolean apart(double x, double y, double z, Vector3d a, Vector3d b, double margin) {
            double start = unit.dot(x - a.x, y - a.y, z - a.z);
            double end = unit.dot(x - b.x, y - b.y, z - b.z);
            return start > first + margin && end > last + margin || start < -first - margin && end < -last - margin;
        }
    }

    /** The outer end of a long carriage swings further than the axle. Bound the arc's
     * deviation from the chord by its radius and the turn angle between samples. */
    static double bend(WagonPose a, WagonPose b) {
        if (parallel(a, b)) return 0;
        double yaw = Math.acos(Math.clamp(a.dx() * b.dx() + a.dz() * b.dz(), -1, 1));
        double angle = yaw + Math.abs(a.pitch() - b.pitch());
        return 1 - Math.cos(angle * .5);
    }

    /** Reserve the panel's full swing before changing the model, even between track joints. */
    static boolean swing(World world, long pos, Wagon car, WagonBody.Part part) {
        var pose = WagonPose.loadedBody(world, pos, car);
        var body = car.body;
        if (pose == null || body == null) return false;
        int index = body.parts().indexOf(part);
        if (index < 0) return false;
        var local = new LongOpenHashSet();
        var cells = new LongOpenHashSet();
        var extent = Basis.at(pose);
        for (long extra : body.swing(index)) {
            int dx = part.dx() + x(extra), dy = part.dy() + y(extra), dz = part.dz() + z(extra);
            if (!WagonBody.inside(dx, dy, dz)) return false;
            local.add(pack(dx, dy, dz));
            var at = pose.center(dx, dy, dz, body.forward());
            if (!volume(cells, at.x - extent.rx + FLUSH, at.y - extent.ry + FLUSH, at.z - extent.rz + FLUSH,
                    at.x + extent.rx - FLUSH, at.y + extent.ry - FLUSH, at.z + extent.rz - FLUSH)) return false;
        }
        for (int i = 0; i < body.parts().size(); i++) {
            if (i == index) continue;
            var other = body.parts().get(i);
            for (long extra : body.shape(i, car.workshop)) {
                if (local.contains(offset(other.local(), x(extra), y(extra), z(extra)))) return false;
            }
        }
        var own = LongSet.of(pos);
        if (!RailSpace.open(world, own, cells) || Railways.intersects(world, own, cells)) return false;
        for (long cell : cells) if (BlockMotion.occupied(world, cell)) return false;
        return true;
    }

    /** First count entries are carried blocks. The remainder are upright passengers' headroom. */
    static boolean sweep(LongSet cells, WagonBody body, int count, WagonPose a, WagonPose b) {
        return sweep(cells, body, count, a, b, null, null, null);
    }

    /** Only a moving blade's own cutting edge may overlap its target. Keep every neighbouring
     * part and passenger in this frame. The final clearance pass always checks the full volume. */
    static boolean toolFrame(LongSet cells, WagonBody body, int count, WagonPose pose, Int2LongMap edges) {
        return sweep(cells, body, count, pose, pose, null, edges, null);
    }

    private static boolean sweep(LongSet cells, WagonBody body, int count, WagonPose a, WagonPose b,
                                 @Nullable LongSet riders, @Nullable Int2LongMap edges, @Nullable RailWorkshopCargo cargo) {
        Basis start = Basis.at(a), end = Basis.at(b);
        Axis right = Axis.of(start.right, end), up = Axis.of(start.up, end), front = Axis.of(start.front, end);
        double turn = bend(a, b);
        boolean cardinal = turn == 0 && a.pitch() == 0 && (a.dx() == 0 || a.dz() == 0);
        Direction forward = body.forward();
        int index = 0;
        for (var part : body.parts()) {
            boolean rider = index++ >= count;
            for (long offset : rider ? WagonFurniture.SINGLE : body.shape(index - 1, cargo)) {
                int dx = part.dx() + x(offset), dz = part.dz() + z(offset);
                int h = part.dy() + y(offset) - (rider ? 1 : 0);
                var from = a.center(dx, h, dz, forward);
                var to = b.center(dx, h, dz, forward);
                double margin = turn == 0 ? -FLUSH : turn * (2 + Math.sqrt(dx * dx + h * h + dz * dz));
                double vertical = a.pitch() == b.pitch() ? -FLUSH : margin;
                if (rider) {
                    // The chair pitches with the carriage, but a seated player stays upright.
                    double feetA = from.y - .5 * Math.cos(a.pitch()), feetB = to.y - .5 * Math.cos(b.pitch());
                    if (!volume(riders == null ? cells : riders, Math.min(from.x, to.x) - .5 - margin,
                        Math.min(feetA, feetB) - vertical,
                        Math.min(from.z, to.z) - .5 - margin, Math.max(from.x, to.x) + .5 + margin,
                        Math.max(feetA, feetB) + 2 + vertical, Math.max(from.z, to.z) + .5 + margin)) return false;
                    continue;
                }
                int x0 = (int) Math.floor(Math.min(from.x - start.rx, to.x - end.rx) - margin);
                int x1 = (int) Math.floor(Math.max(from.x + start.rx, to.x + end.rx) + margin);
                int y0 = (int) Math.floor(Math.min(from.y - start.ry, to.y - end.ry) - vertical);
                int y1 = (int) Math.floor(Math.max(from.y + start.ry, to.y + end.ry) + vertical);
                int z0 = (int) Math.floor(Math.min(from.z - start.rz, to.z - end.rz) - margin);
                int z1 = (int) Math.floor(Math.max(from.z + start.rz, to.z + end.rz) + margin);
                if (!valid(x0, y0, z0) || !valid(x1, y1, z1)) return false;
                for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = y0; y <= y1; y++) {
                    if (!cardinal && (right.apart(x + .5, y + .5, z + .5, from, to, margin)
                        || up.apart(x + .5, y + .5, z + .5, from, to, margin)
                        || front.apart(x + .5, y + .5, z + .5, from, to, margin))) continue;
                    long cell = pack(x, y, z);
                    if (edges == null || !edges.containsKey(index - 1) || edges.get(index - 1) != cell) cells.add(cell);
                }
            }
        }
        return true;
    }

    static boolean volume(LongSet cells, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        int x0 = (int) Math.floor(minX), x1 = (int) Math.floor(maxX);
        int y0 = (int) Math.floor(minY), y1 = (int) Math.floor(maxY);
        int z0 = (int) Math.floor(minZ), z1 = (int) Math.floor(maxZ);
        if (!valid(x0, y0, z0) || !valid(x1, y1, z1)) return false;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = y0; y <= y1; y++) {
            cells.add(pack(x, y, z));
        }
        return true;
    }

    private static boolean valid(int x, int y, int z) {
        long pos = pack(x, y, z);
        return x(pos) == x && y(pos) == y && z(pos) == z;
    }
}
