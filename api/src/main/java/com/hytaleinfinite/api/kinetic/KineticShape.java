package com.hytaleinfinite.api.kinetic;

/**
 * How a block connects to its neighbours. The block's axis is its model's +Y, turned the way the
 * block is placed; its front is the end of the axis that +Y points out of.
 */
public enum KineticShape {
    /** Connects at both ends of its axis, like a shaft. */
    SHAFT,
    /** A shaft with teeth: also meshes with cogs beside it that share its axis, turning them the other way. */
    COG,
    /** Connects only at its front: motor outputs and machine inputs. */
    FACE;

    /** Whether the block connects at its front (true) or back (false) end. */
    public boolean connectsAt(boolean front) {
        return front || this != FACE;
    }
}
