package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Explicit hand transfers always exchange actual items, including in Creative. */
public final class StorageUse extends BlockInteraction {
    public static final String ID = "CircuitryStorageUse";
    public static final BuilderCodec<StorageUse> CODEC = BuilderCodec
        .builder(StorageUse.class, StorageUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Inspect a tank, exchange a canister, open a case or transfer a stack.").build();

    static boolean crouching(ComponentAccessor<EntityStore> entities, Ref<EntityStore> ref) {
        var movement = entities.getComponent(ref, MovementStatesComponent.getComponentType());
        return movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
    }

    @Nullable
    static PlayerRef nearby(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> ref, Vector3i pos) {
        if (!world.isInThread() || ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world
                || Blocks.sectionRef(world, pos.x, pos.y, pos.z) == null) return null;
        var body = entities.getComponent(ref, TransformComponent.getComponentType());
        if (body == null || body.getPosition().distanceSquared(pos.x + .5, pos.y + .5, pos.z + .5) > 144) return null;
        return entities.getComponent(ref, PlayerRef.getComponentType());
    }

    record Hand(ItemContainer items, short slot, ItemStack held) {
        @Nullable
        static Hand active(ComponentAccessor<EntityStore> entities, Ref<EntityStore> entity,
                           @Nullable InteractionContext context) {
            var bar = entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
            if (bar == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) {
                return null;
            }
            short slot = bar.getActiveSlot();
            var items = bar.getInventory();
            var held = items.getItemStack(slot);
            if (context != null && (ItemStack.isEmpty(held) ? !ItemStack.isEmpty(context.getHeldItem())
                    : context.getHeldItemContainer() != items || context.getHeldItemSlot() != slot
                    || !held.equals(context.getHeldItem()))) return null;
            return new Hand(items, slot, held);
        }

        void refresh(@Nullable InteractionContext context) {
            if (context != null && context.getHeldItemContainer() == items && context.getHeldItemSlot() == slot) {
                context.setHeldItem(items.getItemStack(slot));
            }
        }
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var ref = context.getEntity();
        return ref != null && use(world, entities, ref, block, crouching(entities, ref), context);
    }

    public static boolean use(World world, Ref<EntityStore> ref, Vector3i block, boolean crouch) {
        return use(world, ref.getStore(), ref, block, crouch, null);
    }

    private static boolean use(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> ref,
                               Vector3i pos, boolean crouch, @Nullable InteractionContext context) {
        PlayerRef player = nearby(world, entities, ref, pos);
        if (player == null) return false;
        var unit = IndustrialStorage.at(world, pos.x, pos.y, pos.z);
        if (unit == null) return false;
        if (unit instanceof CarryCase) {
            return BlockScreen.open(CarryCase.ITEM, ref, ref.getStore(), world, pos);
        }
        Hand hand = Hand.active(entities, ref, context);
        if (hand == null) return false;
        ItemStack held = hand.held;
        if (unit instanceof PortableTank tank) {
            if (!FluidContainers.empty(held) && FluidContainers.fluid(held).isEmpty()) {
                player.sendMessage(Message.raw(tank.describe()));
                return true;
            }
            var inventory = InventoryComponent.getCombined(entities, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            if (!exchange(tank, hand, inventory)) {
                player.sendMessage(Message.translation("circuitry.storage.blocked"));
                player.sendMessage(Message.raw(tank.describe()));
                return false;
            }
        } else if (unit instanceof BulkStore store) {
            if (crouch) {
                if (!store.toggleLock(held)) {
                    player.sendMessage(Message.translation("circuitry.storage.lockEmpty"));
                    return false;
                }
            } else if (ItemStack.isEmpty(held)) {
                if (!withdraw(store.hatch, hand)) {
                    player.sendMessage(Message.raw(store.describe()));
                    return false;
                }
            } else if (!StorageBlock.packable(held)) {
                player.sendMessage(Message.translation("circuitry.storage.nest"));
                return false;
            } else if (Containers.move(hand.items, hand.slot, store.hatch, held.getQuantity()) == 0) {
                player.sendMessage(Message.translation("circuitry.storage.full"));
                player.sendMessage(Message.raw(store.describe()));
                return false;
            }
        }
        hand.refresh(context);
        changed(world, pos, unit instanceof PortableTank);
        player.sendMessage(Message.raw(unit.describe()));
        return true;
    }

    private static boolean withdraw(ItemPort hatch, Hand hand) {
        var stack = hatch.extract(Integer.MAX_VALUE, any -> true, true);
        if (stack == null) return false;
        var added = hand.items.addItemStackToSlot(hand.slot, stack, true, true);
        if (!added.succeeded()) return false;
        var left = added.getRemainder();
        int moved = stack.getQuantity() - (ItemStack.isEmpty(left) ? 0 : left.getQuantity());
        return moved > 0 && hatch.extract(moved, any -> true, false) != null;
    }

    /** Reserve space for the return before opening the valve. One canister must transfer in full. */
    static boolean exchange(PortableTank tank, Hand hand, ItemContainer inventory) {
        boolean drain = FluidContainers.empty(hand.held);
        String id = drain ? tank.fluid() : FluidContainers.fluid(hand.held);
        int volume = FluidContainers.VOLUME;
        if (id.isEmpty() || (drain ? tank.extract(id, volume, true) : tank.insert(id, volume, true)) != volume) {
            return false;
        }
        var result = drain ? FluidContainers.fill(hand.held, id) : FluidContainers.drain(hand.held);
        if (result == null || !hand.held.equals(hand.items.getItemStack(hand.slot))) return false;
        if (hand.held.getQuantity() == 1) {
            if (!hand.items.replaceItemStackInSlot(hand.slot, hand.held, result).succeeded()) return false;
        } else {
            var target = ContainerPort.of(inventory);
            if (target.insert(result, true) != 1 || !hand.items.removeItemStackFromSlot(hand.slot, 1).succeeded()) {
                return false;
            }
            if (target.insert(result, false) != 1) {
                hand.items.setItemStackForSlot(hand.slot, hand.held, false);
                return false;
            }
        }
        if (drain) tank.extract(id, volume, false);
        else tank.insert(id, volume, false);
        return true;
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> ref, Vector3i pos) {
        var player = nearby(world, entities, ref, pos);
        if (player == null) return false;
        String status = adjust(world, pos.x, pos.y, pos.z, crouching(entities, ref));
        if (status == null) return false;
        player.sendMessage(Message.raw(status));
        return true;
    }

    @Nullable
    public static String adjust(World world, int x, int y, int z) {
        return adjust(world, x, y, z, false);
    }

    /** A storage wrench changes every open end. A crouched click on a bulk store only sets its outlet. */
    @Nullable
    public static String adjust(World world, int x, int y, int z, boolean crouch) {
        if (!world.isInThread()) return null;
        var unit = IndustrialStorage.at(world, x, y, z);
        if (unit == null) return null;
        String status;
        if (crouch && unit instanceof BulkStore store) {
            store.toggleOverflow();
            status = store.overflowText();
            BlockEntities.markChanged(world, x, y, z);
        } else {
            unit.cycleFlow();
            flowChanged(world, x, y, z);
            status = unit.flowText() + " · " + unit.flowHint();
            if (unit instanceof BulkStore) status += " · Crouch + Wrench for overflow";
        }
        IndustrialStorage.sound(world, x, y, z, "Storage_Transfer");
        return status;
    }

    /** Read the valve even when sealed, so a pipe click cannot fall through to its opposite end. */
    @Nullable
    public static SideMode flow(World world, int x, int y, int z) {
        if (!world.isInThread()) return null;
        var unit = IndustrialStorage.at(world, x, y, z);
        return unit == null ? null : unit.mode;
    }

    /** Called by an explicit wrench click on a pipe. Only the block's own wrench can change the seal. */
    public static boolean setFlow(World world, int x, int y, int z, SideMode mode) {
        if (!world.isInThread() || mode == null || mode == SideMode.OFF) return false;
        var unit = IndustrialStorage.at(world, x, y, z);
        if (unit == null || unit.mode == SideMode.OFF) return false;
        if (unit.mode != mode) {
            unit.mode = mode;
            flowChanged(world, x, y, z);
        }
        return true;
    }

    private static void flowChanged(World world, int x, int y, int z) {
        BlockEntities.markChanged(world, x, y, z);
        PipeInteraction.storageChanged(world, x, y, z);
    }

    private static void changed(World world, Vector3i pos, boolean liquid) {
        BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
        IndustrialStorage.sound(world, pos.x, pos.y, pos.z, liquid ? "Storage_Fluid" : "Storage_Transfer");
    }
}
