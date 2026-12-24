package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Two queues and one common return. Only the operator can reclaim unprocessed containers. */
public final class TankExchange implements ItemPort {
    public interface Host extends Component<ChunkStore>, FluidPorts, ItemPorts.Station {
        @Nullable TankExchange exchange();

        /** An empty creative inlet may be waiting for its first committed sample. */
        default boolean awaitingSample() { return false; }

        /** A sectional tank can opt into pickup of a single empty unit. A caller must
         * still check saved settings, adjacent blocks, windows and permissions. */
        default boolean isolatedEmptySection() { return false; }

        @Override @Nullable default ItemPort port(@Nullable Direction side) {
            var trays = exchange();
            return trays == null ? null : trays.face(side);
        }

        /** A mechanical hand holding a bucket or canister still trades directly with the fluid port. */
        @Override @Nullable default ItemPort handPort(Direction side, @Nullable ItemStack held) {
            return LiquidMeasure.empty(held) || LiquidMeasure.drain(held) != null ? null : port(side);
        }
    }

    /** A private working copy of a loose reservoir. Pack it only after updating its contents. */
    public record Reservoir(FluidPort contents, Supplier<ItemStack> pack) {}

    private static final Map<String, Function<ItemStack, Reservoir>> RESERVOIRS = new ConcurrentHashMap<>();

    public static void registerReservoir(String id, Function<ItemStack, Reservoir> unpack) {
        RESERVOIRS.put(id, unpack);
    }

    static boolean hasReservoirs() { return !RESERVOIRS.isEmpty(); }

    public static boolean reservoir(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && RESERVOIRS.containsKey(stack.getItemId());
    }

