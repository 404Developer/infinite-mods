package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nullable;

/** The three closed-loop processes and a separate set of free-path particle injectors. */
public final class Accelerator extends FieldDevice {
    public static final String ID = "CircuitryFieldAccelerator";
    private static final List<Process> LOOPS = List.of(
        new Process("exotic", "Matter surge", WAFER, 1, "", EXOTIC, 2, 64, 2, 0),
        new Process("phase", "Phase shift", EXOTIC, 1, "", PHASE, 1, 128, 3, 0),
        new Process("starlight", "Starlight", "Circuitry_Star_Flakes", 1, "", PHASE, 3, 192, 4, 0)
    );
    private static final List<Process> PROGRAMS = programs();

    private static List<Process> programs() {
        var all = new ArrayList<>(LOOPS);
        for (var recipe : Collision.PROGRAMS) all.add(recipe.program());
        return List.copyOf(all);
    }

    public static final BuilderCodec<Accelerator> CODEC = codec(Accelerator.class, Accelerator::new)
        .append(new KeyedCodec<>("Reversed", Codec.BOOLEAN), (m, v) -> m.reversed = v, Accelerator::reversed).add()
        .append(new KeyedCodec<>("Layout", Codec.STRING), (m, v) -> m.layout = v, m -> m.layout).add()
        .append(new KeyedCodec<>("Beam", Beam.CODEC), (m, v) -> m.beam = v, m -> m.beam).add()
        .append(new KeyedCodec<>("RepeatBore", Codec.BOOLEAN), (m, v) -> m.repeatBore = v, Accelerator::repeating).add()
        .afterDecode(m -> m.validate(FieldLoop.LIMIT * 4))
        .build();

    private boolean reversed;
    private boolean repeatBore;
    private String layout = "";
    private FieldLoop loop;
    Beam beam = new Beam();

    public Accelerator() {
        super(PROGRAMS, 1);
    }

    public boolean injector() { return recipe() >= LOOPS.size(); }
    public boolean inFlight() { return beam.flying(); }
    public void operator(UUID owner) {
        if (beam.flying() && beam.owner != null) return;
        if (!owner.equals(beam.owner)) repeatBore = false;
        beam.owner = owner;
    }

    public boolean bore() { return injector() && collision() == Collision.SHOT; }
    public boolean repeating() { return repeatBore && bore(); }

    /** A new direction, recipe or operator requires fresh consent to repeated destructive shots. */
    public boolean repeat(UUID owner, boolean enable) {
        if (!bore() || enable && (enabled || inFlight())) return false;
        if (enable) operator(owner);
        repeatBore = enable;
        edited = true;
        return true;
    }
    public long impact() { return beam.impact; }
    public String event() { return beam.event; }
    public int threshold() { return injector() ? collision().threshold() : 0; }

    /** Limit the display to actual single-particle speed. The paired impact is shown separately. */
    public record Flight(String stage, @Nullable Long position, String item, int speed, double score) {
        public String gap() { return "Gate gap ≤ " + BeamPhysics.reach(speed) + " blocks"; }
        public String turn() {
            String measured = score < 0 ? "" : String.format(Locale.ROOT, " %.2f", score);
            return "Turn" + measured + String.format(Locale.ROOT, " · need > %.2f", BeamPhysics.required(speed));
        }
    }

    public Flight flight() { return beam.flight(); }

    Collision collision() {
        return Collision.PROGRAMS.get(recipe() - LOOPS.size());
    }

    @Override public boolean selectRecipe(int index) {
        if (index == recipe()) return true;
        if (beam.flying() && enabled) return false;
        boolean previous = injector();
        if (!super.selectRecipe(index)) return false;
        if (injector() || previous) {
            enabled = false;
            repeatBore = false;
            status = Status.OFF;
            beam = new Beam();
        }
        return true;
    }

    @Override public boolean takes(int slot, @Nullable ItemStack stack) {
        if (!injector()) return super.takes(slot, stack);
        return slot == 0 && !ItemStack.isEmpty(stack) && collision().accepts(stack.getItemId());
    }

    @Override public String loadingHint() {
        if (!injector()) return super.loadingHint();
        if (!output().isEmpty()) return "Collect the product below";
        if (beam.flying()) return "Stop pauses flight · changing program discards it";
        if (!input().isEmpty() && !takes(0, input().getItemStack((short) 0))) return "Remove the previous feed";
        return "";
    }

