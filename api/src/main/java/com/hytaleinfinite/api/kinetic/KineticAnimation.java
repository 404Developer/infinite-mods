package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

/**
 * Shows a block's speed by playing its spin animation at the right rate, from the right angle.
 *
 * <p>Kinetic blocks share one convention: the parts that turn sit under a model node named
 * {@code Rotor}, the block's animation turns that node once counterclockwise (looking down its
 * +Y) every {@link #ANIMATION_RPM_FRAMES} frames, and its default animation speed is 0 so it stands
 * still until a network drives it. A block with a {@value #REVERSE_STATE} state, playing the same
 * turn backwards, shows the other direction. (A gearbox's animation turns its four sides instead,
 * each about its own axis, as {@link KineticNetworks.Node#speed} describes.)
 *
 * <p>A block with a gauge has a state for each of its readings instead: {@code Gauge_0} to
 * {@code Gauge_12}, and {@code Reverse_Gauge_0} to {@code Reverse_Gauge_12} turning backwards. Each
 * plays the same turn, holding the model's {@code Needle} node (and {@code Needle_Back}, for a dial
 * on the back) at that reading; {@link #gaugeLevel} says which reading a speed shows, and
 * {@link #stressLevel} which reading a network's load shows.
 *
 * <p>Every block's angle follows one clock: a block turning at {@code s} RPM has turned {@code s / 60}
 * turns a second since the clock started, from its rest angle. The game takes an angle once and
 * plays on from it, on its own clock, which can fall behind ours (while paused, or on a slow frame);
 * so when a network changes, {@link KineticNetworks} sends every block in it its angle at the same
 * moment, and again shortly after, and a block placed into a turning network meets the others at
 * the same angle. The rest angle is half a tooth on every other block across the axis, by the
 * parity of the block's two coordinates across its axis ({@link #restsOffset}): cogs beside each
 * other interlock, a large cog interlocks with the cogs diagonally beside it, and blocks stacked
 * along an axis line up. Meshed gears turn opposite ways, so their teeth keep interleaving as they
 * turn. That needs a whole number of teeth in a quarter turn: cogs have {@value #STANDARD_TEETH},
 * large cogs twice as many.
 */
public final class KineticAnimation {
    /** RPM a spin animation shows when played at speed 1: one turn per 60 frames at 60 frames a second. */
    public static final float ANIMATION_RPM = 60;
    /** Frames in one turn of a spin animation. */
    public static final int ANIMATION_RPM_FRAMES = 60;
    /** The state that plays a block's spin backwards. */
    public static final String REVERSE_STATE = "Reverse";
    /**
     * Teeth on the standard cog. Blocks without teeth of their own (shafts) take its half-tooth
     * offset, so they line up with the cogs on their axis.
     */
    public static final int STANDARD_TEETH = 8;
    /** What a gauge's states are called, before their reading: {@code Gauge_0} to {@code Gauge_12}. */
    public static final String GAUGE_STATE = "Gauge_";
    /**
     * Readings on a gauge, over its 270-degree sweep: for speed, two for each doubling of speed from
     * 8 RPM, so 16 RPM reads 4 and 256 RPM, the top, reads 12; for stress, a twelfth of the
     * network's capacity each.
     */
    public static final int GAUGE_LEVELS = 12;

    private static final long EPOCH = System.nanoTime();

    private KineticAnimation() {}

    /**
     * Shows the block as solved: its reading, if it's a gauge, and its turn at the node's speed from
     * the network's angle. False if the game's animations took nothing (its section isn't loaded).
     */
    static boolean apply(World world, int x, int y, int z, Direction front, KineticNetworks.Node node) {
        BlockAnimationModule animations = BlockAnimationModule.get();
        if (animations == null) {
            return false;
        }
        float speed = node.speed();
        BlockType type = Blocks.type(world, x, y, z);
        boolean gauged = type != null && type.getBlockForState(gaugeState(false, 0)) != null;
        float rate = Math.abs(speed) / ANIMATION_RPM;
        boolean reversed;
        if (speed < 0) {
            reversed = type != null && type.getBlockForState(gauged ? gaugeState(true, 0) : REVERSE_STATE) != null;
            if (!reversed) {
                rate = -rate;
            }
        } else if (speed > 0) {
            reversed = false;
        } else {
            // Still: back to its rest angle, in whichever direction it was last shown.
            reversed = isReversed(Blocks.state(world, x, y, z));
        }
        if (gauged) {
            Blocks.setState(world, x, y, z, gaugeState(reversed, node.reading()));
        } else if (speed != 0) {
            Blocks.setState(world, x, y, z, reversed ? REVERSE_STATE : Blocks.DEFAULT_STATE);
        }
        float frame = frame(angle(node.rest(), front, speed, seconds()), reversed);
        return animations.setBlockAnimationSpeed(world, x, y, z, rate, frame);
    }

