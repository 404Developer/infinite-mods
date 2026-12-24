package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;

/** The native raw food action has already spent one item. Apply the risk only to the eater. */
public final class BiomassMeal extends SimpleInstantInteraction {
    public static final BuilderCodec<BiomassMeal> CODEC = BuilderCodec
        .builder(BiomassMeal.class, BiomassMeal::new, SimpleInstantInteraction.CODEC)
        .documentation("Check for food poisoning after eating raw biomass.").build();

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
            @Nonnull CooldownHandler cooldown) {
        var commands = context.getCommandBuffer();
        if (commands != null && type == InteractionType.Secondary)
            apply(context.getEntity(), commands, ThreadLocalRandom.current().nextInt(100));
    }

    public static boolean apply(Ref<EntityStore> eater, ComponentAccessor<EntityStore> entities, int roll) {
        if (roll < 0 || roll >= 60 || !eater.isValid()) return false;
        var player = entities.getComponent(eater, Player.getComponentType());
        var effects = entities.getComponent(eater, EffectControllerComponent.getComponentType());
        var poison = EntityEffect.getAssetMap().getAsset("Poison_T1");
        return player != null && player.getGameMode() == GameMode.Adventure && effects != null && poison != null
            && effects.addEffect(eater, poison, 5f, OverlapBehavior.EXTEND, entities, eater);
    }
}
