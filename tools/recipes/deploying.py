"""One material in the hand per Deployer step. Each press or application makes a real item."""


def deploying(recipe):
    jobs = {}

    def add(name, work, part, product, count=1):
        machine, folder = ("Kinetic_Deployer", "Deploying") if part else ("Kinetic_Press", "Pressing")
        job = recipe(machine, work, 1, [(product, 1)], 2)
        if part:
            job["Input"].append({"ItemId": part, "Quantity": count})
        jobs[f"{folder}/Kinetic_{name}"] = job

    def line(work, *steps):
        name = steps[-1][1]
        for number, (part, result) in enumerate(steps, 1):
            add(f"Assembly_{name}_{number:02}", f"Kinetic_{work}", part, f"Kinetic_{result}")
            work = result

    add("Rework_Precision_Drive", "Kinetic_Unfinished_Drive", "Kinetic_Cogwheel", "Kinetic_Toothed_Disc")
    line("Plate_Brass", ("Kinetic_Cogwheel", "Toothed_Disc"), ("Kinetic_Shaft", "Drive_Core"),
         (None, "Precision_Drive"))
    def pour(name, work, liquid, mb, result):
        job = recipe("Kinetic_Spout", work, 1, [(result, 1)], 1)
        dose = {"Millibuckets": mb}
        if liquid.startswith("Potion_"):
            dose["InfiniteCanisterFluid"] = liquid
            liquid = "Sample"
        job["Input"].append({"ItemId": "Infinite_Canister_" + liquid, "Quantity": 1, "Metadata": dose})
        jobs[f"Filling/Kinetic_{name}"] = job

    # One stock item carries its next recipe across the whole line. Check the same marker at
    # the next machine so a bare unfinished part cannot go straight to the trimming saw.
    casing = "Kinetic_Unfinished_Train_Casing"
    series = "Kinetic_Assembly_Train_Casing"
    for step, (folder, machine, supply) in enumerate((
        ("Deploying", "Deployer", "Kinetic_Train_Bogie"),
        ("Deploying", "Deployer", "Kinetic_Plate_Brass"),
        ("Pressing", "Press", None),
        ("Filling", "Spout", "Infinite_Canister_Water"),
        ("Cutting", "Mechanical_Saw", None),
    ), 1):
        key = f"{series}_{step:02}"
        job = recipe("Kinetic_" + machine, "Kinetic_Riveted_Casing" if step == 1 else casing, 1,
                     [("Kinetic_Train_Casing" if step == 5 else casing, 1)], 2)
        if step > 1:
            job["Input"][0]["Metadata"] = {"KineticAssemblyNext": key}
        if step < 5:
            job["Output"][0]["Metadata"] = {"KineticAssemblyNext": f"{series}_{step+1:02}"}
        if supply:
            part = {"ItemId": supply, "Quantity": 1}
            if machine == "Spout":
                part["Metadata"] = {"Millibuckets": 250}
            job["Input"].append(part)
        jobs[f"{folder}/{key}"] = job

    pour("Assembly_Tempered_Sheet_01", "Rock_Magma_Cooled", "Lava", 500, "Kinetic_Molten_Blank")
    add("Assembly_Tempered_Sheet_02", "Kinetic_Molten_Blank", None, "Kinetic_Folded_Blank")
    add("Assembly_Tempered_Sheet_03", "Kinetic_Folded_Blank", None, "Kinetic_Tempered_Sheet")
    add("Deploying_Heat_Shield", "Kinetic_Tempered_Sheet", "Kinetic_Plate_Iron", "Kinetic_Rugged_Frame")
    pour("Filling_Apple", "Plant_Fruit_Apple", "Honey", 250, "Kinetic_Honeyed_Apple")
    pour("Filling_Berries", "Plant_Fruit_Berries_Red", "Chocolate", 250, "Kinetic_Glazed_Berries")
    pour("Filling_Roll", "Kinetic_Grain_Roll", "Milk", 250, "Kinetic_Sweet_Roll")
    pour("Filling_Cake", "Kinetic_Ember_Base", "Lava", 250, "Kinetic_Ember_Cake")
    pour("Filling_Grass", "Soil_Dirt", "Water", 500, "Soil_Grass")
    pour("Filling_Mud", "Soil_Dirt", "Water", 250, "Soil_Mud")
    pour("Filling_Dough", "Ingredient_Flour", "Water", 100, "Ingredient_Dough")
    pour("Filling_Basalt", "Rock_Basalt_Cobble", "Lava", 250, "Rock_Basalt")
    pour("Filling_Red_Crystal", "Soil_Ash", "Potion_Health", 25, "Ingredient_Crystal_Red")
    pour("Filling_Yellow_Crystal", "Soil_Ash", "Potion_Stamina", 25, "Ingredient_Crystal_Yellow")
    pour("Filling_Boom_Powder", "Soil_Ash", "Potion_Signature", 25, "Ingredient_Powder_Boom")
    line("Plate_Copper", ("Kinetic_Plate_Gold", "Traced_Plate"), ("Ingredient_Crystal_Cyan", "Crystal_Board"),
         (None, "Control_Circuit"))
    line("Plate_Iron", ("Ingredient_Bar_Iron", "Braced_Plate"), (None, "Half_Frame"),
         ("Ingredient_Bar_Iron", "Braced_Frame"), (None, "Rugged_Frame"))

    for work, part, count, product in (
        ("Shaft", "Ingredient_Bar_Bronze", 1, "Cogwheel"),
        ("Cogwheel", "Kinetic_Plate_Bronze", 1, "Large_Cogwheel"),
        ("Cogwheel", "Kinetic_Plate_Iron", 2, "Chain_Drive"),
        ("Sail_Frame", "Ingredient_Bolt_Linen", 1, "Sail"),
        ("Fluid_Pipe", "Kinetic_Cogwheel", 1, "Mechanical_Pump"),
        ("Fluid_Pipe", "Kinetic_Plate_Iron", 1, "Fluid_Valve"),
        ("Fluid_Tank", "Ingredient_Leather_Light", 1, "Spout"),
    ):
        add(f"Deploying_{product}", f"Kinetic_{work}", part, f"Kinetic_{product}", count)
    from saw_cuts import WOODS
    for wood in WOODS:
        for part, finish in (
            ("Plate_Bronze", "Riveted"), ("Plate_Copper", "Verdigris"), ("Plate_Iron", "Steel"),
            ("Plate_Gold", "Gilt"), ("Plate_Brass", "Lacquer"), ("Polished_Lens", "Porcelain"),
        ):
            add(f"Wrapping_{wood}_{finish}", f"Kinetic_Stripped_{wood}", f"Kinetic_{part}", f"Kinetic_{finish}_Casing")
    return jobs
