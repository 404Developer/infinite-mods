"""The frame's rolling bridges, projecting heads and end motors."""
import architecture as a
import build as b
from infinite_art import pixel as px
from infinite_art.model import Model, save_png, write_json

ROOT = b.CIRCUITRY
FOLDER = "Items/Infinite/Circuitry/Gantry/"


def bridge(length):
    parts = [a.shape("Web", (0, 0, 0), (32 * length, 6, 4), px.FRAME)]
    for sign in (-1, 1):
        parts.append(a.shape(f"Rail{sign}", (0, sign * 4, 0), (32 * length, 2, 8), px.PEARL))
        for i in range(length):
            x = 32 * i - 16 * (length - 1)
            parts.append(a.shape(f"Datum{i}_{sign}", (x, 0, sign * 3), (3, 6, 2), px.AMBER))
    return Model(parts)


def drive():
    parts = [a.shape("Foot", (0, -21, 0), (18, 4, 20), px.FRAME),
             a.shape("Upright", (0, -12, 0), (12, 14, 12), px.DEEP_TEAL),
             a.shape("Motor", (0, 0, 0), (15, 10, 16), px.FRAME),
             a.shape("Cap", (0, 7, 0), (16, 4, 16), px.PEARL)]
    for sign in (-1, 1):
        parts.append(a.shape(f"Mark{sign}", (0, 0, sign * 9), (8, 4, 2), px.AMBER))
    return Model(parts)


def head(band):
    parts = [a.shape("Cabin", (0, 9, 0), (20, 6, 18), px.PEARL),
             a.shape("Seal", (0, 13, 0), (16, 2, 16), px.FRAME),
             a.led("Indicator", (0, 15, 0), (10, 2, 8), band, 2),
             a.shape("Crossfeed", (0, -9, 0), (20, 6, 18), px.FRAME),
             a.shape("Jaw", (0, -14, 0), (14, 4, 14), band),
             a.shape("Tip", (0, -18, 0), (8, 4, 8), px.PEARL)]
    for sign in (-1, 1):
        parts.append(a.shape(f"Guide{sign}", (0, 0, sign * 9), (16, 12, 4), px.DEEP_TEAL))
        parts.append(a.shape(f"Clamp{sign}", (0, 0, sign * 12), (8, 8, 2), band))
    return Model(parts)


def build():
    seed = b._made[0]
    try:
        b._made[0] = 913200
        models = {"Drive": drive(), "BREAKER": head(px.AMBER), "PLACER": head(px.VIOLET),
                  "FERTILIZER": head(px.EMERALD)}
        for length in (1, 2, 4, 8):
            models["Span" + str(length)] = bridge(length)
        for name, model in models.items():
            key = "Circuitry_Gantry_" + name
            path = FOLDER + name
            model.pack()
            b.write_report(key, model, px.CIRCUITRY)
            b.write_small_json(ROOT / "Common" / (path + ".blockymodel"), model.to_json())
            save_png(model.texture, ROOT / "Common" / (path + ".png"))
            half = int(name[-1]) / 2 if name.startswith("Span") else .35
            write_json(ROOT / "Server/Models/Infinite" / (key + ".json"), {
                "Model": path + ".blockymodel", "Texture": path + ".png", "EyeHeight": 0,
                "HitBox": {"Min": {"X": -half, "Y": -.7, "Z": -.35}, "Max": {"X": half, "Y": .5, "Z": .35}},
            })
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
