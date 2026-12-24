package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementConfig;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerInput;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3d;

/** Measure real HP changes and the permission of each delayed bolt against its moving victim. */
record StormMaceTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar, short slot) {
    private static final long COST = 2_048 + 16_384;

    void run(Runnable next) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var user = store.getComponent(ref, Player.getComponentType());
        test.later(2 * world.getTps(), () -> test.when(() -> !user.hasSpawnProtection(), 15 * world.getTps(), () -> {
            test.expect(!user.hasSpawnProtection() && store.getComponent(ref, Invulnerable.getComponentType()) == null,
                "the Storm Mace visitor is vulnerable to environmental damage");
            landing();
            nativeLanding(() -> unpowered(() -> sequence(true, () -> sequence(false, next))));
        }));
    }

    private void landing() {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var user = store.getComponent(ref, Player.getComponentType());
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int id = DefaultEntityStatTypes.getHealth();
        float hp = stats.get(id).get();
        double distance = user.getCurrentFallDistance();
        var mace = EquipmentTests.item(Equipment.MACE, 0);
        var inventory = bar.getInventory();
        var fall = DamageCause.getAssetMap().getAsset("Fall");
        try {
            inventory.setItemStackForSlot(slot, mace, false);
            user.setCurrentFallDistance(13);
            var safe = new Damage(Damage.NULL_SOURCE, fall, 12);
            DamageSystems.executeDamage(ref, store, safe);
            test.expect(safe.isCancelled() && stats.get(id).get() == hp && mace.equals(inventory.getItemStack(slot)),
                "the depleted main-hand Storm Mace cushions the first thirteen blocks without a strike");
            var farther = new Damage(Damage.NULL_SOURCE, fall, 12);
            user.setCurrentFallDistance(23);
            DamageSystems.executeDamage(ref, store, farther);
            test.expect(!farther.isCancelled() && farther.getAmount() == 6 && stats.get(id).get() == hp - 6,
                "a longer fall keeps damage beyond the protected height · " + farther.getAmount());
            inventory.setItemStackForSlot(slot, EquipmentTests.item(Equipment.RAILGUN, 0), false);
            var normal = new Damage(Damage.NULL_SOURCE, fall, 12);
            user.setCurrentFallDistance(13);
            DamageSystems.executeDamage(ref, store, normal);
            test.expect(!normal.isCancelled() && normal.getAmount() == 12,
                "switching away from the mace restores normal fall damage immediately");
        } finally {
            stats.setStatValue(id, hp);
            user.setCurrentFallDistance(distance);
        }
    }

    private void nativeLanding(Runnable next) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var user = store.getComponent(ref, Player.getComponentType());
        var input = store.getComponent(ref, PlayerInput.getComponentType());
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int health = DefaultEntityStatTypes.getHealth();
        float hp = stats.get(health).get();
        double distance = user.getCurrentFallDistance();
        var movement = MovementConfig.getAssetMap().getAsset(world.getGameplayConfig().getPlayerConfig().getMovementConfigIndex());
        var velocity = new Vector3d(0, -movement.getMinFallSpeedToEngageRoll() - 4, 0);
        Runnable land = () -> {
            user.setCurrentFallDistance(13);
            var grounded = new MovementStates();
            grounded.onGround = true;
            input.queue(new PlayerInput.SetClientVelocity(new Vector3d(velocity)));
            input.queue(new PlayerInput.SetMovementStates(grounded));
            input.queue(new PlayerInput.SetClientVelocity(new Vector3d()));
        };
        bar.getInventory().setItemStackForSlot(slot, EquipmentTests.item(Equipment.MACE, 0), false);
        land.run();
        test.later(3, () -> {
            test.expect(user.getCurrentFallDistance() == 0 && stats.get(health).get() == hp,
                "a natural velocity and landing update clears the fall without damage with the mace held");
            bar.getInventory().setItemStackForSlot(slot, EquipmentTests.item(Equipment.RAILGUN, 0), false);
            land.run();
        });
        test.later(6, () -> {
            test.expect(user.getCurrentFallDistance() == 0 && stats.get(health).get() < hp,
                "the same impact speed and distance cost HP once the mace is stowed");
            stats.setStatValue(health, hp);
            user.setCurrentFallDistance(distance);
            next.run();
        });
    }

    private void unpowered(Runnable next) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var look = TargetUtil.getLook(ref, store);
        var point = new Vector3d(look.getPosition()).fma(6.5, look.getDirection()).sub(0, .6, 0);
        var npc = NPCPlugin.get().spawnNPC(store, "Cow", null, new Vector3d(point), new Rotation3f());
        test.when(() -> {
            if (npc == null || !npc.first().isValid()) return true;
            store.getComponent(npc.first(), TransformComponent.getComponentType()).setPosition(new Vector3d(point));
            return npc.first().equals(FieldRay.aim(world, ref, look.getPosition(), look.getDirection(), 7).target());
        }, world.getTps(), () -> {
            if (test.expect(npc != null && npc.first().isValid(), "spawn the long-range Storm Mace target")) {
                var target = npc.first();
                var hp = store.getComponent(target, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
                var body = store.getComponent(target, TransformComponent.getComponentType());
                var depleted = EquipmentTests.item(Equipment.MACE, 0);
                bar.getInventory().setItemStackForSlot(slot, depleted, false);
                float before = hp.get();
                body.setPosition(new Vector3d(point).fma(2, look.getDirection()));
                test.expect(!FieldTools.activate(world, player.ref(), InteractionType.Primary) && hp.get() == before,
                    "the Storm Mace still cannot reach a cow beyond seven blocks");
                body.setPosition(new Vector3d(point));
                var aim = TargetUtil.getLook(ref, store);
                var sight = FieldRay.aim(world, ref, aim.getPosition(), aim.getDirection(), 7);
                boolean hit = FieldTools.activate(world, player.ref(), InteractionType.Primary);
                test.expect(hit && hp.get() == before - 8
                        && depleted.equals(bar.getInventory().getItemStack(slot)),
                    "a depleted Storm Mace hits at six and a half blocks for eight damage · target "
                        + target.equals(sight.target()) + " · hit " + hit + " · damage " + (before - hp.get()));
                if (target.isValid()) store.removeEntity(target, RemoveReason.REMOVE);
            }
            test.later(world.getTps(), next);
        });
    }

    private void sequence(boolean block, Runnable next) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var user = store.getComponent(ref, Player.getComponentType());
        var look = TargetUtil.getLook(ref, store);
        var spot = new Vector3d(look.getPosition()).fma(block ? 6.25 : 2.5, look.getDirection()).sub(0, .6, 0);
        var npc = NPCPlugin.get().spawnNPC(store, "Cow", null, new Vector3d(spot), new Rotation3f());
        var target = npc == null ? null : npc.first();
        test.when(() -> target == null || !target.isValid() || EquipmentTests.lineUp(world, ref, target, spot, 7),
                world.getTps(), () -> {
            if (!test.expect(target != null && EquipmentTests.lineUp(world, ref, target, spot, 7),
                    "spawn a durable target for the Storm Mace")) {
                if (target != null && target.isValid()) store.removeEntity(target, RemoveReason.REMOVE);
                next.run();
                return;
            }
            var hp = store.getComponent(target, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
            var body = store.getComponent(target, TransformComponent.getComponentType());
            var weapon = EquipmentTests.item(Equipment.MACE, COST);
            bar.getInventory().setItemStackForSlot(slot, weapon, false);
            var attacks = new AtomicInteger();
            var policy = MachinePermissions.register(c -> {
                if (c.world() != world || c.kind() != MachinePermissions.Kind.ATTACK || !Equipment.MACE.id().equals(c.action())
                        || !player.ref().getUuid().equals(c.builder())) return Decision.PASS;
                int n = attacks.incrementAndGet();
                return block && (n == 1 || n == 4) ? Decision.DENY : Decision.PASS;
            });
            float start = hp.get();
            if (block) {
                test.expect(!FieldTools.activate(world, player.ref(), InteractionType.Primary) && attacks.get() == 1
                        && hp.get() == start && weapon.equals(bar.getInventory().getItemStack(slot)),
                    "a denied Storm Mace strike leaves the target and its payment untouched");
            }
            user.setCurrentFallDistance(block ? 3 : 0);
            boolean hit = FieldTools.activate(world, player.ref(), InteractionType.Primary);
            float base = block ? 32 : 8;
            test.expect(hit && attacks.get() == (block ? 2 : 1) && hp.get() == start - base
                    && user.getCurrentFallDistance() == 0 && Equipment.energy(bar.getInventory().getItemStack(slot)) == 0,
                "Storm Mace spends exactly 18,432 E and deals " + base + " on contact · " + (start - hp.get()));
            // The equipment plot is in open sky. Move the target between strikes and keep it in the loaded section.
            for (int i = 1; i < 12; i++) {
                var point = new Vector3d(spot).add(i % 3, 0, 0);
                test.later(i * world.getTps() / 4, () -> {
                    if (target.isValid()) body.setPosition(point);
                });
            }
            test.later(3 * world.getTps(), () -> {
                policy.close();
                float total = base + (block ? 1 : 5) * base / 2;
                test.expect(target.isValid() && hp.get() == start - total && attacks.get() == (block ? 4 : 6),
                    (block ? "a late veto stops the storm after one bolt" : "all five half-second bolts hit once")
                        + " · " + (start - hp.get()) + " damage with " + attacks + " checks");
                if (target.isValid()) store.removeEntity(target, RemoveReason.REMOVE);
                next.run();
            });
        });
    }
}
