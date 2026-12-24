package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.reactor.CellReclaimer.Mode;
import com.hytaleinfinite.circuitry.reactor.Reactors;
import com.hytaleinfinite.circuitry.ui.AcceleratorPage;
import com.hytaleinfinite.circuitry.ui.PlantPage;
import com.hytaleinfinite.circuitry.ui.ReclaimerPage;
import com.hytaleinfinite.circuitry.ui.ResearchPage;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import java.util.List;
import java.util.Set;
import org.joml.Vector3i;

/** Check the actual controls, then take one visitor from crystal power through the first discovery. */
record AdvancedScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private static final String WAFER = "Circuitry_Prism_Wafer";
    private static final String EXOTIC = "Circuitry_Exotic_Matter";
    private static final String ECHO = "Circuitry_Echo_Shard";

    private Vector3i plant() { return new Vector3i(x + 5, y + 1, z + 7); }
    private Vector3i press() { return new Vector3i(x + 16, y + 1, z + 7); }
    private Vector3i loop() { return new Vector3i(x + 5, y + 1, z + 20); }
    private Vector3i lab() { return new Vector3i(x + 16, y + 1, z + 20); }

    int schedule() {
        test.step(0, () -> {
            for (var pos : List.of(plant(), press(), loop(), lab())) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -3; dz <= 2; dz++) {
                        for (int dy = 4; dy >= 0; dy--) {
                            int i = pos.x + dx, j = pos.y + dy, k = pos.z + dz;
                            if (!Blocks.isClear(Blocks.type(world, i, j, k))) test.place(i, j, k, "air", Direction.UP);
                        }
                    }
                }
            }
        });
        test.step(6, () -> {
            place(plant(), PlantPage.ID);
            place(plant().add(0, 1, 0), Reactors.RING);
            place(press(), ReclaimerPage.ID);
            place(loop(), AcceleratorPage.ID);
            place(lab(), ResearchPage.ID);
        });
        test.step(22, () -> {
            var viewer = InstrumentSnapshot.viewer();
            test.expect(PlantPage.open(viewer, world, plant()) == null && ResearchPage.open(viewer, world, lab()) == null,
                "loose plant and research controllers reject operation");
            var incomplete = AcceleratorPage.open(viewer, world, loop());
            test.expect(incomplete != null && InstrumentSnapshot.read(incomplete).visible().contains("#Alert1"),
                "an open field path still has an alignment display");
            UpgradeLabScreenTests.assemble(test, world, plant(), 8);
            UpgradeLabScreenTests.assemble(test, world, plant().add(0, 1, 0), 8);
            UpgradeLabScreenTests.assemble(test, world, lab(), 3);
            for (var part : Accelerators.ring(2, 3)) {
                if (part.dx() == 0 && part.dz() == 0) continue;
                var p = loop().add(part.dx(), 0, part.dz());
                test.expect(Blocks.place(world, p.x, p.y, p.z, part.id(), part.rotation()),
                    "place a turned field guide for the control screen");
            }
        });
        test.step(208, this::inspect);
        return 209;
    }

    private void place(Vector3i pos, String id) {
        test.place(pos.x, pos.y, pos.z, id, Direction.UP);
    }

    private void inspect() {
        var viewer = InstrumentSnapshot.viewer();
        check("an upper prism ring", PlantPage.open(viewer, world, plant().add(0, 1, 0)),
            Set.of("#Fuel", "#Spent", "#Repair", "#Run", "#Stop", "#Service", "#Reset", "#Power25", "#Power100"));
        check("a cell reclaimer", ReclaimerPage.open(viewer, world, press()),
            Set.of("#Input", "#Additive", "#Output", "#Strip", "#Recharge", "#Resonate", "#Phase"));
        check("a field loop", AcceleratorPage.open(viewer, world, loop()),
            Set.of("#Input1", "#Output", "#Next", "#Reverse", "#Run", "#Stop"));
        check("a research frame", ResearchPage.open(viewer, world, lab().add(1, 0, 0)),
            Set.of("#Input1", "#Input2", "#Output", "#Next", "#Run", "#Stop"));
    }

    private void check(String name, BlockScreen page, Set<String> commands) {
        screens.checkFeed(name, page, false);
        if (page == null) return;
        var view = InstrumentSnapshot.read(page);
        test.expect(view.power() && view.controls().containsAll(commands)
                && view.controls().containsAll(Set.of("#Storage", "#Hotbar"))
                && !view.labels().getOrDefault("#Advice", "").isBlank() && "0 E".equals(view.labels().get("#Stored")),
            name + " shows all six ports, empty reserve, help and its own controls");
    }

    void use(PretendPlayer player, Runnable then) {
        var visit = new Visit(player, then);
        var p = plant();
        var machine = Reactors.at(world, p.x, p.y, p.z);
        if (!test.expect(machine != null && visit.open(world, PlantPage.ID, plant().add(0, 1, 0)),
                "the visitor opens the plant through a fitted ring")) {
            visit.finish();
            return;
        }
        machine.water().insert("Water", 1_000, false);
        visit.give(0, new ItemStack(Reactors.CELL, 1));
        test.later(3, () -> {
            player.click("Power25");
            player.click("Power99");
            player.click("TopSide");
            player.click("Storage", 0, false);
            player.click("Run");
            player.click("Run");
        });
        test.later(11, () -> {
            test.expect(machine.power() == 25 && machine.working() && machine.steam().amount() > 0
                    && player.seen().containsAll(Set.of("#RunLit", "#Power25Lit", "#Water1", "#Steam1", "#Life1"))
                    && !player.seen().contains("#TopIdle") && visit.count(Reactors.CELL) == 0,
                "the plant rejects a false power step, starts once and shows fuel, water and steam");
            var observer = PlantPage.open(InstrumentSnapshot.viewer(), world, p);
            test.expect(observer != null && InstrumentSnapshot.read(observer).visible().contains("#Power25Lit")
                    && BlockSides.energy(world, p.x, p.y, p.z, Direction.UP) == SideMode.OFF,
                "a second viewer sees the same rod setting and the ring edits the base output");
            player.click("Stop");
            player.click("Stop");
            player.click("Service");
        });
        test.later(17, () -> {
            test.expect(!machine.enabled() && !machine.working() && player.seen().contains("#TopIdle")
                    && player.text("Stored").equals(Format.number(machine.getAmount()) + " E"),
                "repeated stops leave the plant parked with the exact remaining reserve");
            player.click(BlockScreen.CLOSE);
            test.later(3, () -> reclaim(player, visit));
        });
    }

    private void reclaim(PretendPlayer player, Visit visit) {
        var at = press();
        var press = Reactors.reclaimer(world, at.x, at.y, at.z);
        if (!test.expect(press != null && visit.open(world, ReclaimerPage.ID, at),
                "the visitor opens the cell treatment console")) {
            visit.finish();
            return;
        }
        long cost = Mode.STRIP.ticks() * Mode.STRIP.cost();
        press.setEnergy(cost);
        visit.give(0, new ItemStack(Reactors.FADED, Mode.STRIP.faded()));
        test.later(3, () -> player.click("Phase"));
        test.later(7, () -> {
            test.expect(press.mode() == Mode.PHASE && player.text("InputLabel").startsWith("3 ")
                    && player.seen().contains("#Yield3") && player.text("Batch").equals("92,160 E"),
                "the phase selector quotes three cells, full yield and the whole energy bill");
            player.click("Strip");
            player.click("Storage", 0, false);
        });
        test.later(13, () -> player.click("Recharge"));
        test.later(17, () -> {
            test.expect(press.mode() == Mode.STRIP && press.working() && player.seen().contains("#Progress1")
                    && !player.seen().contains("#TopIdle") && player.text("Advice").contains("again"),
                "one mistaken recipe click cannot discard a running treatment");
            var other = ReclaimerPage.open(InstrumentSnapshot.viewer(), world, at);
            var observer = other == null ? null : InstrumentSnapshot.read(other);
            test.expect(observer != null && observer.header(true) && observer.visible().contains("#StripLit")
                    && !observer.labels().get("#Advice").equals(player.text("Advice")),
                "the second viewer sees the same batch without another operator's warning");
            test.when(() -> !press.output().isEmpty(), Mode.STRIP.ticks() + 15, () -> {
                player.click("Output", 0, false);
                player.click("Output", 0, false);
                player.click(BlockScreen.CLOSE);
                test.later(4, () -> {
                    test.expect(press.getAmount() == 0 && press.input().isEmpty() && press.output().isEmpty()
                            && visit.count(Reactors.FLAKES) == Mode.STRIP.quantity(),
                        "one paid batch of cells yields exactly one batch through the output grid");
                    accelerate(player, visit);
                });
            });
        });
    }

    private void accelerate(PretendPlayer player, Visit visit) {
        var at = loop();
        var loop = Accelerators.at(world, at.x, at.y, at.z);
        if (!test.expect(loop != null && loop.aligned() && visit.open(world, AcceleratorPage.ID, at),
                "the repaired field loop opens its controller")) {
            visit.finish();
            return;
        }
        loop.setEnergy(500_000);
        visit.give(4, new ItemStack(WAFER, 1));
        test.later(3, () -> {
            player.click("Stop");
            player.click("Stop");
            player.click("Reverse");
        });
        test.later(10, () -> {
            test.expect(!loop.enabled() && loop.reversed() && player.seen().contains("#StopLit")
                    && Integer.toString(loop.detectors()).equals(player.text("Detectors")),
                "the parked loop reverses from the menu and lists its physical detectors");
            player.click("Storage", 4, false);
            player.click("Run");
        });
        test.later(20, () -> {
            test.expect(loop.working() && loop.progressShare() > 0 && !player.seen().contains("#TopIdle")
                    && loop.ingredients().equals(player.text("Ingredients"))
                    && player.text("Speed").equals(loop.speed() + " blocks/s"),
                "a wafer starts a lit field pulse with a matching recipe");
            test.when(() -> !loop.output().isEmpty(), 10 * world.getTps(), () -> {
                player.click("Output", 0, false);
                player.click(BlockScreen.CLOSE);
                test.later(4, () -> {
                    test.expect(visit.count(EXOTIC) == 2 && loop.input().isEmpty() && loop.output().isEmpty(),
                        "the visitor can carry the loop's two products to research");
                    research(player, visit);
                });
            });
        });
    }

    private void research(PretendPlayer player, Visit visit) {
        var at = lab();
        var lab = Accelerators.research(world, at.x, at.y, at.z);
        if (!test.expect(lab != null && visit.open(world, ResearchPage.ID, at),
                "the visitor opens the research station")) {
            visit.finish();
            return;
        }
        lab.setEnergy(500_000);
        visit.give(5, new ItemStack(WAFER, 1));
        test.later(3, () -> {
            player.click("Storage", 5, false);
            test.expect(visit.deposit(EXOTIC), "the visitor supplies the collected exotic matter");
        });
        test.later(11, () -> {
            test.expect(lab.working() && lab.progressShare() > 0 && !player.seen().contains("#TopIdle")
                    && player.seen().contains("#Progress1"), "research accepts the two ingredients in reverse order");
            test.when(() -> lab.tier() > 0, 5 * world.getTps(), () -> {
                player.click("Output", 0, false);
                player.click("Next");
                test.later(5, () -> {
                    test.expect(visit.count(ECHO) == 2 && lab.recipe() == 1 && !lab.locked()
                            && lab.recipeName().equals(player.text("Recipe")) && player.seen().contains("#Milestone1"),
                        "one discovery lights the first milestone and makes the next project available");
                    player.click("Next");
                });
                test.later(10, () -> {
                    test.expect(lab.locked() && player.seen().contains("#Alert1")
                            && lab.unlockText().equals(player.text("Advice")),
                        "a locked project gives the next research step");
                    player.click(BlockScreen.CLOSE);
                    test.later(3, visit::finish);
                });
            });
        });
    }
}
