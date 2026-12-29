"""Lattice's workbench and processing recipes. No mod-specific inputs outside Lattice."""

IRON, COPPER, GOLD = ("Ingredient_Bar_" + m for m in ("Iron", "Copper", "Gold"))
CYAN, BLUE, PURPLE = ("Ingredient_Crystal_" + m for m in ("Cyan", "Blue", "Purple"))
CARBON = "Ingredient_Charcoal"
MATERIALS, DEVICES, PROCESSES = {}, {}, {}
CAPACITY = {"Controller": 8000, "Energy_Acceptor": 8000, "Energy_Cell": 200000,
            "Dense_Energy_Cell": 1600000, "Creative_Energy_Cell": 10000000, "Vibration_Chamber": 16000,
            "Growth_Accelerator": 4000, "Resonance_Generator": 4000, "Crank": 4000, "Charger": 4000, "Inscriber": 4000, "Cell_Chest": 4000}


def _check_new_name(name):
    if name in MATERIALS or name in DEVICES:
        raise ValueError(f"Duplicate Lattice item ID: Lattice_{name}")


def part(name, *bill, count=1, stack=100):
    _check_new_name(name)
    MATERIALS[name] = (bill, count, stack)


def device(name, *bill, count=1):
    _check_new_name(name)
    DEVICES[name] = (bill, count, 100 if name.endswith("_Cable") or name == "Power_Fibre" else 64)


def process(machine, name, *bill, count=1):
    part(name)
    PROCESSES[name] = (machine, bill, count)


def item(name):
    return name if name.startswith(("Ingredient_","Bench_","Rock_","Furniture_","Deco_","Metal_")) else "Lattice_" + name


def inputs(bill):
    return [{"ItemId": item(i[0]), "Quantity": i[1]} if isinstance(i, tuple) else {"ItemId": item(i), "Quantity": 1}
            for i in bill]


part("Prism", CYAN, BLUE, count=4)
part("Silicon", CYAN, CARBON, count=4)
part("Frame", (IRON, 3), COPPER)
part("Glass_Fibre", "Prism", COPPER, count=4)
device("Crank", IRON, (COPPER, 2))
device("Charger", "Frame", (COPPER, 3), CYAN)
device("Inscriber", "Frame", (IRON, 2), COPPER, BLUE)
device("Vibration_Chamber", "Frame", (COPPER, 3), (CARBON, 2))
process("Charger", "Charged_Prism", "Prism")
part("Phase_Crystal", "Charged_Prism", PURPLE, COPPER, count=4)
for kind, ingredient in (("Logic", GOLD), ("Engineering", IRON), ("Calculation", "Prism"), ("Silicon", "Silicon")):
    part(kind + "_Press", (IRON, 2), ingredient if ingredient != IRON else BLUE, stack=64)
    process("Inscriber", kind + "_Print", kind + "_Press", ingredient)
    if kind != "Silicon":
        process("Inscriber", kind + "_Processor", kind + "_Print", "Silicon_Print", COPPER)
logic, calc, eng = "Logic_Processor", "Calculation_Processor", "Engineering_Processor"
phase = "Phase_Crystal"
part("Formation_Core", logic, phase, "Prism")
part("Annihilation_Core", logic, phase, CARBON)
part("Blank_Pattern", "Glass_Fibre", "Silicon", IRON, count=3)
for kind in ("Encoded","Processing","Smithing","Stonecutting"):
    part(kind+"_Pattern",stack=1)
for name, mineral in (("Speed", CYAN), ("Inverter", CARBON), ("Fuzzy", PURPLE)):
    part(name + "_Card", calc, mineral, stack=64)
