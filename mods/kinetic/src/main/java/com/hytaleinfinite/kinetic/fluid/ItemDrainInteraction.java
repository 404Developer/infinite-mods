package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ItemSoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.Hands;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Use the grate to put down one filled canister or take back what is already there. */
public final class ItemDrainInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_UseDrain";
    public static final BuilderCodec<ItemDrainInteraction> CODEC = BuilderCodec
        .builder(ItemDrainInteraction.class, ItemDrainInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Places or picks up the canister on the drain.").build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        var entity = context.getEntity();
        ItemDrain drain = ItemDrain.at(world, block.x, block.y, block.z);
        if (entity == null || drain == null) {
            return false;
        }
        var movement = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        if (drain.item() == null && (states == null || !states.crouching)) {
            return TankUse.use(world, commandBuffer, entity, block, context);
        }
        if (drain.item() != null) {
            Hands.swap(commandBuffer, context, entity, held, 0, List.of(drain.take()), block);
        } else {
            var hand = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            if (hand == null || slot < 0 || slot >= hand.getCapacity() || ItemStack.isEmpty(held)) {
                return false;
            }
            // The player may have switched slots or used their last canister since sending the input.
            ItemStack actual = hand.getItemStack(slot);
            if (ItemStack.isEmpty(actual) || !actual.equals(held)
                || drain.port(Direction.UP).insert(actual, false) != 1) {
                return false;
            }
            Player player = commandBuffer.getComponent(entity, Player.getComponentType());
            if (player == null || player.getGameMode() != GameMode.Creative) {
                if (!hand.removeItemStackFromSlot(slot, 1).succeeded()) {
                    drain.take();
                    return false;
                }
                context.setHeldItem(hand.getItemStack(slot));
            }
            SoundUtil.playItemSoundEvent(entity, commandBuffer.getStore(), actual.getItem(), ItemSoundEvent.Drop);
        }
        BlockEntities.markChanged(world, block.x, block.y, block.z);
        return true;
    }
}
