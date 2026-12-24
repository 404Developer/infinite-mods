package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreathingCheckEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemPhysicsComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemPhysicsSystem;
import com.hypixel.hytale.server.core.modules.entity.item.ItemPrePhysicsSystem;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.accelerator.RiftLanding;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.interaction.MachinePermissions.Kind;

/** One body can touch several cells. Resolve one liquid and charge one contact per body. */
final class IndustrialContacts extends EntityTickingSystem<EntityStore> {
    private static final VelocityConfig LIFT = new VelocityConfig();
    private static final Box LOOSE_ITEM = new Box(-.125, 0, -.125, .125, .25, .125);
    private static final String[] BOONS = {"HealthRegen_Buff_T1", "Food_Health_Boost_Small",
        "Food_Stamina_Boost_Small", "Food_Stamina_Regen_Small"};
    private static final String[] SLOWS = {"Slow", "Ability_Frost_Slow"};
    private static final Damage.EnvironmentSource HEAT = new Damage.EnvironmentSource("server.general.deathCause.burn");
    private static ResourceType<EntityStore, Timers> timers;

    static void setup(JavaPlugin plugin) {
        var registry = plugin.getEntityStoreRegistry();
        timers = registry.registerResource(Timers.class, Timers::new);
        registry.registerSystem(new IndustrialContacts());
        registry.registerSystem(new Breath());
    }

    public static final class Timers implements Resource<EntityStore> {
        private final Map<Ref<EntityStore>, Long> fire = new WeakHashMap<>();
        private final Map<Ref<EntityStore>, Long> jump = new WeakHashMap<>();

        @Override public Timers clone() { return new Timers(); }
    }

    /** Preserve the native breathing checks in every other liquid. */
    private static final class Breath extends EntityEventSystem<EntityStore, BreathingCheckEvent> {
        Breath() { super(BreathingCheckEvent.class); }

        @Override public Query<EntityStore> getQuery() { return Query.any(); }

