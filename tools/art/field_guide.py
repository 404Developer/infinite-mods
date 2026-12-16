"""A pocket journal with a pierced brass wheel clasp, thumb tabs and a sewn linen spine."""

import build as b
from infinite_art import pixel as px
from infinite_art.field_guide_screen import save_all
from infinite_art.model import write_json
from infinite_art.pixel import BRASS, COBALT, GRAPHITE, IVORY, RED, TEAL
from workshop_kit import ITEMS, ROOT, binding, carried, identify, item, part


@b.painter
def linen(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.image(COBALT, 1 + ((x + y) % 4 < 3) + px.tiles(x, y, seed, 4, 5, .17))
    px.raised(img, COBALT, 0, 0, w-1, h-1)
    px.raised(img, BRASS, 1, 1, w-2, h-2, 4, 2)
    px.raised(img, TEAL, 3, 3, w-4, h-4, 2, 1)
    for row, width in ((5, 6), (h-8, 9), (h-6, 5)):
        px.rect(img, IVORY, 2, (w-width)//2, row, (w+width)//2, row)
    return img


@b.painter
def paper(face, w, h, seed):
    x, y = px.grid(w, h)
    return px.image(IVORY, 1 + ((y + 1) % 3 > 0) + ((x + y * 7 + seed) % 13 == 0))


def journal():
    pieces = [
        part("Back", (0, -2, 9), (19, 1, 25), COBALT, bottom=linen()),
        part("Leaves", (.5, .5, 9), (16, 4, 23), IVORY, front=paper(), back=paper(), right=paper()),
        part("Cover", (0, 3, 9), (19, 1, 25), COBALT, top=linen()),
        part("Binding", (-9.5, .5, 9), (3, 7, 26), RED, left=binding(RED)),
        part("Ribbon", (4, 1, -4.5), (3, 1, 5), RED),
        part("Bookmark", (4, 1, -7), (4, 2, 1), BRASS),
        part("Lock", (9, .75, 9), (2, 5, 5), BRASS),
        part("Latch", (8, 4, 9), (4, 1, 3), RED),
        part("Pin", (8, 4.9, 9), (2, 1, 2), BRASS),
    ]
    for z in (-1, 5, 13, 19):
        pieces.append(part("Rib", (-9.5, .5, z), (4, 8, 1), BRASS))
    for z in (-2, 20):
        pieces.append(part("Guard", (8, .5, z), (4, 7, 4), BRASS))
    for z, ramp in ((2, TEAL), (5, RED), (14, BRASS), (17, TEAL)):
        pieces.append(part("Flag", (9.4, 1, z), (3, 1, 2), ramp))
    # The open centre and four teeth keep the wheel legible at inventory size.
    for side in (-1, 1):
        pieces.append(part("Rim", (0, 4, 9 + side*3), (6, 1, 2), BRASS, tone=3))
        pieces.append(part("Arc", (side*3, 4, 9), (2, 1, 4), BRASS, tone=3))
        pieces.append(part("Tooth", (side*4.5, 4, 9), (1, 1, 2), BRASS))
        pieces.append(part("Key", (0, 4, 9 + side*4.5), (2, 1, 1), BRASS))
    pieces.append(part("Jewel", (0, 4.5, 9), (2, 2, 2), TEAL, tone=2))
    return identify(carried(pieces))


def build_field_guide():
    # Keep the art independent of the build order of the other workshop tools.
    old = b._made[0]
    try:
        b._made[0] = 2815
        data = item("Field_Guide", journal(), "Tools", 158, 58)
        data["PlayerAnimationsId"] = "Item"
        data["Recipe"] = {
            "Input": [{"ResourceTypeId": "Wood_Planks", "Quantity": 1},
                      {"ItemId": "Ingredient_Fibre", "Quantity": 2}],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
        data["Interactions"] = {"Secondary": {"RequireNewClick": True,
                                               "Interactions": [{"Type": "Kinetic_Read_Guide"}]}}
        write_json(ITEMS / "Kinetic_Field_Guide.json", data)
        save_all(ROOT / "Common/UI/Custom/Pages/Infinite")
    finally:
        b._made[0] = old


if __name__ == "__main__":
    build_field_guide()
