package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import javax.annotation.Nonnull;

/**
 * Hand cranks: each turn a player gives one (Use repeats while it's held) keeps it turning a
 * moment longer; once they let go, it stops. Turning one while crouching turns it the other way.
 */
public final class HandCranks {
    /** How long a crank keeps turning after a turn: a little longer than Use takes to repeat. */
    static final long GRACE_NANOS = 600_000_000L;

    private static ComponentType<ChunkStore, HandCrank> type;

    private final BlockTracker cranks;

    public HandCranks(@Nonnull ComponentType<ChunkStore, HandCrank> componentType, @Nonnull BlockTracker cranks) {
        type = componentType;
        this.cranks = cranks;
    }

    /**
     * Turns the crank at a block: clockwise looking at its front, or the other way if {@code back}.
     * Returns false if the block isn't a crank. Call on the world's thread.
     */
    public static boolean turn(@Nonnull World world, int x, int y, int z, boolean back) {
        HandCrank crank = type == null ? null : BlockEntities.get(type, world, x, y, z);
        if (crank == null) {
            return false;
        }
        crank.turnedAt = System.nanoTime();
        crank.turning = true;
        return KineticSource.set(world, x, y, z, back ? crank.speed() : -crank.speed());
    }

    /** Stops the cranks no one has turned for a moment. */
    public void tick(@Nonnull World world) {
        long[] positions = cranks.positions(world);
        if (positions.length == 0) {
            return;
        }
        long now = System.nanoTime();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            HandCrank crank = BlockEntities.get(type, world, x, y, z);
            if (crank == null || (crank.turning && now - crank.turnedAt <= GRACE_NANOS)) {
                continue;
            }
            crank.turning = false;
            Float speed = KineticSource.get(world, x, y, z);
            if (speed != null && speed != 0) {
                KineticSource.set(world, x, y, z, 0);
            }
        }
    }
}
