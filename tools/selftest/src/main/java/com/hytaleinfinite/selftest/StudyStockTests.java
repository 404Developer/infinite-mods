package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.augmentation.Implant.Part;
import com.hytaleinfinite.circuitry.augmentation.Lab;
import java.util.List;

import static com.hytaleinfinite.circuitry.augmentation.Implant.*;

/** The full run pays the original bills. The focused augments run also proves the alternate supplies in live orders. */
final class StudyStockTests {
    private StudyStockTests() {}

    static boolean alternatives() {
        return "augments".equals(System.getProperty("infinite.test")) && !Boolean.getBoolean("infinite.originalBills");
    }

    static void filters(SelfTest test, Lab arcane) {
        var lab = new Lab();
        var pipe = lab.port(Direction.NORTH);
        var feed = List.of("Plant_Crop_Wheat_Item", "Plant_Crop_Carrot_Item", "Plant_Seeds_Wheat", "Plant_Sapling_Oak",
            "Plant_Grass_Lush", "Plant_Fern", "Plant_Vine", "Plant_Fruit_Mango", "Ingredient_Fibre", "Food_Bread",
            "Circuitry_Soul_Bloom", "Plant_Hay_Bundle", "Ingredient_Hay", "Plant_Crop_Mushroom_Block", "Food_Pie_Apple");
        for (String id : feed) {
            var item = new ItemStack(id);
            test.expect(item.isValid() && pipe.insert(item, true) == 1 && lab.stock().isEmpty() && !arcane.acceptsStock(item),
                "only the fitting rig accepts Feeder stock · " + id);
        }
        for (String id : List.of("Circuitry_Hazard_Casing", "Circuitry_Marine_Casing", "Circuitry_Graphite_Casing",
                "Circuitry_Jade_Casing", "Circuitry_Violet_Casing", "Circuitry_Ingot_Spring_Steel", "Circuitry_Servo_Motor",
                "Circuitry_Battery_Cell", "Circuitry_Power_Switch", "Ingredient_Bar_Iron", "Ingredient_Bar_Copper",
                "Circuitry_Raw_Resin", "Circuitry_Phase_Anchor", "Ingredient_Crystal_Yellow", "Ingredient_Life_Essence_Concentrated")) {
            var item = new ItemStack(id);
            test.expect(item.isValid() && lab.acceptsStock(item) && !arcane.acceptsStock(item),
                "mechanical or quantum supplies stay out of arcane research · " + id);
        }
        for (String id : List.of("Rock_Gold_Brick", "Circuitry_Rose_Gold_Block", "Rock_Crystal_Blue_Block",
                "Rock_Gem_Diamond", "Ingredient_Void_Essence", "Ingredient_Feathers_Dark", "Ingredient_Lightning_Essence",
                "Circuitry_Field_Detector", "Tool_Spyglass", "Circuitry_Exotic_Matter", "Rock_Basalt_Brick")) {
            var item = new ItemStack(id);
            test.expect(item.isValid() && lab.acceptsStock(item) && arcane.acceptsStock(item),
                "both kinds of shared library accept arcane stock · " + id);
        }
        var named = new ItemStack("Food_Bread").withMetadata("Owner", Codec.STRING, "Saved");
        test.expect(pipe.insert(named, false) == 0 && !lab.acceptsStock(new ItemStack("Ingredient_Life_Essence"))
                && !lab.acceptsStock(new ItemStack("Plant_Crop_Wheat_Block")) && !lab.acceptsStock(new ItemStack("Rock_Stone"))
                && !lab.acceptsStock(new ItemStack("Plant_Crop_Mana1_Block")) && !lab.acceptsStock(new ItemStack("Plant_Seeds_Test_Tree"))
                && !lab.acceptsStock(new ItemStack("Circuitry_Unholy_Intelligence").withMetadata("Keep", Codec.STRING, "label"))
                && !lab.acceptsStock(new ItemStack("Food_Invalid")) && lab.stock().isEmpty(),
            "research excludes named, unfinished, unknown, weaker and unrelated supplies");
        var seed = new ItemStack("Plant_Seeds_Wheat", 4);
        test.expect(pipe.insert(seed, false) == 4 && seed.equals(Lab.CODEC.decode(Lab.CODEC.encode(lab, new ExtraInfo()),
                new ExtraInfo()).clone().stock().getItemStack((short) 0)), "alternate supplies survive a Lab save and clone");
    }

