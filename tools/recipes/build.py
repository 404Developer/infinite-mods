"""Generates the Infinite machines' recipes, and some for the Workbench.

    python tools/recipes/build.py

A machine's is an ordinary Hytale recipe whose bench is the machine's name (docs/standard.md), so
packs can add to them or replace them by file name. They are generated because there are many alike:
one for every flower, say. The output is committed, so building the mods doesn't need Python.
"""

from __future__ import annotations

import json
from pathlib import Path

from recipe_inputs import ingredient

ROOT = Path(__file__).resolve().parents[2]
KINETIC = ROOT / "mods/kinetic/src/main/resources/Server/Item/Recipes/Infinite/Kinetic"
CIRCUITRY = ROOT / "mods/circuitry/src/main/resources/Server/Item/Recipes/Infinite/Circuitry"


def recipe(machine: str | tuple[str, ...], item: str, count: int, made: list[tuple[str, int]], seconds: float,
           *, fluid: tuple[str, int] | None = None) -> dict:
    """What a machine, or each of several, makes of so many of an item: (what, how many), one or more."""
    out = [{"ItemId": what, "Quantity": many} for what, many in made]
    primary = out[0]
    if fluid:
        # A processing instruction on the recipe preview only. The solids must stack with ordinary items.
        primary = dict(primary, Metadata={"CircuitryFluid": {"Id": fluid[0], "Amount": fluid[1]}})
    return {
        "Input": [ingredient(item, count)],
        "PrimaryOutput": primary,
        "Output": out,
        "BenchRequirement": [{"Type": "Processing", "Id": one} for one in ((machine,) if isinstance(machine, str) else machine)],
        "TimeSeconds": seconds,
    }


# --- Kinetic: the millstone ---------------------------------------------------------------------

# (what it's called, how many of what, how many of what it makes, seconds)
MILLING = [
    # Wheat takes ten to make a flour by hand.
    ("Wheat", 5, "Plant_Crop_Wheat_Item", 1, "Ingredient_Flour", 5),
    ("Salt", 1, "Rock_Salt", 10, "Ingredient_Salt", 5),
    ("Stone", 1, "Rock_Stone", 1, "Soil_Gravel", 4),
    ("Cobblestone", 1, "Rock_Stone_Cobble", 1, "Soil_Gravel", 4),
    ("Gravel", 1, "Soil_Gravel", 1, "Soil_Sand", 4),
    ("Sandstone", 1, "Rock_Sandstone", 1, "Soil_Sand", 4),
    ("Sandstone_Cobble", 1, "Rock_Sandstone_Cobble", 1, "Soil_Sand", 4),
    ("Sandstone_Red", 1, "Rock_Sandstone_Red", 1, "Soil_Sand_Red", 4),
    ("Sandstone_Red_Cobble", 1, "Rock_Sandstone_Red_Cobble", 1, "Soil_Sand_Red", 4),
    ("Sandstone_White", 1, "Rock_Sandstone_White", 1, "Soil_Sand_White", 4),
    ("Sandstone_White_Cobble", 1, "Rock_Sandstone_White_Cobble", 1, "Soil_Sand_White", 4),
]

# The petals each flower grinds to: the ones it's salvaged for, but six of them where a Salvager's
# Workbench gets four.
PETALS = 6
PETAL_SECONDS = 2
FLOWERS = {
    "Black": ["Orchid_Poisoned"],
    "Blue": ["Common_Blue", "Common_Blue2", "Flax_Blue", "Orchid_Blue", "Tall_Blue", "Water_Blue"],
    "Cyan": ["Common_Cyan", "Common_Cyan2", "Orchid_Cyan"],
    "Green": ["Common_Lime", "Common_Lime2", "Hemlock", "Water_Duckweed", "Water_Green"],
    "Orange": ["Common_Orange", "Common_Orange2", "Flax_Orange", "Orchid_Orange", "Poisoned_Orange"],
    "Pink": ["Common_Pink", "Common_Pink2", "Common_Poisoned2", "Flax_Pink", "Orchid_Pink", "Tall_Pink"],
    "Purple": ["Common_Purple", "Common_Purple2", "Common_Violet", "Common_Violet2", "Flax_Purple", "Orchid_Purple", "Tall_Purple", "Water_Purple"],
    "Red": ["Common_Grey2", "Common_Poisoned", "Common_Red", "Common_Red2", "Orchid_Red", "Tall_Red", "Water_Red"],
    "White": ["Common_Grey", "Common_White", "Common_White2", "Flax_White", "Orchid_White", "Water_White"],
    "Yellow": ["Common_Yellow", "Common_Yellow2", "Flax_Yellow", "Orchid_Yellow", "Tall_Yellow"],
}


