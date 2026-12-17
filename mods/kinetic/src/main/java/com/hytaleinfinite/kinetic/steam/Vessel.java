package com.hytaleinfinite.kinetic.steam;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.mixing.Burners;
import javax.annotation.Nullable;

/** A shared tank port identifies one square footprint for as long as that tank stays assembled. */
record Vessel(FluidPort port, int x, int y, int z, int width) {
    @Nullable
    private static FluidPort port(World world, int x, int y, int z) {
        KineticTank tank = KineticTank.at(world, x, y, z);
        return tank == null ? null : tank.fluidPort(null);
    }

    @Nullable
    static Vessel behind(World world, int x, int y, int z, Direction front, @Nullable Vessel previous) {
        if (front.dy != 0) {
            return null;
        }
        x -= front.dx;
        z -= front.dz;
        FluidPort port = port(world, x, y, z);
        // A creative source or drain is one-way. A retired volume has neither capability.
        if (port == null || !port.canInsert() || !port.canExtract()) {
            return null;
        }
        if (previous != null && previous.port == port) {
            return previous;
        }
        while (y > 0 && port(world, x, y - 1, z) == port) {
            y--;
        }
        while (port(world, x - 1, y, z) == port) {
            x--;
        }
        while (port(world, x, y, z - 1) == port) {
            z--;
        }
        int width = 1;
        while (port(world, x + width, y, z) == port) {
            width++;
        }
        return new Vessel(port, x, y, z, width);
    }

    record Heat(int levels, boolean passive) {}

    Heat heat(World world) {
        int heat = 0;
        boolean warm = false;
        if (y > 0) {
            for (int dx = 0; dx < width; dx++) {
                for (int dz = 0; dz < width; dz++) {
                    int bx = x + dx, bz = z + dz;
                    var burner = Burners.at(world, bx, y - 1, bz);
                    if (burner != null) {
                        switch (burner.heat()) {
                            case FADING, LIT -> heat++;
                            case HOT -> heat += 2;
                            case COLD -> warm = true;
                        }
                    } else if (!warm && heat == 0) {
                        var source = Airing.at(world, bx, y - 1, bz);
                        var block = Blocks.withoutState(Blocks.type(world, bx, y - 1, bz));
                        warm = source == Airing.SMOKING || source == Airing.BLASTING
                            || block != null && block.getId().contains("Magma") && !block.getId().contains("Cooled");
                    }
                }
            }
        }
        // Passive sources cannot be stacked or added to fuelled heat.
        return new Heat(heat, warm && heat == 0);
    }
}
