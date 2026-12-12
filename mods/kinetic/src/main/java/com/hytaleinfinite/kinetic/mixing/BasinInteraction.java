package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.kinetic.Hands;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** "Kinetic_Basin": puts what the player holds into the basin it's used on; with nothing in hand, takes out all it holds. */
public final class BasinInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Basin";

    public static final BuilderCodec<BasinInteraction> CODEC = BuilderCodec
        .builder(BasinInteraction.class, BasinInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Puts what's held into a basin, or with nothing in hand, takes out all it holds.")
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
        List<ItemStack> taken = new ArrayList<>();
        int put = Basins.use(world, block.x, block.y, block.z, held, taken);
        Hands.swap(commandBuffer, context, entity, held, put, taken, block);
        return put > 0 || !taken.isEmpty();
    }
}