def milling() -> dict[str, dict]:
    out = {}
    for name, count, item, made_count, made, seconds in MILLING:
        out[f"Milling/Kinetic_Milling_{name}"] = recipe("Kinetic_Millstone", item, count, [(made, made_count)], seconds)
    for colour, flowers in FLOWERS.items():
        for flower in flowers:
            out[f"Milling/Flowers/Kinetic_Milling_Flower_{flower}"] = recipe(
                "Kinetic_Millstone", f"Plant_Flower_{flower}", 1, [(f"Plant_Petals_{colour}", PETALS)], PETAL_SECONDS
            )
    return out


# --- Kinetic: the press --------------------------------------------------------------------------

# The metals that the press flattens the bars of.
PLATES = ("Bronze", "Copper", "Gold", "Iron")
# A press takes a stroke to press a thing, however long that is: this is for other machines.
PRESSING_SECONDS = 2
# What plates save metal on: (how many of what, what they're made of).
WITH_PLATES = {
    "Chute": (8, [("Kinetic_Plate_Iron", 2)]),
    "Dynamo": (1, [("Kinetic_Plate_Copper", 2), ("Kinetic_Plate_Iron", 2)]),
    "Large_Cogwheel": (1, [("Kinetic_Cogwheel", 1), ("Kinetic_Plate_Bronze", 1)]),
}


def pressing() -> dict[str, dict]:
    return {
        f"Pressing/Kinetic_Pressing_Plate_{metal}": recipe("Kinetic_Press", f"Ingredient_Bar_{metal}", 1, [(f"Kinetic_Plate_{metal}", 1)], PRESSING_SECONDS)
        for metal in PLATES
    }


# --- Kinetic: washing, by air blown through water -----------------------------------------------

# A fan's air washes things as it blows through water: these say what each becomes. The fan takes as
# long over anything, so the time is for other machines.
WASHING = "Kinetic_Washing"
WASHING_SECONDS = 7.5
# (what it's called, what's washed, what it becomes)
WASHED = [
    ("Flour", "Ingredient_Flour", "Ingredient_Dough"),
    ("Stone_Mossy", "Rock_Stone_Mossy", "Rock_Stone"),
    ("Stone_Brick_Mossy", "Rock_Stone_Brick_Mossy", "Rock_Stone_Brick"),
    ("Stone_Cobble_Mossy", "Rock_Stone_Cobble_Mossy", "Rock_Stone_Cobble"),
    ("Stone_Cobble_Mossy_Half", "Rock_Stone_Cobble_Mossy_Half", "Rock_Stone_Cobble_Half"),
    ("Rubble_Stone_Mossy", "Rubble_Stone_Mossy", "Rubble_Stone"),
    ("Rubble_Stone_Mossy_Medium", "Rubble_Stone_Mossy_Medium", "Rubble_Stone_Medium"),
    ("Gravel_Mossy", "Soil_Gravel_Mossy", "Soil_Gravel"),
    ("Gravel_Mossy_Half", "Soil_Gravel_Mossy_Half", "Soil_Gravel_Half"),
    ("Mud_Dry", "Soil_Mud_Dry", "Soil_Mud"),
    ("Dirt_Dry", "Soil_Dirt_Dry", "Soil_Dirt"),
    ("Dirt_Burnt", "Soil_Dirt_Burnt", "Soil_Dirt"),
]
# The game's dyed wool, which washes white.
WOOL = (
    "Black", "Blue", "Blue_Light", "Cyan", "Cyan_Light", "Gray", "Gray_Light", "Green", "Green_Light",
    "Orange", "Orange_Light", "Pink", "Pink_Light", "Purple", "Purple_Light", "Red", "Red_Light", "Yellow", "Yellow_Light",
)


