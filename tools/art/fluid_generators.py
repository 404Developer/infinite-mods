"""Two frame-mounted generators. Run python tools/art/fluid_generators.py from the project root."""

import json

import numpy as np

import build as b
import power
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, FACES, Model, Node, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET

BASE = "Blocks/Infinite/Circuitry/"
OUT = b.CIRCUITRY / "Common" / BASE
ITEMS = b.CIRCUITRY / "Server/Item/Items/Infinite"
REST = (0, 0, 0)
FIT, RISE = 60, 120


@b.painter
def instrument(face, w, h, seed, lava, live):
    """A cutaway leaf or a tongue of flame beside the small oscilloscope."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, DEEP_TEAL, 0, 0, w - 1, h - 1, 3, 3, 1, 1)
    leaf = ("     ++*", "   ++**+", "  +***++", " +**++ +", " +*++ ++", " +++ ++ ", "  ++++  ", " +      ")
    fire = ("   +    ", "   ++   ", "  +++ + ", " +++*++ ", " ++**+++",
            " +***+*+", " ++***+ ", "  ++++  ")
    for y, row in enumerate(fire if lava else leaf, 2):
        for x, pixel in enumerate(row, 1):
            if pixel != " ":
                px.put(img, AMBER if lava else EMERALD, (3 if pixel == "*" else 1) + live, x, y)
    for x, height in enumerate((2, 4, 3, 1, 3), 10):
        px.rect(img, VIOLET, 1 + live, x, 7 - height, x, 6)
        px.put(img, VIOLET, 3, x, 7 - height)
    px.rect(img, EMERALD if live else FRAME, 3, 10, 8, 12, 8)
    px.put(img, AMBER, 2, 14, 8)
    return img


@b.painter
def sight_glass(face, w, h, seed, lava, live):
    """Vertical highlights on the glass stay fixed as a sixteen-row band of fuel passes."""
    ramp = AMBER if lava else EMERALD
    x, y = px.grid(w, h)
    y %= 16
    edge = np.minimum(x, w - 1 - x)
    t = 1 + live + px.tiles(x, y, seed, tw=3, th=2, p=.35)
    if lava:
        # Slanting, irregular veins of light in the hot rock.
        band = (y + x // 2 + (x // 3) % 2 * 2) % 8
        t = np.where(band == 0, 3 + live, np.where(band >= 6, 0, t))
    else:
        for u, v in ((2, 3), (6, 11), (9, 5)):
            bubble = (x - u)**2 + (y - v)**2
            t = np.where(bubble <= 1, 3 + live, t)
            t = np.where(bubble == 0, 1, t)
    t = np.where(edge == 0, 0, np.where(x == 1, 3 + live, t))
    return px.image(ramp, np.clip(t, 0, 4))


@b.spatial
def shutter(face, w, h, where, seed):
    """A split top plate with four alignment sockets for the frame."""
    x, _, z = b.MODEL.local(where)
    u, v = np.floor(np.abs(x)), np.floor(np.abs(z))
    edge = np.maximum(u, v)
    tone = 2 + px.tiles(x, z, seed, tw=3, th=3)
    tone = np.where((edge == 11) | (u == 0), 0, np.where((edge == 12) | (u == 1), 4, tone))
    img = px.image(FRAME, tone)
    socket = np.maximum(np.abs(u - 8), np.abs(v - 8))
    img[socket == 2, :3] = DEEP_TEAL(2)
    img[socket == 1, :3] = FRAME(0)
    img[socket == 0, :3] = AMBER(2)
    return img


def relief_vent(live):
    panel = b.vent_panel()

    def paint(face, w, h):
        img = panel(face, w, h)
        if live:
            for y in (3, 6, 9):
                px.rect(img, AMBER, 1, 2, y, w - 3, y)
                px.rect(img, AMBER, 3, 3, y, w - 4, y)
        return img

    return paint


def cabinet(lava, live=False):
    """The controller remains in place under the lift throughout assembly."""
    frame, teal, white = b.metal(FRAME), b.metal(DEEP_TEAL), b.metal(PEARL, 2)
    trim = b.metal(AMBER if lava else EMERALD, 1 + live)
    parts = power.body([
        ("Skid", 30, 0, 2, FRAME), ("Plinth", 32, 2, 4, PEARL),
        ("Seal", 30, 4, 6, DEEP_TEAL), ("Shoulder", 30, 26, 28, DEEP_TEAL),
        ("Rim", 30, 28, 30, PEARL),
    ])
    parts += sh.slab("Shutter", sh.rounded(26, 26), 30, 32, {**frame, "top": shutter()})
    parts.append(Box("Housing", (0, 16, 0), size=(26, 20, 26), paint=frame))
    for x, z in b.CORNERS:
        parts += [
            power.post(x * 12.5, z * 12.5, 6, 26, 5),
            Box("Fastener", (13 * x, 28.5, 13 * z), size=(6, 5, 6), paint=b.amber_cap()),
        ]
    for tag, angle in b.SIDE_TAGS:
        door = [
            Box("Panel", (0, 16, 13.5), size=(18, 20, 1), paint=white),
            Box("Sill", (0, 8, 14.5), size=(16, 2, 1), paint=teal),
            Box("Guide", (0, 8, 15.5), size=(12, 2, 1), paint=trim),
        ]
        if tag == "S":
            door.append(Box("Display", (0, 17, 15), size=(16, 12, 2),
                            paint={**frame, "front": instrument(lava, live)}))
        else:
            door.append(Box("Louvres", (0, 17, 15), size=(14, 12, 2),
                            paint={**frame, "front": b.vent_panel()}))
        parts.append(Node("Door_" + tag, rot=quat("y", angle), children=door))
    return parts


def chamber(name, mask, lo, hi, lava, live):
    glass = sight_glass(lava, live)
    parts = sh.slab(name, mask, lo, hi, glass, top=False, bottom=False,
                    shading="fullbright" if live else "standard")
    for panel in parts:
        panel.slides = 16
    return parts


def digester(live):
    """Four stanchions around a round vat with a free-spinning mixing wheel in its lid."""
    dark, white, teal = b.metal(FRAME), b.metal(PEARL, 2), b.metal(DEEP_TEAL)
    parts = sh.slab("Socket", sh.rounded(24, 24, (4, 2, 1, 1)), 32, 34, teal)
    parts += chamber("Culture", sh.rounded(20, 20, (5, 3, 2, 1, 1)), 34, 52, False, live)
    parts += sh.slab("Lid", sh.rounded(24, 24, (4, 2, 1, 1)), 52, 54, dark)
    collar = []
    for x, z in b.CORNERS:
        parts.append(power.post(9 * x, 9 * z, 34, 52, 4))
        collar.append(Box("Clamp", (x * 9, 43, z * 9), size=(5, 4, 5), paint=teal))
    for s in (-10, 10):
        collar += [
            Box("Band", (0, 43, s), size=(14, 2, 2), paint=dark),
            Box("Band", (s, 43, 0), size=(2, 2, 14), paint=dark),
        ]
    parts.append(Node("Collar", children=collar))
    parts += sh.slab("Crown", sh.rounded(24, 24, (5, 2, 1, 1, 1)), 54, 57, white)
    parts += sh.slab("Bed", sh.rounded(20, 20, (3, 1, 1)), 57, 58, teal)
    guard = sh.rounded(22, 22, (5, 3, 2, 1, 1))
    guard[2:20, 2:20] &= ~sh.rounded(18, 18, (5, 2, 1, 1, 1))
    parts += sh.slab("Guard", guard, 58, 61, dark)
    wheel = [
        Box("Boss", (0, 59.5, 0), size=(6, 3, 6), paint=white),
        Box("Nut", (0, 62, 0), size=(4, 2, 4), paint=b.amber_cap()),
    ]
    green = b.metal(EMERALD, 1 + live)
    for tag, angle in b.SIDE_TAGS:
        wheel.append(Node("Vane_" + tag, rot=quat("y", angle), children=[
            Box("Paddle", (1, 59.5, 5.5), size=(4, 3, 5), paint=green),
        ]))
    parts.append(Node("Mixer", children=wheel))
    return parts


def exchanger(live):
    """Two separate jackets and crossheads. The moving rods run down inside their sleeves."""
    dark, white, teal = b.metal(FRAME), b.metal(PEARL, 2), b.metal(DEEP_TEAL)
    parts = sh.slab("Cradle", sh.rounded(24, 22), 32, 35, dark)
    parts.append(Box("Spine", (0, 43, 0), size=(2, 16, 18), paint=teal))
    for side, x in (("L", -6), ("R", 6)):
        jacket = chamber("Melt" + side, sh.rounded(10, 16, (2, 1)), 35, 51, True, live)
        parts.append(Node("Boiler" + side, (x, 0, 0), children=jacket))
        parts += [
            Box("Rail", (x * 1.98, 43, 0), size=(2, 16, 11), paint=white),
            Box("Shroud", (x, 52, 0), size=(10, 2, 18), paint=white),
            Box("Sleeve", (x, 54, 0), size=(8, 2, 12), paint=teal),
        ]
        for z in (-9, 9):
            parts.append(Box("Shield", (x, 38, z), size=(8, 4, 2), paint=teal))
        parts.append(Node("Fins" + side, children=[
            Box("Fin", (x * 2.25, y, 0), size=(3, 2, 13), paint=dark) for y in (37, 41, 45, 49)
        ]))
        # At the bottom of the stroke the head meets the sleeve. Even at the top
        # there are still two texels of rod inside the shroud.
        cap = [
            Box("Rod", (0, 53, 0), size=(6, 10, 8), paint=b.metal(FRAME, 3)),
            Box("Head", (0, 59, 0), size=(10, 2, 14), paint=dark),
            Box("Plate", (0, 60.5, 0), size=(8, 1, 12), paint={**white, "top": relief_vent(live)}),
        ]
        parts.append(Node("Ram" + side, (x, 0, 0), children=cap))
    return parts


def tower(lava, live=False):
    base = cabinet(lava, live)
    parts = exchanger(live) if lava else digester(live)
    return Model([*base, Node("Lift", children=parts)])


def running(model, lava):
    if lava:
        strokes = {"RamL": ((0, 3, 0), 2, 0), "RamR": ((0, 3, 0), 2, .5)}
        spins = {}
    else:
        strokes = {"Collar": ((0, 4, 0), 1, 0)}
        spins = {"Mixer": ("y", 2)}
    cycle = anim.machine({}, spins, frames=120, strokes=strokes)
    slides = {n.name: (16 if lava else -16, 16) for n, _, _ in model._boxes() if n.slides}
    cycle["nodeAnimations"].update(anim.sliding(slides, {}, frames=120)["nodeAnimations"])
    return cycle


def fitting(lava):
    """Pull the four corners inward, then telescope the upper rails into the case."""
    base = cabinet(lava)
    frame = b.frame_model()
    moves = {"Frame": [(13, 56, REST, (0, -27.65, 0), "in")]}
    for part in frame.nodes:
        part.faces = FACES
        x, y, z = part.pos
        top = y > 25
        pull = 3.75 if x and z else 2.4 if part.name.startswith("Rail") else 2.15
        seat = tuple(-pull * int(np.sign(v)) for v in (x, 0, z))
        steps = [(0, 14, REST, seat)]
        if top or y == 16:
            steps.append((19, 53, seat, (seat[0], -5.7 if top else -1.2, seat[2]), "in"))
        moves[part.name] = steps
    model = Model([*base, Node("Frame", (0, 32, 0), children=frame.nodes)])
    return model, anim.unfolding(moves, {}, FIT)


def extension(lava, reverse=False):
    """Use the same keys in reverse on removal. The head locks after the second lift."""
    # Offset the dwell so the exposed socket clears the shutter between frames.
    dwell = (0, -14.5 if lava else -14.1, 0)
    moves = {
        "Lift": [(4, 46, (0, -31.5, 0), dwell), (52, 100, dwell, REST)],
    }
    if lava:
        for i, (tag, x) in enumerate((("L", 2.7), ("R", -2.7))):
            moves["Fins" + tag] = [(92, 114, (x, 0, 0), REST)]
            moves["Ram" + tag] = [(76 + 8 * i, 106 + 8 * i, (0, -2.8, 0), REST)]
    else:
        moves["Collar"] = [(60, 104, (0, -4.5, 0), REST)]
        moves["Mixer"] = [(86, 116, (0, -3.6, 0), REST)]
    data = anim.unfolding(moves, {}, RISE)
    if reverse:
        for track in data["nodeAnimations"].values():
            # Start at rest and finish just before the last frame. The repeated
            # leading hold key from unfolding would otherwise land at duration.
            keys = track["position"]
            assert keys[0]["delta"] == keys[1]["delta"]
            track["position"] = [dict(keys[-1], time=0)] + [
                dict(k, time=RISE - k["time"]) for k in reversed(keys[1:])
            ]
    return data


def poses(data, times):
    """Sample the actual translation keys, including the dwell between stages."""
    for t in times:
        pose = {}
        for name, track in data["nodeAnimations"].items():
            keys = track["position"]
            if keys:
                pose[name] = tuple(np.interp(t, [k["time"] for k in keys], [k["delta"][a] for k in keys])
                                   for a in "xyz")
        yield pose


def appearance(model, animation=None):
    result = {
        "CustomModel": BASE + model + ".blockymodel",
        "CustomModelTexture": [{"Texture": BASE + model + ".png", "Weight": 1}],
    }
    if animation:
        result["CustomModelAnimation"] = BASE + animation + ".blockyanim"
    return result


def item(name, lava, full):
    # Keep the standard controller's placement, bench, individual part collision and Use action.
    key = "Circuitry_" + name
    data = json.loads((ITEMS / "Circuitry_Large_Generator.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {"Name": f"circuitry.items.{key}.name",
                                     "Description": f"circuitry.items.{key}.description"}
    data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    data["Recipe"]["Input"] = [
        {"ItemId": "Circuitry_Fuel_Generator", "Quantity": 1},
        {"ItemId": "Circuitry_Fluid_Tank", "Quantity": 1},
        {"ItemId": "Circuitry_Heating_Coil" if lava else "Circuitry_Piston", "Quantity": 2},
        {"ItemId": "Ingredient_Bar_Iron" if lava else "Ingredient_Bar_Copper", "Quantity": 2},
    ]
    data["Tags"]["Infinite"] = ["Energy", "FluidPort", "ItemPort"] if lava else ["Energy", "ItemPort"]
    block = data["BlockType"]
    block.update(appearance(name + "_Base"))
    block["BlockEntity"]["Components"] = {
        "CircuitryCompactGenerator": {"Lava": lava, "Capacity": 250000, "MaxTransfer": 1024, "EnergyPerTick": 128},
        "InfiniteAssembly": {
            "Key": {"F": "Circuitry_Machine_Frame"},
            "Layers": [["*"], ["F"]],
            "FitTime": FIT / 60,
            "UnfoldTime": (FIT + RISE) / 60,
            "Sound": "SFX_Circuitry_Unfold_Large",
            "Particles": "Circuitry_Unfold_Steam",
            "Screen": key,
        },
        "InfiniteSides": block["BlockEntity"]["Components"]["InfiniteSides"],
    }
    states = {
        "Fit": appearance(name + "_Fit", name + "_Fit"),
        "Unfold": appearance(name, name + "_Unfold"),
        "Fold": appearance(name, name + "_Fold"),
        "Built": appearance(name),
        "Burning": {
            **appearance(name + "_On", name + "_On"),
            "Looping": True,
            "Light": {"Color": "#B62" if lava else "#153"},
            "AmbientSoundEventId": "SFX_" + key,
        },
    }
    for state, properties in states.items():
        properties["InteractionHint"] = "circuitry.interactionHints." + ("unbuilt" if state == "Fold" else "machine")
    block["State"] = {"Definitions": states}
    data.update(b.held_item(b.CIRCUITRY, key, full, miniature=True))
    save_png(b.render_icon(full, yaw=-32, pitch=23, margin=.035), b.CIRCUITRY / "Common" / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def save(label, model, checks=()):
    model.pack()
    b.write_report(label, model, px.CIRCUITRY, checks)
    b.write_small_json(OUT / f"{label}.blockymodel", model.to_json())
    save_png(model.texture, OUT / f"{label}.png")


def build_one(name, lava):
    b._made[0] = 1700
    save(name + "_Base", Model(cabinet(lava)))
    b._made[0] = 1700
    fit, shrink = fitting(lava)
    save(name + "_Fit", fit, poses(shrink, (7, 18, 35, 48, 60)))
    b.save_animation(name + "_Fit", fit, shrink)

    b._made[0] = 1700
    full = tower(lava)
    up, down = extension(lava), extension(lava, reverse=True)
    save(name, full, poses(up, (0, 25, 50, 75, 79, 93, 107)))
    b.save_animation(name + "_Unfold", full, up)
    b.save_animation(name + "_Fold", full, down)
    b._made[0] = 1700
    lit = tower(lava, live=True)
    cycle = running(lit, lava)
    times = (8, 15, 38, 45) if lava else (2, 30, 67, 90)
    checks = list(poses(cycle, times))
    if not lava:
        for pose, time in zip(checks, times):
            pose["Mixer"] = quat("y", 6 * time)
    save(name + "_On", lit, checks)
    b.save_animation(name + "_On", lit, cycle)
    item(name, lava, full)


def build_fluid_generators():
    seed = b._made[0]
    try:
        build_one("Bio_Generator", False)
        build_one("Lava_Generator", True)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_fluid_generators()
