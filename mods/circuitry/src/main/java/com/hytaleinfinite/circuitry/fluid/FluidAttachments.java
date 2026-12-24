package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.List;
import javax.annotation.Nullable;

/** Resolve the connection on the world thread so breaking a part stops work immediately. */
public final class FluidAttachments {
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private FluidAttachments() {}

    public static void setup(JavaPlugin plugin) {
        FluidAttachment.type = plugin.getChunkStoreRegistry().registerComponent(
            FluidAttachment.class, FluidAttachment.ID, FluidAttachment.CODEC);
        CarriedComponent.register("Circuitry_Fluid_Attachment", FluidAttachment.type);
        FluidLookup.registerComponent(FluidAttachment.type);
        Inspector.register(FluidAttachments::inspect);
    }

    public static void start(JavaPlugin plugin) {
        BlockTracker tracker = new BlockTracker(FluidAttachment.type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(world -> {
            for (long pos : tracker.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                FluidAttachment inlet = FluidAttachment.at(world, x, y, z);
                if (inlet != null) {
                    boolean linked = controller(world, x, y, z) != null;
                    Blocks.setState(world, x, y, z, !linked ? Blocks.DEFAULT_STATE : inlet.ready() ? "Ready" : "Linked");
                }
            }
        });
    }

    /** An inlet between two machines belongs to just one, independent of their tick order. */
    @Nullable
    private static Direction controller(World world, int x, int y, int z) {
        for (Direction side : SIDES) {
            int nx = x + side.dx, nz = z + side.dz;
            PoweredMachine other = PoweredMachines.at(world, nx, y, nz);
            if (other != null && other.isCentrifuge() && Assemblies.isReady(world, nx, y, nz)) {
                return side;
            }
        }
        return null;
    }

    /** Only valid for this tick. Prefer the current recipe's reagent, then the fullest matching inlet. */
    @Nullable
    public static Feed find(World world, int x, int y, int z, @Nullable Feed best,
                            java.util.function.ToIntFunction<FluidAttachment> priority) {
        int rank = best == null ? -1 : priority.applyAsInt(best.inlet);
        for (Direction side : SIDES) {
            int nx = x + side.dx, nz = z + side.dz;
            FluidAttachment inlet = FluidAttachment.at(world, nx, y, nz);
            if (inlet == null || controller(world, nx, y, nz) != side.opposite()) continue;
            int score = priority.applyAsInt(inlet);
            if (best == null || score > rank || score == rank && inlet.amount() > best.inlet.amount()) {
                best = new Feed(world, nx, y, nz, inlet);
                rank = score;
            }
        }
        return best;
    }

    public record Feed(World world, int x, int y, int z, FluidAttachment inlet) {
        public boolean spendBucket() {
            return spend("Water", 1000);
        }

        public boolean spend(String fluid, int amount) {
            if (!inlet.spend(fluid, amount)) {
                return false;
            }
            BlockEntities.markChanged(world, x, y, z);
            return true;
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        FluidAttachment inlet = FluidAttachment.at(world, x, y, z);
        if (inlet != null) {
            Direction side = controller(world, x, y, z);
            lines.add(side == null ? "Place beside the base of a built Centrifuge" : "Feeding Centrifuge to the " + side.name());
            lines.add((inlet.amount() > 0 ? com.hytaleinfinite.api.fluid.FluidContainers.name(inlet.fluid()) : "Empty") + " " + Format.number(inlet.amount()) + " / " + Format.number(inlet.capacity()) + " mB");
            lines.add("One concentrate yields two crystals in water or three in sulfuric acid");
        }
    }
}
