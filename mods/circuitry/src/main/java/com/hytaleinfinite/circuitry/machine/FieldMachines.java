package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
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
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Status;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nullable;

/** Drives the four field heads on the world thread, including jobs spanning tick or chunk boundaries. */
public final class FieldMachines {
    public static final String BREAKER = "Circuitry_Block_Breaker";
    public static final String PLACER = "Circuitry_Block_Placer";
    public static final String CUTTER = "Circuitry_Tree_Cutter";
    public static final String FERTILIZER = "Circuitry_Fertilizer";
    private static final Set<String> MACHINES = Set.of(BREAKER, PLACER, CUTTER, FERTILIZER);
    private static ComponentType<ChunkStore, FieldMachine> type;

    private FieldMachines() {}

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(FieldMachine.class, FieldMachine.ID, FieldMachine.CODEC);
        for (var id : MACHINES) CarriedComponent.register(id, type);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        FluidLookup.registerComponent(type);
        Inspector.register(FieldMachines::inspect);
        for (String id : MACHINES) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var machine = BlockEntities.get(type, world, x, y, z);
                if (machine == null) {
                    return null;
                }
                return switch (kind) {
                    case ITEMS -> SignalReadings.inventory(machine.inputSlots() == 0 ? machine.output() : machine.input());
                    case ACTIVITY -> new SignalReadings.Reading(kind, machine.working() ? 1 : 0, 1);
                    default -> null;
                };
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, MACHINES, FieldMachine::setEnergy) {});
        registry.registerSystem(new ScatterOnBreak<>(type, FieldMachine::contents, true) {});
        plugin.getEntityStoreRegistry().registerSystem(new FieldDrops());
        var machines = new BlockTracker(type) {};
        registry.registerSystem(machines);
        WorldTicks.register(world -> {
            long[] positions = machines.positions(world);
            Arrays.sort(positions);
            for (long pos : positions) {
                tick(world, pos);
            }
        });
    }

    @Nullable
    public static FieldMachine at(World world, int x, int y, int z) {
        long base = Blocks.base(world, x, y, z);
        return type == null ? null : BlockEntities.get(type, world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
    }

    static Direction front(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    private static void tick(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var m = BlockEntities.get(type, world, x, y, z);
        if (m == null) {
            return;
        }
        String idle = Assemblies.idleState(world, x, y, z);
        boolean changed = m.beginTick();
        Direction facing = front(world, x, y, z);
        if (idle == null || SignalInputs.level(world, x, y, z) > 0) {
            m.status = Status.PAUSED;
            m.wait = 0;
            m.frameWait = 0;
        } else if (!plotReady(world, pos, facing, m, false)) {
            m.status = Status.FRAME;
            m.wait = 0;
        } else {
            changed |= drive(world, pos, facing, m);
        }
        if (changed) {
            BlockEntities.markChanged(world, x, y, z);
        }
        if (idle != null) {
            Blocks.setState(world, x, y, z, m.working() ? PoweredMachines.WORKING : idle);
        }
    }

    /** The player opts in with Area. Removing a marker never switches back to unmarked terrain work. */
    private static boolean plotReady(World world, long pos, Direction front, FieldMachine m, boolean contact) {
        if (m.kind() == Kind.CUTTER) {
            return true;
        }
        int start = m.kind() == Kind.BREAKER ? 2 : 1;
        var anchor = FieldWork.block(world, BlockPos.offset(pos, start * front.dx, 0, start * front.dz));
        boolean marker = anchor != null && WorkArea.MARKER.equals(anchor.getId());
        if (marker != m.marker) {
            m.marker = marker;
            m.frameWait = 0;
        }
        if (!m.framed()) {
            return !m.marker;
        }
        // A large idle frame can have 252 markers. Check it five times a second and again at contact.
        if (!contact && m.area != null && m.frameWait > 0) {
            m.frameWait--;
            return m.area.valid();
        }
        m.frameWait = Math.max(0, world.getTps() / 5 - 1);
        m.extended = false;
        for (Direction side : Direction.ALL) {
            if (side.dy == 0 && side != front && MachineModule.includes(MachineModule.attachment(world,
                    BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), side), MachineModule.Extra.RANGE)) {
                m.extended = true;
                break;
            }
        }
        var area = WorkArea.find(world, pos, front, start, m.extended ? WorkArea.LIMIT : 16);
        m.area = area;
        if (!area.valid()) {
            return false;
        }
        m.cursor = Math.floorMod(m.cursor, area.count());
        return true;
    }

    private static boolean drive(World world, long pos, Direction facing, FieldMachine m) {
        if (m.kind() == Kind.PLACER && !m.takes(m.input().getItemStack((short) 0))) {
            m.status = Status.NEED_ITEM;
            return false;
        }
        if (m.kind() == Kind.FERTILIZER && m.inlet().amount() < FieldMachine.DOSE) {
            m.status = Status.NEED_WATER;
            return false;
        }
        if (m.getAmount() == 0) {
            m.status = Status.NO_ENERGY;
            return false;
        }
        if (m.wait > 0) {
            m.wait--;
            return false;
        }
        boolean changed = false;
        if (m.job == null) {
            var next = FieldWork.find(world, pos, facing, m);
            if (next == null) {
                changed = !m.target.isEmpty();
                m.clearJob();
                m.status = Status.IDLE;
                m.wait = m.kind() == Kind.CUTTER ? world.getTps() - 1 : m.squares() > FieldWork.SEARCH ? 0 : 5;
                return changed;
            }
            if (!m.target.equals(next.key())) {
                m.progress = 0;
                m.target = next.key();
                changed = true;
            }
            m.job = next;
            if (!FieldDrops.room(m, next)) {
                m.status = Status.FULL;
                m.job = null;
                m.wait = 5;
                return changed;
            }
        }
        var job = m.job;
        if (!job.matches(world, m)) {
            m.clearJob();
            m.status = Status.IDLE;
            return true;
        }
        if (m.getAmount() < job.cost()) {
            m.status = Status.NO_ENERGY;
            return changed;
        }
        m.status = Status.WORKING;
        m.progress = Math.min(1, m.progress + 1.0 / (job.seconds() * Math.max(1, world.getTps())));
        if (m.progress < 1 - 1e-8) {
            return true;
        }
        // Rebuild the same square immediately before contact. This also rechecks the entire tree,
        // permission settings, floor, occupants and supply after a pause, rotation or reload.
        if (m.framed() && !plotReady(world, pos, facing, m, true)) {
            m.status = Status.FRAME;
            return true;
        }
        if (!job.equals(FieldWork.plan(world, pos, facing, m, m.cursor))) {
            m.clearJob();
            m.status = Status.IDLE;
            return true;
        }
        if (!FieldDrops.room(m, job)) {
            m.status = Status.FULL;
            m.job = null;
            m.wait = 5;
            return true;
        }
        int spent = FieldWork.finish(world, m, job);
        if (spent > 0) {
            m.pay(spent);
            m.cursor = (m.cursor + 1) % m.squares();
        } else {
            m.status = Status.IDLE;
        }
        m.clearJob();
        return true;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var m = BlockEntities.get(type, world, x, y, z);
        if (m == null || !Assemblies.isReady(world, x, y, z)) {
            return;
        }
        String side = front(world, x, y, z).name().toLowerCase(Locale.ROOT);
        if (m.kind() == Kind.CUTTER) {
            lines.add("Tree directly " + side + " of the drum");
        } else if (m.framed()) {
            if (m.frameState() == WorkArea.State.READY) {
                lines.add("Marked plot " + m.plotWidth() + " × " + m.plotDepth() + " " + side + " of the head");
            }
            lines.add("Outer border limit " + (m.extended ? WorkArea.LIMIT : 16) + " · press Area to leave frame mode");
        } else {
            lines.add("Plot " + m.size() + " × " + m.size() + " " + side + " of the head, at the same height");
            lines.add("For a larger plot, touch a rectangle of Area Markers to the head and press Area");
        }
        lines.add(switch (m.kind()) {
            case BREAKER -> (m.crops() ? "Ripe crops" : "Exposed stone and soil") + " · collect below";
            case CUTTER -> "Leafy trees on soil · collect below";
            case PLACER -> "Feed seeds for tilled soil or raw blocks from above";
            case FERTILIZER -> "Water from the sides " + Format.number(m.inlet().amount()) + " / 4,000 mB · fertilizer above";
        });
        if (m.kind() == Kind.BREAKER && m.crops()) {
            inspectFilters(world, x, y, z, m, lines);
        }
        lines.add(switch (m.status()) {
            case IDLE -> "No suitable target";
            case NO_ENERGY -> m.job == null ? "Needs power" : "Needs " + Format.number(m.job.cost()) + " E";
            case NEED_ITEM -> "Load seeds, stone or soil";
            case NEED_WATER -> "Needs " + FieldMachine.DOSE + " mB water per crop";
            case PAUSED -> "Paused by a signal";
            case FRAME -> !m.framed() ? "Choose Area to work inside the markers" : switch (m.frameState()) {
                case TOO_LARGE -> m.extended ? "Reduce the border to 64 blocks per side" : "Fit a Range Module on the base";
                case UNLOADED -> "Waiting for the entire marked plot to load";
                default -> "Complete the rectangular border against the head";
            };
            case FULL -> "Clear the output for the next harvest";
            case WORKING -> "Working " + Math.round(m.progressShare() * 100) + "%"
                + (m.job == null ? "" : " · " + Format.number(m.job.cost()) + " E on completion");
        });
    }

    /** Show what can actually pass when several modules share the same breaker. */
    private static void inspectFilters(World world, int x, int y, int z, FieldMachine machine, List<String> lines) {
        var names = new LinkedHashSet<String>();
        for (Direction side : Direction.ALL) {
            if (side.dy != 0) {
                continue;
            }
            int mx = x + side.dx, mz = z + side.dz;
            var module = MachineModule.at(world, mx, y, mz);
            if (module != null && module.harvester(world, mx, y, mz) == machine) {
                names.add(HarvestCrops.name(HarvestCrops.selected(module)));
            }
        }
        if (!names.isEmpty()) {
            String allowed = names.contains(HarvestCrops.ALL) ? HarvestCrops.ALL : String.join(" or ", names);
            lines.add("Harvest filter · " + allowed + " · press F on a module to choose");
        }
    }
}
