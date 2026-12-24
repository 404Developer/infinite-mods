package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One real stack, with a count reserved for each horizontal exit. */
public final class ItemSplitter implements Component<ChunkStore>, ItemPorts {
    static final String ID = "CircuitryItemSplitter";
    static ComponentType<ChunkStore, ItemSplitter> type;
    public static final BuilderCodec<ItemSplitter> CODEC = BuilderCodec.builder(ItemSplitter.class, ItemSplitter::new)
        .documentation("Divides a stack among up to four horizontal exits.")
        .append(new KeyedCodec<>("Items", ItemStack.CODEC), (s, v) -> s.stack = ItemStack.isEmpty(v) ? null : v, s -> s.stack)
        .documentation("Items awaiting collection.").add()
        .append(new KeyedCodec<>("Distribution", Codec.INT_ARRAY), ItemSplitter::read, ItemSplitter::write)
        .documentation("Outputs, mode, cursors, reserved quantities and idle times.").add()
        .append(new KeyedCodec<>("Inputs", Codec.INTEGER), (s, v) -> s.inputs = v & 15 & ~s.outputs, s -> s.inputs)
        .documentation("Horizontal sides already committed to deliveries.").add().build();

    public enum Mode { STRICT, OVERFLOW, ROUND_ROBIN }
    private Mode mode = Mode.STRICT;
    @Nullable private ItemStack stack;
    private int outputs;
    private int inputs;
    private int remainder;
    private int turn;
    private long revision; // Invalidate a pending withdrawal when its predicate re-enters the splitter.
    private final int[] shares = new int[4];
    private final int[] idle = new int[4];

    public static ItemSplitter at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    private int[] write() {
        return new int[]{outputs, mode.ordinal(), remainder, turn, shares[0], shares[1], shares[2], shares[3],
            idle[0], idle[1], idle[2], idle[3]};
    }

    private void read(int[] values) {
        if (values == null || values.length != 12) {
            return;
        }
        outputs = values[0] & 15;
        // Saved splitters without an Inputs field already treated every other side as an input.
        inputs = 15 & ~outputs;
        mode = Mode.values()[Math.clamp(values[1], 0, 2)];
        remainder = values[2] & 3;
        turn = values[3] & 3;
        System.arraycopy(values, 4, shares, 0, 4);
        System.arraycopy(values, 8, idle, 0, 4);
    }

