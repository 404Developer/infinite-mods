"""Workshop masonry. Run python tools/art/stonework.py to rebuild the complete palette."""
import numpy as np
import build as b
import building_links
import building_cuts as cuts
from infinite_art import pixel as px
from infinite_art.model import Model
from power_colours import material

# Resource families let a quarry supply either the intact rock or its cobble.
STONE = {
    "Stone": ("Fieldstone", "89857a"),
    "Basalt": ("Basalt", "514d5a"),
    "Calcite": ("Calcite", "d9d5bd"),
    "Chalk": ("Chalk", "c6c4ae"),
    "Lime": ("Limestone", "adae85"),
    "Marble": ("Marble", "cec9d0"),
    "Quartzite": ("Quartzite", "be9284"),
    "Sandstone": ("Sandstone", "c69760"),
    "Sandstone_Red": ("Red Sandstone", "ab5f40"),
    "Sandstone_White": ("White Sandstone", "d8b78d"),
    "Shale": ("Shale", "78685c"),
    "Slate": ("Slate", "536173"),
    "Volcanic": ("Volcanic Rock", "483a3b"),
    "Aqua": ("Aquastone", "518984"),
}

FINISH = {
    "Hewn": ("Hewn {}", "Deep bevels with a chiseled face.", "Bricks"),
    "Polished": ("Polished {}", "Close-cut stone with a polished grain.", "Smooth"),
    "Brick": ("{} Brick", "Large offset bricks with recessed mortar.", "Bricks"),
    "Tile": ("{} Tile", "Small brickwork laid in alternate courses.", "Bricks"),
    "Pillar": ("{} Pillar", "Fluted masonry. Aim at the end of a column to carry the flutes along its axis.", "Pillar"),
    "Strata": ("Layered {}", "Thin horizontal courses of contrasting stone.", "Decorative"),
    "Boss": ("Carved {}", "A raised wheel inside a double border.", "Ornate"),
}
SHAPES = {
    "": ("", ""),
    "_Stairs": (" Stairs", " Neighboring steps form inside and outside corners."),
    "_Half": (" Slab", " Place two matching halves to fill a block."),
    "_Wall": (" Wall", " Set near another workshop stone wall to join the coping."),
}


@b.spatial
def stone(face, w, h, where, seed, ramp, pattern, vein):
    # Map all boxes back onto one stone so joints and courses meet across the cuts.
    x, y, z = np.moveaxis(np.floor(where + [16, 0, 16]).astype(int), -1, 0)
    end = face in ("top", "bottom")
    u = z if face in ("left", "right") else x
    v = z if end else 31 - y
    u, v = u % 32, v % 32
    speck = (13 * u + 23 * v + vein * 7 + 3 * u * v) % 71
    chip = (u // 2 * 11 + v // 2 * 5 + vein) % 17
    grain = ((speck < 6) | (chip == 0)).astype(int) - ((speck > 66) | (chip == 6)).astype(int)
    tone = 2 + grain
    if pattern in ("Hewn", "Brick", "Tile"):
        width, height = {"Hewn": (32, 32), "Brick": (32, 16), "Tile": (16, 8)}[pattern]
        row = v // height
        a, d = (u + row * (width // 2)) % width, v % height
        if pattern == "Hewn":
            chisels = (((u + v) % 6) == 0) & (speck < 28)
            tone[chisels] -= 1
        tone[(a == 1) | (d == 1)] += 1
        tone[(a == width - 1) | (d == height - 1)] -= 1
        tone[(a == 0) | (d == 0)] = 0
    elif pattern == "Polished":
        a = (u + 2 * v + vein + (u // 6)) % 32
        tone[(a < 3) & (speck < 50)] += 1
        tone[(a == 30) & (chip < 10)] -= 1
        tone[(v == 0) | (u == 0)] += 1
        tone[(v == 31) | (u == 31)] -= 1
    elif pattern == "Pillar":
        if end:
            d = np.maximum(abs(2 * u - 31), abs(2 * v - 31))
            tone[(d == 23) | (d == 13)] -= 2
            tone[(d == 21) | (d == 15)] += 1
        else:
            tone[(u % 8 == 1) | (u % 8 == 2)] -= 1
            tone[(u % 8 == 3)] += 1
            tone[u % 8 == 0] = 0
            tone[(v == 0) | (v == 28)] += 1
            tone[(v == 3) | (v == 31)] -= 1
    elif pattern == "Strata":
        a = (v + ((u // 5 + vein) % 3 == 0)) % 16
        tone[(a == 3) | (a == 8) | (a == 14)] -= 1
        tone[(a == 4) | (a == 9)] += 1
        tone[v % 8 == 7] = 0
    else:
        dx, dy = abs(2 * u - 31), abs(2 * v - 31)
        e = np.maximum(dx, dy)
        r = np.hypot(dx, dy)
        spoke = (np.minimum(dx, dy) < 4) | (abs(dx - dy) < 5)
        ring = ((r >= 14) & (r < 20)) | ((r < 24) & (r >= 18) & spoke) | ((r < 12) & (r >= 6))
        relief = ring | (e == 29) | (e == 25)
        tone = 1 + grain + relief.astype(int)
        tone[relief & ~np.roll(relief, 1, axis=0)] = 4
        tone[~relief & np.roll(relief, 1, axis=0)] = 0
    return px.image(ramp, np.clip(tone, 0, 4))

def palette(catalog, rock, n):
    label, code = STONE[rock]
    ramp = material(rock, code)
    ramps = (ramp,)
    resource = {"ResourceTypeId": "Rock_" + rock, "Quantity": 1}
    for style, (fmt, note, group) in FINISH.items():
        base = "Masonry_" + rock + "_" + style
        paint = stone(ramp, style, n)
        if style == "Pillar":
            model = Model([cuts.cuboid("Shaft", (-16, 0, -16), (16, 32, 16), paint)])
            block = catalog.mesh("Pillar", model, base, ramps)
            block.update(VariantRotation="Pipe", Opacity="Solid")
        else:
            model, block = catalog.cube(base, paint, ramps)
        for suffix in SHAPES if style in ("Hewn", "Polished", "Brick", "Tile") else ("",):
            name = base + suffix
            if suffix == "_Stairs":
                body, attrs = catalog.stair(name, paint, ramps)
            elif suffix == "_Half":
                body, attrs = catalog.slab(name, paint, ramps, block["Textures"])
            elif suffix == "_Wall":
                body, attrs = catalog.partition(name, paint, ramps)
            else:
                body, attrs = model, block
            kind, description = SHAPES[suffix]
            category = cuts.CUTS[suffix] if suffix else group
            catalog.write(name, fmt.format(label) + kind, note + description, category, resource,
                          2 if suffix == "_Half" else 1, body, attrs, rock, code)


def build():
    building_links.rules("Kinetic_Stone_Walls", "Masonry", cuts.WALLS)
    seed = b._made[0]
    catalog = cuts.Cuts("Masonry")
    try:
        for n, rock in enumerate(STONE):
            b._made[0] = 1060000 + 1000 * n
            palette(catalog, rock, n)
        catalog.language()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
