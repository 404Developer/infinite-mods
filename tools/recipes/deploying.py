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
    return jobs
