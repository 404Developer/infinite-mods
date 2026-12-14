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
import java.util.List;

/** A renewable water source feeds the pump above it. No terrain or fluid blocks are changed. */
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

    private static boolean sourceBelow(World world, int x, int y, int z) {
        Fluid below = y > 0 ? Fluids.fluid(world, x, y - 1, z) : null;
        return Fluids.isWater(below) && Fluids.isSource(below);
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
        for (long pos : pumps.positions(world)) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            FluidPump pump = FluidPump.at(world, x, y, z);
            if (pump == null) {
                continue;
            }
            boolean enabled = SignalInputs.level(world, x, y, z) == 0
                && pump.getAmount() >= FluidPump.COST && sourceBelow(world, x, y, z);
            pump.pumping = enabled && pump.collect(strokes);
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
        FluidPort water = pump.fluidPort(null);
        lines.add("Water " + Format.number(water.amount()) + " / " + Format.number(water.capacity()) + " mB");
        if (SignalInputs.level(world, x, y, z) > 0) {
            lines.add("Paused by a signal");
        } else if (!pump.hasRoom()) {
            lines.add("Needs room for a bucket. Set a fluid pipe to extract.");
        } else if (!sourceBelow(world, x, y, z)) {
            lines.add("Place directly above a water source");
        } else if (pump.getAmount() < FluidPump.COST) {
            lines.add("Needs " + FluidPump.COST + " E per bucket");
        } else {
            lines.add("Pumping up to " + STROKES_PER_SECOND + " buckets per second");
        }
    }
}
