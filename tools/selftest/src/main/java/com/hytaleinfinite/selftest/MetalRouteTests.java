package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.List;

/** No scraps disappear, and refining one bar into small pieces never creates a second bar. */
final class MetalRouteTests {
    static final List<String> METALS = List.of("Adamantite", "Cobalt", "Copper", "Gold", "Iron", "Mithril",
        "Onyxium", "Prisma", "Silver", "Thorium");

    static final List<String> ALLOYS = List.of("Steel", "Spring_Steel", "Tool_Steel", "Carbide", "Cerametal",
        "Arc_Alloy", "Electrum", "Mirror_Alloy", "Rose_Gold", "Silvered_Adamantite", "Starsteel");

    private MetalRouteTests() {}

    static void verify(SelfTest test) {
        for (String metal : METALS) {
            String small = "Circuitry_Dust_Small_" + metal;
            String dust = "Circuitry_Dust_" + metal;
            String gem = "Circuitry_Crystal_" + metal;
            String chip = "Circuitry_Nugget_" + metal;
            String bar = "Ingredient_Bar_" + metal;
            String bits = "Circuitry_Concentrate_Small_" + metal;
            String full = "Circuitry_Concentrate_" + metal;
            test.expect(process("Furnace", gem, bar, 10), metal + " one crystal smelts directly to one bar");
            test.expect(process("Furnace", small, chip, 2.5f), metal + " one fine dust smelts to a nugget");
            test.expect(process("Circuitry_Pulverizer", chip, small, 2.5f)
                    && process("Circuitry_Grinder", chip, small, 1.5f),
                metal + " recovers a single nugget through either milling machine");
            test.expect(hand(chip, 9, bar, 1) && hand(bar, 1, chip, 9),
                metal + " Workbench splits and reforms a bar in exact ninths");
            test.expect(hand(small, 9, dust, 1) && hand(bits, 9, full, 1)
                    && hand(dust, 1, small, 9) && hand(full, 1, bits, 9),
                metal + " Workbench packs and splits dust and concentrate without machines");
        }
    }

    static void recovery(SelfTest test) {
        test.expect(MachineRecipes.of("Circuitry_Reaction").stream().anyMatch(r -> r.getTimeSeconds() == 20
                && r.getOutputs().length == 1 && "Circuitry_Unholy_Intelligence".equals(r.getOutputs()[0].getItemId())),
            "a long Centrifuge bath can make Unholy Intelligence");
        for (String alloy : ALLOYS) {
            String bar = "Circuitry_Ingot_" + alloy;
            String dust = "Circuitry_Dust_" + alloy;
            test.expect(process("Circuitry_Grinder", bar, dust, 1.5f)
                    && process("Circuitry_Powdering", bar, dust, 2.5f)
                    && process("Furnace", dust, bar, 10),
                alloy + " can be powdered and recast intact by both mills");
        }
        test.expect(process("Circuitry_Pulverizer", "Tool_Pickaxe_Iron", "Circuitry_Dust_Iron", 2.5f)
                && process("Circuitry_Grinder", "Armor_Mithril_Chest", "Circuitry_Dust_Mithril", 3f)
                && process("Circuitry_Pulverizer", "Rail", "Circuitry_Dust_Small_Iron", 2.5f),
            "reclaim full dust from equipment and a fine fraction from a rail");
        test.expect(process("Circuitry_Pulverizer", "Weapon_Mace_Onyxium", "Soil_Gravel", 2.5f)
                && MachineRecipes.find("Circuitry_Grinder", new ItemStack("Weapon_Mace_Onyxium")) == null,
            "the rock mace cannot bootstrap Onyxium Dust");
        test.expect(process("Circuitry_Pulverizer", "Container_Bucket", "Circuitry_Dust_Iron", 2.5f)
                && MachineRecipes.find("Circuitry_Pulverizer", new ItemStack("*Container_Bucket_State_Filled_Water")) == null,
            "only empty buckets qualify as scrap");
        test.expect(process("Circuitry_Pulverizer", "Armor_Leather_Medium_Legs", "Circuitry_Biomass", 2.5f)
                && process("Circuitry_Pulverizer", "Rock_Sandstone_Red_Brick_Stairs", "Soil_Sand_Red", 2.5f),
            "recover leather and shaped masonry");
        for (var source : List.of("Deco_Bone_Full", "Cloth_Block_Wool_Red", "Rock_Crystal_Blue_Block", "Rock_Crystal_Red_Block")) {
            var fine = MachineRecipes.find("Circuitry_Grinder", new ItemStack(source));
            var basic = MachineRecipes.find("Circuitry_Pulverizer", new ItemStack(source));
            test.expect(fine != null && basic != null && fine.getOutputs().length == 1 && basic.getOutputs().length == 1
                    && fine.getOutputs()[0].getQuantity() > basic.getOutputs()[0].getQuantity(),
                "the Grinder recovers more from " + source);
        }
    }

    private static boolean hand(String from, int n, String to, int amount) {
        return MachineRecipes.crafted("Workbench").stream().anyMatch(r -> r.getInput() != null
            && r.getInput().length == 1 && from.equals(r.getInput()[0].getItemId()) && r.getInput()[0].getQuantity() == n
            && r.getOutputs().length == 1 && to.equals(r.getOutputs()[0].getItemId())
            && r.getOutputs()[0].getQuantity() == amount);
    }

    private static boolean process(String bench, String from, String to, float seconds) {
        var job = MachineRecipes.find(bench, new ItemStack(from));
        return job != null && job.getTimeSeconds() == seconds && job.getInput().length == 1
            && job.getInput()[0].getQuantity() == 1 && job.getOutputs().length == 1
            && job.getOutputs()[0].getQuantity() == 1 && to.equals(job.getOutputs()[0].getItemId());
    }
}
