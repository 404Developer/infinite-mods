package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ItemSoundEvent;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.Hands;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Load as much of the selected stack as fits. An empty hand removes the current load. */
public final class DeployerInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_UseDeployer";
    public static final BuilderCodec<DeployerInteraction> CODEC = BuilderCodec
        .builder(DeployerInteraction.class, DeployerInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Supplies or empties a Deployer.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        return use(world, buffer, context, held, block);
    }

    public static boolean use(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        Deployer arm = Deployer.at(world, block.x, block.y, block.z);
        if (arm == null || entity == null) {
            return false;
        }
        var movement = buffer.getComponent(entity, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching) {
            if (!Deployers.filter(world, block.x, block.y, block.z, held)) return false;
            var player = buffer.getComponent(entity, PlayerRef.getComponentType());
            if (player != null) player.sendMessage(Message.translation(ItemStack.isEmpty(held)
                ? "kinetic.production.feedClear" : "kinetic.production.feedSet"));
            return true;
        }
        if (ItemStack.isEmpty(held)) {
            ItemStack taken = arm.take();
            if (taken == null) {
                return false;
            }
            Hands.swap(buffer, context, entity, held, 0, List.of(taken), block);
        } else {
            var container = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            // The player's hand and the machine may both have changed since the interaction was sent.
            ItemStack actual = container == null || slot < 0 || slot >= container.getCapacity() ? null : container.getItemStack(slot);
            if (!held.equals(actual)) {
                return false;
            }
            int count = arm.insert(actual, true);
            if (count == 0) {
                return false;
            }
            Player player = buffer.getComponent(entity, Player.getComponentType());
            boolean creative = player != null && player.getGameMode() == GameMode.Creative;
            if (!creative) {
                if (!container.removeItemStackFromSlot(slot, count).succeeded()) {
                    return false;
                }
                context.setHeldItem(container.getItemStack(slot));
            }
            int added = arm.insert(actual.withQuantity(count), false);
            if (!creative && added < count) {
                Hands.swap(buffer, context, entity, held, 0, List.of(actual.withQuantity(count - added)), block);
            }
            SoundUtil.playItemSoundEvent(entity, buffer.getStore(), actual.getItem(), ItemSoundEvent.Drop);
        }
        BlockEntities.markChanged(world, block.x, block.y, block.z);
        return true;
    }
}
