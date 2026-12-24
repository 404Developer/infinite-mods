"""Natural mineral seams. The rock itself is an opaque cube, even inside a large vein."""

import numpy as np

import build as b
import storage
from infinite_art import pixel as px
from infinite_art.model import Box, Model, save_png, write_json
from infinite_art.pixel import FRAME, PEARL
from mining import MINERALS, ORE_COLORS

METALS = {**ORE_COLORS, "Oil": px.Ramp("Bitumen", ["#151521", "#292739", "#463531", "#90613F", "#B69760"], 2)}

ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"

# Centre, half-width and half-height of the exposed crystals in each vein.
# Iron forms wide broken plates, copper branches, gold threads and cobalt blades.
INCLUSIONS = {
    "Iron": ((4, 7, 3, 2), (11, 10, 4, 2), (18, 7, 3, 1), (25, 6, 2, 2),
             (7, 19, 4, 2), (13, 16, 2, 1), (19, 19, 4, 3), (26, 17, 1, 1),
             (26, 22, 3, 2), (12, 25, 3, 1), (5, 26, 2, 1)),
    "Copper": ((3, 25, 1, 2), (8, 23, 3, 3), (13, 19, 2, 2), (16, 14, 3, 3),
               (21, 10, 2, 2), (26, 6, 3, 3), (23, 18, 3, 2), (26, 22, 2, 1),
               (27, 26, 1, 1), (10, 12, 2, 1), (6, 8, 2, 2), (4, 4, 1, 1)),
    "Gold": ((3, 8, 1, 1), (7, 11, 2, 2), (11, 13, 1, 1), (15, 14, 3, 2),
             (18, 18, 1, 1), (22, 20, 2, 2), (26, 22, 1, 1), (28, 26, 2, 2),
             (4, 21, 2, 1), (9, 21, 2, 2), (12, 18, 1, 1), (20, 10, 1, 2),
             (25, 9, 2, 1), (27, 5, 1, 1), (13, 26, 1, 1)),
    "Cobalt": ((4, 13, 1, 3), (8, 9, 2, 5), (14, 7, 1, 3), (15, 16, 2, 4),
               (21, 13, 2, 5), (26, 8, 1, 3), (24, 23, 2, 4), (28, 20, 1, 2),
               (10, 24, 2, 4), (5, 24, 1, 2), (16, 26, 1, 2)),
    "Charcoal": ((5, 6, 4, 2), (14, 7, 4, 3), (24, 8, 5, 2), (4, 14, 3, 1), (12, 16, 5, 2),
                 (21, 17, 3, 2), (27, 18, 2, 2), (9, 24, 5, 2), (20, 25, 4, 2), (27, 26, 2, 1)),
    "RedCrystal": ((4, 21, 2, 2), (9, 18, 2, 4), (14, 13, 2, 4), (18, 8, 1, 3), (22, 5, 2, 2),
                   (18, 20, 2, 4), (24, 24, 3, 2), (27, 16, 1, 3), (8, 6, 2, 2), (12, 26, 1, 2)),
    "BlueCrystal": ((5, 8, 3, 2), (12, 6, 3, 3), (17, 13, 4, 3), (25, 10, 2, 3), (8, 17, 3, 4),
                    (14, 23, 2, 4), (21, 20, 3, 2), (24, 26, 4, 2), (4, 26, 1, 2)),
    "Emerald": ((5, 15, 2, 5), (9, 9, 1, 3), (14, 8, 2, 5), (14, 22, 3, 4), (21, 20, 2, 6),
                (25, 9, 2, 4), (27, 24, 1, 3), (7, 26, 1, 2)),
    "Diamond": ((6, 7, 3, 3), (15, 11, 4, 4), (24, 6, 2, 2), (25, 17, 3, 3), (19, 24, 3, 3),
                (9, 21, 4, 4), (5, 14, 1, 1), (27, 27, 2, 2)),
}

