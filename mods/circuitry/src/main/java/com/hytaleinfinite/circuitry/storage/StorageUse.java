package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStation;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import java.util.Objects;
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

        boolean same(@Nullable Hand current) {
            return current != null && items == current.items && slot == current.slot && held == current.held;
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
        return ref != null && ref.isValid() && use(world, ref.getStore(), ref, block, crouch, null);
    }

    private static final ThreadLocal<Boolean> CHECKING = new ThreadLocal<>();

    /** Use and standing on a pad share one guard. A policy must not recursively resolve another transfer. */
    public static boolean permitted(World world, PlayerRef player, int x, int y, int z, BlockType type,
                                    @Nullable ItemStack held, String action) {
        if (CHECKING.get() != null) return false;
        if (!MachinePermissions.registered()) return true;
        var host = Blocks.withoutState(type);
        if (host == null || host.isUnknown()) return false;
        CHECKING.set(true);
        try {
            return MachinePermissions.check(new MachinePermissions.Contact(world, player.getUuid(), x, y, z,
                Direction.DOWN, MachinePermissions.Kind.USE, host.getId(), type,
                ItemStack.isEmpty(held) ? ItemStack.EMPTY : held, action)) != MachinePermissions.Decision.DENY;
        } finally {
            CHECKING.remove();
        }
    }

    @Nullable private static Component<ChunkStore> target(World world, Vector3i pos, String id) {
        return switch (id) {
            case ChargeStations.ID -> ChargeStations.at(world, pos.x, pos.y, pos.z);
            case "Circuitry_Fluid_Pump" -> FluidPump.at(world, pos.x, pos.y, pos.z);
            case FluidTank.BLOCK -> FluidTank.at(world, pos.x, pos.y, pos.z);
            default -> IndustrialStorage.at(world, pos.x, pos.y, pos.z);
        };
    }

    private record Liquid(String id, int amount, int capacity, boolean in, boolean out) {}
    private record Stock(ItemStack sample, int count, boolean locked, boolean overflow, SideMode flow) {}

    @Nullable private static Object contents(Component<ChunkStore> target) {
        if (target instanceof FluidPorts ports) {
            var tank = ports.fluidPort(null);
            return tank == null ? null : new Liquid(tank.fluid(), tank.amount(), tank.capacity(), tank.canInsert(), tank.canExtract());
        }
        if (target instanceof BulkStore store) {
            return new Stock(store.sample(), store.count(), store.locked(), store.overflow(), store.mode);
        }
        return target instanceof StorageBlock<?> block ? block.mode : null;
    }

    /** A claim may change while the hand is being checked. Re-resolve both sides before doing any work. */
    @Nullable private static Component<ChunkStore> checked(World world, ComponentAccessor<EntityStore> entities,
            Ref<EntityStore> ref, Vector3i pos, @Nullable InteractionContext context, PlayerRef player,
            Hand hand, boolean wrench) {
        if (!ref.equals(ChargeStations.live(world, player))) return null;
        var type = Blocks.type(world, pos.x, pos.y, pos.z);
        var host = Blocks.withoutState(type);
        if (host == null || host.isUnknown()) return null;
        var target = target(world, pos, host.getId());
        if (target == null || wrench && !(target instanceof StorageBlock<?>)) return null;
        var before = contents(target);
        if (!permitted(world, player, pos.x, pos.y, pos.z, type, hand.held, wrench ? "Wrench" : "")
                || !ref.equals(ChargeStations.live(world, player)) || player != nearby(world, entities, ref, pos)
                || type != Blocks.type(world, pos.x, pos.y, pos.z) || target != target(world, pos, host.getId())
                || !hand.same(Hand.active(entities, ref, context)) || !Objects.equals(before, contents(target))) return null;
        return target;
    }

    private static boolean use(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> ref,
                               Vector3i pos, boolean crouch, @Nullable InteractionContext context) {
        pos = new Vector3i(pos);
        PlayerRef player = nearby(world, entities, ref, pos);
        if (player == null) return false;
        var hand = Hand.active(entities, ref, context);
        if (hand == null) return false;
        var target = checked(world, entities, ref, pos, context, player, hand, false);
        if (target == null || context != null && crouch != crouching(entities, ref)) return false;
        if (target instanceof FluidPump pump) {
            var tank = pump.fluidPort(null);
            if (container(hand.held)) {
                var inventory = InventoryComponent.getCombined(entities, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
                if (!exchange(tank, hand, inventory)) {
                    player.sendMessage(Message.translation("circuitry.storage.blocked"));
                    return false;
                }
                hand.refresh(context);
                changed(world, pos, true);
            }
            player.sendMessage(Message.raw(FluidTank.describe(tank)));
            return true;
        }
        if (target instanceof ChargeStation station) {
            if (!crouch && container(hand.held)) {
                var inventory = InventoryComponent.getCombined(entities, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
                if (exchange(station.fluidPort(null), hand, inventory)) {
                    hand.refresh(context);
                    changed(world, pos, true);
                    player.sendMessage(Message.raw(FluidTank.describe(station.inlet())));
                    return true;
                }
            }
            return BlockScreen.open(ChargeStations.ID, ref, ref.getStore(), world, pos);
        }
        if (target instanceof CarryCase) {
            return BlockScreen.open(CarryCase.ITEM, ref, ref.getStore(), world, pos);
        }
        var unit = target instanceof StorageBlock<?> storage ? storage : null;
        var fixed = target instanceof FluidTank tank ? tank : null;
        ItemStack held = hand.held;
        if (fixed != null || unit instanceof PortableTank) {
            FluidPort tank = fixed != null ? fixed.fluidPort(null) : (PortableTank) unit;
            if (fixed != null && !crouch && ItemStack.isEmpty(held)) {
                return BlockScreen.open(FluidTank.BLOCK, ref, ref.getStore(), world, pos);
            }
            if (!container(held)) {
                player.sendMessage(Message.raw(fixed == null ? unit.describe() : fixed.describe()));
                return true;
            }
            var inventory = InventoryComponent.getCombined(entities, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            if (!exchange(tank, hand, inventory)) {
                player.sendMessage(Message.translation("circuitry.storage.blocked"));
                player.sendMessage(Message.raw(fixed == null ? unit.describe() : fixed.describe()));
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
        changed(world, pos, fixed != null || unit instanceof PortableTank);
        player.sendMessage(Message.raw(fixed == null ? unit.describe() : fixed.describe()));
        return true;
    }

    private static boolean container(@Nullable ItemStack held) {
        return TankExchange.reservoir(held) || LiquidMeasure.empty(held) || LiquidMeasure.drain(held) != null;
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
    static boolean exchange(FluidPort tank, Hand hand, ItemContainer inventory) {
        return FluidContainers.exchange(tank, hand.items, hand.slot, hand.held, inventory);
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> ref, Vector3i pos) {
        pos = new Vector3i(pos);
        var player = nearby(world, entities, ref, pos);
        if (player == null) return false;
        var hand = Hand.active(entities, ref, null);
        boolean crouch = crouching(entities, ref);
        if (hand == null || checked(world, entities, ref, pos, null, player, hand, true) == null
                || crouch != crouching(entities, ref)) return false;
        String status = adjust(world, pos.x, pos.y, pos.z, crouch);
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
