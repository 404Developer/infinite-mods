"""Production runs of building parts on the four-slot Assembler."""


def fittings(recipe):
    finishes = {
        "Enamel": "Circuitry_Plastic",
        "Graphite": "Circuitry_Carbon_Sheet",
        "Hazard": "Circuitry_Ingot_Spring_Steel",
        "Marine": "Circuitry_Ingot_Arc_Alloy",
        "Violet": "Circuitry_Ingot_Electrum",
        "Jade": "Circuitry_Ingot_Carbide",
    }
    iron, copper = "Ingredient_Bar_Iron", "Ingredient_Bar_Copper"
    iron_dust, copper_dust = "Circuitry_Dust_Iron", "Circuitry_Dust_Copper"
    cyan = "Ingredient_Crystal_Cyan"
    jobs = {}

    def batch(name, count, seconds, first, *rest):
        job = recipe("Circuitry_Assembler", *first, [("Circuitry_" + name, count)], seconds)
        job["Input"].extend({"ItemId": item, "Quantity": qty} for item, qty in rest)
        jobs["Assembling/Circuitry_Assembling_Fitting_" + name] = job

    # The first complete recipe starts even while a pipe is still loading other
    # slots. Give each job a distinct set of stock, independent of stack sizes.
    # Iron dust keeps casings separate from frame and piston lines. One fibre
    # binds a whole run of slabs so a lone casing never starts the saw.
    for theme, finish in finishes.items():
        line = theme + "_"
        base = "Circuitry_" + line
        casing, slab, pillar = base + "Casing", base + "Slab", base + "Pillar"
        batch(line + "Casing", 8, 2.4, (iron_dust, 2), (finish, 1))
        batch(line + "Slab", 16, 2.4, (casing, 8), ("Ingredient_Fibre", 1))
        batch(line + "Stairs", 4, 1.2, (casing, 2), (slab, 2))
        batch(line + "Pillar", 4, 1.2, (slab, 4), (iron, 1))
        batch(line + "Girder", 3, 1.2, (casing, 1), (iron, 1))
        batch(line + "Railing", 6, 1.2, (slab, 4), (copper, 1))
        batch(line + "Walkway", 4, 1.2, (casing, 1), (copper, 1))
        batch(line + "Vent", 2, 1.2, (casing, 1), (finish, 1))
        batch(line + "Pane", 2, 1.2, (base + "Window", 1))
        batch(line + "Window", 4, 1.2, (casing, 1), (cyan, 1))
        batch(line + "Corner_Rail", 1, 1.2, (base + "Railing", 1))
        batch(line + "Brace", 2, 1.2, (base + "Girder", 1))
        batch(line + "Grate", 3, 1.2, (casing, 1), (iron_dust, 1))
        batch(line + "Strip_Light", 4, 1.2, (base + "Walkway", 4), (cyan, 1))
        batch(line + "Service_Shutter", 2, 2.4, (pillar, 4), (copper, 1))
        batch(line + "Floor_Hatch", 2, 2.4, (pillar, 4), (copper_dust, 1))
    return jobs