def washing() -> dict[str, dict]:
    out = {f"Washing/Kinetic_Washing_{name}": recipe(WASHING, item, 1, [(made, 1)], WASHING_SECONDS) for name, item, made in WASHED}
    for colour in WOOL:
        out[f"Washing/Wool/Kinetic_Washing_Wool_{colour}"] = recipe(WASHING, f"Cloth_Block_Wool_{colour}", 1, [("Cloth_Block_Wool_White", 1)], WASHING_SECONDS)
    return out


# --- Kinetic: the mixer --------------------------------------------------------------------------

MIXER = "Kinetic_Mixer"
# A bucket of water: what it's called in a recipe, and what's left of it.
WATER = "*Container_Bucket_State_Filled_Water"
BUCKET = "Container_Bucket"


def mix(ingredients: list[tuple[str, int]], made: list[tuple[str, int]], heat: str | None = None) -> dict:
    """What a mixer makes of things in its basin, as hot as the basin has to be (docs/standard.md).
    It doesn't say how long it takes, so it takes as long as most."""
    out = [{"ItemId": what, "Quantity": many} for what, many in made]
    bench = {"Type": "Processing", "Id": MIXER}
    if heat is not None:
        bench["Categories"] = [heat]
    return {
        "Input": [{"ItemId": item, "Quantity": count} for item, count in ingredients],
        "PrimaryOutput": out[0],
        "Output": out,
        "BenchRequirement": [bench],
    }


def mixing() -> dict[str, dict]:
    return {
        # Two metals, heated, make twice as much of an alloy.
        "Mixing/Kinetic_Mixing_Bar_Bronze": mix([("Ingredient_Bar_Copper", 1), ("Ingredient_Bar_Iron", 1)], [("Ingredient_Bar_Bronze", 2)], "Heated"),
        # A bucket of water wets four dirt, and is left empty.
        "Mixing/Kinetic_Mixing_Mud": mix([("Soil_Dirt", 4), (WATER, 1)], [("Soil_Mud", 4), (BUCKET, 1)]),
    }


# --- Kinetic: crushing wheels -------------------------------------------------------------------

CRUSHING = "Kinetic_Crushing"
# How long each ore takes to crush, in seconds: the deeper its metal, the longer. A lone ore goes
# through a gap much sooner than that, and a stack of them sooner than one at a time.
CRUSHING_SECONDS = {
    "Copper": 12.5, "Gold": 12.5, "Iron": 12.5, "Silver": 12.5,
    "Cobalt": 17.5, "Thorium": 17.5,
    "Adamantite": 20, "Mithril": 20, "Onyxium": 20, "Prisma": 20,
}
# An ore crushes to one crushed ore, and three times in four to another (MachineRecipes.CHANCE).
SECOND_CHANCE = 0.75
# The game's ore blocks, by metal: the rock each is set in. An ore block crushes as its ore does,
# and one time in eight gives up a bit of its rock too: what mining it drops besides its ore.
ORE_BLOCKS = {
    "Adamantite": ("Magma",),
    "Cobalt": ("Shale", "Slate"),
    "Copper": ("Sandstone", "Shale", "Stone"),
    "Gold": ("Basalt", "Calcite", "Sandstone", "Shale", "Stone", "Volcanic"),
    "Iron": ("Basalt", "Sandstone", "Shale", "Slate", "Stone", "Volcanic"),
    "Mithril": ("Stone",),
    "Silver": ("Basalt", "Sandstone", "Shale", "Slate", "Stone", "Volcanic"),
    "Thorium": ("Mud", "Sandstone"),
}
ROCK_CHANCE = 0.125
# What mining an ore block drops besides its ore: its rock's cobble, but for these.
ROCK_DROPS = {"Magma": "Rock_Magma_Cooled", "Calcite": "Rock_Calcite", "Mud": "Soil_Dirt"}


