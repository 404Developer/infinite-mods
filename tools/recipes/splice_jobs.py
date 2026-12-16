"""Every disjoint split of a passive processor fitting is a valid Assembler job."""

from itertools import combinations


SPEED, LEAN, CHARGE, BATCH, YIELD = (1, 2, 4, 8, 16)
NAMES = {
    1: "Speed", 2: "Efficiency", 4: "Capacitor", 8: "Processing", 16: "Yield",
    3: "Spliced", 5: "Drive", 6: "Reserve", 9: "Throughput", 10: "Tandem",
    12: "Buffer", 17: "Extraction", 18: "Salvage", 20: "Collection", 24: "Recovery",
    7: "Dynamo", 11: "Precision", 13: "Momentum", 14: "Economy", 19: "Prospector",
    21: "Excavation", 22: "Concentration", 25: "Sifting", 26: "Reclamation", 28: "Sorting",
    15: "Industry", 23: "Refinement", 27: "Production", 29: "Separation", 30: "Purification",
    31: "Mastery",
}
EXISTING = {SPEED, LEAN, CHARGE, BATCH, YIELD, SPEED | LEAN, LEAN | BATCH, BATCH | YIELD}
FIELD = {"Cultivation": ("Range", "Harvest"), "Irrigation": ("Range", "Fluid")}


def module(name):
    return "Circuitry_" + name + ("" if name == "Capacitor" else "_Module")


def splice_jobs(recipe):
    jobs = {}

    def merge(first, second, output, width):
        joiner = {2: "Ingot_Mirror_Alloy", 3: "Logic_Array", 4: "Prism_Matrix", 5: "Prism_Matrix"}[width]
        job = recipe("Circuitry_Assembler", module(first), 1, [(module(output), 1)], 16 * width / 10)
        job["Input"].extend(({"ItemId": module(second), "Quantity": 1},
                             {"ItemId": "Circuitry_" + joiner, "Quantity": 2 if width == 5 else 1}))
        jobs[f"Splicing/Circuitry_Splice_{first}_{second}"] = job

    for left, right in combinations(NAMES, 2):
        result = left | right
        if left & right or result in EXISTING:
            continue
        merge(NAMES[left], NAMES[right], NAMES[result], result.bit_count())
    for name, (first, second) in FIELD.items():
        merge(first, second, name, 2)
    return jobs
