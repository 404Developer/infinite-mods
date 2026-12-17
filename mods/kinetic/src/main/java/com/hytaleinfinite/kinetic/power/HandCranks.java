package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticSettings;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hand cranks: each turn a player gives one (Use repeats while it's held) keeps it turning a
 * moment longer; once they let go, it stops. Turning one while crouching turns it the other way.
 */
public final class HandCranks {
    /**
     * How long a crank keeps turning after a turn, at most: until it knows how often Use repeats,
     * and when that's slow.
     */
    private static final double GRACE_SECONDS = .6;
    /** How long a crank keeps turning after a turn, at least, so a late repeat doesn't stop it. */
    private static final double MIN_GRACE_SECONDS = .35;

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
        long now = world.getTick();
        long gap = now - crank.turnedAt;
        if (crank.turning && gap > 0 && gap <= maximum(world)) {
            // Use repeating while held: learn how often, so it stops soon after it's let go.
            crank.interval = crank.interval == 0 ? gap : (3 * crank.interval + gap) / 4;
        }
        crank.turnedAt = now;
        crank.turning = true;
        return KineticSource.set(world, x, y, z, back ? crank.speed() : -crank.speed());
    }

    /** Spend stamina only after the crank accepts this input. Preserve longer delays from sprinting or combat. */
    public static boolean turnByHand(World world, int x, int y, int z, boolean back, @Nullable EntityStatMap stats) {
        float cost = KineticSettings.current().crankStaminaCost();
        if (cost <= 0) return turn(world, x, y, z, back);
        if (stats == null) return false;
        int index = DefaultEntityStatTypes.getStamina();
        var stamina = stats.get(index);
        if (stamina == null || stamina.get() < cost || !turn(world, x, y, z, back)) return false;
        stats.subtractStatValue(index, cost);
        var delay = stats.get("StaminaRegenDelay");
        if (delay != null && delay.get() > -.5f) stats.setStatValue(delay.getIndex(), -.5f);
        return true;
    }

    private static int maximum(World world) {
        return Math.max(1, (int) Math.ceil(GRACE_SECONDS * world.getTps()));
    }

    /** An input must last through actual drive updates, even when one tick stalls during world generation. */
    private static long grace(World world, HandCrank crank) {
        if (crank.interval == 0) return maximum(world);
        long min = (long) Math.ceil(MIN_GRACE_SECONDS * world.getTps());
        return Math.clamp(2 * crank.interval, min, maximum(world));
    }

    /** Stops the cranks no one has turned for a moment. */
    public void tick(@Nonnull World world) {
        long[] positions = cranks.positions(world);
        if (positions.length == 0) {
            return;
        }
        long now = world.getTick();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            HandCrank crank = BlockEntities.get(type, world, x, y, z);
            if (crank == null || (crank.turning && now - crank.turnedAt <= grace(world, crank))) {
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
