package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.circuitry.machine.PlacedBlockTracker;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Water is renewable. Each other bucket consumes one matching, connected source. */
public final class Pumps {
    static final String PUMP = "Circuitry_Fluid_Pump";
    private static final int STROKES_PER_SECOND = 4;
    private static final int LOWER_PER_SECOND = 18;

    private Pumps() {}

    public static void setup(JavaPlugin plugin) {
        FluidPump.type = plugin.getChunkStoreRegistry().registerComponent(FluidPump.class, FluidPump.ID, FluidPump.CODEC);
        CarriedComponent.register(PUMP, FluidPump.type);
        EnergyLookup.registerComponent(FluidPump.type);
        FluidLookup.registerComponent(FluidPump.type);
        SignalInputs.register(PUMP, (world, x, y, z, before, after) -> {
            var pump = FluidPump.at(world, x, y, z);
            if (pump != null) pump.signalReady = true;
        });
        Inspector.register(Pumps::inspect);
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new KeepEnergy<>(FluidPump.type, PUMP, FluidPump::setEnergy) {});
        BlockTracker pumps = new PlacedBlockTracker<>(FluidPump.type, Set.of(PUMP)) {
            @Override protected void installed(FluidPump pump, ItemStack stack, UUID builder) {
                if (pump.builder == null) pump.builder = builder;
            }
        };
        registry.registerSystem(pumps);
        WorldTicks.register(world -> tick(world, pumps));
    }

    private static boolean pump(World world, long controller, long source, FluidPump pump, PumpIntake tip, int strokes) {
        boolean collected = false;
        String fluid = tip.fluid();
        if (!pump.canCollect(fluid)) return false;
        var access = new PumpAccess(world, pump.builder, tip);
        for (int i = 0; i < strokes && pump.canCollect(fluid); i++) {
            if (!FiniteIntake.available(access, source)) {
                pump.denied = true;
                pump.intake = null;
                break;
            }
            if (tip.end() == PumpIntake.End.WATER) {
                if (!access.consult(check -> check.test(source)) || !FiniteIntake.available(access, source)
                        || !access.current(controller, pump)) {
                    pump.denied = true;
                    break;
                }
            } else {
                if (pump.intake == null) pump.intake = new FiniteIntake(source, access);
                if (!pump.intake.drain(access, controller, pump)) break;
            }
            pump.collect(fluid);
            collected = true;
        }
        return collected;
    }

    private static void tick(World world, BlockTracker pumps) {
        // Count quarter-second boundaries. At 30 ticks per second strokes alternate 8 and 7 ticks apart.
        int rate = Math.max(1, world.getTps());
        long tick = world.getTick();
        long now = tick * STROKES_PER_SECOND;
        long stroke = Math.floorDiv(now, rate);
        int strokes = (int) (stroke - Math.floorDiv(now - STROKES_PER_SECOND, rate));
        if (strokes == 0) {
            return;
        }
        // The reel advances four and five cells on alternate strokes. Direct sources need no travel.
        int advance = (int) (Math.floorDiv(stroke * LOWER_PER_SECOND, STROKES_PER_SECOND)
            - Math.floorDiv((stroke - strokes) * LOWER_PER_SECOND, STROKES_PER_SECOND));
        long[] positions = pumps.positions(world);
        // When pumps share a finite pool, the same intake gets first pick every time.
        Arrays.sort(positions);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            FluidPump pump = FluidPump.at(world, x, y, z);
            if (pump == null) {
                continue;
            }
            // Signal ticks and motor strokes have independent clocks. Zero before the first
            // publication is unknown, so it must never authorise an irreversible first stroke.
            boolean powered = (pump.signalReady || !SignalInputs.hasDriver())
                && SignalInputs.level(world, x, y, z) == 0 && pump.getAmount() >= FluidPump.COST;
            int reach = pump.extension + (powered && pump.hasRoom() ? advance : 0);
            PumpIntake tip = PumpIntake.trace(world, x, y, z, reach);
            pump.extension = tip.length();
            String fluid = tip.fluid();
            boolean enabled = powered && !fluid.isEmpty();
            long source = BlockPos.offset(pos, 0, -pump.extension - 1, 0);
            // A closer source may reach a different pool, even if both contain the same liquid.
            if (pump.intake != null && !pump.intake.startsAt(source, tip)) {
                pump.intake = null;
            }
            pump.denied = false;
            pump.pumping = enabled && pump(world, pos, source, pump, tip, strokes);
            if (!enabled) {
                pump.runningUntil = 0;
            } else if (pump.pumping) {
                // Keep moving between half-bucket pipe pulls, without spending energy while blocked.
                pump.runningUntil = tick + 2L * rate;
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, tick < pump.runningUntil ? "Running" : Blocks.DEFAULT_STATE);
            if (pump.extension > 0 && tick >= pump.nextSleeve) {
                IntakeSleeve.show(world, x, y, z, pump.extension);
                pump.nextSleeve = tick + Math.max(1, rate / 2);
            }
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        FluidPump pump = FluidPump.at(world, x, y, z);
        if (pump == null) {
            return;
        }
        FluidPort tank = pump.fluidPort(null);
        PumpIntake tip = PumpIntake.trace(world, x, y, z, pump.extension);
        String source = tip.fluid();
        String contents = tank.amount() == 0 ? "Empty" : tank.fluid();
        lines.add(contents + " " + Format.number(tank.amount()) + " / " + Format.number(tank.capacity()) + " mB");
        int depth = tip.length() + 1;
        String below = depth == 1 ? "directly below" : depth + " blocks below";
        lines.add(switch (tip.end()) {
            case WATER, LAVA, OIL, SOURCE -> source + " source " + below;
            case BLOCKED -> "Intake blocked " + below + ". Clear the shaft.";
            case FLOWING -> source.isEmpty() ? "Needs a still fluid source " + below : "Flowing " + source + " " + below;
            case FLOOR -> "No source above the bottom of the world";
            case UNLOADED -> "Waiting for the shaft to load " + below;
            case LOWERING -> tip.length() == 0 ? "Intake retracted"
                : "Intake extended " + tip.length() + (tip.length() == 1 ? " block" : " blocks");
        });
        if (SignalInputs.level(world, x, y, z) > 0) {
            lines.add("Paused by a signal");
        } else if (!pump.hasRoom()) {
            lines.add("Needs room for a bucket. Set a fluid pipe to extract.");
        } else if (!source.isEmpty() && tank.amount() > 0 && !source.equals(tank.fluid())) {
            lines.add("Drain the remaining " + tank.fluid() + " before pumping " + source);
        } else if (pump.getAmount() < FluidPump.COST) {
            lines.add("Needs " + FluidPump.COST + " E per bucket");
        } else if (tip.end() == PumpIntake.End.LOWERING) {
            lines.add("Lowering intake through air");
        } else if (pump.denied) {
            lines.add("Access to this source is denied");
        } else if (pump.intake != null && pump.intake.searching()) {
            lines.add("Finding connected " + source + " sources");
        } else if (tip.end() == PumpIntake.End.FLOWING && !source.isEmpty() && !pump.isPumping()) {
            lines.add("Needs a connected " + source + " source");
        } else if (!source.isEmpty()) {
            lines.add(("Water".equals(source) ? "Pumping water" : "Draining " + source) + " up to "
                + STROKES_PER_SECOND + " buckets per second");
        }
    }
}
