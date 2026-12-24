package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import java.util.List;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;

/** Fluid settings for the Infinite Wrench. */
public final class FluidPipeInteraction {
    private FluidPipeInteraction() {}

    public static String adjust(World world, int x, int y, int z, FluidPipe pipe, BlockHit hit) {
        return adjust(world, x, y, z, pipe, hit, pos -> true);
    }

    public static String adjust(World world, int x, int y, int z, FluidPipe pipe, BlockHit hit, LongPredicate inReach) {
        if (!world.isInThread() || pipe == null || pipe != FluidPipe.at(world, x, y, z)) {
            return "circuitry.fluidRouting.none";
        }
        Direction side = WrenchInteraction.nearestEnd(hit, d ->
            FluidPipe.at(world, x + d.dx, y + d.dy, z + d.dz) != null
                || PortableTank.at(world, x + d.dx, y + d.dy, z + d.dz) != null
                || FluidLookup.find(world, x + d.dx, y + d.dy, z + d.dz, d.opposite()) != null);
        if (side == null) {
            return "circuitry.fluidRouting.none";
        }
        int nx = x + side.dx, ny = y + side.dy, nz = z + side.dz;
        PortableTank tank = PortableTank.at(world, nx, ny, nz);
        SideMode flow = tank == null ? null : tank.valve();
        if (flow == SideMode.OFF) {
            pipe.follow(side, flow);
            return "circuitry.routing.sealed";
        }
        var ports = FluidLookup.findAll(world, nx, ny, nz, side.opposite());
        if (ports.isEmpty()) {
            pipe.follow(side, flow);
            return toggleConnection(world, x, y, z, pipe, side) ? "circuitry.routing.open" : "circuitry.routing.closed";
        }

        return adjustEnd(world, x, y, z, pipe, side, ports, flow, inReach);
    }

    /** Use the exact pipe behind a clicked fluid port. Never pick an unrelated arm at a junction. */
    @Nullable
    public static String adjustHost(World world, int x, int y, int z, Direction face, FluidPipe pipe, LongPredicate inReach) {
        int px = x + face.dx, py = y + face.dy, pz = z + face.dz;
        if (!world.isInThread() || pipe == null || pipe != FluidPipe.at(world, px, py, pz)
                || PortableTank.at(world, x, y, z) != null) {
            return null;
        }
        var ports = FluidLookup.findAll(world, x, y, z, face);
        if (ports.isEmpty()) {
            return null;
        }
        return inReach.test(BlockPos.pack(px, py, pz))
            ? adjustEnd(world, px, py, pz, pipe, face.opposite(), ports, null, inReach)
            : "circuitry.routing.unavailable";
    }

    private static String adjustEnd(World world, int x, int y, int z, FluidPipe pipe, Direction side,
                                    List<FluidPort> ports, @Nullable SideMode flow, LongPredicate inReach) {
        int nx = x + side.dx, ny = y + side.dy, nz = z + side.dz;
        boolean insert = ports.stream().anyMatch(FluidPort::canInsert);
        boolean extract = ports.stream().anyMatch(FluidPort::canExtract);
        pipe.followPort(side, flow, extract);
        if (!insert && !extract) {
            return "circuitry.routing.unavailable";
        }
        SideMode current = !pipe.open(side) ? SideMode.OFF : pipe.pulls(side) ? SideMode.EXPORT : SideMode.IMPORT;
        boolean switchStorage = flow == SideMode.IMPORT && current == SideMode.IMPORT;
        if (switchStorage && (!inReach.test(BlockPos.pack(nx, ny, nz))
                || !StorageUse.setFlow(world, nx, ny, nz, SideMode.BOTH))) {
            return "circuitry.routing.unavailable";
        }
        SideMode next = switchStorage ? SideMode.EXPORT : current.next(insert, extract, false);
        pipe.setMode(side, next);
        FluidTransport.changed(world, x, y, z);
        if (switchStorage) {
            return "circuitry.routing.storagePull";
        }
        if (next == SideMode.OFF) {
            return "circuitry.routing.closed";
        }
        return next.out() ? "circuitry.fluidRouting.pull" : "circuitry.fluidRouting.deliver";
    }

    /** A bare control may only reverse a connected machine end. Never change the tank valve. */
    @Nullable
    public static String toggleExtraction(World world, int x, int y, int z, FluidPipe pipe, Direction side) {
        int nx = x + side.dx, ny = y + side.dy, nz = z + side.dz;
        var tank = PortableTank.at(world, nx, ny, nz);
        if (!world.isInThread() || pipe != FluidPipe.at(world, x, y, z) || !pipe.open(side)
                || tank != null && tank.valve() != SideMode.BOTH
                || FluidLookup.findAll(world, nx, ny, nz, side.opposite()).stream().noneMatch(FluidPort::canExtract)) {
            return null;
        }
        pipe.followPort(side, tank == null ? null : tank.valve(), true);
        boolean pull = !pipe.pulls(side);
        pipe.setMode(side, pull ? SideMode.EXPORT : SideMode.IMPORT);
        FluidTransport.changed(world, x, y, z);
        return pull ? "circuitry.fluidRouting.pull" : "circuitry.routing.passive";
    }

    /** Either end can reopen a joint, including one closed before its other pipe was placed. */
    private static boolean toggleConnection(World world, int x, int y, int z, FluidPipe pipe, Direction face) {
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
