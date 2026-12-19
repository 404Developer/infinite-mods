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
public final class MechanicalCrafter implements Component<ChunkStore>, ItemPorts, ItemPort {
    static final String ID = "KineticMechanicalCrafter";
    static ComponentType<ChunkStore, MechanicalCrafter> type;
    public static final BuilderCodec<MechanicalCrafter> CODEC = BuilderCodec
        .builder(MechanicalCrafter.class, MechanicalCrafter::new)
        .append(new KeyedCodec<>("Item", ItemStack.CODEC), (c, v) -> c.item = ItemStack.isEmpty(v) ? null : v, c -> c.item)
        .documentation("One ingredient or the remaining finished stack.").add()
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

    public boolean canPack() { return !busy && !finished && progress == 0 && order == 0; }
    public boolean idle() { return !busy && item == null && !finished && progress == 0; }
    @Nullable public ItemStack item() { return item; }
    public boolean finished() { return finished; }
    public boolean covered() { return covered; }
    public Arrow arrow() { return arrow; }
    public String product() { return product; }
    public int joinedEdges() { return joins; }
    public double progress() { return progress; }
    public String status() { return status; }

    String state() {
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
        shipment = "";
        order = 0;
        progress = 0;
        busy = false;
        pulse = false;
    }

    @Nonnull
    List<ItemStack> contents() {
        if (item == null) return List.of();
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
        if (covered || item != null || busy || ItemStack.isEmpty(offered)) {
            return 0;
        }
        if (!simulate) {
            item = offered.withQuantity(1);
        }
        return 1;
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
