"""A refillable resin bottle with a brass collar and a raised two-link mark."""

import build as b
from infinite_art import shapes as sh
from infinite_art.model import write_json
from infinite_art.pixel import BRASS, COBALT, GRAPHITE, IVORY, STEEL
from workshop_kit import GREEN, ITEMS, carried, identify, item, part


def build_cabin_glue():
    body = []
    for name, diameter, bottom, top, color, tone in (
        ("Boot", 10, -4, -3, GRAPHITE, 2),
        ("Foot", 12, -3, -1, BRASS, 2),
        ("Vial", 11, -1, 9, GREEN, 3),
        ("Lid", 12, 9, 11, BRASS, 2),
        ("Seal", 9, 11, 12, GRAPHITE, 2),
        ("Threads", 8, 12, 14, COBALT, 3),
        ("Lip", 7, 14, 15, BRASS, 3),
        ("Nozzle", 5, 15, 17, IVORY, 3),
        ("Tip", 3, 17, 20, IVORY, 3),
        ("Bead", 2, 20, 21, GREEN, 4),
    ):
        body += sh.slab(name, sh.disc(diameter), bottom, top, b.metal(color, tone))
    for s in (-1, 1):
        body.append(part("Buckle", (0, 4, 5.55*s), (6, 8, 1), COBALT))
        for y in (2, 6):
            body.append(part("Pad", (0, y, 6.25*s), (4, 2, 1), BRASS))
        body.append(part("Join", (0, 4, 6.75*s), (2, 4, 1), IVORY))
        body.append(part("Sight", (5.55*s, 4, 0), (1, 10, 4), GRAPHITE))
        body.append(part("Resin", (6.1*s, 3, 0), (1, 6, 2), GREEN, tone=4))
        body.append(part("Glass", (6.1*s, 7, 0), (1, 2, 2), STEEL))
    model = identify(carried(body))
    data = item("Cabin_Glue", model, "Tools", -32, 17)
    data["PlayerAnimationsId"] = "Item"
    data["Recipe"] = {
        "Input": [{"ItemId": key, "Quantity": number} for key, number in
                  (("Ingredient_Tree_Sap", 3), ("Ingredient_Fibre", 2), ("Kinetic_Plate_Copper", 1))],
        "OutputQuantity": 1,
        "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
    }
    data["Interactions"] = {"Secondary": {"RequireNewClick": True,
                                          "Interactions": [{"Type": "Kinetic_JoinCabin"}]}}
    write_json(ITEMS / "Kinetic_Cabin_Glue.json", data)


if __name__ == "__main__":
    build_cabin_glue()
