package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A two-way landing pad. The sending pad owns the manifest until the receiving tray takes
 * the entire consignment. The flying model and the other player's readout hold no inventory.
 */
public final class DroneStation implements BlockConfigSync.Configurable<DroneStation>, EnergyStorage, ItemPorts {
    public static final String ID = "CircuitryDroneStation";
    public static final short SLOTS = 3;
    public static final BuilderCodec<DroneStation> CODEC = BuilderCodec.builder(DroneStation.class, DroneStation::new)
        .documentation("A paired landing pad with separate dispatch and collection bays.")
        .append(new KeyedCodec<>("BaseCost", Codec.LONG), (s, v) -> s.baseCost = Math.clamp(v, 0, s.getCapacity()), s -> s.baseCost)
        .documentation("Fixed launch cost, normally 1,024 E.").add()
        .append(new KeyedCodec<>("DistanceCost", Codec.LONG),
            (s, v) -> s.distanceCost = Math.clamp(v, 0, s.getCapacity()), s -> s.distanceCost)
        .documentation("Cost per whole square root of route length. The fare is capped at one full charge.").add()
        .append(new KeyedCodec<>("CruiseSpeed", Codec.INTEGER), (s, v) -> s.speed = Math.clamp(v, 1, 64), s -> s.speed)
        .documentation("Blocks per second in transit, plus one second each to launch and land.").add()
        .append(new KeyedCodec<>("Destination", Codec.LONG_ARRAY), (s, v) -> s.links.restore(v), s -> s.links.save())
        .documentation("Remote station and connection identity in this world.").add()
        .append(new KeyedCodec<>("Distance", Codec.INTEGER), (s, v) -> s.distance = Math.clamp(v, 0, Transmission.RANGE), DroneStation::distance)
        .documentation("Length of this route in blocks.").add()
        .append(new KeyedCodec<>("Address", Codec.INTEGER), DroneStation::address, DroneStation::address)
        .documentation("Delivery channel shared by both stations.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), DroneStation::filter, DroneStation::filter)
        .documentation("Item type accepted on this route. Empty allows any.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), DroneStation::setEnergy, DroneStation::getAmount)
        .documentation("Energy available for departures.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.input), DroneStation::input)
        .documentation("Outbound tray.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.output), DroneStation::output)
        .documentation("Delivered cargo awaiting collection.").add()
        .append(new KeyedCodec<>("Manifest", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.manifest), s -> s.manifest)
        .documentation("Cargo held for a flight that has already been paid for.").add()
        .append(new KeyedCodec<>("Flight", Codec.DOUBLE), (s, v) -> s.flown = Math.clamp(v, 0, 1), s -> s.flown)
        .documentation("Fraction of this trip flown during active ticks.").add()
        .append(new KeyedCodec<>("Yield", Codec.BOOLEAN), (s, v) -> s.yieldNext = v, s -> s.yieldNext)
        .documentation("Offer the next flight to the other station first.").add()
        .build();

    public enum Status {
        IDLE, UNLINKED, UNLOADED, NO_ENERGY, FULL, PAUSED, FLYING, RECEIVING, FILTERED, ADDRESS
    }

    final Links links = new Links(1);
    private final SimpleItemContainer input = new SimpleItemContainer(SLOTS);
    private final SimpleItemContainer output = new SimpleItemContainer(SLOTS);
    private final SimpleItemContainer manifest = new SimpleItemContainer(SLOTS);
    private final EnergyRate incoming = new EnergyRate();
    private long baseCost = 1024;
    private long distanceCost = 50;
    private int speed = 16;
    private int address = 1;
    private String filter = "";
    private long energy;
    private long ticks;
    private long received;
    private int distance;
    private double flown;
    boolean yieldNext;
    Status status = Status.UNLINKED;
    private float arriving;
    private int incomingCount;
    private ItemStack sample = ItemStack.EMPTY;

    public DroneStation() {
        for (short slot = 0; slot < SLOTS; slot++) {
            input.setSlotFilter(FilterActionType.ADD, slot, (action, container, index, stack) -> takes(stack));
        }
    }

    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }

    /** A powered pad can dispatch between loading a stack and clicking Copy type.
     * Prefer a newly queued item, then the current flight, then the delivery tray. */
    public String sampleType() {
        for (short i = 0; i < SLOTS; i++) {
            ItemStack item = input.getItemStack(i);
            if (!ItemStack.isEmpty(item)) {
                return item.getItemId();
            }
        }
        ItemStack cargo = cargo();
        if (!ItemStack.isEmpty(cargo)) {
            return cargo.getItemId();
        }
        for (short i = 0; i < SLOTS; i++) {
            ItemStack item = output.getItemStack(i);
            if (!ItemStack.isEmpty(item)) {
                return item.getItemId();
            }
        }
        return "";
    }
    public int address() { return address; }
    public void address(int value) { address = Math.clamp(value, 1, 16); }
    public String filter() { return filter; }
    public void filter(@Nullable String id) { filter = id == null ? "" : id; }
    public boolean linked() { return links.count() > 0; }
    public int distance() { return linked() ? distance : 0; }
    public long cost() { return Math.min(getCapacity(), baseCost + distanceCost * (long) Math.sqrt(distance())); }
    public float duration() { return linked() ? Math.max(3f, 2f + distance() / (float) speed) : 0; }
    public float progress() { return carrying() ? (float) flown : arriving; }
    public long inputRate() { return Math.round(incoming.perTick(ticks)); }
    public Status status() { return status; }
    public String statusKey() { return "circuitry.customUI.droneStatus." + status.name().toLowerCase(Locale.ROOT); }
    public boolean carrying() { return !manifest.isEmpty(); }

    public int cargoCount() {
        if (!carrying()) {
            return incomingCount;
        }
        int count = 0;
        for (short i = 0; i < SLOTS; i++) {
            ItemStack stack = manifest.getItemStack(i);
            if (!ItemStack.isEmpty(stack)) {
                count += stack.getQuantity();
            }
        }
        return count;
    }

    /** Read-only sample for the live display on either end. */
    @Nonnull
    public ItemStack cargo() {
        for (short i = 0; i < SLOTS; i++) {
            ItemStack stack = manifest.getItemStack(i);
            if (!ItemStack.isEmpty(stack)) {
                return stack;
            }
        }
        return sample;
    }

    public List<ItemStack> contents() {
        List<ItemStack> stacks = Containers.stacks(input);
        stacks.addAll(Containers.stacks(output));
        stacks.addAll(Containers.stacks(manifest));
        return stacks;
    }

    private boolean allows(ItemStack stack) {
        return filter.isEmpty() || filter.equals(stack.getItemId());
    }

    /** Keep the departure slots free for the return of a cancelled flight. */
    public boolean takes(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && !carrying() && allows(stack);
    }

    @Override
    public ItemPort port(@Nullable Direction side) {
        return new ContainerPort(side == Direction.DOWN || carrying() ? List.of() : List.of(input),
            side == Direction.UP ? List.of() : List.of(output));
    }

    void setEnergy(long amount) {
        energy = Math.clamp(amount, 0, getCapacity());
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.clamp(amount, 0, Math.min(getCapacity() - energy, 10_000 - received));
        if (!simulate && accepted > 0) {
            energy += accepted;
            received += accepted;
            incoming.add(ticks, accepted);
        }
        return accepted;
    }

    @Override
    public long extract(long amount, boolean simulate) { return 0; }
    @Override
    public boolean canExtract() { return false; }
    @Override
    public long getAmount() { return energy; }
    @Override
    public long getCapacity() { return 32_768; }

    void beginTick(long here) {
        ticks++;
        received = 0;
        arriving = 0;
        incomingCount = 0;
        sample = ItemStack.EMPTY;
        route(here);
    }

    void route(long here) {
        distance = linked() ? Transmission.distance(here, links.position(0)) : 0;
        status = linked() ? Status.UNLOADED : Status.UNLINKED;
    }

    void inbound(DroneStation sender) {
        arriving = sender.progress();
        sample = sender.cargo();
        incomingCount = sender.cargoCount();
    }

    Status check(DroneStation receiver) {
        var load = carrying() ? manifest : input;
        if (load.isEmpty()) {
            return Status.IDLE;
        }
        for (short i = 0; i < SLOTS; i++) {
            var stack = load.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && (!allows(stack) || !receiver.allows(stack))) {
                return Status.FILTERED;
            }
        }
        if (!receiver.output.isEmpty()) {
            return Status.FULL;
        }
        return !carrying() && energy < cost() ? Status.NO_ENERGY : Status.FLYING;
    }

    void launch() {
        Containers.copy(input, manifest);
        input.clear();
        energy -= cost();
        flown = 0;
    }

    boolean advance(int tps) {
        flown = Math.min(1, flown + 1.0 / (Math.max(1, tps) * duration()));
        return flown >= 1 - 1e-9;
    }

    /** Called after checking both routes and the empty collection tray on the same world tick. */
    void deliver(DroneStation receiver) {
        unload(receiver.output);
        yieldNext = true;
        receiver.yieldNext = false;
        status = receiver.status = Status.IDLE;
    }

    void cancel() {
        if (carrying() && input.isEmpty()) {
            unload(input);
        }
        distance = 0;
        status = Status.UNLINKED;
    }

    private void unload(SimpleItemContainer tray) {
        // All three slots are reserved and empty. A late filter edit must never eat a return.
        Containers.copy(manifest, tray);
        manifest.clear();
        flown = 0;
    }

    @Override
    public void copySettingsFrom(@Nonnull DroneStation template) {
        baseCost = template.baseCost;
        distanceCost = template.distanceCost;
        speed = template.speed;
    }

    @Nonnull
    @Override
    public DroneStation clone() {
        DroneStation copy = new DroneStation();
        copy.copySettingsFrom(this);
        copy.links.restore(links.save());
        copy.address = address;
        copy.filter = filter;
        copy.energy = energy;
        copy.distance = distance;
        copy.flown = flown;
        copy.yieldNext = yieldNext;
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        Containers.copy(manifest, copy.manifest);
        return copy;
    }
}
