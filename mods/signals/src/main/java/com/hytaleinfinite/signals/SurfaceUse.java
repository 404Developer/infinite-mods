package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.system.CancellableEcsEvent;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A wire can receive a new strip even when the client cannot place a block in its occupied cell. */
public final class SurfaceUse extends BlockInteraction {
    public static final String ID = "Signals_SurfaceUse";
    private static final ThreadLocal<CancellableEcsEvent> CHECK = new ThreadLocal<>();
    public static final BuilderCodec<SurfaceUse> CODEC = BuilderCodec
        .builder(SurfaceUse.class, SurfaceUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Fits the held wire to another supported face of an existing run. Without wire in hand, "
            + "switches a wire on its own between a cross and a dot.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var actor = context.getEntity();
        if (actor == null) return false;
        return wire(held) ? apply(world, buffer, actor, block, null, held, context) : reshape(world, buffer, actor, block);
    }

    private static boolean wire(@Nullable ItemStack held) {
        return !ItemStack.isEmpty(held) && SurfacePlacement.wire(held.getItemId());
    }

    private static boolean reshape(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor, Vector3i cell) {
        Boolean dot = SurfaceWires.reshape(world, cell.x, cell.y, cell.z);
        var owner = entities.getComponent(actor, PlayerRef.getComponentType());
        if (owner != null) {
            owner.sendMessage(Message.translation("signals.surface." + (dot == null ? "line" : dot ? "dot" : "cross")));
        }
        return dot != null;
    }

    /** Use the actor's current aim and selected item, just as a block Use interaction does. */
    public static boolean use(World world, Ref<EntityStore> actor, Vector3i cell) {
        if (!world.isInThread() || actor == null || !actor.isValid()) return false;
        var entities = actor.getStore();
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        return bar != null && !wire(bar.getActiveItem()) ? reshape(world, entities, actor, cell)
            : apply(world, entities, actor, cell, null, null, null);
    }

    static void place(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> actor,
                      Vector3i cell, Direction support, ItemStack expected) {
        if (!ItemStack.isEmpty(expected)) {
            apply(world, buffer, actor, cell, support, expected, null);
        }
    }

    static boolean checking(PlaceBlockEvent event) {
        return CHECK.get() == event || com.hytaleinfinite.api.signal.WireFaces.planned(event);
    }

    /** A wrench removes just one strip. Respect break permissions without reporting the whole block gone. */
    static boolean mayPeel(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor,
                           Vector3i cell, ItemStack tool) {
        if (CHECK.get() != null) return false;
        var block = Blocks.type(world, cell.x, cell.y, cell.z);
        if (block == null) return false;
        var request = new BreakBlockEvent(world.getChunkStore(), tool, new Vector3i(cell), block);
        CHECK.set(request);
        try {
            entities.invoke(actor, request);
            return !request.isCancelled() && cell.equals(request.getTargetBlock()) && actor.isValid()
                && request.getBlockType() == block && tool.equals(request.getItemInHand());
        } finally {
            request.setCancelled(true);
            CHECK.remove();
        }
    }

    /** Redirected clicks must pass placement protections at the actual wire as well as the aimed block. */
    static boolean allowed(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor,
                           Vector3i cell, Direction support, ItemStack held) {
        if (CHECK.get() != null) return false;
        var rotation = RotationTuple.get(Blocks.rotationFacing(support.opposite()));
        var request = new PlaceBlockEvent(world.getChunkStore(), held, new Vector3i(cell), rotation);
        CHECK.set(request);
        try {
            entities.invoke(actor, request);
            return !request.isCancelled() && cell.equals(request.getTargetBlock()) && actor.isValid()
                && request.getRotation() != null && SurfaceWires.turn(request.getRotation(), Direction.DOWN) == support;
        } finally {
            CHECK.remove();
        }
    }

