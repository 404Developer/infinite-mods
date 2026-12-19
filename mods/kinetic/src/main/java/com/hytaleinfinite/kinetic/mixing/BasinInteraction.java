package com.hytaleinfinite.kinetic.mixing;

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
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.Hands;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Transfer items or a canister of liquid. Crouch to select a product by example. */
public final class BasinInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Basin";

    public static final BuilderCodec<BasinInteraction> CODEC = BuilderCodec
        .builder(BasinInteraction.class, BasinInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Transfers items or liquid, or sets the product filter when crouching.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        var machine = Basins.at(world, block.x, block.y, block.z);
        if (machine == null || !use(machine, commandBuffer, context, held, block)) return false;
        BlockEntities.markChanged(world, block.x, block.y, block.z);
        return true;
    }

    public static boolean use(Basin machine, CommandBuffer<EntityStore> commandBuffer, InteractionContext context,
                              @Nullable ItemStack held, Vector3i block) {
        Ref<EntityStore> entity = context.getEntity();
        if (entity == null || !ItemStack.isEmpty(held) && !Hands.holding(context, held)) return false;
        var movement = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        if (states != null && states.crouching) {
            if (!machine.filter(held)) {
                return false;
            }
            PlayerRef player = commandBuffer.getComponent(entity, PlayerRef.getComponentType());
            if (player != null) {
                player.sendMessage(Message.raw(ItemStack.isEmpty(held) ? "Basin product filter cleared"
                    : "Basin product filter · " + Format.name(held.getItem(), player.getLanguage())));
            }
            return true;
        }
        List<ItemStack> taken = new ArrayList<>();
        int put = Basins.use(machine, held, taken);
        Hands.swap(commandBuffer, context, entity, held, put, taken, block);
        return put > 0 || !taken.isEmpty();
    }
}
