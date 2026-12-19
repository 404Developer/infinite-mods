package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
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
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One reserve and one burner per tower. Only the controller owns the fuel in the burner. */
public final class CompactGenerator implements BlockConfigSync.Configurable<CompactGenerator>, EnergyStorage, ItemPorts.Station, FluidPorts {
    public static final String ID = "CircuitryCompactGenerator";
    public static final int LAVA_BATCH = 100;
    public static final int TANK_CAPACITY = 4_000;
    public static final int BIO_SECONDS = 15;
    public static final int LAVA_SECONDS = 6;
    private static final int DOUGH_SECONDS = 270;
    private static final int SOCKETS = 2;
    private static final String FLUID = "Lava";

    public static final BuilderCodec<CompactGenerator> CODEC = BuilderCodec.builder(CompactGenerator.class, CompactGenerator::new)
        .documentation("Makes energy from crops or lava.")
        .append(new KeyedCodec<>("Lava", Codec.BOOLEAN), (g, v) -> g.lava = v, CompactGenerator::lava)
        .documentation("Use a lava inlet in place of the crop slot.").add()
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (g, v) -> g.capacity = Math.max(0, v), g -> g.capacity)
        .documentation("Energy the controller can hold.").add()
        .append(new KeyedCodec<>("MaxTransfer", Codec.LONG), (g, v) -> g.maxTransfer = Math.max(0, v), g -> g.maxTransfer)
        .documentation("Energy available to all output faces together per tick.").add()
        .append(new KeyedCodec<>("EnergyPerTick", Codec.LONG), (g, v) -> g.energyPerTick = Math.max(0, v), g -> g.energyPerTick)
        .documentation("Energy made in one working tick.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (g, v) -> g.energy = v, CompactGenerator::getAmount)
        .documentation("Stored energy.").add()
        .append(new KeyedCodec<>("Fuel", SimpleItemContainer.CODEC), (g, v) -> Containers.copy(v, g.fuel), CompactGenerator::fuel)
        .documentation("Queued plant fuel or full lava canisters.").add()
        .append(new KeyedCodec<>("Returns", SimpleItemContainer.CODEC), (g, v) -> Containers.copy(v, g.returns), CompactGenerator::returns)
        .documentation("Empty canisters waiting for collection.").add()
        .append(new KeyedCodec<>("LavaAmount", Codec.INTEGER), (g, v) -> g.tank.set(FLUID, v), CompactGenerator::fluidAmount)
        .documentation("Unspent lava in millibuckets.").add()
        .append(new KeyedCodec<>("Burning", Codec.DOUBLE), (g, v) -> g.remaining = v, g -> g.remaining)
        .documentation("Unmodified seconds left from fuel already consumed.").add()
        .append(new KeyedCodec<>("Duration", Codec.DOUBLE), (g, v) -> g.duration = v, g -> g.duration)
        .documentation("Unmodified length of this fuel charge.").add()
        .afterDecode(g -> {
            g.restoreEnergy(g.energy);
            // Older controllers only stored the remaining time of their one possible recipe.
            if (g.lava || !Double.isFinite(g.duration) || g.duration <= 0 || g.duration > DOUGH_SECONDS) {
                g.duration = g.lava ? LAVA_SECONDS : BIO_SECONDS;
            }
            g.remaining = Double.isFinite(g.remaining) ? Math.clamp(g.remaining, 0, g.duration) : 0;
        })
        .build();

    private boolean lava;
    private long capacity = 250_000;
    private long maxTransfer = 1_024;
    private long energyPerTick = 128;
    private long energy;
    private double remaining;
    private double duration = BIO_SECONDS;
    private int speedModules;
    private int efficiencyModules;
    private int capacitors;
    private final SimpleItemContainer fuel = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer returns = new SimpleItemContainer((short) 1);
    private final FluidStore tank = new FluidStore(TANK_CAPACITY);
    private final FluidPort inlet = new FluidPort() {
        @Override @Nonnull public String fluid() { return tank.fluid(); }
        @Override public int amount() { return tank.amount(); }
        @Override public int capacity() { return tank.capacity(); }
        @Override public boolean canExtract() { return false; }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) { return 0; }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            return FLUID.equals(id) ? tank.insert(id, amount, simulate) : 0;
        }
    };
    private long ticks;
    private long sent;
    private boolean generating;
    private boolean paused;
    private int boilerCount;
    private final EnergyRate made = new EnergyRate();
    private final EnergyRate out = new EnergyRate();

    public CompactGenerator() {
        fuel.setSlotFilter(FilterActionType.ADD, (short) 0,
            (action, container, slot, stack) -> lava ? acceptsLava(stack) : burnTime(stack) > 0);
        returns.setSlotFilter(FilterActionType.ADD, (short) 0,
            (action, container, slot, stack) -> lava && FluidContainers.empty(stack));
    }

    @Override
    public void copySettingsFrom(@Nonnull CompactGenerator template) {
        lava = template.lava;
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        energyPerTick = template.energyPerTick;
        restoreEnergy(energy);
    }

    @Override
    public CompactGenerator clone() {
        var copy = new CompactGenerator();
        copy.copySettingsFrom(this);
        copy.energy = energy;
        copy.remaining = remaining;
        copy.duration = duration;
        copy.speedModules = speedModules;
        copy.efficiencyModules = efficiencyModules;
        copy.capacitors = capacitors;
        copy.tank.set(FLUID, tank.amount());
        Containers.copy(fuel, copy.fuel);
        Containers.copy(returns, copy.returns);
        return copy;
    }

    /** Milling five wheat makes flour. Washing that flour makes the longest burning fuel. */
    public static double burnTime(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) ? 0 : fuelSeconds(stack.getItemId());
    }

    static int fuelSeconds(String id) {
        return switch (id) {
            case "Plant_Hay_Bundle", "Circuitry_Biomass" -> 25;
            case "Circuitry_Bio_Briquette" -> 160;
            case "Circuitry_Plant_Resin" -> 300;
            case "Ingredient_Flour" -> 160;
            case "Ingredient_Hay" -> 200;
            case "Ingredient_Dough" -> DOUGH_SECONDS;
            default -> isBiomass(id) ? BIO_SECONDS : 0;
        };
    }

    private static boolean isBiomass(String id) {
        return id.startsWith("Plant_Crop_") && id.endsWith("_Item")
            || id.startsWith("Plant_Crop_Mushroom_") || id.startsWith("Plant_Fruit_")
            || id.startsWith("Plant_Seeds_") || id.startsWith("Plant_Sapling_")
            || id.startsWith("Plant_Grass_") || id.equals("Ingredient_Fibre");
    }

    public static boolean acceptsLava(@Nullable ItemStack stack) {
        return FLUID.equals(FluidContainers.fluid(stack));
    }

    /** On the world thread, reserve both destinations before spending a single canister. */
    boolean unloadCanister() {
        if (!lava || tank.capacity() - tank.amount() < FluidContainers.VOLUME) {
            return false;
        }
        ItemStack input = fuel.getItemStack((short) 0);
        if (!acceptsLava(input)) {
            return false;
        }
        ItemStack empty = FluidContainers.drain(input);
        if (empty == null || !returns.canAddItemStack(empty, false, true)
                || !fuel.removeItemStackFromSlot((short) 0, 1).succeeded()) {
            return false;
        }
        var added = returns.addItemStack(empty, false, false, true);
        if (!added.succeeded() || !ItemStack.isEmpty(added.getRemainder())) {
            fuel.setItemStackForSlot((short) 0, input, false);
            return false;
        }
        tank.set(FLUID, tank.amount() + FluidContainers.VOLUME);
        return true;
    }

    private boolean light() {
        if (lava) {
            duration = LAVA_SECONDS;
            return tank.amount() >= LAVA_BATCH && tank.extract(FLUID, LAVA_BATCH, false) == LAVA_BATCH;
        }
        double time = burnTime(fuel.getItemStack((short) 0));
        if (time == 0 || !fuel.removeItemStackFromSlot((short) 0, 1).succeeded()) {
            return false;
        }
        duration = time;
        return true;
    }

    /** A stopped machine keeps both the remaining burn and the next charge of fuel. */
    boolean tick(double seconds, boolean disabled, @Nullable SteamBoiler.Jackets boilers) {
        ticks++;
        sent = 0;
        paused = disabled;
        generating = false;
        boilerCount = boilers == null ? 0 : boilers.second() == null ? 1 : 2;
        long room = boilers == null ? fittedCapacity() - energy : boilers.room();
        if (disabled || room <= 0 || energyPerTick == 0) {
            return false;
        }
        if (remaining == 0) {
            if (!light()) {
                return false;
            }
            remaining = duration;
        }
        // Keep progress in base seconds. Changing sockets only affects subsequent work.
        double spent = seconds / burnFactor();
        long produced = Math.min(room, Math.round(generationRate() * Math.min(1, remaining / spent)));
        if (boilers != null) {
            spent *= Math.min(1, room / (double) generationRate());
            boilers.boil(produced);
        } else {
            energy += produced;
            made.add(ticks, produced);
        }
        remaining -= spent;
        if (remaining < 1e-6) {
            remaining = 0;
        }
        generating = true;
        return true;
    }

    public boolean lava() { return lava; }
    public boolean isFull() { return energy >= fittedCapacity(); }
    public boolean generating() { return generating; }
    public boolean boiling() { return boilerCount > 0; }
    public int boilerCount() { return boilerCount; }
    public boolean paused() { return paused; }
    public double burning() { return remaining * burnFactor(); }
    public double burningShare() { return remaining / duration; }
    public float madePerTick() { return made.perTick(ticks); }
    public float outPerTick() { return out.perTick(ticks); }
    public SimpleItemContainer fuel() { return fuel; }
    public SimpleItemContainer returns() { return returns; }
    public int fluidAmount() { return tank.amount(); }
    public int fluidCapacity() { return lava ? TANK_CAPACITY : 0; }

    public double fuelLeft() {
        if (lava) {
            return (remaining + (tank.amount() / LAVA_BATCH) * LAVA_SECONDS) * burnFactor();
        }
        ItemStack stack = fuel.getItemStack((short) 0);
        return (remaining + (ItemStack.isEmpty(stack) ? 0 : stack.getQuantity() * burnTime(stack))) * burnFactor();
    }

    @Override @Nonnull public ItemPort port(@Nullable Direction side) {
        return new ContainerPort(List.of(fuel), lava ? List.of(returns) : List.of());
    }

    @Override @Nullable public FluidPort fluidPort(@Nullable Direction side) {
        return lava ? inlet : null;
    }

    List<ItemStack> contents() {
        var stacks = Containers.stacks(fuel);
        stacks.addAll(Containers.stacks(returns));
        return stacks;
    }

    @Override public boolean canInsert() { return false; }
    @Override public long insert(long amount, boolean simulate) { return 0; }
    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return Math.max(energy, fittedCapacity()); }

    public void setEnergy(long amount) {
        energy = Math.clamp(amount, 0L, fittedCapacity());
    }

    /** A broken or reloaded tower can hold its old charge before either socket is scanned. */
    void restoreEnergy(long amount) {
        energy = Math.clamp(amount, 0L, portableCapacity());
    }

    void modules(@Nullable MachineModule.Kind lower, @Nullable MachineModule.Kind upper) {
        speedModules = efficiencyModules = capacitors = 0;
        fit(lower);
        fit(upper);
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
    long portableCapacity() { return capacity + SOCKETS * MachineModule.EXTRA_CAPACITY; }

    /** Faster burners finish earlier. Each efficiency module offsets one speed penalty. */
    public double burnFactor() {
        int balance = efficiencyModules - speedModules;
        return (5 + Math.max(0, balance)) / ((5 + Math.max(0, -balance)) * (double) speedFactor());
    }

    long available() { return Math.min(energy, Math.max(0, outputLimit() - sent)); }

    @Override
    public long extract(long amount, boolean simulate) {
        long given = Math.max(0, Math.min(available(), amount));
        if (!simulate && given > 0) {
            energy -= given;
            sent += given;
            out.add(ticks, given);
        }
        return given;
    }

    void inspect(List<String> lines) {
        if (paused) {
            lines.add("Paused by a signal");
        } else if (boiling()) {
            lines.add(generating ? "Sending heat to the Steam Boiler" : "Steam Boiler fitted, check water, steam and fuel");
        } else if (isFull()) {
            lines.add("Full, saving fuel");
        } else if (generating) {
            lines.add("Making " + Format.number(generationRate()) + " E per tick");
        } else {
            lines.add(lava ? "Needs " + LAVA_BATCH + " mB of lava" : "Needs crops, seeds, hay, flour or dough");
        }
        if (lava) {
            lines.add("Lava " + Format.number(fluidAmount()) + " / " + Format.number(fluidCapacity()) + " mB");
            contents().forEach(stack -> lines.add(Format.items(stack)));
        } else {
            contents().forEach(stack -> lines.add("Fuel " + Format.items(stack)));
        }
        double left = fuelLeft();
        if (left > 0) {
            lines.add("Fuel remaining for " + (int) Math.ceil(left) + " s");
        }
        lines.add(speedModules + " speed · " + efficiencyModules + " efficiency · " + capacitors + " capacitors");
        if (energy > fittedCapacity()) {
            lines.add("Waiting for stored energy to fall below " + Format.number(fittedCapacity()) + " E");
        }
    }
}
