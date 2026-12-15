package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.kinetic.Hands;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Transfer items or a canister of liquid. Crouch to select a product by example. */
public final class BasinInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Basin";

    public static final BuilderCodec<BasinInteraction> CODEC = BuilderCodec
        .builder(BasinInteraction.class, BasinInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Transfers items or liquid, or sets the product filter when crouching.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        Ref<EntityStore> entity = context.getEntity();
        if (entity == null) {
            return false;
        }
        // A second use can arrive after the preceding exchange changed this slot.
        if (!ItemStack.isEmpty(held)) {
            var hand = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            if (hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) {
                return false;
            }
        }
        var movement = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        if (states != null && states.crouching) {
            if (!Basins.filter(world, block.x, block.y, block.z, held)) {
                return false;
            }
            PlayerRef player = commandBuffer.getComponent(entity, PlayerRef.getComponentType());
            if (player != null) {
                player.sendMessage(Message.raw(ItemStack.isEmpty(held) ? "Basin product filter cleared"
                    : "Basin product filter · " + Format.name(held.getItem(), player.getLanguage())));
            }
            return true;
        }
        List<ItemStack> taken = new ArrayList<>();
        int put = Basins.use(world, block.x, block.y, block.z, held, taken);
        Hands.swap(commandBuffer, context, entity, held, put, taken, block);
        return put > 0 || !taken.isEmpty();
    }
}
