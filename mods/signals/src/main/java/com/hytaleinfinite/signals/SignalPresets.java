package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.BlockPresets;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The setting wheel, a mask of closed ports or a single item name. Never serialize a running component. */
enum SignalPresets implements BlockPresets.Profile {
    DELAY(4), TOGGLE(2), GATE(6), NOTE(25), JUNCTION(16), TUBE(64), FILTER(1),
    DISPENSER(Dispenser.Mode.values().length), PAD(3), RELAY(8), READER(4), SENSOR(4), PLATE(5), VIBRATION(5), WIRE(2);

    private final int choices;
    SignalPresets(int choices) { this.choices = choices; }

    private void bind(String... ids) {
        for (var id : ids) BlockPresets.register("Signals_" + id, this);
    }

    static void setup() {
        DELAY.bind("Repeater", "Timer", "Pulse_Extender");
        TOGGLE.bind("Comparator", "Daylight_Sensor");
        GATE.bind("Bundled_Gate");
        NOTE.bind("Note_Block");
        JUNCTION.bind("Junction");
        TUBE.bind("Item_Tube", "Distributor");
        for (int i = 1; i < Tube.COLORS.length; i++) TUBE.bind("Item_Tube_" + Tube.COLORS[i]);
        FILTER.bind("Filter_Tube");
        DISPENSER.bind("Utility_Dispenser");
        PAD.bind("Target_Pad");
        RELAY.bind("Wire_Relay");
        SENSOR.bind("Tripwire_Hook");
        PLATE.bind("Light_Weighted_Pressure_Plate", "Heavy_Weighted_Pressure_Plate");
        VIBRATION.bind("Vibration_Sensor");
        READER.bind("Trapped_Reader");
        WIRE.bind("Wire");
    }

    private record Choice(int mode, String item) {
        Choice(int mode) { this(mode, ""); }
        String encode() { return "S1:" + mode + (item.isEmpty() ? "" : "|" + item); }
    }

    @Nullable private Choice parse(String data) {
        if (data == null || !data.startsWith("S1:") || data.length() > 200) return null;
        int split = data.indexOf('|');
        int value;
        try {
            value = Integer.parseInt(data, 3, split < 0 ? data.length() : split, 10);
        } catch (NumberFormatException bad) {
            return null;
        }
        if (value < 0 || value >= choices) return null;
        var id = split < 0 ? "" : data.substring(split + 1);
        if (!id.isEmpty()) {
            if (!(this == FILTER || this == READER && value > 0 || (this == SENSOR || this == VIBRATION) && value == 3
                || this == PLATE && value >= 3)) return null;
            var item = Item.getAssetMap().getAsset(id);
            if (item == null || item.isState() || !id.equals(item.getId())) return null;
        }
        var option = new Choice(value, id);
        return data.equals(option.encode()) ? option : null;
    }

    @Override public boolean valid(String data) { return parse(data) != null; }

    @Override public String orient(String data, int turns, int axis) {
        if (this != JUNCTION && this != TUBE) return data;
        var option = parse(data);
        if (option == null) return data;
        int mask = option.mode;
        // Junction ports use local NESW. Its yaw already turns with the block and a mirror swaps its sides.
        if (this == JUNCTION) {
            if (axis == 1 || axis == 2) mask = (mask & 5) | ((mask & 2) << 2) | ((mask & 8) >> 2);
        } else mask = Direction.orientMask(mask, turns, axis);
        return new Choice(mask).encode();
    }

    @Override @Nullable public String capture(World world, Vector3i at) {
        int x = at.x, y = at.y, z = at.z;
        long pos = BlockPos.pack(x, y, z);
        Choice value = switch (this) {
            case DELAY, TOGGLE, GATE -> {
                var logic = SignalLogic.at(world, x, y, z);
                yield logic == null ? null : new Choice(logic.setting());
            }
            case NOTE -> new Choice(SignalFittings.voice(SignalFixtures.NOTES).pitch(world, pos));
            case JUNCTION -> {
                var part = BlockEntities.get(SignalPart.type, world, x, y, z);
                yield part == null ? null : new Choice(part.closed);
            }
            case WIRE -> {
                var part = BlockEntities.get(SignalPart.type, world, x, y, z);
                yield part == null ? null : new Choice(part.dot ? 1 : 0);
            }
            case TUBE, FILTER -> {
                var tube = Tube.at(world, pos);
                yield tube == null ? null : this == TUBE ? new Choice(tube.closed)
                    : new Choice(0, tube.sample() == null ? "" : tube.sample().getItemId());
            }
            case DISPENSER, PAD -> {
                var device = Controls.at(world, pos);
                yield device == null ? null : new Choice(device.setting());
            }
            case RELAY, SENSOR, PLATE, READER, VIBRATION -> {
                var sensor = SignalSensor.at(world, pos);
                yield sensor == null ? null : this == RELAY ? new Choice(sensor.setting | (sensor.boost ? 4 : 0))
                    : new Choice(sensor.setting, sensor.filter);
            }
        };
        // Default settings need no space on a drawing.
        return value == null ? null : value.mode == 0 && value.item.isEmpty() ? "" : value.encode();
    }

    @Override public boolean apply(World world, Vector3i at, String data) {
        var value = parse(data);
        if (value == null || !world.isInThread()) return false;
        int x = at.x, y = at.y, z = at.z;
        long pos = BlockPos.pack(x, y, z);
        switch (this) {
            case DELAY, TOGGLE, GATE -> {
                var logic = SignalLogic.at(world, x, y, z);
                if (logic == null || !logic.configure(world, x, y, z, value.mode)) return false;
            }
            case NOTE -> { return SignalFittings.voice(SignalFixtures.NOTES).restore(world, pos, value.mode); }
            case JUNCTION -> {
                var part = BlockEntities.get(SignalPart.type, world, x, y, z);
                if (part == null || !part.junction) return false;
                part.closed = value.mode;
            }
            case WIRE -> { return SurfaceWires.shape(world, at, value.mode == 1); }
            case TUBE, FILTER -> {
                var tube = Tube.at(world, pos);
                if (tube == null) return false;
                if (this == FILTER)
                    return TubeInteraction.filter(world, x, y, z, value.item.isEmpty() ? null : new ItemStack(value.item));
                tube.closed = value.mode;
                tube.refresh = tube.retry = 0;
                Tubes.changed(world, pos);
                return true;
            }
            case DISPENSER, PAD -> {
                var device = Controls.at(world, pos);
                if (device == null) return false;
                device.setting = value.mode;
                Controls.save(world, pos);
                return true;
            }
            case RELAY, SENSOR, PLATE, READER, VIBRATION -> {
                var sensor = SignalSensor.at(world, pos);
                if (sensor == null || sensor.connections() != 0) return false;
                if (this == RELAY) {
                    sensor.setting = value.mode & 3;
                    sensor.boost = value.mode >= 4;
                } else {
                    sensor.setting = value.mode;
                    sensor.filter = value.item;
                }
                sensor.reset();
                if (this == READER) SensorContacts.read(world, sensor, pos, Sensors.front(world, pos));
                Sensors.save(world, pos);
                return true;
            }
        }
        BlockEntities.markChanged(world, x, y, z);
        SignalNetwork.of(world).changed(pos);
        return true;
    }
}
