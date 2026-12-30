package com.hytaleinfinite.glyph;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.windows.ItemStackContainerWindow;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import javax.annotation.Nullable;

/** One admission rule on the native hand window and both Rover mounts. Old cargo can still leave. */
public final class OpenFieldCase extends SimpleInstantInteraction {
    static final BuilderCodec<OpenFieldCase> CODEC=BuilderCodec.builder(OpenFieldCase.class,OpenFieldCase::new,
        SimpleInstantInteraction.CODEC).build();

    @Nullable
    public static ItemStackItemContainer tray(ItemContainer parent,short slot) {
        if (parent==null || slot<0 || slot>=parent.getCapacity()) return null;
        var item=parent.getItemStack(slot);
        if (ItemStack.isEmpty(item) || !FieldCase.ID.equals(item.getItemId()) || item.getQuantity()!=1) return null;
        var config=item.getItem().getItemStackContainerConfig();
        if (config==null) return null;
        var contents=ItemStackItemContainer.ensureConfiguredContainer(parent,slot,config);
        if (contents==null) return null;
        for (short i=0;i<contents.getCapacity();i++)
            contents.setSlotFilter(FilterActionType.ADD,i,(action,container,index,stack)->FieldCase.accepts(stack));
        return contents;
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        ctx.getState().state=InteractionState.Failed;
        var actor=ctx.getEntity();
        var buffer=ctx.getCommandBuffer();
        var bar=ctx.getHeldItemContainer();
        short slot=ctx.getHeldItemSlot();
        if (actor==null || buffer==null || bar==null || slot<0 || slot>=bar.getCapacity()
                || ItemStack.isEmpty(ctx.getHeldItem()) || !ctx.getHeldItem().equals(bar.getItemStack(slot))) return;
        var player=buffer.getComponent(actor,Player.getComponentType());
        if (player==null || player.getPageManager().getCustomPage()!=null) return;
        var contents=tray(bar,slot);
        if (contents!=null && player.getPageManager().setPageWithWindows(actor,buffer.getStore(),Page.Bench,
                true,new ItemStackContainerWindow(contents))) ctx.getState().state=InteractionState.Finished;
    }
}
