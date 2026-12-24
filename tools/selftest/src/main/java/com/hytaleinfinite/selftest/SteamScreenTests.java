package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import com.hytaleinfinite.circuitry.ui.SteamTurbinePage;
import org.joml.Vector3i;

/** Observe the turbine fixture at rest and after its steam supply opens. */
record SteamScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    int schedule() {
        test.step(155, () -> inspect(new Vector3i(x + 3, y + 2, z + 3), false));
        test.step(185, () -> {
            inspect(new Vector3i(x + 3, y + 1, z + 4), true);
            inspect(new Vector3i(x + 11, y + 1, z + 4), true);
        });
        return 186;
    }

    private void inspect(Vector3i pos, boolean active) {
        var turbine = SteamTurbines.at(world, pos.x, pos.y, pos.z);
        var page = SteamTurbinePage.open(InstrumentSnapshot.viewer(), world, pos);
        if (!test.expect(page != null && turbine != null, "the steam turbine has an assembled menu")) {
            return;
        }
        if (!active) {
            screens.checkFeed("a steam turbine", page, turbine.working());
            return;
        }
        var view = InstrumentSnapshot.read(page);
        test.expect(view.power() && view.header(turbine.working()) && !view.controls().contains("#Storage"),
            "the turbine has six side controls, one flywheel and no inventory");
        test.expect(volume(turbine.steam()).equals(view.labels().get("#SteamAmount"))
            && volume(turbine.water()).equals(view.labels().get("#WaterAmount"))
            && Integer.toString(turbine.chainSize()).equals(view.labels().get("#Chain")),
            "the turbine shows the linked steam and water amounts and machine count");
        // The page shows a rate even between strokes on worlds running above 20 TPS.
        test.expect((Format.number(turbine.steamRate()) + " mB/t").equals(view.labels().get("#SteamRate"))
            && (Format.number(turbine.waterRate()) + " mB/t").equals(view.labels().get("#WaterRate"))
            && view.visible().contains("#Load1") == (turbine.speed() > 0),
            "steam use, water return and the load meter follow this rotor");
    }

    private static String volume(FluidPort tank) {
        return Format.number(tank.amount()) + " / " + Format.number(tank.capacity()) + " mB";
    }
}