    private static boolean apply(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor,
                                 Vector3i cell, @Nullable Direction support, @Nullable ItemStack expected,
                                 @Nullable InteractionContext context) {
        if (!world.isInThread() || !actor.isValid() || actor.getStore().getExternalData().getWorld() != world
                || Blocks.sectionRef(world, cell.x, cell.y, cell.z) == null) {
            return false;
        }
        var owner = entities.getComponent(actor, PlayerRef.getComponentType());
        var player = entities.getComponent(actor, Player.getComponentType());
        var body = entities.getComponent(actor, TransformComponent.getComponentType());
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (owner == null || !actor.equals(owner.getReference()) || player == null || body == null || bar == null
                || entities.getComponent(actor, DeathComponent.getComponentType()) != null
                || !(body.getPosition().distanceSquared(cell.x + .5, cell.y + .5, cell.z + .5) <= 144)) {
            return false;
        }
        short slot = bar.getActiveSlot();
        ItemContainer items = bar.getInventory();
        if (slot < 0 || slot >= items.getCapacity()) {
            return false;
        }
        ItemStack held = items.getItemStack(slot);
        if (ItemStack.isEmpty(held) || !SurfacePlacement.wire(held.getItemId())
                || !ItemStack.isEmpty(expected) && !held.equals(expected)
                || context != null && context.getHeldItemContainer() != null
                    && (context.getHeldItemContainer() != items || context.getHeldItemSlot() != slot)) {
            return false;
        }
        int before = SurfaceWires.fitted(world, cell.x, cell.y, cell.z);
        if (before == 0) return false;
        if (support == null) {
            var hit = BlockHit.of(world, entities, actor, cell);
            if (!SurfacePlacement.hasContact(hit)) return false;
            support = SurfacePlacement.turn(world, cell, before, hit);
        }
        if (support == null || (before & SurfaceWires.bit(support)) != 0
                || !SurfaceWires.canFit(world, cell, support)) {
            owner.sendMessage(Message.translation("signals.surface.support"));
            return false;
        }
        var part = BlockEntities.get(SignalPart.type, world, cell.x, cell.y, cell.z);
        if (part == null || !allowed(world, entities, actor, cell, support, held)
                || part != BlockEntities.get(SignalPart.type, world, cell.x, cell.y, cell.z)
                || before != SurfaceWires.fitted(world, cell.x, cell.y, cell.z)
                || bar.getActiveSlot() != slot || bar.getInventory() != items || !held.equals(items.getItemStack(slot))) {
            return false;
        }
        var stock = new Hand(bar, items, slot, held);
        boolean creative = player.getGameMode() == GameMode.Creative;
        String result = SurfacePlacement.against(world, cell, support, held.getItemId(), stock, creative);
        if (context != null && context.getHeldItemContainer() == items && context.getHeldItemSlot() == slot) {
            context.setHeldItem(items.getItemStack(slot));
        }
        Blocks.resend(world, cell.x, cell.y, cell.z);
        if ("add".equals(result)) {
            LeverInteraction.sound(world, cell.x, cell.y, cell.z, "Press");
            return true;
        }
        owner.sendMessage(Message.translation("signals.surface." + result));
        return false;
    }

    /** Draw only from the selected stack. A synchronous placement failure can return that same item. */
    private record Hand(InventoryComponent.Hotbar bar, ItemContainer items, short slot, ItemStack held) implements ItemPort {
        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> accepts, boolean simulate) {
            if (max < 1 || bar.getActiveSlot() != slot || bar.getInventory() != items
                    || !held.equals(items.getItemStack(slot)) || !accepts.test(held)) {
                return null;
            }
            return simulate || items.removeItemStackFromSlot(slot, held, 1, true, true).succeeded()
                ? held.withQuantity(1) : null;
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (!ItemStack.isEmpty(stack) && stack.getQuantity() == 1
                    && items.canAddItemStackToSlot(slot, stack, false, true)) {
                if (simulate) {
                    return 1;
                }
                var refund = items.addItemStackToSlot(slot, stack, false, true);
                if (refund.succeeded() && ItemStack.isEmpty(refund.getRemainder())) {
                    return 1;
                }
            }
            return ContainerPort.of(items).insert(stack, simulate);
        }
    }
}
