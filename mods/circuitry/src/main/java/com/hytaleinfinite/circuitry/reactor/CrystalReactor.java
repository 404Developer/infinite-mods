package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One paid cell powers all connected prism rings. Every spark pays for exactly one pulse of light. */
public final class CrystalReactor implements Component<ChunkStore>, EnergyStorage, ItemPorts, FluidPorts {
    public static final String ID = "CircuitryCrystalReactor";
    public enum Status { IDLE, RUNNING, WARNING, TRIPPED, FAULT, PAUSED, NO_CELL, FULL, WASTE_FULL, INCOMPLETE }

    private static final int SPARKS = 3_600;
    private static final int TANK = 16_000;
    private static final int GAUGE = 120;
    private static final int LIMIT = 100 * GAUGE;
    private static final long CAPACITY = 8_000_000;

    public static final BuilderCodec<CrystalReactor> CODEC = BuilderCodec.builder(CrystalReactor.class, CrystalReactor::new)
        .documentation("A crystal heart and the shared reserves of its stacked prism rings.")
        .append(new KeyedCodec<>("Energy", Codec.LONG), CrystalReactor::setEnergy, CrystalReactor::getAmount)
        .documentation("Stored power.").add()
        .append(new KeyedCodec<>("Fuel", SimpleItemContainer.CODEC), (r, v) -> Containers.copy(v, r.fuel), CrystalReactor::fuel)
        .documentation("Fresh cells waiting to glow.").add()
        .append(new KeyedCodec<>("Spent", SimpleItemContainer.CODEC), (r, v) -> Containers.copy(v, r.spent), CrystalReactor::spent)
        .documentation("Faded cells ready for reconditioning.").add()
        .append(new KeyedCodec<>("Repair", SimpleItemContainer.CODEC), (r, v) -> Containers.copy(v, r.repair), CrystalReactor::repair)
        .documentation("Spare prism rods.").add()
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (r, v) -> r.supply.set("Water", v), r -> r.supply.amount())
        .documentation("Water in the crystal jacket.").add()
        .append(new KeyedCodec<>("Steam", Codec.INTEGER), (r, v) -> r.returned.set("Steam", v), r -> r.returned.amount())
        .documentation("Steam waiting for a bottom outlet.").add()
        .append(new KeyedCodec<>("Power", Codec.INTEGER), (r, v) -> r.power = Math.clamp(v / 25, 1, 4) * 25,
            CrystalReactor::power).documentation("Rod setting as a percentage of full output.").add()
        .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN), (r, v) -> r.enabled = v, CrystalReactor::enabled)
        .documentation("The operator's run switch.").add()
        .append(new KeyedCodec<>("Resonant", Codec.BOOLEAN), (r, v) -> r.resonant = v, CrystalReactor::resonant)
        .documentation("The cell already paid for is a resonant one.").add()
        .append(new KeyedCodec<>("Sparks", Codec.INTEGER), (r, v) -> r.remaining = Math.clamp(v, 0, 2 * SPARKS),
            CrystalReactor::remaining).documentation("Unused sparks in that cell.").add()
        .append(new KeyedCodec<>("Glow", Codec.INTEGER), (r, v) -> r.glow = Math.clamp(v, 0, LIMIT), r -> r.glow)
        .documentation("The heat gauge in fine steps.").add()
        .append(new KeyedCodec<>("Strain", Codec.INTEGER), (r, v) -> r.strain = Math.clamp(v, 0, 3), CrystalReactor::strain)
        .documentation("Trips since the last new rod.").add()
        .append(new KeyedCodec<>("Tripped", Codec.BOOLEAN), (r, v) -> r.tripped = v, CrystalReactor::tripped)
        .documentation("A hot shutdown requires an explicit reset.").add()
        .afterDecode(r -> {
            r.remaining = Math.min(r.remaining, r.resonant ? SPARKS * 2 : SPARKS);
            if (r.remaining == 0) r.resonant = false;
            if (r.glow == LIMIT || r.fault()) r.tripped = true;
            if (r.tripped) r.enabled = false;
        }).build();

    private final SimpleItemContainer fuel = PrismSlots.slot(CrystalReactor::acceptsFuel);
    private final SimpleItemContainer repair = PrismSlots.slot(CrystalReactor::acceptsRepair);
    private final SimpleItemContainer spent = PrismSlots.slot(s -> PrismSlots.matches(s, Reactors.FADED));
    private final FluidStore supply = new FluidStore(TANK);
    private final FluidStore returned = new FluidStore(TANK);
    private final FluidPort outlet = returned.output();
    private final FluidPort inlet = new FluidPort() {
        @Override @Nonnull public String fluid() { return supply.fluid(); }
        @Override public int amount() { return supply.amount(); }
        @Override public int capacity() { return TANK; }
        @Override public boolean canExtract() { return false; }
        @Override public int extract(@Nonnull String id, int n, boolean simulate) { return 0; }
        @Override public int insert(@Nonnull String id, int n, boolean simulate) {
            return "Water".equals(id) ? supply.insert(id, n, simulate) : 0;
        }
    };

    private long energy;
    private int power = 50;
    private boolean enabled;
    private int remaining;
    private boolean resonant;
    private int glow;
    private int strain;
    private boolean tripped;

    private int layers = 1;
    private int sparkYield = 256;
    private boolean paused;
    private Status status = Status.IDLE;
    private final EnergyRate out = new EnergyRate();
    private long clock;
    private long sent;
    private long made;
    private int coolant;
    private World world;
    private int x, y, z;
    PrismPorts ports;

    void bind(World owner, int bx, int by, int bz) {
        world = owner;
        x = bx;
        y = by;
        z = bz;
    }

    private boolean current() {
        return world == null || world.isInThread() && Reactors.at(world, x, y, z) == this;
    }

    private void changed() {
        if (world != null) BlockEntities.markChanged(world, x, y, z);
    }

    public static boolean acceptsFuel(@Nullable ItemStack stack) {
        return PrismSlots.matches(stack, Reactors.CELL) || PrismSlots.matches(stack, Reactors.RESONANT);
    }

    public static boolean acceptsRepair(@Nullable ItemStack stack) { return PrismSlots.matches(stack, Reactors.ROD); }
    public SimpleItemContainer fuel() { return fuel; }
    public SimpleItemContainer repair() { return repair; }
    public SimpleItemContainer spent() { return spent; }
    public FluidPort water() { return inlet; }
    public FluidPort steam() { return outlet; }

    @Override @Nullable public ItemPort port(@Nullable Direction face) {
        return ports == null ? null : ports.port(face);
    }

    @Override @Nullable public FluidPort fluidPort(@Nullable Direction face) {
        return ports == null ? null : ports.fluidPort(face);
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return CAPACITY; }
    @Override public boolean canInsert() { return false; }
    @Override public long insert(long n, boolean simulate) { return 0; }
    public void setEnergy(long n) { energy = Math.clamp(n, 0L, CAPACITY); }
    public long outputLimit() { return 32_768; }
    long available() { return Math.min(energy, outputLimit() - sent); }

    @Override
    public long extract(long n, boolean simulate) {
        long taken = Math.clamp(n, 0L, available());
        if (taken > 0 && !simulate) {
            energy -= taken;
            sent += taken;
            out.add(clock, taken);
        }
        return taken;
    }

    public long madePerTick() { return made; }
    public float outPerTick() { return out.perTick(clock); }
    public int layers() { return layers; }
    public int power() { return power; }
    public int heat() { return Math.ceilDiv(glow, GAUGE); }
    public int strain() { return strain; }
    public boolean enabled() { return enabled; }
    public boolean working() { return made > 0; }
    public boolean paused() { return paused; }
    public boolean warning() { return heat() >= 70 || tripped; }
    public boolean fault() { return strain == 3; }
    public boolean tripped() { return tripped; }
    public boolean resonant() { return resonant; }
    public int remaining() { return remaining; }
    public float remainingShare() { return (float) remaining / (resonant ? SPARKS * 2 : SPARKS); }
    public int coolantPerTick() { return coolant; }
    public Status status() { return status; }
    private int demand() { return layers * (power / 25); }
    public long ratedPower() { return (long) demand() * (resonant ? sparkYield * 3 / 2 : sparkYield); }

    public boolean setEnabled(boolean run) {
        if (!current() || run && tripped) return false;
        if (enabled != run) {
            enabled = run;
            changed();
        }
        return true;
    }

    public boolean setPower(int percent) {
        if (!current() || percent < 25 || percent > 100 || percent % 25 != 0) return false;
        if (power != percent) {
            power = percent;
            changed();
        }
        return true;
    }

    public boolean reset() {
        if (!current() || !tripped || heat() > 25) return false;
        if (fault() && !replaceRod()) return false;
        tripped = false;
        status = Status.IDLE;
        changed();
        return true;
    }

    public boolean service() {
        if (!current() || enabled || tripped || strain == 0 || heat() > 25 || !replaceRod()) return false;
        changed();
        return true;
    }

    private boolean replaceRod() {
        if (!acceptsRepair(repair.getItemStack((short) 0)) || !PrismSlots.take(repair, 1)) return false;
        strain = 0;
        return true;
    }

    /** A detached ring cannot keep contributing output. Removing a working layer opens the run switch. */
    boolean tick(int height, float quality, boolean signal) {
        clock++;
        made = sent = coolant = 0;
        // On reload the assembly may still be validating its sockets on the first tick.
        boolean changed = clock > 1 && height < layers && enabled;
        if (changed) enabled = false;
        layers = height;
        sparkYield = 256 + Math.round(16 * Math.clamp(quality - 1, 0f, 6f));
        paused = signal;
        if (height == 0) {
            status = Status.INCOMPLETE;
            return changed;
        }
        int before = glow;
        status = run();
        if (made == 0) glow = Math.max(0, glow - 80);
        return changed || made > 0 || before != glow;
    }

    private Status run() {
        if (fault()) return Status.FAULT;
        if (tripped) return Status.TRIPPED;
        if (paused) return Status.PAUSED;
        if (!enabled) return Status.IDLE;

        ItemStack next = fuel.getItemStack((short) 0);
        boolean fresh = remaining == 0;
        if (fresh && !acceptsFuel(next)) return Status.NO_CELL;
        boolean bright = fresh ? PrismSlots.matches(next, Reactors.RESONANT) : resonant;
        int charge = fresh ? (bright ? SPARKS * 2 : SPARKS) : remaining;
        int sparks = Math.min(demand(), charge);
        long generated = (long) sparks * (bright ? sparkYield * 3 / 2 : sparkYield);
        if (CAPACITY - energy < generated) return Status.FULL;

        // Only pay for a new crystal when its first pulse can run. Hold the last pulse for the shell.
        if (fresh || sparks == charge) {
            var shell = new ItemStack(Reactors.FADED, 1);
            if (!PrismSlots.fits(spent, shell)) return Status.WASTE_FULL;
            if (fresh && !PrismSlots.take(fuel, 1)) return Status.NO_CELL;
            if (sparks == charge && !spent.addItemStack(shell, true, false, true).succeeded()) return Status.WASTE_FULL;
        }
        remaining = charge - sparks;
        resonant = bright && remaining > 0;
        energy += generated;
        made = generated;

        coolant = Math.min(sparks, Math.min(supply.amount(), TANK - returned.amount()));
        if (coolant > 0) {
            supply.extract("Water", coolant, false);
            returned.insert("Steam", coolant, false);
        }
        glow = Math.clamp(glow + 15 * (sparks - coolant) - 12 * coolant, 0, LIMIT);
        if (glow == LIMIT) {
            enabled = false;
            tripped = true;
            strain++;
            return fault() ? Status.FAULT : Status.TRIPPED;
        }
        return warning() ? Status.WARNING : Status.RUNNING;
    }

    List<ItemStack> contents() {
        var items = PrismSlots.contents(fuel, repair, spent);
        // The glow already used is never refunded. The casing still belongs to the player.
        if (remaining > 0) items.add(new ItemStack(Reactors.FADED, 1));
        return items;
    }

    @Override
    public CrystalReactor clone() {
        var copy = new CrystalReactor();
        copy.energy = energy;
        copy.power = power;
        copy.enabled = enabled;
        copy.remaining = remaining;
        copy.resonant = resonant;
        copy.glow = glow;
        copy.strain = strain;
        copy.tripped = tripped;
        copy.supply.set("Water", supply.amount());
        copy.returned.set("Steam", returned.amount());
        Containers.copy(fuel, copy.fuel);
        Containers.copy(spent, copy.spent);
        Containers.copy(repair, copy.repair);
        return copy;
    }
}