    public static final BuilderCodec<TankExchange> CODEC = BuilderCodec.builder(TankExchange.class, TankExchange::new)
        .documentation("Liquid container queues and completed returns.")
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (t, v) -> Containers.copy(v, t.input), t -> t.input)
        .documentation("Containers to empty and fill.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (t, v) -> Containers.copy(v, t.output), t -> t.output)
        .documentation("Completed containers awaiting pickup.").add()
        .append(new KeyedCodec<>("Routing", Codec.INTEGER), (t, v) -> t.routing = v == 1 || v == 2 ? v : 0,
            t -> t.routing).documentation("Automatic treatment of partly filled two-way reservoirs.").add().build();

    // 0 empties partials, 1 tops them up, 2 tops up from above and empties on the other faces.
    private int routing;
    private long revision;

    public boolean configured() { return routing != 0; }
    int routing() { return routing; }
    long revision() { return revision; }
    void advance() {
        routing = (routing + 1) % 3;
        revision++;
    }

    static final short DRAIN = 0, FILL = 1;
    final SimpleItemContainer input = new SimpleItemContainer((short) 2);
    final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private final ItemPort returns = ContainerPort.of(output);

    public TankExchange() {
        input.setSlotFilter(FilterActionType.ADD, DRAIN, (action, container, slot, item) -> accepts(item, DRAIN));
        input.setSlotFilter(FilterActionType.ADD, FILL, (action, container, slot, item) -> accepts(item, FILL));
    }

    public TankExchange copy() {
        var copy = new TankExchange();
        copy.restore(this);
        return copy;
    }

    /** A moving column can retain a section and its existing port at the same position. */
    public void restore(@Nullable TankExchange saved) {
        if (saved == this) return;
        revision++;
        routing = saved == null ? 0 : saved.routing;
        input.clear();
        output.clear();
        if (saved != null) {
            Containers.copy(saved.input, input);
            Containers.copy(saved.output, output);
        }
    }

    public List<ItemStack> contents() {
        var items = Containers.stacks(input);
        items.addAll(Containers.stacks(output));
        return items;
    }

    /** A changed route or restored moving section closes every outstanding item quote. */
    private ItemPort face(@Nullable Direction side) {
        boolean fill = routing == 1 || routing == 2 && side == Direction.UP;
        long version = revision;
        return new ItemPort() {
            @Override public boolean canInsert() { return revision == version; }
            @Override public boolean canExtract() { return revision == version; }
            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
                return canInsert() ? offer(stack, simulate, fill) : 0;
            }
            @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
                return canInsert() && fits(stacks, fill);
            }
            @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                return canExtract() ? returns.extract(max, item -> filter.test(item) && canExtract(), simulate) : null;
            }
        };
    }

    @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) { return fits(stacks, routing == 1); }

    private boolean fits(List<ItemStack> stacks, boolean fill) {
        if (stacks.isEmpty()) return false;
        if (stacks.size() == 1) {
            var stack = stacks.getFirst();
            return !ItemStack.isEmpty(stack) && offer(stack, true, fill) == stack.getQuantity();
        }
        var trial = copy();
        for (var stack : stacks) {
            if (ItemStack.isEmpty(stack) || trial.offer(stack, false, fill) != stack.getQuantity()) return false;
        }
        return true;
    }

    @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
        return offer(stack, simulate, routing == 1);
    }

    /** Prefer just one eligible queue. A busy tray must never reverse an arriving reservoir's job. */
    private int offer(ItemStack stack, boolean simulate, boolean fill) {
        if (ItemStack.isEmpty(stack)) return 0;
        short preferred = fill ? FILL : DRAIN;
        short slot = accepts(stack, preferred) ? preferred : fill ? DRAIN : FILL;
        if (!input.canAddItemStackToSlot(slot, stack.withQuantity(1), false, true)) return 0;
        var held = input.getItemStack(slot);
        int space = stack.getItem().getMaxStack() - (ItemStack.isEmpty(held) ? 0 : held.getQuantity());
        int count = Math.min(space, stack.getQuantity());
        if (count <= 0 || simulate) return Math.max(0, count);
        var added = input.addItemStackToSlot(slot, stack.withQuantity(count), false, true);
        if (!added.succeeded()) return 0;
        return count - (ItemStack.isEmpty(added.getRemainder()) ? 0 : added.getRemainder().getQuantity());
    }

    @Nullable @Override public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return returns.extract(max, filter, simulate);
    }

    /** One independent item for a tentative fill or drain. The caller must pay for
     * and replace that item before changing its own reservoir. */
    @Nullable
    public static Reservoir unpack(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return null;
        var get = RESERVOIRS.get(stack.getItemId());
        return get == null ? null : get.apply(stack.withQuantity(1));
    }

    /** The type a portable container permits a machine to withdraw, including its saved valve. */
    @Nonnull
    public static String supply(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return "";
        var item = unpack(stack);
        if (item == null) {
            var fixed = LiquidMeasure.drain(stack);
            return fixed == null ? "" : fixed.liquid();
        }
        var port = item.contents();
        return port.canExtract() && port.amount() > 0 ? port.fluid() : "";
    }

    /** Quote a withdrawal against a private item copy. A fixed container must fit in full. */
    @Nullable
    public static LiquidMeasure drain(@Nullable ItemStack stack, int limit) {
        if (limit <= 0 || ItemStack.isEmpty(stack)) return null;
        var item = unpack(stack);
        if (item == null) {
            var fixed = LiquidMeasure.drain(stack);
            return fixed == null || fixed.amount() > limit ? null : fixed;
        }
        var port = item.contents();
        String id = port.fluid();
        if (id.isEmpty() || !port.canExtract()) return null;
        int amount = port.extract(id, Math.min(limit, port.amount()), false);
        return amount <= 0 ? null : new LiquidMeasure(id, amount, item.pack().get());
    }

    static boolean accepts(ItemStack stack, short slot) {
        if (ItemStack.isEmpty(stack)) return false;
        var item = unpack(stack);
        if (item == null) return slot == FILL ? LiquidMeasure.empty(stack) : LiquidMeasure.drain(stack) != null;
        var port = item.contents;
        return slot == FILL ? port.canInsert() && port.amount() < port.capacity() : port.canExtract() && port.amount() > 0;
    }

    /** Preview on the loose item's copy. A bucket needs a full measure, a reservoir can take the last drop. */
    @Nullable
    static LiquidMeasure preview(FluidPort tank, ItemStack stack, boolean fill, @Nullable Reservoir item) {
        if (item == null) return fill ? LiquidMeasure.fill(stack, tank.fluid()) : LiquidMeasure.drain(stack);
        var port = item.contents;
        String id = fill ? tank.fluid() : port.fluid();
        if (id.isEmpty()) return null;
        int amount = fill ? port.insert(id, tank.extract(id, port.capacity() - port.amount(), true), false)
            : port.extract(id, tank.insert(id, port.amount(), true), false);
        return amount > 0 ? new LiquidMeasure(id, amount, item.pack.get()) : null;
    }

    /** Run on the tank's owning world thread before gravity feed. */
    public boolean step(FluidPort tank) {
        return process(tank, FILL) || process(tank, DRAIN);
    }

    private boolean process(FluidPort tank, short slot) {
        var stack = input.getItemStack(slot);
        if (ItemStack.isEmpty(stack)) return false;
        boolean fill = slot == FILL;
        var transfer = preview(tank, stack, fill, unpack(stack));
        if (transfer == null) return false;
        String id = transfer.liquid();
        int amount = transfer.amount();
        var result = transfer.result();
        if (RESERVOIRS.containsKey(result.getItemId()) && !ItemStack.isEmpty(output.getItemStack((short) 0))) return false;
        if ((fill ? tank.extract(id, amount, true) : tank.insert(id, amount, true)) != amount
                || !output.canAddItemStack(result, false, true)) return false;

        // Only the two private inventories change between the quote and the debit.
        var previous = output.getItemStack((short) 0);
        if (!input.removeItemStackFromSlot(slot, 1).succeeded()) return false;
        var added = output.addItemStack(result, false, false, true);
        if (added.succeeded() && ItemStack.isEmpty(added.getRemainder())) {
            int moved = fill ? tank.extract(id, amount, false) : tank.insert(id, amount, false);
            if (moved == amount) return true;
            if (moved > 0) {
                if (fill) tank.insert(id, moved, false);
                else tank.extract(id, moved, false);
            }
        }
        output.setItemStackForSlot((short) 0, previous, false);
        input.setItemStackForSlot(slot, stack, false);
        return false;
    }
}
