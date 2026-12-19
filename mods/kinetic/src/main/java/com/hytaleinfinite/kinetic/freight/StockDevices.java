package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Resolve an instruction against the current block. Keep no machine reference or permission across steps. */
final class StockDevices {
    private StockDevices() {}

    record Result(int value, String message, boolean waiting) {}

    static Result run(World world, long origin, Freight link, StockProgram program, UUID user,
                      StockCode.Machine instruction, int value) {
        int x = x(origin) + instruction.x(), y = y(origin) + instruction.y(), z = z(origin) + instruction.z();
        long target = pack(x, y, z);
        if (x(target) != x || z(target) != z || y < 0 || y >= 320) throw new IllegalArgumentException("Outside the world");
        if (MachineOwners.player(world, user) == null) return new Result(value, "Waiting for builder", true);
        if (!FreightSystem.loaded(world, target)) return new Result(value, "Waiting for target chunk", true);
        if (instruction.kind() == StockCode.Kind.TRIGGER) {
            var station = FreightSystem.at(world, target);
            var type = Blocks.type(world, x, y, z);
            if (station == null || type == null || !station.configurable(user)
                    || station.kind() != Freight.REQUESTER && station.kind() != Freight.PACKAGER
                    || !MachineOwners.permitUse(world, user, x, y, z, type)
                    || FreightSystem.at(world, target) != station || !station.configurable(user)
                    || !program.current(world, origin, link)) throw new IllegalArgumentException("Cannot trigger this station");
            var access = FreightAccess.connect(world, x, y, z, user);
            return result(access != null && access.trigger());
        }

        var access = WorkshopAccess.connect(world, x, y, z, user);
        if (access == null || !program.current(world, origin, link))
            throw new IllegalArgumentException("Device unavailable or denied");
        int setting = Objects.requireNonNullElse(instruction.value(), value);
        String argument = instruction.argument();
        return switch (instruction.kind()) {
            case LEVEL -> result(access.level(setting));
            case RPM -> result(access.rpm(setting));
            case ANGLE -> result(access.angle(setting));
            case DO -> result(access.apply(WorkshopAccess.Action.valueOf(argument)));
            case SHOW -> result(access.publish(Math.max(0, value), argument.replace("$", Integer.toString(value)), 10));
            case READ -> {
                var reading = read(access.read(), argument);
                if (reading == null || !Double.isFinite(reading)) throw new IllegalArgumentException("Reading unavailable");
                yield new Result(Math.clamp(Math.round(reading), Integer.MIN_VALUE, Integer.MAX_VALUE), argument, false);
            }
            default -> throw new IllegalArgumentException("Unknown device operation");
        };
    }

    private static Result result(boolean ok) {
        return new Result(ok ? 1 : 0, ok ? "Action accepted" : "Action refused", false);
    }

    @Nullable private static Double read(@Nullable WorkshopAccess.Snapshot snapshot, String key) {
        if (snapshot == null) return null;
        var drive = snapshot.drive();
        return switch (key) {
            case "INPUT" -> (double) snapshot.input();
            case "RPM" -> drive == null ? null : (double) drive.rpm();
            case "STRESS" -> drive == null ? null : (double) drive.networkStress();
            case "CAPACITY" -> drive == null ? null : (double) drive.networkCapacity();
            case "SIZE" -> drive == null ? null : (double) drive.networkSize();
            default -> snapshot.metrics().get(WorkshopAccess.Metric.valueOf(key));
        };
    }
}
