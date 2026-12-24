package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/** Settings live on the attachment. A stack waiting at a gate still belongs to the belt. */
public final class BeltGate implements Component<ChunkStore> {
    public enum Kind { FUNNEL, FILTERED, TUNNEL, SORTER }
    public enum Flow { AUTO, FEED, COLLECT }
    public enum Mode { SPLIT, FORCED_SPLIT, ROUND_ROBIN, FORCED_ROUND_ROBIN, NEAREST, RANDOM, SYNC }
    public static final List<Direction> SIDES = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
    static ComponentType<ChunkStore, BeltGate> type;
    public static final BuilderCodec<BeltGate> CODEC = BuilderCodec.builder(BeltGate.class, BeltGate::new)
        .documentation("Hand-offs between inventories, moving belts and side branches.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (g, v) -> g.kind = Kind.values()[Math.clamp(v, 0, 3)], g -> g.kind.ordinal())
        .documentation("Basic or filtered funnel, basic or sorting tunnel.").add()
        .append(new KeyedCodec<>("Flow", Codec.INTEGER), (g, v) -> g.flow = Flow.values()[Math.clamp(v, 0, 2)], g -> g.flow.ordinal())
        .documentation("Automatic, feed the belt, or collect from it.").add()
        .append(new KeyedCodec<>("Retracted", Codec.BOOLEAN), (g, v) -> g.retracted = v, g -> g.retracted)
        .documentation("Keep the belt funnel tucked in, independently of the flow direction.").add()
        .append(new KeyedCodec<>("Windows", Codec.INTEGER), (g, v) -> g.windows = v & 15, g -> g.windows)
        .documentation("Open shutters on the four local sides of the tunnel.").add()
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (g, v) -> g.mode = Mode.values()[Math.clamp(v, 0, Mode.values().length - 1)], g -> g.mode.ordinal())
        .documentation("How a sorting tunnel chooses exits.").add()
        .append(new KeyedCodec<>("Cursor", Codec.INTEGER), (g, v) -> g.cursor = Math.max(0, v), g -> g.cursor)
        .documentation("Next exit for alternating loads and uneven shares.").add()
        .append(new KeyedCodec<>("Amount", Codec.INTEGER), BeltGate::amount, g -> g.amount)
        .documentation("Requested batch size.").add()
        .append(new KeyedCodec<>("Exact", Codec.BOOLEAN), (g, v) -> g.exact = v, g -> g.exact)
        .documentation("Wait for an entire batch.").add()
        .append(new KeyedCodec<>("Samples", SimpleItemContainer.CODEC), (g, c) -> Containers.copy(c, g.samples), g -> g.samples)
        .documentation("Examples only. Clockwise from north on a sorting tunnel.").add()
        .build();

    private Kind kind = Kind.FUNNEL;
    private Flow flow = Flow.AUTO;
    private boolean retracted;
    private int windows;
    private Mode mode = Mode.SPLIT;
    private int amount = 64;
    private boolean exact;
    private final SimpleItemContainer samples = new SimpleItemContainer((short) 4);
    // Ports may test every slot in a vault on each pass. Decode a card only when the sample changes.
    private final ItemStack[] cached = new ItemStack[4];
    private final HandlingFilter[] rules = new HandlingFilter[4];
    // Only committed transfers are visible. A one-tick delay keeps sampling independent
    // of the order the belt, arm, observer and funnel systems ran in.
    private record Pass(long tick, ItemStack stack) {}
    private final ArrayDeque<Pass> traffic = new ArrayDeque<>(2);

    boolean idle(World world) {
        return traffic.isEmpty() && !transferring && released == null && !powered && travel == null
            && !feeding && samples.isEmpty() && !moving(world) && ready <= world.getTick();
    }

    void expire(World world) {
        while (!traffic.isEmpty() && traffic.getFirst().tick < world.getTick() - 1L) traffic.removeFirst();
    }

