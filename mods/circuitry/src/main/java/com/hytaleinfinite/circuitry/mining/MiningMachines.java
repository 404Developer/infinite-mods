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
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.PlacedBlockTracker;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Kind;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import java.util.List;
import java.util.Set;
import java.util.UUID;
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
        LaserEndpoint.setup(plugin);
        PrismSeed.setup(plugin);
        type = plugin.getChunkStoreRegistry().registerComponent(MiningMachine.class, MiningMachine.ID, MiningMachine.CODEC);
        QuarryGround.setup(plugin);
        plugin.getCodecRegistry(Interaction.CODEC).register(Prospector.ID, Prospector.class, Prospector.CODEC);
        Resonance.setup(plugin);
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
                    case PROGRESS -> {
                        if (machine.kind() == Kind.DRILL) yield new SignalReadings.Reading(kind, machine.progressShare(), 1);
                        long hit = machine.position();
                        double dx = x - BlockPos.x(hit), dy = y - BlockPos.y(hit), dz = z - BlockPos.z(hit);
                        double distance = machine.working() ? Math.sqrt(dx * dx + dy * dy + dz * dz) : 0;
                        yield new SignalReadings.Reading(kind, distance, MiningTargets.RANGE);
                    }
                    default -> null;
                };
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        PrismSeed.start(plugin);
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, MACHINES, MiningMachine::restoreEnergy) {
            @Override protected long restoreCapacity(MiningMachine block, EnergyStorage storage) {
                return block.portableCapacity();
            }
        });
        registry.registerSystem(new ScatterOnBreak<>(type, MiningMachine::contents) {});
        var tracker = new PlacedBlockTracker<>(type, Set.of(DRILL)) {
            @Override protected void installed(MiningMachine machine, ItemStack stack, UUID builder) {
                if (machine.kind() == Kind.DRILL) machine.builder = builder;
            }
        };
        registry.registerSystem(tracker);
        WorldTicks.register(world -> {
            var beams = MiningBeam.of(world);
            try {
                for (long pos : tracker.positions(world)) {
                    tick(world, pos, beams);
                }
            } finally {
                beams.finish(world.getTick(), world.getTps());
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
        boolean laser = machine.kind() == Kind.LASER;
        String idle = Assemblies.idleState(world, x, y, z);
        int rate = Math.max(1, world.getTps());
        machine.beginTick(rate);
        var rack = laser && idle != null ? com.hytaleinfinite.circuitry.machine.UpgradeRack.optics(world, pos) : null;
        if (rack != null) machine.upgrade(rack);
        if (laser && !machine.running()) {
            // A saved machine may still display its old active state. Never resume without an owner.
            if (rack != null && machine.burst.advance(rack.burst(), false, 1d / rate)) {
                BlockEntities.markChanged(world, x, y, z);
            }
            if (idle != null) Blocks.setState(world, x, y, z, idle);
            return;
        }
        if (laser) {
            var run = machine.plan.run;
            var front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
            if (!run.at(world.getWorldConfig().getUuid(), pos, front)
                    || machine.plan.resuming && !LaserEndpoint.current(world, pos, run)) {
                machine.stop(world, pos, Status.BORDER_CHANGED);
            } else if (idle == null && (Blocks.type(world, x + front.dx, y, z + front.dz) == null
                    || machine.plan.resuming && machine.awaitingSignals(rate))
                    || !run.optics().matches(machine) && run.optics().awaitingMounts(world)) {
                // The barrel and fittings can load in a different section. Wait for their
                // original cells before deciding a mode changed. Never fall back to a straight cut.
                machine.status = Status.UNLOADED;
                machine.resetBudget();
                return;
            } else if (idle == null || !run.optics().matches(machine)) {
                machine.stop(world, pos, Status.BORDER_CHANGED);
            }
            if (!machine.running()) {
                BlockEntities.markChanged(world, x, y, z);
                return;
            }
        }
        // Start binds the run to a world, owner, controller, facing and aim. Energy delivery
        // never needs a player body. Physical contacts perform their own live permission checks.
        if (idle == null || rack != null && rack.paused() || SignalInputs.level(world, x, y, z) > 0
                || SignalInputs.hasDriver() && machine.awaitingSignals(rate)) {
            machine.status = Status.PAUSED;
            machine.resetBudget();
            machine.retry = 0;
        } else if (Assemblies.quality(world, pos) == 0) {
            machine.status = Status.UNLOADED;
            machine.resetBudget();
        } else if (!laser && machine.getAmount() < machine.nextCharge()) {
            machine.status = Status.NO_ENERGY;
            machine.resetBudget();
        } else if (machine.retry <= 1e-9) {
            machine.budget(rate);
            // Validate the optical path even on the intervening ticks between paid steps.
            if (machine.stepReady() || laser && machine.working()) {
                work(world, pos, machine, beams, rate);
                if (BlockEntities.get(type, world, x, y, z) != machine) return;
                if (!machine.working() && machine.status() != Status.SCANNING) {
                    machine.resetBudget();
                    machine.retry = machine.status() == Status.NO_ENERGY ? 0
                        : machine.running() && (machine.status() == Status.COMPLETE || machine.status() == Status.GROWING)
                            ? 2 : .25;
                }
            }
        }
        if (rack != null && machine.burst.advance(rack.burst(), machine.working(), 1d / rate)) {
            BlockEntities.markChanged(world, x, y, z);
        }
        if (idle != null && machine.status() != Status.SCANNING) {
            Blocks.setState(world, x, y, z, machine.working() ? "Working" : idle);
        }
    }

    private static void work(World world, long pos, MiningMachine machine, MiningBeam beams, int rate) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        if (front == null || front.dy != 0) {
            if (machine.running()) {
                machine.stop(world, pos, Status.BORDER_CHANGED);
                BlockEntities.markChanged(world, x, y, z);
            } else machine.status = Status.BLOCKED;
            return;
        }
        if (machine.plan.resuming) {
            var run = machine.plan.run;
            var status = LaserOperator.resume(world, pos, front, machine);
            if (machine.plan.run != run) return;
            if (status == Status.PAUSED || status == Status.UNLOADED) {
                machine.status = status;
                return;
            }
            if (status != Status.WORKING) {
                machine.stop(world, pos, status);
                BlockEntities.markChanged(world, x, y, z);
                return;
            }
            machine.plan.resuming = false;
        }
        var aperture = machine.kind() == Kind.LASER ? beams.aperture(pos, front, world.getTick(), rate) : null;
        if (aperture != null && !machine.locked() && (machine.plan.power || machine.hunts())) {
            var area = com.hytaleinfinite.circuitry.machine.WorkArea.find(world, pos, front, 2, MiningTargets.BORDER);
            if (area.unloaded()) {
                machine.status = Status.UNLOADED;
            } else if (!machine.plan.authorized(world.getWorldConfig().getUuid(), pos, front, area)) {
                machine.stop(world, pos, Status.BORDER_CHANGED);
            } else if (machine.plan.power) {
                LaserTools.transmit(world, pos, front, machine, aperture, beams);
            } else {
                Hunter.fire(world, pos, front, machine, aperture, beams);
            }
            machine.resetBudget();
            if (machine.working() || !machine.running()) BlockEntities.markChanged(world, x, y, z);
            return;
        }
        MiningTargets.Site authorized = null;
        do {
            var search = MiningTargets.find(world, pos, front, machine, aperture);
            var site = search.site();
            if (site == null) {
                machine.status = search.status();
                if (machine.status == Status.SCANNING) {
                    machine.capBudget();
                    return;
                }
                if (machine.status == Status.UNLOADED || machine.status == Status.FULL) {
                    if (machine.running() && !machine.paid() && !machine.verifyCut) machine.clearTarget(search.quarry());
                    return;
                }
                if (machine.running() && !machine.verifyCut && machine.repeat()
                        && (search.status() == Status.COMPLETE || search.status() == Status.GROWING)) {
                    machine.restartSurvey();
                    machine.status = search.status();
                    return;
                }
                if (machine.running()) {
                    machine.stop(world, pos, search.status());
                } else if (!machine.clearTarget(search.quarry())) {
                    return;
                }
                BlockEntities.markChanged(world, x, y, z);
                return;
            }
            if (machine.kind() == Kind.DRILL && !site.equals(authorized)) {
                if (!DrillAccess.allowed(world, pos, front, machine, site)) {
                    machine.status = Status.PROTECTED;
                    return;
                }
                // A burst can buy several steps in one tick. Recheck on the next tick or delivery.
                authorized = site;
            }
            boolean changed = !machine.matches(site.pos(), site.metal(), site.quarry());
            if (machine.verifyCut && changed) {
                machine.stop(world, pos, Status.BLOCKED);
                BlockEntities.markChanged(world, x, y, z);
                return;
            }
            var run = machine.plan.run;
            if (!machine.sameFixture(world, site)) {
                if (machine.plan.run == run) {
                    machine.stop(world, pos, Status.PROTECTED);
                    BlockEntities.markChanged(world, x, y, z);
                }
                return;
            }
            boolean paid = machine.takeStep();
            boolean ready = paid ? machine.advance(site,
                drops -> QuarryWork.cut(world, pos, machine, site, aperture, drops),
                stack -> deliver(world, pos, machine, stack)) : machine.ready(site);
            if (machine.plan.run != run || BlockEntities.get(type, world, x, y, z) != machine) return;
            if (!ready && machine.status == Status.PROTECTED) machine.stop(world, pos, Status.PROTECTED);
            if (paid && ready || machine.status == Status.PROTECTED || changed && machine.running()) {
                BlockEntities.markChanged(world, x, y, z);
            }
            if (!ready) return;
            boolean delivered = paid && !machine.paid();
            if (delivered) authorized = null;
            if (delivered && !machine.locked() && machine.radius() > 0) machine.plan.resetSearch();
            if (aperture != null && (delivered || !machine.stepReady())) {
                beams.aim(world, pos, aperture, site, delivered, machine.locked());
                if (delivered) return;
            }
        } while (machine.stepReady());
    }

    /** Never direct another stack from this roll into a replacement controller. */
    private static void deliver(World world, long pos, MiningMachine machine, ItemStack stack) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        int stored = BlockEntities.get(type, world, x, y, z) == machine
            ? ContainerPort.of(machine.output()).insert(stack, false) : 0;
        if (stored < stack.getQuantity()) DroppedItems.drop(world, x + .5, y + 1.1, z + .5,
            stack.withQuantity(stack.getQuantity() - stored));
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
                    case DEPOSIT -> Deposits.label(metal) + " deposit · drill above to preserve it, or mine the block with a laser";
                });
            }
            return;
        }
        if (!Assemblies.isReady(world, x, y, z)) {
            return;
        }
        boolean drill = machine.kind() == Kind.DRILL;
        lines.add(machine.allFaces() ? "Item output · All faces" : "Item output · Below");
        if (drill) {
            lines.add("Drill · 3 × 3 footprint · 1–3 below");
            lines.add("Open with F to survey exposed deposits without power");
        } else {
            machine.burst.inspect(lines);
            lines.add(machine.locked() ? "Quarry · " + machine.width() + " × " + machine.length() + " · "
                + (machine.depth() == QuarryPlan.FLOOR ? "to floor" : machine.depth() + " below")
                : "Laser · first solid ahead · up to 128 blocks");
            if (machine.hunts()) {
                lines.add("Hunter · " + machine.huntMode().name().toLowerCase(java.util.Locale.ROOT)
                    + (machine.spareYoung() ? " · Young animals protected" : ""));
                lines.add("Range · " + machine.huntRadius() + " blocks"
                    + (machine.huntRange() == MiningMachine.HuntRange.FITTINGS ? " · Fittings" : ""));
                lines.add(machine.shotDamage() + " damage · " + machine.shotCost() + " E per hit");
                lines.add("Worn packs · up to " + Format.number(machine.rechargeRate()) + " E/s");
            }
            if (!machine.hunts() && !machine.transmitting()) {
                if (machine.radius() > 0) {
                    lines.add((machine.follow() ? "Follow beam" : "Fixed cube") + " · " + (2 * machine.radius() + 1) + " wide");
                }
                if (machine.repeat()) lines.add("Repeat · rescans a clear area every two seconds");
            }
            lines.add(machine.running() ? "Resumes when loaded · F to stop, signal to pause"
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
                : machine.aim() != 0 ? "Stopped · linked direction " + BlockPos.toString(machine.aim())
                : "Stopped · aim with the Link Tool or enclose a plot with markers";
            case SCANNING -> "Checking the marked columns";
            case BORDER_CHANGED -> "Stopped · restore the original direction and border or unlock the plot";
            case PROTECTED -> drill ? "Waiting · check permissions on the node or adjoining seam"
                : "Stopped · check permissions, buildings and occupied ground";
            case OWNER_AWAY -> "Owner away · return to the laser to restart";
            case GROWING -> machine.running() ? "Waiting for crops to ripen" : "Left young crops to grow";
            case COMPLETE -> machine.running() ? "Waiting for new blocks" : "Mining complete · no more blocks in reach";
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
