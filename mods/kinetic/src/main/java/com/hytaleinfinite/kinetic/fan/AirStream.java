package com.hytaleinfinite.kinetic.fan;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mixing.EmberCage;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * A fan's stream of air: which way it goes, how far it reaches, and what it does block by block.
 * Blown through water, fire or lava, air carries on doing what that does, downstream of it, until
 * it's blown through something else that does something. Blown level, it takes up what's in the
 * block under it as well: for water and lava, which flow out past anything that lets air through,
 * stay put in a hole.
 *
 * <p>Air reaches further the faster a fan turns, and stops at the first block in its way that it
 * can't get past: a whole block stops it where it starts; a block that fills part of its space
 * stops it as deep in as it's solid, at five points across it, and one with a gap at any of them
 * lets it through. So air blows over a belt or a depot, and down onto one stops at its top. Fences,
 * leaves, bars, campfires and braziers let air through.
 */
final class AirStream {
    /** How far a fan blows, in blocks from its front, at the slowest... */
    static final double LEAST_REACH = 3;
    /** At full speed the configured range applies. */
    static final float FULL_RPM = 256;
    /** Where a block in the way is tested, across the face the air meets, from its corner. */
    private static final double[][] TESTED = {{0.25, 0.25}, {0.25, 0.75}, {0.5, 0.5}, {0.75, 0.25}, {0.75, 0.75}};
    /** How far air reaches into the block that stops it, past where it's solid: a little. */
    private static final double INTO = 1 / 32.0;
    /** Blocks air gets through whatever they fill: by what their names have in them. */
    private static final String[] AIRY = {"Fence", "Leaves", "Bars", "Campfire", "Brazier"};

    /** The fan. */
    final int x;
    final int y;
    final int z;
    final Direction front;
    /** How fast the fan turned, as this was worked out. */
    final float speed;
    /** Whether air goes out of the fan's front; else it's drawn in there. */
    final boolean pushing;
    /** How far it reaches out of the fan's front face, in blocks. */
    final double reach;
    /** What it does in each block out from the fan: the first is the one in front of it. Null for nothing. */
    private final Airing[] airing;

