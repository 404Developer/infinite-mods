"""Additional Workbench batches for builders and equipped factories.

These are separate recipe IDs so the small starter recipes and player-saved
patterns keep their inputs, outputs and costs. Inputs are always Hytale items.
"""
from lattice_catalog import IRON, COPPER, GOLD, PALETTE, STONE, PRISM, calc, eng, logic, phase

RED="Ingredient_Crystal_Red"
GLOW="Ingredient_Crystal_Yellow"
WOOL="Ingredient_Fabric_Scrap_Wool"
STICK="Ingredient_Stick"
TORCH="Furniture_Crude_Torch"
CHEST="Furniture_Crude_Chest_Small"
GLASS="Glass_Fibre"
FIBRE="Power_Fibre"
DUST="Phase_Dust"
TABLE="Bench_WorkBench"


def batches(make):
    def add(product,*bill,count=1,key=None,metadata=None):
        make("Workshop_"+(key or product),product,bill,count,metadata=metadata)

    for base in STONE+PRISM+("Phase_Block",):
        add(base+"_Slab",(base,3),count=6)
        add(base+"_Stairs",(base,6),count=4)
        add(base+"_Wall",(base,6),count=6)
    for name,base in (("Sky_Stone_Brick","Smooth_Sky_Stone"),("Sky_Stone_Small_Brick","Sky_Stone_Brick"),
                      ("Cut_Prism","Prism_Block"),("Prism_Brick","Cut_Prism")):
        add(name,(base,4),count=4)
    add("Smooth_Prism","Cut_Prism")
    add("Prism_Pillar",("Cut_Prism",2),count=2)
    add("Chiseled_Prism",("Cut_Prism_Slab",2))
    add("Prism_Glass",("Prism_Dust",5),(GLASS,4),count=4)
    add("Radiant_Glass","Prism_Glass",(GLOW,2))
    add("Light_Detector","Cable_Anchor","Ember_Prism")
    add("Sky_Stone_Tank",("Sky_Stone",8),"Prism_Glass")
    add("Pulse_Charge",("Ingredient_Powder_Boom",2),("Prism_Dust",2))
    add("Phase_Pearl","Ingredient_Void_Essence",(DUST,4),(phase,4))
    add("Spent_Core",("Smooth_Sky_Stone",4),"Controller","Calculation_Press","Engineering_Press",
        "Logic_Press","Silicon_Press",count=4)

    for material,crystal in (("Prism","Prism"),("Ember","Ember_Prism")):
        for tool,qty in (("Axe",3),("Hoe",2),("Pickaxe",3),("Shovel",1),("Sword",2)):
            add(material+"_"+tool,(crystal,qty),(STICK,1 if tool=="Sword" else 2))
            add("Phase_"+tool,"Phase_Template","Phase_Block",material+"_"+tool,
                key=("Ember_" if material=="Ember" else "")+"Phase_"+tool)
        add(material+"_Wrench",(crystal,5))
        add(material+"_Knife",(crystal,2),IRON,(STICK,2))
    add("Phase_Template",phase,"Blank_Book")
    add("Charged_Staff",(IRON,2),"Charged_Prism")
    add("Matter_Cannon",(IRON,3),"Formation_Core","Memory_4K","Energy_Cell")
    add("Colour_Applicator",(IRON,2),"Formation_Core","Memory_4K","Energy_Cell")
    add("Entropy_Manipulator",(IRON,2),eng,phase,"Energy_Cell")
    add("Network_Tool",CHEST,"Illuminated_Panel",calc,"Prism_Wrench")
    add("Memory_Card",(IRON,2),(GOLD,2),RED,calc)
    for pigment in PALETTE:
        add("Lumen_Paintball_"+pigment,("Paintball_"+pigment,8),GLOW,count=8)

    add("Formation_Core",logic,DUST,"Prism",count=2)
    add("Annihilation_Core",logic,DUST,"Ember_Prism",count=2)
    add("Basic_Card",(IRON,3),(GOLD,2),RED,calc,count=2)
    add("Advanced_Card",(IRON,3),("Rock_Gem_Diamond",2),RED,calc,count=2)
    add("Speed_Card","Advanced_Card",phase)
    add("Fuzzy_Card","Advanced_Card",WOOL)
    add("Inverter_Card","Advanced_Card",TORCH)
    add("Signal_Card","Basic_Card",TORCH)
    add("Energy_Card","Advanced_Card","Dense_Energy_Cell")
    add("Crafting_Card","Basic_Card",TABLE)
    add("Equal_Distribution_Card","Advanced_Card",calc)
    add("Void_Card","Basic_Card",calc)
    add("Blank_Pattern","Prism",(IRON,2),COPPER,("Prism_Glass",2),(GLOW,3),count=2)
    add("Power_Fibre",(GLASS,6),("Prism_Dust",3),count=3)
    add("Glass_Cable",FIBRE,(phase,2),count=4)
    add("Covered_Cable",WOOL,"Glass_Cable")
    add("Covered_Dense_Cable",("Covered_Cable",4))
    add("Smart_Cable","Covered_Cable",RED,GLOW)
    add("Smart_Dense_Cable","Covered_Dense_Cable",RED,GLOW)
    add("Item_Housing",(IRON,2),COPPER,("Prism_Glass",2),(RED,3))
    add("Fluid_Housing",(COPPER,3),("Prism_Glass",2),(RED,3))
    add("Memory_1K",logic,("Prism",4),(RED,4))
    for rank,flux in ((4,RED),(16,GLOW),(64,GLOW),(256,"Sky_Dust")):
        add(f"Memory_{rank}K",(f"Memory_{rank//4}K",3),calc,"Prism_Glass",(flux,4))
    for size,part in ((2,"Phase_Pearl"),(16,"Spatial_Component_2"),(128,"Spatial_Component_16")):
        add(f"Spatial_Component_{size}",eng,(part,4),(GLOW,4))
    window=(("Prism_Glass",2),(RED,3))
    add("View_Cell",*window,(IRON,3),"Prism")
    add("View_Cell","Item_Housing","Prism",key="Housed_View_Cell")
    for size in (2,16,128):
        add(f"Spatial_Cell_{size}",*window,(IRON,3),f"Spatial_Component_{size}")
    for rank in (1,4,16,64,256):
        for medium in ("Item","Fluid"):
            shell=((IRON,2),COPPER) if medium=="Item" else ((COPPER,3),)
            add(f"{medium}_Cell_{rank}K",*window,*shell,f"Memory_{rank}K")
            # An old cell still dismantles to its original Terminal.
            add(f"Portable_{medium}_Cell_{rank}K",f"Memory_{rank}K",medium+"_Housing","Cell_Chest",
                "Energy_Cell",metadata={"LatticeChestCase":True})

    add("Controller",eng,(phase,4),("Smooth_Sky_Stone",4))
    add("Crank",COPPER,(STICK,4))
    add("Charger",(IRON,5),(COPPER,2))
    add("Inscriber",(IRON,5),COPPER,("Crank",2))
    add("Energy_Acceptor",(IRON,4),COPPER,("Prism_Glass",4))
    add("Energy_Cell",("Prism",4),(DUST,4),"Prism_Glass")
    add("Vibration_Chamber","Bench_Furnace",(COPPER,2),(IRON,4),"Energy_Acceptor",phase)
    add("Growth_Accelerator",(IRON,4),("Glass_Cable",2),("Prism_Glass",2),"Phase_Block")
    add("Cell_Workbench",CHEST,(WOOL,2),(IRON,5),calc)
    add("Interface",(GLASS,2),(IRON,4),"Formation_Core","Annihilation_Core")
    add("Pattern_Provider",(TABLE,2),(IRON,4),"Formation_Core","Annihilation_Core")
    add("Condenser",(GLASS,4),(IRON,4),DUST)
    add("IO_Port",(GLASS,3),(IRON,2),("Drive",2),"Glass_Cable",logic)
    add("Quantum_Link",("Phase_Pearl",4),("Prism_Glass",4))
    add("Quantum_Ring",(IRON,4),"Energy_Cell",eng,(logic,2),"Smart_Dense_Cable")
    add("Spatial_Anchor",(IRON,2),eng,("Glass_Cable",2),"Spatial_Component_128",("Spatial_Pylon",3))
    add("Spatial_IO_Port",(GLASS,3),(IRON,2),eng,("Glass_Cable",2),"IO_Port")
    add("Spatial_Pylon",("Glass_Cable",2),phase,(DUST,2),("Prism_Glass",4))
    add("Drive",(IRON,4),(eng,2),("Glass_Cable",2))
    add("Cell_Chest",(GLASS,2),COPPER,(IRON,2),("Glass_Cable",2),"Terminal")
    add("Crafting_Unit",(IRON,4),(calc,2),("Glass_Cable",2),logic)
    add("Assembler",(IRON,4),TABLE,"Formation_Core","Annihilation_Core",("Prism_Glass",2))
    add("Resonance_Generator",(COPPER,4),(IRON,3),"Phase_Block","Charged_Prism")
    add("Wireless_Access_Point",calc,"Glass_Cable","Wireless_Receiver")
    add("Wireless_Receiver","Phase_Pearl",(IRON,3),FIBRE)
    add("Wireless_Booster",(IRON,3),DUST,"Prism","Rift_Dust",count=2)
    for panel in ("Terminal","Crafting_Terminal"):
        add("Wireless_"+panel,panel,"Dense_Energy_Cell","Wireless_Receiver")

    add("Export_Bus",(IRON,2),"Formation_Core","Crank")
    add("Import_Bus",(IRON,2),"Annihilation_Core","Crank")
    add("Storage_Bus","Interface",("Crank",2))
    add("Toggle_Bus",(RED,2),("Glass_Cable",2),"Deco_Lever")
    add("Level_Emitter",calc,TORCH)
    add("Energy_Emitter",calc,"Charged_Prism",TORCH)
    add("Illuminated_Panel",(GLOW,2),RED,IRON,("Prism_Glass",3),count=3)
    add("Storage_Monitor","Illuminated_Panel","Level_Emitter")
    add("Terminal","Annihilation_Core","Formation_Core","Illuminated_Panel",logic)
    add("Crafting_Terminal",TABLE,calc,"Terminal")
    add("Pattern_Access_Terminal",eng,"Illuminated_Panel","Pattern_Provider")
    add("Network_Tunnel",(IRON,3),eng,(phase,3))
