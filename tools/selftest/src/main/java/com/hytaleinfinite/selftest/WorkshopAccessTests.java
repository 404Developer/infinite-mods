package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess.Action;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess.Limits;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess.Change;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess.Device;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess.Metric;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.joml.Vector3i;

record WorkshopAccessTests(SelfTest test, World world, int x, int y, int z) {
    private Vector3i at(Device device) {
        return new Vector3i(x + 4 * (device.ordinal() % 6), y, z + 4 * (device.ordinal() / 6));
    }

    private void place(Device device, String id) {
        var p = at(device);
        test.place(p.x, p.y, p.z, id, device == Device.SPEED ? Direction.EAST : Direction.UP);
    }

    private WorkshopAccess connect(Device device, UUID player) {
        var p = at(device);
        return WorkshopAccess.connect(world, p.x, p.y, p.z, player);
    }

    void use(PretendPlayer reader, Runnable then) {
        var cfg = KineticSettings.CODEC.decode(BsonDocument.parse("""
            {"MachineAccess":false,"MachineWatchLimit":-1,"MachineSampleTicks":0}
            """), new ExtraInfo());
        test.expect(!cfg.machineAccess() && cfg.machineWatchLimit() == 0 && cfg.machineSampleTicks() == 1,
            "server settings disable and bound workshop notifications");
        for (var device : Device.values()) {
            place(device, "air");
            place(device, device.block);
        }
        var target = at(Device.SPEED);
        test.place(target.x - 1, target.y, target.z, "Kinetic_Creative_Motor", Direction.EAST);
        var sequence = at(Device.SEQUENCER);
        test.place(sequence.x, sequence.y - 1, sequence.z, "Kinetic_Creative_Motor", Direction.UP);
        test.later(16, () -> trial(reader, then));
    }

    private void trial(PretendPlayer reader, Runnable then) {
        UUID user = reader.ref().getUuid();
        var access = new EnumMap<Device, WorkshopAccess>(Device.class);
        var missing = new ArrayList<Device>();
        for (var device : Device.values()) {
            var pipe = connect(device, user);
            var state = pipe == null ? null : pipe.read();
            if (test.expect(state != null && state.device() == device, "sample workshop device · " + device)) {
                access.put(device, pipe);
            } else missing.add(device);
        }
        test.expect(missing.isEmpty(), "all loaded workshop devices expose a snapshot · unavailable " + missing);
        if (!missing.isEmpty()) {
            then.run();
            return;
        }
        test.expect(connect(Device.SPEED, new UUID(-1, -1)) == null
                && WorkshopAccess.connect(world, x, -1, z, user) == null
                && WorkshopAccess.connect(world, x + (1 << 26), y, z, user) == null
                && WorkshopAccess.connect(world, x + 1_000_000, y, z, user) == null
                && WorkshopAccess.connect(world, x - 1, y, z, user) == null,
            "reject offline identities, wrapped, unloaded and unsupported targets");
        var blocked = at(Device.LEVER);
        CanisterTests.FORBID.set(blocked);
        try {
            test.expect(connect(Device.LEVER, user) == null && !access.get(Device.LEVER).level(11),
                "a protection veto prevents connection and changes through a previous connection");
        } finally {
            CanisterTests.FORBID.remove();
        }
        var dial = access.get(Device.SPEED);
        var lever = access.get(Device.LEVER);
        var speed = dial.read().drive();
        test.expect(speed != null && Math.abs(speed.rpm()) == 16 && speed.networkSize() == 2 && speed.networkCapacity() > 0,
            "read the speed and load of the connected mechanism · " + speed);
        var storage = access.get(Device.VAULT).read().readings().get(Kind.ITEMS);
        var liquid = access.get(Device.TANK).read().readings().get(Kind.FLUID);
        test.expect(storage != null && storage.amount() == 0 && storage.capacity() == 20
                && liquid != null && liquid.amount() == 0 && liquid.capacity() > 0,
            "read empty item and liquid capacity · " + storage + " and " + liquid);
        operate(access);
        var before = lever.read();
        try {
            before.metrics().put(Metric.LEVEL, 111d);
            test.expect(false, "snapshots must be immutable");
        } catch (UnsupportedOperationException immutable) {
            test.expect(true, "a listener cannot edit a machine through the reported values");
        }
        var changes = new ArrayList<Change>();
        var cancelled = new ArrayList<Change>();
        var stop = lever.watch(cancelled::add);
        test.expect(stop != null && lever.watch(changes::add) != null, "attach two independent listeners");
        if (stop != null) stop.close();
        test.later(15, () -> {
            test.expect(changes.size() == 1 && changes.getFirst().previous() == null && before.equals(changes.getFirst().current())
                && cancelled.isEmpty(), "send one initial reading and suppress unchanged or cancelled updates");
            test.expect(lever.level(3) && lever.level(11) && !lever.level(16), "use the lever within its signal range");
        });
        test.later(30, () -> {
            test.expect(changes.size() == 2 && changes.getLast().previous().equals(before) && changes.getLast().current() != null
                    && changes.getLast().current().metrics().get(Metric.LEVEL) == 11 && !lever.read().equals(before),
                "coalesce lever changes and keep the original sample intact · " + changes);
            place(Device.LEVER, "air");
            place(Device.LEVER, Device.LEVER.block);
        });
        test.later(44, () -> {
            test.expect(lever.read() == null && !lever.level(4) && changes.size() == 3 && changes.getLast().current() == null
                && connect(Device.LEVER, user) != null, "a replacement at the same coordinates needs a new connection");
            if ("ports".equals(System.getProperty("infinite.test"))) disconnect(reader, dial, then);
            else then.run();
        });
    }

