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
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A player selects the fate of a faded cell. Ingredients stay visible until the final paid tick. */
public final class CellReclaimer implements Component<ChunkStore>, EnergyStorage, ItemPorts.Station {
    public static final String ID = "CircuitryCellReclaimer";
    public enum Status { IDLE, WORKING, PAUSED, NO_CELL, NO_ADDITIVE, FULL, NO_POWER }

    public enum Mode {
        // One batch can supply at most nine other empty cells through phase treatment.
        STRIP(9, "", Reactors.FLAKES, 1, 40, 128),
        RECHARGE(1, "Circuitry_Prism_Dust", Reactors.CELL, 1, 60, 256),
        RESONATE(1, "Circuitry_Prism_Wafer", Reactors.RESONANT, 1, 100, 512),
        PHASE(3, "Circuitry_Phase_Crystal", Reactors.RESONANT, 3, 120, 768);

        private final int faded;
        private final String ingredient;
        private final String product;
        private final int quantity;
        private final int ticks;
        private final long cost;

        Mode(int faded, String ingredient, String product, int quantity, int ticks, long cost) {
            this.faded = faded;
            this.ingredient = ingredient;
            this.product = product;
            this.quantity = quantity;
            this.ticks = ticks;
            this.cost = cost;
        }

        public int faded() { return faded; }
        public String ingredient() { return ingredient; }
        public String product() { return product; }
        public int quantity() { return quantity; }
        public int ticks() { return ticks; }
        public long cost() { return cost; }
    }

    public static final BuilderCodec<CellReclaimer> CODEC = BuilderCodec.builder(CellReclaimer.class, CellReclaimer::new)
        .documentation("A powered work surface for restoring the glow of faded prism cells.")
        .append(new KeyedCodec<>("Energy", Codec.LONG), CellReclaimer::setEnergy, CellReclaimer::getAmount)
        .documentation("Stored power.").add()
        .append(new KeyedCodec<>("Mode", Codec.STRING), CellReclaimer::restoreMode, r -> r.mode.name())
        .documentation("The selected treatment.").add()
        .append(new KeyedCodec<>("Progress", Codec.INTEGER), (r, n) -> r.progress = n, r -> r.progress)
        .documentation("Paid ticks on that treatment.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (r, v) -> Containers.copy(v, r.input), CellReclaimer::input)
        .documentation("Faded cells.").add()
        .append(new KeyedCodec<>("Additive", SimpleItemContainer.CODEC), (r, v) -> Containers.copy(v, r.additive),
            CellReclaimer::additive).documentation("Restoration ingredient.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (r, v) -> Containers.copy(v, r.output), CellReclaimer::output)
        .documentation("Finished products.").add()
        .afterDecode(r -> r.progress = Math.clamp(r.progress, 0, r.mode.ticks - 1)).build();

    private final SimpleItemContainer input = PrismSlots.slot(CellReclaimer::acceptsInput);
    private final SimpleItemContainer additive = PrismSlots.slot(CellReclaimer::acceptsAdditive);
    private final SimpleItemContainer output = PrismSlots.slot(s -> CrystalReactor.acceptsFuel(s)
        || PrismSlots.matches(s, Reactors.FLAKES));
    private long energy;
    private Mode mode = Mode.STRIP;
    private int progress;
    private Status status = Status.IDLE;
    private final EnergyRate in = new EnergyRate();
    private long clock;
    private long received;
    private World world;
    private int x, y, z;

    public static boolean acceptsInput(@Nullable ItemStack stack) { return PrismSlots.matches(stack, Reactors.FADED); }

    public static boolean acceptsAdditive(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        for (Mode mode : Mode.values()) {
            if (!mode.ingredient.isEmpty() && mode.ingredient.equals(stack.getItemId())) return true;
        }
        return false;
    }

    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer additive() { return additive; }
    public SimpleItemContainer output() { return output; }
    public float progress() { return (float) progress / mode.ticks; }
    public float inPerTick() { return in.perTick(clock); }
    public long cost() { return mode.cost; }
    public Mode mode() { return mode; }
    public Status status() { return status; }
    public boolean working() { return status == Status.WORKING; }
    public boolean paused() { return status == Status.PAUSED; }

    @Override @Nonnull public ItemPort port(@Nullable Direction face) { return PrismSlots.port(face, input, additive, output); }
    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 250_000; }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long n, boolean simulate) { return 0; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, 0L, getCapacity()); }

    @Override
    public long insert(long n, boolean simulate) {
        long taken = Math.clamp(n, 0L, Math.min(getCapacity() - energy, 8_192 - received));
        if (!simulate && taken > 0) {
            received += taken;
            energy += taken;
            in.add(clock, taken);
        }
        return taken;
    }

    void bind(World owner, int bx, int by, int bz) {
        world = owner;
        x = bx;
        y = by;
        z = bz;
    }

    private void restoreMode(String name) {
        for (Mode value : Mode.values()) {
            if (value.name().equals(name)) {
                mode = value;
                return;
            }
        }
        mode = Mode.STRIP;
        progress = 0;
    }

    public boolean setMode(Mode next) {
        if (next == null || world != null && (!world.isInThread() || Reactors.reclaimer(world, x, y, z) != this)) {
            return false;
        }
        if (mode != next) {
            mode = next;
            progress = 0;
            status = Status.IDLE;
            if (world != null) BlockEntities.markChanged(world, x, y, z);
        }
        return true;
    }

    boolean tick(boolean signal) {
        clock++;
        received = 0;
        status = signal ? Status.PAUSED : advance();
        return status == Status.WORKING;
    }

    private Status advance() {
        var cells = input.getItemStack((short) 0);
        if (ItemStack.isEmpty(cells) && progress == 0) return Status.IDLE;
        if (!acceptsInput(cells) || cells.getQuantity() < mode.faded) return Status.NO_CELL;
        var ingredient = additive.getItemStack((short) 0);
        if (!mode.ingredient.isEmpty() && !PrismSlots.matches(ingredient, mode.ingredient)) return Status.NO_ADDITIVE;
        if (energy < mode.cost) return Status.NO_POWER;
        var product = new ItemStack(mode.product, mode.quantity);
        if (!PrismSlots.fits(output, product)) return Status.FULL;
        if (progress + 1 == mode.ticks) {
            if (!finish(cells, ingredient, product)) return Status.FULL;
            progress = 0;
        } else {
            progress++;
        }
        energy -= mode.cost;
        return Status.WORKING;
    }

    private boolean finish(ItemStack cells, @Nullable ItemStack ingredient, ItemStack product) {
        var previous = output.getItemStack((short) 0);
        if (!PrismSlots.take(input, mode.faded)) return false;
        if (!mode.ingredient.isEmpty() && !PrismSlots.take(additive, 1)) {
            input.setItemStackForSlot((short) 0, cells, false);
            return false;
        }
        var result = output.addItemStack(product, true, false, true);
        if (result.succeeded() && ItemStack.isEmpty(result.getRemainder())) return true;
        output.setItemStackForSlot((short) 0, previous, false);
        input.setItemStackForSlot((short) 0, cells, false);
        if (!mode.ingredient.isEmpty()) additive.setItemStackForSlot((short) 0, ingredient, false);
        return false;
    }

    List<ItemStack> contents() { return PrismSlots.contents(input, additive, output); }

    @Override
    public CellReclaimer clone() {
        var copy = new CellReclaimer();
        copy.mode = mode;
        copy.progress = progress;
        copy.energy = energy;
        Containers.copy(input, copy.input);
        Containers.copy(additive, copy.additive);
        Containers.copy(output, copy.output);
        return copy;
    }
}
