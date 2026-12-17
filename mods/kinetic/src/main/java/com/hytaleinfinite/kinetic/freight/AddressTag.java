package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.kinetic.ui.AddressPage;
import javax.annotation.Nonnull;

/** Secondary selects an address on this tag. F copies it to a station. */
public final class AddressTag extends SimpleInstantInteraction {
    public static final BuilderCodec<AddressTag> CODEC = BuilderCodec
        .builder(AddressTag.class, AddressTag::new, SimpleInstantInteraction.CODEC)
        .documentation("Change the mailing address on the held tag.").build();

    @Override public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var entities = context.getCommandBuffer();
        var entity = context.getEntity();
        var held = context.getHeldItem();
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (entity == null || entities == null || ItemStack.isEmpty(held) || !Parcel.TAG.equals(held.getItemId())
            || held.getQuantity() != 1 || hand == null || slot < 0 || slot >= hand.getCapacity()
            || !held.equals(hand.getItemStack(slot))) {
            return;
        }
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        if (player == null) {
            return;
        }
        if (FreightUse.crouching(entities, entity)) {
            if (AddressPage.open(player, entities.getExternalData().getWorld(), context)) {
                context.getState().state = InteractionState.Finished;
            }
            return;
        }
        int next = Freight.cycle(Parcel.address(held), 1);
        ItemStack tuned = Parcel.tune(held, next);
        if (hand.replaceItemStackInSlot(slot, held, tuned).succeeded()) {
            context.setHeldItem(tuned);
            player.sendMessage(Message.translation("kinetic.freight.tag").param("address", next));
            context.getState().state = InteractionState.Finished;
        }
    }
}
