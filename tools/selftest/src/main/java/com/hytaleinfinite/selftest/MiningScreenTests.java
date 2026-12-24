package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import org.joml.Vector3i;

/** Inspect both machines while the mining yard is powered. A second viewer opens a fitted frame. */
record MiningScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    int schedule() {
        int powered = 3 * world.getTps() + 70;
        test.step(powered, () -> {
            inspect(4, true);
            inspect(11, false);
        });
        return powered + 1;
    }

    private void inspect(int dx, boolean drill) {
        Vector3i pos = new Vector3i(x + dx, y + 1, z + 5);
        Vector3i framePos = new Vector3i(pos).add(0, 0, drill ? -1 : 1);
        var viewer = InstrumentSnapshot.viewer();
        var machine = MiningMachines.at(world, pos.x, pos.y, pos.z);
        MiningPage page = drill ? MiningPage.drill(viewer, world, pos) : MiningPage.laser(viewer, world, pos);
        String name = drill ? "deep drill" : "mining laser";
        if (!test.expect(machine != null && page != null, name + " opens from the assembled controller")) {
            return;
        }
        screens.checkFeed(name, page, machine.working());
        MiningPage wrong = drill ? MiningPage.laser(viewer, world, pos) : MiningPage.drill(viewer, world, pos);
        test.expect(wrong == null, name + " rejects the other machine's tray layout");
        var other = InstrumentSnapshot.viewer();
        MiningPage frame = drill ? MiningPage.drill(other, world, framePos) : MiningPage.laser(other, world, framePos);
        if (!test.expect(frame != null, name + " opens from the fitted frame")) {
            return;
        }
        var view = InstrumentSnapshot.read(frame);
        var text = view.labels();
        test.expect(view.header(machine.working()) && view.power()
                && view.controls().contains("#Storage") && view.controls().contains("#Hotbar")
                && view.controls().stream().noneMatch(id -> id.startsWith("#Input"))
                && view.controls().stream().filter(id -> id.startsWith("#Output")).count() == (drill ? 1 : 3),
            name + " shows one mechanism, six sides and only its actual output trays");
        String target = text.getOrDefault("#Target", "");
        test.expect(("None".equals(machine.target()) ? "No target".equals(target) : target.contains(machine.target()))
                && text.getOrDefault("#Cost", "").contains(Format.number(machine.cost()))
                && ((int) (machine.progressShare() * 100) + "%").equals(text.get("#Percent")),
            name + " reports its deposit, full cycle cost and current progress to both viewers");
        test.expect(InstrumentSnapshot.read(page).labels().equals(text), name + " shows the same readings from either block");
    }
}
