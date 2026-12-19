package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two pump lines, three mixers, three presses and a basin for hand transfers. */
final class BasinWorkTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String WATER = "Water";
    private static final String DIRT = "Soil_Dirt";
    private static final String MUD = "Soil_Mud";
    private static final String FLOUR = "Ingredient_Flour";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String RAW = "Soil_Clay_Raw_Brick";
    private static final String CLAY = "Soil_Clay_Brick";
    private static final String CORN = "Plant_Crop_Corn_Item";
    private static final int DOUGH = 3, DRY = 5, DRAIN = 8, MASH = 13, QUENCH = 15, FIRE = 18, HAND = 20;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    BasinWorkTests(SelfTest test, World world, int x, int floor, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = floor + 1;
        this.z = z + 2;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(219, this::recoverInputs);
        test.step(230, this::build);
        test.step(236, this::start);
        test.step(244, this::load);
        test.step(266, this::resume);
        test.step(328, this::blocked);
        test.step(510, this::finish);
        test.step(600, this::clear);
        return 601;
    }

    private void clear() {
        for (int i = 0; i <= 20; i++) {
            for (int j = -2; j <= 2; j++) {
                for (int h = 4; h >= -1; h--) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void recoverInputs() {
        for (var side : Direction.ALL) {
            var basin = new Basin();
            var port = basin.port(side);
            var stack = new ItemStack(IRON, 4);
            test.expect(port.insert(stack, false) == 4 && port.extract(1, s -> MUD.equals(s.getItemId()), false) == null
                && port.outputsOnly().extract(1, s -> true, false) == null
                && basin.handPort(side, null).extract(1, s -> true, false) == null
                && stack.withQuantity(1).equals(port.extract(1, s -> IRON.equals(s.getItemId()), true))
                && basin.contents().equals(List.of(stack)), "preview a filtered basin recovery on " + side);
            var taken = port.extract(1, s -> IRON.equals(s.getItemId()), false);
            var copy = Basin.CODEC.decode(Basin.CODEC.encode(basin, new ExtraInfo()), new ExtraInfo());
            test.expect(stack.withQuantity(1).equals(taken) && copy.contents().equals(List.of(stack.withQuantity(3))),
                "recover one unused bar and save the other three on " + side);
        }
    }

    private void build() {
        for (int i : new int[] {DOUGH, DRY, DRAIN, MASH, QUENCH, FIRE, HAND}) {
            test.place(x + i, y - 1, z, i == MASH || i == FIRE ? "Kinetic_Burner" : "Rock_Stone", UP);
            test.place(x + i, y, z, "Kinetic_Basin", UP);
            if (i != HAND) {
                boolean press = i == DRY || i == DRAIN || i == FIRE;
                test.place(x + i, y + 2, z, press ? "Kinetic_Press" : "Kinetic_Mixer", UP);
                test.place(x + i + (press ? 1 : 0), y + (press ? 2 : 3), z, MOTOR, press ? WEST : DOWN);
            }
        }
        for (int i : new int[] {1, 10}) {
            test.place(x + i, y, z, MechanicalPump.BLOCK, EAST);
            test.place(x + i, y, z - 1, "Kinetic_Cogwheel", EAST);
            test.place(x + i - 1, y, z - 1, MOTOR, EAST);
        }
        for (int i : new int[] {0, 11}) {
            test.place(x + i, y, z, "Kinetic_Fluid_Tank", UP);
        }
        for (int i : new int[] {2, 9}) {
            test.place(x + i, y, z, FluidPipe.BLOCK, UP);
        }
        test.place(x + DRAIN, y - 1, z + 1, "Rock_Stone", UP);
        test.place(x + DRAIN, y, z + 1, "Signals_Lever", UP);
        test.expect(ParticleSystem.getAssetMap().getAsset("Kinetic_Basin_Surface") != null,
            "the basin has a liquid surface");
        test.place(x + 5, y + 1, z + 2, "Kinetic_Basin", UP);
        test.place(x + 6, y, z + 2, "Kinetic_Basin", UP);
        test.place(x + 12, y + 1, z + 2, "Kinetic_Basin", UP);
        test.place(x + 14, y, z + 2, "Kinetic_Basin", UP);
        test.expect(Blocks.place(world, x + 13, y, z + 2, "Kinetic_Funnel", GatePlacement.towards(EAST)),
            "put a collecting funnel between two basins");
        recipes();
    }

    private void automaticCrafts() {
        var mixes = Mixes.of(new Mixer());
        var packing = Mixes.compacting();
        var pot = new Basin();
        pot.insert(new ItemStack("Rock_Sandstone_Red", 3), false);
        var cold = MachineRecipes.Heat.NONE;
        test.expect(Mixes.find(packing, pot, cold) == null, "a structural batch three-quarters full stays put");
        pot.insert(new ItemStack("Rock_Sandstone_Red"), false);
        var clay = Mixes.find(packing, pot, cold);
        test.expect(clay != null && clay.size() == 4 && Mixes.make(clay, pot, cold)
            && pot.contents().equals(List.of(new ItemStack("Soil_Clay"))), "discover and press four red sandstone into clay");
        test.expect(mixes.stream().noneMatch(m -> m.recipe() == (clay == null ? null : clay.recipe())),
            "an equal four-item craft belongs to the press");
        var builder = mixes.stream().filter(m -> m.made().stream().anyMatch(s -> s.getItemId().equals("Bench_Builders")))
            .findFirst().orElse(null);
        var basin = new Basin();
        basin.insert(new ItemStack("Rock_Stone", 3), false);
        basin.insert(new ItemStack("Wood_Oak_Trunk", 5), false);
        test.expect(builder != null && !Mixes.make(builder, basin, cold) && basin.contents().size() == 2,
            "recognize a basic bench recipe and refuse one missing log without spending stone");
        basin.insert(new ItemStack("Wood_Oak_Trunk", 1), false);
        if (builder != null) {
            var heated = new Mixes.Mix(builder.recipe(), builder.ingredients(), MachineRecipes.Heat.HEATED,
                1, builder.size(), List.of(), List.of(), List.of(new ItemStack("Rock_Basalt")));
            var choices = List.of(heated, builder);
            test.expect(builder.automatic() && Mixes.find(choices, basin, cold) == builder
                && Mixes.status(choices, basin, cold, false).contains(builder.describe())
                && Mixes.find(choices, basin, MachineRecipes.Heat.HEATED) == heated,
                "a different heated product reserves the same solids only at its working heat");
        }
        test.expect(builder != null && Mixes.make(builder, basin, cold) && !Mixes.make(builder, basin, cold)
            && basin.contents().equals(List.of(new ItemStack("Bench_Builders"))),
            "mix six logs with three stone for a builder's bench · " + mixes.size() + " total mixes, " + packing.size() + " press jobs");
        var dressing = new Basin();
        for (String id : List.of("Kinetic_Seed_Meal", "Ingredient_Fibre", "Soil_Dirt")) dressing.insert(new ItemStack(id), false);
        dressing.fluidPort(WEST).insert("Water", 499, false);
        var wait = Mixes.status(mixes, dressing, cold, false);
        test.expect(Mixes.find(mixes, dressing, cold) == null && wait.contains("1 mB") && dressing.contents().size() == 3,
            "an automatic craft cannot take a batch one mB short of field dressing · " + wait);
        dressing.fluidPort(WEST).insert("Water", 1, false);
        var ready = Mixes.find(mixes, dressing, cold);
        test.expect(ready != null && !ready.automatic() && Mixes.make(ready, dressing, cold)
            && dressing.contents().equals(List.of(new ItemStack("Kinetic_Field_Dressing", 4))),
            "adding the missing mB unblocks the exact field dressing recipe");
        var recipeIds = new java.util.HashSet<String>();
        test.expect(mixes.stream().filter(m -> !m.brewing()).allMatch(m -> recipeIds.add(m.recipe().getId())),
            "recipes available at multiple benches have a single item entry");
    }

    /** Read every generated recipe back through the real item and recipe registries. */
    private void recipes() {
        var liquid = Mixes.of(new Mixer()).stream()
            .filter(mix -> mix.recipe().getId().startsWith("Kinetic_Liquid_Mixing_")).toList();
        var compact = Mixes.compacting().stream().filter(m -> m.recipe().getId().startsWith("Kinetic_Compacting_")).toList();
        automaticCrafts();
        test.expect(liquid.size() >= 47 && liquid.size() == MachineRecipes.of(Mixes.LIQUID_MIXING).size()
            && compact.size() >= 36 && compact.size() == MachineRecipes.of(Mixes.COMPACTING).size(),
            "liquid mixing and compacting recipes all load (" + liquid.size() + " and " + compact.size() + ")");
        var failed = new ArrayList<String>();
        var all = new ArrayList<>(liquid);
        var brews = Mixes.of(new Mixer()).stream().filter(Mixes.Mix::brewing).toList();
        test.expect(brews.size() >= 17 && brews.stream().allMatch(b -> b.heat() == MachineRecipes.Heat.HEATED
                && b.give().getFirst().amount() == 1000 && b.take().getFirst().amount() == 1000
                && b.ingredients().stream().noneMatch(p -> p.getItemId() != null && p.getItemId().startsWith("Potion_"))),
            "bulk potion recipes accept a bucket of water or a base brew · " + brews.size());
        test.expect(brews.stream().anyMatch(b -> b.give().getFirst().id().equals("Potion_Health_Greater")
                && b.take().getFirst().id().equals("Potion_Health"))
            && brews.stream().anyMatch(b -> b.give().getFirst().id().equals("Potion_Antidote")
                && b.take().getFirst().id().equals("Water")), "antidote uses water and potion upgrades use their predecessor");
        all.addAll(brews);
        all.addAll(compact);
        for (var mix : all) {
            if (!run(mix)) {
                failed.add(mix.recipe().getId());
            }
        }
        test.expect(failed.isEmpty(), "each batch takes its exact ingredients and yields all its products once " + failed);
        for (String milk : List.of("Milk", "MosshornMilk")) {
            long drinks = liquid.stream().filter(mix -> mix.take().stream().anyMatch(q -> q.id().equals(milk))
                && mix.give().stream().anyMatch(q -> q.id().equals("Chocolate") || q.id().equals("BuildersTea"))).count();
            test.expect(drinks == 2, milk + " makes both tea and chocolate");
        }
        var bars = compact.stream().filter(mix -> mix.recipe().getId().endsWith("_Chocolate_Bar")).findFirst().orElseThrow();
        var melt = liquid.stream().filter(mix -> mix.recipe().getId().endsWith("_Melt_Chocolate")).findFirst().orElseThrow();
        var sweets = new Basin();
        test.expect(sweets.fluidPort(WEST).insert("Chocolate", 250, false) == 250
            && Mixes.make(bars, sweets, bars.heat()) && Mixes.make(melt, sweets, melt.heat())
            && sweets.fluidPort(WEST).amount() == 0 && sweets.fluidPort(EAST).amount() == 250
            && "Chocolate".equals(sweets.fluidPort(EAST).fluid()), "press and melt a chocolate bar with no loss");
        var honey = compact.stream().filter(m -> m.recipe().getId().endsWith("_Honey_Block")).findFirst().orElseThrow();
        var recover = liquid.stream().filter(m -> m.recipe().getId().endsWith("_Melt_Honey")).findFirst().orElseThrow();
        var hive = new Basin();
        test.expect(hive.fluidPort(WEST).insert("Honey", 1_000, false) == 1_000
            && Mixes.make(honey, hive, honey.heat()) && Mixes.make(recover, hive, recover.heat())
            && hive.fluidPort(EAST).amount() == 1_000 && "Honey".equals(hive.fluidPort(EAST).fluid()),
            "one pressed Honey Block melts back into one full bucket");
        var pulp = liquid.stream().filter(m -> m.recipe().getId().endsWith("_Paper_Pulp")).findFirst().orElseThrow();
        var paper = compact.stream().filter(m -> m.recipe().getId().endsWith("_Paper")).findFirst().orElseThrow();
        var vat = new Basin();
        test.expect(vat.fluidPort(NORTH).insert(WATER, 1_000, false) == 1_000 && vat.insert(new ItemStack("Ingredient_Fibre", 4), false) == 4
            && Mixes.make(pulp, vat, pulp.heat()) && Mixes.make(paper, vat, paper.heat()) && Mixes.make(paper, vat, paper.heat())
            && vat.fluidPort(EAST).amount() == 500, "press four sheets of paper and recover half the water");
        fullItemOutput(compact);
        var quench = liquid.stream().filter(m -> m.recipe().getId().endsWith("_Quench")).findFirst().orElseThrow();
        var funnel = compact.stream().filter(m -> m.recipe().getId().equals("Kinetic_Compacting_Funnel")).findFirst().orElseThrow();
        var chain = new Basin();
        chain.fluidPort(WEST).insert("Water", 500, false);
        chain.fluidPort(NORTH).insert("Lava", 500, false);
        test.expect(Mixes.make(quench, chain, quench.heat()), "finish an upstream liquid product");
        chain.insert(new ItemStack("Kinetic_Plate_Iron"), false);
        chain.insert(new ItemStack("Ingredient_Fibre"), false);
        test.expect(!Mixes.make(funnel, chain, funnel.heat()) && chain.fluidPort(EAST).amount() == 500,
            "partial consumption cannot mix steam with condensate or spend the ingredients");
        test.expect(chain.fluidPort(EAST).extract("Steam", 250, false) == 250 && Mixes.make(funnel, chain, funnel.heat())
            && chain.fluidPort(EAST).amount() == 250 && WATER.equals(chain.fluidPort(EAST).fluid()),
            "a second recipe uses the remaining steam in place and replaces it with water");
    }

    /** Fill nine slots with distinct products before attempting a job with both kinds of output. */
    private void fullItemOutput(List<Mixes.Mix> recipes) {
        Basin basin = new Basin();
        for (var recipe : recipes) {
            if (!recipe.take().isEmpty() || !recipe.give().isEmpty()) {
                continue;
            }
            for (var item : recipe.ingredients()) {
                basin.insert(item.toItemStack(), false);
            }
            if (!Mixes.make(recipe, basin, recipe.heat()) || basin.contents().size() == Basin.SLOTS) {
                break;
            }
        }
        var input = basin.fluidPort(WEST);
        input.insert("Steam", 250, false);
        basin.insert(new ItemStack("Kinetic_Plate_Iron", 1), false);
        basin.insert(new ItemStack("Ingredient_Fibre", 1), false);
        var funnel = recipes.stream().filter(m -> m.recipe().getId().equals("Kinetic_Compacting_Funnel")).findFirst();
        if (test.expect(funnel.isPresent(), "the steam press can form funnels")) {
            test.expect(!Mixes.make(funnel.get(), basin, MachineRecipes.Heat.NONE)
                && input.amount() == 250 && basin.fluidPort(EAST).amount() == 0 && basin.contents().size() == Basin.SLOTS + 2,
                "no steam, plates or fibre are spent when the finished funnels cannot fit");
            var expected = basin.port(DOWN).outputsOnly().extract(100, stack -> true, true);
            var before = basin.inputs();
            var product = basin.port(DOWN).extract(100, stack -> true, false);
            test.expect(!ItemStack.isEmpty(product) && product.equals(expected) && before.equals(basin.inputs()),
                "a broad basin request always takes a finished stack before an ingredient");
            test.expect(Mixes.make(funnel.get(), basin, MachineRecipes.Heat.NONE) && input.amount() == 0
                && basin.fluidPort(EAST).amount() == 250 && WATER.equals(basin.fluidPort(EAST).fluid()),
                "freeing one slot releases the complete batch and the condensate");
        }
    }

    private boolean run(Mixes.Mix mix) {
        Basin basin = new Basin();
        for (var ingredient : mix.ingredients()) {
            if (basin.insert(ingredient.toItemStack(), false) != ingredient.getQuantity()) {
                return false;
            }
        }
        // Deliberately feed the first liquid through the second side.
        int index = 0;
        for (var liquid : mix.take()) {
            if (basin.fluidPort(index++ == 0 ? NORTH : WEST).insert(liquid.id(), liquid.amount(), false) != liquid.amount()) {
                return false;
            }
        }
        if (mix.heat() != MachineRecipes.Heat.NONE && Mixes.make(mix, basin, MachineRecipes.Heat.NONE)) {
            return false;
        }
        // Exercise every possible output here. RecipeYieldTests also forces misses.
        if (Mixes.find(List.of(mix), basin, mix.heat()) == null || !Mixes.make(mix, basin, mix.heat(), () -> 0L)
                || Mixes.make(mix, basin, mix.heat()) || basin.fluidPort(WEST).amount() + basin.fluidPort(NORTH).amount() != 0
                || basin.inputs().stream().anyMatch(stack -> !ItemStack.isEmpty(stack))) {
            return false;
        }
        index = 0;
        for (var liquid : mix.give()) {
            var port = basin.fluidPort(index++ == 0 ? EAST : SOUTH);
            if (port.amount() != liquid.amount() || !liquid.id().equals(port.fluid()) || port.canInsert()) {
                return false;
            }
        }
        for (var product : mix.made()) {
            var stack = basin.port(DOWN).extract(product.getQuantity(), s -> product.getItemId().equals(s.getItemId()), false);
            if (ItemStack.isEmpty(stack) || stack.getQuantity() != product.getQuantity()) {
                return false;
            }
        }
        return basin.contents().isEmpty();
    }

    private void start() {
        for (int i : new int[] {DOUGH, MASH, QUENCH}) {
            KineticSource.set(world, x + i, y + 3, z, 128);
        }
        for (int i : new int[] {DRY, DRAIN, FIRE}) {
            KineticSource.set(world, x + i + 1, y + 2, z, i == FIRE ? 64 : 128);
        }
        KineticSource.set(world, x, y, z - 1, -128);
        KineticSource.set(world, x + 9, y, z - 1, 0);
        test.expect(fluid(DOUGH, WEST).insert("Tar", 150, false) == 150,
            "reserve the facing input before pumping in a second liquid");
        var upper = Basins.at(world, x + 5, y + 1, z + 2);
        var lower = Basins.at(world, x + 6, y, z + 2);
        upper.fluidPort(WEST).insert("Lava", 500, false);
        upper.fluidPort(NORTH).insert(WATER, 500, false);
        lower.fluidPort(WEST).insert("Milk", 250, false);
        var quench = Mixes.of(new Mixer()).stream().filter(m -> m.recipe().getId().equals("Kinetic_Liquid_Mixing_Quench"))
            .findFirst().orElseThrow();
        test.expect(Mixes.make(quench, upper, quench.heat()), "quench in an upper basin with an automatic spout");
        for (var side : Direction.ALL) {
            var ports = FluidLookup.findAll(world, x + 5, y + 1, z + 2, side);
            test.expect(ports.size() == 4 && ports.stream().filter(FluidPort::canInsert).count() == 2
                && ports.stream().anyMatch(p -> "Steam".equals(p.fluid()) && p.amount() == 500),
                "all four reservoirs are accessible from " + side);
        }
        test.expect(fluid(0, EAST).insert(WATER, 1000, false) == 1000, "prime the dough line");
        test.expect(LeverInteraction.use(world, x + DRAIN, y, z + 1), "pause the wet press at its basin");
        hand();
        chain();
    }

    private void chain() {
        var mud = Mixes.of(new Mixer()).stream().filter(m -> "Kinetic_Liquid_Mixing_Mud".equals(m.recipe().getId()))
            .findFirst().orElseThrow();
        var drain = Mixes.compacting().stream().filter(m -> "Kinetic_Compacting_Drain_Mud".equals(m.recipe().getId()))
            .findFirst().orElseThrow();
        var basin = Basins.at(world, x + HAND, y, z);
        var list = new ItemStack(Handling.FILTER);
        var attribute = new ItemStack(Handling.ATTRIBUTE);
        var samples = HandlingFilter.read(list).sample(new ItemStack(MUD)).sample(new ItemStack(IRON));
        var deny = RoutingTools.write(list, samples.change(true));
        basin.insert(new ItemStack(MUD, 4), false);
        test.expect(Basins.filter(world, x + HAND, y, z, new ItemStack(LiquidMeasure.WATER))
            && Mixes.make(drain, basin, drain.heat()), "a native water bucket selects the liquid output of a press");
        test.expect(Basins.filter(world, x + HAND, y, z, deny) && !Basins.filter(world, x + HAND, y, z, list)
            && !Mixes.make(mud, saved(HAND), mud.heat()), "an incomplete card cannot replace a saved deny list");
        test.expect(Basins.filter(world, x + HAND, y, z, RoutingTools.write(list, samples))
            && Mixes.make(mud, saved(HAND), mud.heat()), "a saved allow list matches a recipe using both kinds of finished product");
        var nonStackable = RoutingTools.write(attribute, HandlingFilter.read(attribute).change(true));
        test.expect(Basins.filter(world, x + HAND, y, z, nonStackable) && !Mixes.make(mud, saved(HAND), mud.heat())
            && Basins.filter(world, x + HAND, y, z, attribute) && Mixes.make(mud, basin, mud.heat())
            && basin.fluidPort(EAST).amount() == 0 && count(HAND, MUD) == 4 && count(HAND, DIRT) == 0,
            "an attribute filter lets a later mixer use the press products without a return belt");
        Basins.filter(world, x + HAND, y, z, null);
        var upper = Basins.at(world, x + 12, y + 1, z + 2);
        upper.insert(new ItemStack(DIRT, 4), false);
        upper.fluidPort(WEST).insert(WATER, 1000, false);
        test.expect(upper.spout() == EAST && Mixes.make(mud, upper, mud.heat()), "an automatic spout selects a collecting funnel");
    }

    private void hand() {
        List<ItemStack> taken = new ArrayList<>();
        var full = new ItemStack(FluidContainers.WATER, 2);
        var empty = new ItemStack(FluidContainers.EMPTY, 1);
        var west = fluid(HAND, WEST);
        var north = fluid(HAND, NORTH);
        test.expect(Basins.use(world, x + HAND, y, z, full, taken) == 1 && west.amount() == 1000
            && taken.size() == 1 && FluidContainers.empty(taken.getFirst()), "one canister empties by hand");
        north.insert("Lava", 500, false);
        taken.clear();
        test.expect(Basins.use(world, x + HAND, y, z, full, taken) == 0 && taken.isEmpty()
            && north.amount() == 500 && west.amount() == 1000, "no partial transfers or fluid mixing by hand");
        test.expect(Basins.use(world, x + HAND, y, z, empty, taken) == 1 && west.amount() == 0
            && WATER.equals(FluidContainers.fluid(taken.getFirst())), "one full measure comes back out");
        west.insert("Lava", 500, false);
        taken.clear();
        test.expect(Basins.use(world, x + HAND, y, z, empty, taken) == 1 && west.amount() + north.amount() == 0
            && "Lava".equals(FluidContainers.fluid(taken.getFirst())), "a canister recovers a split measure");
        taken.clear();
        var sponge = new ItemStack("Kinetic_Basin_Sponge", 2);
        var hand = Basins.at(world, x + HAND, y, z);
        test.expect(Basins.use(world, x + HAND, y, z, sponge, taken) == 0 && taken.isEmpty(), "a dry basin keeps its sponge dry");
        west.insert(WATER, 500, false);
        north.insert("Lava", 500, false);
        var quench = Mixes.of(new Mixer()).stream().filter(m -> m.recipe().getId().endsWith("_Quench")).findFirst().orElseThrow();
        test.expect(Mixes.make(quench, hand, quench.heat()), "pour a product before wiping the basin");
        west.insert("Honey", 123, false);
        north.insert("Chocolate", 47, false);
        test.expect(Basins.use(world, x + HAND, y, z, sponge, taken) == 1 && taken.size() == 1
            && "Kinetic_Soaked_Sponge".equals(taken.getFirst().getItemId())
            && hand.fluidPorts(null).stream().allMatch(p -> p.amount() == 0), "one sponge clears feeds and finished liquids");
        taken.clear();
        Basins.use(world, x + HAND, y, z, null, taken);
        test.expect(taken.stream().anyMatch(i -> "Rock_Magma_Cooled".equals(i.getItemId())),
            "a sponge leaves the finished solid for collection");
    }

    private void load() {
        var upper = Basins.at(world, x + 5, y + 1, z + 2);
        var lower = Basins.at(world, x + 6, y, z + 2);
        test.expect(upper.fluidPort(EAST).amount() == 0 && lower.fluidPort(WEST).amount() == 250
            && lower.fluidPort(NORTH).amount() == 500 && lower.fluidPort(NORTH).fluid().equals("Steam"),
            "the spout passes liquid into the other feed of a basin one step down without a wrench");
        items(DOUGH).insert(new ItemStack(FLOUR, 1), false);
        test.expect(lines(DOUGH, 2, "mB Water"), "the mixer explains how much water is missing");
        items(DRY).insert(new ItemStack(IRON, 4), false);
        items(DRY).insert(new ItemStack("Soil_Sand", 4), false);
        Basins.filter(world, x + DRY, y, z, new ItemStack("Metal_Iron", 1));
        items(DRAIN).insert(new ItemStack(MUD, 8), false);
        items(FIRE).insert(new ItemStack(RAW, 4), false);
        items(MASH).insert(new ItemStack(CORN, 3), false);
        fluid(MASH, WEST).insert(WATER, 500, false);
        heat(MASH);
        fluid(QUENCH, WEST).insert("Lava", 500, false);
        fluid(QUENCH, NORTH).insert(WATER, 500, false);
        test.when(() -> KineticNetworks.of(world).dip(x + MASH, y + 2, z) == KineticNetworks.Dip.DOWN, 70, () -> {
            Burners.at(world, x + MASH, y - 1, z).burn(501);
            test.later(85, () -> {
                test.expect(count(MASH, CORN) == 3 && fluid(MASH, WEST).amount() == 500
                    && fluid(MASH, EAST).amount() == 0 && lines(MASH, 2, "needs heating"),
                    "losing heat mid-mix holds every ingredient");
                heat(MASH);
            });
        });
    }

    private void resume() {
        test.expect(lines(DRAIN, 2, "Paused by signal") && count(DRAIN, MUD) == 8
            && fluid(DRAIN, EAST).amount() == 0, "a signal on the basin prevents a press stroke");
        LeverInteraction.use(world, x + DRAIN, y, z + 1);
        test.expect(lines(FIRE, 2, "needs heating") && count(FIRE, RAW) == 4,
            "the press waits for heat before stamping raw bricks");
        heat(FIRE);
        test.when(() -> KineticNetworks.of(world).stroke(x + FIRE, y + 2, z) >= 0, 35, () -> {
            Burners.at(world, x + FIRE, y - 1, z).burn(501);
            test.later(80, () -> {
                test.expect(count(FIRE, RAW) == 4 && count(FIRE, CLAY) == 0 && lines(FIRE, 2, "needs heating"),
                    "a fire going out on the downstroke prevents a cold press from finishing bricks");
                heat(FIRE);
            });
        });
    }

    private void blocked() {
        test.expect(count(DRY, "Metal_Iron") == 1 && count(DRY, "Soil_Sand") == 4
            && count(DRY, "Kinetic_Plate_Iron") == 0, "the press selects the requested batch instead of flattening bars");
        test.expect("Metal_Iron".equals(saved(DRY).filter()), "the basin remembers its product filter");
        Basins.filter(world, x + DRY, y, z, null);
        var water = fluid(DRAIN, EAST);
        test.expect(water.amount() == 1000 && water.extract(WATER, 800, true) == 800
            && water.insert(WATER, 1, false) == 0 && count(DRAIN, MUD) == 4 && count(DRAIN, DIRT) == 4
            && lines(DRAIN, 2, "Pump out liquid"), "a full outlet holds the next batch intact");
        var copy = saved(DRAIN);
        test.expect(copy.fluidPort(EAST).extract(WATER, 500, false) == 500 && water.amount() == 1000
            && ((Basin) copy.clone()).fluidPort(EAST).amount() == 500, "saved and cloned liquid tanks are independent");
        var port = items(DRAIN);
        test.expect(port.outputsOnly().extract(8, s -> MUD.equals(s.getItemId()), true) == null
            && new ItemStack(MUD, 4).equals(port.extract(8, s -> MUD.equals(s.getItemId()), true))
            && count(DRAIN, MUD) == 4 && count(DRAIN, DIRT) == 4,
            "only a targeted recovery can see the four unused inputs beside the finished product");
        KineticSource.set(world, x + 9, y, z - 1, -128);
    }

    private void finish() {
        test.expect(Basins.at(world, x + 14, y, z + 2).inputs().stream()
                .filter(s -> MUD.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum() == 4,
            "the collecting funnel receives the whole batch from a basin one step up");
        test.expect(count(DOUGH, "Ingredient_Dough") == 1 && count(DOUGH, FLOUR) == 0
            && fluid(0, EAST).amount() + fluid(DOUGH, NORTH).amount() == 0
            && fluid(DOUGH, WEST).extract("Tar", 150, false) == 150, "a real pipe bypasses the occupied feed to deliver one bucket for dough");
        test.expect(count(DRY, "Rock_Sandstone") == 1 && count(DRY, "Soil_Sand") == 0, "clearing a filter resumes work");
        test.expect(count(FIRE, CLAY) == 4 && count(FIRE, RAW) == 0, "the heated press finishes its waiting batch");
        test.expect(count(MASH, CORN) == 0 && count(MASH, "Ingredient_Fibre") == 1
            && "Biofuel".equals(fluid(MASH, EAST).fluid()) && fluid(MASH, EAST).amount() == 250,
            "relighting a burner resumes the mash and yields fibre and biofuel");
        test.expect(count(QUENCH, "Rock_Magma_Cooled") == 1 && fluid(QUENCH, EAST).amount() == 500
            && "Steam".equals(fluid(QUENCH, EAST).fluid()) && lines(QUENCH, 0, "Steam"),
            "two liquid feeds yield steam and a block without any canisters");
        var dirt = items(DRAIN).extract(8, s -> DIRT.equals(s.getItemId()), false);
        test.expect(!ItemStack.isEmpty(dirt) && dirt.getQuantity() == 8 && count(DRAIN, MUD) == 0
            && fluid(11, WEST).amount() == 2000 && fluid(DRAIN, EAST).amount() == 0,
            "pumping both buckets away restarts the press and leaves eight dirt for a chute");
        for (int i : new int[] {DOUGH, DRY, DRAIN, MASH, QUENCH, FIRE, HAND}) {
            Basins.use(world, x + i, y, z, null, new ArrayList<>());
        }
    }

    private void heat(int i) {
        test.expect(Burners.use(world, x + i, y - 1, z, new ItemStack("Ingredient_Charcoal", 1)) == 1,
            "fuel the burner under basin " + i);
    }

    private Basin saved(int i) {
        var original = Basins.at(world, x + i, y, z);
        return Basin.CODEC.decode(Basin.CODEC.encode(original, new ExtraInfo()), new ExtraInfo());
    }

    private boolean lines(int i, int h, String text) {
        return Inspector.inspect(world, x + i, y + h, z).stream().anyMatch(line -> line.contains(text));
    }

    private int count(int i, String id) {
        return Basins.at(world, x + i, y, z).contents().stream()
            .filter(item -> id.equals(item.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private ItemPort items(int i) {
        return ItemLookup.find(world, x + i, y, z, SOUTH);
    }

    private FluidPort fluid(int i, Direction side) {
        return FluidLookup.find(world, x + i, y, z, side);
    }
}
