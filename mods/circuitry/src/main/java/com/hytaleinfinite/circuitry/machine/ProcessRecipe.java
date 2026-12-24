package com.hytaleinfinite.circuitry.machine;

import java.util.List;

/** Ingredients and products for a single run, in millibuckets, single items and seconds. */
public record ProcessRecipe(String id, String inputFluid, int inputAmount, String inputItem,
                            String outputItem, int outputCount, double seconds, List<Product> fluids,
                            int requiredChambers, List<ProcessRecipe> stages) {
    public record Product(String fluid, int amount, int outlet) {
        public Product(String fluid, int amount) { this(fluid, amount, 0); }
    }

    static final String BEAD = "Circuitry_Catalyst_Bead";
    private static final String DUST = "Circuitry_Prism_Dust";
    private static final String GEL = "Circuitry_Prism_Gel";
    private static final String WAFER = "Circuitry_Prism_Wafer";
    private static final String MATRIX = "Circuitry_Prism_Matrix";

    public ProcessRecipe(String id, String inputFluid, int inputAmount, String inputItem,
                         String outputItem, int outputCount, double seconds, List<Product> fluids) {
        this(id, inputFluid, inputAmount, inputItem, outputItem, outputCount, seconds, fluids, 0, List.of());
    }

    // Each pass is playable on its own. In a cascade its solid feeds the next pass inside the tower.
    private static final ProcessRecipe SUSPEND = new ProcessRecipe("suspend", "Water", 500, DUST, GEL, 1, 2,
        List.of(new Product("Water", 250)), 1, List.of());
    private static final ProcessRecipe FOCUS = new ProcessRecipe("focus", "Water", 500, GEL, WAFER, 1, 3,
        List.of(new Product("Steam", 250, 1)), 2, List.of());
    private static final ProcessRecipe WEAVE = new ProcessRecipe("weave", "Water", 1000, WAFER, MATRIX, 1, 4,
        List.of(new Product("Biofuel", 250, 2)), 2, List.of());

    /** Join compatible passes. Each one vents its fraction at a different level. */
    private static ProcessRecipe cascade(String id, List<ProcessRecipe> passes) {
        ProcessRecipe first = passes.getFirst(), last = passes.getLast();
        int dose = 0;
        double duration = 0;
        int decks = 0;
        String material = first.inputItem();
        for (ProcessRecipe pass : passes) {
            if (!pass.inputFluid().equals(first.inputFluid()) || !pass.inputItem().equals(material)
                    || pass.outputCount() != 1 || pass.fluids().size() != 1) {
                throw new IllegalArgumentException("Invalid cascade pass " + pass.id());
            }
            material = pass.outputItem();
            dose += pass.inputAmount();
            duration += pass.seconds();
            decks = Math.max(decks, pass.requiredChambers());
        }
        return new ProcessRecipe(id, first.inputFluid(), dose, first.inputItem(), last.outputItem(), 1, duration,
            passes.stream().map(p -> p.fluids().getFirst()).toList(), decks, passes);
    }

    public static final String AUTO = "auto";
    public static final List<ProcessRecipe> REFINERY = refinery();

    private static List<ProcessRecipe> refinery() {
        var recipes = new java.util.ArrayList<>(List.of(
        new ProcessRecipe("oil", "CrudeOil", 1000, "", "", 0, 2.5,
            List.of(new Product("HeavyOil", 500), new Product("Naphtha", 250, 1), new Product("Diesel", 250, 2))),
        new ProcessRecipe("catalyst", "CrudeOil", 1000, "Soil_Clay", "", 0, 4,
            List.of(new Product("Diesel", 500), new Product("Naphtha", 500, 1), new Product("Steam", 500, 2))),
        new ProcessRecipe("cracking", "HeavyOil", 1000, "Soil_Sand", "", 0, 2.5,
            List.of(new Product("Diesel", 1000), new Product("Naphtha", 250, 1), new Product("Steam", 250, 2))),
        new ProcessRecipe("biodiesel", "Biofuel", 1000, "Soil_Clay", "", 0, 2.5,
            List.of(new Product("Diesel", 500), new Product("Naphtha", 200, 1))),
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
            List.of(new Product("HeavyOil", 500))),
        SUSPEND, FOCUS, WEAVE,
        cascade("wafer", List.of(SUSPEND, FOCUS)),
        cascade("matrix", List.of(SUSPEND, FOCUS, WEAVE)),
        new ProcessRecipe("fractionate", "CrudeOil", 1000, "", "", 0, 2.5,
            List.of(new Product("HeavyOil", 500), new Product("Naphtha", 250, 1), new Product("SulfuricAcid", 250, 2))),
        new ProcessRecipe("acid", "CrudeOil", 1000, "Soil_Clay", "", 0, 4,
            List.of(new Product("Diesel", 500), new Product("Naphtha", 500, 1), new Product("SulfuricAcid", 500, 2))),
        new ProcessRecipe("acidCrack", "HeavyOil", 1000, "Soil_Sand", "", 0, 2.5,
            List.of(new Product("Diesel", 1000), new Product("Naphtha", 250, 1), new Product("SulfuricAcid", 250, 2))),
        new ProcessRecipe("fire", "Lava", 1000, "", "", 0, 2.5,
            List.of(new Product("Steam", 4000), new Product("SulfuricAcid", 100, 1), new Product("SheolFire", 200, 2))),
        new ProcessRecipe("strange", "Lava", 1000, MATRIX, "", 0, 4,
            List.of(new Product("SulfuricAcid", 1000), new Product("SheolFire", 250, 1), new Product("StrangeMatter", 100, 2))),
        new ProcessRecipe("exotic", "Lava", 1000, "Circuitry_Exotic_Matter", "", 0, 4,
            List.of(new Product("SulfuricAcid", 1000), new Product("SheolFire", 250, 1), new Product("StrangeMatter", 100, 2))),
        new ProcessRecipe("silica", "SiliconWash", 1000, "Soil_Sand", "Circuitry_Silicon", 4, 5, List.of()),
        new ProcessRecipe("wafers", "SiliconWash", 1000, "Circuitry_Carbon_Fibre", "Circuitry_Silicon_Wafer", 4, 5, List.of()),
        new ProcessRecipe("quartz", "MineralSlurry", 250, "Circuitry_Catalyst_Bead", "Circuitry_Quartz_Dust", 1, 5, List.of()),
        new ProcessRecipe("minerals", "MineralSlurry", 250, "Soil_Clay", DUST, 1, 5, List.of())
        ));
        for (String metal : List.of("Iron", "Copper", "Silver", "Gold", "Thorium", "Cobalt", "Adamantite", "Mithril",
                "Onyxium", "Prisma")) {
            recipes.add(new ProcessRecipe("extract" + metal, "SheolFire", 250, "Ore_" + metal,
                "Circuitry_Concentrate_" + metal, 2, metal.equals("Silver") ? 3.75 : 2.5, List.of(new Product("Lava", 100))));
        }
        return List.copyOf(recipes);
    }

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
        if (requiredChambers > 0 || fluids.size() < 2 || chambers >= 2) {
            return fluids;
        }
        var first = fluids.getFirst();
        var second = fluids.get(1);
        return chambers == 0 ? List.of(new Product(first.fluid(), first.amount() * 2))
            : List.of(first, new Product(second.fluid(), second.amount() * 2, second.outlet()));
    }
}
