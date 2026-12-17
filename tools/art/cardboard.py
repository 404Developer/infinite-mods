"""Folded packing-board equipment for the shipping bay."""

import build as b
from diving import Rig, armour
from freight import bill, paper
from infinite_art.model import Box, Node, write_json
from infinite_art.pixel import BRASS, COPPER, GRAPHITE, IVORY, RED
from steam_devices import identify
from workshop_kit import ITEMS, RECIPES, binding, carried, item, part, shell


def fold(name, position, size):
    return Box(name, position, size=size, paint={"*": paper(False), "top": paper(False, True)})


def sword():
    name = "Cardboard_Sword"
    RECIPES[name] = [("Kinetic_Paper", 4), ("Ingredient_Fibre", 2), ("Wood_Planks", 1)]
    body = [
        *shell("Grip", 6, 6, -8, 7, GRAPHITE, steps=(1,), front=binding(COPPER)),
        *shell("Cap", 8, 8, -10, -8, COPPER, steps=(1,)),
        fold("Guard", (0, 9, 0), (22, 4, 7)),
        part("Seal", (0, 9, 4), (5, 5, 2), RED),
        fold("Blade", (0, 27, 0), (10, 32, 4)),
        fold("Tip", (0, 45, 0), (6, 4, 4)),
        part("Tape", (0, 18, 0), (11, 3, 5), IVORY),
        part("Stamp", (0, 19, 3), (3, 4, 1), RED),
    ]
    for s in (-1, 1):
        body += [part("Edge", (s * 5, 27, 0), (2, 31, 3), BRASS),
                 part("Reinforcement", (s * 10, 9, 0), (3, 5, 8), COPPER)]
    data = item(name, identify(carried(body)), "Tools", -29, 17)
    data.update(PlayerAnimationsId="Item", Interactions={"Primary": {
        "RequireNewClick": True, "Cooldown": {"Cooldown": .5},
        "Interactions": [{"Type": "KineticWorkshopUse"}],
    }})
    write_json(ITEMS / f"Kinetic_{name}.json", data)


def suit():
    # Leave the viewing slot open. Folded flaps overlap at the corners.
    hat = [
        fold("Lid", (0, 15, 0), (40, 3, 38)),
        fold("Back", (0, 0, -17), (34, 29, 2)),
        fold("Brow", (0, 11, 17), (36, 8, 2)),
        fold("Chin", (0, -9, 17), (36, 12, 2)),
        part("Tape", (0, 17, 0), (6, 1, 35), IVORY),
        part("Seal", (0, 11, 18.5), (5, 5, 1), RED),
    ]
    chest = [
        fold("Carton", (0, -1, 0), (33, 25, 21)),
        part("Tape", (0, -1, 0), (6, 26, 22), IVORY),
        Box("Waybill", (7, 3, 11.5), size=(10, 8, 1), paint={"*": paper(False), "front": bill()}),
        part("Stamp", (4, 0, 12.5), (4, 4, 1), RED),
    ]
    hands, feet = [], []
    for s, side in ((-1, "R"), (1, "L")):
        hat += [fold("Wall", (s * 18, 0, 0), (2, 29, 32)),
                fold("Post", (s * 16, 2, 17), (4, 10, 2))]
        chest.append(fold("Flap", (s * 12, 11, 0), (11, 4, 23)))
        hands.append(Node(side + "-Hand", (s * 10, 12, 0), children=[
            fold("Mitten", (0, 0, 0), (12, 14, 16)),
            part("Tape", (0, 4, 0), (13, 4, 17), IVORY),
            part("Stamp", (s * 7, 3, 1), (1, 5, 5), RED),
            fold("Thumb", (-s * 5, -1, 6), (5, 7, 6)),
        ]))
        feet.append(Node(side + "-Calf", (s * 8, 20, 0), children=[
            fold("Shin", (0, 0, 0), (14, 18, 16)),
            part("Tape", (0, 6, 0), (15, 4, 17), IVORY),
            part("Seal", (0, 5, 9), (5, 5, 1), RED),
        ]))
        feet.append(Node(side + "-Foot", (s * 8, 5, 2), children=[
            fold("Shoe", (0, 0, 0), (14, 8, 22)),
            part("Sole", (0, -4, 0), (16, 2, 23), GRAPHITE),
            part("Tape", (0, 0, 5), (15, 9, 4), IVORY),
        ]))
    for piece, sockets, slot, hide, count in [
        ("Helmet", [Node("Head", (0, 16, 1), children=hat)], "Head",
         ["HeadAccessory", "EarAccessory", "Haircut", "Ear"], 5),
        ("Chestpiece", [Node("Chest", (0, 18, 6), children=chest)], "Chest", ["Cape", "Overtop"], 8),
        ("Gloves", hands, "Hands", ["Gloves"], 2),
        ("Boots", feet, "Legs", ["Shoes"], 4),
    ]:
        name = "Cardboard_" + piece
        RECIPES[name] = [("Kinetic_Paper", count), ("Ingredient_Fibre", 2)]
        data = item(name, identify(Rig(sockets)), "Tools", -37, 19)
        armour(data, slot, hide, .01, 10 * count)
        write_json(ITEMS / f"Kinetic_{name}.json", data)


def build():
    seed = b._made[0]
    try:
        b._made[0] = 76300
        sword()
        suit()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