def crushing() -> dict[str, dict]:
    out = {}

    def crush(name, item, seconds, made):
        out[f"Crushing/{name}"] = {
            "Input": [{"ItemId": item, "Quantity": 1}],
            "PrimaryOutput": made[0],
            "Output": made,
            "BenchRequirement": [{"Type": "Processing", "Id": CRUSHING}],
            "TimeSeconds": seconds,
        }

    for metal, seconds in CRUSHING_SECONDS.items():
        crushed = f"Kinetic_Crushed_{metal}"
        made = [{"ItemId": crushed, "Quantity": 1}, {"ItemId": crushed, "Quantity": 1, "Metadata": {"Chance": SECOND_CHANCE}}]
        crush(f"Kinetic_Crushing_Ore_{metal}", f"Ore_{metal}", seconds, made)
        for rock in ORE_BLOCKS.get(metal, ()):
            drop = ROCK_DROPS.get(rock, f"Rock_{rock}_Cobble")
            crush(f"Kinetic_Crushing_Ore_{metal}_{rock}", f"Ore_{metal}_{rock}", seconds, made + [{"ItemId": drop, "Quantity": 1, "Metadata": {"Chance": ROCK_CHANCE}}])
        # Crushed ore smelts to a bar, in the time that its ore does.
        out[f"Smelting/Kinetic_Smelting_Crushed_{metal}"] = recipe("Furnace", crushed, 1, [(f"Ingredient_Bar_{metal}", 1)], ORES[metal])
    return out


def cutting() -> dict[str, dict]:
    """Keep the family of the log through both passes, even for trees added by other packs."""
    out = {}
    for wood in ("Blackwood", "Darkwood", "Deadwood", "Drywood", "Goldenwood", "Greenwood", "Hardwood", "Lightwood", "Redwood", "Softwood", "Tropicalwood"):
        blank = f"Kinetic_Stripped_{wood}"
        strip = recipe("Kinetic_Mechanical_Saw", "", 1, [(blank, 1)], 2.5)
        strip["Input"] = [{"ResourceTypeId": f"Wood_{wood}_Trunk", "Quantity": 1}]
        out[f"Cutting/Kinetic_Stripping_{wood}"] = strip
        out[f"Cutting/Kinetic_Sawing_{wood}"] = recipe("Kinetic_Mechanical_Saw", blank, 1, [(f"Wood_{wood}_Planks", 6)], 2.5)
    return out


