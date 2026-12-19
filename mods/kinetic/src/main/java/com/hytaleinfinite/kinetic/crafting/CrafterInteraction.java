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
import com.hytaleinfinite.api.world.BlockPos;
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
        var face = MechanicalCrafter.at(world, block.x, block.y, block.z);
        if (face == null || !use(world, face, MechanicalCrafters.outlet(world, block.x, block.y, block.z, face),
                commandBuffer, context, held, block)) return false;
        BlockEntities.markChanged(world, block.x, block.y, block.z);
        return true;
    }

    /** The caller checks reach and ownership, then saves the world block or its carrier. */
    public static boolean use(World world, MechanicalCrafter face, boolean outlet, CommandBuffer<EntityStore> commandBuffer,
                              InteractionContext context, @Nullable ItemStack held, Vector3i block) {
        var entity = context.getEntity();
        if (entity == null || !ItemStack.isEmpty(held) && !Hands.holding(context, held)) return false;
        var motion = commandBuffer.getComponent(entity, MovementStatesComponent.getComponentType());
        if (motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching) {
            var teacher = commandBuffer.getComponent(entity, Player.getComponentType());
            if (!outlet || !MechanicalCrafters.select(face, held,
                    teacher == null ? java.util.Set.of() : teacher.getPlayerConfigData().getKnownRecipes())) return false;
            MechanicalCrafters.sound(world, BlockPos.pack(block.x, block.y, block.z), "SFX_Kinetic_Shift");
            return true;
        }
        if (face.item() != null && (ItemStack.isEmpty(held) || face.insert(held, true) == 0)) {
            ItemStack taken = face.take();
            if (taken == null) return false;
            Hands.swap(commandBuffer, context, entity, held, 0, List.of(taken), block);
            return true;
        }
        if (ItemStack.isEmpty(held)) {
            if (!face.toggleCover()) return false;
            MechanicalCrafters.sound(world, BlockPos.pack(block.x, block.y, block.z), "SFX_Kinetic_Engage");
            return true;
        }
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        int supplied = face.insert(held, false);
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
        SoundUtil.playItemSoundEvent(entity, commandBuffer.getStore(), held.getItem(), ItemSoundEvent.Drop);
        return true;
    }
}
