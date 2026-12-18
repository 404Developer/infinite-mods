"""Brass field tools, saveable seed and food carried from the mill to a picnic."""

from __future__ import annotations

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from oil_processing import check_motion
from steam_devices import identify
from workshop_kit import angles, binding, enamel, move, part, rotation, shell, turn, weave


ROOT = b.KINETIC
COMMON = ROOT / "Common"
GREEN = px.METALS["Thorium"]
ZINC = px.METALS["Mithril"]
PALETTE = px.KINETIC + (GREEN, ZINC)


@b.painter
def crumb(face, w, h, seed, ramp, base, flakes=None):
    """Baked edges are dark. Break up broad highlights with seeds or grains of salt."""
    x, y = px.grid(w, h)
    tones = base + px.tiles(x, y, seed, 3, 2, .6)
    if face == "bottom":
        tones -= 1
    elif face != "top":
        tones = tones - (y == h - 1) + (y == 0)
    noise = px.hash2(x, y, seed + 17)
    pixels = px.image(ramp, tones - (noise < .10) + (noise > .81))
    if flakes is not None and face == "top":
        pixels[noise < .13, :3] = flakes(2)
        pixels[noise > .92, :3] = flakes(0)
    return pixels


@b.painter
def seal(face, w, h, seed, ground, plant):
    """The little two-leaf seedling also appears on the finished box."""
    x, y = px.grid(w, h)
    tile = px.image(ground, 2 + px.tiles(x, y, seed, 2, 2, .5))
    px.raised(tile, ground, 0, 0, w - 1, h - 1)
    stem = w // 2
    px.rect(tile, plant, 1, stem, h - 4, stem, h - 2)
    for side, start in ((-1, h - 5), (1, h - 6)):
        for i in range(3):
            px.put(tile, plant, 2, stem + side * i, start + 1)
            px.put(tile, plant, 4, stem + side * (i + 1), start)
            px.put(tile, plant, 3, stem + side * (i + 1), start - 1)
            start -= 1
    return tile


