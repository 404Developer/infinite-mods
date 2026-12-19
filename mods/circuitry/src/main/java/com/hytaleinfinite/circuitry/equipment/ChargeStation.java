package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One shared power budget for the socket and everyone standing on the plate. */
public final class ChargeStation implements Component<ChunkStore>, EnergyStorage, ItemPorts.Station, FluidPorts {
    public static final String ID = "CircuitryChargeStation";
    public enum Status { IDLE, PAUSED, NO_ENERGY, NEED_FLUID, BLOCKED, CHARGING, FILLING }

    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final KeyedCodec<FluidStore> CONTENTS = new KeyedCodec<>("InfiniteFluid", FluidStore.CODEC);
    private static final short SLOT = 0;
    private static final int FILL_RATE = 100;

    public static final BuilderCodec<ChargeStation> CODEC = BuilderCodec.builder(ChargeStation.class, ChargeStation::new)
        .documentation("A charging pad with an automatic service socket.")
        .append(new KeyedCodec<>("Energy", Codec.LONG), ChargeStation::setEnergy, ChargeStation::getAmount)
        .documentation("Stored energy.").add()
        .append(new KeyedCodec<>("Fluid", FluidStore.CODEC), ChargeStation::restore, s -> s.fluid)
        .documentation("Fluid reserved for portable tanks and canisters.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.input), ChargeStation::input)
        .documentation("Equipment being serviced.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.output), ChargeStation::output)
        .documentation("Completed equipment.").add()
        .build();

    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private final ItemPort items = new ItemPort() {
        private final ContainerPort trays = new ContainerPort(List.of(input), List.of(output));

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            // Offer the same quantity on both passes. Pipes can bring a stack of empty tanks.
            if (ItemStack.isEmpty(stack)) {
                return 0;
            }
            String id = stack.getItemId();
            if (stack.getQuantity() > 1 && (TANK.equals(id) || Equipment.BATTERY.id().equals(id)
                    || Equipment.HIGH_CAPACITY.id().equals(id))) {
                stack = stack.withQuantity(1);
            }
            return takes(stack) ? trays.insert(stack, simulate) : 0;
        }

        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return trays.extract(max, filter, simulate);
        }
    };
    private final FluidStore fluid = new FluidStore(16_000);
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private long energy;
    private long ticks;
    private long received;
    private long spent;
    private boolean occupied;
    private Status status = Status.IDLE;

