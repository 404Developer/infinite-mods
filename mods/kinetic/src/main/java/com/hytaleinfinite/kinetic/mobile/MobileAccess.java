package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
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
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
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
        MovingUse.setup(plugin);
        BlockScreen.register(MobileWorkshop.CHEST, CargoPage::open);
        plugin.getCodecRegistry(Interaction.CODEC).register("Kinetic_Mobile_Access", MobileAccess.class, CODEC);
    }

    /** Use one real measure at a placed vessel or a validated tank on a moving wagon. */
    public static boolean useTank(CommandBuffer<EntityStore> buffer, InteractionContext context, MobileHold hold) {
        var actor = context.getEntity();
        var valve = hold.fluidPort(null);
        if (actor == null || !actor.isValid() || valve == null) return false;
        var player = buffer.getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !actor.equals(player.getReference())) return false;
        var held = context.getHeldItem();
        if (ItemStack.isEmpty(held) || !LiquidMeasure.empty(held) && LiquidMeasure.drain(held) == null) {
            player.sendMessage(Message.translation("kinetic.mobile.canister"));
            return false;
        }
        var hand = context.getHeldItemContainer();
        var slot = context.getHeldItemSlot();
        if (hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) return false;
        var inventory = InventoryComponent.getCombined(buffer, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        if (!FluidContainers.exchange(valve, hand, slot, held, inventory)) {
            player.sendMessage(Message.translation("kinetic.tank.blocked"));
            return false;
        }
        context.setHeldItem(hand.getItemStack(slot));
        return true;
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        return MovingUse.allowBlock(buffer, context, block) && use(world, buffer, context, block);
    }

    public static boolean use(World world, CommandBuffer<EntityStore> buffer, InteractionContext context, Vector3i block) {
        var held = context.getHeldItem();
        var entity = context.getEntity();
        var hold = MobileHold.at(world, block.x, block.y, block.z);
        if (entity == null || hold == null || hold.retired || hold.inTransit) {
            return false;
        }
        var ref = buffer.getComponent(entity, PlayerRef.getComponentType());
        var player = buffer.getComponent(entity, Player.getComponentType());
        var transform = buffer.getComponent(entity, TransformComponent.getComponentType());
        if (ref == null || player == null || transform == null
            || !MovingUse.near(world, BlockPos.pack(block.x, block.y, block.z), transform.getPosition())) {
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
            if (!useTank(buffer, context, hold)) return true;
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
