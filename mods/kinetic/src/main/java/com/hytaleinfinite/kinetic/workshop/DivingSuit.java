package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.Fluids;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Weighted soles and a sealed suit. Read actual equipped items, including breakage, at the point of use. */
public final class DivingSuit extends DamageEventSystem {
    public static final String HELMET = "Kinetic_Adamantite_Diving_Helmet";
    public static final String GLOVES = "Kinetic_Adamantite_Diving_Gloves";
    public static final String BOOTS = "Kinetic_Adamantite_Diving_Boots";
    public static final String COPPER_BOOTS = "Kinetic_Diving_Boots";
    public static final short LEGS = (short) ItemArmorSlot.Legs.getValue();
    public static final short HANDS = (short) ItemArmorSlot.Hands.getValue();
    public static final String FOOTING = "Kinetic_Diving_Footing";

    static boolean helmet(String id) {
        return WorkshopKit.HELMET.equals(id) || HELMET.equals(id);
    }

    private static String worn(ItemContainer items, short slot) {
        var stack = items.getCapacity() > slot ? items.getItemStack(slot) : null;
        return ItemStack.isEmpty(stack) || stack.isBroken() ? "" : stack.getItemId();
    }

    public static boolean weighted(@Nullable InventoryComponent.Armor armor) {
        if (armor == null) return false;
        String boots = worn(armor.getInventory(), LEGS);
        return COPPER_BOOTS.equals(boots) || BOOTS.equals(boots);
    }

    public static boolean sealed(ItemContainer items) {
        return HELMET.equals(worn(items, Headgear.HEAD)) && Backtank.ADAMANTITE.equals(worn(items, Backtank.CHEST))
            && GLOVES.equals(worn(items, HANDS)) && BOOTS.equals(worn(items, LEGS));
    }

    @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
    @Override @Nonnull public Query<EntityStore> getQuery() { return InventoryComponent.Armor.getComponentType(); }

    @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                 @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage damage) {
        if (damage.isCancelled() || damage.getAmount() <= 0) return;
        var causes = DamageCause.getAssetMap();
        var fire = causes.getAsset("Fire");
        var cause = causes.getAsset(damage.getDamageCauseIndex());
        if (cause == null || fire == null || !cause.isOrInherits(fire)) return;
        var armor = chunk.getComponent(index, InventoryComponent.Armor.getComponentType());
        if (armor != null && sealed(armor.getInventory())) damage.setCancelled(true);
    }

    /** A short, renewable speed effect expires by itself when the diver leaves the water or changes worlds. */
    static void step(World world, Ref<EntityStore> ref, InventoryComponent.Armor armor, WorkshopKit.Session session) {
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var movement = Pushing.states(store, ref);
        if (pose == null || movement == null || movement.flying || movement.passenger || movement.mounting) return;
        var feet = pose.getPosition();
        int x = (int) Math.floor(feet.x), y = (int) Math.floor(feet.y + .15), z = (int) Math.floor(feet.z);
        var liquid = Fluids.fluid(world, x, y, z);
        boolean jumping = movement.swimJumping || movement.jumping;
        boolean lift = jumping && !session.jumping;
        session.jumping = jumping;
        if (!Fluids.isWater(liquid) && !(BOOTS.equals(worn(armor.getInventory(), LEGS))
            && "Lava".equals(WorldLiquids.liquid(liquid)))) return;
        if (!Fluids.isSource(liquid) && feet.y + .15 - y >= Fluids.level(world, x, y, z) / 8.0) return;
        if (!movement.onGround) {
            if (!jumping) Pushing.push(world, ref, new Vector3d(0, -3.5, 0), false);
            return;
        }
        if (lift) Pushing.push(world, ref, new Vector3d(0, 7.5, 0), false);
        var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
        var effect = EntityEffect.getAssetMap().getAsset(FOOTING);
        if (effects != null && effect != null) effects.addEffect(ref, effect, .4f, OverlapBehavior.OVERWRITE, store);
    }
}
