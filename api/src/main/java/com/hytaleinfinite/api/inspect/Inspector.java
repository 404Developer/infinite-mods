package com.hytaleinfinite.api.inspect;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;

/**
 * What the Infinite Probe tells a player about a block. Every mod can add its own lines: a
 * machine's progress, a tank's contents, a cable's load.
 */
public final class Inspector {
    /**
     * Adds lines about the block that has its place at x, y, z, if it knows anything about it. Called
     * on the world's thread.
     */
    @FunctionalInterface
    public interface Contributor {
        void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines);
    }

    private static final List<Contributor> CONTRIBUTORS = new CopyOnWriteArrayList<>();

    private Inspector() {}

    /** Use the same speed colours at the probe and at the command line. */
    public static Message message(String prefix, String line) {
        var message = Message.raw(prefix + line);
        if (line.startsWith("Speed: ")) {
            for (var tier : DriveRules.Tier.values()) {
                if (tier != DriveRules.Tier.NONE && line.endsWith(" · " + tier.label())) return message.color(tier.colour());
            }
        }
        return message;
    }

    public static void register(@Nonnull Contributor contributor) {
        Registrations.add(CONTRIBUTORS, contributor);
    }

    @Nonnull
    public static List<String> inspect(@Nonnull World world, int x, int y, int z) {
        List<String> lines = new ArrayList<>();
        long base = Blocks.base(world, x, y, z);
        for (Contributor contributor : CONTRIBUTORS) {
            contributor.inspect(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base), lines);
        }
        return lines;
    }
}
