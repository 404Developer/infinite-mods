"""Process ore, prepare fuel and assemble reactor walls at the industrial benches."""


def fission_fuel(recipe):
    jobs = {}

    def job(machine, suffix, inputs, outputs, seconds):
        first, count = inputs[0]
        row = recipe("Circuitry_" + machine, first, count, outputs, seconds)
        row["Input"].extend({"ItemId": k, "Quantity": v} for k, v in inputs[1:])
        jobs["Fission/Circuitry_Fission_" + suffix] = row
        return row

    job("Centrifuge", "Trace", [("Ingredient_Crystal_Red", 1)], [("Circuitry_Dust_Small_Uranium", 1)], 2.5)
    # Copper bars would also match the walkway and reinforced frame recipes on a full belt.
    for finish in ("Enamel", "Graphite", "Hazard", "Jade", "Marine", "Violet"):
        job("Assembler", "Wall_" + finish,
            [("Circuitry_" + finish + "_Casing", 2), ("Circuitry_Ingot_Steel", 1), ("Circuitry_Dust_Copper", 1)],
            [("Circuitry_Reactor_Wall", 3)], 3.2)
    for source, material, simple, advanced in (
            ("Uranium_Ore", "Raw_Uranium", 2, 3), ("Uranite_Crystal", "Raw_Uranium", 4, 5),
            ("Raw_Uranium", "Dust_Uranium", 2, 2)):
        row = [("Circuitry_" + source, 1)]
        first = "Circuitry_" + material
        job("Pulverizer", "Crush_" + source, row, [(first, simple)], 2.5)
        job("Grinder", "Grind_" + source, row, [(first, advanced), ("Circuitry_Dust_Small_Plutonium", 1)], 1.5)
    job("Pulverizer", "Crush_Seam", [("Circuitry_Seam_Uranium", 1)], [("Circuitry_Raw_Uranium", 2)], 2.5)
    job("Grinder", "Grind_Seam", [("Circuitry_Seam_Uranium", 1)],
        [("Circuitry_Raw_Uranium", 3), ("Circuitry_Dust_Small_Plutonium", 1)], 1.5)
    for fuel, ingredient in (("Uranium", "Uranium_Gem"), ("Plutonium", "Dust_Plutonium")):
        pellet = fuel + "_Pellet"
        # A stronger casing gives more cells from the same charge.
        for metal, count, seconds in (
            ("Circuitry_Ingot_Steel", 2, 3.2),
            ("Ingredient_Bar_Cobalt", 2, 2.4),
            ("Circuitry_Ingot_Carbide", 3, 2.4),
            ("Circuitry_Ingot_Silvered_Adamantite", 4, 2.4),
            ("Circuitry_Ingot_Cerametal", 4, 3.2),
        ):
            job("Assembler", pellet + "_" + metal.removeprefix("Circuitry_"),
                [("Circuitry_" + ingredient, 2), ("Circuitry_Plastic", 1), (metal, 1)],
                [("Circuitry_" + pellet, count)], seconds)
        for source, split in ((pellet, "Small_" + pellet), ("Dust_" + fuel, "Dust_Small_" + fuel)):
            row = job("Assembler", "Split_" + source, [("Circuitry_" + source, 1)], [("Circuitry_" + split, 9)], 1)
            row["BenchRequirement"] = [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]
    return jobs


if __name__ == "__main__":
    from build import CIRCUITRY, recipe, write
    jobs = fission_fuel(recipe)
    write(CIRCUITRY / "Fission", {name.removeprefix("Fission/"): data for name, data in jobs.items()})
