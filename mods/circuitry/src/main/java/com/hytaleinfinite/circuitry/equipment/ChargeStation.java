package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One shared power budget for the socket, everyone standing on the plate and configured outputs. */
public final class ChargeStation implements Component<ChunkStore>, EnergyStorage, ItemPorts.Station, FluidPorts {
    public static final String ID = "CircuitryChargeStation";
    public enum Status { IDLE, PAUSED, NO_ENERGY, NEED_FLUID, BLOCKED, CHARGING, FILLING }

    private static final short SLOT = 0;
    private static final int FILL_RATE = 100;
    private static final int CHARGE = 1;
    private static final int REFUEL = 2;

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
        .append(new KeyedCodec<>("PackService", Codec.INTEGER), (s, v) -> s.packService = v & (CHARGE | REFUEL), ChargeStation::packService)
        .documentation("Which supplies have already been used for the Airframe pack in the socket.").add()
        .append(new KeyedCodec<>("PassSingles", Codec.BOOLEAN), (s, v) -> s.passSingles = v, ChargeStation::passSingles)
        .documentation("Pass ordinary single items through the service socket unchanged.").add()
        .afterDecode(s -> s.pack = s.input.getItemStack(SLOT))
        .build();

    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private final ContainerPort trays = new ContainerPort(List.of(input), List.of(output));
    private boolean passSingles;
    private ItemPort items = new Socket();

