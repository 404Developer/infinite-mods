package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyStorage;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** A live cycle gauge paired with the machine's actual reserve and six side controls. */
abstract class ServicePage<T extends EnergyStorage> extends GaugePage<T> {
    ServicePage(PlayerRef player, World world, Vector3i base, String layout, Finder<T> finder) {
        super(player, world, base, layout, finder);
    }

    protected final void cycle(@Nonnull View view, boolean active, float share, float incoming, float spent) {
        showRate(view, "#Used", spent);
        progress(view, active, share, incoming);
    }

    protected final void progress(@Nonnull View view, boolean active, float share, float incoming) {
        showTop(view, active ? driveFrame() : 0);
        showRate(view, "#In", incoming);
        view.text("#Capacity", "/ " + Format.number(block().getCapacity()) + " E");
        float fraction = Math.clamp(share, 0f, 1f);
        int lit = fraction == 1 ? STEPS : Math.min(STEPS - 1, (int) Math.ceil(fraction * STEPS));
        showLit(view, "#Progress", STEPS, lit);
        view.text("#Percent", (int) (100 * fraction) + "%");
    }
}
