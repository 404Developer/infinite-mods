package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** The reserve display and graduated sight glasses on the turbine and field machines. */
abstract class GaugePage<T extends EnergyStorage> extends EnergyScreen<T> {
    protected static final int STEPS = 12;

    GaugePage(PlayerRef player, World world, Vector3i pos, String id, Finder<T> finder) {
        super(player, world, pos, id, 6, finder);
    }

    /** One lit division for the first drop, all twelve only for a full tank. */
    protected static void showTank(View view, String field, FluidPort tank) {
        int amount = tank.amount();
        int capacity = tank.capacity();
        int lit = amount <= 0 ? 0 : amount >= capacity ? STEPS
            : Math.min(STEPS - 1, Math.ceilDiv(amount * STEPS, capacity));
        showLit(view, field, STEPS, lit);
        view.text(field + "Amount", Format.number(amount) + " / " + Format.number(capacity) + " mB");
    }
}
