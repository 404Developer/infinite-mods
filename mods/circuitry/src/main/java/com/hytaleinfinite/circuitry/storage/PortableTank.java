package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The same valve and capacity rules apply in hand, on pipes and at the canister tap. */
public final class PortableTank extends StorageBlock<PortableTank> implements FluidPorts, FluidPort {
    public static final String ID = "CircuitryPortableTank";
    public static final String SMALL = "Circuitry_Portable_Tank";
    public static final String LARGE = SMALL + "_Large";
    public static final int STANDARD = 16_000;
    public static final int REINFORCED = 256_000;
    public static final BuilderCodec<PortableTank> CODEC = BuilderCodec.builder(PortableTank.class, PortableTank::new)
        .documentation("A portable single-fluid reservoir with a bidirectional valve.")
        .append(new KeyedCodec<>("Capacity", Codec.INTEGER), (t, n) -> t.size = n, PortableTank::capacity)
        .documentation("Tank volume in millibuckets.").add()
        .append(new KeyedCodec<>("Contents", FluidStore.CODEC), (t, v) -> t.contents = v, t -> t.contents)
        .documentation("Stored fluid.").add()
        .append(new KeyedCodec<>("Valve", FLOW), (t, mode) -> t.mode = mode, PortableTank::valve)
        .documentation("Permitted flow direction.").add()
        .afterDecode(PortableTank::normalize).build();

    private int size = STANDARD;
    private FluidStore contents = new FluidStore(STANDARD);
    private boolean validTank = true;

    private void normalize() {
        validTank = (size == REINFORCED || size == STANDARD) && contents.amount() <= size
            && (contents.amount() == 0 || FluidContainers.supported(contents.fluid()));
        size = size == REINFORCED ? REINFORCED : STANDARD;
        var stored = contents;
        contents = new FluidStore(size);
        if (FluidContainers.supported(stored.fluid())) {
            contents.set(stored.fluid(), stored.amount());
        }
    }

    @Nullable
    public static PortableTank at(World world, int x, int y, int z) {
        return IndustrialStorage.get(IndustrialStorage.tanks, world, x, y, z);
    }

    /** A loose, unmarked shell is an empty tank of its own size. */
    @Nullable
    public static PortableTank unpack(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1
                || !SMALL.equals(stack.getItemId()) && !LARGE.equals(stack.getItemId())) {
            return null;
        }
        if (!hasData(stack)) {
            var empty = new PortableTank();
            empty.size = LARGE.equals(stack.getItemId()) ? REINFORCED : STANDARD;
            empty.normalize();
            return empty;
        }
        return IndustrialStorage.read(stack, CODEC);
    }

    @Override public PortableTank clone() {
        var copy = new PortableTank();
        copy.size = size;
        copy.copyFrom(this);
        return copy;
    }

    @Override void copyFrom(PortableTank source) {
        contents = source.contents.copy();
        mode = source.mode;
    }

    @Override String item() { return size == REINFORCED ? LARGE : SMALL; }
    @Override boolean validContents() { return validTank; }
    @Override boolean pristine() { return amount() == 0 && mode == SideMode.BOTH; }
    @Override public ItemStack write(ItemStack shell) {
        if (!item().equals(shell.getItemId()) || shell.getQuantity() != 1) throw new IllegalArgumentException("Wrong tank shell");
        return label(shell, CODEC, this);
    }
    @Override String describe() {
        String name = amount() > 0 ? FluidContainers.name(fluid()) : "Empty";
        return name + " · " + Format.number(amount()) + " / " + Format.number(size) + " mB · " + flowText();
    }

    public SideMode valve() { return mode; }

    @Override String appearance(World world, int x, int y, int z) {
        if (amount() == 0) return Blocks.DEFAULT_STATE;
        // Reserve the highest level for a completely full vessel.
        return fluid() + (1 + 7 * amount() / size);
    }

    @Override @Nullable public FluidPort fluidPort(@Nullable Direction side) {
        return detached || side != null && mode == SideMode.OFF ? null : this;
    }
    @Override @Nonnull public String fluid() { return contents.fluid(); }
    @Override public int amount() { return contents.amount(); }
    @Override public int capacity() { return size; }
    @Override public boolean canInsert() { return !detached && mode.in(); }
    @Override public boolean canExtract() { return !detached && mode.out(); }

    @Override
    public int insert(@Nonnull String id, int amount, boolean simulate) {
        int moved = canInsert() && FluidContainers.supported(id) ? contents.insert(id, amount, simulate) : 0;
        if (!simulate && moved > 0) dirty = true;
        return moved;
    }

    @Override
    public int extract(@Nonnull String id, int amount, boolean simulate) {
        int moved = canExtract() ? contents.extract(id, amount, simulate) : 0;
        if (!simulate && moved > 0) dirty = true;
        return moved;
    }
}
