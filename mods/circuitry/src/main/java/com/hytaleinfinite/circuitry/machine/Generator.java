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
import com.hytaleinfinite.api.energy.CarriedPower;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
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
 * The small generator burns furnace fuel. The large generator also has a liquid inlet and
 * two module sockets. The current charge stays in the burner until it is spent.
 */
public final class Generator implements Component<ChunkStore>, CarriedPower.Device, ItemPorts.Station, FluidPorts, BlockConfigSync.Configurable<Generator> {
    @Override public boolean advance(float seconds, boolean powered) {
        if (large) modules(null, null);
        return burn(seconds, large && powered, null);
    }

    public static final String ID = "CircuitryGenerator";
    public static final int LIQUID_CAPACITY = 4_000;
    public static final int LIQUID_BATCH = 100;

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
        .append(new KeyedCodec<>("LiquidFuel", Codec.BOOLEAN), (g, v) -> g.large = v, g -> g.large)
        .documentation("Accept liquid fuel in the large generator.").add()
        .append(new KeyedCodec<>("Tank", FluidStore.CODEC), (g, v) -> g.tank.set(v.fluid(), v.amount()), g -> g.tank)
        .documentation("Liquid waiting to burn.").add()
        .append(new KeyedCodec<>("BurningFluid", Codec.STRING), (g, v) -> g.burningFluid = v, g -> g.burningFluid)
        .documentation("Liquid already in the burner, or empty for solid fuel.").add()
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
    private boolean large;
    private boolean paused;
    private int boilerCount;
    private String burningFluid = "";
    private int speedModules;
    private int efficiencyModules;
    private int capacitors;
    private long sent;
    private final FluidStore tank = new FluidStore(LIQUID_CAPACITY);
    private final FluidPort liquid = new FluidPort() {
        @Override @Nonnull public String fluid() { return tank.fluid(); }
        @Override public int amount() { return tank.amount(); }
        @Override public int capacity() { return large ? LIQUID_CAPACITY : 0; }
        @Override public boolean canInsert() { return large; }
        @Override public boolean canExtract() { return large; }
        @Override public int insert(@Nonnull String fluid, int amount, boolean simulate) {
            return large && liquidSeconds(fluid) > 0 ? tank.insert(fluid, amount, simulate) : 0;
        }
        @Override public int extract(@Nonnull String fluid, int amount, boolean simulate) {
            return large ? tank.extract(fluid, amount, simulate) : 0;
        }
    };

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
        tank.set(other.tank.fluid(), other.tank.amount());
        burningFluid = other.burningFluid;
    }

    @Override
    public void copySettingsFrom(@Nonnull Generator template) {
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        energyPerTick = template.energyPerTick;
        burnSpeed = template.burnSpeed;
        fuelSlots = template.fuelSlots;
        large = template.large;
        restoreEnergy(energy);
    }

    @Nonnull public FluidPort liquid() { return liquid; }
    public boolean paused() { return paused; }
    public boolean large() { return large; }
    @Nonnull public String burningFluid() { return burningFluid; }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return large ? liquid : null;
    }

    /** Seconds generated by a 100 mB charge at normal speed. */
    public static int liquidSeconds(@Nonnull String fluid) {
        return switch (fluid) {
            case "CrudeOil" -> 1;
            case "HeavyOil", "Naphtha", "Biofuel" -> 2;
            case "Diesel" -> 4;
            default -> 0;
        };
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
    boolean burn(double seconds, boolean disabled, @Nullable SteamBoiler.Jackets boilers) {
        ticks++;
        sent = 0;
        boilerCount = boilers == null ? 0 : boilers.second() == null ? 1 : 2;
        paused = disabled;
        if (paused) {
            burned = Long.MIN_VALUE / 2;
            return false;
        }
        long rate = generationRate();
        long room = boilers == null ? fittedCapacity() - energy : boilers.room();
        if (room <= 0 || rate <= 0 || burning <= 0 && !light()) {
            return false;
        }
        long amount = Math.min(rate, room);
        double spent = seconds * (burningFluid.isEmpty() ? burnSpeed : 1) / burnFactor();
        if (large) {
            // A partly filled buffer or a partial final tick only spends the work it can produce.
            amount = Math.min(amount, Math.round(rate * Math.min(1, burning / spent)));
            spent *= Math.min(1, room / (double) rate);
        }
        burning -= spent;
        if (burning < NO_TIME) {
            burning = 0;
            burningFluid = "";
        }
        if (boilers == null) {
            energy += amount;
            made.add(ticks, amount);
        } else {
            boilers.boil(amount);
        }
        burned = ticks;
        return true;
    }

    /** Sets light to the next of its fuel. Returns false if there's none. */
    private boolean light() {
        String fluid = tank.fluid();
        int duration = liquidSeconds(fluid);
        if (large && duration > 0 && tank.amount() >= LIQUID_BATCH) {
            tank.extract(fluid, LIQUID_BATCH, false);
            burningFluid = fluid;
            burning = burnTime = duration;
            return true;
        }
        for (short slot = 0; slot < MAX_FUEL_SLOTS; slot++) {
            double time = burnTime(fuel.getItemStack(slot));
            if (time > 0 && fuel.removeItemStackFromSlot(slot, 1).succeeded()) {
                burningFluid = "";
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
        return energy >= fittedCapacity();
    }

    public boolean boiling() { return boilerCount > 0; }
    public int boilerCount() { return boilerCount; }

    /** A full generator can still have fuel in the burner and light in the model. */
    public boolean generatedLastTick() {
        return burned == ticks;
    }

    /** Whether it looks lit: whether it burns, or did a moment ago. */
    public boolean isLit() {
        return ticks - burned <= LIT_TICKS;
    }

    /** How much longer what it's burning lasts, in seconds: 0 if it isn't burning anything. */
    public double burning() {
        return burning * burnFactor() / (burningFluid.isEmpty() ? Math.max(0.01, burnSpeed) : 1);
    }

    /** How much longer it can burn with all the fuel it has, in seconds. */
    public double fuelLeft() {
        double left = 0;
        for (short slot = 0; slot < MAX_FUEL_SLOTS; slot++) {
            ItemStack stack = fuel.getItemStack(slot);
            left += ItemStack.isEmpty(stack) ? 0 : burnTime(stack) * stack.getQuantity();
        }
        double charges = large ? (tank.amount() / LIQUID_BATCH) * liquidSeconds(tank.fluid()) : 0;
        return burning() + (charges + left / Math.max(0.01, burnSpeed)) * burnFactor();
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

    void modules(@Nullable MachineModule.Kind front, @Nullable MachineModule.Kind rear) {
        speedModules = efficiencyModules = capacitors = 0;
        fit(front);
        fit(rear);
    }

    private void fit(@Nullable MachineModule.Kind kind) {
        switch (kind) {
            case SPEED -> speedModules++;
            case EFFICIENCY -> efficiencyModules++;
            case CAPACITOR -> capacitors++;
            case null -> {}
        }
    }

    public int speedModules() { return speedModules; }
    public int efficiencyModules() { return efficiencyModules; }
    public int capacitors() { return capacitors; }
    public float speedFactor() { return 1 + speedModules * .5f; }
    public long generationRate() { return energyPerTick * (2 + speedModules) / 2; }
    public long outputLimit() { return maxTransfer + capacitors * MachineModule.EXTRA_INPUT; }
    public long fittedCapacity() { return capacity + capacitors * MachineModule.EXTRA_CAPACITY; }

    /** Faster burners spend a charge earlier. Efficiency modules offset the speed penalty. */
    public double burnFactor() {
        int balance = efficiencyModules - speedModules;
        return (5 + Math.max(0, balance)) / ((5 + Math.max(0, -balance)) * (double) speedFactor());
    }

    long available() {
        return paused ? 0 : Math.min(energy, Math.max(0, outputLimit() - sent));
    }

    /** Sets how much energy it holds, none of which counts as having been made. */
    public void setEnergy(long amount) {
        energy = Math.clamp(amount, 0L, fittedCapacity());
    }

    /** A carried generator can hold its old charge until the two sockets are available again. */
    public void restoreEnergy(long amount) {
        energy = Math.clamp(amount, 0L, capacity + (large ? 2 * MachineModule.EXTRA_CAPACITY : 0));
    }

    @Override
    public long insert(long amount, boolean simulate) {
        return 0;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        long given = Math.max(0, Math.min(amount, available()));
        if (!simulate) {
            energy -= given;
            if (large) {
                sent += given;
            }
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
        return Math.max(energy, fittedCapacity());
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
        if (paused) {
            lines.add("Paused by a signal");
        } else if (boiling()) {
            lines.add(generatedLastTick() ? "Sending heat to the Steam Boiler" : "Steam Boiler fitted, check water, steam and fuel");
        } else if (isFull()) {
            lines.add("Full, so it burns nothing");
        } else if (burning > 0) {
            lines.add("Making: " + Format.number(generationRate()) + " E per tick, for " + (int) Math.ceil(burning()) + " s more");
            if (!burningFluid.isEmpty()) {
                lines.add("Burning " + FluidContainers.name(burningFluid));
            }
        } else {
            lines.add(large ? "Needs solid fuel or " + LIQUID_BATCH + " mB of liquid fuel" : "Nothing to burn");
        }
        if (large) {
            lines.add((tank.amount() == 0 ? "Empty tank" : FluidContainers.name(tank.fluid())) + " · " + Format.number(tank.amount())
                + " / " + Format.number(tank.capacity()) + " mB");
            lines.add(speedModules + " speed · " + efficiencyModules + " efficiency · " + capacitors + " capacitors");
            if (energy > fittedCapacity()) {
                lines.add("Waiting for stored energy to fall below " + Format.number(fittedCapacity()) + " E");
            }
        }
        for (ItemStack stack : contents()) {
            lines.add("Fuel: " + Format.items(stack));
        }
    }

    @Override
    public Generator clone() {
        return new Generator(this);
    }
}
