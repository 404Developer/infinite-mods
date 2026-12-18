package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.fluid.FluidValve;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.fluid.FluidValves;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.SpeedController;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Server plugin access to one placed device on behalf of a connected player.
 * Call from the world thread. The endpoint never loads terrain and cannot reattach to a replacement.
 * Measurements do not include inventory stacks, private labels, player identities or radio keys.
 */
public final class WorkshopAccess {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static ResourceType<EntityStore, Observers> observers;

    public enum Device {
        SPEED("Speed_Gauge"),
        STRESS("Stress_Gauge"),
        CONTROLLER("Rotation_Speed_Controller"),
        HANDLE("Valve_Handle"),
        LEVER("Analog_Lever"),
        TIMER("Timer"),
        REPEATER("Pulse_Repeater"),
        EXTENDER("Pulse_Extender"),
        SEQUENCER("Sequenced_Gearshift"),
        OBSERVER("Smart_Observer"),
        LIMIT("Threshold_Switch"),
        VALVE("Fluid_Valve"),
        PUMP("Mechanical_Pump"),
        BOILER("Boiler_Gauge"),
        TANK("Fluid_Tank"),
        VAULT("Item_Vault"),
        SPOUT("Spout"),
        DRAIN("Item_Drain"),
        DEPOT("Depot"),
        EJECTOR("Weighted_Ejector"),
        BASIN("Basin"),
        BURNER("Burner"),
        STOP("Rail_Stop"),
        SIGNAL("Rail_Signal"),
        LINK("Display_Link"),
        BOARD("Display_Board"),
        TUBE("Number_Tube"),
        LAMP("Indicator_Lamp"),
        BELL("Workshop_Bell"),
        WHISTLE("Steam_Whistle"),
        STAND("Control_Stand"),
        RADIO("Wireless_Link"),
        CHAIN("Chain_Conveyor"),
        SHAFT("Shaft"),
        CLUTCH("Clutch"),
        GEARSHIFT("Gearshift"),
        POWERED_LATCH("Powered_Latch"),
        TOGGLE_LATCH("Toggle_Latch");

        public final String block;
        Device(String name) { block = "Kinetic_" + name; }

        @Nullable public static Device of(String id) {
            for (var candidate : values()) if (candidate.block.equals(id)) return candidate;
            return null;
        }
    }

    public record Drive(float rpm, KineticNetworks.Status status, float stress, float capacity,
                        float networkStress, float networkCapacity, int networkSize) {}

    /** Zero and one for booleans. THROUGHPUT is mB in the most recent pressure step. */
    public enum Metric {
        OUTPUT, LEVEL, DELAY_STEPS, INVERTED, QUEUED, TARGET_RPM, ANGLE, LOW, HIGH, POWERED,
        TRAVEL, OPEN, THROUGHPUT, FLIPPED, RELAYING, STEP, FRACTION, OUTPUT_RPM, PACKAGES
    }

    public record Snapshot(Device device, int input, @Nullable Drive drive, Map<Kind, Reading> readings,
                           Map<Metric, Double> metrics) {
        public Snapshot {
            readings = Map.copyOf(readings);
            metrics = Map.copyOf(metrics);
        }
    }

    /** A null previous sample opens a subscription. A null current sample ends one. */
    public record Change(@Nullable Snapshot previous, @Nullable Snapshot current) {}

    public interface Subscription extends AutoCloseable {
        @Override void close();
    }

    private final World world;
    private final int x, y, z;
    private final Device device;
    private final Ref<ChunkStore> machine;
    private final Ref<EntityStore> actor;
    private final UUID user;

