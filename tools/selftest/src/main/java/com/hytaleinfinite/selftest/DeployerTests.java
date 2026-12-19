package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.kinetic.fluid.ItemDrain;
import com.hytaleinfinite.kinetic.assembly.AssemblySteps;
import com.hytaleinfinite.kinetic.assembly.DriveAssembly;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.machine.SawCuts;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.belt.Belt;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.gadgets.WorkshopDoor;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafters;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.workshop.DepotTools;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** Three chest-to-chest assembly lines, a delayed supply and six independent depot stations. */
record DeployerTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String CHUTE = "Kinetic_Chute";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String COG = "Kinetic_Cogwheel";
    private static final String PLATE = "Kinetic_Plate_Iron";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String LINEN = "Ingredient_Bolt_Linen";
    private static final String STICK = "Ingredient_Stick";
    private static final String STONE = "Rock_Stone";

    int schedule() {
        test.step(0, this::clear);
        test.step(12, this::faceDepots);
        test.step(21, this::loadFaces);
        test.step(106, this::checkFaces);
        test.step(116, this::clear);
        test.step(123, this::sweep);
        test.step(125, this::bench);
        test.step(133, this::stockBench);
        test.step(161, this::burning);
        test.step(204, this::checkBench);
        test.step(211, this::clear);
        test.step(217, this::sweep);
        test.step(225, this::build);
        test.step(231, this::load);
        test.step(295, this::waiting);
        test.step(330, this::intermediate);
        test.step(419, this::stations);
        test.step(480, () -> {
            checkLines(2);
            feed(1, false);
        });
        test.step(645, () -> checkLines(3));
        for (int pass = 1; pass < 5; pass++) {
            int completed = pass;
            test.step(646 + (pass - 1) * 205, () -> recirculate(completed));
        }
        int finished = 646 + 4 * 205;
        test.step(finished, this::driveResults);
        test.step(finished + 5, this::clear);
        test.step(finished + 12, this::sweep);
        test.step(finished + 18, this::worldStations);
        test.step(finished + 28, this::worldFeed);
        test.step(finished + 41, () -> put(21, 2, 3, "Rock_Stone_Brick", 2));
        test.step(finished + 130, this::worldCheck);
        test.step(finished + 136, this::clear);
        test.step(finished + 143, this::sweep);
        int end = new DeployerStrikeTests(test, world, x, y, z).schedule(finished + 151);
        test.step(end + 5, this::clear);
        test.step(end + 12, this::sweep);
        test.step(end + 18, this::casingLine);
        test.step(end + 27, this::casingStock);
        test.step(end + 147, this::casingCool);
        test.step(end + 277, this::casingResult);
        test.step(end + 284, this::clear);
        test.step(end + 290, this::sweep);
        return end + 295;
    }

    private void casingLine() {
        // Reuse the circuit belt with the last two machines between its press and outlet.
        line(7, false);
        place(7, 3, 10, "Kinetic_Spout");
        place(7, 1, 13, "Kinetic_Mechanical_Saw");
        test.place(x + 6, y + 1, z + 13, MOTOR, EAST);
        place(7, 1, 14, CHEST);
    }

    private void casingStock() {
        String unfinished = "Kinetic_Unfinished_Train_Casing";
        String group = "Kinetic_Assembly_Train_Casing_";
        var plain = new ItemStack(unfinished);
        test.expect(SawCuts.matching(plain, "").isEmpty() && AssemblySteps.pressing("Kinetic_Press", plain) == null,
            "unmarked stock cannot skip to pressing or trimming");
        for (int i = 1; i < 5; i++) {
            var job = CraftingRecipe.getAssetMap().getAsset(group + "0" + i);
            if (!test.expect(job != null, "find casing step " + i)) continue;
            var work = AssemblySteps.label(job.getOutputs()[0].toItemStack());
            var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(work, new ExtraInfo()), new ExtraInfo());
            var next = CraftingRecipe.getAssetMap().getAsset(group + "0" + (i + 1));
            test.expect(work.equals(saved) && unfinished.equals(saved.getItemId()) && next != null
                    && AssemblySteps.ready(next, saved) && !AssemblySteps.ready(job, saved)
                    && saved.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC) != null
                    && (AssemblySteps.pressing("Kinetic_Press", saved) != null) == (i == 2)
                    && !SawCuts.matching(saved, "").isEmpty() == (i == 4),
                "the same marked casing survives save and advertises only its next operation at " + i + " · " + saved);
        }
        KineticSource.set(world, x + 6, y + 1, z + 2, 128);
        KineticSource.set(world, x + 6, y + 1, z + 13, -128);
        for (int j : new int[]{4, 6, 8}) {
            KineticSource.set(world, x + 8, y + (j == 8 ? 3 : 4), z + j, 256);
        }
        put(7, 3, 4, "Kinetic_Train_Bogie", 1);
        put(7, 3, 6, "Kinetic_Plate_Brass", 1);
        var spout = Spout.at(world, x + 7, y + 3, z + 10);
        test.expect(spout != null && spout.insert("Water", 249, false) == 249,
            "prime the casing cooler one millibucket short");
        put(7, 3, 2, "Kinetic_Riveted_Casing", 1);
    }

    private void casingCool() {
        var spout = Spout.at(world, x + 7, y + 3, z + 10);
        var top = ItemLookup.worktop(world, x + 7, y + 1, z + 10);
        var work = top == null ? null : top.held();
        test.expect(!ItemStack.isEmpty(work) && "Kinetic_Unfinished_Train_Casing".equals(work.getItemId())
                && "Kinetic_Assembly_Train_Casing_04".equals(work.getFromMetadataOrNull("KineticAssemblyNext", Codec.STRING))
                && spout.amount() == 249 && arm(7, 4).hand() == null && arm(7, 6).hand() == null,
            "a short spout holds one pressed workpiece after two paid assembly steps · " + work);
        spout.insert("Water", 1, false);
    }

    private void casingResult() {
        var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 7, y + 1, z + 14);
        var output = Containers.stacks(box.getItemContainer());
        test.expect(output.equals(List.of(new ItemStack("Kinetic_Train_Casing")))
                && Spout.at(world, x + 7, y + 3, z + 10).amount() == 0,
            "two deployers, press, measured cooling and saw finish one clean train casing · " + output);
    }

    private void clear() {
        for (int i = 1; i <= 22; i++) {
            for (int j = 1; j <= 14; j++) {
                for (int h = 0; h <= 5; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x + 1, y, z + 1), new Vector3d(x + 23, y + 6, z + 15), new ItemPort() {
            public int insert(ItemStack stack, boolean simulate) { return stack.getQuantity(); }
            public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) { return null; }
        });
    }

    private void place(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, UP);
    }

    private Vector3i work(Direction d) {
        return new Vector3i(x + 4 + 7 * (d.ordinal() % 3), y + (d == UP ? 4 : 1), z + 4 + 7 * (d.ordinal() / 3));
    }

    private void faceDepots() {
        var type = BlockType.getAssetMap().getAsset(Deployer.BLOCK);
        for (Direction d : Direction.ALL) {
            Vector3i top = work(d);
            test.place(top.x, top.y, top.z, "Kinetic_Depot", UP);
            var gap = new Vector3i(top).sub(d.dx, d.dy, d.dz);
            var at = new Vector3i(gap).sub(d.dx, d.dy, d.dz);
            var eye = new Vector3d(at.x + .5 - d.dx, at.y + .5 - d.dy, at.z + .5 - d.dz);
            var snap = KineticPlacement.decide(world, type, gap, RotationTuple.NONE, eye, new Vector3d(d.dx, d.dy, d.dz), false);
            test.expect(snap.refusal() == null && at.equals(snap.target()) && snap.rotation() != null
                    && KineticBlock.of(type).front(snap.rotation()) == d.opposite(),
                "a worktop leaves one space and aims the hand " + d);
            test.place(at.x, at.y, at.z, Deployer.BLOCK, d.opposite());
            test.place(at.x - d.dx, at.y - d.dy, at.z - d.dz, MOTOR, d);
        }
    }

    private void loadFaces() {
        for (Direction d : Direction.ALL) {
            Vector3i top = work(d);
            var at = new Vector3i(top).sub(2 * d.dx, 2 * d.dy, 2 * d.dz);
            var hand = Deployer.at(world, at.x, at.y, at.z);
            var part = new ItemStack(COG, 2);
            test.expect(Deployers.facing(world, at.x, at.y, at.z) == d
                    && ItemLookup.find(world, at.x, at.y, at.z, d) == null
                    && ItemLookup.find(world, at.x, at.y, at.z, d.opposite()).insert(part, false) == 2,
                "keep the working face free and feed the shaft end " + d);
            test.expect(Deployers.filter(world, at.x, at.y, at.z, part), "set a sample for " + d);
            for (int i = 0; i < 6; i++) {
                test.expect(Deployers.turn(world, at.x, at.y, at.z)
                        && hand == Deployer.at(world, at.x, at.y, at.z)
                        && part.equals(hand.hand()) && COG.equals(hand.supply())
                        && Deployers.facing(world, at.x, at.y, at.z) == Direction.ALL[(d.ordinal() + i + 1) % 6],
                    "a wrench turn preserves the live hand and supply sample " + d + " turn " + i);
            }
            test.expect(ItemLookup.find(world, top.x, top.y, top.z, UP)
                    .insert(new ItemStack("Kinetic_Plate_Brass", 1), false) == 1, "load the work " + d);
            KineticSource.set(world, at.x - d.dx, at.y - d.dy, at.z - d.dz, d.sign() * 128);
        }
    }

    private void checkFaces() {
        for (Direction d : Direction.ALL) {
            Vector3i top = work(d);
            var arm = Deployer.at(world, top.x - 2 * d.dx, top.y - 2 * d.dy, top.z - 2 * d.dz);
            var products = Depots.at(world, top.x, top.y, top.z).contents();
            test.expect(arm != null && new ItemStack(COG, 1).equals(arm.hand())
                    && products.equals(List.of(new ItemStack("Kinetic_Toothed_Disc", 1))),
                "a powered hand works one item on a depot " + d + " with no extra charge");
        }
    }

    private static final List<String> SITE = List.of(STONE, "Soil_Sand", "Soil_Gravel", "Plant_Flower_Common_White",
        "Furniture_Crude_Torch", "Kinetic_Rail");

    private static final List<String> FIELD_TOOLS = List.of("Tool_Hoe_Crude", "Tool_Shovel_Crude", "Tool_Hatchet_Crude");

    private void bench() {
        for (int i = 0; i < FIELD_TOOLS.size(); i++) {
            int dx = 4 + 7 * i;
            place(dx, 3, 6, Deployer.BLOCK);
            test.place(x + dx, y + 4, z + 6, MOTOR, DOWN);
            place(dx, 0, 6, STONE);
            place(dx, 1, 6, List.of("Soil_Dirt", "Soil_Grass", "Wood_Oak_Trunk").get(i));
        }
        for (int i = 0; i < SITE.size(); i++) {
            int dx = 2 + 3 * i;
            place(dx, 3, 2, Deployer.BLOCK);
            test.place(x + dx, y + 4, z + 2, MOTOR, DOWN);
            if (i > 0) place(dx, 0, 2, i == 3 ? "Soil_Grass" : STONE);
        }
        for (int i : new int[] {4, 11, 18}) {
            place(i, 3, 4, Deployer.BLOCK);
            test.place(x + i, y + 4, z + 4, MOTOR, DOWN);
        }
        place(4, 1, 4, "Kinetic_Depot");
        place(11, 0, 4, "Soil_Dirt");
        place(18, 1, 4, "Kinetic_Burner");
        for (int i : new int[] {3, 10, 17}) {
            test.place(x + i, y + 2, z + 8, Deployer.BLOCK, WEST);
            test.place(x + i - 1, y + 2, z + 8, MOTOR, EAST);
            if (i != 3) place(i + 2, 1, 8, STONE);
        }
        place(6, 2, 8, STONE);
        place(12, 3, 8, STONE);
        // A horizontal stroke has no floor, just the backing wall at the far side of its target.
        test.place(x + 3, y + 2, z + 11, Deployer.BLOCK, WEST);
        test.place(x + 2, y + 2, z + 11, MOTOR, EAST);
        place(6, 2, 11, STONE);
        test.place(x + 11, y + 1, z + 11, Deployer.BLOCK, DOWN);
        test.place(x + 11, y, z + 11, MOTOR, UP);
        place(11, 4, 11, STONE);
        place(18, 3, 11, Deployer.BLOCK);
        test.place(x + 18, y + 4, z + 11, MOTOR, DOWN);
        place(18, 1, 11, "Kinetic_Depot");
    }

    private void stockBench() {
        for (int i = 0; i < FIELD_TOOLS.size(); i++) {
            int dx = 4 + 7 * i;
            put(dx, 3, 6, FIELD_TOOLS.get(i), 1);
            KineticSource.set(world, x + dx, y + 4, z + 6, 256);
        }
        for (int i = 0; i < SITE.size(); i++) {
            int dx = 2 + 3 * i;
            put(dx, 3, 2, SITE.get(i), 2);
            KineticSource.set(world, x + dx, y + 4, z + 2, 256);
        }
        var cloth = new ItemStack(WorkshopKit.CLOTH, 1);
        var sample = new ItemStack(Handling.FILTER, 1);
        var list = RoutingTools.write(sample, HandlingFilter.read(sample).sample(cloth).sample(new ItemStack(COG, 1)));
        test.expect(Deployers.filter(world, x + 4, y + 3, z + 4, list), "copy the item list into the hand");
        var saved = Deployer.CODEC.decode(Deployer.CODEC.encode(arm(4, 4), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.insert(new ItemStack(STICK, 1), true) == 0 && saved.insert(new ItemStack(COG, 1), true) == 1
                && saved.insert(cloth, true) == 1 && saved.clone().insert(cloth, true) == 1,
            "a saved deployer remembers both allowed items, including a cloth");
        var attr = new ItemStack(Handling.ATTRIBUTE, 1);
        test.expect(Deployers.filter(world, x + 18, y + 3, z + 4, attr)
                && arm(18, 4).insert(cloth, true) == 0 && arm(18, 4).insert(new ItemStack(STICK, 1), true) == 1,
            "the stackable attribute selects stick fuel and rejects a single-use slot");
        for (int n = 0; n < DepotTools.USES - 2; n++) cloth = DepotTools.worn(cloth);
        test.expect(arm(4, 4).insert(cloth, false) == 1, "load a partially worn cloth");
        put(4, 1, 4, "Ingredient_Crystal_Cyan", 3);
        put(11, 3, 4, "Plant_Sapling_Oak", 2);
        put(18, 3, 4, STICK, 1);
        put(3, 2, 8, SHAFT, 2);
        put(10, 2, 8, "Furniture_Crude_Door", 2);
        put(17, 2, 8, "Furniture_Crude_Chest_Small", 1);
        for (int i : new int[] {2, 9, 16}) KineticSource.set(world, x + i, y + 2, z + 8, 256);
        put(3, 2, 11, "Wood_Oak_Trunk", 2);
        test.expect(ItemLookup.find(world, x + 11, y + 1, z + 11, WEST).insert(new ItemStack(STONE, 2), false) == 2,
            "feed a ceiling builder from the side");
        put(18, 1, 11, "Rock_Stone_Brick", 2);
        put(18, 3, 11, WorkshopKit.CLOTH, 1);
        for (int i : new int[] {4, 11, 18}) KineticSource.set(world, x + i, y + 4, z + 4, 256);
        KineticSource.set(world, x + 2, y + 2, z + 11, 256);
        KineticSource.set(world, x + 11, y, z + 11, 256);
        KineticSource.set(world, x + 18, y + 4, z + 11, 256);
    }

    private void burning() {
        test.expect(Deployer.at(world, x + 10, y + 2, z + 8).hand().getQuantity() == 2
                && Blocks.type(world, x + 12, y + 3, z + 8).getId().equals(STONE),
            "a blocked upper door cell prevents the entire placement and charge");
        Blocks.place(world, x + 12, y + 3, z + 8, "air", UP);
        test.expect(arm(18, 4).hand() == null && Burners.at(world, x + 18, y + 1, z + 4).left() > 0,
            "the burner accepts a stick delivered by a deployer");
    }

    private void checkBench() {
        for (int i = 0; i < FIELD_TOOLS.size(); i++) {
            int dx = 4 + 7 * i;
            var tool = arm(dx, 6).hand();
            var type = Blocks.withoutState(Blocks.type(world, x + dx, y + 1, z + 6));
            String state = Blocks.state(world, x + dx, y + 1, z + 6);
            test.expect(type != null && List.of("Soil_Dirt_Tilled", "Soil_Pathway", "Wood_Oak_Trunk").get(i).equals(type.getId())
                && (i != 2 || state.equals("Stripped")) && tool != null && tool.getDurability() == tool.getMaxDurability() - 1,
                "work terrain once and keep the worn " + FIELD_TOOLS.get(i) + " · " + state + " · " + tool);
        }
        for (int i = 0; i < SITE.size(); i++) {
            int dx = 2 + 3 * i;
            var cell = Blocks.withoutState(Blocks.type(world, x + dx, y + 1, z + 2));
            var hand = arm(dx, 2).hand();
            test.expect(cell != null && SITE.get(i).equals(cell.getId()) && hand != null && hand.getQuantity() == 1,
                "use native placement support and pay once for " + SITE.get(i) + " · " + (cell == null ? "?" : cell.getId()) + " · " + hand);
        }
        test.expect(Blocks.type(world, x + 5, y + 2, z + 8).getId().equals(SHAFT)
                && Direction.of(Blocks.rotate(Blocks.rotation(world, x + 5, y + 2, z + 8), 0, 1, 0)) == WEST
                && Deployer.at(world, x + 3, y + 2, z + 8).hand().getQuantity() == 1,
            "place and orient one shaft back along the stroke");
        test.expect(Blocks.type(world, x + 12, y + 2, z + 8).getId().equals("Furniture_Crude_Door")
                && Blocks.base(world, x + 12, y + 3, z + 8) == BlockPos.pack(x + 12, y + 2, z + 8)
                && Deployer.at(world, x + 10, y + 2, z + 8).hand().getQuantity() == 1,
            "retry a whole upright door once its upper cell clears");
        test.expect(Blocks.type(world, x + 19, y + 2, z + 8).getId().equals("Furniture_Crude_Chest_Small")
                && Deployer.at(world, x + 17, y + 2, z + 8).hand() == null,
            "a plain chest spends one supply and initializes its block");
        test.expect(arm(4, 4).hand() == null && count(4, 4, WorkshopKit.LENS) == 2
                && count(4, 4, "Ingredient_Crystal_Cyan") == 1, "a cloth with two uses polishes two lenses and expires");
        test.expect(count(18, 11, "Rock_Stone_Brick_Smooth") == 2 && DepotTools.remaining(arm(18, 11).hand()) == 6,
            "two smooth bricks spend two of the same eight uses as hand polishing");
        test.expect(Blocks.withoutState(Blocks.type(world, x + 11, y + 1, z + 4)).getId().equals("Plant_Sapling_Oak")
                && arm(11, 4).hand().getQuantity() == 1, "plant one oak sapling in ordinary soil");
        test.expect(Blocks.type(world, x + 5, y + 2, z + 11).getId().equals("Wood_Oak_Trunk")
                && Deployer.at(world, x + 3, y + 2, z + 11).hand().getQuantity() == 1, "build a trunk against a wall");
        test.expect(Blocks.type(world, x + 11, y + 3, z + 11).getId().equals(STONE)
                && Deployer.at(world, x + 11, y + 1, z + 11).hand().getQuantity() == 1, "build under a ceiling");
    }

    private void worldStations() {
        for (int i : new int[]{1, 3, 8, 11, 15, 18}) {
            if (i == 11) place(i, 0, 6, CHEST);
            else place(i, 0, 6, STONE);
            place(i, 3, 6, Deployer.BLOCK);
            test.place(x + i, y + 4, z + 6, MOTOR, DOWN);
        }
        place(1, 1, 6, "Kinetic_Item_Drain");
        place(3, 1, 6, "Kinetic_Basin");
        place(11, 1, 6, CHUTE);
        place(18, 1, 6, "Circuitry_Pulverizer");
        place(8, 1, 6, "Kinetic_Millstone");
        test.expect(Blocks.place(world, x + 15, y + 1, z + 6, MechanicalCrafters.BLOCK, RotationTuple.NONE),
            "put a mechanical crafting face in front of a hand");
        test.place(x + 15, y + 1, z + 5, MOTOR, Direction.SOUTH);
        for (int i : new int[] {4, 11, 18}) {
            place(i, 0, 2, STONE);
            place(i, 3, 2, Deployer.BLOCK);
            test.place(x + i, y + 4, z + 2, MOTOR, DOWN);
            if (i != 4) place(i, 1, 2, "Kinetic_Fluid_Tank");
        }
        for (Direction d : Direction.ALL) if (d.dy == 0) place(4 + d.dx, 1, 2 + d.dz, STONE);
        for (int j : new int[]{4, 11}) {
            for (int i : new int[]{4, 11, 18}) {
                place(i, 0, j, STONE);
                place(i, 3, j, Deployer.BLOCK);
                test.place(x + i, y + 4, z + j, MOTOR, DOWN);
            }
            for (Direction d : Direction.ALL) if (d.dy == 0) place(11 + d.dx, 1, j + d.dz, STONE);
            place(4, 1, j, "Kinetic_Fluid_Tank");
        }
        for (int i : new int[] {4, 8, 11}) {
            place(i, 0, 13, STONE);
            place(i, 1, 13, i == 4 ? "Furniture_Goblin_Brazier" : i == 8 ? "Furniture_Lumberjack_Lamp" : "Deco_Lantern");
            if (i == 8) {
                // Approach the standing lamp from the front, clear of its overhang.
                test.place(x + 8, y + 1, z + 11, Deployer.BLOCK, Direction.NORTH);
                test.place(x + 8, y + 1, z + 10, MOTOR, Direction.SOUTH);
                continue;
            }
            place(i, 3, 13, Deployer.BLOCK);
            test.place(x + i, y + 4, z + 13, MOTOR, DOWN);
        }
        place(18, 1, 4, "Signals_Lever");
        place(18, 1, 11, "Signals_Button");
        place(4, 0, 8, STONE);
        place(4, 1, 8, Gadgets.DOOR);
        test.place(x + 6, y + 1, z + 8, Deployer.BLOCK, EAST);
        test.place(x + 7, y + 1, z + 8, MOTOR, WEST);
        place(11, 0, 8, STONE);
        place(11, 1, 8, "Furniture_Crude_Door");
        test.place(x + 13, y + 1, z + 8, Deployer.BLOCK, EAST);
        test.place(x + 14, y + 1, z + 8, MOTOR, WEST);
        test.place(x + 21, y + 2, z + 3, SHAFT, EAST);
        test.place(x + 21, y + 2, z + 12, SHAFT, EAST);
        var plan = BeltBuilder.plan(world, new Vector3i(x + 21, y + 2, z + 3), new Vector3i(x + 21, y + 2, z + 12));
        if (test.expect(plan.path() != null, "build a polishing belt")) BeltBuilder.build(world, plan);
        test.place(x + 20, y + 2, z + 3, MOTOR, EAST);
        test.place(x + 19, y + 2, z + 8, Deployer.BLOCK, WEST);
        test.place(x + 18, y + 2, z + 8, MOTOR, EAST);
        place(21, 2, 13, "Kinetic_Depot");
    }

    private boolean switched(int j) {
        String state = Blocks.state(world, x + 18, y + 1, z + j);
        return state.startsWith("On") || state.startsWith("High");
    }

    private void worldFeed() {
        put(1, 3, 6, LiquidMeasure.WATER, 1);
        put(3, 3, 6, "Ingredient_Flour", 2);
        put(11, 3, 6, STICK, 2);
        put(18, 3, 6, "Ore_Copper", 2);
        var crusher = PoweredMachines.at(world, x + 18, y + 1, z + 6);
        var station = ItemLookup.hand(world, x + 18, y + 1, z + 6, UP, new ItemStack(STICK));
        test.expect(crusher != null && station != null && station.insert(new ItemStack(STICK), true) == 0,
            "a hand respects the Pulverizer input filter");
        if (crusher != null) crusher.output().setItemStackForSlot((short) 0, new ItemStack("Circuitry_Dust_Copper"));
        var input = ItemLookup.hand(world, x + 11, y + 1, z + 6, UP, new ItemStack(STICK));
        var outlet = ItemLookup.hand(world, x + 11, y + 1, z + 6, DOWN, new ItemStack(STICK));
        test.expect(input != null && input.canInsert() && !input.canExtract() && outlet != null && !outlet.canInsert()
                && ItemLookup.hand(world, x + 11, y, z + 6, UP, null) == null,
            "only the face at the fingertip accepts cargo and a wooden chest stays private");
        put(8, 3, 6, "Plant_Crop_Wheat_Item", 2);
        put(15, 3, 6, IRON, 1);
        test.expect(MechanicalCrafters.select(world, x + 15, y + 1, z + 6, new ItemStack(SHAFT)),
            "select four shafts and drive the wall independently of its loader");
        for (int i : new int[]{1, 3, 8, 11, 15, 18}) KineticSource.set(world, x + i, y + 4, z + 6, 256);
        KineticSource.set(world, x + 15, y + 1, z + 5, 256);
        test.expect(Blocks.setState(world, x + 4, y + 1, z + 13, "Off"), "start with an unlit brazier");
        put(4, 3, 13, "Furniture_Crude_Torch", 1);
        KineticSource.set(world, x + 4, y + 4, z + 13, 128);
        KineticSource.set(world, x + 8, y + 1, z + 10, 64);
        test.when(() -> "Off".equals(Blocks.state(world, x + 8, y + 1, z + 13)), 65, () -> {
            test.expect("Off".equals(Blocks.state(world, x + 8, y + 1, z + 13)),
                "an empty hand follows a lamp's own use interaction without a naming convention");
            KineticSource.set(world, x + 8, y + 1, z + 10, 0);
        });
        KineticSource.set(world, x + 11, y + 4, z + 13, 64);
        test.when(() -> "Off".equals(Blocks.state(world, x + 11, y + 1, z + 13)), 65, () -> {
            test.expect("Off".equals(Blocks.state(world, x + 11, y + 1, z + 13)), "an empty hand can switch off a lantern");
            KineticSource.set(world, x + 11, y + 4, z + 13, 0);
        });
        test.expect(Fluids.set(world, x + 4, y + 1, z + 2, "Water_Source", 1), "set a source for a bucket");
        var cup = FluidLookup.find(world, x + 11, y + 1, z + 2, UP);
        test.expect(cup != null && cup.insert("Water", 370, false) == 370, "prime a tank for a single cup");
        put(4, 3, 2, LiquidMeasure.BUCKET, 1);
        put(11, 3, 2, LiquidMeasure.TANKARD, 1);
        put(18, 3, 2, "*Deco_Bucket_State_Filled_Milk", 1);
        for (int i : new int[] {4, 11, 18}) KineticSource.set(world, x + i, y + 4, z + 2, 128);
        test.expect(Fluids.set(world, x + 11, y + 1, z + 11, "Water_Source", 1), "set an enclosed source");
        var source = FluidLookup.find(world, x + 4, y + 1, z + 11, UP);
        test.expect(source != null && source.insert("Water", 1250, false) == 1250, "fill a tank with one and a quarter measures");
        for (int i : new int[]{4, 11}) {
            put(i, 3, 4, FluidContainers.WATER, i == 4 ? 2 : 1);
            put(i, 3, 11, FluidContainers.EMPTY, 2);
        }
        for (int j : new int[]{4, 11}) {
            for (int i : new int[]{4, 11, 18}) KineticSource.set(world, x + i, y + 4, z + j, 128);
            test.when(() -> switched(j), 65, () -> test.expect(switched(j), "an empty hand operates the signal control " + j));
        }
        KineticSource.set(world, x + 7, y + 1, z + 8, 64);
        test.when(() -> WorkshopDoor.at(world, x + 4, y + 1, z + 8).latched(), 65,
            () -> test.expect(WorkshopDoor.at(world, x + 4, y + 1, z + 8).latched(), "the empty hand opens a workshop door"));
        KineticSource.set(world, x + 14, y + 1, z + 8, 64);
        test.when(() -> Blocks.state(world, x + 11, y + 1, z + 8).startsWith("OpenDoor"), 65,
            () -> test.expect(Blocks.state(world, x + 11, y + 1, z + 8).startsWith("OpenDoor"),
                "the empty hand opens a hinged door · " + Blocks.state(world, x + 11, y + 1, z + 8)));
        put(19, 2, 8, WorkshopKit.CLOTH, 1);
        KineticSource.set(world, x + 20, y + 2, z + 3, 128);
        KineticSource.set(world, x + 18, y + 2, z + 8, 256);
    }

    private void worldCheck() {
        var drain = ItemDrain.at(world, x + 1, y + 1, z + 6);
        test.expect(drain != null && drain.fluidPort(EAST).amount() == 1000 && new ItemStack(LiquidMeasure.BUCKET).equals(drain.item())
                && arm(1, 6).hand() == null && arm(1, 6).products().isEmpty(),
            "a filled bucket goes onto the drain and its empty shell stays out of reach from above");
        var chest = ItemLookup.find(world, x + 11, y, z + 6, UP);
        test.expect(chest != null && new ItemStack(STICK, 2).equals(chest.extract(64, s -> true, true))
                && arm(11, 6).hand() == null && arm(11, 6).products().isEmpty(),
            "the hand feeds exactly two sticks through the chute to the box");
        var crusher = PoweredMachines.at(world, x + 18, y + 1, z + 6);
        test.expect(crusher != null && new ItemStack("Ore_Copper", 2).equals(crusher.input().getItemStack((short) 0))
                && crusher.output().isEmpty() && arm(18, 6).hand() == null
                && arm(18, 6).products().equals(List.of(new ItemStack("Circuitry_Dust_Copper"))),
            "a hand loads ore into an unpowered Pulverizer and collects only finished dust");
        var bowl = Basins.at(world, x + 3, y + 1, z + 6);
        var mill = Millstones.at(world, x + 8, y + 1, z + 6);
        var wall = MechanicalCrafter.at(world, x + 15, y + 1, z + 6);
        test.expect(bowl != null && bowl.contents().equals(List.of(new ItemStack("Ingredient_Flour", 2)))
                && arm(3, 6).hand() == null && arm(3, 6).products().isEmpty(),
            "two strokes put flour into the basin and the empty hand leaves the ingredients alone");
        test.expect(mill != null && mill.contents().equals(List.of(new ItemStack("Plant_Crop_Wheat_Item", 2)))
                && arm(8, 6).hand() == null && arm(8, 6).products().isEmpty(),
            "the hand feeds wheat into the stopped mill without pulling it back out");
        var returned = arm(15, 6).products();
        test.expect(wall != null && wall.item() == null && arm(15, 6).hand() == null
                && returned.equals(List.of(new ItemStack(SHAFT, 4))),
            "load a face and collect just its four finished shafts · " + returned + " / " + (wall == null ? "" : wall.status()));
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 4, y + 1, z + 13))
                && new ItemStack("Furniture_Crude_Torch").equals(arm(4, 13).hand()),
            "a torch relights the brazier and leaves it burning through later strokes");
        test.expect(Fluids.fluid(world, x + 4, y + 1, z + 1) == null
                && arm(4, 2).products().equals(List.of(new ItemStack(LiquidMeasure.WATER))),
            "an ordinary bucket scoops one water source");
        test.expect(FluidLookup.find(world, x + 11, y + 1, z + 2, UP).amount() == 120
                && arm(11, 2).products().equals(List.of(new ItemStack(LiquidMeasure.MUG))),
            "a tankard takes exactly 250 mB from a tank");
        var milk = FluidLookup.find(world, x + 18, y + 1, z + 2, UP);
        test.expect(milk.amount() == 1000 && milk.fluid().equals("Milk")
                && arm(18, 2).products().equals(List.of(new ItemStack(LiquidMeasure.WOODEN_BUCKET))),
            "a decorative milk bucket returns its original empty bucket");
        var empty = new ItemStack(FluidContainers.EMPTY, 1);
        var water = new ItemStack(FluidContainers.WATER, 1);
        var fill = arm(4, 4);
        test.expect(FluidLookup.find(world, x + 4, y + 1, z + 4, UP).amount() == 2000
                && fill.hand() == null && fill.products().equals(List.of(empty.withQuantity(2))),
            "two full canisters go into a tank and both empties are kept");
        var copy = Deployer.CODEC.decode(Deployer.CODEC.encode(fill, new ExtraInfo()), new ExtraInfo());
        test.expect(copy.products().equals(fill.products()) && empty.equals(copy.extract(1, s -> true, false))
                && copy.products().equals(List.of(empty)) && fill.clone().products().equals(List.of(empty.withQuantity(2))),
            "returned containers save, clone and split independently");
        test.expect(FluidLookup.find(world, x + 4, y + 1, z + 11, UP).amount() == 250
                && empty.equals(arm(4, 11).hand()) && water.equals(port(4, 3, 11).extract(3, s -> true, false))
                && port(4, 3, 11).extract(3, s -> true, false) == null,
            "reserve a full measure and expose only the filled container to automation");
        test.expect(Fluids.isSource(Fluids.fluid(world, x + 11, y + 1, z + 4)) && arm(11, 4).products().equals(List.of(empty)),
            "pour a source and keep the canister");
        test.expect(Fluids.fluid(world, x + 11, y + 1, z + 11) == null
                && arm(11, 11).products().equals(List.of(water)) && empty.equals(arm(11, 11).hand()),
            "one source yields just one filled canister");
        Fluids.set(world, x + 11, y + 1, z + 4, null, 0);
        test.expect(Depots.at(world, x + 21, y + 2, z + 13).contents().equals(List.of(new ItemStack("Rock_Stone_Brick_Smooth", 2)))
                && DepotTools.remaining(Deployer.at(world, x + 19, y + 2, z + 8).hand()) == 6,
            "a side-mounted hand centers, polishes and releases both passing bricks");
    }

    private void station(int i, int j, String machine) {
        place(i, 3, j, machine);
        if (!machine.equals(Deployer.BLOCK)) {
            test.place(x + i + 1, y + 3, z + j, MOTOR, WEST);
        } else if (i < 17) {
            // Leave the top free for a supply chute on the assembly lines.
            place(i + 1, 3, j, COG);
            test.place(x + i + 1, y + 4, z + j, MOTOR, DOWN);
        } else {
            test.place(x + i, y + 4, z + j, MOTOR, DOWN);
        }
    }

    private void supply(int i, int j) {
        place(i, 4, j, CHUTE);
        place(i, 5, j, CHEST);
    }

    private void line(int i, boolean twice) {
        test.place(x + i - 1, y + 1, z + 2, MOTOR, EAST);
        test.place(x + i, y + 1, z + 2, SHAFT, EAST);
        test.place(x + i, y + 1, z + 12, SHAFT, EAST);
        var plan = BeltBuilder.plan(world, new Vector3i(x + i, y + 1, z + 2), new Vector3i(x + i, y + 1, z + 12));
        if (test.expect(plan.path() != null, "plan the assembly belt at " + i)) {
            BeltBuilder.build(world, plan);
        }
        place(i, 2, 2, CHUTE);
        place(i, 3, 2, CHEST);
        place(i, 1, 13, CHEST);
        for (int j = 4; j <= (twice ? 10 : 8); j += 2) {
            boolean pressing = twice ? j == 6 || j == 10 : j == 8;
            station(i, j, pressing ? "Kinetic_Press" : Deployer.BLOCK);
            if (!pressing) {
                supply(i, j);
            }
        }
    }

    private void build() {
        sweep();
        KineticBlock drive = KineticBlock.of(BlockType.getAssetMap().getAsset(Deployer.BLOCK));
        test.expect(drive != null && drive.overhead() && drive.front(RotationTuple.NONE) == UP && drive.stroke() == 1.6f,
            "the overhead Deployer has a top shaft and a timed stroke");
        var recipes = MachineRecipes.of(Deployer.BLOCK);
        test.expect(recipes.size() >= 13 && recipes.stream().allMatch(r -> r.getInput().length == 2
            && Item.getAssetMap().getAsset(r.getInput()[0].getItemId()) != null
            && Item.getAssetMap().getAsset(r.getInput()[1].getItemId()) != null
            && Item.getAssetMap().getAsset(r.getOutputs()[0].getItemId()) != null), "Deployer recipes have real inputs and products");
        for (int i : new int[]{2, 7, 12}) {
            place(i, 0, 13, STONE);
            line(i, i == 12);
        }
        for (int j : new int[]{2, 6, 10, 14}) {
            place(17, 1, j, "Kinetic_Depot");
            station(17, j, Deployer.BLOCK);
        }
        for (int j : new int[]{2, 6}) {
            place(21, 1, j, "Kinetic_Depot");
            station(21, j, Deployer.BLOCK);
        }
        place(16, 3, 2, "Signals_Constant");
        place(17, 2, 14, STONE);
    }

    private ItemPort port(int i, int h, int j) {
        return ItemLookup.find(world, x + i, y + h, z + j, UP);
    }

    private void put(int i, int h, int j, String id, int count) {
        ItemPort target = port(i, h, j);
        test.expect(target != null && target.insert(new ItemStack(id, count), false) == count,
            "load " + count + " " + id + " at " + i + "/" + h + "/" + j);
    }

    private Deployer arm(int i, int j) {
        return Deployer.at(world, x + i, y + 3, z + j);
    }

    private void feed(int count, boolean delay) {
        put(2, 3, 2, "Kinetic_Plate_Brass", count);
        if (!delay) {
            put(2, 5, 4, COG, count);
        }
        put(2, 5, 6, SHAFT, count);
        put(7, 3, 2, "Kinetic_Plate_Copper", count);
        put(7, 5, 4, "Kinetic_Plate_Gold", count);
        if (!delay) {
            put(7, 5, 6, "Ingredient_Crystal_Cyan", count);
        }
        put(12, 3, 2, PLATE, count);
        put(12, 5, 4, IRON, count);
        put(12, 5, 8, IRON, count);
    }

    private void load() {
        for (int i : new int[]{2, 7, 12}) {
            KineticSource.set(world, x + i - 1, y + 1, z + 2, 128);
            for (int j = 4; j <= (i == 12 ? 10 : 8); j += 2) {
                int height = arm(i, j) != null ? 4 : 3;
                KineticSource.set(world, x + i + 1, y + height, z + j, j == 6 ? -256 : 256);
            }
        }
        feed(2, true);
        for (int j : new int[]{2, 6, 10, 14}) {
            KineticSource.set(world, x + 17, y + 4, z + j, -128);
        }
        put(17, 1, 2, SHAFT, 3);
        var first = port(17, 3, 2);
        var second = ItemLookup.find(world, x + 17, y + 3, z + 2, WEST);
        var bronze = new ItemStack("Ingredient_Bar_Bronze", 3);
        test.expect(first.insert(bronze, true) == 3 && arm(17, 2).hand() == null
            && second.insert(new ItemStack("Kinetic_Item_Filter", 1), false) == 0
            && ItemLookup.find(world, x + 17, y + 3, z + 2, DOWN) == null, "simulate loading and leave the working face free");
        test.expect(first.insert(bronze, false) == 3 && second.insert(new ItemStack(IRON, 1), false) == 0
            && second.extract(3, any -> true, false) == null, "another user cannot overwrite or drain a working hand");
        var hatchet = new ItemStack("Tool_Hatchet_Iron", 1).withMaxDurability(2).withDurability(2);
        test.expect(port(17, 3, 6).insert(hatchet, false) == 1, "fit a hatchet with two uses remaining");
        put(17, 1, 6, "Wood_Oak_Trunk", 3);
        put(17, 3, 10, PLATE, 1);
        put(17, 1, 10, COG, 1);
        put(17, 3, 14, PLATE, 1);
        put(17, 1, 14, "Kinetic_Fluid_Pipe", 1);

        put(21, 3, 2, COG, 1);
        put(21, 1, 2, "Kinetic_Plate_Brass", 1);
        KineticSource.set(world, x + 21, y + 4, z + 2, 32);
        test.when(this::falling, 25, this::changeWork);

        put(21, 3, 6, LINEN, 1);
        put(21, 1, 6, "Kinetic_Sail_Frame", 2);
        test.expect(ItemLookup.worktop(world, x + 21, y + 1, z + 6).make(1,
            List.of(new ItemStack(STICK, 1), new ItemStack(IRON, 1), new ItemStack(PLATE, 1), new ItemStack(COG, 1)), false),
            "fill the four product slots");
        KineticSource.set(world, x + 21, y + 4, z + 6, 128);
    }

    private boolean falling() {
        float phase = KineticNetworks.of(world).stroke(x + 21, y + 3, z + 2);
        return phase >= 0 && phase < .5f;
    }

    private void changeWork() {
        test.expect(falling(), "catch the hand reaching down");
        List<ItemStack> taken = new ArrayList<>();
        Depots.use(world, x + 21, y + 1, z + 2, new ItemStack("Kinetic_Fluid_Pipe", 1), taken);
        test.expect(taken.size() == 1 && taken.getFirst().getItemId().equals("Kinetic_Plate_Brass"),
            "a player swaps in another compatible workpiece partway through a stroke");
        test.when(() -> !falling(), 90, () -> {
            test.expect(count(21, 2, "Kinetic_Fluid_Pipe") == 1 && arm(21, 2).hand() != null,
                "a changed workpiece needs its own full stroke");
            KineticSource.set(world, x + 21, y + 4, z + 2, 256);
        });
    }

    private int count(int i, int j, String id) {
        return Depots.at(world, x + i, y + 1, z + j).contents().stream()
            .filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void waiting() {
        var top = ItemLookup.worktop(world, x + 2, y + 1, z + 4);
        test.expect(top != null && top.held() != null && top.held().getItemId().equals("Kinetic_Plate_Brass")
            && Inspector.inspect(world, x + 2, y + 3, z + 4).stream().anyMatch(s -> s.contains("step 1 of 3")),
            "the empty hand holds a matching belt load and names the next assembly step");
        put(2, 5, 4, COG, 2);
        var paused = arm(17, 2);
        test.expect(SignalInputs.level(world, x + 17, y + 3, z + 2) > 0 && count(17, 2, SHAFT) == 3
            && paused.hand().getQuantity() == 3 && Inspector.inspect(world, x + 17, y + 3, z + 2).contains("Paused by signal"),
            "signal pauses a reversing shaft without consuming work");
        test.expect(SignalReadings.read(world, x + 17, y + 3, z + 2, SignalReadings.Kind.ITEMS).amount() == 3
            && Deployers.shown(world, x + 17, y + 3, z + 2).stream().anyMatch(s -> s != null && s.getItemId().equals("Ingredient_Bar_Bronze")),
            "the reader and the visible hand agree");
        var saved = Deployer.CODEC.encode(paused, new ExtraInfo());
        var copy = Deployer.CODEC.decode(saved, new ExtraInfo());
        test.expect(copy.hand().equals(paused.hand()) && paused.clone().hand().equals(copy.hand()),
            "the supply survives a save and a clone");
        Blocks.place(world, x + 16, y + 3, z + 2, "air", UP);
        test.expect(count(17, 10, COG) == 1 && arm(17, 10).hand().getQuantity() == 1, "wait for the second plate");
        put(17, 3, 10, PLATE, 1);
        test.expect(count(17, 14, "Kinetic_Fluid_Pipe") == 1 && arm(17, 14).hand() != null, "no stroke through a solid block");
        Blocks.place(world, x + 17, y + 2, z + 14, "air", UP);
        test.expect(count(21, 6, "Kinetic_Sail_Frame") == 1 && arm(21, 6).hand() != null, "no losses when all product slots are full");
        port(21, 1, 6).extract(1, s -> STICK.equals(s.getItemId()), false);
    }

    private void intermediate() {
        var top = ItemLookup.worktop(world, x + 7, y + 1, z + 6);
        test.expect(top != null && top.held() != null && "Kinetic_Traced_Plate".equals(top.held().getItemId())
            && Inspector.inspect(world, x + 7, y + 3, z + 6).stream().anyMatch(s -> s.contains("step 2 of 3")),
            "the second station waits with a visible intermediate and reports its progress");
        Belt belt = Belts.at(world, x + 7, y + 1, z + 2);
        var saved = Belt.CODEC.encode(belt, new ExtraInfo());
        var restored = Belt.CODEC.decode(saved, new ExtraInfo());
        boolean traced = saved.asDocument().getArray("Things").stream()
            .map(t -> ItemStack.CODEC.decode(t.asDocument().get("Items"), new ExtraInfo()))
            .anyMatch(stack -> "Kinetic_Traced_Plate".equals(stack.getItemId()));
        test.expect(traced && Belt.CODEC.encode(restored, new ExtraInfo()).equals(saved),
            "the full conveyor round trip preserves the in-progress assembly");
        put(7, 5, 6, "Ingredient_Crystal_Cyan", 2);
    }

    private void stations() {
        test.expect(count(17, 2, COG) == 3 && arm(17, 2).hand() == null, "three bars make exactly three gears after release");
        test.expect(count(17, 6, "Kinetic_Stripped_Hardwood") == 2 && count(17, 6, "Wood_Oak_Trunk") == 1,
            "one hatchet works twice then stops");
        var tools = port(17, 3, 6);
        var used = tools.extract(1, ItemStack::isBroken, true);
        test.expect(used != null && tools.extract(1, ItemStack::isBroken, false) != null
            && arm(17, 6).hand() == null, "automation removes only worn out tools");
        test.expect(count(17, 10, "Kinetic_Chain_Drive") == 1 && arm(17, 10).hand() == null, "consume two plates together");
        test.expect(count(17, 14, "Kinetic_Fluid_Valve") == 1 && count(21, 6, "Kinetic_Sail") == 1,
            "the blocked hand and full depot both resume");
        test.expect(count(21, 2, "Kinetic_Mechanical_Pump") == 1 && count(21, 2, "Kinetic_Toothed_Disc") == 0,
            "after a fresh stroke the replacement receives the gear");
    }

    private void checkLines(int quantity) {
        check(2, DriveAssembly.UNFINISHED, quantity);
        check(7, "Kinetic_Control_Circuit", quantity);
        check(12, "Kinetic_Rugged_Frame", quantity);
    }

    private void recirculate(int completed) {
        ItemStack work = port(2, 1, 13).extract(3, s -> DriveAssembly.UNFINISHED.equals(s.getItemId()), false);
        if (!test.expect(work != null && work.getQuantity() == 3 && DriveAssembly.completed(work) == completed,
            "three unfinished drives complete pass " + completed + " · " + work)) return;
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(work, new ExtraInfo()), new ExtraInfo());
        var tip = saved.getDisplayDescription().getRawText();
        test.expect(tip != null && tip.contains("Pass " + (completed + 1) + " of 5")
                && tip.contains("[" + "=".repeat(completed) + ".".repeat(5 - completed) + "]")
                && tip.contains("Apply a Cogwheel"), "the saved drive shows passes and the next hand supply · " + tip);
        test.expect(DriveAssembly.completed(saved) == completed && work.equals(saved)
            && port(2, 3, 2).insert(saved, false) == 3,
            "return three saved workpieces to the first deployer after pass " + completed);
        put(2, 5, 4, COG, 3);
        put(2, 5, 6, SHAFT, 3);
    }

    private void driveResults() {
        var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 2, y + 1, z + 13);
        var result = Containers.stacks(box.getItemContainer());
        test.expect(result.stream().mapToInt(ItemStack::getQuantity).sum() == 3 && result.stream().allMatch(s ->
            (DriveAssembly.FINISHED.equals(s.getItemId()) || DriveAssembly.PARTS.contains(s.getItemId()))
                && DriveAssembly.completed(s) == 0) && arm(2, 4).hand() == null && arm(2, 6).hand() == null,
            "five real passes spend every fitting exactly once for three final outcomes · " + result);
        var rolls = new java.util.HashMap<String, Integer>();
        for (int roll = 0; roll < 400; roll++) rolls.merge(DriveAssembly.outcome(roll), 1, Integer::sum);
        test.expect(rolls.getOrDefault(DriveAssembly.FINISHED, 0) == 320 && DriveAssembly.PARTS.stream()
            .allMatch(id -> rolls.getOrDefault(id, 0) == 20), "exactly 80 percent finished drives and four 5 percent recoveries");
        var core = new ItemStack("Kinetic_Drive_Core", 1);
        var last = core.withMetadata("KineticDrivePasses", Codec.INTEGER, 4);
        test.expect(DriveAssembly.completed(core.withMetadata("KineticDrivePasses", Codec.INTEGER, 999)) == 0
            && DriveAssembly.completed(core.withMetadata("KineticDrivePasses", Codec.STRING, "broken")) == 0,
            "invalid progress cannot skip the production line");
        var top = new Depot();
        var port = top.port(UP);
        test.expect(port.insert(core, false) == 1 && top.make(1, List.of(new ItemStack(DriveAssembly.FINISHED, 1),
            new ItemStack(STICK, 1), new ItemStack(IRON, 1), new ItemStack(PLATE, 1)), false)
            && port.insert(last, false) == 1, "stage a final press with room only for a successful result");
        var before = top.contents();
        test.expect(!DriveAssembly.make(top, true) && !DriveAssembly.make(top, false) && top.contents().equals(before)
            && last.equals(top.held()), "a blocked recovery prevents a biased roll without taking the core");
        port.extract(1, stack -> STICK.equals(stack.getItemId()), false);
        test.expect(DriveAssembly.make(top, true) && last.equals(top.held()) && DriveAssembly.make(top, false)
            && top.held() == null, "opening one slot allows simulation followed by one payment");
    }

    private void check(int i, String product, int quantity) {
        var chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y + 1, z + 13);
        List<ItemStack> result = Containers.stacks(chest.getItemContainer());
        test.expect(result.size() == 1 && product.equals(result.getFirst().getItemId())
            && result.getFirst().getQuantity() == quantity && arm(i, 4).hand() == null
            && arm(i, i == 12 ? 8 : 6).hand() == null,
            "only " + quantity + " finished " + product + " arrive at the output chest " + result);
    }
}
