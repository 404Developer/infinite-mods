package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockBreakingDropType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachine.Status;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Circuitry's machines: the fuel generator, the powered furnace and the pulverizer. Each rig stands in a row of its own, along X. */
final class ElectricTests {
    private static final String GENERATOR = "Circuitry_Fuel_Generator";
    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final String FURNACE = "Circuitry_Powered_Furnace";
    private static final String COIL = "Circuitry_Heating_Coil";
    private static final String PULVERIZER = "Circuitry_Pulverizer";
    private static final String DUST = "Circuitry_Dust_Copper";
    private static final String SMALL_DUST = "Circuitry_Dust_Small_Copper";
    private static final String CABLE = "Circuitry_Cable";
    private static final String CHUTE = "Kinetic_Chute";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String CHARCOAL = "Ingredient_Charcoal";
    private static final String STICK = "Ingredient_Stick";
    private static final String BRICK = "Rock_Stone_Brick";
    private static final String ORE = "Ore_Copper";
    private static final String BAR = "Ingredient_Bar_Copper";
    private static final String GOLD_ORE = "Ore_Gold";
    private static final String SNOW = "Soil_Snow";

    /** What a generator makes each tick, and what a furnace uses. */
    private static final int MADE = 64;
    private static final int USED = 32;
    /** How long a stick burns, and how long a bar of copper takes in a powered furnace, in ticks. */
    private static final int STICK_TICKS = 4 * 30;
    private static final int BAR_TICKS = 5 * 30;
    /** How long a pulverizer takes over anything, in ticks. */
    private static final int GRIND_TICKS = 75;
    /** How many ticks later than it should something may be. */
    private static final int LATE = 80;
    /** How long a furnace takes to unfold, and a little more. */
    private static final int UNFOLDS = 44;

    // Where each row is, along Z.
    private static final int BURN = 0;
    private static final int POWER = 4;
    private static final int UPPER = 8;
    private static final int SMELT = 12;
    private static final int CARRY = 16;
    private static final int BREAK = 20;
    private static final int GRIND = 24;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int oy;
    private final int oz;

    private long made;
    private double burning;
    private final List<String> fullStates = new ArrayList<>();