    private static int index(Direction face) {
        return switch (face) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> -1;
        };
    }

    void rotate(java.util.function.UnaryOperator<Direction> rotate) {
        if (rotate.apply(Direction.UP).dy == 0) return;
        revision++;
        int[] previous = write();
        int oldInputs = inputs;
        outputs = inputs = 0;
        for (Direction face : Direction.ALL) {
            if (face.dy != 0) continue;
            int from = index(face), to = index(rotate.apply(face));
            if ((previous[0] & (1 << from)) != 0) outputs |= 1 << to;
            if ((oldInputs & (1 << from)) != 0) inputs |= 1 << to;
            if (previous[2] == from) remainder = to;
            if (previous[3] == from) turn = to;
            shares[to] = previous[4 + from];
            idle[to] = previous[8 + from];
        }
    }

    public boolean output(Direction face) {
        return index(face) >= 0 && (outputs & 1 << index(face)) != 0;
    }

    public void setOutput(Direction face, boolean on) {
        int i = index(face);
        if (i < 0) return;
        int previous = inputs;
        inputs = on ? inputs & ~(1 << i) : inputs | (1 << i);
        if (inputs != previous || output(face) != on) revision++;
        if (output(face) != on) {
            outputs ^= 1 << i;
            rebalance();
        }
    }

    public Mode mode() { return mode; }
    public int count() { return stack == null ? 0 : stack.getQuantity(); }
    public int reserved(Direction face) { return index(face) < 0 ? 0 : shares[index(face)]; }
    List<ItemStack> contents() { return stack == null ? List.of() : List.of(stack); }

    String state() {
        return switch (mode) {
            case STRICT -> "Strict";
            case OVERFLOW -> "Overflow";
            case ROUND_ROBIN -> "Round";
        } + outputs;
    }

    public void cycle() {
        revision++;
        mode = Mode.values()[(mode.ordinal() + 1) % Mode.values().length];
        rebalance();
    }

    private void rebalance() {
        Arrays.fill(idle, 0);
        Arrays.fill(shares, 0);
        if (mode != Mode.ROUND_ROBIN) {
            divide(count(), outputs);
        }
    }

    private static int next(int mask, int start) {
        for (int n = 0; n < 4; n++) {
            int i = (start + n) & 3;
            if ((mask & 1 << i) != 0) {
                return i;
            }
        }
        return -1;
    }

    private void divide(int amount, int mask) {
        int sides = Integer.bitCount(mask);
        if (sides == 0) {
            return;
        }
        for (int i = 0; i < 4; i++) {
            if ((mask & 1 << i) != 0) {
                shares[i] += amount / sides;
            }
        }
        for (int n = amount % sides; n > 0; n--) {
            int i = next(mask, remainder);
            shares[i]++;
            remainder = (i + 1) & 3;
        }
    }

    /** Called at 20 Hz. Never reassign a share to another blocked exit. */
    boolean tick() {
        if (mode != Mode.OVERFLOW || stack == null || Integer.bitCount(outputs) < 2) {
            return false;
        }
        int blocked = 0;
        for (int i = 0; i < 4; i++) {
            if (shares[i] > 0 && ++idle[i] >= 20) {
                idle[i] = 20;
                blocked |= 1 << i;
            }
        }
        if (blocked == 0 || blocked == outputs) {
            return false;
        }
        revision++;
        int reclaimed = 0;
        for (int i = 0; i < 4; i++) {
            if ((blocked & 1 << i) != 0) {
                reclaimed += shares[i];
                shares[i] = idle[i] = 0;
            }
        }
        divide(reclaimed, outputs & ~blocked);
        return true;
    }

    @Override
    public ItemPort port(@Nullable Direction side) {
        int i = side == null ? -1 : index(side);
        return new ItemPort() {
            @Override public boolean canExtract() { return i >= 0 && (inputs & 1 << i) == 0; }
            @Override public boolean canInsert() { return i < 0 || !output(side); }

            @Override
            public int insert(@Nonnull ItemStack item, boolean simulate) {
                if (!canInsert() || ItemStack.isEmpty(item) || stack != null && !stack.isStackableWith(item)) {
                    return 0;
                }
                int n = Math.max(0, Math.min(item.getQuantity(), item.getItem().getMaxStack() - count()));
                if (n > 0 && !simulate) {
                    revision++;
                    if (i >= 0) inputs |= 1 << i;
                    stack = item.withQuantity(count() + n);
                    if (mode != Mode.ROUND_ROBIN) {
                        divide(n, outputs);
                    }
                }
                return n;
            }

            @Nullable
            @Override
            public ItemStack extract(int max, @Nonnull Predicate<ItemStack> accepts, boolean simulate) {
                if (!canExtract() || max <= 0 || stack == null) {
                    return null;
                }
                // A fresh side can learn from a real withdrawal. Compute the new division on
                // a copy so a preview or rejected item cannot change the other reservations.
                boolean discover = !output(side);
                var split = ItemSplitter.this;
                if (discover) {
                    split = split.clone();
                    split.setOutput(side, true);
                }
                int n = Math.min(Math.min(split.available(i), max), count());
                long expected = revision;
                if (n <= 0 || !accepts.test(stack) || expected != revision) {
                    return null;
                }
                ItemStack result = stack.withQuantity(n);
                if (!simulate) {
                    revision++;
                    if (discover) setOutput(side, true);
                    stack = n == count() ? null : stack.withQuantity(count() - n);
                    idle[i] = 0;
                    if (mode == Mode.ROUND_ROBIN) {
                        turn = (i + 1) & 3;
                    } else {
                        shares[i] -= n;
                    }
                }
                return result;
            }
        };
    }

    private int available(int i) {
        return mode == Mode.ROUND_ROBIN ? (next(outputs, turn) == i ? count() : 0) : shares[i];
    }

    @Override
    public ItemSplitter clone() {
        ItemSplitter copy = new ItemSplitter();
        copy.stack = stack;
        copy.read(write());
        copy.inputs = inputs;
        return copy;
    }
}
