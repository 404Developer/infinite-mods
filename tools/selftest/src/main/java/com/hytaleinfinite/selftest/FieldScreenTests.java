package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.ui.FieldPage;
import org.joml.Vector3i;

/** Use the field row twice so these checks never alter its plots, inventories or power. */
record FieldScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    int schedule() {
        int built = 3 * world.getTps();
        test.step(built + 40, () -> row(false));
        test.step(built + 75, () -> row(true));
        int reconfigured = 7 * world.getTps() + 93;
        test.step(reconfigured, this::changedPlot);
        return reconfigured + 1;
    }

    private void changedPlot() {
        var viewer = InstrumentSnapshot.viewer();
        var left = new Vector3i(x - 1, y, z);
        FieldPage page = FieldPage.breaker(viewer, world, left);
        if (test.expect(page != null, "the breaker's left frame opens the controller menu")) {
            var view = InstrumentSnapshot.read(page);
            test.expect(view.visible().contains("#Terrain") && view.visible().contains("#Area3")
                && !view.visible().contains("#Crops") && !view.visible().contains("#Area1"),
                "a new viewer sees the selected terrain mode and expanded plot");
        }
        test.expect(FieldPage.breaker(viewer, world, new Vector3i(x, y, z + 8)) == null,
            "a folded breaker cannot open a working menu");
    }

    private void row(boolean powered) {
        inspect(Kind.BREAKER, x, powered);
        inspect(Kind.PLACER, x + 6, powered);
        inspect(Kind.CUTTER, x + 12, powered);
        inspect(Kind.FERTILIZER, x + 19, powered);
    }

    private void inspect(Kind kind, int column, boolean powered) {
        var pos = new Vector3i(column, y, z);
        var viewer = InstrumentSnapshot.viewer();
        var machine = FieldMachines.at(world, column, y, z);
        FieldPage page = kind == Kind.BREAKER ? FieldPage.breaker(viewer, world, pos)
            : FieldPage.placed(viewer, BlockModule.getBlockEntity(world, column, y, z));
        if (!test.expect(page != null && machine != null && machine.kind() == kind, kind + " opens its own menu")) {
            return;
        }
        if (!powered) {
            screens.checkFeed(kind.name(), page, machine.working());
            FieldPage wrong = kind == Kind.BREAKER ? FieldPage.placer(viewer, world, pos) : FieldPage.breaker(viewer, world, pos);
            test.expect(wrong == null, kind + " rejects controls for a different field machine");
            return;
        }
        var view = InstrumentSnapshot.read(page);
        var buttons = view.controls();
        test.expect(view.power() && view.header(machine.working())
            && ((int) (machine.progressShare() * 100) + "%").equals(view.labels().get("#Percent")),
            kind + " shows its current progress and exactly one mechanism");
        test.expect(buttons.contains("#Storage") && buttons.contains("#Hotbar")
            && buttons.contains("#Input") == (machine.inputSlots() > 0)
            && buttons.stream().filter(s -> s.startsWith("#Output")).count() == machine.outputSlots(),
            kind + " binds the inventory and every machine slot");
        test.expect(buttons.contains("#Size") == (kind != Kind.CUTTER) && buttons.contains("#Mode") == (kind == Kind.BREAKER)
                && buttons.contains("#Uproot") == (kind == Kind.BREAKER)
                && buttons.contains("#Liquids") == (kind == Kind.BREAKER)
                && buttons.contains("#Bridge") == (kind == Kind.PLACER),
            kind + " offers only its own plot controls");
        if (kind != Kind.CUTTER) {
            test.expect(view.visible().contains("#Area" + machine.size()), kind + " shows the configured plot size");
        }
        if (kind == Kind.BREAKER) {
            test.expect(view.visible().contains(machine.crops() ? "#Crops" : "#Terrain"), "breaker shows its selected mode");
        } else if (kind == Kind.PLACER) {
            test.expect(view.visible().contains("#Plot" + machine.size()), "placer map matches the square ahead");
        } else if (kind == Kind.FERTILIZER) {
            test.expect(view.labels().getOrDefault("#WaterAmount", "").startsWith(Format.number(machine.inlet().amount()) + " /")
                && view.labels().getOrDefault("#Dose", "").contains(Format.number(FieldMachine.DOSE)),
                "the fertilizer shows water available and the amount spent per pulse");
        }
    }
}
