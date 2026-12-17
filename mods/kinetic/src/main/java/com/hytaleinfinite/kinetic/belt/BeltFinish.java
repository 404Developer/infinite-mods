package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.Blocks;

/** The animation owns the direction prefix. A material change leaves both the drive and the cargo in place. */
final class BeltFinish {
    private static final String REVERSE = "Reverse";

    private BeltFinish() {}

    static String read(World world, int x, int y, int z) {
        String state = Blocks.state(world, x, y, z);
        if (state.startsWith(REVERSE)) state = state.substring(REVERSE.length());
        return state.startsWith("Tint") ? state : "";
    }

    static boolean set(World world, int x, int y, int z, String finish) {
        if (finish.equals(read(world, x, y, z))) return true;
        String state = (Blocks.state(world, x, y, z).startsWith(REVERSE) ? REVERSE : "") + finish;
        if (!Blocks.setState(world, x, y, z, state.isEmpty() ? Blocks.DEFAULT_STATE : state)) return false;
        KineticNetworks.of(world).refreshLater(x, y, z);
        return finish.equals(read(world, x, y, z));
    }
}
