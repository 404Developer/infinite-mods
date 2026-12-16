"""Deployable crystal plant couplings. Local origin is the linked cell centre.

The stationary mesh is the latched pose. Both clips start from an exact endpoint
so joining players see a seated connector even if they missed deployment.
"""

import numpy as np

import build as b
from infinite_art import anim, pixel as px
from infinite_art.model import Box, Model, Node, save_png, write_json
from infinite_art.pixel import COPPER, DEEP_TEAL, FRAME, PEARL, TEAL
from oil_processing import snapshot

FRAMES = 15
RETRACT_FRAMES = 21
REST = (0, 0, 0)
ROOT = "Circuitry_Reactor_Port_"
PATH = "Items/Infinite/Circuitry/CrystalPlant/"
RAMPS = (*px.CIRCUITRY, TEAL, COPPER)


@b.painter
def coupling(face, w, h, seed):
    """The inserted pipe hides the gasket. A thinner cable leaves its corners visible."""
    x, y = px.grid(w, h)
    u, v = np.minimum(x, w - 1 - x), np.minimum(y, h - 1 - y)
    bevel = np.minimum(np.minimum(u, v), u + v - 1)
    light = (y < h // 2).astype(int) + (x < w // 2)
    img = px.image(FRAME, light + 1)
    edge = (bevel == 1) | ((bevel == 0) & (u + v > 3))
    img[edge] = px.image(TEAL, 1 + light)[edge]
    img[(u == 1) & (v == 1), :3] = PEARL(4)
    img[bevel == 2, :3] = FRAME(0)
    img[bevel == 3, :3] = DEEP_TEAL(3)
    img[bevel >= 4, :3] = FRAME(0)
    img[(u >= w // 2 - 1) & (v == 3), :3] = COPPER(4)
    return img


def flange(face):
    return {**b.metal(FRAME), face: coupling()}


def horizontal(bench):
    """The guide rises from a slot, then pushes a copper piston towards local -Z."""
    parts = [
        Box("Boot", (0, -7.4, -9.65), size=(7.88, 2.2, 5), paint=b.metal(DEEP_TEAL)),
        Box("Column", (0, -4.15, -9.5), size=(5.84, 4.8, 4), paint=b.metal(COPPER)),
        Node("Lift", children=[
            Box("Cheek", (0, -.4, -9.85), size=(7.8, 7, 5), paint=b.metal(PEARL)),
            Box("Latch", (0, 3.6, -9.85), size=(5, 1, 4), paint=b.metal(DEEP_TEAL)),
            Node("Reach", children=[
                Box("Plunger", (0, 0, -11.95), size=(6.2, 6, 4), paint=b.metal(DEEP_TEAL)),
                Box("Ferrule", (0, 0, -13.5), size=(9, 9, 1), paint=b.metal(COPPER)),
                Box("Union", (0, 0, -15), size=(10, 10, 2), paint=flange("back")),
            ]),
        ]),
    ]
    # The bench's floor is one unit higher. Feed the plunger through the
    # guide before locking the face at the exact block boundary.
    travel = 6.35 if bench else 7
    moves = {
        "Boot": [(1, 4, (0, -1.82, 0), REST)],
        "Column": [(1, 7, (0, -4.6, 0), REST)],
        "Lift": [(2, 9, (0, -travel, 0), REST)],
        "Reach": [(7, 14, (0, 0, 3.4), REST)],
    }
    return Model(parts), moves, {"Boot": 1, "Column": 2, "Cheek": 3, "Latch": 3}


def upper(centre):
    """At the rod, two telescoping arms meet under a short vertical piston."""
    parts = []
    moves = {}
    shown = {}
    if centre:
        for suffix, s in (("L", -1), ("R", 1)):
            for name, x, size, paint, shift in (
                    ("Guide", 21.75, (9, 3.8, 3.8), PEARL, 0),
                    ("Inner", 13.75, (9, 3, 3), DEEP_TEAL, 7.4),
                    ("Shaft", 6.75, (9, 2, 2), COPPER, 14.8),
                    ("Cradle", 1.9, (3.8, 4, 6), FRAME, 14.8)):
                key = name + suffix
                parts.append(Box(key, (x * s, 11.8, 0), size=size, paint=b.metal(paint)))
                shown[key] = 1
                if shift:
                    moves[key] = [(1, 9, (s * shift, 0, 0), REST)]
        start = 9
    else:
        # The outer eight rest on the raised rim and the same shoe fits
        # the single reclaimer's lid.
        parts.append(Box("Cradle", (0, 11.8, 0), size=(5.8, 4, 5.8), paint=b.metal(DEEP_TEAL)))
        shown["Cradle"] = 1
        moves["Cradle"] = [(1, 7, (0, .8, 0), REST)]
        start = 2
    parts.append(Node("Head", children=[
        Box("Ferrule", (0, 13.5, 0), size=(9, 1, 9), paint=b.metal(COPPER)),
        Box("Union", (0, 15, 0), size=(10, 2, 10), paint=flange("top")),
    ]))
    moves["Head"] = [(start, 14, (0, -2.75, 0), REST)]
    return Model(parts), moves, {"Ferrule": start, "Union": start, **shown}


def lower():
    # Only a sliver of this gasket projects below the machines' recessed bellies.
    return (Model([Box("Union", (0, -15, 0), size=(10.16, 2, 10.16), paint=flange("bottom"))]),
            {"Union": [(1, 14, (0, 1.8, 0), REST)]}, {"Union": 1})


def retract(kind, model):
    """Unseat immediately, then telescope into the housing before hiding the parts.

    Reversing the ease-out on deployment leaves the flange nearly still until
    the last few frames. Keep each moving face visible through its return stroke.
    """
    hide, sleeves = {}, {}
    if kind in ("Side", "Bench"):
        # Slide clear of the cable first. Nest the sleeves below the deck,
        # inside even the cut-away corner of the outermost cells.
        drop = 10.21 if kind == "Bench" else 11.27
        moves = {
            "Reach": [(0, 8, REST, (0, 0, 3.47)),
                      (8, 16, (0, 0, 3.47), (0, 0, 5.58), "line")],
            "Lift": [(2, 12, REST, (0, -drop * .735, 0), "line"),
                     (12, 18, (0, -drop * .735, 0), (0, -drop, 0))],
        }
        # Each shoe lands just off the adjacent face to avoid coplanar seams.
        for part, start, offset, scale in (
                ("Boot", 10, (0, -2.525, 2.935), (.74, 1, .39)),
                ("Column", 7, (0, -6.66, 2.78), (.88, 1, .61)),
                ("Cheek", 9, (0, 0, 3.345), (.7, .59, .35)),
                ("Latch", 9, (0, -1.3, 3.26), (1, 1, .39)),
                ("Union", 9, (0, 0, 2.58), (.56, .48, 1)),
                ("Ferrule", 9, (0, 0, 1.225), (.52, .49, 1))):
            moves[part] = [(start, 17, REST, offset)]
            sleeves[part] = 9, 17, scale
        sleeves["Plunger"] = 8, 16, (.67, .85, .48)
    elif kind == "Bottom":
        # Only the first unit of travel is exposed below the recessed base.
        moves = {"Union": [(0, 12, REST, (0, 1.8, 0), "line")]}
        hide["Union"] = 14
    else:
        centre = kind == "Cap"
        end = 7 if centre else 14
        moves = {"Head": [(0, end, REST, (0, -3.45, 0))]}
        for part in ("Union", "Ferrule"):
            sleeves[part] = end - 4, end, (.54, 1, .54)
            hide[part] = end + 1
        if centre:
            # The two shoes meet under the top seal. Only split them once
            # it has seated, then retract each rail into its stationary tab.
            for suffix, s in (("L", -1), ("R", 1)):
                for part, shift in (("Cradle", 19.24), ("Shaft", 14.9), ("Inner", 7.85)):
                    moves[part + suffix] = [(end + 1, 16, REST, (s * shift, 0, 0))]
                    hide[part + suffix] = 17
                moves["Guide" + suffix] = [(16, 18, REST, (s * 4.239, 0, 0), "line")]
                sleeves["Guide" + suffix] = 16, 18, (.058, 1, 1)
        else:
            sleeves["Cradle"] = 14, 18, (1, .25, 1)

    shown = {p.name: [(0, True), (hide.get(p.name, 19), False)] for p, _, _ in model._boxes()}
    clip = anim.unfolding(moves, shown, RETRACT_FRAMES)
    tracks = clip["nodeAnimations"]
    for name, (start, end, scale) in sleeves.items():
        tracks[name]["shapeStretch"] = [
            {"time": t, "delta": dict(zip("xyz", size)), "interpolationType": "linear"}
            for t, size in ((0, (1, 1, 1)), (start, (1, 1, 1)), (end, scale))]
    for track in tracks.values():
        for channel in ("position", "shapeStretch"):
            keys = track[channel]
            if keys:
                keys.append(dict(keys[-1], time=RETRACT_FRAMES - 1))
    return clip


def clips(kind, model, moves, starts):
    shown = {p.name: [(0, False), (starts.get(p.name, 6), True)] for p, _, _ in model._boxes()}
    opened = anim.unfolding(moves, shown, FRAMES)
    return {"Extend": opened, "Retract": retract(kind, model)}


def bench_clearance():
    """Reserve the jaws' connection path even before a compatible line is attached."""
    yield (-5.08, 0, -5.08), (5.08, 1, 5.08)
    yield (-5, 29, -5), (5, 32, 5)
    for sign in (-1, 1):
        lo, hi = sorted((7.1 * sign, 12.4 * sign))
        tip, end = sorted((10.5 * sign, 16 * sign))
        yield (-4, 7.5, lo), (4, 20.2, hi)
        yield (lo, 7.5, -4), (hi, 20.2, 4)
        yield (-5, 11, tip), (5, 21, end)
        yield (tip, 11, -5), (end, 21, 5)


def variants():
    return {
        "Side": horizontal(False), "Bench": horizontal(True), "Top": upper(False),
        "Cap": upper(True), "Bottom": lower(),
    }


def check_housing(model, *, tier):
    """Every unused face has room for the coupling. No fixed sockets on the carried model."""
    cells = (-32, 0, 32) if tier else (0,)
    rim = 48 if tier else 16
    contacts = []
    for sign in (-1, 1):
        for x in cells:
            contacts.extend(((x, 16, sign * rim), (sign * rim, 16, x)))
            contacts.extend((x, 16 + sign * 16, z) for z in cells)
    points = np.array(contacts) + (0, 0, -32 if tier else 0)
    for part, rotation, centre in model._boxes():
        local = np.abs((points - centre) @ rotation)
        occupied = (local <= np.asarray(part.extent) / 2 + .001).all(axis=1)
        assert not occupied.any(), (part.name, "obstructed contact", points[occupied])


def port_pose(model, clip, t):
    """Include the sliding sleeves when checking an animated pose."""
    sample = snapshot(model, clip, t)
    for part, _, _ in sample._boxes():
        keys = clip["nodeAnimations"][part.name]["shapeStretch"]
        if keys:
            times = [k["time"] for k in keys]
            part.stretch = tuple(np.interp(t, times, [k["delta"][a] for k in keys]) for a in "xyz")
    return sample


def check_motion(kind, model, animations):
    def pose(sample):
        return {p.name: (*at.round(4), *p.extent) for p, _, at in sample._boxes()}

    # The entire 10-wide pipe union must sit against its receiving face.
    axis, sign = (2, -1) if kind in ("Side", "Bench") else (1, -1 if kind == "Bottom" else 1)
    target = np.zeros(3)
    target[axis] = 16 * sign
    plate = model.find("Union")
    half = np.asarray(plate.extent) / 2
    assert min(np.delete(half, axis)) >= 5
    assert np.allclose(np.asarray(plate.pos) + np.sign(target) * half, target)
    names = [p.name for p, _, _ in model._walk()]
    assert len(names) == len(set(names))
    for action, clip in animations.items():
        returning = action == "Retract"
        last = clip["duration"] - 1
        assert clip["holdLastKeyframe"] and set(clip["nodeAnimations"]) <= set(names)
        assert pose(port_pose(model, clip, 0 if returning else last)) == pose(model)
        assert not pose(port_pose(model, clip, last if returning else 0))
        if returning:
            for track in clip["nodeAnimations"].values():
                for keys in track.values():
                    if keys:
                        assert keys[0]["time"] == 0 and keys[-1]["time"] == last
        reach = []
        previous = set()
        for t in range(last + 1):
            sample = port_pose(model, clip, t)
            visible = pose(sample)
            if t:
                assert (visible.keys() <= previous if returning else previous <= visible.keys())
            previous = visible.keys()
            if "Union" in visible:
                reach.append(sign * visible["Union"][axis])
            flicker, gaps = sample.seams()
            assert not (flicker or gaps), (kind, action, t, flicker, gaps)
        assert (np.diff(reach) * (-1 if returning else 1) >= 0).all()
        if returning:
            assert reach[1] < reach[0] and reach[-1] < reach[0] - 1
            if kind in ("Side", "Bench"):
                deck = -7 if kind == "Bench" else -8
                final = port_pose(model, clip, len(reach) - 1)
                # The chamfered outer cells have only this much solid deck
                # between the bevel and the space reserved for a bottom port.
                for part, _, at in final._boxes():
                    half = np.asarray(part.extent) / 2
                    assert (at - half >= (-3, -14, -8)).all(), (kind, part.name)
                    assert (at + half <= (3, deck, -5.1)).all(), (kind, part.name)


def build_ports(root):
    """Write native models only. Their renderer uses twice the unit entity scale."""
    seed = b._made[0]
    try:
        b._made[0] = 78900
        for kind, (model, moves, starts) in variants().items():
            model.pack()
            name = ROOT + kind
            path = PATH + "Port_" + kind
            b.write_report(name, model, RAMPS)
            animations = clips(kind, model, moves, starts)
            check_motion(kind, model, animations)
            b.write_small_json(root / "Common" / (path + ".blockymodel"), model.to_json())
            save_png(model.texture, root / "Common" / (path + ".png"))
            sets = {}
            for action, clip in animations.items():
                filename = path + "_" + action + ".blockyanim"
                b.write_small_json(root / "Common" / filename, clip)
                sets[action] = {"Animations": [{"Animation": filename, "Looping": False,
                                                 "BlendingDuration": 0, "Speed": 1}]}
            extent = .42 if kind == "Cap" else .25
            write_json(root / "Server/Models/Infinite" / (name + ".json"), {
                "Model": path + ".blockymodel", "Texture": path + ".png", "EyeHeight": 0,
                "HitBox": {"Min": dict.fromkeys("XYZ", -extent), "Max": dict.fromkeys("XYZ", extent)},
                "AnimationSets": sets,
            })
    finally:
        b._made[0] = seed
