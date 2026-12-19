package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.BlockPresets;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.instruments.Frequency;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.freight.AddressBook;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.Chassis;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.MotionControl;
import com.hytaleinfinite.kinetic.motion.StopMode;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.SpeedController;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import java.util.StringJoiner;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A separate line for each control. Copy only editable settings, never progress, inventory or a signal. */
public enum ControlNotes implements ClipboardBook.Profile {
    LEVER("Analog_Lever"),
    TIMER("Timer"),
    REPEATER("Pulse_Repeater"),
    EXTENDER("Pulse_Extender"),
    CONTROLLER("Rotation_Speed_Controller"),
    HANDLE("Valve_Handle"),
    THRESHOLD("Threshold_Switch"),
    OBSERVER("Smart_Observer"),
    SEQUENCE("Sequenced_Gearshift"),
    MOTOR("Creative_Motor"),
    PRINTER("Blueprint_Printer"),
    MIRROR("Symmetry_Mirror"),
    WIRELESS("Wireless_Link"),
    BEARING("Mechanical_Bearing"),
    CLOCK("Clockwork_Bearing"),
    TABLE("Turntable"),
    LINEAR("Linear_Chassis"),
    RADIAL("Radial_Chassis"),
    PISTON("Mechanical_Piston"),
    STICKY("Sticky_Mechanical_Piston"),
    PULLEY("Rope_Pulley"),
    GANTRY("Gantry_Shaft"),
    CLAMP("Cart_Assembler"),
    ROLLER("Mobile_Roller"),
    PLOUGH("Mobile_Plough"),
    MOBILE_SAW("Mobile_Saw"),
    MOBILE_HAND("Mobile_Deployer");

    private final String block;
    private final String key;

    ControlNotes(String part) {
        block = "Kinetic_" + part;
        key = "WorkshopNote_" + part;
    }

    private boolean head() {
        return this == ROLLER || this == PLOUGH || this == MOBILE_SAW || this == MOBILE_HAND;
    }

    private boolean matches(String id) {
        return block.equals(id) || this == CLAMP
            && ("Kinetic_Standard_Cart_Assembler".equals(id) || "Kinetic_Wide_Cart_Assembler".equals(id));
    }

