package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import javax.annotation.Nullable;

/** The physical joints under a complete parked train, including the gaps between bogies.
 * A gate probe and the eventual arrival follow exactly the same rails. Occupation, protection
 * and body clearance are checked separately at placement, when the real cars are available. */
record RailLanding(List<Slot> slots, boolean loading) {
    record Slot(long pos, Rail rail, Direction in, Direction out, int grade) {}

    private static final RailLanding BLOCKED = new RailLanding(List.of(), false);
    private static final RailLanding COLD = new RailLanding(List.of(), true);

    static RailLanding move(World world, long target, int gauge, int length, int anchor) {
        return trace(world, target, gauge, length, anchor, null);
    }

    static RailLanding gate(World world, RailGates.End end, int length) {
        return trace(world, end.pos(), end.gauge(), length, end.exit() == 0 ? 0 : length - 1, end);
    }

    private static RailLanding trace(World world, long target, int gauge, int length, int anchor,
                                     @Nullable RailGates.End gate) {
        if (anchor < 0 || anchor >= length || length > Train.MAX_LENGTH) return BLOCKED;
        Rail center = Railways.at(world, target);
        if (center == null) {
            if (gate == null || Railways.endOfLine(world, target)) return BLOCKED;
            RailTickets.approach(world, target);
            return COLD;
        }
        if (gate != null) {
            if (!gate.equals(RailGates.end(world, target, center))) return BLOCKED;
            if (RailPost.pending(world, target, center)) return COLD;
        }
        var axes = TrackPath.at(world, target);
        if (axes.front() == null || axes.front().dy != 0 || axes.right() == null || axes.right().dy != 0) return BLOCKED;
        boolean reverse = gate != null && gate.exit() < 0;
        var slots = new Slot[length];
        slots[anchor] = fit(world, target, center, gauge, reverse ? axes.front() : axes.entry(center),
            reverse ? axes.entry(center) : axes.front());
        if (slots[anchor] == null) return BLOCKED;
        var used = new LongOpenHashSet();
        used.add(target);
        for (int direction = -1; direction <= 1; direction += 2) {
            for (int i = anchor + direction; i >= 0 && i < length; i += direction) {
                var previous = slots[i - direction];
                var side = direction < 0 ? previous.out : previous.in;
                long next = RailGrade.step(world, previous.pos, side);
                if (!used.add(next)) return BLOCKED;
                if (!RailGrade.joins(world, previous.pos, side, next)) {
                    if (gate == null || !RailGrade.pending(world, previous.pos, side)) return BLOCKED;
                    RailTickets.approach(world, next);
                    RailTickets.joint(world, previous.pos, next);
                    return COLD;
                }
                Rail rail = Railways.at(world, next);
                if (rail == null) return BLOCKED;
                // A terminal puts the last frame on the gate. Never skip a stop, detector,
                // powered brake or controlled intersection between it and the head.
                if (gate != null && gate.exit() != 0 && rail.kind() != Rail.STRAIGHT
                        && rail.kind() != Rail.CURVE && rail.kind() != Rail.RAMP) return BLOCKED;
                Direction near = side.opposite();
                Direction far = TrackPath.at(world, next).physicalExit(rail, near, false);
                if (far == null) return BLOCKED;
                slots[i] = fit(world, next, rail, gauge, direction < 0 ? near : far, direction < 0 ? far : near);
                if (slots[i] == null) return BLOCKED;
            }
        }
        return new RailLanding(List.of(slots), false);
    }

    @Nullable private static Slot fit(World world, long pos, Rail rail, int gauge, Direction in, Direction out) {
        if (rail.wreck() || rail.gauge(in) != gauge || rail.shape() == Rail.SWITCH
                || rail.flex() != null && !rail.accepts(world, pos, rail.flex())
                || TrackPath.at(world, pos).exit(rail, in, false) != out) return null;
        return new Slot(pos, rail, in, out, RailGrade.grade(world, pos, out));
    }
}
