package com.hytaleinfinite.kinetic.building;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class CladdingUse extends BlockInteraction {
    public static final BuilderCodec<CladdingUse> CODEC = BuilderCodec
        .builder(CladdingUse.class, CladdingUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Fit a building block to a frame or remove the current finish.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var actor = context.getEntity();
        if (actor == null || !actor.isValid()) return false;
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        var transform = entities.getComponent(actor, TransformComponent.getComponentType());
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (player == null || transform == null || bar == null
                || transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144) return false;
        short slot = bar.getActiveSlot();
        var hand = bar.getInventory();
        if (slot < 0 || slot >= hand.getCapacity()) return false;
        var stack = hand.getItemStack(slot);
        if (ItemStack.isEmpty(stack) ? !ItemStack.isEmpty(held)
            : !stack.equals(held) || context.getHeldItemContainer() != hand || context.getHeldItemSlot() != slot) return false;
        var motion = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        boolean crouch = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        var result = Cladding.use(world, BlockPos.pack(at.x, at.y, at.z), crouch, hand, slot);
        if (result == null) return false;
        if (context.getHeldItemContainer() == hand && context.getHeldItemSlot() == slot) context.setHeldItem(hand.getItemStack(slot));
        player.sendMessage(Message.raw(result));
        return true;
    }
}
