package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;

/** Primary with a kit or fitting opens inventory selection. This interaction never spends an item. */
public final class OpenRefit extends SimpleInstantInteraction {
    static final BuilderCodec<OpenRefit> CODEC = BuilderCodec.builder(OpenRefit.class,OpenRefit::new,
        SimpleInstantInteraction.CODEC).build();

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var buffer = context.getCommandBuffer();
        var entity = context.getEntity();
        if (type != InteractionType.Primary || buffer == null || entity == null) return;
        var ref = buffer.getComponent(entity,PlayerRef.getComponentType());
        var player = buffer.getComponent(entity,Player.getComponentType());
        if (ref == null || player == null) return;
        var world = buffer.getExternalData().getWorld();
        var carry = Carry.of(world,ref);
        if (carry == null || carry.bar() != context.getHeldItemContainer() || carry.active() != context.getHeldItemSlot()
                || context.getHeldItem() == null || !context.getHeldItem().equals(carry.hand().get())) return;
        var page = RefitPage.carried(world,ref);
        if (page == null) return;
        player.getPageManager().openCustomPage(entity,buffer.getStore(),page);
        context.getState().state = InteractionState.Finished;
    }
}
