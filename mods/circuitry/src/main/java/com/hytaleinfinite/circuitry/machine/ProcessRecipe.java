package com.hytaleinfinite.circuitry.machine;

import java.util.List;

/** Ingredients and products for a single run, in millibuckets, single items and seconds. */
public record ProcessRecipe(String id, String inputFluid, int inputAmount, String inputItem,
                            String outputItem, int outputCount, double seconds, List<Product> fluids) {
    public record Product(String fluid, int amount) {}

    public static final String AUTO = "auto";
    public static final List<ProcessRecipe> REFINERY = List.of(
        new ProcessRecipe("oil", "CrudeOil", 1000, "", "", 0, 2.5,
            List.of(new Product("HeavyOil", 500), new Product("Naphtha", 250), new Product("Diesel", 250))),
        new ProcessRecipe("catalyst", "CrudeOil", 1000, "Soil_Clay", "", 0, 6.4,
            List.of(new Product("Diesel", 500), new Product("Naphtha", 500), new Product("Steam", 500))),
        new ProcessRecipe("cracking", "HeavyOil", 1000, "Soil_Sand", "", 0, 2.5,
            List.of(new Product("Diesel", 1000), new Product("Naphtha", 250), new Product("Steam", 250))),
        new ProcessRecipe("biodiesel", "Biofuel", 1000, "Soil_Clay", "", 0, 2.5,
            List.of(new Product("Diesel", 500), new Product("Naphtha", 200))),
        new ProcessRecipe("steam", "Lava", 1000, "", "Rock_Magma_Cooled", 1, 4,
            List.of(new Product("Steam", 4000))),
        new ProcessRecipe("sheet", "Naphtha", 500, "Circuitry_Carbon_Fibre", "Circuitry_Carbon_Sheet", 1, 7.5, List.of()),
        new ProcessRecipe("silicon", "Water", 1000, "Soil_Sand", "Circuitry_Silicon", 4, 5, List.of()),
        new ProcessRecipe("ferment", "Water", 1000, "Plant_Crop_Wheat_Item", "", 0, 4,
            List.of(new Product("Biofuel", 500))),
        new ProcessRecipe("resin", "HeavyOil", 500, "Circuitry_Biomass", "Circuitry_Plant_Resin", 2, 4,
            List.of(new Product("Naphtha", 250))),
        new ProcessRecipe("polymer", "Naphtha", 500, "Circuitry_Plant_Resin", "Circuitry_Plastic", 4, 5, List.of()),
        new ProcessRecipe("leach", "Water", 1000, "Soil_Quartzite_Gravel", "Circuitry_Silicon", 3, 5, List.of()),
        new ProcessRecipe("cure", "Steam", 1000, "Circuitry_Carbon_Sheet", "Circuitry_Carbon_Lattice", 1, 6,
            List.of(new Product("Water", 500))),
        new ProcessRecipe("shale", "Biofuel", 500, "Rock_Shale", "Circuitry_Carbon_Dust", 1, 4,
            List.of(new Product("HeavyOil", 500)))
    );

    public static final List<ProcessRecipe> CHILLER = List.of(
        new ProcessRecipe("ice", "Water", 1000, "", "Rock_Ice", 3, 10, List.of()),
        new ProcessRecipe("magma", "Lava", 1000, "", "Rock_Magma_Cooled", 2, 10, List.of()),
        new ProcessRecipe("snow", "Steam", 1000, "", "Soil_Snow", 3, 10, List.of()),
        new ProcessRecipe("plastic", "Naphtha", 500, "", "Circuitry_Plastic", 2, 5, List.of()),
        new ProcessRecipe("carbon", "HeavyOil", 500, "", "Circuitry_Carbon_Dust", 2, 6, List.of()),
        new ProcessRecipe("crystal", "Biofuel", 1000, "", "Ingredient_Crystal_Green", 1, 8, List.of())
    );

    /** A shorter tower combines the lighter fractions in the highest available outlet. */
    public List<Product> products(int chambers) {
        if (fluids.size() < 2 || chambers >= 2) {
            return fluids;
        }
        var first = fluids.getFirst();
        var second = fluids.get(1);
        return chambers == 0 ? List.of(new Product(first.fluid(), first.amount() * 2))
            : List.of(first, new Product(second.fluid(), second.amount() * 2));
    }
}