part("Crafting_Card", calc, "Blank_Pattern", stack=64)
part("Memory_Card", logic, "Glass_Fibre", stack=1)
part("Basic_Card", GOLD, IRON, COPPER, count=2)
part("Advanced_Card", "Basic_Card", calc, phase, count=2)
part("Capacity_Card", "Basic_Card", "Prism", stack=64)
part("Signal_Card", "Basic_Card", COPPER, stack=64)
part("Energy_Card", "Advanced_Card", "Charged_Prism", stack=64)
part("Equal_Distribution_Card", "Advanced_Card", logic, stack=64)
part("Void_Card", "Advanced_Card", "Annihilation_Core", stack=64)
part("View_Cell", "Item_Housing", "Prism_Glass", calc, stack=1)
part("Creative_Cell", stack=1)
for medium, mineral in (("Item", IRON), ("Fluid", COPPER)):
    part(medium + "_Housing", "Glass_Fibre", (mineral, 2))
part("Blank_Book",("Ingredient_Fibre",3),CARBON)
part("Guide","Glass_Fibre",IRON,stack=1)
part("Wireless_Receiver","Phase_Pearl",("Prism_Glass",2),IRON)
device("Crafting_Unit","Frame",eng)
for k in (1, 4, 16, 64, 256):
    component = f"Memory_{k}K"
    if k == 1:
        part(component, logic, ("Prism", 2), COPPER)
    else:
        part(component, (f"Memory_{k // 4}K", 3), calc, phase)
    for medium in ("Item", "Fluid"):
        part(f"{medium}_Cell_{k}K", component, medium + "_Housing", stack=1)
        part(f"Portable_{medium}_Cell_{k}K", component, medium + "_Housing", "Terminal", "Energy_Cell", stack=1)
    device(f"Crafting_Storage_{k}K", "Crafting_Unit", component)

device("Glass_Cable", "Glass_Fibre", phase, count=4)
device("Covered_Cable", ("Glass_Cable", 4), CARBON, count=4)
device("Smart_Cable", ("Covered_Cable", 4), logic, count=4)
for kind in ("Covered", "Smart"):
    device(f"{kind}_Dense_Cable", (kind + "_Cable", 4), COPPER)
part("Wireless_Terminal", "Terminal", "Energy_Cell", "Wireless_Receiver", stack=1)
part("Wireless_Crafting_Terminal", "Crafting_Terminal", "Energy_Cell", "Wireless_Receiver", stack=1)
part("Wireless_Booster", CYAN, COPPER, phase, count=2, stack=64)
device("Wireless_Access_Point", "Glass_Cable", "Frame", calc, "Wireless_Receiver")
device("Controller", "Frame", (phase, 4), eng)
device("Drive", "Frame", (eng, 2), ("Glass_Cable", 2))
device("Cell_Chest", "Frame", "Terminal", "Glass_Cable")
device("Cell_Workbench", "Frame", "Glass_Fibre", logic)
device("IO_Port", "Frame", ("Glass_Cable", 2), "Drive", logic)
device("Power_Fibre", ("Glass_Fibre", 3), "Charged_Prism", count=3)
device("Resonance_Generator", "Frame", "Charged_Prism", (phase, 4), eng)
device("Condenser", "Frame", "Annihilation_Core", "Fluid_Housing", "Memory_1K")
part("Matter_Ball")
part("Fluid_Parcel",stack=1)
LAB_BLOCKS=("Lab_Supply","Lab_Node","Lab_Builder","Lab_Dynamo")
LAB_TOOLS=("Lab_Probe","Lab_Eraser","Lab_Meteor","Lab_Copier")
for fixture in LAB_BLOCKS:
    device(fixture)
for instrument in LAB_TOOLS:
    part(instrument,stack=1)

