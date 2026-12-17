package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.kinetic.mixing.EmberCage;

/** One empty cage and a wild ember spirit become one burner. No combat loot or death effects. */
final class SpiritCatching {
    private SpiritCatching() {}

    static boolean capture(WorkshopUse.Hand hand) {
        var world = hand.world();
        var actor = WorkshopKit.live(world, hand.player());
        if (actor == null || !hand.holding() || !hand.item().equals(new ItemStack(EmberCage.ID))) return false;
        var ref = WorkshopAim.living(world, actor, 4);
        if (ref == null) return hand.fail("spirit");
        var store = ref.getStore();
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        if (npc == null || !"Spirit_Ember".equals(npc.getRoleName()) || npc.isDespawning() || npc.isReserved()
            || store.getComponent(ref, DeathComponent.getComponentType()) != null
            || store.getComponent(ref, Invulnerable.getComponentType()) != null
            || store.getComponent(ref, Player.getComponentType()) != null) return hand.fail("spirit");
        var burner = new ItemStack("Kinetic_Burner");
        if (!hand.replace(burner)) return false;
        if (!ref.isValid()) {
            WorkshopKit.replace(hand.bar(), hand.slot(), burner, hand.item());
            return false;
        }
        store.removeEntity(ref, RemoveReason.REMOVE);
        return true;
    }
}
