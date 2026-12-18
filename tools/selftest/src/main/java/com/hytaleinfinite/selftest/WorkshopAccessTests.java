package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess.Change;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess.Device;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess.Metric;
import java.util.ArrayList;
import java.util.EnumMap;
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
            test.expect(connect(Device.LEVER, user) == null, "a protection veto prevents connection");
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
            Controls.configure(world, blocked.x, blocked.y, blocked.z, 3);
            Controls.configure(world, blocked.x, blocked.y, blocked.z, 11);
        });
        test.later(30, () -> {
            test.expect(changes.size() == 2 && changes.getLast().previous().equals(before) && changes.getLast().current() != null
                    && changes.getLast().current().metrics().get(Metric.LEVEL) == 11 && !lever.read().equals(before),
                "coalesce lever changes and keep the original sample intact · " + changes);
            place(Device.LEVER, "air");
            place(Device.LEVER, Device.LEVER.block);
        });
        test.later(44, () -> {
            test.expect(lever.read() == null && changes.size() == 3 && changes.getLast().current() == null
                && connect(Device.LEVER, user) != null, "a replacement at the same coordinates needs a new connection");
            if ("ports".equals(System.getProperty("infinite.test"))) disconnect(reader, dial, then);
            else then.run();
        });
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
