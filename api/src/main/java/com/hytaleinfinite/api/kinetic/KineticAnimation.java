package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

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
 * <p>A gauge plays a longer animation, the same for every gauge: a stretch of
 * {@value #GAUGE_TURNS} turns of the rotor for each reading from 0 to {@value #GAUGE_LEVELS},
 * one after the other, with the model's {@code Needle} node (and {@code Needle_Back}, for a dial on
 * the back) held at that reading through it. A block plays one animation, and its rotor needs that
 * clock; so a gauge is sent a frame in the stretch of the reading it shows, as far into it as its
 * rotor's angle says, and its needle moves a step a tick by being sent into the next stretch.
 * {@link #gaugeLevel} says which reading a speed shows, and {@link #stressLevel} which reading a
 * network's load shows.
 *
 * <p>A block with an arm that strikes now and then, as a press has ({@link KineticBlock#stroke()}),
 * plays one long animation too, turning all through it: first {@value #STROKE_IDLE_TURNS} turns
 * with its arm at rest, and then its stroke, made once starting from each frame of a turn, each in
 * a stretch of {@value #STROKE_SPAN_FRAMES} frames, at rest again at the end of it. A stroke can so
 * begin wherever the shaft has got to ({@link #strokeFrame}). Its Reverse state plays the same
 * strokes, turning the other way.
 *
 * <p>A block with a head that goes down into what it works on and stays there while it works, as
 * a mixer's does ({@link KineticBlock#dip()}), plays one long animation too, turning all through
 * it: first {@value #DIP_HOLD_TURNS} turns with its head up, then as many with it down; then its
 * head's way down, made once starting from each frame of a turn, each in a stretch of
 * {@value #STROKE_SPAN_FRAMES} frames, down at the end of it; then its way up, likewise, up at the
 * end. A move can so begin wherever the shaft has got to ({@link #dipFrame}). The head's own parts
 * may turn at a speed of their own in each, as long as each picks up where the last left off.
 *
 * <p>A block that a bearing carries round its axis, as a windmill's sails ({@link KineticBlock#carried()}),
 * has a state for each place round the axis it can be carried at, out to {@value #ORBIT_REACH}
 * blocks along its model's X and Z ({@link #orbitState}). Each state's animation moves its rotor to
 * the axis and turns it there once a loop, the rest of the block under a node that it moves back by
 * as much, so that the block goes round the axis at the speed a rotor would turn: the bearing's.
 * It has no Reverse state, as it's carried facing the way that turns it forward.
 *
 * <p>A block's angle follows its network: {@link KineticNetworks.Network#drive} counts the turns the
 * network has made, and a block turns {@link KineticNetworks.Node#ratio} times for each, from its
 * rest angle. When a network changes, the new one carries on from where the old one stood, so its
 * blocks don't jump: a stopped crank stays where it stopped, and starts again from there. The game
 * takes an angle once and plays on from it, on its own clock, which can fall behind ours (while
 * paused, or on a slow frame); so when a network changes, {@link KineticNetworks} sends every block
 * in it its angle at the same moment, and again shortly after, and a block placed into a turning
 * network meets the others at the same angle. The rest angle is half a tooth on every other block
 * across the axis, by the parity of the block's two coordinates across its axis
 * ({@link #restsOffset}): cogs beside each other interlock, a large cog interlocks with the cogs
 * diagonally beside it, and blocks stacked along an axis line up. Every block of a network turns
 * in step with its drive, so they keep interlocking wherever it stands. That needs a whole number
 * of teeth in a quarter turn: cogs have {@value #STANDARD_TEETH}, large cogs twice as many.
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
    /**
     * The top reading of a gauge, over its 270-degree sweep: for speed, eight for each doubling of
     * speed from 8 RPM, so 16 RPM reads 16 and 256 RPM, the top, reads 48; for stress, a 48th of
     * the network's capacity each.
     */
    public static final int GAUGE_LEVELS = 48;
    /** Turns of the rotor in each reading's stretch of a gauge's animation. */
    public static final int GAUGE_TURNS = 4;
    /** Frames in each reading's stretch of a gauge's animation. */
    public static final int GAUGE_SPAN_FRAMES = GAUGE_TURNS * ANIMATION_RPM_FRAMES;
    /** Turns at the start of the animation of a block that strikes, its arm at rest. */
    public static final int STROKE_IDLE_TURNS = 20;
    /**
     * Frames in each stretch with a stroke in it: two turns and a frame, so that each begins a
     * frame further round its shaft's turn than the last.
     */
    public static final int STROKE_SPAN_FRAMES = 2 * ANIMATION_RPM_FRAMES + 1;
    /** Turns in each of the two stretches a dipping block's animation starts with: its head up, then down. */
    public static final int DIP_HOLD_TURNS = 8;
    /** The first frame of a dipping block's moves down, after its head's two stretches at rest. */
    public static final int DIP_DOWN_FROM = 2 * DIP_HOLD_TURNS * ANIMATION_RPM_FRAMES;
    /** The first frame of its moves up, after its moves down. */
    public static final int DIP_UP_FROM = DIP_DOWN_FROM + ANIMATION_RPM_FRAMES * STROKE_SPAN_FRAMES;

    /**
     * How far from the axis of what carries it a block can be carried round it, in blocks along each
     * of its model's X and Z.
     */
    public static final int ORBIT_REACH = 10;
    /** The start of the name of each state of a carried block for where it is round the axis. */
    public static final String ORBIT_STATE = "Orbit";

    /**
     * Where a block's parts are, besides its turn: a gauge's needle at {@code reading}; an arm
     * {@code stroke} turns into a stroke, or -1 at rest; and a head where {@code dip} says (null if
     * it has none), {@code dipTurns} turns into its move if it's on its way.
     */
    record Pose(int reading, double stroke, @Nullable KineticNetworks.Dip dip, double dipTurns) {}

    private static final long EPOCH = System.nanoTime();

    private KineticAnimation() {}

    /**
     * Shows the block as solved: its direction (switching to or from its Reverse state), its speed,
     * and its angle; for a gauge, at the reading {@code shown}, and for a block at a stroke, so many
     * turns into it (else -1). False if the game's animations took nothing (its section isn't loaded).
     */
    static boolean apply(World world, int x, int y, int z, Direction front, KineticNetworks.Node node, Pose pose, String variant,
                         boolean resetWhenIdle) {
        BlockAnimationModule animations = BlockAnimationModule.get();
        if (animations == null) {
            return false;
        }
        float speed = node.speed();
        BlockType type = Blocks.type(world, x, y, z);
        float rate = Math.abs(speed) / ANIMATION_RPM;
        // A block with no Reverse state keeps the state it's in: a carried block's says where it is.
        boolean reversible = type != null && type.getBlockForState(REVERSE_STATE) != null;
        boolean reversed;
        if (speed < 0) {
            reversed = reversible;
            if (!reversed) {
                rate = -rate; // no Reverse state: played backwards instead
            }
        } else if (speed > 0) {
            reversed = false;
        } else {
            // Still: it holds its angle, shown whichever way it was last turning.
            reversed = isReversed(Blocks.state(world, x, y, z));
        }
        if (node.isGauge() && reversible && type.getBlockForState("BandSlow") != null) {
            DriveRules.Tier tier = DriveRules.current().tier(speed);
            variant = tier == DriveRules.Tier.NONE ? "" : "Band" + tier.label();
            resetWhenIdle = true;
        }
        if (reversible && (speed != 0 || !variant.isEmpty() || resetWhenIdle)) {
            if (variant.isEmpty() && type.isState()) {
                String current = Blocks.state(world, x, y, z);
                String tint = current.startsWith(REVERSE_STATE) ? current.substring(REVERSE_STATE.length()) : current;
                if (tint.startsWith("Tint") && type.getBlockForState(REVERSE_STATE + tint) != null) variant = tint;
            }
            String state = reversed ? REVERSE_STATE + variant : variant;
            Blocks.setState(world, x, y, z, state.isEmpty() ? Blocks.DEFAULT_STATE : state);
        }
        float frame = frame(node, front, pose, reversed, rate < 0, seconds());
        return animations.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, rate, frame);
    }

    /**
     * Sets the block's angle again (and a gauge's reading) without changing its speed. The game takes
     * an angle once, then plays the animation on from it, so this puts right a block whose game
     * started it from nothing (its chunk just sent), lost the angle (its model was being rebuilt), or
     * fell behind (paused); and it moves a gauge's needle, and starts and ends a stroke. False if the
     * game's animations took nothing.
     */
    static boolean refresh(World world, int x, int y, int z, Direction front, KineticNetworks.Node node, Pose pose) {
        BlockAnimationModule animations = BlockAnimationModule.get();
        if (animations == null) {
            return false;
        }
        boolean reversed = isReversed(Blocks.state(world, x, y, z));
        boolean backwards = node.speed() < 0 && !reversed;
        float frame = frame(node, front, pose, reversed, backwards, seconds());
        return animations.setBlockAnimationPhase(world.getChunkStore(), x, y, z, frame);
    }

    /**
     * The frame that shows a block in a pose: with its head where it is, if it has one; at a
     * stroke, if it's at one; or else as the {@link #frame} without either.
     */
    private static float frame(KineticNetworks.Node node, Direction front, Pose pose, boolean reversed, boolean backwards, double seconds) {
        if (pose.dip() != null) {
            return dipFrame(spinFrame(angle(node, front, seconds), reversed), pose.dip(), pose.dipTurns(), backwards);
        }
        return pose.stroke() < 0
            ? frame(node, front, pose.reading(), reversed, backwards, seconds)
            : strokeFrame(spinFrame(angle(node, front, seconds), reversed), pose.stroke());
    }

    /**
     * The frame of the animation of a block with a head that dips which shows its head where
     * {@code dip} says, {@code turns} turns into its move if it's on its way, and its shaft just at
     * the frame {@code spin} of its turn. Up or down, it's in the first turn of that stretch, which
     * leaves the rest for the game to play on through; or in the last if the game plays it
     * {@code backwards}.
     */
    public static float dipFrame(float spin, @Nonnull KineticNetworks.Dip dip, double turns, boolean backwards) {
        int last = backwards ? (DIP_HOLD_TURNS - 1) * ANIMATION_RPM_FRAMES : 0;
        return switch (dip) {
            case UP -> last + spin;
            case DOWN -> DIP_HOLD_TURNS * ANIMATION_RPM_FRAMES + last + spin;
            case LOWERING -> DIP_DOWN_FROM + moveFrame(spin, turns);
            case RAISING -> DIP_UP_FROM + moveFrame(spin, turns);
        };
    }

    /**
     * Where, from the first of a block's stretches of moves (or strokes), is the frame that shows
     * it {@code turns} turns into one, to half a frame, its shaft just at the frame {@code spin}: in
     * the stretch whose move began at the frame of the shaft's turn that this one did.
     */
    private static float moveFrame(float spin, double turns) {
        long began = Math.round(spin - turns * ANIMATION_RPM_FRAMES);
        int stretch = (int) Math.floorMod(began, (long) ANIMATION_RPM_FRAMES);
        return stretch * STROKE_SPAN_FRAMES + (spin - began);
    }

    /**
     * The frame of the animation of a block that strikes which shows it {@code turns} turns into a
     * stroke, to half a frame, and its shaft just at the frame {@code spin} of its turn.
     */
    public static float strokeFrame(float spin, double turns) {
        return STROKE_IDLE_TURNS * ANIMATION_RPM_FRAMES + moveFrame(spin, turns);
    }

    /**
     * The frame of the block's animation that shows it at {@code seconds}: of its spin as made, or
     * of the backward one if {@code reversed}. A gauge's is in the stretch of the reading
     * {@code shown}: in its first turn, which leaves the rest for the game to play on through, or in
     * its last if the game plays it {@code backwards}.
     */
    public static float frame(KineticNetworks.Node node, Direction front, int shown, boolean reversed, boolean backwards, double seconds) {
        float spin = spinFrame(angle(node, front, seconds), reversed);
        if (!node.isGauge()) {
            return spin;
        }
        int level = Math.max(0, Math.min(GAUGE_LEVELS, shown));
        int turn = backwards ? GAUGE_TURNS - 1 : 0;
        return level * GAUGE_SPAN_FRAMES + turn * ANIMATION_RPM_FRAMES + spin;
    }

    /**
     * The reading a gauge shows for {@code speed} RPM either way, 0 to {@link #GAUGE_LEVELS}: evenly
     * up to 8 at 8 RPM, then 8 more for each doubling, to the top at 256 RPM and beyond.
     */
    public static int gaugeLevel(float speed) {
        double rpm = Math.abs(speed);
        double position = rpm < 8 ? rpm / 8 : 1 + Math.log(rpm / 8) / Math.log(2);
        return (int) Math.max(0, Math.min(GAUGE_LEVELS, Math.round(8 * position)));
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

    /**
     * The state of a carried block that shows it {@code x} and {@code z} blocks from the axis of
     * what carries it, along its model's X and Z: "Orbit_3_M2" for 3 and -2, an "M" for minus (the
     * game wants each part of a state's name after a "_" to start with a capital or a digit). Its
     * animation turns it round that axis. On the axis it's "Orbit_0_0", which a block may leave
     * out: then it shows its default state there.
     */
    @Nonnull
    public static String orbitState(int x, int z) {
        return ORBIT_STATE + "_" + signed(x) + "_" + signed(z);
    }

    private static String signed(int n) {
        return n < 0 ? "M" + -n : Integer.toString(n);
    }

    /** Whether a block in this state shows its turn backwards. */
    private static boolean isReversed(String state) {
        return state.startsWith(REVERSE_STATE);
    }

    /** Seconds on the clock networks drive by. */
    public static double seconds() {
        return (System.nanoTime() - EPOCH) / 1.0e9;
    }

    /**
     * The block's angle at {@code seconds} on the clock, in turns counterclockwise looking at its
     * front: its rest angle (about the world's axis, as {@link KineticNetworks.Node#rest} gives it),
     * and {@link KineticNetworks.Node#ratio} turns for each of its network's.
     */
    public static double angle(KineticNetworks.Node node, Direction front, double seconds) {
        // The rest angle is set about the world's axis, the same for both ways a block can face.
        return node.rest() * front.sign() + node.ratio() * node.network().drive(seconds);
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
     * The frame of a one-turn spin animation that shows {@code angle} (in turns, counterclockwise
     * looking at the front): of the animation as made, or of the backward one if {@code reversed}.
     */
    public static float spinFrame(double angle, boolean reversed) {
        double turn = reversed ? -angle : angle;
        double frame = (turn - Math.floor(turn)) * ANIMATION_RPM_FRAMES;
        // Rounding can land on the last frame's end, which is the first's start.
        return frame >= ANIMATION_RPM_FRAMES ? 0 : (float) frame;
    }
}
