package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.machine.SteamTurbine;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Live steam supply, condensate return, rotor performance and power export. */
public final class SteamTurbinePage extends GaugePage<SteamTurbine> {
    public static final String ID = SteamTurbines.TURBINE;
    private static final int LOAD_STEPS = 20;
    private static final int FULL_SPEED = 25;

    private SteamTurbinePage(PlayerRef player, World world, Vector3i base) {
        super(player, world, base, ID, SteamTurbines::at);
    }

    @Nullable
    public static SteamTurbinePage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        Vector3i base = SteamTurbines.controller(world, block.x, block.y, block.z);
        if (base == null) {
            return null;
        }
        SteamTurbinePage page = new SteamTurbinePage(player, world, base);
        return page.isThere() ? page : null;
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        SteamTurbine turbine = block();
        showTop(view, turbine.working() ? driveFrame() : 0);
        showTank(view, "#Steam", turbine.steam());
        showTank(view, "#Water", turbine.water());
        view.text("#SteamRate", Format.number(turbine.steamPerTick()) + " mB/t");
        view.text("#WaterRate", Format.number(turbine.waterPerTick()) + " mB/t");
        showLit(view, "#Load", LOAD_STEPS, (int) Math.ceil(turbine.speed() * LOAD_STEPS / FULL_SPEED));
        view.text("#Speed", Format.number(turbine.speed()) + "×");
        view.text("#Efficiency", Format.number(turbine.efficiency() * 100) + "%");
        view.text("#Chain", Integer.toString(turbine.chainSize()));
        view.text("#Transfer", Format.number(turbine.outputLimit()) + " E/t");
        showRate(view, "#Made", turbine.madePerTick());
        showRate(view, "#Out", turbine.outPerTick());
        view.text("#Status", words(switch (turbine.status()) {
            case PAUSED -> "machine.paused";
            case IDLE -> "turbine.idle";
            case WATER_FULL -> "turbine.waterFull";
            case ENERGY_FULL -> "turbine.energyFull";
            case WORKING -> "turbine.working";
        }));
    }
}
