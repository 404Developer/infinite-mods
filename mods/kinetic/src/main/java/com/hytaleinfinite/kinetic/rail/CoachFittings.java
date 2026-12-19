package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The mounted control changes the same local setting that will be returned to the workshop. */
final class CoachFittings {
    private CoachFittings() {}

    static boolean door(String id) {
        return id.startsWith("Furniture_") && id.endsWith("_Door");
    }

    static boolean projects(String id) {
        return door(id) || id.startsWith("Wood_") && id.endsWith("_Fence_Gate");
    }

    static boolean shift(String id) { return "Kinetic_Clutch".equals(id) || "Kinetic_Gearshift".equals(id); }

    static boolean handles(String id) {
        return SignalFittings.control(id) != null || SignalFittings.fitting(id) || SignalFittings.voice(id) != null
            || BlockMotion.hinge(id) || door(id) || shift(id);
    }

    static int capture(World world, long pos, String id) {
        if (shift(id)) {
            if (SignalInputs.level(world, x(pos), y(pos), z(pos)) > 0) return 2;
            return KineticNetworks.isShifted(Blocks.type(world, x(pos), y(pos), z(pos))) ? 1 : 0;
        }
        var control = SignalFittings.control(id);
        if (control != null) return control.read(world, pos);
        var voice = SignalFittings.voice(id);
        if (voice != null) return voice.pitch(world, pos);
        String state = Blocks.state(world, x(pos), y(pos), z(pos));
        return state.equals("Manual") || state.equals("OpenDoorOut") ? 1 : 0;
    }

    static boolean valid(String id, int setting) {
        if (shift(id)) return setting >= 0 && setting <= 2;
        var control = SignalFittings.control(id);
        var voice = SignalFittings.voice(id);
        int max = voice != null ? voice.highest() : control == null ? 1 : Math.max(1, control.pulse());
        return setting >= 0 && setting <= max;
    }

    static boolean restore(World world, long pos, String id, int setting) {
        var control = SignalFittings.control(id);
        if (control != null) return control.restore(world, pos, setting);
        var voice = SignalFittings.voice(id);
        if (voice != null) return voice.restore(world, pos, setting);
        if (setting == 0) return true;
        return Blocks.setState(world, x(pos), y(pos), z(pos), state(id));
    }

    static String state(String id) {
        if (shift(id)) return "Shifted";
        if (BlockMotion.hinge(id) || door(id)) return "OpenDoorOut";
        return SignalFittings.control(id) == null ? "Manual" : "On";
    }

    static boolean active(Wagon wagon, WagonBody.Part part) {
        return wagon.workshop != null && wagon.workshop.active(part);
    }

    static String model(Wagon wagon, WagonBody.Part part) {
        var voice = SignalFittings.voice(part.id());
        if (voice != null && wagon.workshop != null) {
            var type = BlockType.getAssetMap().getAsset(part.id());
            var tuned = type == null ? null : type.getBlockForState(voice.state(wagon.workshop.pitch(part)));
            return tuned == null ? part.id() : tuned.getId();
        }
        return model(part, active(wagon, part));
    }

    static String model(WagonBody.Part part, boolean active) {
        if (!active) return part.id();
        var base = BlockType.getAssetMap().getAsset(part.id());
        var type = base == null ? null : base.getBlockForState(state(part.id()));
        return type == null ? part.id() : type.getId();
    }

    static boolean use(World world, long pos, Rail rail, @Nullable WagonBody.Part part) {
        var car = rail.car;
        if (car == null || car.body == null || car.body.standing != 0 || car.workshop == null
            || part == null || !handles(part.id())) return false;
        var voice = SignalFittings.voice(part.id());
        if (voice != null) {
            var pose = WagonPose.loadedBody(world, pos, car);
            if (pose == null || !car.workshop.operate(part)) return false;
            RailEffects.play(world, car, pose, part);
            Railways.changed(world, pos, rail);
            return true;
        }
        if (projects(part.id())) {
            if (!WagonClearance.swing(world, pos, car, part)) return false;
        } else if (!shift(part.id()) && SignalFittings.control(part.id()) == null
                && !part.id().endsWith("_Strip_Light") && active(car, part)) {
            var pose = WagonPose.loadedBody(world, pos, car);
            if (pose == null) return false;
            var point = pose.center(part.dx(), part.dy(), part.dz(), car.body.forward());
            long cell = pack((int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z));
            if (BlockMotion.occupied(world, cell)) return false;
        }
        if (!car.workshop.operate(part)) return false;
        Railways.changed(world, pos, rail);
        return true;
    }
}
