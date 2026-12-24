package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.interaction.BlockHit;
import org.joml.Vector3d;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BlueprintArchive;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.RecipeBoard;
import com.hytaleinfinite.kinetic.ui.BlueprintPage;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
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
                "#Print", "#Stop", "#Preview", "#Rotate", "#Mirror", "#Next", "#Previous", "#Close",
                "#Recipes", "#Save", "#Craft", "#Stock", "#Board4", "#Link", "#Diagonal"))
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
            bag.setItemStackForSlot((short) 3, new ItemStack(BlueprintStation.POWDER));
            handPreview(player, plan, () -> {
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
        });
    }

    private void handPreview(PretendPlayer player, ItemStack plan, Runnable then) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var previous = new Rotation3f(head.getRotation());
        var hotbar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var active = hotbar.getActiveSlot();
        Blocks.place(world, x + 4, y + 1, z + 8, STONE, RotationTuple.NONE);
        head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, actor), new Vector3d(x + 4.5, y + 1.5, z + 8.5)));
        hotbar.getInventory().setItemStackForSlot((short) 0, plan);
        if (active != 0) hotbar.setActiveSlot((byte) 0, actor, store);
        var mode = store.getComponent(actor, Player.getComponentType()).getGameMode();
        if (mode == GameMode.Creative) Player.setGameMode(actor, GameMode.Adventure, store);
        var pinned = new ItemStack[1];
        var named = new ItemStack[1];
        int sent = player.projections.get();
        test.later(17, () -> {
            var model = player.blueprint;
            test.expect(model != null && model.blocksChange.length == STRIP.size() && model.position.x() == x + 4
                && model.position.y() == y + 1 && model.position.z() == z + 7
                && model.blocksChange[5].block == BlockType.getAssetMap().getIndex(STRIP.getLast())
                && player.projections.get() == sent + 1 && Blocks.type(world, x + 4, y + 1, z + 7) == BlockType.EMPTY,
                "one handheld model packet with six actual blocks, aimed at the near face, without a world edit");
            test.expect(WorkshopUse.primary(world, player.ref()), "primary opens the held drawing");
        });
        test.later(21, () -> {
            player.click("Pin");
            player.click("Rotate");
            player.click("Mirror");
            player.click("XPlus");
            player.click("YPlus");
        });
        test.later(26, () -> {
            var projection = player.blueprint;
            test.expect(projection != null && projection.position.x() == x + 5 && projection.position.y() == y + 2
                && projection.position.z() == z + 7 && projection.blocksChange[0].z == 5
                && player.text("Position").startsWith("Pinned"), "rotate and flip a pinned layout then shift it east and up");
            test.expect(player.text("Notice").contains("Options") && player.text("Notice").contains("Apply"),
                "the pinned drawing refers to the two visible printer controls");
            player.type("Coords", "2147483647 0 0");
        });
        test.later(30, () -> player.click("Move"));
        test.later(34, () -> {
            test.expect(player.text("Notice").contains("256") && player.blueprint != null
                && player.blueprint.position.x() == x + 5, "reject a distant placement without shifting the model");
            player.type("Coords", (x + 7) + ", " + (y + 1) + ", " + (z + 3));
        });
        test.later(38, () -> player.click("Move"));
        test.later(42, () -> {
            var printer = station(4);
            var before = printer.settings();
            var at = new Vector3i(x + 4, y, z + 4);
            var drawing = hotbar.getInventory().getItemStack((short) 0);
            pinned[0] = drawing;
            printer.inventory().setItemStackForSlot((short) 0, drawing);
            test.expect(player.blueprint != null && player.blueprint.position.z() == z + 3
                && !printer.usePin(world, at, plan) && printer.usePin(world, at, drawing)
                && java.util.Arrays.equals(printer.settings(), new int[]{1, 1, 3, 1, -1}),
                "the station takes the typed corner, turn and flip from its exact sheet");
            printer.inventory().clear();
            printer.configure(world, at, before);
            player.click("Direct");
        });
        test.later(47, () -> {
            test.expect(!player.seen().contains("#Paste") && player.text("Notice").contains("Creative")
                && Blocks.type(world, x + 7, y + 1, z + 3) == BlockType.EMPTY,
                "a forged creative print click in adventure cannot place a free block");
            Player.setGameMode(actor, GameMode.Creative, store);
            Blocks.place(world, x + 7, y + 1, z + 8, "Furniture_Crude_Chest_Small", RotationTuple.NONE);
            player.click("Direct");
        });
        test.later(52, () -> {
            test.expect(player.seen().contains("#Paste") && player.text("Notice").contains("Blocked")
                && Blocks.type(world, x + 7, y + 1, z + 3) == BlockType.EMPTY,
                "creative printing protects a container before the first placement · " + player.text("Notice"));
            Blocks.place(world, x + 7, y + 1, z + 8, "air", RotationTuple.NONE);
            Blocks.place(world, x + 7, y + 1, z + 8, "Rock_Basalt", RotationTuple.NONE);
        });
        test.later(57, () -> {
            player.click("Direct");
            player.click("Close");
        });
        test.later(62, () -> {
            test.expect(!player.hasPage() && !ItemStack.isEmpty(hotbar.getInventory().getItemStack((short) 0)),
                "closing the page leaves the creative placement and drawing intact");
            for (int i = 0; i < STRIP.size(); i++) {
                var printed = Blocks.type(world, x + 7, y + 1, z + 8 - i);
                test.expect(printed != null && STRIP.get(i).equals(printed.getId()), "creative print honors rotated cell " + i);
                Blocks.place(world, x + 7, y + 1, z + 8 - i, "air", RotationTuple.NONE);
            }
            if (mode != GameMode.Creative) Player.setGameMode(actor, mode, store);
            test.expect(WorkshopUse.primary(world, player.ref()), "reopen the creative drawing after replacing the terrain");
        });
        test.later(65, () -> player.click("Follow"));
        test.later(67, () -> {
            test.expect("Following aim".equals(player.text("Position"))
                && player.blueprint != null && player.blueprint.position.z() == z + 2, "follow resumes at the near face with turned dimensions");
            player.click("Close");
        });
        test.later(71, () -> {
            var inventory = hotbar.getInventory();
            inventory.setItemStackForSlot((short) 0, new ItemStack(PLAN));
            player.ref().setLanguage("es-ES");
            test.expect(WorkshopUse.primary(world, player.ref()), "primary can start an air selection on a blank scroll");
        });
        test.later(75, () -> player.type("Point", "76"));
        test.later(79, () -> player.click("First"));
        test.later(83, () -> {
            test.expect(player.text("Notice").contains("75") && player.seen().contains("#Survey"),
                "the survey rejects an air corner beyond its reach");
            test.expect(player.text("ReachTip").contains("75 bloques") && player.text("SaveText").equals("Guardar plano"),
                "the default survey reach and save button follow the viewer language");
            player.ref().setLanguage("en-US");
            player.type("Point", "1");
        });
        test.later(87, () -> player.click("First"));
        test.later(91, () -> {
            test.expect(player.text("Selection").startsWith((x + 4) + ", " + (y + 1) + ", " + (z + 7)),
                "record a corner one block along the sight line in air · " + player.text("Selection"));
            player.type("Point", (x + 4) + " " + (y + 1) + " " + (z + 8));
        });
        test.later(95, () -> player.click("Last"));
        test.later(99, () -> player.click("Close"));
        test.later(103, () -> {
            var wire = player.surveyOutline;
            test.expect(wire != null && wire.time > 0 && wire.matrix[10] > 2 && wire.matrix[10] < 2.1
                && wire.matrix[12] == x + 4.5f && wire.matrix[14] == z + 8,
                "the marked corners draw a temporary outline around both selected cells");
            var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
            var before = motion.getMovementStates();
            var crouch = new MovementStates();
            crouch.crouching = true;
            motion.setMovementStates(crouch);
            test.expect(!player.requestHotbar(0, 3) && player.requestHotbar(0, 8),
                "only a crouched wheel step resizes the active face on a marked scroll");
            motion.setMovementStates(before);
            test.expect(!player.requestHotbar(0, 8) && WorkshopUse.primary(world, player.ref()),
                "ordinary slot changes are left alone");
        });
        test.later(107, () -> {
            test.expect(player.text("Selection").endsWith("1 × 1 × 3") && player.text("FaceText").endsWith("Z−"),
                "the aimed near face overrides the saved X face when scrolling · " + player.text("Selection"));
            player.click("Face");
            player.click("Grow");
            player.click("Face");
            player.click("Grow");
            player.type("Title", "East tower");
        });
        test.later(111, () -> {
            test.expect(player.text("Selection").endsWith("2 × 2 × 3") && player.text("FaceText").endsWith("Y+"),
                "grow vertically without losing the horizontal adjustment");
            player.click("Save");
        });
        test.later(116, () -> {
            var saved = hotbar.getInventory().getItemStack((short) 0);
            test.expect(station(4).accepts(0, saved) && player.text("Size").contains("2 × 2 × 3") && player.seen().contains("#Place"),
                "save a drawing with the selected air boundary · " + player.text("Size") + " · " + player.text("Notice"));
            named[0] = saved;
            test.expect("East tower · 2 × 2 × 3".equals(saved.getDisplayName().getRawText()),
                "the saved scroll carries the chosen title and dimensions · " + saved.getDisplayName().getRawText());
            player.click("Close");
        });
        test.later(121, () -> {
            hotbar.getInventory().clear();
            if (active != 0) hotbar.setActiveSlot(active, actor, store);
            head.setRotation(previous);
            Blocks.place(world, x + 4, y + 1, z + 8, "air", RotationTuple.NONE);
        });
        test.later(128, () -> {
            test.expect(player.blueprint == null, "stowing the scroll clears the private model");
            var owner = player.ref().getUuid();
            var namedFile = BlueprintArchive.request(owner, 10, false, true, true, named[0])
                .thenCompose(result -> BlueprintArchive.request(owner, 10, false, false, false, null));
            test.when(namedFile::isDone, 90, () -> {
                var result = namedFile.getNow(null);
                var bag = new SimpleItemContainer((short) 1);
                bag.setItemStackForSlot((short) 0, new ItemStack(PLAN));
                test.expect(result != null && result.copyTo(bag).startsWith("Copied") && named[0].equals(bag.getItemStack((short) 0)),
                    "file 10 preserves the chosen tower name and the drawing");
                if (result != null && result.data() != null) {
                    var bad = result.data().clone();
                    bad[7] ^= 1;
                    bag.setItemStackForSlot((short) 0, new ItemStack(PLAN));
                    test.expect(new BlueprintArchive.Result("", bad, false).copyTo(bag).startsWith("Invalid")
                        && new ItemStack(PLAN).equals(bag.getItemStack((short) 0)), "edited title bytes cannot pass the checksum");
                }
                new DraftingTableTests(test, world, x + 8, y + 2, z + 11).run(player, pinned[0], plan, named[0],
                    () -> new MobilePrintTests(test, world, x + 7, y + 1, z + 3).run(player, pinned[0], plan, then));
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
            player.click("Storage", 3, false);
            player.click("Next");
        });
        test.later(15, () -> {
            test.expect(player.slots("Supply1").equals(List.of("1 " + BlueprintStation.POWDER)),
                "a separate supply square holds the loose powder");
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
            test.expect(!printer.running() && printer.contents().size() == 3
                && printer.contents().contains(new ItemStack(BlueprintStation.POWDER)) && "1 / 2".equals(player.text("Page"))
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
            var model = player.blueprint;
            test.expect(model != null && model.position.x() == x + 6 && model.position.y() == y + 1 && model.position.z() == z + 3
                && model.blocksChange.length == 6 && model.blocksChange[0].z == 5 && model.blocksChange[0].x == 0
                && model.blocksChange[0].rotation != 0, "a station projects actual block ids, transformed coordinates and rotations");
            player.open(open(player.ref(), 4));
        });
        test.later(32, () -> player.click("Print"));
        test.later(38, () -> {
            test.expect(player.blueprint == null, "printing withdraws the model preview");
            test.expect(printer.shots() == 399 && player.text("PreviewTip").contains("399"),
                "the screen reports the remaining loaded placements");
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
            recipes(player, printer, bag, bar, done);
        });
    }

    private void recipes(PretendPlayer player, BlueprintStation printer, ItemContainer bag, ItemContainer bar, Runnable done) {
        String casing = "Kinetic_Riveted_Casing";
        String stairs = "Kinetic_Riveted_Stairs";
        var catalog = RecipeBoard.catalog();
        if (!test.expect(catalog.size() > 4 && catalog.getFirst().product().equals(new ItemStack(stairs, 4))
                && catalog.getFirst().cost().equals(List.of(new ItemStack(casing, 3))),
                "the board reads the actual four-stair Workbench recipe and other utility crafts")) {
            done.run();
            return;
        }
        test.expect(catalog.size() > 100 && catalog.stream().anyMatch(r -> r.product().getItemId().equals("Bench_Builders"))
            && catalog.stream().anyMatch(r -> r.size() > 4)
            && catalog.stream().allMatch(r -> r.size() <= 9 && RecipeBoard.find(r.id()) == r),
            "live crafting plans support game recipes and up to nine ingredients · " + catalog.size());
        var recipe = catalog.getFirst();
        player.stand(x + 4.5, y, z + 6.5);
        bag.clear();
        bar.clear();
        var marked = new ItemStack("Rock_Basalt").withMetadata("Test", Codec.INTEGER, 1);
        bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 5));
        bag.setItemStackForSlot((short) 1, marked);
        bag.setItemStackForSlot((short) 2, new ItemStack(casing, 6));
        printer.inventory().setItemStackForSlot((short) 0, survey());
        player.open(open(player.ref(), 4));
        test.later(3, () -> player.click("Stock"));
        test.later(7, () -> {
            test.expect(printer.contents().size() == 2 && printer.contents().contains(new ItemStack(STONE, 2))
                    && marked.equals(bag.getItemStack((short) 1)) && new ItemStack(STONE, 3).equals(bag.getItemStack((short) 0)),
                "load supplies only the missing blocks and leaves marked and surplus items untouched");
            player.click("Recipes");
        });
        test.later(11, () -> {
            test.expect(player.seen().contains("#Board") && !player.seen().contains("#Draft")
                    && "6 / 3".equals(player.text("Count0")) && player.slots("Output").equals(List.of("4 " + stairs)),
                "the board displays personal ingredients and a real batch size");
            player.click("Craft");
        });
        test.later(15, () -> {
            test.expect(player.text("Status").contains("Save") && bag.getItemStack((short) 2).getQuantity() == 6,
                "a recipe must be saved before it can spend ingredients");
            player.click("Save");
        });
        test.later(19, () -> {
            var encoded = BlueprintStation.CODEC.encode(printer, new ExtraInfo());
            var restored = BlueprintStation.CODEC.decode(encoded, new ExtraInfo());
            test.expect(recipe.id().equals(restored.bookmark(0)) && recipe.id().equals(printer.clone().bookmark(0))
                && restored.bookmark(1).isEmpty(), "saved recipes survive clone and reload separately from the drawing");
            player.click("NextOne");
        });
        test.later(23, () -> {
            test.expect(!player.slots("Output").equals(List.of("4 " + stairs)), "browse without rewriting the saved plan");
            player.click("Board1");
        });
        test.later(27, () -> player.click("Craft"));
        test.later(32, () -> {
            test.expect("3 / 3".equals(player.text("Count0")) && count(stairs, bag, bar) == 4
                    && count(casing, bag, bar) == 3, "redo the saved recipe from the bag exactly once");
            player.click(BlockScreen.CLOSE);
        });
        test.later(36, () -> player.open(open(player.ref(), 4)));
        test.later(40, () -> player.click("Recipes"));
        test.later(64, () -> player.click("Craft"));
        test.later(68, () -> {
            test.expect(count(stairs, bag, bar) == 8 && count(casing, bag, bar) == 0,
                "a reopened board remembers the recipe and charges another complete batch");
            player.click("Craft");
        });
        test.later(72, () -> {
            test.expect(count(stairs, bag, bar) == 8 && printer.contents().size() == 2,
                "missing ingredients never create free stairs or consume the printer's supply");
            player.type("Search", "NoRecipeLikeThisOne");
        });
        test.later(78, () -> {
            test.expect("0 / 0".equals(player.text("RecipeIndex")) && player.text("Product").contains("No matching"),
                "empty search cannot point at a previous recipe");
            player.click("Batch");
        });
        test.later(84, () -> {
            player.type("Search", "BENCH builders");
        });
        test.later(90, () -> {
            test.expect(player.slots("Output").contains("1 Bench_Builders"), "search the native product by words in any case");
            player.type("Search", "riveted stairs");
        });
        test.later(106, () -> {
            bag.clear();
            bar.clear();
            bag.setItemStackForSlot((short) 0, new ItemStack(casing, 13));
            test.expect(player.slots("Output").contains("4 " + stairs), "return to the pinned recipe without changing its slot");
            player.click("Batch");
        });
        test.later(112, () -> {
            test.expect(count(stairs, bag, bar) == 16 && count(casing, bag, bar) == 1,
                "one stack action buys only complete batches · " + player.text("Status"));
            player.click(BlockScreen.CLOSE);
        });
        test.later(152, () -> {
            var at = new Vector3i(x + 4, y, z + 4);
            var bench = RecipeBoard.find("Bench_Builders");
            bag.clear();
            bar.clear();
            WorkbenchStockTests.board(test, world, at, printer, player, bag);
            var markedLog = new ItemStack("Wood_Oak_Trunk", 3).withMetadata("Saw", Codec.INTEGER, 8);
            bag.setItemStackForSlot((short) 0, new ItemStack("Wood_Oak_Trunk", 2));
            bag.setItemStackForSlot((short) 1, new ItemStack("Rock_Stone", 3));
            bag.setItemStackForSlot((short) 2, markedLog);
            bag.setItemStackForSlot((short) 3, new ItemStack("Wood_Oak_Trunk", 3));
            if (test.expect(bench != null && bench.pin(world, at, printer, player.ref(), 3, ""),
                    "save a native bench bill with resource-type inputs")) {
                var missing = bench.craft(world, at, printer, player.ref(), 3);
                test.expect(missing.contains("Missing") && count("Rock_Stone", bag, bar) == 3,
                    "one missing log refuses the whole bill and skips marked supplies · " + missing);
                bag.setItemStackForSlot((short) 3, new ItemStack("Wood_Oak_Trunk", 4));
                String result = bench.craft(world, at, printer, player.ref(), 3);
                test.expect(result.startsWith("Crafted") && count("Bench_Builders", bag, bar) == 1
                    && count("Rock_Stone", bag, bar) == 0 && markedLog.equals(bag.getItemStack((short) 2))
                    && count("Wood_Oak_Trunk", bag, bar) == 3, "charge six logs across stacks and three rock · " + result);
            }
            new PlanTests(test, world, x + 4, y + 1, z + 8).run(player, bag, bar,
                () -> archive(player, printer, bag, done));
        });
    }

    private void archive(PretendPlayer player, BlueprintStation printer, ItemContainer bag, Runnable done) {
        var source = printer.inventory().getItemStack((short) 0);
        bag.clear();
        bag.setItemStackForSlot((short) 2, new ItemStack(PLAN));
        var invalid = new BlueprintArchive.Result("", new byte[25], false);
        test.expect(invalid.copyTo(bag).startsWith("Invalid") && new ItemStack(PLAN).equals(bag.getItemStack((short) 2)),
            "corrupt drawing files cannot overwrite a blank sheet");
        test.expect(!BlueprintArchive.request(player.ref().getUuid(), 2, true, true, false, source).join().confirm()
                && BlueprintArchive.request(player.ref().getUuid(), 0, false, false, false, null).join().data() == null,
            "shared drawings are read-only and file slots start at one");
        player.ref().setLanguage("fr-FR");
        player.open(open(player.ref(), 4));
        test.later(4, () -> player.click("Jobs"));
        test.later(8, () -> player.type("Origin", "257 0 1"));
        test.later(12, () -> player.click("SetOrigin"));
        test.later(16, () -> {
            test.expect(player.seen().contains("#Setup") && player.text("Status").contains("256"),
                "the drawing panel explains an out-of-range offset");
            test.expect("Fichiers".equals(player.text("FilesText")) && "Décalage".equals(player.text("UnitsText"))
                && player.text("Status").contains("axe"), "the printer shows French controls and the axis limit");
            player.ref().setLanguage("en-US");
            player.click("Units");
        });
        test.later(20, () -> player.type("Origin", (x + 26) + " " + y + " " + (z + 1)));
        test.later(24, () -> player.click("SetOrigin"));
        test.later(28, () -> {
            test.expect("X 22  Y 0  Z -3".equals(printer.offset()), "the printer accepts a typed world origin beyond sixteen blocks");
            player.click("Files");
        });
        test.later(32, () -> player.click("PrevFile"));
        test.later(44, () -> {
            test.expect("East tower".equals(player.text("FileTitle")) && player.text("FileDetail").contains("2 × 2 × 3")
                && player.text("FileDetail").contains("KiB"), "browse a named drawing before importing · " + player.text("FileTitle"));
            player.click("Shelf");
        });
        test.later(54, () -> {
            test.expect("Empty slot".equals(player.text("FileTitle")) && player.text("FileDetail").isEmpty()
                && !player.seen().contains("#Export"), "switching to Shared hides the owner's private file details");
            player.click("Shelf");
        });
        test.later(59, () -> player.click("NextFile"));
        test.later(66, () -> player.click("Export"));
        test.later(70, () -> test.when(() -> player.text("Status").startsWith("Saved in file"), 90, () -> {
            test.expect(player.seen().contains("#Archive") && player.text("Status").startsWith("Saved in file"),
                "archive the inserted plan in private file 1 · " + player.text("Status"));
            player.click("Export");
            test.when(() -> "Replace".equals(player.text("ExportText")) && "Drawing 1".equals(player.text("FileTitle")), 90, () -> {
                test.expect("Replace".equals(player.text("ExportText")), "an existing file needs explicit replacement");
                test.expect("Drawing 1".equals(player.text("FileTitle")) && player.text("FileDetail").contains("6 blocks"),
                    "a new unnamed drawing refreshes the file picker · " + player.text("FileTitle"));
                player.click("Import");
                test.when(() -> printer.accepts(0, bag.getItemStack((short) 2)), 90, () -> {
                    test.expect(source.equals(bag.getItemStack((short) 2)) && source.equals(printer.inventory().getItemStack((short) 0)),
                        "import onto the blank sheet and keep the source drawing unchanged · " + player.text("Status"));
                    player.click(BlockScreen.CLOSE);
                    test.later(5, () -> creative(player, printer, done));
                });
            });
        }));
    }

    private void creative(PretendPlayer player, BlueprintStation printer, Runnable done) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var mode = store.getComponent(actor, Player.getComponentType()).getGameMode();
        Player.setGameMode(actor, GameMode.Creative, store);
        var at = new Vector3i(x + 4, y, z + 4);
        for (int i = 0; i < STRIP.size(); i++) Blocks.place(world, x + 4 + i, y + 3, z + 9, "air", RotationTuple.NONE);
        var stock = printer.contents();
        int shots = printer.shots();
        printer.configure(world, at, new int[]{0, 0, 0, 3, 5});
        for (String key : List.of("Preview", "Print")) printer.click(world, at.x, at.y, at.z, player.ref(), key);
        test.later(4, () -> {
            test.expect(!printer.running() && printer.progress() == STRIP.size() && stock.equals(printer.contents()) && shots == printer.shots(),
                "a creative visitor prints six cells in one batch with no payment");
            for (int i = 0; i < STRIP.size(); i++) {
                test.expect(STRIP.get(i).equals(Blocks.type(world, x + 4 + i, y + 3, z + 9).getId()),
                    "creative print follows the ordered palette at " + i);
                Blocks.place(world, x + 4 + i, y + 3, z + 9, "air", RotationTuple.NONE);
            }
            if (mode != GameMode.Creative) Player.setGameMode(actor, mode, store);
            test.later(6, () -> resume(player, printer, at, done));
        });
    }

    private BlueprintStation reload(Vector3i at, BlueprintStation station) {
        @SuppressWarnings("unchecked")
        var type = (ComponentType<ChunkStore, BlueprintStation>) ChunkStore.REGISTRY.getData().getComponentType("KineticBlueprint");
        var entity = BlockModule.getBlockEntity(world, at.x, at.y, at.z);
        var data = BlueprintStation.CODEC.encode(station, new ExtraInfo());
        var copy = BlueprintStation.CODEC.decode(data, new ExtraInfo());
        test.expect(data.equals(BlueprintStation.CODEC.encode(station.clone(), new ExtraInfo()))
            && data.equals(BlueprintStation.CODEC.encode(copy, new ExtraInfo())), "the printer save and live copy agree exactly");
        entity.getStore().replaceComponent(entity, type, copy);
        return station(4);
    }

    private void resume(PretendPlayer player, BlueprintStation printer, Vector3i at, Runnable done) {
        for (short i = 1; i < printer.inventory().getCapacity(); i++) printer.inventory().removeItemStackFromSlot(i);
        printer.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, 2));
        printer.inventory().setItemStackForSlot((short) 2, new ItemStack(BlueprintStation.POWDER));
        if (printer.skip()) printer.click(world, at.x, at.y, at.z, player.ref(), "Missing");
        for (String action : List.of("Preview", "Print", "Pause")) printer.click(world, at.x, at.y, at.z, player.ref(), action);
        var paused = reload(at, printer);
        int charge = paused.shots();
        test.later(8, () -> {
            test.expect(paused != null && paused != printer && paused.running() && paused.paused()
                && paused.progress() == 0 && paused.shots() == charge && count(STONE, paused.inventory()) == 2,
                "a saved operator pause survives eight loaded ticks with the full stock");
            paused.click(world, at.x, at.y, at.z, player.ref(), "Pause");
        });
        test.later(19, () -> {
            var next = reload(at, paused);
            test.expect(next != null && next.running() && next.progress() == 1 && next.projectile() == null
                && next.status().contains("Resuming") && count(STONE, next.inventory()) == 1,
                "a running order reloads at the first unpaid cell without charging a second time · " + next.status());
            player.stand(x + 30.5, y + 1, z + 7.5);
            test.later(27, () -> {
                test.expect(next.progress() == 2 && next.running() && next.status().startsWith("Need ")
                    && next.shots() == (charge == 0 ? 398 : charge - 2) && count(STONE, next.inventory()) == 0
                    && STONE.equals(Blocks.type(world, x + 4, y + 3, z + 9).getId())
                    && STONE.equals(Blocks.type(world, x + 5, y + 3, z + 9).getId()),
                    "the same operator beyond sixteen blocks resumes without a second preview, paying once for each cell · " + next.status());
                player.stand(x + 4.5, y, z + 6.5);
                next.click(world, at.x, at.y, at.z, player.ref(), "Stop");
                for (int i = 0; i < 2; i++) Blocks.place(world, x + 4 + i, y + 3, z + 9, "air", RotationTuple.NONE);
                var stopped = reload(at, next);
                test.expect(!stopped.running(), "an explicit stop clears the saved order");
                matchAir(player, stopped, at, done);
            });
        });
    }

    private void matchAir(PretendPlayer player, BlueprintStation printer, Vector3i at, Runnable done) {
        int px = x + 4, py = y + 3, pz = z + 9;
        var corner = new Vector3i(x + 4, y, z + 16);
        var sheet = BlueprintStation.survey(world, corner, new Vector3i(corner).add(0, 1, 0));
        printer.inventory().clear();
        printer.inventory().setItemStackForSlot((short) 0, sheet);
        printer.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, 2));
        var click = (java.util.function.Consumer<String>) action -> printer.click(world, at.x, at.y, at.z, player.ref(), action);
        int charge = printer.shots();
        Blocks.place(world, px, py, pz, "Kinetic_Riveted_Stairs", RotationTuple.NONE);
        for (String action : List.of("Obstructions", "Preview", "Print")) click.accept(action);
        test.later(6, () -> {
            test.expect(!printer.running() && charge == printer.shots() && count(STONE, printer.inventory()) == 2
                && "Kinetic_Riveted_Stairs".equals(Blocks.type(world, px, py, pz).getId()), "Cubes preserves a shaped obstruction");
            Blocks.place(world, px, py, pz, STONE, RotationTuple.NONE);
            Blocks.place(world, px, py + 1, pz, "Furniture_Crude_Chest_Small", RotationTuple.NONE);
            for (int i = 0; i < 2; i++) click.accept("Obstructions");
            click.accept("Preview");
            test.expect(printer.mode() == BlueprintStation.Mode.EXACT && printer.status().startsWith("Cannot clear")
                && "Furniture_Crude_Chest_Small".equals(Blocks.type(world, px, py + 1, pz).getId()),
                "Match air refuses a container in a negative space · " + printer.status());
            Blocks.place(world, px, py + 1, pz, "air", RotationTuple.NONE);
            Blocks.place(world, px, py + 1, pz, STONE, RotationTuple.NONE);
        });
        test.later(13, () -> {
            click.accept("Preview");
            test.expect(printer.status().contains("Clear 1"), "the preview shows the precise number of removals · " + printer.status());
            Blocks.place(world, px, py + 1, pz, "Rock_Basalt", RotationTuple.NONE);
            click.accept("Print");
        });
        test.later(20, () -> {
            test.expect(!printer.running() && charge == printer.shots()
                && "Rock_Basalt".equals(Blocks.type(world, px, py + 1, pz).getId()),
                "a replacement after preview cancels the air edit before it can spend powder");
            for (int i = 0; i < 2; i++) click.accept("Obstructions");
            click.accept("Preview");
            click.accept("Print");
            var saved = reload(at, printer);
            test.expect(saved.running() && saved.mode() == BlueprintStation.Mode.EXACT,
                "the confirmed air edit persists with its original block and pose");
        });
        test.later(41, () -> {
            var resumed = station(4);
            test.expect(!resumed.running() && resumed.shots() == charge - 1 && count(STONE, resumed.inventory()) == 2
                && Blocks.type(world, px, py + 1, pz) == BlockType.EMPTY && STONE.equals(Blocks.type(world, px, py, pz).getId()),
                "Match air clears only the confirmed block for one shot, leaving the already matching root · " + resumed.status());
            Blocks.place(world, px, py + 1, pz, "air", RotationTuple.NONE);
            Blocks.place(world, px, py, pz, "air", RotationTuple.NONE);
            reach(player, resumed, at, done);
        });
    }

    private void reach(PretendPlayer player, BlueprintStation printer, Vector3i at, Runnable done) {
        var target = new Vector3i(at).add(256, 0, 0);
        var nearby = new Vector3i(x + 4, y, z + 16);
        printer.inventory().clear();
        printer.inventory().setItemStackForSlot((short) 0, BlueprintStation.survey(world, nearby, nearby));
        printer.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE));
        int charge = printer.shots();
        test.expect(Blocks.type(world, target.x, target.y, target.z) == BlockType.EMPTY
            && printer.configure(world, at, new int[]{0, 0, 256, 0, 0}), "load a destination exactly 256 blocks from the printer");
        for (int axis = 2; axis < 5; axis++) {
            for (int sign : List.of(-1, 1)) {
                int[] values = {0, 0, 0, 0, 0};
                values[axis] = sign * 256;
                test.expect(BlueprintStation.validSettings(false, values), "range includes signed axis limit " + sign * axis);
                values[axis] += sign;
                test.expect(!printer.configure(world, at, values) && printer.settings()[2] == 256,
                    "one cell past the signed limit leaves the last accepted corner intact " + sign * axis);
            }
        }
        for (String key : List.of("Preview", "Print")) printer.click(world, at.x, at.y, at.z, player.ref(), key);
        test.later(7, () -> {
            var shot = printer.projectile();
            test.expect(shot != null && shot.x > at.x + 32 && shot.x < target.x - 32 && count(STONE, printer.inventory()) == 1,
                "a remote shot passes over intermediate sections without paying before arrival");
        });
        test.later(20, () -> {
            var block = Blocks.type(world, target.x, target.y, target.z);
            test.expect(block != null && STONE.equals(block.getId()) && !printer.running()
                && printer.shots() == charge - 1 && count(STONE, printer.inventory()) == 0,
                "the far loaded destination receives one paid block · " + printer.status());
            Blocks.place(world, target.x, target.y, target.z, "air", RotationTuple.NONE);
            done.run();
        });
    }

    static int count(String id, ItemContainer... pockets) {
        return List.of(pockets).stream().flatMap(p -> Containers.stacks(p).stream())
            .filter(stack -> id.equals(stack.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }
}
