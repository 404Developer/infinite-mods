package com.hytaleinfinite.api.world;

/** Block positions packed into a long: 26 bits of X, 26 of Z, 12 of Y (all signed). */
public final class BlockPos {
    private BlockPos() {}

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int x(long pos) {
        return (int) (pos >> 38);
    }

    public static int y(long pos) {
        return (int) (pos << 52 >> 52);
    }

    public static int z(long pos) {
        return (int) (pos << 26 >> 38);
    }

    public static long offset(long pos, Direction d) {
        return pack(x(pos) + d.dx, y(pos) + d.dy, z(pos) + d.dz);
    }

    public static long offset(long pos, int dx, int dy, int dz) {
        return pack(x(pos) + dx, y(pos) + dy, z(pos) + dz);
    }

    public static String toString(long pos) {
        return x(pos) + ", " + y(pos) + ", " + z(pos);
    }
}
