package com.hytaleinfinite.api.world;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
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

    /** Reorient a six-bit mask encoded by face ordinal. */
    public static int turnMask(int mask, java.util.function.UnaryOperator<Direction> turn) {
        int next = 0;
        for (Direction face : ALL) if ((mask & (1 << face.ordinal())) != 0) next |= 1 << turn.apply(face).ordinal();
        return next;
    }

    /** Rotate a drawing around its vertical axis, then reflect across X, Z or height. */
    public static int orientMask(int mask, int turns, int axis) {
        return turnMask(mask, d -> {
            for (int i = 0; i < (turns & 3); i++) d = of(d.dz, d.dy, -d.dx);
            return switch (axis) {
                case 1 -> of(-d.dx, d.dy, d.dz);
                case 2 -> of(d.dx, d.dy, -d.dz);
                case 3 -> of(d.dx, -d.dy, d.dz);
                default -> d;
            };
        });
    }

    public final int dx;
    public final int dy;
    public final int dz;

    Direction(int dx, int dy, int dz) {
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
    }

    /** Where this model face points after the block is placed. */
    public Direction toWorld(RotationTuple rotation) {
        if (rotation.equals(RotationTuple.NONE)) return this;
        return of(Blocks.rotate(rotation, dx, dy, dz));
    }

    /** Which face of the model lies against this world direction. */
    public Direction toLocal(RotationTuple rotation) {
        if (rotation.equals(RotationTuple.NONE)) return this;
        var v = new Vector3i(dx, dy, dz);
        rotation.undoRotationTo(v);
        return of(v);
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
