package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** One copy of a rig. Local +ahead is east before turning, and left is seen from above. */
final class Rig {
    final int ox, oy, oz;
    final Direction front;
    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;

    Rig(SelfTest test, World world, int x, int y, int z, Direction front) {
        this.test = test;
        this.world = world;
        signals = SignalNetwork.of(world);
        ox = x;
        oy = y;
        oz = z;
        this.front = front;
    }

    int x(int ahead, int left) { return ox + ahead * front.dx + left * front.dz; }
    int z(int ahead, int left) { return oz + ahead * front.dz - left * front.dx; }

    /** A direction given for the copy that faces east. */
    Direction turn(Direction d) {
        return d.dy != 0 ? d : Direction.of(d.dx * front.dx - d.dz * front.dz, 0, d.dx * front.dz + d.dz * front.dx);
    }

    void put(int a, int h, int l, String id, Direction normal) {
        test.place(x(a, l), oy + h, z(a, l), id, turn(normal));
    }

    void put(int a, int h, int l, String id) { put(a, h, l, id, UP); }

    /** Floor part with a stone below it. */
    void floor(int a, int h, int l, String id) {
        put(a, h - 1, l, "Rock_Stone");
        put(a, h, l, id);
    }

    void aim(int a, int h, int l, String id, Direction to) {
        var d = turn(to);
        if (!Blocks.place(world, x(a, l), oy + h, z(a, l), id, SignalPlacement.along(d.dx, d.dz))) {
            test.fail("could not aim " + id + " " + d);
        }
    }

    void use(int a, int h, int l) {
        if (!LeverInteraction.use(world, x(a, l), oy + h, z(a, l))) test.fail("no switch at " + where(a, h, l));
    }

    int level(int a, int h, int l) { return signals.strength(x(a, l), oy + h, z(a, l)); }
    int input(int a, int h, int l) { return SignalInputs.level(world, x(a, l), oy + h, z(a, l)); }
    long pos(int a, int h, int l) { return BlockPos.pack(x(a, l), oy + h, z(a, l)); }
    Vector3d middle(int a, double h, int l) { return new Vector3d(x(a, l) + .5, oy + h, z(a, l) + .5); }
    String where(int a, int h, int l) { return x(a, l) + " " + (oy + h) + " " + z(a, l) + " facing " + front; }

    boolean is(int a, int h, int l, String id) {
        var type = Blocks.withoutState(Blocks.type(world, x(a, l), oy + h, z(a, l)));
        return type != null && id.equals(type.getId());
    }
}
