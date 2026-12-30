package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.MouseButtonEvent;
import com.hypixel.hytale.protocol.MouseButtonState;
import com.hypixel.hytale.protocol.MouseButtonType;
import com.hypixel.hytale.protocol.WorldInteraction;
import com.hypixel.hytale.protocol.packets.player.MouseInteraction;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3i;

/** Go through the server mouse handler with the current slot, hand, target and button state. */
final class StowageMouse {
    private StowageMouse() {}
    static void press(PretendPlayer user, Vector3i block, Ref<EntityStore> entity, boolean down) {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var hot = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var mouse = new MouseInteraction();
        mouse.activeSlot = hot.getActiveSlot();
        var item = hot.getInventory().getItemStack((short)mouse.activeSlot);
        mouse.itemInHandId = ItemStack.isEmpty(item) ? null : item.getItemId();
        mouse.mouseButton = new MouseButtonEvent(MouseButtonType.Left,
            down ? MouseButtonState.Pressed : MouseButtonState.Released,(byte)1);
        mouse.worldInteraction = new WorldInteraction();
        mouse.worldInteraction.entityId = entity == null ? -1 : store.getComponent(entity,NetworkId.getComponentType()).getId();
        if (block != null) mouse.worldInteraction.blockPosition = new BlockPosition(block.x,block.y,block.z);
        InteractionModule.get().doMouseInteraction(ref,store,mouse,store.getComponent(ref,Player.getComponentType()),user.ref());
    }
}
