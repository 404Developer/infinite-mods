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
public final class CompactGenerator implements BlockConfigSync.Configurable<CompactGenerator>, EnergyStorage, ItemPorts, FluidPorts {
    public static final String ID = "CircuitryCompactGenerator";
    public static final int LAVA_BATCH = 100;
    public static final int TANK_CAPACITY = 4_000;
    public static final int BIO_SECONDS = 15;
    public static final int LAVA_SECONDS = 6;
    private static final String FLUID = "Lava";

    public static final BuilderCodec<CompactGenerator> CODEC = BuilderCodec.builder(CompactGenerator.class, CompactGenerator::new)
        .documentation("Makes energy from crops or lava.")
        .append(new KeyedCodec<>("Lava", Codec.BOOLEAN), (g, v) -> g.lava = v, CompactGenerator::lava)
        .documentation("Use a lava inlet in place of the crop slot.").add()
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (g, v) -> g.capacity = Math.max(0, v), CompactGenerator::getCapacity)
        .documentation("Energy the controller can hold.").add()
        .append(new KeyedCodec<>("MaxTransfer", Codec.LONG), (g, v) -> g.maxTransfer = Math.max(0, v), g -> g.maxTransfer)
        .documentation("Energy available to all output faces together per tick.").add()
        .append(new KeyedCodec<>("EnergyPerTick", Codec.LONG), (g, v) -> g.energyPerTick = Math.max(0, v), g -> g.energyPerTick)
        .documentation("Energy made in one working tick.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (g, v) -> g.energy = v, CompactGenerator::getAmount)
        .documentation("Stored energy.").add()
        .append(new KeyedCodec<>("Fuel", SimpleItemContainer.CODEC), (g, v) -> Containers.copy(v, g.fuel), CompactGenerator::fuel)
        .documentation("Queued crops.").add()
        .append(new KeyedCodec<>("LavaAmount", Codec.INTEGER), (g, v) -> g.tank.set(FLUID, v), CompactGenerator::fluidAmount)
        .documentation("Unspent lava in millibuckets.").add()
        .append(new KeyedCodec<>("Burning", Codec.DOUBLE), (g, v) -> g.remaining = v, CompactGenerator::burning)
        .documentation("Seconds remaining from fuel already consumed.").add()
        .afterDecode(g -> {
            g.setEnergy(g.energy);
            g.remaining = Double.isFinite(g.remaining) ? Math.clamp(g.remaining, 0, g.duration()) : 0;
        })
        .build();

    private boolean lava;
    private long capacity = 250_000;
    private long maxTransfer = 1_024;
    private long energyPerTick = 128;
    private long energy;
    private double remaining;
    private final SimpleItemContainer fuel = new SimpleItemContainer((short) 1);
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
    private final EnergyRate made = new EnergyRate();
    private final EnergyRate out = new EnergyRate();

    public CompactGenerator() {
        fuel.setSlotFilter(FilterActionType.ADD, (short) 0, (action, container, slot, stack) -> !lava && burnTime(stack) > 0);
    }

    @Override
    public void copySettingsFrom(@Nonnull CompactGenerator template) {
        lava = template.lava;
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        energyPerTick = template.energyPerTick;
        setEnergy(energy);
    }

    @Override
    public CompactGenerator clone() {
        var copy = new CompactGenerator();
        copy.copySettingsFrom(this);
        copy.energy = energy;
        copy.remaining = remaining;
        copy.tank.set(FLUID, tank.amount());
        Containers.copy(fuel, copy.fuel);
        return copy;
    }

    /** Harvested crops, fruit, seeds and other soft plant matter burn for one cycle each. */
    public static double burnTime(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && isBiomass(stack.getItemId()) ? BIO_SECONDS : 0;
    }

    static boolean isBiomass(String id) {
        return id.startsWith("Plant_Crop_") && id.endsWith("_Item")
            || id.startsWith("Plant_Crop_Mushroom_") || id.startsWith("Plant_Fruit_")
            || id.startsWith("Plant_Seeds_") || id.startsWith("Plant_Sapling_")
            || id.startsWith("Plant_Grass_") || id.equals("Ingredient_Hay") || id.equals("Ingredient_Fibre");
    }

    private int duration() {
        return lava ? LAVA_SECONDS : BIO_SECONDS;
    }

    private boolean light() {
        if (lava) {
            return tank.amount() >= LAVA_BATCH && tank.extract(FLUID, LAVA_BATCH, false) == LAVA_BATCH;
        }
        return burnTime(fuel.getItemStack((short) 0)) > 0 && fuel.removeItemStackFromSlot((short) 0, 1).succeeded();
    }

    /** A stopped machine keeps both the remaining burn and the next charge of fuel. */
    boolean tick(double seconds, boolean disabled) {
        ticks++;
        sent = 0;
        paused = disabled;
        generating = false;
        if (disabled || isFull() || energyPerTick == 0) {
            return false;
        }
        if (remaining == 0) {
            if (!light()) {
                return false;
            }
            remaining = duration();
        }
        remaining -= seconds;
        if (remaining < 1e-6) {
            remaining = 0;
        }
        long produced = Math.min(energyPerTick, capacity - energy);
        energy += produced;
        made.add(ticks, produced);
        generating = true;
        return true;
    }

    public boolean lava() { return lava; }
    public boolean isFull() { return energy >= capacity; }
    public boolean generating() { return generating; }
    public boolean paused() { return paused; }
    public double burning() { return remaining; }
    public double burningShare() { return remaining / duration(); }
    public float madePerTick() { return made.perTick(ticks); }
    public float outPerTick() { return out.perTick(ticks); }
    public SimpleItemContainer fuel() { return fuel; }
    public int fluidAmount() { return tank.amount(); }
    public int fluidCapacity() { return lava ? TANK_CAPACITY : 0; }

    public double fuelLeft() {
        if (lava) {
            return remaining + (tank.amount() / LAVA_BATCH) * LAVA_SECONDS;
        }
        ItemStack stack = fuel.getItemStack((short) 0);
        return remaining + (ItemStack.isEmpty(stack) ? 0 : stack.getQuantity() * burnTime(stack));
    }

    @Override @Nullable public ItemPort port(@Nullable Direction side) {
        return lava ? null : new ContainerPort(List.of(fuel), List.of());
    }

    @Override @Nullable public FluidPort fluidPort(@Nullable Direction side) {
        return lava ? inlet : null;
    }

    List<ItemStack> contents() { return Containers.stacks(fuel); }
    @Override public boolean canInsert() { return false; }
    @Override public long insert(long amount, boolean simulate) { return 0; }
    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return capacity; }

    public void setEnergy(long amount) {
        energy = Math.clamp(amount, 0L, capacity);
    }

    long available() { return Math.min(energy, maxTransfer - sent); }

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
        } else if (isFull()) {
            lines.add("Full, saving fuel");
        } else if (generating) {
            lines.add("Making " + Format.number(energyPerTick) + " E per tick");
        } else {
            lines.add(lava ? "Needs " + LAVA_BATCH + " mB of lava" : "Needs crops or seeds");
        }
        if (lava) {
            lines.add("Lava " + Format.number(fluidAmount()) + " / " + Format.number(fluidCapacity()) + " mB");
        } else {
            contents().forEach(stack -> lines.add("Fuel " + Format.items(stack)));
        }
        double left = fuelLeft();
        if (left > 0) {
            lines.add("Fuel remaining for " + (int) Math.ceil(left) + " s");
        }
    }
}
