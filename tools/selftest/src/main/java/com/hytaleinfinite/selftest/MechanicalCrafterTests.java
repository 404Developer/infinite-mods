package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.kinetic.crafting.CraftingParcels;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter.Arrow;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafters;
import com.hytaleinfinite.kinetic.crafting.MechanicalRecipes;
import com.hytaleinfinite.kinetic.crafting.WallCrafts;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Independent walls, each with just one motor behind the bottom left face. */
final class MechanicalCrafterTests {
    private static final String DEPOT = "Kinetic_Depot";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String CHEST = "Furniture_Crude_Chest_Small";

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Rig single = new Rig(1, 3, SOUTH, "I");
    private final Rig cog = new Rig(5, 3, SOUTH, "B", "s");
    private final Rig row = new Rig(8, 3, SOUTH, "III");
    private final Rig sparse = new Rig(14, 3, SOUTH, "I.I", ".I.");
    private final Rig flywheel = new Rig(20, 3, SOUTH, "BBB", "BsB", "BBB");
    private final Rig wheel = new Rig(2, 10, SOUTH, ".KKK.", ".BsB.", "K...K", ".BsB.", ".KKK.");
    private final Rig wide = new Rig(11, 10, SOUTH, "..B..", ".B.B.", "B.s.B", ".B.B.", "..B..");
    private final Rig sideways = new Rig(20, 12, EAST, "ae");
    private final Rig pumps = new Rig(2, 17, SOUTH, "pap");
    private final Rig interruption = new Rig(8, 17, SOUTH, "i", "p");
    private final Rig openings = new Rig(14, 17, SOUTH, "6I", "6C");
    private final Rig bench = new Rig(20, 17, SOUTH, "XXX", "XXX", "XXX");
    private final Rig bracket = new Rig(25, 17, SOUTH, "AB", "B.");
    private final List<Rig> rigs = List.of(single, cog, row, sparse, flywheel, wheel, wide, sideways, pumps, interruption, openings, bench, bracket);
    private double paused;

    MechanicalCrafterTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(335, this::clear);
        test.step(340, this::build);
        test.step(345, this::wire);
        test.step(351, this::supply);
        test.step(360, this::moving);
        test.step(365, this::fix);
        test.step(372, () -> paused = single.root().progress());
        test.step(385, this::resume);
        test.step(417, this::first);
        test.step(438, this::second);
        test.step(470, this::large);
        test.step(492, this::retry);
        test.step(502, this::feedParcel);
        test.step(549, this::last);
        test.step(571, this::clear);
        upgradedBench();
        liveStock();
        products();
        largeRecipe();
        return Math.max(707, new FittingRecipeTests(test, world, x + 4, y, z + 23).schedule());
    }

    private void largeRecipe() {
        var copper = new ItemStack("Ingredient_Bar_Copper");
        var iron = new ItemStack(IRON);
        String output = "SelfTest_Thin_Cable";
        test.step(580, sideways::build);
        test.step(586, () -> {
            sideways.route();
            sideways.speed(128);
            test.expect(MechanicalCrafters.select(world, sideways.bx(1), sideways.by(0), sideways.bz(1), new ItemStack(output))
                && sideways.port(1, 0).insert(iron, false) == 1 && sideways.port(0, 0).insert(copper, false) == 1,
                "one sample on each face opens a recipe larger than the wall");
        });
        test.step(593, () -> {
            var face = sideways.face(0, 0);
            var port = sideways.port(0, 0);
            test.expect(face.required() == 150 && sideways.root().required() == 2 && port.insert(iron, false) == 0
                && port.insert(copper.withQuantity(50), true) == 50 && face.supplied() == 1, "bulk input previews only matching units");
            for (int i = 0; i < 3; i++) test.expect(port.insert(copper.withQuantity(50), false) == (i < 2 ? 50 : 49),
                "a bulk ingredient stops at its exact amount · " + i);
            var copy = MechanicalCrafter.CODEC.decode(MechanicalCrafter.CODEC.encode(face, new ExtraInfo()), new ExtraInfo());
            test.expect(copy.supplied() == 150 && copy.contents().stream().mapToInt(ItemStack::getQuantity).sum() == 150
                && copy.contents().stream().allMatch(s -> s.getQuantity() <= s.getItem().getMaxStack()),
                "all extra units survive a save and split into legal stacks for recovery");
        });
        test.step(608, () -> {
            test.expect(sideways.root().progress() == 0 && sideways.face(0, 0).supplied() == 150,
                "the wall keeps all paid units while another face is short");
            var recovered = sideways.take(0, 0);
            if (test.expect(recovered != null && recovered.getQuantity() + sideways.face(0, 0).supplied() == 150,
                    "a hand can recover a full stack from a waiting input")) {
                test.later(4, () -> test.expect(sideways.port(0, 0).insert(recovered, false) == recovered.getQuantity()
                    && sideways.port(1, 0).insert(iron.withQuantity(3), false) == 1, "restore a full stack and pay only the final missing bar"));
            }
        });
        test.step(656, () -> {
            sideways.collect(output, 1);
            test.expect(sideways.face(0, 0).contents().isEmpty() && sideways.root().contents().isEmpty(),
                "all bulk inputs are consumed once at completion");
            var pos = BlockPos.pack(sideways.bx(0), sideways.by(0), sideways.bz(0));
            var paid = List.of(copper.withQuantity(50), iron.withQuantity(2), copper.withQuantity(50), copper.withQuantity(50));
            test.expect(!CraftingParcels.load(world, pos, paid.subList(1, paid.size()), output, false)
                && CraftingParcels.load(world, pos, paid, output, true) && sideways.root().supplied() == 0
                && CraftingParcels.load(world, pos, paid, output, false)
                && sideways.root().supplied() + sideways.face(0, 0).supplied() == 152,
                "only a complete bulk parcel loads, including ingredients split between stacks");
        });
        test.step(706, () -> {
            sideways.collect(output, 1);
            sideways.clear();
        });
    }

    private void products() {
        test.step(580, () -> {
            single.build();
            bracket.build();
        });
        test.step(586, () -> {
            single.speed(128);
            bracket.speed(250);
            bracket.route();
            var outlet = BlockPos.pack(bracket.bx(1), bracket.by(1), bracket.bz(1));
            var dough = List.of(new ItemStack("Ingredient_Flour"), new ItemStack("Food_Egg", 2),
                new ItemStack("*Deco_Tankard_State_Filled_Water"));
            test.expect(CraftingParcels.load(world, outlet, dough, "Ingredient_Dough", false),
                "a wall accepts the dough recipe with a return container");
            test.expect(single.port(0, 0).insert(new ItemStack("SelfTest_Thin_Cable"), false) == 1,
                "feed a recipe with guaranteed, optional and disabled products");
        });
        test.step(631, () -> {
            var expected = new ItemStack("Kinetic_Plate_Iron", 2).withMetadata("WorkshopLot",
                com.hypixel.hytale.codec.Codec.INTEGER, 87);
            var root = single.root();
            test.expect(root.finished() && expected.equals(root.item())
                && expected.withQuantity(1).equals(root.extract(1, i -> true, false)), "a partial take preserves the rolled stack metadata");
            var saved = MechanicalCrafter.CODEC.decode(MechanicalCrafter.CODEC.encode(root, new ExtraInfo()), new ExtraInfo());
            for (var copy : List.of(saved, root.clone())) {
                test.expect(expected.withQuantity(1).equals(copy.extract(64, i -> true, true))
                    && expected.withQuantity(1).equals(copy.extract(64, i -> true, false)), "preview leaves the partial output intact");
                if (one(copy.item(), "Ingredient_Salt", 1)) copy.extract(1, i -> true, false);
                test.expect(one(copy.extract(1, i -> true, false), "Container_Bucket", 1) && !copy.finished() && copy.item() == null,
                    "a reloaded outlet skips disabled products and returns its container exactly once");
            }
            test.expect(expected.withQuantity(1).equals(single.take(0, 0)) && java.util.Objects.equals(root.item(),
                MechanicalCrafter.CODEC.decode(MechanicalCrafter.CODEC.encode(root, new ExtraInfo()), new ExtraInfo()).item()),
                "manual collection advances the saved queue");
            if (one(root.item(), "Ingredient_Salt", 1)) single.take(0, 0);
            test.expect(one(single.take(0, 0), "Container_Bucket", 1) && single.take(0, 0) == null,
                "a player can empty the remaining products without reloading inputs");
            bracket.collect("Ingredient_Dough", 1);
        });
        test.step(646, () -> {
            bracket.collect("Deco_Tankard", 1);
            single.clear();
            bracket.clear();
        });
    }

    private void liveStock() {
        var wall = new Rig(14, 3, SOUTH, "XXX", "XXX", "XXX");
        var cow = new MobContainer.Imprint("Cow", 2, 2, 3).item();
        var metal = new ItemStack("Circuitry_Ingot_Silvered_Adamantite");
        test.step(580, wall::build);
        test.step(585, () -> {
            wall.route();
            wall.speed(128);
            int mid = wall.end;
            test.expect(MechanicalCrafters.select(world, wall.bx(mid), wall.by(2), wall.bz(mid),
                new ItemStack("Circuitry_Core_Carbon")), "select a carrier core at the actual wall outlet");
            for (int i = 0; i < 9; i++) test.expect(wall.port(i % 3, i / 3).insert(i == 0 ? cow : metal, false) == 1,
                "load a core job with a captured creature on its first face");
        });
        test.step(602, () -> test.expect(wall.root().progress() == 0 && cow.equals(wall.face(0, 0).item())
            && wall.root().status().contains("No matching"), "a powered wall never progresses with an occupied carrier"));
        test.step(612, () -> test.expect(cow.equals(wall.take(0, 0))
            && wall.port(0, 0).insert(new ItemStack(cow.getItemId()), false) == 1,
            "recover the exact imprint and replace it with a clean shell on the same cached wall"));
        test.step(698, () -> {
            wall.collect("Circuitry_Core_Carbon", 1);
            wall.clear();
        });
        var resin = new Rig(20, 3, SOUTH, "XX", "XX");
        test.step(580, resin::build);
        test.step(585, () -> {
            resin.route();
            resin.speed(128);
            long outlet = BlockPos.pack(resin.bx(1), resin.by(1), resin.bz(1));
            var sand = new ItemStack("Soil_Sand_Ashen", 3);
            var solvent = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "Naphtha");
            var marked = solvent.withMetadata("Label", com.hypixel.hytale.codec.Codec.STRING, "reserved");
            test.expect(!CraftingParcels.load(world, outlet, List.of(sand, marked), "Circuitry_Plant_Resin", false),
                "a labelled Naphtha canister cannot be spent by an ordinary wall bill");
            test.expect(CraftingParcels.load(world, outlet, List.of(sand, solvent), "Circuitry_Plant_Resin", false),
                "a dedicated Naphtha canister can be paid for resin on a real wall");
        });
        test.step(660, () -> resin.collect("Circuitry_Plant_Resin", 1));
        test.step(689, () -> {
            resin.collect(FluidContainers.EMPTY, 1);
            resin.clear();
        });
    }

    private void upgradedBench() {
        var wall = new Rig(18, 17, SOUTH, "XXXXX", "XXXXX", "XXXXX");
        int bx = wall.bx(wall.end), by = wall.by(2), bz = wall.bz(wall.end);
        long outlet = BlockPos.pack(bx, by, bz);
        String pick = "Tool_Pickaxe_Cobalt";
        var parts = List.of(new ItemStack("Ingredient_Bar_Cobalt", 7), new ItemStack("Ingredient_Leather_Heavy", 2),
            new ItemStack("Ingredient_Fabric_Scrap_Shadoweave", 4));
        test.step(580, () -> {
            wall.build();
            for (int i = -2; i <= 2; i++) test.place(bx + i, by - 1, bz + 1, "Rock_Stone", UP);
        });
        test.step(585, () -> {
            wall.route();
            wall.speed(250);
            var jobs = WallCrafts.recipes();
            test.expect(jobs.stream().anyMatch(r -> pick.equals(r.getOutputs()[0].getItemId())
                    && WallCrafts.requirements(r).contains("tier 2"))
                && jobs.stream().anyMatch(r -> "Rune_Aoe_Up".equals(r.getOutputs()[0].getItemId())
                    && WallCrafts.requirements(r).contains("power + recipe c"))
                && jobs.stream().anyMatch(r -> "Food_Pie_Apple".equals(r.getOutputs()[0].getItemId())
                    && WallCrafts.requirements(r).contains("Learn recipe"))
                && jobs.stream().anyMatch(r -> WallCrafts.requirements(r).contains("Memories level")),
                "the wall lists tier, augment, knowledge and memory requirements · " + jobs.size());
            test.expect(!CraftingParcels.load(world, outlet, parts, pick, true),
                "a package cannot supply a cobalt pick without the upgrade");
            test.place(bx, by, bz + 1, "Bench_WorkBench", UP);
        });
        test.step(591, () -> {
            var bench = BlockEntities.get(BenchBlock.getComponentType(), world, bx, by, bz + 1);
            if (!test.expect(bench != null && !CraftingParcels.load(world, outlet, parts, pick, false)
                    && wall.face(0, 0).item() == null, "a basic workbench refuses the delivery without taking ingredients")) return;
            bench.setTierLevel(2);
            test.expect(CraftingParcels.load(world, outlet, parts, pick, true)
                && CraftingParcels.load(world, outlet, parts, pick, false), "a tier two bench beside the outlet accepts all thirteen parts");
        });
        test.step(602, () -> {
            paused = wall.root().progress();
            test.expect(paused > 0, "an upgraded recipe starts turning · " + wall.root().status());
            var bench = BlockEntities.get(BenchBlock.getComponentType(), world, bx, by, bz + 1);
            if (bench != null) bench.setTierLevel(1);
        });
        test.step(626, () -> {
            test.expect(wall.root().progress() == paused && wall.root().status().contains("tier 2")
                && wall.face(0, 0).item() != null, "loss of the upgrade pauses a cached order with all ingredients in place");
            var bench = BlockEntities.get(BenchBlock.getComponentType(), world, bx, by, bz + 1);
            if (bench != null) bench.setTierLevel(2);
        });
        test.step(690, () -> {
            wall.collect(pick, 1);
            wall.clear();
            test.place(bx, by, bz + 1, "air", UP);
            for (int i = -2; i <= 2; i++) test.place(bx + i, by - 1, bz + 1, "air", UP);
        });
    }

    private void clear() {
        for (Rig rig : rigs) {
            rig.clear();
        }
    }

    private void build() {
        new BrassTierTests(test).check();
        List<String> wrong = new ArrayList<>();
        for (var recipe : MechanicalRecipes.patterns()) {
            if (Item.getAssetMap().getAsset(recipe.output()) == null || MechanicalRecipes.find(String.join("/", recipe.rows())) != recipe) {
                wrong.add(recipe.output());
            }
            var layout = new ArrayList<ItemStack>();
            for (String line : recipe.rows()) {
                for (char symbol : line.toCharArray()) {
                    layout.add(symbol == '.' ? ItemStack.EMPTY :
                        new ItemStack(symbol == 'W' ? "Wood_Hardwood_Planks" : MechanicalRecipes.ingredient(symbol)));
                    if (symbol == '.' || symbol == 'W') {
                        continue;
                    }
                    String id = MechanicalRecipes.ingredient(symbol);
                    if (id == null || Item.getAssetMap().getAsset(id) == null) {
                        wrong.add(String.valueOf(symbol));
                    }
                }
            }
            test.expect(one(WallCrafts.layout(layout, recipe.width(), recipe.output()), recipe.output(), recipe.count()),
                "loaded wall shape and yield · " + recipe.output() + " " + recipe.rows());
        }
        test.expect(wrong.isEmpty() && MechanicalRecipes.patterns().size() >= 162,
            "all original wall shapes are available as loaded recipes " + wrong);
        var spout = List.of(new ItemStack("Kinetic_Fluid_Tank"), new ItemStack("Ingredient_Leather_Light"));
        test.expect(one(WallCrafts.layout(spout, 1, ""), "SelfTest_Thin_Cable", 3)
            && one(WallCrafts.layout(spout, 1, "Kinetic_Spout"), "Kinetic_Spout", 1),
            "a pack takes priority on a shared grid while a product filter can still select the stock recipe");
        var cage = MechanicalRecipes.find("IKI/K.K/IKI");
        var burner = MechanicalRecipes.find("ZX");
        test.expect(cage != null && "Kinetic_Ember_Cage".equals(cage.output()) && cage.count() == 1
            && burner != null && "Kinetic_Burner".equals(burner.output()) && burner.count() == 1
            && burner == MechanicalRecipes.find("XZ") && cage.output().equals(MechanicalRecipes.ingredient('Z'))
            && "Ingredient_Fire_Essence".equals(MechanicalRecipes.ingredient('X'))
            && MechanicalRecipes.patterns().stream().noneMatch(p -> p != burner && p.output().equals(burner.output())),
            "a shaped wall makes an empty cage first and needs fire essence to finish the Burner");
        test.expect(MechanicalRecipes.find("sRb") != null && MechanicalRecipes.find("sRR") == null,
            "mirrored layouts work and a different ingredient cannot substitute");
        for (Rig rig : rigs) {
            rig.build();
        }
    }

    private void wire() {
        for (Rig rig : rigs) {
            rig.route();
            rig.speed(128);
        }
        row.point(1, 0, Arrow.LEFT);
        row.point(0, 0, Arrow.RIGHT);
        test.expect(row.face(0, 0).arrow() == Arrow.RIGHT && row.face(1, 0).arrow() == Arrow.LEFT,
            "the wrench rotates two neighbours into a loop");
        test.expect(sideways.face(0, 0).arrow().direction(EAST) == Direction.NORTH,
            "a right arrow on an east-facing wall points north");
    }

    private void supply() {
        WorkbenchStockTests.wall(test, world, BlockPos.pack(bench.bx(0), bench.by(0), bench.bz(0)));
        var board = new ItemStack("Wood_Tropicalwood_Planks");
        var stick = new ItemStack(STICK);
        String result = "Kinetic_Wooden_Bracket";
        test.expect(one(WallCrafts.layout(List.of(stick, board, ItemStack.EMPTY, stick), 2, result), result, 2)
            && WallCrafts.layout(List.of(board, stick, ItemStack.EMPTY, stick), 2, result) == null
            && WallCrafts.find(List.of(board, stick, stick), result) == null,
            "a wall recipe from a pack accepts a mirrored wood group and requires the correct corner");
        bracket.coverBlanks();
        var shared = bracket.port(1, 0);
        var sticks = new ItemStack(STICK, 2);
        test.expect(bracket.seam(0, 0, 0, 0) == null && shared.insert(sticks, true) == 1
            && bracket.seam(0, 0, .46, 0) != null && bracket.seam(0, 0, 0, -.46) != null
            && bracket.seam(0, 1, .46, 0) != null, "wrench joins three seams and leaves the centre for arrow turns");
        test.expect(shared.canInsertAll(List.of(board, sticks)) && !shared.canInsertAll(List.of(sticks, sticks))
            && shared.insert(new ItemStack(STICK, 4), true) == 3 && bracket.face(0, 0).item() == null,
            "joined input simulates all open positions together and skips the covered outlet");
        test.expect(bracket.seam(1, 0, -.46, 0) != null && shared.insert(sticks, true) == 1
            && bracket.seam(1, 0, -.46, 0) != null && shared.insert(sticks, true) == 2,
            "a cached feeder notices a seam removed or restored from either side");
        var paired = bracket.face(0, 0);
        test.expect(Integer.bitCount(paired.joinedEdges()) == 2 && paired.clone().joinedEdges() == paired.joinedEdges()
            && MechanicalCrafter.CODEC.decode(MechanicalCrafter.CODEC.encode(paired, new ExtraInfo()), new ExtraInfo())
                .joinedEdges() == paired.joinedEdges(), "the crafter saves joined edges independently of its arrow");
        test.expect(shared.insert(board, false) == 1 && board.equals(bracket.face(0, 0).item())
            && shared.insert(sticks, false) == 2 && stick.equals(bracket.face(1, 0).item())
            && stick.equals(bracket.face(0, 1).item()) && shared.insert(board, false) == 0
            && shared.extract(1, i -> true, false) == null,
            "one feeder loads the whole shaped wall in reading order without exposing ingredients");
        var cable = new ItemStack("SelfTest_Thin_Cable");
        var ironBar = new ItemStack(IRON);
        test.expect(one(WallCrafts.layout(List.of(cable, ironBar, ItemStack.EMPTY, cable), 2, ""), "Kinetic_Plate_Iron", 1)
            && WallCrafts.layout(List.of(ironBar, cable, cable, ItemStack.EMPTY), 2, "") == null,
            "a pack can require the exact front orientation of its wall recipe");
        var supplies = new ArrayList<ItemStack>();
        for (int j = 0; j < 9; j++) {
            var unit = new ItemStack(j % 3 == 0 ? "Rock_Stone" : "Wood_Oak_Trunk");
            supplies.add(unit);
            test.expect(bench.port(j % 3, j / 3).insert(unit, false) == 1, "fill bench square " + j);
        }
        test.expect(one(WallCrafts.find(supplies, "Bench_Builders"), "Bench_Builders", 1)
            && WallCrafts.find(supplies.subList(1, 9), "Bench_Builders") == null
            && WallCrafts.find(supplies, STICK) == null,
            "the wall needs all three stone and six logs · " + WallCrafts.recipes().size() + " recipes");
        test.expect(!MechanicalCrafters.select(world, bench.bx(0), bench.by(0), bench.bz(0), new ItemStack(STICK))
            && MechanicalCrafters.select(world, bench.bx(1), bench.by(2), bench.bz(1), new ItemStack(STICK)),
            "only an outlet holds a product filter");
        ItemPort inlet = single.port(0, 0);
        ItemStack offer = new ItemStack(IRON, 8);
        test.expect(inlet.insert(offer, true) == 1 && single.root().item() == null
            && inlet.insert(offer, false) == 1 && inlet.insert(offer, false) == 0 && offer.getQuantity() == 8
            && inlet.extract(1, i -> true, false) == null, "one ingredient per face, reserved from other feeders");
        row.put(0, 0, 'I');
        row.put(1, 0, 'I');
        for (Rig rig : List.of(cog, sparse, flywheel, wheel, wide, sideways, pumps, interruption, openings)) {
            rig.fill(rig == wheel);
        }
        test.expect(wheel.port(0, 0).insert(offer, false) == 0, "a covered square refuses even a valid ingredient");
        test.expect(wheel.destination().insert(new ItemStack(STICK, 1), false) == 1, "block the large wall's destination");
        wide.signal(0, 15);
    }

    private void moving() {
        test.expect(Math.abs(KineticNetworks.of(world).speed(wheel.bx(4), wheel.by(0), wheel.bz(4))) == 128,
            "a drive behind one corner reaches the far side of a five by five wall");
        int cx = wheel.bx(2), cy = wheel.by(2), cz = wheel.bz(2);
        var gears = test.heardAt(cx, cy, cz, "SFX_Kinetic_Gears_4");
        test.expect(gears != null && gears.pos() == BlockPos.pack(cx, cy, cz) && gears.count() >= 25,
            "a five by five wall shares one turning sound at the nearest crafter");
        var saved = MechanicalCrafter.CODEC.decode(MechanicalCrafter.CODEC.encode(bench.root(), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.product().equals(STICK) && bench.root().progress() == 0
            && MechanicalCrafters.select(world, bench.bx(1), bench.by(2), bench.bz(1), null)
            && bench.root().product().isEmpty()
            && MechanicalCrafters.select(world, bench.bx(1), bench.by(2), bench.bz(1), new ItemStack("Bench_Builders")),
            "a saved filter holds back a wall until cleared or replaced");
        sideways.speed(-32);
        test.expect(cog.root().progress() > 0 && MechanicalCrafters.shown(world, cog.bx(0), cog.by(0), cog.bz(0))
            .stream().anyMatch(i -> one(i, "Ingredient_Bar_Bronze", 1)), "moving ingredients remain visible on a powered wall");
        test.expect(row.face(0, 0).status().contains("loop") && one(row.face(1, 0).item(), IRON, 1),
            "a loop is reported without taking ingredients");
        test.expect(sparse.root().progress() == 0 && wide.root().progress() > 0,
            "a signal can skip empty spaces for one job while a wall without a pulse waits");
        sparse.signal(0, 15);
        single.speed(0);
        test.expect(one(interruption.take(0, 0), "Kinetic_Plate_Iron", 1) && interruption.take(0, 0) == null,
            "two players cannot withdraw the same moving ingredient");
    }

    private void fix() {
        int sx = sideways.bx(0), sy = sideways.by(0), sz = sideways.bz(0);
        var gears = test.heardAt(sx, sy, sz, "SFX_Kinetic_Gears_2");
        test.expect(gears != null && gears.pos() == BlockPos.pack(sx, sy, sz)
            && "ActiveRight".equals(Blocks.state(world, sx, sy, sz)) && sideways.face(0, 0).arrow() == Arrow.RIGHT,
            "reversing a running crafter changes the gear sound with speed and preserves its arrow");
        sideways.speed(128);
        row.route();
        var piston = List.of(new ItemStack(IRON), new ItemStack(IRON), new ItemStack("Ingredient_Bar_Copper"));
        test.expect(WallCrafts.find(piston, "Circuitry_Piston") != null
            && MechanicalCrafters.select(world, row.bx(1), row.by(0), row.bz(1), new ItemStack(DEPOT)),
            "reserve a depot wall against an overlapping basic piston recipe");
        row.put(2, 0, 'C');
        MechanicalCrafter root = wheel.root();
        var encoded = MechanicalCrafter.CODEC.encode(root, new ExtraInfo());
        var decoded = MechanicalCrafter.CODEC.decode(encoded, new ExtraInfo());
        test.expect(root.progress() > 0 && decoded.progress() == root.progress() && decoded.arrow() == root.arrow()
            && MechanicalCrafter.CODEC.encode(root.clone(), new ExtraInfo()).equals(encoded),
            "an active wall saves its route, ingredient and progress");
        test.expect(MechanicalCrafter.CODEC.decode(MechanicalCrafter.CODEC.encode(wheel.face(0, 0), new ExtraInfo()),
            new ExtraInfo()).covered(), "blank covers survive reloads");
    }

    private void resume() {
        test.expect(paused > 0 && paused == single.root().progress() && one(single.root().item(), IRON, 1),
            "a stopped motor holds partial progress and its ingredient");
        single.speed(-128);
        test.expect(row.root().status().contains("No matching") && one(row.take(2, 0), "Ingredient_Bar_Copper", 1),
            "an incorrect layout leaves the misplaced item available for correction");
        row.put(2, 0, 'I');
        test.expect(interruption.root().progress() == 0 && one(interruption.root().item(), "Kinetic_Fluid_Pipe", 1),
            "a withdrawal restores the other items on the wall");
        interruption.put(0, 0, 'i');
    }

    private void first() {
        ItemPort outlet = single.port(0, 0);
        test.expect(single.root().finished() && one(outlet.extract(2, i -> true, true), SHAFT, 2)
            && one(outlet.extract(1, i -> true, false), SHAFT, 1) && one(single.root().item(), SHAFT, 3),
            "a backwards drive produces four shafts and a partial collection leaves three");
        single.receiver(DEPOT);
        cog.collect("Kinetic_Cogwheel", 1);
        sideways.collect("Kinetic_Rotation_Speed_Controller", 1);
        pumps.collect("Kinetic_Mechanical_Pump", 2);
        flywheel.collect("Kinetic_Flywheel", 1);
    }

    private void second() {
        single.collect(SHAFT, 3);
        sparse.collect("Kinetic_Basin", 1);
        sparse.fill(false);
        sparse.signal(15, 15);
        bench.collect("Bench_Builders", 1);
        bracket.collect("Kinetic_Wooden_Bracket", 2);
        long at = BlockPos.pack(bracket.bx(1), bracket.by(1), bracket.bz(1));
        var supply = List.of(new ItemStack(STICK, 2), new ItemStack("Wood_Tropicalwood_Planks"));
        String product = "Kinetic_Wooden_Bracket";
        var grid = com.hytaleinfinite.kinetic.crafting.CraftingGrid.pattern(product, supply);
        test.expect(grid.size() == 9 && grid.get(0).equals("Wood_Tropicalwood_Planks")
            && grid.get(1).equals(STICK) && grid.get(3).equals(STICK) && grid.get(4).isEmpty()
            && !CraftingParcels.load(world, at, supply, product, grid.reversed(), false),
            "look up an L shaped layout and refuse an altered stamp before loading");
        test.expect(MechanicalCrafters.select(world, bracket.bx(1), bracket.by(1), bracket.bz(1), new ItemStack(STICK))
            && !CraftingParcels.load(world, at, supply, product, false)
            && MechanicalCrafters.select(world, bracket.bx(1), bracket.by(1), bracket.bz(1), null)
            && CraftingParcels.load(world, at, supply, product, grid, true) && bracket.face(0, 0).item() == null
            && CraftingParcels.load(world, at, supply, product, grid, false)
            && one(bracket.face(0, 0).item(), "Wood_Tropicalwood_Planks", 1) && bracket.root().item() == null,
            "a pack design refuses a conflicting filter, then unpacks reversed stacks onto the correct faces");
        var parts = List.of(new ItemStack("Wood_Oak_Trunk", 6), new ItemStack("Rock_Stone", 3));
        long first = BlockPos.pack(bench.bx(0), bench.by(0), bench.bz(0));
        test.expect(!CraftingParcels.load(world, first, parts.subList(0, 1), "Bench_Builders", false)
            && CraftingParcels.load(world, first, parts, "Bench_Builders", false)
            && !CraftingParcels.load(world, first, parts, "Bench_Builders", true),
            "an unordered bench delivery waits for all nine supplies and refuses a duplicate shipment");
        row.collect(DEPOT, 1);
        test.expect(MechanicalCrafters.select(world, row.bx(1), row.by(0), row.bz(1), null),
            "release the product filter before loading the next pattern");
        interruption.collect("Kinetic_Fluid_Valve", 1);
        row.put(0, 0, 'I');
        row.put(1, 0, 'Y');
        row.put(2, 0, 'I');
        openings.collect("Kinetic_Porcelain_Service_Shutter", 2);
        openings.put(0, 0, '6');
        openings.put(1, 0, '6');
        openings.put(0, 1, 'I');
        openings.put(1, 1, 'C');
    }

    private void large() {
        test.expect(wheel.root().finished() && one(wheel.root().item(), "Kinetic_Crushing_Wheel", 2)
            && Inspector.inspect(world, wheel.bx(2), wheel.by(4), wheel.bz(2)).stream().anyMatch(s -> s.contains("Output")),
            "a blocked destination retains exactly two crushing wheels at the outlet");
        test.expect(one(wheel.destination().extract(64, i -> true, false), STICK, 1), "clear the blocked outlet");
        wide.collect("Kinetic_Flywheel", 1);
        test.expect(sparse.root().progress() == 0 && one(sparse.face(0, 0).item(), IRON, 1),
            "a held signal does not skip spaces a second time");
        sparse.coverBlanks();
    }

    private void retry() {
        wheel.collect("Kinetic_Crushing_Wheel", 2);
        test.expect(sparse.root().progress() > 0, "persistent covers let a sparse wall run without another pulse");
        row.collect("Kinetic_Porcelain_Casing", 8);
        var order = CraftingParcels.recipe("Circuitry_Piston");
        test.expect(order != null && order.count() == 1 && order.ingredients().size() == 2
            && CraftingParcels.load(world, BlockPos.pack(row.bx(0), row.by(0), row.bz(0)),
                order.ingredients().reversed(), "Circuitry_Piston", false),
            "a gauge can look up the exact bill for a basic bench output");
        single.put(0, 0, '6');
        sideways.put(0, 0, '6');
        sideways.put(1, 0, 'Y');
        interruption.put(0, 0, '6');
        interruption.put(0, 1, 'Y');
    }

    private void feedParcel() {
        int px = cog.bx(0), py = cog.by(0), pz = cog.bz(0) - 1;
        test.expect(Blocks.place(world, px, py, pz, "Kinetic_Packager", RotationTuple.NONE),
            "a packager faces away from the two crafters");
        var port = ItemLookup.find(world, px, py, pz, null);
        var order = CraftingParcels.recipe("Kinetic_Cogwheel");
        var wrong = Parcel.seal(List.of(new ItemStack(IRON, 1)), 1);
        var parcel = Parcel.seal(order.ingredients().reversed(), 1);
        test.expect(port != null && port.insert(wrong, false) == 0 && port.insert(parcel, true) == 1
            && cog.face(0, 0).item() == null && cog.root().item() == null && port.insert(parcel, false) == 1,
            "a complete wall recipe fits as one shipment in either packing order and simulation leaves every face empty");
        test.later(26, () -> test.expect(one(cog.face(0, 0).item(), "Ingredient_Bar_Bronze", 1)
            && one(cog.root().item(), SHAFT, 1) && port.insert(parcel, false) == 0,
            "unpacking sorts the real ingredients into the wall and stops a second delivery"));
        test.later(62, () -> {
            cog.collect("Kinetic_Cogwheel", 1);
            test.place(px, py, pz, "air", UP);
        });
    }

    private void last() {
        bench.collect("Bench_Builders", 1);
        bracket.collect("Kinetic_Wooden_Bracket", 2);
        row.collect("Circuitry_Piston", 1);
        sparse.collect("Kinetic_Basin", 1);
        single.collect("Kinetic_Porcelain_Slab", 2);
        sideways.collect("Kinetic_Porcelain_Window", 4);
        interruption.collect("Kinetic_Porcelain_Vent", 2);
        openings.collect("Kinetic_Porcelain_Floor_Hatch", 2);
        test.expect(wheel.destination().extract(64, i -> true, false) == null && wheel.root().item() == null,
            "a cleared output cannot deliver a second copy");
    }

    private static boolean one(ItemStack stack, String id, int count) {
        return !ItemStack.isEmpty(stack) && stack.getItemId().equals(id) && stack.getQuantity() == count;
    }

    private final class Rig {
        final int dx, dz, width, height, end;
        final Direction front;
        final String[] rows;

        Rig(int dx, int dz, Direction front, String... rows) {
            this.dx = dx;
            this.dz = dz;
            this.front = front;
            this.rows = rows;
            height = rows.length;
            width = rows[0].length();
            end = width / 2;
        }

        int bx(int col) { return x + dx + col * front.dz; }
        int by(int row) { return y + 1 + height - row; }
        int bz(int col) { return z + dz - col * front.dx; }
        MechanicalCrafter face(int col, int row) { return MechanicalCrafter.at(world, bx(col), by(row), bz(col)); }
        MechanicalCrafter root() { return face(end, height - 1); }
        ItemPort port(int col, int row) { return ItemLookup.find(world, bx(col), by(row), bz(col), UP); }
        ItemPort destination() { return ItemLookup.find(world, bx(end), y + 1, bz(end), UP); }
        ItemStack take(int col, int row) { return MechanicalCrafters.take(world, bx(col), by(row), bz(col)); }

        void clear() {
            for (int col = 0; col < width; col++) {
                for (int row = 0; row < height; row++) {
                    Blocks.place(world, bx(col), by(row), bz(col), "air", UP);
                }
            }
            Blocks.place(world, bx(0) - front.dx, y + 2, bz(0) - front.dz, "air", UP);
            Blocks.place(world, bx(end), y + 1, bz(end), "air", UP);
        }

        void build() {
            RotationTuple rotation = RotationTuple.NONE;
            for (RotationTuple r : RotationTuple.VALUES) {
                if (Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP && Direction.of(Blocks.rotate(r, 0, 0, 1)) == front) {
                    rotation = r;
                    break;
                }
            }
            for (int col = 0; col < width; col++) {
                for (int row = 0; row < height; row++) {
                    if (!Blocks.place(world, bx(col), by(row), bz(col), MechanicalCrafters.BLOCK, rotation)) {
                        test.fail("Could not place crafter at " + bx(col) + "/" + by(row) + "/" + bz(col));
                    }
                }
            }
            test.place(bx(0) - front.dx, y + 2, bz(0) - front.dz, MOTOR, front);
            if (this != single) {
                receiver(this == cog ? CHEST : DEPOT);
            }
        }

        void receiver(String id) { test.place(bx(end), y + 1, bz(end), id, UP); }

        void route() {
            for (int col = 0; col < width; col++) {
                point(col, height - 1, col < end ? Arrow.RIGHT : col > end ? Arrow.LEFT : Arrow.DOWN);
            }
        }

        void point(int col, int row, Arrow to) {
            for (int turn = 0; turn < 4 && face(col, row).arrow() != to; turn++) {
                MechanicalCrafters.turn(world, bx(col), by(row), bz(col));
            }
        }

        void speed(float rpm) {
            test.expect(KineticSource.set(world, bx(0) - front.dx, y + 2, bz(0) - front.dz, rpm), "set crafting drive " + dx + "/" + dz);
        }

        void put(int col, int row, char symbol) {
            String id = MechanicalRecipes.ingredient(symbol);
            if (port(col, row).insert(new ItemStack(id, 1), false) != 1) {
                test.fail("Face " + bx(col) + "/" + by(row) + "/" + bz(col) + " refused " + id);
            }
        }

        void fill(boolean cover) {
            for (int row = 0; row < height; row++) {
                for (int col = 0; col < width; col++) {
                    char symbol = rows[row].charAt(col);
                    if (symbol != '.') {
                        put(col, row, symbol);
                    }
                }
            }
            if (cover) {
                coverBlanks();
            }
        }

        void coverBlanks() {
            for (int row = 0; row < height; row++) {
                for (int col = 0; col < width; col++) {
                    if (rows[row].charAt(col) == '.' && !MechanicalCrafters.cover(world, bx(col), by(row), bz(col))) {
                        test.fail("Cover refused at " + bx(col) + "/" + by(row) + "/" + bz(col));
                    }
                }
            }
        }

        String seam(int column, int row, double across, double up) {
            return MechanicalCrafters.seam(world, bx(column), by(row), bz(column),
                new BlockHit(front, front.dx * .5 + across * front.dz, up, front.dz * .5 - across * front.dx));
        }

        void signal(int before, int level) {
            var receiver = SignalInputs.receiver(Blocks.type(world, bx(0), by(0), bz(0)));
            if (test.expect(receiver != null, "a pulse can reach a crafting face")) {
                receiver.changed(world, bx(0), by(0), bz(0), before, level);
            }
        }

        void collect(String id, int count) {
            ItemPort port = destination();
            ItemStack result = port == null ? null : port.extract(64, i -> true, false);
            test.expect(one(result, id, count) && port.extract(64, i -> true, false) == null,
                "wall " + dx + "/" + dz + " delivers " + count + " " + id + " once, got " + result + " · " + root().status());
        }
    }
}
