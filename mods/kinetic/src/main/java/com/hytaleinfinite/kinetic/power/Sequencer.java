package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticControl;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticShape;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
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
    private static final Step END = new Step(Mode.END);
    private Step[] steps = {new Step(Mode.TURN), END, END, END, END};
    private int playing = -1;
    private boolean frontInput;
    private boolean signalHigh;
    private double progress;
    private String stopped = "";

    public static void register(ComponentType<ChunkStore, Sequencer> component) {
        type = component;
        KineticControl.register(KineticShape.SEQUENCER, (world, x, y, z) -> {
            Sequencer s = get(world, x, y, z);
            return s == null ? null : new KineticControl(s.current().factor(), s.frontInput);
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

    public static boolean set(World world, int x, int y, int z, int index, Step step) {
        Sequencer s = get(world, x, y, z);
        if (s == null || s.playing >= 0 || index < 0 || index >= SIZE) {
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
        progress = 0;
        stopped = "";
        BlockEntities.markChanged(world, x, y, z);
        KineticNetworks.of(world).controlChanged(x, y, z);
        ShiftInteraction.sound(world, x, y, z, playing < 0);
    }

    public static void tick(World world, BlockTracker tracker) {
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
        float input = networks.endSpeed(x, y, z, frontInput);
        if (input == 0 || step.mode().turns() && networks.speed(x, y, z) == 0) {
            select(world, x, y, z, -1);
            stopped = "Stopped - check drive and load";
            return;
        }
        // Integrate the actual output. A change of drive speed doesn't restart the stroke.
        double rpm = Math.abs(input * step.factor());
        switch (step.mode()) {
            case TURN -> progress += rpm * 6 * seconds;
            case MOVE -> progress += rpm * 20 / 512 * seconds;
            case DELAY -> progress += 20 * seconds;
            case WAIT -> { return; }
            case END -> { select(world, x, y, z, -1); return; }
        }
        if (progress + 1e-8 >= step.amount()) {
            select(world, x, y, z, playing + 1);
        } else {
            BlockEntities.markChanged(world, x, y, z);
        }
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
        return copy;
    }
}