part("Index_Entry",stack=1)
part("Unavailable_Entry",stack=1)
part("Singularity")
part("Entangled_Singularity",stack=64)
device("Quantum_Ring","Matrix_Frame","Memory_1K",eng,(phase,2))
device("Pulse_Charge","Charged_Prism","Rift_Dust",("Sky_Dust",2),count=2)
device("Bright_Panel","Prism_Fixture","Covered_Cable","Prism_Glass",count=2)
device("Illuminated_Panel","Bright_Panel","Sky_Dust")
device("Dark_Panel","Illuminated_Panel",CARBON)
device("Energy_Acceptor", "Frame", "Glass_Fibre", phase)
device("Energy_Cell", "Frame", (phase, 3), ("Prism", 2))
device("Dense_Energy_Cell", ("Energy_Cell", 8), calc)
device("Creative_Energy_Cell")
device("Terminal", "Glass_Fibre", "Formation_Core", "Annihilation_Core", logic)
device("Crafting_Terminal", "Terminal", calc, "Frame")
device("Pattern_Terminal", "Crafting_Terminal", eng)
device("Pattern_Access_Terminal", "Terminal", eng)
device("Pattern_Provider", "Frame", "Annihilation_Core", "Formation_Core", "Blank_Pattern")
device("Assembler", "Frame", "Annihilation_Core", "Formation_Core", eng)
device("Crafting_Accelerator", "Crafting_Unit", eng)
device("Crafting_Monitor", "Crafting_Unit", "Storage_Monitor")
device("Storage_Monitor", "Glass_Fibre", logic, CYAN)
device("Conversion_Monitor", "Storage_Monitor", "Annihilation_Core", "Formation_Core")
device("Interface", "Frame", "Formation_Core", "Annihilation_Core")
device("Import_Bus", "Glass_Cable", "Annihilation_Core", IRON)
device("Export_Bus", "Glass_Cable", "Formation_Core", IRON)
device("Storage_Bus", "Interface", "Glass_Cable", IRON)
for name in ("Import_Bus", "Export_Bus"):
    device("Fluid_" + name, name, "Fluid_Housing")
device("Formation_Plane", "Formation_Core", "Export_Bus", "Frame")
device("Annihilation_Plane", "Annihilation_Core", "Import_Bus", "Frame")
device("Toggle_Bus", "Glass_Cable", COPPER, CYAN)
device("Inverted_Toggle_Bus", "Toggle_Bus", CARBON)
device("Level_Emitter", "Glass_Cable", calc, COPPER)
device("Energy_Emitter", "Level_Emitter", phase)
for medium, mineral in (("Item", IRON), ("Fluid", BLUE), ("Power", GOLD), ("Signal", COPPER)):
    device(medium + "_Tunnel", "Smart_Cable", eng, phase, mineral, count=2)
device("Quantum_Link", "Controller", ("Dense_Energy_Cell", 2), "Memory_16K", (phase, 8))

device("Spatial_Anchor", "Frame", ("Phase_Pearl", 2), "Memory_4K", eng)
device("Spatial_Pylon", "Matrix_Frame", "Prism_Glass", phase, count=2)
device("Spatial_IO_Port", "IO_Port", "Phase_Pearl", "Matrix_Frame", eng)
for edge in (2,16,128):
    part(f"Spatial_Component_{edge}", "Memory_1K" if edge==2 else (f"Spatial_Component_{edge//8}", 3),
         "Phase_Pearl", eng, "Prism_Dust")
    part(f"Spatial_Cell_{edge}", f"Spatial_Component_{edge}", "Item_Housing", stack=1)

# Natural crystals and architectural blocks do not contain networking components.
TERRAIN = {}
BUDS = ("Small_Prism_Bud", "Medium_Prism_Bud", "Large_Prism_Bud", "Prism_Cluster")
BUDDING = tuple(quality + "_Budding_Prism" for quality in ("Flawless", "Flawed", "Chipped", "Damaged"))
STONE = ("Sky_Stone", "Smooth_Sky_Stone", "Sky_Stone_Brick", "Sky_Stone_Small_Brick")
PRISM = ("Prism_Block", "Smooth_Prism", "Cut_Prism", "Prism_Brick", "Prism_Pillar", "Chiseled_Prism")
NATURAL = {"Meteor_Core", "Sky_Stone", *BUDDING, *BUDS, "Amethyst_Cluster"}
SHAPES = ("Stairs", "Slab", "Wall")


