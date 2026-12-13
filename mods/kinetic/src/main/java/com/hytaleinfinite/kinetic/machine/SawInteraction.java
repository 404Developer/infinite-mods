package com.hytaleinfinite.kinetic.machine;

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

/** Feed a single item to an upright saw, or clear its table with an empty hand. */
public final class SawInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Mechanical_Saw";

    public static final BuilderCodec<SawInteraction> CODEC = BuilderCodec
        .builder(SawInteraction.class, SawInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Feeds one item to a table saw or clears the table.")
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
        List<ItemStack> taken = new ArrayList<>();
        int put = Saws.use(world, block, held, taken);
        Hands.swap(commandBuffer, context, entity, held, put, taken, block);
        return put > 0 || !taken.isEmpty();
    }
}
