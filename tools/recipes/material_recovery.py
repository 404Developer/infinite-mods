"""Alloy powders, worn equipment and reusable building materials for electric mills."""


WOOL = ("Black", "White", "Gray", "Gray_Light", "Blue", "Blue_Light", "Cyan", "Cyan_Light", "Green",
        "Green_Light", "Orange", "Orange_Light", "Pink", "Pink_Light", "Purple", "Purple_Light", "Red",
        "Red_Light", "Yellow", "Yellow_Light")


def material_recovery(recipe):
    jobs = {}

    def transform(bench, source, output, n, seconds, amount=1):
        key = f"Reclamation/{bench}/Circuitry_Reclaim_{bench}_{source}"
        assert key not in jobs
        jobs[key] = recipe("Furnace" if bench == "Furnace" else "Circuitry_" + bench,
                           source, amount, [(output, n)], seconds)

    def reclaim(source, output, basic=1, precision=None):
        transform("Pulverizer", source, output, basic, 2.5)
        if precision is not None:
            # Matching mill jobs run a full cycle. Higher recovery uses the shorter precision cycle.
            transform("Grinder", source, output, precision, 3 if precision == basic else 1.5)

    # This is a separate program. A running line recovering base metals must keep doing so.
    for alloy in ("Steel", "Spring_Steel", "Tool_Steel", "Carbide", "Cerametal", "Arc_Alloy", "Electrum",
                  "Mirror_Alloy", "Rose_Gold", "Silvered_Adamantite", "Starsteel"):
        ingot, powder = "Circuitry_Ingot_" + alloy, "Circuitry_Dust_" + alloy
        transform("Powdering", ingot, powder, 1, 2.5)
        transform("Grinder", ingot, powder, 1, 1.5)
        transform("Furnace", powder, ingot, 1, 10)

    # Ordinary steel accepts both bars. Keep recovering the more specific alloy by default.
    transform("Dealloying", "Circuitry_Ingot_Spring_Steel", "Circuitry_Dust_Steel", 1, 2.5)
    transform("Grading", "Circuitry_Ingot_Spring_Steel", "Circuitry_Dust_Steel", 1, 1.5)

    # Keep direct quartz milling, green petals and Prism Dust on the original programs.
    for program, seconds, cuts in (("Powdering", 2.5, 2), ("Grading", 1.5, 3)):
        milling = 3 if program == "Grading" else seconds
        transform(program, "Ingredient_Crystal_Blue", "Plant_Petals_Blue", 1, milling)
        transform(program, "Rock_Quartzite_Stalactite_Small", "Ingredient_Crystal_White", cuts, seconds)
        transform(program, "Ingredient_Crystal_White", "Circuitry_Quartz_Dust", 1, seconds)
        transform(program, "Plant_Flower_Water_Duckweed", "Circuitry_Biomass", 1, milling)
    for colour in ("Blue", "Cyan", "Green", "Grey", "Orange", "Poisoned", "Purple", "Red", "Violet", "White", "Yellow"):
        petal = {"Grey": "White", "Poisoned": "Black", "Violet": "Purple"}.get(colour, colour)
        for machine, seconds in (("Pulverizer", 2.5), ("Grinder", 3)):
            transform(machine, "Plant_Flower_Bushy_" + colour, "Plant_Petals_" + petal, 6, seconds)
    for colour, petal in (("Cyan", "Cyan"), ("Cyan2", "Cyan"), ("Violet", "Purple")):
        for machine, seconds in (("Pulverizer", 2.5), ("Grinder", 3)):
            transform(machine, "Plant_Flower_Tall_" + colour, "Plant_Petals_" + petal, 6, seconds)
    for part in ("Logic_Board", "Control_Module", "Field_Detector", "Reactor_Monitor"):
        reclaim("Circuitry_" + part, "Ingredient_Crystal_Red")
    for part in ("Industrial_Switch", "Industrial_Door"):
        reclaim("Circuitry_" + part, "Circuitry_Dust_Iron")
    reclaim("Circuitry_Igniter", "Circuitry_Dust_Small_Iron")

    # A used tool always returns at most one unit of its metal, independent of wear.
    for metal in ("Iron", "Copper", "Thorium", "Cobalt", "Adamantite", "Mithril", "Onyxium"):
        dust = "Circuitry_Dust_" + metal
        gear = [f"Armor_{metal}_{part}" for part in ("Head", "Chest", "Hands", "Legs")]
        for kind in ("Axe", "Battleaxe", "Club", "Daggers", "Longsword", "Mace", "Shield", "Shortbow",
                     "Spear", "Staff", "Sword"):
            # The Onyxium Mace is a wood-and-rock recipe despite its name.
            if (kind, metal) != ("Mace", "Onyxium"):
                gear.append(f"Weapon_{kind}_{metal}")
        for tool, available in (("Hatchet", True), ("Pickaxe", True), ("Hoe", metal in ("Iron", "Copper", "Thorium")),
                                ("Shovel", metal in ("Iron", "Copper", "Thorium", "Cobalt")),
                                ("Sickle", metal in ("Iron", "Copper")), ("Hammer", metal == "Iron")):
            if available:
                gear.append(f"Tool_{tool}_{metal}")
        if metal == "Iron":
            gear.extend(("Weapon_Crossbow_Iron", "Container_Bucket", "Tool_Shears_Basic"))
        if metal == "Copper":
            gear.append("Alchemy_Cauldron")
        for item in gear:
            reclaim(item, dust, 1, 1)

    for iron in ("Rail", "Deco_Iron_Chain_Small", "Deco_Iron_Chains", "Deco_Iron_Chains_Vertical",
                 "Deco_Iron_Bars", "Deco_Iron_Bars_Corner", "Deco_Iron_Bars_Platforms", "Ingredient_Stud_Iron"):
        reclaim(iron, "Circuitry_Dust_Small_Iron")
    for metal in ("Copper", "Iron"):
        for tail in ("", "_Decorative", "_Fence", "_Half", "_Ornate", "_Roof", "_Roof_Flat", "_Roof_Shallow",
                     "_Roof_Steep", "_Smooth", "_Smooth_Half", "_Stairs"):
            reclaim("Metal_" + metal + tail, "Circuitry_Dust_" + metal)
    for metal in ("Gold", "Copper", "Iron"):
        for kind in ("Chimney", "Corner", "Large", "Large_Corner", "Large_Mouthpiece", "Long", "Short"):
            reclaim(f"Metal_{metal}_Pipe_{kind}", "Circuitry_Dust_Small_" + metal)
    for tail in ("", "_Decorative", "_Ornate", "_Smooth", "_Stairs", "_Half", "_Smooth_Half", "_Wall", "_Beam"):
        n = 2 if tail in ("_Half", "_Smooth_Half", "_Wall", "_Beam") else 1
        transform("Pulverizer", "Rock_Gold_Brick" + tail, "Circuitry_Dust_Gold", 1, 2.5, n)
        reclaim("Rock_Quartzite_Brick" + tail, "Circuitry_Quartz_Dust", 4 // n)
    for shape in ("Brick", "Brick_Mossy", "Brick_Smooth", "Brick_Decorative", "Brick_Ornate", "Brick_Stairs",
                  "Brick_Wall", "Brick_Half", "Stairs", "Cobble_Stairs", "Cobble_Wall", "Cobble_Mossy_Half"):
        reclaim("Rock_Stone_" + shape, "Soil_Gravel")
    reclaim("Rock_Stone_Cobble_Mossy", "Soil_Gravel", 1, 1)
    for rock in ("Dawnstone", "Ledge", "Lime", "Marble", "Peach", "Runic"):
        reclaim(f"Rock_{rock}_Cobble", "Soil_Gravel", 1, 1)
    # The standard programs keep their quarry-specific gravel and the carbon in shale.
    for rock in ("Aqua", "Basalt", "Calcite", "Chalk", "Magma_Cooled", "Quartzite", "Shale", "Slate", "Volcanic"):
        for machine, seconds in (("Powdering", 2.5), ("Grading", 3)):
            transform(machine, f"Rock_{rock}_Cobble", "Soil_Gravel", 1, seconds)
    for colour in ("", "_Red", "_White"):
        for shape in ("Brick_Stairs", "Brick_Wall", "Cobble_Stairs", "Cobble_Wall", "Stairs"):
            reclaim("Rock_Sandstone" + colour + "_" + shape, "Soil_Sand" + colour)
    for kind in ("Hatchet", "Pickaxe", "Shovel", "Hoe"):
        reclaim("Tool_" + kind + "_Crude", "Soil_Gravel")
    for item in ("Weapon_Sword_Crude", "Weapon_Axe_Crude", "Weapon_Mace_Onyxium", "Bench_Furnace", "Bench_Campfire"):
        reclaim(item, "Soil_Gravel")
    for rock in ("Stone", "Aqua", "Basalt", "Calcite", "Chalk", "Lime", "Magma_Cooled", "Marble", "Quartzite",
                 "Sandstone", "Sandstone_Red", "Sandstone_White", "Slate", "Volcanic"):
        reclaim(f"Rock_{rock}_Stalactite_Large", f"Rock_{rock}_Stalactite_Small", 4, 4)

    reclaim("Circuitry_Soul_Bloom", "Circuitry_Biomass", 1, 1)
    reclaim("Rock_Gold_Brick_Pillar_Middle", "Circuitry_Dust_Small_Gold")
    for kind in ("Light", "Soft", "Medium", "Heavy", "Raven"):
        for part in ("Head", "Chest", "Hands", "Legs"):
            reclaim(f"Armor_Leather_{kind}_{part}", "Circuitry_Biomass")
    for kind in ("Dark", "Heavy", "Light", "Medium", "Prismic", "Scaled", "Soft", "Storm"):
        for material in ("Leather", "Hide"):
            reclaim(f"Ingredient_{material}_{kind}", "Circuitry_Biomass")
    for colour in WOOL:
        reclaim("Cloth_Block_Wool_" + colour, "Ingredient_Fibre", 3, 4)
        reclaim("Cloth_Block_Wool_" + colour + "_Half", "Ingredient_Fibre", 2)
    for name in ("Ancient_Painting", "Jungle_Painting", "Kweebec_Painting", "Lumberjack_Painting", "Tavern_Painting",
                 "Temple_Light_Painting", "Village_Painting_1x1", "Village_Painting_1x2", "Village_Painting_2x1",
                 "Village_Painting_2x2", "Village_Painting_3x2", "Outlander_Banner", "Human_Ruins_Banner",
                 "Human_Ruins_Banner_Double", "Human_Ruins_Banner_Triple"):
        reclaim("Furniture_" + name, "Ingredient_Fibre", 2)

    # Ten cut crystals build a block. Grinding can recover all ten but never exceed that bill.
    for colour in ("Green", "Cyan", "Red", "Blue", "Purple", "Pink", "White", "Yellow"):
        crystal = "Ingredient_Crystal_" + colour
        n = {"Red": 8, "Blue": 6}.get(colour, 6)
        reclaim("Rock_Crystal_" + colour + "_Block", crystal, n, 10 if colour == "Red" else 8)
        transform("Grinder", crystal, "Circuitry_Prism_Dust", 2 if colour == "Green" else 1, 1.5)
    # Cut crystals, sea shells and quartzite. The large yellow formation costs six cuts.
    reclaim("Rock_Crystal_Yellow_Large", "Ingredient_Crystal_Yellow", 3, 4)
    for rock in ("Soil_Quartzite_Gravel_Half", "Rock_Quartzite_Stalactite_Small"):
        reclaim(rock, "Circuitry_Quartz_Dust", 2, 3)
    for shell in ("", "_Purple", "_Sanddollar", "_Swirly", "_Urchin"):
        reclaim("Deco_Coral_Shell" + shell, "Ingredient_Crystal_Green", 2, 2)
    reclaim("Furniture_Temple_Wind_Chest_Small", "Rock_Gem_Diamond", 1, 1)
    transform("Grinder", "Rock_Crystal_Void_Block", "Circuitry_Exotic_Matter", 1, 1.5)
    transform("Grinder", "Rock_Gem_Voidstone", "Ore_Onyxium", 2, 1.5)
    reclaim("Deco_Bone_Full", "Ingredient_Bone_Fragment", 6, 8)
    reclaim("Ingredient_Bone_Fragment", "Plant_Petals_White", 1, 1)
    return jobs
