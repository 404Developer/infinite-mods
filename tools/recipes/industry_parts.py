"""Plant feedstocks, precision alloys, electrical parts and production runs in the workshop."""


def industry_parts(recipe):
    jobs = {}

    def add(folder, machine, label, product, count, seconds, *ingredients):
        job = recipe("Circuitry_" + machine, *ingredients[0], [("Circuitry_" + product, count)], seconds)
        for part, amount in ingredients[1:]:
            key = "ResourceTypeId" if part == "Wood_Planks" else "ItemId"
            job["Input"].append({key: part, "Quantity": amount})
        jobs[f"{folder}/Circuitry_Industry_{label}"] = job

    # Wheat already makes flour in both machines. Keep that route unambiguous.
    crops = ("Aubergine", "Carrot", "Cauliflower", "Chilli", "Corn", "Cotton", "Lettuce", "Onion",
             "Potato", "Pumpkin", "Rice", "Tomato", "Turnip")
    for machine, folder, seconds in (("Pulverizer", "Pulverizing", 2.5), ("Grinder", "Grinding", 1.5)):
        for crop in crops:
            add(folder, machine, f"{machine}_{crop}", "Biomass", 1, seconds, (f"Plant_Crop_{crop}_Item", 1))
        for source, count in (("Fibre", 1), ("Hay", 16)):
            add(folder, machine, f"{machine}_{source}", "Biomass", count, seconds, (f"Ingredient_{source}", 1))

    def assemble(product, count, seconds, *ingredients):
        add("Assembling", "Assembler", product, product, count, seconds, *ingredients)

    # A water attachment supplies whole buckets. The centrifuge keeps the biofuel in its liquid outlet.
    assemble("Bio_Briquette", 1, 2.4, ("Circuitry_Biomass", 3), ("Wood_Planks", 1))
    jobs["Washing/Circuitry_Industry_Biofuel"] = recipe(
        "Circuitry_Washing", "Circuitry_Biomass", 4, [("Ingredient_Fibre", 1)], 2)
    add("Washing", "Washing", "Plant_Resin", "Plant_Resin", 4, 2.5, ("Circuitry_Bio_Briquette", 4))
    add("Washing", "Washing", "Plastic", "Plastic", 2, 6, ("Circuitry_Plant_Resin", 2))

    iron, cobalt, silver = "Ingredient_Bar_Iron", "Ingredient_Bar_Cobalt", "Ingredient_Bar_Silver"
    cyan, green = "Ingredient_Crystal_Cyan", "Ingredient_Crystal_Green"
    plastic, silicon = "Circuitry_Plastic", "Circuitry_Silicon"
    fibre, sheet = "Circuitry_Carbon_Fibre", "Circuitry_Carbon_Sheet"
    steel, electrum = "Circuitry_Ingot_Steel", "Circuitry_Ingot_Electrum"
    for alloy, metal, binder in (
        ("Spring_Steel", iron, "Circuitry_Plant_Resin"),
        ("Carbide", cobalt, sheet),
        ("Arc_Alloy", cobalt, green),
        ("Silvered_Adamantite", silver, "Ingredient_Bar_Adamantite"),
    ):
        add("Casting", "Foundry", alloy, "Ingot_" + alloy, 1, 2.5, (metal, 1), (binder, 1))

    spring, carbide = "Circuitry_Ingot_Spring_Steel", "Circuitry_Ingot_Carbide"
    arc, silvered = "Circuitry_Ingot_Arc_Alloy", "Circuitry_Ingot_Silvered_Adamantite"
    winding, servo = "Circuitry_Field_Winding", "Circuitry_Servo_Motor"
    board, switch = "Circuitry_Logic_Board", "Circuitry_Power_Switch"
    processor, array = "Circuitry_Processor", "Circuitry_Logic_Array"
    lens, pack = "Circuitry_Optic_Lens", "Circuitry_Power_Pack"
    sleeve, conductor = "Circuitry_Insulated_Sleeve", "Circuitry_Superconductor"

    # Steel and a copper bar already make frames. Copper dust keeps a winding distinct in any feed order.
    assemble("Field_Winding", 6, 1.2, (steel, 1), (cobalt, 2), ("Circuitry_Dust_Copper", 1))
    assemble("Servo_Motor", 2, 1.2, (steel, 1), (cobalt, 1), (winding, 2))
    assemble("Logic_Board", 1, 2.4, (plastic, 1), (fibre, 1), (electrum, 1), ("Ingredient_Crystal_Red", 1))
    assemble("Power_Switch", 1, 3.6, (board, 1), (green, 2), (silver, 1))
    assemble("Processor", 1, 1.2, (board, 1), (silicon, 2))
    assemble("Logic_Array", 1, 2.5, (silvered, 1), (processor, 2))
    assemble("Optic_Lens", 1, 3.6, (carbide, 1), (fibre, 1), (cyan, 2))
    assemble("Power_Pack", 1, 2.4, (electrum, 1), (arc, 1), (steel, 1))
    assemble("Insulated_Sleeve", 1, 2.4, (plastic, 1), (carbide, 1), (cyan, 1))
    assemble("Superconductor", 4, 4.8, (switch, 1), (electrum, 1), (sleeve, 1), (arc, 1))

    # Each larger run has its own inputs. Ordinary runs and Workbench recipes remain available.
    pipe, frame = "Circuitry_Item_Pipe", "Circuitry_Machine_Frame"
    assemble("Machine_Frame", 4, 2.4, (spring, 1), (iron, 1), (plastic, 1))
    assemble("Piston", 4, 2.4, (spring, 1), (servo, 1), (iron, 1))
    assemble("Advanced_Cable", 24, 2.4, ("Circuitry_Cable", 4), (sleeve, 1), ("Ingredient_Bar_Copper", 1))
    assemble("Ultimate_Cable", 24, 2.4, ("Circuitry_Advanced_Cable", 4), (conductor, 1))
    assemble("Solar_Cell", 8, 3.6, (lens, 1), (silicon, 2), (electrum, 1))
    assemble("Speed_Module", 4, 4.8, (array, 1), (servo, 2), (sheet, 1))
    assemble("Efficiency_Module", 4, 4.8, (array, 1), (electrum, 1), (sheet, 1), (plastic, 1))
    assemble("Capacitor", 4, 4.8, (pack, 1), (winding, 2), (sheet, 1))
    assemble("Pipe_Booster", 6, 2.4, (pipe, 3), (servo, 1), (board, 1))
    assemble("Item_Filter", 6, 2.4, (pipe, 3), (processor, 1), ("Ingredient_Fibre", 1))
    assemble("Item_Splitter", 6, 2.4, (pipe, 3), (processor, 1), (servo, 1))
    assemble("Machine_Reader", 6, 3.6, (array, 1), (lens, 1), (plastic, 1))
    assemble("Battery", 3, 3.6, (pack, 1), (frame, 2), (winding, 1))
    assemble("High_Capacity_Battery", 1, 4.8, (pack, 2), (conductor, 1), (frame, 1), (steel, 1))
    assemble("Fluid_Pump", 2, 2.4, (servo, 1), (silicon, 1), (frame, 1), ("Ingredient_Bar_Copper", 1))
    assemble("Bio_Generator", 1, 3.6, ("Circuitry_Fuel_Generator", 1), (winding, 1), (switch, 1), (spring, 1))
    assemble("Steam_Boiler", 2, 3.6, (silicon, 1), (carbide, 1), ("Circuitry_Fluid_Pipe", 2), ("Circuitry_Carbon_Dust", 1))
    assemble("Steam_Turbine", 1, 4.8, (frame, 1), (servo, 1), (winding, 2), (spring, 1))
    assemble("Block_Breaker", 1, 4.8, (frame, 1), (servo, 2), (carbide, 1), (lens, 1))
    assemble("Tree_Cutter", 1, 3.6, (frame, 1), (servo, 1), (carbide, 1), (spring, 1))
    assemble("Block_Placer", 1, 3.6, (frame, 1), (servo, 1), (board, 1), ("Ingredient_Bar_Copper", 1))
    assemble("Fertilizer", 1, 3.6, (frame, 1), (servo, 1), (processor, 1), (silicon, 1))
    return jobs
