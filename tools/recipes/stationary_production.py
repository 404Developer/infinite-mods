"""Salvage masonry, sift the chips in a mill, or bind fresh paving in a heated basin."""

from __future__ import annotations

ROCKS = {
    "Stone": "Sand", "Aqua": "Sand_White", "Basalt": "Sand_Ashen", "Calcite": "Sand_White",
    "Chalk": "Sand_White", "Quartzite": "Sand_White", "Slate": "Sand_Ashen", "Volcanic": "Sand_Red",
}


def stationary_production(recipe) -> dict[str, dict]:
    jobs = {}
    for rock, sand in ROCKS.items():
        gravel = "Soil_Gravel" if rock == "Stone" else f"Soil_{rock}_Gravel"
        chips = f"Rubble_{rock}"
        smooth = f"Rock_{rock}_Brick_Smooth"

        # Crushing reclaims the aggregate. A new batch still needs fresh clay, water and heat.
        for block in (f"Rock_{rock}_Brick", smooth):
            grind = recipe("Kinetic_Crushing", block, 1, [(gravel, 1), (chips, 1)], 6)
            grind["Output"][1]["Metadata"] = {"Chance": .5}
            jobs[f"Crushing/Kinetic_Crushing_Reclaim_{block}"] = grind

        # Calcite chips already have a dedicated milling route for brass production.
        if rock != "Calcite":
            sift = recipe("Kinetic_Millstone", chips, 4, [(f"Soil_{sand}", 1), (gravel, 1)], 3)
            sift["Output"][1]["Metadata"] = {"Chance": .25}
            jobs[f"Milling/Kinetic_Milling_Sift_{rock}"] = sift

        bind = recipe("Kinetic_Liquid_Mixing", gravel, 2, [(smooth, 2)], 5)
        bind["Input"].extend([
            {"ItemId": "Soil_Clay", "Quantity": 1},
            {"ItemId": "Infinite_Canister_Water", "Quantity": 1, "Metadata": {"Millibuckets": 250}},
        ])
        bind["BenchRequirement"][0]["Categories"] = ["Heated"]
        jobs[f"Mixing/Kinetic_Liquid_Mixing_Paving_{rock}"] = bind
    return jobs


def stationary_pulverizing(recipe) -> dict[str, dict]:
    # The electric line is faster but has no sieve to catch a second product.
    return {
        f"Pulverizing/Circuitry_Pulverizing_Sift_{rock}": recipe(
            "Circuitry_Pulverizer", f"Rubble_{rock}", 4, [(f"Soil_{sand}", 1)], 2.5
        )
        for rock, sand in ROCKS.items() if rock != "Calcite"
    }