def crafting() -> dict[str, dict]:
    """Other ways to make things at the Workbench, besides the ones in their own files."""
    out = {}
    # Bronze, which the game has no recipe for, and so many machines take: a mixer makes twice as
    # much of it.
    bronze = {"ItemId": "Ingredient_Bar_Bronze", "Quantity": 1}
    out["Crafting/Kinetic_Crafting_Bar_Bronze"] = {
        "Input": [{"ItemId": "Ingredient_Bar_Copper", "Quantity": 1}, {"ItemId": "Ingredient_Bar_Iron", "Quantity": 1}],
        "PrimaryOutput": bronze,
        "Output": [bronze],
        "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
    }
    for name, (count, of) in WITH_PLATES.items():
        made = {"ItemId": f"Kinetic_{name}", "Quantity": count}
        out[f"Crafting/Kinetic_Crafting_{name}_Plates"] = {
            "Input": [{"ItemId": item, "Quantity": quantity} for item, quantity in of],
            "PrimaryOutput": made,
            "Output": [made],
            "OutputQuantity": count,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    return out


# --- Circuitry: the pulverizer -------------------------------------------------------------------

PULVERIZER = "Circuitry_Pulverizer"
PULVERIZING_SECONDS = 2.5
# How many small dusts an ore makes besides its dust, and how many of those make a dust.
SMALL_DUSTS = 3
PACKED = 9
# The metals that the game has ores of, and how many seconds a furnace takes to smelt each.
ORES = {
    "Adamantite": 20,
    "Cobalt": 18,
    "Copper": 10,
    "Gold": 10,
    "Iron": 14,
    "Mithril": 30,
    "Onyxium": 4,
    "Prisma": 4,
    "Silver": 4,
    "Thorium": 18,
}


def ore_milling_time(metal: str) -> float:
    return 3.75 if metal == "Silver" else PULVERIZING_SECONDS


def pulverizing() -> dict[str, dict]:
    out = {}

    def pulverize(name, item, count, made, seconds=PULVERIZING_SECONDS):
        out[f"Pulverizing/{name}"] = recipe(PULVERIZER, item, count, made, seconds)

    for metal in ORES:
        dust, small = f"Circuitry_Dust_{metal}", f"Circuitry_Dust_Small_{metal}"
        pulverize(f"Ores/Circuitry_Pulverizing_Ore_{metal}", f"Ore_{metal}", 1,
                  [(dust, 1), (small, SMALL_DUSTS)], ore_milling_time(metal))
        pulverize(f"Bars/Circuitry_Pulverizing_Bar_{metal}", f"Ingredient_Bar_{metal}", 1, [(dust, 1)])
        # It packs its own small dusts, and any that are put in it.
        out[f"Packing/Circuitry_Packing_Dust_{metal}"] = recipe(
            (PULVERIZER, "Circuitry_Packing"), small, PACKED, [(dust, 1)], PULVERIZING_SECONDS
        )
    # It grinds all that a millstone does.
    for name, count, item, made_count, made, _ in MILLING:
        pulverize(f"Circuitry_Pulverizing_{name}", item, count, [(made, made_count)])
    for colour, flowers in FLOWERS.items():
        for flower in flowers:
            pulverize(f"Flowers/Circuitry_Pulverizing_Flower_{flower}", f"Plant_Flower_{flower}", 1, [(f"Plant_Petals_{colour}", PETALS)])
    return out


# --- Circuitry: the grinder and assembler ---------------------------------------------------------

# A second metal occurs in each deposit. The same pairing applies to the rock and to the loose ore.
SECONDARY = {
    "Adamantite": "Thorium", "Cobalt": "Iron", "Copper": "Gold", "Gold": "Copper", "Iron": "Cobalt",
    "Mithril": "Silver", "Onyxium": "Prisma", "Prisma": "Onyxium", "Silver": "Gold", "Thorium": "Copper",
}
GRINDER = "Circuitry_Grinder"
GRIND_SECONDS = 1.5


def grinding() -> dict[str, dict]:
    out = {}
    for metal in ORES:
        extra = SECONDARY[metal]
        full = f"Circuitry_Concentrate_{metal}"
        bits = f"Circuitry_Concentrate_Small_{metal}"
        dust = f"Circuitry_Dust_{metal}"
        out[f"Grinding/Ores/Circuitry_Grinding_Ore_{metal}"] = recipe(
            GRINDER, f"Ore_{metal}", 1, [(full, 1), (bits, 3), (f"Circuitry_Concentrate_Small_{extra}", 3)], GRIND_SECONDS
        )
        out[f"Grinding/Bars/Circuitry_Grinding_Bar_{metal}"] = recipe(
            GRINDER, f"Ingredient_Bar_{metal}", 1, [(dust, 1)], GRIND_SECONDS
        )
        out[f"Packing/Circuitry_Packing_Concentrate_{metal}"] = recipe(
            (GRINDER, "Circuitry_Packing"), bits, PACKED, [(full, 1)], GRIND_SECONDS
        )
        # This route to the furnace works without a centrifuge.
        out[f"Pulverizing/Circuitry_Pulverizing_Concentrate_{metal}"] = recipe(
            PULVERIZER, full, 1, [(dust, 1)], PULVERIZING_SECONDS
        )
        for block in [f"Circuitry_Seam_{metal}", *(f"Ore_{metal}_{rock}" for rock in ORE_BLOCKS.get(metal, ()))]:
            out[f"Grinding/Blocks/Circuitry_Grinding_{block}"] = recipe(
                GRINDER, block, 1, [(f"Ore_{metal}", 2), (f"Ore_{extra}", 1)], GRIND_SECONDS
            )
            out[f"Pulverizing/Blocks/Circuitry_Pulverizing_{block}"] = recipe(
                PULVERIZER, block, 1, [(f"Ore_{metal}", 2)], ore_milling_time(metal)
            )
    for name, count, item, made_count, made, _ in MILLING:
        out[f"Grinding/Circuitry_Grinding_{name}"] = recipe(GRINDER, item, count, [(made, made_count)], 3)
    for colour, flowers in FLOWERS.items():
        for flower in flowers:
            out[f"Grinding/Flowers/Circuitry_Grinding_Flower_{flower}"] = recipe(
                GRINDER, f"Plant_Flower_{flower}", 1, [(f"Plant_Petals_{colour}", PETALS)], 3
            )
    return out


def assembling() -> dict[str, dict]:
    """The four inputs may go in any order. Repeated materials can share a slot."""
    iron, copper, crystal = "Ingredient_Bar_Iron", "Ingredient_Bar_Copper", "Ingredient_Crystal_Cyan"
    silicon, plastic = "Circuitry_Silicon", "Circuitry_Plastic"
    sheet, electrum = "Circuitry_Carbon_Sheet", "Circuitry_Ingot_Electrum"
    jobs = {
        "Heating_Coil": (2, 1.2, [(iron, 1), (copper, 3)]),
        "Piston": (2, 1.2, [(iron, 2), (copper, 1), ("Ingredient_Bar_Cobalt", 1)]),
        "Machine_Frame": (2, 2.4, [(iron, 3), (copper, 1)]),
        "Chimney": (1, 1.2, [(iron, 2), ("Rock_Stone_Brick", 2)]),
        "Cable": (12, 1.2, [(copper, 2), ("Ingredient_Fibre", 2)]),
        "Battery": (1, 2.4, [("Circuitry_Machine_Frame", 1), (copper, 1), (crystal, 1), ("Circuitry_Heating_Coil", 1)]),
        "Advanced_Cable": (12, 1.6, [("Circuitry_Cable", 4), (plastic, 1), (electrum, 1)]),
        "Ultimate_Cable": (12, 2.4, [("Circuitry_Advanced_Cable", 4), (sheet, 1), (silicon, 1)]),
        "Solar_Cell": (3, 2.4, [(silicon, 2), (crystal, 1), (copper, 1)]),
        "Battery_Cell": (2, 2.4, [(sheet, 1), (electrum, 1), (crystal, 1)]),
        "Speed_Module": (1, 3.2, [(silicon, 1), (sheet, 1), ("Circuitry_Piston", 1)]),
        "Efficiency_Module": (1, 3.2, [(silicon, 1), (plastic, 1), ("Circuitry_Heating_Coil", 1)]),
        "Capacitor": (1, 4, [("Circuitry_Battery_Cell", 1), (silicon, 1), (electrum, 1)]),
        "Pipe_Booster": (2, 2.4, [("Circuitry_Item_Pipe", 2), (silicon, 1), (electrum, 1)]),
        "Item_Filter": (2, 1.6, [("Circuitry_Item_Pipe", 2), (plastic, 1), ("Ingredient_Fibre", 1)]),
        "Item_Splitter": (2, 1.6, [("Circuitry_Item_Pipe", 3), (sheet, 1), (plastic, 1)]),
        "Machine_Reader": (2, 2.4, [(silicon, 1), (plastic, 1), (crystal, 1)]),
        "Fluid_Attachment": (2, 2.4, [("Circuitry_Fluid_Pipe", 2), (plastic, 1), (copper, 1)]),
    }
    out = {}
    for name, (count, seconds, inputs) in jobs.items():
        made = {"ItemId": f"Circuitry_{name}", "Quantity": count}
        out[f"Assembling/Circuitry_Assembling_{name}"] = {
            "Input": [{"ItemId": item, "Quantity": amount} for item, amount in inputs],
            "PrimaryOutput": made,
            "Output": [made],
            "BenchRequirement": [{"Type": "Processing", "Id": "Circuitry_Assembler"}],
            "TimeSeconds": seconds,
        }
    for name, count, ingredients in (
        ("Cable", 16, [(copper, 2), ("Circuitry_Carbon_Fibre", 1)]),
        ("Machine_Frame", 2, [("Circuitry_Ingot_Steel", 1), (copper, 1)]),
        ("Heating_Coil", 3, [("Circuitry_Ingot_Electrum", 1), (copper, 2)]),
    ):
        job = recipe("Circuitry_Assembler", *ingredients[0], [(f"Circuitry_{name}", count)], jobs[name][1])
        job["Input"].append({"ItemId": ingredients[1][0], "Quantity": ingredients[1][1]})
        out[f"Assembling/Circuitry_Assembling_Reinforced_{name}"] = job
    return out


def refining() -> dict[str, dict]:
    """Separation, washing with a bucket of water, and casting in one or two slots."""
    spin, cast = "Circuitry_Centrifuge", "Circuitry_Foundry"
    powder = "Circuitry_Carbon_Dust"
    out = {
        "Pulverizing/Circuitry_Pulverizing_Charcoal": recipe(PULVERIZER, "Ingredient_Charcoal", 1, [(powder, 1)], 2.5),
        "Separating/Circuitry_Separating_Carbon": recipe(spin, powder, 1, [("Circuitry_Carbon_Fibre", 1)], 1.25),
    }
    # Centrifuge liquid output is held by the machine. Recover the container alongside the solids.
    for label, source, count, solid, amount, seconds, fluid in (
        ("Shale", "Rock_Shale", 1, "Soil_Gravel", 1, 2.5, ("CrudeOil", 250)),
        ("Broken_Shale", "Rock_Shale_Cobble", 1, "Soil_Gravel", 1, 2.5, ("CrudeOil", 250)),
        ("Corn", "Plant_Crop_Corn_Item", 3, "Ingredient_Fibre", 1, 3, ("Biofuel", 250)),
        ("Hay", "Ingredient_Hay", 1, "Ingredient_Fibre", 3, 4, ("Biofuel", 750)),
        ("Dough", "Ingredient_Dough", 1, "Ingredient_Fibre", 2, 4, ("Biofuel", 1000)),
        ("Tar", "Infinite_Canister_CrudeOil", 1, "Circuitry_Carbon_Dust", 1, 4, ("HeavyOil", 750)),
        ("Resin", "Infinite_Canister_Naphtha", 1, "Circuitry_Plastic", 1, 4, ("Diesel", 500)),
        ("Solids", "Infinite_Canister_HeavyOil", 1, "Circuitry_Carbon_Dust", 2, 5, ("Naphtha", 500)),
        ("Polymer", "Infinite_Canister_Biofuel", 1, "Circuitry_Plastic", 1, 4, ("Water", 500)),
        ("Condensate", "Infinite_Canister_Steam", 1, "Ingredient_Salt", 1, 3, ("Water", 1000)),
    ):
        made = [(solid, amount)]
        if source.startswith("Infinite_Canister_"):
            made.append(("Infinite_Canister", 1))
        out[f"Separating/Circuitry_Separation_{label}"] = recipe(spin, source, count, made, seconds, fluid=fluid)
    for metal, second in SECONDARY.items():
        crystal = f"Circuitry_Crystal_{metal}"
        out[f"Separating/Circuitry_Separating_{metal}"] = recipe(
            spin, f"Circuitry_Concentrate_{metal}", 1, [(crystal, 1), (f"Circuitry_Dust_Small_{second}", 3)], 2.5)
        out[f"Washing/Circuitry_Washing_{metal}"] = recipe(
            "Circuitry_Washing", f"Circuitry_Concentrate_{metal}", 1, [(crystal, 2)], 3.75)
        out[f"Casting/Circuitry_Casting_{metal}"] = recipe(cast, crystal, 2, [(f"Ingredient_Bar_{metal}", 3)], 2.5)
    for alloy, bar, other, seconds in (
        ("Steel", "Iron", powder, .8),
        ("Electrum", "Gold", "Ingredient_Crystal_Red", 2.5),
    ):
        job = recipe(cast, f"Ingredient_Bar_{bar}", 1, [(f"Circuitry_Ingot_{alloy}", 1)], seconds)
        job["Input"].append({"ItemId": other, "Quantity": 1})
        out[f"Casting/Circuitry_Casting_{alloy}"] = job
    return out


def smelting() -> dict[str, dict]:
    """A full dust of each industrial metal smelts in ten seconds."""
    return {
        f"Smelting/Circuitry_Smelting_Dust_{metal}": recipe("Furnace", f"Circuitry_Dust_{metal}", 1, [(f"Ingredient_Bar_{metal}", 1)],
                                                          10 if metal in ("Iron", "Cobalt", "Silver") else seconds)
        for metal, seconds in ORES.items()
    }


def metal_recovery() -> dict[str, dict]:
    """A bar, a dust and a concentrate each split into nine stackable pieces."""
    out = {}
    for metal in ORES:
        bar, nugget = f"Ingredient_Bar_{metal}", f"Circuitry_Nugget_{metal}"
        dust, fine = f"Circuitry_Dust_{metal}", f"Circuitry_Dust_Small_{metal}"
        crystal = f"Circuitry_Crystal_{metal}"
        out[f"Smelting/Circuitry_Smelting_Crystal_{metal}"] = recipe("Furnace", crystal, 1, [(bar, 1)], 10)
        out[f"Smelting/Circuitry_Smelting_Nugget_{metal}"] = recipe("Furnace", fine, 1, [(nugget, 1)], 2.5)
        out[f"Pulverizing/Nuggets/Circuitry_Pulverizing_Nugget_{metal}"] = recipe(
            PULVERIZER, nugget, 1, [(fine, 1)], PULVERIZING_SECONDS)
        out[f"Grinding/Nuggets/Circuitry_Grinding_Nugget_{metal}"] = recipe(
            GRINDER, nugget, 1, [(fine, 1)], GRIND_SECONDS)
        for kind, whole, small in (
            ("Bar", bar, nugget),
            ("Dust", dust, fine),
            ("Concentrate", f"Circuitry_Concentrate_{metal}", f"Circuitry_Concentrate_Small_{metal}"),
        ):
            for action, source, count, product, amount in (
                ("Pack", small, PACKED, whole, 1), ("Split", whole, 1, small, PACKED)
            ):
                job = recipe("Workbench", source, count, [(product, amount)], 0)
                del job["TimeSeconds"]
                job["BenchRequirement"] = [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]
                job["OutputQuantity"] = amount
                out[f"Packing/Circuitry_Hand_{action}_{kind}_{metal}"] = job
    return out


def write(folder: Path, recipes: dict[str, dict]) -> None:
    """Writes the recipes, and takes away any from before that aren't among them."""
    wanted = {folder / f"{name}.json" for name in recipes}
    for old in folder.rglob("*.json"):
        # Crafting Wall recipes are maintained separately.
        if folder == KINETIC and old.is_relative_to(folder / "CraftingWall"):
            continue
        # Conduit and Prism Seed art builders own the recipes for their models.
        if folder == CIRCUITRY and (old.is_relative_to(folder / "Conduits")
                                  or old == folder / "Assembling/Circuitry_Assembling_Prism_Seed.json"):
            continue
        if old not in wanted:
            old.unlink()
    for name, data in recipes.items():
        path = folder / f"{name}.json"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"{folder.relative_to(ROOT)}: {len(recipes)} recipes")


