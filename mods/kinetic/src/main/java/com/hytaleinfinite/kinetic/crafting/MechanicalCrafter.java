package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One square on a crafting wall. The item belongs to this block until the whole recipe commits.
 * Moving displays do not transfer inventory ownership between blocks or across chunk boundaries.
 */
public final class MechanicalCrafter implements Component<ChunkStore>, ItemPorts.Station, ItemPort {
    static final int MAX_UNITS = 256;
    static final String ID = "KineticMechanicalCrafter";
    static ComponentType<ChunkStore, MechanicalCrafter> type;
    public static final BuilderCodec<MechanicalCrafter> CODEC = BuilderCodec
        .builder(MechanicalCrafter.class, MechanicalCrafter::new)
        .append(new KeyedCodec<>("Item", ItemStack.CODEC), (c, v) -> c.item = ItemStack.isEmpty(v) ? null : v, c -> c.item)
        .documentation("One ingredient or the remaining finished stack.").add()
        .append(new KeyedCodec<>("ExtraUnits", Codec.INTEGER), (c, v) -> c.extra = Math.clamp(v, 0, MAX_UNITS - 1),
            c -> c.extra == 0 ? null : c.extra)
        .documentation("Identical extra units supplied toward a recipe larger than the wall.").add()
        .append(new KeyedCodec<>("Finished", Codec.BOOLEAN), (c, v) -> c.finished = v, c -> c.finished)
        .documentation("Whether this face is holding output.").add()
        .append(new KeyedCodec<>("Remaining", new ArrayCodec<>(ItemStack.CODEC, ItemStack[]::new)),
            (c, v) -> c.remaining = java.util.Arrays.stream(v).filter(s -> !ItemStack.isEmpty(s)).toList(),
            c -> c.remaining.isEmpty() ? null : c.remaining.toArray(ItemStack[]::new))
        .documentation("Finished stacks waiting behind the current output, in delivery order.").add()
        .append(new KeyedCodec<>("Covered", Codec.BOOLEAN), (c, v) -> c.covered = v, c -> c.covered)
        .documentation("Keep this space blank, including during automatic feeding.").add()
        .append(new KeyedCodec<>("Arrow", Codec.INTEGER), (c, v) -> c.arrow = Arrow.ALL[Math.floorMod(v, 4)], c -> c.arrow.ordinal())
        .documentation("Direction of travel on the front.").add()
        .append(new KeyedCodec<>("JoinedEdges", Codec.INTEGER), (c, v) -> c.joins = v & 15, c -> c.joins)
        .documentation("Shared input edges on this face. Each neighbour must agree.").add()
        .append(new KeyedCodec<>("Product", Codec.STRING), (c, v) -> c.product = v, c -> c.product)
        .documentation("Product sample used when this face is the outlet.").add()
        .append(new KeyedCodec<>("Lessons", Codec.STRING_ARRAY), (c, v) -> c.lessons = List.of(v),
            c -> c.lessons.isEmpty() ? null : c.lessons.toArray(String[]::new))
        .documentation("Known recipes taught with the current product sample.").add()
        .append(new KeyedCodec<>("Shipment", Codec.STRING), (c, v) -> c.shipment = v, c -> c.shipment)
        .documentation("Product requested for this delivery only. Empty for a manually loaded wall.").add()
        .append(new KeyedCodec<>("Order", Codec.LONG), (c, v) -> c.order = v, c -> c.order)
        .documentation("Layout in progress at the outlet, including any spaces skipped by a pulse.").add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE), (c, v) -> c.progress = Math.max(0, v), c -> c.progress)
        .documentation("How far the ingredients have travelled.").add()
        .afterDecode(c -> {
            c.finished &= c.item != null;
            if (!c.finished) c.remaining = List.of();
            if (c.finished || c.item == null || c.item.getQuantity() != 1) c.extra = 0;
            c.pulse = !c.shipment.isEmpty();
        })
        .build();

    public enum Arrow {
        DOWN("Down"), LEFT("Left"), UP("Up"), RIGHT("Right");
        private static final Arrow[] ALL = values();
        final String label;

        Arrow(String label) {
            this.label = label;
        }

        public Direction direction(Direction front) {
            return switch (this) {
                case DOWN -> Direction.DOWN;
                case UP -> Direction.UP;
                case LEFT -> Direction.of(-front.dz, 0, front.dx);
                case RIGHT -> Direction.of(front.dz, 0, -front.dx);
            };
        }
    }

    @Nullable private ItemStack item;
    private boolean finished;
    private int extra;
    int needed = 1;
    private List<ItemStack> remaining = List.of();
    private boolean covered;
    private Arrow arrow = Arrow.DOWN;
    int joins;
    String product = "";
    List<String> lessons = List.of();
    String shipment = "";
    @Nullable WallCrafts.Match match;
    // Only the outlet tracks the job. The other faces still own their individual ingredients.
    long order;
    double progress;
    boolean pulse;
    boolean busy;
    String status = "";

    @Nullable
    public static MechanicalCrafter at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public static ComponentType<ChunkStore, MechanicalCrafter> getComponentType() { return type; }

    public boolean canPack() { return !busy && !finished && progress == 0 && order == 0; }
    public boolean idle() { return !busy && item == null && !finished && progress == 0; }
    @Nullable public ItemStack item() { return item; }
    public boolean finished() { return finished; }
    public int supplied() { return item == null ? 0 : 1 + extra; }
    public int required() { return Math.max(needed, supplied()); }
    public boolean covered() { return covered; }
    public Arrow arrow() { return arrow; }
    public String product() { return product; }
    public int joinedEdges() { return joins; }
    public double progress() { return progress; }
    public String status() { return status; }
    public void trigger() { pulse = true; }

    public String state() {
        if (busy) {
            return "Active" + arrow.label;
        }
        return arrow == Arrow.DOWN ? Blocks.DEFAULT_STATE : arrow.label;
    }

    void turn() {
        arrow = Arrow.ALL[(arrow.ordinal() + 1) % 4];
        cancel();
    }

    boolean toggleCover() {
        if (item != null || busy) {
            return false;
        }
        covered = !covered;
        cancel();
        return true;
    }

    void cancel() {
        needed = 1;
        shipment = "";
        order = 0;
        progress = 0;
        busy = false;
        pulse = false;
    }

    @Nonnull
    public List<ItemStack> contents() {
        if (item == null) return List.of();
        if (extra > 0) {
            var stacks = new java.util.ArrayList<ItemStack>();
            int left = supplied();
            while (left > 0) {
                int count = Math.min(left, stackSize());
                stacks.add(item.withQuantity(count));
                left -= count;
            }
            return stacks;
        }
        if (remaining.isEmpty()) return List.of(item);
        var drops = new java.util.ArrayList<ItemStack>(1 + remaining.size());
        drops.add(item);
        drops.addAll(remaining);
        return drops;
    }

    @Override @Nonnull public ItemPort port(@Nullable Direction side) { return this; }

    @Override @Nonnull
    public ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        return new CrafterInputs(world, com.hytaleinfinite.api.world.BlockPos.pack(x, y, z), this);
    }

    @Override
    public int insert(@Nonnull ItemStack offered, boolean simulate) {
        int room = roomFor(offered);
        if (room == 0) return 0;
        int accepted = Math.min(offered.getQuantity(), room);
        if (!simulate) {
            if (item == null) item = offered.withQuantity(1);
            else extra += accepted;
        }
        return accepted;
    }

    int roomFor(ItemStack offered) {
        if (covered || finished || busy || ItemStack.isEmpty(offered)) return 0;
        if (item == null) return 1;
        if (needed <= supplied() || !item.equals(offered.withQuantity(1))) return 0;
        return needed - supplied();
    }

    private int stackSize() {
        return item == null || item.getItem() == null ? 1 : Math.max(1, item.getItem().getMaxStack());
    }

    void loadIngredient(ItemStack sample, int count) {
        item = sample;
        extra = count - 1;
    }

    void undoInsertion(int count) {
        if (count <= extra) extra -= count;
        else consume();
    }

    /** Called after checking the exact number of paid units at every occupied face. */
    void consume() {
        item = null;
        extra = 0;
        cancel();
    }

    @Override
    @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (!finished || item == null || max <= 0 || !filter.test(item)) {
            return null;
        }
        int count = Math.min(max, item.getQuantity());
        ItemStack taken = item.withQuantity(count);
        if (!simulate) {
            sent(count);
        }
        return taken;
    }

    /** Manual retrieval can interrupt an unfinished recipe. Automation only collects finished goods. */
    @Nullable
    ItemStack take() {
        if (extra > 0) {
            int count = Math.min(supplied(), stackSize());
            var taken = item.withQuantity(count);
            if (count == supplied()) consume();
            else {
                extra -= count;
                cancel();
            }
            return taken;
        }
        ItemStack was = item;
        if (remaining.isEmpty()) {
            item = null;
            finished = false;
        } else {
            item = remaining.getFirst();
            remaining = remaining.subList(1, remaining.size());
        }
        cancel();
        return was;
    }

    void produce(List<ItemStack> products) {
        if (products.isEmpty()) return;
        item = products.getFirst();
        remaining = List.copyOf(products.subList(1, products.size()));
        finished = true;
    }

    void sent(int count) {
        if (item != null && count > 0) {
            if (count >= item.getQuantity()) {
                take();
            } else {
                item = item.withQuantity(item.getQuantity() - count);
            }
        }
    }

    @Override
    public MechanicalCrafter clone() {
        MechanicalCrafter copy = new MechanicalCrafter();
        copy.item = item;
        copy.extra = extra;
        copy.needed = needed;
        copy.finished = finished;
        copy.remaining = remaining;
        copy.covered = covered;
        copy.arrow = arrow;
        copy.product = product;
        copy.lessons = lessons;
        copy.shipment = shipment;
        copy.joins = joins;
        copy.order = order;
        copy.progress = progress;
        copy.pulse = pulse;
        copy.busy = busy;
        copy.status = status;
        return copy;
    }
}
