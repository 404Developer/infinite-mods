package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Loaded only with the real Circuitry plugin. */
final class VendingPipes {
    static void start(World world, long source, boolean liquid) {
        long p = offset(source, EAST);
        String reply = PipeInteraction.adjust(world, x(p), y(p), z(p), new BlockHit(WEST, -.5, 0, 0));
        if (reply == null || !(liquid ? FluidPipe.at(world, x(p), y(p), z(p)).pulls(WEST)
                : ItemPipe.at(world, x(p), y(p), z(p)).pulls(WEST)))
            throw new AssertionError("Circuitry pull at " + p + " / " + reply);
    }
}
