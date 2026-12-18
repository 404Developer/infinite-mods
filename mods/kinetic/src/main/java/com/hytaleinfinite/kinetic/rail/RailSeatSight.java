package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3fc;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** A short server-side sight line. Every distance is measured along the same unit ray. */
record RailSeatSight(Vector3d eye, Vector3d look, double pressOffset) {
    static final int REACH = 6;
    private static final double KEY_MARGIN = .9 / 32;
    private static final double SEAT_MARGIN = 1.5 / 32;
    private static final double MAX_TRAVEL = .4;

    record Hit(Box part, double distance) {}
    record Aim(RailSeatSight sight, Hit hit) {}

    RailSeatSight(Vector3d eye, Vector3d look) { this(eye, look, 0); }

    @FunctionalInterface
    interface ClearCell {
        boolean test(int x, int y, int z);
    }

    static Box bounds(Rotation3fc turn, String id) {
        if (RailRiders.isSeat(id)) return bounds(turn, RailSeat.CAB.equals(id));
        var block = BlockType.getAssetMap().getAsset(id);
        var hit = block == null ? null : BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        if (hit == null) return bounds(turn, false);
        var box = hit.get(RotationTuple.NONE_INDEX).getBoundingBox();
        var middle = turn.transform(new Vector3d(box.min).add(box.max).mul(.5).sub(.5, .5, .5).mul(-1, 1, -1));
        var half = new Vector3d(box.max).sub(box.min).mul(.5).add(SEAT_MARGIN, SEAT_MARGIN, SEAT_MARGIN);
        var span = turn.transform(new Vector3d(half.x, 0, 0)).absolute();
        span.add(turn.transform(new Vector3d(0, half.y, 0)).absolute());
        span.add(turn.transform(new Vector3d(0, 0, half.z)).absolute());
        return new Box(middle.x - span.x, middle.y - span.y, middle.z - span.z,
            middle.x + span.x, middle.y + span.y, middle.z + span.z);
    }

    /** The client selects one prop. The server tests its detailed shape, including the gaps. */
    static Box bounds(Rotation3fc turn, boolean controls) {
        // In entity coordinates the console spans Z -14..11. Include the narrow aiming rim.
        double margin = controls ? KEY_MARGIN : SEAT_MARGIN;
        var middle = turn.transform(new Vector3d(0, 0, controls ? -1.5 / 32d : 0));
        var span = turn.transform(new Vector3d((controls ? .5 : 13 / 32d) + margin, 0, 0)).absolute();
        span.add(turn.transform(new Vector3d(0, .5 + margin, 0)).absolute());
        span.add(turn.transform(new Vector3d(0, 0, (controls ? 12.5 / 32d : .5) + margin)).absolute());
        return new Box(middle.x - span.x, middle.y - span.y, middle.z - span.z,
            middle.x + span.x, middle.y + span.y, middle.z + span.z);
    }

    /** Both glued and directly fitted props have their model +Z nose on entity -Z.
     * Undo the entire displayed rotation, including the roll of a sideways panel on a grade. */
    private RailSeatSight local(Vector3d center, Rotation3fc turn) {
        var inverse = turn.getQuaternion(new Quaterniond()).invert();
        var from = inverse.transform(new Vector3d(eye).sub(center)).mul(-1, 1, -1).add(.5, .5, .5);
        var ray = inverse.transform(new Vector3d(look)).mul(-1, 1, -1);
        return new RailSeatSight(from, ray);
    }

    @Nullable
    Hit hit(Vector3d center, Rotation3fc turn, Box[] pieces) {
        return local(center, turn).first(pieces);
    }

    @Nullable
    private Hit first(Box[] pieces) {
        if (!eye.isFinite() || !look.isFinite()) return null;
        Hit nearest = null;
        for (var piece : pieces) {
            double distance = entry(eye, look, piece);
            if (distance <= REACH && (nearest == null || distance < nearest.distance)) {
                nearest = new Hit(piece, distance);
            }
        }
        return nearest;
    }

    @Nullable
    Aim aim(RailSeatMotion motion, long tick, String id) {
        var block = BlockType.getAssetMap().getAsset(id);
        var hit = block == null ? null : BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        var shape = hit == null ? null : hit.get(RotationTuple.NONE_INDEX);
        if (shape == null) return null;
        return aim(motion, tick, RailSeat.CAB.equals(id),
            shape.hasDetailBoxes() ? shape.getDetailBoxes() : new Box[]{shape.getBoundingBox()});
    }

