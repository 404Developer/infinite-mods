package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.kinetic.journal.MilestoneTracker;
import com.hytaleinfinite.kinetic.journal.Milestones.Action;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Kinetic_Crank": turns the hand crank it's used on. A block's Use repeats it while the key is
 * held, after the cooldown its JSON gives; crouching turns the crank the other way.
 */
public final class CrankInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Crank";

    public static final BuilderCodec<CrankInteraction> CODEC = BuilderCodec
        .builder(CrankInteraction.class, CrankInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Turns a hand crank. Repeats while Use is held; crouch to turn it the other way.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        boolean back = false;
        Ref<EntityStore> entity = context.getEntity();
        if (entity != null) {
            MovementStatesComponent movement = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
            back = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
            var player = commandBuffer.getComponent(entity, Player.getComponentType());
            if (player != null) {
                boolean turned = player.getGameMode() == GameMode.Creative
                    ? HandCranks.turn(world, block.x, block.y, block.z, back)
                    : HandCranks.turnByHand(world, block.x, block.y, block.z, back,
                        commandBuffer.getComponent(entity, EntityStatMap.getComponentType()));
                var actor = commandBuffer.getComponent(entity, PlayerRef.getComponentType());
                if (turned && actor != null) {
                    MilestoneTracker.action(actor, Action.CRANK);
                    if (back) MilestoneTracker.action(actor, Action.REVERSE);
                }
                return turned;
            }
        }
        return HandCranks.turn(world, block.x, block.y, block.z, back);
    }
}
