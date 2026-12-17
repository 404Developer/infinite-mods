package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.Hands;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A quick transfer or a live view of the current chest when crouched. */
public final class MobileAccess extends BlockInteraction {
    private static final BuilderCodec<MobileAccess> CODEC = BuilderCodec
        .builder(MobileAccess.class, MobileAccess::new, SimpleBlockInteraction.CODEC)
        .documentation("Load or empty a mounted chest or vessel.").build();

    static void register(JavaPlugin plugin) {
        BlockScreen.register(MobileWorkshop.CHEST, CargoPage::open);
        plugin.getCodecRegistry(Interaction.CODEC).register("Kinetic_Mobile_Access", MobileAccess.class, CODEC);
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        var hold = MobileHold.at(world, block.x, block.y, block.z);
        if (entity == null || hold == null || hold.retired || hold.inTransit) {
            return false;
        }
        var ref = buffer.getComponent(entity, PlayerRef.getComponentType());
        var player = buffer.getComponent(entity, Player.getComponentType());
        var transform = buffer.getComponent(entity, TransformComponent.getComponentType());
        if (ref == null || player == null || transform == null
            || transform.getPosition().distanceSquared(block.x + .5, block.y + .5, block.z + .5) > 144) {
            return false;
        }
        var movement = buffer.getComponent(entity, MovementStatesComponent.getComponentType());
        if (!hold.tank && movement != null && movement.getMovementStates().crouching)
            return BlockScreen.open(MobileWorkshop.CHEST, entity, buffer.getStore(), world, block);
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        boolean empty = ItemStack.isEmpty(held);
        if (!empty && (hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot)))) {
            return false;
        }
        if (hold.tank) {
            boolean drawing = FluidContainers.empty(held);
            String id = drawing ? hold.fluid() : FluidContainers.fluid(held);
            int n = FluidContainers.VOLUME;
            if (!drawing && id.isEmpty()) {
                ref.sendMessage(Message.translation("kinetic.mobile.canister"));
                return true;
            }
            ItemStack output = drawing ? FluidContainers.fill(held, id) : FluidContainers.drain(held);
            if (output == null || (drawing ? hold.liquid.extract(id, n, true) : hold.liquid.insert(id, n, true)) != n) {
                ref.sendMessage(Message.translation("kinetic.mobile.incompatible"));
                return true;
            }
            // A transfer always spends one real canister. A single one changes in place even
            // in a completely full inventory, preserving its hotbar position.
            boolean single = held.getQuantity() == 1;
            if (single ? !hand.replaceItemStackInSlot(slot, held, output).succeeded()
                : !hand.removeItemStackFromSlot(slot, 1).succeeded()) {
                return false;
            }
            context.setHeldItem(hand.getItemStack(slot));
            if (drawing) {
                hold.liquid.extract(id, n, false);
            } else {
                hold.liquid.insert(id, n, false);
            }
            if (!single) {
                Hands.swap(buffer, context, entity, held, 0, List.of(output), block);
            }
        } else if (empty) {
            var stack = ContainerPort.of(hold.items).extract(Integer.MAX_VALUE, s -> true, false);
            if (ItemStack.isEmpty(stack)) {
                ref.sendMessage(Message.translation("kinetic.mobile.empty"));
                return true;
            }
            Hands.swap(buffer, context, entity, null, 0, List.of(stack), block);
        } else {
            var box = ContainerPort.of(hold.items);
            int sent = Containers.move(hand, slot, box, held.getQuantity());
            if (sent == 0) {
                ref.sendMessage(Message.translation("kinetic.mobile.full"));
                return true;
            }
            context.setHeldItem(hand.getItemStack(slot));
        }
        BlockEntities.markChanged(world, block.x, block.y, block.z);
        return true;
    }
}
