package com.hytaleinfinite.api.world;

import org.joml.Vector3i;

/** The six faces of a block. */
public enum Direction {
    DOWN(0, -1, 0),
    UP(0, 1, 0),
    NORTH(0, 0, -1),
    SOUTH(0, 0, 1),
    WEST(-1, 0, 0),
    EAST(1, 0, 0);

    public static final Direction[] ALL = values();

    public final int dx;
    public final int dy;
    public final int dz;

    Direction(int dx, int dy, int dz) {
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
    }

    public Direction opposite() {
        return switch (this) {
            case DOWN -> UP;
            case UP -> DOWN;
            case NORTH -> SOUTH;
            case SOUTH -> NORTH;
            case WEST -> EAST;
            case EAST -> WEST;
        };
    }

    /** 0 for X, 1 for Y, 2 for Z. */
    public int axis() {
        return dx != 0 ? 0 : dy != 0 ? 1 : 2;
    }

    /** +1 if the face points along the positive end of its axis. */
    public int sign() {
        return dx + dy + dz;
    }

    /** The face a unit vector points to, or null if it isn't one. */
    public static Direction of(int x, int y, int z) {
        for (Direction d : ALL) {
            if (d.dx == x && d.dy == y && d.dz == z) {
                return d;
            }
        }
        return null;
    }

    public static Direction of(Vector3i v) {
        return of(v.x, v.y, v.z);
    }
}
