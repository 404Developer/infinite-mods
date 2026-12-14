package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** Fluid settings for the Infinite Wrench. */
public final class FluidPipeInteraction {
    private FluidPipeInteraction() {}

    /** Use the nearest connected port, so a pipe with just one can be used anywhere. */
    @Nullable
    public static String use(World world, int x, int y, int z, BlockHit hit) {
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null) {
            return null;
        }
        Direction side = null;
        FluidPort port = null;
        double best = -Double.MAX_VALUE;
        for (Direction d : Direction.ALL) {
            double toward = hit.x() * d.dx + hit.y() * d.dy + hit.z() * d.dz;
            if (!pipe.open(d) || toward < best || toward == best && d != hit.face()) {
                continue;
            }
            FluidPort candidate = FluidLookup.find(world, x + d.dx, y + d.dy, z + d.dz, d.opposite());
            if (candidate != null) {
                side = d;
                port = candidate;
                best = toward;
            }
        }
        if (side == null) {
            return "none";
        }
        if (!pipe.pulls(side) && !port.canExtract()) {
            return "insertOnly";
        }
        pipe.togglePull(side);
        FluidTransport.changed(world, x, y, z);
        return pipe.pulls(side) ? "pull" : "deliver";
    }

    /** Either end can reopen a joint, including one closed before its other pipe was placed. */
    public static boolean toggleConnection(World world, int x, int y, int z, Direction face) {
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null) {
            return false;
        }
        int nx = x + face.dx, ny = y + face.dy, nz = z + face.dz;
        FluidPipe other = FluidPipe.at(world, nx, ny, nz);
        boolean open = !pipe.open(face);
        if (other != null && !other.open(face.opposite())) {
            other.setOpen(face.opposite(), true);
            FluidTransport.changed(world, nx, ny, nz);
            open = true;
        }
        pipe.setOpen(face, open);
        FluidTransport.changed(world, x, y, z);
        return open;
    }
}
