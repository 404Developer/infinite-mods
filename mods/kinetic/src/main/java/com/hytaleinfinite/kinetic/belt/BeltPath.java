package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Where a belt runs: from its first block, at x, y, z, a step at a time to its last. A belt on a
 * slope starts at its lower end.
 *
 * @param dx how far each of its blocks is from the one before, in x; likewise {@code dy} and {@code dz}
 * @param length how many blocks it has
 * @param shaft which way the shafts it runs round lie
 */
public record BeltPath(int x, int y, int z, int dx, int dy, int dz, int length, @Nonnull Direction shaft) {
    /** How high a belt's top is over the floor of its block, in blocks. */
    public static final double TOP = 25 / 32.0;

    /** How much higher than that it is over the middle of a block on a slope, in blocks: it lies on the slant over its shafts. */
    private static final double LIFT = 9 / 32.0 * (Math.sqrt(2) - 1);
    /** Over how long a stretch something that rides up onto a slope tips up, in blocks. */
    private static final double TIPS = 0.25;

    /**
     * Where the belt runs that a block's part of; null if the game's rotation is none we know.
     *
     * @param rotation how the block's placed
     * @param slope whether it's one for a belt on a slope
     * @param index which of the belt's blocks it is
     */
    @Nullable
    static BeltPath of(int x, int y, int z, @Nonnull RotationTuple rotation, boolean slope, int index, int length) {
        Vector3i step = Blocks.rotate(rotation, 0, slope ? 1 : 0, 1);
        Vector3i across = Blocks.rotate(rotation, 1, 0, 0);
        Direction shaft = Direction.of(across.absolute());
        return shaft == null ? null
            : new BeltPath(x - step.x * index, y - step.y * index, z - step.z * index, step.x, step.y, step.z, length, shaft);
    }

    /** Where one of its blocks is, packed (see {@link BlockPos}). */
    public long block(int index) {
        return BlockPos.pack(x + dx * index, y + dy * index, z + dz * index);
    }

    /** Whether it carries things: one that runs straight up, or lies on its side, only turns shafts. */
    public boolean carries() {
        return shaft.axis() != 1 && (dx != 0 || dz != 0);
    }

    public boolean slopes() {
        return carries() && dy != 0;
    }

    /** Which way it runs along the ground, from its start to its end; null if it runs straight up. */
    @Nullable
    Direction ahead() {
        return Direction.of(dx, 0, dz);
    }

    /** Which way is to its right, looking along it; null if it runs straight up. */
    @Nullable
    Direction right() {
        return Direction.of(-dz, 0, dx);
    }

    /** How far up its slope something is that's so far along it, in blocks: 0 at the bottom. */
    private double climbed(double at) {
        return Math.clamp(at - 0.5 + LIFT, 0, length - 1);
    }

    /** Where something lies on it. */
    @Nonnull
    Vector3d place(double at, double aside) {
        double along = at - 0.5;
        double height = TOP + (dy == 0 ? 0 : dy * climbed(at));
        return new Vector3d(x + 0.5 + dx * along - dz * aside, y + height, z + 0.5 + dz * along + dx * aside);
    }

    /** How far along the belt a point is. */
    double along(double px, double pz) {
        return (px - x - 0.5) * dx + (pz - z - 0.5) * dz + 0.5;
    }

    /** How far to the belt's right a point is. */
    double aside(double px, double pz) {
        return (pz - z - 0.5) * dx - (px - x - 0.5) * dz;
    }

    /** How far something that's so far along it moves over the ground, for each block the belt does. */
    double pace(double at) {
        return slopes() && climbed(at) > 0 && climbed(at) < length - 1 ? Math.sqrt(0.5) : 1;
    }

    /** Which way something that rides it faces, in radians: along it, toward its end. */
    float yaw() {
        return (float) Math.atan2(-dx, -dz);
    }

    /** How far the front of something that's so far along it is tipped up, in radians. */
    float pitch(double at) {
        if (!slopes()) {
            return 0;
        }
        double up = at - 0.5 + LIFT;
        double onto = Math.clamp(Math.min(up, length - 1 - up) / TIPS + 0.5, 0, 1);
        return (float) (dy * onto * Math.PI / 4);
    }
}