    private Vector3d point(double distance) { return new Vector3d(eye).fma(distance, look); }

    /** A near miss only counts if the actual exposed part is still reachable. */
    @Nullable
    Aim aim(RailSeatMotion motion, long tick, boolean controls, Box[] pieces) {
        var pose = motion.current();
        if (pressOffset != 0) {
            var then = new RailSeatSight(new Vector3d(eye).add(0, pressOffset, 0), look);
            var aimed = then.aim(motion, tick, controls, pieces);
            if (aimed == null) return null;
            // A quick release can lift the camera past a whole key. A press only counts
            // when the same real part is still in reach and visible from the current pose.
            var point = aimed.sight.local(pose.center, pose.turn).point(aimed.hit.distance);
            return through(pose, point, aimed.hit.part, pieces, aimed.hit.distance, Math.abs(pressOffset) + MAX_TRAVEL);
        }
        var local = local(pose.center, pose.turn);
        var hit = local.first(pieces);
        if (hit != null && (!controls || local.point(hit.distance).y < 24 / 32d)) return new Aim(this, hit);
        boolean instrument = hit != null && hit.part.max.y > 26 / 32d;
        if (instrument && !local.frontLip(hit)) return new Aim(this, hit);

        // An interpolated carriage can still be displaying its previous position at Use.
        // Recover the point in the same prop's space, then aim at that point as it is now.
        for (int back = 1; back <= RailSeatMotion.TICKS; back++) {
            var old = motion.previous(back, tick);
            if (old == null || old.center.equals(pose.center) && old.turn.equals(pose.turn)) continue;
            var prior = local(old.center, old.turn);
            var seen = prior.first(pieces);
            if (seen == null || controls && RailButtons.at(seen.part) == null) continue;
            if (instrument && (back != 1 || !prior.switchCenter(seen))) continue;
            var corrected = through(pose, prior.point(seen.distance), seen.part, pieces, seen.distance, MAX_TRAVEL);
            if (corrected != null) return corrected;
        }
        if (instrument) return new Aim(this, hit);

        double margin = controls ? KEY_MARGIN : SEAT_MARGIN;
        double best = hit == null ? Double.POSITIVE_INFINITY : hit.distance;
        Aim result = hit == null ? null : new Aim(this, hit);
        for (var part : pieces) {
            if (controls && RailButtons.at(part) == null) continue;
            var padded = new Box(part);
            padded.min.sub(margin, margin, margin);
            padded.max.add(margin, margin, margin);
            double d = entry(local.eye, local.look, padded);
            if (d >= best) continue;
            var corrected = through(pose, local.point(d + margin), part, pieces, d + margin, 2 * margin);
            if (corrected != null) {
                best = d;
                result = corrected;
            }
        }
        return result;
    }

    // At full speed one frame can move the entire half-depth of a key. Its top
    // centre then points just past the bevel into the low, vertical rear lip.
    // Never replace a direct top, side or raised horn hit with a previous pose.
    private boolean frontLip(Hit hit) {
        if (hit.part.min.z <= .5 || look.z <= 0 || look.y >= 0) return false;
        var p = point(hit.distance);
        return p.y < 29 / 32d && Math.abs(p.z - hit.part.min.z) < .0001;
    }

    private boolean switchCenter(Hit hit) {
        var part = hit.part;
        if (part.min.z > .5) return false;
        var p = point(hit.distance);
        return Math.abs(p.y - part.max.y) < .0001
            && Math.abs(p.x - (part.min.x + part.max.x) / 2) < 2 / 32d
            && Math.abs(p.z - (part.min.z + part.max.z) / 2) < 2 / 32d;
    }

    /** Clamp slightly inside the real solid to keep edge rays stable on a grade. Raycast
     * again from the player's real eyes, including the other keys and rear instruments. */
    @Nullable
    private Aim through(RailSeatMotion.Pose pose, Vector3d point, Box part, Box[] pieces,
                        double along, double limit) {
        point.max(part.min).min(part.max).lerp(new Vector3d(part.min).lerp(part.max, .5), .001);
        var target = pose.turn.transform(point.sub(.5, .5, .5).mul(-1, 1, -1)).add(pose.center);
        if (target.distanceSquared(point(along)) > limit * limit) return null;
        var corrected = new RailSeatSight(eye, target.sub(eye).normalize());
        var hit = corrected.hit(pose.center, pose.turn, pieces);
        return hit != null && hit.part == part ? new Aim(corrected, hit) : null;
    }

