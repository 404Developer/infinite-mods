package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.math.BigDecimal;
import java.util.List;
import javax.annotation.Nullable;

/** A placed control keeps its output and its next transition in whole signal steps. */
public final class SignalLogic implements Component<ChunkStore> {
    static final String ID = "InfiniteSignalLogic";
    static ComponentType<ChunkStore, SignalLogic> type;
    // The block templates and existing worlds store these numbers. Append new kinds only.
    enum Kind {
        TORCH, REPEATER, COMPARATOR, PLATE, AND, NAND, OR, NOR, XOR, XNOR, DAYLIGHT, OBSERVER,
        DIODE, NOT, PULSE_GATE, MULTIPLEXER, AND3, NAND3, OR3, NOR3,
        LATCH, TOGGLE_GATE, DATA_LATCH, DATA_REGISTER, TIMER, PULSE_EXTENDER, BUNDLED_GATE
    }
    private static final Kind[] KINDS = Kind.values();
    private static final String[] OPERATIONS = { "AND", "OR", "XOR", "NAND", "NOR", "XNOR" };
    public static final BuilderCodec<SignalLogic> CODEC = BuilderCodec.builder(SignalLogic.class, SignalLogic::new)
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (s, n) -> s.kind = KINDS[Math.clamp(n, 0, KINDS.length - 1)], s -> s.kind.ordinal())
        .documentation("The type of logic block or sensor.").add()
        .append(new KeyedCodec<>("Wooden", Codec.BOOLEAN), (s, v) -> s.wooden = v, s -> s.wooden)
        .documentation("A plate that items and arrows press too.").add()
        .append(new KeyedCodec<>("Delay", Codec.INTEGER), (s, n) -> s.delay = Math.clamp(n, 1, 4), s -> s.delay)
        .documentation("Repeater delay in tenths of a second or timing plate setting from one to four.").add()
        .append(new KeyedCodec<>("Subtract", Codec.BOOLEAN), (s, v) -> s.subtract = v, s -> s.subtract)
        .documentation("Subtract the stronger side input.").add()
        .append(new KeyedCodec<>("Inverted", Codec.BOOLEAN), (s, v) -> s.inverted = v, s -> s.inverted)
        .documentation("A daylight sensor set to measure darkness.").add()
        .append(new KeyedCodec<>("Locked", Codec.BOOLEAN), (s, v) -> s.locked = v, s -> s.locked)
        .documentation("Hold the current repeater output.").add()
        .append(new KeyedCodec<>("PulseInput", Codec.BOOLEAN), (s, v) -> s.pulseInput = v, s -> s.pulseInput)
        .documentation("Last sampled input for an edge-triggered gate or timing plate.").add()
        .append(new KeyedCodec<>("Muted", Codec.BOOLEAN), (s, v) -> s.muted = v, s -> s.muted)
        .documentation("Both latch outputs are silent during a conflict.").add()
        .append(new KeyedCodec<>("TargetMuted", Codec.BOOLEAN), (s, v) -> s.targetMuted = v, s -> s.targetMuted)
        .documentation("Whether to mute the latch at its next transition.").add()
        .append(new KeyedCodec<>("Output", Codec.INTEGER), (s, n) -> s.output = Math.clamp(n, 0, 15), s -> s.output)
        .documentation("Stored level, retained even while muted.").add()
        .append(new KeyedCodec<>("Target", Codec.INTEGER), (s, n) -> s.target = Math.clamp(n, 0, 15), s -> s.target)
        .documentation("Level at the next transition.").add()
        .append(new KeyedCodec<>("Operation", Codec.INTEGER), (s, n) -> s.operation = Math.clamp(n, 1, OPERATIONS.length), s -> s.operation)
        .documentation("Selected bundled logic function, from one to six.").add()
        .append(new KeyedCodec<>("Channels", Codec.INTEGER), (s, n) -> s.channels = n & 0xffff, s -> s.channels)
        .documentation("Sixteen independent digital outputs, white first.").add()
        .append(new KeyedCodec<>("NextChannels", Codec.INTEGER), (s, n) -> s.nextChannels = n & 0xffff, s -> s.nextChannels)
        .documentation("Bundled outputs scheduled for the next signal step.").add()
        .append(new KeyedCodec<>("Boundary", Codec.INTEGER), (s, n) -> s.boundary = n & 0xffffff, s -> s.boundary)
        .documentation("Connections across chunk sections that must resume together.").add()
        .append(new KeyedCodec<>("Mounted", Codec.BOOLEAN), (s, v) -> s.mounted = v, s -> s.mounted)
        .documentation("This piece has a backing and detaches if the backing is removed.").add()
        .append(new KeyedCodec<>("Observation", Observation.CODEC), (s, v) -> s.eye = v, s -> s.eye)
        .documentation("The last settled target seen by an observer, retained during a circuit pause.").add()
        .append(new KeyedCodec<>("Light", Codec.INTEGER), (s, n) -> s.light = Math.clamp(n, 0, DaylightSensor.FULL), s -> s.light < 0 ? null : s.light)
        .documentation("Sky light last measured by a daylight sensor.").add()
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (s, n) -> s.remaining = Math.clamp(n, 0, 81), s -> s.remaining)
        .documentation("Steps to the next switch, timer pulse or plate check.").add().build();

    Kind kind = Kind.TORCH;
    boolean wooden;
    int boundary;
    boolean mounted;
    @Nullable private Observation eye;
    private int delay = 1;
    private boolean subtract;
    private boolean inverted;
    private boolean refreshSky = true;
    private int light = -1;
    private DaylightSensor.Sky sky = DaylightSensor.Sky.CLEAR;
    private boolean locked;
    private boolean pulseInput;
    private boolean muted;
    private boolean targetMuted;
    private int output;
    private int target;
    private int remaining;
    private int operation = 1;
    private int channels;
    private int nextChannels;
    private boolean refreshMode;
    // Recomputed from the loaded neighbourhood. Diagnostics never affect the circuit.
    private boolean sleeping;
    private int recentChanges;

    @Nullable
    public static SignalLogic at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    boolean repeaterOrComparator() { return kind == Kind.REPEATER || kind == Kind.COMPARATOR; }
    boolean gateRear() {
        return switch (kind) {
            case DIODE, NOT, PULSE_GATE, MULTIPLEXER, AND3, NAND3, OR3, NOR3,
                TOGGLE_GATE, DATA_LATCH, DATA_REGISTER, TIMER, PULSE_EXTENDER -> true;
            default -> false;
        };
    }
    boolean gateSides() {
        return switch (kind) {
            case AND, NAND, OR, NOR, XOR, XNOR, MULTIPLEXER, AND3, NAND3, OR3, NOR3,
                LATCH, DATA_LATCH, DATA_REGISTER, BUNDLED_GATE -> true;
            default -> false;
        };
    }
    boolean gate() { return gateRear() || gateSides(); }
    boolean directional() { return repeaterOrComparator() || gate(); }
    public int output() { return muted ? 0 : output; }
    public int channels() { return channels; }
    public int operation() { return operation; }
    public int rearOutput() { return kind == Kind.LATCH && !muted && output == 0 ? 15 : 0; }
    public int remaining() { return remaining; }
    public int delay() { return delay; }
    public boolean locked() { return locked; }
    public boolean subtract() { return subtract; }
    public boolean inverted() { return inverted; }

    boolean sleeping(SignalBoundary sections, long pos) {
        sleeping = sections.sleeping(pos);
        if (sleeping && kind == Kind.DAYLIGHT) {
            refreshSky = true;
        }
        return sleeping;
    }

    public boolean sleeping() { return sleeping; }

    private boolean timed() { return kind == Kind.TIMER || kind == Kind.PULSE_EXTENDER; }

    /** The four settings are half a second, one, two and four seconds at 20 steps per second. */
    private int period() { return 10 << (delay - 1); }

    private int segments(int steps) {
        int total = period();
        int left = Math.clamp(steps, 0, total);
        return kind == Kind.TIMER ? (total - left) * 8 / total : Math.ceilDiv(left * 8, total);
    }

    boolean travelling() {
        if (timed()) {
            // Only redraw between progress segments. Terminal changes already redraw the plate.
            return remaining > 0 && segments(remaining) != segments(remaining + 1);
        }
        return kind == Kind.REPEATER && remaining > 0;
    }

    boolean configure(World world, int x, int y, int z) {
        int values = switch (kind) {
            case DAYLIGHT, COMPARATOR -> 2;
            case REPEATER, TIMER, PULSE_EXTENDER -> 4;
            case BUNDLED_GATE -> OPERATIONS.length;
            default -> 0;
        };
        if (values == 0 || !configure(world, x, y, z, (setting() + 1) % values)) return false;
        LeverInteraction.sound(world, x, y, z, "Press");
        return true;
    }

    int setting() {
        return switch (kind) {
            case DAYLIGHT -> inverted ? 1 : 0;
            case REPEATER, TIMER, PULSE_EXTENDER -> delay - 1;
            case COMPARATOR -> subtract ? 1 : 0;
            case BUNDLED_GATE -> operation - 1;
            default -> -1;
        };
    }

    boolean configure(World world, int x, int y, int z, int value) {
        if (value < 0) return false;
        if (kind == Kind.DAYLIGHT && value < 2) {
            inverted = value != 0;
            refreshSky = true;
        } else if ((kind == Kind.REPEATER || timed()) && value < 4) {
            delay = value + 1;
        } else if (kind == Kind.COMPARATOR && value < 2) {
            subtract = value != 0;
        } else if (kind == Kind.BUNDLED_GATE && value < OPERATIONS.length) {
            operation = value + 1;
            refreshMode = true;
        } else return false;
        if (repeaterOrComparator()) {
            Blocks.setState(world, x, y, z, diodeState());
        } else if (timed()) {
            // Restart a running interval or hold, preserving any pulse already in flight.
            if (!pulseInput && (kind == Kind.TIMER || output > 0)) {
                remaining = period();
            }
            Blocks.setState(world, x, y, z, timingState());
        }
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    boolean daylight(World world, int x, int y, int z, boolean sample) {
        if (!sample && !refreshSky) {
            return false;
        }
        light = DaylightSensor.light(world, x, y, z, light);
        sky = DaylightSensor.sky(world, x, y, z);
        int next = DaylightSensor.strength(DaylightSensor.time(world), light, sky, inverted);
        boolean changed = refreshSky || output != next;
        refreshSky = false;
        output = next;
        return changed;
    }

    /** Use the asset name, not a transient registry index. Missing terrain is never an air sample. */
    boolean observe(World world, SignalNetwork network, long pos, Direction face) {
        int x = BlockPos.x(pos) + face.dx, y = BlockPos.y(pos) + face.dy, z = BlockPos.z(pos) + face.dz;
        var section = Blocks.section(world, x, y, z);
        if (section == null) return false;
        int index = section.get(x, y, z);
        var fluid = Fluids.fluid(world, x, y, z);
        String liquid = fluid == null ? "" : fluid.getId() + " " + Fluids.level(world, x, y, z);
        boolean air = index == BlockType.EMPTY_ID;
        if (air) return observe(face, BlockType.EMPTY_KEY, 0, 0, 0, liquid);
        var block = BlockType.getAssetMap().getAsset(index);
        if (block == null || block.isUnknown()) return false;
        return observe(face, block.getId(), section.getRotationIndex(x, y, z), section.getFiller(x, y, z),
            network.watchedLevels(world, BlockPos.pack(x, y, z)), liquid);
    }

    /** The first sample after a turn establishes a baseline. A sleeping observer keeps its old one. */
    boolean observe(Direction face, String block, int rotation, int filler, long level, String liquid) {
        boolean active = output() != 0;
        if (eye == null) eye = new Observation();
        // Earlier saves have no level or liquid. Learn both without mistaking them for a change.
        boolean learned = eye.level < 0 && level >= 0 || eye.liquid == null;
        if (level < 0) level = eye.level;
        boolean change = !block.equals(eye.block) || eye.rotation != rotation || eye.filler != filler
            || eye.level >= 0 && eye.level != level || eye.liquid != null && !eye.liquid.equals(liquid);
        boolean known = eye.face == face.ordinal() && !eye.block.isEmpty();
        if (known && !change && !learned && eye.sending == active) return false;
        // Include the falling edge so the observer cannot hear its own pulse through feedback.
        if (known && change && !eye.sending && !active) trigger();
        eye.face = face.ordinal();
        eye.block = block;
        eye.rotation = rotation;
        eye.filler = filler;
        eye.level = level;
        eye.liquid = liquid;
        eye.sending = active;
        return true;
    }

    /** A piston's push counts as a change, even between two identical views. */
    void carried(Direction face) {
        boundary = 0;
        output = target = remaining = 0;
        if (eye == null) eye = new Observation();
        eye.face = face.ordinal();
        eye.block = "Carried";
        eye.sending = false;
    }

    private static final class Observation {
        static final BuilderCodec<Observation> CODEC = BuilderCodec.builder(Observation.class, Observation::new)
            .append(new KeyedCodec<>("Face", Codec.INTEGER), (o, v) -> o.face = v, o -> o.face)
            .documentation("Direction of the observed cell.").add()
            .append(new KeyedCodec<>("Block", Codec.STRING), (o, v) -> o.block = v, o -> o.block)
            .documentation("Observed block including its interaction state.").add()
            .append(new KeyedCodec<>("Rotation", Codec.INTEGER), (o, v) -> o.rotation = v, o -> o.rotation)
            .documentation("Target rotation.").add()
            .append(new KeyedCodec<>("Filler", Codec.INTEGER), (o, v) -> o.filler = v, o -> o.filler)
            .documentation("Offset inside a larger block.").add()
            .append(new KeyedCodec<>("Level", Codec.LONG), (o, v) -> o.level = v, o -> o.level)
            .documentation("Signal levels on the observed wire.").add()
            .append(new KeyedCodec<>("Liquid", Codec.STRING), (o, v) -> o.liquid = v, o -> o.liquid)
            .documentation("Observed fluid and how full it is, empty for none.").add()
            .append(new KeyedCodec<>("Sending", Codec.BOOLEAN), (o, v) -> o.sending = v, o -> o.sending)
            .documentation("Ignore the last step of feedback after a pulse.").add().build();

        int face = -1;
        String block = "";
        int rotation;
        int filler;
        long level = -1;
        @Nullable String liquid;
        boolean sending;

        Observation copy() {
            var copy = new Observation();
            copy.face = face;
            copy.block = block;
            copy.rotation = rotation;
            copy.filler = filler;
            copy.level = level;
            copy.liquid = liquid;
            copy.sending = sending;
            return copy;
        }
    }

    /** Further changes during a pending or active pulse are folded into the same pulse. */
    boolean trigger() {
        if (remaining != 0 || output != 0) {
            return false;
        }
        target = 15;
        remaining = 2;
        return true;
    }

    /** All due outputs are committed before any control can read a wire or a neighbour. */
    boolean advance(boolean occupied) {
        if (kind == Kind.TIMER) {
            if (remaining == 0 && output == 0) {
                return false;
            }
            // The next rise counts from this rise. Queue the second high step separately
            // so a pause, setting change or save never stretches or clips the pulse.
            if (remaining > 0 && --remaining == 0) {
                remaining = period();
                output = 15;
                target = 15;
            } else {
                output = target;
                target = 0;
            }
            return true;
        }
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
        // Eight transitions in the last sixteen steps can indicate a fast feedback loop.
        // Count committed changes only, including the second output of a muted latch.
        boolean changes = remaining == 1 && (kind == Kind.BUNDLED_GATE
            ? channels != nextChannels : output != target || muted != targetMuted);
        recentChanges = (recentChanges << 1) | (changes ? 1 : 0);
        if (remaining == 0) {
            return false;
        }
        if (--remaining == 0) {
            if (kind == Kind.BUNDLED_GATE) {
                channels = nextChannels;
                return true;
            }
            output = target;
            muted = targetMuted;
            if ((kind == Kind.OBSERVER || kind == Kind.PULSE_GATE) && output > 0) {
                target = 0;
                remaining = 2;
            }
        }
        return true;
    }

    /** Schedule only. Changes made here are invisible to every other control until a later step. */
    boolean sample(int rear, int left, int right) {
        if (kind == Kind.PLATE || kind == Kind.DAYLIGHT || kind == Kind.OBSERVER) {
            return false;
        }
        if (kind == Kind.BUNDLED_GATE) {
            // Inputs here are active-channel masks. Complement only the sixteen physical lines.
            int value = switch (operation) {
                case 1, 4 -> left & right;
                case 2, 5 -> left | right;
                default -> left ^ right;
            };
            int wanted = operation <= 3 ? value : value ^ 0xffff;
            boolean refresh = refreshMode;
            refreshMode = false;
            if (wanted == channels) {
                return refresh;
            }
            nextChannels = wanted;
            remaining = 1;
            return true;
        }
        if (timed()) {
            boolean high = rear > 0;
            boolean starting = kind == Kind.TIMER && !high && remaining == 0;
            if (!starting && high == pulseInput) {
                return false;
            }
            pulseInput = high;
            if (kind == Kind.TIMER) {
                remaining = high ? 0 : period();
            } else {
                // The gate takes one step on both edges. Add the full hold to the falling
                // edge only. A new high cancels it, including on the last step of the hold.
                target = high ? 15 : 0;
                remaining = output == target ? 0 : high ? 1 : 1 + period();
            }
            return true;
        }
        int side = Math.max(left, right);
        if (kind == Kind.PULSE_GATE || kind == Kind.TOGGLE_GATE || kind == Kind.DATA_REGISTER) {
            // The register has one shared clock. A simultaneous handoff between sides is still high.
            boolean high = kind == Kind.DATA_REGISTER ? side > 0 : rear > 0;
            if (high == pulseInput) {
                return false;
            }
            pulseInput = high;
            if (high) {
                // A release rearms the input without shortening a pending or active pulse.
                target = switch (kind) {
                    case DATA_REGISTER -> rear > 0 ? 15 : 0;
                    case TOGGLE_GATE -> output == 0 ? 15 : 0;
                    default -> 15;
                };
                remaining = 1;
            }
            return true;
        }
        boolean lock = kind == Kind.REPEATER && side > 0;
        boolean changed = lock != locked;
        locked = lock;
        if (locked) {
            remaining = 0;
            return changed;
        }
        // Keep the stored selection throughout a conflict, even across a save. Both outputs
        // turn off together. Releasing both inputs in one step restores the previous selection.
        boolean mute = kind == Kind.LATCH && left > 0 && right > 0;
        int wanted = switch (kind) {
            case TORCH -> rear > 0 ? 0 : 15;
            case REPEATER -> rear > 0 ? 15 : 0;
            case COMPARATOR -> subtract ? Math.max(0, rear - side) : rear >= side ? rear : 0;
            case AND -> left > 0 && right > 0 ? 15 : 0;
            case NAND -> left == 0 || right == 0 ? 15 : 0;
            case OR -> side > 0 ? 15 : 0;
            case NOR -> side == 0 ? 15 : 0;
            case XOR -> (left > 0) != (right > 0) ? 15 : 0;
            case XNOR -> (left > 0) == (right > 0) ? 15 : 0;
            case DIODE -> rear > 0 ? 15 : 0;
            case NOT -> rear == 0 ? 15 : 0;
            case MULTIPLEXER -> (rear > 0 ? left : right) > 0 ? 15 : 0;
            case AND3 -> rear > 0 && left > 0 && right > 0 ? 15 : 0;
            case NAND3 -> rear == 0 || left == 0 || right == 0 ? 15 : 0;
            case OR3 -> rear > 0 || side > 0 ? 15 : 0;
            case NOR3 -> rear == 0 && side == 0 ? 15 : 0;
            case LATCH -> mute || side == 0 ? output : right > 0 ? 15 : 0;
            case DATA_LATCH -> side == 0 ? output : rear > 0 ? 15 : 0;
            case PLATE, DAYLIGHT, OBSERVER, PULSE_GATE, TOGGLE_GATE, DATA_REGISTER, TIMER, PULSE_EXTENDER, BUNDLED_GATE -> 0;
        };
        if (remaining > 0) {
            // A short input still gets a full repeater pulse.
            if (target == wanted && targetMuted == mute || kind == Kind.REPEATER && target > 0) {
                return changed;
            }
            remaining = 0;
            changed = true;
        }
        if (wanted != output || muted != mute) {
            remaining = switch (kind) {
                case REPEATER -> delay * 2;
                case TORCH, COMPARATOR -> 2;
                default -> 1; // Each gate, including one in a feedback loop, takes one whole step.
            };
            target = wanted;
            targetMuted = mute;
            changed = true;
        }
        return changed;
    }

    private String timingState() {
        String phase;
        if (kind == Kind.TIMER) {
            if (pulseInput) {
                phase = output > 0 ? "Last" : "Stopped";
            } else if (output > 0) {
                phase = "Pulse";
            } else {
                phase = "Dial" + (remaining == 0 ? 0 : segments(remaining));
            }
        } else if (pulseInput) {
            phase = output > 0 ? "Live" : "Armed";
        } else {
            phase = output > 0 ? "Hold" + segments(remaining) : "Ready";
        }
        return delay == 1 && ("Dial0".equals(phase) || "Ready".equals(phase))
            ? Blocks.DEFAULT_STATE : "Time" + delay + phase;
    }

    private String diodeState() {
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

    String appearance(String current, int mask, int rear, int left, int right) {
        if (kind == Kind.DAYLIGHT) {
            return inverted ? "Inverted" + output : output == 0 ? Blocks.DEFAULT_STATE : "Level" + output;
        }
        if (kind == Kind.OBSERVER) {
            return output == 0 ? Blocks.DEFAULT_STATE : SignalNetwork.ON;
        }
        if (timed()) {
            return timingState();
        }
        if (gate()) {
            if (kind == Kind.BUNDLED_GATE) {
                int bits = (left != 0 ? 1 : 0) | (right != 0 ? 2 : 0) | (channels != 0 ? 4 : 0);
                return operation == 1 && bits == 0 ? Blocks.DEFAULT_STATE : "Mode" + operation + "_" + bits;
            }
            boolean back = kind == Kind.LATCH ? rearOutput() > 0 : rear > 0;
            int lights = (left > 0 ? 1 : 0) | (right > 0 ? 2 : 0) | (output() > 0 ? 4 : 0) | (back ? 8 : 0);
            return lights == 0 ? Blocks.DEFAULT_STATE : "Gate" + lights;
        }
        if (repeaterOrComparator()) {
            return diodeState();
        }
        if (kind == Kind.TORCH) {
            String suffix = mask == 0 ? "" : "_" + mask;
            return output > 0 ? "High" + suffix : mask == 0 ? Blocks.DEFAULT_STATE : "Low" + suffix;
        }
        String connected = SwitchAppearance.connect(current, mask);
        return SwitchAppearance.powered(current) == (output > 0) ? connected : SwitchAppearance.move(connected, output > 0);
    }

    private static String seconds(int steps) {
        return BigDecimal.valueOf(5L * steps, 2).stripTrailingZeros().toPlainString() + " s";
    }

    void inspect(List<String> lines, int rear, int left, int right) {
        if (sleeping) {
            lines.add(SignalBoundary.PAUSED);
            if (remaining > 0) {
                lines.add("Saved countdown · " + remaining + (remaining == 1 ? " step" : " steps"));
            }
            lines.add(kind == Kind.BUNDLED_GATE ? "Front · " + SignalCable.active(channels)
                : kind == Kind.LATCH ? "Front " + output() + " / 15 · Back " + rearOutput() + " / 15"
                : "Output " + output() + " / 15");
            return;
        }
        if (Integer.bitCount(recentChanges & 0xffff) >= 8) {
            lines.add("Rapid switching · Check feedback or add a repeater");
        }
        if (kind == Kind.BUNDLED_GATE) {
            lines.add(OPERATIONS[operation - 1] + " · F to change · 1 step");
            lines.add("Left · " + SignalCable.active(left));
            lines.add("Right · " + SignalCable.active(right));
            lines.add("Front · " + SignalCable.active(channels));
            return;
        }
        if (kind == Kind.TIMER) {
            lines.add("Interval " + seconds(period()) + " · Pulse 0.1 s");
            lines.add(pulseInput ? "Stopped" : "Next pulse in " + seconds(remaining));
        }
        if (kind == Kind.PULSE_EXTENDER) {
            lines.add("Hold " + seconds(period()));
            lines.add(pulseInput ? "Input high" : output > 0 ? "Off in " + seconds(remaining) : "Ready");
        }
        if (kind == Kind.DAYLIGHT) {
            lines.add((inverted ? "Inverted" : "Daylight") + (light <= 0 ? " · covered"
                : (light == DaylightSensor.FULL ? " · open sky" : " · shaded, light " + light + " / 15") + sky.label));
        }
        if (kind == Kind.OBSERVER && remaining > 0) {
            lines.add((output == 0 ? "Pulse starts in " : "Pulse ends in ") + remaining
                + (remaining == 1 ? " step" : " steps"));
        }
        if (kind == Kind.REPEATER) {
            lines.add("Delay 0." + delay + " s" + (locked ? " · locked" : ""));
        }
        if (kind == Kind.COMPARATOR) {
            lines.add(subtract ? "Subtract" : "Compare");
            lines.add("Rear " + rear + " / 15 · Strongest side " + Math.max(left, right) + " / 15");
        }
        if (gateSides()) {
            lines.add("Left " + left + " / 15 · Right " + right + " / 15");
        }
        if (gateRear()) {
            String selected = kind == Kind.MULTIPLEXER ? (rear == 0 ? " · Right selected" : " · Left selected") : "";
            lines.add("Rear " + rear + " / 15" + selected);
        }
        if (kind == Kind.PULSE_GATE) {
            lines.add(remaining > 0 ? (target > 0 ? "Pulse queued" : "Pulse active")
                : pulseInput ? "Waiting for release" : "Ready for a pulse");
        }
        if (kind == Kind.LATCH) {
            lines.add("Right sets front · Left sets back");
            lines.add("Front " + output() + " / 15 · Back " + rearOutput() + " / 15");
            if (muted) {
                lines.add(output > 0 ? "Both muted · Front stored" : "Both muted · Back stored");
                lines.add("Release both sides together to restore the stored side");
            } else if (remaining > 0 && targetMuted) {
                lines.add("Both inputs high · Both outputs mute next step");
            }
            return;
        }
        if (kind == Kind.DATA_LATCH) {
            lines.add(left > 0 || right > 0 ? "Copying rear" : "Holding");
        }
        if (kind == Kind.TOGGLE_GATE || kind == Kind.DATA_REGISTER) {
            lines.add(pulseInput ? "Waiting for release" : "Ready for a pulse");
        }
        lines.add("Output " + output() + " / 15");
    }

    @Override
    public SignalLogic clone() {
        SignalLogic copy = new SignalLogic();
        copy.kind = kind;
        copy.wooden = wooden;
        copy.boundary = boundary;
        copy.mounted = mounted;
        copy.eye = eye == null ? null : eye.copy();
        copy.delay = delay;
        copy.subtract = subtract;
        copy.inverted = inverted;
        copy.light = light;
        copy.locked = locked;
        copy.pulseInput = pulseInput;
        copy.muted = muted;
        copy.targetMuted = targetMuted;
        copy.output = output;
        copy.target = target;
        copy.remaining = remaining;
        copy.operation = operation;
        copy.channels = channels;
        copy.nextChannels = nextChannels;
        copy.refreshMode = refreshMode;
        copy.recentChanges = recentChanges;
        return copy;
    }
}
