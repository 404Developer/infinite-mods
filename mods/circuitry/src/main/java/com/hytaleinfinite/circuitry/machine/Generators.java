package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Each tick: every generator burns its fuel, and gives energy to what's on those of its sides that
 * export. It's in its state {@value #BURNING} while it's lit.
 */
public final class Generators {
    public static final String BURNING = "Burning";

    private static ComponentType<ChunkStore, Generator> type;

    private final BlockTracker generators;

    public Generators(@Nonnull ComponentType<ChunkStore, Generator> componentType, @Nonnull BlockTracker generators) {
        type = componentType;
        this.generators = generators;
    }

    /** The generator at a block, or null if there's none. */
    @Nullable
    public static Generator at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** The two sockets are at floor height, centred on the controller and the opposite wall. */
    static Direction front(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    public void tick(@Nonnull World world) {
        double seconds = 1.0 / Math.max(1, world.getTps());
        for (long pos : generators.positions(world)) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Generator generator = at(world, x, y, z);
            String idle = Assemblies.idleState(world, x, y, z);
            if (generator == null) {
                continue;
            }
            if (idle == null) {
                if (generator.large()) {
                    generator.modules(null, null);
                    generator.burn(seconds, true, null);
                }
                continue;
            }
            SteamBoiler.Jackets boilers = null;
            if (generator.large()) {
                Direction face = front(world, x, y, z);
                boilers = SteamTurbines.jackets(world, x, y, z, face, true);
                generator.modules(MachineModule.mounted(world, x, y, z, face),
                    MachineModule.mounted(world, x - face.dx * 2, y, z - face.dz * 2, face.opposite()));
            }
            boolean changed = generator.burn(seconds, generator.large() && SignalInputs.level(world, x, y, z) > 0, boilers);
            long given = generator.available() > 0 ? EnergyLookup.pushToNeighbours(world, x, y, z, generator.available()) : 0;
            if (given > 0) {
                generator.extract(given, false);
                changed = true;
            }
            if (changed) {
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, generator.isLit() ? BURNING : idle);
        }
    }

    /** What the probe says of a generator. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Generator generator = at(world, x, y, z);
        if (generator != null && Assemblies.isReady(world, x, y, z)) {
            generator.inspect(lines);
        }
    }
}
