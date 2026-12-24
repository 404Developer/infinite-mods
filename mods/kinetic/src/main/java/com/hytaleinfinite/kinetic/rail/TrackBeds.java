package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;

/** Compare rail beds before a placement. One short-lived view includes every piece of a proposed line. */
public final class TrackBeds {
    private record Type(int gauge, int kind) {}
    private static final Map<String, Type> TYPES = types();

    private static Map<String, Type> types() {
        var types = new HashMap<String, Type>();
        for (int gauge = 0; gauge < Railways.TRACKS.size(); gauge++) {
            var ids = Railways.track(gauge);
            for (int kind = 0; kind < ids.size(); kind++) types.put(ids.get(kind), new Type(gauge, kind));
        }
        return Map.copyOf(types);
    }

    static boolean isTrack(String id) { return TYPES.containsKey(id); }

    /** A placement guard for a single block. Non-track items keep their usual placement rules. */
    public static boolean canPlace(World world, long pos, String blockId, @Nullable RotationTuple rotation) {
        if (!isTrack(blockId)) return true;
        if (!world.isInThread() || rotation == null || !Railways.loaded(world, pos)) return false;
        return check(world, List.of(new TrackLaying.Piece(pos, blockId, rotation, null, null))) == null;
    }

    /** Only detached roots are stock. Include diagonal connections and grade transitions
     * even when a neighbouring block has not yet installed its component. */
    @Nullable
    static Bed isolated(World world, long pos, String id, RotationTuple turn) {
        var proposed = bed(pos, TYPES.get(id), turn, null);
        if (proposed == null) return null;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 1; dy++) {
            long other = offset(pos, dx, dy, dz);
            if (other == pos) continue;
            var block = Blocks.withoutState(Blocks.type(world, x(other), y(other), z(other)));
            if (block == null || block.isUnknown() || isTrack(block.getId()) || "Rail".equals(block.getId())
                    || Railways.at(world, other) != null) return null;
        }
        // Check nearby broad and curved beds on recovery too. Only the primary cell
        // is hypothetical, so compare the exact same geometry in either direction.
        var view = new TrackBeds(world);
        view.cells.put(pos, proposed);
        return view.check(proposed) == null ? proposed : null;
    }

    private final World world;
    private final Long2ObjectOpenHashMap<Bed> cells = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<TrackFootprint> shapes = new Long2ObjectOpenHashMap<>();

    private TrackBeds(World world) { this.world = world; }

    @Nullable
    static TrackLaying.Report check(World world, List<TrackLaying.Piece> work) {
        var view = new TrackBeds(world);
        var additions = new ArrayList<Bed>(work.size());
        for (var piece : work) {
            long pos = piece.pos();
            var bed = bed(pos, TYPES.get(piece.id()), piece.rotation(), piece.span());
            var old = view.at(pos);
            if (piece.layer() != null) {
                if (old == null || old.kind != STRAIGHT && old.kind != CURVE) return blocked(pos);
                bed = new Bed(pos, old.gauge, CROSSING, old.front, old.right, piece.layer().combined());
            } else if (bed == null || old != null) return blocked(pos);
            view.cells.put(pos, bed);
            additions.add(bed);
        }
        var changed = new LinkedHashSet<>(additions);
        for (Bed addition : additions) view.bends(addition, changed);
        for (Bed addition : changed) {
            var failure = view.check(addition);
            if (failure != null) return failure;
        }
        return null;
    }

    /** Check the replacement footprint against existing track before the switch changes sides. */
    static boolean canMirror(World world, long pos) {
        var view = new TrackBeds(world);
        var old = view.at(pos);
        if (old == null || old.kind != SWITCH) return false;
        var next = old.mirror();
        view.cells.put(pos, next);
        var changed = new LinkedHashSet<Bed>();
        changed.add(next);
        view.bends(next, changed);
        for (var bed : changed) if (view.check(bed) != null) return false;
        return true;
    }

    static boolean canCross(World world, long pos, @Nullable FlexSpan span) {
        var view = new TrackBeds(world);
        var old = view.at(pos);
        if (old == null || old.kind != CROSSING) return false;
        var bed = new Bed(pos, old.gauge, CROSSING, old.front, old.right, span);
        view.cells.put(pos, bed);
        if (view.check(bed) != null) return false;
        if (span == null) return true;
        double edge = TrackFootprint.halfWidth(bed.gauge);
        for (var path : List.of(span, span.other(pos))) {
            for (int step = 0; step <= 8; step++) {
                var pose = path.sample(step / 8.0);
                for (int i = -4; i <= 4; i++) {
                    var p = pose.center(edge * i / 4, 4 / 32.0 - .5, 0, Direction.NORTH);
                    long near = pack((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
                    if (near != pos && view.at(near) == null
                            && !com.hytaleinfinite.api.world.BlockMotion.openWater(world, near)) return false;
                }
            }
        }
        return true;
    }

    private static TrackLaying.Report blocked(long pos) { return new TrackLaying.Report("blocked", 0, pos); }

    record Bed(long pos, int gauge, int kind, Direction front, Direction right, @Nullable FlexSpan span) {
        Bed mirror() { return new Bed(pos, gauge, kind, front, right.opposite(), span); }
        boolean plain(int shape) { return span == null && kind == shape; }

        boolean touches(Direction side) {
            return kind == CROSSING && side.dy == 0 || side == front || side == front.opposite() && kind != CURVE
                || side == right && (kind == CURVE || kind == SWITCH);
        }

        @Nullable Direction face(int dx, int dz) {
            int ports = RailAngles.sockets(span);
            if (ports == 0) {
                Direction side = Direction.of(dx, 0, dz);
                return side != null && touches(side) ? side : null;
            }
            for (var side : TrackRoute.SIDES) {
                if (touches(side) && RailAngles.dx(ports, side) == dx && RailAngles.dz(ports, side) == dz) return side;
            }
            return null;
        }

        int level(Direction side) { return y(pos) + (kind == RAMP && front == side ? 1 : 0); }

        int gauge(Direction side) { return span == null ? gauge : span.gauge(side, gauge); }

        boolean joins(Bed other, Direction side) {
            var back = side.opposite();
            if (gauge(side) != other.gauge(back) || !touches(side) || !other.touches(back)
                    || level(side) != other.level(back)) return false;
            if (span == null && other.span == null) return true;
            if (RailAngles.turn(RailAngles.sockets(span), side)
                    != RailAngles.turn(RailAngles.sockets(other.span), back)) return false;
            // A flexible cell's cardinal sockets describe routing, not where its steel actually ends.
            return joint(side).distanceSquared(other.joint(back)) < 1e-10
                && tangent(side).dot(other.tangent(back)) < -.99999;
        }

        private Vector3d joint(Direction side) {
            return span != null ? span.path(pos, side, side.opposite()).point(0, side) : new Vector3d(x(pos) + .5 + side.dx * .5,
                level(side) + .5, z(pos) + .5 + side.dz * .5);
        }

        private Vector3d tangent(Direction side) {
            return span != null ? span.path(pos, side, side.opposite()).tangent(0, side) : new Vector3d(-side.dx, 0, -side.dz);
        }
    }

    @Nullable
    private static Bed bed(long pos, Type type, RotationTuple rotation, @Nullable FlexSpan span) {
        Direction front = Direction.of(Blocks.rotate(rotation, 0, 0, -1));
        Direction right = Direction.of(Blocks.rotate(rotation, 1, 0, 0));
        if (front == null || right == null || front.dy != 0 || right.dy != 0) return null;
        return new Bed(pos, type.gauge, span != null && span.layered() ? CROSSING : type.kind, front, right, span);
    }

    @Nullable
    private Bed at(long pos) {
        if (cells.containsKey(pos)) return cells.get(pos);
        int x = x(pos), y = y(pos), z = z(pos);
        // The block and its rotation exist before its component joins the store. A ramp filler
        // belongs to its lower root, and must never appear as another rail one level higher.
        BlockType block = Blocks.type(world, x, y, z);
        Bed result = null;
        if (block != null && block != BlockType.EMPTY) {
            var base = Blocks.withoutState(block);
            var type = base == null ? null : TYPES.get(base.getId());
            if (type != null && Blocks.origin(world, x, y, z) == pos) {
                var rail = Railways.at(world, pos);
                result = bed(pos, type, Blocks.rotation(world, x, y, z), rail == null ? null : rail.flex());
                if (result != null && rail != null && rail.left()) result = result.mirror();
                if (result != null && result.span != null
                        && (!result.touches(result.span.in()) || !result.touches(result.span.out()))) {
                    result = new Bed(pos, type.gauge, type.kind, result.front, result.right, null);
                }
            }
        }
        cells.put(pos, result);
        return result;
    }

    @Nullable
    private TrackLaying.Report check(Bed added) {
        var footprint = shape(added);
        if (!footprint.loaded(pos -> Railways.loaded(world, pos))) {
            return new TrackLaying.Report("unloaded", 0, added.pos);
        }
        // The widest sleepers extend 44/32 either side of the wheel path. Two curved roots
        // can also both be offset from their block centres. Include sloped neighbours above and below.
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    Bed old = at(offset(added.pos, dx, dy, dz));
                    if (old == null || old == added) continue;
                    Direction side = added.face(dx, dz), back = old.face(-dx, -dz);
                    if (side != null && back == side.opposite() && added.joins(old, side)) continue;
                    // A corner can be next to the unused part of another track block. Compare the actual
                    // socket at the joint, rather than rejecting the two beds by their routing keys.
                    Direction key = side != null ? side : back != null ? back.opposite() : null;
                    if (key != null && added.level(key) == old.level(key.opposite())
                            && (dx == 0 || dz == 0 || side != null && back != null)) return blocked(old.pos);
                    if (!footprint.intersects(shape(old))) continue;
                    if (sharedCrossing(added, old)) continue;
                    // At a sharp turn the inside ends of the approaches share the crossing plate.
                    if (Math.abs(dx) == 1 && Math.abs(dz) == 1
                            && (around(added, old, Direction.of(dx, 0, 0), Direction.of(0, 0, dz))
                            || around(added, old, Direction.of(0, 0, dz), Direction.of(dx, 0, 0)))) continue;
                    return blocked(old.pos);
                }
            }
        }
        return null;
    }

    /** Sleeper overlap is allowed only for two different paths leading into the same crossing. */
    private boolean sharedCrossing(Bed a, Bed b) {
        if (y(a.pos) != y(b.pos)) return false;
        for (var side : TrackRoute.SIDES) {
            if (!a.touches(side)) continue;
            var first = crossing(a, side);
            if (first == null) continue;
            for (var other : TrackRoute.SIDES) {
                if (!b.touches(other)) continue;
                var second = crossing(b, other);
                if (second != null && first.bed == second.bed && first.main != second.main) return true;
            }
        }
        return false;
    }

    private record Approach(Bed bed, boolean main) {}

    @Nullable private Approach crossing(Bed here, Direction side) {
        for (int i = 0; i < 4; i++) {
            if (here.kind != STRAIGHT && here.kind != CURVE || !here.touches(side)) break;
            int sockets = RailAngles.sockets(here.span);
            var next = at(offset(here.pos, RailAngles.dx(sockets, side), 0, RailAngles.dz(sockets, side)));
            if (next == null || !here.joins(next, side)) break;
            var entry = side.opposite();
            if (next.kind == CROSSING && next.span != null && next.span.crossing())
                return new Approach(next, entry == next.span.in() || entry == next.span.out());
            if (next.kind == CURVE) side = entry == next.front ? next.right : next.front;
            here = next;
        }
        return null;
    }

    private boolean around(Bed a, Bed b, Direction first, Direction last) {
        if (a.gauge != b.gauge || a.level(first) != b.level(last.opposite())) return false;
        var middle = at(pack(x(a.pos) + first.dx, a.level(first), z(a.pos) + first.dz));
        return middle != null && a.joins(middle, first) && middle.joins(b, last);
    }

    private TrackFootprint shape(Bed bed) {
        TrackFootprint result = shapes.get(bed.pos);
        if (result == null) {
            result = footprint(bed);
            shapes.put(bed.pos, result);
        }
        return result;
    }

    /** Completing either arm can move the other four pieces of a corner. Check those beds too. */
    private void bends(Bed added, LinkedHashSet<Bed> changed) {
        if (added.gauge == COMPACT || added.span != null) return;
        if (added.kind == CURVE && sweep(added)) include(added, changed);
        if (added.kind != STRAIGHT && added.kind != CURVE) return;
        for (Direction side : TrackRoute.SIDES) {
            for (int i = 1; i <= 4; i++) {
                var corner = at(offset(added.pos, -side.dx * i, 0, -side.dz * i));
                if (corner == null || !corner.plain(CURVE) || corner.gauge != added.gauge || !corner.touches(side)) continue;
                if (i <= 2 && sweep(corner) || i > 2 && added.kind == CURVE && added.touches(side.opposite())
                        && new TrackBeds(world).sweep(corner)) include(corner, changed);
            }
        }
    }

    private void include(Bed corner, LinkedHashSet<Bed> changed) {
        changed.add(corner);
        for (var side : List.of(corner.front, corner.right)) {
            for (int i = 1; i <= 2; i++) {
                var arm = at(offset(corner.pos, side.dx * i, 0, side.dz * i));
                if (arm != null && arm.plain(STRAIGHT)) changed.add(arm);
            }
        }
    }

    private TrackFootprint footprint(Bed bed) {
        if (bed.gauge != COMPACT && bed.span == null) {
            if (bed.kind == CURVE && sweep(bed)) return TrackFootprint.sweep(bed, 0);
            if (bed.kind == STRAIGHT) {
                for (int d : new int[]{-2, -1, 1, 2}) {
                    var corner = at(offset(bed.pos, d * bed.front.dx, 0, d * bed.front.dz));
                    if (corner == null || !corner.plain(CURVE) || corner.gauge != bed.gauge) continue;
                    var side = d > 0 ? bed.front.opposite() : bed.front;
                    if (corner.touches(side) && sweep(corner)) {
                        return TrackFootprint.sweep(corner, side == corner.front ? -Math.abs(d) : Math.abs(d));
                    }
                }
            }
        }
        return TrackFootprint.single(bed);
    }

    // Resolve the same five-piece bend as RailBends against the proposed layout, before it exists.
    private boolean sweep(Bed corner) {
        for (var side : List.of(corner.front, corner.right)) {
            for (int d = 1; d <= 4; d++) {
                var next = at(offset(corner.pos, side.dx * d, 0, side.dz * d));
                if (next == null || next.span != null || next.gauge != corner.gauge
                        || next.kind != STRAIGHT || next.front.axis() != side.axis()) {
                    if (d <= 2 || next != null && next.gauge == corner.gauge
                            && next.plain(CURVE) && next.touches(side.opposite())) return false;
                    break;
                }
            }
        }
        return true;
    }
}
