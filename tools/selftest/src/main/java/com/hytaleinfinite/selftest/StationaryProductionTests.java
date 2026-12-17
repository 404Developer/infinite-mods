package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.machine.Crushers;
import com.hytaleinfinite.kinetic.machine.Drill;
import com.hytaleinfinite.kinetic.machine.Drills;
import com.hytaleinfinite.kinetic.machine.Millstone;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.machine.TreeFelling;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burner;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixers;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** A loaded processing row, two cutting heads, and four independent downward arms. */
record StationaryProductionTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STONE = "Rock_Stone";
    private static final String BRICK = "Rock_Stone_Brick";
    private static final String PAVING = "Rock_Stone_Brick_Smooth";
    private static final String CHIPS = "Rubble_Stone";
    private static final String GRAVEL = "Soil_Gravel";
    private static final String FIRE = "Ingredient_Fire_Essence";
    private static final String OAK = "Wood_Oak_Trunk";
    private static final String WHEAT = "Plant_Crop_Wheat_Block";

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(11, this::start);
        test.step(21, this::load);
        test.step(58, this::release);
        test.step(154, this::checkWork);
        test.step(241, this::checkDelivery);
        test.step(335, this::finish);
        test.step(360, this::clear);
        return 361;
    }

    private void clear() {
        collectCuttings();
        for (int row : new int[]{3, 10, 17}) {
            for (int dx = 1; dx <= 22; dx++) {
                int radius = row == 10 ? 3 : 1;
                for (int dz = row - radius; dz <= row + radius; dz++) {
                    for (int h = 7; h >= 0; h--) {
                        if (Blocks.type(world, x + dx, y + h, z + dz) != BlockType.EMPTY) {
                            Blocks.place(world, x + dx, y + h, z + dz, "air", UP);
                        }
                        if (Fluids.fluid(world, x + dx, y + h, z + dz) != null) {
                            Fluids.set(world, x + dx, y + h, z + dz, null, 0);
                        }
                    }
                }
            }
        }
    }

    private List<ItemStack> collectCuttings() {
        var bin = new SimpleItemContainer((short) 32);
        DroppedItems.collect(world, new Vector3d(x + 1, y, z + 7), new Vector3d(x + 19, y + 8, z + 14), ContainerPort.of(bin));
        return Containers.stacks(bin);
    }

    private void put(int dx, int h, int dz, String id) {
        test.place(x + dx, y + h, z + dz, id, UP);
    }

    private void drive(int dx, int h, int dz, int rpm) {
        KineticSource.set(world, x + dx, y + h, z + dz, rpm);
    }

    private boolean is(int dx, int h, int dz, String id) {
        var block = Blocks.withoutState(Blocks.type(world, x + dx, y + h, z + dz));
        return block != null && id.equals(block.getId());
    }

    private void build() {
        put(3, 1, 3, MOTOR);
        put(3, 2, 3, "Kinetic_Millstone");
        for (int dx : new int[]{8, 10}) {
            test.place(x + dx, y + 2, z + 2, MOTOR, SOUTH);
            test.place(x + dx, y + 2, z + 3, "Kinetic_Crushing_Wheel", SOUTH);
        }
        for (int dx : new int[]{9, 15, 16, 20, 21}) {
            put(dx, 0, 3, STONE);
        }
        put(9, 1, 3, CHEST);
        put(15, 1, 3, "Kinetic_Burner");
        put(15, 2, 3, "Kinetic_Basin");
        put(15, 4, 3, "Kinetic_Mixer");
        test.place(x + 15, y + 5, z + 3, MOTOR, DOWN);
        put(16, 1, 3, CHEST);
        put(16, 2, 3, STONE);
        put(20, 1, 3, STONE);
        put(20, 2, 3, "Kinetic_Basin");
        put(21, 1, 3, "Kinetic_Fluid_Tank");

        for (int dx = 1; dx <= 18; dx++) {
            for (int dz = 7; dz <= 13; dz++) put(dx, 0, dz, STONE);
        }
        for (int dx : new int[]{3, 9, 14}) {
            test.place(x + dx - 1, y + 2, z + 10, MOTOR, EAST);
            drive(dx - 1, 2, 10, 0);
            test.place(x + dx, y + 2, z + 10, dx == 3 ? "Kinetic_Drill" : "Kinetic_Mechanical_Saw", EAST);
            put(dx, 1, 11, STONE);
            put(dx, 2, 11, "Signals_Lever");
        }
        put(4, 1, 10, STONE);
        put(4, 2, 10, STONE);
        for (int dx : new int[]{10, 15}) {
            put(dx, 1, 10, "Soil_Dirt");
            for (int h = 2; h <= 5; h++) put(dx, h, 10, OAK);
        }
        put(10, 6, 10, "Plant_Leaves_Oak");
        put(10, 5, 11, "Wood_Oak_Branch_Short");
        put(15, 6, 10, "Plant_Leaves_Oak");
        for (int dx = 15; dx <= 16; dx++) for (int dz = 9; dz <= 10; dz++) {
            if (dx == 15 && dz == 10) continue;
            put(dx, 1, dz, "Soil_Dirt");
            for (int h = 2; h <= 5; h++) put(dx, h, dz, OAK);
            put(dx, 6, dz, "Plant_Leaves_Oak");
        }
        put(17, 4, 10, BRICK);
        for (int dx = 11; dx < 15; dx++) put(dx, 6, 10, "Plant_Leaves_Oak");
        for (int dx = 20; dx <= 21; dx++) for (int dz = 9; dz <= 10; dz++) {
            put(dx, 1, dz, "Soil_Dirt");
            for (int h = 2; h <= 26; h++) put(dx, h, dz, OAK);
            put(dx, 27, dz, "Plant_Leaves_Oak");
        }
        for (int dx : new int[]{3, 8, 13, 18}) {
            put(dx, 0, 17, dx == 13 ? "Soil_Dirt_Tilled" : STONE);
            put(dx, 3, 17, Deployer.BLOCK);
            test.place(x + dx, y + 4, z + 17, MOTOR, DOWN);
        }
        put(8, 1, 17, "Rock_Basalt");
        put(18, 1, 17, "Kinetic_Burner");
    }

    private void start() {
        drive(3, 1, 3, 128);
        drive(8, 2, 2, -128);
        drive(10, 2, 2, 128);
        drive(15, 5, 3, 64);
        for (int dx : new int[]{3, 9, 14}) {
            test.expect(LeverInteraction.use(world, x + dx, y + 2, z + 11), "engage the stop on head " + dx);
        }
        for (int dx : new int[]{3, 8, 13, 18}) drive(dx, 4, 17, 128);
    }

    private ItemPort port(int dx, int h, int dz, Direction side) {
        return ItemLookup.find(world, x + dx, y + h, z + dz, side);
    }

    private ItemContainer chest(int dx) {
        var block = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + dx, y + 1, z + 3);
        return block == null ? null : block.getItemContainer();
    }

    private static int total(List<ItemStack> items, String id) {
        return items.stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private static int count(ItemPort port, String id) {
        ItemStack item = port == null ? null : port.extract(64, s -> id.equals(s.getItemId()), true);
        return ItemStack.isEmpty(item) ? 0 : item.getQuantity();
    }

    private void load() {
        var sift = MachineRecipes.find("Kinetic_Millstone", new ItemStack(CHIPS, 4));
        test.expect(sift != null && sift.getInput()[0].getQuantity() == 4 && sift.getOutputs().length == 2
                && MachineRecipes.chance(sift.getOutputs()[1]) == .25f,
            "sifting requires four chips and rolls the gravel separately");
        test.expect(MachineRecipes.of(Crushers.CRUSHING).stream().filter(r -> r.getId().startsWith("Kinetic_Crushing_Reclaim_")).count() == 16
                && MachineRecipes.of(Mixes.LIQUID_MIXING).stream().filter(r -> r.getId().startsWith("Kinetic_Liquid_Mixing_Paving_")).count() == 8,
            "both masonry finishes can be reclaimed for each of eight paving jobs");
        var mill = Millstones.at(world, x + 3, y + 2, z + 3);
        var feed = port(3, 2, 3, UP);
        if (test.expect(mill != null && feed != null, "the mill exposes its feed")) {
            test.expect(Millstones.filter(world, x + 3, y + 2, z + 3, new ItemStack(CHIPS, 1))
                    && !Millstones.filter(world, x + 3, y + 2, z + 3, new ItemStack("Ingredient_Stick", 1))
                    && feed.insert(new ItemStack("Plant_Crop_Wheat_Item", 5), true) == 0,
                "a mill sample rejects other recipes and survives a bad replacement");
            var chips = new ItemStack(CHIPS, 8);
            test.expect(feed.insert(chips, true) == 8 && mill.contents().isEmpty() && feed.insert(chips, false) == 8,
                "the sampled mill receives exactly two batches");
            var copy = Millstone.CODEC.decode(Millstone.CODEC.encode(mill, new ExtraInfo()), new ExtraInfo());
            test.expect(copy != null && CHIPS.equals(copy.sample()) && total(copy.contents(), CHIPS) == 8,
                "the sample and unground chips survive a save");
        }
        var receiver = chest(9);
        if (test.expect(receiver != null, "the crusher has a receiving chest")) {
            for (short slot = 0; slot < receiver.getCapacity(); slot++) {
                receiver.setItemStackForSlot(slot, new ItemStack(STONE, 1));
            }
        }
        var top = port(9, 2, 3, UP);
        var bottom = port(9, 2, 3, DOWN);
        var brick = new ItemStack(BRICK, 3);
        test.expect(top != null && top.insert(new ItemStack("Ingredient_Bar_Iron", 1), false) == 0,
            "an automatic feeder can keep an item with no crushing or milling recipe");
        test.expect(top != null && bottom != null && !top.canExtract() && !bottom.canInsert()
                && top.insert(brick, true) == 3 && top.insert(brick, false) == 3 && top.insert(brick, true) == 0,
            "the crushing gap accepts one load and keeps the outlet separate");
        loadBasin();
        loadTools();
        loadArms();
    }

    private void loadBasin() {
        var basin = Basins.at(world, x + 15, y + 2, z + 3);
        if (!test.expect(basin != null, "the paving basin is present")) return;
        test.expect(Basins.route(world, x + 15, y + 2, z + 3, EAST)
                && Basins.filter(world, x + 15, y + 2, z + 3, new ItemStack(PAVING, 1))
                && basin.insert(new ItemStack(GRAVEL, 2), false) == 2 && basin.insert(new ItemStack("Soil_Clay", 1), false) == 1
                && basin.fluidPort(WEST).insert("Water", 500, false) == 500,
            "the paving batch has a selected output and twice the necessary water");
        BlockEntities.markChanged(world, x + 15, y + 2, z + 3);
        var mash = Mixes.of(new Mixer()).stream().filter(m -> m.recipe().getId().equals("Kinetic_Liquid_Mixing_Mash_Wheat")).findFirst();
        var second = Basins.at(world, x + 20, y + 2, z + 3);
        test.expect(second != null && mash.isPresent() && Basins.route(world, x + 20, y + 2, z + 3, EAST)
                && second.insert(new ItemStack("Plant_Crop_Wheat_Item", 3), false) == 3
                && second.fluidPort(WEST).insert("Water", 750, false) == 750
                && Mixes.make(mash.get(), second, mash.get().heat()),
            "the second basin holds both finished liquid and unused water");
    }

    private void loadTools() {
        var head = Drills.at(world, x + 3, y + 2, z + 10);
        if (test.expect(head != null && Drills.sample(world, x + 3, y + 2, z + 10), "sample the stone at the drill bit")) {
            var copy = Drill.CODEC.decode(Drill.CODEC.encode(head, new ExtraInfo()), new ExtraInfo());
            test.expect(copy != null && STONE.equals(copy.material()), "the drill remembers which stone it may break");
        }
        long root = BlockPos.pack(x + 10, y + 2, z + 10);
        long[] logs = TreeFelling.logs(world, root);
        test.expect(logs.length == 5 && logs[logs.length - 1] == root, "four logs and a branch are cut crown first");
        long[] canopy = TreeFelling.plan(world, root);
        test.expect(canopy.length == 8 && canopy[canopy.length - 1] == root,
            "touching crowns share their leaves by nearest wood and leave the other trunk alone · " + canopy.length);
        test.expect(TreeFelling.logs(world, BlockPos.pack(x + 15, y + 2, z + 10)).length == 16,
            "a freestanding wall beside a wide trunk allows all sixteen logs to be sawn");
        long tower = BlockPos.pack(x + 20, y + 2, z + 10);
        test.expect(TreeFelling.plan(world, tower).length == 104, "a 25-high double trunk admits all 100 logs and four leaves");
        for (int dx = 20; dx <= 21; dx++) for (int dz = 9; dz <= 10; dz++) {
            for (int h = 27; h > 0; h--) Blocks.place(world, x + dx, y + h, z + dz, "air", UP);
        }
        for (int dx : new int[]{3, 9, 14}) {
            test.expect(SignalInputs.level(world, x + dx, y + 2, z + 10) > 0, "a lever holds cutting head " + dx);
            drive(dx - 1, 2, 10, 128);
        }
    }

    private Deployer arm(int dx) {
        return Deployer.at(world, x + dx, y + 3, z + 17);
    }

    private void supply(int dx, String id, int n) {
        var supply = port(dx, 3, 17, WEST);
        var stock = new ItemStack(id, n);
        test.expect(supply != null && supply.insert(stock, true) == n && supply.insert(stock, false) == n,
            "deployer at " + dx + " accepts " + n + " " + id);
    }

    private void loadArms() {
        test.expect(Deployers.filter(world, x + 3, y + 3, z + 17, new ItemStack(BRICK, 1))
                && arm(3).insert(new ItemStack(STONE, 1), true) == 0, "a sampled arm refuses a different building block");
        supply(3, BRICK, 2);
        supply(8, PAVING, 1);
        supply(13, "Plant_Seeds_Wheat", 1);
        supply(18, FIRE, 1);
        var arm = arm(3);
        if (arm != null) {
            var copy = Deployer.CODEC.decode(Deployer.CODEC.encode(arm, new ExtraInfo()), new ExtraInfo());
            test.expect(copy != null && BRICK.equals(copy.supply()) && !ItemStack.isEmpty(copy.hand()) && copy.hand().getQuantity() == 2,
                "a saved arm keeps its actual stack separately from its sample");
        }
    }

    private void release() {
        test.expect(is(4, 2, 10, STONE) && is(10, 2, 10, OAK), "powered tools respect both local stops");
        for (int dx : new int[]{3, 9, 14}) {
            test.expect(LeverInteraction.use(world, x + dx, y + 2, z + 11), "release cutting head " + dx);
        }
        var basin = Basins.at(world, x + 15, y + 2, z + 3);
        test.expect(basin != null && total(basin.inputs(), GRAVEL) == 2 && basin.fluidPort(WEST).amount() == 500
                && Mixes.find(Mixes.of(new Mixer()), basin, MachineRecipes.Heat.NONE) == null,
            "a spinning but cold mixer spends nothing on paving");
        var fire = Burners.at(world, x + 15, y + 1, z + 3);
        var feed = port(15, 1, 3, WEST);
        if (!test.expect(fire != null && feed != null, "an automatic fuel port is exposed")) return;
        var coal = new ItemStack("Ingredient_Charcoal", 3);
        test.expect(Burners.cycleIntake(world, x + 15, y + 1, z + 3) && feed.insert(new ItemStack(FIRE, 1), true) == 0
                && feed.insert(coal, true) == 1 && fire.left() == 0 && feed.insert(coal, false) == 1 && fire.left() > 0,
            "the regular fuel intake admits one charcoal with no simulated heat");
        var copy = Burner.CODEC.decode(Burner.CODEC.encode(fire, new ExtraInfo()), new ExtraInfo());
        test.expect(copy != null && copy.intake().equals(fire.intake()) && copy.left() == fire.left(),
            "the burner saves its intake setting and remaining charge");
        if (copy != null) {
            copy.burn(copy.left() + 1);
            test.expect(copy.heat() == Burner.Heat.COLD && fire.left() > 0, "the saved charge expires independently");
        }
        var essence = new ItemStack(FIRE, 1);
        test.expect(Burners.cycleIntake(world, x + 15, y + 1, z + 3)
                && feed.insert(coal, true) == 0 && feed.insert(essence, true) == 1
                && Burners.cycleIntake(world, x + 15, y + 1, z + 3)
                && !feed.canInsert() && feed.insert(essence, true) == 0
                && Burners.cycleIntake(world, x + 15, y + 1, z + 3) && feed.canInsert()
                && fire.heat() != Burner.Heat.HOT,
            "the fierce and manual intakes gate automatic upgrades without changing the flame");
        test.when(() -> progress() > 0, 82, this::checkMixer);
    }

    private float progress() {
        var mixer = Mixers.at(world, x + 15, y + 4, z + 3);
        return mixer == null ? 0 : mixer.progress();
    }

    private void checkMixer() {
        var mixer = Mixers.at(world, x + 15, y + 4, z + 3);
        if (!test.expect(mixer != null && mixer.progress() > 0, "heat starts the loaded mixer")) return;
        var copy = Mixer.CODEC.decode(Mixer.CODEC.encode(mixer, new ExtraInfo()), new ExtraInfo());
        var reading = SignalReadings.read(world, x + 15, y + 4, z + 3, SignalReadings.Kind.ACTIVITY);
        test.expect(copy != null && copy.progress() == mixer.progress() && reading != null && reading.fraction() == mixer.progress(),
            "the mixer saves the same fraction its activity meter reports");
        drive(15, 5, 3, 128);
    }

    private boolean holding(int dx, int n) {
        var arm = arm(dx);
        return arm != null && (ItemStack.isEmpty(arm.hand()) ? n == 0 : arm.hand().getQuantity() == n);
    }

    private void checkWork() {
        var mill = Millstones.at(world, x + 3, y + 2, z + 3);
        test.expect(mill != null && total(mill.contents(), "Soil_Sand") == 2 && total(mill.contents(), CHIPS) == 0
                && total(mill.contents(), GRAVEL) <= 2
                && mill.contents().stream().allMatch(s -> s.isStackableWith(new ItemStack(s.getItemId(), 1))),
            "two sifted batches yield two sand and at most two ordinary gravel");
        test.expect(count(port(9, 2, 3, DOWN), GRAVEL) == 3 && count(port(9, 1, 3, UP), GRAVEL) == 0,
            "a full chest leaves every guaranteed product in the discharge buffer");
        var receiver = chest(9);
        if (receiver != null) receiver.clear();
        var tank = FluidLookup.find(world, x + 21, y + 1, z + 3, WEST);
        var source = Basins.at(world, x + 20, y + 2, z + 3);
        test.expect(tank != null && tank.amount() == 250 && "Biofuel".equals(tank.fluid()) && source != null
                && source.fluidPort(WEST).amount() == 250 && source.fluidPort(EAST).amount() == 0
                && total(source.contents(), "Ingredient_Fibre") == 1,
            "the directed liquid spout transfers only finished liquid, keeping water and fibre");
        test.expect(Blocks.isClear(Blocks.type(world, x + 4, y + 2, z + 10)), "a sampled head drills its selected stone");
        put(4, 2, 10, BRICK);
        boolean gone = Blocks.isClear(Blocks.type(world, x + 10, y + 5, z + 11));
        for (int h = 2; h <= 5; h++) gone &= Blocks.isClear(Blocks.type(world, x + 10, y + h, z + 10));
        for (int dx = 15; dx <= 16; dx++) for (int dz = 9; dz <= 10; dz++) {
            for (int h = 2; h <= 6; h++) gone &= Blocks.isClear(Blocks.type(world, x + dx, y + h, z + dz));
        }
        for (int dx = 10; dx <= 15; dx++) gone &= Blocks.isClear(Blocks.type(world, x + dx, y + 6, z + 10));
        test.expect(gone && is(17, 4, 10, BRICK), "the saws take both trees and touching canopies, leaving the wall");
        var cuts = collectCuttings();
        test.expect(total(cuts, OAK) == 20 && total(cuts, "Rock_Stone_Cobble") == 1,
            "the saw and drill leave exactly twenty logs and one cobble on the collection floor " + cuts);
        test.expect(is(3, 1, 17, BRICK) && holding(3, 1), "one arm places a single brick and stops against it");
        test.expect(is(8, 1, 17, "Rock_Basalt") && holding(8, 1), "an occupied target costs no bricks");
        test.expect(is(13, 1, 17, WHEAT) && holding(13, 0), "one seed plants wheat on tilled soil");
        test.expect(holding(18, 0) && Burners.heat(world, x + 18, y + 1, z + 17) == Burner.Heat.HOT,
            "one paid fierce fuel starts a burner under the arm");
        if (is(13, 1, 17, WHEAT)) {
            String before = Blocks.state(world, x + 13, y + 1, z + 17);
            supply(13, FarmSupplies.DRESSING, 1);
            test.later(65, () -> test.expect(holding(13, 0) && is(13, 1, 17, WHEAT)
                    && !before.equals(Blocks.state(world, x + 13, y + 1, z + 17)),
                "one field dressing advances the planted crop"));
        }
        Blocks.place(world, x + 8, y + 1, z + 17, "air", UP);
    }

    private void checkDelivery() {
        test.expect(count(port(9, 1, 3, UP), GRAVEL) == 3 && count(port(9, 2, 3, DOWN), GRAVEL) == 0,
            "clearing the chest releases the original load exactly once");
        test.expect(is(4, 2, 10, BRICK) && Drills.sample(world, x + 3, y + 2, z + 10),
            "the drill refuses another material until its sample is cleared");
        test.expect(is(8, 1, 17, PAVING) && holding(8, 0), "the stalled arm places its saved paving once the obstacle clears");
        var basin = Basins.at(world, x + 15, y + 2, z + 3);
        if (test.expect(basin != null && total(basin.contents(), PAVING) == 2 && basin.fluidPort(WEST).amount() == 250
                && count(port(16, 1, 3, UP), PAVING) == 0, "an obstructed spout holds one batch without spending extra water")) {
            var copy = Basin.CODEC.decode(Basin.CODEC.encode(basin, new ExtraInfo()), new ExtraInfo());
            test.expect(copy != null && "EAST".equals(copy.outlet()) && total(copy.contents(), PAVING) == 2,
                "the blocked delivery and selected side survive reload");
        }
        Blocks.place(world, x + 16, y + 2, z + 3, "air", UP);
    }

    private void finish() {
        var basin = Basins.at(world, x + 15, y + 2, z + 3);
        test.expect(basin != null && basin.contents().isEmpty() && count(port(16, 1, 3, UP), PAVING) == 2
                && basin.fluidPort(WEST).amount() == 250, "the selected chest receives both paving blocks after clearance");
        test.expect(basin != null && Basins.route(world, x + 15, y + 2, z + 3, UP) && "Hold".equals(basin.outlet())
                && Basins.route(world, x + 15, y + 2, z + 3, UP) && "Automatic".equals(basin.outlet()),
            "wrenching the top selects storage and then restores automatic routing");
        test.expect(Blocks.isClear(Blocks.type(world, x + 4, y + 2, z + 10))
                && !Drills.sample(world, x + 3, y + 2, z + 10), "clearing the sample permits the next block but air cannot be sampled");
    }
}