for index, metal in enumerate(("Silver", "Thorium", "Adamantite", "Mithril", "Onyxium", "Prisma", "Uranium", "Oil")):
    group = INCLUSIONS[("Iron", "Copper", "Gold", "Cobalt")[index % 4]]
    INCLUSIONS[metal] = [(31 - x, 31 - y if index < 4 else y, w, h) for x, y, w, h in group]


def texture(metal, variant):
    """Cut a stepped crack through bedding planes. Light catches the upper broken edges."""
    x, y = px.grid(32, 32)
    slope = (x + 3 * variant) // 5 - (x + 4 * variant) // 9
    beds = y + slope
    shade = 2 + px.tiles(x, beds, 954 + variant, 6, 4, .52)
    shade[(beds % 9 == 0) & (x % 13 < 9)] = 1
    shade[(beds % 9 == 1) & (x % 13 < 8)] = 3
    rock = px.image(FRAME, shade)
    ore = METALS[metal]
    for i, (cx, cy, rx, ry) in enumerate(INCLUSIONS[metal]):
        if variant % 2:
            cx = 31 - cx
        if variant >= 2:
            cx, cy, rx, ry = cy, 31 - cx, ry, rx
        u, v = x - cx, y - cy
        if metal == "Cobalt":
            u = u + (v + 1) // 3
        # Broken corners and a shallow shadow lip on the lower facet.
        corner = max(1, min(rx, ry) - i % 2)
        edge = np.maximum.reduce((abs(u) - rx, abs(v) - ry, abs(u) + abs(v) + corner - rx - ry))
        tone = np.where(u <= (v + 1) // 2, 3, 2)
        tone[(v > 0) & (u >= 0)] = 1
        tone[edge == 0] = np.where(v[edge == 0] < 0, 4, 0)
        rock[edge == 1, :3] = FRAME(0)
        rock[edge <= 0, :3] = ore.map(tone[edge <= 0])
        rock[(u == -rx + 1) & (v == -ry + 1), :3] = PEARL(4)
    return px.break_flats(rock, px.FLAT_MAX)


def seam(metal):
    name = "Oil_Sand" if metal == "Oil" else "Seam_" + metal
    gather = "Ore" + metal if metal in ("Iron", "Copper", "Gold", "Cobalt") else "OreIron"
    product = {"Uranium": "Circuitry_Raw_Uranium", "Oil": "Circuitry_Oil_Sand"}.get(metal, "Ore_" + metal)
    if metal in MINERALS:
        product = MINERALS[metal][0]
    key = "Circuitry_" + name
    data = storage.template("Machine_Frame", name, 1, [])
    del data["Recipe"]
    data["Categories"] = ["Infinite.Materials"]
    data["Tags"] = {"Type": ["Ore"], "Family": [metal]}
    variants = []
    tiles = []
    for variant in range(4):
        panel = texture(metal, variant)
        path = f"BlockTextures/Infinite/Circuitry/{key}_{variant}.png"
        save_png(panel, COMMON / path)
        tiles.append(panel)
        if variant % 2 == 0:
            variants.append({"Sides": path, "Weight": 1})
        else:
            variants[-1]["UpDown"] = path
    data["BlockType"] = {
        "Material": "Solid", "DrawType": "Cube", "Textures": variants,
        "BlockSoundSetId": "Ore", "BlockParticleSetId": "Ore", "ParticleColor": METALS[metal].hex[2],
        "Gathering": {"Breaking": {"GatherType": gather, "ItemId": product}},
    }

    def side(face, w, h):
        return tiles[0]

    def cap(face, w, h):
        return tiles[1]

    model = Model([Box("Rock", (0, 16, 0), paint={"*": side, "top": cap, "bottom": cap})])
    model.pack()
    b.write_report(key, model, (FRAME, PEARL, METALS[metal]))
    data.update(b.held_item(ROOT, key, model))
    save_png(b.render_icon(model, yaw=-34, pitch=26, margin=.05), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def save_all():
    for metal in INCLUSIONS:
        seam(metal)


if __name__ == "__main__":
    save_all()
