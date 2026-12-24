"""Alternate Workbench stock, components, tooling and installation kits."""

from material_recovery import WOOL
from recipe_inputs import ingredient


# Native chests have no shared material type. Use only the 18-slot items, never their joined states.
WOODEN_CHESTS = (
    "Ancient_Chest_Small", "Crude_Chest_Small", "Desert_Chest_Small", "Dungeon_Chest_Epic",
    "Frozen_Castle_Chest_Small", "Goblin_ChestStolen_Small", "Goblin_Chest_Small", "Human_Ruins_Chest_Small",
    "Jungle_Chest_Small", "Kweebec_Chest_Small", "Lumberjack_Chest_Small", "Tavern_Chest_Small",
    "Temple_Dark_Chest_Small", "Temple_Emerald_Chest_Small", "Village_Chest_Small",
)
OTHER_CHESTS = (
    "Christmas_Chest_Small", "Christmas_Chest_Small_Green", "Christmas_Chest_Small_Red",
    "Christmas_Chest_Small_RedDotted", "Christmas_Chest_Small_White", "Feran_Chest_Small",
    "Royal_Magic_Chest_Small", "Scarak_Hive_Chest_Small", "Temple_Light_Chest_Small",
    "Temple_Scarak_Chest_Small", "Temple_Wind_Chest_Small",
)


