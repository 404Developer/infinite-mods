package com.hytaleinfinite.api.entity;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Moves players and creatures along, as a belt carries them or a stream of air blows them: tick by
 * tick, it adds to how fast they go, as much as keeps them going so much faster that way.
 *
 * <p>What's added, they keep {@link #KEEP} of each tick after, so it's a little more than a share
 * {@code 1 - KEEP} of the speed wanted each tick. A player's own game moves them, though, and how
 * it does that can't be known here: so how fast each is then seen to go, while they don't move of
 * themselves, tells how much to add for them.
 */
public final class Pushing {
    /** How much of what's added a tick is kept the tick after. */
    public static final float KEEP = 0.6f;
    /** How much of the speed wanted is added a tick, to begin with. */
    private static final double FIRST = 1 - KEEP;
    /** The least and the most that may be, as they're watched. */
    private static final double LEAST = 0.05;
    private static final double MOST = 1.2;
    /** Over how many ticks how fast someone goes is watched, before what's added for them changes. */
    private static final int WATCH = 15;
    /** How far that may be from the speed wanted before it does, as a share of it. */
    private static final double NEAR = 0.15;
    /**
     * Going slower than this share of the speed wanted, they're held: against a wall, say. Then
     * pushing harder wouldn't move them, and would throw them when they came free.
     */
    private static final double HELD = 0.25;
    private static final int TICKS_PER_SECOND = 30;

    private static final VelocityConfig CONFIG = config();
    private static final Map<Ref<EntityStore>, Pushed> PUSHED = new ConcurrentHashMap<>();

    private Pushing() {}

    private static VelocityConfig config() {
        VelocityConfig config = new VelocityConfig();
        config.setGroundResistance(KEEP);
        config.setGroundResistanceMax(KEEP);
        config.setAirResistance(KEEP);
        config.setAirResistanceMax(KEEP);
        return config;
    }

    /** Someone being pushed: how much to add for them, and how fast they've gone of late. */
    private static final class Pushed {
        private double share = FIRST;
        @Nullable
        private Vector3d last;
        private long tick;
        private double gone;
        private double wanted;
        private int watched;
    }

    /**
     * Pushes a player or creature, so that it goes {@code wanted} faster, in blocks a second.
     *
     * @param still whether it isn't moving of itself just now: then how fast it goes is watched
     */
    public static void push(@Nonnull World world, @Nonnull Ref<EntityStore> entity, @Nonnull Vector3d wanted, boolean still) {
        Store<EntityStore> store = entity.getStore();
        Velocity velocity = store.getComponent(entity, Velocity.getComponentType());
        TransformComponent transform = store.getComponent(entity, TransformComponent.getComponentType());
        if (velocity == null || transform == null) {
            return;
        }
        Pushed pushed = PUSHED.computeIfAbsent(entity, ref -> new Pushed());
        Vector3d at = new Vector3d(transform.getPosition());
        long tick = world.getTick();
        double fast = Math.hypot(wanted.x, wanted.z);
        if (still && pushed.last != null && pushed.tick == tick - 1 && fast > 0.1) {
            // How far they went along the way they're pushed, since the tick before.
            pushed.gone += ((at.x - pushed.last.x) * wanted.x + (at.z - pushed.last.z) * wanted.z) / fast * TICKS_PER_SECOND;
            pushed.wanted += fast;
            if (++pushed.watched >= WATCH) {
                double ratio = pushed.gone / pushed.wanted;
                if (ratio >= HELD && ratio < 1 - NEAR) {
                    pushed.share = Math.min(MOST, pushed.share * 1.12);
                } else if (ratio > 1 + NEAR) {
                    pushed.share = Math.max(LEAST, pushed.share / 1.12);
                }
                pushed.gone = pushed.wanted = pushed.watched = 0;
            }
        } else if (!still) {
            pushed.gone = pushed.wanted = pushed.watched = 0;
        }
        pushed.last = at;
        pushed.tick = tick;
        velocity.addInstruction(new Vector3d(wanted).mul(pushed.share), CONFIG, ChangeVelocityType.Add);
    }

    /** How much of the speed wanted is added for someone each tick, as it stands. */
    public static double share(@Nonnull Ref<EntityStore> entity) {
        Pushed pushed = PUSHED.get(entity);
        return pushed == null ? FIRST : pushed.share;
    }

    /** Forgets those that are gone, and those that haven't been pushed for a while. */
    public static void forget(@Nonnull World world) {
        long tick = world.getTick();
        // Each world has its own tick counter. A long-running world must never expire the
        // motion history of players in a younger world.
        var store = world.getEntityStore().getStore();
        PUSHED.entrySet().removeIf(entry -> !entry.getKey().isValid()
            || (entry.getKey().getStore() == store && tick - entry.getValue().tick > 30 * TICKS_PER_SECOND));
    }

    /** Whether someone is moving of themselves just now: walking, running or the like. */
    public static boolean isMoving(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> entity) {
        MovementStates states = states(store, entity);
        return states != null && (states.walking || states.running || states.sprinting || states.jumping || states.climbing || states.swimming);
    }

    @Nullable
    public static MovementStates states(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> entity) {
        MovementStatesComponent movement = store.getComponent(entity, MovementStatesComponent.getComponentType());
        return movement == null ? null : movement.getMovementStates();
    }
}
