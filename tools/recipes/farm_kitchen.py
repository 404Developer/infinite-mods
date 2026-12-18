"""From the wheat bed to the lunchbox, with brass fittings for the next row."""

from __future__ import annotations

import json
from pathlib import Path


# Saving ordinary seed from a harvest requires the same farming experience as buying it.
SEED_TIERS = {
    "Wheat": 1, "Lettuce": 1, "Carrot": 2, "Corn": 2, "Cauliflower": 3, "Turnip": 3,
    "Aubergine": 4, "Pumpkin": 4, "Chilli": 5, "Tomato": 5, "Cotton": 6, "Rice": 6,
    "Potato": 7, "Onion": 7,
}


def farm_kitchen() -> dict[str, dict]:
    recipes = {}

    def add(name, machine, ingredients, result, count=1, *, seconds=2, category=None, tier=1, water=0):
        crafting = machine in ("Workbench", "Farmingbench", "Cookingbench")
        bench = {"Id": machine, "Type": "Crafting" if crafting else "Processing"}
        if category:
            bench["Categories"] = [category]
        if tier > 1:
            bench["RequiredTierLevel"] = tier
        inputs = [{"ResourceTypeId" if item == "Fuel" else "ItemId": item, "Quantity": n}
                  for item, n in ingredients]
        if water:
            inputs.append({"ItemId": "Infinite_Canister_Water", "Quantity": 1, "Metadata": {"Millibuckets": water}})
        output = {"ItemId": result, "Quantity": count}
        job = {"Input": inputs, "PrimaryOutput": output, "Output": [output], "BenchRequirement": [bench],
               "TimeSeconds": seconds}
        if crafting:
            job["OutputQuantity"] = count
        prefix = machine if machine == "Kinetic_Liquid_Mixing" else "Kinetic"
        key = "Provisions/" + prefix + "_Provisions_" + name
        assert key not in recipes, key
        recipes[key] = job

    def bench(name, ingredients, output, count=1):
        add(name, "Workbench", ingredients, output, count, category="Workbench_Tinkering")

    def cook(name, category, ingredients, count=1, *, fuel=0):
        if fuel:
            ingredients = [*ingredients, ("Fuel", fuel)]
        add(name, "Cookingbench", ingredients, "Kinetic_" + name, count,
            category=category, seconds=5 if fuel else 2)

    # Calcite cobble gives a reliable start before a mill is available. Silver washings pay
    # off later. The furnace job also supplies the fan's blasting recipe.
    grit, zinc, billet = "Kinetic_Zinc_Grit", "Kinetic_Zinc_Bar", "Kinetic_Brass_Billet"
    plate, ferrule = "Kinetic_Plate_Brass", "Kinetic_Brass_Ferrule"
    bench("Sort_Calcite", [("Rock_Calcite_Cobble", 4)], grit)
    bench("Sort_Stone", [("Rock_Calcite", 4)], grit)
    add("Mill_Calcite", "Kinetic_Millstone", [("Rubble_Calcite", 1)], grit, seconds=5)
    add("Mill_Nodule", "Kinetic_Millstone", [("Rubble_Calcite_Medium", 1)], grit, 2, seconds=6)
    add("Smelt_Zinc", "Furnace", [(grit, 1)], zinc, seconds=12)
    add("Smelt_Raw_Zinc", "Furnace", [("Kinetic_Raw_Zinc", 1)], zinc, seconds=12)
    add("Crush_Raw_Zinc", "Kinetic_Crushing", [("Kinetic_Raw_Zinc", 1)], grit, seconds=6)
    recipes["Provisions/Kinetic_Provisions_Crush_Raw_Zinc"]["Output"].append(
        {"ItemId": grit, "Quantity": 1, "Metadata": {"Chance": .5}})
    metals = [(zinc, 1), ("Ingredient_Bar_Copper", 1)]
    bench("Brass", metals, billet)
    add("Hot_Brass", "Kinetic_Mixer", metals, billet, 2, category="Heated", seconds=5)
    add("Roll_Brass", "Kinetic_Press", [(billet, 1)], plate)
    add("Punch_Ferrules", "Kinetic_Press", [(plate, 1)], ferrule, 4)
    bench("Fit_Valves", [("Kinetic_Fluid_Pipe", 2), (ferrule, 4)], "Kinetic_Fluid_Valve", 2)
    bench("Fit_Funnels", [("Kinetic_Funnel", 2), (plate, 1), ("Ingredient_Crystal_Cyan", 1)],
          "Kinetic_Filtered_Funnel", 2)
    bench("Fit_Harvester", [("Kinetic_Shaft", 1), ("Kinetic_Plate_Iron", 2), (ferrule, 4)], "Kinetic_Harvester")
    for name, base, part, n, result in (
        ("Valve", "Fluid_Pipe", ferrule, 2, "Fluid_Valve"),
        ("Chute", "Chute", plate, 2, "Smart_Chute"),
        ("Wheel", "Shaft", ferrule, 6, "Seed_Wheel"),
    ):
        add("Deploy_" + name, "Kinetic_Deployer", [("Kinetic_" + base, 1), (part, n)], "Kinetic_" + result)

    # The first crop needs no machinery. The mill saves wheat and a wet mixer doubles a batch.
    meal, dressing = "Kinetic_Seed_Meal", "Kinetic_Field_Dressing"
    add("Make_Meal", "Farmingbench", [("Plant_Crop_Wheat_Item", 2), ("Ingredient_Fibre", 1)],
        meal, category="Farming")
    add("Spiral_Nibs", "Kinetic_Millstone", [("Plant_Fruit_Spiral", 1)], "Kinetic_Spiral_Nibs", 2, seconds=4)
    # One recipe owned by the pantry. An installed electric mill can use the same fruit and yield.
    recipes["Provisions/Kinetic_Provisions_Spiral_Nibs"]["BenchRequirement"].append(
        {"Id": "Circuitry_Pulverizer", "Type": "Processing"})
    bench("Basin_Sponge", [("Kinetic_Paper_Pulp", 2), ("Ingredient_Fabric_Scrap_Cotton", 1)], "Kinetic_Basin_Sponge")
    add("Dry_Sponge", "Kinetic_Smoking", [("Kinetic_Soaked_Sponge", 1)], "Kinetic_Basin_Sponge", seconds=5)
    bench("Paper_Tags", [("Kinetic_Paper", 1), ("Ingredient_Bar_Copper", 1)], "Kinetic_Address_Tag")
    bench("Paper_Blueprint", [("Kinetic_Paper", 2), ("Ingredient_Stick", 2), ("Kinetic_Plate_Copper", 1)], "Kinetic_Blueprint")
    add("Mill_Hay", "Kinetic_Millstone", [("Ingredient_Hay", 1)], meal, 4, seconds=4)
    compost = [(meal, 1), ("Soil_Dirt", 1), ("Ingredient_Fibre", 1)]
    add("Feed", "Farmingbench", compost, dressing, 2, category="Farming")
    add("Wet_Feed", "Kinetic_Liquid_Mixing", compost, dressing, 4, water=500, seconds=4)
    add("Seed_Wheel", "Farmingbench", [(ferrule, 2), ("Kinetic_Cogwheel", 1), ("Kinetic_Shaft", 1),
                                      ("Ingredient_Leather_Light", 1)], "Kinetic_Seed_Wheel", category="Farming")
    for name, tier in SEED_TIERS.items():
        add("Save_" + name, "Farmingbench", [("Plant_Crop_" + name + "_Item", 1), (meal, 1)],
            "Plant_Seeds_" + name, tier=tier, category="Seeds", seconds=1)

    # The mixer borrows multi-ingredient kitchen jobs. Fuel means a heated basin. Single doughs
    # finish in the smoke stream instead. Always give the player the equivalent hand route.
    grain = "Kinetic_Grain_Mix"
    cook("Grain_Mix", "Ingredients", [("Plant_Crop_Wheat_Item", 3), ("Plant_Crop_Corn_Item", 2)])
    add("Ground_Grain", "Cookingbench", [("Ingredient_Flour", 1), ("Kinetic_Corn_Kernels", 2)],
        grain, 3, category="Ingredients")
    cook("Raw_Roll", "Prepared", [(grain, 1), ("Ingredient_Dough", 1)], 2)
    cook("Filled_Tart", "Prepared", [(grain, 1), ("Plant_Fruit_Apple", 1), ("Plant_Fruit_Berries_Red", 3)])
    for raw, baked in (("Raw_Roll", "Grain_Roll"), ("Filled_Tart", "Orchard_Tart")):
        dough = [("Kinetic_" + raw, 1)]
        cook(baked, "Baked", dough, fuel=2)
        add("Smoke_" + baked, "Kinetic_Smoking", dough, "Kinetic_" + baked, seconds=7.5)
    cook("Root_Stew", "Prepared", [("Plant_Crop_Carrot_Item", 2), ("Plant_Crop_Turnip_Item", 1),
                                   ("Plant_Crop_Potato_Item", 1), ("Ingredient_Salt", 1)], 2, fuel=3)
    cook("Harvest_Box", "Prepared", [("Kinetic_Grain_Roll", 1), ("Kinetic_Orchard_Tart", 1),
                                     ("Kinetic_Root_Stew", 1)], 2)
    return recipes


def electric_calcite() -> dict[str, dict]:
    """Electric mills take the same rubble, following their own calcite gravel route."""
    jobs = {}
    for material, amount in (("Rubble_Calcite", 1), ("Rubble_Calcite_Medium", 2)):
        product = {"ItemId": "Soil_Calcite_Gravel", "Quantity": amount}
        jobs["Pulverizing/Provisions/Circuitry_Provisions_" + material] = {
            "Input": [{"ItemId": material, "Quantity": 1}],
            "PrimaryOutput": product, "Output": [product],
            "BenchRequirement": [{"Type": "Processing", "Id": "Circuitry_Pulverizer"}],
            "TimeSeconds": 2.5,
        }
    return jobs


if __name__ == "__main__":
    # Scoped generation for artists and individual recipe checks. The shared build owns cleanup.
    mods = Path(__file__).resolve().parents[2] / "mods"
    for mod, jobs in (("Kinetic", farm_kitchen()), ("Circuitry", electric_calcite())):
        folder = mods / mod.lower() / "src/main/resources/Server/Item/Recipes/Infinite" / mod
        for key, data in jobs.items():
            path = folder / (key + ".json")
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")
