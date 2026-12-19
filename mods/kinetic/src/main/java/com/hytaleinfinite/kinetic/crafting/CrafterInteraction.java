package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ItemSoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.Hands;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Fill one face, take back what it holds, or reserve an empty space. */
public final class CrafterInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_UseCrafter";
    public static final BuilderCodec<CrafterInteraction> CODEC = BuilderCodec
        .builder(CrafterInteraction.class, CrafterInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Use a single square on a mechanical crafting wall.").build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        var entity = context.getEntity();
        MechanicalCrafter face = MechanicalCrafter.at(world, block.x, block.y, block.z);
        if (entity == null || face == null) {
            return false;
        }
        var motion = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
        if (motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching) {
            var teacher = commandBuffer.getComponent(entity, Player.getComponentType());
            return (ItemStack.isEmpty(held) || Hands.holding(context, held))
                && MechanicalCrafters.select(world, block.x, block.y, block.z, held,
                    teacher == null ? java.util.Set.of() : teacher.getPlayerConfigData().getKnownRecipes());
        }
        if (face.item() != null && (ItemStack.isEmpty(held) || face.insert(held, true) == 0)) {
            ItemStack taken = MechanicalCrafters.take(world, block.x, block.y, block.z);
            if (taken == null) {
                return false;
            }
            Hands.swap(commandBuffer, context, entity, held, 0, List.of(taken), block);
            return true;
        }
        if (ItemStack.isEmpty(held)) {
            return MechanicalCrafters.cover(world, block.x, block.y, block.z);
        }
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (hand == null || slot < 0) {
            return false;
        }
        ItemStack actual = hand.getItemStack(slot);
        if (ItemStack.isEmpty(actual) || !actual.getItemId().equals(held.getItemId())) return false;
        int supplied = face.insert(actual, false);
        if (supplied <= 0) {
            return false;
        }
        Player player = commandBuffer.getComponent(entity, Player.getComponentType());
        if (player == null || player.getGameMode() != GameMode.Creative) {
            if (!hand.removeItemStackFromSlot(slot, supplied).succeeded()) {
                face.undoInsertion(supplied);
                return false;
            }
            context.setHeldItem(hand.getItemStack(slot));
        }
        BlockEntities.markChanged(world, block.x, block.y, block.z);
        SoundUtil.playItemSoundEvent(entity, commandBuffer.getStore(), actual.getItem(), ItemSoundEvent.Drop);
        return true;
    }
}
