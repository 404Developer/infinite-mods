package com.hytaleinfinite.circuitry.accelerator;

import java.util.List;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/** Each launcher accepts one of the two listed feeds. The impact resolves the actual pair in either order. */
public record Collision(String id, String name, String first, String second, String feeds,
                        String output, String product, int threshold) {
    private static final String CARBON = "Circuitry_Carbon_Dust";
    private static final String PRISM = "Circuitry_Prism_Dust";
    private static final String PHASE = "Circuitry_Phase_Crystal";
    private static final String GOLD = "Circuitry_Dust_Gold";
    private static final String VOID = "Ingredient_Void_Essence";
    private static final String FIRE = "Ingredient_Fire_Essence";
    private static final String MATRIX = "Circuitry_Prism_Matrix";
    private static final String FEATHER = "Ingredient_Feathers_";

    public static final List<Collision> RECIPES = List.of(
        new Collision("diamond", "Carbon fusion", CARBON, CARBON, "2 × Carbon Dust",
            "Rock_Gem_Diamond", "Diamond", 500),
        new Collision("overcharge", "Overcharge", PHASE, PRISM, "Phase Crystal + Prism Dust",
            MATRIX, "Prism Matrix", 5_000),
        new Collision("transmute", "Transmute", GOLD, GOLD, "2 × Gold Dust",
            "Circuitry_Dust_Prisma", "Prisma Dust", 500),
        new Collision("exotic-pair", "Rift binding", PRISM, "Ingredient_Bone_Fragment", "Prism Dust + Bone Fragment",
            "Circuitry_Exotic_Matter", "Exotic Matter", 500),
        new Collision("phase-pair", "Phase fusion", "Circuitry_Ingot_Rose_Gold", PRISM, "Rose Gold + Prism Dust",
            PHASE, "Phase Crystal", 1_000),
        new Collision("volcanic", "Compression", "Circuitry_Dust_Adamantite", "Rock_Volcanic", "Adamantite Dust + Volcanic",
            "Ore_Onyxium", "Onyxium Ore", 2_500),
        new Collision("flight", "Lift field", FEATHER + "Light", "Glider_Scrap", "Feather + Scrap Glider",
            "Circuitry_Airframe_Harness", "Airframe Harness", 10_000),
        new Collision("star", "Star fusion", MATRIX, "Ingredient_Bar_Onyxium", "Prism Matrix + Onyxium Bar",
            "Ingredient_Voidheart", "Voidheart", 15_000),
        new Collision("echo", "Resonance", VOID, "Ingredient_Crystal_Purple", "Void Essence + Purple Crystal",
            "Circuitry_Echo_Shard", "Echo Shard", 1_000),
        new Collision("heavy", "Core fusion", "Rock_Basalt_Brick", "Circuitry_Dust_Cobalt", "Basalt Brick + Cobalt Dust",
            "Circuitry_Quantum_Core", "Quantum Core", 8_000),
        new Collision("isotope", "Isotope shift", "Circuitry_Dust_Uranium", PHASE, "Uranium Dust + Phase Crystal",
            "Circuitry_Dust_Plutonium", "Plutonium Dust", 2_500)
    );

    static final Collision THERMAL = new Collision("thermal", "Thermal portal", FIRE, FIRE, "2 × Fire Essence",
        "", "Thermal portal", 5_001);
    static final Collision ASTRAL = new Collision("astral", "Astral portal", VOID, VOID, "2 × Void Essence",
        "", "Astral portal", 10_001);
    static final Collision SHOT = new Collision("projectile", "Bore shot", "", "", "One item · clears blocks",
        "", "Projectile", 500);
    static final Collision COLLAPSE = new Collision("collapse", "Collapse portal", "Circuitry_Exotic_Matter", "",
        "Exotic Matter · hit portal", "", "Black hole", 15_001);
    static final List<Collision> SPECIAL = List.of(THERMAL, ASTRAL, SHOT, COLLAPSE);

    // Append after the special shots so existing recipe selectors and saved programs stay put.
    static final List<Collision> MATERIALS = List.of(
        new Collision("alloy-charge", "Alloy charge", PRISM, "Circuitry_Dust_Arc_Alloy", "Prism Dust + Arc Alloy Dust",
            MATRIX, "Prism Matrix", 5_000),
        new Collision("silver-shift", "Silver shift", GOLD, GOLD, "2 × Gold Dust · both on Silver shift",
            "Circuitry_Dust_Silver", "Silver Dust", 500),
        new Collision("crystal-binding", "Crystal binding", "Ingredient_Crystal_Red", "Ingredient_Bone_Fragment", "Red Crystal + Bone Fragment",
            "Circuitry_Exotic_Matter", "Exotic Matter", 500),
        new Collision("prism-fusion", "Prism fusion", "Circuitry_Dust_Electrum", "Ingredient_Crystal_Red", "Electrum Dust + Red Crystal",
            PRISM, "Prism Dust", 1_000),
        new Collision("carbide-press", "Carbide press", "Circuitry_Dust_Carbide", "Rock_Volcanic", "Carbide Dust + Volcanic",
            "Ore_Onyxium", "Onyxium Ore", 2_500),
        new Collision("glider-weave", "Glider weave", FEATHER + "Light", "Ingredient_Voidtaken_Grizzly_Hide", "Feather + Voidtaken Grizzly Hide",
            "Glider_Scrap", "Scrap Glider", 10_000),
        new Collision("wall-fusion", "Wall fusion", "Circuitry_Reactor_Wall", "Circuitry_Dust_Silvered_Adamantite", "Reactor Wall + Silvered Adamantite Dust",
            "Circuitry_Quantum_Core", "Quantum Core", 8_000),
        new Collision("prism-isotope", "Prism isotope", "Circuitry_Dust_Uranium", PRISM, "Uranium Dust + Prism Dust",
            "Circuitry_Dust_Plutonium", "Plutonium Dust", 2_500)
    );
    static final List<Collision> PROGRAMS = Stream.of(RECIPES, SPECIAL, MATERIALS).flatMap(List::stream).toList();

    int target() { return second.isEmpty() ? threshold : Math.ceilDiv(threshold, 2); }

    boolean matchesFirst(String item) {
        return first.equals(item) || first.startsWith(FEATHER) && item.startsWith(FEATHER);
    }

    boolean accepts(String item) {
        return this == SHOT || matchesFirst(item) || second.equals(item);
    }

    boolean matches(String a, String b) {
        return matchesFirst(a) && second.equals(b) || matchesFirst(b) && second.equals(a);
    }

    @Nullable
    static Collision pair(String a, String b, Collision left, Collision right) {
        // Equal feeds have a second product only when both launchers deliberately agree.
        if (left == right && !left.output.isEmpty() && left.matches(a, b)) return left;
        for (var recipe : RECIPES) if (recipe.matches(a, b)) return recipe;
        for (var recipe : MATERIALS) if (recipe.matches(a, b)) return recipe;
        if (THERMAL.matches(a, b)) return THERMAL;
        if (ASTRAL.matches(a, b)) return ASTRAL;
        return null;
    }

    FieldDevice.Process program() {
        return new FieldDevice.Process(id, name, first, 1, second, output, 1, 0, 1, 0);
    }
}
