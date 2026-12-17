package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ItemSoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Things going between a player's hands and a machine they use. */
public final class Hands {
    private Hands() {}

    /** Reject a stale use when the player switched slots or changed the stack during the interaction. */
    public static boolean holding(InteractionContext context, @Nullable ItemStack held) {
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        return !ItemStack.isEmpty(held) && hand != null && slot >= 0 && slot < hand.getCapacity()
            && held.equals(hand.getItemStack(slot));
    }

    /**
     * Takes {@code put} of what a player holds, which they've put in a machine (unless they have no
     * end of it, in Creative), and gives them what they've taken out.
     */
    public static void swap(
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nonnull Ref<EntityStore> entity,
        @Nullable ItemStack held,
        int put,
        @Nonnull List<ItemStack> taken,
        @Nonnull Vector3i machine
    ) {
        if (put > 0 && held != null) {
            Player player = commandBuffer.getComponent(entity, Player.getComponentType());
            ItemContainer hand = context.getHeldItemContainer();
            if (hand != null && (player == null || player.getGameMode() != GameMode.Creative)) {
                short slot = context.getHeldItemSlot();
                hand.removeItemStackFromSlot(slot, put);
                context.setHeldItem(hand.getItemStack(slot));
            }
            SoundUtil.playItemSoundEvent(entity, commandBuffer.getStore(), held.getItem(), ItemSoundEvent.Drop);
        }
        for (ItemStack stack : taken) {
            ItemUtils.interactivelyPickupItem(entity, stack, new Vector3d(machine.x + 0.5, machine.y + 1, machine.z + 0.5), commandBuffer);
        }
    }
}
