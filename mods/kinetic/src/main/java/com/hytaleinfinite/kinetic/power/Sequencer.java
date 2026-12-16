package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticControl;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticShape;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

/** Five instructions and a playhead on each placed sequenced gearshift. */
public final class Sequencer implements Component<ChunkStore> {
    public static final String ID = "KineticSequencer";
    public static final int SIZE = 5;
    public static final BuilderCodec<Sequencer> CODEC = BuilderCodec.builder(Sequencer.class, Sequencer::new)
        .documentation("A program for a split shaft, with a saved step and distance travelled.")
        .append(new KeyedCodec<>("Program", Codec.INT_ARRAY), Sequencer::read, Sequencer::write)
        .documentation("Five triples of operation, quantity and signed speed multiplier.")
        .add()
        .append(new KeyedCodec<>("Playing", Codec.INTEGER), (s, v) -> s.playing = v >= 0 && v < SIZE ? v : -1, s -> s.playing)
        .documentation("The current instruction, or -1 while idle.")
        .add()
        .append(new KeyedCodec<>("SignalHigh", Codec.BOOLEAN), (s, v) -> s.signalHigh = v, s -> s.signalHigh)
        .documentation("Remembers a held input across reloads so it cannot send another pulse.")
        .add()
        .append(new KeyedCodec<>("FrontInput", Codec.BOOLEAN), (s, v) -> s.frontInput = v, s -> s.frontInput)
        .documentation("Which end received the drive when the program started.")
        .add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE), (s, v) -> s.progress = Double.isFinite(v) ? Math.max(0, v) : 0, s -> s.progress)
        .documentation("Degrees, blocks or twentieths of a second completed so far.")
        .add().build();

    public enum Mode {
        TURN("Turn", 90, 360, 45),
        MOVE("Move", 5, 128, 5),
        DELAY("Delay", 10, 600, 20),
        WAIT("Wait", 0, 0, 0),
        END("End", 0, 0, 0);

        public final String label;
        public final int initial;
        public final int max;
        public final int increment;

        Mode(String label, int initial, int max, int increment) {
            this.label = label;
            this.initial = initial;
            this.max = max;
            this.increment = increment;
        }

        public boolean turns() {
            return this == TURN || this == MOVE;
        }
    }

    public record Step(Mode mode, int amount, int factor) {
        public Step {
            amount = mode.max == 0 ? 0 : Math.clamp(amount, 1, mode.max);
            if (!mode.turns()) {
                factor = 0;
            } else if (factor != -2 && factor != -1 && factor != 2) {
                factor = 1;
            }
        }

        public Step(Mode mode) {
            this(mode, mode.initial, 1);
        }

        public Step cycle() {
            return new Step(Mode.values()[(mode.ordinal() + 1) % Mode.values().length]);
        }

        public Step shift() {
            return new Step(mode, amount, switch (factor) {
                case 1 -> 2;
                case 2 -> -1;
                case -1 -> -2;
                default -> 1;
            });
        }

        public Step adjust(int by) {
            return new Step(mode, amount + by, factor);
        }
    }

    private static ComponentType<ChunkStore, Sequencer> type;
    private static final Map<World, Stroke> STROKES = Collections.synchronizedMap(new WeakHashMap<>());
    private record Stroke(long tick, Long2DoubleOpenHashMap limits) {}
    private static final Step END = new Step(Mode.END);
    private Step[] steps = {new Step(Mode.TURN), END, END, END, END};
    private int playing = -1;
    private boolean frontInput;
    private boolean signalHigh;
    private double progress;
    private String stopped = "";
    private long selectedAt = Long.MIN_VALUE;

    public static void register(ComponentType<ChunkStore, Sequencer> component) {
        type = component;
        KineticControl.register(KineticShape.SEQUENCER, (world, x, y, z) -> {
            Sequencer s = get(world, x, y, z);
            return s == null ? null : new KineticControl(s.current().factor(), s.frontInput);
        });
        Inspector.register((world, x, y, z, lines) -> {
            var s = get(world, x, y, z);
            if (s == null) return;
            if (s.playing < 0) {
                lines.add(s.stopped.isEmpty() ? "F to edit or run · a rising signal also starts the program" : s.stopped);
            } else {
                var step = s.current();
                lines.add("Step " + (s.playing + 1) + " · " + (step.mode() == Mode.WAIT
                    ? "Send a fresh pulse or press Continue" : step.mode().label + " " + Math.round(s.fraction() * 100) + "%"));
            }
        });
    }

    @Nullable
    public static Sequencer get(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public int playing() {
        return playing;
    }

    public Step current() {
        return playing < 0 ? END : steps[playing];
    }

    public Step step(int index) {
        return steps[index];
    }

    public double fraction() {
        return current().amount() == 0 ? 0 : Math.min(1, progress / current().amount());
    }

    public String stopped() {
        return stopped;
    }

    public float output(World world, int x, int y, int z) {
        return KineticNetworks.of(world).endSpeed(x, y, z, frontInput) * current().factor();
    }

    public static boolean set(World world, int x, int y, int z, int index, Step step) {
        Sequencer s = get(world, x, y, z);
        if (s == null || s.playing >= 0 || index < 0 || index >= SIZE || step == null) {
            return false;
        }
        s.steps[index] = step;
        s.stopped = "";
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public static void signal(World world, int x, int y, int z, int previous, int level) {
        Sequencer s = get(world, x, y, z);
        boolean high = level > 0;
        if (s != null && s.signalHigh != high) {
            s.signalHigh = high;
            BlockEntities.markChanged(world, x, y, z);
            if (high) {
                pulse(world, x, y, z);
            }
        }
    }

    /** One rising edge starts an idle program or advances a Wait. Other steps ignore pulses. */
    public static boolean pulse(World world, int x, int y, int z) {
        Sequencer s = get(world, x, y, z);
        if (s == null || s.playing >= 0 && s.current().mode() != Mode.WAIT) {
            return false;
        }
        if (s.playing < 0) {
            KineticNetworks networks = KineticNetworks.of(world);
            boolean front = networks.endSpeed(x, y, z, true) != 0;
            boolean back = networks.endSpeed(x, y, z, false) != 0;
            if (front == back || s.steps[0].mode() == Mode.END) {
                return false;
            }
            s.frontInput = front;
        }
        s.select(world, x, y, z, s.playing + 1);
        return true;
    }

    public static void stop(World world, int x, int y, int z) {
        Sequencer s = get(world, x, y, z);
        if (s != null && s.playing >= 0) {
            s.select(world, x, y, z, -1);
        }
    }

    private void select(World world, int x, int y, int z, int next) {
        playing = next >= 0 && next < SIZE && steps[next].mode() != Mode.END ? next : -1;
        selectedAt = world.getTick();
        progress = 0;
        stopped = "";
        BlockEntities.markChanged(world, x, y, z);
        KineticNetworks.of(world).controlChanged(x, y, z);
        ShiftInteraction.sound(world, x, y, z, playing < 0);
    }

    public static void tick(World world, BlockTracker tracker) {
        STROKES.remove(world);
        double seconds = 1.0 / Math.max(1, world.getTps());
        for (long pos : tracker.positions(world)) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Sequencer s = get(world, x, y, z);
            if (s != null && s.playing >= 0) {
                s.advance(world, x, y, z, seconds);
            }
        }
    }

    private void advance(World world, int x, int y, int z, double seconds) {
        KineticNetworks networks = KineticNetworks.of(world);
        Step step = current();
        // A pulse can arrive either side of the network solve. Count the first
        // moving tick, but do not confuse an unsolved output with a lost drive.
        if (selectedAt == world.getTick() && (!step.mode().turns() || networks.speed(x, y, z) == 0)) return;
        float input = networks.endSpeed(x, y, z, frontInput);
        if (!Float.isFinite(input) || input == 0 || step.mode().turns() && networks.speed(x, y, z) == 0) {
            select(world, x, y, z, -1);
            stopped = "Stopped - check drive and load";
            return;
        }
        // Integrate the actual output. A change of drive speed doesn't restart the stroke.
        double rpm = Math.abs(input * step.factor());
        if (step.mode() == Mode.WAIT) return;
        double stride = switch (step.mode()) {
            case TURN -> rpm * 6 * seconds;
            case MOVE -> Math.min(9.8, rpm / 25.6) * seconds;
            case DELAY -> 20 * seconds;
            default -> 0;
        };
        double remaining = Math.max(0, step.amount() - progress);
        if (step.mode().turns() && remaining < stride - 1e-9) {
            // Consumers run after this tick. The last piece of a stroke can be shorter
            // than a full tick, even after the next instruction has been selected.
            double full = step.mode() == Mode.TURN ? rpm * 6 * seconds : rpm / 25.6 * seconds;
            finish(world, x, y, z, remaining / full);
        }
        progress += stride;
        if (progress + 1e-8 >= step.amount()) {
            select(world, x, y, z, playing + 1);
        } else {
            BlockEntities.markChanged(world, x, y, z);
        }
    }

    /** Limit only the connected output line, never the input shaft or a separate network. */
    private void finish(World world, int x, int y, int z, double share) {
        var networks = KineticNetworks.of(world);
        var node = networks.node(x, y, z);
        var block = KineticBlock.of(Blocks.type(world, x, y, z));
        if (node == null || block == null) return;
        var face = block.front(Blocks.rotation(world, x, y, z));
        if (frontInput) face = face.opposite();
        var stroke = STROKES.computeIfAbsent(world, w -> new Stroke(w.getTick(), new Long2DoubleOpenHashMap()));
        long pos = BlockPos.pack(x, y, z);
        for (int i = 1; i < node.network().size(); i++) {
            pos = BlockPos.offset(pos, face);
            var next = networks.node(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (next == null || next.network() != node.network()) break;
            var limits = stroke.limits();
            limits.put(pos, Math.min(share, limits.getOrDefault(pos, 1.0)));
        }
    }

    /** Effective shaft rate for integrating an attached mechanism during this tick only. */
    public static float meter(World world, long pos, float rpm) {
        var stroke = STROKES.get(world);
        if (stroke == null || stroke.tick() != world.getTick()) return rpm;
        double rate = rpm * stroke.limits().getOrDefault(pos, 1.0);
        float result = (float) rate;
        // Never round a stop down across the last linear cell boundary.
        return Math.abs(result) < Math.abs(rate) ? Math.copySign(Math.nextUp(Math.abs(result)), rpm) : result;
    }

    private int[] write() {
        int[] program = new int[SIZE * 3];
        for (int i = 0; i < SIZE; i++) {
            program[3 * i] = steps[i].mode().ordinal();
            program[3 * i + 1] = steps[i].amount();
            program[3 * i + 2] = steps[i].factor();
        }
        return program;
    }

    private void read(int[] program) {
        if (program == null || program.length != SIZE * 3) {
            return;
        }
        Mode[] modes = Mode.values();
        for (int i = 0; i < SIZE; i++) {
            int op = program[3 * i];
            steps[i] = op >= 0 && op < modes.length ? new Step(modes[op], program[3 * i + 1], program[3 * i + 2]) : END;
        }
    }

    @Override
    public Sequencer clone() {
        Sequencer copy = new Sequencer();
        copy.steps = steps.clone();
        copy.playing = playing;
        copy.frontInput = frontInput;
        copy.signalHigh = signalHigh;
        copy.progress = progress;
        copy.stopped = stopped;
        copy.selectedAt = selectedAt;
        return copy;
    }
}
