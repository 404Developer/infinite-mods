package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.List;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Personal consent is saved on the player. Ownership of a fitting alone never authorises spending. */
final class ServiceState implements Component<EntityStore> {
    static final KeyedCodec<UUID> SERIAL = new KeyedCodec<>("StowageService", Codec.UUID_STRING);
    static ComponentType<EntityStore, ServiceState> type;
    private static final List<Fitting> AUTOMATIC = List.of(Fitting.FEEDING, Fitting.CONSUMABLE, Fitting.EXPERIENCE);

    static final class Binding {
        static final BuilderCodec<Binding> CODEC = BuilderCodec.builder(Binding.class, Binding::new)
            .append(new KeyedCodec<>("Host", Codec.UUID_STRING), (b,v) -> b.host = v, b -> b.host).add()
            .append(new KeyedCodec<>("Serial", Codec.UUID_STRING), (b,v) -> b.serial = v, b -> b.serial).add()
            .append(new KeyedCodec<>("World", Codec.UUID_STRING), (b,v) -> b.world = v, b -> b.world).add()
            .append(new KeyedCodec<>("Position", Codec.LONG), (b,v) -> b.pos = v, b -> b.pos).add()
            .append(new KeyedCodec<>("Mode", Codec.STRING), (b,v) -> b.mode = v, b -> b.mode).add()
            .append(new KeyedCodec<>("Level", Codec.INTEGER), (b,v) -> b.level = v, b -> b.level).add()
            .append(new KeyedCodec<>("Fluid", Codec.STRING), (b,v) -> b.fluid = v, b -> b.fluid).add()
            .append(new KeyedCodec<>("Tank", Codec.STRING), (b,v) -> b.tank = v, b -> b.tank).add()
            .append(new KeyedCodec<>("Provider", Codec.STRING), (b,v) -> b.provider = v, b -> b.provider).add()
            .append(PotionPlan.KEY, (b,v) -> b.potions = v, b -> b.potions).add()
            .build();
        UUID host, serial, world;
        long pos;
        int level;
        String mode, provider, fluid, tank;
        PotionPlan.Entry[] potions;

        ServiceMode setting(Fitting role) {
            for (var option : ServiceMode.choices(role, true))
                if (option.automatic(role) && option.name().equals(mode)) return option;
            return null;
        }

        boolean matches(ServiceHost current, Fitting role) {
            if (role == Fitting.EXPERIENCE) {
                var available = ExperienceProvider.current();
                if (available == null || provider == null || !provider.equals(available.name())) return false;
            }
            if (current == null || !current.id.equals(host) || current.carried() != (world == null)
                    || world != null && (current.pos != pos || !world.equals(current.carry.world().getWorldConfig().getUuid()))) return false;
            var operation = setting(role);
            if (operation == null) return false;
            if (operation.liquid()) {
                var target = ExperienceTank.target(current);
                if (target == null || !target.fluid().equals(fluid) || !target.tank().equals(tank)) return false;
            }
            short i = role.index(current.tray);
            return i >= 0 && serial != null && serial.equals(current.tray.getItemStack(i).getFromMetadataOrNull(SERIAL));
        }

