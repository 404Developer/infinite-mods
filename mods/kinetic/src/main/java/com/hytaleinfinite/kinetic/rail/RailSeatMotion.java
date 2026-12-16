package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Rotation3fc;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** The most recent displayed transforms of one prop. Never shared across props or saved. */
final class RailSeatMotion {
    static final int TICKS = 2;

    static final class Pose {
        final Vector3d center = new Vector3d();
        final Rotation3f turn = new Rotation3f();
        long tick = Long.MIN_VALUE;
    }

    private final Pose[] poses = new Pose[TICKS + 1];
    private int index;

    RailSeatMotion() {
        for (int i = 0; i < poses.length; i++) poses[i] = new Pose();
    }

    RailSeatMotion(long tick, Vector3d center, Rotation3fc turn) {
        this();
        move(tick, center, turn);
    }

    Pose current() { return poses[index]; }

    void move(long tick, Vector3d center, Rotation3fc turn) {
        if (tick != current().tick) index = (index + 1) % poses.length;
        var pose = current();
        pose.center.set(center);
        pose.turn.set(turn);
        pose.tick = tick;
    }

    @Nullable
    Pose previous(int back, long tick) {
        var old = poses[(index + poses.length - back) % poses.length];
        return old.tick >= tick - TICKS && old.tick < tick ? old : null;
    }

    RailSeatMotion copy() {
        var pose = current();
        return new RailSeatMotion(pose.tick, pose.center, pose.turn);
    }
}
