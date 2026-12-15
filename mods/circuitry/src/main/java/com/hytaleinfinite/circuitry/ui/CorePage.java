package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.machine.Cores;
import java.util.Locale;
import java.util.Objects;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** The nameplate lights up only for assemblies with a verified set of graded parts. */
abstract class CorePage extends BlockScreen {
    private static final int GRADES = Cores.MAX_BONUS_SLOTS + 1;

    CorePage(PlayerRef player, World world, Vector3i block, String layout) {
        super(player, world, block, layout);
    }

    @Nonnull
    protected final String words(@Nonnull String key) {
        return Objects.requireNonNullElse(
            I18nModule.get().getMessage(playerRef.getLanguage(), "circuitry.customUI." + key), key);
    }

    protected final float coreQuality() {
        // Use the assembly's raw value. The ordinary performance fallback would invent a grade.
        return Assemblies.quality(world, BlockPos.pack(x, y, z));
    }

    protected static String rating(float quality) {
        return String.format(Locale.ROOT, "%.2f", quality);
    }

    @Override
    protected void show(@Nonnull View view) {
        float quality = coreQuality();
        view.visible("#CoreGauge", quality > 0);
        if (quality > 0) {
            view.text("#CoreQuality", words("core.quality").replace("{quality}", rating(quality))
                .replace("{max}", Integer.toString(GRADES)));
            // Only whole grades unlock slots. The label preserves fractional progress.
            showLit(view, "#Grade", GRADES, (int) quality);
        }
    }

    /** Lights the first so many of a row of parts, whose names are all this and a number from 1. */
    protected static void showLit(@Nonnull View view, @Nonnull String parts, int count, int lit) {
        for (int part = 1; part <= count; part++) {
            view.visible(parts + part, part <= lit);
        }
    }
}
