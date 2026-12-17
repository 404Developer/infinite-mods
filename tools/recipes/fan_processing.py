"""Air processing, mineral recovery and the mill-to-bakery line."""

from __future__ import annotations


# Stone, its crushed gravel and the sand a second pass makes. Sandstone already has its own
# recipes. These materials retain their colour all the way from a quarry to a washing line.
ROCKS = {
    "Aqua": "White", "Basalt": "Ashen", "Calcite": "White", "Chalk": "White",
    "Magma_Cooled": "Red", "Quartzite": "White", "Slate": "Ashen", "Volcanic": "Red",
}

# One crushed ore gives its metal. The second yield is rolled for each piece of crushed ore.
TAILINGS = {
    "Copper": ("Soil_Clay", .5),
    "Gold": ("Rubble_Quartzite", .5),
    "Iron": ("Ingredient_Stud_Iron", .75),
    "Silver": ("Rubble_Calcite", .5),
    "Cobalt": ("Rubble_Slate", .5),
    "Thorium": ("Soil_Mud", .5),
    "Adamantite": ("Rubble_Magma_Cooled", .5),
    "Mithril": ("Rubble_Stone", .5),
    "Onyxium": ("Rubble_Volcanic", .5),
    "Prisma": ("Rubble_Aqua", .5),
}

CLAYS = ("Black", "Blue", "Cyan", "Green", "Grey", "Lime", "Orange", "Pink", "Purple", "Red", "White", "Yellow")
WOODS = (
    "Amber", "Apple", "Ash", "Aspen", "Azure", "Bamboo", "Banyan", "Beech", "Birch", "Bottletree",
    "Burnt", "Camphor", "Cedar", "Crystal", "Dry", "Fig_Blue", "Fir", "Fire", "Gumboab", "Ice",
    "Jungle", "Maple", "Oak", "Palm", "Palo", "Poisoned", "Redwood", "Sadwillow", "Sallow",
    "Spiral", "Stormbark", "Windwillow", "Wisteria_Wild",
)


def quarry_grinding():
    for rock, sand in ROCKS.items():
        gravel = f"Soil_{rock}_Gravel"
        for suffix in ("", "_Cobble"):
            yield "Rock_" + rock + suffix, gravel
        yield gravel, "Soil_Sand_" + sand


def quarry_pulverizing(recipe) -> dict[str, dict]:
    """The electric mill takes the same rocks. Its crop inputs already grind to biomass."""
    return {f"Pulverizing/Quarry/Circuitry_Pulverizing_{item}":
            recipe("Circuitry_Pulverizer", item, 1, [(result, 1)], 2.5)
            for item, result in quarry_grinding()}


