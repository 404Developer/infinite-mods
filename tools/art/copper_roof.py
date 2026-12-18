"""Hammered copper roof panels, shingles and cut returns. Run python tools/art/copper_roof.py."""
import numpy as np
import build as b
import building_cuts as cuts
from infinite_art import pixel as px
from power_colours import material

STAGES = {
    "Bright": ("cb7744", "cb7744", 0),
    "Dull": ("a56047", "628672", 1),
    "Flecked": ("9f6249", "519885", 4),
    "Green": ("438e80", "77b8a1", 6),
}
COVERS = {"Shingle": "Copper Shingle", "Tile": "Copper Tile"}


@b.spatial
def copper(face, w, h, where, seed, body, bloom, age, shingle, wax):
    x, y, z = np.moveaxis(np.floor(where + [16, 0, 16]).astype(int), -1, 0)
    u = (z if face in ("left", "right") else x) % 32
    v = (z if face in ("top", "bottom") else 31 - y) % 32
    hammered = (u * 29 + v * 19 + (u // 2 + v // 3) * 13) % 41
    tone = 2 + (hammered < 5).astype(int) - (hammered > 35).astype(int)
    if shingle:
        # Four overlapping courses. The lower lip turns up at the corners of each shingle.
        a = (u + (v // 8 % 2) * 8) % 16
        d = (v - np.minimum(3, np.minimum(a, 15 - a))) % 8
        tone[(a <= 1) | (d == 7)] -= 1
        tone[(a == 2) | (d == 1)] += 1
        tone[(a == 0) | (d == 0)] = 0
        stud = (d == 3) & (a == 4)
    else:
        a, d = u % 16, v % 16
        bevel = np.minimum(np.minimum(a, d), np.minimum(15 - a, 15 - d))
        tone[(a + d >= 11) & (a + d <= 13)] += 1
        tone[bevel == 0] = 0
        tone[(bevel == 1) & (a + d < 15)] = 4
        tone[(bevel == 1) & (a + d >= 15)] = 1
        stud = ((a == 3) | (a == 12)) & ((d == 3) | (d == 12))
    bloom_noise = (u // 4 * 3 + v // 4 * 5 + (u + 3 * v) // 6) % 9
    patina = (bloom_noise + (hammered < 9).astype(int) - (hammered > 31).astype(int)) < age
    tone[stud] = 4
    if wax:
        # Bright brass stud heads and a fine second glint identify a sealed piece.
        tone[(a + d) % 13 == 3] += 1
    tone = np.clip(tone, 0, 4)
    img = px.image(body, tone)
    if age:
        img[patina] = px.image(bloom, tone)[patina]
    if wax:
        img[stud, :3] = px.BRASS(3)
    return img


def build():
    seed = b._made[0]
    catalogue = cuts.Cuts("Copperwork")
    try:
        for stage, (base, oxidation, age) in STAGES.items():
            body = material(stage, base)
            bloom = material("Bloom", oxidation)
            ramps = (body, bloom, px.BRASS)
            for wax in (False, True):
                for style, label in COVERS.items():
                    b._made[0] = 1090000
                    prefix = "Copperwork_" + ("Waxed" if wax else "") + stage + "_" + style
                    title = ("Waxed " if wax else "") + stage + " " + label
                    note = ("The coating keeps this colour. A Polishing Cloth takes the wax off first." if wax
                            else "Use Sealing Wax to hold this colour. A Polishing Cloth takes off one patina layer.")
                    paint = copper(body, bloom, age, style == "Shingle", wax)
                    model, surface = catalogue.cube(prefix, paint, ramps)
                    for suffix, desc in (("", ""), ("_Stairs", " Stairs"), ("_Half", " Slab")):
                        name = prefix + suffix
                        if suffix == "_Stairs":
                            piece, block = catalogue.stair(name, paint, ramps)
                        elif suffix == "_Half":
                            piece, block = catalogue.slab(name, paint, ramps, surface["Textures"])
                        else:
                            piece, block = model, surface
                        if stage != "Green" and not wax:
                            block["RandomTickProcedure"] = {"Type": "KineticRoofPatina"}
                        plate = {"ItemId": "Kinetic_Plate_Copper", "Quantity": 2} if not age and not wax else None
                        catalogue.write(name, title + desc, note, "Roof", plate, 8 if suffix == "_Half" else 4, piece,
                                        block, "Copper", oxidation if age >= 4 else base, metal=True)
        catalogue.language()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
