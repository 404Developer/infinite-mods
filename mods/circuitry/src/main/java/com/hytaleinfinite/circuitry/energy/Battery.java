package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.CarriedPower;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** "CircuitryBattery": stores energy and lets it in and out at a limited rate. */
public final class Battery implements Component<ChunkStore>, CarriedPower.Device, EnergyLookup.InputPorts,
        ItemPorts.Station, BlockConfigSync.Configurable<Battery> {
    @Override public boolean advance(float seconds, boolean powered) {
        tick(powered, Math.max(1, Math.round(1f / seconds)));
        return chargeItem();
    }

    public static final String ID = "CircuitryBattery";
    public static final String CRYSTAL = "Circuitry_Phase_Crystal";
    static final int SOCKETS = 8;
    private static final long EXTRA_CAPACITY = 2_000_000;
    private static final long EXTRA_INPUT = 2_000;
    static final long CRYSTAL_INPUT = 10;

    public static final BuilderCodec<Battery> CODEC = BuilderCodec.builder(Battery.class, Battery::new)
        .documentation("Stores energy for Infinite machines.")
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (b, v) -> b.capacity = v, b -> b.capacity)
        .documentation("Most energy it holds.")
        .add()
        .append(new KeyedCodec<>("MaxTransfer", Codec.LONG), (b, v) -> b.maxTransfer = v, b -> b.maxTransfer)
        .documentation("Most energy that goes in or out in one transfer.")
        .add()
        .append(new KeyedCodec<>("Large", Codec.BOOLEAN), (b, v) -> b.large = v, b -> b.large)
        .documentation("Has eight capacitor sockets, separate input connections and one output limit.")
        .add()
        .append(new KeyedCodec<>("Portable", Codec.BOOLEAN), (b, v) -> b.portable = v, b -> b.portable)
        .documentation("High capacity case with a charging socket.").add()
        .append(new KeyedCodec<>("Socket", SimpleItemContainer.CODEC), (b, v) -> Containers.copy(v, b.socket), b -> b.socket)
        .documentation("Equipment, a Phase Crystal or a stored stack.").add()
        .append(new KeyedCodec<>("SocketBuffer", Codec.BOOLEAN), (b, v) -> b.buffer = v, b -> b.buffer)
        .documentation("Accept a normal stack and allow collection through any face.").add()
        .append(new KeyedCodec<>("OutputLimit", Codec.LONG), (b, v) -> b.output = v, b -> b.output)
        .documentation("User limit on energy supplied per tick. Negative means full output.")
        .add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (b, v) -> b.energy = v, b -> b.energy)
        .documentation("Energy stored now.")
        .add()
        .build();

    private long capacity = 100_000;
    private long maxTransfer = 1_000;
    private long energy;
    private boolean large;
    private long output = -1;
    private int sockets;
    private int capacitors, acceptors, extenders;
    private float quality = 1;
    private boolean portable, buffer;
    private long socketVersion;
    private final SimpleItemContainer socket = new SimpleItemContainer((short) 1);

    @Override public boolean releaseForTransfer() {
        energy = 0;
        socket.clear();
        socketVersion++;
        return true;
    }

    public SimpleItemContainer socket() { return socket; }
    @Override public List<ItemStack> contents() { return Containers.stacks(socket); }
    public boolean expandable() { return large || portable; }
    @Override public boolean separateInputs() { return expandable(); }
    public int capacitors() { return capacitors; }
    public int extenders() { return extenders; }
    public int acceptors() { return acceptors; }

    public boolean chargeable(ItemStack stack) {
        return expandable() && ChargingSocket.accepts(stack);
    }

    public boolean buffer() { return expandable() && buffer; }
    public long socketVersion() { return socketVersion; }

    public boolean takes(@Nullable ItemStack stack) {
        return buffer() ? ChargingSocket.storable(stack) : chargeable(stack);
    }

    /** A pending service job or stored stack keeps its collection rules until it leaves. */
    public boolean changeSocket(long expected) {
        if (expected != socketVersion || !expandable() || !socket.isEmpty()) return false;
        buffer = !buffer;
        socketVersion++;
        return true;
    }

    @Override @Nullable
    public ItemPort port(@Nullable Direction side) {
        long expected = socketVersion;
        return expandable() ? new ChargingSocket(socket, () -> expandable() && expected == socketVersion, false, buffer) : null;
    }

    @Override @Nullable
    public ItemPort handPort(Direction side, @Nullable ItemStack held) {
        var items = port(side);
        return items != null && ItemStack.isEmpty(held) ? items.outputsOnly() : items;
    }

    private boolean chargeItem() {
        var item = socket.getItemStack((short) 0);
        if (!chargeable(item)) return false;
        if (CRYSTAL.equals(item.getItemId())) return insert(CRYSTAL_INPUT, false) > 0;
        if (outputPaused) return false;
        long add = ChargingSocket.charge(socket, Math.min(maxTransfer(), energy));
        if (add <= 0) return false;
        // The socket is internal. Include its draw on the graph without spending the external output budget.
        energy -= add;
        charged = add;
        return true;
    }

    void rack(UpgradeRack rack, float grade) {
        quality = Math.max(1, grade);
        capacitors = Math.max(Integer.bitCount(sockets), rack.capacitors());
        acceptors = rack.acceptors();
        extenders = rack.bankExtenders();
    }
    private long received, sent, charged;
    private int deposits;
    private boolean outputPaused;
    private Long2LongOpenHashMap inputs;
    private final EnergyHistory history = new EnergyHistory();

    /** Ticks since it loaded. */
    private long ticks;

    public Battery() {}

    private Battery(Battery other) {
        copySettingsFrom(other);
        energy = other.energy;
        output = other.output;
        buffer = other.buffer;
        sockets = other.sockets;
        quality = other.quality;
        capacitors = other.capacitors;
        acceptors = other.acceptors;
        extenders = other.extenders;
        Containers.copy(other.socket, socket);
    }

    @Override
    public void copySettingsFrom(@Nonnull Battery template) {
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        large = template.large;
        portable = template.portable;
        setEnergy(energy);
    }

    /** Sets how much energy it holds, none of which counts as having gone in or out. */
    public void setEnergy(long amount) {
        energy = Math.max(0, Math.min(amount, portableCapacity()));
    }

    public long portableCapacity() {
        return capacity + UpgradeRack.maxStorageBonus(large ? 36 : portable ? 14 : 0);
    }

    public boolean large() {
        return large;
    }

    boolean checkSockets() {
        // Acceptor ports must be renewed every tick, including those packed into Hearts.
        return acceptors > 0 || ticks % 5 == 0;
    }

    void setExpansionMask(int mask) {
        sockets = mask;
        capacitors = Integer.bitCount(mask);
    }

    /** Four sockets on the left followed by four on the right, bottom row first. */
    public int expansionMask() {
        return sockets;
    }

    /** Physical room with the current capacitors, excluding any charge waiting to drain. */
    public long fittedCapacity() {
        return capacity + capacitors * EXTRA_CAPACITY + 500_000L * acceptors + UpgradeRack.BANK_CAPACITY * extenders;
    }

    private long transferBonus() {
        return capacitors * EXTRA_INPUT + 5_000L * acceptors + UpgradeRack.BANK_TRANSFER * extenders;
    }

    public long inputLimit() {
        return maxTransfer + transferBonus();
    }

    public long outputLimit() {
        return !expandable() || output < 0 ? maxTransfer() : Math.min(output, maxTransfer());
    }

    public void setOutputLimit(long limit) {
        if (expandable()) {
            output = Math.clamp(limit, 0L, maxTransfer());
        }
    }

    /** Close the last tick before the next push. All output faces share the user's limit. */
    private void tick(boolean powered, int tps) {
        outputPaused = powered;
        ticks++;
        history.tick(tps, energy, received, sent + charged, deposits);
        received = sent = charged = 0;
        deposits = 0;
        if (inputs != null) inputs.clear();
    }

    public EnergyHistory history() { return history; }

    /** One-second averages in E per tick, newest first. */
    public long netSample(int age) {
        return netSample(age, 1);
    }

    /** Average only the recorded seconds, including a partial interval after a fresh load. */
    public long netSample(int age, int seconds) {
        return history.sample(age, seconds).net();
    }

    public long maxTransfer() {
        return Math.round(maxTransfer * (double) quality) + transferBonus();
    }

    /** Energy going in each tick, over the last second. */
    public float inPerTick() {
        return history.perTick(true, received, sent + charged);
    }

    /** Energy going out each tick, over the last second. */
    public float outPerTick() {
        return history.perTick(false, received, sent + charged);
    }

    @Override
    public long insert(long amount, boolean simulate) {
        return charge(amount, simulate, expandable() ? received : 0);
    }

    @Override
    public long insertFrom(long neighbour, long amount, boolean simulate) {
        if (!expandable()) return insert(amount, simulate);
        long used = inputs == null ? 0 : inputs.get(neighbour);
        long accepted = charge(amount, simulate, used);
        if (!simulate && accepted > 0) {
            if (inputs == null) inputs = new Long2LongOpenHashMap(4);
            inputs.put(neighbour, used + accepted);
        }
        return accepted;
    }

    private long charge(long amount, boolean simulate, long used) {
        long accepted = Math.max(0, Math.min(amount, Math.min(inputLimit() - used, fittedCapacity() - energy)));
        if (!simulate && accepted > 0) {
            energy += accepted;
            received += accepted;
            deposits++;
        }
        return accepted;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        if (outputPaused) return 0;
        long given = Math.max(0, Math.min(amount, Math.min(outputLimit() - (expandable() ? sent : 0), energy)));
        if (!simulate && given > 0) {
            energy -= given;
            sent += given;
        }
        return given;
    }

    @Override
    public long getAmount() {
        return energy;
    }

    @Override
    public long getCapacity() {
        // Preserve excess charge when a capacitor comes off. It can only drain.
        return Math.max(energy, fittedCapacity());
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Battery(this);
    }
}
