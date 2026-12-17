package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One press of Use gives the handle one turn. */
public final class ValveInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_TurnValve";
    public static final BuilderCodec<ValveInteraction> CODEC = BuilderCodec
        .builder(ValveInteraction.class, ValveInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Turn a valve handle by its set angle. Crouch to reverse.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        if (!ItemStack.isEmpty(held) && held.getItemId().startsWith("Cloth_Block_Wool_"))
            return Gadgets.decorate(world, commandBuffer, context, held, block);
        var player = context.getEntity();
        var motion = player == null ? null : commandBuffer.getComponent(player, MovementStatesComponent.getComponentType());
        boolean reverse = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        return ValveHandle.turn(world, block.x, block.y, block.z, reverse);
    }
}