    static List<Part> bill(Implant design, boolean research) {
        var base = research ? design.research : design.fitting;
        if (!alternatives()) return base;
        // Put the shared option in the station first. Only one of the nine can go to general steel.
        if (design == SHELL && research) return List.of(new Part("Circuitry_Ingot_Spring_Steel", 9),
            new Part("Circuitry_Ingot_Steel", 15));
        if (design == FEED) return research
            ? List.of(new Part("Circuitry_Logic_Board", 16), new Part("Plant_Crop_Carrot_Item", 24),
                new Part("Plant_Grass_Lush", 27), new Part("Plant_Fruit_Mango", 12), new Part("Food_Bread", 1),
                new Part("Ingredient_Life_Essence_Concentrated", 64))
            : List.of(new Part("Plant_Seeds_Wheat", 2), new Part("Plant_Sapling_Oak", 1), new Part("Circuitry_Soul_Bloom", 1));
        if (design == FORTUNE && research) return List.of(new Part("Circuitry_Ingot_Electrum", 64),
            new Part("Rock_Crystal_Blue_Block", 32), new Part("Rock_Gold_Brick", 18), new Part("Circuitry_Rose_Gold_Block", 6));
        return base.stream().map(part -> new Part(supply(design, part.item()), part.quantity())).toList();
    }

    private static String supply(Implant design, String item) {
        return switch (item) {
            case "Circuitry_Ingot_Steel" -> "Circuitry_Ingot_Spring_Steel";
            case "Circuitry_Ingot_Carbide" -> "Circuitry_Ingot_Spring_Steel";
            case "Circuitry_Induction_Motor" -> "Circuitry_Servo_Motor";
            case "Circuitry_Dust_Iron" -> "Ingredient_Bar_Iron";
            case "Circuitry_Crystal_Prisma" -> switch (design) {
                case GILLS -> "Ingredient_Crystal_Cyan";
                case FORTUNE -> "Ingredient_Crystal_Blue";
                default -> "Rock_Gem_Diamond";
            };
            case "Circuitry_Power_Pack" -> "Circuitry_Battery_Cell";
            case "Circuitry_Dust_Copper" -> "Ingredient_Bar_Copper";
            case "Circuitry_Dust_Gold" -> "Ingredient_Bar_Gold";
            case "Circuitry_Processor" -> "Circuitry_Logic_Board";
            case "Circuitry_Plastic" -> "Circuitry_Raw_Resin";
            case "Circuitry_Quantum_Core" -> "Circuitry_Phase_Anchor";
            case "Circuitry_Logic_Array" -> design == SIGHT ? "Circuitry_Field_Detector" : "Circuitry_Power_Switch";
            case "Circuitry_Ingot_Starsteel" -> design == BOOST || design == PRECISE ? "Circuitry_Ingot_Silvered_Adamantite" : item;
            case "Circuitry_Prism_Wafer" -> design == IMMORTAL ? "Circuitry_Prism_Dust_Block" : "Circuitry_Prism_Dust";
            case "Circuitry_Phase_Crystal" -> design == IMPACT ? "Circuitry_Exotic_Matter" : "Ingredient_Voidheart";
            case "Circuitry_Carbon_Sheet" -> "Circuitry_Carbon_Lattice";
            case "Circuitry_Echo_Shard" -> "Ingredient_Void_Essence";
            case "Circuitry_Prism_Dust" -> "Ingredient_Crystal_Yellow";
            case "Circuitry_Prospector" -> "Tool_Spyglass";
            case "Circuitry_Carbon_Lattice" -> "Rock_Basalt_Brick";
            case "Circuitry_Ingot_Silvered_Adamantite" -> "Circuitry_Ingot_Carbide";
            case "Circuitry_Drone_Rotor" -> "Ingredient_Lightning_Essence";
            case "Circuitry_Carbon_Fibre" -> design == GRAVITY ? "Ingredient_Feathers_Dark" : item;
            default -> item;
        };
    }
}
