package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;

/** A single pulse travels from side port to side port and gains two blocks per second on each return. */
public final class Accelerator extends FieldDevice {
    public static final String ID = "CircuitryFieldAccelerator";
    private static final List<Process> PROGRAMS = List.of(
        new Process("exotic", "Matter surge", WAFER, 1, "", EXOTIC, 2, 64, 2, 0),
        new Process("phase", "Phase shift", EXOTIC, 1, "", PHASE, 1, 128, 3, 0),
        new Process("starlight", "Starlight", "Circuitry_Star_Flakes", 1, "", PHASE, 3, 192, 4, 0)
    );
    public static final BuilderCodec<Accelerator> CODEC = codec(Accelerator.class, Accelerator::new)
        .append(new KeyedCodec<>("Reversed", Codec.BOOLEAN), (m, v) -> m.reversed = v, Accelerator::reversed).add()
        .append(new KeyedCodec<>("Layout", Codec.STRING), (m, v) -> m.layout = v, m -> m.layout).add()
        .afterDecode(m -> m.validate(FieldLoop.LIMIT * 4))
        .build();

    private boolean reversed;
    private String layout = "";
    private FieldLoop loop;

    public Accelerator() {
        super(PROGRAMS, 1);
    }

    public int length() { return loop == null ? 0 : loop.gates().size(); }
    public int detectors() { return loop == null ? 0 : loop.detectors(); }
    public int goal() { return process().duration(); }
    public int minLength() { return goal() * 4; }
    public int minDetectors() { return goal() == 2 ? 1 : 2; }
    public boolean reversed() { return reversed; }
    public int laps() { return layout.isEmpty() ? 0 : (int) ((work + 1e-8) / (layout.length() + 1)); }
    public int speed() { return 4 + 2 * laps(); }
    public int charge() { return Math.min(99, (int) (100 * progressShare())); }

    @Override public float progressShare() {
        return layout.isEmpty() ? 0 : (float) (work / (goal() * (layout.length() + 1)));
    }

    public void reverse() {
        reversed = !reversed;
        work = 0;
        layout = "";
        loop = null;
        edited = true;
    }

    public boolean aligned() {
        return loop != null && loop.closed() && length() >= minLength() && detectors() >= minDetectors();
    }

    public String alignment() {
        if (loop == null) {
            return "Checking track";
        }
        if (!loop.closed()) {
            return loop.problem();
        }
        if (length() < minLength() && detectors() < minDetectors()) {
            return "Need " + minLength() + " blocks and " + minDetectors()
                + (minDetectors() == 1 ? " detector" : " detectors");
        }
        if (length() < minLength()) {
            return "Extend to " + minLength() + " blocks";
        }
        if (detectors() < minDetectors()) {
            return minDetectors() == 1 ? "Fit a detector" : "Fit two detectors";
        }
        return "Aligned · " + length() + " blocks";
    }

    boolean tick(World world, long pos, boolean signal) {
        boolean changed = begin();
        // A stopped controller only needs occasional checks. Never pay a tick on a stale path.
        Status request = check(signal);
        boolean running = request == Status.WORKING && aligned();
        if (loop == null || (!loop.closed() && ticks % 6 == 0)
                || (loop.closed() && (running || ticks % 10 == 0) && !loop.intact(world))) {
            loop = FieldLoop.scan(world, pos, reversed);
            // Missing or unloaded track suspends the run. A different *complete* path starts from zero.
            if (loop.closed() && (!layout.equals(loop.layout()) || work >= length() * goal())) {
                layout = loop.layout();
                work = 0;
                changed = true;
            }
        }
        status = enabled && !signal && !aligned() ? Status.PATH : request;
        if (!working()) {
            return changed;
        }
        int total = length() * goal();
        int velocity = speed();
        double previous = work;
        int tps = Math.max(1, world.getTps());
        boolean complete = advance((double) velocity / tps, total);
        if (!working()) {
            return changed;
        }
        int last = (int) ((complete ? total : work) + 1e-8);
        for (int i = (int) (previous + 1e-8) + 1; i <= last; i++) {
            int gate = i % length();
            if (gate != 0) {
                FieldDetector.pass(world, loop.gates().get(gate), i * 100 / total, 1 + i / length(), goal(), velocity);
            }
        }
        if (!world.getPlayerRefs().isEmpty() && (complete || ticks % Math.max(1, tps / 15) == 0)) {
            ParticleUtil.spawnParticleEffect(complete ? "Circuitry_Field_Impact" : "Circuitry_Field_Pulse",
                loop.position(work), world.getEntityStore().getStore());
        }
        return true;
    }

    @Override public Accelerator clone() {
        var copy = new Accelerator();
        copyTo(copy);
        copy.layout = layout;
        copy.reversed = reversed;
        return copy;
    }
}
