package com.hytaleinfinite.signals;

import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.SurfacePlacement.Addition;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Choose one paid face before touching inventory. Directions always point from a strip to its backing. */
record WireCorner(Grid grid, boolean surface) {
    interface Grid {
        int fitted(Vector3i cell);
        boolean backed(Vector3i cell, Direction face);
        boolean clear(Vector3i cell);
    }

    private static int bit(Direction d) {
        return 1 << d.ordinal();
    }

    private static boolean has(int mask, Direction face) {
        return (mask & bit(face)) != 0;
    }

    /** A placement can hit an exposed backing, a strip in the target cell, or a strip beside it. */
    @Nullable
    Addition resolve(Vector3i at, @Nullable Vector3i from, @Nullable BlockHit contact, @Nullable BlockHit onWire) {
        int installed = grid.fitted(at);
        Direction side = from == null ? null : Direction.of(from.x - at.x, from.y - at.y, from.z - at.z);
        if (side != null && SurfacePlacement.hasContact(contact)) {
            int source = grid.fitted(from);
            if (source != 0) {
                Direction toward = side.opposite();
                if (grid.backed(from, toward)) {
                    // A click on the end sitting against a wall must never replace that wall.
                    return exact(from, source, toward);
                }
                if (has(source, side) && Integer.bitCount(source) == 1) {
                    // A broad-face click points away from the backing. If a tread is already wired,
                    // fit the corresponding leg of the bend to the strip that the player clicked.
                    return strip(from, source, contact, installed);
                }
                Direction straight = WrenchInteraction.nearestEnd(contact, d -> d.axis() != side.axis()
                    && has(source, d) && grid.backed(at, d));
                if (straight != null) {
                    if (installed != 0 && !has(installed, straight)) return exact(at, installed, straight);
                    // A supported extension into empty space belongs to native placement.
                    if (installed == 0 && !grid.clear(at)) return null;
                    return adjacent(at, straight, contact);
                }
                if (has(source, side)) return strip(from, source, contact, installed);
            } else if (grid.backed(at, side)) {
                // Aiming through clear space in an occupied cell picks the exact solid backing.
                if (installed != 0 && !has(installed, side)) return exact(at, installed, side);
                if (installed == 0 && !grid.clear(at)) return null;
                Addition next = adjacent(at, side, contact);
                if (next != null) return next;
            }
        }
        if (installed != 0 && SurfacePlacement.hasContact(onWire)) {
            return strip(at, installed, onWire, 0);
        }
        return null;
    }

    /** Ordinary wire makes a simple elbow. Deliberate Surface Wire placements also permit parallel runs and branches. */
    @Nullable
    private Addition exact(Vector3i cell, int mask, Direction support) {
        if (has(mask, support) || !grid.backed(cell, support)) return null;
        if (!surface && (Integer.bitCount(mask) != 1 || has(mask, support.opposite()))) return null;
        return new Addition(cell, support);
    }

    @Nullable
    private Addition strip(Vector3i cell, int mask, BlockHit hit, int next) {
        Direction touched = WrenchInteraction.nearestEnd(hit, d -> has(mask, d));
        if (touched == null || !grid.backed(cell, touched)) return null;
        if (Integer.bitCount(mask) == 1 && next == 0) {
            // A click on the adjoining floor strip can complete the wall strip, and vice versa.
            Addition neighbor = adjacent(cell, touched, hit);
            if (neighbor != null) return neighbor;
        } else if (!surface && Integer.bitCount(mask) > 1) {
            return null;
        }
        Predicate<Direction> possible = d -> d.axis() != touched.axis() && grid.backed(cell, d)
            && (next == 0 || has(next, d));
        // Signal Wire follows the approaching run even in a recess with multiple solid sides.
        // Surface Wire lets the builder aim at a particular edge instead.
        var lead = offset(cell, touched.opposite());
        int incoming = surface ? 0 : grid.fitted(lead);
        Direction support = incoming == 0 ? null
            : nearest(hit, d -> has(incoming, d) && grid.backed(lead, d) && possible.test(d));
        if (support == null) support = nearest(hit, possible);
        if (support == null || has(mask, support)) return null;
        if (Integer.bitCount(mask) > 1 && along(hit, support) <= 1.0 / 32) return null;
        return exact(cell, mask, support);
    }

    /**
     * The first strip on the next tread points back to the corner. Complete that corner first,
     * even on a centre click. A second click extends the run. Never bridge across parallel circuits.
     */
    @Nullable
    private Addition adjacent(Vector3i cell, Direction plane, BlockHit hit) {
        if (Integer.bitCount(grid.fitted(cell)) > 1 || !grid.backed(cell, plane)) return null;
        Direction turn = nearest(hit, d -> {
            if (d.axis() == plane.axis()) return false;
            var other = offset(cell, d);
            return grid.fitted(other) == bit(d) && grid.backed(other, d) && grid.backed(other, plane);
        });
        return turn == null ? null : new Addition(offset(cell, turn), plane);
    }

    private static Vector3i offset(Vector3i cell, Direction d) {
        return new Vector3i(cell).add(d.dx, d.dy, d.dz);
    }

    static double along(BlockHit hit, Direction d) {
        return hit.x() * d.dx + hit.y() * d.dy + hit.z() * d.dz;
    }

    /** Do not pick a random wall when the player aims exactly between two choices. */
    @Nullable
    static Direction nearest(BlockHit hit, Predicate<Direction> eligible) {
        Direction best = null;
        double closest = Double.NEGATIVE_INFINITY;
        for (Direction d : Direction.ALL) {
            double score = along(hit, d);
            if (score < closest - 1e-6 || !eligible.test(d)) continue;
            if (score > closest + 1e-6) {
                closest = score;
                best = d;
            } else {
                best = null;
            }
        }
        return best;
    }
}