        ServiceHost locate(Carry carry) {
            if (world == null) {
                var active = new java.util.ArrayList<ReturnTrip.Slot>();
                for (var outer : carry.packs()) outer.visit(active::add);
                for (var slot : active) {
                    var current = ServiceHost.open(carry, null, null, 0, slot);
                    if (current != null && current.id.equals(host)) return current;
                }
                return null;
            }
            if (!world.equals(carry.world().getWorldConfig().getUuid())
                    || carry.at().distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5) > 9) return null;
            var placed = BlockEntities.get(PlacedPack.type, carry.world(), x(pos), y(pos), z(pos));
            var wall = placed == null ? Wall.open(carry.world(), pos, null, carry.player().getUuid(), true) : null;
            if (placed == null && (wall == null || wall.closed() != 0)) return null;
            if (placed == null) return ServiceHost.open(carry, wall, null, pos, null);
            var candidates = new java.util.ArrayList<ReturnTrip.Slot>();
            placed.slot().visit(candidates::add);
            for (var slot : candidates) {
                var current = ServiceHost.open(carry, null, placed, pos, slot);
                if (current != null && current.id.equals(host)) return current;
            }
            return null;
        }
    }

    private static final BuilderCodec<ServiceState> CODEC = BuilderCodec.builder(ServiceState.class, ServiceState::new)
        .append(new KeyedCodec<>("Food", Binding.CODEC), (s,v) -> s.bindings[0] = v, s -> s.bindings[0]).add()
        .append(new KeyedCodec<>("Drink", Binding.CODEC), (s,v) -> s.bindings[1] = v, s -> s.bindings[1]).add()
        .append(new KeyedCodec<>("Experience", Binding.CODEC), (s,v) -> s.bindings[2] = v, s -> s.bindings[2]).add()
        .append(new KeyedCodec<>("Ready", Codec.LONG), (s,v) -> s.ready = v, s -> s.ready).add()
        .append(new KeyedCodec<>("Health", Codec.LONG), (s,v) -> s.health = v, s -> s.health).add()
        .append(new KeyedCodec<>("Stamina", Codec.LONG), (s,v) -> s.stamina = v, s -> s.stamina).add()
        .append(new KeyedCodec<>("NativeHealth", Codec.LONG), (s,v) -> s.nativeHealth = v, s -> s.nativeHealth).add()
        .append(new KeyedCodec<>("NativeStamina", Codec.LONG), (s,v) -> s.nativeStamina = v, s -> s.nativeStamina).add()
        .build();

    private final Binding[] bindings = new Binding[3];
    private long ready, health, stamina, nativeHealth, nativeStamina;
    private transient UUID miningWorld;
    private transient long lastHit;

    @Override public ServiceState clone() {
        var copy = new ServiceState();
        System.arraycopy(bindings, 0, copy.bindings, 0, bindings.length);
        copy.ready = ready;
        copy.health = health;
        copy.stamina = stamina;
        copy.nativeHealth = nativeHealth;
        copy.nativeStamina = nativeStamina;
        return copy;
    }

    static ServiceState of(Carry carry, boolean create) {
        var ref = carry.player().getReference();
        return create ? ref.getStore().ensureAndGetComponent(ref, type) : ref.getStore().getComponent(ref, type);
    }

    Binding binding(Fitting role) {
        int index = AUTOMATIC.indexOf(role);
        return index < 0 ? null : bindings[index];
    }

    String toggle(ServiceHost current, Fitting role, ServiceMode mode, int level,
                  ExperienceProvider offered, ExperienceTank.Target target, PotionPlan.Entry[] potions) {
        int index = AUTOMATIC.indexOf(role);
        if (index < 0) return "Manual only.";
        if (bindings[index] != null) {
            bindings[index] = null;
            return "Automatic use stopped.";
        }
        var provider = ExperienceProvider.current();
        if (!mode.automatic(role) || !current.live() || !adventure(current.carry) || role.active(current.tray) == null
                || role == Fitting.EXPERIENCE && (provider == null || provider != offered || provider.threshold(level) < 0))
            return "Automatic use unavailable.";
        var task = new Binding();
        if (mode == ServiceMode.CONDITIONS) {
            if (role!=Fitting.CONSUMABLE || !PotionPlan.valid(potions,
                    FittingRule.limit(current.tray.getItemStack(role.index(current.tray)))))
                return "Choose at least one condition first.";
            task.potions = potions.clone();
        }
        if (role == Fitting.EXPERIENCE) task.provider = provider.name();
        if (mode.liquid()) {
            if (target == null || !target.equals(ExperienceTank.target(current))
                    || role.active(current.tray).mode != FittingRule.Mode.DEFAULT)
                return "Tank or filter changed. Check the connection.";
            task.fluid = target.fluid();
            task.tank = target.tank();
        }
        task.host = current.id;
        task.world = current.carried() ? null : current.carry.world().getWorldConfig().getUuid();
        task.pos = current.pos;
        task.mode = mode.name();
        task.level = level;
        task.serial = current.identify(role);
        if (task.serial == null) return "Cannot save fitting identity.";
        bindings[index] = task;
        return "Enabled for you on this fitting. Stop here before changing settings.";
    }

    long remaining(int seconds) {
        long until = switch (seconds) {
            case 15 -> Math.max(health, nativeHealth);
            case 30 -> Math.max(stamina, nativeStamina);
            default -> 0;
        };
        return Math.max(0, Math.max(ready, until) - System.currentTimeMillis());
    }

    void paid(int seconds) {
        long now = System.currentTimeMillis();
        ready = now + 3000;
        if (seconds == 15) health = now + 15000;
        if (seconds == 30) stamina = now + 30000;
    }

    static boolean adventure(Carry carry) {
        var ref = carry.player().getReference();
        var actor = ref.getStore().getComponent(ref, Player.getComponentType());
        return actor != null && actor.getGameMode() == GameMode.Adventure
            && ref.getStore().getComponent(ref, DeathComponent.getComponentType()) == null;
    }

    boolean mining(World world) {
        return miningWorld != null && miningWorld.equals(world.getWorldConfig().getUuid())
            && lastHit <= world.getTick() && world.getTick()-lastHit < 6;
    }

    /** Capture successful block damage only. This observation is local to a running world. */
    private static final class Mining extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Mining() { super(DamageBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return type; }
        @Override public java.util.Set<Dependency<EntityStore>> getDependencies() { return RootDependency.lastSet(); }
        @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> db,
                                     CommandBuffer<EntityStore> buffer, DamageBlockEvent event) {
            if (event.isCancelled() || !(event.getDamage()>0) || !event.getChunkGrid().isMainChunkGrid()) return;
            var state=chunk.getComponent(index,type);
            if (state==null || state.binding(Fitting.CONSUMABLE)==null) return;
            var world=db.getExternalData().getWorld();
            state.lastHit=world.getTick();
            state.miningWorld=world.getWorldConfig().getUuid();
        }
    }

    private void run(Carry carry,boolean regular) {
        if (bindings[0] == null && bindings[1] == null && bindings[2] == null || !adventure(carry)) return;
        var ref = carry.player().getReference();
        if (ref.getStore().getComponent(ref, Player.getComponentType()).getPageManager().getCustomPage() != null) return;
        for (var role : AUTOMATIC) {
            var task = binding(role);
            if (task == null || role != Fitting.EXPERIENCE && remaining(3) > 0) continue;
            var mode = task.setting(role);
            if (mode == null || (mode==ServiceMode.CONDITIONS ? carry.world().getTick()%5!=0 : !regular)) continue;
            var host = task.locate(carry);
            if (task.matches(host, role)) {
                host.requireConsent(() -> {
                    var here = Carry.of(host.world, carry.player());
                    return here != null && here.player().getReference() == ref && adventure(here)
                        && of(here, false) == this && binding(role) == task && task.matches(host, role)
                        && (task.world == null || here.at().distanceSquared(x(task.pos)+.5, y(task.pos)+.5, z(task.pos)+.5) <= 9
                            && host.permitsRepeat());
                });
                var job = mode.plan(host, role, (short) -1, task.level, "", true, (short) -1,task.potions);
                if (job.commit() != null && job.commit().getAsBoolean()) return;
            }
        }
    }

    /** A native potion action reserves its own category while charging. Never deduct a manual dose here. */
    private static final class Potions extends EntityEventSystem<EntityStore, InteractionChainStartEvent> {
        Potions() { super(InteractionChainStartEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, InteractionChainStartEvent event) {
            if (event.isCancelled() || event.getType() != InteractionType.Secondary || event.getContext() == null) return;
            boolean healing = "Root_Secondary_Consume_Potion_Health".equals(event.getRootInteractionId());
            if (!healing && !"Root_Secondary_Consume_Potion_Stamina".equals(event.getRootInteractionId())) return;
            var actor = chunk.getReferenceTo(index);
            if (!actor.equals(event.getContext().getEntity())) return;
            var state = buffer.getComponent(actor, type);
            if (state == null) {
                state = new ServiceState();
                buffer.putComponent(actor, type, state);
            }
            long now = System.currentTimeMillis();
            if ((healing ? state.health : state.stamina) > now) event.setCancelled(true);
            else if (healing) state.nativeHealth = now + 17000;
            else state.nativeStamina = now + 32000;
        }
    }

    static void register(StowagePlugin plugin) {
        ItemMetadataValidation.registerCodec(SERIAL);
        type = plugin.getEntityStoreRegistry().registerComponent(ServiceState.class, "StowageServices", CODEC);
        plugin.getEntityStoreRegistry().registerSystem(new Potions());
        plugin.getEntityStoreRegistry().registerSystem(new Mining());
        WorldTicks.register(world -> {
            boolean regular=WorldTicks.steps(world.getTick(), world.getTps(), 1)>0;
            if (!regular && world.getTick()%5!=0) return;
            for (var player : world.getPlayerRefs()) {
                var ref = player.getReference();
                if (ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) continue;
                var state = ref.getStore().getComponent(ref, type);
                if (state == null) continue;
                var carry = Carry.of(world, player);
                if (carry != null) state.run(carry,regular);
            }
        });
    }
}
