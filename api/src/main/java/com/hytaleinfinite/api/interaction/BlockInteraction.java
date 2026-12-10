package com.hytaleinfinite.api.interaction;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Something a player does to a block, as by using it. Extend it for an interaction of your own,
 * whose codec has {@link SimpleBlockInteraction#CODEC} as its parent.
 *
 * <p>It spares a mod two things. The game's own class changes its shape as the game is updated, and
 * this one is all that has to follow. And an error in the game's own takes the player out of the
 * world; in this one it's logged, and nothing else happens.
 */
public abstract class BlockInteraction extends SimpleBlockInteraction {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /**
     * Does it, on the world's thread, and returns whether anything came of it. Only for a block of
     * the world itself: not for one of a grid of blocks that moves about in it.
     *
     * @param held what the player has in hand, if anything
     * @param block where the block is
     */
    protected abstract boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    );

    @Override
    protected final void interactWithBlock(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionType type,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull ChunkGrid grid,
        @Nonnull Vector3i block,
        @Nonnull CooldownHandler cooldownHandler
    ) {
        boolean done = false;
        if (grid.isMainChunkGrid()) {
            try {
                done = interact(world, commandBuffer, context, held, block);
            } catch (RuntimeException | LinkageError e) {
                LOGGER.atSevere().withCause(e).log("%s failed at %s, %s, %s", getClass().getSimpleName(), block.x, block.y, block.z);
            }
        }
        context.getState().state = done ? InteractionState.Finished : InteractionState.Failed;
    }

    @Override
    protected final void simulateInteractWithBlock(
        @Nonnull InteractionType type,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull World world,
        @Nonnull ChunkGrid grid,
        @Nonnull Vector3i block
    ) {}
}
