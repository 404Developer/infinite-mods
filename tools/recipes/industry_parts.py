"""Plant feedstocks, precision alloys, electrical parts and production runs in the workshop."""

from recipe_inputs import ingredient


# Keep the list explicit. Recipe search, inventory filters and automation need actual item IDs.
# The test tree and unfinished growth stages are not ingredients.
FORAGE = {
    "Plant_Seeds_": (
        "Amber Apple Ash Aspen Aubergine Aubergine_Eternal Azure Bamboo Banyan Beans_Purple Beech Birch "
        "Bottletree Camphor Carrot Carrot_Eternal Cauliflower Cauliflower_Eternal Cedar Chilli Chilli_Eternal "
        "Corn Corn_Eternal Cotton Cotton_Eternal Crystal Dry Fig_Blue Fir Fire Frostwood Gumboab Health1 "
        "Health2 Health3 Jungle Lettuce Lettuce_Eternal Mana1 Mana2 Mana3 Maple Mushroom Oak Onion "
        "Onion_Eternal Palm Palo Petrified Pine Poisoned Potato Potato_Eternal Pumpkin Pumpkin_Eternal Redwood "
        "Rice Rice_Eternal Sadwillow Sallow Spiral Stamina1 Stamina2 Stamina3 Stormbark Sunflower Tomato "
        "Tomato_Eternal Turnip Turnip_Eternal Wheat Wheat_Eternal Wild Willow Wisteria_Wild "
    ).split(),
    "Plant_Sapling_": (
        "Amber Apple Ash Aspen Azure Bamboo Banyan Beech Birch Bottletree Camphor Cedar Crystal Dry Fig_Blue "
        "Fire Gumboab Ice Jungle Maple Oak Palm Palo Petrified Poisoned Redwood Sadwillow Sallow Spiral Spruce "
        "Spruce_Frozen Stormbark Windwillow Wisteria_Wild "
    ).split(),
    "Plant_Grass_": (
        "Arid Arid_Short Arid_Tall Cave_Short Dry Dry_Tall Gnarled Gnarled_Short Gnarled_Tall Jungle "
        "Jungle_Short Jungle_Tall Lush Lush_Short Lush_Tall Poisoned Poisoned_Short Rocky Rocky_Short "
        "Rocky_Tall Sharp Sharp_Overgrown Sharp_Short Sharp_Tall Sharp_Wild Snowy Snowy_Short Snowy_Tall Wet "
        "Wet_Overgrown Wet_Short Wet_Tall Wet_Wild Winter Winter_Short Winter_Tall "
    ).split(),
    "Plant_Crop_Mushroom_": (
        "Block Block_Blue Block_Blue_Branch Block_Blue_Mycelium Block_Blue_Trunk Block_Blue_Trunk_Full "
        "Block_Brown Block_Brown_Branch Block_Brown_Mycelium Block_Brown_Trunk Block_Brown_Trunk_Full "
        "Block_Green Block_Green_Branch Block_Green_Mycelium Block_Green_Trunk Block_Green_Trunk_Full "
        "Block_Purple Block_Purple_Branch Block_Purple_Mycelium Block_Purple_Trunk Block_Purple_Trunk_Full "
        "Block_Red Block_Red_Branch Block_Red_Mycelium Block_Red_Trunk Block_Red_Trunk_Full Block_White "
        "Block_White_Branch Block_White_Mycelium Block_White_Trunk Block_White_Trunk_Full Block_Yellow "
        "Block_Yellow_Branch Block_Yellow_Mycelium Block_Yellow_Trunk Block_Yellow_Trunk_Full Boomshroom_Large "
        "Boomshroom_Small Cap_Brown Cap_Green Cap_Poison Cap_Red Cap_White Common_Blue Common_Brown "
        "Common_Lime Common_Lime_Large Flatcap_Blue Flatcap_Green Glowing_Blue Glowing_Green Glowing_Orange "
        "Glowing_Purple Glowing_Red Glowing_Violet Shelve_Brown Shelve_Green Shelve_Yellow "
    ).split(),
    "Plant_Fruit_": (
        "Apple Azure Berries_Red Coconut Mango Pinkberry Poison Spiral Windwillow "
    ).split(),
    "Plant_Seaweed_": (
        "Arid_Red Arid_Short Arid_Stack Arid_Tall Arid_Yellow Dead_Eerie Dead_Ghostly Dead_Short Dead_Stack "
        "Dead_Tall Grass Grass_Bulbs Grass_Green Grass_Short Grass_Stack Grass_Tall Wet_Stack Winter_Aurora "
        "Winter_Blue Winter_Short Winter_Stack Winter_Tall "
    ).split(),
    "Plant_Moss_": (
        "Block_Blue Block_Green Block_Green_Dark Block_Red Block_Yellow Blue Cave_Blue Cave_Green "
        "Cave_Green_Dark Cave_Red Cave_Yellow Green Green_Dark Red Rug_Blue Rug_Green Rug_Green_Dark Rug_Lime "
        "Rug_Pink Rug_Red Rug_Yellow Short_Blue Short_Green Short_Green_Dark Short_Red Short_Yellow Wall_Blue "
        "Wall_Green Wall_Green_Dark Wall_Red Wall_Yellow Yellow "
    ).split(),
    "Plant_Fern_": (
        "Arid Forest Giant Jungle Jungle_Trunk Tall Trunk Wet Wet_Big Wet_Giant Wet_Giant_Trunk Winter "
    ).split(),
    "Plant_Vine_": (
        "Green_Hanging Hanging Jungle Liana Liana_End Red_Hanging Rug Sadwillow_Hanging Thick_Roots "
        "Thick_Vertical Wall Wall_Dead Wall_Dry Wall_Poisoned Wall_Winter "
    ).split(),
    "Plant_Roots_": (
        "Cave Cave_Small Leafy "
    ).split(),
    "Plant_Reeds_": (
        "Arid Lava Marsh Poison Water Wet Winter "
    ).split(),
    "Food_": (
        "Beef_Raw Bread Candy_Cane Cheese Chicken_Raw Egg Fish_Grilled Fish_Raw Fish_Raw_Epic "
        "Fish_Raw_Legendary Fish_Raw_Rare Fish_Raw_Uncommon Kebab_Fruit Kebab_Meat Kebab_Mushroom "
        "Kebab_Vegetable Pie_Apple Pie_Meat Pie_Pumpkin Popcorn Pork_Raw Salad_Berry Salad_Caesar "
        "Salad_Mushroom Vegetable_Cooked Wildmeat_Cooked Wildmeat_Raw "
    ).split(),
}


