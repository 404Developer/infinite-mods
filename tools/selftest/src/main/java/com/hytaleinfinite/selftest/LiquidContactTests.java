package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreathingCheckEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.interaction.MachinePermissions.Decision.*;

/** Exercise real player, NPC and item bodies inside the twelve live basins. */
record LiquidContactTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<String> BOONS = List.of("HealthRegen_Buff_T1", "Food_Health_Boost_Small",
        "Food_Stamina_Boost_Small", "Food_Stamina_Regen_Small");
    private static final List<String> SLOWS = List.of("Ability_Frost_Slow", "Slow");

    private int ticks() { return Math.max(3, world.getTps() / 5); }

    void run(PretendPlayer visitor, Runnable done) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var player = store.getComponent(actor, Player.getComponentType());
        var mode = player.getGameMode();
        var at = new Vector3d(position(actor));
        if (mode != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, store);
        var effects = store.getComponent(actor, EffectControllerComponent.getComponentType());
        var before = BOONS.stream().filter(id -> has(actor, id)).toList();
        for (String id : List.of("Steam", "Steam_Source", "SheolFire", "StrangeMatter_Source", "Diesel")) {
            var check = new BreathingCheckEvent(BlockMaterial.Empty, Fluid.getAssetMap().getIndex(id), false);
            store.invoke(actor, check);
            test.expect(check.canBreathe() != "Diesel".equals(id), id + " breathing policy");
        }
        visitor.stand(x + 4.5, y + .05, z + 13.5); // Heavy Oil
        test.later(ticks(), () -> test.expect(has(actor, "Circuitry_Current_HeavyOil"),
            "heavy oil applies the swimming penalty to a real player"));
        steam(() -> {
            test.expect(has(actor, "Circuitry_Current_HeavyOil"), "heavy oil keeps slowing the player across a second contact interval");
            player.setCurrentFallDistance(4);
            visitor.stand(x + 25.5, y + .05, z + 4.5);
            test.later(ticks(), () -> {
                test.expect(player.getCurrentFallDistance() == 0, "steam cushions a falling player");
                visitor.stand(at.x, at.y, at.z);
                fire(() -> reactions(visitor, before, 0, () -> strange(visitor, () -> {
                    test.expect(!has(actor, "Circuitry_Current_HeavyOil"), "the heavy oil penalty expires after leaving its current");
                    for (String id : BOONS) {
                        if (!before.contains(id) && has(actor, id)) {
                            effects.removeEffect(actor, EntityEffect.getAssetMap().getIndex(id), store);
                        }
                    }
                    visitor.stand(at.x, at.y, at.z);
                    if (mode != GameMode.Adventure) Player.setGameMode(actor, mode, store);
                    done.run();
                })));
            });
        });
    }

    private void steam(Runnable done) {
        var store = world.getEntityStore().getStore();
        var start = new Vector3d(x + 25.5, y + .32, z + 4.5);
        var blocked = DroppedItems.spawn(world, new Vector3d(start), new Vector3d(), new ItemStack("Ore_Copper"));
        var denied = new java.util.concurrent.atomic.AtomicInteger();
        var claim = MachinePermissions.register(c -> {
            if (c.world() != world || c.kind() != MachinePermissions.Kind.USE || !"Steam".equals(c.product())
                    || c.x() != x + 25 || c.z() != z + 4 || c.y() != y) return PASS;
            denied.incrementAndGet();
            return DENY;
        });
        test.later(ticks(), () -> {
            claim.close();
            test.expect(denied.get() > 0 && blocked != null && blocked.isValid() && position(blocked).y <= start.y,
                "a use claim blocks steam lift on a loose item");
            if (blocked != null && blocked.isValid()) store.removeEntity(blocked, RemoveReason.REMOVE);
            var drop = DroppedItems.spawn(world, start, new Vector3d(), new ItemStack("Ore_Copper"));
            test.later(2, () -> {
                var speed = drop != null && drop.isValid() ? store.getComponent(drop, Velocity.getComponentType()) : null;
                test.expect(speed != null && Math.abs(speed.getY() - 2.4) < .001,
                    "steam carries a loose item at 2.4 blocks per second after gravity, got " + (speed == null ? null : speed.getY()));
            });
            test.later(ticks(), () -> {
                test.expect(drop != null && drop.isValid() && position(drop).y > y + .37,
                    "a loose item rises through steam, reached " + (drop != null && drop.isValid() ? position(drop).y : "missing"));
                if (drop != null && drop.isValid()) store.removeEntity(drop, RemoveReason.REMOVE);
                done.run();
            });
        });
    }

    private void fire(Runnable done) {
        var store = world.getEntityStore().getStore();
        var origin = new Vector3d(x + 18.5, y + .05, z + 22.5);
        var spawned = NPCPlugin.get().spawnNPC(store, "Cow", null, origin, new Rotation3f());
        if (!test.expect(spawned != null, "create an animal at the Sheol Fire source")) {
            done.run();
            return;
        }
        var animal = spawned.first();
        var effects = store.getComponent(animal, EffectControllerComponent.getComponentType());
        var immunity = EntityEffect.getAssetMap().getAsset("Immunity_Fire");
        effects.addEffect(animal, immunity, 60f, OverlapBehavior.OVERWRITE, store);
        float hp = health(animal);
        test.later(ticks(), () -> {
            test.expect(health(animal) == hp && !has(animal, "Burn"), "fire immunity suppresses Sheol Fire and lingering burn");
            var claim = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.ATTACK
                && "SheolFire".equals(c.product()) ? DENY : PASS);
            if (animal.isValid()) {
                effects.removeEffect(animal, EntityEffect.getAssetMap().getIndex("Immunity_Fire"), store);
                store.getComponent(animal, TransformComponent.getComponentType()).teleportPosition(new Vector3d(origin));
            }
            test.later(ticks(), () -> {
                claim.close();
                test.expect(health(animal) == hp && !has(animal, "Burn"), "an attack claim blocks heat and ignite");
                if (animal.isValid()) store.getComponent(animal, TransformComponent.getComponentType()).teleportPosition(new Vector3d(origin));
                test.later(ticks(), () -> {
                    test.expect(health(animal) < hp && has(animal, "Burn"),
                        "unprotected contact damages and ignites once, from " + hp + " to " + health(animal));
                    if (animal.isValid()) store.removeEntity(animal, RemoveReason.REMOVE);
                    done.run();
                });
            });
        });
    }

    private enum Trial { REGEN, STAMINA, PEACEFUL, VETO, SLOW_IMMUNE, ENVIRONMENT, CHANGED, PVP_CHANGED, DRAG, REPEAT }

    /** Leave only the intended outcome available on the live player, without replacing the random source. */
    private void reactions(PretendPlayer visitor, List<String> before, int turn, Runnable done) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var effects = store.getComponent(actor, EffectControllerComponent.getComponentType());
        var assets = EntityEffect.getAssetMap();
        var trial = Trial.values()[turn];
        var config = world.getWorldConfig();
        boolean pvp = config.isPvpEnabled();
        config.setPvpEnabled(trial.ordinal() > Trial.PEACEFUL.ordinal());
        String missing = trial == Trial.REGEN ? BOONS.getFirst() : trial == Trial.STAMINA ? BOONS.getLast() : "";
        for (var id : BOONS) if (!missing.equals(id) && !has(actor, id))
            effects.addEffect(actor, assets.getAsset(id), 45f, OverlapBehavior.IGNORE, store);
        String protection = switch (trial) {
            case SLOW_IMMUNE -> "Immunity_Slow";
            case ENVIRONMENT, CHANGED -> "Immunity_Environmental";
            case DRAG -> "Immunity_Freeze";
            default -> "";
        };
        boolean added = !protection.isEmpty() && !has(actor, protection);
        if (added && trial != Trial.CHANGED)
            effects.addEffect(actor, assets.getAsset(protection), 30f, OverlapBehavior.IGNORE, store);
        float remaining = duration(actor, "Slow");
        boolean[] attack = {false};
        var guard = MachinePermissions.register(contact -> {
            if (contact.world() != world || !"StrangeMatter".equals(contact.product())) return PASS;
            if (contact.kind() != MachinePermissions.Kind.ATTACK)
                return contact.x() == x + 25 && contact.z() == z + 22 && contact.y() == y ? PASS : DENY;
            attack[0] = true;
            if (trial == Trial.CHANGED && added && !has(actor, protection))
                effects.addEffect(actor, assets.getAsset(protection), 30f, OverlapBehavior.IGNORE, store);
            if (trial == Trial.PVP_CHANGED) config.setPvpEnabled(false);
            return trial == Trial.VETO ? DENY : PASS;
        });
        visitor.stand(x + 25.5, y + .05, z + 22.5);
        test.later(ticks(), () -> {
            guard.close();
            config.setPvpEnabled(pvp);
            switch (trial) {
                case REGEN, STAMINA -> test.expect(duration(actor, missing) > 4 && duration(actor, missing) <= 60,
                    "Strange Matter supplies the available 5 to 60 second benefit " + missing);
                case DRAG -> test.expect(attack[0] && duration(actor, "Slow") > 4 && duration(actor, "Slow") <= 8
                        && !has(actor, "Ability_Frost_Slow"), "a permitted contact can slow without bypassing frost immunity");
                case REPEAT -> test.expect(remaining > 0 && duration(actor, "Slow") < remaining
                        && !has(actor, "Ability_Frost_Slow"), "continued immersion cannot stack or extend a slowdown");
                default -> test.expect(SLOWS.stream().noneMatch(id -> has(actor, id))
                        && (trial != Trial.VETO && trial != Trial.CHANGED && trial != Trial.PVP_CHANGED || attack[0]),
                    "protected Strange Matter contact " + trial);
            }
            if (added && has(actor, protection)) effects.removeEffect(actor, assets.getIndex(protection), store);
            for (var id : BOONS) if (!before.contains(id) && has(actor, id))
                effects.removeEffect(actor, assets.getIndex(id), store);
            if (trial != Trial.DRAG) for (var id : SLOWS) if (has(actor, id))
                effects.removeEffect(actor, assets.getIndex(id), store);
            visitor.stand(x + 20.5, y + 3, z + 2.5);
            test.later(world.getTps() + 1, trial == Trial.REPEAT ? done
                : () -> reactions(visitor, before, turn + 1, done));
        });
    }

    private static float duration(Ref<EntityStore> ref, String id) {
        var effects = ref.getStore().getComponent(ref, EffectControllerComponent.getComponentType());
        var active = effects.getActiveEffects().get(EntityEffect.getAssetMap().getIndex(id));
        return active == null ? 0 : active.getRemainingDuration();
    }

    private void strange(PretendPlayer visitor, Runnable done) {
        var actor = visitor.ref().getReference();
        var origin = new Vector3d(x + 25.5, y + .05, z + 22.5);
        int a = x + 28, c = z + 22;
        test.place(a, y - 1, c, "Rock_Stone", Direction.UP);
        boolean pvp = world.getWorldConfig().isPvpEnabled();
        world.getWorldConfig().setPvpEnabled(false);
        visitor.stand(origin.x, origin.y, origin.z);
        var guard = MachinePermissions.register(contact -> contact.world() == world
            && visitor.ref().getUuid().equals(contact.builder()) && "StrangeMatter".equals(contact.product())
            && !(contact.x() == x + 25 && contact.z() == z + 22 && contact.y() == y) ? DENY : PASS);
        test.later(ticks(), () -> {
            guard.close();
            world.getWorldConfig().setPvpEnabled(pvp);
            test.expect(position(actor).distance(origin) < .5 && BOONS.stream().anyMatch(id -> has(actor, id)),
                "denied destinations leave the player in place and still grant a temporary effect");
            visitor.stand(origin.x + 1, origin.y, origin.z);
            test.later(ticks(), () -> {
                test.expect(position(actor).distance(origin.x + 1, origin.y, origin.z) < .5,
                    "stepping into an adjacent current does not bypass the shared cooldown");
                visitor.stand(origin.x, origin.y, origin.z);
                test.later(world.getTps(), () -> {
                    var target = position(actor);
                    double range = target.distance(origin);
                    test.expect(range >= 2 && range <= 5 && Fluids.level(world, (int) target.x, (int) target.y, (int) target.z) == 0,
                        "strange matter moves a player to a dry loaded site two to five blocks away, got " + range);
                    done.run();
                });
            });
        });
    }

    private static float health(Ref<EntityStore> ref) {
        return !ref.isValid() ? 0 : ref.getStore().getComponent(ref, EntityStatMap.getComponentType())
            .get(DefaultEntityStatTypes.getHealth()).get();
    }

    private static boolean has(Ref<EntityStore> ref, String name) {
        return ref.isValid() && ref.getStore().getComponent(ref, EffectControllerComponent.getComponentType())
            .hasEffect(EntityEffect.getAssetMap().getIndex(name));
    }

    private static Vector3d position(Ref<EntityStore> ref) {
        return ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
    }
}
