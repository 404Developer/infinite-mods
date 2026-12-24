package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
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
    private static final int RESIN_SECONDS = 300;
    private static final int SOUL_SECONDS = 3000;
    private static final String SHEOL = "SheolFire";
    private static final int SHEOL_SECONDS = 40;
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
        .append(new KeyedCodec<>("Burst", Codec.DOUBLE), (g, v) -> g.burst.restore(v), g -> g.burst.seconds())
        .documentation("Signed seconds of Burst charge or recovery.").add()
        .append(new KeyedCodec<>("RemainderE", Codec.DOUBLE), (g, n) -> g.remainderE = PowerClock.remainder(n), g -> g.remainderE)
        .documentation("Fraction of one energy unit carried into the next working tick.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (g, v) -> g.energy = v, CompactGenerator::getAmount)
        .documentation("Stored energy.").add()
        .append(new KeyedCodec<>("Fuel", SimpleItemContainer.CODEC), (g, v) -> Containers.copy(v, g.fuel), CompactGenerator::fuel)
        .documentation("Queued plant fuel or full lava canisters.").add()
        .append(new KeyedCodec<>("Returns", SimpleItemContainer.CODEC), (g, v) -> Containers.copy(v, g.returns), CompactGenerator::returns)
        .documentation("Empty canisters waiting for collection.").add()
        .append(new KeyedCodec<>("LavaAmount", Codec.INTEGER), (g, v) -> g.tank.set(FLUID, v), CompactGenerator::fluidAmount)
        .documentation("Unspent hot fuel in millibuckets.").add()
        .append(new KeyedCodec<>("FuelDrain", Codec.BOOLEAN), (g, v) -> g.drain = v, CompactGenerator::fuelDrain)
        .documentation("Allow withdrawals from the liquid fuel reserve before a dose is lit.").add()
        .append(new KeyedCodec<>("HotFuel", Codec.STRING), (g, v) -> {
            if (SHEOL.equals(v)) g.tank.set(v, g.tank.amount());
        }, g -> g.tank.fluid()).documentation("Lava or Sheol Fire.").add()
        .append(new KeyedCodec<>("Burning", Codec.DOUBLE), (g, v) -> g.remaining = v, g -> g.remaining)
        .documentation("Unmodified seconds left from fuel already consumed.").add()
        .append(new KeyedCodec<>("Duration", Codec.DOUBLE), (g, v) -> g.duration = v, g -> g.duration)
        .documentation("Unmodified length of this fuel charge.").add()
        .afterDecode(g -> {
            g.restoreEnergy(g.energy);
            // Older controllers only stored the remaining time of their one possible recipe.
            if (!Double.isFinite(g.duration) || g.duration <= 0 || g.duration > (g.lava ? SHEOL_SECONDS : SOUL_SECONDS)) {
                g.duration = g.lava ? LAVA_SECONDS : BIO_SECONDS;
            }
            g.remaining = Double.isFinite(g.remaining) ? Math.clamp(g.remaining, 0, g.duration) : 0;
        })
        .build();

    private boolean lava;
    private boolean drain;
    private long capacity = 250_000;
    private long maxTransfer = 1_024;
    private long energyPerTick = 128;
    private long energy;
    private double remainderE;
    private double burnError;
    private double remaining;
    private double duration = BIO_SECONDS;
    private int speedModules;
    private final BurstDrive burst = new BurstDrive();
    private int burstModules;
    private int synergy;
    private int efficiencyModules;
    private int capacitors;
    // Controller faces default to export. Only the fitted transfer bonus is available for charging.
    private long bonusCapacity;
    private long bonusTransfer;
    private long received;
    private final SimpleItemContainer fuel = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer returns = new SimpleItemContainer((short) 1);
    private final FluidStore tank = new FluidStore(TANK_CAPACITY);
    private final FluidPort inlet = new FluidPort() {
        @Override @Nonnull public String fluid() { return tank.fluid(); }
        @Override public int amount() { return tank.amount(); }
        @Override public int capacity() { return tank.capacity(); }
        @Override public boolean canExtract() { return fuelDrain(); }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
            return canExtract() ? tank.extract(id, amount, simulate) : 0;
        }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            return (FLUID.equals(id) || SHEOL.equals(id)) ? tank.insert(id, amount, simulate) : 0;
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
            (action, container, slot, stack) -> lava && GeneratorContainers.shell(stack));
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
        copy.drain = drain;
        copy.energy = energy;
        copy.remainderE = remainderE;
        copy.burnError = burnError;
        copy.burst.restore(burst.seconds());
        copy.burstModules = burstModules;
        copy.synergy = synergy;
        copy.remaining = remaining;
        copy.duration = duration;
        copy.speedModules = speedModules;
        copy.efficiencyModules = efficiencyModules;
        copy.capacitors = capacitors;
        copy.bonusCapacity = bonusCapacity;
        copy.bonusTransfer = bonusTransfer;
        copy.tank.set(tank.fluid(), tank.amount());
        Containers.copy(fuel, copy.fuel);
        Containers.copy(returns, copy.returns);
        return copy;
    }

    /** Unmodified burn duration of one item. */
    public static double burnTime(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) ? 0 : fuelSeconds(stack.getItemId());
    }

    static int fuelSeconds(String id) {
        return switch (id) {
            case "Plant_Hay_Bundle", "Circuitry_Biomass" -> 25;
            case "Circuitry_Bio_Briquette" -> 160;
            case "Circuitry_Plant_Resin", "Circuitry_Raw_Resin" -> RESIN_SECONDS;
            case "Circuitry_Unholy_Intelligence" -> SOUL_SECONDS;
            case "Ingredient_Flour" -> 160;
            case "Ingredient_Hay", "Circuitry_Packed_Wheat" -> 200;
            case "Ingredient_Dough", "Circuitry_Biomass_Block" -> 270;
            default -> isBiomass(id) ? BIO_SECONDS : 0;
        };
    }

    /** Unprocessed food and plant families, shared with the study stock filter. */
    public static boolean isBiomass(String id) {
        return id.startsWith("Plant_Crop_") && id.endsWith("_Item")
            || id.startsWith("Plant_Crop_Mushroom_") || id.startsWith("Plant_Fruit_")
            || id.startsWith("Plant_Seeds_") || id.startsWith("Plant_Sapling_")
            || id.startsWith("Plant_Crop_Health") || id.startsWith("Plant_Crop_Mana") || id.startsWith("Plant_Crop_Stamina")
            || id.startsWith("Plant_Grass_") || id.startsWith("Plant_Seaweed_") || id.startsWith("Plant_Moss_")
            || id.startsWith("Plant_Roots_") || id.startsWith("Plant_Reeds_") || id.startsWith("Food_")
            || id.equals("Plant_Fern") || id.startsWith("Plant_Fern_") || id.equals("Plant_Vine")
            || id.startsWith("Plant_Vine_") || id.equals("Plant_Flower_Water_Duckweed") || id.equals("Ingredient_Fibre")
            || id.equals("Circuitry_Soul_Bloom");
    }

    public static boolean acceptsLava(@Nullable ItemStack stack) {
        String id = TankExchange.supply(stack);
        return FLUID.equals(id) || SHEOL.equals(id);
    }

    boolean unloadCanister() {
        return lava && GeneratorContainers.unload(tank, fuel, 1, returns, CompactGenerator::acceptsLava);
    }

    private boolean light() {
        if (lava) {
            duration = doseSeconds();
            return tank.amount() >= LAVA_BATCH && tank.extract(tank.fluid(), LAVA_BATCH, false) == LAVA_BATCH;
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
        sent = received = 0;
        paused = disabled;
        generating = false;
        boilerCount = boilers == null ? 0 : boilers.count();
        long room = boilers == null ? fittedCapacity() - energy : boilers.room();
        if (disabled || room <= 0 || energyPerTick == 0) {
            return false;
        }
        // Keep progress in base seconds. Changing sockets only affects subsequent work.
        // At reduced speed, rounding the rating here would destroy part of each charge.
        double drive = driveSpeed(seconds);
        double burn = burnFactor(drive);
        double rate = energyPerTick * drive * 20;
        double budget = Math.min(room, PowerClock.duration(seconds) * rate);
        double work = 0;
        // A fast burner can finish a dose partway through the tick. Spend only the
        // remaining time and available room on the next dose, if one exists.
        while (budget - work > 1e-7) {
            if (remaining == 0) {
                if (!light()) break;
                remaining = duration;
            }
            double produced = Math.min(budget - work, remaining * burn * rate);
            work += produced;
            // Compensate each subtraction so even a 3,000 s charge yields its last unit.
            double debit = produced / rate / burn - burnError;
            double next = remaining - debit;
            burnError = (remaining - next) - debit;
            remaining = next;
            if (remaining >= 1e-6) break;
            remaining = 0;
            burnError = 0;
        }
        if (work <= 0) return false;
        double due = remainderE + work;
        long produced = PowerClock.whole(due);
        remainderE = PowerClock.remainder(due);
        if (boilers != null) {
            boilers.boil(produced);
        } else {
            energy += produced;
            made.add(ticks, produced);
        }
        generating = true;
        return true;
    }

    public boolean lava() { return lava; }
    public boolean fuelDrain() { return lava && drain; }
    public void setFuelDrain(boolean enabled) { drain = lava && enabled; }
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
    /** Show the next liquid when queued. The last dose can still be burning in an empty machine. */
    public boolean sheol() {
        return tank.amount() > 0 ? SHEOL.equals(tank.fluid()) : remaining > 0 && duration == SHEOL_SECONDS;
    }

    public int doseSeconds() { return sheol() ? SHEOL_SECONDS : LAVA_SECONDS; }
    public String fuelName() { return FluidContainers.name(sheol() ? SHEOL : FLUID); }
    public int fluidAmount() { return tank.amount(); }
    /** The charge already lit is independent of the waiting liquid. */
    @Nullable public FluidPort fuelReturn() { return lava ? tank.output() : null; }
    public int fluidCapacity() { return lava ? TANK_CAPACITY : 0; }

    public double fuelLeft() {
        if (lava) {
            return (remaining + (tank.amount() / LAVA_BATCH) * doseSeconds()) * burnFactor();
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

    @Override public boolean canInsert() { return bonusTransfer > 0; }

    @Override
    public long insert(long amount, boolean simulate) {
        long add = paused ? 0 : Math.max(0, Math.min(amount, Math.min(fittedCapacity() - energy, bonusTransfer - received)));
        if (!simulate) {
            energy += add;
            received += add;
        }
        return add;
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return Math.max(energy, fittedCapacity()); }

    public void setEnergy(long amount) {
        energy = Math.clamp(amount, 0L, fittedCapacity());
    }

    /** A broken or reloaded tower can hold its old charge before either socket is scanned. */
    void restoreEnergy(long amount) {
        energy = Math.clamp(amount, 0L, portableCapacity());
    }

    void modules(@Nullable UpgradeRack rack) {
        speedModules = rack == null ? 0 : rack.speed();
        efficiencyModules = rack == null ? 0 : rack.efficiency();
        capacitors = rack == null ? 0 : rack.capacitors();
        bonusCapacity = rack == null ? 0 : rack.capacityBonus();
        bonusTransfer = rack == null ? 0 : rack.transferBonus();
        synergy = rack == null ? 0 : rack.synergy();
        burstModules = rack == null ? 0 : rack.burst();
    }

    boolean recharge(double seconds) {
        return burst.advance(burstModules, generating(), seconds);
    }

    public int speedModules() { return speedModules; }
    public int efficiencyModules() { return efficiencyModules; }
    public int capacitors() { return capacitors; }
    private double driveSpeed(double seconds) { return (1 + speedModules * .5 + synergy * .75) * burst.factor(burstModules, seconds); }
    public float speedFactor() { return (float) driveSpeed(0); }
    public long generationRate() { return (long) (energyPerTick * driveSpeed(0)); }
    public long outputLimit() { return maxTransfer + bonusTransfer; }
    public long fittedCapacity() { return capacity + bonusCapacity; }
    long portableCapacity() { return capacity + UpgradeRack.maxStorageBonus(30); }

    /** Faster burners finish earlier. Each efficiency module offsets one speed penalty. */
    public double burnFactor() { return burnFactor(driveSpeed(0)); }
    private double burnFactor(double speed) {
        int balance = efficiencyModules - speedModules;
        return (5 + Math.max(0, balance)) / ((5 + Math.max(0, -balance)) * speed);
    }

    long available() { return paused ? 0 : Math.min(energy, Math.max(0, outputLimit() - sent)); }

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

    void inspect(List<String> lines, int tps) {
        burst.inspect(lines);
        if (paused) {
            lines.add("Paused by a signal");
        } else if (boiling()) {
            lines.add(generating ? "Sending heat to the Steam Boiler" : "Steam Boiler fitted, check water, steam and fuel");
        } else if (isFull()) {
            lines.add("Full, saving fuel");
        } else if (generating) {
            lines.add("Making " + Format.number(PowerClock.average(generationRate(), tps)) + " E per tick");
        } else {
            lines.add(lava ? "Needs " + LAVA_BATCH + " mB of lava or Sheol Fire" : "Needs plant fuel or Unholy Intelligence");
        }
        if (lava) {
            lines.add(fuelName() + " " + Format.number(fluidAmount()) + " / " + Format.number(fluidCapacity()) + " mB");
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
