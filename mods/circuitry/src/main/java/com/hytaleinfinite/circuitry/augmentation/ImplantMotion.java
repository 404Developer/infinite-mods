package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.HiddenPlayersManager;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.circuitry.augmentation.Implant.*;

/** Reversible native character settings. Store only what this session actually changed. */
final class ImplantMotion {
    private static final String HEALTH = "Circuitry_Health";
    private static final VelocityConfig ASSIST = new VelocityConfig();
    private final Set<HiddenPlayersManager> viewers = new HashSet<>();
    private UUID hidden;
    private MovementSettings motion;
    private float before, current;
    private float priorSize = 1f;
    private EntityScaleComponent applied;
    private long nextStep;
    ReturnGate gate;

    static final class Departure extends RefSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() { return ImplantEffects.type; }

        @Override public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                                            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {}

        @Override public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {
            var profile = commands.getComponent(ref, ImplantEffects.type);
            if (profile == null) return;
            profile.motion.stop();
            // Every world has its own tick counter. Never carry a pending swing, window or
            // cooldown from a long-running world into a freshly generated one.
            profile.reach.depart();
            profile.combat.depart();
            profile.miningReady = profile.nextFeed = profile.nextPortal = profile.nextLunge = profile.nextScan = 0;
            profile.scanning = false;
        }
    }

    private void stop() {
        if (motion != null && motion.baseSpeed == current) motion.baseSpeed = before;
        if (applied != null) applied.setScale(priorSize);
        reveal();
        motion = null;
        applied = null;
        nextStep = 0;
        gate = null;
    }

    void tick(World world, PlayerRef player, Ref<EntityStore> ref, TransformComponent body, AugmentProfile p) {
        var store = ref.getStore();
        int tps = Math.max(1, world.getTps());
        if (gate != null && (!p.active(GATE) || gate.tick(world))) gate = null;
        if ((world.getTick() + player.getUuid().hashCode()) % Math.max(1, tps / 5) == 0) {
            var stats = store.getComponent(ref, EntityStatMap.getComponentType());
            if (stats != null) {
                int id = DefaultEntityStatTypes.getHealth();
                int boost = (p.active(HEART) ? 6 : 0) + (p.active(VITAL) ? 4 : 0)
                    + (p.active(ENDURE) ? 10 : 0) + (p.active(IMMORTAL) ? 10 : 0);
                var previous = stats.getModifier(id, HEALTH);
                if (boost == 0 && previous != null) stats.removeModifier(id, HEALTH);
                else if (boost > 0 && (!(previous instanceof StaticModifier bonus) || bonus.getAmount() != boost)) {
                    stats.putModifier(id, HEALTH, new StaticModifier(Modifier.ModifierTarget.MAX,
                        StaticModifier.CalculationType.ADDITIVE, boost));
                }
            }
            boolean sprint = ImplantEffects.legMode(store.getComponent(ref, InventoryComponent.Armor.getComponentType())) == SuitMode.STRIDE;
            speed(player, store.getComponent(ref, MovementManager.getComponentType()), p, sprint);
            resize(world, ref, Math.clamp(scale(p), .125f, 2f), p);
            if (p.active(VEIL)) hide(world, player);
            else reveal();
        }
        if (!p.active(GRAVITY) && !p.active(STEP)) return;
        var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var velocity = store.getComponent(ref, Velocity.getComponentType());
        if (movement == null || velocity == null) return;
        var state = movement.getMovementStates();
        if (state == null || state.passenger || state.flying || state.inFluid || state.gliding || state.mantling
                || state.climbing || state.sitting || state.sleeping) return;
        if (p.active(GRAVITY) && !state.onGround && !state.crouching) {
            // A small upward impulse per simulation step counteracts half of free-fall acceleration.
            velocity.addInstruction(new Vector3d(0, 4.905 / tps, 0), ASSIST, ChangeVelocityType.Add);
            var user = store.getComponent(ref, Player.getComponentType());
            if (user != null && user.getCurrentFallDistance() > 1) user.setCurrentFallDistance(1);
        }
        if (!p.active(STEP) || world.getTick() < nextStep || !state.onGround || state.crouching || state.jumping
                || !(state.walking || state.running || state.sprinting)) return;
        var feet = body.getPosition();
        double yaw = body.getRotation().yaw();
        int x = (int) Math.floor(feet.x - .72 * Math.sin(yaw)), y = (int) Math.floor(feet.y + .01);
        int z = (int) Math.floor(feet.z - .72 * Math.cos(yaw));
        if (Blocks.type(world, x, y, z) != null && !Blocks.isClear(Blocks.type(world, x, y, z))
                && clear(world, x, y + 1, z) && clear(world, x, y + 2, z)
                && clear(world, (int) Math.floor(feet.x), y + 2, (int) Math.floor(feet.z))) {
            velocity.addInstruction(new Vector3d(0, 5.2, 0), ASSIST, ChangeVelocityType.Add);
            nextStep = world.getTick() + Math.max(1, tps / 2);
        }
    }

    private void speed(PlayerRef player, MovementManager manager, AugmentProfile p, boolean sprint) {
        var settings = manager == null ? null : manager.getSettings();
        if (settings == null) return;
        float multiplier = (1 + (p.active(STRIDE) ? .25f : 0) + (p.active(SURGE) ? 2.5f : 0)) * (sprint ? 1.2f : 1);
        if (motion != settings || settings.baseSpeed != current) before = settings.baseSpeed;
        current = before * multiplier;
        motion = settings;
        if (settings.baseSpeed == current) return;
        settings.baseSpeed = current;
        manager.update(player.getPacketHandler());
    }

    /** Compact and Colossus modify the natural size. Micro scales the resulting size. */
    private static float scale(AugmentProfile p) {
        return (1f + (p.active(LARGE) ? 1f : 0) - (p.active(SMALL) ? .5f : 0)) * (p.active(TINY) ? .125f : 1f);
    }

    /** Check the entire proposed set before modifying the wearer's switches or removing an active design. */
    @Nullable
    static String sizeError(World world, Ref<EntityStore> ref, AugmentProfile profile, Implant design, boolean combine) {
        var proposed = profile.clone();
        proposed.switchState(design, combine);
        float factor = scale(proposed);
        if (factor < .125f || factor > 2f) return "Keep size between one eighth and double.";
        var size = ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType());
        float current = size == null ? 1f : size.getScale();
        float natural = current == profile.wornScale ? profile.naturalScale : current;
        return room(world, ref, factor * natural) ? null : "Move into open space first.";
    }

    private static boolean clear(World world, int x, int y, int z) {
        var block = Blocks.type(world, x, y, z);
        return block != null && Blocks.isClear(block);
    }

    private static boolean room(World world, Ref<EntityStore> ref, float scale) {
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (body == null || body.isSectionLoadPending() || !body.getPosition().isFinite()) return false;
        var pos = body.getPosition();
        double radius = scale * .32;
        for (int x = (int) Math.floor(pos.x - radius); x <= Math.floor(pos.x + radius); x++) {
            for (int z = (int) Math.floor(pos.z - radius); z <= Math.floor(pos.z + radius); z++) {
                for (int y = (int) Math.floor(pos.y + .01); y <= Math.floor(pos.y + 1.85 * scale); y++) {
                    if (!clear(world, x, y, z)) return false;
                }
            }
        }
        return true;
    }

    private void resize(World world, Ref<EntityStore> ref, float factor, AugmentProfile profile) {
        if (applied == null && factor == 1 && profile.wornScale == 0) return;
        var store = ref.getStore();
        var type = EntityScaleComponent.getComponentType();
        var size = store.getComponent(ref, type);
        // The entity and character profile may both have been saved mid-effect. Adopt that
        // component once so reconnecting cannot multiply the already adjusted player size.
        float currentSize = size == null ? 1 : size.getScale();
        if (applied == null || applied != size || currentSize != profile.wornScale) {
            boolean resume = size != null && currentSize == profile.wornScale;
            priorSize = resume ? profile.naturalScale : currentSize;
            applied = resume ? size : null;
            if (!resume) profile.wornScale = 0;
        }
        float goal = factor * priorSize;
        if (size != null && size.getScale() == goal) return;
        if (goal > (size == null ? 1 : size.getScale()) && !room(world, ref, goal)) return;
        var next = new EntityScaleComponent(goal);
        store.putComponent(ref, type, next);
        applied = factor == 1 ? null : next;
        profile.naturalScale = priorSize;
        profile.wornScale = factor == 1 ? 0 : goal;
    }

    private void hide(World world, PlayerRef wearer) {
        hidden = wearer.getUuid();
        var current = new HashSet<HiddenPlayersManager>();
        for (var observer : world.getPlayerRefs()) {
            if (observer == wearer) continue;
            var filter = observer.getHiddenPlayersManager();
            if (!filter.isPlayerHidden(hidden)) {
                filter.hidePlayer(hidden);
                viewers.add(filter);
            }
            current.add(filter);
        }
        viewers.removeIf(filter -> {
            if (current.contains(filter)) return false;
            filter.showPlayer(hidden);
            return true;
        });
    }

    private void reveal() {
        if (hidden == null) return;
        for (var viewer : viewers) viewer.showPlayer(hidden);
        viewers.clear();
        hidden = null;
    }
}
