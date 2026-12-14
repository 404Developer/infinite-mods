package com.hytaleinfinite.api.kinetic;

/**
 * How a block connects to its neighbours. The block's axis is its model's +Y (or what its type says,
 * see {@link KineticBlock#axis()}), turned the way the block is placed; its front is the end of the
 * axis that points out of.
 */
public enum KineticShape {
    /** Connects at both ends of its axis, like a shaft. */
    SHAFT,
    /** A through shaft with two side sockets joining a straight run of parallel shafts. */
    CHAIN,
    /** A chain drive whose sprocket ratio follows a control signal. */
    ADJUSTABLE_CHAIN,
    /** A shaft whose two ends disconnect when switched. */
    CLUTCH,
    /** A shaft whose ends turn in opposite directions when switched. */
    GEARSHIFT,
    /** A split shaft. Its output can stop, reverse or turn at double the input speed. */
    SEQUENCER,
    /** A horizontal shaft coupled to a perpendicular large cog immediately above it. */
    CONTROLLER,
    /**
     * A shaft with a small gear: also meshes with cogs beside it that share its axis, turning them
     * the other way, and with large cogs one block away diagonally across its axis.
     */
    COG,
    /**
     * A shaft with a gear twice a cog's size: meshes with cogs one block away diagonally across its
     * axis (they turn twice as fast, the other way), and with large cogs at right angles to it one
     * block away diagonally, where their rims meet.
     */
    LARGE_COG,
    /** Connects only at its front: motor outputs and machine inputs. */
    FACE,
    /**
     * Connects only at its back: a block mounted on what it turns, its front facing away, like a
     * hand crank.
     */
    BACK,
    /**
     * A small gear whose axle comes out only at its back: a machine with a gear round it, turned by
     * a shaft behind it or a cog at its side. Its gear meshes as a {@link #COG}'s does.
     */
    BACK_COG,
    /**
     * A small gear whose axle comes out only at its front: a machine that hangs under what drives
     * it, as a mixer does, turned by a shaft at its front or a cog at its side. Its gear meshes as
     * a {@link #COG}'s does.
     */
    FACE_COG,
    /**
     * Connects on the four sides round its axis, not at its ends, and turns rotation round corners:
     * looking at each side from outside, neighbouring sides turn opposite ways and opposite sides
     * the same way, so a shaft straight through comes out reversed.
     */
    GEARBOX,
    /**
     * Connects at neither end: a block that turns only with those it's linked to, as the middle of
     * a belt does ({@link KineticBlock#links()}).
     */
    NONE;

    public boolean isChain() {
        return this == CHAIN || this == ADJUSTABLE_CHAIN;
    }

    /** Whether {@link KineticNetworks#setShifted} can change how the ends turn together. */
    public boolean switchable() {
        return this == CLUTCH || this == GEARSHIFT;
    }

    /** Whether the block connects at its front (true) or back (false) end. */
    public boolean connectsAt(boolean front) {
        return switch (this) {
            case FACE, FACE_COG -> front;
            case BACK, BACK_COG -> !front;
            case GEARBOX, NONE -> false;
            default -> true;
        };
    }

    /** Whether the block has a gear that meshes with gears beside it. */
    public boolean isGear() {
        return isSmallGear() || this == LARGE_COG;
    }

    /** Whether the block has a gear of the small size, which meshes with others of that size beside it. */
    public boolean isSmallGear() {
        return this == COG || this == BACK_COG || this == FACE_COG;
    }
}
