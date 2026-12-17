package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.Blocks;

/** The animation owns the direction prefix. A material change leaves both the drive and the cargo in place. */
final class BeltFinish {
    private static final String REVERSE = "Reverse";

    private BeltFinish() {}

    static String colour(String finish) {
        String tone = finish.substring(0, finish.length() - cover(finish).length());
        return "Tint".equals(tone) ? "" : tone;
    }

    static String cover(String finish) {
        int start = Math.max(finish.indexOf("Case"), finish.indexOf("Auto"));
        return start < 0 ? "" : finish.substring(start);
    }

    static String combine(String colour, String cover) {
        return colour.isEmpty() && !cover.isEmpty() ? "Tint" + cover : colour + cover;
    }

    static void tunnel(World world, int x, int y, int z) {
        if (Blocks.sectionRef(world, x, y + 1, z) == null) return;
        var gate = BeltGate.at(world, x, y + 1, z);
        String old = read(world, x, y, z);
        if (cover(old).startsWith("Case")) return;
        String auto = gate == null || gate.funnel() ? ""
            : gate.kind() == BeltGate.Kind.SORTER ? "AutoGilt" : "AutoRiveted";
        if (!cover(old).equals(auto)) set(world, x, y, z, combine(colour(old), auto));
    }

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
