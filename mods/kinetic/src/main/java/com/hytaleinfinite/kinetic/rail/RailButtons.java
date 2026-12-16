package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import javax.annotation.Nullable;

/** The three switches and the raised horn on the operator's side of a control stand. */
enum RailButtons {
    REVERSE(-1), BRAKE(0), AHEAD(1), HORN(RailRiders.HORN);

    private final int command;

    RailButtons(int command) { this.command = command; }

    int command(boolean crouching) {
        return crouching && this != HORN ? 2 * command : command;
    }

    /** Classify the first solid hit in the unrotated model, independently of hitbox order.
     * The four caps keep their interaction volumes when depressed. Nothing else rises above
     * the 26-pixel shelf. Facing the nose (+Z), the operator's left is model +X. */
    @Nullable
    static RailButtons at(Box part) {
        if (part.max.y <= 26 / 32d) return null;
        if (part.min.z > .5) return HORN;
        if (part.min.x > .5) return REVERSE;
        if (part.max.x < .5) return AHEAD;
        return BRAKE;
    }
}
