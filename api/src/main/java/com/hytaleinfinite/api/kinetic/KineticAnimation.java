package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;

/**
 * Shows a block's speed by playing its spin animation at the right rate.
 *
 * <p>Kinetic blocks share one convention: the parts that turn sit under a model node named
 * {@code Rotor}, the block's animation turns that node once counterclockwise (looking down its
 * +Y) every {@link #ANIMATION_RPM_FRAMES} frames, and its default animation speed is 0 so it stands
 * still until a network drives it. A block with a {@value #REVERSE_STATE} state, playing the same
 * turn backwards, shows the other direction.
 */
public final class KineticAnimation {
    /** RPM a spin animation shows when played at speed 1: one turn per 60 frames at 60 frames a second. */
    public static final float ANIMATION_RPM = 60;
    /** Frames in one turn of a spin animation. */
    public static final int ANIMATION_RPM_FRAMES = 60;
    /** The state that plays a block's spin backwards. */
    public static final String REVERSE_STATE = "Reverse";

    private static final long EPOCH = System.nanoTime();

    private KineticAnimation() {}

    static void apply(World world, int x, int y, int z, KineticBlock block, float speed, boolean placed) {
        BlockAnimationModule animations = BlockAnimationModule.get();
        if (animations == null) {
            return;
        }
        double offset = toothOffset(block, x, y, z);
        if (speed == 0) {
            if (placed && offset != 0) {
                // Still gears start half a tooth apart, so neighbours look meshed.
                animations.setBlockAnimationSpeed(world, x, y, z, 0f, (float) offset);
            } else if (!placed) {
                // Freeze where it is rather than snapping back.
                animations.setBlockAnimationSpeed(world, x, y, z, 0f);
            }
            return;
        }
        float rate = Math.abs(speed) / ANIMATION_RPM;
        if (speed < 0) {
            BlockType type = Blocks.type(world, x, y, z);
            if (type != null && type.getBlockForState(REVERSE_STATE) != null) {
                Blocks.setState(world, x, y, z, REVERSE_STATE);
            } else {
                rate = -rate;
            }
        } else {
            Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
        }
        // Every block's phase follows one clock, so blocks set at different times still line up.
        double turns = (System.nanoTime() - EPOCH) / 1.0e9 / 60.0 * Math.abs(speed) + offset;
        float phase = (float) (turns - Math.floor(turns));
        animations.setBlockAnimationSpeed(world, x, y, z, rate, phase);
    }

    /** Half a tooth on every other block, so gears beside each other interlock. */
    private static double toothOffset(KineticBlock block, int x, int y, int z) {
        if (block.teeth() <= 0 || ((x + y + z) & 1) == 0) {
            return 0;
        }
        return 0.5 / block.teeth();
    }
}
