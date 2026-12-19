package com.hytaleinfinite.circuitry.monitor;

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** Measurements leave through the outer face, including when the reader is on a floor or ceiling. */
public final class MachineReaders {
    private static final String BLOCK = "Circuitry_Machine_Reader";

    private MachineReaders() {}

    public static void setup(JavaPlugin plugin) {
        MachineReader.type = plugin.getChunkStoreRegistry().registerComponent(
            MachineReader.class, MachineReader.ID, MachineReader.CODEC);
        CarriedComponent.register(BLOCK, MachineReader.type);
        plugin.getCodecRegistry(Interaction.CODEC).register(BLOCK, ReaderInteraction.class, ReaderInteraction.CODEC);
        SignalOutputs.register(BLOCK, MachineReaders::sample);
        Inspector.register(MachineReaders::inspect);
    }

    public static void start(JavaPlugin plugin) {
        BlockTracker readers = new BlockTracker(MachineReader.type) {};
        plugin.getChunkStoreRegistry().registerSystem(readers);
        WorldTicks.register(world -> {
            for (long pos : readers.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                MachineReader reader = MachineReader.at(world, x, y, z);
                if (reader != null) {
                    reader.display(world, x, y, z);
                }
            }
        });
    }

    private static SignalOutputs.Output sample(World world, int x, int y, int z) {
        MachineReader reader = MachineReader.at(world, x, y, z);
        Direction mount = MachineReader.mount(world, x, y, z);
        int level = reader == null ? 0 : reader.sample(world, x, y, z, mount);
        return new SignalOutputs.Output(level, mount.opposite());
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        MachineReader reader = MachineReader.at(world, x, y, z);
        if (reader == null) {
            return;
        }
        Reading value = reader.reading();
        if (value == null) {
            lines.add(MachineReader.label(reader.mode()) + " · No reading from the attached block");
        } else {
            String prefix = reader.mode() == Kind.AUTO ? "Auto · " : "";
            lines.add(prefix + MachineReader.label(value.kind()) + " " + value.percent() + "%");
        }
        lines.add("Output " + (value == null ? 0 : value.level()) + " / 15");
    }
}