def fan_processing(recipe) -> dict[str, dict]:
    out = {}

    def process(kind, item, result, *, take=1, give=1, extra=None, chance=1, seconds=7.5):
        bench = "Kinetic_Millstone" if kind == "Milling" else "Kinetic_" + kind
        key = f"{kind}/Workshop/Kinetic_{kind}_{item}"
        assert key not in out, key
        products = [(result, give)]
        if extra:
            products.append(extra)
        data = recipe(bench, item, take, products, seconds)
        if chance < 1:
            # Only fan treatment and crushing wheels roll byproducts.
            assert extra and kind != "Milling" and 0 < chance
            data["Output"][1]["Metadata"] = {"Chance": chance}
        out[key] = data

    # A mill's ordinary grain recipe still makes flour. Corn kernels, rice husks and cotton lint
    # are guaranteed second outputs, so a food line can sort them before the next step.
    process("Milling", "Plant_Crop_Corn_Item", "Kinetic_Cornmeal", take=4, extra=("Kinetic_Corn_Kernels", 2), seconds=5)
    process("Milling", "Plant_Crop_Rice_Item", "Kinetic_Rice_Flour", take=4, extra=("Ingredient_Fibre", 1), seconds=5)
    process("Milling", "Plant_Crop_Potato_Item", "Kinetic_Potato_Starch", take=5, seconds=5)
    process("Milling", "Plant_Crop_Chilli_Item", "Ingredient_Spices", take=3, seconds=3)
    process("Milling", "Plant_Crop_Cotton_Item", "Ingredient_Fabric_Scrap_Cotton", take=3, extra=("Ingredient_Fibre", 1), seconds=4)
    process("Washing", "Kinetic_Cornmeal", "Kinetic_Pie_Crust")
    process("Washing", "Kinetic_Rice_Flour", "Ingredient_Dough")
    process("Washing", "Kinetic_Potato_Starch", "Ingredient_Dough")
    process("Smoking", "Ingredient_Dough", "Food_Bread")
    process("Smoking", "Kinetic_Corn_Kernels", "Food_Popcorn", take=2)

    # Start with a distinct crust so a mixer with access to the kitchen's recipes still has
    # an unambiguous choice of what to do with ordinary dough.
    for name, filling in {
        "Apple": [("Plant_Fruit_Apple", 3)],
        "Pumpkin": [("Plant_Crop_Pumpkin_Item", 1)],
        "Meat": [("Food_Wildmeat_Raw", 1), ("Ingredient_Salt", 1)],
    }.items():
        raw = f"Kinetic_Raw_{name}_Pie"
        mix = recipe("Kinetic_Mixer", "Kinetic_Pie_Crust", 1, [(raw, 1)], 4)
        for item, count in filling + [("Ingredient_Spices", 1)]:
            mix["Input"].append({"ItemId": item, "Quantity": count})
        out[f"Mixing/Kinetic_Mixing_{name}_Pie"] = mix
        process("Smoking", raw, f"Food_Pie_{name}")

    # These cuts represent the corresponding number of ordinary fillets. Single fillets,
    # poultry, beef, pork and wildmeat use the existing campfire recipes.
    for grade, count in (("Uncommon", 2), ("Rare", 4), ("Epic", 8), ("Legendary", 16)):
        process("Smoking", "Food_Fish_Raw_" + grade, "Food_Fish_Grilled", give=count)

    for item, result in quarry_grinding():
        process("Milling", item, result, seconds=4)
    for rock, sand in ROCKS.items():
        gravel = f"Soil_{rock}_Gravel"
        process("Washing", gravel, "Soil_Sand_" + sand, extra=("Rubble_" + rock, 1), chance=.25)
    for metal, (byproduct, chance) in TAILINGS.items():
        process("Washing", "Kinetic_Crushed_" + metal, "Ingredient_Bar_" + metal,
                extra=(byproduct, 1), chance=chance)
    process("Washing", "Soil_Gravel", "Soil_Sand", extra=("Rubble_Stone", 1), chance=.25)
    process("Washing", "Soil_Sand", "Soil_Clay", take=4)
    process("Washing", "Soil_Sand_Red", "Soil_Clay_Red", take=4)
    process("Washing", "Soil_Sand_White", "Soil_Clay_White", take=4)
    process("Washing", "Soil_Sand_Ashen", "Soil_Clay_Grey", take=4)
    for colour in CLAYS:
        process("Washing", "Soil_Clay_" + colour, "Soil_Clay")
        process("Blasting", "Soil_Clay_" + colour, "Soil_Clay_Smooth_" + colour)
    process("Blasting", "Soil_Clay", "Soil_Clay_Brick")
    process("Blasting", "Soil_Clay_Raw_Brick", "Soil_Clay_Brick")
    process("Blasting", "Soil_Mud", "Soil_Mud_Dry")
    for wood in WOODS:
        for suffix in ("", "_Full"):
            process("Blasting", "Wood_" + wood + "_Trunk" + suffix, "Ingredient_Charcoal")

    # The veil can weather stone that a stream of mist will then wash clean again.
    for item in ("Rock_Stone", "Rock_Stone_Brick", "Rock_Stone_Cobble", "Rubble_Stone", "Soil_Gravel"):
        process("Haunting", item, item + "_Mossy")
    for item in ("Rock_Stone_Cobble", "Soil_Gravel"):
        process("Haunting", item + "_Half", item + "_Mossy_Half")
    process("Haunting", "Rubble_Stone_Medium", "Rubble_Stone_Mossy_Medium")
    for suffix in ("", "_Red", "_White", "_Ashen"):
        process("Haunting", "Soil_Sand" + suffix, "Soil_Ash")
    for suffix in ("", "_Half", "_Stairs"):
        process("Haunting", "Soil_Dirt" + suffix, "Soil_Dirt_Burnt" + suffix)
    for suffix in ("", "_Full"):
        process("Haunting", "Soil_Grass" + suffix, "Soil_Grass_Burnt" + suffix)
    process("Haunting", "Plant_Fruit_Berries_Red", "Plant_Fruit_Pinkberry")
    process("Haunting", "Soil_Hive", "Soil_Hive_Corrupted")
    process("Haunting", "Kinetic_Workshop_Bell", "Kinetic_Veil_Bell")
    for cap, glow in (("Brown", "Orange"), ("Green", "Green"), ("Red", "Red"), ("White", "Blue"), ("Poison", "Violet")):
        process("Haunting", "Plant_Crop_Mushroom_Cap_" + cap, "Plant_Crop_Mushroom_Glowing_" + glow)

    # Recover at most the cost of a crafted crystal piece. Void formations cost half as much.
    for colour in ("Blue", "Cyan", "Green", "Pink", "Purple", "Red", "White", "Yellow", "Void"):
        for shape, size in (("Small", 1), ("Medium", 2), ("Large", 3), ("Block", 5)):
            cost = size * (1 if colour == "Void" else 2)
            crystal = "Ingredient_Crystal_" + colour
            process("Crushing", f"Rock_Crystal_{colour}_{shape}", crystal, give=max(1, cost - 1),
                    extra=(crystal, 1) if cost > 1 else None, chance=.5 if cost > 1 else 1, seconds=4 + size)
    for gem, colour in (("Diamond", "White"), ("Emerald", "Green"), ("Ruby", "Red"), ("Sapphire", "Blue"),
                        ("Topaz", "Yellow"), ("Voidstone", "Void"), ("Zephyr", "Cyan")):
        crystal = "Ingredient_Crystal_" + colour
        process("Crushing", "Rock_Gem_" + gem, crystal, give=2, extra=(crystal, 1), chance=.5, seconds=10)
    return out


if __name__ == "__main__":
    import json
    from build import CIRCUITRY, KINETIC, recipe

    for root, recipes in ((KINETIC, fan_processing(recipe)), (CIRCUITRY, quarry_pulverizing(recipe))):
        for name, data in recipes.items():
            path = root / f"{name}.json"
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")
