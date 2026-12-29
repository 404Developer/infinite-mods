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

public final class OpenTrunk extends SimpleInstantInteraction {
    static final BuilderCodec<OpenTrunk> CODEC = BuilderCodec.builder(OpenTrunk.class, OpenTrunk::new,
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
        if (carry == null || context.getHeldItemContainer() != carry.bar() || context.getHeldItemSlot() != carry.active()
                || context.getHeldItem() == null || !context.getHeldItem().equals(carry.hand().get())) return;
        var page = TrunkPage.open(carry.world(), ref);
        if (page == null) return;
        player.getPageManager().openCustomPage(entity, buffer.getStore(), page);
        context.getState().state = InteractionState.Finished;
    }
}
