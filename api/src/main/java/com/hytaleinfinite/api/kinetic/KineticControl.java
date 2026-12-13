package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.EnumMap;
import javax.annotation.Nullable;

/**
 * The live setting of a variable transmission. A mod supplies a lookup for its block component.
 * Call {@link KineticNetworks#controlChanged} when the setting changes, on the world's thread.
 */
public record KineticControl(int setting, boolean frontInput) {
    /** A disconnected transmission, also used when the component isn't loaded. */
    static final KineticControl OFF = new KineticControl(0, false);
    private static final EnumMap<KineticShape, Lookup> LOOKUPS = new EnumMap<>(KineticShape.class);

    @FunctionalInterface
    public interface Lookup {
        @Nullable KineticControl get(World world, int x, int y, int z);
    }

    /** A sequencer supplies a signed multiplier and its driven end. A controller supplies signed RPM. */
    public static void register(KineticShape shape, Lookup lookup) {
        if (shape != KineticShape.SEQUENCER && shape != KineticShape.CONTROLLER) {
            throw new IllegalArgumentException("Expected a variable transmission");
        }
        if (LOOKUPS.putIfAbsent(shape, lookup) != null) {
            throw new IllegalStateException("A control is already registered for " + shape);
        }
    }

    static KineticControl read(KineticShape shape, World world, int x, int y, int z) {
        Lookup lookup = LOOKUPS.get(shape);
        KineticControl control = lookup == null ? null : lookup.get(world, x, y, z);
        if (control == null) {
            return OFF;
        }
        int limit = shape == KineticShape.SEQUENCER ? 2 : (int) KineticSource.MAX_SPEED;
        return Math.abs((long) control.setting) <= limit ? control : OFF;
    }
}
