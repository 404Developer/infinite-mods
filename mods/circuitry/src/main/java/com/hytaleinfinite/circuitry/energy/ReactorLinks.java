package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.PipeConnections;
import com.hytaleinfinite.circuitry.reactor.Reactors;

/** Reads the two ends of one physical connection without following a network or sampling its traffic. */
public final class ReactorLinks {
    private ReactorLinks() {}

    public enum Kind { NONE, POWER, FLUID, ITEM }

    public static boolean connected(World world, int x, int y, int z, Direction face) {
        return at(world, x, y, z, face) != Kind.NONE;
    }

    /** The coordinates belong to the exact fitted cell, with the face pointing out of the machine. */
    public static Kind at(World world, int x, int y, int z, Direction face) {
        if (!world.isInThread()) return Kind.NONE;
        int nx = x + face.dx, ny = y + face.dy, nz = z + face.dz;
        var neighbor = Blocks.type(world, nx, ny, nz);
        if (neighbor == null || Blocks.isClear(neighbor)) return Kind.NONE;

        // The cable renderer uses this same sided test, including the linked layer's power switch.
        if (EnergyCable.of(neighbor) != null) {
            return BlockEntities.get(EnergyCable.getComponentType(), world, nx, ny, nz) != null
                && plant(world, x, y, z) && EnergyLookup.connects(world, x, y, z, face) ? Kind.POWER : Kind.NONE;
        }
        var pipe = PipeConnections.at(world, nx, ny, nz, face.opposite());
        if (pipe == null || !plant(world, x, y, z)) return Kind.NONE;
        return switch (pipe) {
            case FLUID -> FluidLookup.find(world, x, y, z, face) != null ? Kind.FLUID : Kind.NONE;
            case ITEM -> ItemLookup.find(world, x, y, z, face) != null ? Kind.ITEM : Kind.NONE;
        };
    }

    // Resolve only after finding a real line. The lookup still needs the original cell and world face.
    private static boolean plant(World world, int x, int y, int z) {
        var cell = Blocks.type(world, x, y, z);
        if (cell == null || Blocks.isClear(cell)) return false;
        long base = Blocks.base(world, x, y, z);
        var layer = Blocks.withoutState(Blocks.type(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)));
        return layer != null && (Reactors.REACTOR.equals(layer.getId()) || Reactors.RING.equals(layer.getId())
            || Reactors.RECLAIMER.equals(layer.getId()));
    }
}