@b.painter
def checker(face, w, h, seed):
    x, y = px.grid(w, h)
    tones = 1 + (x // 2 % 2) + (y // 2 % 2)
    img = px.image(RED, tones)
    img[tones == 3, :3] = IVORY(2)
    return img


def disk(label, width, bottom, hi, ramp, tone=None, hole=0, **sides):
    return sh.slab(label, sh.ring(width, hole), bottom, hi, {**b.metal(ramp, tone), **sides})


def grit():
    """A sample scoop with pale, angular fragments still in the matrix."""
    pieces = [
        *shell("Scoop", 16, 12, 0, 2, COBALT),
        *sh.slab("Grains", sh.rounded(14, 10), 2, 3, crumb(ZINC, 1, IVORY)),
        part("Handle", (10, 1, 0), (4, 2, 4), BRASS),
        part("Tip", (13, 1, 0), (2, 2, 3), COPPER),
    ]
    for index, (x, z, w, h, a) in enumerate(((-5, -2, 3, 3, 15), (0, -1, 5, 7, -13), (4, -2, 3, 4, 25),
                                             (-4, 2, 4, 4, -20), (1, 3, 3, 2, -12), (5, 2, 2, 2, 0))):
        pieces.append(Box("Fleck", (x, 3 + h / 2, z), quat("y", a), size=(w, h, w),
                          paint=b.metal(ZINC, 2 + index % 2)))
    return pieces


def bar(brass):
    ramp, trim = (BRASS, COPPER) if brass else (ZINC, TEAL)
    parts = [
        *sh.slab("Foot", sh.rounded(19, 10, (1,)), 0, 2, b.metal(ramp, 1)),
        *sh.slab("Ingot", sh.rounded(18, 9, (1,)), 2, 5, b.metal(ramp, 2)),
        part("Crown", (0, 5.5, 0), (16, 1, 7), ramp, tone=3),
        Box("AssayMark", (0, 6.5, 0), quat("y", 45), size=(4, 1, 4), paint=b.metal(trim)),
        part("Stamp", (0, 7.5, 0), (2, 1, 2), ramp, tone=4),
    ]
    for side in (-1, 1):
        parts.append(part("Groove", (side * 5, 6.5, 0), (1, 1, 7), trim))
    return parts


def sheet():
    plate = [
        *sh.slab("Sheet", sh.rounded(20, 17), 0, 2, b.metal(BRASS, 3)),
        *sh.slab("Relief", sh.rounded(16, 13, (1,)), 2, 3, b.metal(BRASS, 2)),
        *disk("PressMark", 8, 3, 4, BRASS, 3, hole=4),
    ]
    for x in (-6, 6):
        for z in (-4, 4):
            plate.append(part("Stud", (x, 3.5, z), (2, 1, 2), COPPER))
    return plate


def ferrule():
    return [
        *disk("UpperLip", 14, 7, 9, BRASS, 3, hole=8),
        *disk("Neck", 12, 2, 7, BRASS, 2, hole=8),
        *disk("LowerLip", 14, 0, 2, BRASS, 3, hole=8),
        *disk("Binding", 14, 4, 5, COPPER, 1, hole=12),
        part("Lock", (0, 4.5, 7.5), (4, 3, 1), STEEL),
        part("Pin", (0, 4.5, 8.5), (2, 1, 1), BRASS),
    ]


def meal():
    return [
        *sh.slab("Stitch", sh.rounded(13, 10), 0, 2, weave(COPPER)),
        *sh.slab("Bag", sh.rounded(15, 12), 2, 11, weave(IVORY)),
        *sh.slab("Fold", sh.rounded(13, 10), 11, 13, weave(IVORY)),
        *sh.slab("Twine", sh.rounded(10, 7), 13, 15, weave(GREEN)),
        *sh.slab("Ruffle", sh.rounded(14, 8), 15, 17, weave(IVORY)),
        Box("Sprout", (0, 6.5, 6.5), size=(9, 9, 1), paint=seal(BRASS, GREEN)),
        Box("Knot", (0, 14, 5), size=(4, 2, 3), paint=weave(GREEN)),
        Box("Tie", (3, 14, 5), quat("z", 22), size=(3, 2, 2), paint=weave(GREEN)),
    ]


def shaker():
    cap = [*disk("Cover", 12, 0, 2, BRASS, 3)]
    for x in (-3, 0, 3):
        cap.append(part("Sieve", (x, 2.5, 0), (1, 1, 5), GRAPHITE))
    return [
        *disk("Foot", 14, -4, -2, BRASS),
        *disk("Can", 12, -2, 10, GREEN, 2, left=enamel(GREEN), right=enamel(GREEN)),
        *disk("Seam", 14, 10, 12, BRASS),
        *disk("Neck", 10, 12, 13, STEEL),
        Box("Seal", (0, 4, 6.5), size=(9, 10, 1), paint=seal(IVORY, GREEN)),
        part("Tag", (0, 4, -6.5), (7, 8, 1), GREEN, back=binding(GREEN)),
        Node("ShakerCap", (0, 13, 0), children=cap),
    ]


def nursery():
    """A red clay flask with brass shoulders and a green pine-shaped mark."""
    cap = [*disk("Top", 10, 0, 2, BRASS, 3), *disk("Knob", 6, 2, 4, COPPER)]
    cap.append(part("Sprout", (0, 4.5, 0), (2, 1, 2), GREEN))
    return [
        *disk("Rim", 14, -4, -2, COPPER),
        *disk("Pot", 14, -2, 8, RED, 2, left=enamel(RED), right=enamel(RED)),
        *disk("Shoulder", 14, 8, 10, BRASS),
        *disk("Taper", 12, 10, 11, COPPER),
        *disk("Neck", 8, 11, 13, GRAPHITE),
        part("Badge", (0, 3, 7.5), (8, 10, 1), IVORY),
        part("Stem", (0, -.5, 8.5), (2, 1, 1), COPPER),
        part("Skirt", (0, 1, 8.5), (6, 2, 1), GREEN),
        part("Bough", (0, 3, 8.5), (4, 2, 1), GREEN),
        part("Crown", (0, 5, 8.5), (2, 2, 1), GREEN),
        Node("ShakerCap", (0, 13, 0), children=cap),
    ]


def wheel():
    """A five-pocket metering drum under a red grain hopper. Its bearings ride in a brass fork."""
    body = [
        *shell("Grip", 6, 6, -6, 6, COPPER, steps=(1,), front=binding(COPPER), back=binding(COPPER)),
        *shell("Heel", 8, 8, -8, -6, BRASS),
        *shell("Frame", 14, 15, 6, 8, BRASS, z=4),
        *shell("Hopper", 12, 11, 8, 15, RED, z=5, left=enamel(RED), right=enamel(RED)),
        *shell("Lip", 14, 13, 15, 16, BRASS, z=5),
        *sh.slab("Grain", sh.rounded(12, 11), 16, 17, crumb(COPPER, 3, IVORY), centre=(0, 5)),
        *sh.slab("Mound", sh.rounded(8, 7), 17, 18, crumb(BRASS, 3, IVORY), centre=(0, 5)),
        part("Gate", (0, 5.5, 9), (8, 1, 4), GRAPHITE),
        part("Lever", (0, 3, 3.5), (3, 3, 1), RED),
    ]
    for sign in (-1, 1):
        body.extend([part("Fork", (sign * 6, 3.5, 9), (2, 5, 5), BRASS),
                     part("Bush", (sign * 6, -2, 10), (2, 6, 4), STEEL)])
    drum = [
        *disk("Drum", 10, -5, 5, GRAPHITE),
        *disk("Tyre", 12, -5, -4, BRASS, 3, hole=10),
        *disk("Tyre", 12, 4, 5, BRASS, 3, hole=10),
    ]
    for side in (-1, 1):
        drum.extend(sh.slab("Hub", sh.disc(8), min(side * 7, side * 8), max(side * 7, side * 8), b.metal(RED)))
        drum.append(part("Axle", (0, 8.5 * side, 0), (4, 1, 4), BRASS))
        drum.append(part("Indicator", (0, 8.5 * side, 3), (1, 1, 2), IVORY))
    drum += sh.teeth("Pocket", 5, [(4.75, 6.75, 3, 7)], b.metal(BRASS, 2), phase=18)
    body.append(Node("Axis", (0, -2, 10), quat("z", 90), [Node("Measure", children=drum)]))
    return body


def grain():
    """A split wooden measure filled to the lip, with kernels spilling over the top."""
    parts = [
        *shell("Tub", 17, 13, 0, 7, COPPER, steps=(1,)),
        *shell("Band", 18, 14, 1, 3, COBALT),
        *shell("Hoop", 18, 14, 6, 8, COBALT),
        *sh.slab("Mix", sh.rounded(16, 12), 8, 9, crumb(BRASS, 3, IVORY)),
        *sh.slab("Flour", sh.rounded(12, 9), 9, 10, crumb(IVORY, 1, BRASS)),
    ]
    for x, z, h in ((-4, -2, 2), (-4, 2, 1), (0, 1, 3), (3, -2, 2), (4, 2, 2)):
        parts.append(Box("Kernel", (x, 10 + h / 2, z), size=(3, h, 3), paint=crumb(BRASS, 3)))
    return parts


def roll(baked):
    crust, edge = (COPPER, BRASS) if baked else (IVORY, IVORY)
    loaf = []
    for name, w, d, lo, hi, tone in (("Heel", 17, 10, 0, 2, 1), ("Crust", 20, 13, 2, 6, 2),
                                     ("Shoulder", 18, 11, 6, 8, 3), ("Crown", 15, 9, 8, 9, 3)):
        loaf += sh.slab(name, sh.rounded(w, d, (3, 2, 1)), lo, hi,
                        crumb(crust, tone if baked else tone - 1, BRASS if baked else COPPER))
    for x in (-5, 0, 5):
        loaf.extend([Box("Cut", (x, 9.5, 0), quat("y", 21), size=(3, 1, 7), paint=crumb(edge, 2 if baked else 0)),
                     Box("Bloom", (x, 10.5, 0), quat("y", 21), size=(2, 1, 5), paint=crumb(IVORY, 2))])
    return loaf


def tart(baked):
    pastry = crumb(COPPER if baked else IVORY, 3 if baked else 1)
    parts = [
        *sh.slab("Crust", sh.rounded(17, 14), 0, 3, pastry),
        *sh.slab("Shell", sh.rounded(19, 16), 3, 5, pastry),
        *sh.slab("Filling", sh.rounded(15, 12), 5, 6, crumb(RED, 2, COPPER)),
    ]
    for x in (-6, 0, 6):
        for z in (-3, 3):
            parts.extend([Box("Apple", (x, 6.5, z), quat("y", -20), size=(4, 1, 5), paint=crumb(IVORY, 2)),
                          Box("Skin", (x + 1, 7.5, z), quat("y", -20), size=(1, 1, 4), paint=crumb(RED, 3))])
    if baked:
        for s in (-1, 1):
            parts.extend([Box("Lattice", (s * 3, 7, 0), size=(2, 2, 14), paint=pastry),
                          Box("Shortbread", (0, 8.5, s * 2), size=(17, 1, 2), paint=crumb(BRASS, 4))])
    for x, z, y in ((0, 0, 9), (-2, 1, 8), (2, -1, 8)):
        parts.append(Box("Berry", (x, y + (2 if baked else -1), z), size=(2, 2, 2), paint=crumb(RED, 2)))
    if baked:
        parts.append(Box("Mint", (-2, 10, -2), quat("y", -32), size=(4, 1, 2), paint=crumb(GREEN, 4)))
    return parts


def stew():
    parts = [
        *disk("Foot", 12, 0, 2, BRASS, 2),
        *disk("Bowl", 16, 2, 5, COBALT),
        *disk("Band", 18, 5, 8, COBALT, 3),
        *disk("Rim", 20, 8, 9, BRASS),
        *sh.slab("Broth", sh.disc(18), 9, 10, crumb(COPPER, 2, BRASS)),
        part("Handle", (-10, 6.5, 0), (2, 3, 6), BRASS),
        part("Handle", (10, 6.5, 0), (2, 3, 6), BRASS),
        Box("Spoon", (6, 13, -4), quat("z", -37), size=(2, 9, 2), paint=b.metal(COPPER, 1)),
        Box("End", (9, 17, -4), quat("z", -37), size=(3, 2, 3), paint=b.metal(BRASS)),
    ]
    for i, (x, z, w, ramp) in enumerate(((-4, -3, 4, IVORY), (1, -4, 3, RED), (0, 2, 4, COPPER),
                                         (4, 3, 3, IVORY), (-4, 2, 2, BRASS), (-2, 5, 2, GREEN),
                                         (-1, -2, 2, GREEN), (5, 0, 2, GREEN))):
        height = 3 if i == 6 else 2
        parts.append(Box("Diced", (x, 10 + height / 2, z), quat("y", 24 * i), size=(w, height, w), paint=crumb(ramp, 3)))
    return parts


def hamper():
    parts = [
        *shell("Base", 22, 16, 0, 2, COPPER),
        *shell("Crate", 23, 17, 2, 7, RED, front=enamel(RED)),
        *shell("Lip", 24, 18, 7, 8, BRASS),
        *sh.slab("Cloth", sh.rounded(22, 16), 8, 9, checker()),
        part("Divider", (1, 10.5, 0), (1, 3, 14), COPPER),
        part("Latch", (0, 5, 9), (5, 4, 1), BRASS),
        part("Stud", (0, 5, 10), (2, 2, 1), STEEL),
        *sh.slab("Loaf", sh.rounded(10, 12), 9, 12, crumb(COPPER, 3), centre=(-5, 0)),
        *sh.slab("Crust", sh.rounded(8, 10), 12, 14, crumb(BRASS, 3, IVORY), centre=(-5, 0)),
    ]
    for z in (-2, 2):
        parts.append(Box("Slash", (-5, 14.5, z), quat("y", 18), size=(6, 1, 1), paint=crumb(IVORY, 2)))
    for x, z, ramp, h in ((4, -4, GREEN, 3), (8, -4, IVORY, 4), (4, 0, COPPER, 3),
                          (8, 0, RED, 4), (4, 4, RED, 5), (8, 4, GREEN, 3)):
        parts.append(Box("Vegetable", (x, 9 + h / 2, z), size=(4, h, 4), paint=crumb(ramp, 3)))
    return parts


def gesture(sow, first):
    """A single level pass of the wheel or two short turns of a hand shaker."""
    if sow:
        poses = ((0, 0, 0, 0, 0), (6, 5, 6, -3, -8), (11, 3, 10, -6, -6), (18, -3, 10, -6, 4),
                 (25, -6, 6, -4, 9), (32, 0, 0, 0, 0))
        tracks = {
            "Measure": turn("y", (0, 0), (6, 0), (10, -72), (14, -144),
                            (18, -216), (22, -288), (26, -360), (32, -360)),
            "Lever": move((0, (0, 0, 0)), (5, (0, 1, -.6)), (26, (0, 1, -.6)), (32, (0, 0, 0))),
        }
    else:
        poses = ((0, 0, 0, 0, 0), (6, 2, 4, 3, 11), (11, 1, 8, -4, 58), (15, 1, 6, 1, 37),
                 (19, -1, 8, -4, 54), (24, -1, 4, 0, 17), (28, 0, 0, 0, 0))
        tracks = {"ShakerCap": turn("y", (0, 0), (6, 45), (19, 45), (24, 0), (28, 0))}
    shoulder, elbow, wrist, reach = [], [], [], []
    for t, side, push, height, tilt in poses:
        if first:
            upper = (-52 - height, 12 + side / 2, -29 + side)
            reach.append(anim._offset(t, (-38 + side, -30 + height, 63 + push)))
            bend = -42 + push / 2
        else:
            upper = (-21 - 2 * push - 2 * height, 2 + side * 2, -5 + side)
            bend = -35 - push - 2 * height
        shoulder.append(rotation(t, angles(*upper), "smooth"))
        elbow.append(rotation(t, quat("x", bend), "smooth"))
        wrist.append(rotation(t, angles(tilt - 10 if first else tilt, -8 if first else 1, side), "smooth"))
    tracks.update({"R-Arm": anim._track(position=reach, orientation=shoulder),
                   "R-Forearm": anim._track(orientation=elbow), "R-Hand": anim._track(orientation=wrist),
                   "R-Attachment": move((0, (0, 0, 5) if first else (2, -2, 2)))})
    return {"formatVersion": 1, "duration": poses[-1][0], "holdLastKeyframe": False, "nodeAnimations": tracks}


def implement(data, key, model, sow):
    action = "Sow" if sow else "DressCrop"
    base = "Characters/Animations/Infinite/Kinetic/Farm_" + action
    motion = {"FirstPerson": base + "_FPS.blockyanim", "ThirdPerson": base + ".blockyanim",
              "ThirdPersonMoving": base + ".blockyanim", "Looping": False, "BlendingDuration": .04}
    for view in ("ThirdPerson", "FirstPerson"):
        clip = gesture(sow, view == "FirstPerson")
        write_json(COMMON / motion[view], clip)
    check_motion(key, model, clip, (2, 5, 9, 13, 18, 22, 26, clip["duration"]))
    write_json(ROOT / f"Server/Item/Animations/{key}.json", {"Parent": "Item", "Animations": {action: motion}})
    data["PlayerAnimationsId"] = key
    seconds = clip["duration"] / 60
    data["Interactions"] = {
        "Secondary": {
            "RequireNewClick": True, "ClickQueuingTimeout": 0, "Cooldown": {"Cooldown": seconds},
            "Interactions": [{"Type": "KineticFarmUse", "Next": {
                "Type": "Simple", "RunTime": seconds,
                "Effects": {"ItemAnimationId": action, "ClearAnimationOnFinish": True},
            }}],
        },
    }


# Each has its own use. A quick roll heals, tart adds a produce buff, stew gives
# continuing regeneration and a packed lunch carries both at the higher tier.
def bottle(ramp, label):
    """A corked flask with the drink visible above and below its wrap."""
    pieces = [*disk("Foot", 10, 0, 2, STEEL, 1),
              *disk("Drink", 14, 2, 12, ramp, 1, top=crumb(ramp, 3)),
              *disk("Label", 16, 5, 9, label, 3, top=crumb(label, 2)),
              *disk("Shoulder", 12, 12, 14, ramp, 2),
              *disk("Neck", 7, 14, 18, STEEL, 3),
              *disk("Lip", 10, 18, 20, STEEL, 4),
              *disk("Cork", 6, 20, 23, COPPER, 2)]
    pieces += [Box("Stamp", (0, 7, 8.5), size=(4, 4, 1), paint=b.metal(ramp, 0)),
               Box("Glint", (-2, 10, 7.5), size=(2, 2, 1), paint=b.metal(IVORY, 3))]
    return pieces


def chocolate():
    pieces = [Box("Base", (0, 2.5, 0), size=(14, 3, 23), paint=crumb(COPPER, -1))]
    for x in (-4, 3):
        for z in (-8, -1, 6):
            pieces.append(Box("Segment", (x + .5, 5, z), size=(6, 2, 6), paint=b.metal(COPPER, 0)))
    pieces += [Box("Wrapper", (0, 3.5, 7.5), size=(16, 7, 11), paint=b.metal(TEAL, 2)),
               Box("Foil", (0, 3.5, 1), size=(16, 7, 2), paint=b.metal(BRASS, 3)),
               Box("Label", (0, 7.5, 7), size=(8, 1, 6), paint=crumb(IVORY, 1))]
    return pieces


def candied(apple):
    parts = []
    centers = [(0, 0)] if apple else [(-5, 3), (5, 3), (0, -5)]
    w = 16 if apple else 9
    for i, (x, z) in enumerate(centers):
        core = [*disk("Base", w - 4, 0, 2, RED, 1),
                *disk("Fruit", w, 2, w - 3, RED, 2, top=crumb(RED, 3)),
                *disk("Icing", w - 2, w - 3, w, BRASS if apple else COPPER, 2 if apple else -1),
                Box("Stem", (0, w + 2, 0), size=(2, 4, 2), paint=crumb(COPPER, 0)),
                Box("Leaf", (2.5, w + 2, 0), quat("y", 15 + 45 * i), size=(5, 2, 4), paint=crumb(GREEN, 2))]
        parts.append(Node("Fruit", (x, 0, z), children=core))
    return parts


def iced():
    parts = roll(True)
    for x in (-7, -3, 2, 6):
        parts.append(Box("Sugar", (x, 11.5, 0), quat("y", -22), size=(2, 1, 10), paint=crumb(IVORY, 3)))
    return parts


def ember(hot):
    pieces = [*disk("Ash", 17, 0, 2, GRAPHITE), *disk("Batter", 20, 2, 7, COPPER, 1),
              *disk("Crust", 18, 7, 9, GRAPHITE, 2, top=crumb(GRAPHITE, 1, COPPER))]
    if hot:
        pieces += disk("Flow", 16, 9, 11, RED, 3, top=crumb(RED, 3, BRASS))
        for x, z in ((-3, -3), (3, -3), (0, 3)):
            pieces.append(Box("Spark", (x, 12.5, z), size=(4, 3, 4), paint=b.metal(BRASS, 3)))
    return pieces


def pulp():
    pieces = sh.slab("Pulp", sh.rounded(17, 13, (2, 1)), 0, 4, crumb(IVORY, 1, GREEN))
    pieces += sh.slab("Foam", sh.rounded(13, 10, (2, 1)), 4, 7, crumb(IVORY, 2, COPPER))
    for i, (x, z) in enumerate(((-4, 1), (0, -2), (3, 2))):
        pieces.append(Box("Fibre", (x, 7.5, z), quat("y", i * 47), size=(5, 1, 1), paint=weave(COPPER)))
    return pieces


def sponge(wet):
    shore = TEAL if wet else BRASS
    parts = sh.slab("Pad", sh.rounded(18, 13, (2, 1)), 0, 4, crumb(shore, 2, IVORY))
    parts += sh.slab("Scrub", sh.rounded(18, 13, (2, 1)), 4, 6, weave(GREEN))
    parts += sh.slab("Suds", sh.rounded(18, 13, (2, 1)), 6, 8, crumb(shore, 3, GREEN))
    if wet:
        parts += [Box("Drop", (x, 8.5, z), size=(3, 1, 2), paint=b.metal(TEAL, 3))
                  for x, z in ((-5, -3), (4, 3), (1, -1))]
    return parts


def sealing_wax():
    cake = sh.slab("Wax", sh.disc(16), 0, 5, crumb(BRASS, 2, IVORY))
    cake += sh.slab("Seal", sh.disc(13), 5, 6, b.plain(BRASS, 3))
    cake += [Box("Stamp", (x, 6.5, z), size=(3, 1, 3), paint=b.plain(COPPER, 3))
             for x, z in ((-2, 1), (2, 1), (0, -3))]
    return cake


def paper():
    return [Box("Page", (0, i + .5, 0), quat("y", 6 * i - 8), size=(18, 1, 14),
                paint=weave(IVORY)) for i in range(4)]


def nibs():
    return [Box("Nib", (x, y, z), quat("y", 13 + 29 * i), size=(6, 4, 5),
                paint=crumb(COPPER, i % 2 - 1, GRAPHITE))
            for i, (x, y, z) in enumerate(((-5, 2, 3), (5, 2, 3), (-4, 2, -4), (4, 2, -4), (0, 6, 0)))]


DRINKS = {"Honey_Bottle": "Food_Instant_Heal_T1", "Hot_Chocolate": "Food_Stamina_Restore_Medium",
          "Builders_Tea": "Kinetic_Builders_Tea"}


def drink(data, effect):
    data.update({
        "Quality": "Common", "ItemLevel": 1, "Categories": ["Items.Consumables"], "MaxStack": 10,
        "Consumable": True, "Tags": {"Type": ["Consumable"]},
        "Interactions": {"Secondary": "Root_Secondary_Consume_Potion"},
        "InteractionVars": {
            "Effect": {"Interactions": [{"Type": "ApplyEffect", "EffectId": effect}]},
            "ConsumedSFX": {"Interactions": [{"Type": "Simple"}]},
        },
    })


MEALS = {
    "Honeyed_Apple": (2, "#F1AA42", ("FruitVeggie",)),
    "Glazed_Berries": (2, "#793E37", ("FruitVeggie",)),
    "Chocolate_Bar": (1, "#753F32", ()),
    "Sweet_Roll": (2, "#F9EBC3", ("HealthRegen",)),
    "Grain_Roll": (1, "#DCB17F", ()),
    "Orchard_Tart": (2, "#D57558", ("FruitVeggie",)),
    "Root_Stew": (2, "#CE9356", ("HealthRegen",)),
    "Harvest_Box": (3, "#EECB6A", ("HealthRegen", "FruitVeggie")),
}


def edible(data, tier, colour, bonuses):
    # Use the game's consumption and tier checks so stronger active food effects win.
    effects = [{"Type": "ApplyEffect", "EffectId": "Food_Instant_Heal_T1",
                "TooltipKey": "server.items.tooltips.instantHeal"}]
    effects.extend(f"{name}_TierCheck_T{tier}" for name in bonuses)
    crumbs = {"SystemId": "Food_Eat", "Color": colour, "TargetNodeName": "Mouth", "TargetEntityPart": "Entity"}
    data.update({
        "Quality": ("Common", "Uncommon", "Rare")[tier - 1], "ItemLevel": 1 + 5 * (tier - 1),
        "ResourceTypes": [{"Id": "Foods"}], "Consumable": True, "Utility": {"Compatible": True},
        "Tags": {"Type": ["Food"]}, "InteractionConfig": {"Priorities": {"Secondary": 1}},
        "Interactions": {"Secondary": f"Root_Secondary_Consume_Food_T{tier}"},
        "InteractionVars": {
            "Consume_Charge": {"Interactions": [{"Parent": "Consume_Charge_Food_T1_Inner",
                                                  "Effects": {"ItemAnimationId": "Consume", "Particles": [crumbs]}}]},
            "Effect": {"Interactions": effects},
        },
    })


def save(name, pieces, yaw, pitch):
    key = "Kinetic_" + name
    tool = name in ("Seed_Wheel", "Field_Dressing", "Tree_Dressing")
    category = "Infinite.Tools" if tool else "Items.Foods" if name in MEALS else "Infinite.Materials"
    model = (Model([Node("R-Attachment", children=[Node("Origin_Item", (0, -3, 0), children=pieces)])],
                   fmt="character") if tool else Model(pieces))
    identify(model)
    model.pack()
    b.write_report(key, model, PALETTE)
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(model, yaw=yaw, pitch=pitch, margin=.045), COMMON / icon)
    path = "Items/Infinite/Kinetic/Provisions/" + name
    b.write_small_json(COMMON / (path + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / (path + ".png"))
    metal = name in ("Raw_Zinc", "Zinc_Grit", "Zinc_Bar", "Brass_Billet", "Plate_Brass", "Brass_Ferrule")
    data = {
        "TranslationProperties": {v: f"kinetic.items.{key}.{v.lower()}" for v in ("Name", "Description")},
        "Icon": icon, "Categories": [category],
        "IconProperties": {"Scale": .7 if tool else 1, "Rotation": [22.5, 45, 22.5], "Translation": [0, -4]},
        "Model": path + ".blockymodel", "Texture": path + ".png", "PlayerAnimationsId": "Item",
        "MaxStack": 1 if name == "Seed_Wheel" else 64 if metal or tool else 25,
        "DropOnDeath": True, "ItemEntity": {"ParticleSystemId": None},
    }
    if tool:
        implement(data, key, model, name == "Seed_Wheel")
    elif name in DRINKS:
        drink(data, DRINKS[name])
    elif name in MEALS:
        edible(data, *MEALS[name])
    else:
        data["Tags"] = {"Type": ["Ingredient"]}
    if name in ("Plate_Brass", "Sealing_Wax"):
        data["Interactions"] = {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "KineticWorkshopUse"}]}}
    if name == "Tree_Dressing":
        data["Recipe"] = {
            "Input": [{"ItemId": "Kinetic_Field_Dressing", "Quantity": 1}, {"ItemId": "Ingredient_Life_Essence", "Quantity": 2}],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    if name == "Sealing_Wax":
        data["Recipe"] = {
            "Input": [{"ItemId": "Kinetic_Honey_Block", "Quantity": 1}, {"ItemId": "Ingredient_Fibre", "Quantity": 1}],
            "OutputQuantity": 4,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    if metal:
        data["ItemSoundSetId"] = "ISS_Items_Ingots"
    write_json(ROOT / "Server/Item/Items/Infinite/Provisions" / (key + ".json"), data)


def build_farm_provisions():
    seed = b._made[0]
    try:
        for index, (name, factory, yaw, pitch) in enumerate((
            ("Zinc_Grit", grit, -24, 35),
            ("Zinc_Bar", lambda: bar(False), -31, 31),
            ("Brass_Billet", lambda: bar(True), -31, 31),
            ("Plate_Brass", sheet, -27, 40),
            ("Brass_Ferrule", ferrule, -22, 37),
            ("Seed_Meal", meal, -25, 18),
            ("Field_Dressing", shaker, -29, 24),
            ("Seed_Wheel", wheel, -57, 19),
            ("Grain_Mix", grain, -28, 37),
            ("Raw_Roll", lambda: roll(False), -30, 41),
            ("Grain_Roll", lambda: roll(True), -30, 41),
            ("Filled_Tart", lambda: tart(False), -24, 42),
            ("Orchard_Tart", lambda: tart(True), -24, 42),
            ("Root_Stew", stew, -16, 32),
            ("Harvest_Box", hamper, -30, 36),
            ("Spiral_Nibs", nibs, -24, 39),
            ("Chocolate_Bar", chocolate, -43, 48),
            ("Honeyed_Apple", lambda: candied(True), -27, 27),
            ("Glazed_Berries", lambda: candied(False), -23, 38),
            ("Sweet_Roll", iced, -25, 46),
            ("Ember_Base", lambda: ember(False), -32, 34),
            ("Ember_Cake", lambda: ember(True), -32, 34),
            ("Honey_Bottle", lambda: bottle(BRASS, IVORY), -23, 20),
            ("Hot_Chocolate", lambda: bottle(COPPER, TEAL), -23, 20),
            ("Builders_Tea", lambda: bottle(GREEN, IVORY), -23, 20),
            ("Paper_Pulp", pulp, -27, 34),
            ("Basin_Sponge", lambda: sponge(False), -32, 34),
            ("Soaked_Sponge", lambda: sponge(True), -32, 34),
            ("Paper", paper, -26, 42),
            ("Sealing_Wax", sealing_wax, -25, 39),
            ("Tree_Dressing", nursery, -26, 23),
        )):
            b._made[0] = 151400 + index * 250
            save(name, factory(), yaw, pitch)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_farm_provisions()
