"""Crystal feedstock, dry recovery and precision assembly from the refinery tower."""


def prism_processing(recipe):
    jobs = {}

    def grind(source, count, seconds, *outputs):
        key = "Pulverizing/Recovery/Circuitry_Pulverizing_" + source
        assert key not in jobs
        jobs[key] = recipe("Circuitry_Pulverizer", source, count, list(outputs), seconds)

    # Two dusts per green crystal makes the industrial chiller a renewable starting point.
    for colour in ("Green", "Cyan", "Red", "Blue", "Purple", "Pink", "White", "Yellow"):
        grind("Ingredient_Crystal_" + colour, 1, 2.5, ("Circuitry_Prism_Dust", 2 if colour == "Green" else 1))

    # One loose fine in, one loose fine out. Three washed crystals return four powders
    # after the existing nine-piece packer runs. Keeping the foundry saves material.
    for metal in ("Adamantite", "Cobalt", "Copper", "Gold", "Iron", "Mithril", "Onyxium", "Prisma", "Silver", "Thorium"):
        fine = "Circuitry_Dust_Small_" + metal
        grind("Circuitry_Concentrate_Small_" + metal, 1, 1.5, (fine, 1))
        grind("Circuitry_Crystal_" + metal, 1, 3, ("Circuitry_Dust_" + metal, 1), (fine, 3))

    # Salvage only part of each original metal. No binding agent comes back.
    for alloy, returns in (
        ("Steel", (("Iron", 6),)),
        ("Spring_Steel", (("Iron", 5),)),
        ("Carbide", (("Cobalt", 6),)),
        ("Electrum", (("Gold", 6),)),
        ("Arc_Alloy", (("Cobalt", 6),)),
        ("Rose_Gold", (("Copper", 3), ("Gold", 3))),
        ("Tool_Steel", (("Iron", 5), ("Thorium", 5))),
        ("Mirror_Alloy", (("Silver", 3), ("Mithril", 3))),
        ("Silvered_Adamantite", (("Silver", 6), ("Adamantite", 6))),
    ):
        grind("Circuitry_Ingot_" + alloy, 1, 3.5,
              *(("Circuitry_Dust_Small_" + metal, n) for metal, n in returns))

    def assemble(stage, product, count, seconds, *ingredients):
        key = "Assembling/Circuitry_Prism_" + product
        job = recipe("Circuitry_Assembler", "Circuitry_Prism_" + stage, 1, [("Circuitry_" + product, count)], seconds)
        job["Input"].extend({"ItemId": "Circuitry_" + item, "Quantity": n} for item, n in ingredients)
        jobs[key] = job

    assemble("Gel", "Optic_Lens", 3, 3.6, ("Carbon_Fibre", 2), ("Silicon", 2))
    assemble("Wafer", "Processor", 3, 4, ("Logic_Board", 2), ("Dust_Copper", 1))
    assemble("Matrix", "Prism_Array", 4, 5, ("Logic_Array", 1), ("Carbon_Lattice", 1), ("Ingot_Silvered_Adamantite", 1))
    return jobs
