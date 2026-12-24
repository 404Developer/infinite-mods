"""Craft a growth charm and a water-hatched flying companion."""


def companion(recipe):
    jobs = {}
    for output, base, additive in (
        ("Gilded_Blossom", "Plant_Flower_Common_Yellow", "Circuitry_Nugget_Gold"),
        ("Sky_Cocoon", "Soil_Sand_Ashen", "Ingredient_Water_Essence"),
    ):
        data = recipe("Circuitry_Assembler", base, 1, [("Circuitry_" + output, 1)], 2.4)
        data["Input"].append({"ItemId": additive, "Quantity": 3})
        jobs["Companions/Circuitry_Companion_" + output] = data
    return jobs


if __name__ == "__main__":
    from build import CIRCUITRY, recipe, write
    write(CIRCUITRY / "Companions", {k.split("/")[-1]: v for k, v in companion(recipe).items()})
