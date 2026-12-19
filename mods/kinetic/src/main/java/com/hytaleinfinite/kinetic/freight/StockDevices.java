package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.freight.ProgramNotice.Problem;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Resolve an instruction against the current block. Keep no machine reference or permission across steps. */
final class StockDevices {
    private StockDevices() {}

    record Result(int value, ProgramNotice message, boolean waiting) {}

    static Result run(World world, long origin, Freight link, StockProgram program, UUID user,
                      StockCode.Machine instruction, int value) {
        int x = x(origin) + instruction.x(), y = y(origin) + instruction.y(), z = z(origin) + instruction.z();
        long target = pack(x, y, z);
        if (x(target) != x || z(target) != z || y < 0 || y >= 320) throw new Problem("outside");
        if (MachineOwners.player(world, user) == null) return new Result(value, ProgramNotice.note("builder"), true);
        if (!FreightSystem.loaded(world, target)) return new Result(value, ProgramNotice.note("target"), true);
        if (instruction.kind() == StockCode.Kind.TRIGGER) {
            var station = FreightSystem.at(world, target);
            var type = Blocks.type(world, x, y, z);
            if (station == null || type == null || !station.configurable(user)
                    || station.kind() != Freight.REQUESTER && station.kind() != Freight.PACKAGER
                    || !MachineOwners.permitUse(world, user, x, y, z, type)
                    || FreightSystem.at(world, target) != station || !station.configurable(user)
                    || !program.current(world, origin, link)) throw new Problem("cannotTrigger");
            var access = FreightAccess.connect(world, x, y, z, user);
            return result(access != null && access.trigger());
        }

        if (instruction.kind() == StockCode.Kind.CALL) {
            var arguments = instruction.parameters().stream().map(program::resolve).toList();
            String method = instruction.argument();
            var custom = StockPeripherals.invoke(world, origin, link, program, user, target, method, arguments);
            if (custom != null) return new Result(custom, ProgramNotice.note("counter", custom), false);
            var device = WorkshopAccess.connect(world, x, y, z, user);
            if (device == null || !program.current(world, origin, link)) throw new Problem("denied");
            return call(device, method, arguments);
        }

        var access = WorkshopAccess.connect(world, x, y, z, user);
        if (access == null || !program.current(world, origin, link))
            throw new Problem("denied");
        int setting = program.resolve(instruction.value());
        String argument = instruction.argument();
        return switch (instruction.kind()) {
            case LEVEL -> result(access.level(setting));
            case RPM -> result(access.rpm(setting));
            case ANGLE -> result(access.angle(setting));
            case DO -> result(access.apply(WorkshopAccess.Action.valueOf(argument)));
            case SHOW -> result(access.publish(Math.max(0, value), argument.replace("$", Integer.toString(value)), 10));
            case READ -> {
                var reading = read(access.read(), argument);
                if (reading == null || !Double.isFinite(reading)) throw new Problem("unavailable");
                yield new Result(Math.clamp(Math.round(reading), Integer.MIN_VALUE, Integer.MAX_VALUE), ProgramNotice.raw(argument), false);
            }
            default -> throw new Problem("operation");
        };
    }

    private static Result call(WorkshopAccess device, String method, List<Integer> args) {
        switch (method) {
            case "DELAY" -> {
                require(args.size() == 3);
                return result(device.delay(args.get(0), flag(args.get(1)), flag(args.get(2))));
            }
            case "LIMITS" -> {
                require(args.size() == 3);
                var old = device.limits();
                if (old == null) throw new Problem("unavailable");
                return result(device.limits(new WorkshopAccess.Limits(args.get(0), args.get(1), flag(args.get(2)),
                    old.measurement(), old.unit())));
            }
            case "PERCENT_ITEMS", "PERCENT_FLUID", "PERCENT_ENERGY", "PERCENT_ACTIVITY" -> {
                require(args.isEmpty());
                var snapshot = device.read();
                var kind = Kind.valueOf(method.substring("PERCENT_".length()));
                var reading = snapshot == null ? null : snapshot.readings().get(kind);
                if (reading == null) throw new Problem("unavailable");
                return new Result(reading.percent(), ProgramNotice.raw(reading.percent() + "%"), false);
            }
            case "STEP_TURN", "STEP_MOVE", "STEP_DELAY", "STEP_WAIT", "STEP_END" -> {
                var mode = Sequencer.Mode.valueOf(method.substring("STEP_".length()));
                require(args.size() == (mode.turns() ? 3 : mode == Sequencer.Mode.DELAY ? 2 : 1));
                int index = args.getFirst() - 1;
                require(index >= 0 && index < Sequencer.SIZE);
                int amount = args.size() > 1 ? args.get(1) : 0;
                int factor = mode.turns() ? args.get(2) : 0;
                var step = new Sequencer.Step(mode, amount, factor);
                require(step.amount() == amount && step.factor() == factor);
                var slots = new ArrayList<>(device.program());
                if (slots.size() != Sequencer.SIZE) throw new Problem("unavailable");
                slots.set(index, step);
                if (mode == Sequencer.Mode.END) slots.subList(index, slots.size()).clear();
                return result(device.program(slots));
            }
            default -> throw new Problem("operation");
        }
    }

    private static boolean flag(int value) {
        require(value == 0 || value == 1);
        return value == 1;
    }

    private static void require(boolean valid) {
        if (!valid) throw new Problem("arguments");
    }

    private static Result result(boolean ok) {
        return new Result(ok ? 1 : 0, ProgramNotice.note(ok ? "accepted" : "refused"), false);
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
