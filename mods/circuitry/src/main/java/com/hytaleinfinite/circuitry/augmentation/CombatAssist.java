package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork.Extended;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Extend a missed primary swing only beyond native reach. Never hit twice for one swing. */
final class CombatAssist {
    private InteractionChain swing;
    private Ref<EntityStore> candidate;
    private Extended cell;
    private long nextTool;
    private String weapon;
    private long started;
    long lastHit = Long.MIN_VALUE;

    void depart() {
        swing = null;
        candidate = null;
        cell = null;
        weapon = null;
        started = nextTool = 0;
        lastHit = Long.MIN_VALUE;
    }

    private static String weapon(Ref<EntityStore> ref) {
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var item = bar == null || bar.getActiveSlot() < 0 ? null : bar.getInventory().getItemStack(bar.getActiveSlot());
        if (ItemStack.isEmpty(item) || item.getItem().getWeapon() == null || item.getMaxDurability() > 0 && item.isBroken()) return "";
        var id = item.getItemId();
        return id.contains("Bow") || id.contains("Crossbow") || id.contains("Staff") || id.contains("Wand") ? "" : id;
    }

    @Nullable
    private static Ref<EntityStore> target(World world, Ref<EntityStore> ref, boolean extension) {
        var look = TargetUtil.getLook(ref, ref.getStore());
        var eyes = look.getPosition();
        var direction = look.getDirection();
        if (!eyes.isFinite() || !direction.isFinite() || direction.lengthSquared() < 1e-8) return null;
        var hit = FieldRay.aim(world, ref, eyes, direction, 3.9);
        return extension && hit.end().distanceSquared(eyes) <= 9 ? null : hit.target();
    }

    private static boolean strike(World world, Ref<EntityStore> ref, Ref<EntityStore> enemy) {
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0 || player == null) return false;
        short slot = bar.getActiveSlot();
        var held = bar.getInventory().getItemStack(slot);
        if (ItemStack.isEmpty(held)) return false;
        boolean wear = held.getMaxDurability() > 0 && player.getGameMode() != GameMode.Creative;
        if (!FieldRay.hurt(world, ref, enemy, 8)) return false;
        if (wear && ref.isValid()) Equipment.replace(bar.getInventory(), slot, held,
            held.withDurability(Math.max(0, held.getDurability() - 1)));
        return true;
    }

    String attack(World world, Ref<EntityStore> ref, AugmentProfile profile) {
        if (world.getTick() < profile.nextLunge) return "Recovering.";
        if (weapon(ref).isEmpty()) return "Hold a melee weapon.";
        var enemy = target(world, ref, false);
        if (enemy == null) return "No target in reach.";
        profile.nextLunge = world.getTick() + world.getTps();
        return strike(world, ref, enemy) ? "Lunge." : "Strike blocked.";
    }

    String tool(World world, Ref<EntityStore> ref, AugmentProfile profile) {
        if (world.getTick() < nextTool) return "Recovering.";
        var target = Extended.aim(world, ref, profile);
        if (target == null) return "Aim a pickaxe, hatchet or shovel at a matching block beyond five blocks.";
        nextTool = world.getTick() + Math.max(1, world.getTps() / 3);
        return target.strike(world, ref, profile) ? "Extended strike." : "Strike blocked.";
    }

    void tick(World world, Ref<EntityStore> ref, AugmentProfile profile) {
        boolean lunge = profile.active(Implant.LUNGE);
        boolean tools = profile.active(Implant.REACH) || profile.active(Implant.DISTANT);
        if (!lunge && !tools) {
            swing = null;
            candidate = null;
            cell = null;
            return;
        }
        var manager = ref.getStore().getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
        InteractionChain current = null;
        if (manager != null) {
            for (var chain : manager.getChains().values()) {
                if (chain.getType() == InteractionType.Primary) {
                    current = chain;
                    break;
                }
            }
        }
        if (current == swing) return;
        long now = world.getTick();
        if (swing != null && swing.getServerState() == InteractionState.Finished
                && lastHit < started && now - started < world.getTps() * 2L) {
            if (lunge && candidate != null && candidate.isValid() && now >= profile.nextLunge
                    && weapon.equals(weapon(ref)) && candidate.equals(target(world, ref, true))) {
                profile.nextLunge = now + world.getTps();
                strike(world, ref, candidate);
            } else if (tools && cell != null && now >= nextTool && cell.strike(world, ref, profile)) {
                nextTool = now + Math.max(1, world.getTps() / 3);
            }
        }
        swing = current;
        candidate = null;
        cell = null;
        if (current == null || !ref.isValid()) return;
        started = now;
        if (tools && now >= nextTool) cell = Extended.aim(world, ref, profile);
        if (!lunge || cell != null || now < profile.nextLunge) return;
        weapon = weapon(ref);
        if (weapon.isEmpty()) return;
        candidate = target(world, ref, true);
    }

    /** Fortune adds a small chance of one material from the victim's own drop table. */
    static final class Luck extends DeathSystems.OnDeathSystem {
        @Override @Nonnull public Query<EntityStore> getQuery() {
            return Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
        }

        @Override public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                                                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {
            if (death.getDeathInfo() == null || !(death.getDeathInfo().getSource() instanceof Damage.EntitySource source)) return;
            var actor = source.getRef();
            if (actor == null || !actor.isValid() || actor.getStore() != store) return;
            var profile = commands.getComponent(actor, ImplantEffects.type);
            if (profile == null || !profile.active(Implant.FORTUNE) || ThreadLocalRandom.current().nextInt(20) != 0) return;
            var npc = commands.getComponent(ref, NPCComponent.getComponentType());
            String table = npc.getRole() == null ? null : npc.getRole().getDropListId();
            if (table == null || table.isBlank() || ItemDropList.getAssetMap().getAsset(table) == null) return;
            for (var bonus : ItemModule.get().getRandomItemDrops(table)) {
                if (ItemStack.isEmpty(bonus) || !bonus.isValid() || bonus.getItem().getMaxStack() <= 1
                    || bonus.getMaxDurability() > 0 || Containers.holdsItems(bonus)) continue;
                var point = commands.getComponent(ref, TransformComponent.getComponentType()).getPosition();
                commands.addEntities(ItemComponent.generateItemDrops(commands, List.of(bonus.withQuantity(1)),
                    new Vector3d(point), Rotation3f.ZERO), AddReason.SPAWN);
                return;
            }
        }
    }
}
