"""Basin recipes. A canister with Millibuckets metadata denotes loose fluid.

Unmarked canisters are real items, just like buckets and tankards. Fluid outputs
are listed in outlet order, east first and then south. Inputs work in either order.
"""

from __future__ import annotations


def basin_work() -> dict[str, dict]:
    jobs = {}

    def measure(fluid, mb):
        metadata = {"Millibuckets": mb}
        if fluid == "MosshornMilk":
            metadata["InfiniteCanisterFluid"] = fluid
            fluid = "Sample"
        return {"ItemId": f"Infinite_Canister_{fluid}", "Quantity": 1, "Metadata": metadata}

    def amounts(items, liquids):
        return ([{"ItemId": item, "Quantity": n} for item, n in items]
                + [measure(fluid, mb) for fluid, mb in liquids])

    def add(machine, name, items, products, *, take=(), give=(), heat=None, seconds=5):
        inputs, outputs = amounts(items, take), amounts(products, give)
        bench = {"Type": "Processing", "Id": f"Kinetic_{machine}"}
        if heat:
            bench["Categories"] = [heat]
        folder = "Compacting" if machine == "Compacting" else "Mixing"
        jobs[f"{folder}/Kinetic_{machine}_{name}"] = {
            "Input": inputs, "PrimaryOutput": outputs[0], "Output": outputs,
            "BenchRequirement": [bench], "TimeSeconds": seconds,
        }

    def mix(*args, **kwargs):
        add("Liquid_Mixing", *args, **kwargs)

    def press(*args, **kwargs):
        add("Compacting", *args, seconds=2, **kwargs)

    water = [("Water", 1000)]
    wash = [("Water", 250)]
    hot, fierce = "Heated", "Superheated"

    # Flour from the millstone, a wet clay line and containers for kitchen recipes.
    mix("Dough", [("Ingredient_Flour", 1)], [("Ingredient_Dough", 1)], take=water)
    mix("Mud", [("Soil_Dirt", 4)], [("Soil_Mud", 4)], take=water)
    mix("Clay", [("Soil_Mud", 2), ("Soil_Sand", 2)], [("Soil_Clay", 4)], take=water)
    for kind, item, mb in (("Bucket", "Container_Bucket", 1000), ("Tankard", "Deco_Tankard", 250)):
        mix(kind, [(item, 1)], [(f"*{item}_State_Filled_Water", 1)], take=[("Water", mb)], seconds=2)
    for fluid in ("Water", "Lava", "Biofuel", "CrudeOil", "HeavyOil", "Naphtha", "Diesel", "Steam"):
        mix(f"Fill_{fluid}", [("Infinite_Canister", 1)], [(f"Infinite_Canister_{fluid}", 1)],
            take=[(fluid, 1000)], seconds=2)

    # A cup is a single serving. Heated recipes also work with Mosshorn milk.
    for milk in ("Milk", "MosshornMilk"):
        mix(f"Builders_Tea_{milk}", [("Plant_Leaves_Apple", 2)], [], take=[("Water", 500), (milk, 500)],
            give=[("BuildersTea", 1000)], heat=hot)
        mix(f"Chocolate_{milk}", [("Kinetic_Spiral_Nibs", 2)], [], take=[("Honey", 250), (milk, 750)],
            give=[("Chocolate", 1000)], heat=hot)
    press("Chocolate_Bar", [], [("Kinetic_Chocolate_Bar", 1)], take=[("Chocolate", 250)])
    mix("Melt_Chocolate", [("Kinetic_Chocolate_Bar", 1)], [], give=[("Chocolate", 250)], heat=hot)
    press("Ember_Base", [("Kinetic_Grain_Mix", 1), ("Ingredient_Charcoal", 2)], [("Kinetic_Ember_Base", 1)])
    press("Melon", [("Plant_Crop_Pumpkin_Item", 1), ("Plant_Fruit_Berries_Red", 2)], [("Kinetic_Melon", 1)], take=wash)
    press("Honey_Block", [], [("Kinetic_Honey_Block", 1)], take=[("Honey", 1000)])
    mix("Melt_Honey", [("Kinetic_Honey_Block", 1)], [], give=[("Honey", 1000)], heat=hot)
    mix("Paper_Pulp", [("Ingredient_Fibre", 4)], [("Kinetic_Paper_Pulp", 4)], take=water)
    press("Paper", [("Kinetic_Paper_Pulp", 2)], [("Kinetic_Paper", 2)], give=[("Water", 250)])
    press("Wild_Honey", [("Deco_Hive", 1)], [], give=[("Honey", 1000)])

    # A bucket of dye bath treats a batch of eight. White wool can be recovered by washing.
    for colour in ("Black", "Blue", "Cyan", "Green", "Orange", "Pink", "Purple", "Red", "Yellow"):
        dye = f"Plant_Petals_{colour}"
        for kind, plain, dyed in (("Clay", "Soil_Clay", f"Soil_Clay_{colour}"),
                                  ("Wool", "Cloth_Block_Wool_White", f"Cloth_Block_Wool_{colour}")):
            mix(f"{kind}_{colour}", [(plain, 8), (dye, 2)], [(dyed, 8)], take=water)

    # Salt and water cure hides. Recover the same leather grades as the tannery.
    for grade in ("Light", "Medium", "Heavy", "Dark", "Scaled", "Prismic", "Storm", "Soft"):
        mix(f"Cure_{grade}", [(f"Ingredient_Hide_{grade}", 1), ("Ingredient_Salt", 1)],
            [(f"Ingredient_Leather_{grade}", 1)], take=wash, heat=hot, seconds=8)

    # Warm mash gives a liquid fuel and a little fibre. A hotter fire melts
    # cobble to lava for the stone presses. Each cobble is worth 50 mB.
    for crop, count in (("Corn", 3), ("Wheat", 3), ("Potato", 4), ("Rice", 4)):
        mix(f"Mash_{crop}", [(f"Plant_Crop_{crop}_Item", count)], [("Ingredient_Fibre", 1)],
            take=[("Water", 500)], give=[("Biofuel", 250)], heat=hot, seconds=7)
    mix("Melt_Cobble", [("Rock_Stone_Cobble", 1)], [], give=[("Lava", 50)], heat=fierce)
    mix("Quench", [], [("Rock_Magma_Cooled", 1)], take=[("Water", 500), ("Lava", 500)],
        give=[("Steam", 500)], seconds=6)
    mix("Fuel_Blend", [], [], take=[("Biofuel", 500), ("Naphtha", 500)],
        give=[("Diesel", 750)], heat=fierce, seconds=8)
    mix("Shale", [("Rock_Shale", 2)], [("Soil_Gravel", 2)], take=[("Steam", 500)],
        give=[("CrudeOil", 250), ("Water", 250)], heat=hot, seconds=7)

    # Dry packing. Ten salt unpack at the millstone, so the round trip breaks even.
    press("Salt", [("Ingredient_Salt", 10)], [("Rock_Salt", 1)])
    press("Hay", [("Ingredient_Hay", 4)], [("Plant_Hay_Bundle", 1)])
    press("Snow", [("Soil_Snow", 2)], [("Soil_Snow_Brick", 1)])
    press("Clay", [("Soil_Clay", 4)], [("Soil_Clay_Raw_Brick", 4)])
    press("Wool", [("Ingredient_Bolt_Wool", 4)], [("Cloth_Block_Wool_White", 4)])
    for metal in ("Iron", "Copper", "Bronze"):
        press(f"Metal_{metal}", [(f"Ingredient_Bar_{metal}", 4)], [(f"Metal_{metal}", 1)])
    for shade in ("", "_Red", "_White"):
        press(f"Sandstone{shade}", [(f"Soil_Sand{shade}", 4)], [(f"Rock_Sandstone{shade}", 1)])
    for rock in ("Stone", "Basalt", "Lime", "Calcite", "Marble", "Slate", "Shale", "Quartzite", "Volcanic"):
        press(f"Reform_{rock}", [(f"Rock_{rock}_Cobble", 2)], [(f"Rock_{rock}", 1)], take=wash)

    # Liquid binder, hot pressing, and squeezing liquid back out of wet solids.
    for rock, aggregate in (("Basalt", "Soil_Gravel"), ("Volcanic", "Soil_Sand_Red"),
                            ("Quartzite", "Soil_Sand_White"), ("Marble", "Rock_Calcite")):
        press(f"Cast_{rock}", [("Soil_Pebbles", 2), (aggregate, 1)], [(f"Rock_{rock}", 1)], take=[("Lava", 100)])
    press("Fired_Brick", [("Soil_Clay_Raw_Brick", 4)], [("Soil_Clay_Brick", 4)], heat=hot)
    press("Drain_Mud", [("Soil_Mud", 4)], [("Soil_Dirt", 4)], give=water)
    press("Ice", [("Rock_Ice", 1)], [], give=[("Water", 250)], heat=hot)
    press("Corn", [("Plant_Crop_Corn_Item", 4)], [("Ingredient_Fibre", 1)], give=[("Biofuel", 125)])
    press("Shale", [("Rock_Shale", 4)], [("Soil_Gravel", 4)], give=[("CrudeOil", 250)], heat=hot)
    press("Brick", [("Soil_Mud", 4), ("Ingredient_Fibre", 2)], [("Soil_Clay_Raw_Brick", 4)],
          give=[("Water", 500)])

    # Draw tubing from sheet, stamp vanes, and recover condensate when steam shapes a part.
    press("Pipe", [("Kinetic_Plate_Copper", 2), ("Ingredient_Bar_Copper", 1)],
          [("Kinetic_Fluid_Pipe", 6)], take=wash, heat=hot)
    press("Shaft", [("Kinetic_Plate_Iron", 2)], [("Kinetic_Shaft", 10)],
          take=[("Water", 500)], heat=hot, give=[("Steam", 500)])
    press("Basin", [("Kinetic_Plate_Iron", 3)], [("Kinetic_Basin", 1)], take=[("Lava", 100)])
    press("Funnel", [("Kinetic_Plate_Iron", 1), ("Ingredient_Fibre", 1)], [("Kinetic_Funnel", 3)],
          take=[("Steam", 250)], give=wash)
    press("Belt", [("Kinetic_Plate_Iron", 1), ("Ingredient_Leather_Light", 2)], [("Kinetic_Belt", 2)],
          take=[("Steam", 500)], give=[("Water", 500)])
    press("Canister", [("Kinetic_Plate_Iron", 2), ("Kinetic_Plate_Copper", 1)], [("Infinite_Canister", 2)],
          take=[("Steam", 500)], give=[("Water", 500)])
    return jobs
