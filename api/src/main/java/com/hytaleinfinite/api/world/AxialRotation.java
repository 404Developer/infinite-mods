package com.hytaleinfinite.api.world;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;

/** Exact block rotations about an oriented spindle. Local +Y runs along the spindle. */
public record AxialRotation(Direction right, Direction axis, Direction forward) {
    private static final AxialRotation[] FRAMES = new AxialRotation[Direction.ALL.length];

    static {
        for (Direction axis : Direction.ALL) {
            Direction right = switch (axis) {
                // The twelve on a wall clock is always above its spindle.
                case NORTH, DOWN -> Direction.WEST;
                case EAST -> Direction.NORTH;
                case WEST -> Direction.SOUTH;
                default -> Direction.EAST;
            };
            FRAMES[axis.ordinal()] = new AxialRotation(right, axis, cross(right, axis));
        }
    }

    public static AxialRotation about(Direction axis) { return FRAMES[axis.ordinal()]; }

    public long offset(long center, int x, int y, int z) {
        return BlockPos.offset(center,
            x * right.dx + y * axis.dx + z * forward.dx,
            x * right.dy + y * axis.dy + z * forward.dy,
            x * right.dz + y * axis.dz + z * forward.dz);
    }

    public static int distance(long center, long pos, Direction along) {
        return (BlockPos.x(pos) - BlockPos.x(center)) * along.dx
            + (BlockPos.y(pos) - BlockPos.y(center)) * along.dy
            + (BlockPos.z(pos) - BlockPos.z(center)) * along.dz;
    }

    private static Direction cross(Direction a, Direction b) {
        return Direction.of(a.dy * b.dz - a.dz * b.dy, a.dz * b.dx - a.dx * b.dz, a.dx * b.dy - a.dy * b.dx);
    }

    public Direction turn(Direction face, int steps) {
        if (face.axis() == axis.axis()) return face;
        return switch (steps & 3) {
            case 1 -> cross(axis, face);
            case 2 -> face.opposite();
            case 3 -> cross(face, axis);
            default -> face;
        };
    }

    /** Precompute the exact native orientation for every block basis, including pitched and rolled blocks. */
    private static final class Table {
        static final RotationTuple[][][] ROTATIONS = build();

        private static RotationTuple[][][] build() {
            var result = new RotationTuple[Direction.ALL.length][4][RotationTuple.VALUES.length];
            var bases = new RotationTuple[Direction.ALL.length][Direction.ALL.length];
            for (RotationTuple r : RotationTuple.VALUES) {
                int y = up(r).ordinal(), z = front(r).ordinal();
                if (bases[y][z] == null) bases[y][z] = r;
            }
            for (var frame : FRAMES) for (int turns = 0; turns < 4; turns++) {
                for (RotationTuple r : RotationTuple.VALUES) {
                    Direction y = frame.turn(up(r), turns), z = frame.turn(front(r), turns);
                    RotationTuple match = bases[y.ordinal()][z.ordinal()];
                    if (match == null) throw new IllegalStateException("Missing orientation for " + y + " and " + z);
                    result[frame.axis.ordinal()][turns][r.index()] = match;
                }
            }
            return result;
        }

        private static Direction up(RotationTuple r) { return Direction.of(Blocks.rotate(r, 0, 1, 0)); }
        private static Direction front(RotationTuple r) { return Direction.of(Blocks.rotate(r, 0, 0, 1)); }
    }

    public RotationTuple turn(RotationTuple rotation, int steps) {
        if ((steps & 3) == 0) return rotation;
        // Preserve the original pitch/roll representation of the old vertical drive.
        if (axis.dy != 0) {
            var yaw = rotation.yaw().add(Rotation.ofDegrees(90 * ((steps * axis.dy) & 3)));
            return RotationTuple.of(yaw, rotation.pitch(), rotation.roll());
        }
        return Table.ROTATIONS[axis.ordinal()][steps & 3][rotation.index()];
    }
}
