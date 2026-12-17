package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.attitude.Attitude;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.hypixel.hytale.server.npc.role.support.WorldSupport;
import com.hytaleinfinite.api.entity.Creatures;
import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** The disguise belongs to a single visit. Its model and the NPCs' attention expire independently. */
public final class CardboardSuit {
    public static final String EFFECT = "Kinetic_Cardboard_Disguise";
    public static final String HELMET = "Kinetic_Cardboard_Helmet";
    public static final String CHEST = "Kinetic_Cardboard_Chestpiece";
    public static final String GLOVES = "Kinetic_Cardboard_Gloves";
    public static final String BOOTS = "Kinetic_Cardboard_Boots";
    private static final Set<String> COMBAT = Set.of("LockedTarget", "SeekTarget", "LastAttacker", "CAETargetSlot");
    private static final double RANGE = 32;
    private final Set<Ref<EntityStore>> distracted = new HashSet<>();
    private final Box normal;
    private final Box parcel;

    private CardboardSuit(Box previous) {
        normal = new Box(previous);
        parcel = new Box(previous);
        parcel.max.y = parcel.min.y + Math.min(previous.height(), .68);
    }

    private static boolean wears(ItemContainer armor, short slot, String id) {
        var piece = slot >= armor.getCapacity() ? null : armor.getItemStack(slot);
        return !ItemStack.isEmpty(piece) && id.equals(piece.getItemId()) && !piece.isBroken();
    }

    static void refresh(World world, Ref<EntityStore> ref, @Nullable InventoryComponent.Armor worn,
                        String head, WorkshopKit.Session visit) {
        var store = ref.getStore();
        if (HELMET.equals(head) && worn != null && WorkshopKit.crouching(store, ref)) {
            var armor = worn.getInventory();
            if (wears(armor, Backtank.CHEST, CHEST) && wears(armor, DivingSuit.LEGS, BOOTS)
                && wears(armor, DivingSuit.HANDS, GLOVES)) {
                var bounds = store.getComponent(ref, BoundingBox.getComponentType());
                var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
                var effect = EntityEffect.getAssetMap().getAsset(EFFECT);
                if (bounds != null && bounds.getBoundingBox() != null && effects != null && effect != null) {
                    if (visit.disguise == null) visit.disguise = new CardboardSuit(bounds.getBoundingBox());
                    effects.addEffect(ref, effect, .5f, OverlapBehavior.OVERWRITE, store);
                    bounds.setBoundingBox(new Box(visit.disguise.parcel));
                    visit.disguise.distract(world, ref);
                    return;
                }
            }
        }
        if (visit.disguise != null) {
            visit.disguise.restore(ref);
            visit.disguise = null;
        }
    }

    void restore(Ref<EntityStore> ref) {
        var store = ref.getStore();
        var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
        int index = EntityEffect.getAssetMap().getIndexOrDefault(EFFECT, -1);
        if (effects != null && index >= 0 && effects.getActiveEffects().containsKey(index)) {
            effects.removeEffect(ref, index, store);
        }
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        var current = bounds == null ? null : bounds.getBoundingBox();
        if (current != null && current.min.equals(parcel.min) && current.max.equals(parcel.max)) {
            bounds.setBoundingBox(normal);
        }
    }

    private void distract(World world, Ref<EntityStore> ref) {
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        if (pose == null) return;
        var low = new Vector3d(pose.getPosition()).sub(RANGE, RANGE, RANGE);
        var nearby = Creatures.touching(world, low, new Vector3d(pose.getPosition()).add(RANGE, RANGE, RANGE));
        distracted.retainAll(nearby);
        for (var npc : nearby) {
            var senses = store.getComponent(npc, WorldSupport.getComponentType());
            if (senses == null) continue;
            var attitude = senses.getOverriddenAttitude(ref);
            if (attitude == null || attitude == Attitude.HOSTILE || attitude == Attitude.IGNORE && distracted.contains(npc)) {
                senses.overrideAttitude(ref, Attitude.IGNORE, .6);
                distracted.add(npc);
            }
            var marks = store.getComponent(npc, MarkedEntitySupport.getComponentType());
            if (marks == null) continue;
            // Ownership, flock leaders and scripted interactions use the same table.
            for (int i = 0; i < marks.getMarkedEntitySlotCount(); i++) {
                if (ref.equals(marks.getMarkedEntityRef(i)) && COMBAT.contains(marks.getSlotName(i))) {
                    marks.clearMarkedEntity(i);
                }
            }
        }
    }
}