    @Override public String statusText() {
        if (!injector()) return super.statusText();
        if (!beam.event.isEmpty() && !beam.flying() && (!enabled || !repeating())) return beam.event;
        if (status == Status.INPUT && bore() && input().isEmpty()) return "Load one item per shot";
        if (status == Status.INPUT) return !loadingHint().isEmpty() ? loadingHint() : "Load one feed per launcher";
        if (status == Status.POWER) return "Charging motor below";
        if (status == Status.WORKING) return beam.escape >= 0 ? "Escaped the guide" : "In flight";
        return super.statusText();
    }

    @Override public String ingredients() { return injector() ? collision().feeds() : super.ingredients(); }
    @Override public String product() { return injector() ? collision().product() : super.product(); }

    public int length() { return injector() ? beam.distance : loop == null ? 0 : loop.gates().size(); }
    public int detectors() { return injector() ? beam.readings : loop == null ? 0 : loop.detectors(); }
    public int goal() { return process().duration(); }
    public int minLength() { return goal() * 4; }
    public int minDetectors() { return goal() == 2 ? 1 : 2; }
    public boolean reversed() { return reversed; }
    public int laps() { return layout.isEmpty() ? 0 : (int) ((work + 1e-8) / (layout.length() + 1)); }
    // Extra channel length first compensates for the longer lap, then improves throughput
    // up to twice the program's minimum length. Keep fractional speed for the actual paid travel.
    private double trackScale() { return Math.max(1, (double) length() / minLength()); }
    private double rate() { return Math.min(2, trackScale()); }
    private double velocity() { return (4 + 2 * laps()) * trackScale() * rate(); }
    public int speed() { return injector() ? beam.speed : (int) Math.round(velocity()); }
    public double pulseShare() {
        return injector() ? progressShare() : working() ? (4 + 2 * laps()) / 10d : 0;
    }
    public int charge() { return Math.min(99, (int) (100 * progressShare())); }

    @Override public float progressShare() {
        if (injector()) return Math.min(1f, (float) (beam.speed - 1) / (collision().target() - 1));
        return layout.isEmpty() ? 0 : (float) (work / (goal() * (layout.length() + 1)));
    }

    public void reverse() {
        if (inFlight()) return;
        reversed = !reversed;
        repeatBore = false;
        work = 0;
        layout = "";
        loop = null;
        edited = true;
    }

    public boolean aligned() {
        if (injector()) return status != Status.PATH;
        return loop != null && loop.closed() && length() >= minLength() && detectors() >= minDetectors();
    }

    public String alignment() {
        if (injector()) {
            if (beam.flying()) return beam.escape < 0 ? "Guided · " + beam.speed + " blocks/s" : "Clear the exit path";
            if (beam.impact > 0) return "Last impact · " + beam.impact + " blocks/s";
            if (collision() == Collision.COLLAPSE) return "Destroys portal and nearby blocks";
            if (collision() == Collision.THERMAL) return "Changes terrain and lights fires within 12 blocks";
            if (collision() == Collision.ASTRAL) return "Changes terrain and grows crystals within 8 blocks";
            if (bore()) return repeating() ? "Repeating shots · stand clear of the beam" : "Destroys blocks · stand clear of the beam";
            return "Aim launchers inward · motor below each";
        }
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
        return "Aligned · " + length() + " blocks · " + Math.round(rate() * 100) + "% rate";
    }

    boolean tick(World world, long pos, boolean signal) {
        if (injector()) return beam.begin(world, pos, this, signal);
        boolean changed = begin();
        // A stopped controller only needs occasional checks. Never pay a tick on a stale path.
        int tps = Math.max(1, world.getTps());
        double due = due(tps);
        Status request = check(signal, due);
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
        double velocity = velocity();
        double previous = work;
        boolean complete = advance(velocity / tps, total, due);
        if (!working()) {
            return changed;
        }
        int last = (int) ((complete ? total : work) + 1e-8);
        for (int i = (int) (previous + 1e-8) + 1; i <= last; i++) {
            int gate = i % length();
            if (gate != 0) {
                FieldDetector.pass(world, loop.gates().get(gate), i * 100 / total, 1 + i / length(), goal(),
                    (int) Math.round(velocity));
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
        copy.repeatBore = repeatBore;
        copy.beam = beam.copy();
        return copy;
    }
}
