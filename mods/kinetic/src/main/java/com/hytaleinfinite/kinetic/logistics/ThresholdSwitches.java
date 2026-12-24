package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.kinetic.ui.ThresholdPage;
import java.util.List;

/** The screen, model and probe share one reading from the signal clock. */
public final class ThresholdSwitches {
    private ThresholdSwitches() {}

    public static void setup(JavaPlugin plugin) {
        ThresholdSwitch.type = plugin.getChunkStoreRegistry().registerComponent(
            ThresholdSwitch.class, ThresholdSwitch.ID, ThresholdSwitch.CODEC);
        IdleStock.register(ThresholdSwitch.type, false, sensor -> !sensor.latched() && !sensor.powered()
            && sensor.reading() == null, "Kinetic_Threshold_Switch");
        SignalOutputs.register("Kinetic_Threshold_Switch", ThresholdSwitches::sample);
        MountedControl.register("Kinetic_Threshold_Switch", MountedControl.Kind.THRESHOLD);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, ThresholdPage.class, ThresholdPage.ID, ThresholdPage::open);
        Inspector.register(ThresholdSwitches::inspect);
    }

    public static void start(JavaPlugin plugin) {
        BlockTracker switches = new BlockTracker(ThresholdSwitch.type) {};
        plugin.getChunkStoreRegistry().registerSystem(switches);
        WorldTicks.register(world -> {
            if (!SignalInputs.hasDriver() && world.getTick() % Math.max(1, world.getTps() / 4) == 0) {
                for (long pos : switches.positions(world)) {
                    sample(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                }
            }
        });
    }

    private static Direction target(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
    }

    private static SignalOutputs.Output sample(World world, int x, int y, int z) {
        Direction face = target(world, x, y, z);
        ThresholdSwitch sensor = ThresholdSwitch.at(world, x, y, z);
        if (sensor == null) {
            return SignalOutputs.Output.except(0, face);
        }
        int tx = x + face.dx, ty = y + face.dy, tz = z + face.dz;
        Reading next = sensor.measure(world, tx, ty, tz, face.opposite());
        boolean loaded = next != null || Blocks.sectionRef(world, tx, ty, tz) != null;
        if (sensor.update(next, loaded)) {
            BlockEntities.markChanged(world, x, y, z);
        }
        boolean powered = sensor.powered();
        double fill = next == null ? 0 : next.fraction();
        int bars = fill == 0 ? 0 : 1 + (int) (fill * 4);
        String state = bars == 0 ? (powered ? "On" : Blocks.DEFAULT_STATE) : (powered ? "On" : "Level") + bars;
        Blocks.setState(world, x, y, z, state);
        return SignalOutputs.Output.except(powered ? 15 : 0, face);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        ThresholdSwitch sensor = ThresholdSwitch.at(world, x, y, z);
        if (sensor == null) {
            return;
        }
        Direction face = target(world, x, y, z);
        Reading reading = sensor.reading();
        lines.add("Reading " + face + " · " + (reading == null ? sensor.kind() + " unavailable"
            : reading.kind() + " " + sensor.amountText() + (sensor.unit() == ThresholdSwitch.Unit.PERCENT ? "" : sensor.unit().suffix) + (sensor.kind() == SignalReadings.Kind.AUTO ? " (auto)" : "")));
        lines.add("Low " + sensor.low() + " · High " + sensor.high() + sensor.unit().suffix + (sensor.inverted() ? " · Inverted" : ""));
        if (sensor.filtered()) lines.add("Filter · " + sensor.description("en-US"));
        lines.add("Other sides · " + (sensor.powered() ? 15 : 0) + " / 15");
    }
}
