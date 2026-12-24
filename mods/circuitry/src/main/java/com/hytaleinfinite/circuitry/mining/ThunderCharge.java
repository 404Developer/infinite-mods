package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;

/** Thunder elementals absorb a first beam. The visible charge belongs to that NPC and cannot stack. */
public final class ThunderCharge {
    private static final String EFFECT = "Circuitry_Overcharge";

    private ThunderCharge() {}

    private static boolean elemental(NPCComponent npc) {
        return npc != null && ("Spirit_Thunder".equals(npc.getRoleName())
            || "Golem_Crystal_Thunder".equals(npc.getRoleName()));
    }

    /** Only call after checking the attack at the target cell. */
    public static boolean apply(Ref<EntityStore> target) {
        if (!target.isValid()) return false;
        var store = target.getStore();
        var npc = store.getComponent(target, NPCComponent.getComponentType());
        if (!elemental(npc) || npc.isDespawning() || npc.isReserved() || npc.getRole() == null
                || npc.getRole().isInvulnerable() || npc.getRole().isRoleChangeRequested()
                || store.getComponent(target, DeathComponent.getComponentType()) != null) return false;
        var effect = EntityEffect.getAssetMap().getAsset(EFFECT);
        var controller = store.getComponent(target, EffectControllerComponent.getComponentType());
        return effect != null && controller != null && !controller.hasEffect(effect)
            && controller.addEffect(target, effect, store);
    }

    public static boolean active(Ref<EntityStore> target, ComponentAccessor<EntityStore> store) {
        if (!target.isValid() || !elemental(store.getComponent(target, NPCComponent.getComponentType()))) return false;
        var controller = store.getComponent(target, EffectControllerComponent.getComponentType());
        int id = EntityEffect.getAssetMap().getIndexOrDefault(EFFECT, -1);
        return controller != null && id >= 0 && controller.hasEffect(id);
    }
}
