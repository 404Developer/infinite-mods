package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.ItemSoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * "Kinetic_Millstone": puts what the player holds into the millstone it's used on, if it's
 * something to grind; otherwise gives them what the millstone has ground, or if that's nothing,
 * what it hasn't yet.
 */
public final class MillstoneInteraction extends SimpleBlockInteraction {
    public static final String ID = "Kinetic_Millstone";

    public static final BuilderCodec<MillstoneInteraction> CODEC = BuilderCodec
        .builder(MillstoneInteraction.class, MillstoneInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Puts what's held into a millstone, or takes out what it has ground.")
        .build();

    @Override
    protected void interactWithBlock(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionType type,
        @Nonnull InteractionContext context,
        @Nullable ItemStack itemInHand,
        @Nonnull Vector3i target,
        @Nonnull CooldownHandler cooldownHandler
    ) {
        Ref<EntityStore> entity = context.getEntity();
        List<ItemStack> taken = new ArrayList<>();
        int put = entity == null ? 0 : Millstones.use(world, target.x, target.y, target.z, itemInHand, taken);
        if (put > 0) {
            Player player = commandBuffer.getComponent(entity, Player.getComponentType());
            ItemContainer hand = context.getHeldItemContainer();
            if (hand != null && (player == null || player.getGameMode() != GameMode.Creative)) {
                short slot = context.getHeldItemSlot();
                hand.removeItemStackFromSlot(slot, put);
                context.setHeldItem(hand.getItemStack(slot));
            }
            SoundUtil.playItemSoundEvent(entity, commandBuffer.getStore(), itemInHand.getItem(), ItemSoundEvent.Drop);
        }
        for (ItemStack stack : taken) {
            ItemUtils.interactivelyPickupItem(entity, stack, new Vector3d(target.x + 0.5, target.y + 1, target.z + 0.5), commandBuffer);
        }
        context.getState().state = put > 0 || !taken.isEmpty() ? InteractionState.Finished : InteractionState.Failed;
    }

    @Override
    protected void simulateInteractWithBlock(
        @Nonnull InteractionType type,
        @Nonnull InteractionContext context,
        @Nullable ItemStack itemInHand,
        @Nonnull World world,
        @Nonnull Vector3i target
    ) {}
}
