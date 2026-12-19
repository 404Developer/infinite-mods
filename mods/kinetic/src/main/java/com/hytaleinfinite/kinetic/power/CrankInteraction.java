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

    private static boolean back(CommandBuffer<EntityStore> entities, Ref<EntityStore> actor) {
        var movement = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        return movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
    }

    private static void recordTurn(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, boolean back) {
        var actor = entities.getComponent(entity, PlayerRef.getComponentType());
        if (actor == null) return;
        MilestoneTracker.action(actor, Action.CRANK);
        if (back) MilestoneTracker.action(actor, Action.REVERSE);
    }

    public static boolean mounted(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor, HandCrank crank) {
        var player = entities.getComponent(actor, Player.getComponentType());
        boolean back = back(entities, actor);
        if (player == null || !HandCranks.turnMounted(world, crank, back, player.getGameMode() == GameMode.Creative,
                entities.getComponent(actor, EntityStatMap.getComponentType()))) return false;
        recordTurn(entities, actor, back);
        return true;
    }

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
            back = back(commandBuffer, entity);
            var player = commandBuffer.getComponent(entity, Player.getComponentType());
            if (player != null) {
                boolean turned = player.getGameMode() == GameMode.Creative
                    ? HandCranks.turn(world, block.x, block.y, block.z, back)
                    : HandCranks.turnByHand(world, block.x, block.y, block.z, back,
                        commandBuffer.getComponent(entity, EntityStatMap.getComponentType()));
                if (turned) recordTurn(commandBuffer, entity, back);
                return turned;
            }
        }
        return HandCranks.turn(world, block.x, block.y, block.z, back);
    }
}
