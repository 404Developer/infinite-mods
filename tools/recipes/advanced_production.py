"""Quarry milling, powder metallurgy, wet separation and paired workshop fittings."""

from fan_processing import quarry_grinding


def advanced_production(recipe):
    jobs = {}

    def add(machine, name, seconds, inputs, *products, fluid=None):
        job = recipe("Circuitry_" + machine, *inputs[0], list(products), seconds, fluid=fluid)
        job["Input"].extend({"ItemId": item, "Quantity": n} for item, n in inputs[1:])
        key = f"Production/{machine}/Circuitry_Production_{name}"
        assert key not in jobs
        jobs[key] = job

    # One pass breaks the stone and a second grades its gravel. Keep the quarry colours.
    for source, product in quarry_grinding():
        add("Grinder", source, 1.5, [(source, 1)], (product, 1))
    add("Grinder", "Charcoal", 1.5, [("Ingredient_Charcoal", 1)], ("Circuitry_Carbon_Dust", 1))
    for machine, duration in (("Pulverizer", 2.5), ("Grinder", 1.5)):
        for stone in ("Shale", "Shale_Cobble"):
            add(machine, f"{machine}_{stone}", duration, [("Rock_" + stone, 1)],
                ("Soil_Gravel", 1), ("Circuitry_Carbon_Dust", 1))

    for crop, count, fluid in (("Carrot", 4, ("Biofuel", 300)), ("Pumpkin", 2, ("Biofuel", 400)),
                               ("Potato", 4, ("Biofuel", 500)), ("Tomato", 4, ("Water", 500))):
        add("Centrifuge", crop, 3, [(f"Plant_Crop_{crop}_Item", count)], ("Ingredient_Fibre", 1), fluid=fluid)
    add("Centrifuge", "Rice", 4, [("Plant_Crop_Rice_Item", 5)], ("Ingredient_Fibre", 2), fluid=("Biofuel", 500))
    add("Washing", "Quartz", 4, [("Soil_Quartzite_Gravel", 2)], ("Circuitry_Silicon", 2), ("Soil_Sand_White", 1))
    add("Washing", "Clay", 3, [("Soil_Mud", 2)], ("Soil_Clay", 1), ("Soil_Sand", 1))

    # No two-ingredient casting contains a crystal that can start the older single-input cast.
    def alloy(name, product, count, first, second, seconds=3.2):
        add("Foundry", name, seconds, [(first, 1), (second, 1)], ("Circuitry_Ingot_" + product, count))

    steel = "Circuitry_Ingot_Steel"
    alloy("Rose_Gold", "Rose_Gold", 2, "Circuitry_Dust_Copper", "Circuitry_Dust_Gold")
    alloy("Tool_Steel", "Tool_Steel", 1, steel, "Circuitry_Dust_Thorium")
    alloy("Mirror_Alloy", "Mirror_Alloy", 2, "Ingredient_Bar_Silver", "Circuitry_Dust_Mithril", 4)
    for name, powder, binder in (
        ("Steel", "Iron", "Circuitry_Carbon_Dust"),
        ("Electrum", "Gold", "Ingredient_Crystal_Red"),
        ("Spring_Steel", "Iron", "Circuitry_Plant_Resin"),
        ("Carbide", "Cobalt", "Circuitry_Carbon_Sheet"),
        ("Arc_Alloy", "Cobalt", "Ingredient_Crystal_Green"),
        ("Silvered_Adamantite", "Adamantite", "Circuitry_Dust_Silver"),
    ):
        alloy("Powder_" + name, name, 1, "Circuitry_Dust_" + powder, binder, 4)

    # Each combined module uses a complete pair of fittings and one new alloy.
    def assemble(product, quantity, seconds, *inputs):
        add("Assembler", product, seconds, [("Circuitry_" + name, count) for name, count in inputs],
            ("Circuitry_" + product, quantity))

    assembly = ("Processing_Module", 1)
    assemble("Recovery_Module", 1, 4.8, assembly, ("Yield_Module", 1), ("Ingot_Tool_Steel", 1))
    assemble("Tandem_Module", 1, 4.8, assembly, ("Efficiency_Module", 1), ("Ingot_Rose_Gold", 1))
    assemble("Control_Module", 2, 3.2, ("Ingot_Rose_Gold", 1), ("Power_Switch", 1), ("Processor", 1))
    assemble("Harvest_Module", 2, 3.2, ("Ingot_Tool_Steel", 2), ("Servo_Motor", 1), ("Optic_Lens", 1))
    assemble("Fluid_Module", 2, 3.2, ("Ingot_Tool_Steel", 1), ("Fluid_Pipe", 4), ("Fluid_Attachment", 1))
    assemble("Inventory_Module", 2, 3.2, ("Ingot_Rose_Gold", 1), ("Item_Pipe", 4), ("Logic_Board", 1))
    assemble("Processing_Module", 2, 4.8, ("Ingot_Tool_Steel", 2), ("Processor", 2), ("Servo_Motor", 2))
    assemble("Yield_Module", 2, 4.8, ("Ingot_Mirror_Alloy", 1), ("Carbon_Lattice", 1), ("Servo_Motor", 2))
    assemble("Range_Module", 2, 3.2, ("Ingot_Mirror_Alloy", 1), ("Silicon", 2), ("Cable", 4))
    assemble("Optic_Lens", 4, 3.6, ("Ingot_Mirror_Alloy", 1), ("Carbon_Fibre", 2), ("Silicon", 2))
    assemble("Solar_Cell", 8, 3.6, ("Ingot_Mirror_Alloy", 1), ("Optic_Lens", 2), ("Logic_Board", 1))
    assemble("Field_Winding", 8, 2.4, ("Ingot_Rose_Gold", 1), ("Ingot_Steel", 1), ("Cable", 4))
    assemble("Piston", 6, 2.4, ("Ingot_Tool_Steel", 2), ("Field_Winding", 1), ("Plastic", 1))
    assemble("Superconductor", 6, 4.8, ("Ingot_Rose_Gold", 2), ("Ingot_Mirror_Alloy", 1),
             ("Insulated_Sleeve", 1), ("Power_Switch", 1))
    return jobs