def industry_parts(recipe):
    jobs = {}

    def add(folder, machine, label, product, count, seconds, *ingredients):
        job = recipe("Circuitry_" + machine, *ingredients[0], [("Circuitry_" + product, count)], seconds)
        for part, amount in ingredients[1:]:
            job["Input"].append(ingredient(part, amount))
        jobs[f"{folder}/Circuitry_Industry_{label}"] = job

    forage = [prefix + name for prefix, names in FORAGE.items() for name in names]
    forage.extend(("Plant_Fern", "Plant_Vine", "Plant_Hay_Bundle"))
    forage.extend(f"Plant_Crop_{kind}{stage}" for kind in ("Health", "Mana", "Stamina") for stage in range(1, 4))
    # Both mills keep the flour recipe on their default setting.
    crops = ("Aubergine", "Carrot", "Cauliflower", "Chilli", "Corn", "Cotton", "Lettuce", "Onion",
             "Potato", "Pumpkin", "Rice", "Tomato", "Turnip")
    for machine, folder, seconds in (("Pulverizer", "Pulverizing", 2.5), ("Grinder", "Grinding", 3)):
        program = "Powdering" if machine == "Pulverizer" else "Grading"
        for plant in forage:
            # Spiral Fruit belongs to the shared nib recipe on the default Pulverizer.
            target = "Powdering" if machine == "Pulverizer" and plant == "Plant_Fruit_Spiral" else machine
            count = 16 if plant == "Plant_Hay_Bundle" else 1
            add(folder + "/Plants", target, f"{machine}_{plant}", "Biomass", count, seconds, (plant, 1))
        add(folder + "/Plants", program, f"{program}_Stalk", "Biomass", 1, seconds, ("Plant_Crop_Wheat_Item", 1))
        for crop in crops:
            add(folder, machine, f"{machine}_{crop}", "Biomass", 1, seconds, (f"Plant_Crop_{crop}_Item", 1))
        for source, count in (("Fibre", 1), ("Hay", 16)):
            add(folder, machine, f"{machine}_{source}", "Biomass", count, seconds, (f"Ingredient_{source}", 1))

    def assemble(product, count, seconds, *ingredients):
        add("Assembling", "Assembler", product, product, count, seconds, *ingredients)

    assemble("Catalyst_Bead", 32, 3, ("Soil_Clay", 2), ("Sands", 1), ("Ingredient_Crystal_Red", 1))

    add("Assembling", "Assembler", "Anchored_Drill", "Deep_Drill", 1, 6,
        ("Circuitry_Machine_Frame", 1), ("Circuitry_Servo_Motor", 1),
        ("Circuitry_Phase_Anchor", 1), ("Circuitry_Prism_Matrix", 1))

    # A water attachment supplies whole buckets. The centrifuge keeps the biofuel in its liquid outlet.
    assemble("Bio_Briquette", 1, 2.4, ("Circuitry_Biomass", 3), ("Wood_Planks", 1))
    jobs["Washing/Circuitry_Industry_Biofuel"] = recipe(
        "Circuitry_Washing", "Circuitry_Biomass", 4, [("Ingredient_Fibre", 1)], 2, fluid=("Biofuel", 400))
    add("Washing", "Washing", "Plant_Resin", "Plant_Resin", 4, 2.5, ("Circuitry_Bio_Briquette", 4))
    add("Washing", "Washing", "Plastic", "Plastic", 4, 4, ("Circuitry_Plant_Resin", 2))

    iron, cobalt, silver = "Ingredient_Bar_Iron", "Ingredient_Bar_Cobalt", "Ingredient_Bar_Silver"
    cyan, green = "Ingredient_Crystal_Cyan", "Ingredient_Crystal_Green"
    plastic, silicon = "Circuitry_Plastic", "Circuitry_Silicon"
    fibre, sheet = "Circuitry_Carbon_Fibre", "Circuitry_Carbon_Sheet"
    steel, electrum = "Circuitry_Steel_Bars", "Circuitry_Ingot_Electrum"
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
