package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Kinetic_Crank": turns the hand crank it's used on. A block's Use repeats it while the key is
 * held, after the cooldown its JSON gives; crouching turns the crank the other way.
 */
public final class CrankInteraction extends SimpleBlockInteraction {
    public static final String ID = "Kinetic_Crank";

    public static final BuilderCodec<CrankInteraction> CODEC = BuilderCodec
        .builder(CrankInteraction.class, CrankInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Turns a hand crank. Repeats while Use is held; crouch to turn it the other way.")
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
        boolean back = false;
        Ref<EntityStore> entity = context.getEntity();
        if (entity != null) {
            MovementStatesComponent movement = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
            back = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
        }
        boolean turned = HandCranks.turn(world, target.x, target.y, target.z, back);
        context.getState().state = turned ? InteractionState.Finished : InteractionState.Failed;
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
