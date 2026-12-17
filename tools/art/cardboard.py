"""Folded packing-board equipment for the shipping bay."""

import build as b
from freight import paper
from infinite_art.model import Box, write_json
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


def build():
    seed = b._made[0]
    try:
        b._made[0] = 76300
        sword()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
