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
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Status;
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
        registry.registerSystem(new ScatterOnBreak<>(type, FieldMachine::contents) {});
        plugin.getEntityStoreRegistry().registerSystem(new FieldDrops());
        var machines = new BlockTracker(type) {};
        registry.registerSystem(machines);
        WorldTicks.register(world -> {
            for (long pos : machines.positions(world)) {
                tick(world, pos);
            }
        });
    }

    @Nullable
    public static FieldMachine at(World world, int x, int y, int z) {
        long base = Blocks.base(world, x, y, z);
        return type == null ? null : BlockEntities.get(type, world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
    }

    private static Direction front(World world, int x, int y, int z) {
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
        if (idle == null || SignalInputs.level(world, x, y, z) > 0) {
            m.status = Status.PAUSED;
            m.wait = 0;
        } else {
            changed |= drive(world, pos, front(world, x, y, z), m);
        }
        if (changed) {
            BlockEntities.markChanged(world, x, y, z);
        }
        if (idle != null) {
            Blocks.setState(world, x, y, z, m.working() ? PoweredMachines.WORKING : idle);
        }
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
                m.wait = m.kind() == Kind.CUTTER ? world.getTps() - 1 : 5;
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
            m.cursor = (m.cursor + 1) % (m.size() * m.size());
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
        lines.add(m.kind() == Kind.CUTTER ? "Tree directly " + side + " of the drum"
            : "Plot " + m.size() + " × " + m.size() + " " + side + " of the head, at the same height");
        lines.add(switch (m.kind()) {
            case BREAKER -> (m.crops() ? "Ripe crops" : "Exposed stone and soil") + " · collect below";
            case CUTTER -> "Leafy trees on soil · collect below";
            case PLACER -> "Feed seeds for tilled soil or raw blocks from above";
            case FERTILIZER -> "Water from the sides " + Format.number(m.inlet().amount()) + " / 4,000 mB · fertilizer above";
        });
        lines.add(switch (m.status()) {
            case IDLE -> "No suitable target";
            case NO_ENERGY -> m.job == null ? "Needs power" : "Needs " + Format.number(m.job.cost()) + " E";
            case NEED_ITEM -> "Load seeds, stone or soil";
            case NEED_WATER -> "Needs " + FieldMachine.DOSE + " mB water per crop";
            case PAUSED -> "Paused by a signal";
            case FULL -> "Clear the output for the next harvest";
            case WORKING -> "Working " + Math.round(m.progressShare() * 100) + "%"
                + (m.job == null ? "" : " · " + Format.number(m.job.cost()) + " E on completion");
        });
    }
}