    @Nullable
    private static ControlNotes at(World world, Vector3i pos) {
        var base = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
        if (base != null) {
            for (var type : values()) {
                if (type.matches(base.getId())) {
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
            case ROLLER, PLOUGH, MOBILE_SAW, MOBILE_HAND -> MobileTool.preset(world, BlockPos.pack(x, y, z));
            case CLAMP -> {
                var rail = Rail.at(world, x, y, z);
                yield rail == null || rail.kind() != Rail.ASSEMBLER ? null : new int[]{rail.program().ordinal(), rail.mode() ? 1 : 0};
            }
            case PISTON, STICKY, PULLEY, GANTRY -> {
                var drive = LinearDrive.at(world, x, y, z);
                yield drive == null ? null : new int[]{drive.stopMode().ordinal()};
            }
            case LINEAR, RADIAL -> {
                var chassis = Chassis.get(world, BlockPos.pack(x, y, z), this == RADIAL);
                yield new int[]{chassis.reach(), chassis.faces().ordinal()};
            }
            case BEARING, CLOCK, TABLE -> {
                var bearing = Bearing.at(world, x, y, z);
                yield bearing == null ? null : bearing.settings();
            }
            case PRINTER, MIRROR -> {
                var station = BlueprintStation.at(world, x, y, z);
                yield station == null ? null : station.settings();
            }
            case WIRELESS -> {
                var link = Instrument.at(world, x, y, z);
                yield link == null ? null : link.frequency().code().chars().toArray();
            }
            case LEVER -> new int[]{Controls.setting(world, x, y, z)};
            case TIMER, REPEATER, EXTENDER -> new int[]{Controls.setting(world, x, y, z),
                Controls.inverted(world, x, y, z) ? 1 : 0, Controls.queue(world, x, y, z) ? 1 : 0};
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
                if (sensor == null) yield null;
                var sample = sensor.example();
                if (sensor.filtered() && sample == null) yield null;
                yield SensorNote.capture(new int[]{sensor.low(), sensor.high(), sensor.inverted() ? 1 : 0,
                    sensor.kind().ordinal(), sensor.unit().ordinal()}, sample);
            }
            case OBSERVER -> {
                var sensor = Instrument.at(world, x, y, z);
                if (sensor == null) yield null;
                var sample = sensor.rule() != null ? sensor.rule().card()
                    : sensor.filter().isEmpty() ? null : new ItemStack(sensor.filter());
                yield SensorNote.capture(new int[]{sensor.mode().ordinal()}, sample);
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

    boolean valid(@Nullable int[] settings) {
        if (settings == null) {
            return false;
        }
        if (head()) return MobileTool.describe(block, settings) != null;
        if (this == CLAMP) {
            return settings.length == 2 && settings[0] >= 0 && settings[0] < CartWorks.Program.values().length
                && (settings[1] == 0 || settings[1] == 1);
        }
        if (this == LINEAR || this == RADIAL) {
            return settings.length == 2 && settings[0] >= 0 && settings[0] <= 64 && settings[1] >= 0
                && settings[1] < (this == RADIAL ? 1 : Chassis.Faces.values().length);
        }
        if (this == BEARING || this == CLOCK || this == TABLE) return Bearing.describe(block, settings) != null;
        if (this == PRINTER || this == MIRROR) return BlueprintStation.validSettings(this == MIRROR, settings);
        if (this == WIRELESS) {
            var channel = Frequency.note(settings);
            return channel != null && channel.available();
        }
        if (this == THRESHOLD) {
            // Earlier presets carry limits alone. Applying one leaves the current filter intact.
            int unit = settings.length >= 5 ? settings[4] : 0;
            return settings.length >= 4 && (settings.length <= 5 || SensorNote.read(settings, 5) != null)
                && unit >= 0 && unit < ThresholdSwitch.Unit.values().length
                && settings[0] >= 0 && settings[0] < settings[1] && settings[1] <= ThresholdSwitch.Unit.values()[unit].limit()
                && (settings[2] == 0 || settings[2] == 1) && settings[3] >= 0 && settings[3] < SignalReadings.Kind.values().length;
        }
        if (this == OBSERVER) {
            return settings.length > 1 && settings[0] >= 0 && settings[0] < Instrument.Mode.PULSES.ordinal()
                && SensorNote.read(settings, 1) != null;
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
        if (this == TIMER || this == REPEATER || this == EXTENDER) {
            return (settings.length == 1 || settings.length == 3 && (settings[1] == 0 || settings[1] == 1)
                && (settings[2] == 0 || this == REPEATER && settings[2] == 1))
                && settings[0] >= 2 && settings[0] <= Controls.MAX_STEPS;
        }
        if (settings.length != 1) {
            return false;
        }
        int value = settings[0];
        return switch (this) {
            case PISTON, STICKY, PULLEY, GANTRY -> value >= 0 && value < StopMode.values().length;
            case LEVER -> value >= 0 && value <= 15;
            case MOTOR, CONTROLLER -> value >= -KineticSource.maxSpeed() && value <= KineticSource.maxSpeed()
                && (this == CONTROLLER || value != 0);
            case HANDLE -> value >= -180 && value <= 180 && value != 0;
            default -> false;
        };
    }

    private static Sequencer.Step step(int[] data, int index) {
        return new Sequencer.Step(Sequencer.Mode.values()[data[index]], data[index + 1], data[index + 2]);
    }

    boolean apply(World world, Vector3i pos, int[] settings) {
        return apply(world, pos, settings, null);
    }

    private boolean apply(World world, Vector3i pos, int[] settings, @Nullable PlayerRef editor) {
        if (at(world, pos) != this || !valid(settings)) return false;
        int x = pos.x, y = pos.y, z = pos.z;
        switch (this) {
            case ROLLER, PLOUGH, MOBILE_SAW, MOBILE_HAND -> {
                return MobileWorkshop.configure(world, BlockPos.pack(x, y, z), settings, editor);
            }
            case CLAMP -> {
                return CartWorks.configure(world, BlockPos.pack(x, y, z), CartWorks.Program.values()[settings[0]], settings[1] != 0);
            }
            case LINEAR, RADIAL -> {
                return Chassis.configure(world, BlockPos.pack(x, y, z),
                    new Chassis.Setting(settings[0], Chassis.Faces.values()[settings[1]], this == RADIAL));
            }
            case PISTON, STICKY, PULLEY, GANTRY -> {
                return MotionControl.configure(world, BlockPos.pack(x, y, z), StopMode.values()[settings[0]]);
            }
            case BEARING, CLOCK, TABLE -> {
                var bearing = Bearing.at(world, x, y, z);
                if (bearing == null || !bearing.configure(block, settings)) return false;
                BlockEntities.markChanged(world, x, y, z);
            }
            case PRINTER, MIRROR -> {
                var station = BlueprintStation.at(world, x, y, z);
                return station != null && station.configure(world, pos, settings);
            }
            case WIRELESS -> {
                return Instruments.tune(world, x, y, z, Frequency.note(settings));
            }
            case LEVER, TIMER, REPEATER, EXTENDER -> {
                Controls.configure(world, x, y, z, settings[0]);
                if (settings.length == 3) Controls.mode(world, x, y, z, settings[1] == 1, settings[2] == 1);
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
                if (settings.length > 5 && !sensor.filter(SensorNote.read(settings, 5).sample())) return false;
                sensor.configure(settings[0], settings[1], settings[2] == 1, SignalReadings.Kind.values()[settings[3]],
                    settings.length == 4 ? ThresholdSwitch.Unit.PERCENT : ThresholdSwitch.Unit.values()[settings[4]]);
                BlockEntities.markChanged(world, x, y, z);
            }
            case OBSERVER -> {
                var sensor = Instrument.at(world, x, y, z);
                if (sensor == null || !sensor.observe(Instrument.Mode.values()[settings[0]], SensorNote.read(settings, 1).sample())) return false;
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

    /** Only the same bounded, editable fields as the clipboard can travel on a drawing. */
    @Nullable public static String drawing(World world, Vector3i pos) {
        var type = at(world, pos);
        if (type == null) {
            var base = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
            var profile = base == null ? null : BlockPresets.forItem(base.getId());
            if (profile == null) return RoutingNotes.drawing(world, pos);
            var note = profile.capture(world, pos);
            return note != null && (note.isEmpty() || profile.valid(note)) ? note : null;
        }
        int[] settings = type.capture(world, pos);
        if (!type.valid(settings)) return "";
        if (type == WIRELESS || type.head()) return new String(settings, 0, settings.length);
        int fields = type == OBSERVER ? 1 : type == THRESHOLD ? 5 : settings.length;
        String options = java.util.Arrays.stream(settings, 0, fields).mapToObj(Integer::toString)
            .collect(java.util.stream.Collectors.joining(","));
        return fields == settings.length ? options : options + "|" + SensorNote.encode(settings, fields);
    }

    private int[] parse(String data) {
        if (data.isEmpty() || data.length() > 16_384) return null;
        int split = this == THRESHOLD || this == OBSERVER ? data.indexOf('|') : -1;
        String fields = split < 0 ? data : data.substring(0, split);
        if (fields.length() > 256) return null;
        if (this == WIRELESS || head()) return data.chars().toArray();
        try {
            int[] options = java.util.Arrays.stream(fields.split(",", -1)).mapToInt(Integer::parseInt).toArray();
            if (this == OBSERVER && options.length != 1 || this == THRESHOLD && options.length > 5) return null;
            if (split < 0) return options;
            if (this == THRESHOLD && options.length != 5) return null;
            return SensorNote.append(options, java.util.Base64.getDecoder().decode(data.substring(split + 1)));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static boolean accepts(String id, String data) {
        for (var kind : values()) if (kind.matches(id)) return kind.valid(kind.parse(data));
        var profile = BlockPresets.forItem(id);
        return profile != null ? profile.valid(data) : RoutingNotes.accepts(id, data);
    }

    public static String orient(String id, String settings, int turns, int axis) {
        var profile = BlockPresets.forItem(id);
        if (profile != null) return settings.isEmpty() ? "" : profile.orient(settings, turns, axis);
        return RoutingNotes.orient(id, settings, turns, axis);
    }

    /** A plan can only configure a freshly paid block of the matching type. */
    public static boolean restore(World world, Vector3i pos, String id, String data) {
        var kind = at(world, pos);
        if (kind == null) {
            var profile = BlockPresets.forItem(id);
            if (profile == null) return RoutingNotes.restore(world, pos, id, data);
            var base = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
            return base != null && id.equals(base.getId()) && profile.valid(data)
                && (data.equals(profile.capture(world, pos)) || profile.apply(world, pos, data));
        }
        if (!kind.matches(id)) return false;
        var values = kind.parse(data);
        return kind.valid(values) && (java.util.Arrays.equals(kind.capture(world, pos), values) || kind.apply(world, pos, values));
    }

    private String value(int[] data) {
        return switch (this) {
            case PRINTER, MIRROR -> data[0] * 90 + "° · " + switch (data[1]) {
                case 1 -> "X";
                case 2 -> "Z";
                case 3 -> "XZ";
                case 4 -> "Spin";
                default -> "Original";
            } + " · " + data[2] + ", " + data[3] + ", " + data[4];
            case ROLLER, PLOUGH, MOBILE_SAW, MOBILE_HAND -> MobileTool.describe(block, data);
            case CLAMP -> CartWorks.Program.values()[data[0]].label() + (data[1] == 1 ? " · Through" : "");
            case LINEAR, RADIAL -> (data[0] == 0 ? "Default reach" : "Reach " + data[0])
                + (this == LINEAR ? " · " + Chassis.Faces.values()[data[1]] : "");
            case PISTON, STICKY, PULLEY, GANTRY -> StopMode.values()[data[0]].label();
            case BEARING, CLOCK, TABLE -> Bearing.describe(block, data);
            case WIRELESS -> Frequency.note(data).label();
            case LEVER -> data[0] + " / 15";
            case TIMER, REPEATER, EXTENDER -> Format.number(data[0] * 50L) + " ms";
            case MOTOR, CONTROLLER -> data[0] + " RPM";
            case HANDLE -> data[0] + "°";
            case THRESHOLD -> data[0] + "–" + data[1] + (data.length == 4 ? "%" : ThresholdSwitch.Unit.values()[data[4]].suffix)
                + " · " + SignalReadings.Kind.values()[data[3]]
                + (data[2] == 1 ? " · Inverted" : "")
                + (data.length > 5 ? " · " + SensorNote.read(data, 5).label() : "");
            case OBSERVER -> Instrument.Mode.values()[data[0]] + " · " + SensorNote.read(data, 1).label();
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
    }

    private Message summary(int[] data) {
        return Message.join(Message.translation("kinetic.items." + block + ".name"), Message.raw(" · " + value(data)));
    }

    @Nullable
    int[] note(ItemStack clipboard) {
        try {
            int[] values = clipboard.getFromMetadataOrNull(key, Codec.INT_ARRAY);
            return valid(values) ? values : null;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    @Override public String line(ItemStack clipboard) {
        int[] values = note(clipboard);
        return values == null ? "" : block.substring("Kinetic_".length()).replace('_', ' ') + " · " + value(values);
    }

    @Override public ItemStack forget(ItemStack clipboard) {
        return ClipboardBook.describe(clipboard.withMetadata(key, Codec.INT_ARRAY, new int[0]));
    }

    @Override public ItemStack transfer(ItemStack source, ItemStack target) {
        int[] values = note(source);
        return values == null ? target : target.withMetadata(key, Codec.INT_ARRAY, values);
    }

    @Nullable
    public static ItemStack copy(World world, Vector3i at, ItemStack clipboard) {
        if (!world.isInThread() || !WorkshopKit.CLIPBOARD.equals(clipboard.getItemId())) {
            return null;
        }
        var type = at(world, at);
        if (type == null) {
            var route = RoutingNotes.at(world, at);
            if (route != null) return route.copy(world, at, clipboard);
            return AddressNote.copy(clipboard, AddressBook.readable(world, at.x, at.y, at.z, null));
        }
        var record = type.capture(world, at);
        if (!type.valid(record)) {
            return null;
        }
        var written = clipboard.withMetadata(type.key, Codec.INT_ARRAY, record);
        if (type == PRINTER || type == MIRROR) {
            var station = BlueprintStation.at(world, at.x, at.y, at.z);
            if (station != null) written = ClipboardBook.requirements(written, station);
        }
        return ClipboardBook.describe(written);
    }

    /** Prefer a dedicated preset. Share only a compatible value when the target has none of its own. */
    @Nullable
    private int[] forTarget(ItemStack board) {
        var exact = note(board);
        if (exact != null) return exact;
        // A damaged preset must never silently select a different saved setting.
        if (board.getMetadata() != null && board.getMetadata().containsKey(key)) {
            try {
                var raw = board.getFromMetadataOrNull(key, Codec.INT_ARRAY);
                if (raw == null || raw.length != 0) return null;
            } catch (RuntimeException unreadable) {
                return null;
            }
        }
        if (this == PISTON || this == STICKY || this == PULLEY || this == GANTRY) {
            for (var source : new ControlNotes[]{PISTON, STICKY, PULLEY, GANTRY}) {
                var data = source.note(board);
                if (data != null) return data;
            }
        }
        if (this == MOTOR || this == CONTROLLER) {
            int[] speed = (this == MOTOR ? CONTROLLER : MOTOR).note(board);
            return valid(speed) ? speed : null;
        }
        if (this == TIMER || this == REPEATER || this == EXTENDER) {
            for (var source : new ControlNotes[]{TIMER, REPEATER, EXTENDER}) {
                var data = source.note(board);
                if (data == null) continue;
                // Repeater queuing has no equivalent on timers or extenders.
                if (this != REPEATER && data.length == 3) data = new int[]{data[0], data[1], 0};
                if (valid(data)) return data;
            }
        }
        return null;
    }

    public static boolean paste(World world, Vector3i at, ItemStack clipboard) {
        return paste(world, at, clipboard, null);
    }

    public static boolean paste(World world, Vector3i at, ItemStack clipboard, @Nullable PlayerRef player) {
        if (!world.isInThread() || !WorkshopKit.CLIPBOARD.equals(clipboard.getItemId())) {
            return false;
        }
        var type = at(world, at);
        if (type == null) {
            var route = RoutingNotes.at(world, at);
            if (route != null) return route.apply(world, at, clipboard, player);
            return AddressBook.apply(world, at.x, at.y, at.z, null, AddressNote.selected(clipboard));
        }
        int[] data = type.forTarget(clipboard);
        return data != null && type.apply(world, at, data, player);
    }

    static boolean use(WorkshopUse.Hand hand, Vector3i target, boolean primary) {
        var context = hand.context();
        if (context != null) {
            var block = Blocks.type(hand.world(), target.x, target.y, target.z);
            var buffer = context.getCommandBuffer();
            if (block == null || buffer == null) return false;
            var event = new UseBlockEvent.Pre(hand.world().getChunkStore(), InteractionType.Use, context, new Vector3i(target), block);
            buffer.invoke(context.getEntity(), event);
            if (event.isCancelled() || !target.equals(event.getTargetBlock()) || !hand.holding()
                || block != Blocks.type(hand.world(), target.x, target.y, target.z)) return hand.fail("blocked");
        }
        var type = at(hand.world(), target);
        var route = type == null ? RoutingNotes.at(hand.world(), target) : null;
        if (type == null && route == null) {
            var reader = hand.player().getUuid();
            if (primary) {
                String name = AddressNote.selected(hand.item());
                if (name.isEmpty()) return hand.fail("missing");
                if (!AddressBook.apply(hand.world(), target.x, target.y, target.z, reader, name)) return hand.fail("busy");
                hand.player().sendMessage(Message.translation("kinetic.workshop.pasted").param("settings", name));
                hand.feedback(target, "Clipboard", "Mark", .85);
                return true;
            }
            if (hand.crouch()) return PostedClipboard.post(hand, target);
            var address = AddressBook.readable(hand.world(), target.x, target.y, target.z, reader);
            if (address.isEmpty()) return ClipboardPage.open(hand);
            var updated = AddressNote.copy(hand.item(), address);
            if (updated == null) return false;
            if (updated.equals(hand.item())) return ClipboardPage.open(hand);
            if (!hand.replace(updated)) return false;
            hand.player().sendMessage(Message.translation("kinetic.workshop.recorded").param("address", address));
            hand.feedback(target, "Clipboard", "Mark", .85);
            return true;
        }
        var board = hand.item();
        boolean apply = primary || hand.crouch();
        if (apply) {
            if (type != null ? type.forTarget(board) == null : route.saved(board) == null) {
                return hand.fail("missing");
            }
            if (!paste(hand.world(), target, board, hand.player())) {
                return hand.fail("busy");
            }
        } else {
            board = copy(hand.world(), target, board);
            if (board == null || !hand.replace(board)) {
                return false;
            }
        }
        hand.player().sendMessage(Message.translation(apply ? "kinetic.workshop.pasted" : "kinetic.workshop.copied")
            .param("settings", type == null ? Message.raw(route.line(board)) : type.summary(type.forTarget(board))));
        hand.feedback(target, "Clipboard", "Mark", .85);
        return true;
    }
}
