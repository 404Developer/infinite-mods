package com.hytaleinfinite.api.tick;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.annotation.Nonnull;

/**
 * Code that runs once per world tick, on the world's thread, outside the ECS systems (so it may
 * read and change blocks freely). Mods register their machines' work here.
 */
public final class WorldTicks {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final List<Consumer<World>> HANDLERS = new CopyOnWriteArrayList<>();

    private WorldTicks() {}

    public static void register(@Nonnull Consumer<World> handler) {
        Registrations.add(HANDLERS, handler);
    }

    /** Steps due on this world tick. Suppliers and consumers stay in phase even after a late load. */
    public static int steps(long tick, int tps, int perSecond) {
        int rate = Math.max(1, tps);
        long phase = Math.floorMod(tick, rate);
        return (int) (((phase + 1) * perSecond) / rate - (phase * perSecond) / rate);
    }

    static void run(@Nonnull World world) {
        for (Consumer<World> handler : HANDLERS) {
            try {
                handler.accept(world);
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("A tick handler failed in world %s", world.getName());
            }
        }
    }
}