def workshop_routes(recipe):
    jobs = {}
    iron = "Ingredient_Bar_Iron"
    copper = "Ingredient_Bar_Copper"
    cobalt = "Ingredient_Bar_Cobalt"
    silver = "Ingredient_Bar_Silver"
    red = "Ingredient_Crystal_Red"
    steel = "Circuitry_Steel_Bars"
    carbide = "Circuitry_Ingot_Carbide"
    electrum = "Circuitry_Ingot_Electrum"
    silvered = "Circuitry_Ingot_Silvered_Adamantite"
    starsteel = "Circuitry_Ingot_Starsteel"
    winding = "Circuitry_Field_Winding"
    motor = "Circuitry_Servo_Motor"
    matter = "Circuitry_Exotic_Matter"
    casing = "Circuitry_Casing"
    window = "Circuitry_Enamel_Window"
    fibre = "Circuitry_Carbon_Fibre"
    pack = "Circuitry_Power_Pack"
    conductors = (("", "Circuitry_Superconductor"), ("_Cable", "Circuitry_Ultimate_Cable"))
    silicon = "Circuitry_Silicon"
    plastic = "Circuitry_Plastic"
    pipe = "Circuitry_Fluid_Pipe"
    logic = "Circuitry_Logic_Array"
    intelligence = "Circuitry_Unholy_Intelligence"
    processor = "Circuitry_Phase_Processor"
    switch = "Circuitry_Power_Switch"
    breaker = "Circuitry_Block_Breaker"
    laser = "Circuitry_Mining_Laser"
    resin = "Circuitry_Plant_Resin"

    def make(name, product, count, *parts, returns=()):
        key = "Workshop/Hand/Circuitry_Route_" + name
        assert key not in jobs
        assert len({item for item, _ in parts}) == len(parts)
        item = product if product.startswith(("Infinite_", "Ingredient_")) else "Circuitry_" + product
        data = recipe("Workbench", *parts[0], [(item, count), *returns], 1)
        del data["TimeSeconds"]
        for item, quantity in parts[1:]:
            data["Input"].append(ingredient(item, quantity))
        data["BenchRequirement"] = [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]
        data["OutputQuantity"] = count
        jobs[key] = data
        return data

    # A full canister is a discrete item. A labelled sample must never satisfy this recipe.
    make("Resin_Soil_Sand", "Plant_Resin", 1, ("Sands", 3), ("Infinite_Canister_Naphtha", 1),
         returns=(("Infinite_Canister", 1),))

    make("Winding", "Field_Winding", 4, (steel, 3), (cobalt, 6))
    make("Motor", "Servo_Motor", 1, (cobalt, 1), (winding, 2), (steel, 4))
    make("Cell", "Battery_Cell", 1, (steel, 1), (electrum, 2), (plastic, 4))
    make("Carrier", "Mob_Container", 1, (plastic, 1), (carbide, 2), (matter, 4))
    make("Pack", "Power_Pack", 1, (electrum, 1), ("Circuitry_Ingot_Arc_Alloy", 2), (steel, 4))
    for suffix, lead in conductors:
        make("Matrix" + suffix, "Prism_Matrix", 1, ("Rock_Crystal_Purple_Block", 1), (pack, 2), (lead, 4))
        make("Prism" + suffix, "Core_Prism", 1, (starsteel, 8), (lead, 1))

    for kind, tuner in (("Crystal", copper), ("Silver", cobalt), ("Deep", "Ingredient_Bar_Gold"),
                        ("Oil", iron), ("Node", "Rock_Gem_Diamond")):
        make("Tune_" + kind, kind + "_Resonator", 1, (tuner, 2), (steel, 1), (matter, 2))
    for tool in ("Electric_Drill", "Forestry_Tool"):
        make(tool, tool, 1, (steel, 2), (motor, 1), (matter, 3), (carbide, 1))
    for tool in ("Starsteel_Axe", "Starsteel_Pickaxe"):
        make(tool, tool, 1, (starsteel, 3), (breaker, 2))
    make("Railgun", "Pulse_Railgun", 1, (pack, 2), ("Circuitry_Linear_Motor", 1), (carbide, 3), (laser, 1))
    make("Mace", "Storm_Mace", 1, (pack, 2), (fibre, 1), (carbide, 3), ("Circuitry_Quantum_Core", 1))
    make("Helmet", "Airframe_Helmet", 1, (casing, 4), ("Circuitry_Optic_Lens", 1))
    make("Chest", "Utility_Pack", 1, (casing, 7), (pack, 1))
    make("Greaves", "Airframe_Greaves", 1, (casing, 5), (motor, 2))
    make("Runners", "Airframe_Runners", 1, (casing, 2), (silicon, 2))

    make("Motor_Leggings", "Airframe_Runners", 1, (casing, 7), (motor, 1))
    make("Silicon_Greaves", "Airframe_Greaves", 1, (casing, 2), (silicon, 2))
    make("Lens_Helmet", "Airframe_Helmet", 1, (casing, 5), ("Circuitry_Optic_Lens", 1))

    # Component builds leave the original frame and piston builds available.
    make("Generator", "Fuel_Generator", 1, ("Bench_Furnace", 1), (winding, 1), (copper, 1), (cobalt, 2))
    for name, base in (("Copper", "Circuitry_Copper_Block"), ("Cased", casing)):
        make("Pulverizer_" + name, "Pulverizer", 1, (base, 1), (motor, 1), (cobalt, 1), (iron, 2))
    for name, contact in (("Silicon", silicon), ("Silver", silver)):
        make("Furnace_" + name, "Powered_Furnace", 1, ("Bench_Furnace", 1), (winding, 1), (contact, 1),
             (electrum, 1), (copper, 2))
    for name, base in (("Furnace", "Bench_Furnace"), ("Cased", casing)):
        make("Assembler_" + name, "Assembler", 1, (base, 1), (motor, 1), ("Bench_WorkBench", 1), (carbide, 1),
             (copper, 2))
    for name, seal in (("Resin", resin), ("Silicon", silicon)):
        make("Chamber_" + name, "Refinery_Chamber", 1, (window, 1), (pipe, 1), (seal, 2),
             ("Circuitry_Enamel_Pillar", 1), (copper, 5))
    make("Spin_Logic", "Centrifuge", 1, (casing, 1), ("Circuitry_Processor", 2), (motor, 2), (steel, 1),
         ("Infinite_Canister", 3))
    make("Spin_Motor", "Centrifuge", 1, (motor, 2), ("Circuitry_Iron_Block", 2), (copper, 2), ("Infinite_Canister", 3))
    make("Charger", "Charge_Station", 1, ("Circuitry_Machine_Frame", 3), ("Circuitry_Cable", 2),
         ("Rock_Crystal_Red_Block", 1), ("Circuitry_Piston", 1), (steel, 2))
    make("Breaker", "Block_Breaker", 1, (casing, 3), (motor, 4), ("Circuitry_Pulverizer", 1), (laser, 1))
    make("Drill", "Deep_Drill", 1, (casing, 3), (motor, 2), ("Circuitry_Phase_Anchor", 1),
         ("Circuitry_Prism_Matrix", 1), (silvered, 2))
    for name, controller in (("Logic", logic), ("Soul", intelligence)):
        for suffix, lead in conductors:
            make("Drone_" + name + suffix, "Drone_Station", 1, (casing, 3), (motor, 2), (lead, 1),
                 (controller, 1), (processor, 2))
        for suffix, wall in (("", "Circuitry_Carbon_Sheet"), ("_Magma", "Rock_Magma_Cooled")):
            make("Crucible_" + name + suffix, "Soul_Crucible", 1, ("Circuitry_Rune_Crystal", 1), (carbide, 2),
                 (wall, 2), (controller, 1), ("Circuitry_Prism_Dust", 3))
    make("Processing_Logic", "Processing_Module", 1, (casing, 3), (logic, 2), (switch, 1), (silver, 1), (motor, 2))
    make("Processing_Soul", "Processing_Module", 1, (casing, 3), (intelligence, 2), ("Circuitry_Processor", 1),
         (electrum, 1), (motor, 2))
    make("Boiler_Cased", "Steam_Boiler", 1, (casing, 1), (carbide, 2), (copper, 1), (pipe, 5))
    make("Boiler_Silicon", "Steam_Boiler", 1, (silicon, 1), (carbide, 2), (pipe, 1), ("Circuitry_Carbon_Dust", 5))
    make("Bank", "Bank_Module", 1, ("Circuitry_Extender_Module", 1), ("Circuitry_Capacitor", 1))

    # Casings use the native resource matcher, so a single build can use leftover finishes.
    frame = "Circuitry_Machine_Frame"
    lens = "Circuitry_Optic_Lens"
    matrix = "Circuitry_Prism_Matrix"
    board = "Circuitry_Processor"
    arc = "Circuitry_Ingot_Arc_Alloy"
    generator = "Circuitry_Fuel_Generator"
    make("Laser", "Mining_Laser", 1, (casing, 3), (motor, 2), (electrum, 1), (lens, 1), (fibre, 2))
    make("Grinder", "Grinder", 1, (casing, 1), (motor, 1), (switch, 1), (plastic, 2))
    make("Forge", "Atomic_Forge", 1, (casing, 3), (plastic, 2), (matter, 1), (silvered, 1), (switch, 2))
    make("Lava", "Lava_Generator", 1, (generator, 1), (casing, 2), (winding, 1), (electrum, 5))
    make("Large", "Large_Generator", 1, (generator, 2), (casing, 1), (lens, 1), (steel, 5))
    make("Pump", "Fluid_Pump", 1, (casing, 1), (silicon, 1), (motor, 1), (copper, 2))
    make("Placer", "Block_Placer", 1, (casing, 1), (motor, 2), (board, 2), (frame, 1), (copper, 3))
    make("Fertilizer", "Fertilizer", 1, (casing, 1), (motor, 2), (silicon, 2), (board, 1), (copper, 3))
    make("Saw", "Tree_Cutter", 1, (casing, 1), ("Tool_Hatchet_Iron", 1), (motor, 1), (electrum, 2))
    make("Filter", "Item_Filter", 1, (casing, 1), ("Wood_Planks", 7), (board, 1))
    make("Synergy", "Synergy_Module", 1, (casing, 3), ("Circuitry_Phase_Anchor", 2),
         ("Circuitry_Speed_Module", 1), ("Circuitry_Efficiency_Module", 1), (matrix, 2))
    make("Burst", "Burst_Module", 1, (casing, 3), (electrum, 2), ("Circuitry_Enamel_Girder", 1),
         (steel, 1), (red, 2))
    pick = "Tool_Pickaxe_Adamantite"
    for module, pair, centre, backing in (
        ("Speed_Module", winding, steel, plastic),
        ("Efficiency_Module", fibre, electrum, plastic),
        ("Capacitor", arc, winding, plastic),
        ("Acceptor_Module", electrum, arc, plastic),
        ("Yield_Module", electrum, lens, plastic),
        ("Harvest_Module", motor, board, fibre),
        ("Quarry_Module", motor, pick, plastic),
        ("Hunter_Module", motor, "Weapon_Sword_Iron", plastic),
        ("Control_Module", switch, "Circuitry_Logic_Board", red),
        ("Specimen_Module", "Ingredient_Bolt_Wool", pick, plastic),
    ):
        make("Cased_" + module, module, 1, (casing, 1), (pair, 2), (centre, 1), (backing, 5))
    for colour in WOOL:
        # One bolt makes one block. Roll it back up when the two colors differ.
        make("Unroll_" + colour, "Ingredient_Bolt_Wool", 1, ("Cloth_Block_Wool_" + colour, 1))
        make("Cased_Specimen_" + colour, "Specimen_Module", 1,
             (casing, 1), ("Cloth_Block_Wool_" + colour, 2), (pick, 1), (plastic, 5))
    make("Augment", "Augmentation_Station", 1, (casing, 2), (motor, 1), ("Furniture_Crude_Chest_Small", 1),
         (fibre, 1), ("Circuitry_Mob_Container", 1))
    make("Research", "Research_Station", 1, ("Bench_Alchemy", 1), (casing, 1), ("Rock_Crystal_Red_Block", 1),
         (electrum, 2))
    make("Quantum", "Quantum_Research", 1, ("Circuitry_Centrifuge", 1), (casing, 2), (switch, 1), (silvered, 5))
    make("Arcane", "Arcane_Research_Station", 1, ("Circuitry_Rune_Crystal", 1), (casing, 2), (lens, 1),
         (matrix, 5))

    # The sample's full saved label is part of the cost. Another liquid shares its item ID.
    splice = make("Splicer", "Module_Splicer", 1, ("Circuitry_Mob_Container", 6),
                  ("Circuitry_Ultimate_Cable", 2), ("Infinite_Canister_Sample", 1), returns=(("Infinite_Canister", 1),))
    splice["Input"][-1]["Metadata"] = {
        "InfiniteCanisterFluid": "StrangeMatter",
        "ItemDisplay": {
            "Name": {"RawText": "Strange Matter Canister"},
            "Description": {"MessageId": "infinite.items.Infinite_Canister_Sample.description"},
        },
    }

    for finish, centre in (("Enamel", iron), ("Hazard", copper), ("Jade", cobalt), ("Graphite", "Circuitry_Carbon_Sheet")):
        make("Panels_" + finish, finish + "_Casing", 2, (steel, 4), ("Rock_Stone", 4), (centre, 1))
    make("Reactor_Wall", "Reactor_Wall", 4, (casing, 4), (steel, 4), (cobalt, 1))
    make("Carrier_Core", "Core_Carbon", 1, (silvered, 8), ("Circuitry_Mob_Container", 1))
    make("Bar_Frames", "Machine_Frame", 16, ("Deco_Iron_Bars", 3), (cobalt, 2))
    make("Frames", "Machine_Frame", 16, (iron, 3), (cobalt, 2))
    make("Timber", "Machine_Frame", 1, ("Bench_WorkBench", 1), ("Wood_Planks", 8))
    for name, metal in (("Copper", copper), ("Iron", iron)):
        make("Blue_" + name, "Core_Copper", 1, (metal, 8), ("Ingredient_Crystal_Blue", 1))
    for name, jacket in (("Carbon", fibre), ("Cobalt", cobalt)):
        make("Red_" + name, "Core_Steel", 1, (jacket, 8), (red, 1))
    make("Silicon", "Core_Silicon", 1, (casing, 8), (matter, 1))
    make("Cobalt", "Core_Cobalt", 1, (carbide, 8), (processor, 1))
    # A sleeve also works as a liner if the factory produces no carriers.
    make("Carbon", "Core_Carbon", 1, (silvered, 8), ("Circuitry_Insulated_Sleeve", 1))
    make("Extender", "Extender_Module", 1, (casing, 4), ("Circuitry_Core_Copper", 4), (silvered, 1))

    make("Wire", "Cable", 6, (electrum, 3))
    make("Fluid", "Fluid_Pipe", 6, (silicon, 3), (copper, 6))
    make("Item", "Item_Pipe", 6, (cobalt, 3), ("Wood_Planks", 6))
    for kind in ("Cable", "Advanced_Cable", "Ultimate_Cable", "Fluid_Pipe", "Item_Pipe"):
        bare = "Circuitry_" + kind
        make("Frame_" + kind, "Framed_" + kind, 8, (bare, 8), (casing, 1))
        make("Duct_" + kind, kind + "_Duct", 4, (bare, 4), (casing, 1), ("Rock_Stone", 4))
    make("Glass", "Glass_Item_Pipe", 6, (cobalt, 1), ("Wood_Planks", 6), (window, 2))
    make("Clear", "Glass_Item_Pipe", 8, ("Circuitry_Item_Pipe", 8), (window, 1))
    make("Close", "Item_Pipe", 8, ("Circuitry_Glass_Item_Pipe", 8), ("Wood_Planks", 1))
    make("Pillars", "Enamel_Pillar", 6, (fibre, 3), (steel, 6))
    make("Girders", "Enamel_Girder", 6, (fibre, 3), (steel, 6))
    make("Windows", "Enamel_Window", 4, (steel, 4), ("Ingredient_Crystal_Cyan", 4), (casing, 1))

    # Component kits for workshop fittings, towers and service equipment.
    control = "Circuitry_Logic_Board"
    prism = "Circuitry_Prism_Dust"
    cell = "Circuitry_Battery_Cell"
    battery = "Circuitry_High_Capacity_Battery"
    kettle = "Alchemy_Cauldron"
    ice = "Rock_Ice"
    carrier = "Circuitry_Mob_Container"
    anchor = "Circuitry_Phase_Anchor"
    cable = "Circuitry_Cable"
    high_line = "Circuitry_Ultimate_Cable"
    feeder = "Circuitry_Item_Pipe"
    relay = "Circuitry_Piston"
    yellow = "Ingredient_Crystal_Yellow"
    make("Spanner", "Infinite_Wrench", 1, (steel, 3), (cobalt, 1))
    make("Link", "Link_Tool", 1, (steel, 2), (electrum, 1), (control, 3), (plastic, 1))
    for fruit in range(4):
        poisons = (("Plant_Crop_Mushroom_Cap_Poison", 3 - fruit), ("Plant_Fruit_Poison", fruit))
        make("Weed" + (f"_Fruit_{fruit}" if fruit else ""), "Weed_Killer", 1,
             *(p for p in poisons if p[1]), ("Circuitry_Raw_Resin", 3), ("Infinite_Canister", 1))
    make("Lamp", "Industrial_Light", 6, (yellow, 3), (steel, 6))
    for suffix, chain in (("", "Chain_Small"), ("_Chains", "Chains"), ("_Vertical", "Chains_Vertical")):
        make("Pendant" + suffix, "Hanging_Light", 1, ("Deco_Iron_" + chain, 1), ("Circuitry_Industrial_Light", 1))
    make("Push", "Industrial_Switch", 1, (copper, 1), (steel, 1))
    make("Lever", "Industrial_Switch", 1, (fibre, 1), (steel, 1))
    make("Door", "Industrial_Door", 1, (steel, 6))
    make("Hangar", "Hangar_Door", 1, (steel, 7), (motor, 2))
    make("Foundry", "Foundry", 1, (kettle, 1), (electrum, 1), (motor, 1), (copper, 2))
    make("Refinery", "Refinery", 1, ("Circuitry_Refinery_Chamber", 3), (motor, 1), (kettle, 1), (steel, 2))
    make("Chill", "Industrial_Chiller", 1, (kettle, 1), (ice, 2), (motor, 1), (iron, 5))
    make("Bio", "Bio_Generator", 1, (generator, 1), (winding, 2), (switch, 1), ("Circuitry_Ingot_Spring_Steel", 5))
    make("Steam", "Steam_Turbine", 1, (generator, 1), (copper, 2), (winding, 1), (electrum, 5))
    make("Solar", "Solar_Panel", 1, (generator, 1), (switch, 2), (pack, 1), (prism, 5))
    make("Carry", "High_Capacity_Battery", 1, (cell, 1), (winding, 1), (silicon, 1), (cobalt, 3))
    make("Store", "Large_Battery", 1, (pack, 3), (steel, 2), (carrier, 1), (switch, 1), (winding, 2))
    make("Storage", "Grand_Archive", 1, (prism, 3), (silvered, 2), ("Circuitry_Large_Battery", 1),
         (switch, 1), (logic, 2))
    make("Portable", "Portable_Tank", 1, (copper, 6), (window, 1), (pipe, 2))
    for seal_name, seal in (("Polymer", resin), ("Chip", silicon)):
        make("Portable_" + seal_name, "Refinery_Chamber", 1, ("Circuitry_Portable_Tank", 1),
             (seal, 2), ("Circuitry_Enamel_Pillar", 1), (copper, 5))
    make("Booster", "Pipe_Booster", 1, (feeder, 6), (motor, 1), (pipe, 2))
    make("Inlet", "Fluid_Module", 1, (silicon, 1), (electrum, 2), (pipe, 1), (fibre, 5))

    # A Logic Board can go straight from the assembly line into these kits.
    make("Plant", "Block_Placer", 1, (casing, 1), (motor, 2), (control, 2), (frame, 1), (copper, 3))
    make("Nourish", "Fertilizer", 1, (casing, 1), (motor, 2), (silicon, 2), (control, 1), (copper, 3))
    make("Harvest", "Harvest_Module", 1, (casing, 1), (motor, 2), (control, 1), (fibre, 5))
    make("Sort", "Item_Filter", 1, (casing, 1), ("Wood_Planks", 7), (control, 1))
    make("Spin_Board", "Centrifuge", 1, (casing, 1), (control, 2), (motor, 2), (steel, 1), ("Infinite_Canister", 3))

    # Beacon, infusion and accelerator components.
    soul = "Circuitry_Soul_Crucible"
    ring = "Circuitry_Field_Channel"
    make("Infusion", "Rune_Infuser", 1, (silvered, 1), (arc, 2), (soul, 1), ("Deco_Book_Pile_Small", 5))
    make("Hatch", "Brood_Beacon", 1, ("Circuitry_Cage_Frame", 6), ("Circuitry_Rune_Crystal", 1), (soul, 2))
    make("Cage", "Cage_Frame", 2, (plastic, 3), ("Deco_Iron_Bars", 6))
    # The native bench may count one orchid twice if a bill names it and its Flowers family.
    # Keep the direct red and all-orchid batches disjoint and bind the three orchids for mixed stock.
    orchid = "Plant_Flower_Orchid_Poisoned"
    make("Bloom", "Soul_Bloom", 1, (orchid, 3), ("Plant_Flower_Common_Red", 2))
    make("Bloom_Orchids", "Soul_Bloom", 1, (orchid, 5))
    make("Bundle", "Orchid_Bundle", 1, (orchid, 3))
    make("Bloom_Mixed", "Soul_Bloom", 1, ("Circuitry_Orchid_Bundle", 1), ("Flowers", 2))
    make("Pole", "Transmission_Pole", 1, (winding, 2), (electrum, 2), (battery, 1), (fibre, 3))
    make("Linear", "Linear_Motor", 1, (electrum, 3), (high_line, 1), (silvered, 1), ("Circuitry_Lift_Impeller", 2))
    make("Beam", "Field_Accelerator", 1, ("Circuitry_Linear_Motor", 1), (switch, 2), (relay, 1), (silvered, 5))
    make("Channel", "Field_Channel", 1, (window, 2), (high_line, 1), (steel, 3), (red, 1))
    make("Sensor", "Field_Detector", 1, (ring, 1), ("Circuitry_Machine_Reader", 1))
    make("Absorb", "Tachyon_Absorber", 1, (high_line, 6), ("Circuitry_Solar_Panel", 1), (anchor, 2))

    # Coating pigments and reactor components.
    for colour, base, tint in (
        ("Glacier", "Circuitry_Dust_Carbide", "Plant_Petals_Cyan"),
        ("Woodland", "Circuitry_Biomass", "Plant_Petals_Green"),
        ("Scarlet", red, "Plant_Petals_Red"),
        ("Amber", "Circuitry_Dust_Electrum", "Circuitry_Dust_Copper"),
        ("Chalk", "Circuitry_Quartz_Dust", "Plant_Petals_White"),
        ("Amethyst", prism, "Plant_Petals_Purple"),
        ("Graphite", fibre, "Ingredient_Bar_Onyxium"),
        ("Lagoon", matter, "Ingredient_Crystal_Void"),
        ("Industrial", window, "Plant_Petals_Yellow"),
    ):
        make("Pigment_" + colour, "Paint_" + colour, 4, (base, 1), (tint, 2), (plastic, 2))
    wall = "Circuitry_Reactor_Wall"
    mirror = "Circuitry_Neutron_Reflector"
    filter_part = "Circuitry_Item_Filter"
    make("Rod", "Reactor_Rod", 1, (plastic, 1), (arc, 2))
    make("Rod_Pair", "Reactor_Double_Rod", 1, (mirror, 1), ("Circuitry_Reactor_Rod", 2))
    make("Rod_Bundle", "Reactor_Quad_Rod", 1, (mirror, 1), ("Circuitry_Reactor_Double_Rod", 2))
    make("Reflect", "Neutron_Reflector", 1, (wall, 4), (carbide, 4), (silvered, 1))
    make("Controller", "Fission_Reactor", 1, (wall, 1), (control, 2))
    make("Power_Port", "Reactor_Outlet", 1, (electrum, 3), (cable, 1), (wall, 1), (iron, 2))
    make("Monitor", "Reactor_Monitor", 1, (control, 3), (switch, 1), (wall, 1), (red, 2))
    def storage(suffix, *parts):
        make("Inventory" + suffix, "Inventory_Module", 1, (motor, 1), *parts, (control, 1), (fibre, 5))
        make("Fuel_Port" + suffix, "Reactor_Fuel_Port", 1, (feeder, 3), (filter_part, 1), (wall, 1), *parts)

    def charger(suffix, crate):
        for label, part in (("Board", control), ("Crystal", "Rock_Crystal_Red_Block")):
            make("Charger_" + label + suffix, "Charge_Station", 1,
                 (crate, 3), (cable, 2), (part, 1), (relay, 1), (steel, 2))

    # Keep one-step recipes for matching chests. Drawers let a player mix styles without
    # generating thousands of separate pair and triple bills in the Workbench menu.
    wooden, lined = "Circuitry_Wooden_Drawer", "Circuitry_Lined_Drawer"
    for kind in WOODEN_CHESTS + OTHER_CHESTS:
        chest = "Furniture_" + kind
        suffix = "" if kind == "Crude_Chest_Small" else "_" + kind.removesuffix("_Chest_Small")
        storage(suffix, (chest, 2))
        if kind in WOODEN_CHESTS:
            charger(suffix, chest)
        drawer = "Wooden_Drawer" if kind in WOODEN_CHESTS else "Lined_Drawer"
        make("Drawer_" + kind, drawer, 1, (chest, 1))
    storage("_Wooden_Drawers", (wooden, 2))
    storage("_Lined_Drawers", (lined, 2))
    storage("_Mixed_Drawers", (wooden, 1), (lined, 1))
    charger("_Wooden_Drawers", wooden)
    make("Cold_Port", "Reactor_Coolant_Port", 1, (feeder, 3), (filter_part, 1), (wall, 1), (ice, 2))
    make("Condense", "Reactor_Absorber", 1, (ice, 2), (window, 4), (steel, 1))
    make("Vent", "Reactor_Vent", 1, (motor, 1), (fibre, 4))
    make("Thermal", "Reactor_Heat_Pipe", 1, (electrum, 1), ("Ingredient_Bar_Gold", 4))
    make("Charge", "Fission_Charge", 1, (carrier, 4), ("Circuitry_Uranium_Pellet", 4), ("Circuitry_Ember_Charge", 1))
    make("Nova", "Nova_Charge", 1, (anchor, 4), ("Circuitry_Plutonium_Pellet", 4), ("Circuitry_Ember_Charge", 1))
    return jobs
