package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.control.Control;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.steam.SteamPart;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Detached settings and single-item displays. A failed move restores the original wiring and references. */
public final class MountedControl implements BlockMotion.Settings {
    public enum Kind { SWITCH, THRESHOLD, INSTRUMENT, CONTACT, WHISTLE }

    public static final BuilderCodec<MountedControl> CODEC = BuilderCodec.builder(MountedControl.class, MountedControl::new)
        .append(new KeyedCodec<>("Block", Codec.STRING), (s, v) -> s.id = v, s -> s.id)
        .documentation("The mounted control block.").add()
        .append(new KeyedCodec<>("Origin", Codec.LONG), (s, v) -> s.origin = v, s -> s.origin)
        .documentation("Address of this device before assembly, for links carried in the same wagon.").add()
        .append(new KeyedCodec<>("Switch", Control.CODEC), (s, v) -> s.control = v, s -> s.control)
        .documentation("Lever, latch or pulse settings and pending steps.").add()
        .append(new KeyedCodec<>("Threshold", ThresholdSwitch.CODEC), (s, v) -> s.threshold = v, s -> s.threshold)
        .documentation("Threshold settings and latch.").add()
        .append(new KeyedCodec<>("Instrument", Instrument.CODEC), (s, v) -> s.instrument = v, s -> s.instrument)
        .documentation("Instrument programme and samples.").add()
        .append(new KeyedCodec<>("Whistle", SteamPart.Whistle.CODEC), (s, v) -> s.whistle = v, s -> s.whistle)
        .documentation("Tuned note and register of an unpressurised whistle.").add()
        .append(new KeyedCodec<>("Contact", Codec.INTEGER), (s, v) -> s.contact = v, s -> s.contact)
        .documentation("Contact options for inverted output and solid faces.").add()
        .build();

    private static final Map<String, Kind> KINDS = new HashMap<>();
    private String id = "";
    private long origin;
    private int contact = -1;
    @Nullable MovingContacts.Path path;
    @Nullable private Control control;
    @Nullable private ThresholdSwitch threshold;
    @Nullable private Instrument instrument;
    @Nullable private SteamPart.Whistle whistle;

    private MountedControl() {}

    public static void register(String id, Kind kind) {
        KINDS.put(id, kind);
        BlockMotion.registerFitting(id, MountedControl::capture);
    }

    public static boolean handles(String id) { return KINDS.containsKey(id); }
    public long origin() { return origin; }
    @Nullable public Instrument instrument() { return instrument; }

    @Nullable public SteamPart.Whistle whistle() { return whistle; }

    public boolean matches(String expected) {
        var kind = KINDS.get(id);
        if (!id.equals(expected) || kind == null) return false;
        return (control != null) == (kind == Kind.SWITCH) && (threshold != null) == (kind == Kind.THRESHOLD)
            && (instrument != null) == (kind == Kind.INSTRUMENT) && (instrument == null || movable(id, instrument))
            && (whistle != null) == (kind == Kind.WHISTLE) && (whistle == null || whistle.detached())
            && (kind == Kind.CONTACT ? contact >= 0 && contact <= 3 : contact == -1);
    }

    public MountedControl copy() {
        var copy = new MountedControl();
        copy.id = id;
        copy.origin = origin;
        copy.contact = contact;
        copy.path = path;
        copy.control = control == null ? null : control.clone();
        copy.threshold = threshold == null ? null : threshold.clone();
        copy.instrument = instrument == null ? null : instrument.clone();
        copy.whistle = whistle == null ? null : whistle.tuning();
        return copy;
    }

    private static String block(World world, long pos) {
        var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        return block == null ? "" : block.getId();
    }

    @Nullable
    public static MountedControl capture(World world, long pos) {
        var copy = new MountedControl();
        copy.id = block(world, pos);
        copy.origin = pos;
        var kind = KINDS.get(copy.id);
        if (kind == null) return null;
        int x = x(pos), y = y(pos), z = z(pos);
        switch (kind) {
            case CONTACT -> {
                var s = LinearDrive.at(world, pos);
                if (s == null) return null;
                copy.path = s.path;
                copy.contact = (s.reverse ? 1 : 0) | (s.solidContact ? 2 : 0);
            }
            case SWITCH -> {
                var s = Control.at(world, x, y, z);
                if (s == null) return null;
                copy.control = s.clone();
            }
            case THRESHOLD -> {
                var s = ThresholdSwitch.at(world, x, y, z);
                if (s == null) return null;
                copy.threshold = s.clone();
            }
            case WHISTLE -> {
                if (!(SteamPower.at(world, x, y, z) instanceof SteamPart.Whistle s) || !s.detached()) return null;
                copy.whistle = s.tuning();
            }
            case INSTRUMENT -> {
                var s = Instrument.at(world, x, y, z);
                if (s == null || !movable(copy.id, s)) return null;
                copy.instrument = s.clone();
            }
        }
        return copy;
    }

    private static boolean movable(String id, Instrument s) {
        boolean stand = Instruments.STAND.equals(id);
        if (stand && s.output() != 0) return false;
        var display = s.displayItem();
        return display == null || (stand || Instruments.PLACARD.equals(id)) && display.isValid() && display.getQuantity() == 1;
    }

    @Override public boolean lift(World world, long pos) {
        if (!Instruments.PLACARD.equals(id) && !Instruments.STAND.equals(id)) return true;
        var target = Instrument.at(world, x(pos), y(pos), z(pos));
        return target != null && instrument != null && movable(id, target) && target.detachDisplay(instrument.displayItem());
    }

    @Override public void withdraw(World world, long pos) {
        lift(world, pos);
    }

    @Override public boolean restore(World world, long pos) {
        return restoreMoved(world, pos, Map.of());
    }

    @Override public boolean restoreMoved(World world, long pos, Map<Long, Long> destinations) {
        if (!id.equals(block(world, pos))) return false;
        int x = x(pos), y = y(pos), z = z(pos);
        if (control != null) {
            var target = Control.at(world, x, y, z);
            if (target == null) return false;
            control.copyInto(target);
        } else if (threshold != null) {
            var target = ThresholdSwitch.at(world, x, y, z);
            if (target == null) return false;
            threshold.copyInto(target);
        } else if (whistle != null) {
            if (!(SteamPower.at(world, x, y, z) instanceof SteamPart.Whistle target) || !target.detached()) return false;
            whistle.copyTuning(target);
        } else if (instrument != null) {
            var target = Instrument.at(world, x, y, z);
            if (target == null || target.displayItem() != null) return false;
            instrument.copyInto(target, destinations);
        } else if (contact >= 0) {
            var target = LinearDrive.at(world, pos);
            if (target == null) return false;
            target.path = path;
            target.reverse = (contact & 1) != 0;
            target.solidContact = (contact & 2) != 0;
        } else return false;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }
}
