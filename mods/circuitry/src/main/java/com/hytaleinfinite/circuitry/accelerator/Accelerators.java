package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Server integration for player-built field paths and their research stations. */
public final class Accelerators {
    public static final String ID = "Circuitry_Field_Accelerator";
    public static final String CHANNEL = "Circuitry_Field_Channel";
    public static final String BEND = "Circuitry_Field_Bend";
    public static final String DETECTOR = "Circuitry_Field_Detector";
    public static final String RESEARCH = "Circuitry_Quantum_Research";
    public static final String MOTOR = "Circuitry_Linear_Motor";
    public static final String ABSORBER = "Circuitry_Tachyon_Absorber";
    public static final String RIFT = "Circuitry_Field_Rift";

    private static ComponentType<ChunkStore, Accelerator> driver;
    private static ComponentType<ChunkStore, QuantumResearch> lab;
    private static ComponentType<ChunkStore, FieldDetector> sensor;
    private static ComponentType<ChunkStore, FieldPower> power;
    private static ComponentType<ChunkStore, FieldRift> rift;
    static FieldLights lights;

    private Accelerators() {}

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        driver = registry.registerComponent(Accelerator.class, Accelerator.ID, Accelerator.CODEC);
        lab = registry.registerComponent(QuantumResearch.class, QuantumResearch.ID, QuantumResearch.CODEC);
        sensor = registry.registerComponent(FieldDetector.class, FieldDetector.ID, FieldDetector.CODEC);
        power = registry.registerComponent(FieldPower.class, FieldPower.ID, FieldPower.CODEC);
        rift = registry.registerComponent(FieldRift.class, FieldRift.ID, FieldRift.CODEC);
        RiftPermit.setup(plugin);
        RiftTransit.setup(plugin);
        EnergyLookup.registerComponent(power);
        SignalInputs.register(CHANNEL, (world, x, y, z, previous, level) -> {
            if (level <= 0) return;
            var gate = trackAt(world, x, y, z);
            if (gate != null && gate.straighten()) BlockEntities.markChanged(world, x, y, z);
        });
        SignalInputs.register(RIFT);
        register(ID, driver);
        register(RESEARCH, lab);
        Inspector.register(Accelerators::inspect);
        SignalReadings.register(DETECTOR, (world, x, y, z, kind) -> {
            if (kind != SignalReadings.Kind.PROGRESS) return null;
            var meter = detector(world, x, y, z);
            if (meter == null) return null;
            int speed = meter.measuredSpeed();
            return new SignalReadings.Reading(kind, speed, 15_001, FieldDetector.strength(speed));
        }, SignalReadings.Kind.PROGRESS);
        SignalOutputs.register(DETECTOR, (world, x, y, z) -> {
            var meter = detector(world, x, y, z);
            Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
            return new SignalOutputs.Output(meter == null ? 0 : meter.level(), front);
        });
        WrenchInteraction.register(Accelerators::wrenchRift);
        WrenchInteraction.registerMenu(Accelerators::wrenchPulls);
        WrenchInteraction.register((world, buffer, player, block) -> {
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (ref != null && CHANNEL.equals(idAt(world, block.x, block.y, block.z))) {
                var track = cycleChannel(world, block.x, block.y, block.z);
                if (track == null) return false;
                ref.sendMessage(Message.translation(channelSetting(track)));
                return true;
            }
            var meter = ref == null ? null : cycleDetector(world, block.x, block.y, block.z);
            if (meter == null) {
                return false;
            }
            ref.sendMessage(Message.translation("circuitry.accelerator." + meter.modeName().toLowerCase(Locale.ROOT)));
            return true;
        });
    }

    /** Queue outside entity iteration so the native Use event can be consulted safely. */
    public static boolean wrenchRift(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        return wrenchRift(world, buffer, player, block, false);
    }

    public static boolean wrenchPulls(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        return wrenchRift(world, buffer, player, block, true);
    }

    private static boolean wrenchRift(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player,
                                      Vector3i block, boolean pulls) {
        if (!RIFT.equals(idAt(world, block.x, block.y, block.z))) return false;
        var ref = buffer.getComponent(player, PlayerRef.getComponentType());
        long pos = BlockPos.pack(block.x, block.y, block.z);
        var gate = rift(world, pos);
        var bar = buffer.getComponent(player, InventoryComponent.Hotbar.getComponentType());
        if (ref == null || gate == null || bar == null || bar.getActiveSlot() < 0) return false;
        short slot = bar.getActiveSlot();
        var tool = bar.getInventory().getItemStack(slot);
        if (ItemStack.isEmpty(tool) || !WrenchInteraction.ID.equals(tool.getItemId())) return false;
        boolean hole = gate.collapsed(), local = gate.local(), extended = gate.extended();
        if (pulls && !hole) return false;
        boolean unattended = gate.unattended(world, pos);
        var movement = buffer.getComponent(player, MovementStatesComponent.getComponentType());
        boolean arm = hole && movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
        boolean armed = gate.armed(world, pos);
        world.execute(() -> {
            if (gate.collapsed() != hole || local != gate.local() || extended != gate.extended()
                    || armed != gate.armed(world, pos) || hole && arm != crouching(player)
                    || unattended != gate.unattended(world, pos)
                    || !player.equals(FieldImpact.actor(world, ref.getUuid()))
                    || player.getStore().getComponent(player, InventoryComponent.Hotbar.getComponentType()) != bar
                    || slot != bar.getActiveSlot() || !tool.equals(bar.getInventory().getItemStack(slot))) return;
            if (pulls) {
                ref.sendMessage(Message.translation("circuitry.accelerator." + gate.changePulls(world, pos, ref.getUuid())));
                return;
            }
            if (arm) {
                ref.sendMessage(Message.translation("circuitry.accelerator." + gate.changeContact(world, pos, ref.getUuid())));
                return;
            }
            boolean changed = hole ? gate.changeReach(world, pos, ref.getUuid()) : gate.changeRoute(world, pos, ref.getUuid());
            String feedback = hole ? (!changed ? "pauseHole" : gate.extended() ? "wideHole" : "normalHole")
                : (!changed ? "pauseGate" : gate.local() ? "localGate" : "realmGate");
            ref.sendMessage(Message.translation("circuitry.accelerator." + feedback));
            if (changed && unattended) ref.sendMessage(Message.translation("circuitry.accelerator.pullsOff"));
            if (armed) ref.sendMessage(Message.translation("circuitry.accelerator.contactOn"));
        });
        return true;
    }

    static boolean crouching(@Nullable Ref<EntityStore> ref) {
        if (ref == null || !ref.isValid()) return false;
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        return motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
    }

    private static <T extends FieldDevice> void register(String id, ComponentType<ChunkStore, T> type) {
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        SignalInputs.register(id);
        SignalReadings.register(id, (world, x, y, z, kind) -> {
            var device = BlockEntities.get(type, world, x, y, z);
            if (device == null) {
                return null;
            }
            return switch (kind) {
                case ACTIVITY -> new SignalReadings.Reading(kind, device.working() ? 1 : 0, 1);
                case ITEMS -> SignalReadings.inventory(device.output());
                default -> null;
            };
        });
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new KeepEnergy<>(driver, ID, Accelerator::setEnergy) {});
        registry.registerSystem(new KeepEnergy<>(lab, RESEARCH, QuantumResearch::setEnergy) {});
        registry.registerSystem(new KeepEnergy<>(power, Set.of(MOTOR, ABSORBER), FieldPower::setEnergy) {});
        registry.registerSystem(new ScatterOnBreak<>(driver, Accelerator::contents) {});
        registry.registerSystem(new ScatterOnBreak<>(lab, QuantumResearch::contents) {});
        var loops = new BlockTracker(driver) {};
        var stations = new BlockTracker(lab) {};
        var supplies = new BlockTracker(power) {};
        var portals = new BlockTracker(rift) {};
        lights = new FieldLights(sensor);
        registry.registerSystem(loops);
        registry.registerSystem(stations);
        registry.registerSystem(supplies);
        registry.registerSystem(portals);
        registry.registerSystem(lights);
        WorldTicks.register(world -> {
            RiftTransit.returns(world);
            lights.tick(world);
            var shots = new ArrayList<Accelerator>();
            for (long pos : loops.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var accelerator = at(world, x, y, z);
                if (accelerator == null) {
                    continue;
                }
                if (accelerator.tick(world, pos, SignalInputs.level(world, x, y, z) > 0)) {
                    BlockEntities.markChanged(world, x, y, z);
                }
                if (accelerator.enabled() && accelerator.injector() && accelerator.inFlight()) shots.add(accelerator);
                String state = !accelerator.enabled() ? Blocks.DEFAULT_STATE : !accelerator.aligned() ? "Fault"
                    : accelerator.working() ? "Working" : "Ready";
                Blocks.setState(world, x, y, z, state);
            }
            if (!shots.isEmpty()) BeamPhysics.advance(world, shots);
            for (long pos : supplies.positions(world)) {
                var device = power(world, pos);
                if (device != null) device.tick(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
            for (long pos : portals.positions(world)) {
                var gate = rift(world, pos);
                if (gate != null) gate.tick(world, pos, portals);
            }
            for (long pos : stations.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var station = research(world, x, y, z);
                if (station == null) {
                    continue;
                }
                String idle = Assemblies.idleState(world, x, y, z);
                float quality = idle == null ? 0 : Cores.quality(world, x, y, z);
                if (station.tick(world.getTps(), quality, SignalInputs.level(world, x, y, z) > 0)) {
                    BlockEntities.markChanged(world, x, y, z);
                }
                if (idle != null) {
                    Blocks.setState(world, x, y, z, station.working() ? "Working" : idle);
                }
            }
        });
    }

    static boolean track(String id) {
        return CHANNEL.equals(id) || BEND.equals(id) || DETECTOR.equals(id);
    }

    private static String idAt(World world, int x, int y, int z) {
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        return base == null ? "" : base.getId();
    }

    static String idAt(World world, long pos) {
        return idAt(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    @Nullable public static FieldPower power(World world, long pos) {
        return BlockEntities.get(power, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    @Nullable public static FieldRift rift(World world, long pos) {
        return BlockEntities.get(rift, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static int steering(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        String state = Blocks.state(world, x, y, z);
        int turn = state.startsWith("Left") ? -1 : state.startsWith("Right") ? 1 : 0;
        return turn == 0 || SignalInputs.level(world, x, y, z) > 0 ? 0 : turn;
    }

    public static String channelSetting(FieldDetector track) {
        return "circuitry.accelerator." + (track.turn() == 0 ? "straight" : track.turn() < 0 ? "left" : "right");
    }

    @Nullable public static FieldDetector channel(World world, int x, int y, int z) {
        return CHANNEL.equals(idAt(world, x, y, z)) ? trackAt(world, x, y, z) : null;
    }

    @Nullable public static FieldDetector cycleChannel(World world, int x, int y, int z) {
        var track = channel(world, x, y, z);
        if (track != null) {
            track.steer();
            if (SignalInputs.level(world, x, y, z) > 0) track.straighten();
            Blocks.setState(world, x, y, z, track.idle());
            BlockEntities.markChanged(world, x, y, z);
        }
        return track;
    }

    @Nullable public static Accelerator at(World world, int x, int y, int z) {
        return driver != null && ID.equals(idAt(world, x, y, z)) ? BlockEntities.get(driver, world, x, y, z) : null;
    }

    @Nullable public static QuantumResearch research(World world, int x, int y, int z) {
        long pos = Blocks.base(world, x, y, z);
        x = BlockPos.x(pos);
        y = BlockPos.y(pos);
        z = BlockPos.z(pos);
        return lab != null && RESEARCH.equals(idAt(world, x, y, z)) ? BlockEntities.get(lab, world, x, y, z) : null;
    }

    @Nullable static FieldDetector trackAt(World world, int x, int y, int z) {
        return sensor != null && track(idAt(world, x, y, z)) ? BlockEntities.get(sensor, world, x, y, z) : null;
    }

    @Nullable public static FieldDetector detector(World world, int x, int y, int z) {
        return sensor != null && DETECTOR.equals(idAt(world, x, y, z)) ? BlockEntities.get(sensor, world, x, y, z) : null;
    }

    @Nullable public static FieldDetector cycleDetector(World world, int x, int y, int z) {
        var meter = detector(world, x, y, z);
        if (meter != null) {
            meter.cycle();
            BlockEntities.markChanged(world, x, y, z);
        }
        return meter;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        String id = idAt(world, x, y, z);
        long pos = BlockPos.pack(x, y, z);
        if (MOTOR.equals(id) || ABSORBER.equals(id)) {
            var supply = power(world, pos);
            if (supply != null) {
                lines.add(supply.getAmount() + " / " + supply.getCapacity() + " E");
                lines.add(supply.absorber() ? "Receives tachyons · power exits at the back"
                    : "Pass through for +1 block/s · fit below to charge a launch");
                if (!supply.absorber()) lines.add("Wrench a face to allow energy out");
            }
            return;
        }
        if (RIFT.equals(id)) {
            var gate = rift(world, pos);
            if (gate != null) gate.inspect(world, pos, lines);
            return;
        }
        if (track(id)) {
            if (CHANNEL.equals(id)) {
                int turn = steering(world, pos);
                var channel = trackAt(world, x, y, z);
                if (channel != null && channel.switched()) lines.add("Return shots · straight and angled branches accepted");
                if (turn != 0) {
                    lines.add("Field sockets · 45° " + (turn < 0 ? "left" : "right") + " · signal to straighten");
                    return;
                }
            }
            var gate = new FieldLoop.Gate(0, id, Blocks.rotation(world, x, y, z));
            Direction from = gate.local(-1, 0);
            lines.add("Field sockets · " + from + " and " + gate.exit(from));
            var meter = detector(world, x, y, z);
            if (meter != null) {
                meter.inspect(lines);
            }
            return;
        }
        FieldDevice machine = ID.equals(id) ? at(world, x, y, z) : RESEARCH.equals(id) ? research(world, x, y, z) : null;
        if (machine == null) {
            return;
        }
        lines.add("F · " + machine.recipeName() + " · " + machine.statusText());
        if (machine instanceof Accelerator beam && beam.injector()) {
            lines.add(beam.ingredients() + " → " + beam.product() + " · " + beam.threshold() + " blocks/s");
            lines.add(beam.alignment());
            var flight = beam.flight();
            lines.add(flight.gap() + " · " + flight.turn());
            if (flight.position() != null) lines.add(flight.stage() + " at " + BlockPos.toString(flight.position())
                + " · " + flight.speed() + " blocks/s");
            if (beam.bore()) lines.add(beam.repeating() ? "Repeating · a signal holds the next launch" : "Single shot · stop to enable Repeat");
            lines.add(machine.itemFaces().all() ? "All faces · feed one item or collect · clear the exit path"
                : "Feed one item above · collect below · clear the exit path");
            return;
        }
        lines.add(machine.ingredients() + " → " + machine.product() + " · "
            + Format.number((float) machine.costPerTick(world.getTps())) + " E/t");
        if (machine instanceof Accelerator ring) {
            lines.add(ring.alignment() + " · " + ring.detectors() + " detectors");
            lines.add(ring.aligned()
                ? ring.charge() + "% · " + ring.laps() + "/" + ring.goal() + " laps · "
                    + (ring.working() ? ring.speed() : 0) + " blocks/s"
                : "Join both sides in one flat loop of " + ring.minLength() + "–128 blocks with "
                    + ring.minDetectors() + (ring.minDetectors() == 1 ? " detector" : " detectors"));
        } else if (machine instanceof QuantumResearch station) {
            lines.add("Tier " + station.tier() + " · " + station.unlockText());
        }
        lines.add(machine.itemFaces().all() ? "Feed and collect on all faces · signal pauses work"
            : "Feed above · collect below · signal pauses work");
    }

    public record Part(int dx, int dz, String id, RotationTuple rotation) {}

    /** A rectangular starter layout with the driver at the front centre and both readers facing outwards. */
    public static List<Part> ring(int radiusX, int depth) {
        if (radiusX < 1 || depth < 2 || 4L * radiusX + 2L * depth > FieldLoop.LIMIT) {
            throw new IllegalArgumentException("Use a 3 × 3 or larger ring of at most 128 blocks");
        }
        List<Part> parts = new ArrayList<>();
        parts.add(new Part(0, 0, ID, RotationTuple.NONE));
        for (int dx = 1 - radiusX; dx < radiusX; dx++) {
            if (dx != 0) {
                parts.add(new Part(dx, 0, CHANNEL, RotationTuple.NONE));
            }
            parts.add(new Part(dx, -depth, CHANNEL, RotationTuple.NONE));
        }
        for (int side : new int[] {-1, 1}) {
            Direction outside = side < 0 ? Direction.WEST : Direction.EAST;
            for (int dz = -depth; dz <= 0; dz++) {
                if (dz == -depth || dz == 0) {
                    Direction along = dz == 0 ? Direction.NORTH : Direction.SOUTH;
                    parts.add(new Part(radiusX * side, dz, BEND, rotation(outside.opposite(), along)));
                } else {
                    String part = dz == -(depth / 2) ? DETECTOR : CHANNEL;
                    parts.add(new Part(radiusX * side, dz, part, rotation(outside, null)));
                }
            }
        }
        return List.copyOf(parts);
    }

    private static RotationTuple rotation(Direction direction, @Nullable Direction other) {
        for (var rotation : RotationTuple.VALUES) {
            var bend = new FieldLoop.Gate(0, BEND, rotation);
            if (bend.upright() && (other == null ? bend.local(0, 1) == direction : bend.exit(direction) == other)) {
                return rotation;
            }
        }
        throw new IllegalStateException("Missing field track orientation");
    }
}
