package com.hytaleinfinite.circuitry.suit;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.FlyMode;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.circuitry.equipment.Equipment.GREAVES;
import static com.hytaleinfinite.circuitry.equipment.Equipment.HARNESS;
import static com.hytaleinfinite.circuitry.equipment.Equipment.HELMET;

/** One live wearer. No stored input, movement changes or owed payments survive a departure. */
final class Pilot {
    private static final VelocityConfig BRAKE = brakeConfig();
    private final Headlamp lamp = new Headlamp();
    private FlightPermit permit;
    private MovementSettings revoked;
    private boolean flying;
    private boolean landing;
    private boolean combo;
    private long ground = Long.MIN_VALUE;
    private long thrustDue;
    private Equipment paidPack;
    private boolean paidTurbo;
    private long reserveUntil;
    private long nextHint;

    private static VelocityConfig brakeConfig() {
        var config = new VelocityConfig();
        config.setAirResistance(.55f);
        config.setAirResistanceMax(.55f);
        config.setGroundResistance(0);
        config.setGroundResistanceMax(0);
        return config;
    }

    @Nullable
    private static ItemStack worn(ItemContainer armor, Equipment kind) {
        short slot = SuitMode.slot(kind);
        var item = slot >= 0 && slot < armor.getCapacity() ? armor.getItemStack(slot) : null;
        return Equipment.of(item) == kind && (item.getMaxDurability() <= 0 || !item.isBroken()) ? item : null;
    }

    /** Commit a pulse to the worn slot before producing any movement, light or landing effect. */
    static boolean spend(Ref<EntityStore> ref, ItemContainer armor, Equipment kind, ItemStack stack, long cost) {
        long available = Equipment.energy(stack);
        if (cost <= 0 || available < cost || Equipment.of(stack) != kind) {
            return false;
        }
        return pay(ref, armor, kind, stack, Equipment.charged(stack, available - cost));
    }

