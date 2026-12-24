package com.hytaleinfinite.circuitry.forge;

import java.util.ArrayList;
import java.util.List;

/** A three-slot charge. The water dose and step counts describe the induction route. */
public record ForgeRecipe(String id, List<Ingredient> inputs, String product, int count, int energy, int water) {
    static final int STEP_COST = 1024;
    public static final List<ForgeRecipe> ALL = recipes();

    public record Ingredient(String item, int count) {}

    public ForgeRecipe {
        inputs = List.copyOf(inputs);
        if (inputs.size() != 3 || inputs.stream().anyMatch(i -> i.count() <= 0) || count <= 0
                || energy <= 0 || energy % STEP_COST != 0 || water <= 0) {
            throw new IllegalArgumentException("Invalid forge recipe " + id);
        }
    }

    public String ingredient(int slot) { return inputs.get(slot).item(); }
    public int quantity(int slot) { return inputs.get(slot).count(); }
    /** A focused beam can seal small precision charges in a single short pulse.
     * Induction keeps its existing heat, payment and saved step count. */
    public int opticalCost() {
        return switch (id) {
            case "Silicon_Wafer", "Phase_Processor", "Board_Phase", "Uranium_Gem", "Uranium_Gem_Raw" -> 5 * STEP_COST;
            default -> energy;
        };
    }

    public int heatingSteps() { return energy / STEP_COST; }
    public int coolingSteps() { return 10 + water / 25; }
    public int steps() { return heatingSteps() + coolingSteps(); }

    private static Ingredient take(String part, int count) {
        return new Ingredient("Circuitry_" + part, count);
    }

    private static ForgeRecipe make(String part, int count, int heating, int water, Ingredient... inputs) {
        return new ForgeRecipe(part, List.of(inputs), "Circuitry_" + part, count, heating * STEP_COST, water);
    }

    private static List<ForgeRecipe> recipes() {
        var list = new ArrayList<ForgeRecipe>();
        list.add(make("Silicon_Wafer", 1, 20, 125,
            take("Carbon_Fibre", 1), take("Silicon", 1), take("Silicon", 1)));
        list.add(make("Phase_Processor", 1, 30, 250,
            take("Processor", 1), take("Silicon_Wafer", 1), take("Silicon_Wafer", 1)));
        list.add(make("Ingot_Cerametal", 2, 200, 500,
            take("Ingot_Silvered_Adamantite", 1), take("Carbon_Lattice", 1), take("Ingot_Carbide", 1)));
        list.add(make("Ingot_Starsteel", 2, 240, 1000,
            take("Ingot_Cerametal", 1), take("Crystal_Prisma", 2), take("Ingot_Arc_Alloy", 1)));

        // Bulk alternatives to the workshop routes. Each advanced material has a use in a finished part.
        list.add(make("Processor", 3, 40, 250,
            take("Logic_Board", 2), take("Silicon_Wafer", 1), take("Plastic", 1)));
        list.add(make("Logic_Array", 3, 80, 375,
            take("Phase_Processor", 1), take("Ingot_Silvered_Adamantite", 2), take("Logic_Board", 2)));
        list.add(make("Prism_Array", 4, 120, 500,
            take("Phase_Processor", 1), take("Optic_Lens", 3), take("Ingot_Starsteel", 1)));
        list.add(make("Superconductor", 12, 100, 500,
            take("Ingot_Starsteel", 1), take("Power_Switch", 2), take("Insulated_Sleeve", 2)));
        list.add(make("Servo_Motor", 8, 60, 375,
            take("Ingot_Cerametal", 1), take("Field_Winding", 6), take("Ingot_Steel", 2)));
        list.add(make("Ultimate_Cable", 48, 60, 250,
            take("Advanced_Cable", 12), take("Carbon_Sheet", 2), take("Silicon_Wafer", 1)));

        // Each washed crystal yields two full dusts at the expense of flux and a second smelt.
        for (String metal : List.of("Iron", "Copper", "Silver", "Gold", "Thorium", "Cobalt", "Adamantite",
                "Mithril", "Onyxium", "Prisma")) {
            list.add(make("Dust_" + metal, 2, 20, 125,
                take("Crystal_" + metal, 1), take("Carbon_Dust", 1), take("Silicon", 1)));
        }
        list.add(make("Uranium_Gem", 1, 100, 250,
            take("Dust_Copper", 1), take("Dust_Uranium", 1), take("Dust_Uranium", 1)));
        list.add(new ForgeRecipe("Uranium_Gem_Raw",
            List.of(take("Dust_Copper", 1), take("Raw_Uranium", 1), take("Raw_Uranium", 1)),
            "Circuitry_Uranium_Gem", 1, 100 * STEP_COST, 250));
        // Additional routes have their own persistent IDs even when two charges make the same product.
        list.add(make("Reactor_Wall", 1, 100, 375,
            new Ingredient("Rock_Basalt_Brick", 1), take("Ingot_Silvered_Adamantite", 1), take("Ingot_Silvered_Adamantite", 1)));
        list.add(new ForgeRecipe("Silvered_Carbon",
            List.of(new Ingredient("Ingredient_Bar_Silver", 1), take("Carbon_Sheet", 1), take("Carbon_Sheet", 1)),
            "Circuitry_Ingot_Silvered_Adamantite", 1, 200 * STEP_COST, 500));
        list.add(new ForgeRecipe("Logic_Phase",
            List.of(take("Ingot_Silvered_Adamantite", 1), take("Phase_Processor", 1), take("Phase_Processor", 1)),
            "Circuitry_Logic_Array", 1, 50 * STEP_COST, 250));
        list.add(make("Phase_Anchor", 1, 60, 375,
            take("Logic_Array", 1), take("Ingot_Carbide", 1), take("Ingot_Carbide", 1)));
        list.add(new ForgeRecipe("Anchor_Soul",
            List.of(take("Unholy_Intelligence", 1), take("Ingot_Carbide", 1), take("Ingot_Carbide", 1)),
            "Circuitry_Phase_Anchor", 1, 60 * STEP_COST, 375));
        list.add(new ForgeRecipe("Starsteel_Anchor",
            List.of(take("Phase_Anchor", 1), take("Prism_Matrix", 1), take("Prism_Matrix", 1)),
            "Circuitry_Ingot_Starsteel", 1, 240 * STEP_COST, 1000));
        for (String metal : List.of("Iron", "Copper", "Silver", "Gold", "Thorium", "Cobalt", "Adamantite",
                "Mithril", "Onyxium", "Prisma")) {
            list.add(new ForgeRecipe("Prism_" + metal,
                List.of(take("Crystal_" + metal, 1), take("Prism_Dust", 1), take("Prism_Dust", 1)),
                "Circuitry_Dust_" + metal, 2, 20 * STEP_COST, 125));
        }
        // The bulk Processor recipe shares two inputs. Preserve the order of all saved selections.
        list.add(new ForgeRecipe("Board_Phase",
            List.of(take("Logic_Board", 1), take("Silicon_Wafer", 1), take("Silicon_Wafer", 1)),
            "Circuitry_Phase_Processor", 1, 30 * STEP_COST, 250));
        return List.copyOf(list);
    }
}
