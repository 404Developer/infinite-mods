package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.RailAngles.*;

/** A diagonal step crosses one corner and owns a full length of track. A single transition
 * connects the first corner to a face. Existing sockets decide the routing key of each edge. */
final class AngledTrack {
    private AngledTrack() {}

    static boolean angled(@Nullable Rail rail) {
        return rail != null && rail.flex() != null && rail.flex().angled();
    }

    private static TrackRoute refused(String reason) { return new TrackRoute(List.of(), reason); }

    @Nullable static Direction socket(World world, long pos, Rail rail, int x, int z) {
        var path = TrackPath.at(world, pos);
        int sockets = sockets(rail.flex());
        for (var side : TrackRoute.SIDES) {
            if (path.touches(rail, side) && dx(sockets, side) == x && dz(sockets, side) == z) return side;
        }
        return null;
    }

    private record Edge(Direction key, int dx, int dz) {}

    static TrackRoute plan(World world, long start, long end, Rail first, @Nullable Rail last) {
        int x = x(end) - x(start), z = z(end) - z(start);
        int sx = Integer.signum(x), sz = Integer.signum(z);
        int diagonal = Math.min(Math.abs(x), Math.abs(z));
        int count = Math.max(Math.abs(x), Math.abs(z));
        if (count > TrackRoute.LIMIT) return refused("far");
        if (y(start) != y(end) || count == 0 || first.shape() == Rail.RAMP || last != null && last.shape() == Rail.RAMP)
            return refused("diagonal");
        int extra = count - diagonal;
        Direction straight = Math.abs(x) > Math.abs(z) ? Direction.of(sx, 0, 0) : Direction.of(0, 0, sz);
        boolean enter = diagonal > 0 && socket(world, start, first, sx, sz) == null;
        boolean leave = diagonal > 0 && (last == null ? !enter && extra > 0 : socket(world, end, last, -sx, -sz) == null);
        if (extra < (enter ? 1 : 0) + (leave ? 1 : 0) || !enter && !leave && diagonal > 0 && extra > 0)
            return refused("diagonal");
        int prefix = diagonal == 0 ? count : enter ? extra - (leave ? 1 : 0) : 0;
        if (prefix > 0 && socket(world, start, first, straight.dx, straight.dz) == null
                || last != null && prefix + diagonal < count && socket(world, end, last, -straight.dx, -straight.dz) == null)
            return refused("diagonal");

        var cells = new ArrayList<TrackRoute.Cell>();
        var spans = new LinkedHashMap<Long, FlexSpan>();
        Edge incoming = null;
        long pos = start;
        for (int i = 0; i <= count; i++) {
            if (i == count && last != null) break;
            Edge outgoing;
            if (i == count) {
                outgoing = incoming;
            } else if (i < prefix || i >= prefix + diagonal) {
                outgoing = new Edge(straight, straight.dx, straight.dz);
            } else {
                long next = offset(pos, sx, 0, sz);
                Rail here = Railways.at(world, pos);
                Rail there = Railways.at(world, next);
                Direction a = here == null ? null : socket(world, pos, here, sx, sz);
                Direction b = there == null ? null : socket(world, next, there, -sx, -sz);
                if (here != null && a == null || there != null && b == null
                        || a != null && b != null && a != b.opposite()) return refused("blocked");
                Direction side = a != null ? a : b != null ? b.opposite() : incoming != null ? incoming.key : straight;
                outgoing = new Edge(side, sx, sz);
            }
            if (incoming != null) {
                Direction in = incoming.key.opposite(), out = outgoing.key;
                var cell = new TrackRoute.Cell(pos, in, out, null);
                cells.add(cell);
                int sockets = forSide(in, -incoming.dx, -incoming.dz) | forSide(out, outgoing.dx, outgoing.dz);
                if (sockets != 0) spans.put(pos, span(pos, in, out, sockets));
            }
            if (i != count) pos = offset(pos, outgoing.dx, 0, outgoing.dz);
            incoming = outgoing;
        }
        return pos == end ? new TrackRoute(cells, null, spans) : refused("far");
    }
}
