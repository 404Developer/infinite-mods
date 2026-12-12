package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.item.Workplace;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * "KineticBasin": holds what a mixer over it mixes, one stack of each kind of thing, and what it
 * makes of them; see {@link Basins}. What's made stays in it, or pours out of its spout onto a
 * belt or depot a block lower beside it.
 */
public final class Basin implements Component<ChunkStore>, ItemPorts, Workplace {
    public static final String ID = "KineticBasin";
    /** How many kinds of thing it holds to mix, and how many stacks of what's made. */
    public static final short SLOTS = 9;
    /** How high its floor is, in blocks. */
    static final double FLOOR = 6 / 32.0;
    /** How far from its middle what it holds lies, in blocks. */
    private static final double RING = 6 / 32.0;
    /** How big what it holds looks, against something dropped. */
    private static final float SHOWN_SCALE = 0.6f;
    /** How far that's tipped up, in radians. */
    private static final float SHOWN_PITCH = 1.1f;

    public static final BuilderCodec<Basin> CODEC = BuilderCodec.builder(Basin.class, Basin::new)
        .documentation("Holds what a mixer over it mixes, and what's made of it.")
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (b, v) -> Containers.copy(v, b.input), b -> b.input)
        .documentation("What's in it to be mixed: a stack of each kind of thing.")
        .add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (b, v) -> Containers.copy(v, b.output), b -> b.output)
        .documentation("What's been made in it.")
        .add()
        .append(new KeyedCodec<>("Pouring", SimpleItemContainer.CODEC), (b, v) -> Containers.copy(v, b.pouring), b -> b.pouring)
        .documentation("What's been made in it, on its way out of its spout.")
        .add()
        .build();

    private final SimpleItemContainer input = new SimpleItemContainer(SLOTS);
    private final SimpleItemContainer output = new SimpleItemContainer(SLOTS);
    private final SimpleItemContainer pouring = new SimpleItemContainer(SLOTS);
    /** Which way its spout points, if it has one out: toward a belt or depot a block lower beside it. */
    @Nullable
    private Direction spout;

    public Basin() {}

    private Basin(Basin other) {
        Containers.copy(other.input, input);
        Containers.copy(other.output, output);
        Containers.copy(other.pouring, pouring);
    }

    /** Which way its spout points; null if it has none out, and keeps what's made. */
    @Nullable
    public Direction spout() {
        return spout;
    }

    void spout(@Nullable Direction way) {
        spout = way;
    }

    /**
     * Puts in as much of a thing as fits, and returns how many that was: it holds one stack of each
     * kind of thing, in the first free place, up to as many as a stack holds.
     */
    public int insert(@Nullable ItemStack stack, boolean simulate) {
        if (ItemStack.isEmpty(stack)) {
            return 0;
        }
        short free = -1;
        for (short slot = 0; slot < SLOTS; slot++) {
            ItemStack there = input.getItemStack(slot);
            if (ItemStack.isEmpty(there)) {
                free = free < 0 ? slot : free;
            } else if (there.isStackableWith(stack)) {
                int room = Math.max(0, there.getItem().getMaxStack() - there.getQuantity());
                int put = Math.min(room, stack.getQuantity());
                if (put > 0 && !simulate) {
                    input.setItemStackForSlot(slot, there.withQuantity(there.getQuantity() + put));
                }
                return put;
            }
        }
        if (free < 0) {
            return 0;
        }
        int put = Math.min(stack.getQuantity(), stack.getItem().getMaxStack());
        if (!simulate) {
            input.setItemStackForSlot(free, stack.withQuantity(put));
        }
        return put;
    }

    /** What it holds to mix, a place for each kind: empty where there's nothing. */
    @Nonnull
    public List<ItemStack> inputs() {
        List<ItemStack> stacks = new ArrayList<>(SLOTS);
        for (short slot = 0; slot < SLOTS; slot++) {
            ItemStack stack = input.getItemStack(slot);
            stacks.add(stack == null ? ItemStack.EMPTY : stack);
        }
        return stacks;
    }

    /** Whether it holds anything to mix. */
    boolean hasInputs() {
        return !input.isEmpty();
    }

    /** Takes away so many of what it holds to mix, a count for each place (see {@link #inputs}). */
    void use(@Nonnull int[] counts) {
        for (short slot = 0; slot < SLOTS && slot < counts.length; slot++) {
            if (counts[slot] > 0) {
                input.removeItemStackFromSlot(slot, counts[slot]);
            }
        }
    }

    /** Whether there's room for these things being made: among what's been made, or to pour out. */
    boolean hasRoomFor(@Nonnull List<ItemStack> made) {
        return (spout == null ? output : pouring).canAddItemStacks(made);
    }

    /** Takes in what's been made: to keep, or to pour out. */
    void made(@Nonnull List<ItemStack> made) {
        (spout == null ? output : pouring).addItemStacks(made);
    }

    /** Whether what it last made has all poured out, so that more can be made. */
    boolean isPoured() {
        return pouring.isEmpty();
    }

    /**
     * Pours out what's on its way out, as far as {@code into} takes it; or, if it has no spout out,
     * puts that among what's been made, as far as there's room. Returns whether any went.
     */
    boolean pour(@Nullable ItemPort into) {
        boolean poured = false;
        for (short slot = 0; slot < SLOTS; slot++) {
            ItemStack stack = pouring.getItemStack(slot);
            if (ItemStack.isEmpty(stack)) {
                continue;
            }
            int went;
            if (spout == null) {
                went = output.canAddItemStack(stack) ? stack.getQuantity() : 0;
                if (went > 0) {
                    output.addItemStack(stack);
                }
            } else {
                went = into == null ? 0 : into.insert(stack, false);
            }
            if (went > 0) {
                pouring.removeItemStackFromSlot(slot, went);
                poured = true;
            }
        }
        return poured;
    }

    /** Takes out all it holds, both to mix and made, but not what's pouring out. */
    @Nonnull
    List<ItemStack> takeAll() {
        List<ItemStack> all = Containers.stacks(output);
        all.addAll(Containers.stacks(input));
        input.clear();
        output.clear();
        return all;
    }

    /** All it holds. */
    @Nonnull
    public List<ItemStack> contents() {
        List<ItemStack> all = Containers.stacks(input);
        all.addAll(Containers.stacks(output));
        all.addAll(Containers.stacks(pouring));
        return all;
    }

    /** Any side takes things to mix, and gives what's been made. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new ItemPort() {
            @Override
            public int insert(@Nonnull ItemStack stack, boolean simulate) {
                return Basin.this.insert(stack, simulate);
            }

            @Override
            @Nullable
            public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                return new ContainerPort(List.of(), List.of(output)).extract(max, filter, simulate);
            }
        };
    }

    /** What's seen in it: what it holds, in a ring on its floor, as it's stirred. */
    @Nonnull
    ItemDisplays.Shown[] look(int x, int y, int z, double turn) {
        ItemDisplays.Shown[] look = new ItemDisplays.Shown[2 * SLOTS];
        List<ItemStack> all = new ArrayList<>(2 * SLOTS);
        for (short slot = 0; slot < SLOTS; slot++) {
            all.add(input.getItemStack(slot));
        }
        for (short slot = 0; slot < SLOTS; slot++) {
            all.add(output.getItemStack(slot));
        }
        int count = (int) all.stream().filter(stack -> !ItemStack.isEmpty(stack)).count();
        int at = 0;
        for (int i = 0; i < all.size(); i++) {
            ItemStack stack = all.get(i);
            if (ItemStack.isEmpty(stack)) {
                continue;
            }
            double angle = turn + 2 * Math.PI * at++ / count;
            Vector3d where = new Vector3d(x + 0.5 + RING * Math.cos(angle), y + FLOOR, z + 0.5 - RING * Math.sin(angle));
            look[i] = new ItemDisplays.Shown(stack, where, (float) (angle + Math.PI / 2), SHOWN_PITCH, SHOWN_SCALE);
        }
        return look;
    }

    /** What the probe says of it. */
    void inspect(@Nonnull List<String> lines) {
        List<ItemStack> held = Containers.stacks(input);
        lines.add(held.isEmpty() ? "Nothing in it to mix" : "To mix: " + list(held));
        List<ItemStack> made = Containers.stacks(output);
        if (!made.isEmpty()) {
            lines.add("Made: " + list(made));
        }
        List<ItemStack> out = Containers.stacks(pouring);
        if (!out.isEmpty()) {
            lines.add("Pouring out, when there's room: " + list(out));
        }
    }

    private static String list(List<ItemStack> stacks) {
        return String.join(", ", stacks.stream().map(Format::items).toList());
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Basin(this);
    }
}
