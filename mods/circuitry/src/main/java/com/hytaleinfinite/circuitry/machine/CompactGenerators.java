package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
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
import java.util.Set;
import javax.annotation.Nullable;

/** Both generator towers use a frame above the controller and export through either block. */
public final class CompactGenerators {
    public static final String BIO = "Circuitry_Bio_Generator";
    public static final String LAVA = "Circuitry_Lava_Generator";
    private static ComponentType<ChunkStore, CompactGenerator> type;

    private CompactGenerators() {}

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(CompactGenerator.class, CompactGenerator.ID, CompactGenerator.CODEC);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        FluidLookup.registerComponent(type);
        Inspector.register((world, x, y, z, lines) -> {
            var generator = at(world, x, y, z);
            if (generator != null && Assemblies.isReady(world, x, y, z)) {
                generator.inspect(lines);
            }
        });
        for (String id : Set.of(BIO, LAVA)) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var generator = at(world, x, y, z);
                if (generator == null) {
                    return null;
                }
                return switch (kind) {
                    case ACTIVITY -> new SignalReadings.Reading(kind, generator.generating() ? 1 : 0, 1);
                    case ITEMS -> generator.lava() ? null : SignalReadings.inventory(generator.fuel());
                    default -> null;
                };
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, Set.of(BIO, LAVA), CompactGenerator::setEnergy) {});
        registry.registerSystem(new ScatterOnBreak<>(type, CompactGenerator::contents) {});
        BlockTracker tracker = new BlockTracker(type) {};
        registry.registerSystem(tracker);
        WorldTicks.register(world -> tick(world, tracker));
    }

    @Nullable
    public static CompactGenerator at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    private static void tick(World world, BlockTracker tracker) {
        double seconds = 1.0 / Math.max(1, world.getTps());
        for (long pos : tracker.positions(world)) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var generator = at(world, x, y, z);
            if (generator == null) {
                continue;
            }
            String idle = Assemblies.idleState(world, x, y, z);
            boolean disabled = idle == null || SignalInputs.level(world, x, y, z) > 0;
            boolean changed = generator.tick(seconds, disabled);
            if (idle == null) {
                continue;
            }
            if (!disabled && generator.available() > 0) {
                long sent = EnergyLookup.pushToNeighbours(world, x, y, z, generator.available());
                if (sent > 0) {
                    generator.extract(sent, false);
                    changed = true;
                }
            }
            if (changed) {
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, generator.generating() ? Generators.BURNING : idle);
        }
    }
}
