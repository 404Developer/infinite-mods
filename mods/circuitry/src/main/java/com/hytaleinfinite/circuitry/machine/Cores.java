package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every frame position accepts any core. A finished machine uses the average of its installed tiers. */
public final class Cores {
    public static final String FRAME = "Circuitry_Machine_Frame";
    private static final List<String> TIERS = List.of(FRAME, "Circuitry_Core_Copper", "Circuitry_Core_Steel",
        "Circuitry_Core_Silicon", "Circuitry_Core_Cobalt", "Circuitry_Core_Carbon", "Circuitry_Core_Prism");
    public static final int MAX_BONUS_SLOTS = TIERS.size() - 1;

    private Cores() {}

    public static void setup() {
        AssemblyPart.registerTiers("circuitry.assembly.frameOrCore", TIERS);
        Inspector.register(Cores::inspect);
    }

    /** The grade of a loose core, including the ordinary frame at tier one. Zero for other parts. */
    public static int tier(@Nullable String id) {
        return id == null ? 0 : TIERS.indexOf(id) + 1;
    }

    /** Read at a controller or a fitted part. No verified cores means ordinary performance. */
    public static float quality(@Nonnull World world, int x, int y, int z) {
        return Math.max(1f, Assemblies.quality(world, BlockPos.pack(x, y, z)));
    }

    /** Every full grade above the ordinary frame unlocks another module on an expandable machine. */
    public static int bonusSlots(@Nonnull World world, int x, int y, int z) {
        return Math.min(MAX_BONUS_SLOTS, (int) quality(world, x, y, z) - 1);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null) {
            return;
        }
        int grade = tier(block.getId());
        if (grade > 0) {
            lines.add("Core tier " + grade + " / " + TIERS.size() + " · Fits any frame outline");
            return;
        }
        Assembly assembly = Assembly.of(block);
        if (assembly == null || assembly.blueprint().spots().stream().noneMatch(spot -> FRAME.equals(spot.part()))) {
            return;
        }
        float rating = Assemblies.quality(world, BlockPos.pack(x, y, z));
        if (rating == 0) {
            if (!Assemblies.of(world).isBuilt(x, y, z)) {
                lines.add("Use a frame or any core in each frame outline");
            }
            return;
        }
        lines.add(String.format(Locale.ROOT, "Core quality %.2f / %d", rating, TIERS.size()));
        if (PoweredMachines.at(world, x, y, z) != null) {
            int extra = bonusSlots(world, x, y, z);
            lines.add("+" + extra + (extra == 1 ? " module slot" : " module slots") + " from cores");
        }
    }
}