    void passed(World world, ItemStack item, int quantity) {
        if (quantity > 0) traffic.addLast(new Pass(world.getTick(), item.withQuantity(quantity)));
    }

    public long count(World world, Predicate<ItemStack> accepts) {
        long total = 0;
        for (var pass : traffic) {
            if (pass.tick == world.getTick() - 1L && accepts.test(pass.stack)) total += pass.stack.getQuantity();
        }
        return total;
    }

    int cursor;
    long ready;
    long movingUntil;
    /** A release belongs to the actual waiting load, even if a player takes it before the next tick. */
    @Nullable BeltThing released;
    boolean feeding;
    boolean transferring; // A returning path through another inlet cannot feed this gate recursively.
    boolean powered;
    Direction travel;

    public static BeltGate at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public Kind kind() { return kind; }
    public boolean funnel() { return kind == Kind.FUNNEL || kind == Kind.FILTERED; }
    public boolean feeding() { return feeding; }
    public boolean powered() { return powered; }
    public boolean moving(World world) { return world.getTick() < movingUntil; }
    public Flow flow() { return flow; }
    public boolean retracted() { return retracted; }
    void toggleOverhang() { retracted = !retracted; }
    public int windows() { return windows; }
    public boolean toggleWindow(Direction side) {
        if (funnel()) return false;
        int index = SIDES.indexOf(side);
        int mask = index < 0 ? 15 : 1 << index;
        windows = (windows & mask) == mask ? windows & ~mask : windows | mask;
        return (windows & mask) != 0;
    }
    public Mode mode() { return mode; }
    public int amount() { return kind == Kind.FUNNEL ? 1 : amount; }
    public void amount(int value) { amount = Math.clamp(value, 1, 64); }
    public boolean exact() { return kind == Kind.FILTERED && exact; }
    public void toggleExact() { exact = !exact; }
    public SimpleItemContainer samples() { return samples; }
    public Direction travel() { return travel; }

    public void cycleFlow() {
        flow = switch (flow) {
            case AUTO -> feeding ? Flow.COLLECT : Flow.FEED;
            case FEED -> Flow.COLLECT;
            case COLLECT -> Flow.FEED;
        };
        ready = 0;
    }

    public void automatic() { flow = Flow.AUTO; }

    public void flow(Flow choice) {
        if (funnel() && choice != null) {
            flow = choice;
            ready = 0;
        }
    }

    public void mode(Mode next) {
        mode = next;
        cursor = 0;
        released = null;
        ready = 0;
    }

    public void sample(int slot, @Nullable ItemStack item) {
        if (slot < 0 || slot >= (kind == Kind.SORTER ? 4 : 1)) {
            return;
        }
        if (ItemStack.isEmpty(item)) {
            samples.removeItemStackFromSlot((short) slot);
        } else {
            samples.setItemStackForSlot((short) slot, item.withQuantity(1), false);
        }
    }

    boolean filtered(Direction face) {
        return !ItemStack.isEmpty(samples.getItemStack((short) SIDES.indexOf(face)));
    }

    boolean accepts(Direction face, ItemStack stack) {
        int slot = kind == Kind.SORTER ? SIDES.indexOf(face) : 0;
        ItemStack example = samples.getItemStack((short) slot);
        if (ItemStack.isEmpty(example)) return true;
        if (!RoutingTools.card(example)) return example.getItemId().equals(stack.getItemId());
        if (cached[slot] != example) {
            rules[slot] = HandlingFilter.read(example);
            cached[slot] = example;
        }
        return rules[slot].accepts(stack);
    }

    @Override
    public BeltGate clone() {
        BeltGate copy = new BeltGate();
        copyTo(copy);
        return copy;
    }

    void copyTo(BeltGate copy) {
        copy.kind = kind;
        copy.flow = flow;
        copy.retracted = retracted;
        copy.windows = windows;
        copy.mode = mode;
        copy.amount = amount;
        copy.exact = exact;
        copy.cursor = cursor;
        copy.samples.clear();
        Containers.copy(samples, copy.samples);
    }
}
