package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.item.OpenItems;
import com.hytaleinfinite.api.item.Treated;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.CarriedInventory;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.function.Predicate;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * "KineticDepot": a stand with one stack of things on it, for machines overhead to work on, and
 * what they've made of them round it. See {@link Depots}.
 */
public final class Depot implements Component<ChunkStore>, ItemPorts, ItemPort, Worktop, CarriedInventory {
    public static final String ID = "KineticDepot";
    /** How many stacks of what's been made on it there's room for. */
    public static final short MADE_SLOTS = 4;
    /** How high its top is, in blocks. */
    static final double TOP = 25 / 32.0;

    /** How far from the middle of its top the things made on it are put aside, in blocks. */
    private static final double ASIDE = 10 / 32.0;
    /** Which way from the middle each of them goes. */
    private static final Direction[] ASIDE_WAYS = {Direction.SOUTH, Direction.EAST, Direction.NORTH, Direction.WEST};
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
        .append(new KeyedCodec<>("Treated", Treated.CODEC), (d, v) -> d.treated = v, d -> d.treated)
        .documentation("How far what lies on it has got with being treated where it lies: washed, say.")
        .add()
        .build();

    private final SimpleItemContainer items = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer made = new SimpleItemContainer(MADE_SLOTS);
    private final CombinedItemContainer cargo = new CombinedItemContainer(items, made);
    private final ContainerPort free = new ContainerPort(List.of(items), List.of(made, items));
    private final ContainerPort working = new ContainerPort(List.of(items), List.of(made));
    private boolean lifted;

    /** Keep both input and finished stacks aboard. Never lift a workpiece during a machine stroke. */
    @Nullable CombinedItemContainer cargo() {
        return !lifted && claimed == 0 ? cargo : null;
    }

    /** What a machine made last, lying where it was made until the machine starts again; then null. */
    @Nullable
    private ItemStack justMade;
    /** For how many more ticks a machine has something to do with what lies on it. */
    private int claimed;
    /** How far what lies on it has got with being treated where it lies. */
    private Treated treated = new Treated();

    boolean available() {
        return !lifted && claimed == 0 && justMade == null;
    }

    public Depot() {}

    private Depot(Depot other) {
        Containers.copy(other.items, items);
        Containers.copy(other.made, made);
        treated = new Treated(other.treated);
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
        if (count <= 0 || ItemStack.isEmpty(stack) || stack.getQuantity() < count || !Containers.fits(made, things)) {
            return false;
        }
        if (!simulate) {
            items.removeItemStackFromSlot((short) 0, count);
            if (!things.isEmpty()) made.addItemStacks(things);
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

    /**
     * What lies on it, out in the open where air blown over it reaches it, at a block: a stack in its
     * middle, or nothing. What that becomes lies there in its place, and what more is made of it
     * goes among what's been made on it, or falls off if there's no room.
     */
    @Nonnull
    List<OpenItems.Lying> lying(@Nonnull World world, int x, int y, int z) {
        if (ItemStack.isEmpty(held())) {
            return List.of();
        }
        return List.of(new OpenItems.Lying() {
            @Override
            @Nonnull
            public ItemStack stack() {
                ItemStack stack = held();
                return stack == null ? ItemStack.EMPTY : stack;
            }

            @Override
            @Nonnull
            public Treated treated() {
                return treated;
            }

            @Override
            @Nonnull
            public Vector3d where() {
                return new Vector3d(x + 0.5, y + TOP, z + 0.5);
            }

            @Override
            public void become(@Nonnull List<ItemStack> things) {
                items.setItemStackForSlot((short) 0, things.isEmpty() ? ItemStack.EMPTY : things.getFirst());
                for (ItemStack more : things.subList(Math.min(1, things.size()), things.size())) {
                    if (made.canAddItemStack(more)) {
                        made.addItemStack(more);
                    } else {
                        DroppedItems.fling(world, where().add(0, 0.2, 0), new Vector3d(0, 3, 0), more);
                    }
                }
                BlockEntities.markChanged(world, x, y, z);
            }
        });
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
        treated = new Treated();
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
        return this;
    }

    @Override public boolean canInsert() { return !lifted; }
    @Override public boolean canExtract() { return !lifted; }
    @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
        return lifted ? 0 : free.insert(stack, simulate);
    }
    @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
        return !lifted && free.canInsertAll(stacks);
    }

    @Override @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> match, boolean simulate) {
        return lifted ? null : (claimed > 0 ? working : free).extract(max, match, simulate);
    }

    @Override public boolean validCargo(String blockId) {
        if (lifted || !"Kinetic_Depot".equals(blockId)) return false;
        for (var stack : contents()) {
            if (!stack.isValid() || stack.getQuantity() > stack.getItem().getMaxStack()) return false;
        }
        return true;
    }

    @Override public boolean readyToLift(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return !lifted && claimed == 0 && Depots.at(world, x, y, z) == this
            && !Depots.isUnderMachine(world, x, y, z) && Bonds.detached(world, pos);
    }

    @Override public boolean releaseCargo(World world, long pos) {
        if (!StorageTransfer.moving(world, pos) || !readyToLift(world, pos)) return false;
        lifted = true;
        takeAll();
        return cargo.isEmpty();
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
        ItemDisplays.Shown[] look = new ItemDisplays.Shown[ItemDisplays.PILE * (1 + MADE_SLOTS)];
        Vector3d middle = new Vector3d(x + 0.5, y + TOP, z + 0.5);
        DepotPile space = flat ? DepotPile.MIDDLE : DepotPile.OPEN;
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
            if (quantity == 0) {
                continue;
            }
            space = DepotPile.MIDDLE;
            Direction way = ASIDE_WAYS[slot % ASIDE_WAYS.length];
            Vector3d aside = new Vector3d(way.dx, 0, way.dz).mul(ASIDE).add(middle);
            DepotPile.SIDE.show(look, 1 + slot, stack, quantity, aside);
        }
        ItemStack there = justMade != null ? justMade : held();
        if (!ItemStack.isEmpty(there)) {
            space.show(look, 0, there, flat || justMade != null ? 1 : there.getQuantity(), middle);
        }
        return look;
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