    public ChargeStation() {
        input.setSlotFilter(FilterActionType.ADD, SLOT, (action, container, slot, stack) -> supported(stack));
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 500_000; }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }
    @Override public ItemPort port(@Nullable Direction side) { return items; }
    @Override public FluidPort fluidPort(@Nullable Direction side) { return fluid; }

    public long inputLimit() { return 10_000; }
    public long transferLimit() { return 5_000; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, 0, getCapacity()); }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    public boolean occupied() { return occupied; }
    public boolean working() { return status == Status.CHARGING || status == Status.FILLING; }
    public Status status() { return status; }
    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public FluidPort inlet() { return fluid.input(); }

    public boolean takes(@Nullable ItemStack stack) {
        if (!supported(stack)) {
            return false;
        }
        // A second empty tank or battery must not merge into a single-item charging job.
        var held = input.getItemStack(SLOT);
        return ItemStack.isEmpty(held) || FluidContainers.empty(stack) || !ItemStack.isStackableWith(stack, held);
    }

    private static boolean supported(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (FluidContainers.empty(stack)
            || stack.getQuantity() == 1 && (TANK.equals(stack.getItemId()) || Equipment.of(stack) != null));
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long add = Math.max(0, Math.min(amount, Math.min(getCapacity() - energy, inputLimit() - received)));
        if (add > 0 && !simulate) {
            received += add;
            energy += add;
            incoming.add(ticks, add);
        }
        return add;
    }

    @Nullable
    private ItemStack displayed() {
        var held = input.getItemStack(SLOT);
        return ItemStack.isEmpty(held) ? output.getItemStack(SLOT) : held;
    }

    public long itemEnergy() { return Equipment.energy(displayed()); }

    public long itemCapacity() {
        var kind = Equipment.of(displayed());
        return kind == null ? 0 : kind.capacity();
    }

    public float progressShare() {
        ItemStack stack = displayed();
        var kind = Equipment.of(stack);
        if (kind != null) {
            return (float) Equipment.energy(stack) / kind.capacity();
        }
        if (FluidContainers.empty(stack)) {
            return Math.min(1f, (float) fluid.amount() / FluidContainers.VOLUME);
        }
        if (!FluidContainers.fluid(stack).isEmpty()) {
            return 1;
        }
        var stored = TankItems.contents(stack);
        return stored == null ? 0 : Math.min(1f, (float) stored.amount() / FluidTank.CAPACITY);
    }

    /** Begin one loaded tick, with no catch-up after a pause or chunk load. */
    boolean service(boolean paused, boolean occupied) {
        ticks++;
        received = 0;
        spent = 0;
        this.occupied = occupied;
        status = paused ? Status.PAUSED : occupied && energy == 0 ? Status.NO_ENERGY : Status.IDLE;
        var stack = input.getItemStack(SLOT);
        if (paused || ItemStack.isEmpty(stack)) {
            return false;
        }
        if (!supported(stack)) {
            status = Status.BLOCKED;
            return false;
        }
        if (FluidContainers.empty(stack)) {
            return fillCanister(stack);
        }
        if (TANK.equals(stack.getItemId())) {
            return fillTank(stack);
        }
        var kind = Equipment.of(stack);
        if (Equipment.energy(stack) < kind.capacity()) {
            if (charge(input, SLOT, kind, stack, transferLimit()) == 0) {
                status = energy == 0 ? Status.NO_ENERGY : Status.BLOCKED;
                return false;
            }
            if (Equipment.energy(input.getItemStack(SLOT)) < kind.capacity()) {
                return true;
            }
        }
        return finish() || spent > 0;
    }

    /** Keep completed items in the socket during back pressure. */
    private boolean finish() {
        if (ItemStack.isEmpty(output.getItemStack(SLOT)) && Containers.move(input, SLOT, output, SLOT, 1) == 1) {
            return true;
        }
        status = Status.BLOCKED;
        return false;
    }

    long remaining() {
        return status == Status.PAUSED ? 0 : Math.min(energy, transferLimit() - spent);
    }

    long chargeCarried(ItemContainer inventory, long quota) {
        if (!occupied || remaining() == 0) {
            return 0;
        }
        // A large empty pack should not make a player wait for their drill.
        long moved = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (short slot = 0; slot < inventory.getCapacity() && moved < quota && remaining() > 0; slot++) {
                var stack = inventory.getItemStack(slot);
                var kind = Equipment.of(stack);
                if (kind != null && kind.tool() == (pass == 0)) {
                    moved += charge(inventory, slot, kind, stack, quota - moved);
                }
            }
        }
        return moved;
    }

    private long charge(ItemContainer inventory, short slot, Equipment kind, ItemStack stack, long quota) {
        long held = Equipment.energy(stack);
        long add = Math.min(Math.min(quota, remaining()), Math.min(kind.rate(), kind.capacity() - held));
        if (add <= 0) {
            return 0;
        }
        var next = Equipment.charged(stack, held + add);
        boolean replaced = inventory == input ? updateSocket(stack, next) : Equipment.replace(inventory, slot, stack, next);
        if (!replaced) {
            return 0;
        }
        spent += add;
        energy -= add;
        used.add(ticks, add);
        status = Status.CHARGING;
        return add;
    }

    /** Updating an existing job is independent of the insertion rules for arriving items. */
    private boolean updateSocket(ItemStack previous, ItemStack next) {
        return previous.equals(input.getItemStack(SLOT)) && input.setItemStackForSlot(SLOT, next, false).succeeded();
    }

    /** A canister has no partial state. Reserve one full measure and room for the filled item. */
    private boolean fillCanister(ItemStack empty) {
        ItemStack filled = FluidContainers.fill(empty, fluid.fluid());
        if (fluid.amount() < FluidContainers.VOLUME || filled == null) {
            status = Status.NEED_FLUID;
            return false;
        }
        filled = Equipment.model(empty.withQuantity(1), filled.getItemId());
        if (!output.canAddItemStack(filled, false, true) || !input.removeItemStackFromSlot(SLOT, 1).succeeded()) {
            status = Status.BLOCKED;
            return false;
        }
        var added = output.addItemStack(filled, false, false, true);
        if (!added.succeeded() || !ItemStack.isEmpty(added.getRemainder())) {
            input.setItemStackForSlot(SLOT, empty, false);
            status = Status.BLOCKED;
            return false;
        }
        fluid.extract(fluid.fluid(), FluidContainers.VOLUME, false);
        status = Status.FILLING;
        return true;
    }

    /** Use the same contents format as a broken tank, including its remaining capacity. */
    private boolean fillTank(ItemStack stack) {
        var stored = TankItems.contents(stack);
        var tank = new FluidStore(FluidTank.CAPACITY);
        if (stored != null) {
            tank.set(stored.fluid(), stored.amount());
        }
        if (tank.amount() == tank.capacity()) {
            return finish();
        }
        int add = tank.insert(fluid.fluid(), Math.min(FILL_RATE, fluid.amount()), false);
        if (add == 0) {
            status = Status.NEED_FLUID;
            return false;
        }
        var meter = Message.translation("circuitry.equipment.tank").param("fluid", FluidContainers.name(tank.fluid()))
            .param("amount", Format.number(tank.amount())).param("capacity", Format.number(tank.capacity()));
        var display = new ItemDisplayMetadata(stack.getItem().getTranslationMessage(), meter);
        var next = stack.withMetadata(CONTENTS, tank).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
        if (!updateSocket(stack, next)) {
            status = Status.BLOCKED;
            return false;
        }
        fluid.extract(tank.fluid(), add, false);
        status = Status.FILLING;
        if (tank.amount() == tank.capacity()) {
            finish();
        }
        return true;
    }

    List<ItemStack> contents() {
        var result = Containers.stacks(input);
        result.addAll(Containers.stacks(output));
        return result;
    }

    private void restore(FluidStore stored) {
        fluid.set(stored.fluid(), stored.amount());
    }

    @Override
    public ChargeStation clone() {
        var copy = new ChargeStation();
        copy.energy = energy;
        copy.status = status;
        copy.occupied = occupied;
        copy.received = received;
        copy.spent = spent;
        copy.restore(fluid);
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        return copy;
    }
}
