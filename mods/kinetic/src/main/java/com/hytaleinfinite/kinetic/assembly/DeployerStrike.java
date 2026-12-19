package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.damageData.WeaponDamageDataCollector;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.WorkshopDrops;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A strike reserves no items. At contact the same tool, target, direction and output room must remain. */
record DeployerStrike(long pos, Direction face, @Nullable ItemStack tool, BlockType block, @Nullable Ref<EntityStore> creature) {
    private static final List<String> MELEE = List.of("Sword", "Longsword", "Daggers", "Mace", "Battleaxe", "Axe", "Club", "Spear");

    private static boolean weapon(ItemStack stack) {
        String name = stack.getItemId();
        if (!name.startsWith("Weapon_")) return false;
        for (String kind : MELEE) if (name.startsWith("Weapon_" + kind + "_")) return true;
        return false;
    }

    /** One contact is the opening hit of the basic attack. Never cash out a combo or an ultimate. */
    private static float strength(@Nullable ItemStack held) {
        if (ItemStack.isEmpty(held)) return 1;
        var item = held.getItem();
        var weapon = item.getWeapon();
        if (weapon == null || !weapon(held)) return 1;
        var profile = weapon.getBasicDamageBreakdown();
        if (profile == null || profile.entries().isEmpty())
            profile = WeaponDamageDataCollector.calculate(item, InteractionType.Primary);
        if (profile == null || profile.entries().isEmpty()) return 1;
        var opening = profile.entries().getFirst();
        float min = opening.min(), max = opening.max();
        if (!Float.isFinite(min) || !Float.isFinite(max) || min < 0 || max < min) return 1;
        return min == max ? min : java.util.concurrent.ThreadLocalRandom.current().nextFloat(min, max);
    }

    static boolean accepts(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && !stack.isBroken() && stack.isValid() && stack.getItem() != null;
    }

    static boolean tool(@Nullable ItemStack stack) {
        if (!accepts(stack)) return false;
        var tool = stack.getItem().getTool();
        return weapon(stack) || tool != null && tool.getSpecs() != null && tool.getSpecs().length > 0;
    }

    @Nullable
    static DeployerStrike plan(World world, int x, int y, int z, Direction face, Deployer arm) {
        var held = arm.hand();
        if (held == null ? !arm.supply().isEmpty() : !accepts(held)) return null;
        if (arm.returnsFull() || arm.excluded()) return null;
        var target = Blocks.type(world, x, y, z);
        if (target == null || target.isUnknown()) return null;
        long pos = BlockPos.pack(x, y, z);
        if (!Blocks.isClear(target)) {
            return WorkshopDrops.strike(world, pos, face, held, arm.output, true)
                ? new DeployerStrike(pos, face, held, target, null) : null;
        }
        if (KineticNetworks.of(world).isSwept(x, y, z)) return null;
        var store = world.getEntityStore().getStore();
        var low = new Vector3d(x + .04, y + .04, z + .04);
        var high = new Vector3d(x + .96, y + .96, z + .96);
        Ref<EntityStore> hit = null;
        for (var entity : Creatures.touching(world, low, high)) {
            if (store.getComponent(entity, Player.getComponentType()) != null) {
                var owner = arm.owner == null ? null : MachineOwners.player(world, arm.owner);
                if (owner == null || entity.equals(owner) || !world.getWorldConfig().isPvpEnabled()
                        || Creatures.isCreative(store, entity)) return null;
                if (hit == null && store.getComponent(entity, DeathComponent.getComponentType()) == null) hit = entity;
                continue;
            }
            var npc = store.getComponent(entity, NPCComponent.getComponentType());
            if (hit == null && npc != null && !npc.isReserved() && !npc.isDespawning()
                    && store.getComponent(entity, DeathComponent.getComponentType()) == null) hit = entity;
        }
        return hit == null ? null : new DeployerStrike(pos, face, held, target, hit);
    }

    boolean apply(World world, Deployer arm) {
        if (!equals(plan(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), face, arm))) return false;
        var builder = arm.owner == null ? null : MachineOwners.player(world, arm.owner);
        if (builder == null && creature != null && creature.getStore().getComponent(creature, Player.getComponentType()) != null) return false;
        boolean hit = creature == null ? WorkshopDrops.strike(world, pos, face, tool, arm.output, false)
            : WorkshopDrops.attack(world, creature, arm.output, strength(tool), builder);
        if (hit) arm.wear();
        return hit;
    }
}
