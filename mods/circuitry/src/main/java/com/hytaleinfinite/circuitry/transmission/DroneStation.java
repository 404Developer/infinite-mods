package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.circuitry.machine.BurstDrive;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.Locale;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A two-way landing pad. Exactly one pad holds the paid manifest. In a paired flight it is
 * the sender, in direct dispatch it is the receiver after handoff. Displays hold no inventory.
 */
public final class DroneStation implements BlockConfigSync.Configurable<DroneStation>, EnergyStorage, ItemPorts, FluidPorts {
    public static final String ID = "CircuitryDroneStation";
    public static final short SLOTS = 15;
    public static final int VOLUME = 128_000;
    private static final long BASE_CAPACITY = 32_768;
    static final long PORTABLE_CAPACITY = BASE_CAPACITY + UpgradeRack.maxStorageBonus(30);
    public static final float STOW_SECONDS = 1.6f;
    static final float STOW_FRAMES = 96f;
    static final float DOOR_FRAMES = 30f;

    public static final BuilderCodec<DroneStation> CODEC = BuilderCodec.builder(DroneStation.class, () -> new DroneStation(-1))
        .documentation("A networked landing pad with separate dispatch and collection bays.")
        .append(new KeyedCodec<>("BaseCost", Codec.LONG), (s, v) -> s.baseCost = Math.clamp(v, 0, s.getCapacity()), s -> s.baseCost)
        .documentation("Fixed launch cost, normally 1,024 E.").add()
        .append(new KeyedCodec<>("DistanceCost", Codec.LONG),
            (s, v) -> s.distanceCost = Math.clamp(v, 0, s.getCapacity()), s -> s.distanceCost)
        .documentation("Cost per whole square root of route length. The fare is capped at one full charge.").add()
        .append(new KeyedCodec<>("CruiseSpeed", Codec.INTEGER), (s, v) -> s.speed = Math.clamp(v, 1, 64), s -> s.speed)
        .documentation("Blocks per second in transit, plus 1.5 seconds each to launch and land.").add()
        .append(new KeyedCodec<>("Waypoint", Codec.UUID_STRING), (s, v) -> s.waypoint = v, s -> s.waypoint)
        .documentation("Identity assigned when this receiver is first marked on a Link Tool.").add()
        .append(new KeyedCodec<>("Destination", Codec.LONG_ARRAY), (s, v) -> s.links.restore(v), s -> s.links.save())
        .documentation("Local routes and their connection identities.").add()
        .append(new KeyedCodec<>("OtherWorlds", Codec.STRING_ARRAY), (s, v) -> DroneExchange.restore(s, v),
            s -> DroneExchange.save(s)).add()
        .append(new KeyedCodec<>("RouteKey", Codec.LONG), (s, v) -> s.active = v, s -> s.active).add()
        .append(new KeyedCodec<>("Ticket", Codec.LONG), (s, v) -> s.ticket = v, s -> s.ticket).add()
        .append(new KeyedCodec<>("Next", Codec.INTEGER), (s, v) -> s.next = Math.max(0, v), s -> s.next).add()
        .append(new KeyedCodec<>("Burst", Codec.DOUBLE), (s, v) -> s.burst.restore(v), s -> s.burst.seconds()).add()
        .append(new KeyedCodec<>("Distance", Codec.INTEGER), (s, v) -> s.distance = Math.max(0, v), DroneStation::distance)
        .documentation("Length of this route in blocks.").add()
        .append(new KeyedCodec<>("Address", Codec.INTEGER), DroneStation::address, DroneStation::address)
        .documentation("Delivery channel shared by both stations.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), DroneStation::filter, DroneStation::filter)
        .documentation("Item type accepted on this route. Empty allows any.").add()
        .append(new KeyedCodec<>("AllFaces", Codec.BOOLEAN), DroneStation::allFaces, DroneStation::allFaces)
        .documentation("Allow both cargo directions on the top and bottom as well as the sides.").add()
        .append(new KeyedCodec<>("Direct", Codec.BOOLEAN), (s, v) -> s.direct = v, DroneStation::direct)
        .documentation("Commit the load to the receiving station at dispatch.").add()
        .append(new KeyedCodec<>("RelayRoute", Codec.LONG), (s, v) -> s.relayKey = v, s -> s.relayKey)
        .documentation("Opt-in destination for arrivals. Zero leaves deliveries for collection.").add()
        .append(new KeyedCodec<>("RelayOwner", Codec.UUID_STRING), (s, v) -> s.relayOperator = v, s -> s.relayOperator).add()
        .append(new KeyedCodec<>("RelayContact", Codec.LONG), (s, v) -> s.relayContact = v, s -> s.relayContact).add()
        .append(new KeyedCodec<>("Forwarded", Codec.BOOLEAN), (s, v) -> s.forwarded = v, s -> s.forwarded).add()
        .append(new KeyedCodec<>("DeliveryStops", Codec.STRING_ARRAY),
            (s, v) -> s.arrivals = DroneRelay.restore(v), s -> s.arrivals.toArray(String[]::new)).add()
        .append(new KeyedCodec<>("FlightStops", Codec.STRING_ARRAY),
            (s, v) -> s.path = DroneRelay.restore(v), s -> s.path.toArray(String[]::new)).add()
        .append(new KeyedCodec<>("FluidSend", FluidStore.CODEC), (s, v) -> copyFluid(v, s.send), s -> s.send).add()
        .append(new KeyedCodec<>("FluidTake", FluidStore.CODEC), (s, v) -> copyFluid(v, s.take), s -> s.take).add()
        .append(new KeyedCodec<>("FluidFlight", FluidStore.CODEC), (s, v) -> copyFluid(v, s.liquid), s -> s.parcel != null && s.parcel.accepted() ? new FluidStore(VOLUME) : s.liquid).add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), DroneStation::setEnergy, DroneStation::getAmount)
        .documentation("Energy available for departures.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.input), DroneStation::input)
        .documentation("Outbound tray.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.output), DroneStation::output)
        .documentation("Delivered cargo awaiting collection.").add()
        .append(new KeyedCodec<>("LinkTools", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.tools), DroneStation::tools)
        .documentation("One marked tool to apply and one to reclaim. Separate from cargo and flights.").add()
        .append(new KeyedCodec<>("Manifest", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.manifest), s -> s.parcel != null && s.parcel.accepted() ? new SimpleItemContainer(SLOTS) : s.manifest)
        .documentation("Cargo held for a flight that has already been paid for.").add()
        .append(new KeyedCodec<>("Stow", Codec.DOUBLE), (s, v) -> s.stow = Math.clamp(v, 0, 1), s -> s.stow)
        .documentation("Hangar travel from parked on deck (0) to stored with the doors closed (1).").add()
        .append(new KeyedCodec<>("Flight", Codec.DOUBLE),
            (s, v) -> s.flown = Double.isFinite(v) ? Math.clamp(v, 0, 1) : 0, s -> s.flown)
        .documentation("Fraction of this trip flown during active ticks.").add()
        .append(new KeyedCodec<>("LandingSeconds", Codec.FLOAT),
            (s, v) -> s.landingSeconds = Float.isFinite(v) && v > 0 ? Math.clamp(v, 3f, 15f) : 0, s -> s.landingSeconds)
        .documentation("A positive duration means this pad owns an incoming, paid delivery.").add()
        .append(new KeyedCodec<>("Yield", Codec.BOOLEAN), (s, v) -> s.yieldNext = v, s -> s.yieldNext)
        .documentation("Offer the next flight to the other station first.").add()
        .afterDecode(s -> {
            // Old paired saves can already be mid-flight at either end. Never replay the parked craft.
            if (s.stow < 0 || !Double.isFinite(s.stow)) {
                s.stow = s.linked() ? 1 : 0;
            }
            if (!s.loaded()) {
                s.active = s.ticket = 0;
                s.landingSeconds = 0;
                s.forwarded = false;
                s.path = List.of();
            }
            if (s.carrying() && s.active == 0 && s.links.count() > 0) s.active = s.links.key(0);
            s.status = s.standby();
        })
        .build();

    public enum Status {
        IDLE, UNLINKED, UNLOADED, NO_ENERGY, FULL, FLUID, PAUSED, FLYING, RECEIVING, FILTERED, ADDRESS, STOWING, RETRIEVING,
        RESTRICTED, CYCLE
    }

    // Never assign this on the block template. Each newly marked station gets an independent address.
    @Nullable UUID waypoint;
    final Links links = new Links();
    final List<DroneExchange.Peer> remotes = new ArrayList<>();
    final FluidStore send = new FluidStore(VOLUME);
    final FluidStore take = new FluidStore(VOLUME);
    final FluidStore liquid = new FluidStore(VOLUME);
    // A pipe can keep a coupling across ticks. The return tank must stay free for a cancelled flight.
    private final FluidPort departure = new FluidPort() {
        @Override public @Nonnull String fluid() { return send.fluid(); }
        @Override public int amount() { return send.amount(); }
        @Override public int capacity() { return send.capacity(); }
        @Override public boolean canInsert() { return fluid && !carrying(); }
        @Override public boolean canExtract() { return !fluid && !carrying(); }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            return canInsert() ? send.insert(id, amount, simulate) : 0;
        }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
            return canExtract() ? send.extract(id, amount, simulate) : 0;
        }
    };
    final SimpleItemContainer manifest = new SimpleItemContainer(SLOTS);
    @Nullable DroneExchange.Parcel parcel;
    private long capacity = BASE_CAPACITY;
    private long rate = 10_000;
    private double speedFactor = 1, costFactor = 1;
    final BurstDrive burst = new BurstDrive();
    private int burstModules;
    private boolean touchedDown;
    private boolean fluid;
    private boolean controlPaused;
    @Nullable UpgradeRack fittings;
    boolean checking, interrupted;
    private int modules;
    long active, ticket;
    long relayKey, relayContact;
    @Nullable UUID relayOperator;
    private boolean forwarded;
    List<String> path = List.of(), arrivals = List.of();
    int next;
    int arrivingFluid;
    String arrivingType = "";
    private int selected;
    private final SimpleItemContainer input = new SimpleItemContainer(SLOTS);
    private final SimpleItemContainer output = new SimpleItemContainer(SLOTS);
    private final SimpleItemContainer tools = new SimpleItemContainer((short) 2);
    private final EnergyRate incoming = new EnergyRate();
    private long baseCost = 1024;
    private long distanceCost = 50;
    private int speed = 16;
    private int address = 1;
    private String filter = "";
    private boolean allFaces;
    private boolean direct;
    private long energy;
    private long ticks;
    private long received;
    private int distance;
    private double stow;
    private double flown;
    private float landingSeconds;
    private boolean dispatchPreview;
    boolean yieldNext;
    Status status = Status.UNLINKED;
    private float arriving;
    private float incomingDuration;
    private int incomingCount;
    private ItemStack sample = ItemStack.EMPTY;

    public DroneStation() {
        this(0);
    }

    private DroneStation(double stow) {
        this.stow = stow;
        for (short slot = 0; slot < SLOTS; slot++) {
            input.setSlotFilter(FilterActionType.ADD, slot, (action, container, index, stack) -> takes(stack));
        }
    }

    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public SimpleItemContainer tools() { return tools; }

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
    public boolean allFaces() { return allFaces; }
    public void allFaces(boolean value) { allFaces = value; }
    public boolean direct() { return direct; }
    public void direct(boolean value) { if (!carrying()) direct = value; }
    public boolean linked() { return routes() > 0; }
    public int routes() { return links.count() + remotes.size(); }
    public int selected() { return Math.floorMod(selected, Math.max(1, routes())); }
    public int modules() { return modules; }
    public boolean fluidEnabled() { return fluid; }
    public FluidPort sendTank() { return departure; }
    public FluidPort takeTank() { return take.output(); }

    /** Only for an immediate manual collection on the world thread. A cancelled flight needs its reserved tank. */
    @Nullable
    public FluidPort collectSend() { return carrying() ? null : send.output(); }
    public int fluidCargo() { return loaded() ? liquid.amount() : arrivingFluid; }
    public String fluidType() { return loaded() ? liquid.fluid() : arrivingType; }
    public boolean foreign() { return linked() && selected() >= links.count(); }
    public String remoteWorld() { return foreign() ? remotes.get(selected() - links.count()).world() : ""; }
    public long target() {
        if (!linked()) return 0;
        return foreign() ? remotes.get(selected() - links.count()).position() : links.position(selected());
    }

    long key(int index) {
        return index < links.count() ? links.key(index) : remotes.get(index - links.count()).key();
    }

    int indexOf(long key) {
        for (int i = 0; i < routes(); i++) if (key(i) == key) return i;
        return -1;
    }

    void select(long here, int i) {
        selected = i;
        distance = linked() ? Transmission.distance(here, target()) : 0;
    }

    boolean controlPaused() { return controlPaused; }

    void upgrades(UpgradeRack rack, int tps) {
        fittings = rack;
        modules = rack.used();
        fluid = rack.fluid();
        controlPaused = rack.paused();
        burstModules = rack.burst();
        speedFactor = rack.speedFactor() * burst.factor(burstModules, 1d / Math.max(1, tps));
        costFactor = rack.costFactor();
        capacity = BASE_CAPACITY + rack.capacityBonus();
        rate = 10_000L + rack.transferBonus();
    }

    boolean recharge(int tps) {
        return burst.advance(burstModules, touchedDown || status == Status.FLYING, 1d / Math.max(1, tps));
    }

    private static void copyFluid(FluidStore from, FluidStore to) { to.set(from.fluid(), from.amount()); }

    @Nullable @Override public FluidPort fluidPort(@Nullable Direction side) {
        // A single-port caller (such as a gravity feed) still needs a working inlet on a shared face.
        if (fluid && (allFaces || side == null || side.dy == 0)) return new Coupling(side, true, true);
        var ports = fluidPorts(side);
        return ports.isEmpty() ? null : ports.getFirst();
    }

    @Override public List<FluidPort> fluidPorts(@Nullable Direction side) {
        var ports = new ArrayList<FluidPort>(2);
        if ((allFaces || side != Direction.UP) && (fluid || take.amount() > 0)) {
            ports.add(side == Direction.UP ? new Coupling(side, false, true) : take.output());
        }
        if ((allFaces || side != Direction.DOWN) && departure.canInsert()) {
            ports.add(side == Direction.DOWN ? new Coupling(side, true, false) : departure);
        }
        // Removing a fluid module never strands an undelivered load.
        if (departure.canExtract() && send.amount() > 0) ports.add(departure);
        return ports;
    }

    /** Cached couplings must respect a later switch back to split faces. */
    private final class Coupling implements FluidPort {
        private final Direction side;
        private final boolean inlet, outlet;

        Coupling(@Nullable Direction side, boolean inlet, boolean outlet) {
            this.side = side;
            this.inlet = inlet;
            this.outlet = outlet;
        }

        @Override public boolean canInsert() { return inlet && (allFaces || side != Direction.DOWN) && departure.canInsert(); }
        @Override public boolean canExtract() { return outlet && (allFaces || side != Direction.UP); }
        @Override @Nonnull public String fluid() { return canExtract() ? take.fluid() : canInsert() ? send.fluid() : ""; }
        @Override public int amount() { return canExtract() ? take.amount() : canInsert() ? send.amount() : 0; }
        @Override public int capacity() { return VOLUME; }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            return canInsert() ? departure.insert(id, amount, simulate) : 0;
        }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
            return canExtract() ? take.extract(id, amount, simulate) : 0;
        }
    }
    public int distance() { return linked() ? distance : 0; }
    public long cost() { return Math.min(capacity, Math.round((baseCost + distanceCost * (long) Math.sqrt(distance())) * costFactor)); }

    /** Seconds on the paid flight clock. Both hatches use the sender's cruise speed. */
    public float duration() {
        if (landing()) return landingSeconds;
        if (incomingDuration > 0 && !carrying()) {
            return incomingDuration;
        }
        return linked() ? (float) (3 + Math.clamp(distance() / (double) speed, 1d, 12d) / speedFactor) : 0;
    }

    public float progress() { return loaded() ? (float) flown : arriving; }
    public float stowProgress() { return (float) stow; }
    public boolean stowed() { return stow == 1; }

    /** The hatch follows the same clock as the aircraft. The receiver runs this track in reverse. */
    public float doorOpen() {
        if (!stowed()) {
            float frame = STOW_FRAMES * stowProgress();
            return Math.clamp(Math.min((frame - 14) / 20, (94 - frame) / 25), 0f, 1f);
        }
        float seconds = (departing() ? progress() : 1 - progress()) * duration();
        return Math.clamp(Math.min(seconds, 1.30f - seconds) / .35f, 0f, 1f);
    }

    public long inputRate() { return Math.round(incoming.perTick(ticks)); }
    public Status status() { return status; }
    public String statusKey() { return "circuitry.customUI.droneStatus." + status.name().toLowerCase(Locale.ROOT); }
    private boolean loaded() { return !manifest.isEmpty() || liquid.amount() > 0; }
    public boolean landing() { return landingSeconds > 0; }
    public boolean carrying() { return !landing() && loaded(); }
    boolean departing() { return dispatchPreview || carrying(); }

    boolean waiting() { return !input.isEmpty() || send.amount() > 0; }

    /** Ordinary queues have priority. Leave Take available for manual collection until
     * the selected pad can accept it and both ends allow the next paid launch. */
    boolean forwarding() {
        if (carrying()) return forwarded;
        return !landing() && !waiting() && (!output.isEmpty() || take.amount() > 0)
            && relayOperator != null && relayKey != 0 && indexOf(relayKey) >= 0;
    }

    void arriving(List<String> stops) {
        arrivals = output.isEmpty() && take.amount() == 0 ? stops : DroneRelay.join(arrivals, stops);
    }

    boolean receiving() { return landing() || !dispatchPreview && (incomingCount > 0 || arrivingFluid > 0); }

    public int cargoCount() {
        if (!loaded()) {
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

    List<ItemStack> scatter() {
        settle();
        return contents();
    }

    public List<ItemStack> contents() {
        List<ItemStack> stacks = Containers.stacks(input);
        stacks.addAll(Containers.stacks(output));
        stacks.addAll(Containers.stacks(tools));
        if (parcel == null || !parcel.accepted()) stacks.addAll(Containers.stacks(manifest));
        return stacks;
    }

    private boolean allows(ItemStack stack) {
        return filter.isEmpty() || filter.equals(stack.getItemId());
    }

    /** Keep the departure slots free for the return of a cancelled flight. */
    public boolean takes(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && !carrying() && allows(stack);
    }

    /**
     * A module addresses one slot in the dispatch queue or the delivery tray. It may
     * retrieve an unsent stack even after a filter change. Only arrivals write the
     * delivery tray. A cached view must respect a later takeoff or cancellation.
     */
    @Nonnull
    public ItemPort slotPort(short slot, boolean outbound) {
        var tray = outbound ? input : output;
        boolean valid = slot >= 0 && slot < SLOTS;
        return new ItemPort() {
            @Override public boolean canInsert() { return valid && outbound && !carrying(); }
            @Override public boolean canExtract() { return valid && (!outbound || !carrying()); }

            private int room(ItemStack stack) {
                if (!canInsert() || !takes(stack) || !stack.isValid()
                        || !tray.canAddItemStackToSlot(slot, stack.withQuantity(1), false, true)) return 0;
                ItemStack held = tray.getItemStack(slot);
                if (ItemStack.isEmpty(held)) return stack.getItem().getMaxStack();
                return held.isStackableWith(stack) ? Math.max(0, stack.getItem().getMaxStack() - held.getQuantity()) : 0;
            }

            @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
                if (stacks.isEmpty()) return false;
                var first = stacks.getFirst();
                int space = room(first);
                for (var stack : stacks) {
                    if (space <= 0 || ItemStack.isEmpty(stack) || stack.getQuantity() > space
                            || !first.isStackableWith(stack)) return false;
                    space -= stack.getQuantity();
                }
                return true;
            }

            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
                int count = Math.min(room(stack), stack.getQuantity());
                if (count <= 0 || simulate) return Math.max(0, count);
                var result = tray.addItemStackToSlot(slot, stack.withQuantity(count), false, true);
                var left = result.getRemainder();
                return result.succeeded() ? count - (ItemStack.isEmpty(left) ? 0 : left.getQuantity()) : 0;
            }

            @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                if (max <= 0 || !canExtract()) return null;
                var held = tray.getItemStack(slot);
                if (ItemStack.isEmpty(held) || !filter.test(held) || !canExtract()
                        || !held.equals(tray.getItemStack(slot))) return null;
                int count = Math.min(max, held.getQuantity());
                if (!simulate && !tray.removeItemStackFromSlot(slot, count).succeeded()) return null;
                return held.withQuantity(count);
            }
        };
    }

    @Override
    public ItemPort port(@Nullable Direction side) {
        var trays = new ContainerPort(List.of(input), List.of(output));
        return new ItemPort() {
            @Override public boolean canInsert() { return (allFaces || side != Direction.DOWN) && !carrying(); }
            @Override public boolean canExtract() { return allFaces || side != Direction.UP; }
            @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
                return canInsert() && stacks.stream().allMatch(DroneStation.this::takes) && trays.canInsertAll(stacks);
            }
            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
                return canInsert() && takes(stack) ? trays.insert(stack, simulate) : 0;
            }
            @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                return canExtract() ? trays.extract(max, item -> canExtract() && filter.test(item) && canExtract(), simulate) : null;
            }
        };
    }

    void setEnergy(long amount) {
        energy = Math.clamp(amount, 0, PORTABLE_CAPACITY);
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.clamp(amount, 0, Math.max(0, Math.min(capacity - energy, rate - received)));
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
    public long getCapacity() { return Math.max(energy, capacity); }

    /** Until both ends are present, a saved partner remains paired and the route stays on hold. */
    private Status standby() {
        if (linked()) {
            return Status.UNLOADED;
        }
        return stow > 0 ? Status.RETRIEVING : Status.UNLINKED;
    }

    void beginTick(long here) {
        ticks++;
        interrupted = false;
        touchedDown = false;
        received = 0;
        clearInbound();
        if (!arrivals.isEmpty() && output.isEmpty() && take.amount() == 0) arrivals = List.of();
        if (relayKey != 0 && indexOf(relayKey) < 0) {
            relayKey = relayContact = 0;
            relayOperator = null;
        }
        select(here, active == 0 ? next : Math.max(0, indexOf(active)));
        status = standby();
    }

    void route(long here) {
        select(here, next);
        status = stowed() ? Status.IDLE : Status.STOWING;
    }

    /** A link change during motion reverses this same track from its current frame. */
    boolean moveBay(int tps) {
        boolean storing = linked();
        if (storing ? stowed() : stow == 0) {
            return false;
        }
        double step = 1.0 / (Math.max(1, tps) * STOW_SECONDS);
        stow += storing ? step : -step;
        if (stow >= 1 - 1e-9) {
            stow = 1;
        } else if (stow <= 1e-9) {
            stow = 0;
        }
        if (!storing) {
            status = standby();
        }
        return true;
    }

    private void clearInbound() {
        dispatchPreview = false;
        arriving = 0;
        incomingDuration = 0;
        incomingCount = arrivingFluid = 0;
        arrivingType = "";
        sample = ItemStack.EMPTY;
    }

    void inbound(DroneStation sender) {
        inbound(sender.progress(), sender.duration(), sender.cargo(), sender.cargoCount(), sender.fluidType(), sender.fluidCargo());
    }

    /** Mirror a committed flight for gauges and animation. The receiver alone can release its cargo. */
    void preview(float progress, float seconds, ItemStack first, int count, String fluid, int amount, boolean stopped) {
        inbound(progress, seconds, first, count, fluid, amount);
        dispatchPreview = true;
        status = stopped ? Status.PAUSED : Status.FLYING;
    }

    void inbound(float progress, float seconds, ItemStack first, int count, String fluid, int amount) {
        arriving = progress;
        incomingDuration = seconds;
        sample = first;
        incomingCount = count;
        arrivingType = fluid;
        arrivingFluid = amount;
    }

    Status check(DroneStation receiver) {
        return check(receiver.filter, !receiver.output.isEmpty(), receiver.fluid, receiver.take.fluid(), receiver.take.amount());
    }

    Status check(String otherFilter, boolean full, boolean fluids, String type, int amount) {
        boolean relay = forwarding();
        var load = carrying() ? manifest : relay ? output : input;
        var tank = carrying() ? liquid : relay ? take : send;
        if (load.isEmpty() && tank.amount() == 0) {
            return Status.IDLE;
        }
        for (short i = 0; i < SLOTS; i++) {
            var stack = load.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && (!allows(stack) || !otherFilter.isEmpty() && !otherFilter.equals(stack.getItemId()))) {
                return Status.FILTERED;
            }
        }
        if (tank.amount() > 0 && (!fluid || !fluids)) return Status.FLUID;
        if (!load.isEmpty() && full || tank.amount() > 0
                && (amount > VOLUME - tank.amount() || amount > 0 && !type.equals(tank.fluid()))) {
            return Status.FULL;
        }
        return !carrying() && energy < cost() ? Status.NO_ENERGY : Status.FLYING;
    }

    void launch(String world, long pos) {
        active = key(selected());
        ticket = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        forwarded = forwarding();
        path = DroneRelay.depart(world, pos, forwarded ? arrivals : List.of());
        var tray = forwarded ? output : input;
        var tank = forwarded ? take : send;
        copyFluid(tank, liquid);
        tank.set("", 0);
        Containers.copy(tray, manifest);
        tray.clear();
        if (forwarded) arrivals = List.of();
        energy -= cost();
        flown = 0;
    }

    /** The route, filters, two outlets and payment have already been checked on this world thread. */
    void commit(DroneStation receiver) {
        receiver.reserve(active, ticket, duration(), payload(), liquid.fluid(), liquid.amount(), path);
        complete();
        yieldNext = true;
    }

    record Cargo(short slot, ItemStack stack) {
        void store(SimpleItemContainer tray) { tray.setItemStackForSlot(slot, stack, false); }
    }

    /** Keep the original slot across direct and remote handoffs, including sparse loads. */
    List<Cargo> payload() {
        var items = new ArrayList<Cargo>();
        for (short slot = 0; slot < SLOTS; slot++) {
            var stack = manifest.getItemStack(slot);
            if (!ItemStack.isEmpty(stack)) items.add(new Cargo(slot, stack));
        }
        return List.copyOf(items);
    }

    void reserve(long key, long number, float duration, List<Cargo> items, String id, int amount, List<String> stops) {
        path = stops;
        active = key;
        ticket = number;
        landingSeconds = duration;
        flown = 0;
        for (var cargo : items) cargo.store(manifest);
        liquid.set(id, amount);
        status = Status.RECEIVING;
    }

    /** A committed shipment owns the reserved space even if the sender, route or module has gone. */
    boolean land() {
        if (!landing()) return false;
        if (!manifest.isEmpty() && !output.isEmpty()
                || liquid.amount() > 0 && take.insert(liquid.fluid(), liquid.amount(), true) != liquid.amount()) {
            status = Status.FULL;
            return false;
        }
        arriving(path);
        take.insert(liquid.fluid(), liquid.amount(), false);
        if (!manifest.isEmpty()) Containers.copy(manifest, output);
        complete();
        yieldNext = false;
        status = linked() ? Status.IDLE : standby();
        return true;
    }

    boolean advance(int tps) {
        flown = Math.min(1, flown + 1.0 / (Math.max(1, tps) * duration()));
        return flown >= 1 - 1e-9;
    }

    /** Called after checking both routes and the empty collection tray on the same world tick. */
    void deliver(DroneStation receiver) {
        receiver.arriving(path);
        receiver.take.insert(liquid.fluid(), liquid.amount(), false);
        unload(receiver.output);
        yieldNext = true;
        receiver.yieldNext = false;
        receiver.status = Status.IDLE;
        touchdown();
    }

    /** The last paid tick still uses the sender's drive, even though the display is already idle. */
    void touchdown() {
        touchedDown = true;
        status = Status.IDLE;
    }

    void cancel() {
        settle();
        if (carrying() && forwarded) {
            // A simultaneous paired delivery from another world can already occupy Take.
            // Keep the cancelled manifest under its retired key until it can return intact.
            if (!output.isEmpty() || take.amount() != 0) {
                status = Status.FULL;
                return;
            }
            arrivals = path.isEmpty() ? List.of() : List.copyOf(path.subList(0, path.size() - 1));
            copyFluid(liquid, take);
            unload(output);
        } else if (carrying() && input.isEmpty() && send.amount() == 0) {
            copyFluid(liquid, send);
            unload(input);
        }
        clearInbound();
        distance = 0;
        status = standby();
    }

    /** Revoke a pending handoff or honour its single acknowledgement before any refund or removal. */
    void settle() {
        if (parcel == null) return;
        if (parcel.withdraw()) {
            complete();
            yieldNext = true;
        }
        parcel = null;
    }

    private void unload(SimpleItemContainer tray) {
        // All dispatch slots are reserved and empty. A late filter edit must never eat a return.
        Containers.copy(manifest, tray);
        complete();
    }

    private void complete() {
        next = Math.floorMod(selected() + 1, Math.max(1, routes()));
        manifest.clear();
        liquid.set("", 0);
        active = ticket = 0;
        forwarded = false;
        path = List.of();
        flown = 0;
        landingSeconds = 0;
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
        DroneStation copy = new DroneStation(stow);
        copy.copySettingsFrom(this);
        copy.waypoint = waypoint;
        copy.links.restore(links.save());
        copy.remotes.addAll(remotes);
        copy.active = active;
        copy.relayKey = relayKey;
        copy.relayOperator = relayOperator;
        copy.relayContact = relayContact;
        copy.forwarded = forwarded;
        copy.arrivals = arrivals;
        copy.path = path;
        copy.ticket = ticket;
        copy.next = next;
        copy.selected = selected;
        copyFluid(send, copy.send);
        copyFluid(take, copy.take);
        copyFluid(liquid, copy.liquid);
        copy.status = copy.standby();
        copy.address = address;
        copy.filter = filter;
        copy.allFaces = allFaces;
        copy.direct = direct;
        copy.energy = energy;
        copy.burst.restore(burst.seconds());
        copy.distance = distance;
        copy.flown = flown;
        copy.landingSeconds = landingSeconds;
        copy.yieldNext = yieldNext;
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        Containers.copy(tools, copy.tools);
        Containers.copy(manifest, copy.manifest);
        if (parcel != null && parcel.accepted()) copy.complete();
        return copy;
    }
}
