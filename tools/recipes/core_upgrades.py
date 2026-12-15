"""Machine core production, precision parts and paired speed and efficiency upgrades."""


def core_upgrades(recipe):
    jobs = {}

    def assemble(product, count, seconds, *inputs):
        job = recipe("Circuitry_Assembler", *inputs[0], [("Circuitry_" + product, count)], seconds)
        job["Input"].extend({"ItemId": item, "Quantity": n} for item, n in inputs[1:])
        jobs["Assembling/Circuitry_Assembling_" + product] = job

    assemble("Spliced_Module", 1, 3.2, ("Circuitry_Speed_Module", 1), ("Circuitry_Efficiency_Module", 1))
    assemble("Carbon_Lattice", 2, 3.6, ("Circuitry_Carbon_Sheet", 2), ("Circuitry_Carbon_Fibre", 4),
             ("Circuitry_Plant_Resin", 1))
    assemble("Prism_Array", 2, 4.8, ("Circuitry_Optic_Lens", 2), ("Circuitry_Logic_Array", 1),
             ("Circuitry_Ingot_Arc_Alloy", 1), ("Ingredient_Crystal_Cyan", 2))

    # The jig works on two frames at once. Both frames carry forward to the next grade.
    stages = (
        ("Copper", "Ingredient_Bar_Copper", 3, "Circuitry_Cable", 3),
        ("Steel", "Circuitry_Ingot_Steel", 3, "Circuitry_Piston", 2),
        # A bare logic board with silicon would start a processor job before the cores arrive.
        ("Silicon", "Circuitry_Silicon", 3, "Circuitry_Processor", 2),
        ("Cobalt", "Ingredient_Bar_Cobalt", 3, "Circuitry_Servo_Motor", 2),
        ("Carbon", "Circuitry_Carbon_Lattice", 2, "Circuitry_Ingot_Carbide", 1),
        ("Prism", "Circuitry_Prism_Array", 2, "Circuitry_Superconductor", 1),
    )
    previous = "Circuitry_Machine_Frame"
    for material, part, quantity, fitting, fittings in stages:
        name = "Core_" + material
        assemble(name, 2, 3.6, (previous, 2), (part, quantity), (fitting, fittings))
        previous = "Circuitry_" + name
    return jobs
