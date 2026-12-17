package com.hytaleinfinite.kinetic.steam;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The register is independent of the tuning slide and the incoming signal. */
public final class WhistleUse extends BlockInteraction {
    public static final BuilderCodec<WhistleUse> CODEC = BuilderCodec
        .builder(WhistleUse.class, WhistleUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Choose a steam whistle register.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        if (entity == null) return false;
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (transform == null || transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144) return false;
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        if (player == null) return false;
        var motion = entities.getComponent(entity, MovementStatesComponent.getComponentType());
        var states = motion == null ? null : motion.getMovementStates();
        String change = SteamPower.changeRegister(world, at.x, at.y, at.z, states != null && states.crouching);
        if (change == null) return false;
        player.sendMessage(Message.raw(change));
        return true;
    }
}
