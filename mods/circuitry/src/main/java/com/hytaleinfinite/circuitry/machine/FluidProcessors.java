package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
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
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Fluid processing machines share an energy reserve and tanks across their assembled parts. */
public final class FluidProcessors {
    public static final String REFINERY = "Circuitry_Refinery";
    public static final String CHILLER = "Circuitry_Industrial_Chiller";
    public static final String CHAMBER = "Circuitry_Refinery_Chamber";
    private static final Set<String> MACHINES = Set.of(REFINERY, CHILLER);
    private static ComponentType<ChunkStore, FluidProcessor> type;
    private static ComponentType<ChunkStore, RefineryChamber> chamberType;

    private FluidProcessors() {}

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        type = registry.registerComponent(FluidProcessor.class, FluidProcessor.ID, FluidProcessor.CODEC);
        chamberType = registry.registerComponent(RefineryChamber.class, RefineryChamber.ID, RefineryChamber.CODEC);
        for (var id : MACHINES) CarriedComponent.register(id, type);
        CarriedComponent.register(CHAMBER, chamberType);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        FluidLookup.registerComponent(type);
        FluidLookup.registerComponent(chamberType);
        Inspector.register(FluidProcessors::inspect);
        for (String id : MACHINES) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var p = direct(world, x, y, z);
                if (p == null) {
                    return null;
                }
                return switch (kind) {
                    case ACTIVITY -> new SignalReadings.Reading(kind, p.working() ? 1 : 0, 1);
                    case ITEMS -> new SignalReadings.Reading(kind, SignalReadings.filledSlots(p.input(), 1)
                        + SignalReadings.filledSlots(p.output(), 1), p.chiller() ? 1 : 2);
                    default -> null;
                };
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, MACHINES, FluidProcessor::restoreEnergy) {
            @Override
            protected long restoreCapacity(FluidProcessor p, EnergyStorage storage) {
                return p.portableCapacity();
            }
        });
        registry.registerSystem(new ScatterOnBreak<>(type, FluidProcessor::contents, true) {});
        var processors = new BlockTracker(type) {};
        var chambers = new BlockTracker(chamberType) {};
        registry.registerSystem(processors);
        registry.registerSystem(chambers);
        WorldTicks.register(world -> tick(world, processors, chambers));
    }

    @Nullable
    static FluidProcessor direct(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    private static RefineryChamber chamber(World world, int x, int y, int z) {
        return chamberType == null ? null : BlockEntities.get(chamberType, world, x, y, z);
    }

    /** Use a frame or an attached chamber to open the same controller. */
    @Nullable
    public static Vector3i controller(World world, int x, int y, int z) {
        long base = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
        if (direct(world, bx, by, bz) != null) {
            return new Vector3i(bx, by, bz);
        }
        if (chamber(world, bx, by, bz) != null) {
            for (int deck = 1; deck <= 2; deck++) {
                int bottom = by - deck - 1;
                if (connected(world, bx, bottom, bz, deck)) {
                    return new Vector3i(bx, bottom, bz);
                }
            }
        }
        return null;
    }

    @Nullable
    public static FluidProcessor at(World world, int x, int y, int z) {
        var pos = controller(world, x, y, z);
        return pos == null ? null : direct(world, pos.x, pos.y, pos.z);
    }

    private static Direction front(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    static Direction socket(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 1, 0, 0));
    }

    /** Local climate at the controller. Volcanic caverns in the frozen zone stay hot. */
    private static boolean coldArea(World world, int x, int y, int z) {
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null) {
            return false;
        }
        var environments = world.getChunkStore().getStore().getComponent(section, EnvironmentSection.getComponentType());
        if (environments == null) {
            return false;
        }
        int mask = ChunkUtil.SIZE_MASK;
        int index = environments.get(x & mask, y & mask, z & mask);
        var environment = index < 0 ? null : Environment.getAssetMap().getAsset(index);
        return environment != null && coldEnvironment(environment.getId());
    }

    static boolean coldEnvironment(@Nullable String id) {
        return id != null && (id.equals("Env_Zone0_Cold") || id.equals("Env_Zone3")
            || id.startsWith("Env_Zone3_") && !id.startsWith("Env_Zone3_Caves_Volcanic"));
    }

    /** A deck is an independent assembly. There must be no gap or turn in the stack. */
    static boolean connected(World world, int x, int y, int z, int index) {
        if (y < 0 || index < 1 || index > 2) {
            return false;
        }
        var processor = direct(world, x, y, z);
        if (processor == null || processor.chiller() || !Assemblies.isReady(world, x, y, z)) {
            return false;
        }
        Direction facing = front(world, x, y, z);
        for (int i = 1; i <= index; i++) {
            int dy = y + i + 1;
            if (chamber(world, x, dy, z) == null || !Assemblies.isReady(world, x, dy, z)
                    || front(world, x, dy, z) != facing) {
                return false;
            }
        }
        return true;
    }

    /** Only the highest connected level carries the lid and the return pipe. */
    private static String appearance(boolean working, boolean covered) {
        if (covered) {
            return working ? "StackedWorking" : "Stacked";
        }
        return working ? PoweredMachines.WORKING : Assembly.BUILT;
    }

    private static void tick(World world, BlockTracker machines, BlockTracker decks) {
        double seconds = 1.0 / Math.max(1, world.getTps());
        for (long pos : machines.positions(world)) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            FluidProcessor p = direct(world, x, y, z);
            if (p == null) {
                continue;
            }
            boolean ready = Assemblies.isReady(world, x, y, z);
            Direction facing = front(world, x, y, z);
            int count = 0;
            MachineModule.Upgrade upgrade = null;
            if (ready && p.chiller()) {
                Direction side = socket(world, x, y, z);
                upgrade = MachineModule.attachment(world, x + side.dx, y, z + side.dz, side);
            } else if (ready) {
                while (count < 2 && connected(world, x, y, z, count + 1)) {
                    count++;
                }
            }
            p.configure(facing, count, upgrade, p.chiller() && coldArea(world, x, y, z));
            if (p.tick(seconds, !ready || SignalInputs.level(world, x, y, z) > 0)) {
                BlockEntities.markChanged(world, x, y, z);
            }
            if (ready) {
                Blocks.setState(world, x, y, z, appearance(p.working(), count > 0));
            }
        }
        for (long pos : decks.positions(world)) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var deck = chamber(world, x, y, z);
            if (deck == null) {
                continue;
            }
            var owner = controller(world, x, y, z);
            deck.bind(world, owner, y);
            if (Assemblies.isReady(world, x, y, z)) {
                var p = owner == null ? null : direct(world, x, owner.y, z);
                boolean covered = owner != null && y == owner.y + 2 && p != null && p.chambers() == 2;
                Blocks.setState(world, x, y, z, appearance(p != null && p.working(), covered));
            }
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        if (!Assemblies.isReady(world, x, y, z)) {
            return;
        }
        var p = direct(world, x, y, z);
        if (p == null) {
            var deck = chamber(world, x, y, z);
            if (deck != null) {
                var port = deck.fluidPort(null);
                lines.add(port == null ? "Align above a finished refinery" : "Chamber outlet " + volume(port));
            }
            return;
        }
        lines.add("Feed " + volume(p.inlet()));
        if (p.chiller()) {
            lines.add("Module socket on the " + socket(world, x, y, z).name().toLowerCase(Locale.ROOT));
            if (p.speedModules() + p.efficiencyModules() + p.capacitors() > 0) {
                lines.add(Format.number(p.speedFactor()) + "× · " + p.workCost() + " E/t · "
                    + Format.number(p.fittedCapacity()) + " E capacity");
            }
            if (p.cold()) {
                lines.add("Cold air doubles speed and halves energy per tick");
            }
        } else {
            lines.add("Out through the bottom and " + front(world, x, y, z).name().toLowerCase(Locale.ROOT));
            lines.add("Chambers " + p.chambers() + " / 2");
            for (int i = 0; i <= p.chambers(); i++) {
                lines.add("Outlet " + (i + 1) + " " + volume(p.outlet(i)));
            }
        }
        var recipe = p.recipe();
        var stage = recipe == null ? null : p.stage(recipe);
        if (recipe != null && stage != null && recipe.requiredChambers() > 0) {
            String prefix = recipe.stages().isEmpty() ? "" :
                "Pass " + (p.stageIndex(recipe) + 1) + "/" + recipe.stages().size() + " · ";
            lines.add(prefix + Format.items(new ItemStack(stage.inputItem())) + " + "
                + stage.inputAmount() + " mB " + FluidContainers.name(stage.inputFluid())
                + " → " + Format.items(new ItemStack(stage.outputItem())));
            if (p.hasIntermediate()) {
                lines.add("Open Recipes to recover the held intermediate");
            }
        }
        lines.add(switch (p.status()) {
            case PAUSED -> "Paused by a signal";
            case NEED_CHAMBER -> recipe == null ? "Select a recipe" :
                "Fit aligned chambers · " + p.chambers() + " / " + recipe.requiredChambers();
            case FULL -> "Clear the outputs";
            case NO_ENERGY -> "Needs " + p.workCost() + " E per tick";
            case NEED_ITEM -> "Needs an ingredient";
            case NEED_FLUID, IDLE -> "Waiting for feed";
            case WORKING -> "Processing " + Math.round(100 * p.progressShare()) + "% at " + p.workCost() + " E per tick";
        });
    }

    private static String volume(FluidPort port) {
        return (port.fluid().isEmpty() ? "" : FluidContainers.name(port.fluid()) + " ") + Format.number(port.amount()) + " / "
            + Format.number(port.capacity()) + " mB";
    }
}