    /**
     * Sets the block's angle again without changing its speed. The game takes an angle once, then
     * plays the animation on from it, so this puts right a block whose game started it from nothing
     * (its chunk just sent), lost the angle (its model was being rebuilt), or fell behind (paused). False
     * if the game's animations took nothing.
     */
    static boolean refresh(World world, int x, int y, int z, Direction front, KineticNetworks.Node node) {
        BlockAnimationModule animations = BlockAnimationModule.get();
        if (animations == null) {
            return false;
        }
        boolean reversed = isReversed(Blocks.state(world, x, y, z));
        return animations.setBlockAnimationPhase(world, x, y, z, frame(angle(node.rest(), front, node.speed(), seconds()), reversed));
    }

    /**
     * The reading a gauge shows for {@code speed} RPM either way, 0 to {@link #GAUGE_LEVELS}: evenly
     * up to 2 at 8 RPM, then 2 more for each doubling, to the top at 256 RPM and beyond.
     */
    public static int gaugeLevel(float speed) {
        double rpm = Math.abs(speed);
        double position = rpm < 8 ? rpm / 8 : 1 + Math.log(rpm / 8) / Math.log(2);
        return (int) Math.max(0, Math.min(GAUGE_LEVELS, Math.round(2 * position)));
    }

    /**
     * The reading a stress gauge shows for its network, 0 to {@link #GAUGE_LEVELS}: the share of
     * its sources' capacity its machines use, rounded up so any load shows; the top when it's
     * overstressed, and 0 when nothing drives it.
     */
    public static int stressLevel(KineticNetworks.Network network) {
        if (network.status() == KineticNetworks.Status.OVERSTRESSED) {
            return GAUGE_LEVELS;
        }
        if (network.status() != KineticNetworks.Status.RUNNING || network.capacity() <= 0) {
            return 0;
        }
        double share = network.stress() / network.capacity();
        return (int) Math.max(0, Math.min(GAUGE_LEVELS, Math.ceil(GAUGE_LEVELS * share - 1.0e-6)));
    }

    /** The state that shows a gauge's reading, turning backwards or not. */
    public static String gaugeState(boolean reversed, int level) {
        return (reversed ? REVERSE_STATE + "_" : "") + GAUGE_STATE + level;
    }

    /** Whether a block in this state shows its turn backwards. */
    private static boolean isReversed(String state) {
        return state.startsWith(REVERSE_STATE);
    }

    /** Seconds on the clock every block's angle follows. */
    public static double seconds() {
        return (System.nanoTime() - EPOCH) / 1.0e9;
    }

    /**
     * The block's angle at {@code seconds} on the clock, in turns counterclockwise looking at its
     * front, when it rests at {@code rest} (turns about the world's positive axis, as
     * {@link KineticNetworks.Node#rest} gives it) and turns at {@code speed} RPM about its front.
     */
    public static double angle(double rest, Direction front, float speed, double seconds) {
        // The rest angle is set about the world's axis, the same for both ways a block can face.
        return rest * front.sign() + speed / 60.0 * seconds;
    }

    /**
     * Whether a block on this axis usually rests half a tooth round: on every other block across
     * the axis, by the parity of its two coordinates across it. Two cogs side by side always differ
     * in that parity, so one of them stands half a tooth round: as each turns the other way, the
     * teeth of one stay between the teeth of the other. A large cog and the cogs diagonally beside
     * it share a parity, and a quarter turn holds a whole number of teeth on both, so they interlock
     * too.
     */
    public static boolean restsOffset(int axis, int x, int y, int z) {
        int across = switch (axis) {
            case 0 -> y + z;
            case 1 -> x + z;
            default -> x + y;
        };
        return (across & 1) != 0;
    }

    /** Half a tooth of a gear with this many teeth, in turns; a shaft's (0) takes the standard cog's. */
    public static double halfTooth(int teeth) {
        return 0.5 / (teeth > 0 ? teeth : STANDARD_TEETH);
    }

    /**
     * The usual rest angle, in turns counterclockwise about the world's positive axis: half a tooth
     * where {@link #restsOffset}, else 0. Large cogs meshed at right angles can rest half a tooth
     * from it, as {@link KineticNetworks.Node#rest} says.
     */
    public static double restAngle(int teeth, int axis, int x, int y, int z) {
        return restsOffset(axis, x, y, z) ? halfTooth(teeth) : 0;
    }

    /**
     * The frame of a spin animation that shows {@code angle} (in turns, counterclockwise looking at
     * the front): of the animation as made, or of the backward one if {@code reversed}.
     */
    public static float frame(double angle, boolean reversed) {
        double turn = reversed ? -angle : angle;
        double frame = (turn - Math.floor(turn)) * ANIMATION_RPM_FRAMES;
        // Rounding can land on the last frame's end, which is the first's start.
        return frame >= ANIMATION_RPM_FRAMES ? 0 : (float) frame;
    }
}
