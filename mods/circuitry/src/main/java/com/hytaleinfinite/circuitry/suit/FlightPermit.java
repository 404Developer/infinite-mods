package com.hytaleinfinite.circuitry.suit;

import com.hypixel.hytale.protocol.FlyMode;
import com.hypixel.hytale.protocol.MovementSettings;

/** Borrow only native flight settings. Never roll back a later speed change from another effect. */
final class FlightPermit {
    private final MovementSettings settings;
    private final float horizontal;
    private final float vertical;
    private final float grantedHorizontal;
    private final float grantedVertical;
    final SuitMode mode;
    final float factor;

    FlightPermit(MovementSettings settings, SuitMode mode, float factor) {
        this.settings = settings;
        this.mode = mode;
        this.factor = factor;
        horizontal = settings.horizontalFlySpeed;
        vertical = settings.verticalFlySpeed;
        grantedHorizontal = limit(horizontal, mode == SuitMode.PRECISION ? 4f : 10f) * factor;
        grantedVertical = limit(vertical, mode == SuitMode.PRECISION ? 2.5f : 6f) * factor;
        settings.horizontalFlySpeed = grantedHorizontal;
        settings.verticalFlySpeed = grantedVertical;
        settings.fly = FlyMode.Allowed;
    }

    private static float limit(float speed, float max) {
        return speed > 0 && Float.isFinite(speed) ? Math.min(max, speed) : max;
    }

    boolean owns(MovementSettings current) {
        return current == settings && settings.fly == FlyMode.Allowed;
    }

    boolean revoked(MovementSettings current) {
        return current == settings && settings.fly == FlyMode.Disabled;
    }

    /** The original Adventure setting was Disabled. Leave Creative and replacement profiles alone. */
    boolean restore(MovementSettings current, boolean adventure) {
        if (current != settings) {
            return false;
        }
        if (settings.horizontalFlySpeed == grantedHorizontal) {
            settings.horizontalFlySpeed = horizontal;
        }
        if (settings.verticalFlySpeed == grantedVertical) {
            settings.verticalFlySpeed = vertical;
        }
        if (adventure && settings.fly == FlyMode.Allowed) {
            settings.fly = FlyMode.Disabled;
        }
        return true;
    }
}
