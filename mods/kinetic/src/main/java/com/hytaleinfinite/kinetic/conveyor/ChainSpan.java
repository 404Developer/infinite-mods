package com.hytaleinfinite.kinetic.conveyor;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** One socket's view of a span. All motion, placement and pricing use its true 3D length. */
record ChainSpan(int dx, int dy, int dz, double length, double horizontal, int cost) {
    static final double UNIT = 2.5;

    @Nullable
    static ChainSpan between(int dx, int dy, int dz) {
        double flat = Math.hypot(dx, dz);
        double length = Math.hypot(flat, dy);
        if (length < UNIT || length > ChainConveyors.RANGE || Math.abs(dy) > flat) return null;
        return new ChainSpan(dx, dy, dz, length, flat, (int) Math.ceil(length / UNIT));
    }

    // Old saves have 2..32 in the low six bits. The unused value 1 means the next
    // three groups of seven bits store signed offsets. The remaining 36 bits identify the pair.
    long token() {
        long salt = ThreadLocalRandom.current().nextLong(1, 1L << 36);
        return salt << 27 | (long) (dx + 32) << 20 | (dy + 32) << 13 | (dz + 32) << 6 | 1;
    }

    @Nullable
    static ChainSpan decode(long token, Direction socket) {
        long value = Math.abs(token);
        int old = (int) (value & 63);
        if (old >= 2 && old <= ChainConveyors.RANGE)
            return new ChainSpan(socket.dx * old, 0, socket.dz * old, old, old, 1);
        if (old != 1) return null;
        int sign = token > 0 ? 1 : -1;
        return between(((int) (value >> 20 & 127) - 32) * sign, ((int) (value >> 13 & 127) - 32) * sign,
            ((int) (value >> 6 & 127) - 32) * sign);
    }

    long other(long pos) { return BlockPos.offset(pos, dx, dy, dz); }
    int pieces() { return (int) Math.round(length); }
    float yaw() { return (float) Math.atan2(dx, dz); }
    float pitch() { return (float) Math.atan2(dy, horizontal); }

    /** The link bends in a horizontal plane once it has reached a sprocket. */
    Vector3d point(Site at, double along, double across) {
        double progress = Math.clamp(along / length, 0, 1);
        double over = (along - progress * length) / horizontal;
        return new Vector3d(at.x() + .5 + dx * (progress + over) - dz * across / horizontal,
            at.y() + 20.0 / 32 + dy * progress + (dx == 0 ? 0 : .005),
            at.z() + .5 + dz * (progress + over) + dx * across / horizontal);
    }

    double toward(double x, double y, double z) { return (x * dx + y * dy + z * dz) / length; }

    String label() {
        if (dy == 0 && (dx == 0 || dz == 0))
            return Direction.of(Integer.signum(dx), 0, Integer.signum(dz)).toString();
        return "Δ " + dx + ", " + dy + ", " + dz;
    }
}