    private void operate(EnumMap<Device, WorkshopAccess> access) {
        var timer = access.get(Device.TIMER);
        var repeater = access.get(Device.REPEATER);
        var extender = access.get(Device.EXTENDER);
        test.expect(!timer.delay(0, false, false) && timer.delay(40, true, false) && !timer.delay(20, false, true)
                && timer.read().metrics().get(Metric.DELAY_STEPS) == 40 && timer.read().metrics().get(Metric.INVERTED) == 1,
            "timer rejects bad intervals and queue mode without changing settings");
        test.expect(repeater.delay(25, false, true) && repeater.read().metrics().get(Metric.QUEUED) == 1
                && extender.delay(120, true, false) && extender.read().metrics().get(Metric.DELAY_STEPS) == 120,
            "configure the pulse queue and hold time separately");
        var speed = access.get(Device.CONTROLLER);
        test.expect(!speed.rpm(Integer.MIN_VALUE) && speed.rpm(-23) && !speed.rpm(Integer.MAX_VALUE)
                && speed.read().metrics().get(Metric.TARGET_RPM) == -23 && !speed.level(8) && !speed.apply(Action.PULSE),
            "bound controller speed and reject controls from other equipment");
        var sensor = access.get(Device.LIMIT);
        var oil = new Limits(500, 2000, true, Kind.FLUID, ThresholdSwitch.Unit.MB);
        test.expect(sensor.limits(oil) && !sensor.limits(new Limits(100, 10, false, Kind.AUTO, ThresholdSwitch.Unit.PERCENT))
                && !sensor.limits(new Limits(50, 100, false, Kind.FLUID, ThresholdSwitch.Unit.STACKS))
                && oil.equals(sensor.limits()), "a threshold program keeps both limits, unit, inversion and reading kind");
        var gear = access.get(Device.SEQUENCER);
        var wait = new Sequencer.Step(Sequencer.Mode.WAIT);
        var motion = new Sequencer.Step(Sequencer.Mode.MOVE, 8, -2);
        var end = new Sequencer.Step(Sequencer.Mode.END);
        test.expect(gear.program(List.of(wait, motion)) && gear.program().size() == 5
                && !gear.program(List.of(end, motion)) && !gear.program(java.util.Collections.nCopies(6, motion))
                && gear.program().equals(List.of(wait, motion, end, end, end)), "program the entire gearshift or leave it intact");
        test.expect(gear.apply(Action.PULSE) && gear.read().metrics().get(Metric.STEP) == 1
                && !gear.program(List.of()) && gear.program().getFirst().equals(wait)
                && gear.apply(Action.PULSE) && gear.read().metrics().get(Metric.STEP) == 2
                && gear.apply(Action.STOP) && !gear.apply(Action.STOP) && gear.program(List.of()),
            "a running gear cannot be reprogrammed until it stops");
        var handle = access.get(Device.HANDLE);
        test.expect(!handle.angle(0) && handle.angle(135) && !handle.angle(181)
                && handle.read().metrics().get(Metric.ANGLE) == 135 && handle.apply(Action.TURN_BACK)
                && !handle.angle(45) && !handle.apply(Action.TURN), "a valve handle follows the selected angle and rejects a second turn");
        var pump = access.get(Device.PUMP);
        double flipped = pump.read().metrics().get(Metric.FLIPPED);
        test.expect(pump.apply(Action.REVERSE_FLOW) && pump.read().metrics().get(Metric.FLIPPED) != flipped
                && access.get(Device.VALVE).apply(Action.ROTATE_PIPE), "reverse a pump and turn the line on a valve");
        for (var type : List.of(Device.POWERED_LATCH, Device.TOGGLE_LATCH, Device.LAMP, Device.RADIO)) {
            var port = access.get(type);
            test.expect(port.apply(Action.FLIP) && port.apply(Action.FLIP), "flip twice · " + type);
        }
        for (var type : List.of(Device.BOILER, Device.LINK, Device.OBSERVER))
            test.expect(access.get(type).apply(Action.NEXT_READING), "move to the next reading · " + type);
        test.expect(access.get(Device.LINK).apply(Action.RESET_COUNTER) && access.get(Device.WHISTLE).apply(Action.NEXT_NOTE)
                && access.get(Device.WHISTLE).apply(Action.NEXT_REGISTER) && access.get(Device.BELL).apply(Action.RING),
            "reset a reading, tune a whistle and sound a bell");
    }

    private void disconnect(PretendPlayer reader, WorkshopAccess dial, Runnable then) {
        var stopped = new ArrayList<Change>();
        dial.watch(stopped::add);
        test.later(9, () -> Universe.get().removePlayer(reader.ref()));
        test.later(35, () -> {
            test.expect(dial.read() == null && stopped.size() == 2 && stopped.getLast().current() == null,
                "a session ends when its player leaves the world");
            then.run();
        });
    }
}
