package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;

/** Track lighting and a detector's measured values last only for a live passage. Only the setting saves. */
public final class FieldDetector implements Component<ChunkStore> {
    public static final String ID = "CircuitryFieldDetector";
    private static final List<String> MODES = List.of("Passage", "Charge", "Lap", "Speed");
    public static final BuilderCodec<FieldDetector> CODEC = BuilderCodec.builder(FieldDetector.class, FieldDetector::new)
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (m, v) -> m.mode = Math.clamp(v, 0, MODES.size() - 1),
            FieldDetector::mode).add()
        .append(new KeyedCodec<>("Turn", Codec.INTEGER), (m, v) -> m.turn = Integer.signum(v), FieldDetector::turn).add()
        .append(new KeyedCodec<>("Switched", Codec.BOOLEAN), (m, v) -> m.switched = v, FieldDetector::switched).add()
        .build();

    private int mode;
    private int turn;
    private boolean switched;
    private boolean beam;
    private int light;
    private int hold;
    private int sample;
    private int charge;
    private int lap;
    private int goal;
    private int speed;

    public int mode() { return mode; }
    public int turn() { return turn; }
    void steer() {
        turn = turn == 0 ? -1 : turn < 0 ? 1 : 0;
        switched = false;
    }
    boolean switched() { return switched && turn != 0; }
    boolean straighten() {
        if (turn == 0 || switched) return false;
        switched = true;
        return true;
    }
    String idle() { return turn < 0 ? "Left" : turn > 0 ? "Right" : Blocks.DEFAULT_STATE; }
    private String pulse() { return turn == 0 ? "Pulse" : idle() + "Pulse"; }
    public String modeName() { return MODES.get(mode); }
    public int charge() { return charge; }
    public int lap() { return lap; }
    public int speed() { return speed; }
    int measuredSpeed() { return sample > 0 ? speed : 0; }

    public int level() {
        if (hold <= 0) {
            return 0;
        }
        return switch (mode) {
            case 1 -> Math.max(1, Math.ceilDiv(SignalInputs.MAX * charge, 100));
            case 2 -> Math.ceilDiv(SignalInputs.MAX * lap, goal);
            case 3 -> beam ? strength(speed) : Math.min(SignalInputs.MAX, speed);
            default -> light > 0 ? SignalInputs.MAX : 0;
        };
    }

    void cycle() {
        mode = (mode + 1) % MODES.size();
    }

    private static final int[] THRESHOLDS = {10, 50, 75, 100, 150, 250, 500, 750, 1000, 2500, 5000, 7500, 10000, 15000};

    public static int strength(int speed) {
        if (speed <= 0) return 0;
        for (int i = 0; i < THRESHOLDS.length; i++) if (speed <= THRESHOLDS[i]) return i + 1;
        return SignalInputs.MAX;
    }

    static void pass(World world, FieldLoop.Gate gate, int charge, int lap, int goal, int speed) {
        long pos = gate.pos();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var track = Accelerators.trackAt(world, x, y, z);
        if (track == null) {
            return;
        }
        track.light = Math.max(2, world.getTps() / 5);
        if (Accelerators.DETECTOR.equals(gate.id())) {
            track.hold = world.getTps() * 2;
            // The comparator sees a fresh speed sample independently of the selected front signal.
            track.sample = Math.max(1, Math.ceilDiv(9 * world.getTps(), 20));
            track.charge = charge;
            track.beam = goal == 0;
            track.lap = track.beam ? 1 : lap;
            track.goal = track.beam ? 1 : goal;
            track.speed = speed;
        }
        Accelerators.lights.wake(world, pos);
        Blocks.setState(world, x, y, z, track.pulse());
    }

    boolean fade(World world, int x, int y, int z) {
        // A newly loaded block can still be lit with both timers at zero.
        boolean clear = light == 1 || (light == 0 && hold == 0);
        light = Math.max(0, light - 1);
        if (clear) Blocks.setState(world, x, y, z, idle());
        hold = Math.max(0, hold - 1);
        sample = Math.max(0, sample - 1);
        return hold > 0 || light > 0;
    }

    void inspect(List<String> lines) {
        lines.add(modeName() + " · " + level() + "/" + SignalInputs.MAX + " at the front · Wrench to change");
        if (lap > 0) {
            lines.add("Last pass · " + charge + "% · " + (beam ? "beam" : "lap " + lap + "/" + goal)
                + " · " + speed + " blocks/s");
        }
        lines.add(mode == 0 ? "Full signal on passage" : "Holds each reading for two seconds");
        lines.add("Comparator · speed band " + strength(measuredSpeed()) + "/15 for 0.45 s per pass");
    }

    @Override public FieldDetector clone() {
        var copy = new FieldDetector();
        copy.mode = mode;
        copy.turn = turn;
        copy.switched = switched();
        return copy;
    }
}