    private AirStream(int x, int y, int z, Direction front, float speed, double reach, Airing[] airing) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.front = front;
        this.speed = speed;
        this.pushing = speed > 0;
        this.reach = reach;
        this.airing = airing;
    }

    /** How far a fan turning at this speed would blow with nothing in the way. */
    static double reach(float rpm) {
        double share = Math.min(Math.abs(rpm) / FULL_RPM, 1);
        return LEAST_REACH + (KineticSettings.current().fanRange() - LEAST_REACH) * share;
    }

    /**
     * Works out the stream of the fan at a block, facing {@code front} and turning at {@code speed}
     * about its own axis: counterclockwise, looking at its front, blows; clockwise draws air in.
     */
    @Nonnull
    static AirStream of(@Nonnull World world, int x, int y, int z, @Nonnull Direction front, float speed) {
        double reach = limit(world, x, y, z, front, reach(speed));
        int blocks = (int) Math.ceil(reach);
        Airing[] airing = new Airing[blocks];
        Airing now = null;
        // Following the air: out from the fan, or in to it.
        for (int n = 0; n < blocks; n++) {
            int i = speed > 0 ? n : blocks - 1 - n;
            int bx = x + front.dx * (i + 1);
            int by = y + front.dy * (i + 1);
            int bz = z + front.dz * (i + 1);
            Airing here = Airing.at(world, bx, by, bz);
            if (here == null && front.dy == 0) {
                here = Airing.at(world, bx, by - 1, bz);
            }
            if (here != null) {
                now = here;
            }
            airing[i] = now;
        }
        return new AirStream(x, y, z, front, speed, reach, airing);
    }

    /** How far air gets out of a fan, up to {@code most}. */
    private static double limit(World world, int x, int y, int z, Direction front, double most) {
        for (int i = 0; i < most; i++) {
            int bx = x + front.dx * (i + 1);
            int by = y + front.dy * (i + 1);
            int bz = z + front.dz * (i + 1);
            BlockType type = Blocks.type(world, bx, by, bz);
            if (type == null) {
                return i; // Not loaded: nothing's known past it.
            }
            if (Blocks.isClear(type) || isAiry(type)) {
                continue;
            }
            double depth = depth(Blocks.boxes(world, bx, by, bz), front);
            if (depth == Double.POSITIVE_INFINITY) {
                continue;
            }
            return depth <= 0 ? i : Math.min(i + depth + INTO, most);
        }
        return most;
    }

    private static boolean isAiry(BlockType type) {
        var base = Blocks.withoutState(type);
        String id = base == null ? type.getId() : base.getId();
        if (EmberCage.ID.equals(id) || "Kinetic_Burner".equals(id) || Airing.screen(id) != null) {
            return true;
        }
        for (String airy : AIRY) {
            if (id.contains(airy)) {
                return true;
            }
        }
        return false;
    }

    /**
     * How far into a block air goes that's blown {@code way} into it, before it's solid at all the
     * points tested; infinite if there's a gap at any of them.
     */
    static double depth(@Nonnull Box[] boxes, @Nonnull Direction way) {
        int axis = way.axis();
        int u = axis == 0 ? 1 : 0;
        int v = axis == 2 ? 1 : 2;
        double deepest = 0;
        for (double[] point : TESTED) {
            double first = Double.POSITIVE_INFINITY;
            for (Box box : boxes) {
                if (!(get(box.min, u) < point[0] && point[0] < get(box.max, u) && get(box.min, v) < point[1] && point[1] < get(box.max, v))
                    || get(box.max, axis) <= 0 || get(box.min, axis) >= 1) {
                    continue;
                }
                double hit = way.sign() > 0 ? Math.max(0, get(box.min, axis)) : Math.max(0, 1 - get(box.max, axis));
                first = Math.min(first, hit);
            }
            if (first == Double.POSITIVE_INFINITY) {
                return first; // A gap: air gets through.
            }
            deepest = Math.max(deepest, first);
        }
        return deepest;
    }

    private static double get(Vector3d at, int axis) {
        return axis == 0 ? at.x : axis == 1 ? at.y : at.z;
    }

    /** How many blocks out of the fan it reaches into, the last perhaps only partly. */
    int blocks() {
        return airing.length;
    }

    /** What it does in a block out of the fan, the first being 0; null for nothing. */
    @Nullable
    Airing block(int i) {
        return i >= 0 && i < airing.length ? airing[i] : null;
    }

    /** What it does at a point, by how far out along it the point is: null for nothing, and beyond it. */
    @Nullable
    Airing at(@Nonnull Vector3d point) {
        double out = out(point);
        return out < 0 || out > reach ? null : block((int) Math.floor(out));
    }

    /** How far a point is out of the fan's front face, along the stream. */
    double out(@Nonnull Vector3d point) {
        return (point.x - x - 0.5) * front.dx + (point.y - y - 0.5) * front.dy + (point.z - z - 0.5) * front.dz - 0.5;
    }

    /** The way the air moves: out of the fan's front, or in to it. */
    @Nonnull
    Direction flow() {
        return pushing ? front : front.opposite();
    }

    /** The corner of the box the stream fills with the least of each, in the world. */
    @Nonnull
    Vector3d min() {
        return corner(true);
    }

    /** The corner of the box the stream fills with the most of each. */
    @Nonnull
    Vector3d max() {
        return corner(false);
    }

    private Vector3d corner(boolean least) {
        double[] lo = {x, y, z};
        double[] hi = {x + 1, y + 1, z + 1};
        int axis = front.axis();
        if (front.sign() > 0) {
            lo[axis] += 1;
            hi[axis] += 1 + reach - 1;
        } else {
            hi[axis] -= 1;
            lo[axis] -= reach;
        }
        double[] at = least ? lo : hi;
        return new Vector3d(at[0], at[1], at[2]);
    }

    /** The middle of the fan. */
    @Nonnull
    Vector3d middle() {
        return new Vector3d(x + 0.5, y + 0.5, z + 0.5);
    }
}
