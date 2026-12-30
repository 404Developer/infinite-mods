"""Tiny full-bright enamel inserts for the physical drawer fronts.

Only the world models use them. Decimal pairs cost a single prop even on a
busy wall, and share one mesh. The front faces +Z, as on the drawer itself.
"""
import numpy as np
from infinite_art.model import Box, Model, save_png, write_json

# Five rows of three bits apiece, most significant bit at the left edge.
NUMERALS = ((7, 5, 5, 5, 7), (2, 6, 2, 2, 7), (7, 1, 7, 4, 7), (7, 1, 7, 1, 7),
            (5, 5, 7, 1, 1), (7, 4, 7, 1, 7), (7, 4, 7, 5, 7), (7, 1, 2, 2, 2),
            (7, 5, 7, 5, 7), (7, 5, 7, 1, 7))
BASE = "Blocks/Infinite/Stowage/Readout/"


def install(definitions, common):
    """Register only block states, never items that could become loot."""
    shapes = set()
    ink = {k: np.array([*bytes.fromhex(v), 255]) / 255 for k, v in {
        '.': "241628", '-': "41213D", '#': "F2E9D6", 'o': "D4AF37", '*': "FFF199",
        '=': "A96812", '+': "5BC0B5", '^': "ADF0D3", ':': "593858"}.items()}

    def tile(group, suffix, rows):
        face = np.array([[ink[k] for k in row] for row in rows])
        shape = BASE + group + ".blockymodel"
        name = group + str(suffix)
        skin = BASE + name + ".png"
        model = Model([Box(group, (0, 16, 0), size=(len(rows[0]), len(rows), .25),
                           faces=("front",), paint=lambda *_: face, shading="fullbright")])
        model.pack()
        if shape not in shapes:
            shapes.add(shape)
            write_json(common / shape, model.to_json())
        save_png(model.texture, common / skin)
        definitions["Read" + name] = dict(CustomModel=shape, CustomModelTexture=[dict(Texture=skin, Weight=1)])

    for size in (1, 2):
        for value in range(10**size):
            digits = [NUMERALS[int(d)] for d in str(value).zfill(size)]
            rows = ["-" * (5 * size)]
            for y in range(5):
                rows.append("".join("." + "".join("#" if digit[y] & b else "." for b in (4, 2, 1)) + "."
                                    for digit in digits))
            tile("Digit" if size == 1 else "Pair", value, rows + ["." * (5 * size)])
    for n in range(9):
        tile("Level", n, ["-" * 18, "." + ("**" if n == 8 else "^^") * n + ":-" * (8 - n) + ".",
                          "." + ("oo" if n == 8 else "++") * n + "--" * (8 - n) + ".", "." * 18])
    tile("Lock", "", ["..ooo..", ".o...o.", ".o...o.", ".*****.", ".oo.oo.", ".oo.oo.", ".=====.", "......."])
    for n in range(1, 6):
        tile("Fitted", n, ["-" * 16, "." + ".".join(["**"] * n + ["::"] * (5 - n)) + ".",
                           "." + ".".join(["oo"] * n + ["--"] * (5 - n)) + ".", "." * 16])
