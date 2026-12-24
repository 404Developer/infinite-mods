"""Measured Centrifuge baths. Keep fluid instructions off the delivered item stacks."""


def chemistry(recipe):
    plans = {}

    def bath(key, item, liquid, amount, solid, count, seconds, fluid=None, *, units=1, selective=False):
        bench = "Circuitry_Leaching" if selective else "Circuitry_Reaction"
        data = recipe(bench, item, units, [(solid, count)], seconds, fluid=fluid)
        preview = dict(data["PrimaryOutput"])
        preview.setdefault("Metadata", {})["CircuitryInlet"] = dict(Id=liquid, Amount=amount)
        data["PrimaryOutput"] = preview
        plans["Chemistry/" + bench + "_" + key] = data
        return data

    for metal in ("Iron", "Copper", "Silver", "Gold", "Thorium", "Cobalt", "Adamantite", "Mithril", "Onyxium", "Prisma"):
        bath("Acid_" + metal, "Circuitry_Concentrate_" + metal, "SulfuricAcid", 1000,
             "Circuitry_Crystal_" + metal, 3, 3.75, ("MineralSlurry", 250))
    bath("Clay", "Soil_Dirt", "Water", 250, "Soil_Clay", 1, 2.5)
    bath("Wafers", "Circuitry_Carbon_Fibre", "SiliconWash", 1000, "Circuitry_Silicon_Wafer", 4, 5)
    bath("BioResin", "Sands", "Biofuel", 100, "Circuitry_Plant_Resin", 1, 5)
    bath("Briquette", "Circuitry_Bio_Briquette", "Water", 250, "Circuitry_Plant_Resin", 1, 2.5)
    bath("BiomassBlock", "Circuitry_Biomass_Block", "Water", 250, "Circuitry_Plant_Resin", 1, 2.5)
    bath("Wheat", "Plant_Crop_Wheat_Item", "Water", 250, "Circuitry_Plant_Resin", 1, 2.5, units=4)
    bath("Bundle", "Circuitry_Packed_Wheat", "Water", 250, "Circuitry_Raw_Resin", 1, 2.5)
    bath("Raw_Resin", "Circuitry_Raw_Resin", "Water", 500, "Circuitry_Plastic", 1, 6)
    bath("Raw_Polymer", "Circuitry_Raw_Resin", "MineralSlurry", 250, "Circuitry_Plastic", 2, 6)
    bath("Resin", "Circuitry_Plant_Resin", "Water", 500, "Circuitry_Plastic", 2, 2)
    bath("Fuel", "Circuitry_Prism_Dust", "Diesel", 1000, "Circuitry_Carbon_Dust", 1, 2.5, ("Turbofuel", 1000))
    bath("Wash", "Circuitry_Silicon", "Naphtha", 1000, "Circuitry_Carbon_Dust", 1, 2.5, ("SiliconWash", 1000))
    bath("Quartz", "Circuitry_Quartz_Dust", "Naphtha", 1000, "Soil_Sand_White", 1, 2.5, ("SiliconWash", 1000))
    bath("Gravel", "Soil_Quartzite_Gravel", "Naphtha", 1000, "Soil_Sand", 1, 4, ("SiliconWash", 50))
    bath("Polymer", "Sands", "Naphtha", 100, "Circuitry_Plant_Resin", 2, 2.5)
    bath("Battery", "Circuitry_Steel_Bars", "SulfuricAcid", 1000, "Circuitry_Battery", 2, 2.5)
    bath("Cell", "Circuitry_Steel_Bars", "SulfuricAcid", 1000, "Circuitry_Battery_Cell", 2, 2.5, selective=True)
    bath("Packs", "Circuitry_Mob_Container", "SulfuricAcid", 1000, "Circuitry_Power_Pack", 8, 5)
    bath("Mind", "Circuitry_Mob_Container", "StrangeMatter", 1000, "Circuitry_Unholy_Intelligence", 1, 20)
    bath("Reserve", "Circuitry_Carbon_Lattice", "SulfuricAcid", 1000, "Circuitry_High_Capacity_Battery", 8, 5)
    bath("Plastic", "Circuitry_Plant_Resin", "MineralSlurry", 250, "Circuitry_Plastic", 4, 2)
    bath("Intelligence", "Circuitry_Carbon_Lattice", "StrangeMatter", 1000, "Circuitry_Unholy_Intelligence", 1, 20)
    bath("Matter", "Circuitry_Prism_Matrix", "StrangeMatter", 1000, "Circuitry_Exotic_Matter", 1, 5)
    # The selective program always meters one 250 mB dose, even with four briquettes waiting.
    for source in ("Bio_Briquette", "Biomass_Block"):
        bath(source, "Circuitry_" + source, "Water", 250, "Circuitry_Raw_Resin", 1, 2.5, selective=True)
    bath("Silver", "Circuitry_Concentrate_Silver", "Water", 1000, "Circuitry_Crystal_Silver", 2, 5.6, selective=True)
    bath("Silver_Acid", "Circuitry_Concentrate_Silver", "SulfuricAcid", 1000,
         "Circuitry_Crystal_Silver", 3, 5.6, ("MineralSlurry", 250), selective=True)

    # For a liquid-only separation, show the liquid icon in the preview. Do not create a physical container.
    def separate(key, material, liquid, dose, result, amount, seconds, *, selective=False):
        icon = "Infinite_Canister_Biofuel" if result == "Biofuel" else "Infinite_Canister_Sample"
        plan = bath(key, material, liquid, dose, icon, 1, seconds, (result, amount), selective=selective)
        plan["PrimaryOutput"]["Metadata"]["CircuitryLiquidOnly"] = True
        plan["Output"] = []

    separate("Small_Biofuel", "Circuitry_Biomass", "Water", 250, "Biofuel", 100, .5)
    separate("Sand_Wash", "Soil_Gravel", "Naphtha", 1000, "SiliconWash", 50, 4)
    separate("Clean_Wash", "Circuitry_Quartz_Dust", "Naphtha", 1000, "SiliconWash", 1000, 2.5, selective=True)
    separate("Clean_Fuel", "Circuitry_Prism_Dust", "Diesel", 1000, "Turbofuel", 1000, 2.5, selective=True)
    return plans
