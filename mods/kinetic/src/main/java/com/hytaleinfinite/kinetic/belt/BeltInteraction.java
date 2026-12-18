package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.kinetic.journal.MilestoneTracker;
import com.hytaleinfinite.kinetic.journal.Milestones.Action;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** "Kinetic_Belt": puts up a belt from the first shaft it's used on to the second; crouching undoes the first. */
public final class BeltInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Belt";

    public static final BuilderCodec<BeltInteraction> CODEC = BuilderCodec
        .builder(BeltInteraction.class, BeltInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Puts up a belt from one shaft to another.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        return use(world, commandBuffer, context, held, block);
    }

    /** Does what this interaction does. Returns whether anything came of it. */
    public static boolean use(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        Ref<EntityStore> entity = context.getEntity();
        PlayerRef player = entity == null ? null : commandBuffer.getComponent(entity, PlayerRef.getComponentType());
        if (player == null || ItemStack.isEmpty(held)) {
            return false;
        }
        MovementStatesComponent movement = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
        boolean crouching = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
        BeltBuilder.Click click = BeltBuilder.click(world, player, crouching, block, key -> player.sendMessage(
            BeltBuilder.TOO_FAR.equals(key) ? Message.translation(key).param("limit", BeltBuilder.longest()) : Message.translation(key)));
        switch (click) {
            case REFUSED -> SoundUtil.playSoundEvent2dToPlayer(player, KineticPlacement.REFUSED_SOUND, SoundCategory.UI);
            case BUILT -> {
                MilestoneTracker.action(player, Action.BELT);
                Player body = commandBuffer.getComponent(entity, Player.getComponentType());
                ItemContainer hand = context.getHeldItemContainer();
                if (hand != null && (body == null || body.getGameMode() != GameMode.Creative)) {
                    short slot = context.getHeldItemSlot();
                    hand.removeItemStackFromSlot(slot, 1);
                    context.setHeldItem(hand.getItemStack(slot));
                }
            }
            default -> {}
        }
        return click == BeltBuilder.Click.EDIT || click == BeltBuilder.Click.BUILT || click == BeltBuilder.Click.CHOSEN;
    }
}
