package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.SpeedController;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import java.util.StringJoiner;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A separate line for each control. Copy only editable settings, never progress, inventory or a signal. */
public enum ControlNotes {
    LEVER("Analog_Lever"),
    TIMER("Timer"),
    REPEATER("Pulse_Repeater"),
    EXTENDER("Pulse_Extender"),
    CONTROLLER("Rotation_Speed_Controller"),
    HANDLE("Valve_Handle"),
    THRESHOLD("Threshold_Switch"),
    SEQUENCE("Sequenced_Gearshift"),
    MOTOR("Creative_Motor");

    private final String block;
    private final String key;

    ControlNotes(String part) {
        block = "Kinetic_" + part;
        key = "WorkshopNote_" + part;
    }

    @Nullable
    private static ControlNotes at(World world, Vector3i pos) {
        var base = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
        if (base != null) {
            for (var type : values()) {
                if (type.block.equals(base.getId())) {
                    return type;
                }
            }
        }
        return null;
    }

    @Nullable
    private int[] capture(World world, Vector3i pos) {
        int x = pos.x, y = pos.y, z = pos.z;
        return switch (this) {
            case LEVER, TIMER, REPEATER, EXTENDER -> new int[]{Controls.setting(world, x, y, z)};
            case MOTOR -> {
                Float speed = KineticSource.get(world, x, y, z);
                yield speed == null ? null : new int[]{Math.round(speed)};
            }
            case CONTROLLER -> {
                var control = SpeedController.get(world, x, y, z);
                yield control == null ? null : new int[]{control.target()};
            }
            case HANDLE -> {
                var handle = ValveHandle.at(world, x, y, z);
                yield handle == null ? null : new int[]{handle.angle()};
            }
            case THRESHOLD -> {
                var sensor = ThresholdSwitch.at(world, x, y, z);
                yield sensor == null ? null : new int[]{sensor.low(), sensor.high(), sensor.inverted() ? 1 : 0, sensor.kind().ordinal()};
            }
            case SEQUENCE -> {
                var gear = Sequencer.get(world, x, y, z);
                if (gear == null) {
                    yield null;
                }
                int[] program = new int[3 * Sequencer.SIZE];
                for (int i = 0; i < Sequencer.SIZE; i++) {
                    var step = gear.step(i);
                    program[3 * i] = step.mode().ordinal();
                    program[3 * i + 1] = step.amount();
                    program[3 * i + 2] = step.factor();
                }
                yield program;
            }
        };
    }

    private boolean valid(@Nullable int[] settings) {
        if (settings == null) {
            return false;
        }
        if (this == THRESHOLD) {
            return settings.length == 4 && settings[0] >= 0 && settings[0] < settings[1] && settings[1] <= 100
                && (settings[2] == 0 || settings[2] == 1) && settings[3] >= 0 && settings[3] < SignalReadings.Kind.values().length;
        }
        if (this == SEQUENCE) {
            if (settings.length != 3 * Sequencer.SIZE) {
                return false;
            }
            for (int i = 0; i < settings.length; i += 3) {
                if (settings[i] < 0 || settings[i] >= Sequencer.Mode.values().length) {
                    return false;
                }
                var step = step(settings, i);
                if (settings[i + 1] != step.amount() || settings[i + 2] != step.factor()) {
                    return false;
                }
            }
            return true;
        }
        if (settings.length != 1) {
            return false;
        }
        int value = settings[0];
        return switch (this) {
            case LEVER -> value >= 0 && value <= 15;
            case TIMER -> value >= 4 && value <= 1200;
            case REPEATER, EXTENDER -> value >= 2 && value <= 1200;
            case MOTOR, CONTROLLER -> value >= -KineticSource.MAX_SPEED && value <= KineticSource.MAX_SPEED
                && (this == CONTROLLER || value != 0);
            case HANDLE -> value >= -180 && value <= 180 && value != 0;
            default -> false;
        };
    }

    private static Sequencer.Step step(int[] data, int index) {
        return new Sequencer.Step(Sequencer.Mode.values()[data[index]], data[index + 1], data[index + 2]);
    }

