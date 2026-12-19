package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Optional surface wiring. Each set bit is one paid strip pointing toward its support in world space. */
public final class WireFaces {
    private WireFaces() {}

    public record State(int faces, int ordinary) {}

    public interface Provider {
        @Nullable State read(World world, Vector3i at);
        boolean supported(World world, Vector3i at, Direction side);
        /** The caller supplies one approved item. A failure must leave both the cell and payment unchanged. */
        boolean fit(World world, Vector3i at, Direction side, String item);
    }

    @Nullable private static Provider provider;
    public static void register(Provider wiring) { provider = wiring; }
    @Nullable public static Provider provider() { return provider; }

    // All protection listeners still receive the actual placement event. Only the interactive
    // corner picker must ignore it, as the support and the paid item are already specified.
    private static final ScopedValue<PlaceBlockEvent> FACE = ScopedValue.newInstance();
    public static void planned(PlaceBlockEvent event, Runnable notify) { ScopedValue.where(FACE, event).run(notify); }
    public static boolean planned(PlaceBlockEvent event) { return FACE.isBound() && FACE.get() == event; }
}
