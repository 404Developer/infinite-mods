"""Materials which pack into stackable, reversible construction blocks."""

STOCK = {metal: "Circuitry_Ingot_" + metal for metal in
         ("Steel", "Spring_Steel", "Tool_Steel", "Carbide", "Cerametal", "Arc_Alloy", "Electrum",
          "Mirror_Alloy", "Rose_Gold", "Silvered_Adamantite", "Starsteel")}
STOCK.update(Biomass="Circuitry_Biomass", Plastic="Circuitry_Plastic", Silicon="Circuitry_Silicon",
             Phase_Crystal="Circuitry_Phase_Crystal", Raw_Cobalt="Ore_Cobalt", Raw_Silver="Ore_Silver",
             Raw_Uranium="Circuitry_Raw_Uranium", Uranium_Dust="Circuitry_Dust_Uranium",
             Plutonium_Dust="Circuitry_Dust_Plutonium", Cobalt="Ingredient_Bar_Cobalt", Silver="Ingredient_Bar_Silver",
             Prism_Dust="Circuitry_Prism_Dust", Copper="Ingredient_Bar_Copper", Iron="Ingredient_Bar_Iron")


def unpack_stock(recipe):
    jobs = {}
    for material, item in STOCK.items():
        packed = "Circuitry_" + material + "_Block"
        row = recipe("Workbench", packed, 1, [(item, 9)], 1)
        row["BenchRequirement"] = [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]
        jobs["Stock/Circuitry_Unpack_" + material] = row
    return jobs


if __name__ == "__main__":
    from build import CIRCUITRY, recipe, write
    write(CIRCUITRY / "Stock", {name.removeprefix("Stock/"): data for name, data in unpack_stock(recipe).items()})
