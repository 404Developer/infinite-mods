package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.control.Control;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Detached settings for non-inventory controls. A failed move restores the original wiring and references. */
public final class MountedControl implements BlockMotion.Settings {
    public enum Kind { SWITCH, THRESHOLD, INSTRUMENT }

    private static final Map<String, Kind> KINDS = new HashMap<>();
    private String id = "";
    @Nullable private Control control;
    @Nullable private ThresholdSwitch threshold;
    @Nullable private Instrument instrument;

    private MountedControl() {}

    public static void register(String id, Kind kind) {
        KINDS.put(id, kind);
        BlockMotion.registerFitting(id, MountedControl::capture);
    }

    private static String block(World world, long pos) {
        var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        return block == null ? "" : block.getId();
    }

    @Nullable
    public static MountedControl capture(World world, long pos) {
        var copy = new MountedControl();
        copy.id = block(world, pos);
        var kind = KINDS.get(copy.id);
        if (kind == null) return null;
        int x = x(pos), y = y(pos), z = z(pos);
        switch (kind) {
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
            case INSTRUMENT -> {
                var s = Instrument.at(world, x, y, z);
                if (s == null || s.displayItem() != null) return null;
                copy.instrument = s.clone();
            }
        }
        return copy;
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
        } else if (instrument != null) {
            var target = Instrument.at(world, x, y, z);
            if (target == null || target.displayItem() != null) return false;
            instrument.copyInto(target, destinations);
        } else return false;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }
}
