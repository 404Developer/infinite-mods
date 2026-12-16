package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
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
import javax.annotation.Nullable;

/** Server integration for player-built field paths and their research stations. */
public final class Accelerators {
    public static final String ID = "Circuitry_Field_Accelerator";
    public static final String CHANNEL = "Circuitry_Field_Channel";
    public static final String BEND = "Circuitry_Field_Bend";
    public static final String DETECTOR = "Circuitry_Field_Detector";
    public static final String RESEARCH = "Circuitry_Quantum_Research";

    private static ComponentType<ChunkStore, Accelerator> driver;
    private static ComponentType<ChunkStore, QuantumResearch> lab;
    private static ComponentType<ChunkStore, FieldDetector> sensor;
    static FieldLights lights;

    private Accelerators() {}

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        driver = registry.registerComponent(Accelerator.class, Accelerator.ID, Accelerator.CODEC);
        lab = registry.registerComponent(QuantumResearch.class, QuantumResearch.ID, QuantumResearch.CODEC);
        sensor = registry.registerComponent(FieldDetector.class, FieldDetector.ID, FieldDetector.CODEC);
        register(ID, driver);
        register(RESEARCH, lab);
        Inspector.register(Accelerators::inspect);
        SignalOutputs.register(DETECTOR, (world, x, y, z) -> {
            var meter = detector(world, x, y, z);
            Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
            return new SignalOutputs.Output(meter == null ? 0 : meter.level(), front);
        });
        WrenchInteraction.register((world, buffer, player, block) -> {
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            var meter = ref == null ? null : cycleDetector(world, block.x, block.y, block.z);
            if (meter == null) {
                return false;
            }
            ref.sendMessage(Message.translation("circuitry.accelerator." + meter.modeName().toLowerCase(Locale.ROOT)));
            return true;
        });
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
        registry.registerSystem(new ScatterOnBreak<>(driver, Accelerator::contents) {});
        registry.registerSystem(new ScatterOnBreak<>(lab, QuantumResearch::contents) {});
        var loops = new BlockTracker(driver) {};
        var stations = new BlockTracker(lab) {};
        lights = new FieldLights(sensor);
        registry.registerSystem(loops);
        registry.registerSystem(stations);
        registry.registerSystem(lights);
        WorldTicks.register(world -> {
            lights.tick(world);
            for (long pos : loops.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var accelerator = at(world, x, y, z);
                if (accelerator == null) {
                    continue;
                }
                if (accelerator.tick(world, pos, SignalInputs.level(world, x, y, z) > 0)) {
                    BlockEntities.markChanged(world, x, y, z);
                }
                String state = !accelerator.enabled() ? Blocks.DEFAULT_STATE : !accelerator.aligned() ? "Fault"
                    : accelerator.working() ? "Working" : "Ready";
                Blocks.setState(world, x, y, z, state);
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
        if (track(id)) {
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
        lines.add(machine.ingredients() + " → " + machine.product() + " · " + machine.cost() + " E/t");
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
        lines.add("Feed above · collect below · signal pauses work");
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