def terrain(name, *bill, count=1, base=None, shape="Block"):
    _check_new_name(name)
    TERRAIN[name] = (base or name, shape)
    DEVICES[name] = (bill, count, 100)


device("Sky_Stone_Chest", ("Sky_Stone", 8))
device("Smooth_Sky_Stone_Chest", ("Smooth_Sky_Stone", 8))
device("Sky_Stone_Tank", ("Sky_Stone", 6), ("Prism_Glass", 2))
device("Light_Detector", "Prism_Fixture", COPPER, "Prism_Glass")
device("Light_Tunnel","Smart_Cable", eng, phase, "Prism_Fixture", count=2)
device("Network_Tunnel","Smart_Cable", eng, phase, "Glass_Cable", count=2)
device("Growth_Accelerator", "Frame", "Power_Fibre", (phase, 2), "Charged_Prism")
part("Survey_Compass", (IRON, 4), COPPER, stack=1)
part("Meteorite_Compass", (IRON, 4), "Charged_Prism", stack=64)
part("Prism_Dust", "Prism")
part("Phase_Dust", phase)
part("Phase_Pearl", ("Phase_Dust", 4), "Charged_Prism", PURPLE)
part("Sky_Dust", "Sky_Stone")
part("Rift_Dust", "Phase_Pearl", "Sky_Dust", count=4)
for name in BUDS + BUDDING + ("Meteor_Core", "Sky_Stone", "Amethyst_Cluster"):
    terrain(name)
terrain("Spent_Core", ("Sky_Stone", 4), "Prism_Dust")
terrain("Prism_Block", ("Prism", 4))
terrain("Phase_Block", (phase, 4))
terrain("Prism_Glass", ("Prism_Dust", 2), CYAN, count=4)
terrain("Radiant_Glass", ("Prism_Glass", 2), "Charged_Prism", count=2)
terrain("Prism_Fixture", "Charged_Prism", IRON, count=2)
terrain("Matrix_Frame", (IRON, 2), ("Prism_Glass", 2), "Frame", count=2)
for family in (STONE, PRISM):
    for i in range(1,len(family)):
        terrain(family[i], (family[i-1], 2), count=2)
for base in STONE + PRISM + ("Phase_Block",):
    for style, cost, out in (("Stairs", 3, 4), ("Slab", 1, 2), ("Wall", 2, 3)):
        terrain(base + "_" + style, (base,cost), base=base, shape=style, count=out)

# The two base sets share iron handling. Phase fitting upgrades either mineral.
GEAR={}
part("Ember_Prism","Prism_Dust","Sky_Dust",CARBON,count=2)
part("Phase_Template",("Phase_Dust",3),"Prism_Glass",eng)
part("Name_Press",stack=64)
part("Blank_Die",IRON,"Sky_Dust")
for gem in ("Prism","Ember","Phase"):
    for kind,amount in (("Sword",2),("Pickaxe",3),("Shovel",1),("Axe",3),("Hoe",2),("Wrench",3),("Knife",1)):
        if gem=="Phase" and kind in ("Wrench","Knife"):
            continue
        name=gem+"_"+kind
        GEAR[name]=(gem,kind)
        if gem=="Phase":
            part(name,"Phase_Template",(phase,amount),"Prism_"+kind,stack=1)
        else:
            part(name,(gem if gem=="Prism" else "Ember_Prism",amount),IRON,"Glass_Fibre",stack=1)
part("Network_Tool","Prism_Wrench","Terminal",calc,stack=1)
GEAR["Network_Tool"]=("Phase","Wrench")

