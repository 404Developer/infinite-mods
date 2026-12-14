package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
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
import com.hytaleinfinite.api.world.Fluids;
import java.util.Arrays;
import java.util.List;

/** Water is renewable. Each bucket of lava consumes one connected source. */
public final class Pumps {
    private static final String PUMP = "Circuitry_Fluid_Pump";
    private static final int STROKES_PER_SECOND = 4;

    private Pumps() {}

    public static void setup(JavaPlugin plugin) {
        FluidPump.type = plugin.getChunkStoreRegistry().registerComponent(FluidPump.class, FluidPump.ID, FluidPump.CODEC);
        EnergyLookup.registerComponent(FluidPump.type);
        FluidLookup.registerComponent(FluidPump.type);
        SignalInputs.register(PUMP);
        Inspector.register(Pumps::inspect);
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new KeepEnergy<>(FluidPump.type, PUMP, FluidPump::setEnergy) {});
        BlockTracker pumps = new BlockTracker(FluidPump.type) {};
        registry.registerSystem(pumps);
        WorldTicks.register(world -> tick(world, pumps));
    }

    private static String sourceBelow(World world, int x, int y, int z) {
        Fluid below = y > 0 ? Fluids.fluid(world, x, y - 1, z) : null;
        if (!Fluids.isSource(below)) {
            return "";
        }
        return Fluids.isWater(below) ? "Water" : "Lava_Source".equals(below.getId()) ? "Lava" : "";
    }

    private static boolean pump(World world, long pos, FluidPump pump, String fluid, int strokes) {
        boolean collected = false;
        for (int i = 0; i < strokes && pump.canCollect(fluid); i++) {
            if ("Lava".equals(fluid)) {
                if (pump.intake == null) {
                    pump.intake = new LavaIntake(BlockPos.offset(pos, 0, -1, 0));
                }
                if (!pump.intake.ready(world)) {
                    break;
                }
                if (!pump.intake.drain(world)) {
                    pump.intake = null;
                    break;
                }
                if (pump.intake.empty()) {
                    pump.intake = null;
                }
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
        int strokes = (int) (Math.floorDiv(now, rate) - Math.floorDiv(now - STROKES_PER_SECOND, rate));
        if (strokes == 0) {
            return;
        }
        long[] positions = pumps.positions(world);
        // When pumps share a finite pool, the same intake gets first pick every time.
        Arrays.sort(positions);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            FluidPump pump = FluidPump.at(world, x, y, z);
            if (pump == null) {
                continue;
            }
            String fluid = sourceBelow(world, x, y, z);
            boolean enabled = SignalInputs.level(world, x, y, z) == 0 && pump.getAmount() >= FluidPump.COST && !fluid.isEmpty();
            if (!"Lava".equals(fluid)) {
                pump.intake = null;
            }
            pump.pumping = enabled && pump(world, pos, pump, fluid, strokes);
            if (!enabled) {
                pump.runningUntil = 0;
            } else if (pump.pumping) {
                // Keep moving between half-bucket pipe pulls, without spending energy while blocked.
                pump.runningUntil = tick + 2L * rate;
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, tick < pump.runningUntil ? "Running" : Blocks.DEFAULT_STATE);
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        FluidPump pump = FluidPump.at(world, x, y, z);
        if (pump == null) {
            return;
        }
        FluidPort tank = pump.fluidPort(null);
        String source = sourceBelow(world, x, y, z);
        String contents = tank.amount() == 0 ? "Empty" : tank.fluid();
        lines.add(contents + " " + Format.number(tank.amount()) + " / " + Format.number(tank.capacity()) + " mB");
        if (SignalInputs.level(world, x, y, z) > 0) {
            lines.add("Paused by a signal");
        } else if (!pump.hasRoom()) {
            lines.add("Needs room for a bucket. Set a fluid pipe to extract.");
        } else if (source.isEmpty()) {
            lines.add("Place directly above a water or lava source");
        } else if (tank.amount() > 0 && !source.equals(tank.fluid())) {
            lines.add("Drain the remaining " + tank.fluid() + " before pumping " + source);
        } else if (pump.getAmount() < FluidPump.COST) {
            lines.add("Needs " + FluidPump.COST + " E per bucket");
        } else {
            lines.add(("Lava".equals(source) ? "Draining lava" : "Pumping water") + " up to "
                + STROKES_PER_SECOND + " buckets per second");
        }
    }
}
