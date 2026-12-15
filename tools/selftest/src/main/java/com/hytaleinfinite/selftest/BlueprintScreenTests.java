package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.ui.BlueprintPage;
import java.util.List;
import org.joml.Vector3i;

/** A two-page drawing recorded from the yard itself and two independent drafting stations. */
record BlueprintScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private static final String PLAN = "Kinetic_Blueprint";
    private static final String PRINTER = "Kinetic_Blueprint_Printer";
    private static final String MIRROR = "Kinetic_Symmetry_Mirror";
    private static final String STONE = "Rock_Stone";
    private static final List<String> STRIP = List.of(STONE, STONE, "Rock_Stone_Cobble", "Rock_Stone_Brick",
        "Rock_Basalt", "Rock_Sandstone_Brick");

    private BlueprintStation station(int dz) {
        return BlueprintStation.at(world, x + 4, y, z + dz);
    }

    private BlueprintPage open(PlayerRef player, int dz) {
        return BlueprintPage.open(player, BlockModule.getBlockEntity(world, x + 4, y, z + dz));
    }

    private ItemStack survey() {
        return BlueprintStation.survey(world, new Vector3i(x + 4, y, z + 16), new Vector3i(x + 9, y, z + 16));
    }

    private void clear() {
        for (int dz : List.of(4, 10)) {
            var machine = station(dz);
            if (machine != null) {
                machine.inventory().clear();
            }
            Blocks.place(world, x + 4, y, z + dz, "air", RotationTuple.NONE);
        }
        for (int i = 0; i < STRIP.size(); i++) {
            Blocks.place(world, x + 4 + i, y, z + 16, "air", RotationTuple.NONE);
            Blocks.place(world, x + 6, y + 1, z + 3 + i, "air", RotationTuple.NONE);
        }
        Blocks.place(world, x + 4, y - 1, z + 6, "air", RotationTuple.NONE);
    }

    private void build() {
        test.expect(Blocks.place(world, x + 4, y, z + 4, PRINTER, RotationTuple.NONE)
            && Blocks.place(world, x + 4, y, z + 10, MIRROR, RotationTuple.NONE)
            && Blocks.place(world, x + 4, y - 1, z + 6, STONE, RotationTuple.NONE),
            "set out the printer, its twin and a place to stand");
        for (int i = 0; i < STRIP.size(); i++) {
            test.expect(Blocks.place(world, x + 4 + i, y, z + 16, STRIP.get(i), RotationTuple.NONE),
                "lay survey block " + (i + 1));
        }
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::build);
        test.step(12, this::inspect);
        test.step(20, this::clear);
        return 21;
    }

    private void inspect() {
        var outputs = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering")
            .stream().filter(r -> r.getPrimaryOutput() != null).map(r -> r.getPrimaryOutput().getItemId()).toList();
        test.expect(outputs.containsAll(List.of(PLAN, PRINTER, MIRROR)), "the drafting set is in Workbench tinkering");
        var viewer = InstrumentSnapshot.viewer();
        var empty = open(viewer, 4);
        var twin = station(10);
        var plan = survey();
        if (!test.expect(empty != null && twin != null && twin.symmetry() && plan != null,
                "both drafting controls have a station and a drawing")) {
            return;
        }
        test.expect(BlueprintPage.open(viewer, null) == null && open(viewer, 16) == null,
            "a drawing surface cannot be opened on missing or plain blocks");
        var first = InstrumentSnapshot.read(empty);
        test.expect(first.header(false) && first.visible().contains("#Empty") && !first.visible().contains("#Materials")
            && "0 / 0".equals(first.labels().get("#Progress")), "an empty printer shows survey instructions");
        test.expect(first.controls().containsAll(List.of("#Plan", "#Supply0", "#Supply8", "#Hotbar", "#Storage",
                "#Print", "#Stop", "#Preview", "#Rotate", "#Mirror", "#Next", "#Previous", "#Close"))
            && first.controls().stream().noneMatch(id -> id.startsWith("#Icon")),
            "the controls bind actual stock and leave the checklist read-only");
        twin.inventory().setItemStackForSlot((short) 0, plan);
        var second = InstrumentSnapshot.read(open(viewer, 10));
        test.expect(second.header(false) && second.visible().containsAll(List.of("#Row3", "#Short0", "#Materials"))
            && "0 / 4".equals(second.labels().get("#Count0")) && "0 / 12".equals(second.labels().get("#Progress"))
            && "1 / 2".equals(second.labels().get("#Page")), "the mirror budgets the paired drawing on two pages");
        screens.checkFeed("a blueprint printer", open(viewer, 4), false);
        screens.checkFeed("a symmetry mirror", open(viewer, 10), false);
    }

    void use(PretendPlayer player, Runnable then) {
        clear();
        test.later(3, this::build);
        test.later(10, () -> {
            player.keepUp(true);
            player.stand(x + 4.5, y, z + 6.5);
            var printer = station(4);
            var page = open(player.ref(), 4);
            var plan = survey();
            if (!test.expect(printer != null && page != null && plan != null && station(10) != null,
                    "the visitor can use a fresh drawing at both drafting stations")) {
                clear();
                then.run();
                return;
            }
            var ref = player.ref().getReference();
            var bag = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
            var savedBag = save(bag);
            var savedBar = save(bar);
            bag.setItemStackForSlot((short) 0, plan);
            bag.setItemStackForSlot((short) 1, new ItemStack(STONE, 4));
            bag.setItemStackForSlot((short) 2, new ItemStack(PLAN, 1));
            player.open(page);
            exercise(player, printer, bag, bar, () -> {
                bag.clear();
                bar.clear();
                Containers.copy(savedBag, bag);
                Containers.copy(savedBar, bar);
                clear();
                then.run();
            });
        });
    }

    private static ItemContainer save(ItemContainer pocket) {
        var saved = new SimpleItemContainer(pocket.getCapacity());
        Containers.copy(pocket, saved);
        pocket.clear();
        return saved;
    }

    private void exercise(PretendPlayer player, BlueprintStation printer, ItemContainer bag, ItemContainer bar, Runnable done) {
        test.later(3, () -> player.click("Storage", 2, false));
        test.later(7, () -> {
            test.expect(printer.contents().isEmpty(), "an empty drawing stays in the visitor's pocket");
            player.click("Storage", 0, false);
            player.click("Storage", 1, true);
        });
        test.later(11, () -> {
            test.expect(player.slots("Plan").equals(List.of("1 " + PLAN)) && player.slots("Supply0").equals(List.of("1 " + STONE))
                && "1 / 2".equals(player.text("Count0")) && player.seen().contains("#Short0"),
                "the drawing and one right-clicked block reach separate slots");
            player.click("Next");
        });
        test.later(15, () -> {
            test.expect("2 / 2".equals(player.text("Page")) && !player.seen().contains("#Row1")
                && player.slots("Icon0").equals(List.of("1 " + STRIP.getLast())), "the last page holds one material");
            var other = InstrumentSnapshot.read(open(InstrumentSnapshot.viewer(), 4));
            test.expect("1 / 2".equals(other.labels().get("#Page")), "a second viewer keeps their own checklist page");
            player.click("Icon0", 0, false);
            player.click("Previous");
            player.click("Rotate");
            player.click("Mirror");
            player.click("XPlus");
            player.click("YPlus");
            player.click("ZMinus");
            player.click("Print");
        });
        test.later(19, () -> {
            test.expect(!printer.running() && printer.contents().size() == 2 && "1 / 2".equals(player.text("Page"))
                && "90° · Mirror X".equals(player.text("Transform")) && "1 × 1 × 6".equals(player.text("Dimensions"))
                && "X 2  Y 1  Z -1".equals(player.text("Offset")), "rotation and offsets update before preview approval");
            player.click("Preview");
        });
        test.later(24, () -> {
            test.expect(!printer.running() && player.text("Status").contains("Preview"), "a preview spends nothing");
            player.click(BlockScreen.CLOSE);
        });
        test.later(28, () -> {
            test.expect(!player.hasPage(), "close the controls to see the outlines");
            player.open(open(player.ref(), 4));
        });
        test.later(32, () -> player.click("Print"));
        test.later(38, () -> {
            test.expect(printer.running() && printer.progress() == 1 && player.seen().contains("#Fill0")
                && !player.seen().contains("#TopIdle") && "1 / 6".equals(player.text("Progress")),
                "confirm after looking at the site to move the pen and count the first block");
            player.click("Plan", 0, false);
            player.click("Rotate");
            player.click("Storage", 1, true);
        });
        test.later(42, () -> {
            test.expect(printer.running() && "1 / 1".equals(player.text("Count0")) && player.seen().contains("#Enough0")
                && "90° · Mirror X".equals(player.text("Transform")), "the job locks its plan and accepts a top-up");
            player.click("Stop");
        });
        test.later(46, () -> {
            test.expect(!printer.running() && player.seen().contains("#TopIdle"), "Stop parks the pen");
            player.click("Supply0", 0, false);
            player.click("Plan", 0, false);
        });
        test.later(50, () -> {
            var pockets = List.of(bag, bar).stream().flatMap(p -> Containers.stacks(p).stream()).toList();
            test.expect(printer.contents().isEmpty() && player.seen().contains("#Empty")
                && pockets.stream().filter(s -> STONE.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum() == 3
                && pockets.stream().mapToInt(ItemStack::getQuantity).sum() == 5
                && pockets.stream().filter(s -> printer.accepts(0, s)).count() == 1,
                "three unused blocks and the original reusable drawing return to the visitor");
            player.click(BlockScreen.CLOSE);
        });
        test.later(54, () -> player.open(open(player.ref(), 10)));
        test.later(58, () -> player.click("Mirror"));
        test.later(62, () -> {
            test.expect(player.text("Transform").contains("Pair Z"), "the symmetry mirror changes the paired axis");
            player.stand(x + 22.5, y, z + 6.5);
            player.click("XPlus");
        });
        test.later(66, () -> {
            test.expect(!player.hasPage() && station(10).offset().equals("X 1  Y 0  Z 0"),
                "moving out of reach closes the drafting controls before another change");
            done.run();
        });
    }
}
