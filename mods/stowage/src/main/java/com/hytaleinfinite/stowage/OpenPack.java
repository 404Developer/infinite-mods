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

public final class OpenPack extends SimpleInstantInteraction {
    static final BuilderCodec<OpenPack> CODEC = BuilderCodec.builder(OpenPack.class, OpenPack::new,
        SimpleInstantInteraction.CODEC).build();

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var buffer = context.getCommandBuffer();
        var entity = context.getEntity();
        if (buffer == null || entity == null) return;
        var player = buffer.getComponent(entity, Player.getComponentType());
        var ref = buffer.getComponent(entity, PlayerRef.getComponentType());
        if (player == null || ref == null) return;
        var carry = Carry.of(buffer.getExternalData().getWorld(), ref);
        if (carry == null || context.getHeldItemContainer() != carry.bar() || context.getHeldItemSlot() != carry.active()) return;
        var hand = context.getHeldItem();
        boolean tag = type == InteractionType.Primary && ReturnTrip.isTag(hand);
        if ((!tag && !Pack.isPack(hand)) || !hand.equals(carry.hand().get())) return;
        var page = SharedPage.carried(carry.world(), ref);
        if (page == null) return;
        player.getPageManager().openCustomPage(entity, buffer.getStore(), page);
        context.getState().state = InteractionState.Finished;
    }
}