    ElectricTests(SelfTest test, World world, int ox, int oy, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 1, this::checkSaving);
        test.step(from + 1, this::checkSolidFuels);
        for (int rate : new int[]{20, 30, 60}) {
            test.step(from + rate / 10, () -> fullBurn(rate));
        }
        test.step(from + 1, this::checkRecipes);
        int filled = from + UNFOLDS;
        test.step(filled, this::checkSpaces);
        test.step(filled, this::fill);
        test.step(filled + 1, this::checkLit);
        test.step(filled + 10, this::checkFilledUp);
        test.step(filled + 10, this::breakThem);
        test.step(filled + 13, this::checkDropped);
        test.step(filled + 13, this::replaceTank);
        test.step(filled + 17, () -> {
            FluidPort port = FluidLookup.find(world, ox + 4, oy, oz + BREAK, Direction.UP);
            test.expect(port != null && port.amount() == 1_234 && port.fluid().equals("Water"),
                "the placed tank restores its exact water level");
        });
        test.step(filled + 12, this::checkPulverizers);
        test.step(filled + 15, this::checkPulverizerDropped);
        test.step(filled + GRIND_TICKS - 2, this::checkNotGround);
        test.step(filled + GRIND_TICKS + 2, this::checkGround);
        test.step(filled + GRIND_TICKS + 36, this::checkPulverizerStopped);
        test.step(filled + 31, this::checkMaking);
        for (int tick = 20; tick <= 60; tick++) {
            test.step(filled + tick, () -> fullStates.add(Blocks.state(world, ox + 4, oy, oz + BURN)));
        }
        test.step(filled + 60, this::checkStaysFull);
        test.step(filled + 62, this::checkBurnsOn);
        test.step(filled + BAR_TICKS - 2, this::checkNotYet);
        test.step(filled + BAR_TICKS + 2, this::checkSmelted);
        test.step(filled + BAR_TICKS + 36, this::checkStopped);
        // With no player near, the world dozes off for a tick here and there: these may be late.
        test.step(filled + 2 * STICK_TICKS, () -> test.when(this::isBurnt, LATE, this::checkBurnt));
        test.step(filled + 2 * BAR_TICKS, () -> test.when(this::isDelivered, LATE, this::checkPowered));
        return filled + 2 * BAR_TICKS + LATE + 1;
    }

    /** Check the installed furnace fuel table, including fuels added by other loaded mods. */
    private void checkSolidFuels() {
        int fuels = 0;
        var failures = new ArrayList<String>();
        for (var entry : Item.getAssetMap().getAssetMap().entrySet()) {
            var item = entry.getValue();
            var resources = item.getResourceTypes();
            if (resources == null || item.getFuelQuality() <= 0) continue;
            boolean fuel = false;
            for (var resource : resources) {
                if ("Fuel".equals(resource.id)) fuel = true;
            }
            if (!fuel) continue;
            fuels++;
            var stack = new ItemStack(entry.getKey());
            var generator = new Generator();
            var port = generator.port(Direction.UP);
            if (port.insert(stack, true) != 1 || !generator.fuel().isEmpty() || port.insert(stack, false) != 1
                || generator.fuelLeft() != item.getFuelQuality() || Generator.burnTime(stack) != item.getFuelQuality()) {
                failures.add(entry.getKey());
            }
        }
        test.expect(fuels > 0 && failures.isEmpty(), "all " + fuels
            + " installed furnace fuels fill one basic slot for their configured seconds, mismatches " + failures);
        var live = generator(0, BURN);
        test.expect(live.fuelSlots() == 1 && live.getCapacity() == 100_000 && live.outputLimit() == 512
            && !live.large() && live.port(null).insert(new ItemStack(com.hytaleinfinite.api.fluid.FluidContainers.LAVA), true) == 0,
            "the basic 100,000 E / 512 E solid generator has one fuel slot and rejects lava containers");
    }

    /** Use a detached burn to exercise all 3,000 seconds without slowing the world clock. */
    private void fullBurn(int rate) {
        var charge = Generator.CODEC.encode(new Generator(), new ExtraInfo()).asDocument();
        charge.put("Burning", new org.bson.BsonDouble(3000));
        charge.put("BurnTime", new org.bson.BsonDouble(3000));
        var burner = Generator.CODEC.decode(charge, new ExtraInfo());
        long collected = 0;
        for (int tick = 0; tick < 3000 * rate; tick++) {
            burner.advance(1f / rate, false);
            collected += burner.extract(512, false);
            if (tick == 1500 * rate + 1) {
                burner = Generator.CODEC.decode(Generator.CODEC.encode(burner, new ExtraInfo()), new ExtraInfo());
            }
        }
        test.expect(collected == 3000L * 20 * MADE && burner.burning() == 0 && burner.getAmount() == 0,
            "a 3000-second burn spanning reload pays the exact last unit at " + rate + " TPS (" + collected + " E)");
    }

    /** Takes away everything the last run left: the world is kept. */
    private void clear() {
        for (int x = ox - 2; x <= ox + 12; x++) {
            for (int y = oy - 4; y <= oy + 5; y++) {
                for (int z = oz - 2; z <= oz + GRIND + 2; z++) {
                    Blocks.place(world, x, y, z, "air", Direction.UP);
                }
            }
        }
        sweep(new Vector3d(ox - 4, oy - 40, oz - 4), new Vector3d(ox + 14, oy + 8, oz + GRIND + 4));
    }

    private void build() {
        // One to burn its fuel, and one that's nearly full.
        place(0, 0, BURN, GENERATOR);
        place(4, 0, BURN, GENERATOR);

        // A generator that powers a furnace.
        place(0, 0, POWER, GENERATOR);
        place(1, 0, POWER, CABLE);
        placeFurnace(2, POWER);

        // And one that does by way of its upper half.
        place(0, 1, UPPER, GENERATOR);
        place(1, 1, UPPER, CABLE);
        placeFurnace(2, UPPER);

        // Furnaces: one to time, one with its output taken up, and one with too little to smelt.
        placeFurnace(0, SMELT);
        placeFurnace(4, SMELT);
        placeFurnace(8, SMELT);

        // A furnace that's fed from above and emptied from below.
        place(2, -3, CARRY, BRICK);
        place(2, -2, CARRY, CHEST);
        place(2, -1, CARRY, CHUTE);
        placeFurnace(2, CARRY);
        place(2, 2, CARRY, CHUTE);
        place(2, 3, CARRY, CHEST);

        // Some to break.
        placeFurnace(0, BREAK);
        place(4, 0, BREAK, TANK);
        place(8, 0, BREAK, GENERATOR);

        // Pulverizers: one to time, one to pack its small dusts, and one with no room for what it would make.
        place(0, 0, GRIND, PULVERIZER);
        place(4, 0, GRIND, PULVERIZER);
        place(8, 0, GRIND, PULVERIZER);
        test.log("built the electric machines");
    }

    // --- as they are ----------------------------------------------------------------------------

    /** What a machine holds outlives its chunk being saved and loaded again. */
    private void checkSaving() {
        List<String> missing = new ArrayList<>();
        for (String item : List.of(GENERATOR, FURNACE, COIL, PULVERIZER, DUST, SMALL_DUST, CHARCOAL, STICK, BRICK, ORE, BAR, GOLD_ORE, SNOW)) {
            if (Item.getAssetMap().getAsset(item) == null) {
                missing.add(item);
            }
        }
        test.expect(missing.isEmpty(), "the game has every item these tests use " + missing);
        test.expect(MachineRecipes.of("Furnace").size() >= 24 && MachineRecipes.find("Furnace", new ItemStack(ORE, 1)) != null,
            "the game's furnace has its recipes (" + MachineRecipes.of("Furnace").size() + ")");

        Generator generator = new Generator();
        generator.setEnergy(1234);
        generator.port(null).insert(new ItemStack(CHARCOAL, 9), false);
        Generator loaded = Generator.CODEC.decode(Generator.CODEC.encode(generator, new ExtraInfo()), new ExtraInfo());
        test.expect(loaded != null && loaded.getAmount() == 1234 && total(loaded.contents(), CHARCOAL) == 9, "a generator saved and loaded keeps its energy and fuel");
        test.expect(loaded != null && loaded.port(null).insert(new ItemStack(BRICK, 1), false) == 0 && loaded.port(null).insert(new ItemStack(CHARCOAL, 1), false) == 1,
            "and still takes fuel, and only that");
        test.expect(total(generator.clone().contents(), CHARCOAL) == 9, "so does a copy of it");

        PoweredMachine furnace = new PoweredMachine();
        furnace.setEnergy(4321);
        Containers.copy(filled(ORE, 5), furnace.input());
        Containers.copy(filled(BAR, 3), furnace.output());
        PoweredMachine kept = PoweredMachine.CODEC.decode(PoweredMachine.CODEC.encode(furnace, new ExtraInfo()), new ExtraInfo());
        test.expect(kept != null && kept.getAmount() == 4321 && total(kept.contents(), ORE) == 5 && total(kept.contents(), BAR) == 3,
            "a powered machine saved and loaded keeps its energy and items");
        test.expect(total(((PoweredMachine) furnace.clone()).contents(), ORE) == 5, "so does a copy of it");
    }

    /** Every ore has a dust that it's ground to, and that smelts to the bar that it does. */
    private void checkRecipes() {
        List<String> wrong = new ArrayList<>();
        for (String metal : List.of("Adamantite", "Cobalt", "Copper", "Gold", "Iron", "Mithril", "Onyxium", "Prisma", "Silver", "Thorium")) {
            String dust = "Circuitry_Dust_" + metal;
            String small = "Circuitry_Dust_Small_" + metal;
            String bar = "Ingredient_Bar_" + metal;
            if (!makes(PULVERIZER, "Ore_" + metal, 1, dust + " 1, " + small + " 3")) {
                wrong.add("ground " + metal + " ore");
            }
            if (!makes(PULVERIZER, bar, 1, dust + " 1") || !makes(PULVERIZER, small, 9, dust + " 1") || !makes("Circuitry_Packing", small, 9, dust + " 1")) {
                wrong.add("ground " + metal);
            }
            CraftingRecipe ore = MachineRecipes.find("Furnace", new ItemStack("Ore_" + metal, 1));
            CraftingRecipe smelted = MachineRecipes.find("Furnace", new ItemStack(dust, 1));
            float seconds = switch (metal) {
                case "Iron", "Cobalt", "Silver" -> 10;
                default -> ore == null ? 0 : ore.getTimeSeconds();
            };
            if (!makes("Furnace", dust, 1, bar + " 1") || ore == null || smelted == null
                    || smelted.getTimeSeconds() != seconds) {
                wrong.add("smelted " + metal);
            }
        }
        test.expect(wrong.isEmpty(), "every ore is ground to dust, which smelts to the same bar " + wrong);
        test.expect(makes(PULVERIZER, "Plant_Fruit_Spiral", 1, "Kinetic_Spiral_Nibs 2"),
            "the pulverizer grinds a spiral fruit into two nibs");
        List<String> short_ = MachineRecipes.of("Kinetic_Millstone").stream()
            .map(recipe -> recipe.getInput()[0].getItemId())
            .filter(item -> MachineRecipes.find(PULVERIZER, new ItemStack(item, 1)) == null)
            .toList();
        test.expect(short_.isEmpty() && MachineRecipes.of(PULVERIZER).size() > 90, "a pulverizer grinds all that a millstone does, and more (" + MachineRecipes.of(PULVERIZER).size() + ") " + short_);
    }

    /** Whether a machine makes this, and only that, of so many of an item. */
    private static boolean makes(String machine, String item, int count, String made) {
        CraftingRecipe recipe = MachineRecipes.find(machine, new ItemStack(item, 1));
        return recipe != null && recipe.getInput()[0].getQuantity() == count
            && CraftingManager.getOutputItemStacks(recipe).stream().map(s -> s.getItemId() + " " + s.getQuantity()).collect(Collectors.joining(", ")).equals(made);
    }

    private static ItemContainer filled(String item, int count) {
        ItemContainer container = new SimpleItemContainer((short) 1);
        container.setItemStackForSlot((short) 0, new ItemStack(item, count), false);
        return container;
    }

    private void checkSpaces() {
        test.expect(Blocks.spaces(world, ox, oy, oz + SMELT).length == 2 && isFurnace(0, SMELT), "a powered furnace is two blocks high");
        test.expect(Blocks.spaces(world, ox, oy, oz + BURN).length == 1, "and a generator one");
        test.expect(dropsOnly(GENERATOR) && dropsOnly(FURNACE), "each drops itself, and nothing else");
        BlockType lit = BlockType.getAssetMap().getAsset(GENERATOR).getBlockForState(Generators.BURNING);
        BlockType working = BlockType.getAssetMap().getAsset(FURNACE).getBlockForState(PoweredMachines.WORKING);
        test.expect(lit != null && working != null && dropsOnly(lit, GENERATOR) && dropsOnly(working, FURNACE), "lit, too");
        test.expect(BlockSides.energy(world, ox, oy, oz + BURN, Direction.UP) == SideMode.EXPORT && BlockSides.energy(world, ox, oy, oz + SMELT, Direction.WEST) == SideMode.IMPORT,
            "a generator's sides give energy out, and a furnace's take it in");
        test.expect(BlockSides.nextEnergy(world, ox, oy, oz + BURN, Direction.UP) == SideMode.OFF && BlockSides.nextEnergy(world, ox, oy, oz + BURN, Direction.UP) == SideMode.EXPORT
                && BlockSides.nextEnergy(world, ox, oy + 1, oz + SMELT, Direction.UP) == SideMode.OFF && BlockSides.nextEnergy(world, ox, oy, oz + SMELT, Direction.UP) == SideMode.IMPORT,
            "each of those can only be turned off, and on again; a furnace's by its upper half too");
    }

    private void fill() {
        // Fuel goes in from any side, and nothing comes out.
        ItemPort fuel = port(0, 0, BURN, Direction.UP);
        test.expect(fuel.insert(new ItemStack(BRICK, 1), false) == 0, "a generator takes nothing that doesn't burn");
        test.expect(fuel.insert(new ItemStack(STICK, 2), false) == 2 && port(0, 0, BURN, Direction.EAST).insert(new ItemStack(CHARCOAL, 1), false) == 0,
            "it takes sticks, and then nothing but sticks");
        test.expect(fuel.extract(64, s -> true, false) == null, "which can't be pulled out of it");
        EnergyStorage side = EnergyLookup.find(world, ox, oy, oz + BURN, Direction.EAST);
        test.expect(side != null && side.canExtract() && !side.canInsert() && side.insert(100, false) == 0, "and it takes no energy");

        generator(4, BURN).setEnergy(100_000 - 100);
        port(4, 0, BURN, Direction.UP).insert(new ItemStack(STICK, 1), false);

        port(0, 0, POWER, Direction.UP).insert(new ItemStack(CHARCOAL, 1), false);
        test.expect(port(2, 1, POWER, Direction.UP).insert(new ItemStack(ORE, 2), false) == 2, "a furnace takes ore at its upper half");
        port(0, 1, UPPER, Direction.UP).insert(new ItemStack(STICK, 1), false);

        // Ore goes in, and nothing else but more of it.
        ItemPort ore = port(0, 0, SMELT, Direction.NORTH);
        test.expect(ore.insert(new ItemStack(BRICK, 1), false) == 0, "a furnace takes nothing it can't smelt");
        test.expect(ore.insert(new ItemStack(ORE, 3), false) == 3 && ore.insert(new ItemStack(GOLD_ORE, 1), false) == 0, "it takes copper ore, and then nothing but that");
        test.expect(ore.extract(64, s -> true, false) == null, "which can't be pulled out of it");
        EnergyStorage in = EnergyLookup.find(world, ox, oy + 1, oz + SMELT, Direction.WEST);
        test.expect(in != null && in.canInsert() && !in.canExtract() && in.insert(1000, false) == 256 && in.extract(100, false) == 0,
            "it takes 256 E at once, at its upper half too, and gives none");
        furnace(0, SMELT).setEnergy((long) USED * 100);

        port(4, 0, SMELT, Direction.UP).insert(new ItemStack(ORE, 2), false);
        furnace(4, SMELT).output().setItemStackForSlot((short) 0, new ItemStack(BRICK, 1), false);
        furnace(4, SMELT).setEnergy(1000);

        port(8, 0, SMELT, Direction.UP).insert(new ItemStack(SNOW, 1), false);
        furnace(8, SMELT).setEnergy(10_000);

        chest(2, 3, CARRY).addItemStack(new ItemStack(BRICK, 1));
        chest(2, 3, CARRY).addItemStack(new ItemStack(ORE, 2));
        furnace(2, CARRY).setEnergy(10_000);

        // Those to break have things in them.
        port(0, 0, BREAK, Direction.UP).insert(new ItemStack(ORE, 7), false);
        furnace(0, BREAK).output().setItemStackForSlot((short) 0, new ItemStack(BRICK, 3), false); // So it can't smelt.
        furnace(0, BREAK).setEnergy(5000);
        test.expect(FluidLookup.find(world, ox + 4, oy, oz + BREAK, Direction.UP).insert("Water", 1_234, false) == 1_234,
            "prepare a tank with a partial bucket for transport");
        generator(8, BREAK).setEnergy(100_000);
        port(8, 0, BREAK, Direction.UP).insert(new ItemStack(CHARCOAL, 5), false);

        test.expect(port(0, 0, GRIND, Direction.UP).insert(new ItemStack(ORE, 2), false) == 2 && port(0, 0, GRIND, Direction.UP).insert(new ItemStack(BRICK, 1), false) == 0,
            "a pulverizer takes ore, and no brick");
        pulverizer(0).setEnergy((long) USED * 50);
        port(4, 0, GRIND, Direction.EAST).insert(new ItemStack(ORE, 1), false);
        pulverizer(4).output().setItemStackForSlot((short) 0, new ItemStack(DUST, 4), false);
        pulverizer(4).output().setItemStackForSlot((short) 1, new ItemStack(SMALL_DUST, 6), false);
        pulverizer(4).setEnergy(10_000);
        port(8, 0, GRIND, Direction.UP).insert(new ItemStack(ORE, 1), false);
        pulverizer(8).output().setItemStackForSlot((short) 0, new ItemStack(BRICK, 1), false);
        pulverizer(8).setEnergy(1000);
    }

    // --- at work --------------------------------------------------------------------------------

    private void checkLit() {
        expectState(0, BURN, Generators.BURNING, "a generator with fuel burns");
        expectState(0, SMELT, PoweredMachines.WORKING, "a furnace with ore and energy smelts");
        test.expect(isFurnace(0, SMELT) && furnace(0, SMELT) != null, "and is still two blocks high as it does");
        expectState(4, SMELT, Assembly.BUILT, "one with no room for a bar doesn't");
        expectState(8, SMELT, Assembly.BUILT, "nor one with too little snow");
        expectState(0, GRIND, PoweredMachines.WORKING, "a pulverizer with ore and energy grinds");
        expectState(8, GRIND, Blocks.DEFAULT_STATE, "one with room for the dust and none for the small dusts doesn't");
        test.expect(BlockSides.energy(world, ox, oy, oz + GRIND, Direction.UP) == SideMode.IMPORT && EnergyLookup.find(world, ox, oy, oz + GRIND, Direction.WEST).getCapacity() == 25_000,
            "its sides take energy in, and it holds 25,000 E");
        test.expect(dropsOnly(PULVERIZER) && Blocks.spaces(world, ox, oy, oz + GRIND).length == 1, "it's one block, and drops itself");
        made = generator(0, BURN).getAmount();
    }

    private void checkFilledUp() {
        Generator full = generator(4, BURN);
        burning = full.burning();
        test.expect(full.getAmount() == 100_000 && full.isFull(), "a generator fills up (" + full.getAmount() + ")");
        test.expect(Math.abs(burning - (4 - 100.0 / (MADE * 20))) < 1e-3, "and stops burning, after exactly 100 E (" + burning + " s left)");
        test.expect(Inspector.inspect(world, ox + 4, oy, oz + BURN).contains("Full, so it burns nothing"), "and the probe says why " + Inspector.inspect(world, ox + 4, oy, oz + BURN));

        PoweredMachine furnace = furnace(4, SMELT);
        test.expect(furnace.status() == Status.FULL && furnace.getAmount() == 1000 && total(furnace.contents(), ORE) == 2,
            "a furnace with no room for what it would make uses no energy (" + furnace.status() + ", " + furnace.getAmount() + ")");
        ItemStack out = port(4, 0, SMELT, Direction.DOWN).extract(64, s -> true, false);
        test.expect(out != null && out.getItemId().equals(BRICK), "what's in its way comes out of it (" + out + ")");

        PoweredMachine snowy = furnace(8, SMELT);
        test.expect(snowy.status() == Status.TOO_FEW && snowy.worksOn() == 2 && snowy.getAmount() == 10_000, "one snow's too little to smelt (" + snowy.status() + ")");
        List<String> lines = Inspector.inspect(world, ox + 8, oy + 1, oz + SMELT);
        test.expect(lines.contains("Holds: 1 Snow, of the 2 it works on at a time"), "and the probe says so, at its upper half too " + lines);
        port(8, 0, SMELT, Direction.UP).insert(new ItemStack(SNOW, 1), false);
    }

    private void checkMaking() {
        Generator generator = generator(0, BURN);
        long now = generator.getAmount();
        test.expect(now - made == 20 * MADE, "a generator makes 1,280 E a second (" + (now - made) / 30.0 + ")");
        test.expect(total(generator.contents(), STICK) == 1 && Math.abs(generator.burning() - (STICK_TICKS - 31) / 30.0) < 0.05,
            "with one of its sticks burning, and the other left (" + generator.burning() + " s left)");
        test.expect(generator.madePerTick() == 42.7f, "and says that it does (" + generator.madePerTick() + ")");
        List<String> lines = Inspector.inspect(world, ox, oy, oz + BURN);
        test.expect(lines.contains("Making: 42.7 E per tick, for 3 s more"), "so does the probe " + lines);

        PoweredMachine furnace = furnace(0, SMELT);
        test.expect(furnace.status() == Status.WORKING && Math.abs(furnace.progressShare() - 30f / BAR_TICKS) < 0.02, "a furnace gets on with its ore (" + furnace.progressShare() + ")");
        test.expect(furnace.usedPerTick() == 21.3f, "for 640 E a second (" + furnace.usedPerTick() + ")");
        lines = Inspector.inspect(world, ox, oy, oz + SMELT);
        test.expect(lines.stream().anyMatch(l -> l.startsWith("Working on: 3 ")), "and the probe says so " + lines);

        // The powered one gets all the generator's energy as it's made.
        PoweredMachine powered = furnace(2, POWER);
        EnergyNetworks.Network network = EnergyNetworks.of(world).network(ox + 1, oy, oz + POWER);
        test.expect(network != null && network.joined() == 2, "a cable joins a generator and a furnace");
        test.expect(powered.status() == Status.WORKING && powered.inPerTick() > USED, "which works by it (" + powered.status() + ", " + powered.inPerTick() + " E per tick in)");
        test.expect(furnace(2, UPPER).getAmount() > 0, "another gets its energy at its upper half (" + furnace(2, UPPER).getAmount() + ")");
    }

    private void checkStaysFull() {
        Generator full = generator(4, BURN);
        test.expect(full.burning() == burning, "a full generator wastes no fuel (" + full.burning() + " s left)");
        int dark = fullStates.indexOf(Blocks.DEFAULT_STATE);
        test.expect(dark > 0 && fullStates.subList(0, dark).stream().allMatch(Generators.BURNING::equals) && fullStates.subList(dark, fullStates.size()).stream().allMatch(Blocks.DEFAULT_STATE::equals),
            "and goes dark after a second, once " + fullStates);
        EnergyStorage side = EnergyLookup.find(world, ox + 4, oy, oz + BURN, Direction.NORTH);
        test.expect(side != null && side.extract(1000, false) == 512, "it gives up to 512 E at once");

        PoweredMachine snowy = furnace(8, SMELT);
        test.expect(total(snowy.contents(), SNOW) == 0 && snowy.output().getItemStack((short) 0) != null, "two snow are smelted within the second and a half since " + snowy.contents());
    }

    private void checkBurnsOn() {
        Generator full = generator(4, BURN);
        test.expect(full.burning() < burning && full.getAmount() > 100_000 - 512, "then burns on (" + full.burning() + " s left)");
        expectState(4, BURN, Generators.BURNING, "lit");
    }

    private void checkPulverizers() {
        PoweredMachine full = pulverizer(8);
        test.expect(full.status() == Status.FULL && full.getAmount() == 1000 && total(full.contents(), ORE) == 1,
            "a pulverizer without room for all it would make uses no energy (" + full.status() + ", " + full.getAmount() + ")");
        breakBlock(8, 0, GRIND);
    }

    private void checkPulverizerDropped() {
        List<ItemStack> dropped = dropped(8, GRIND);
        test.expect(isClear(8, 0, GRIND) && total(dropped, ORE) == 1 && total(dropped, BRICK) == 1
                && dropped.stream().anyMatch(s -> s.getItemId().equals(PULVERIZER) && ItemEnergy.get(s) == 1000),
            "broken, it drops all it held, and itself with its energy " + dropped);
    }

    private void checkNotGround() {
        test.expect(total(pulverizer(0).contents(), DUST) == 0 && pulverizer(0).usedPerTick() == 21.3f, "just short of two and a half seconds in, a pulverizer has no dust yet " + pulverizer(0).contents());
    }

    private void checkGround() {
        PoweredMachine pulverizer = pulverizer(0);
        ItemStack first = pulverizer.output().getItemStack((short) 0);
        ItemStack second = pulverizer.output().getItemStack((short) 1);
        test.expect(isOf(first, DUST, 1) && isOf(second, SMALL_DUST, 3) && total(pulverizer.contents(), ORE) == 1 && pulverizer.getAmount() == 0,
            "two and a half seconds in it has one dust and three small ones, for 1,600 E (" + first + ", " + second + ", " + pulverizer.getAmount() + " E left)");
        PoweredMachine packing = pulverizer(4);
        test.expect(isOf(packing.output().getItemStack((short) 0), DUST, 6) && ItemStack.isEmpty(packing.output().getItemStack((short) 1)),
            "nine small dusts it has made are packed into a whole one " + packing.contents());
        ItemStack out = port(0, 0, GRIND, Direction.DOWN).extract(64, s -> s.getItemId().equals(SMALL_DUST), false);
        test.expect(isOf(out, SMALL_DUST, 3) && isOf(port(0, 0, GRIND, Direction.DOWN).extract(64, s -> true, false), DUST, 1), "all of it comes out of any side (" + out + ")");
    }

    private void checkPulverizerStopped() {
        test.expect(pulverizer(0).status() == Status.NO_ENERGY, "with no energy left, it stops (" + pulverizer(0).status() + ")");
        expectState(0, GRIND, Blocks.DEFAULT_STATE, "and is still");
        test.expect(furnace(0, SMELT).outputSlots() == 1 && pulverizer(0).outputSlots() == 2, "a furnace has one slot for what it makes, and a pulverizer two");
    }

    private static boolean isOf(ItemStack stack, String item, int count) {
        return !ItemStack.isEmpty(stack) && stack.getItemId().equals(item) && stack.getQuantity() == count;
    }

    private void checkNotYet() {
        PoweredMachine furnace = furnace(0, SMELT);
        test.expect(total(furnace.contents(), BAR) == 0 && total(furnace.contents(), ORE) == 3, "just short of five seconds in, a furnace has no bar yet " + furnace.contents());
    }

    private void checkSmelted() {
        PoweredMachine furnace = furnace(0, SMELT);
        test.expect(total(furnace.contents(), BAR) == 1 && total(furnace.contents(), ORE) == 2, "five seconds in it has, twice as fast as the game's own " + furnace.contents());
        test.expect(furnace.getAmount() == 0, "for 3,200 E (" + furnace.getAmount() + " left)");
        ItemStack out = port(0, 1, SMELT, Direction.EAST).extract(64, s -> true, false);
        test.expect(out != null && out.getItemId().equals(BAR) && out.getQuantity() == 1, "the bar comes out of any side of it (" + out + ")");
    }

    private void checkStopped() {
        test.expect(furnace(0, SMELT).status() == Status.NO_ENERGY, "with none left, it stops (" + furnace(0, SMELT).status() + ")");
        expectState(0, SMELT, Assembly.BUILT, "and goes dark");
        test.expect(isFurnace(0, SMELT) && total(furnace(0, SMELT).contents(), ORE) == 2, "and keeps its two blocks and its ore");
    }

    private boolean isBurnt() {
        Generator generator = generator(0, BURN);
        return generator.burning() == 0 && generator.contents().isEmpty();
    }

    private void checkBurnt() {
        long amount = generator(0, BURN).getAmount();
        test.expect(isBurnt() && amount == 8L * 20 * MADE, "two sticks make 10,240 E (" + amount + ")");
        test.later(40, this::checkOut);
    }

    private void checkOut() {
        expectState(0, BURN, Blocks.DEFAULT_STATE, "then the generator goes dark");
        test.expect(Inspector.inspect(world, ox, oy, oz + BURN).contains("Nothing to burn"), "and the probe says why " + Inspector.inspect(world, ox, oy, oz + BURN));
    }

    private boolean isDelivered() {
        return total(furnace(2, POWER).contents(), BAR) == 2 && inChest(2, -2, CARRY, BAR) == 2;
    }

    private void checkPowered() {
        // A charcoal burns for six seconds: 7,680 E, of which two bars take 6,400.
        PoweredMachine furnace = furnace(2, POWER);
        EnergyNetworks.Network network = EnergyNetworks.of(world).network(ox + 1, oy, oz + POWER);
        long left = generator(0, POWER).getAmount() + (network == null ? 0 : network.energy()) + furnace.getAmount();
        test.expect(total(furnace.contents(), BAR) == 2 && total(furnace.contents(), ORE) == 0, "a generator with one charcoal powers a furnace for two bars of copper " + furnace.contents());
        test.expect(left == 6 * 20 * MADE - 2L * 100 * USED, "and all the energy's accounted for (" + left + " left)");

        test.expect(inChest(2, -2, CARRY, BAR) == 2 && inChest(2, 3, CARRY, BRICK) == 1 && inChest(2, 3, CARRY, ORE) == 0,
            "chutes feed a furnace from above and empty it from below, and leave what it can't smelt (" + inChest(2, -2, CARRY, BAR) + " bars, furnace "
                + furnace(2, CARRY).contents() + ")");
    }

    // --- breaking them --------------------------------------------------------------------------

    private void breakThem() {
        breakBlock(0, 0, BREAK);
        breakBlock(4, 0, BREAK);
        breakBlock(8, 0, BREAK);
    }

    private void replaceTank() {
        List<ItemStack> items = dropped(4);
        if (!test.expect(total(items, TANK) == 1, "breaking a full or partly filled tank drops one tank")) {
            return;
        }
        ItemStack kept = items.stream().filter(i -> TANK.equals(i.getItemId())).findFirst().orElseThrow();
        FluidPort port = TankItems.contents(kept);
        test.expect(port != null && port.amount() == 1_234 && port.fluid().equals("Water"),
            "the tank item carries its type and exact volume");
        Vector3i pos = new Vector3i(ox + 4, oy, oz + BREAK);
        TankItems.place(world, new PlaceBlockEvent(world.getChunkStore(), kept, pos, RotationTuple.NONE));
        place(4, 0, BREAK, TANK);
    }

    private void checkDropped() {
        test.expect(isClear(0, 0, BREAK) && PoweredMachines.at(world, ox, oy, oz + BREAK) == null && Blocks.type(world, ox, oy + 1, oz + BREAK).getId().equals(COIL),
            "a broken furnace goes, and leaves its coil");
        List<ItemStack> dropped = dropped(0);
        test.expect(total(dropped, ORE) == 7 && total(dropped, BRICK) == 3 && total(dropped, FURNACE) == 1 && total(dropped, COIL) == 0, "it drops all it held, and itself " + dropped);
        test.expect(dropped.stream().anyMatch(s -> s.getItemId().equals(FURNACE) && ItemEnergy.get(s) == 5000), "with its energy");
        dropped = dropped(8);
        test.expect(total(dropped, CHARCOAL) == 5 && total(dropped, GENERATOR) == 1
                && dropped.stream().anyMatch(s -> s.getItemId().equals(GENERATOR) && ItemEnergy.get(s) == 100_000),
            "a broken generator drops its fuel, and itself with its energy " + dropped);
        Item item = Item.getAssetMap().getAsset(GENERATOR);
        test.expect(item != null && dropped.stream().filter(s -> s.getItemId().equals(GENERATOR)).allMatch(s -> "infinite.energy.held".equals(s.getDisplayDescription().getMessageId())),
            "and its tooltip says so");
    }

    /** Breaks a block as the game does for a player who breaks any part of it. */
    private void breakBlock(int x, int y, int z) {
        Vector3i at = new Vector3i(ox + x, oy + y, oz + z);
        BlockType type = Blocks.type(world, at.x, at.y, at.z);
        BlockSection section = Blocks.section(world, at.x, at.y, at.z);
        BlockBreakingDropType drops = type.getGathering().getBreaking();
        BlockHarvestUtils.naturallyRemoveBlock(
            at, type, section.getFiller(at.x, at.y, at.z), drops.getQuantity(), drops.getItemId(), drops.getDropListId(), 0,
            Blocks.sectionRef(world, at.x, at.y, at.z), world.getEntityStore().getStore(), world.getChunkStore().getStore());
    }

    /** What dropped from one that was broken. */
    private List<ItemStack> dropped(int x) {
        return dropped(x, BREAK);
    }

    private List<ItemStack> dropped(int x, int z) {
        return sweep(new Vector3d(ox + x - 1.5, oy - 30, oz + z - 1.9), new Vector3d(ox + x + 2.5, oy + 4, oz + z + 2.9));
    }

    /** Takes away the items lying in a box, and returns them. */
    private List<ItemStack> sweep(Vector3d min, Vector3d max) {
        List<ItemStack> found = new ArrayList<>();
        DroppedItems.collect(world, min, max, new ItemPort() {
            @Override
            public int insert(@Nonnull ItemStack stack, boolean simulate) {
                found.add(stack);
                return stack.getQuantity();
            }

            @Override
            @Nullable
            public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                return null;
            }
        });
        return found;
    }

    // --- helpers --------------------------------------------------------------------------------

    private void place(int x, int y, int z, String id) {
        test.place(ox + x, oy + y, oz + z, id, Direction.UP);
    }

    /** Puts down a furnace, and the coil on top that it's built with. */
    private void placeFurnace(int x, int z) {
        place(x, 0, z, FURNACE);
        place(x, 1, z, COIL);
    }

    private Generator generator(int x, int z) {
        return Generators.at(world, ox + x, oy, oz + z);
    }

    private PoweredMachine furnace(int x, int z) {
        return PoweredMachines.at(world, ox + x, oy, oz + z);
    }

    private PoweredMachine pulverizer(int x) {
        return furnace(x, GRIND);
    }

    private ItemPort port(int x, int y, int z, Direction side) {
        return ItemLookup.find(world, ox + x, oy + y, oz + z, side);
    }

    /** Whether there's a furnace there, with a coil over it that's part of it. */
    private boolean isFurnace(int x, int z) {
        BlockType lower = Blocks.withoutState(Blocks.type(world, ox + x, oy, oz + z));
        BlockType upper = Blocks.withoutState(Blocks.type(world, ox + x, oy + 1, oz + z));
        return lower != null && upper != null && lower.getId().equals(FURNACE) && upper.getId().equals(COIL)
            && Blocks.base(world, ox + x, oy + 1, oz + z) == BlockPos.pack(ox + x, oy, oz + z);
    }

    private boolean isClear(int x, int y, int z) {
        return Blocks.isClear(Blocks.type(world, ox + x, oy + y, oz + z));
    }

    private void expectState(int x, int z, String expected, String what) {
        String actual = Blocks.state(world, ox + x, oy, oz + z);
        test.expect(expected.equals(actual), what + " (" + actual + ")");
    }

    private static boolean dropsOnly(String block) {
        return dropsOnly(BlockType.getAssetMap().getAsset(block), block);
    }

    private static boolean dropsOnly(BlockType type, String item) {
        BlockBreakingDropType breaking = type.getGathering().getBreaking();
        List<ItemStack> drops = BlockHarvestUtils.getDrops(type, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
        return drops.size() == 1 && drops.getFirst().getItemId().equals(item) && drops.getFirst().getQuantity() == 1;
    }

    private ItemContainer chest(int x, int y, int z) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, ox + x, oy + y, oz + z).getItemContainer();
    }

    private int inChest(int x, int y, int z, String item) {
        return total(Containers.stacks(chest(x, y, z)), item);
    }

    private static int total(List<ItemStack> stacks, String item) {
        return stacks.stream().filter(s -> s.getItemId().equals(item)).mapToInt(ItemStack::getQuantity).sum();
    }
}