    private final class Socket implements ItemPort {
        @Override public boolean canInsert() { return this == items; }
        @Override public boolean canExtract() { return this == items; }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            // Offer the same quantity on both passes. Pipes can bring a stack of empty tanks.
            if (!canInsert() || ItemStack.isEmpty(stack)) return 0;
            String id = stack.getItemId();
            if (stack.getQuantity() > 1 && (TankExchange.reservoir(stack) || Equipment.BATTERY.id().equals(id)
                    || Equipment.HIGH_CAPACITY.id().equals(id) || passSingles && ordinary(stack.withQuantity(1)))) {
                stack = stack.withQuantity(1);
            }
            return takes(stack) ? trays.insert(stack, simulate) : 0;
        }

        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return canExtract() ? trays.extract(max,
                held -> filter.test(held) && canExtract() && output.getItemStack(SLOT) == held, simulate) : null;
        }
    }
    private final FluidStore fluid = new FluidStore(16_000);
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private long energy;
    private long ticks;
    private long received;
    private long spent;
    private int settling;
    private boolean occupied;
    @Nullable private ItemStack pack;
    private int packService;
    private Status status = Status.IDLE;

    public ChargeStation() {
        input.setSlotFilter(FilterActionType.ADD, SLOT, (action, container, slot, stack) -> allowed(stack));
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 500_000; }
    @Override public long extract(long amount, boolean simulate) {
        long take = Math.clamp(amount, 0L, remaining());
        if (!simulate && take > 0) spend(take);
        return take;
    }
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

    public boolean passSingles() { return passSingles; }

    /** A routing change invalidates quotes and open controls, even if the setting changes back. */
    public boolean changeSocket(@Nonnull ItemPort shown) {
        if (items != shown || !input.isEmpty()) return false;
        passSingles = !passSingles;
        items = new Socket();
        return true;
    }

    public boolean takes(@Nullable ItemStack stack) {
        if (!allowed(stack)) return false;
        var held = input.getItemStack(SLOT);
        // Ordinary traffic must never merge with, or replace, a pending job.
        return ItemStack.isEmpty(held) || supported(held) && supported(stack)
            && (LiquidMeasure.empty(stack) || !ItemStack.isStackableWith(stack, held));
    }

    private boolean allowed(@Nullable ItemStack stack) {
        return supported(stack) || passSingles && !ItemStack.isEmpty(stack) && stack.getQuantity() == 1 && ordinary(stack);
    }

    /** Reservoirs with a closed valve and filled measures keep their normal admission rules. */
    private static boolean ordinary(ItemStack stack) {
        return stack.isValid() && Rechargeable.find(stack) == null && !TankExchange.reservoir(stack)
            && !LiquidMeasure.empty(stack) && !FluidContainers.SAMPLE.equals(stack.getItemId())
            && LiquidMeasure.drain(stack) == null;
    }

    private static boolean supported(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        if (LiquidMeasure.empty(stack)) return true;
        if (stack.getQuantity() != 1) return false;
        if (Rechargeable.find(stack) != null) return true;
        var vessel = TankExchange.unpack(stack);
        if (vessel == null) return false;
        var tank = vessel.contents();
        return tank.canInsert() || tank.amount() == tank.capacity();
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

    // A player can swap packs between ticks. Even an identical replacement starts
    // a fresh job. SimpleItemContainer keeps each stack instance until its slot changes.
    private int packService() {
        return pack != null && pack == input.getItemStack(SLOT) ? packService : 0;
    }

    public long itemEnergy() {
        var charge = Rechargeable.find(displayed());
        return charge == null ? 0 : charge.stored();
    }

    public long itemCapacity() {
        var charge = Rechargeable.find(displayed());
        return charge == null ? 0 : charge.capacity();
    }

    public float progressShare() {
        ItemStack stack = displayed();
        var kind = Equipment.of(stack);
        if (kind != null) {
            float charge = (float) Equipment.energy(stack) / kind.capacity();
            if (!kind.jetpack() || (packService() & REFUEL) == 0) return charge;
            float fuel = (float) Equipment.fuel(stack) / kind.fuelCapacity();
            return (packService & CHARGE) == 0 ? fuel : Math.min(charge, fuel);
        }
        var charge = Rechargeable.find(stack);
        if (charge != null) return (float) charge.stored() / charge.capacity();
        if (LiquidMeasure.empty(stack)) {
            var measure = LiquidMeasure.fill(stack, fluid.fluid());
            return measure == null ? 0 : Math.min(1f, (float) fluid.amount() / measure.amount());
        }
        if (LiquidMeasure.drain(stack) != null) {
            return 1;
        }
        var vessel = TankExchange.unpack(stack);
        if (vessel == null) return 0;
        var tank = vessel.contents();
        return (float) tank.amount() / Math.max(1, tank.capacity());
    }

    /** A newly fitted control can still report its previous level until the next 20 Hz signal step. */
    void settleSignal(int ticksPerSecond) {
        status = Status.PAUSED;
        settling = Math.ceilDiv(Math.max(1, ticksPerSecond), 20);
    }

    /** Begin one loaded tick, with no catch-up after a pause or chunk load. */
    boolean service(boolean paused, boolean occupied) {
        if (settling > 0) {
            settling--;
            paused = true;
        }
        ticks++;
        received = 0;
        spent = 0;
        this.occupied = occupied;
        status = paused ? Status.PAUSED : occupied && energy == 0 ? Status.NO_ENERGY : Status.IDLE;
        var stack = input.getItemStack(SLOT);
        if (pack == null || pack != stack) {
            pack = null;
            packService = 0;
        }
        if (paused || ItemStack.isEmpty(stack)) {
            return false;
        }
        if (!supported(stack)) {
            if (allowed(stack)) return finish();
            status = Status.BLOCKED;
            return false;
        }
        if (LiquidMeasure.empty(stack)) {
            return fillContainer(stack);
        }
        var kind = Equipment.of(stack);
        if (kind != null && kind.jetpack()) return servicePack(stack, kind);
        var target = Rechargeable.find(stack);
        if (target == null) return fillTank(stack);
        if (target.stored() < target.capacity()) {
            long add = charge(input, SLOT, target, stack, transferLimit());
            if (add == 0) {
                status = energy == 0 ? Status.NO_ENERGY : Status.BLOCKED;
                return false;
            }
            if (target.stored() + add < target.capacity()) {
                return true;
            }
        }
        return finish() || spent > 0;
    }

    /** A fuel-only or electric-only station still works. Once both supplies have
     * contributed, keep the pack until both finish, including across an empty line. */
    private boolean servicePack(ItemStack stack, Equipment kind) {
        long stored = Equipment.energy(stack);
        long add = Math.min(remaining(), Math.min(kind.rate(), kind.capacity() - stored));
        int fuel = Equipment.fuel(stack);
        int fill = Math.min(FILL_RATE, fluid.extract("Turbofuel", kind.fuelCapacity() - fuel, true));
        boolean moved = add > 0 || fill > 0;
        if (moved) {
            var next = add > 0 ? Equipment.charged(stack, stored + add) : stack;
            if (fill > 0) next = Equipment.fuelled(next, fuel + fill);
            if (!updateSocket(stack, next)) {
                status = Status.BLOCKED;
                return false;
            }
            pack = input.getItemStack(SLOT);
            if (add > 0) {
                packService |= CHARGE;
                spend(add);
                status = Status.CHARGING;
            }
            if (fill > 0) {
                packService |= REFUEL;
                fluid.extract("Turbofuel", fill, false);
                status = Status.FILLING;
            }
        }
        boolean needsFuel = (packService & REFUEL) != 0 && fuel + fill < kind.fuelCapacity();
        boolean needsPower = (packService == 0 || (packService & CHARGE) != 0) && stored + add < kind.capacity();
        if (!needsFuel && !needsPower) return finish() || moved;
        if (!moved) status = needsFuel ? Status.NEED_FLUID : Status.NO_ENERGY;
        return moved;
    }

    /** Keep completed items in the socket during back pressure. */
    private boolean finish() {
        if (ItemStack.isEmpty(output.getItemStack(SLOT)) && Containers.move(input, SLOT, output, SLOT, 1) == 1) {
            pack = null;
            packService = 0;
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
                var kind = Rechargeable.find(stack);
                if (kind != null && kind.handheld() == (pass == 0)) {
                    moved += charge(inventory, slot, kind, stack, quota - moved);
                }
            }
        }
        return moved;
    }

    private long charge(ItemContainer inventory, short slot, Rechargeable target, ItemStack stack, long quota) {
        long add = target.accepts(Math.min(quota, remaining()));
        if (add <= 0) {
            return 0;
        }
        var next = target.add(add);
        boolean replaced = inventory == input ? updateSocket(stack, next) : Equipment.replace(inventory, slot, stack, next);
        if (!replaced) {
            return 0;
        }
        spend(add);
        status = Status.CHARGING;
        return add;
    }

    private void spend(long amount) {
        spent += amount;
        energy -= amount;
        used.add(ticks, amount);
    }

    /** Updating an existing job is independent of the insertion rules for arriving items. */
    private boolean updateSocket(ItemStack previous, ItemStack next) {
        return previous.equals(input.getItemStack(SLOT)) && input.setItemStackForSlot(SLOT, next, false).succeeded();
    }

    /** A bucket, canister or cup needs its full measure and room for the filled item. */
    private boolean fillContainer(ItemStack empty) {
        var measure = LiquidMeasure.fill(empty, fluid.fluid());
        if (measure == null || fluid.amount() < measure.amount()) {
            status = Status.NEED_FLUID;
            return false;
        }
        ItemStack filled = measure.result();
        // Sample canisters identify their liquid in the metadata returned by fill().
        if (FluidContainers.empty(empty) && !FluidContainers.SAMPLE.equals(filled.getItemId())) {
            filled = Equipment.model(empty.withQuantity(1), filled.getItemId());
        }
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
        fluid.extract(measure.liquid(), measure.amount(), false);
        status = Status.FILLING;
        return true;
    }

    /** Use the same contents format as a broken tank, including its remaining capacity. */
    private boolean fillTank(ItemStack stack) {
        var vessel = TankExchange.unpack(stack);
        if (vessel == null) {
            status = Status.BLOCKED;
            return false;
        }
        var tank = vessel.contents();
        if (tank.amount() == tank.capacity()) {
            return finish();
        }
        int add = tank.insert(fluid.fluid(), Math.min(FILL_RATE, fluid.amount()), false);
        if (add == 0) {
            status = Status.NEED_FLUID;
            return false;
        }
        ItemStack next = vessel.pack().get();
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
        copy.passSingles = passSingles;
        copy.occupied = occupied;
        copy.received = received;
        copy.spent = spent;
        copy.restore(fluid);
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        copy.packService = packService();
        copy.pack = copy.input.getItemStack(SLOT);
        return copy;
    }
}
