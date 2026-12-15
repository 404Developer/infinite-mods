package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Kind;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Extraction is paid in small steps. No work elapses in unloaded chunks or folded assemblies. */
public final class MiningMachines {
    public static final String DRILL = "Circuitry_Deep_Drill";
    public static final String LASER = "Circuitry_Mining_Laser";
    private static final Set<String> MACHINES = Set.of(DRILL, LASER);
    private static ComponentType<ChunkStore, MiningMachine> type;

    private MiningMachines() {}

    public static void setup(JavaPlugin plugin) {
        MiningBeam.setup(plugin);
        type = plugin.getChunkStoreRegistry().registerComponent(MiningMachine.class, MiningMachine.ID, MiningMachine.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register(Prospector.ID, Prospector.class, Prospector.CODEC);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        Inspector.register(MiningMachines::inspect);
        for (String id : MACHINES) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var machine = BlockEntities.get(type, world, x, y, z);
                if (machine == null) {
                    return null;
                }
                return switch (kind) {
                    case ACTIVITY -> new SignalReadings.Reading(kind, machine.working() ? 1 : 0, 1);
                    case ITEMS -> SignalReadings.inventory(machine.output());
                    default -> null;
                };
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, MACHINES, MiningMachine::setEnergy) {});
        registry.registerSystem(new ScatterOnBreak<>(type, MiningMachine::contents) {});
        var tracker = new BlockTracker(type) {};
        registry.registerSystem(tracker);
        WorldTicks.register(world -> {
            var beams = MiningBeam.of(world);
            try {
                for (long pos : tracker.positions(world)) {
                    tick(world, pos, beams);
                }
            } finally {
                beams.finish(world.getTick());
            }
        });
    }

    @Nullable
    public static Vector3i controller(World world, int x, int y, int z) {
        long pos = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        return type == null || BlockEntities.get(type, world, bx, by, bz) == null ? null : new Vector3i(bx, by, bz);
    }

    @Nullable
    public static MiningMachine at(World world, int x, int y, int z) {
        long pos = Blocks.base(world, x, y, z);
        return type == null ? null : BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static void tick(World world, long pos, MiningBeam beams) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var machine = BlockEntities.get(type, world, x, y, z);
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (machine == null || base == null || !(machine.kind() == Kind.DRILL ? DRILL : LASER).equals(base.getId())) {
            return;
        }
        machine.beginTick();
        String idle = Assemblies.idleState(world, x, y, z);
        int rate = Math.max(1, world.getTps());
        if (idle == null || SignalInputs.level(world, x, y, z) > 0) {
            machine.status = Status.PAUSED;
            machine.fraction = 0;
            machine.retry = 0;
        } else if (Assemblies.quality(world, pos) == 0) {
            // A saved assembly can look complete while a chunk containing some cores is absent.
            machine.status = Status.UNLOADED;
            machine.fraction = 0;
        } else if (machine.getAmount() < machine.kind().charge) {
            machine.status = Status.NO_ENERGY;
            machine.fraction = 0;
        } else if (machine.retry > 0) {
            machine.retry--;
        } else {
            machine.fraction += 20;
            // Validate the optical path even on the intervening ticks between paid steps.
            if (machine.fraction >= rate || machine.kind() == Kind.LASER && machine.working()) {
                work(world, pos, machine, beams, rate);
                if (!machine.working()) {
                    machine.fraction = 0;
                    machine.retry = Math.max(0, rate / 4 - 1);
                }
            }
        }
        if (idle != null) {
            Blocks.setState(world, x, y, z, machine.working() ? "Working" : idle);
        }
    }

    private static void work(World world, long pos, MiningMachine machine, MiningBeam beams, int rate) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        if (front == null || front.dy != 0) {
            machine.status = Status.BLOCKED;
            return;
        }
        var aperture = machine.kind() == Kind.LASER ? beams.aperture(pos, front, world.getTick(), rate) : null;
        do {
            var search = MiningTargets.find(world, pos, front, machine, aperture);
            var site = search.site();
            if (site == null) {
                machine.status = search.status();
                if (machine.status != Status.UNLOADED && machine.status != Status.FULL && machine.clearTarget(search.quarry())) {
                    BlockEntities.markChanged(world, x, y, z);
                }
                return;
            }
            boolean paid = machine.fraction >= rate;
            if (paid) {
                machine.fraction -= rate;
                if (!machine.advance(site)) {
                    return;
                }
                BlockEntities.markChanged(world, x, y, z);
            }
            if (aperture != null && machine.fraction < rate) {
                beams.aim(world, pos, aperture, site, paid && !machine.paid());
            }
        } while (machine.fraction >= rate);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var machine = BlockEntities.get(type, world, x, y, z);
        if (machine == null) {
            long pos = BlockPos.pack(x, y, z);
            String id = Deposits.read(world, pos);
            String metal = Deposits.candidate(id);
            if (metal != null) {
                lines.add(switch (Deposits.check(p -> Deposits.read(world, p), pos, id)) {
                    case NONE -> "A deposit needs two adjoining blocks of the same ore";
                    case UNLOADED -> "Waiting for nearby ore to load";
                    case DEPOSIT -> metal + " deposit · drill above or aim a mining laser at an exposed face";
                });
            }
            return;
        }
        if (!Assemblies.isReady(world, x, y, z)) {
            return;
        }
        boolean drill = machine.kind() == Kind.DRILL;
        lines.add(drill ? "Drill · 3 × 3 footprint · 1–3 below" : machine.quarry() ? "Quarry · marked area · up to 3 below"
            : "Laser · straight ahead up to 128 blocks");
        if (!"None".equals(machine.target())) {
            lines.add(machine.target() + (drill ? " ore" : " small dust") + " · " + BlockPos.toString(machine.position()));
        }
        lines.add(switch (machine.status()) {
            case IDLE -> "Ready";
            case NO_NODE -> "No exposed deposit · use a Prospector";
            case NO_ENERGY -> "Needs " + Format.number(machine.kind().charge) + " E for the next step";
            case FULL -> "Collect the output from below";
            case PAUSED -> "Paused by signal";
            case WORKING -> "Extracting · " + Math.round(machine.progressShare() * 100) + "%";
            case UNLOADED -> "Waiting for the machine and survey area to load";
            case BLOCKED -> machine.quarry() ? "Check the sightline and complete the marker border · 3–16 per side"
                : "Clear the path to an exposed deposit";
        });
        lines.add(Format.number(machine.cost()) + " E per item · output below");
    }
}
