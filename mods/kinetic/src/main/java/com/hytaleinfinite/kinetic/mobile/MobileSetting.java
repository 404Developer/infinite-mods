package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A fresh press applies to the head at the player's current target, never a remembered carriage. */
public final class MobileSetting extends BlockInteraction {
    private static final BuilderCodec<MobileSetting> CODEC = BuilderCodec
        .builder(MobileSetting.class, MobileSetting::new, SimpleBlockInteraction.CODEC)
        .documentation("Choose the work, supply or reach of a stationary work head.").build();

    static void register(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("Kinetic_Mobile_Setting", MobileSetting.class, CODEC);
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        if (entity == null) return false;
        var player = buffer.getComponent(entity, PlayerRef.getComponentType());
        var at = buffer.getComponent(entity, TransformComponent.getComponentType());
        if (player == null || at == null
            || !(at.getPosition().distanceSquared(block.x + .5, block.y + .5, block.z + .5) <= 100)) return false;
        if (!ItemStack.isEmpty(held)) {
            var hand = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            if (hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) {
                return false;
            }
        }
        var state = buffer.getComponent(entity, MovementStatesComponent.getComponentType());
        boolean crouch = state != null && state.getMovementStates() != null && state.getMovementStates().crouching;
        Message result = MobileWorkshop.configure(world, block.x, block.y, block.z, held, crouch, player);
        if (result == null) return false;
        player.sendMessage(result);
        return true;
    }
}
