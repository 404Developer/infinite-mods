package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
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

/** No work elapses in unloaded chunks or folded assemblies. Only an owner can start a laser. */
public final class MiningMachines {
    public static final String DRILL = "Circuitry_Deep_Drill";
    public static final String LASER = "Circuitry_Mining_Laser";
    private static final Set<String> MACHINES = Set.of(DRILL, LASER);
    private static ComponentType<ChunkStore, MiningMachine> type;

    private MiningMachines() {}

    public static void setup(JavaPlugin plugin) {
        MiningBeam.setup(plugin);
        type = plugin.getChunkStoreRegistry().registerComponent(MiningMachine.class, MiningMachine.ID, MiningMachine.CODEC);
        QuarryGround.setup(plugin);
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
        boolean laser = machine.kind() == Kind.LASER;
        String idle = Assemblies.idleState(world, x, y, z);
        int rate = Math.max(1, world.getTps());
        if (laser && !machine.running()) {
            // A saved machine may still display its old active state. Never resume without an owner.
            if (idle != null) Blocks.setState(world, x, y, z, idle);
            return;
        }
        if (laser && idle == null) {
            // Rebuilding a folded or disassembled controller must not resume a destructive job.
            machine.stop(Status.IDLE);
            BlockEntities.markChanged(world, x, y, z);
            return;
        }
        if (laser && QuarryWork.operator(world, pos, machine) == null) {
            machine.stop(Status.OWNER_AWAY);
            BlockEntities.markChanged(world, x, y, z);
        } else if (idle == null || SignalInputs.level(world, x, y, z) > 0
                || SignalInputs.hasDriver() && machine.awaitingSignals(rate)) {
            machine.status = Status.PAUSED;
            machine.fraction = 0;
            machine.retry = 0;
        } else if (Assemblies.quality(world, pos) == 0) {
            machine.status = Status.UNLOADED;
            machine.fraction = 0;
        } else if (!laser && machine.getAmount() < machine.nextCharge()) {
            machine.status = Status.NO_ENERGY;
            machine.fraction = 0;
        } else if (machine.retry > 0) {
            machine.retry--;
        } else {
            machine.fraction += 20;
            // Validate the optical path even on the intervening ticks between paid steps.
            if (machine.fraction >= rate || laser && machine.working()) {
                work(world, pos, machine, beams, rate);
                if (!machine.working() && machine.status() != Status.SCANNING) {
                    machine.fraction = 0;
                    machine.retry = machine.status() == Status.NO_ENERGY ? 0 : Math.max(0, rate / 4 - 1);
                }
            }
        }
        if (idle != null && machine.status() != Status.SCANNING) {
            Blocks.setState(world, x, y, z, machine.working() ? "Working" : idle);
        }
    }

    private static void work(World world, long pos, MiningMachine machine, MiningBeam beams, int rate) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        if (front == null || front.dy != 0) {
            if (machine.running()) machine.stop(Status.BORDER_CHANGED);
            else machine.status = Status.BLOCKED;
            return;
        }
        var aperture = machine.kind() == Kind.LASER ? beams.aperture(pos, front, world.getTick(), rate) : null;
        do {
            var search = MiningTargets.find(world, pos, front, machine, aperture);
            var site = search.site();
            if (site == null) {
                machine.status = search.status();
                if (machine.status == Status.SCANNING) {
                    machine.fraction = Math.min(machine.fraction, rate);
                    return;
                }
                if (machine.status == Status.UNLOADED || machine.status == Status.FULL) {
                    if (machine.running() && !machine.paid()) machine.clearTarget(search.quarry());
                    return;
                }
                if (machine.running()) {
                    machine.stop(search.status());
                } else if (!machine.clearTarget(search.quarry())) {
                    return;
                }
                BlockEntities.markChanged(world, x, y, z);
                return;
            }
            boolean paid = machine.fraction >= rate;
            if (paid) {
                machine.fraction -= rate;
                if (!machine.advance(site, () -> QuarryWork.cut(world, pos, machine, site, aperture),
                        () -> DroppedItems.drop(world, x + .5, y + 1.1, z + .5, new ItemStack(site.product())))) {
                    if (machine.status == Status.PROTECTED) {
                        machine.stop(Status.PROTECTED);
                        BlockEntities.markChanged(world, x, y, z);
                    }
                    return;
                }
                BlockEntities.markChanged(world, x, y, z);
            } else if (!machine.ready(site)) {
                return;
            }
            boolean delivered = paid && !machine.paid();
            if (aperture != null && (delivered || machine.fraction < rate)) {
                beams.aim(world, pos, aperture, site, delivered, machine.locked());
                if (delivered) return;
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
                    case DEPOSIT -> metal + " deposit · drill above to preserve it, or mine the block with a laser";
                });
            }
            return;
        }
        if (!Assemblies.isReady(world, x, y, z)) {
            return;
        }
        boolean drill = machine.kind() == Kind.DRILL;
        if (drill) {
            lines.add("Drill · 3 × 3 footprint · 1–3 below");
        } else {
            lines.add(machine.locked() ? "Quarry · " + machine.width() + " × " + machine.length() + " · "
                + (machine.depth() == QuarryPlan.FLOOR ? "to floor" : machine.depth() + " below")
                : "Laser · first solid ahead · up to 128 blocks");
            lines.add(machine.running() ? "Mining enabled · F to stop, signal to pause"
                : "F to start · removes blocks permanently");
            if (!machine.voidList().isEmpty()) {
                lines.add("Void list · " + machine.voidList().size() + " drop types destroyed on collection");
            }
        }
        if (!"None".equals(machine.product())) {
            lines.add((machine.voids(machine.product()) ? "Voiding " : "Output ")
                + Format.items(new ItemStack(machine.product())) + " · " + BlockPos.toString(machine.position()));
        }
        lines.add(switch (machine.status()) {
            case IDLE -> drill ? "Ready" : machine.locked() ? "Stopped · set depth or start mining"
                : "Stopped · aim straight or enclose a plot with markers";
            case SCANNING -> "Checking the marked columns";
            case BORDER_CHANGED -> "Stopped · restore the original direction and border or unlock the plot";
            case PROTECTED -> "Stopped · check permissions, buildings, water and occupied ground";
            case OWNER_AWAY -> "Owner away · return to the laser to restart";
            case COMPLETE -> "Mining complete · no more blocks in reach";
            case NO_NODE -> "No exposed deposit · use a Prospector";
            case NO_ENERGY -> "Needs " + Format.number(Math.max(0, machine.nextCharge() - machine.getAmount()))
                + (drill ? " more E for the next step" : " more E for this block");
            case FULL -> "Collect the output from below";
            case PAUSED -> "Paused by signal";
            case WORKING -> (drill ? "Drilling · " : "Mining · ") + Math.round(machine.progressShare() * 100) + "%";
            case UNLOADED -> "Waiting for the machine and target area to load";
            case BLOCKED -> machine.locked() ? "Clear the path above the plot" : "First block obstructed or protected";
        });
        lines.add(Format.number(machine.cost()) + (drill ? " E per item" : "None".equals(machine.target())
            ? " E base · varies by hardness" : " E for this block") + " · output below");
    }
}
