package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import java.util.Arrays;
import java.util.List;

/** Check the bill independently before ProductionMatrixTests pays for one of every machine job. */
final class WorkshopBatchTests {
    private WorkshopBatchTests() {}

    static final List<String> CASINGS = List.of("Enamel", "Graphite", "Hazard", "Jade", "Marine", "Violet")
        .stream().map(name -> "Circuitry_" + name + "_Casing").toList();

    static final String STEEL = "Circuitry_Steel_Bars";
    static final List<String> BARS = List.of("Circuitry_Ingot_Steel", "Circuitry_Ingot_Spring_Steel");

    private static void steels(SelfTest test) {
        var plain = new ItemStack(BARS.getFirst());
        var spring = new ItemStack(BARS.getLast());
        var other = new ItemStack("Circuitry_Ingot_Tool_Steel");
        var cobalt = new ItemStack("Ingredient_Bar_Cobalt");
        var copper = new ItemStack("Ingredient_Bar_Copper");
        var plastic = new ItemStack("Circuitry_Plastic");
        expect(test, "Dealloying", "Circuitry_Dust_Steel", 1, 2.5f, spring.getItemId());
        expect(test, "Grading", "Circuitry_Dust_Steel", 1, 1.5f, spring.getItemId());
        var hand = MachineRecipes.crafted("Workbench");
        var assembly = MachineRecipes.of("Circuitry_Assembler");
        var handles = hand.stream().filter(r -> "Infinite_Wrench".equals(r.getPrimaryOutput().getItemId())).toList();
        var panels = assembly.stream().filter(r -> MachineRecipes.ingredients(r).size() == 4 && "Circuitry_Hazard_Casing".equals(r.getPrimaryOutput().getItemId())).toList();
        for (var left : List.of(plain, spring)) for (var right : List.of(plain, spring)) {
            test.expect(handles.stream().anyMatch(r -> Arrays.equals(new int[]{1, 1, 2},
                    MachineRecipes.take(MachineRecipes.ingredients(r), List.of(left, cobalt, right.withQuantity(2))))),
                "make a wrench with " + left.getItemId() + " and " + right.getItemId());
            test.expect(panels.stream().anyMatch(r -> Arrays.equals(new int[]{1, 1, 1, 1},
                    MachineRecipes.take(MachineRecipes.ingredients(r), List.of(plastic, right, copper, left)))),
                "form eight Hazard casings with " + left.getItemId() + " and " + right.getItemId());
        }
        test.expect(handles.stream().noneMatch(r -> MachineRecipes.take(MachineRecipes.ingredients(r),
                List.of(other, plain.withQuantity(2), cobalt)) != null) && panels.stream().noneMatch(r ->
                MachineRecipes.take(MachineRecipes.ingredients(r), List.of(copper, spring, other, plastic)) != null),
            "Tool Steel does not count as a general Steel bar");
        test.expect(handles.stream().noneMatch(r -> MachineRecipes.take(MachineRecipes.ingredients(r),
                List.of(spring, plain, cobalt)) != null), "two bars cannot pay the three-steel wrench bill");
        test.expect(hand.stream().anyMatch(r -> "Circuitry_Steel_Block".equals(r.getPrimaryOutput().getItemId())
                && Arrays.equals(new int[]{4, 5}, MachineRecipes.take(MachineRecipes.ingredients(r),
                    List.of(plain.withQuantity(4), spring.withQuantity(5))))),
            "compact nine mixed bars into one ordinary Steel Block");
        test.expect(hand.stream().noneMatch(r -> "Circuitry_Spring_Steel_Block".equals(r.getPrimaryOutput().getItemId())
                && MachineRecipes.take(MachineRecipes.ingredients(r), List.of(plain.withQuantity(9))) != null),
            "ordinary bars cannot be upgraded by a Spring Steel recipe");
        test.expect("Steel or Spring Steel".equals(I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE,
                "server.resourceType.Circuitry_Steel_Bars.name")), "the Steel choice has a visible name");
    }

    private static void casings(SelfTest test) {
        var recipes = MachineRecipes.of("Circuitry_Assembler").stream()
            .filter(r -> "Circuitry_Reactor_Wall".equals(r.getPrimaryOutput().getItemId())
                && r.getPrimaryOutput().getQuantity() == 3 && r.getTimeSeconds() == 2.4f).toList();
        var steel = new ItemStack("Circuitry_Ingot_Steel");
        var cobalt = new ItemStack("Ingredient_Bar_Cobalt");
        for (var left : CASINGS) for (var right : CASINGS) {
            var supply = List.of(new ItemStack(left), steel, new ItemStack(right), cobalt);
            test.expect(recipes.stream().anyMatch(r ->
                    Arrays.equals(new int[]{1, 1, 1, 1}, MachineRecipes.take(MachineRecipes.ingredients(r), supply))),
                "wall work can use both " + left + " and " + right);
        }
        for (String other : List.of("Circuitry_Jade_Slab", "Circuitry_Enamel_Girder", "Circuitry_Reactor_Wall")) {
            var wrong = List.of(new ItemStack(CASINGS.getFirst()), steel, new ItemStack(other), cobalt);
            test.expect(recipes.stream().noneMatch(r -> MachineRecipes.take(MachineRecipes.ingredients(r), wrong) != null),
                "a wall requires a second whole casing instead of " + other);
        }
        var labels = I18nModule.get();
        test.expect("Any Circuitry Casing".equals(labels.getMessage(I18nModule.DEFAULT_LANGUAGE,
                "server.resourceType.Circuitry_Casing.name"))
                && "Any Sand".equals(labels.getMessage(I18nModule.DEFAULT_LANGUAGE, "server.resourceType.Sands.name")),
            "the factory casing group and native sand group each have names");
        expect(test, "Workbench", "Circuitry_Reactor_Wall", 4, 0,
            "Circuitry_Casing:4", STEEL + ":4", "Ingredient_Bar_Cobalt");
        expect(test, "Workbench", "Circuitry_Core_Silicon", 1, 0, "Circuitry_Casing:8", "Circuitry_Exotic_Matter");
    }

    private static void wildMaterials(SelfTest test) {
        var foods = new java.util.HashSet<String>();
        var prices = new java.util.ArrayList<String>();
        for (var station : List.of("Pulverizer", "Powdering", "Grinder", "Grading")) {
            for (var recipe : MachineRecipes.of("Circuitry_" + station)) {
                if (!recipe.getId().startsWith("Circuitry_") || !"Circuitry_Biomass".equals(recipe.getPrimaryOutput().getItemId())) continue;
                String id = recipe.getInput()[0].getItemId();
                if (recipe.getTimeSeconds() != (station.startsWith("Gr") ? 3f : 2.5f)) prices.add(recipe.getId());
                if (id != null && (id.startsWith("Plant_") || id.startsWith("Food_"))) foods.add(id);
            }
        }
        test.expect(prices.isEmpty(), "biomass milling takes 2.5 s or 3 s on all programs, wrong durations " + prices.size());
        test.expect(foods.size() == 357, "fourteen crops, Duckweed and 342 additional plant and food inputs are registered");
        for (var id : foods) {
            var tower = new CompactGenerator();
            var port = tower.port(null);
            var food = new ItemStack(id);
            int seconds = id.equals("Plant_Hay_Bundle") ? 25 : 15;
            test.expect(food.isValid() && port.insert(food, true) == 1 && tower.fuel().isEmpty()
                    && port.insert(food, false) == 1 && tower.fuelLeft() == seconds && !port.canExtract(),
                id + " loads into the Bio Generator for " + seconds + " seconds");
        }
        for (var source : List.of("Plant_Seeds_Turnip", "Plant_Seeds_Carrot_Eternal", "Plant_Seeds_Sunflower",
                "Plant_Seeds_Health2", "Plant_Crop_Stamina2", "Plant_Crop_Mana1", "Plant_Crop_Health3",
                "Plant_Seeds_Mushroom", "Plant_Seeds_Apple", "Plant_Sapling_Oak",
                "Plant_Grass_Lush", "Plant_Fruit_Apple", "Plant_Crop_Mushroom_Cap_Red",
                "Plant_Crop_Mushroom_Block_Yellow_Trunk", "Plant_Seaweed_Grass", "Plant_Moss_Rug_Green",
                "Plant_Roots_Cave", "Plant_Vine_Hanging", "Plant_Fern", "Plant_Reeds_Water",
                "Food_Bread", "Food_Fish_Raw", "Food_Pie_Meat", "Food_Salad_Berry")) {
            expect(test, "Pulverizer", "Circuitry_Biomass", 1, 2.5f, source);
            expect(test, "Grinder", "Circuitry_Biomass", 1, 3, source);
            test.expect(CompactGenerator.burnTime(new ItemStack(source)) == 15, source + " gives 15 seconds in a Bio Generator");
        }
        for (var source : List.of("Ingredient_Salt", "Ingredient_Fishbone", "Rock_Stone")) {
            test.expect(CompactGenerator.burnTime(new ItemStack(source)) == 0, source + " is not raw biofuel");
        }
        for (boolean fine : List.of(false, true)) {
            String base = fine ? "Grinder" : "Pulverizer", alt = fine ? "Grading" : "Powdering";
            float t = fine ? 1.5f : 2.5f;
            expect(test, base, "Ingredient_Flour", 1, fine ? 3 : t, "Plant_Crop_Wheat_Item:5");
            expect(test, alt, "Circuitry_Biomass", 1, fine ? 3 : t, "Plant_Crop_Wheat_Item");
            expect(test, base, "Circuitry_Prism_Dust", 1, t, "Ingredient_Crystal_Blue");
            expect(test, alt, "Plant_Petals_Blue", 1, fine ? 3 : t, "Ingredient_Crystal_Blue");
            expect(test, base, "Circuitry_Prism_Dust", 1, t, "Ingredient_Crystal_White");
            expect(test, alt, "Ingredient_Crystal_White", fine ? 3 : 2, t, "Rock_Quartzite_Stalactite_Small");
            expect(test, alt, "Circuitry_Quartz_Dust", 1, t, "Ingredient_Crystal_White");
            expect(test, base, "Plant_Petals_Green", 6, fine ? 3 : t, "Plant_Flower_Water_Duckweed");
            expect(test, alt, "Circuitry_Biomass", 1, fine ? 3 : t, "Plant_Flower_Water_Duckweed");
            expect(test, base, "Plant_Petals_Yellow", 6, fine ? 3 : t, "Plant_Flower_Tall_Yellow");
            expect(test, base, "Plant_Petals_Cyan", 6, fine ? 3 : t, "Plant_Flower_Tall_Cyan2");
            expect(test, base, "Plant_Petals_White", 6, fine ? 3 : t, "Plant_Flower_Bushy_Grey");
        }
        expect(test, "Powdering", "Circuitry_Biomass", 1, 2.5f, "Plant_Fruit_Spiral");
        expect(test, "Grinder", "Circuitry_Biomass", 1, 3, "Plant_Fruit_Spiral");
        for (var part : List.of("Logic_Board", "Control_Module", "Field_Detector", "Reactor_Monitor"))
            expect(test, "Pulverizer", "Ingredient_Crystal_Red", 1, 2.5f, "Circuitry_" + part);
        for (var part : List.of("Industrial_Switch", "Industrial_Door"))
            expect(test, "Pulverizer", "Circuitry_Dust_Iron", 1, 2.5f, "Circuitry_" + part);
        expect(test, "Pulverizer", "Circuitry_Dust_Small_Iron", 1, 2.5f, "Circuitry_Igniter");
    }

    private static void localMaterials(SelfTest test) {
        var flower = new ItemStack("Circuitry_Soul_Bloom");
        var burner = new CompactGenerator();
        test.expect(CompactGenerator.burnTime(flower) == 15 && burner.port(null).insert(flower, true) == 1
                && burner.fuelLeft() == 0 && burner.port(null).insert(flower, false) == 1 && burner.fuelLeft() == 15,
            "a Soul Bloom supplies fifteen seconds of fuel once");
        for (var machine : List.of("Pulverizer", "Grinder")) {
            float duration = machine.equals("Pulverizer") ? 2.5f : 3f;
            expect(test, machine, "Circuitry_Biomass", 1, duration, "Circuitry_Soul_Bloom");
            expect(test, machine, "Circuitry_Biomass", 16, duration, "Plant_Hay_Bundle");
            expect(test, machine, "Soil_Gravel", 1, duration, "Rock_Stone_Cobble_Mossy");
            for (var rock : List.of("Dawnstone", "Ledge", "Lime", "Marble", "Peach", "Runic", "Stone")) {
                expect(test, machine, "Soil_Gravel", 1, duration, "Rock_" + rock + "_Cobble");
            }
            var alternate = machine.equals("Pulverizer") ? "Powdering" : "Grading";
            for (var rock : List.of("Aqua", "Basalt", "Calcite", "Chalk", "Magma_Cooled", "Quartzite",
                    "Shale", "Slate", "Volcanic")) {
                expect(test, alternate, "Soil_Gravel", 1, duration, "Rock_" + rock + "_Cobble");
            }
            expect(test, machine, "Ingredient_Fibre", machine.equals("Pulverizer") ? 3 : 4, duration == 3 ? 1.5f : duration,
                "Cloth_Block_Wool_Pink_Light");
        }
        expect(test, "Pulverizer", "Ingredient_Fibre", 2, 2.5f, "Cloth_Block_Wool_Pink_Light_Half");
        for (var finish : List.of("Enamel", "Jade", "Hazard", "Graphite", "Marine", "Violet")) {
            expect(test, "Workbench", "Circuitry_" + finish + "_Stairs", 4, 0, "Circuitry_" + finish + "_Casing:6");
        }
        for (var chain : List.of("Deco_Iron_Chain_Small", "Deco_Iron_Chains", "Deco_Iron_Chains_Vertical")) {
            expect(test, "Workbench", "Circuitry_Hanging_Light", 1, 0, "Circuitry_Industrial_Light", chain);
        }
        for (int fruit = 0; fruit <= 3; fruit++) {
            var bill = new java.util.ArrayList<>(List.of("Circuitry_Raw_Resin:3", "Infinite_Canister"));
            for (int count : List.of(fruit, 3 - fruit)) {
                if (count == 0) continue;
                String id = count == fruit ? "Plant_Fruit_Poison" : "Plant_Crop_Mushroom_Cap_Poison";
                bill.add(count == 1 ? id : id + ":" + count);
            }
            expect(test, "Workbench", "Circuitry_Weed_Killer", 1, 0, bill.toArray(String[]::new));
        }
        expect(test, "Workbench", "Circuitry_Soul_Bloom", 1, 0, "Plant_Flower_Orchid_Poisoned:3", "Plant_Flower_Common_Red:2");
        expect(test, "Workbench", "Circuitry_Soul_Bloom", 1, 0, "Plant_Flower_Orchid_Poisoned:5");
        expect(test, "Workbench", "Circuitry_Orchid_Bundle", 1, 0, "Plant_Flower_Orchid_Poisoned:3");
        expect(test, "Workbench", "Circuitry_Soul_Bloom", 1, 0, "Circuitry_Orchid_Bundle", "Flowers:2");
        expect(test, "Assembler", "Circuitry_Soul_Bloom", 1, 2.4f, "Plant_Flower_Orchid_Poisoned:3", "Flowers:2");
        expect(test, "Pulverizer", "Circuitry_Dust_Small_Gold", 1, 2.5f, "Rock_Gold_Brick_Pillar_Middle");
        for (var gear : List.of("Armor_Onyxium_Chest", "Armor_Onyxium_Head", "Armor_Onyxium_Hands", "Armor_Onyxium_Legs",
                "Tool_Pickaxe_Onyxium", "Tool_Hatchet_Onyxium", "Weapon_Sword_Onyxium")) {
            test.expect(MachineRecipes.of("Circuitry_Assembler").stream().anyMatch(r -> gear.equals(r.getPrimaryOutput().getItemId())
                    && r.getPrimaryOutput().getQuantity() == 1 && r.getTimeSeconds() == 4.8f
                    && Arrays.stream(r.getInput()).anyMatch(m -> "Ingredient_Bar_Onyxium".equals(m.getItemId())
                        && m.getQuantity() >= 6)), "an assembled source of " + gear + " for salvage");
            expect(test, "Pulverizer", "Circuitry_Dust_Onyxium", 1, 2.5f, gear);
            expect(test, "Grinder", "Circuitry_Dust_Onyxium", 1, 3, gear);
        }
        for (var board : List.of("Circuitry_Logic_Array", "Circuitry_Unholy_Intelligence")) {
            expect(test, "Workbench", "Circuitry_Soul_Crucible", 1, 0, "Circuitry_Rune_Crystal",
                "Circuitry_Ingot_Carbide:2", "Rock_Magma_Cooled:2", board, "Circuitry_Prism_Dust:3");
        }
        var hand = MachineRecipes.crafted("Workbench");
        for (var colour : List.of("Black", "White", "Gray", "Gray_Light", "Blue", "Blue_Light", "Cyan", "Cyan_Light",
                "Green", "Green_Light", "Orange", "Orange_Light", "Pink", "Pink_Light", "Purple", "Purple_Light",
                "Red", "Red_Light", "Yellow", "Yellow_Light")) {
            expect(test, "Workbench", "Circuitry_Specimen_Module", 1, 0, "Circuitry_Casing", "Cloth_Block_Wool_" + colour + ":2",
                "Tool_Pickaxe_Adamantite", "Circuitry_Plastic:5");
        }
        for (var product : List.of("Circuitry_Charge_Station", "Circuitry_Inventory_Module", "Circuitry_Reactor_Fuel_Port")) {
            boolean charger = product.equals("Circuitry_Charge_Station");
            for (var kind : List.of("Ancient", "Crude", "Desert", "Frozen_Castle", "Jungle", "Lumberjack", "Tavern",
                    "Temple_Dark", "Temple_Emerald", "Village", "Temple_Wind", "Feran")) {
                var name = "Furniture_" + kind + "_Chest_Small";
                var count = hand.stream().filter(r -> product.equals(r.getPrimaryOutput().getItemId())
                    && Arrays.stream(r.getInput()).anyMatch(m -> name.equals(m.getItemId())
                        && m.getQuantity() == (charger ? 3 : 2))).count();
                boolean wood = !List.of("Temple_Wind", "Feran").contains(kind);
                test.expect(count == (charger ? wood ? 2 : 0 : 1), product + " chest requirement for " + name);
            }
        }
        for (var part : List.of("Ancient", "Jungle", "Crude", "Temple_Dark")) {
            expect(test, "Workbench", "Circuitry_Wooden_Drawer", 1, 0, "Furniture_" + part + "_Chest_Small");
        }
        for (var part : List.of("Temple_Wind", "Christmas", "Feran")) {
            expect(test, "Workbench", "Circuitry_Lined_Drawer", 1, 0, "Furniture_" + part + "_Chest_Small");
        }
        for (var color : List.of("Pink_Light", "Gray", "Yellow", "Purple", "White")) {
            expect(test, "Workbench", "Ingredient_Bolt_Wool", 1, 0, "Cloth_Block_Wool_" + color);
        }
        expect(test, "Workbench", "Circuitry_Inventory_Module", 1, 0, "Circuitry_Servo_Motor",
            "Circuitry_Wooden_Drawer", "Circuitry_Lined_Drawer", "Circuitry_Logic_Board", "Circuitry_Carbon_Fibre:5");
        expect(test, "Workbench", "Circuitry_Reactor_Fuel_Port", 1, 0, "Circuitry_Item_Pipe:3",
            "Circuitry_Item_Filter", "Circuitry_Reactor_Wall", "Circuitry_Wooden_Drawer", "Circuitry_Lined_Drawer");
        expect(test, "Workbench", "Circuitry_Charge_Station", 1, 0, "Circuitry_Wooden_Drawer:3",
            "Circuitry_Cable:2", "Circuitry_Logic_Board", "Circuitry_Piston", STEEL + ":2");
        test.expect(hand.stream().noneMatch(r -> "Circuitry_Charge_Station".equals(r.getPrimaryOutput().getItemId())
                && Arrays.stream(r.getInput()).anyMatch(m -> "Circuitry_Lined_Drawer".equals(m.getItemId()))),
            "the timber recipe does not use a non-wooden drawer");
        for (var wire : List.of("Circuitry_Superconductor", "Circuitry_Ultimate_Cable")) {
            expect(test, "Workbench", "Circuitry_Prism_Matrix", 1, 0,
                "Rock_Crystal_Purple_Block", "Circuitry_Power_Pack:2", wire + ":4");
            expect(test, "Workbench", "Circuitry_Core_Prism", 1, 0, "Circuitry_Ingot_Starsteel:8", wire);
            for (var board : List.of("Circuitry_Logic_Array", "Circuitry_Unholy_Intelligence")) {
                expect(test, "Workbench", "Circuitry_Drone_Station", 1, 0, "Circuitry_Casing:3",
                    "Circuitry_Servo_Motor:2", wire, board, "Circuitry_Phase_Processor:2");
            }
        }
    }

    static void verify(SelfTest test) {
        localMaterials(test);
        casings(test);
        steels(test);
        wildMaterials(test);
        String wheat = "Circuitry_Packed_Wheat", resin = "Circuitry_Raw_Resin", silicon = "Circuitry_Raw_Silicon";
        String biomass = "Circuitry_Biomass", stalks = "Plant_Crop_Wheat_Item", fire = "Ingredient_Fire_Essence";
        String steel = STEEL, cobalt = "Ingredient_Bar_Cobalt", sheet = "Circuitry_Carbon_Sheet";
        String prism = "Circuitry_Prism_Dust", plastic = "Circuitry_Plastic";
        for (var fuel : List.of(wheat, resin, "Circuitry_Biomass_Block")) {
            int time = fuel.equals(wheat) ? 200 : fuel.equals(resin) ? 300 : 270;
            test.expect(CompactGenerator.burnTime(new ItemStack(fuel)) == time, fuel + " lasts " + time + " s in a Bio Generator");
        }
        for (var hide : List.of("Dark", "Heavy", "Light", "Medium", "Prismic", "Scaled", "Soft", "Storm")) {
            String leather = "Ingredient_Leather_" + hide;
            expect(test, "Workbench", "Circuitry_Airframe_Pulse", 1, 0, steel + ":3", leather,
                "Rock_Crystal_Red_Block", "Ingredient_Fire_Essence:2");
            expect(test, "Workbench", "Circuitry_Airframe_Pulse", 1, 0, steel + ":3", leather,
                "Circuitry_Power_Pack", "Ingredient_Powder_Boom:2");
        }
        for (boolean second : List.of(false, true)) {
            String wingBase = "Circuitry_Airframe_" + (second ? "Harness" : "Pulse");
            String wingResult = "Circuitry_Airframe_" + (second ? "Ion" : "Vector");
            for (String machine : List.of("Workbench", "Assembler")) {
                expect(test, machine, wingResult, 1, "Workbench".equals(machine) ? 0 : 2.4f, wingBase, "Glider_Scrap",
                    "Circuitry_Logic_Board:2", "Ingredient_Powder_Boom:5");
            }
            String base = "Circuitry_Airframe_" + (second ? "Vector" : "Pulse");
            String result = "Circuitry_Airframe_" + (second ? "Ion" : "Harness");
            expect(test, "Workbench", result, 1, 0, base, "Circuitry_Utility_Pack", "Circuitry_Portable_Tank:2",
                "Circuitry_Lift_Impeller:5");
        }
        expect(test, "Workbench", wheat, 1, 0, stalks + ":4");
        expect(test, "Workbench", stalks, 4, 0, wheat);
        expect(test, "Workbench", "Soil_Dirt", 2, 0, "Sands:2", biomass + ":2");
        expect(test, "Workbench", silicon, 3, 0, "Circuitry_Quartz_Dust:2", "Sands:2");
        for (String machine : List.of("Workbench", "Assembler")) {
            boolean bench = machine.equals("Workbench");
            expect(test, machine, "Circuitry_Catalyst_Bead", bench ? 8 : 32, bench ? 0 : 3,
                bench ? "Soil_Clay" : "Soil_Clay:2", bench ? "Sands:2" : "Sands", "Ingredient_Crystal_Red");
        }
        expect(test, "Workbench", "Circuitry_Pulverizer", 1, 0, "Circuitry_Copper_Block",
            "Circuitry_Servo_Motor", cobalt, "Ingredient_Bar_Iron:2");
        expect(test, "Workbench", "Circuitry_Centrifuge", 1, 0, "Circuitry_Servo_Motor:2", "Circuitry_Iron_Block:2",
            "Ingredient_Bar_Copper:2", "Infinite_Canister:3");
        expect(test, "Workbench", "Circuitry_Machine_Frame", 16, 0, "Deco_Iron_Bars:3", "Ingredient_Bar_Cobalt:2");
        expect(test, "Workbench", "Circuitry_Extender_Module", 1, 0,
            "Circuitry_Casing:4", "Circuitry_Core_Copper:4", "Circuitry_Ingot_Silvered_Adamantite");
        expect(test, "Reaction", "Circuitry_Plant_Resin", 1, 5, "Sands");
        expect(test, "Reaction", "Circuitry_Plant_Resin", 2, 2.5f, "Sands");
        for (String metal : List.of("Copper", "Iron", "Cobalt", "Gold")) {
            expect(test, "Furnace", "Ingredient_Bar_" + metal, 1, 10, "Circuitry_Dust_" + metal);
        }
        expect(test, "Furnace", "Ingredient_Bar_Silver", 1, 10, "Circuitry_Dust_Silver");
        expect(test, "Furnace", "Circuitry_Silicon", 1, 3, silicon);
        expect(test, "Furnace", plastic, 1, .5f, "Circuitry_Plant_Resin");
        String bottle = "Circuitry_Mob_Container", lead = "Circuitry_Power_Switch";
        expect(test, "Reaction", "Circuitry_Power_Pack", 8, 5, bottle);
        expect(test, "Reaction", "Circuitry_Unholy_Intelligence", 1, 20, bottle);
        expect(test, "Leaching", "Circuitry_Battery_Cell", 2, 2.5f, steel);
        for (String source : List.of("Circuitry_Quartz_Dust", "Circuitry_Prism_Dust")) {
            var bath = MachineRecipes.find("Circuitry_Leaching", new ItemStack(source));
            var data = bath == null ? null : bath.getPrimaryOutput().getMetadata();
            test.expect(data != null && data.isBoolean("CircuitryLiquidOnly") && data.getBoolean("CircuitryLiquidOnly").getValue()
                    && data.getDocument("CircuitryFluid").getNumber("Amount").intValue() == 1_000
                    && bath.getTimeSeconds() == 2.5f,
                "Selective can run a liquid-only pass from " + source + " in 2.5 seconds");
        }
        expect(test, "Assembler", "Circuitry_Ultimate_Cable", 4, 4.8f,
            lead, "Circuitry_Ingot_Electrum", bottle, "Circuitry_Ingot_Arc_Alloy");
        expect(test, "Assembler", "Circuitry_Core_Carbon", 1, 2.4f, bottle, "Circuitry_Ingot_Silvered_Adamantite:8");
        expect(test, "Centrifuge", "Circuitry_Dust_Small_Uranium", 1, 2.5f, "Ingredient_Crystal_Red");
        for (String material : List.of("Uranium_Ore", "Uranite_Crystal", "Raw_Uranium")) {
            boolean crystal = material.equals("Uranite_Crystal");
            boolean powder = material.equals("Raw_Uranium");
            String product = powder ? "Circuitry_Dust_Uranium" : "Circuitry_Raw_Uranium";
            expect(test, "Pulverizer", product, crystal ? 4 : 2, 2.5f, "Circuitry_" + material);
            String source = "Circuitry_" + material;
            var job = MachineRecipes.find("Circuitry_Grinder", new ItemStack(source));
            test.expect(job != null && job.getTimeSeconds() == 1.5f && job.getOutputs().length == 2
                    && product.equals(job.getOutputs()[0].getItemId())
                    && job.getOutputs()[0].getQuantity() == (crystal ? 5 : powder ? 2 : 3)
                    && secondary("Grinder", source, 1, "Circuitry_Dust_Small_Plutonium", 1),
                "grinding one " + material + " yields both fractions in 1.5 seconds");
        }
        expect(test, "Workbench", "Circuitry_Ingot_Carbide", 1, 0, cobalt + ":2", "Rock_Gem_Diamond:2");
        expect(test, "Workbench", "Circuitry_Ingot_Electrum", 1, 0, "Ingredient_Bar_Gold:2", "Ingredient_Crystal_Red:2");
        for (String machine : List.of("Pulverizer", "Grinder")) {
            boolean grinder = "Grinder".equals(machine);
            float duration = grinder ? 1.5f : 2.5f;
            float milling = grinder ? 3 : 2.5f;
            expect(test, machine, biomass, 16, milling, wheat);
            expect(test, machine, "Circuitry_Dust_Iron", 1, milling, "Container_Bucket");
            expect(test, machine, "Circuitry_Dust_Onyxium", 1, milling, "Tool_Pickaxe_Onyxium");
            expect(test, machine, "Rock_Quartzite_Stalactite_Small", 4, milling, "Rock_Quartzite_Stalactite_Large");
            expect(test, machine, "Plant_Petals_White", 1, milling, "Ingredient_Bone_Fragment");
            expect(test, machine, fire, grinder ? 4 : 3, duration, "Circuitry_Ember_Rod");
            expect(test, machine, "Circuitry_Exotic_Matter", grinder ? 12 : 8, duration, "Ingredient_Void_Essence");
            expect(test, machine, "Ingredient_Crystal_Yellow", grinder ? 4 : 3, duration, "Rock_Crystal_Yellow_Large");
            for (String quartz : List.of("Soil_Quartzite_Gravel_Half", "Rock_Quartzite_Stalactite_Small"))
                expect(test, machine, "Circuitry_Quartz_Dust", grinder ? 3 : 2, duration, quartz);
            expect(test, machine, "Rock_Gem_Diamond", 1, milling, "Furniture_Temple_Wind_Chest_Small");
            for (String suffix : List.of("", "_Purple", "_Sanddollar", "_Swirly", "_Urchin"))
                expect(test, machine, "Ingredient_Crystal_Green", 2, milling, "Deco_Coral_Shell" + suffix);
        }
        expect(test, "Grinder", "Circuitry_Exotic_Matter", 1, 1.5f, "Rock_Crystal_Void_Block");
        expect(test, "Grinder", "Ore_Onyxium", 2, 1.5f, "Rock_Gem_Voidstone");
        expect(test, "Assembler", "Circuitry_Ember_Rod", 1, 2.4f, fire + ":4");
        expect(test, "Assembler", "Circuitry_Ember_Charge", 4, 2.4f, "Ingredient_Powder_Boom", fire, "Ingredient_Charcoal:2");
        expect(test, "Workbench", "Circuitry_Igniter", 1, 0, steel, "Rubble_Stone", fire);
        expect(test, "Assembler", "Circuitry_Lift_Impeller", 2, 6, sheet + ":2", "Circuitry_Power_Pack", "Circuitry_Power_Switch");
        expect(test, "Assembler", "Circuitry_Battery_Cell", 2, 2.4f, plastic, prism + ":2", steel);
        expect(test, "Assembler", "Circuitry_Optic_Lens", 1, 3.6f, "Circuitry_Ingot_Carbide", "Circuitry_Carbon_Fibre",
            "Circuitry_Exotic_Matter:2");
        expect(test, "Assembler", "Circuitry_Power_Switch", 1, 3.6f, "Circuitry_Logic_Board", prism + ":2", "Ingredient_Bar_Silver");
        expect(test, "Assembler", "Weapon_Arrow_Crude", 16, 1.2f, "Rubble_Stone", "Ingredient_Stick:2", "Ingredient_Feathers_Light");
        expect(test, "Assembler", "Furniture_Bookshelf_Single", 1, 1.2f, "Wood_Planks", "Deco_Book_Pile_Small:3");
        expect(test, "Assembler", "Circuitry_Industrial_Light", 1, 2.4f, "Wood_Trunk", "Ingredient_Crystal_Yellow:3");
        expect(test, "Assembler", "Deco_Book_Pile_Small", 2, 2.4f, "Ingredient_Fibre:3", "Ingredient_Leather_Light");
        expect(test, "Centrifuge", "Circuitry_Exotic_Matter", 1, 10, "Ingredient_Crystal_Void");
        expect(test, "Foundry", "Circuitry_Ingot_Carbide", 1, 2.5f, cobalt, "Rock_Gem_Diamond");
        expect(test, "Foundry", "Circuitry_Ingot_Arc_Alloy", 1, 2.5f, cobalt, prism);
        expect(test, "Foundry", "Circuitry_Ingot_Spring_Steel", 1, 2.5f, resin, "Ingredient_Bar_Iron");
        expect(test, "Foundry", "Ingredient_Bar_Onyxium", 1, 2.5f, "Ingredient_Bar_Gold", "Ore_Onyxium");
        expect(test, "Reaction", resin, 1, 2.5f, wheat);
        expect(test, "Reaction", plastic, 1, 6, resin);
        expect(test, "Reaction", plastic, 2, 6, resin);
        for (var input : List.of("Circuitry_Bio_Briquette", "Circuitry_Biomass_Block")) {
            expect(test, "Leaching", resin, 1, 2.5f, input);
        }
        expect(test, "Leaching", "Circuitry_Crystal_Silver", 2, 5.6f, "Circuitry_Concentrate_Silver");
        for (var fuel : List.of("Uranium", "Plutonium")) {
            String material = "Uranium".equals(fuel) ? "Circuitry_Uranium_Gem" : "Circuitry_Dust_Plutonium";
            String product = "Circuitry_" + fuel + "_Pellet";
            expect(test, "Assembler", product, 2, 2.4f, material + ":2", plastic, cobalt);
            expect(test, "Assembler", product, 3, 2.4f, material + ":2", plastic, "Circuitry_Ingot_Carbide");
            expect(test, "Assembler", product, 4, 2.4f, material + ":2", plastic, "Circuitry_Ingot_Silvered_Adamantite");
        }
        for (String metal : MetalRouteTests.METALS) {
            String seam = "Circuitry_Seam_" + metal;
            float milling = metal.equals("Silver") ? 3.75f : 2.5f;
            expect(test, "Pulverizer", "Ore_" + metal, 2, milling, seam);
            var raw = MachineRecipes.find("Circuitry_Pulverizer", new ItemStack("Ore_" + metal));
            test.expect(raw != null && raw.getTimeSeconds() == milling, metal + " raw ore takes " + milling + " seconds");
            if (metal.equals("Silver")) {
                for (var rock : List.of("Basalt", "Sandstone", "Shale", "Slate", "Stone", "Volcanic")) {
                    expect(test, "Pulverizer", "Ore_Silver", 2, milling, "Ore_Silver_" + rock);
                }
            }
            var ground = MachineRecipes.find("Circuitry_Grinder", new ItemStack(seam));
            test.expect(ground != null && ground.getOutputs().length == 2 && ground.getTimeSeconds() == 1.5f
                    && ("Ore_" + metal).equals(ground.getOutputs()[0].getItemId()) && ground.getOutputs()[0].getQuantity() == 2
                    && ground.getOutputs()[1].getItemId().startsWith("Ore_") && ground.getOutputs()[1].getQuantity() == 1,
                metal + " seam separates its native ore and second metal");
        }
        expect(test, "Pulverizer", "Circuitry_Raw_Uranium", 2, 2.5f, "Circuitry_Seam_Uranium");
        test.expect(secondary("Grinder", "Circuitry_Seam_Uranium", 1, "Circuitry_Dust_Small_Plutonium", 1),
            "grinding intact uranium-bearing rock yields a fine plutonium fraction");
        for (String machine : List.of("Pulverizer", "Grinder")) {
            boolean grinder = machine.equals("Grinder");
            float seconds = grinder ? 1.5f : 2.5f;
            expect(test, machine, "Ingredient_Charcoal", grinder ? 3 : 2, seconds, "Circuitry_Seam_Charcoal");
            expect(test, machine, "Ingredient_Crystal_Red", grinder ? 12 : 8, seconds, "Circuitry_Seam_RedCrystal");
            expect(test, machine, "Ingredient_Crystal_Blue", grinder ? 8 : 6, seconds, "Circuitry_Seam_BlueCrystal");
            for (var gem : List.of("Emerald", "Diamond")) {
                expect(test, machine, "Rock_Gem_" + gem, grinder ? 2 : 1, seconds, "Circuitry_Seam_" + gem);
            }
        }
        for (var metal : List.of("Cobalt", "Silver")) {
            boolean cobaltOre = "Cobalt".equals(metal);
            String input = "Ore_" + metal;
            String bonus = cobaltOre ? "Circuitry_Concentrate_Small_Silver" : "Circuitry_Prism_Dust";
            String fines = cobaltOre ? "Circuitry_Dust_Small_Silver" : bonus;
            int count = cobaltOre ? 2 : 1;
            test.expect(secondary("Grading", input, 2, bonus, count)
                    && secondary("Grading", input + "_Shale", 1, cobaltOre ? "Ore_Silver" : bonus, 1),
                metal + " secondary ore and loose fragments from the selective Grinder");
            test.expect(secondary("Separating", "Circuitry_Concentrate_" + metal, 1, fines, count),
                metal + " dry Centrifuge in Selective mode returns secondary dust");
        }
    }

    private static boolean secondary(String station, String input, int slot, String item, int amount) {
        var recipe = MachineRecipes.find("Circuitry_" + station, new ItemStack(input));
        return recipe != null && recipe.getOutputs().length == slot + 1 && item.equals(recipe.getOutputs()[slot].getItemId())
            && recipe.getOutputs()[slot].getQuantity() == amount;
    }

    private static void expect(SelfTest test, String station, String result, int count, float seconds, String... materials) {
        var jobs = station.equals("Workbench") ? MachineRecipes.crafted(station)
            : MachineRecipes.of(station.equals("Furnace") ? station : "Circuitry_" + station);
        var bill = Arrays.stream(materials).sorted().toList();
        test.expect(jobs.stream().anyMatch(r -> r.getOutputs().length == 1 && result.equals(r.getOutputs()[0].getItemId())
            && count == r.getOutputs()[0].getQuantity() && (seconds == 0 || seconds == r.getTimeSeconds())
            && bill.equals(MachineRecipes.ingredients(r).stream().map(q ->
                (q.getItemId() == null ? q.getResourceTypeId() : q.getItemId()) + (q.getQuantity() > 1 ? ":" + q.getQuantity() : "")
            ).sorted().toList())), station + " takes " + bill + " for " + count + " " + result);
    }
}
