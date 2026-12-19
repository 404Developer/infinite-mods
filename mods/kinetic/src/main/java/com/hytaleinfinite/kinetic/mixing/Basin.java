package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.item.Workplace;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Holds ingredients and products for the mixer or press overhead. The two pairs of liquid tanks
 * are independent of the item slots and the spout to a belt or depot a block lower beside it.
 */
public final class Basin implements Component<ChunkStore>, ItemPorts.Station, FluidPorts, Workplace {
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
        .documentation("Holds ingredients and products under a mixer or press.")
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (b, v) -> Containers.copy(v, b.input), b -> b.input)
        .documentation("What's in it to be mixed: a stack of each kind of thing.")
        .add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (b, v) -> Containers.copy(v, b.output), b -> b.output)
        .documentation("What's been made in it.")
        .add()
        .append(new KeyedCodec<>("Pouring", SimpleItemContainer.CODEC), (b, v) -> Containers.copy(v, b.pouring), b -> b.pouring)
        .documentation("What's been made in it, on its way out of its spout.")
        .add()
        .append(new KeyedCodec<>("Liquids", BasinFluids.CODEC), (b, v) -> b.fluids.copyFrom(v), b -> b.fluids)
        .documentation("Two liquid inputs and two liquid products.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), (b, v) -> b.filter = v, Basin::filter)
        .documentation("Only make recipes with this item or its liquid among the products.").add()
        .append(new KeyedCodec<>("ProductRule", HandlingFilter.CODEC), (b, v) -> b.rule = v, b -> b.rule)
        .documentation("Optional item list or attribute filter copied from a card.").add()
        .append(new KeyedCodec<>("LiquidProduct", Codec.STRING), (b, v) -> b.liquidFilter = v, b -> b.liquidFilter)
        .documentation("Exact liquid copied from a filled container.").add()
        .append(new KeyedCodec<>("Outlet", Codec.STRING), (b, v) -> b.route = parse(v), b -> b.route.name())
        .documentation("UP for automatic routing, DOWN to hold, or a horizontal outlet.").add()
        .build();

    private final SimpleItemContainer input = new SimpleItemContainer(SLOTS);
    private final SimpleItemContainer output = new SimpleItemContainer(SLOTS);
    private final SimpleItemContainer pouring = new SimpleItemContainer(SLOTS);
    final BasinFluids fluids = new BasinFluids();
    private String filter = "";
    private String liquidFilter = "";
    @Nullable private HandlingFilter rule;
    Direction route = Direction.UP;
    double turn;
    /** Which way its spout points, if it has one out: toward a belt or depot a block lower beside it. */
    @Nullable
    private Direction spout;

    public Basin() {}

    private Basin(Basin other) {
        Containers.copy(other.input, input);
        Containers.copy(other.output, output);
        Containers.copy(other.pouring, pouring);
        fluids.copyFrom(other.fluids);
        filter = other.filter;
        liquidFilter = other.liquidFilter;
        rule = other.rule;
        route = other.route;
    }

    private static Direction parse(String saved) {
        for (var direction : Direction.ALL) {
            if (direction.name().equals(saved)) return direction;
        }
        return Direction.UP;
    }

    /** World outlet, or UP for automatic and DOWN for holding the products. */
    public Direction route() { return route; }

    public void turnOutlet(java.util.function.UnaryOperator<Direction> turn) {
        // Up and down denote Automatic and Hold. Only the horizontal outlets are physical.
        if (route.dy == 0) {
            Direction next = turn.apply(route);
            if (next.dy == 0) route = next;
        }
    }

    public String outlet() {
        return route == Direction.UP ? "Automatic" : route == Direction.DOWN ? "Hold" : route.name();
    }

    /** A manually selected spout can also flush the products stored before it was fitted. */
    boolean flush(ItemPort port) {
        boolean sent = false;
        for (short i = 0; i < SLOTS; i++) {
            ItemStack stack = output.getItemStack(i);
            if (!ItemStack.isEmpty(stack)) sent |= Containers.move(output, i, port, stack.getQuantity()) > 0;
        }
        return sent;
    }

    @Override
    public boolean localFluidFaces() { return true; }

    @Override
    @Nonnull
    public FluidPort fluidPort(@Nullable Direction side) {
        return fluids.port(side);
    }

    @Override
    public List<FluidPort> fluidPorts(@Nullable Direction side) {
        return fluids.ports(side);
    }

    @Nonnull
    public String filter() {
        return filter;
    }

    /** Rebuild only the product choice. Recipes, ingredients and remaining fluid stay here. */
    @Nullable public ItemStack productExample() {
        if (filter.isEmpty()) return null;
        if (rule != null) return RoutingTools.write(new ItemStack(filter), rule);
        if (!liquidFilter.isEmpty() && filter.equals(FluidContainers.SAMPLE)) {
            return FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), liquidFilter);
        }
        return new ItemStack(filter);
    }

    boolean filter(@Nullable ItemStack sample) {
        var card = RoutingTools.card(sample) ? HandlingFilter.read(sample) : null;
        if (card != null && !card.ready()) return false;
        rule = card;
        filter = ItemStack.isEmpty(sample) ? "" : sample.getItemId();
        var liquid = LiquidMeasure.drain(sample);
        liquidFilter = liquid == null ? "" : liquid.liquid();
        return true;
    }

    boolean selects(Mixes.Mix mix) {
        if (rule == null) {
            if (filter.isEmpty()) return true;
            for (var stack : mix.made()) if (filter.equals(stack.getItemId())) return true;
            for (var liquid : mix.give()) {
                if (liquid.chance() <= 0) continue;
                if (liquid.id().equals(liquidFilter) || liquidFilter.isEmpty()
                        && filter.equals(FluidContainers.EMPTY + "_" + liquid.id())) return true;
            }
            return false;
        }
        // Allow lists need one matching product. Deny lists veto a batch containing any denied product.
        boolean deny = rule.denies();
        for (var stack : mix.made()) if (rule.accepts(stack) != deny) return !deny;
        for (var liquid : mix.give()) {
            if (liquid.chance() <= 0) continue;
            var container = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), liquid.id());
            if (container != null && rule.accepts(container) != deny) return !deny;
        }
        return deny;
    }

    /** Which way its spout points; null if it has none out, and keeps what's made. */
    @Nullable
    public Direction spout() {
        return spout;
    }

    /** A blocked manual spout still holds its queue, even without a receiver right now. */
    public boolean deliver(@Nullable Direction way, @Nullable ItemPort into, List<FluidPort> liquids) {
        spout = way;
        boolean changed = !isPoured() && pour(into);
        if (way != null) {
            if (route.dy == 0 && into != null && into.canInsert()) changed |= flush(into);
            if (!liquids.isEmpty()) changed |= fluids.pour(liquids);
        }
        return changed;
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

    /** Products still in the bowl are eligible after incoming items. The spout queue is committed. */
    List<ItemStack> batch() {
        var stacks = inputs();
        if (!output.isEmpty()) {
            for (short slot = 0; slot < SLOTS; slot++) {
                var item = output.getItemStack(slot);
                stacks.add(item == null ? ItemStack.EMPTY : item);
            }
        }
        return stacks;
    }

    boolean hasInputs() {
        return !input.isEmpty() || !output.isEmpty() || fluids.hasFeed();
    }

    /** Counts use the same order as batch(). */
    void use(@Nonnull int[] counts) {
        for (short slot = 0; slot < counts.length; slot++) {
            if (counts[slot] > 0) {
                (slot < SLOTS ? input : output).removeItemStackFromSlot((short) (slot % SLOTS), counts[slot]);
            }
        }
    }

    boolean hasRoomFor(@Nonnull List<ItemStack> made, int[] counts) {
        if (made.isEmpty()) return true;
        if (spout != null) return Containers.fits(pouring, made);
        if (Containers.fits(output, made)) return true;
        SimpleItemContainer trial = null;
        for (short slot = 0; slot + SLOTS < counts.length; slot++) {
            if (counts[slot + SLOTS] == 0) continue;
            if (trial == null) {
                trial = new SimpleItemContainer(SLOTS);
                Containers.copy(output, trial);
            }
            trial.removeItemStackFromSlot(slot, counts[slot + SLOTS]);
        }
        return trial != null && Containers.fits(trial, made);
    }

    /** Takes in what's been made: to keep, or to pour out. */
    void made(@Nonnull List<ItemStack> made) {
        if (!made.isEmpty()) {
            (spout == null ? output : pouring).addItemStacks(made);
        }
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

    /** Recover even a blocked spout. A hand never spills the liquids. */
    @Nonnull
    List<ItemStack> takeAll() {
        List<ItemStack> all = Containers.stacks(output);
        all.addAll(Containers.stacks(input));
        all.addAll(Containers.stacks(pouring));
        input.clear();
        output.clear();
        pouring.clear();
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

    @Override @Nullable
    public ItemPort handPort(Direction side, @Nullable ItemStack held) {
        if (!ItemStack.isEmpty(held) && (LiquidMeasure.empty(held) || LiquidMeasure.drain(held) != null)) return null;
        return access(false);
    }

    /** A filtered pickup on any face can recover unused ingredients after matching products. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return access(true);
    }

    private ItemPort access(boolean ingredients) {
        return new ItemPort() {
            @Override @Nonnull
            public ItemPort outputsOnly() { return ingredients ? access(false) : this; }

            @Override
            public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
                Basin trial = new Basin(Basin.this);
                for (var stack : stacks) {
                    if (ItemStack.isEmpty(stack) || trial.insert(stack, false) != stack.getQuantity()) return false;
                }
                return !stacks.isEmpty();
            }

            @Override
            public int insert(@Nonnull ItemStack stack, boolean simulate) {
                return Basin.this.insert(stack, simulate);
            }

            @Override
            @Nullable
            public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                // Products already committed to a spout keep their route.
                return new ContainerPort(List.of(), ingredients ? List.of(output, input) : List.of(output))
                    .extract(max, filter, simulate);
            }
        };
    }

    /** The usable bowl is between the floor at 6 texels and the lip at 24. */
    double level() {
        return FLOOR + fluids.amount() * (14.0 / 32 / (4 * FluidContainers.VOLUME));
    }

    /** The ingredients float on any liquid and turn while the whisk is down. */
    @Nonnull
    ItemDisplays.Shown[] look(int x, int y, int z) {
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
            Vector3d where = new Vector3d(x + 0.5 + RING * Math.cos(angle), y + level(), z + 0.5 - RING * Math.sin(angle));
            look[i] = new ItemDisplays.Shown(stack, where, (float) (angle + Math.PI / 2), SHOWN_PITCH, SHOWN_SCALE);
        }
        return look;
    }

    /** What the probe says of it. */
    void inspect(@Nonnull List<String> lines, RotationTuple rotation) {
        List<ItemStack> held = Containers.stacks(input);
        if (route != Direction.UP) lines.add("Outlet · " + outlet() + " · wrench again for automatic");
        if (rule != null) lines.add("Product filter · " + rule.describe());
        else if (!liquidFilter.isEmpty()) lines.add("Product filter · " + FluidContainers.name(liquidFilter));
        else if (!filter.isEmpty()) {
            var sample = Item.getAssetMap().getAsset(filter);
            lines.add("Product filter · " + (sample == null ? filter : Format.name(sample, I18nModule.DEFAULT_LANGUAGE)));
        }
        if (!held.isEmpty()) {
            lines.add("Ingredients · " + list(held));
        }
        fluids.inspect(lines, rotation);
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
