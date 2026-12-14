package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import javax.annotation.Nullable;

/** A placed control keeps its output and its next transition in whole signal steps. */
public final class SignalLogic implements Component<ChunkStore> {
    static final String ID = "InfiniteSignalLogic";
    static ComponentType<ChunkStore, SignalLogic> type;
    enum Kind { TORCH, REPEATER, COMPARATOR, PLATE }
    public static final BuilderCodec<SignalLogic> CODEC = BuilderCodec.builder(SignalLogic.class, SignalLogic::new)
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (s, n) -> s.kind = Kind.values()[Math.clamp(n, 0, 3)], s -> s.kind.ordinal())
        .documentation("Torch, serial delay, comparison or pressure input.").add()
        .append(new KeyedCodec<>("Delay", Codec.INTEGER), (s, n) -> s.delay = Math.clamp(n, 1, 4), s -> s.delay)
        .documentation("Repeater delay in tenths of a second.").add()
        .append(new KeyedCodec<>("Subtract", Codec.BOOLEAN), (s, v) -> s.subtract = v, s -> s.subtract)
        .documentation("Subtract the stronger side input.").add()
        .append(new KeyedCodec<>("Locked", Codec.BOOLEAN), (s, v) -> s.locked = v, s -> s.locked)
        .documentation("Hold the current repeater output.").add()
        .append(new KeyedCodec<>("Output", Codec.INTEGER), (s, n) -> s.output = Math.clamp(n, 0, 15), s -> s.output)
        .documentation("Level being sent.").add()
        .append(new KeyedCodec<>("Target", Codec.INTEGER), (s, n) -> s.target = Math.clamp(n, 0, 15), s -> s.target)
        .documentation("Level at the next transition.").add()
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (s, n) -> s.remaining = Math.clamp(n, 0, 20), s -> s.remaining)
        .documentation("Steps left before switching or checking the plate again.").add().build();

    Kind kind = Kind.TORCH;
    private int delay = 1;
    private boolean subtract;
    private boolean locked;
    private int output;
    private int target;
    private int remaining;

    @Nullable
    public static SignalLogic at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    boolean directional() { return kind == Kind.REPEATER || kind == Kind.COMPARATOR; }
    public int output() { return output; }
    public int remaining() { return remaining; }
    public int delay() { return delay; }
    public boolean locked() { return locked; }
    public boolean subtract() { return subtract; }

    boolean travelling() {
        return kind == Kind.REPEATER && remaining > 0;
    }

    boolean configure(World world, int x, int y, int z) {
        if (!directional()) {
            return false;
        }
        if (kind == Kind.REPEATER) {
            delay = delay % 4 + 1;
        } else {
            subtract = !subtract;
        }
        Blocks.setState(world, x, y, z, directionalState());
        BlockEntities.markChanged(world, x, y, z);
        LeverInteraction.sound(world, x, y, z, "Press");
        return true;
    }

    /** All due outputs are committed before any control can read a wire or a neighbour. */
    boolean advance(boolean occupied) {
        if (kind == Kind.PLATE) {
            if (remaining > 0 && --remaining > 0) {
                return true;
            }
            if (occupied) {
                output = 15;
                remaining = 20;
                return true;
            }
            if (output > 0) {
                output = 0;
                return true;
            }
            return false;
        }
        if (remaining == 0) {
            return false;
        }
        if (--remaining == 0) {
            output = target;
        }
        return true;
    }

    /** Schedule only. Changes made here are invisible to every other control until a later step. */
    boolean sample(int rear, int side) {
        if (kind == Kind.PLATE) {
            return false;
        }
        boolean lock = kind == Kind.REPEATER && side > 0;
        boolean changed = lock != locked;
        locked = lock;
        if (locked) {
            remaining = 0;
            return changed;
        }
        int wanted = switch (kind) {
            case TORCH -> rear > 0 ? 0 : 15;
            case REPEATER -> rear > 0 ? 15 : 0;
            case COMPARATOR -> subtract ? Math.max(0, rear - side) : rear >= side ? rear : 0;
            default -> 0;
        };
        if (remaining > 0) {
            // A short input still gets a full repeater pulse.
            if (target == wanted || kind == Kind.REPEATER && target > 0) {
                return changed;
            }
            remaining = 0;
            changed = true;
        }
        if (wanted != output) {
            remaining = kind == Kind.REPEATER ? delay * 2 : 2;
            target = wanted;
            changed = true;
        }
        return changed;
    }

    private String directionalState() {
        if (kind == Kind.REPEATER) {
            // Four bands follow the pending edge. The front terminal follows only the committed output.
            if (travelling()) {
                int phase = Math.max(1, 4 - (remaining - 1) * 2 / delay);
                return (target > 0 ? "Rise" : "Fall") + delay + "_" + phase;
            }
            return !locked && delay == 1 && output == 0 ? Blocks.DEFAULT_STATE
                : (locked ? "Locked" : "Delay") + delay + (output > 0 ? "On" : "Off");
        }
        return !subtract && output == 0 ? Blocks.DEFAULT_STATE : (subtract ? "Subtract" : "Compare") + output;
    }

    String appearance(String current, int mask) {
        if (directional()) {
            return directionalState();
        }
        if (kind == Kind.TORCH) {
            String suffix = mask == 0 ? "" : "_" + mask;
            return output > 0 ? "High" + suffix : mask == 0 ? Blocks.DEFAULT_STATE : "Low" + suffix;
        }
        String connected = SwitchAppearance.connect(current, mask);
        return SwitchAppearance.powered(current) == (output > 0) ? connected : SwitchAppearance.move(connected, output > 0);
    }

    void inspect(List<String> lines, int rear, int side) {
        if (kind == Kind.REPEATER) {
            lines.add("Delay 0." + delay + " s" + (locked ? " · locked" : ""));
        }
        if (kind == Kind.COMPARATOR) {
            lines.add(subtract ? "Subtract" : "Compare");
            lines.add("Rear " + rear + " / 15 · Strongest side " + side + " / 15");
        }
        lines.add("Output " + output + " / 15");
    }

    /** Negative means the rear is an ordinary signal input. Never open unrolled loot. */
    static int container(World world, long pos) {
        ItemContainerBlock chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world,
            BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (chest == null) {
            return -1;
        }
        if (chest.getDroplist() != null && !chest.getDroplist().isBlank()) {
            return 0;
        }
        ItemContainer items = chest.getItemContainer();
        if (items == null || items.getCapacity() == 0) {
            return 0;
        }
        double filled = 0;
        for (short i = 0; i < items.getCapacity(); i++) {
            ItemStack stack = items.getItemStack(i);
            if (!ItemStack.isEmpty(stack)) {
                filled += Math.min(1.0, (double) stack.getQuantity() / Math.max(1, stack.getItem().getMaxStack()));
            }
        }
        return filled == 0 ? 0 : 1 + (int) Math.floor(14 * filled / items.getCapacity());
    }

    @Override
    public SignalLogic clone() {
        SignalLogic copy = new SignalLogic();
        copy.kind = kind;
        copy.delay = delay;
        copy.subtract = subtract;
        copy.locked = locked;
        copy.output = output;
        copy.target = target;
        copy.remaining = remaining;
        return copy;
    }
}
