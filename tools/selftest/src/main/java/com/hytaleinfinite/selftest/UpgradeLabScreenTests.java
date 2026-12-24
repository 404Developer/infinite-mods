package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.augmentation.Augment;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Lab;
import com.hytaleinfinite.circuitry.ui.UpgradeLabPage;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import java.util.Set;
import org.joml.Vector3i;

/** A visitor prints a chip, fits it, then keeps the knowledge after removing it. */
record UpgradeLabScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private static final Augment DESIGN = Augment.PROSPECTOR;

    private Vector3i pos(boolean research) {
        return new Vector3i(x + (research ? 7 : 15), y, z + 8);
    }

    int schedule() {
        int ready = 3 * world.getTps() + 56;
        for (boolean research : new boolean[]{true, false}) {
            var at = pos(research);
            String id = research ? Augmentations.RESEARCH : Augmentations.AUGMENTATION;
            test.step(0, () -> clear(test, world, at));
            test.step(6, () -> test.place(at.x, at.y, at.z, id, Direction.UP));
            test.step(19, () -> {
                test.expect(UpgradeLabPage.open(InstrumentSnapshot.viewer(), world, at, research) == null,
                    "a loose " + id + " does not show a live lab");
                assemble(test, world, at, research ? 3 : 10);
            });
            test.step(ready, () -> inspect(at, research));
        }
        return ready + 1;
    }

    static void clear(SelfTest test, World world, Vector3i at) {
        for (int i = at.x - 2; i <= at.x + 2; i++) {
            for (int k = at.z - 2; k <= at.z + 2; k++) {
                for (int j = at.y + 1; j >= at.y; j--) {
                    if (!Blocks.isClear(Blocks.type(world, i, j, k))) {
                        test.place(i, j, k, "air", Direction.UP);
                    }
                }
            }
        }
    }

    static void assemble(SelfTest test, World world, Vector3i at, int count) {
        var parts = Assemblies.of(world).missing(at.x, at.y, at.z);
        test.expect(parts.size() == count, "a menu fixture accepts all " + count + " frames");
        for (var part : parts) {
            long p = part.pos();
            test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), Direction.UP);
        }
    }

    private void inspect(Vector3i at, boolean research) {
        var viewer = InstrumentSnapshot.viewer();
        var part = new Vector3i(at).add(0, 1, 0);
        var page = UpgradeLabPage.open(viewer, world, research ? part : at, research);
        if (!test.expect(page != null && UpgradeLabPage.open(viewer, world, at, !research) == null,
                "the station opens only its matching lab view")) {
            return;
        }
        screens.checkFeed(research ? "a research station" : "an augmentation station", page, false);
        var view = InstrumentSnapshot.read(page);
        test.expect(view.header(false) && view.visible().containsAll(Set.of("#CoreGauge", "#Grade1", "#Chosen1"))
                && view.controls().containsAll(Set.of("#Input1", "#Output", "#Storage", "#Hotbar", "#Previous",
                    "#Next", "#Close", "#Pick1", "#Pick6"))
                && view.controls().stream().filter(key -> key.startsWith("#Pick")).count() == Augment.values().length
                && view.controls().containsAll(research ? Set.of("#Research", "#Input2", "#Input3") : Set.of("#Fit", "#Remove")),
            "each lab shows one parked drive, the verified grade and every applicable control");
        test.expect(DESIGN.title().equals(view.labels().get("#Selection"))
                && DESIGN.effect().equals(view.labels().get("#Effect"))
                && view.labels().get("#Cost").contains(Format.number(research ? DESIGN.cost() : Augmentations.FIT_COST))
                && view.labels().get("#Capacity").contains(research ? "250,000" : "500,000,000"),
            "the viewer sees personal selection, benefit and the correct price before paying");
    }

    void use(PretendPlayer player, Runnable then) {
        new FittingPadTests(test, world, pos(false), pos(true)).use(player, () -> research(player, then));
    }

    private void research(PretendPlayer player, Runnable then) {
        var desk = pos(true);
        var chair = pos(false);
        var lab = Augmentations.at(world, desk.x, desk.y, desk.z);
        var seat = Augmentations.at(world, chair.x, chair.y, chair.z);
        var visit = new Visit(player, then);
        if (!test.expect(lab != null && seat != null && visit.open(world, Augmentations.RESEARCH, desk),
                "a visitor uses the research screen registered by its assembly")) {
            visit.finish();
            return;
        }
        lab.setEnergy(DESIGN.cost());
        seat.setEnergy(Augmentations.FIT_COST);
        var ingredients = DESIGN.ingredients();
        for (int i = 0; i < ingredients.length; i++) {
            visit.give(i, ingredients[i]);
        }
        test.later(3, () -> {
            player.click("Pick3");
            player.click("Research");
        });
        test.later(6, () -> {
            var other = UpgradeLabPage.open(InstrumentSnapshot.viewer(), world, desk, true);
            // The simulated player's research survives restarts, even after a chip is removed.
            var expected = Augmentations.unlocked(player.ref(), Augment.MAGNET)
                ? "Load all three ingredients in order." : "Fit Magnet first.";
            test.expect(Augment.RECYCLER.title().equals(player.text("Selection")) && !lab.busy()
                    && expected.equals(player.text("Advice"))
                    && other != null && DESIGN.title().equals(InstrumentSnapshot.read(other).labels().get("#Selection")),
                "research checks this player's learned chips and keeps the other player's selection independent");
            player.click("Pick1");
            for (int i = 0; i < ingredients.length; i++) {
                player.click("Storage", i, false);
            }
            player.click("Research");
            player.click("Research");
        });
        test.later(12, () -> {
            var supplied = Containers.stacks(lab.input());
            test.expect(supplied.equals(java.util.List.of(ingredients)),
                "the research tray contains the exact three supplied stacks · " + supplied);
            test.expect(lab.getAmount() == DESIGN.cost(), "initial research energy · " + lab.getAmount());
            test.expect(lab.job() == DESIGN && lab.working() && lab.progressShare() > 0
                    && !player.seen().contains("#TopIdle") && player.text("Status").contains(DESIGN.title()),
                "the first lab order advances once despite two start clicks");
            player.click("Next");
        });
        test.later(16, () -> {
            test.expect(lab.job() == DESIGN && Augment.MAGNET.title().equals(player.text("Selection"))
                    && player.text("Status").contains(DESIGN.title()), "browsing cannot retarget the active research job");
            test.when(() -> !lab.busy(), 5 * world.getTps(), () -> {
                test.expect(!lab.busy() && lab.getAmount() == 0,
                    "research spends the displayed energy · remaining " + lab.getAmount() + " · " + lab.operation());
                test.expect(lab.input().isEmpty(), "research consumes all three supplies · " + Containers.stacks(lab.input()));
                test.expect(Containers.stacks(lab.output()).equals(java.util.List.of(new ItemStack(DESIGN.item(), 1))),
                    "research yields one chip of the requested design · " + Containers.stacks(lab.output()));
                player.click("Output", 0, false);
                player.click(BlockScreen.CLOSE);
                test.later(3, () -> fit(player, visit, chair, seat));
            });
        });
    }

    private void fit(PretendPlayer player, Visit visit, Vector3i at, Lab seat) {
        if (!test.expect(visit.count(DESIGN.item()) == 1 && visit.open(world, Augmentations.AUGMENTATION, at),
                "the visitor takes exactly one printed chip to the fitting station")) {
            visit.finish();
            return;
        }
        test.later(3, () -> {
            test.expect(visit.deposit(DESIGN.item()), "the fitting tray accepts the printed chip");
            player.click("Fit");
        });
        test.later(9, () -> {
            test.expect(seat.working() && seat.job() == DESIGN && !player.seen().contains("#TopIdle"),
                "the matching chip starts a visible calibration for the nearby player");
            test.when(() -> player.seen().contains("#Mounted1"), 4 * world.getTps(), () -> {
                test.expect(Augmentations.fitted(player.ref(), DESIGN) && seat.getAmount() == 0 && seat.input().isEmpty()
                        && player.seen().containsAll(Set.of("#Mounted1", "#Learned1")),
                    "the profile lights the fitted and learned indicators once the chip is installed");
                player.click("Remove");
                player.click("Remove");
                test.later(3, () -> {
                    test.expect(!Augmentations.fitted(player.ref(), DESIGN) && Augmentations.unlocked(player.ref(), DESIGN)
                            && !player.seen().contains("#Mounted1") && player.seen().contains("#Learned1"),
                        "removing an upgrade preserves its learned design");
                    player.click("Output", 0, false);
                    player.click(BlockScreen.CLOSE);
                    test.later(3, () -> {
                        test.expect(!player.hasPage() && visit.count(DESIGN.item()) == 1 && seat.output().isEmpty(),
                            "the removal button cannot create duplicate chips");
                        visit.finish();
                    });
                });
            });
        });
    }
}
