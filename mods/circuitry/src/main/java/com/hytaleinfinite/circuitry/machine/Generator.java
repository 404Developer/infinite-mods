package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.protocol.ItemResourceType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "CircuitryGenerator": burns what furnaces burn, and for as long, to make energy. It holds what's
 * not taken from it, and stops burning while it's full, so that no fuel is wasted.
 */
public final class Generator implements Component<ChunkStore>, EnergyStorage, ItemPorts, BlockConfigSync.Configurable<Generator> {
    public static final String ID = "CircuitryGenerator";

    public static final BuilderCodec<Generator> CODEC = BuilderCodec.builder(Generator.class, Generator::new)
        .documentation("Burns fuel to make energy.")
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (g, v) -> g.capacity = v, g -> g.capacity)
        .documentation("Most energy it holds.")
        .add()
        .append(new KeyedCodec<>("MaxTransfer", Codec.LONG), (g, v) -> g.maxTransfer = v, g -> g.maxTransfer)
        .documentation("Most energy that it gives out in a tick.")
        .add()
        .append(new KeyedCodec<>("EnergyPerTick", Codec.LONG), (g, v) -> g.energyPerTick = v, g -> g.energyPerTick)
        .documentation("Energy it makes each tick while it burns.")
        .add()
        .append(new KeyedCodec<>("BurnSpeed", Codec.DOUBLE), (g, v) -> g.burnSpeed = v, g -> g.burnSpeed)
        .documentation("How many times as fast as a furnace it burns its fuel.")
        .add()
        .append(new KeyedCodec<>("FuelSlots", Codec.INTEGER), (g, v) -> g.fuelSlots = v, g -> g.fuelSlots)
        .documentation("How many slots for fuel it has, up to 4.")
        .add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (g, v) -> g.energy = v, g -> g.energy)
        .documentation("Energy stored now.")
        .add()
        .append(new KeyedCodec<>("Fuel", SimpleItemContainer.CODEC), (g, v) -> Containers.copy(v, g.fuel), g -> g.fuel)
        .documentation("What it has to burn.")
        .add()
        .append(new KeyedCodec<>("Burning", Codec.DOUBLE), (g, v) -> g.burning = v, g -> g.burning)
        .documentation("How much longer what it's burning lasts, in seconds.")
        .add()
        .append(new KeyedCodec<>("BurnTime", Codec.DOUBLE), (g, v) -> g.burnTime = v, g -> g.burnTime)
        .documentation("How long that lasts in all.")
        .add()
        .build();

    /** What marks an item as fuel for the game's own furnaces. */
    private static final String FUEL = "Fuel";
    /** Less time than this, in seconds, is none: it's only what's lost in adding up. */
    private static final double NO_TIME = 1e-6;
    /** How long it looks lit after it last burned, in ticks: one that's nearly full burns on and off. */
    private static final int LIT_TICKS = 30;
    /** The most slots for fuel that a generator has. */
    public static final int MAX_FUEL_SLOTS = 4;

    private long capacity = 100_000;
    private long maxTransfer = 512;
    private long energyPerTick = 64;
    private double burnSpeed = 1;
    private int fuelSlots = 1;
    private long energy;
    /** What it has to burn, in the first of these slots: as many of them as it has. */
    private final SimpleItemContainer fuel = new SimpleItemContainer((short) MAX_FUEL_SLOTS);
    private double burning;
    private double burnTime;

    /** Ticks since it loaded, the last of them that it burned on, and how much it made and gave on each. */
    private long ticks;
    private long burned = Long.MIN_VALUE / 2;
    private final EnergyRate made = new EnergyRate();
    private final EnergyRate out = new EnergyRate();

    public Generator() {
        for (short slot = 0; slot < MAX_FUEL_SLOTS; slot++) {
            fuel.setSlotFilter(FilterActionType.ADD, slot, (action, container, at, stack) -> at < fuelSlots && burnTime(stack) > 0);
        }
    }

    private Generator(Generator other) {
        this();
        copySettingsFrom(other);
        energy = other.energy;
        Containers.copy(other.fuel, fuel);
        burning = other.burning;
        burnTime = other.burnTime;
    }

    @Override
    public void copySettingsFrom(@Nonnull Generator template) {
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        energyPerTick = template.energyPerTick;
        burnSpeed = template.burnSpeed;
        fuelSlots = template.fuelSlots;
        energy = Math.min(energy, capacity);
    }

    /** How long one of these burns, in seconds: 0 if it doesn't. */
    public static double burnTime(@Nullable ItemStack stack) {
        Item item = ItemStack.isEmpty(stack) ? null : stack.getItem();
        ItemResourceType[] types = item == null ? null : item.getResourceTypes();
        if (types != null) {
            for (ItemResourceType type : types) {
                if (FUEL.equals(type.id)) {
                    return Math.max(0, item.getFuelQuality());
                }
            }
        }
        return 0;
    }

    /** Burns for a tick of so many seconds, if it has room for what that makes. Returns whether it did. */
    boolean burn(double seconds) {
        ticks++;
        if (isFull() || burning <= 0 && !light()) {
            return false;
        }
        burning -= seconds * burnSpeed;
        if (burning < NO_TIME) {
            burning = 0;
        }
        long amount = Math.min(energyPerTick, capacity - energy);
        energy += amount;
        made.add(ticks, amount);
        burned = ticks;
        return true;
    }

    /** Sets light to the next of its fuel. Returns false if there's none. */
    private boolean light() {
        for (short slot = 0; slot < MAX_FUEL_SLOTS; slot++) {
            double time = burnTime(fuel.getItemStack(slot));
            if (time > 0 && fuel.removeItemStackFromSlot(slot, 1).succeeded()) {
                burning = time;
                burnTime = time;
                return true;
            }
        }
        return false;
    }

    /** What it has to burn, in the first {@link #fuelSlots()} of its slots. */
    @Nonnull
    public SimpleItemContainer fuel() {
        return fuel;
    }

    /** How many slots for fuel it has. */
    public int fuelSlots() {
        return Math.max(1, Math.min(fuelSlots, MAX_FUEL_SLOTS));
    }

    public boolean isFull() {
        return energy >= capacity;
    }

    /** A full generator can still have fuel in the burner and light in the model. */
    boolean generatedLastTick() {
        return burned == ticks;
    }

    /** Whether it looks lit: whether it burns, or did a moment ago. */
    public boolean isLit() {
        return ticks - burned <= LIT_TICKS;
    }

    /** How much longer what it's burning lasts, in seconds: 0 if it isn't burning anything. */
    public double burning() {
        return burning / Math.max(0.01, burnSpeed);
    }

    /** How much longer it can burn with all the fuel it has, in seconds. */
    public double fuelLeft() {
        double left = burning;
        for (short slot = 0; slot < MAX_FUEL_SLOTS; slot++) {
            ItemStack stack = fuel.getItemStack(slot);
            left += ItemStack.isEmpty(stack) ? 0 : burnTime(stack) * stack.getQuantity();
        }
        return left / Math.max(0.01, burnSpeed);
    }

    /** How much of what it's burning there's left, from 0 to 1. */
    public double burningShare() {
        return burning <= 0 || burnTime <= 0 ? 0 : Math.min(1, burning / burnTime);
    }

    /** Energy it makes each tick, over the last second. */
    public float madePerTick() {
        return made.perTick(ticks);
    }

    /** Energy going out each tick, over the last second. */
    public float outPerTick() {
        return out.perTick(ticks);
    }

    long maxTransfer() {
        return maxTransfer;
    }

    /** Sets how much energy it holds, none of which counts as having been made. */
    public void setEnergy(long amount) {
        energy = Math.max(0, Math.min(amount, capacity));
    }

    @Override
    public long insert(long amount, boolean simulate) {
        return 0;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        long given = Math.max(0, Math.min(amount, Math.min(maxTransfer, energy)));
        if (!simulate) {
            energy -= given;
            out.add(ticks, given);
        }
        return given;
    }

    @Override
    public long getAmount() {
        return energy;
    }

    @Override
    public long getCapacity() {
        return capacity;
    }

    @Override
    public boolean canInsert() {
        return false;
    }

    /** Any side takes fuel. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new ContainerPort(List.of(fuel), List.of());
    }

    /** All the items it holds. */
    @Nonnull
    public List<ItemStack> contents() {
        return Containers.stacks(fuel);
    }

    /** What the probe says of it. */
    void inspect(@Nonnull List<String> lines) {
        if (isFull()) {
            lines.add("Full, so it burns nothing");
        } else if (burning > 0) {
            lines.add("Making: " + Format.number(energyPerTick) + " E per tick, for " + (int) Math.ceil(burning()) + " s more");
        } else {
            lines.add("Nothing to burn");
        }
        for (ItemStack stack : contents()) {
            lines.add("Fuel: " + Format.items(stack));
        }
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Generator(this);
    }
}