    private static boolean pay(Ref<EntityStore> ref, ItemContainer armor, Equipment kind, ItemStack stack, ItemStack next) {
        short slot = SuitMode.slot(kind);
        if (!Equipment.replace(armor, slot, stack, next) || !ref.isValid()) {
            return false;
        }
        var worn = ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType());
        return worn != null && worn.getInventory() == armor && next.equals(armor.getItemStack(slot));
    }

    void tick(World world, Ref<EntityStore> ref, PlayerRef player, TransformComponent body,
              MovementStates motion, ItemContainer armor) {
        var store = ref.getStore();
        var user = store.getComponent(ref, Player.getComponentType());
        long tick = world.getTick();
        int rate = Math.max(1, world.getTps());
        lamp.tick(ref, worn(armor, HELMET), Augmentations.active(player, Implant.NIGHT));
        if (!ref.isValid()) {
            return;
        }
        boolean eligible = user.getGameMode() == GameMode.Adventure && user.getMountEntityId() <= 0
            && !motion.passenger && !motion.mounting
            && !motion.mantling && !motion.sitting && !motion.sleeping && !motion.inFluid && !motion.swimming
            && !motion.climbing && !motion.gliding;
        if (!eligible) {
            disarm(ref, store, player);
            reserveUntil = 0;
            landing = false;
            ground = Long.MIN_VALUE;
            combo = false;
            return;
        }

        if (motion.onGround) {
            ground = tick;
        }
        // The native double-jump toggle also works. Crouch-jump gives a deliberate launch from the ground.
        boolean launch = motion.crouching && motion.jumping && !combo && ground >= tick - rate / 3;
        combo = motion.crouching && motion.jumping;
        var chest = Equipment.of(armor.getItemStack(SuitMode.slot(HARNESS)));
        var harness = chest == null || !chest.jetpack() ? null : worn(armor, chest);
        boolean free = Augmentations.active(player, Implant.FLIGHT);
        var mode = free ? SuitMode.FLIGHT : SuitMode.of(harness);
        var manager = store.getComponent(ref, MovementManager.getComponentType());
        // A paid interval belongs to this pilot, jetpack tier and mode. Refills and the last
        // millibucket cannot change the type or duration of thrust already purchased.
        boolean paid = !free && harness != null && permit != null && permit.mode == mode
            && chest == paidPack && tick < thrustDue;
        boolean fuel = paid ? paidTurbo : !free && harness != null && Equipment.fuel(harness) >= chest.fuelPulse();
        long cost = harness == null ? 0 : Equipment.operatingCost(harness,
            chest.electricPulse() / (mode == SuitMode.PRECISION ? 2 : 1));
        boolean runners = SuitMode.of(worn(armor, Equipment.RUNNERS)) == SuitMode.STRIDE;
        float factor = (free || harness == null ? 1 : chest.thrust() / 1.5f) * (runners ? 1.2f : 1f) * (fuel ? 2.5f : 1f);
        boolean enabled = mode != SuitMode.OFF && mode != SuitMode.GLIDE
            && (free || paid || fuel || harness != null && Equipment.energy(harness) >= cost) && manager != null;
        if (!enabled) {
            if (flying && harness != null && mode != SuitMode.GLIDE && mode != SuitMode.OFF) {
                reserveUntil = tick + rate * 4L;
                hint(player, tick, rate, "empty");
            }
            revoked = null;
        } else if (permit != null && permit.revoked(manager.getSettings())) {
            // Respect a later explicit denial until the wearer takes the harness off.
            revoked = manager.getSettings();
        }
        if (permit != null && (!enabled || permit.mode != mode || !permit.owns(manager.getSettings()))) {
            disarm(ref, store, player);
        }
        if (mode == SuitMode.GLIDE) {
            if (!motion.onGround && !motion.crouching && (motion.falling || motion.fallingFar || user.getCurrentFallDistance() > 1)) {
                glide(ref, user, body, armor, chest, harness, motion.jumping, fuel, factor, tick, rate);
            }
            return;
        }
        if (permit != null && permit.factor != factor) {
            permit.restore(manager.getSettings(), true);
            permit = null;
        }
        if (enabled && permit == null && manager.getSettings() != null
                && manager.getSettings() != revoked && manager.getSettings().fly == FlyMode.Disabled) {
            permit = new FlightPermit(manager.getSettings(), mode, factor);
            manager.update(player.getPacketHandler());
        }
        if (mode == SuitMode.OFF) {
            reserveUntil = 0;
        }
        if (permit != null) {
            boolean flight = motion.flying || user.isFlying(ref, store);
            if (flight && motion.onGround && motion.crouching && !motion.jumping) {
                user.setFlying(ref, false, store);
                flight = false;
            }
            if (flight || launch) {
                if (!free && !paid) {
                    long before = Equipment.energy(harness);
                    boolean accepted = fuel ? burn(ref, armor, chest, harness) : spend(ref, armor, chest, harness, cost);
                    if (!ref.isValid()) {
                        return;
                    }
                    if (!accepted) {
                        if (flying) {
                            reserveUntil = tick + rate * 4L;
                        }
                        disarm(ref, store, player);
                    } else {
                        thrustDue = tick + Math.max(1, rate / 5);
                        paidPack = chest;
                        paidTurbo = fuel;
                        if (!fuel && before > 20 * cost && before - cost <= 20 * cost) {
                            hint(player, tick, rate, "low");
                        }
                    }
                }
                if (permit != null) {
                    if (!flight) {
                        user.setFlying(ref, true, store);
                    }
                    if (!flying) {
                        sound(world, body, "Suit_Lift");
                    }
                    flying = true;
                    landing = true;
                    reserveUntil = 0;
                    user.setCurrentFallDistance(0);
                    if (tick % Math.max(1, rate / 10) == 0) {
                        exhaust(store, body);
                    }
                }
            } else if (flying) {
                flying = false;
                reserveUntil = tick + rate * 4L;
            }
        }

        if (!flying) {
            if (motion.onGround) {
                if (landing) {
                    sound(world, body, "Suit_Land");
                }
                landing = false;
                reserveUntil = 0;
            } else if (!motion.flying && (motion.falling || motion.fallingFar || user.getCurrentFallDistance() > 2)) {
                cushion(ref, user, armor, tick);
            }
        }
    }

    private static boolean burn(Ref<EntityStore> ref, ItemContainer armor, Equipment pack, ItemStack stack) {
        int amount = Equipment.fuel(stack);
        return amount >= pack.fuelPulse() && pay(ref, armor, pack, stack,
            Equipment.fuelled(stack, amount - pack.fuelPulse()));
    }

    /** Wings trade altitude for motion even when both stores are empty. Only a powered impulse uses fuel. */
    private void glide(Ref<EntityStore> ref, Player user, TransformComponent body, ItemContainer armor, Equipment pack,
                       ItemStack stack, boolean boost, boolean fuel, float factor, long tick, int rate) {
        var velocity = ref.getStore().getComponent(ref, Velocity.getComponentType());
        if (velocity == null || velocity.getClientVelocity() == null) return;
        var speed = velocity.getClientVelocity();
        double yaw = body.getRotation().yaw();
        if (!speed.isFinite() || !Double.isFinite(yaw) || speed.y >= 0) return;
        boolean jet = boost && tick >= thrustDue && (fuel ? burn(ref, armor, pack, stack)
            : spend(ref, armor, pack, stack, Equipment.operatingCost(stack, pack.electricPulse())));
        if (!ref.isValid()) return;
        if (jet) {
            thrustDue = tick + Math.max(1, rate / 5);
            exhaust(ref.getStore(), body);
        }
        double lift = Math.clamp((-speed.y - 2) * .3, 0, 4) + (jet ? factor * 1.2 : 0);
        double push = Math.max(0, Math.min(jet ? 3 * factor : 3.5 / rate,
            (jet ? 12 * factor : 7) - Math.hypot(speed.x, speed.z)));
        velocity.addInstruction(new Vector3d(-Math.sin(yaw) * push, lift, -Math.cos(yaw) * push),
            BRAKE, ChangeVelocityType.Add);
        user.setCurrentFallDistance(0);
        landing = true;
    }

    /** The last powered flight pulse includes up to four seconds of landing assistance. */
    private void cushion(Ref<EntityStore> ref, Player user, ItemContainer armor, long tick) {
        var velocity = ref.getStore().getComponent(ref, Velocity.getComponentType());
        double downward = velocity == null || velocity.getClientVelocity() == null ? 0 : -velocity.getClientVelocity().y;
        if (downward < 6 && user.getCurrentFallDistance() < 2.5) {
            return;
        }
        if (tick >= reserveUntil) {
            var legs = worn(armor, GREAVES);
            if (SuitMode.of(legs) != SuitMode.LANDING && SuitMode.of(worn(armor, Equipment.RUNNERS)) != SuitMode.STRIDE) return;
        }
        // Only oppose a fast descent. Keep lateral movement, jump velocity and external boosts intact.
        if (velocity != null && Double.isFinite(downward) && downward > 4) {
            velocity.addInstruction(new Vector3d(0, Math.min(8, (downward - 4) * .5), 0), BRAKE, ChangeVelocityType.Add);
        }
        user.setCurrentFallDistance(0);
        landing = true;
    }

    private void hint(PlayerRef player, long tick, int rate, String key) {
        if (tick >= nextHint) {
            player.sendMessage(Message.translation("circuitry.suit." + key));
            nextHint = tick + rate * 3L;
        }
    }

    private static void sound(World world, TransformComponent body, String id) {
        var p = body.getPosition();
        ChargeStations.sound(world, id, p.x, p.y + .9, p.z, .8f, 1f);
    }

    private static void exhaust(Store<EntityStore> store, TransformComponent body) {
        double yaw = body.getRotation().yaw();
        if (!Double.isFinite(yaw)) {
            return;
        }
        double x = Math.sin(yaw), z = Math.cos(yaw);
        var center = new Vector3d(body.getPosition()).add(x * 21 / 64, 59.0 / 64, z * 21 / 64);
        double side = 14.0 / 64;
        ParticleUtil.spawnParticleEffect("Circuitry_Suit_Exhaust", new Vector3d(center).add(z * side, 0, -x * side), store);
        ParticleUtil.spawnParticleEffect("Circuitry_Suit_Exhaust", center.add(-z * side, 0, x * side), store);
    }

    void stop(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, @Nullable PlayerRef player) {
        try {
            disarm(ref, entities, player);
        } finally {
            lamp.stop(ref, entities);
        }
    }

    private void disarm(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, @Nullable PlayerRef player) {
        if (permit == null) {
            return;
        }
        var previous = permit;
        boolean airborne = flying;
        permit = null;
        flying = false;
        thrustDue = 0;
        paidPack = null;
        paidTurbo = false;
        var manager = entities.getComponent(ref, MovementManager.getComponentType());
        if (manager == null) {
            return;
        }
        var user = entities.getComponent(ref, Player.getComponentType());
        var current = manager.getSettings();
        boolean adventure = user == null || user.getGameMode() == GameMode.Adventure;
        try {
            if (adventure && user != null && (previous.owns(current) || previous.revoked(current))
                    && (airborne || user.isFlying(ref, entities))) {
                user.setFlying(ref, false, entities);
            }
        } finally {
            if (previous.restore(current, adventure) && player != null && player.isValid()) {
                manager.update(player.getPacketHandler());
            }
        }
    }
}