# Order is the same as a cable's numeric colour selector.
PALETTE = {
    "White":("F1FAFF","White"), "Orange":("F87528","Red","Yellow"),
    "Magenta":("DB42CD","Pink","Purple"), "Light_Blue":("67C4FF","Blue","White"),
    "Yellow":("FFD847","Yellow"), "Lime":("93E441","Green","Yellow"),
    "Pink":("F793B8","Pink"), "Gray":("515B70","Void","White"),
    "Light_Gray":("A5AFC3","Void","White","White"), "Cyan":("11C4C9","Cyan"),
    "Purple":("8A55DD","Purple"), "Blue":("3568E7","Blue"), "Brown":("97532D","Red","Green"),
    "Green":("378948","Green"), "Red":("DC3341","Red"), "Black":("222433","Void"),
}
CRYSTALS = {"Ingredient_Crystal_"+c for _,*colours in PALETTE.values() for c in colours}
for colour,(_, *mix) in PALETTE.items():
    pigments = [("Ingredient_Crystal_"+c,mix.count(c)) for c in dict.fromkeys(mix)]
    part("Memory_Card_"+colour,stack=1)
    part("Paintball_"+colour,("Matter_Ball",8),*pigments,count=8)
    part("Lumen_Paintball_"+colour,("Paintball_"+colour,8),"Charged_Prism",count=8)
part("Cable_Anchor",IRON,"Prism_Dust",count=4)
part("Facade","Cable_Anchor","Frame",stack=64)
for base in ("Sky_Stone","Prism_Brick","Phase_Block","Smooth_Prism"):
    part("Facade_"+base,"Cable_Anchor",base,stack=64)
part("Solvent","Prism_Dust","Ingredient_Crystal_White",count=8)
part("Charged_Staff",("Charged_Prism",2),IRON,"Energy_Card",stack=1)
part("Matter_Cannon","Memory_1K","Annihilation_Core",eng,"Energy_Card",(IRON,3),stack=1)
part("Entropy_Manipulator","Formation_Core","Annihilation_Core","Energy_Card","Phase_Pearl",stack=1)
part("Colour_Applicator","Memory_1K","Formation_Core",calc,"Energy_Card",stack=1)
device("Paint")
NATURAL.add("Paint")

DYED_CABLES = {base+"_"+colour:(base,colour,index) for base in DEVICES if base.endswith("_Cable")
                for index,colour in enumerate(PALETTE,1)}
for name,(base,colour,_) in DYED_CABLES.items():
    _check_new_name(name)
    DEVICES[name] = (((base,8),"Paintball_"+colour),8,100)

# Make progression failures visible before the server sees the assets.
def reachable():
    made = {IRON, COPPER, GOLD, CYAN, BLUE, PURPLE, CARBON, "Ingredient_Fibre"} | CRYSTALS | {item(n) for n in NATURAL}
    while True:
        before = len(made)
        for name, (bill, _, _) in {**MATERIALS, **DEVICES}.items():
            if name in PROCESSES:
                machine, bill, _ = PROCESSES[name]
                if item(machine) not in made:
                    continue
            if bill and all(p["ItemId"] in made for p in inputs(bill)):
                made.add(item(name))
        if item("Cell_Workbench") in made and item("Memory_Card") in made:
            made.update(item("Memory_Card_"+c) for c in PALETTE if item("Paintball_"+c) in made)
        if item("Condenser") in made and item("Memory_1K") in made:
            made.add(item("Matter_Ball"))
            if item("Memory_64K") in made:
                made.add(item("Singularity"))
                if item("Pulse_Charge") in made and item("Rift_Dust") in made:
                    made.add(item("Entangled_Singularity"))
        if len(made) == before:
            break
    missing = {item(n) for n in MATERIALS | DEVICES} - made
    assert missing == {"Lattice_Encoded_Pattern", "Lattice_Processing_Pattern", "Lattice_Smithing_Pattern",
                       "Lattice_Stonecutting_Pattern", "Lattice_Creative_Energy_Cell", "Lattice_Creative_Cell", "Lattice_Fluid_Parcel", "Lattice_Index_Entry", "Lattice_Unavailable_Entry", "Lattice_Name_Press"} | {item(n) for n in LAB_BLOCKS+LAB_TOOLS}, missing
