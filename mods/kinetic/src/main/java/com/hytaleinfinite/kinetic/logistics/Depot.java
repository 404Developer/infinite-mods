package com.hytaleinfinite.kinetic.logistics;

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
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * "KineticDepot": a stand with one stack of things on it, for machines overhead to work on, and
 * what they've made of them round it. See {@link Depots}.
 */
public final class Depot implements Component<ChunkStore>, ItemPorts, Worktop {
    public static final String ID = "KineticDepot";
    /** How many stacks of what's been made on it there's room for. */
    public static final short MADE_SLOTS = 4;
    /** How high its top is, in blocks. */
    static final double TOP = 25 / 32.0;

    /** How far from the middle of its top the things made on it are put aside, in blocks. */
    private static final double ASIDE = 9.5 / 32.0;
    /** How big those are, against what's in the middle. */
    private static final float ASIDE_SCALE = 0.75f;
    /** Which way from the middle each of them goes. */
    private static final Direction[] ASIDE_WAYS = {Direction.SOUTH, Direction.EAST, Direction.NORTH, Direction.WEST};
    /** The most things shown of one stack, in a pile. */
    private static final int PILE = 4;
    /** How thick each thing in a pile is taken to be, in blocks, and how far round it's turned from the one under it. */
    private static final double LAYER = 0.05;
    private static final float TWIST = 0.7f;
    /** How many ticks a machine's word that it has something to do with what's here holds for. */
    private static final int CLAIM_TICKS = 3;

    public static final BuilderCodec<Depot> CODEC = BuilderCodec.builder(Depot.class, Depot::new)
        .documentation("Holds things out for machines overhead to work on.")
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (d, v) -> Containers.copy(v, d.items), d -> d.items)
        .documentation("What lies on it.")
        .add()
        .append(new KeyedCodec<>("Made", SimpleItemContainer.CODEC), (d, v) -> Containers.copy(v, d.made), d -> d.made)
        .documentation("What machines have made on it.")
        .add()
        .build();

    private final SimpleItemContainer items = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer made = new SimpleItemContainer(MADE_SLOTS);
    /** What a machine made last, lying where it was made until the machine starts again; then null. */
    @Nullable
    private ItemStack justMade;
    /** For how many more ticks a machine has something to do with what lies on it. */
    private int claimed;

    public Depot() {}

    private Depot(Depot other) {
        Containers.copy(other.items, items);
        Containers.copy(other.made, made);
    }

    void tick() {
        if (claimed > 0) {
            claimed--;
        }
        if (justMade != null && count(justMade) == 0) {
            justMade = null; // It's been taken.
        }
    }

    @Override
    @Nullable
    public ItemStack held() {
        return items.getItemStack((short) 0);
    }

    @Override
    public boolean make(int count, @Nonnull List<ItemStack> things, boolean simulate) {
        ItemStack stack = held();
        if (ItemStack.isEmpty(stack) || stack.getQuantity() < count || !made.canAddItemStacks(things)) {
            return false;
        }
        if (!simulate) {
            items.removeItemStackFromSlot((short) 0, count);
            made.addItemStacks(things);
            justMade = things.isEmpty() ? null : things.getFirst();
        }
        return true;
    }

    @Override
    public void claim(boolean starting) {
        claimed = CLAIM_TICKS;
        if (starting) {
            justMade = null;
        }
    }

    /** Whether more could be put on it. */
    boolean hasRoom() {
        ItemStack stack = held();
        return ItemStack.isEmpty(stack) || stack.getQuantity() < stack.getItem().getMaxStack();
    }

    /** Takes everything off it. */
    @Nonnull
    List<ItemStack> takeAll() {
        List<ItemStack> all = contents();
        items.clear();
        made.clear();
        justMade = null;
        return all;
    }

    /** All it holds: what's been made first. */
    @Nonnull
    public List<ItemStack> contents() {
        List<ItemStack> all = Containers.stacks(made);
        all.addAll(Containers.stacks(items));
        return all;
    }

    /**
     * Any side takes things to put on it, and gives what's been made; and what lies on it too,
     * unless a machine has something to do with that.
     */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new ContainerPort(List.of(items), claimed > 0 ? List.of(made) : List.of(made, items));
    }

    /** How many of a thing have been made on it, that are still there. */
    private int count(ItemStack thing) {
        int count = 0;
        for (ItemStack stack : Containers.stacks(made)) {
            if (stack.getItemId().equals(thing.getItemId())) {
                count += stack.getQuantity();
            }
        }
        return count;
    }

    /**
     * What's seen on it: what lies on it in the middle, or what was just made of that, and round
     * it, in piles, what has been made.
     *
     * @param flat whether to pile nothing up in the middle, as a machine comes down on it there
     */
    @Nonnull
    ItemDisplays.Shown[] look(int x, int y, int z, boolean flat) {
        ItemDisplays.Shown[] look = new ItemDisplays.Shown[PILE * (1 + MADE_SLOTS)];
        Vector3d middle = new Vector3d(x + 0.5, y + TOP, z + 0.5);
        ItemStack there = justMade != null ? justMade : held();
        if (!ItemStack.isEmpty(there)) {
            pile(look, 0, there, flat || justMade != null ? 1 : there.getQuantity(), middle, 1);
        }
        // What was just made is among the things made: there's one fewer of it to put aside.
        int inMiddle = justMade == null ? 0 : justMade.getQuantity();
        for (short slot = 0; slot < MADE_SLOTS; slot++) {
            ItemStack stack = made.getItemStack(slot);
            if (ItemStack.isEmpty(stack)) {
                continue;
            }
            int quantity = stack.getQuantity();
            if (inMiddle > 0 && stack.getItemId().equals(justMade.getItemId())) {
                int less = Math.min(inMiddle, quantity);
                inMiddle -= less;
                quantity -= less;
            }
            Direction way = ASIDE_WAYS[slot % ASIDE_WAYS.length];
            Vector3d aside = new Vector3d(way.dx, 0, way.dz).mul(ASIDE).add(middle);
            pile(look, PILE * (1 + slot), stack, quantity, aside, ASIDE_SCALE);
        }
        return look;
    }

    /** Lays out a pile of a thing: one, and one more each time there are four times as many. */
    private static void pile(ItemDisplays.Shown[] look, int from, ItemStack thing, int quantity, Vector3d at, float scale) {
        int size = 0;
        for (int enough = 1; size < PILE && quantity >= enough; enough *= 4) {
            Vector3d place = new Vector3d(at).add(0, size * LAYER * scale, 0);
            look[from + size] = new ItemDisplays.Shown(thing, place, size * TWIST, scale);
            size++;
        }
    }

    /** What the probe says of it. */
    void inspect(@Nonnull List<String> lines) {
        ItemStack stack = held();
        lines.add(ItemStack.isEmpty(stack) ? "Nothing on it" : "On it: " + Format.items(stack));
        for (ItemStack thing : Containers.stacks(made)) {
            lines.add("Made: " + Format.items(thing));
        }
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Depot(this);
    }
}
