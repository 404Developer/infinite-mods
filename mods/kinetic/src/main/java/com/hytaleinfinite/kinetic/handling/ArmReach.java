package com.hytaleinfinite.kinetic.handling;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.handling.Handling.Station;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** Offsets in the arm's local frame. Keep the original eight indices, then the clip order in arm_reaches.py. */
record ArmReach(int x, int y, int z) {
    private static final String[] LEGACY = {"West", "East", "North", "South", "West2", "East2", "North2", "South2"};
    private static final int GROUP = 16;
    private static final int STRIDE = 32;
    private static final List<ArmReach> ALL = build();
    static final int COUNT = ALL.size();

    private static List<ArmReach> build() {
        var points = new ArrayList<ArmReach>();
        for (int d = 1; d <= 2; d++) {
            points.add(new ArmReach(-d, 0, 0));
            points.add(new ArmReach(d, 0, 0));
            points.add(new ArmReach(0, 0, -d));
            points.add(new ArmReach(0, 0, d));
        }
        for (int y = -4; y <= 4; y++) for (int z = -4; z <= 4; z++) for (int x = -4; x <= 4; x++) {
            int squared = x * x + y * y + z * z;
            if (squared == 0 || squared >= 25 || y == 0 && squared <= 4 && (x == 0 || z == 0)) continue;
            points.add(new ArmReach(x, y, z));
        }
        return List.copyOf(points);
    }

    static int index(Station at, long target) {
        var front = at.front();
        int dx = BlockPos.x(target) - at.x(), dy = BlockPos.y(target) - at.y(), dz = BlockPos.z(target) - at.z();
        return ALL.indexOf(new ArmReach((dx * front.dz - dz * front.dx) * at.vertical(),
            dy * at.vertical(), dx * front.dx + dz * front.dz));
    }

    static long position(Station at, int index) {
        var p = ALL.get(index);
        var f = at.front();
        int side = p.x * at.vertical();
        return BlockPos.pack(at.x() + side * f.dz + p.z * f.dx, at.y() + p.y * at.vertical(),
            at.z() - side * f.dx + p.z * f.dz);
    }

    static String label(Station at, int index) {
        long to = position(at, index);
        int dx = BlockPos.x(to) - at.x(), dy = BlockPos.y(to) - at.y(), dz = BlockPos.z(to) - at.z();
        var text = new java.util.StringJoiner(" ");
        if (dx != 0) text.add((dx < 0 ? "WEST " : "EAST ") + Math.abs(dx));
        if (dz != 0) text.add((dz < 0 ? "NORTH " : "SOUTH ") + Math.abs(dz));
        if (dy != 0) text.add((dy < 0 ? "DOWN " : "UP ") + Math.abs(dy));
        return text.toString();
    }

    static String state(int index) {
        return index < LEGACY.length ? LEGACY[index] : "Reach" + (index - LEGACY.length) / GROUP;
    }

    static float frame(int index, double progress) {
        if (index < LEGACY.length) return (float) (progress * 60);
        int start = (index - LEGACY.length) % GROUP * STRIDE;
        return (float) (start + 60 * Math.min(progress, 1 - progress));
    }

    /** The same wrist path as the exported linkage, with a side approach below the base. */
    static Vector3d load(Station at, int index, double progress) {
        var p = ALL.get(index);
        var f = at.front();
        double t = 2 * Math.min(progress, 1 - progress);
        double s = Math.clamp((t - .2) / .8, 0, 1);
        double reach = s * s * (3 - 2 * s);
        double dx = p.x * reach, dz = p.z * reach;
        if (p.y < 0) {
            double horizontal = Math.hypot(p.x, p.z);
            double swing = 38.0 / 32 * (1 - horizontal / 5) * Math.sin(Math.PI * reach);
            if (horizontal == 0) dz -= swing;
            else {
                dx += swing * p.x / horizontal;
                dz += swing * p.z / horizontal;
            }
        }
        double lift = Math.sin(Math.PI * t);
        double height = p.y * (p.y < 0 ? Math.pow(reach, 1.4) : reach);
        dx *= at.vertical();
        double palm = at.vertical() > 0 ? at.y() + 1 : at.y() - .48;
        return new Vector3d(at.x() + .5 + dx * f.dz + dz * f.dx, palm + at.vertical() * (height + .375 * lift * lift),
            at.z() + .5 - dx * f.dx + dz * f.dz);
    }
}
