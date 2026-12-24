package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.forge.AtomicForge;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.forge.ForgeRecipe;
import com.hytaleinfinite.circuitry.ui.ForgePage;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import java.util.List;
import java.util.Set;
import org.joml.Vector3i;

/** Load a batch through the screen, vent a partial charge and finish a real quench. */
record ForgeScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private Vector3i pos() {
        return new Vector3i(x + 8, y, z + 8);
    }

    int schedule() {
        var at = pos();
        int ready = 3 * world.getTps() + 56;
        test.step(0, () -> UpgradeLabScreenTests.clear(test, world, at));
        test.step(6, () -> test.place(at.x, at.y, at.z, ForgePage.ID, Direction.UP));
        test.step(19, () -> {
            test.expect(ForgePage.open(InstrumentSnapshot.viewer(), world, at) == null,
                "a loose forge cannot start a batch through its screen");
            UpgradeLabScreenTests.assemble(test, world, at, 8);
        });
        test.step(ready, () -> {
            var page = ForgePage.open(InstrumentSnapshot.viewer(), world, pos().add(1, 0, 0));
            if (!test.expect(page != null, "an installed ring frame opens the forge controller")) {
                return;
            }
            screens.checkFeed("an idle atomic forge", page, false);
            var view = InstrumentSnapshot.read(page);
            test.expect(view.header(false) && view.power() && view.visible().contains("#Grade1")
                    && view.controls().containsAll(Set.of("#Previous", "#Next", "#Cancel", "#Output",
                        "#Input1", "#Input2", "#Input3", "#Storage", "#Hotbar")),
                "the forge has three trays, output, pockets, power faces, grade, recipe and vent controls");
            var recipe = ForgeRecipe.ALL.getFirst();
            test.expect(view.labels().get("#Dose").contains(Format.number(recipe.energy()))
                    && view.labels().get("#Dose").contains("Laser " + Format.number(5120))
                    && view.labels().get("#Dose").contains("Induction " + recipe.water() + " mB")
                    && view.labels().get("#Water").contains("0 / 4,000")
                    && view.labels().get("#Need2").equals(view.labels().get("#Need3")),
                "the first charge lists both silicon trays and distinguishes induction water from tank level");
        });
        return ready + 1;
    }

    void use(PretendPlayer player, Runnable then) {
        var at = pos();
        var forge = AtomicForges.at(world, at.x, at.y, at.z);
        var visit = new Visit(player, then);
        if (!test.expect(forge != null && visit.open(world, ForgePage.ID, at), "the visitor opens a working forge menu")) {
            visit.finish();
            return;
        }
        var recipe = forge.recipe();
        visit.give(1, new ItemStack(recipe.ingredient(0)));
        visit.give(2, new ItemStack(recipe.ingredient(1), 2));
        visit.give(3, new ItemStack("Ingredient_Stick"));
        test.later(3, () -> {
            player.click("Previous");
            player.click("TopSide");
        });
        test.later(6, () -> {
            int n = ForgeRecipe.ALL.size();
            test.expect(forge.selected() == n - 1 && player.text("Recipe").startsWith(n + "/" + n)
                    && BlockSides.energy(world, at.x, at.y, at.z, Direction.UP) == SideMode.OFF,
                "the previous arrow wraps to the last charge and the top button isolates power");
            player.click("TopSide");
            player.click("Next");
            player.click("Storage", 3, false);
            player.click("Storage", 2, false);
            player.click("Storage", 1, false);
        });
        test.later(10, () -> {
            test.expect(forge.selected() == 0 && forge.status() == AtomicForge.Status.NEED_WATER
                    && visit.count("Ingredient_Stick") == 1 && player.slots("Input2").equals(player.slots("Input3"))
                    && player.slots("Input2").equals(List.of("1 " + recipe.ingredient(1))),
                "a stack splits into the two matched trays, the wrong item stays put and the dry forge waits");
            test.expect(forge.fluidPort(Direction.NORTH).insert("Water", 1000, false) == 1000,
                "the side inlet accepts the menu fixture's water");
            forge.setEnergy(4096);
        });
        test.later(22, () -> {
            test.expect(forge.busy() && forge.getAmount() == 0 && forge.status() == AtomicForge.Status.NO_ENERGY
                    && player.text("Water").contains("1,000 / 4,000") && player.seen().contains("#Tank3")
                    && !player.seen().contains("#Tank4"), "partial heat remains visible beside an exact quarter tank");
            player.click("Next");
            player.click("Cancel");
        });
        test.later(25, () -> {
            test.expect(forge.busy() && forge.selected() == 0 && !forge.canCancel(),
                "a stocked batch cannot switch recipes or discard heat by accident");
            player.click("Input1", 0, false);
        });
        test.later(28, () -> player.click("Cancel"));
        test.later(31, () -> {
            test.expect(forge.busy() && player.text("Vent").equals("Confirm"), "venting paid heat requires confirmation");
            player.click("Cancel");
        });
        test.later(34, () -> {
            test.expect(!forge.busy() && forge.getAmount() == 0 && forge.water() == 1000 && visit.count(recipe.ingredient(0)) == 1,
                "venting keeps all water and unspent ingredients without refunding the spent heat");
            player.click("Input2", 0, false);
            player.click("Input3", 0, false);
        });
        test.later(37, () -> {
            test.expect(visit.deposit(recipe.ingredient(0)) && visit.count(recipe.ingredient(1)) == 2,
                "both silicon pieces are recovered before reloading");
            test.expect(visit.deposit(recipe.ingredient(1), true), "a right click supplies the first silicon tray");
        });
        test.later(40, () -> {
            test.expect(visit.deposit(recipe.ingredient(2), true), "a second right click supplies the other silicon tray");
            forge.setEnergy(recipe.energy());
        });
        test.later(46, () -> {
            test.expect(forge.status() == AtomicForge.Status.HEATING && !player.seen().contains("#TopIdle")
                    && player.seen().contains("#Heat1") && player.seen().contains("#Progress1"),
                "an individual item click per tray restarts the drive, heat and progress readouts");
            test.when(() -> forge.status() == AtomicForge.Status.COOLING, 2 * world.getTps(), () ->
                test.later(2, () -> quench(forge, player, visit, recipe)));
        });
    }

    private void quench(AtomicForge forge, PretendPlayer player, Visit visit, ForgeRecipe recipe) {
        test.expect(forge.status() == AtomicForge.Status.COOLING && forge.water() == 1000 && forge.getAmount() == 0
                && player.seen().stream().filter(id -> id.startsWith("#Quench")).count() == 1,
            "the cooling collar overlays the motor once and the water stays reserved until completion");
        test.when(() -> !forge.busy(), 2 * world.getTps(), () -> test.later(2, () -> {
            test.expect(player.seen().contains("#TopIdle") && player.seen().stream().noneMatch(id -> id.startsWith("#Quench"))
                    && forge.input().isEmpty() && forge.water() == 1000 - recipe.water()
                    && player.slots("Output").equals(List.of("1 " + recipe.product())),
                "the finished forge parks without leftover steam and spends one exact dose");
            player.click("Output", 0, false);
            player.click("Output", 0, false);
            player.click(BlockScreen.CLOSE);
            test.later(3, () -> {
                test.expect(!player.hasPage() && visit.count(recipe.product()) == 1 && forge.output().isEmpty(),
                    "a repeated collection click cannot duplicate the forged wafer");
                visit.finish();
            });
        }));
    }
}
