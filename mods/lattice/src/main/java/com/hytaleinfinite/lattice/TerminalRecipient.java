package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import org.joml.Vector3d;

/** Keep a safe destination before contacting ports that can disconnect on a transfer. */
record TerminalRecipient(ContainerPort pockets,World world,Vector3d position) {
    static TerminalRecipient of(World world,PlayerRef player,ItemContainer inventory) {
        var actor=player.getReference();
        if (actor==null || !actor.isValid()) return null;
        var body=actor.getStore().getComponent(actor,TransformComponent.getComponentType());
        return body==null ? null : new TerminalRecipient(ContainerPort.of(inventory),world,new Vector3d(body.getPosition()));
    }

    boolean give(ItemStack stack) {
        int left=stack.getQuantity()-pockets.insert(stack,false);
        if (left<=0) return true;
        DroppedItems.drop(world,position.x,position.y,position.z,stack.withQuantity(left));
        return false;
    }
}