if __name__ == "__main__":
    from basin_work import basin_work
    from deploying import deploying
    from fan_processing import fan_processing, quarry_pulverizing
    from core_upgrades import core_upgrades
    from advanced_production import advanced_production
    from fittings import fittings
    from industry_parts import industry_parts
    from saw_cuts import saw_cuts
    from farm_kitchen import farm_kitchen, electric_calcite
    from stationary_production import stationary_production, stationary_pulverizing
    from prism_processing import prism_processing
    from fission_fuel import fission_fuel
    from factory_stock import unpack_stock
    from chemistry import chemistry
    from workshop_batches import workshop_batches
    from workshop_routes import workshop_routes
    from companion import companion
    from material_recovery import material_recovery
    from splice_jobs import splice_jobs

    write(KINETIC, milling() | pressing() | washing() | mixing() | crushing() | cutting() | crafting() | deploying(recipe)
          | basin_work() | saw_cuts(recipe) | fan_processing(recipe) | farm_kitchen() | stationary_production(recipe))
    write(CIRCUITRY, chemistry(recipe) | workshop_batches(recipe) | workshop_routes(recipe) | companion(recipe)
          | fission_fuel(recipe) | unpack_stock(recipe) | pulverizing() | grinding() | assembling() | refining() | smelting()
          | metal_recovery() | material_recovery(recipe) | industry_parts(recipe)
          | core_upgrades(recipe) | fittings(recipe) | quarry_pulverizing(recipe) | advanced_production(recipe)
          | prism_processing(recipe) | splice_jobs(recipe) | electric_calcite() | stationary_pulverizing(recipe))
