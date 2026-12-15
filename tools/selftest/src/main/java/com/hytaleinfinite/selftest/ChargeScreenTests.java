package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.ui.ChargeStationPage;
import java.util.Set;

/** Observe an actual charging session. Click tests use a separate unpowered station. */
record ChargeScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    int schedule() {
        test.step(60, this::inspect);
        return 61;
    }

    private void inspect() {
        int sx = x + 3;
        int sz = z + 3;
        var station = ChargeStations.at(world, sx, y, sz);
        var page = ChargeStationPage.placed(InstrumentSnapshot.viewer(), BlockModule.getBlockEntity(world, sx, y, sz));
        if (!test.expect(page != null && station != null, "the charge pad opens its single-block menu")) {
            return;
        }
        screens.checkFeed("charge station", page, station.working());
        var view = InstrumentSnapshot.read(page);
        test.expect(view.header(station.working()) && view.power()
                && view.controls().containsAll(Set.of("#Input", "#Output", "#Storage", "#Hotbar"))
                && view.visible().contains("#Occupied") == station.occupied(),
            "the station shows both trays, pockets, standing pad and energy sides");
        var labels = view.labels();
        String expected = Format.number(station.itemEnergy()) + " / " + Format.number(station.itemCapacity()) + " E";
        test.expect(station.itemCapacity() > 0 && expected.equals(labels.get("#ItemEnergy"))
                && labels.getOrDefault("#Limit", "").contains(Format.number(station.transferLimit()))
                && labels.getOrDefault("#Fluid", "").contains(Format.number(station.inlet().capacity()) + " mB")
                && ((int) (station.progressShare() * 100) + "%").equals(labels.get("#Percent")),
            "the pad shows exact item charge separately from its reserve, fluid and transfer limit");
    }
}
