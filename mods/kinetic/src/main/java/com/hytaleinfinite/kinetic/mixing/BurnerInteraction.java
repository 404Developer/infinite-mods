package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.kinetic.Hands;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** "Kinetic_Burner": feeds the burner it's used on one of what the player holds, if it burns. */
public final class BurnerInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Burner";

    public static final BuilderCodec<BurnerInteraction> CODEC = BuilderCodec
        .builder(BurnerInteraction.class, BurnerInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Feeds a burner one of what's held, if it burns.")
        .build();

    @Override
    protected boolean interact(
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
        if (EmberCage.at(world, block.x, block.y, block.z)) {
            if (!ItemStack.isEmpty(held) && !Hands.holding(context, held)) return false;
            if (!EmberCage.light(world, block.x, block.y, block.z, held)) return false;
            if (!ItemStack.isEmpty(held)) Hands.swap(commandBuffer, context, entity, held, 1, List.of(), block);
            return true;
        }
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (ItemStack.isEmpty(held) || hand == null || slot < 0 || slot >= hand.getCapacity()
                || !held.equals(hand.getItemStack(slot))) return false;
        if (Burners.decorate(world, block.x, block.y, block.z, held)) return true;
        if (Burners.creativeHeat(world, block.x, block.y, block.z,
            commandBuffer.getComponent(entity, Player.getComponentType()), held)) return true;
        int put = Burners.use(world, block.x, block.y, block.z, held);
        Hands.swap(commandBuffer, context, entity, held, put, List.of(), block);
        return put > 0;
    }
}
