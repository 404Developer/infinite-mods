package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One confirmed use, with the target and operator read on the server. */
public final class ElevatorInteraction extends BlockInteraction {
    static final String ID = "Kinetic_UseElevator";
    static final BuilderCodec<ElevatorInteraction> CODEC = BuilderCodec
        .builder(ElevatorInteraction.class, ElevatorInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Call a lift, dispatch or release the cabin, or set the emergency brake.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var actor = context.getEntity();
        if (actor == null || !actor.isValid()) {
            return false;
        }
        PlayerRef player = buffer.getComponent(actor, PlayerRef.getComponentType());
        var transform = buffer.getComponent(actor, TransformComponent.getComponentType());
        if (player == null || transform == null || transform.getPosition().distanceSquared(block.x + .5, block.y + .5, block.z + .5) > 64) {
            return false;
        }
        if (!ItemStack.isEmpty(held) && RailDispatch.TIMETABLE.equals(held.getItemId())
            && Elevators.CONTACT.equals(Elevators.id(world, BlockPos.pack(block.x, block.y, block.z)))) {
            return BlockScreen.open(LandingPage.ID, actor, buffer.getStore(), world, block);
        }
        var motion = buffer.getComponent(actor, MovementStatesComponent.getComponentType());
        boolean crouch = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        var result = Elevators.use(world, block.x, block.y, block.z, crouch);
        if (result == null) {
            return false;
        }
        player.sendMessage(result);
        return true;
    }
}
