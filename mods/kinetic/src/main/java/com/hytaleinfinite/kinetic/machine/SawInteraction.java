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
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.Hands;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Standing handles the load. Crouching handles the filter without spending a sample. */
public final class SawInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Mechanical_Saw";

    public static final BuilderCodec<SawInteraction> CODEC = BuilderCodec
        .builder(SawInteraction.class, SawInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Feed or take one load. Crouch to set or clear the desired product.")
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
        PlayerRef player = commandBuffer.getComponent(entity, PlayerRef.getComponentType());
        if (Drills.front(world, block.x, block.y, block.z) != Direction.UP) {
            if (player != null) {
                player.sendMessage(Message.translation("kinetic.saw.tableOnly"));
            }
            return false;
        }
        // A second use may arrive after the stack has already left the selected slot.
        if (!ItemStack.isEmpty(held)) {
            var hand = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            if (hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) {
                return false;
            }
        }
        var motion = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
        if (motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching) {
            boolean accepted = Saws.filter(world, block, held);
            if (player != null) {
                if (!accepted) {
                    player.sendMessage(Message.translation("kinetic.saw.filterInvalid"));
                } else if (ItemStack.isEmpty(held)) {
                    player.sendMessage(Message.translation("kinetic.saw.filterCleared"));
                } else if (RoutingTools.card(held)) {
                    player.sendMessage(Message.raw("Saw products · "
                        + HandlingFilter.read(held).describe()));
                } else {
                    player.sendMessage(Message.translation("kinetic.saw.filterSet")
                        .param("product", Format.name(held.getItem(), player.getLanguage())));
                }
            }
            return accepted;
        }
        List<ItemStack> taken = new ArrayList<>();
        int put = Saws.use(world, block, held, taken);
        Hands.swap(commandBuffer, context, entity, held, put, taken, block);
        return put > 0 || !taken.isEmpty();
    }
}
