package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hytaleinfinite.api.interaction.BlockHit;
import org.joml.Vector3d;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.CraftingPlan;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.instruments.InstrumentPlacement;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.selftest.BlueprintScreenTests.count;

record PlanTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STAIRS = "Kinetic_Riveted_Stairs";
    private static final String CASING = "Kinetic_Riveted_Casing";

    private void grid(int side) {
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            if (side == 0 || i < side && j < side && Math.max(i, j) == side - 1) {
                Blocks.place(world, x + i, y + j, z, side == 0 ? "air" : CraftingPlan.ID, RotationTuple.NONE);
            }
        }
    }

    void run(PretendPlayer player, ItemContainer bag, ItemContainer bar, Runnable then) {
        var at = new Vector3i(x, y, z);
        for (var face : Direction.ALL) {
            var turn = InstrumentPlacement.align(world, at, CraftingPlan.ID, face, RotationTuple.NONE);
            test.expect(turn != null && Direction.of(Blocks.rotate(turn, 0, 0, 1)) == face, "plan faces " + face);
        }
        bag.clear();
        bar.clear();
        bag.setItemStackForSlot((short) 0, new ItemStack(CASING, 13));
        grid(1);
        test.later(5, () -> {
            var sheet = CraftingPlan.at(world, x, y, z);
            if (!test.expect(sheet != null && sheet.side(world, at) == 1 && sheet.use(world, player.ref(), at, false, false),
                    "a single blank plan opens its picker")) {
                grid(0);
                then.run();
                return;
            }
            var actor = player.ref().getReference();
            var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
            var old = new Rotation3f(head.getRotation());
            head.setRotation(Rotation3f.lookAt(BlockHit.eye(actor.getStore(), actor), new Vector3d(x + .5, y + .5, z + .5)));
            grid(2);
            test.later(4, () -> {
                test.expect(sheet.side(world, at) == 2, "a two by two square holds four bookmarks");
                grid(3);
                player.type("Search", "Riveted stairs");
            });
            test.later(9, () -> {
                test.expect(sheet.side(world, at) == 3 && CraftingPlan.at(world, x + 2, y + 2, z)
                        .side(world, new Vector3i(x + 2, y + 2, z)) == 3, "all nine mounted plans share the square");
                test.expect(player.slots("Results0").contains("4 " + STAIRS), "filter the output grid");
                player.click("Results0", 0, false);
            });
            test.later(14, () -> {
                test.expect(player.slots("Output").equals(List.of("4 " + STAIRS)) && "13 / 3".equals(player.text("Count0")),
                    "a plan previews the visitor's real supplies");
                player.click("Pin");
            });
            test.later(19, () -> {
                var saved = CraftingPlan.CODEC.decode(CraftingPlan.CODEC.encode(sheet, new ExtraInfo()), new ExtraInfo());
                test.expect(STAIRS.equals(saved.recipe()) && saved.recipe().equals(sheet.clone().recipe())
                    && CraftingPlan.at(world, x + 1, y, z).recipe().isEmpty(), "each recipe survives reload independently");
                player.click(BlockScreen.CLOSE);
            });
            test.later(24, () -> {
                test.expect(sheet.use(world, player.ref(), at, false, false) && count(STAIRS, bag, bar) == 4
                    && count(CASING, bag, bar) == 10 && !player.hasPage(), "use directly for one batch");
            });
            test.later(53, () -> test.expect(player.instruments.getOrDefault("Line0", "").contains("10 / 3")
                && player.instruments.getOrDefault("Mode", "").contains("3 × 3"), "look at a sheet for supplies without goggles · " + player.instruments));
            test.later(68, () -> {
                test.expect(sheet.use(world, player.ref(), at, false, true) && count(STAIRS, bag, bar) == 16
                    && count(CASING, bag, bar) == 1 && !player.hasPage(), "crouch and use buys the remaining three batches");
            });
            var hotbar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
            byte active = hotbar.getActiveSlot();
            short slot = (short) Math.max(0, active);
            var card = RoutingTools.write(new ItemStack(Handling.FILTER), new HandlingFilter().sample(new ItemStack("Rock_Stone")));
            test.later(91, () -> {
                test.expect(player.instruments.getOrDefault("Line0", "").contains("1 / 3   ·   Short 2"),
                    "the overlay updates a short ingredient after crafting · " + player.instruments);
                head.setRotation(old);
                bag.setItemStackForSlot((short) 0, new ItemStack(CASING, 6));
                bar.setItemStackForSlot(slot, card);
                if (active < 0) hotbar.setActiveSlot((byte) slot, actor, actor.getStore());
                test.expect(sheet.use(world, player.ref(), at, true, false) && player.hasPage(), "edit a pinned plan");
            });
            test.later(96, () -> player.click("Rule0"));
            test.later(101, () -> {
                var position = new Vector3i(x - 3, y - 1, z);
                Blocks.place(world, position.x, position.y, position.z, "Kinetic_Blueprint_Printer", RotationTuple.NONE);
                var saved = CraftingPlan.CODEC.decode(CraftingPlan.CODEC.encode(sheet, new ExtraInfo()), new ExtraInfo());
                test.expect(saved.allowsInput(0, new ItemStack("Rock_Stone")) && !saved.allowsInput(0, new ItemStack(CASING))
                        && !sheet.clone().allowsInput(0, new ItemStack(CASING)) && "0 / 3".equals(player.text("Count0")),
                    "a saved rule narrows supplies and survives reload · " + player.text("Status"));
                var survey = BlueprintStation.survey(world, at, at);
                var printer = BlueprintStation.at(world, position.x, position.y, position.z);
                if (test.expect(printer != null && survey != null && printer.accepts(0, survey),
                        "record a mounted recipe with a custom ingredient selector")) {
                    printer.inventory().setItemStackForSlot((short) 0,
                        ItemStack.CODEC.decode(ItemStack.CODEC.encode(survey, new ExtraInfo()), new ExtraInfo()));
                    printer.inventory().setItemStackForSlot((short) 1, new ItemStack(CraftingPlan.ID));
                    printer.configure(world, position, new int[]{0, 0, 1, 1, 0});
                    for (String key : List.of("Preview", "Print")) {
                        printer.click(world, position.x, position.y, position.z, player.ref(), key);
                    }
                }
                player.click("Stack");
            });
            test.later(106, () -> {
                var bench = BlueprintStation.at(world, x - 3, y - 1, z);
                test.expect(bench != null && bench.running() && bench.progress() == 0 && bench.contents().size() == 2
                    && bench.status().contains("Boom Powder"), "missing fuel holds the entire supply and waits");
                if (bench != null) bench.inventory().setItemStackForSlot((short) 2, new ItemStack(BlueprintStation.POWDER));
                test.expect(player.text("Status").startsWith("Missing") && count(CASING, bag, bar) == 6
                    && card.equals(bar.getItemStack(slot)), "incompatible filters never replace recipe requirements or consume the card");
                player.click("Rule0");
            });
            test.later(111, () -> {
                test.expect("6 / 3".equals(player.text("Count0")), "remove a restriction to use the original bill");
                bar.setItemStackForSlot(slot, new ItemStack(Handling.ATTRIBUTE));
                player.click("Rule0");
            });
            test.later(116, () -> {
                test.expect("6 / 3".equals(player.text("Count0")) && "Remove".equals(player.text("Rule0Text")),
                    "a stackable attribute card admits ordinary casings");
                player.click("Craft");
            });
            test.later(121, () -> {
                test.expect(count(CASING, bag, bar) == 3 && count(STAIRS, bag, bar) == 20, "a filtered bill still charges the correct cost");
                player.click("Clear");
            });
            test.later(126, () -> {
                bar.clear();
                if (active < 0) hotbar.setActiveSlot(active, actor, actor.getStore());
                test.expect(sheet.recipe().isEmpty() && sheet.allowsInput(0, new ItemStack("Rock_Stone")), "clear the bookmark without changing another sheet");
                player.click(BlockScreen.CLOSE);
                grid(0);
            });
            test.later(131, () -> {
                var printed = CraftingPlan.at(world, x - 2, y, z);
                var printer = BlueprintStation.at(world, x - 3, y - 1, z);
                test.expect(printed != null && STAIRS.equals(printed.recipe()) && !printed.allowsInput(0, new ItemStack(CASING))
                        && printed.allowsInput(0, new ItemStack("Rock_Stone")) && printer.contents().size() == 1,
                    "a paid sheet restores its own bookmark and original filter · " + (printer == null ? "missing" : printer.status()));
                if (printer != null) printer.inventory().clear();
                Blocks.place(world, x - 2, y, z, "air", RotationTuple.NONE);
                Blocks.place(world, x - 3, y - 1, z, "air", RotationTuple.NONE);
                test.expect(!sheet.use(world, player.ref(), at, true, false), "removed plans ignore queued actions");
                then.run();
            });
        });
    }
}
