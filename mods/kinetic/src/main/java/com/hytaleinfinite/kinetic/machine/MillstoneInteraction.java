package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.kinetic.Hands;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Kinetic_Millstone": puts what the player holds into the millstone it's used on, if it's
 * something to grind; otherwise gives them what the millstone has ground, or if that's nothing,
 * what it hasn't yet.
 */
public final class MillstoneInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Millstone";

    public static final BuilderCodec<MillstoneInteraction> CODEC = BuilderCodec
        .builder(MillstoneInteraction.class, MillstoneInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Puts what's held into a millstone, or takes out what it has ground.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        return use(world, commandBuffer, context, held, block);
    }

    /** Does what this interaction does. Returns whether anything came of it. */
    public static boolean use(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        Ref<EntityStore> entity = context.getEntity();
        if (entity == null) {
            return false;
        }
        var container = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (!ItemStack.isEmpty(held) && (container == null || slot < 0 || slot >= container.getCapacity()
                || !held.equals(container.getItemStack(slot)))) return false;
        var movement = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching) {
            if (!Millstones.filter(world, block.x, block.y, block.z, held)) return false;
            var player = commandBuffer.getComponent(entity, PlayerRef.getComponentType());
            if (player != null) player.sendMessage(Message.translation(ItemStack.isEmpty(held)
                ? "kinetic.production.feedClear" : "kinetic.production.feedSet"));
            return true;
        }
        List<ItemStack> taken = new ArrayList<>();
        int put = Millstones.use(world, block.x, block.y, block.z, held, taken);
        Hands.swap(commandBuffer, context, entity, held, put, taken, block);
        return put > 0 || !taken.isEmpty();
    }
}