    private WorkshopAccess(World world, int x, int y, int z, Device device, Ref<ChunkStore> machine,
                           Ref<EntityStore> actor, UUID user) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.device = device;
        this.machine = machine;
        this.actor = actor;
        this.user = user;
    }

    /** Supply a live, authenticated character's UUID. A protection plugin can veto connection. */
    @Nullable public static WorkshopAccess connect(World world, int x, int y, int z, UUID user) {
        if (world == null || user == null || !world.isInThread() || !KineticSettings.current().machineAccess()) return null;
        long pos = BlockPos.pack(x, y, z);
        if (x != BlockPos.x(pos) || z != BlockPos.z(pos) || y < 0 || y >= 320) return null;
        var block = Blocks.type(world, x, y, z);
        var base = Blocks.withoutState(block);
        if (base == null || Blocks.base(world, x, y, z) != pos) return null;
        var device = Device.of(base.getId());
        if (device == null || !Assemblies.isReady(world, x, y, z)) return null;
        var actor = MachineOwners.player(world, user);
        var machine = BlockModule.getBlockEntity(world, x, y, z);
        if (actor == null || machine == null || !machine.isValid()) return null;
        var endpoint = new WorkshopAccess(world, x, y, z, device, machine, actor, user);
        return endpoint.permitted() ? endpoint : null;
    }

    private boolean current() {
        if (!world.isInThread() || !KineticSettings.current().machineAccess() || !actor.isValid()
                || !machine.isValid() || actor.getStore() != world.getEntityStore().getStore()) return false;
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !user.equals(player.getUuid()) || !actor.equals(player.getReference())
                || actor.getStore().getComponent(actor, DeathComponent.getComponentType()) != null) return false;
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        return block != null && device.block.equals(block.getId()) && machine.equals(BlockModule.getBlockEntity(world, x, y, z))
            && Assemblies.isReady(world, x, y, z);
    }

    private boolean permitted() {
        return current() && MachineOwners.permitUse(world, user, x, y, z, Blocks.type(world, x, y, z)) && current();
    }

    @Nullable public Snapshot read() {
        if (!current()) return null;
        var node = KineticNetworks.of(world).node(x, y, z);
        var drive = node == null ? null : new Drive(node.speed(), node.network().status(), node.stress(), node.capacity(),
            node.network().stress(), node.network().capacity(), node.network().size());
        var readings = new EnumMap<Kind, Reading>(Kind.class);
        for (var kind : Kind.values()) {
            var value = SignalReadings.read(world, x, y, z, kind);
            if (value != null) readings.put(kind, value);
        }
        return new Snapshot(device, SignalInputs.level(world, x, y, z), drive, readings, sample());
    }

    private Map<Metric, Double> sample() {
        var values = new EnumMap<Metric, Double>(Metric.class);
        switch (device) {
            case POWERED_LATCH, TOGGLE_LATCH -> values.put(Metric.OUTPUT, (double) Controls.output(world, x, y, z));
            case LEVER, TIMER, REPEATER, EXTENDER -> {
                values.put(Metric.OUTPUT, (double) Controls.output(world, x, y, z));
                values.put(device == Device.LEVER ? Metric.LEVEL : Metric.DELAY_STEPS,
                    (double) Controls.setting(world, x, y, z));
                if (device != Device.LEVER) values.put(Metric.INVERTED, Controls.inverted(world, x, y, z) ? 1d : 0d);
                if (device == Device.REPEATER) values.put(Metric.QUEUED, Controls.queue(world, x, y, z) ? 1d : 0d);
            }
            case CONTROLLER -> {
                var control = SpeedController.get(world, x, y, z);
                if (control != null) values.put(Metric.TARGET_RPM, (double) control.target());
            }
            case HANDLE -> {
                var handle = ValveHandle.at(world, x, y, z);
                if (handle != null) values.put(Metric.ANGLE, (double) handle.angle());
            }
            case SEQUENCER -> {
                var gear = Sequencer.get(world, x, y, z);
                if (gear != null) {
                    values.put(Metric.STEP, (double) gear.playing() + 1);
                    values.put(Metric.FRACTION, gear.fraction());
                    values.put(Metric.OUTPUT_RPM, (double) gear.output(world, x, y, z));
                }
            }
            case VALVE -> {
                var valve = FluidValve.at(world, x, y, z);
                if (valve != null) {
                    values.put(Metric.TRAVEL, valve.travel());
                    values.put(Metric.OPEN, valve.open() ? 1d : 0d);
                }
            }
            case PUMP -> {
                var pump = MechanicalPump.at(world, x, y, z);
                if (pump != null) {
                    values.put(Metric.THROUGHPUT, (double) pump.throughput());
                    values.put(Metric.FLIPPED, pump.flipped() ? 1d : 0d);
                    values.put(Metric.RELAYING, pump.relaying() ? 1d : 0d);
                }
            }
            case LIMIT -> {
                var sensor = ThresholdSwitch.at(world, x, y, z);
                if (sensor != null) {
                    values.put(Metric.LOW, (double) sensor.low());
                    values.put(Metric.HIGH, (double) sensor.high());
                    values.put(Metric.POWERED, sensor.powered() ? 1d : 0d);
                    values.put(Metric.INVERTED, sensor.inverted() ? 1d : 0d);
                }
            }
            case LINK, BOARD, TUBE, RADIO, LAMP, OBSERVER, STAND, BELL -> {
                var part = Instrument.at(world, x, y, z);
                if (part != null) values.put(Metric.OUTPUT, (double) part.output());
            }
            case CHAIN -> {
                var node = ChainNode.at(world, x, y, z);
                if (node != null) values.put(Metric.PACKAGES, (double) node.loadCount());
            }
            default -> { /* Standard drive, fluid, activity and inventory channels only. */ }
        }
        return values;
    }

    /** The use event must still be allowed when the change is applied, even on a long-lived connection. */
    private boolean writable() {
        return KineticSettings.current().machineControl() && permitted()
            && !KineticNetworks.of(world).isCarried(x, y, z);
    }

    /**
     * Offer one transient sample to a Display Link set to Plugin. Time is in simulation seconds.
     * Empty lettering shows digits. Captions configured on the link still take precedence.
     */
    public boolean publish(long value, String lines, int seconds) {
        if (device != Device.LINK || value < 0 || lines == null || lines.length() > Instrument.MESSAGE_LIMIT
                || seconds < 1 || seconds > 60 || !writable()) return false;
        var link = Instrument.at(world, x, y, z);
        return link != null && link.accept(new Publication(value, lines, seconds));
    }

    /** Only a live endpoint can issue a publication. Never persist this connection in a block or blueprint. */
    public final class Publication {
        public final long value;
        public final String lines;
        private final long until;

        private Publication(long value, String lines, int seconds) {
            this.value = value;
            this.lines = lines;
            until = world.getTick() + (long) Math.max(1, world.getTps()) * seconds;
        }

        public boolean valid(Instrument link) {
            return world.isInThread() && world.getTick() < until && KineticSettings.current().machineControl()
                && current() && Instrument.at(world, x, y, z) == link && !KineticNetworks.of(world).isCarried(x, y, z);
        }
    }

    private boolean edit(ControlNotes type, int... data) {
        return type.valid(data) && writable() && type.apply(world, new Vector3i(x, y, z), data);
    }

    public boolean level(int value) { return device == Device.LEVER && edit(ControlNotes.LEVER, value); }
    public boolean rpm(int value) { return device == Device.CONTROLLER && edit(ControlNotes.CONTROLLER, value); }
    public boolean angle(int degrees) { return device == Device.HANDLE && edit(ControlNotes.HANDLE, degrees); }

    /** The interval is in twentieths of a second. Only the Pulse Repeater accepts queued pulses. */
    public boolean delay(int steps, boolean inverted, boolean queue) {
        var type = switch (device) {
            case TIMER -> ControlNotes.TIMER;
            case REPEATER -> ControlNotes.REPEATER;
            case EXTENDER -> ControlNotes.EXTENDER;
            default -> null;
        };
        return type != null && edit(type, steps, inverted ? 1 : 0, queue ? 1 : 0);
    }

    public record Limits(int low, int high, boolean inverted, Kind measurement, ThresholdSwitch.Unit unit) {}

    @Nullable public Limits limits() {
        if (device != Device.LIMIT || !current()) return null;
        var sensor = ThresholdSwitch.at(world, x, y, z);
        return sensor == null ? null : new Limits(sensor.low(), sensor.high(), sensor.inverted(), sensor.kind(), sensor.unit());
    }

    public boolean limits(Limits next) {
        if (device != Device.LIMIT || next == null || next.measurement == null || next.unit == null) return false;
        if (next.unit != ThresholdSwitch.Unit.PERCENT && next.unit.kind != next.measurement) return false;
        return edit(ControlNotes.THRESHOLD, next.low, next.high, next.inverted ? 1 : 0,
            next.measurement.ordinal(), next.unit.ordinal());
    }

    /** Return all five slots. The playhead is 1-based in a Snapshot, or zero when idle. */
    public List<Sequencer.Step> program() {
        if (device != Device.SEQUENCER || !current()) return List.of();
        var gear = Sequencer.get(world, x, y, z);
        if (gear == null) return List.of();
        var result = new ArrayList<Sequencer.Step>();
        for (int i = 0; i < Sequencer.SIZE; i++) result.add(gear.step(i));
        return List.copyOf(result);
    }

    /** Replace an idle program in full. Clear any unused tail slots. An empty list clears the program. */
    public boolean program(List<Sequencer.Step> steps) {
        if (device != Device.SEQUENCER || steps == null || steps.size() > Sequencer.SIZE) return false;
        int[] data = new int[3 * Sequencer.SIZE];
        boolean ended = false;
        for (int i = 0; i < Sequencer.SIZE; i++) {
            var step = i < steps.size() ? steps.get(i) : new Sequencer.Step(Sequencer.Mode.END);
            if (step == null || ended && step.mode() != Sequencer.Mode.END) return false;
            ended = step.mode() == Sequencer.Mode.END;
            data[3 * i] = step.mode().ordinal();
            data[3 * i + 1] = step.amount();
            data[3 * i + 2] = step.factor();
        }
        return edit(ControlNotes.SEQUENCE, data);
    }

    public enum Action {
        PULSE, STOP, TURN, TURN_BACK, FLIP, REVERSE_FLOW, ROTATE_PIPE,
        NEXT_NOTE, NEXT_REGISTER, NEXT_READING, RING, RESET_COUNTER
    }

    /** One normal control action. Does not consume or synthesize a player's inventory items. */
    public boolean apply(Action action) {
        if (action == null) return false;
        return switch (action) {
            case TURN, TURN_BACK -> device == Device.HANDLE && writable()
                && ValveHandle.turn(world, x, y, z, action == Action.TURN_BACK);
            case PULSE -> device == Device.SEQUENCER && writable() && Sequencer.pulse(world, x, y, z);
            case STOP -> {
                if (device != Device.SEQUENCER || !writable()) yield false;
                var gear = Sequencer.get(world, x, y, z);
                if (gear == null || gear.playing() < 0) yield false;
                Sequencer.stop(world, x, y, z);
                yield true;
            }
            case FLIP -> switch (device) {
                case TOGGLE_LATCH, POWERED_LATCH -> writable() && Controls.flip(world, x, y, z);
                case LAMP, RADIO -> adjust(false, device == Device.LAMP);
                default -> false;
            };
            case REVERSE_FLOW -> device == Device.PUMP && writable() && MechanicalPumps.reverse(world, x, y, z);
            case ROTATE_PIPE -> device == Device.VALVE && writable() && FluidValves.turn(world, x, y, z);
            case NEXT_READING -> switch (device) {
                case BOILER -> writable() && SteamPower.adjust(world, x, y, z, false) != null;
                case LINK, OBSERVER -> adjust(device == Device.OBSERVER, false);
                default -> false;
            };
            case NEXT_NOTE -> device == Device.WHISTLE && writable() && SteamPower.adjust(world, x, y, z, false) != null;
            case NEXT_REGISTER -> device == Device.WHISTLE && writable()
                && SteamPower.changeRegister(world, x, y, z, false) != null;
            case RING -> device == Device.BELL && adjust(false, false);
            case RESET_COUNTER -> device == Device.LINK && adjust(false, true);
        };
    }

    private boolean adjust(boolean crouch, boolean wrench) {
        return writable() && InstrumentUse.adjust(world, x, y, z, crouch, null, wrench) != null;
    }

    /** Subscribe on the world thread. Initial and changed states are coalesced per sampling interval. */
    @Nullable public Subscription watch(Consumer<Change> listener) {
        Objects.requireNonNull(listener);
        if (!current()) return null;
        var active = world.getEntityStore().getStore().getResource(observers).active;
        if (active.size() >= KineticSettings.current().machineWatchLimit()) return null;
        var watch = new Watch(this, listener);
        active.add(watch);
        return watch;
    }

    private static final class Watch implements Subscription {
        final WorkshopAccess endpoint;
        final Consumer<Change> listener;
        Snapshot last;
        volatile boolean closed;
        Watch(WorkshopAccess endpoint, Consumer<Change> listener) {
            this.endpoint = endpoint;
            this.listener = listener;
        }

        @Override public void close() { closed = true; }

        void update() {
            if (closed) return;
            var next = endpoint.read();
            if (next == null) closed = true;
            if (closed || !next.equals(last)) {
                var event = new Change(last, next);
                last = next;
                listener.accept(event);
            }
        }
    }

    public static final class Observers implements Resource<EntityStore> {
        private final List<Watch> active = new ArrayList<>();
        @Override public Observers clone() { return new Observers(); }

        private void sample(World world) {
            if (active.isEmpty() || world.getTick() % KineticSettings.current().machineSampleTicks() != 0) return;
            // Listeners may close other subscriptions or register new ones.
            for (var watch : List.copyOf(active)) {
                try {
                    watch.update();
                } catch (RuntimeException | LinkageError failure) {
                    watch.close();
                    LOG.atWarning().withCause(failure).log("Closed a failing workshop subscription");
                }
            }
            active.removeIf(watch -> watch.closed);
        }
    }

    public static void setup(JavaPlugin plugin) {
        observers = plugin.getEntityStoreRegistry().registerResource(Observers.class, Observers::new);
    }

    public static void start() {
        WorldTicks.register(world -> world.getEntityStore().getStore().getResource(observers).sample(world));
    }
}
