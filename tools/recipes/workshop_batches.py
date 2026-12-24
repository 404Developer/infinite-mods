"""Hand-packed feedstock, native goods and high-volume machine parts."""

from recipe_inputs import ingredient


def workshop_batches(recipe):
    jobs = {}

    def make(bench, name, product, count, seconds, *parts):
        station = bench if bench in ("Workbench", "Furnace") else "Circuitry_" + bench
        data = recipe(station, *parts[0], [(product, count)], seconds)
        for item, amount in parts[1:]:
            data["Input"].append(ingredient(item, amount))
        if bench == "Workbench":
            del data["TimeSeconds"]
            data["BenchRequirement"] = [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]
            data["OutputQuantity"] = count
        path = f"Workshop/{bench}/Circuitry_Workshop_{bench}_{name}"
        assert path not in jobs
        jobs[path] = data

    wheat = "Plant_Crop_Wheat_Item"
    bale = "Circuitry_Packed_Wheat"
    biomass = "Circuitry_Biomass"
    sand = "Sands"
    steel = "Circuitry_Steel_Bars"
    silvered = "Circuitry_Ingot_Silvered_Adamantite"
    cobalt = "Ingredient_Bar_Cobalt"
    copper = "Ingredient_Bar_Copper"
    iron = "Ingredient_Bar_Iron"
    gold = "Ingredient_Bar_Gold"
    red = "Ingredient_Crystal_Red"
    diamond = "Rock_Gem_Diamond"
    resin = "Circuitry_Raw_Resin"
    plastic = "Circuitry_Plastic"
    rough = "Circuitry_Raw_Silicon"
    prism = "Circuitry_Prism_Dust"
    sheet = "Circuitry_Carbon_Sheet"
    carbon = "Circuitry_Carbon_Fibre"
    carbide = "Circuitry_Ingot_Carbide"
    exotic = "Circuitry_Exotic_Matter"
    fire = "Ingredient_Fire_Essence"
    stick = "Circuitry_Ember_Rod"

    def pack(name, output, n, *bill):
        make("Workbench", name, output, n, 0, *bill)

    pack("Wheat", bale, 1, (wheat, 4))
    pack("Unbind", wheat, 4, (bale, 1))
    pack("Dirt", "Soil_Dirt", 2, (sand, 2), (biomass, 2))
    pack("Beads", "Circuitry_Catalyst_Bead", 8, ("Soil_Clay", 1), (sand, 2), (red, 1))
    pack("Steel", "Circuitry_Ingot_Steel", 1, (iron, 2), ("Ingredient_Charcoal", 2))
    pack("Electrum", "Circuitry_Ingot_Electrum", 1, (gold, 2), (red, 2))
    pack("Carbide", carbide, 1, (cobalt, 2), (diamond, 2))
    pack("Silicon", rough, 3, ("Circuitry_Quartz_Dust", 2), (sand, 2))
    make("Furnace", "Silicon", "Circuitry_Silicon", 1, 3, (rough, 1))
    make("Furnace", "Plastic", plastic, 1, .5, ("Circuitry_Plant_Resin", 1))

    for machine, seconds, n, amount in (("Pulverizer", 2.5, 3, 8), ("Grinder", 1.5, 4, 12)):
        make(machine, "Ember", fire, n, seconds, (stick, 1))
        make(machine, "Exotic", exotic, amount, seconds, ("Ingredient_Void_Essence", 1))
        make(machine, "Wheat", biomass, 16, 3 if machine == "Grinder" else seconds, (bale, 1))
    make("Grinder", "Deep", exotic, 1, 1.5, ("Ingredient_Deep_Resource", 1))
    make("Centrifuge", "Exotic", exotic, 1, 10, ("Ingredient_Crystal_Void", 1))
    for name, output, a, b in (
        ("Carbide", carbide, cobalt, diamond),
        ("Arc", "Circuitry_Ingot_Arc_Alloy", cobalt, prism),
        ("Spring", "Circuitry_Ingot_Spring_Steel", iron, resin),
        ("Onyxium", "Ingredient_Bar_Onyxium", gold, "Ore_Onyxium"),
        ("Silvered", silvered, "Ingredient_Bar_Silver", "Ingredient_Bar_Onyxium"),
    ):
        make("Foundry", name, output, 1, 2.5, (a, 1), (b, 1))

    def assemble(name, output, n, seconds, *bill):
        make("Assembler", name, output, n, seconds, *bill)

    # Full-price equipment for survival worlds without a native source of Onyxium gear.
    # A distinct fitting selects each piece even when all four trays are supplied in bulk.
    for gear, bars, leather, fitting in (
        ("Armor_Onyxium_Head", 12, 4, "Optic_Lens"),
        ("Armor_Onyxium_Chest", 24, 8, "Carbon_Sheet"),
        ("Armor_Onyxium_Hands", 8, 2, "Insulated_Sleeve"),
        ("Armor_Onyxium_Legs", 18, 6, "Field_Winding"),
        ("Tool_Hatchet_Onyxium", 9, 4, "Servo_Motor"),
        ("Tool_Pickaxe_Onyxium", 9, 4, "Power_Pack"),
        ("Weapon_Sword_Onyxium", 6, 3, "Ingot_Carbide"),
    ):
        assemble(gear, gear, 1, 4.8, ("Ingredient_Bar_Onyxium", bars), ("Ingredient_Leather_Heavy", leather),
                 (silvered, 1), ("Circuitry_" + fitting, 1))

    # The Assembler carries the flight pack's settings and combines both power reserves.
    # A Portable Tank takes one whole input slot, so one shell plus the five impellers fits four trays.
    pulse = "Circuitry_Airframe_Pulse"
    power, utility = "Circuitry_Power_Pack", "Circuitry_Utility_Pack"
    powder = "Ingredient_Powder_Boom"
    leathers = ("Dark", "Heavy", "Light", "Medium", "Prismic", "Scaled", "Soft", "Storm")
    for hide in leathers:
        leather = "Ingredient_Leather_" + hide
        pack("Pulse_" + hide, pulse, 1, (steel, 3), (leather, 1), (power, 1), (powder, 2))
        pack("Pulse_Fire_" + hide, pulse, 1, (steel, 3), (leather, 1), ("Rock_Crystal_Red_Block", 1), (fire, 2))
    for source, target in (("Pulse", "Vector"), ("Harness", "Ion")):
        for name, electronics in (("Wings", "Circuitry_Processor"), ("Board", "Circuitry_Logic_Board")):
            assemble("Refit_" + name + "_" + source, "Circuitry_Airframe_" + target, 1, 2.4,
                     ("Circuitry_Airframe_" + source, 1), ("Glider_Scrap", 1), (electronics, 2), (powder, 5))
        # A native Workbench bill uses only fresh, unmodified parts.
        pack("Wings_" + source, "Circuitry_Airframe_" + target, 1, ("Circuitry_Airframe_" + source, 1),
             ("Glider_Scrap", 1), ("Circuitry_Logic_Board", 2), (powder, 5))
    for source, target in (("Pulse", "Harness"), ("Vector", "Ion")):
        pack("Power_" + source, "Circuitry_Airframe_" + target, 1, ("Circuitry_Airframe_" + source, 1),
             (utility, 1), ("Circuitry_Portable_Tank", 2), ("Circuitry_Lift_Impeller", 5))
        assemble("Refit_Power_" + source, "Circuitry_Airframe_" + target, 1, 2.4,
                 ("Circuitry_Airframe_" + source, 1), (utility, 1), ("Circuitry_Portable_Tank", 1),
                 ("Circuitry_Lift_Impeller", 5))

    for feather in ("Light", "Blue", "Dark", "Red"):
        assemble("Arrows_" + feather, "Weapon_Arrow_Crude", 16, 1.2,
                 ("Rubble_Stone", 1), ("Ingredient_Stick", 2), ("Ingredient_Feathers_" + feather, 1))
    books = "Deco_Book_Pile_Small"
    for leather in leathers:
        assemble("Books_" + leather, books, 2, 2.4, ("Ingredient_Fibre", 3), ("Ingredient_Leather_" + leather, 1))
    # The Assembler reserves named items before considering a material family.
    assemble("Bloom", "Circuitry_Soul_Bloom", 1, 2.4, ("Plant_Flower_Orchid_Poisoned", 3), ("Flowers", 2))
    assemble("Shelf", "Furniture_Bookshelf_Single", 1, 1.2, (books, 3), ("Wood_Planks", 1))
    assemble("Resin", "Circuitry_Plant_Resin", 1, 2.4, ("Ingredient_Tree_Sap", 1), (biomass, 3))
    assemble("Ember", stick, 1, 2.4, (fire, 4))
    assemble("Ember_Charge", "Circuitry_Ember_Charge", 4, 2.4,
             ("Ingredient_Powder_Boom", 1), (fire, 1), ("Ingredient_Charcoal", 2))
    pack("Igniter", "Circuitry_Igniter", 1, (steel, 1), ("Rubble_Stone", 1), (fire, 1))
    for label, timber in (("Light", "Wood_Planks"), ("Log_Light", "Wood_Trunk")):
        assemble(label, "Circuitry_Industrial_Light", 1, 2.4, ("Ingredient_Crystal_Yellow", 3), (timber, 1))
    assemble("Lens", "Circuitry_Optic_Lens", 1, 3.6, (carbide, 1), (carbon, 1), (exotic, 2))
    assemble("Cell", "Circuitry_Battery_Cell", 1, 1.2, (plastic, 1), ("Circuitry_Ingot_Electrum", 2), (steel, 1))
    empty = "Circuitry_Mob_Container"
    assemble("Cable", "Circuitry_Ultimate_Cable", 4, 4.8, ("Circuitry_Power_Switch", 1),
             ("Circuitry_Ingot_Electrum", 1), (empty, 1), ("Circuitry_Ingot_Arc_Alloy", 1))
    assemble("Carbon", "Circuitry_Core_Carbon", 1, 2.4, (empty, 1), (silvered, 8))
    assemble("Twin_Cell", "Circuitry_Battery_Cell", 2, 2.4, (plastic, 1), (prism, 2), (steel, 1))
    assemble("Switch", "Circuitry_Power_Switch", 1, 3.6, ("Circuitry_Logic_Board", 1), (prism, 2),
             ("Ingredient_Bar_Silver", 1))
    assemble("Impeller", "Circuitry_Lift_Impeller", 2, 6, (sheet, 2), ("Circuitry_Power_Pack", 1),
             ("Circuitry_Power_Switch", 1))
    assemble("Seed", "Circuitry_Prism_Seed", 1, 8, ("Ingredient_Crystal_Purple", 2), (exotic, 1),
             ("Circuitry_Prism_Matrix", 1))
    assemble("Winding", "Circuitry_Field_Winding", 6, 1.2, (steel, 1), (cobalt, 2), (copper, 1))
    # Separate lines let the four-part program wait for both bars when the first
    # Spring Steel bar, Iron and Plastic could already buy a batch of frames.
    for colour, part in (("Hazard", copper), ("Enamel", iron), ("Jade", cobalt), ("Graphite", sheet)):
        assemble(colour + "_Casing", "Circuitry_" + colour + "_Casing", 8, 2.4, (steel, 1), (steel, 1), (part, 1), (plastic, 1))
    assemble("Casing_Wall", "Circuitry_Reactor_Wall", 3, 2.4,
             ("Circuitry_Casing", 1), ("Circuitry_Casing", 1), (steel, 1), (cobalt, 1))
    # These are natural seams recovered intact. Resource Nodes are constructed targets, never mill feed.
    for name, product, basic, ground in (
        ("Charcoal", "Ingredient_Charcoal", 2, 3),
        ("RedCrystal", "Ingredient_Crystal_Red", 8, 12),
        ("BlueCrystal", "Ingredient_Crystal_Blue", 6, 8),
        ("Emerald", "Rock_Gem_Emerald", 1, 2),
        ("Diamond", "Rock_Gem_Diamond", 1, 2),
    ):
        feed = ("Circuitry_Seam_" + name, 1)
        make("Pulverizer", "Seam_" + name, product, basic, 2.5, feed)
        make("Grinder", "Seam_" + name, product, ground, 1.5, feed)

    # A deliberate program choice keeps established lines supplying their original metals.
    for metal, rocks, byproduct, fines, powder, amount in (
        ("Cobalt", ("Shale", "Slate"), "Ore_Silver", "Circuitry_Concentrate_Small_Silver", "Circuitry_Dust_Small_Silver", 2),
        ("Silver", ("Basalt", "Sandstone", "Shale", "Slate", "Stone", "Volcanic"), prism, prism, prism, 1),
    ):
        raw = "Ore_" + metal
        concentrate = "Circuitry_Concentrate_" + metal
        speed = 1 if metal == "Cobalt" else 1.5

        def separate(bench, item, results, seconds):
            key = f"Workshop/{bench}/Circuitry_Workshop_{bench}_{item}"
            jobs[key] = recipe("Circuitry_" + bench, item, 1, results, seconds * speed)

        separate("Grading", "Circuitry_Seam_" + metal, [(raw, 2), (byproduct, 1)], 1.5)
        for rock in rocks:
            separate("Grading", raw + "_" + rock, [(raw, 2), (byproduct, 1)], 1.5)
        separate("Grading", raw, [(concentrate, 1), ("Circuitry_Concentrate_Small_" + metal, 3), (fines, amount)], 1.5)
        separate("Separating", concentrate, [("Circuitry_Crystal_" + metal, 1), (powder, amount)], 2.5)
    return jobs