    /** Distance to the first solid point, also valid for axis-aligned and grazing rays. */
    static double entry(Vector3d from, Vector3d ray, Box box) {
        double near = 0, far = REACH;
        for (int i = 0; i < 3; i++) {
            double d = ray.get(i), a = box.min.get(i) - from.get(i), b = box.max.get(i) - from.get(i);
            if (Math.abs(d) < 1e-9) {
                if (a > 0 || b < 0) return Double.POSITIVE_INFINITY;
                continue;
            }
            near = Math.max(near, (d > 0 ? a : b) / d);
            far = Math.min(far, (d > 0 ? b : a) / d);
            if (far < near) return Double.POSITIVE_INFINITY;
        }
        return near;
    }

    /** Trace only to the selected surface. A wall behind the target cannot obscure it. */
    boolean visible(World world, double distance) {
        return distance >= 0 && distance <= REACH && clear(eye, new Vector3d(eye).fma(distance, look),
            (x, y, z) -> open(world, x, y, z, distance));
    }

    /** Moving decks, including a passing train on the next track, never occupy terrain cells. */
    boolean visible(World world, Hit hit) {
        if (hit.distance <= 0 || !visible(world, hit.distance)) return false;
        for (long pos : Railways.cars(world)) {
            var rail = Railways.at(world, pos);
            if (rail == null || rail.car == null || rail.car.spacer) continue;
            var wagon = rail.car;
            // A glued wall can be far from its pivot. Ordinary frames stay within three blocks.
            if (wagon.body == null && eye.distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                    BlockPos.z(pos) + .5) > 81) continue;
            var boxes = RailPlatforms.localBoxes(wagon, rail.gauge());
            var frame = WagonPose.at(world, pos, wagon);
            if (blocked(frame, boxes, 0, 1, hit.distance)) return false;
            if (boxes.size() == 1) continue;
            var body = wagon.buddy == 0 ? frame : WagonPose.loadedBody(world, pos, wagon);
            if (body != null && blocked(body, boxes, 1, boxes.size(), hit.distance)) return false;
        }
        return true;
    }

    boolean blocked(WagonPose pose, List<Box> boxes, int first, int end, double distance) {
        var inverse = pose.rotation(Direction.SOUTH).getQuaternion(new Quaterniond()).invert();
        var from = inverse.transform(new Vector3d(eye).sub(pose.x(), pose.y(), pose.z())).add(0, .5, 0);
        var ray = inverse.transform(new Vector3d(look));
        // The target is one of these boxes. Allow for the two float rotations of that same face.
        for (int i = first; i < end; i++) {
            if (entry(from, ray, boxes.get(i)) < distance - .0001) return true;
        }
        return false;
    }

    /** Permit a real gap above a low block but never sight through a missing section. */
    private boolean open(World world, int x, int y, int z, double distance) {
        var block = Blocks.type(world, x, y, z);
        if (block == BlockType.EMPTY) return true;
        if (block == null || block.isUnknown()) return false;
        var from = new Vector3d(eye).sub(x, y, z);
        for (var piece : Blocks.boxes(world, x, y, z)) if (entry(from, look, piece) < distance) return false;
        return true;
    }

    static boolean clear(Vector3d eye, Vector3d seat, ClearCell cell) {
        if (!eye.isFinite() || !seat.isFinite() || eye.distanceSquared(seat) > 64) return false;
        double dx = seat.x - eye.x, dy = seat.y - eye.y, dz = seat.z - eye.z;
        int x = floor(eye.x), y = floor(eye.y), z = floor(eye.z);
        int endX = floor(seat.x), endY = floor(seat.y), endZ = floor(seat.z);
        int sx = Integer.compare(endX, x), sy = Integer.compare(endY, y), sz = Integer.compare(endZ, z);
        // Cross one cell boundary at a time. A missing section counts as a wall.
        while (cell.test(x, y, z)) {
            if (x == endX && y == endY && z == endZ) return true;
            double tx = x == endX ? Double.POSITIVE_INFINITY : (x + (sx > 0 ? 1d : 0d) - eye.x) / dx;
            double ty = y == endY ? Double.POSITIVE_INFINITY : (y + (sy > 0 ? 1d : 0d) - eye.y) / dy;
            double tz = z == endZ ? Double.POSITIVE_INFINITY : (z + (sz > 0 ? 1d : 0d) - eye.z) / dz;
            if (tx <= ty && tx <= tz) x += sx;
            else if (ty <= tz) y += sy;
            else z += sz;
        }
        return false;
    }

    private static int floor(double value) { return (int) Math.floor(value); }
}
