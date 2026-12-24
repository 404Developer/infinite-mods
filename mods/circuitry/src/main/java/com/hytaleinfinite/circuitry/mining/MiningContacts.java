package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Short-lived movement samples and heat cooldowns owned by one world's beam resource. */
final class MiningContacts {
    private static final float HEAT = 5;
    private static final Damage.EnvironmentSource SOURCE = new Damage.EnvironmentSource("server.general.deathCause.burn");
    private final Map<UUID, Visit> visits = new HashMap<>();

    @FunctionalInterface
    interface Paths {
        boolean touching(Box body, Vector3dc at, @Nullable Vector3dc previous);
    }

    private static final class Visit {
        final Vector3d last = new Vector3d();
        long seen = Long.MIN_VALUE;
        double cooldown;
    }

    void check(World world, Paths paths) {
        if (world.getPlayerRefs().isEmpty()) {
            return;
        }
        DamageCause fire = DamageCause.getAssetMap().getAsset("Fire");
        if (fire == null || fire.doesBypassResistances()) {
            return;
        }
        long tick = world.getTick();
        var store = world.getEntityStore().getStore();
        for (PlayerRef player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (!eligible(store, ref, player)) {
                continue;
            }
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            Box body = bounds == null ? null : bounds.getBoundingBox();
            if (body == null || !body.min.isFinite() || !body.max.isFinite()
                    || body.max.x <= body.min.x || body.max.y <= body.min.y || body.max.z <= body.min.z
                    || transform == null || !transform.getPosition().isFinite()) {
                continue;
            }
            if (contact(player.getUuid(), tick, body, transform.getPosition(), paths)) {
                DamageSystems.executeDamage(ref, store, new Damage(SOURCE, fire, HEAT));
            }
        }
    }

    /** Keep sampling during cooldown. Only a position from the immediately preceding tick can establish a crossing. */
    boolean contact(UUID player, long tick, Box body, Vector3dc at, Paths paths) {
        var visit = visits.computeIfAbsent(player, ignored -> new Visit());
        boolean hit = visit.cooldown <= 1e-9 && paths.touching(body, at, visit.seen == tick - 1 ? visit.last : null);
        visit.last.set(at);
        visit.seen = tick;
        if (hit) visit.cooldown = .5;
        return hit;
    }

    private static boolean eligible(Store<EntityStore> store, @Nullable Ref<EntityStore> ref, PlayerRef player) {
        if (!player.isValid() || ref == null || !ref.isValid() || ref.getStore() != store
                || store.getComponent(ref, PlayerRef.getComponentType()) != player) {
            return false;
        }
        var actor = store.getComponent(ref, Player.getComponentType());
        return actor != null && actor.getGameMode() == GameMode.Adventure && !actor.hasSpawnProtection()
            && store.getComponent(ref, Invulnerable.getComponentType()) == null
            && store.getComponent(ref, DeathComponent.getComponentType()) == null
            && store.getComponent(ref, Teleport.getComponentType()) == null
            && store.getComponent(ref, PendingTeleport.getComponentType()) == null;
    }

    /** Age the cooldown even during a dark tick. Retain the preceding sample for a continuous crossing. */
    void advance(long tick, int rate) {
        if (visits.isEmpty()) return;
        double elapsed = 1d / Math.max(1, rate);
        visits.values().removeIf(visit -> {
            visit.cooldown = Math.max(0, visit.cooldown - elapsed);
            return visit.cooldown <= 1e-9 && visit.seen != tick - 1;
        });
    }
}