        @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> commands, BreathingCheckEvent event) {
            if (event.getFluidId() <= Fluid.EMPTY_ID) return;
            var fluid = Fluid.getAssetMap().getAsset(event.getFluidId());
            if (fluid == null || !(fluid.getTicker() instanceof IndustrialFlow)) return;
            switch (WorldLiquids.liquid(fluid)) {
                case "Steam", "SheolFire", "StrangeMatter" -> event.setCanBreathe(true);
            }
        }
    }

    @Override public Query<EntityStore> getQuery() {
        return Query.and(TransformComponent.getComponentType(),
            Query.or(PlayerRef.getComponentType(), NPCComponent.getComponentType(), ItemComponent.getComponentType()));
    }

    /** Apply steam after native gravity, before native collision and movement. */
    @Override public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, ItemPrePhysicsSystem.class),
            new SystemDependency<>(Order.BEFORE, ItemPhysicsSystem.class));
    }

    @Override public boolean isParallel(int size, int tasks) { return false; }

    @Override public void tick(float dt, int index, ArchetypeChunk<EntityStore> chunk,
                               Store<EntityStore> store, CommandBuffer<EntityStore> commands) {
        var world = store.getExternalData().getWorld();
        boolean item = chunk.getComponent(index, ItemComponent.getComponentType()) != null;
        if (item) {
            if (chunk.getComponent(index, ItemPhysicsComponent.getComponentType()) == null
                    || chunk.getComponent(index, PickupItemComponent.getComponentType()) != null) return;
        } else if (WorldTicks.steps(world.getTick(), world.getTps(), 20) == 0) return;
        var transform = chunk.getComponent(index, TransformComponent.getComponentType());
        var box = chunk.getComponent(index, BoundingBox.getComponentType());
        if (transform == null || box == null && !item) return;
        var hit = touching(world, transform, box);
        if (hit == null || item && !"Steam".equals(hit.name)) return;
        var ref = chunk.getReferenceTo(index);
        // Effects and teleports can alter the entity's archetype. Recheck after the ECS pass.
        commands.run(s -> {
            if (!ref.isValid() || ref.getStore() != s || s.getComponent(ref, DeathComponent.getComponentType()) != null
                    || s.getComponent(ref, Teleport.getComponentType()) != null
                    || s.getComponent(ref, PendingTeleport.getComponentType()) != null
                    || MountPlugin.getInstance() != null && MountedComponent.getComponentType() != null
                        && s.getComponent(ref, MountedComponent.getComponentType()) != null) return;
            var body = s.getComponent(ref, TransformComponent.getComponentType());
            var bounds = s.getComponent(ref, BoundingBox.getComponentType());
            if (item && (s.getComponent(ref, ItemPhysicsComponent.getComponentType()) == null
                    || s.getComponent(ref, PickupItemComponent.getComponentType()) != null)) return;
            if (body != null && (bounds != null || item) && hit.equals(touching(world, body, bounds))) {
                hit.act(world, ref, body, dt);
            }
        });
    }

    @Nullable private static Contact touching(World world, TransformComponent transform, @Nullable BoundingBox bounds) {
        var pos = transform.getPosition();
        var box = bounds == null ? LOOSE_ITEM : bounds.getBoundingBox();
        if (!pos.isFinite() || !box.min.isFinite() || !box.max.isFinite() || box.min.distanceSquared(box.max) > 128
                || Math.abs(pos.x) > Integer.MAX_VALUE - 32d || Math.abs(pos.z) > Integer.MAX_VALUE - 32d
                || pos.y < -16 || pos.y > ChunkUtil.HEIGHT + 16
                || box.min.lengthSquared() > 256 || box.max.lengthSquared() > 256) return null;
        int x = (int) Math.floor(pos.x + box.min.x + 1e-6);
        int y = (int) Math.floor(pos.y + box.min.y + 1e-6);
        int z = (int) Math.floor(pos.z + box.min.z + 1e-6);
        Contact best = null;
        for (int b = y; b < pos.y + box.max.y - 1e-6; b++) {
            if (b < 0 || b >= ChunkUtil.HEIGHT) continue;
            for (int a = x; a < pos.x + box.max.x - 1e-6; a++) {
                for (int c = z; c < pos.z + box.max.z - 1e-6; c++) {
                    var f = Fluids.fluid(world, a, b, c);
                    if (f == null || !(f.getTicker() instanceof IndustrialFlow)
                            || pos.y + box.min.y + 1e-6 >= b + (double) Fluids.level(world, a, b, c) / f.getMaxFluidLevel()) continue;
                    String name = WorldLiquids.liquid(f);
                    int priority = switch (name) {
                        case "SheolFire" -> 4;
                        case "StrangeMatter" -> 3;
                        case "Steam" -> 2;
                        default -> 1;
                    };
                    if (best == null || priority > best.priority) best = new Contact(name, a, b, c, priority);
                }
            }
        }
        return best;
    }

    private record Contact(String name, int x, int y, int z, int priority) {
        private void act(World world, Ref<EntityStore> ref, TransformComponent body, float dt) {
            var store = ref.getStore();
            var player = store.getComponent(ref, Player.getComponentType());
            if (player != null && (player.getGameMode() != GameMode.Adventure || player.getMountEntityId() > 0)) return;
            var account = store.getComponent(ref, PlayerRef.getComponentType());
            UUID id = account == null ? null : account.getUuid();
            if (!allowed(world, id, x, y, z, Kind.USE, name)) return;
            boolean item = store.getComponent(ref, ItemComponent.getComponentType()) != null;
            if ("Steam".equals(name)) {
                lift(store.getComponent(ref, Velocity.getComponentType()), player, item, dt);
                return;
            }
            if (item) return;
            var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
            if (effects == null) return;
            var clocks = store.getResource(timers);
            if ("StrangeMatter".equals(name)) {
                if (player != null && id != null && !player.hasSpawnProtection()
                        && ready(world, ref, clocks.jump)) displace(world, ref, body, player, effects, id, this);
                return;
            }
            var assets = EntityEffect.getAssetMap();
            String current = "Circuitry_Current_" + name;
            var movement = assets.getAsset(current);
            if (movement != null && ("Naphtha".equals(name) || !immune(effects, "Immunity_Slow"))) {
                // Renew the short current before expiry. Waiting for removal leaves
                // gaps whenever the effect clock expires between contact samples.
                var active = effects.getActiveEffects().get(assets.getIndex(current));
                if (active == null || active.getRemainingDuration() <= movement.getDuration() * .5f) {
                    effects.addEffect(ref, movement, store);
                }
            }
            if ("SheolFire".equals(name) && ref.isValid()) {
                var velocity = store.getComponent(ref, Velocity.getComponentType());
                if (velocity != null) {
                    if (player == null) velocity.setY(.65 * velocity.getY());
                    else if (velocity.getClientVelocity() != null && velocity.getClientVelocity().isFinite()) {
                        velocity.addInstruction(new Vector3d(0, -.35 * velocity.getClientVelocity().y, 0),
                            LIFT, ChangeVelocityType.Add);
                    }
                }
                if (player != null && (!world.getWorldConfig().isPvpEnabled() || player.hasSpawnProtection())
                        || store.getComponent(ref, Invulnerable.getComponentType()) != null
                        || immune(effects, "Immunity_Fire") || immune(effects, "Immunity_Environmental")
                        || !allowed(world, null, x, y, z, Kind.ATTACK, name)) return;
                var at = body.getPosition();
                int a = (int) Math.floor(at.x), b = (int) Math.floor(at.y), c = (int) Math.floor(at.z);
                if (!allowed(world, null, a, b, c, Kind.ATTACK, name)) return;
                if (player != null) player.setCurrentFallDistance(0);
                if (!ready(world, ref, clocks.fire)) return;
                var cause = DamageCause.getAssetMap().getAsset("Fire");
                if (cause == null || cause.doesBypassResistances()) return;
                var hit = new Damage(HEAT, cause, 8);
                DamageSystems.executeDamage(ref, store, hit);
                if (!ref.isValid() || hit.isCancelled() || hit.getAmount() <= 0
                        || store.getComponent(ref, DeathComponent.getComponentType()) != null) return;
                var burn = EntityEffect.getAssetMap().getAsset("Burn");
                if (burn != null && !immune(effects, "Immunity_Fire")) {
                    effects.addEffect(ref, burn, 8f, OverlapBehavior.OVERWRITE, store);
                }
            }
        }
    }

    private static boolean immune(EffectControllerComponent effects, String id) {
        var effect = EntityEffect.getAssetMap().getAsset(id);
        return effect != null && effects.hasEffect(effect);
    }

    private static boolean ready(World world, Ref<EntityStore> ref, Map<Ref<EntityStore>, Long> next) {
        long now = world.getTick();
        if (now < next.getOrDefault(ref, 0L)) return false;
        next.put(ref, now + Math.max(1, world.getTps()));
        return true;
    }

    private static boolean allowed(World world, @Nullable UUID id, int x, int y, int z, Kind kind, String liquid) {
        var block = Blocks.type(world, x, y, z);
        return block != null && !block.isUnknown() && !KineticNetworks.of(world).isSwept(x, y, z)
            && (!MachinePermissions.registered() || MachinePermissions.check(new MachinePermissions.Contact(
                world, id, x, y, z, Direction.DOWN, kind, "Circuitry_Fluid", block, ItemStack.EMPTY, liquid))
                != MachinePermissions.Decision.DENY);
    }

    private static void lift(@Nullable Velocity velocity, @Nullable Player player, boolean item, float dt) {
        if (velocity == null) return;
        var current = player == null ? velocity.getVelocity() : velocity.getClientVelocity();
        if (current == null || !current.isFinite()) return;
        // Loose drops get 2.4 blocks per second even on long frames. Preserve
        // their horizontal damping of five percent per twentieth of a second.
        double damping = item ? Math.pow(.95, dt * 20) : .91;
        double y = item ? 2.4 : Math.clamp(.96 * current.y + .7, .1, 2.4);
        if (player == null) velocity.set(current.x * damping, y, current.z * damping);
        else {
            player.setCurrentFallDistance(0);
            velocity.addInstruction(new Vector3d(current.x * (damping - 1), y - current.y, current.z * (damping - 1)),
                LIFT, ChangeVelocityType.Add);
        }
    }

    private static void displace(World world, Ref<EntityStore> ref, TransformComponent body, Player player,
                                 EffectControllerComponent effects, UUID passenger, Contact contact) {
        var pose = new Vector3d(body.getPosition());
        int x = (int) Math.floor(pose.x), y = (int) Math.floor(pose.y), z = (int) Math.floor(pose.z);
        if (!allowed(world, passenger, x, y, z, Kind.USE, "StrangeMatter")) return;
        var random = ThreadLocalRandom.current();
        var landing = RiftLanding.traveller(ref);
        int count = 0;
        Vector3d chosen = null;
        for (int a = x - 5; a <= x + 5; a++) for (int c = z - 5; c <= z + 5; c++) {
            for (int b = Math.max(y - 5, 1); b <= y + 5 && b < ChunkUtil.HEIGHT - 1; b++) {
                double distance = pose.distanceSquared(a + .5, b, c + .5);
                if (distance < 4 || distance > 25 || Blocks.sectionRef(world, a, b, c) == null) continue;
                var at = landing.loaded(world, a, b, c);
                if (at == null || !approved(world, passenger, landing, at)) continue;
                if (random.nextInt(++count) == 0) chosen = at;
            }
        }
        if (!ref.isValid()) return;
        var store = ref.getStore();
        // A harmless status is still possible in protected areas. Both the exposure cell and the
        // passenger's own cell must separately authorize an adverse environmental contact.
        boolean slow = susceptible(world, ref, effects) && risk(world, passenger, contact.x, contact.y, contact.z)
            && (contact.x == x && contact.y == y && contact.z == z || risk(world, passenger, x, y, z));
        if (!allowed(world, passenger, contact.x, contact.y, contact.z, Kind.USE, "StrangeMatter")
                || !allowed(world, passenger, x, y, z, Kind.USE, "StrangeMatter")
                || !present(world, ref, player, body, pose, effects, passenger, contact)) return;
        status(ref, effects, slow && susceptible(world, ref, effects));
        if (chosen == null || !present(world, ref, player, body, pose, effects, passenger, contact)
                || !approved(world, passenger, landing, chosen)
                || !present(world, ref, player, body, pose, effects, passenger, contact)) return;
        var velocity = store.getComponent(ref, Velocity.getComponentType());
        if (velocity != null) velocity.set(0, 0, 0);
        player.setCurrentFallDistance(0);
        store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(chosen, body.getRotation()));
    }

    private static boolean risk(World world, UUID passenger, int x, int y, int z) {
        return allowed(world, null, x, y, z, Kind.ATTACK, "StrangeMatter")
            && allowed(world, passenger, x, y, z, Kind.ATTACK, "StrangeMatter");
    }

    private static boolean present(World world, Ref<EntityStore> ref, Player player, TransformComponent body,
                                   Vector3d original, EffectControllerComponent effects, UUID passenger, Contact contact) {
        if (!ref.isValid() || player.hasSpawnProtection() || player.getGameMode() != GameMode.Adventure
                || player.getMountEntityId() > 0 || !original.equals(body.getPosition())) return false;
        var store = ref.getStore();
        var account = store.getComponent(ref, PlayerRef.getComponentType());
        if (account == null || !passenger.equals(account.getUuid()) || !ref.equals(account.getReference())
                || store.getExternalData().getWorld() != world || store.getComponent(ref, Player.getComponentType()) != player
                || store.getComponent(ref, TransformComponent.getComponentType()) != body
                || store.getComponent(ref, EffectControllerComponent.getComponentType()) != effects
                || store.getComponent(ref, DeathComponent.getComponentType()) != null
                || store.getComponent(ref, Teleport.getComponentType()) != null
                || store.getComponent(ref, PendingTeleport.getComponentType()) != null
                || MountPlugin.getInstance() != null && MountedComponent.getComponentType() != null
                    && store.getComponent(ref, MountedComponent.getComponentType()) != null) return false;
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        return bounds != null && contact.equals(touching(world, body, bounds));
    }

    private static boolean susceptible(World world, Ref<EntityStore> ref, EffectControllerComponent effects) {
        if (!world.getWorldConfig().isPvpEnabled() || !ref.isValid()
                || ref.getStore().getComponent(ref, Invulnerable.getComponentType()) != null
                || immune(effects, "Immunity_Environmental") || immune(effects, "Immunity_Slow")
                || immune(effects, "Immune")) return false;
        // Do not layer a second movement penalty, including a different liquid's current.
        for (int index : effects.getActiveEffects().keySet()) {
            var active = EntityEffect.getAssetMap().getAsset(index);
            if (active != null && active.getApplicationEffects() != null
                    && active.getApplicationEffects().getHorizontalSpeedMultiplier() < 1) return false;
        }
        return true;
    }

    /** Pick one available, finite status. Never reset an existing duration or apply damage. */
    private static void status(Ref<EntityStore> ref, EffectControllerComponent effects, boolean slow) {
        var random = ThreadLocalRandom.current();
        var assets = EntityEffect.getAssetMap();
        EntityEffect selected = null;
        int count = 0;
        for (String name : BOONS) {
            var effect = assets.getAsset(name);
            if (effect != null && !effect.isInfinite() && effect.getDamageCalculator() == null
                    && !effect.isDebuff() && !effects.hasEffect(effect) && random.nextInt(++count) == 0)
                selected = effect;
        }
        boolean penalty = false;
        if (slow) for (String name : SLOWS) {
            if ("Ability_Frost_Slow".equals(name) && immune(effects, "Immunity_Freeze")) continue;
            var effect = assets.getAsset(name);
            if (effect == null || effect.isInfinite() || effects.hasEffect(effect) || effect.getDamageCalculator() != null
                    || effect.getApplicationEffects() == null || effect.isInvulnerable()
                    || effect.getEntityStats() != null && !effect.getEntityStats().isEmpty()
                    || effect.getStatModifiers() != null && !effect.getStatModifiers().isEmpty()) continue;
            float speed = effect.getApplicationEffects().getHorizontalSpeedMultiplier();
            if (speed >= .5f && speed < 1 && random.nextInt(++count) == 0) {
                selected = effect;
                penalty = true;
            }
        }
        if (selected != null) effects.addEffect(ref, selected, random.nextInt(5, penalty ? 9 : 61),
            OverlapBehavior.IGNORE, ref.getStore());
    }

    private static boolean approved(World world, UUID passenger, RiftLanding body, Vector3d at) {
        for (int x = (int) Math.floor(at.x + body.min().x); x < at.x + body.max().x; x++) {
            for (int z = (int) Math.floor(at.z + body.min().z); z < at.z + body.max().z; z++) {
                for (int y = (int) at.y - 1; y < at.y + body.max().y; y++) {
                    if (!allowed(world, passenger, x, y, z, Kind.USE, "StrangeMatter")) return false;
                }
            }
        }
        return true;
    }
}
