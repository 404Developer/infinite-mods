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
        .build();

    private int mode;
    private int light;
    private int hold;
    private int charge;
    private int lap;
    private int goal;
    private int speed;

    public int mode() { return mode; }
    public String modeName() { return MODES.get(mode); }
    public int charge() { return charge; }
    public int lap() { return lap; }
    public int speed() { return speed; }

    public int level() {
        if (hold <= 0) {
            return 0;
        }
        return switch (mode) {
            case 1 -> Math.max(1, Math.ceilDiv(SignalInputs.MAX * charge, 100));
            case 2 -> Math.ceilDiv(SignalInputs.MAX * lap, goal);
            case 3 -> speed;
            default -> light > 0 ? SignalInputs.MAX : 0;
        };
    }

    void cycle() {
        mode = (mode + 1) % MODES.size();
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
            track.charge = charge;
            track.lap = lap;
            track.goal = goal;
            track.speed = speed;
        }
        Accelerators.lights.wake(world, pos);
        Blocks.setState(world, x, y, z, "Pulse");
    }

    boolean fade(World world, int x, int y, int z) {
        // A newly loaded block can still be lit with both timers at zero.
        boolean clear = light == 1 || (light == 0 && hold == 0);
        light = Math.max(0, light - 1);
        if (clear && "Pulse".equals(Blocks.state(world, x, y, z))) {
            Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
        }
        hold = Math.max(0, hold - 1);
        return hold > 0 || light > 0;
    }

    void inspect(List<String> lines) {
        lines.add(modeName() + " · " + level() + "/" + SignalInputs.MAX + " at the front · Wrench to change");
        if (lap > 0) {
            lines.add("Last pass · " + charge + "% · lap " + lap + "/" + goal + " · " + speed + " blocks/s");
        }
        lines.add(mode == 0 ? "Full signal on passage" : "Holds each reading for two seconds");
    }

    @Override public FieldDetector clone() {
        var copy = new FieldDetector();
        copy.mode = mode;
        return copy;
    }
}
