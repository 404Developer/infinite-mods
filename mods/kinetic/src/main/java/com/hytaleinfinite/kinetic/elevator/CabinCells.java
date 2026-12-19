package com.hytaleinfinite.kinetic.elevator;

import com.hytaleinfinite.api.world.BlockPos;
import java.util.BitSet;
import javax.annotation.Nullable;

/** Column numbers grow one ring at a time. The first nine columns and first 36 cell IDs
 * retain the numbering used by existing floors, glue, display slots and in-flight saves. */
final class CabinCells {
    static final int RADIUS = 15;
    private static final int WIDTH = 2 * RADIUS + 1;
    static final int COLUMNS = WIDTH * WIDTH;
    // Keep all existing floor and wall slots stable. A separately bonded working head
    // can hang directly beneath a floor panel, outside the passenger compartment.
    private static final int UNDERSIDE = COLUMNS * 4;
    static final int SIZE = UNDERSIDE + COLUMNS;
    static final int CORE = 36;
    private static final int[] INDEX = new int[COLUMNS];
    private static final int[] X = new int[COLUMNS], Z = new int[COLUMNS];

    static {
        int column = 0;
        for (int ring = 1; ring <= RADIUS; ring++) {
            for (int z = -ring; z <= ring; z++) {
                for (int x = -ring; x <= ring; x++) {
                    if (ring > 1 && Math.max(Math.abs(x), Math.abs(z)) != ring) continue;
                    X[column] = x;
                    Z[column] = z;
                    INDEX[(z + RADIUS) * WIDTH + x + RADIUS] = column++;
                }
            }
        }
    }

    private CabinCells() {}

    static int column(int dx, int dz) {
        if (dx < -RADIUS || dx > RADIUS || dz < -RADIUS || dz > RADIUS) return -1;
        return INDEX[(dz + RADIUS) * WIDTH + dx + RADIUS];
    }

    static int x(int column) { return X[column]; }
    static int z(int column) { return Z[column]; }
    static long floor(long center, int column) { return BlockPos.offset(center, X[column], 0, Z[column]); }

    static int slot(int column, int h) {
        return h == -1 ? UNDERSIDE + column : column < 9 ? h * 9 + column : 4 * column + h;
    }
    static int column(int slot) { return slot >= UNDERSIDE ? slot - UNDERSIDE : slot < CORE ? slot % 9 : slot / 4; }
    static int layer(int slot) { return slot >= UNDERSIDE ? -1 : slot < CORE ? slot / 9 : slot % 4; }

    static long core(BitSet cells) {
        long value = 0;
        for (int i = cells.nextSetBit(0); i >= 0 && i < CORE; i = cells.nextSetBit(i + 1)) value |= 1L << i;
        return value;
    }

    static void readCore(BitSet cells, long mask) {
        cells.clear(0, CORE);
        for (long bits = mask & ((1L << CORE) - 1); bits != 0; bits &= bits - 1) cells.set(Long.numberOfTrailingZeros(bits));
    }

    static void readExtra(BitSet cells, int[] indices) {
        cells.clear(CORE, SIZE);
        for (int index : indices) if (index >= CORE && index < SIZE) cells.set(index);
    }

    @Nullable static int[] extra(BitSet cells) {
        return cells.length() <= CORE ? null : cells.stream().filter(index -> index >= CORE).toArray();
    }
}
