package com.hytaleinfinite.kinetic.elevator;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Shared, immutable footprint for riding bounds, hard surfaces and floor displays. */
record CabinFloor(BitSet columns) {
    static CabinFloor of(int mask) { return new CabinFloor(BitSet.valueOf(new long[]{mask & 511})); }

    static CabinFloor locked(int mask, BitSet extra) {
        var floor = of(mask);
        for (int slot = extra.nextSetBit(CabinCells.CORE); slot >= 0; slot = extra.nextSetBit(slot + 1)) {
            if (CabinCells.layer(slot) == 0) floor.columns.set(CabinCells.column(slot));
        }
        return floor;
    }

    CabinFloor intersect(CabinFloor other) {
        if (equals(other)) return this;
        var both = (BitSet) columns.clone();
        both.and(other.columns);
        return new CabinFloor(both);
    }

    int core() { return (int) CabinCells.core(columns) & 511; }

    int radius() {
        int last = columns.length() - 1;
        return last < 9 ? 1 : Math.max(Math.abs(CabinCells.x(last)), Math.abs(CabinCells.z(last)));
    }

    boolean contains(int dx, int dz) {
        int column = CabinCells.column(dx, dz);
        return column >= 0 && columns.get(column);
    }

    boolean covers(BitSet footprint) {
        for (int bit = footprint.nextSetBit(0); bit >= 0; bit = footprint.nextSetBit(bit + 1)) {
            if (!columns.get(bit)) return false;
        }
        return !footprint.isEmpty();
    }

    record Plate(int x, int z, int width, int depth) {}

    /** Grow a continuous surface across seams, stopping at every missing panel. */
    List<Plate> plates() {
        int radius = radius();
        var left = (BitSet) columns.clone();
        var result = new ArrayList<Plate>();
        for (int z = -radius; z <= radius; z++) {
            for (int x = -radius; x <= radius; x++) {
                if (!left.get(CabinCells.column(x, z))) continue;
                int width = 1;
                while (x + width <= radius && left.get(CabinCells.column(x + width, z))) width++;
                int depth = 0;
                stripe: while (z + depth <= radius) {
                    for (int i = 0; i < width; i++)
                        if (!left.get(CabinCells.column(x + i, z + depth))) break stripe;
                    for (int i = 0; i < width; i++) left.clear(CabinCells.column(x + i, z + depth));
                    depth++;
                }
                result.add(new Plate(x, z, width, depth));
            }
        }
        return result;
    }
}
