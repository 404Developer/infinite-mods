package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.world.BlockBreaking;
import org.joml.Vector3d;

/** Only a visible, unobstructed target takes a stroke. A nearer creature always shields a block. */
final class GripStrike {
    private GripStrike() {}

    static boolean swing(WorkshopUse.Hand hand) {
        var ref = WorkshopKit.live(hand.world(), hand.player());
        if (ref == null || !hand.holding()) return false;
        var target = WorkshopAim.living(hand.world(), ref, 4);
        return target != null && attack(hand, ref, target, null, 4, true);
    }

    static boolean use(WorkshopUse.Hand hand) {
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || !hand.holding()) return false;
        var material = ExtensionGrip.material(hand);
        if (material == null) return false;
        var tool = material.get();
        int reach = ExtensionGrip.reach(ref);
        var target = WorkshopAim.living(world, ref, reach);
        if (target != null) {
            boolean weapon = melee(tool);
            boolean hit = AirTools.run(hand, AirTools.GRIP, paid -> attack(paid, ref, target, weapon ? tool : null, reach, false));
            if (hit && weapon) wear(hand, material, tool);
            return hit;
        }
        var at = WorkshopAim.find(world, ref, reach);
        if (at == null || ItemStack.isEmpty(tool)) return hand.fail("strike");
        boolean hit = AirTools.run(hand, AirTools.GRIP, paid -> material.equals(ExtensionGrip.material(paid))
            && tool.equals(material.get()) && at.equals(WorkshopAim.find(world, ref, reach))
            && BlockBreaking.strike(world, at.x, at.y, at.z, tool, ref));
        if (!hit) return hand.fail("strike");
        wear(hand, material, tool);
        hand.feedback(at, "Grip", "Mark", .5);
        return true;
    }

    private static boolean melee(ItemStack tool) {
        return !ItemStack.isEmpty(tool) && !tool.isBroken() && tool.getItem().getWeapon() != null
            && tool.getItemId().matches("Weapon_(Sword|Longsword|Daggers|Mace|Battleaxe|Axe|Club|Spear)_.*");
    }

    private static void wear(WorkshopUse.Hand hand, ExtensionGrip.Material source, ItemStack tool) {
        if (!hand.creative() && tool.getMaxDurability() > 0) {
            // A native harvest listener may already have spent the tool. Never debit a replacement.
            WorkshopKit.replace(source.items(), source.slot(), tool, tool.withDurability(Math.max(0, tool.getDurability() - 1)));
        }
    }

    private static boolean attack(WorkshopUse.Hand hand, Ref<EntityStore> ref, Ref<EntityStore> target,
                                  ItemStack weapon, int reach, boolean cardboard) {
        var world = hand.world();
        var store = ref.getStore();
        if (!target.isValid() || !target.equals(WorkshopAim.living(world, ref, reach))
            || store.getComponent(target, DeathComponent.getComponentType()) != null) return false;
        if (store.getComponent(target, Player.getComponentType()) != null) {
            if (!world.getWorldConfig().isPvpEnabled() || Creatures.isCreative(store, target)) return false;
        } else {
            var npc = store.getComponent(target, NPCComponent.getComponentType());
            if (npc == null || npc.isReserved() || npc.isDespawning()) return false;
        }
        if (cardboard) {
            var from = store.getComponent(ref, TransformComponent.getComponentType());
            var to = store.getComponent(target, TransformComponent.getComponentType());
            var velocity = store.getComponent(target, Velocity.getComponentType());
            if (from == null || to == null || velocity == null) return false;
            var push = new Vector3d(to.getPosition()).sub(from.getPosition());
            push.y = 0;
            if (push.lengthSquared() < .001) return false;
            push.normalize(2);
            push.y = .5;
            if (store.getComponent(target, Player.getComponentType()) == null) velocity.addVelocity(push);
            else Pushing.push(world, target, push, false);
            var p = to.getPosition();
            WorkshopKit.sound(world, "Grip", p.x, p.y + .5, p.z);
            return true;
        }
        var cause = DamageCause.getAssetMap().getAsset("Physical");
        if (cause == null) return false;
        float power = weapon == null ? 4 : Math.clamp(6f + weapon.getItem().getItemLevel() * .5f, 6f, 32f);
        var blow = new Damage(new Damage.EntitySource(ref), cause, power);
        DamageSystems.executeDamage(target, store, blow);
        if (blow.isCancelled() || blow.getAmount() <= 0) return false;
        if (target.isValid()) {
            var from = store.getComponent(ref, TransformComponent.getComponentType());
            var to = store.getComponent(target, TransformComponent.getComponentType());
            if (from != null && to != null) {
                var direction = new Vector3d(to.getPosition()).sub(from.getPosition());
                direction.y = 0;
                if (direction.lengthSquared() > .001) Pushing.push(world, target, direction.normalize(2), false);
            }
        }
        return true;
    }
}