    private boolean apply(World world, Vector3i pos, int[] settings) {
        int x = pos.x, y = pos.y, z = pos.z;
        switch (this) {
            case LEVER, TIMER, REPEATER, EXTENDER -> {
                Controls.configure(world, x, y, z, settings[0]);
                return Controls.setting(world, x, y, z) == settings[0];
            }
            case MOTOR -> {
                return KineticSource.get(world, x, y, z) != null && KineticSource.set(world, x, y, z, settings[0]);
            }
            case CONTROLLER -> {
                return SpeedController.set(world, x, y, z, settings[0]);
            }
            case HANDLE -> {
                return ValveHandle.configure(world, x, y, z, settings[0]);
            }
            case THRESHOLD -> {
                var sensor = ThresholdSwitch.at(world, x, y, z);
                if (sensor == null) {
                    return false;
                }
                sensor.configure(settings[0], settings[1], settings[2] == 1, SignalReadings.Kind.values()[settings[3]]);
                BlockEntities.markChanged(world, x, y, z);
            }
            case SEQUENCE -> {
                // Preflight the entire program and the playhead before changing the first step.
                var gear = Sequencer.get(world, x, y, z);
                if (gear == null || gear.playing() >= 0) {
                    return false;
                }
                for (int i = 0; i < Sequencer.SIZE; i++) {
                    Sequencer.set(world, x, y, z, i, step(settings, i * 3));
                }
            }
        }
        return true;
    }

    private Message summary(int[] data) {
        String value = switch (this) {
            case LEVER -> data[0] + " / 15";
            case TIMER, REPEATER, EXTENDER -> Format.number(data[0] * 50L) + " ms";
            case MOTOR, CONTROLLER -> data[0] + " RPM";
            case HANDLE -> data[0] + "°";
            case THRESHOLD -> data[0] + "–" + data[1] + "% · " + SignalReadings.Kind.values()[data[3]]
                + (data[2] == 1 ? " · Inverted" : "");
            case SEQUENCE -> {
                var labels = new StringJoiner(" → ");
                for (int i = 0; i < data.length; i += 3) {
                    var instruction = step(data, i);
                    labels.add(instruction.mode().label + (instruction.amount() == 0 ? "" : " " + instruction.amount()));
                    if (instruction.mode() == Sequencer.Mode.END) {
                        break;
                    }
                }
                yield labels.toString();
            }
        };
        return Message.join(Message.translation("kinetic.items." + block + ".name"), Message.raw(" · " + value));
    }

    @Nullable
    private int[] note(ItemStack clipboard) {
        int[] values = clipboard.getFromMetadataOrNull(key, Codec.INT_ARRAY);
        return valid(values) ? values : null;
    }

    @Nullable
    public static ItemStack copy(World world, Vector3i at, ItemStack clipboard) {
        if (!world.isInThread() || !WorkshopKit.CLIPBOARD.equals(clipboard.getItemId())) {
            return null;
        }
        var type = at(world, at);
        var record = type == null ? null : type.capture(world, at);
        if (type == null || !type.valid(record)) {
            return null;
        }
        var written = clipboard.withMetadata(type.key, Codec.INT_ARRAY, record);
        var description = type.summary(record);
        for (var other : values()) {
            if (other != type) {
                int[] also = other.note(written);
                if (also != null) {
                    description = Message.join(description, Message.raw("\n"), other.summary(also));
                }
            }
        }
        return Headgear.describe(written, description);
    }

    public static boolean paste(World world, Vector3i at, ItemStack clipboard) {
        if (!world.isInThread() || !WorkshopKit.CLIPBOARD.equals(clipboard.getItemId())) {
            return false;
        }
        var type = at(world, at);
        int[] data = type == null ? null : type.note(clipboard);
        return data != null && type.apply(world, at, data);
    }

    static boolean use(WorkshopUse.Hand hand, Vector3i target) {
        var type = at(hand.world(), target);
        if (type == null) {
            return hand.fail("control");
        }
        var board = hand.item();
        if (hand.crouch()) {
            if (type.note(board) == null) {
                return hand.fail("missing");
            }
            if (!paste(hand.world(), target, board)) {
                return hand.fail("busy");
            }
        } else {
            board = copy(hand.world(), target, board);
            if (board == null || !hand.replace(board)) {
                return false;
            }
        }
        hand.player().sendMessage(Message.translation(hand.crouch() ? "kinetic.workshop.pasted" : "kinetic.workshop.copied")
            .param("settings", type.summary(type.note(board))));
        hand.feedback(target, "Clipboard", "Mark", .85);
        return true;
    }
}
