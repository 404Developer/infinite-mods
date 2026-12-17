package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.kinetic.Hands;
import com.hytaleinfinite.kinetic.gadgets.BeltTools;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** "Kinetic_Belt_Use": puts what a player holds on a belt, or gives them what's on it there if they hold nothing. */
public final class BeltUseInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Belt_Use";

    public static final BuilderCodec<BeltUseInteraction> CODEC = BuilderCodec
        .builder(BeltUseInteraction.class, BeltUseInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Puts what's held on a belt, or with nothing in hand takes what's there.")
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
        var player = commandBuffer.getComponent(entity, PlayerRef.getComponentType());
        if (player != null && !ItemStack.isEmpty(held) && BeltTools.decorate(world, player, block, held)) return true;
        List<ItemStack> taken = new ArrayList<>();
        int put = Belts.use(world, block.x, block.y, block.z, held, taken);
        Hands.swap(commandBuffer, context, entity, held, put, taken, block);
        return put > 0 || !taken.isEmpty();
    }
}
