package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.fluid.FillingStations;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.ItemDrain;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.fluid.SpoutRecipes;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burner;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.fluid.FluidContainers.EMPTY;
import static com.hytaleinfinite.api.fluid.FluidContainers.LAVA;
import static com.hytaleinfinite.api.fluid.FluidContainers.WATER;
import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Transfers through a depot, an isolated grate, an actual pump and two belts in series. */
record FillingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String DEPOT = "Kinetic_Depot";
    private static final String SPOUT = "Kinetic_Spout";
    private static final String DRAIN = "Kinetic_Item_Drain";

    int schedule() {
        new GardenVesselTests(test, world, x + 2, y + 6, z + 1).schedule();
        test.step(450, this::clear);
        test.step(452, this::build);
        test.step(455, this::power);
        test.step(460, this::supply);
        test.step(476, this::waiting);
        test.step(484, this::interrupt);
        test.step(497, this::resume);
        test.step(506, this::save);
        test.step(535, this::filled);
        test.step(546, this::shortByOne);
        test.step(580, this::makeRoom);
        test.step(620, this::full);
        test.step(655, this::different);
        test.step(692, this::done);
        test.step(695, () -> {
            drain().extract("Lava", 1_000, false);
            var tar = FluidContainers.fill(new ItemStack(EMPTY, 1), "Tar_Void");
            test.expect(tar != null && grate(UP).insert(tar, false) == 1, "load the drain with void tar");
            test.expect(spout().insert("Water_Finite", 1_000, false) == 1_000, "prime a spout with a registered sample");
            put(0, 1, 0, EMPTY);
        });
        test.step(730, () -> {
            var output = ItemLookup.find(world, x, y + 1, z, DOWN);
            var filled = output.extract(1, stack -> true, false);
            test.expect("Water_Finite".equals(FluidContainers.fluid(filled)) && spout().amount() == 0
                && output.extract(1, stack -> true, false) == null,
                "a live spout keeps a liquid's full id on the labelled sample");
            test.expect(drain().amount() == 1_000 && drain().fluid().equals("Tar_Void")
                && "Tar_Void".equals(Blocks.state(world, x + 2, y + 1, z))
                && one(grate(DOWN).extract(1, i -> true, false), EMPTY),
                "the grate displays the selected liquid and returns one empty canister");
        });
        test.step(734, this::clear);
        test.step(740, this::nativeStations);
        test.step(746, this::pour);
        test.step(786, this::bottled);
        test.step(792, this::clear);
        test.step(798, this::sheetLine);
        test.step(804, this::feedSheet);
        test.step(804, this::irrigate);
        test.step(945, this::garden);
        test.step(846, this::measureSheet);
        test.step(890, this::pressSheet);
        test.step(953, this::foldSheet);
        test.step(1016, () -> takeDepot(6, 3, "Kinetic_Tempered_Sheet"));
        test.step(1022, this::clear);
        return 1023;
    }

    private static final List<Measure> PANTRY = List.of(
        new Measure("Potion_Empty", "Kinetic_Honey_Bottle", "Honey", 250),
        new Measure("Potion_Empty", "Kinetic_Hot_Chocolate", "Chocolate", 250),
        new Measure("Potion_Empty", "Kinetic_Builders_Tea", "BuildersTea", 250),
        new Measure("Plant_Fruit_Apple", "Kinetic_Honeyed_Apple", "Honey", 250),
        new Measure("Plant_Fruit_Berries_Red", "Kinetic_Glazed_Berries", "Chocolate", 250),
        new Measure("Kinetic_Grain_Roll", "Kinetic_Sweet_Roll", "Milk", 250),
        new Measure("Kinetic_Ember_Base", "Kinetic_Ember_Cake", "Lava", 250));

    private static final List<Measure> ASH = List.of(
        new Measure("Soil_Ash", "Ingredient_Crystal_Red", "Potion_Health", 25),
        new Measure("Soil_Ash", "Ingredient_Crystal_Yellow", "Potion_Stamina", 25),
        new Measure("Soil_Ash", "Ingredient_Powder_Boom", "Potion_Signature", 25));

    private Spout ashSpout(int i) { return Spout.at(world, x + i, y + 2, z + 8); }

    private void sheetLine() {
        for (int i = 0; i < ASH.size(); i++) {
            test.place(x + i, y + 1, z + 8, DEPOT, UP);
            test.place(x + i, y + 2, z + 8, SPOUT, UP);
        }
        for (int i = 0; i < PANTRY.size(); i++) {
            test.place(x + i, y + 1, z + 9, DEPOT, UP);
            test.place(x + i, y + 2, z + 9, SPOUT, UP);
        }
        for (int i = 0; i < PANTRY.size(); i++) {
            Measure job = PANTRY.get(i);
            put(i, 1, 9, job.empty);
            test.expect(Spout.at(world, x + i, y + 2, z + 9).insert(job.id, 300, false) == 300, "prime the " + job.id + " line");
        }
        test.expect(SpoutRecipes.all().size() >= 11
            && SpoutRecipes.all().stream().allMatch(job -> job.amount() >= 1 && job.amount() <= 1_000),
            "the Spout catalogue includes measured material jobs");
        for (int i = 0; i <= 4; i++) {
            test.place(x + i, y + 1, z, DEPOT, UP);
            test.place(x + i, y + 2, z, SPOUT, UP);
        }
        for (int i = 0; i < 7; i++) {
            test.place(x + i, y + 1, z + 6, switch (i) {
                case 1, 5 -> "Soil_Dirt_Tilled";
                case 2 -> "Kinetic_Basin";
                default -> "Soil_Dirt";
            }, UP);
            test.place(x + i, y + (i == 0 ? 2 : 3), z + 6, SPOUT, UP);
        }
        test.place(x + 1, y + 2, z + 6, "Plant_Crop_Wheat_Block", UP);
        test.place(x + 3, y + 2, z + 6, "Rock_Stone", UP);
        for (int offset : List.of(0, 3)) {
            test.place(x + 6, y + 1, z + offset, DEPOT, UP);
            test.place(x + 6, y + 3, z + offset, "Kinetic_Press", UP);
            test.place(x + 7, y + 3, z + offset, MOTOR, Direction.WEST);
        }
    }

    private Spout sprinkler(int i) {
        return Spout.at(world, x + i, y + (i == 0 ? 2 : 3), z + 6);
    }

    private void irrigate() {
        var builder = java.util.UUID.randomUUID();
        sprinkler(4).bind(builder);
        var copy = Spout.CODEC.decode(Spout.CODEC.encode(sprinkler(4), new ExtraInfo()), new ExtraInfo());
        test.expect(builder.equals(copy.owner()) && builder.equals(copy.clone().owner()), "a nozzle remembers its builder");
        for (int i = 0; i < 7; i++) {
            sprinkler(i).insert(i == 2 ? "Lava" : "Water", i == 6 ? 249 : 600, false);
        }
    }

    private void garden() {
        test.expect(sprinkler(0).amount() == 350 && "Soil_Mud".equals(Blocks.type(world, x, y + 1, z + 6).getId()),
            "250 mB of water turns dirt directly under a Spout into mud once");
        for (int i : List.of(1, 5)) {
            var bed = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x + i, y + 1, z + 6);
            test.expect(bed != null && bed.getWateredUntil() != null && sprinkler(i).amount() == 500,
                "the bed stays watered for one measure with or without crops · " + i);
        }
        var basin = Basins.at(world, x + 2, y + 1, z + 6);
        test.expect(basin.fluidPorts(UP).stream().anyMatch(p -> p.fluid().equals("Lava") && p.amount() == 500)
            && sprinkler(2).amount() == 100, "two full cups of lava reach the open Basin");
        for (int i : List.of(3, 4, 6)) {
            test.expect(sprinkler(i).amount() == (i == 6 ? 249 : 600)
                && "Soil_Dirt".equals(Blocks.type(world, x + i, y + 1, z + 6).getId()),
                "obstructions, absent owners and short measures protect the dirt · " + i);
        }
    }

    private Spout nozzle(int dx) { return Spout.at(world, x + dx, y + 2, z); }

    private void feedSheet() {
        for (int i = 0; i < ASH.size(); i++) {
            var job = ASH.get(i);
            var potion = LiquidMeasure.drain(new ItemStack(job.id));
            test.expect(potion != null && job.id.equals(potion.liquid()) && potion.amount() == 10 * job.amount
                && one(potion.result(), "Potion_Empty"), "one full " + job.id + " makes ten mineral doses");
            put(i, 1, 8, job.empty);
            test.expect(ashSpout(i).insert(job.id, 24, false) == 24, "charge one millibucket short for " + job.filled);
        }
        KineticSource.set(world, x + 7, y + 3, z, 256);
        KineticSource.set(world, x + 7, y + 3, z + 3, 256);
        put(0, 1, 0, "Rock_Magma_Cooled");
        put(1, 1, 0, "Ingredient_Flour");
        put(2, 1, 0, "Soil_Dirt");
        put(3, 1, 0, "Rock_Basalt_Cobble");
        put(4, 1, 0, "Soil_Dirt");
        test.expect(nozzle(2).selectSoil("Soil_Mud") && nozzle(2).clone().makesMud()
                && !nozzle(2).selectSoil("Rock_Stone") && nozzle(2).makesMud(),
            "select and retain the original dirt-to-mud pour on an idle spout");
        var data = Spout.CODEC.encode(nozzle(4), new ExtraInfo()).asDocument();
        test.expect(!nozzle(4).makesMud() && !Spout.CODEC.decode(data, new ExtraInfo()).makesMud(),
            "new and saved spouts use the grass recipe by default");
        data.remove("Mud");
        var legacy = Spout.CODEC.decode(data, new ExtraInfo());
        test.expect(legacy.makesMud() && legacy.selectSoil("Soil_Grass") && !legacy.makesMud(),
            "existing mud lines retain their recipe until a grass block is selected");
        nozzle(4).insert("Water", 499, false);
        test.expect(nozzle(0).accepts(new ItemStack("Rock_Magma_Cooled"))
            && nozzle(0).insert("Lava", 499, false) == 499
            && !nozzle(0).accepts(new ItemStack("Ingredient_Flour")),
            "an empty spout holds a workpiece while a wrong liquid lets it pass");
        for (int i = 1; i <= 3; i++) nozzle(i).insert(i == 3 ? "Lava" : "Water", 300, false);
    }

    private void measureSheet() {
        for (int i = 0; i < ASH.size(); i++) {
            var job = ASH.get(i);
            test.expect(ashSpout(i).amount() == 24 && one(ItemLookup.worktop(world, x + i, y + 1, z + 8).held(), job.empty)
                && ashSpout(i).insert(ASH.get((i + 1) % ASH.size()).id, 1, false) == 0
                && ashSpout(i).insert(job.id, 226, false) == 226,
                "a short dose waits without accepting a different potion for " + job.filled);
        }
        test.expect(WorldLiquids.hasSource("Honey") && WorldLiquids.hasSource("Chocolate")
            && !WorldLiquids.hasSource("BuildersTea"), "syrup and cocoa have world sources while tea sprays");
        for (int i = 0; i < PANTRY.size(); i++) {
            Measure job = PANTRY.get(i);
            takeDepot(i, 9, job.filled);
            test.expect(Spout.at(world, x + i, y + 2, z + 9).amount() == 300 - job.amount,
                "charge only the recipe amount for " + job.filled);
            var product = new ItemStack(job.filled);
            if (i < 3) {
                var poured = LiquidMeasure.drain(product);
                test.expect(poured != null && poured.amount() == 250 && job.id.equals(poured.liquid())
                    && one(poured.result(), "Potion_Empty"), "recover the bottle and contents of " + job.filled);
            }
            if (i < 6) test.expect(product.getItem().isConsumable(), job.filled + " is consumable");
        }
        var burner = new Burner();
        test.expect(burner.feed(new ItemStack("Kinetic_Ember_Cake"), false) && burner.heat() == Burner.Heat.HOT,
            "an Ember Cake supplies fierce heat");
        takeDepot(1, 0, "Ingredient_Dough");
        takeDepot(2, 0, "Soil_Mud");
        takeDepot(3, 0, "Rock_Basalt");
        test.expect(nozzle(1).amount() == 200 && nozzle(2).amount() == 50 && nozzle(3).amount() == 50,
            "each Spout charges the exact recipe measure");
        test.expect(one(ItemLookup.worktop(world, x + 4, y + 1, z).held(), "Soil_Dirt") && nozzle(4).amount() == 499
                && nozzle(4).insert("Water", 1, false) == 1,
            "grass waits for the last millibucket without falling back to mud");
        var work = ItemLookup.worktop(world, x, y + 1, z).held();
        test.expect(one(work, "Rock_Magma_Cooled") && nozzle(0).amount() == 499 && nozzle(0).insert("Lava", 1, false) == 1,
            "one mB short leaves the magma and liquid untouched");
    }

    private void foldSheet() {
        var folded = ItemLookup.find(world, x + 6, y + 1, z, DOWN).extract(1, s -> true, false);
        test.expect(one(folded, "Kinetic_Folded_Blank")
            && ItemLookup.find(world, x + 6, y + 1, z + 3, UP).insert(folded, false) == 1,
            "the first Press folds the blank for transfer to the second · " + folded);
    }

    private void pressSheet() {
        for (int i = 0; i < ASH.size(); i++) {
            var job = ASH.get(i);
            takeDepot(i, 8, job.filled);
            test.expect(ashSpout(i).amount() == 225 && job.id.equals(ashSpout(i).fluid()),
                "use precisely 25 mB of " + job.id + " for one " + job.filled);
        }
        takeDepot(4, 0, "Soil_Grass");
        test.expect(nozzle(4).amount() == 0, "grass costs half a bucket per dirt block");
        var blank = ItemLookup.find(world, x, y + 1, z, DOWN).extract(1, s -> true, false);
        test.expect(one(blank, "Kinetic_Molten_Blank") && nozzle(0).amount() == 0
            && ItemLookup.find(world, x + 6, y + 1, z, UP).insert(blank, false) == 1,
            "a full half bucket makes one molten blank for the two presses");
    }

    private record Measure(String empty, String filled, String id, int amount) {}
    private static final List<Measure> MEASURES = List.of(
        new Measure(LiquidMeasure.BUCKET, LiquidMeasure.WATER, "Water", 1_000),
        new Measure(LiquidMeasure.BUCKET, LiquidMeasure.MILK, "Milk", 1_000),
        new Measure(LiquidMeasure.BUCKET, LiquidMeasure.MOSSHORN, "MosshornMilk", 1_000),
        new Measure(LiquidMeasure.TANKARD, LiquidMeasure.MUG, "Water", 250),
        new Measure("Potion_Empty", "Potion_Health", "Potion_Health", 250),
        new Measure("Potion_Empty_Small", "Potion_Health_Lesser", "Potion_Health_Lesser", 250),
        new Measure("Potion_Empty", "Potion_Antidote", "Potion_Antidote", 250),
        new Measure("Potion_Empty_Large", "Potion_Health_Large", "Potion_Health_Large", 250));

    private void nativeStations() {
        for (int i = 0; i < MEASURES.size(); i++) {
            test.place(x + i, y + 1, z, DEPOT, UP);
            test.place(x + i, y + 3, z, SPOUT, UP);
            test.place(x + i, y + 1, z + 2, DRAIN, UP);
        }
        test.place(x, y + 1, z + 4, DRAIN, UP);
        test.place(x + 1, y + 1, z + 4, DEPOT, UP);
        test.place(x + 3, y + 1, z + 4, "Kinetic_Basin", UP);
        for (int i = 5; i <= 6; i++) test.place(x + i, y + 1, z + 4, DRAIN, UP);
        test.place(x + 7, y, z + 4, "Rock_Stone", UP);
        for (int i = 1; i <= 2; i++) test.place(x + 8, y + i, z + 4, "Rock_Stone", UP);
        test.place(x + 5, y + 1, z + 6, DRAIN, UP);
        test.place(x + 6, y + 1, z + 6, "Rock_Stone", UP);
    }

    private void pour() {
        for (int i = 0; i < MEASURES.size(); i++) {
            Measure m = MEASURES.get(i);
            put(i, 1, 0, m.empty);
            int n = m.amount == 250 ? 500 : m.amount;
            test.expect(FluidLookup.find(world, x + i, y + 3, z, UP).insert(m.id, n, false) == n,
                "prime a high nozzle with " + m.id);
            put(i, 1, 2, m.filled);
            var taken = new ArrayList<ItemStack>();
            boolean poured = Basins.use(world, x + 3, y + 1, z + 4, new ItemStack(m.filled), taken) == 1
                && taken.size() == 1 && one(taken.getFirst(), m.empty);
            boolean recovered = Basins.use(world, x + 3, y + 1, z + 4, new ItemStack(m.empty), taken) == 1
                && taken.size() == 2 && one(taken.getLast(), m.filled);
            test.expect(poured && recovered, "exchange " + m.filled + " at a basin without losing the container");
        }
        test.expect(LiquidMeasure.fill(new ItemStack("Potion_Empty_Large"), "Potion_Health") == null
            && LiquidMeasure.fill(new ItemStack(LiquidMeasure.BUCKET), "Lava") == null,
            "wrong bottle sizes and unsupported bucket states never transform");
        for (int j : new int[]{4, 6}) {
            var entry = ItemLookup.find(world, x + 5, y + 1, z + j, Direction.WEST);
            test.expect(entry.insert(new ItemStack("Ingredient_Stick"), false) == 1, "feed a row of drains");
        }
        var side = ItemLookup.find(world, x, y + 1, z + 4, Direction.WEST);
        test.expect(side.insert(new ItemStack("Ingredient_Stick", 2), false) == 1, "an ordinary item enters the side of a grate");
    }

    private void bottled() {
        for (int i = 0; i < MEASURES.size(); i++) {
            Measure m = MEASURES.get(i);
            takeDepot(i, 0, m.filled);
            var tank = FluidLookup.find(world, x + i, y + 1, z + 2, DOWN);
            var port = ItemLookup.find(world, x + i, y + 1, z + 2, DOWN);
            test.expect(tank.amount() == m.amount && m.id.equals(tank.fluid()) && one(port.extract(1, s -> true, false), m.empty)
                && FluidLookup.find(world, x + i, y + 3, z, UP).amount() == (m.amount == 250 ? 250 : 0),
                "the drain and spout agree on " + m.amount + " mB of " + m.id);
        }
        var caught = new SimpleItemContainer((short) 1);
        int dropped = DroppedItems.collect(world, new Vector3d(x + 6.9, y - 1, z + 3.9),
            new Vector3d(x + 8.1, y + 3, z + 5.1), ContainerPort.of(caught));
        test.expect(dropped == 1 && one(caught.getItemStack((short) 0), "Ingredient_Stick")
            && ItemDrain.at(world, x + 5, y + 1, z + 4).item() == null
            && ItemDrain.at(world, x + 6, y + 1, z + 4).item() == null,
            "dry cargo crosses two drains and flies off the open end · " + dropped);
        test.expect(one(ItemDrain.at(world, x + 5, y + 1, z + 6).item(), "Ingredient_Stick"),
            "a wall holds cargo on the last drain");
        ItemLookup.find(world, x + 5, y + 1, z + 6, DOWN).extract(1, item -> true, false);
        takeDepot(1, 4, "Ingredient_Stick");
        test.expect(FluidLookup.find(world, x, y + 1, z + 4, DOWN).amount() == 0, "dry cargo crosses without adding liquid");
    }

    private void clear() {
        for (int dx = 0; dx <= 8; dx++) {
            for (int dz = 0; dz <= 9; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                }
            }
        }
    }

    private void build() {
        test.place(x, y + 1, z, DEPOT, UP);
        test.place(x, y + 2, z, SPOUT, UP);
        test.place(x + 2, y + 1, z, DRAIN, UP);
        test.place(x + 2, y, z + 3, "Rock_Stone", UP);
        test.place(x + 2, y + 1, z + 3, DRAIN, UP);
        test.place(x + 4, y + 1, z + 2, DEPOT, UP);
        test.place(x + 4, y + 2, z + 2, SPOUT, UP);

        test.place(x + 2, y + 2, z + 7, DRAIN, UP);
        test.place(x + 3, y + 2, z + 7, MechanicalPump.BLOCK, EAST);
        test.place(x + 3, y + 3, z + 7, "Kinetic_Cogwheel", EAST);
        test.place(x + 2, y + 3, z + 7, MOTOR, EAST);
        test.place(x + 4, y + 2, z + 7, FluidPipe.BLOCK, UP);
        test.place(x + 5, y + 1, z + 7, DEPOT, UP);
        test.place(x + 5, y + 2, z + 7, SPOUT, UP);

        belt(0, 3);
        test.place(x + 7, y + 2, z + 1, SPOUT, UP);
        test.place(x + 7, y + 2, z + 2, SPOUT, UP);
        test.place(x + 7, y + 1, z + 4, DRAIN, UP);
        belt(5, 8);
        test.place(x + 7, y + 1, z + 9, DEPOT, UP);
    }

    private void belt(int start, int end) {
        test.place(x + 6, y + 1, z + start, MOTOR, EAST);
        test.place(x + 7, y + 1, z + start, "Kinetic_Shaft", EAST);
        test.place(x + 7, y + 1, z + end, "Kinetic_Shaft", EAST);
        var plan = BeltBuilder.plan(world, new Vector3i(x + 7, y + 1, z + start), new Vector3i(x + 7, y + 1, z + end));
        if (test.expect(plan.path() != null, "build conveyor for canisters")) {
            BeltBuilder.build(world, plan);
        }
    }

    private void power() {
        KineticSource.set(world, x + 6, y + 1, z, 128);
        KineticSource.set(world, x + 6, y + 1, z + 5, 0);
        KineticSource.set(world, x + 2, y + 3, z + 7, -128);
    }

    private FluidPort spout() { return FluidLookup.find(world, x, y + 2, z, UP); }
    private FluidPort stacked() { return FluidLookup.find(world, x + 4, y + 2, z + 2, UP); }
    private FluidPort drain() { return FluidLookup.find(world, x + 2, y + 1, z, DOWN); }
    private ItemPort grate(Direction side) { return ItemLookup.find(world, x + 2, y + 1, z, side); }

    private void put(int dx, int dy, int dz, String id) {
        ItemPort port = ItemLookup.find(world, x + dx, y + dy, z + dz, UP);
        test.expect(port != null && port.insert(new ItemStack(id, 1), false) == 1, "accept " + id + " at " + dx + "/" + dy + "/" + dz);
    }

    private static boolean one(ItemStack stack, String id) {
        return !ItemStack.isEmpty(stack) && stack.getQuantity() == 1 && id.equals(stack.getItemId());
    }

    private void samples() {
        var empty = new ItemStack(EMPTY, 12);
        for (String id : new String[]{"Poison", "Slime", "Slime_Red", "Tar", "Tar_Void",
                "Honey", "Chocolate", "BuildersTea", "Milk", "Water_Finite", "SelfTest_Coolant", "SelfTest_Sap"}) {
            var filled = FluidContainers.fill(empty, id);
            test.expect(filled != null && filled.getQuantity() == 1 && filled.getItem() != null
                && id.equals(FluidContainers.fluid(filled)) && one(FluidContainers.drain(filled), EMPTY)
                && empty.getQuantity() == 12 && spout().insert(id, 1_000, true) == 1_000,
                "round trip the full identity of " + id + " through a portable measure");
        }
        FluidContainers.register("SelfTest_Sap", "Test Sap", "SelfTest_Sap_Spring");
        boolean conflict = false;
        try {
            FluidContainers.register("Other_Liquid", "Other", "SelfTest_Sap_Spring");
        } catch (IllegalArgumentException expected) {
            conflict = true;
        }
        test.expect(conflict && "Test Sap".equals(FluidContainers.name("SelfTest_Sap"))
            && WorldLiquids.hasSource("SelfTest_Sap") && !WorldLiquids.hasSource("SelfTest_Coolant")
            && !FluidContainers.supported("Other_Liquid"), "source aliases are unique and tank-only registrations stay portable");
        test.expect(FluidContainers.fill(empty, "ImaginaryLiquid") == null
            && FluidContainers.fluid(new ItemStack(EMPTY + "_Sample", 1)).isEmpty(),
            "a blank or unregistered sample creates no liquid");
    }

    private void supply() {
        samples();
        test.expect(FluidLookup.find(world, x, y + 2, z, DOWN) == null
            && FluidLookup.find(world, x + 2, y + 1, z, UP) == null, "the nozzle and grate faces stay clear of pipes");
        test.expect(spout().capacity() == 1000 && spout().insert("Water", 1200, true) == 1000
            && spout().amount() == 0 && spout().insert("Oil", 5, false) == 0
            && spout().insert("Water", 999, false) == 999 && spout().insert("Lava", 1, false) == 0,
            "a spout holds one measure of a single supported liquid");
        test.expect(drain().capacity() == 1500 && !drain().canInsert() && drain().insert("Water", 100, false) == 0
            && !grate(DOWN).canInsert() && !grate(UP).canExtract() && grate(UP).insert(new ItemStack(EMPTY, 1), false) == 0
            && grate(UP).insert(new ItemStack(WATER, 1), true) == 1 && ItemDrain.at(world, x + 2, y + 1, z).item() == null,
            "the grate accepts filled containers and fluid only leaves");
        put(0, 1, 0, EMPTY);
        put(2, 1, 0, WATER);
        // Give the free-falling canister its own grate, independent of the capacity tests.
        var drop = DroppedItems.spawn(world, new Vector3d(x + 2.5, y + 2.35, z + 3.5), new Vector3d(), new ItemStack(WATER, 1));
        test.later(15, () -> {
            ItemDrain tray = ItemDrain.at(world, x + 2, y + 1, z + 3);
            var transform = drop == null || !drop.isValid() ? null
                : world.getEntityStore().getStore().getComponent(drop, TransformComponent.getComponentType());
            test.expect(drop != null && !drop.isValid() && tray != null && one(tray.item(), WATER),
                "a dropped canister reaches the grate" + (transform == null ? "" : " at " + transform.getPosition()));
        });
        // Fill all the finished slots, leaving two empty canisters in the input slot.
        ItemPort depot = ItemLookup.find(world, x + 4, y + 1, z + 2, UP);
        var top = ItemLookup.worktop(world, x + 4, y + 1, z + 2);
        int count = Depot.MADE_SLOTS + 2;
        test.expect(depot.insert(new ItemStack(EMPTY, count), false) == count, "load a stack of canisters");
        int max = new ItemStack(WATER, 1).getItem().getMaxStack();
        for (int slot = 0; slot < Depot.MADE_SLOTS; slot++) {
            test.expect(top.make(1, List.of(new ItemStack(WATER, max)), false), "prime a full depot");
        }
        stacked().insert("Lava", 1000, false);
        put(2, 2, 7, LAVA);
        put(5, 1, 7, EMPTY);
        put(7, 1, 0, EMPTY);
    }

    private void waiting() {
        test.expect("Water".equals(Blocks.state(world, x, y + 2, z)) && spout().amount() == 999
            && FluidContainers.empty(Depots.at(world, x, y + 1, z).held()), "a partial measure waits on a depot");
        test.expect("FillingWater".equals(Blocks.state(world, x + 2, y + 1, z))
            && FillingStations.shown(world, x + 2, y + 1, z).stream().anyMatch(s -> one(s, WATER))
            && grate(DOWN).extract(1, i -> true, false) == null, "a canister stays visible and reserved while draining");
        test.expect(spout().insert("Water", 10, false) == 1, "top up only the missing millibucket");
        var top = ItemLookup.worktop(world, x + 7, y + 1, z + 1);
        test.expect(top != null && one(top.held(), EMPTY), "the belt waits under an empty spout");
        FluidLookup.find(world, x + 7, y + 2, z + 1, EAST).insert("Water", 1000, false);
    }

    private void interrupt() {
        List<ItemStack> taken = new ArrayList<>();
        test.expect("FillingWater".equals(Blocks.state(world, x, y + 2, z)), "the spout starts filling");
        Depots.use(world, x, y + 1, z, null, taken);
        test.expect(taken.size() == 1 && one(taken.getFirst(), EMPTY), "a player can interrupt the stroke");
    }

    private void resume() {
        ItemPort dropped = ItemLookup.find(world, x + 2, y + 1, z + 3, DOWN);
        test.expect(FluidLookup.find(world, x + 2, y + 1, z + 3, DOWN).amount() == 1000
            && one(dropped.extract(1, i -> true, false), EMPTY), "a dropped canister drains exactly once");
        test.expect(spout().amount() == 1000 && Depots.at(world, x, y + 1, z).contents().isEmpty()
            && "Water".equals(Blocks.state(world, x, y + 2, z)), "a withdrawn canister costs nothing and creates no output");
        put(0, 1, 0, EMPTY);
        test.expect(drain().amount() == 1000 && one(grate(DOWN).extract(1, i -> true, true), EMPTY)
            && one(grate(EAST).extract(1, i -> true, false), EMPTY) && grate(DOWN).extract(1, i -> true, false) == null,
            "two collectors can retrieve only one empty container");
        put(2, 1, 0, WATER);
    }

    private void save() {
        Spout nozzle = Spout.at(world, x, y + 2, z);
        var data = Spout.CODEC.encode(nozzle, new ExtraInfo());
        Spout loaded = Spout.CODEC.decode(data, new ExtraInfo());
        test.expect(loaded.amount() == 1000 && Spout.CODEC.encode(loaded, new ExtraInfo()).equals(data)
            && Spout.CODEC.encode(nozzle.clone(), new ExtraInfo()).equals(data), "the spout saves its in-flight stroke and liquid");
        ItemDrain grate = ItemDrain.at(world, x + 2, y + 1, z);
        var saved = ItemDrain.CODEC.encode(grate, new ExtraInfo());
        ItemDrain restored = ItemDrain.CODEC.decode(saved, new ExtraInfo());
        test.expect(one(restored.item(), WATER) && restored.fluidPort(DOWN).amount() == 1000
            && ItemDrain.CODEC.encode(grate.clone(), new ExtraInfo()).equals(saved), "a blocked grate saves its contents");
    }

    private void filled() {
        takeDepot(0, 0, WATER);
        ItemStack waiting = Depots.at(world, x + 4, y + 1, z + 2).held();
        test.expect(stacked().amount() == 1000 && waiting != null && waiting.getQuantity() == 2,
            "a full depot never consumes liquid or canisters");
        ItemPort depot = ItemLookup.find(world, x + 4, y + 1, z + 2, DOWN);
        test.expect(depot.extract(64, i -> true, false) != null, "clear a finished slot");
        test.expect(spout().amount() == 0 && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y + 2, z)),
            "exactly one measure leaves the spout");
        put(0, 1, 0, EMPTY);
        spout().insert("Lava", 1000, false);
        test.expect(drain().amount() == 1000 && "Water".equals(Blocks.state(world, x + 2, y + 1, z))
            && grate(UP).insert(new ItemStack(WATER, 1), false) == 0, "a full grate keeps its next canister");
        drain().extract("Water", 499, false);
    }

    private void shortByOne() {
        test.expect("FillingLava".equals(Blocks.state(world, x, y + 2, z)) && spout().extract("Lava", 1, false) == 1,
            "a pipe can interrupt dispensing");
    }

    private void makeRoom() {
        test.expect(stacked().amount() == 0 && one(Depots.at(world, x + 4, y + 1, z + 2).held(), EMPTY),
            "one measure fills exactly one item in a stack after a finished slot opens");
        stacked().insert("Lava", 1000, false);
        test.expect(spout().amount() == 999 && FluidContainers.empty(Depots.at(world, x, y + 1, z).held())
            && "Lava".equals(Blocks.state(world, x, y + 2, z)), "withdrawn fluid leaves the input intact");
        test.expect(drain().amount() == 501 && one(ItemDrain.at(world, x + 2, y + 1, z).item(), WATER)
            && drain().extract("Water", 1, false) == 1, "a canister stays full when the tank is one millibucket short");
        spout().insert("Lava", 1, false);
        takeDepot(5, 7, LAVA);
        test.expect(FluidLookup.find(world, x + 2, y + 2, z + 7, EAST).amount() == 0
            && FluidLookup.find(world, x + 5, y + 2, z + 7, EAST).amount() == 0,
            "one pump transfers a full measure from a drain through a pipe to a spout");
        ItemDrain blocked = ItemDrain.at(world, x + 7, y + 1, z + 4);
        test.expect(one(blocked.item(), EMPTY) && blocked.fluidPort(DOWN).amount() == 1000 && Belts.places(world, x + 7, y + 1, z).isEmpty(),
            "the dry second spout passes a full canister and the drain holds its empty when the next belt stops");
        KineticSource.set(world, x + 6, y + 1, z + 5, 128);
    }

    private void full() {
        List<ItemStack> taken = new ArrayList<>();
        Depots.use(world, x + 4, y + 1, z + 2, null, taken);
        test.expect(stacked().amount() == 0 && taken.stream().filter(i -> LAVA.equals(i.getItemId())).mapToInt(ItemStack::getQuantity).sum() == 2
            && taken.stream().noneMatch(FluidContainers::empty), "two measures fill two canisters, one per cycle");
        takeDepot(0, 0, LAVA);
        takeDepot(7, 9, EMPTY);
        test.expect(drain().amount() == 1500 && one(grate(DOWN).extract(1, i -> true, false), EMPTY)
            && drain().extract("Water", 1000, false) == 1000, "exactly 1500 mB fit in the drain");
        put(2, 1, 0, LAVA);
    }

    private void different() {
        test.expect("Water".equals(drain().fluid()) && drain().amount() == 500 && one(ItemDrain.at(world, x + 2, y + 1, z).item(), LAVA)
            && Inspector.inspect(world, x + 2, y + 1, z).stream().anyMatch(s -> s.contains("Pump out")),
            "a different liquid waits for the last drop to leave");
        drain().extract("Water", 500, false);
    }

    private void done() {
        test.expect("Lava".equals(drain().fluid()) && drain().amount() == 1000 && one(grate(DOWN).extract(1, i -> true, false), EMPTY),
            "draining resumes with the new liquid once the tank empties");
        test.expect(ItemDrain.at(world, x + 7, y + 1, z + 4).item() == null && Belts.places(world, x + 7, y + 1, z + 5).isEmpty(),
            "the outgoing belt delivered the only empty canister");
        test.expect(one(ItemLookup.find(world, x + 2, y + 2, z + 7, DOWN).extract(1, i -> true, false), EMPTY),
            "the pump left an empty canister at the source");
    }

    private void takeDepot(int dx, int dz, String expected) {
        ItemPort port = ItemLookup.find(world, x + dx, y + 1, z + dz, DOWN);
        test.expect(one(port.extract(64, i -> true, false), expected) && port.extract(64, i -> true, false) == null,
            "depot at " + dx + "/" + dz + " yields exactly one " + expected);
    }
}
