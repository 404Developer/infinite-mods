"""Build the six Kinetic signal controls with python tools/art/controls.py."""

import json

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, CABLE_RED, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL


BASE = "Blocks/Infinite/Kinetic/Controls"
COMMON = b.KINETIC / "Common"
OUT = COMMON / BASE
ITEMS = b.KINETIC / "Server/Item/Items/Infinite"
RAMPS = px.KINETIC + (CABLE_RED,)
LEVER = "Analog_Lever"


@b.painter
def arrow(face, w, h, seed, on):
    """The top of the plate has its +Z edge at the bottom of the texture."""
    img = px.fill(w, h, COBALT, 1)
    px.inset(img, COBALT, 0, 0, w - 1, h - 1)
    for y, half in enumerate((2, 2, 2, 5, 4, 3, 2, 1)):
        px.rect(img, CABLE_RED if on else IVORY, 5 if on else 2, 6 - half, y, 5 + half, y)
    return img


@b.painter
def terminal(face, w, h, seed, on):
    img = px.fill(w, h, GRAPHITE, 1)
    px.rect(img, CABLE_RED if on else COPPER, 4 if on else 1, 1, 0, w - 2, h - 1)
    return img


@b.painter
def reset(face, w, h, seed):
    """A contrasting pair of crosses marks the two reset terminals."""
    img = px.fill(w, h, TEAL, 0)
    for t in range(1, 7):
        for x in (t, 7 - t):
            px.put(img, IVORY, 3, x, t)
            if t not in (3, 4):
                px.put(img, IVORY, 1, x, t + (1 if t < 4 else -1))
    return img


def foot(width, cut=(2, 1)):
    """A thin brass skirt under a riveted cobalt top."""
    trim = sh.rounded(width, 28, cut)
    lid = sh.rounded(width - 2, 26, cut)
    rivets = [(x * (width // 2 - 4), z * 10) for x, z in b.CORNERS]
    top = b.enamel_top(COBALT, b.Outline(lid), rivets=rivets)
    return [
        *sh.slab("Sole", trim, 0, 2, b.metal(STEEL, 1)),
        *sh.slab("Skirt", trim, 2, 3, b.metal(BRASS)),
        *sh.slab("Enamel", lid, 3, 5, {**b.metal(COBALT), "top": top}),
    ]


def contact(index, reach, active):
    return Node(f"Port_{index}", rot=quat("y", index * 90), children=[
        Box(f"Pin_{index}", (0, 1, (reach + 16) / 2), size=(6, 2, 16 - reach), shading="fullbright",
            paint={"top": terminal(active), "*": b.solid(GRAPHITE, 2)}),
    ])


def light(on):
    return b.shell(CABLE_RED, 4) if on else b.shell(GRAPHITE, 1)


def channel(width, on, cut=(2, 1)):
    return [
        *foot(width, cut), contact(2, 14, False), contact(0, 14, on),
        Box("Inlet", (0, 4, -13.5), size=(6, 2, 1), paint=b.metal(COPPER)),
        Box("Outlet", (0, 4.5, 13.5), size=(12, 3, 1), paint=b.metal(BRASS)),
        Box("Lamp", (0, 4.5, 14.5), size=(10, 3, 1), paint=light(on), shading="fullbright"),
        Box("Arrow", (0, 5.5, 8), size=(12, 1, 8), shading="fullbright",
            paint={"top": arrow(on), "*": b.solid(COBALT, 0)}),
    ]


@b.painter
def strength(face, w, h, seed, level):
    """Fifteen illuminated divisions in three banks of five."""
    img = px.fill(w, h, GRAPHITE, 0)
    for i in range(15):
        x = 1 + i + i // 5
        px.rect(img, CABLE_RED if i < level else GRAPHITE, 5 if i < level else 3, x, 1, x, 2)
    return img


def analog(level):
    parts = foot(28)
    for side in range(4):
        parts.append(contact(side, 14, level > 0))
        parts.append(Node(f"Socket_{side}", rot=quat("y", 90 * side), children=[
            Box(f"Window_{side}", (0, 4, 13.5), size=(8, 2, 1), paint=light(level > 0), shading="fullbright")]))
    for sign in (-1, 1):
        parts.extend([
            Box(f"Rail_{sign}", (0, 6, sign * 9), size=(21, 2, 6), paint=b.metal(BRASS)),
            Box(f"Scale_{sign}", (0, 7.5, sign * 9), size=(19, 1, 4), shading="fullbright",
                paint={"top": strength(level), "*": b.solid(GRAPHITE, 1)}),
            Box(f"Bearing_{sign}", (0, 8, sign * 4), size=(8, 6, 3), paint=b.metal(COBALT)),
            Box(f"Boss_{sign}", (0, 9, sign * 6), size=(5, 4, 1), paint=b.metal(BRASS)),
        ])
    # Bake the selected angle into a child. The animation settles on this same pose.
    handle = Node("Handle", rot=quat("z", 45 - 6 * level), children=[
        Box("Axle", size=(5, 5, 5), paint=b.metal(BRASS)),
        Box("Stem", (0, 6.5, 0), size=(3, 8, 3), paint=b.metal(STEEL)),
        Box("Ferrule", (0, 11, 0), size=(4, 1, 4), paint=b.metal(BRASS)),
        Box("Grip", (0, 14, 0), size=(5, 5, 8), paint=b.metal(RED)),
        *[Box(f"End_{sign}", (0, 14, sign * 4.5), size=(5, 5, 1), paint=b.metal(BRASS))
          for sign in (-1, 1)],
    ])
    parts.append(Node("Pivot", (0, 9, 0), children=[handle]))
    return parts


def repeater(on):
    """Two upright relay coils separated by a low brass bridge."""
    parts = channel(22, on)
    parts.append(Box("Bridge", (0, 6, -4), size=(2, 2, 5), paint=b.metal(BRASS)))
    for i, x in enumerate((-5, 5)):
        parts += sh.slab(f"Collar_{i}", sh.rounded(8, 10), 5, 7, b.metal(BRASS), centre=(x, -4))
        parts.append(Box(f"Coil_{i}", (x, 9, -4), size=(6, 4, 6), paint=b.metal(COPPER)))
        parts += sh.slab(f"Cap_{i}", sh.rounded(8, 8, (1,)), 11, 13, b.metal(BRASS), centre=(x, -4))
        parts.append(Box(f"Glass_{i}", (x, 14, -4), size=(5, 2, 5), paint=light(on), shading="fullbright"))
    return parts


def extender(on):
    """A long horizontal winding clasped between two stepped brass collars."""
    parts = channel(26, on)
    for i, x in enumerate((-11.5, 11.5)):
        parts.append(Box(f"End_{i}", (x, 11, -4), size=(1, 6, 6), paint=b.metal(COBALT)))
    drum = []
    for i, x in enumerate((-9, 9)):
        drum += sh.slab(f"Collar_{i}", sh.disc(12), x - 2, x + 2, b.metal(BRASS))
    drum += sh.slab("Cylinder", sh.disc(8), -7, 7, b.metal(COPPER))
    for i, x in enumerate((-6, -3, 0, 3, 6)):
        drum += sh.slab(f"Turn_{i}", sh.ring(10, 8), x - 1, x + 1, b.metal(BRASS, 2))
    parts.append(sh.standing("Winding", (0, 11, -4), "+X", drum))
    parts.append(Box("Strip", (0, 16.5, -4), size=(14, 1, 3), paint=light(on), shading="fullbright"))
    return parts


@b.painter
def clock(face, w, h, seed, on):
    img = px.fill(w, h, COBALT, 1)
    for i in range(4):
        side = np.rot90(img, i)
        px.rect(side, IVORY, 2, 5, 0, 6, 1)
        px.rect(side, BRASS, 3, 1, 1, 2, 2)
    px.rect(img, BRASS, 4, 5, 2, 6, 6)
    px.rect(img, BRASS, 4, 5, 5, 9, 6)
    px.rect(img, CABLE_RED if on else STEEL, 5 if on else 3, 5, 5, 6, 6)
    return img


def timer(on):
    return [
        *channel(28, on, (6, 4, 3, 2, 1, 1)),
        *sh.slab("Case", sh.disc(16), 5, 8, b.metal(COBALT), centre=(0, -4)),
        *sh.slab("Bezel", sh.rounded(16, 16, (4, 2, 1, 1)), 8, 10, b.metal(BRASS), centre=(0, -4)),
        Box("Clock", (0, 10.5, -4), size=(12, 1, 12), shading="fullbright",
            paint={"top": clock(on), "*": b.solid(COBALT, 0)}),
    ]


def powered_latch(on):
    parts = channel(24, on)
    for side in (1, 3):
        parts += [contact(side, 12, False), Node(f"Reset_{side}", rot=quat("y", 90 * side), children=[
            Box(f"Key_{side}", (0, 5, 10), size=(10, 4, 10), paint=b.metal(BRASS)),
            Box(f"Cross_{side}", (0, 7.5, 10), size=(8, 1, 8), shading="fullbright",
                paint={"top": reset(), "*": b.solid(TEAL, 0)}),
        ])]
    parts += [
        Box("Guide", (0, 6, -4), size=(10, 2, 16), paint=b.metal(STEEL)),
        Box("Bed", (0, 7.5, -4), size=(8, 1, 14), paint=b.shell(GRAPHITE, 1)),
        Node("Slide", (0, 10, -1 if on else -7), children=[
            Box("Bolt", size=(8, 4, 8), paint=b.metal(BRASS)),
            Box("Button", (0, 2.5, 0), size=(6, 1, 5), paint=light(on), shading="fullbright"),
        ]),
    ]
    return parts


def toggle_latch(on):
    parts = channel(24, on, (4, 2, 1, 1))
    for i, z in enumerate((-9, 1)):
        parts += [Box(f"Pillar_{i}", (0, 8.5, z), size=(6, 7, 2), paint=b.metal(BRASS)),
                  Box(f"Hub_{i}", (0, 11, z), size=(4, 4, 3), paint=b.metal(STEEL))]
    parts.append(Box("Axle", (0, 11, -4), size=(2, 2, 7), paint=b.metal(STEEL)))
    rocker = Node("Rocker", rot=quat("z", 20 if on else -20), children=[
        Box("Beam", size=(20, 3, 6), paint=b.metal(BRASS)),
        Box("Left", (-6.5, 2.5, 0), size=(7, 2, 6), paint=b.metal(IVORY)),
        Box("Right", (6.5, 2.5, 0), size=(7, 2, 6), paint=light(on), shading="fullbright"),
    ])
    parts.append(Node("Pivot", (0, 11, -4), children=[rocker]))
    return parts


# Floor width, height of the central mechanism, extra materials beyond the plate and crystal.
CONTROLS = {
    LEVER: (analog, 28, 26, [("Kinetic_Shaft", 1)]),
    "Pulse_Repeater": (repeater, 22, 15, [("Ingredient_Bar_Copper", 2)]),
    "Pulse_Extender": (extender, 26, 17, [("Ingredient_Bar_Copper", 3)]),
    "Timer": (timer, 28, 11, [("Kinetic_Cogwheel", 1), ("Ingredient_Bar_Gold", 1)]),
    "Powered_Latch": (powered_latch, 24, 13, [("Ingredient_Bar_Iron", 2)]),
    "Toggle_Latch": (toggle_latch, 24, 18, [("Ingredient_Bar_Iron", 1), ("Kinetic_Shaft", 1)]),
}


def control(name, level):
    seed = b._made[0]
    try:
        # Keep the finish and the rivets identical as the mechanism changes state.
        b._made[0] = 17000 + 100 * list(CONTROLS).index(name)
        return Model(CONTROLS[name][0](level))
    finally:
        b._made[0] = seed


def motion(name, on):
    """One short throw ending on the pose in the model. The analog handle seats one notch."""
    fractions = ((0, 1), (2, .45), (4, .06), (5, 0))
    if name == "Powered_Latch":
        reach = -6 if on else 6
        keys = [anim._offset(t, (0, 0, reach * f)) for t, f in fractions]
        tracks = {"Slide": anim._track(position=keys)}
        poses = [{"Slide": (0, 0, d)} for d in np.linspace(reach, 0, 7)]
    else:
        angle = (6 if name == LEVER else -40) * (1 if on else -1)
        keys = [{"time": t, "delta": dict(zip("xyzw", quat("z", angle * f))), "interpolationType": "linear"}
                for t, f in fractions]
        tracks = {"Pivot": anim._track(orientation=keys)}
        poses = [{"Pivot": quat("z", a)} for a in np.linspace(angle, 0, 7)]
    return {"formatVersion": 1, "duration": 5, "holdLastKeyframe": True, "nodeAnimations": tracks}, poses


def looks(name):
    states = {}
    for level in range(16 if name == LEVER else 2):
        model = control(name, level)
        model.pack()
        state = f"Level_{level}" if name == LEVER else "On"
        label = f"{name}_{state}" if level else name
        model_path = f"{BASE}/{label}.blockymodel"
        if not level:
            idle = model
        if level and idle.to_json() == model.to_json():
            model_path = f"{BASE}/{name}.blockymodel"
        else:
            b.write_small_json(COMMON / model_path, model.to_json())
        look = {"CustomModel": model_path,
                "CustomModelTexture": [{"Texture": f"{BASE}/{label}.png", "Weight": 1}]}
        poses = []
        if name == LEVER or name.endswith("_Latch"):
            path = f"{BASE}/{name}_{'Engage' if level else 'Release'}.blockyanim"
            animation, poses = motion(name, bool(level))
            if level < 2:
                write_json(COMMON / path, animation)
            look.update(CustomModelAnimation=path, Looping=False)
        b.write_report(label, model, RAMPS, poses)
        save_png(model.texture, OUT / f"{label}.png")
        states[state if level else "default"] = look
    return idle, states


def bounds(name, width, height):
    half = width // 2
    boxes = [((-half, 0, -14), (half, 6, 14)), ((-3, 0, -16), (3, 2, 16))]
    if name == LEVER:
        boxes.extend([((-16, 0, -3), (16, 2, 3)), ((-11, 6, -12), (11, 8, 12)),
                      ((-14, 8, -5), (14, height, 5))])
    else:
        boxes.append(((-half + 1, 6, -12), (half - 1, height, 4)))
    if name == "Powered_Latch":
        boxes.append(((-16, 0, -5), (16, 8, 5)))
    return hitbox_json(boxes)


def build_signal_controls():
    for name, (_, width, height, extra) in CONTROLS.items():
        key = f"Kinetic_{name}"
        idle, states = looks(name)
        icon = f"Icons/ItemsGenerated/{key}.png"
        save_png(b.render_icon(idle, yaw=-24, pitch=43), COMMON / icon)
        # Tilt the finished plate toward the player. The held copy has no active animation.
        idle.nodes = [Node("Carried", (0, 9, 0), rot=quat("x", 24), children=idle.nodes)]
        b.write_report(key + "_Held", idle, RAMPS)
        write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", bounds(name, width, height))
        item = json.loads((ITEMS / "Kinetic_Chute.json").read_text(encoding="utf-8"))
        item["TranslationProperties"] = {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")}
        item.update(Icon=icon, **b.held_item(b.KINETIC, key, idle))
        recipe = [("Kinetic_Plate_Bronze", 1), ("Ingredient_Crystal_Red", 1), *extra]
        item["Recipe"].update(OutputQuantity=1, Input=[{"ItemId": k, "Quantity": n} for k, n in recipe])
        block = item["BlockType"]
        block.pop("Supporting", None)
        block.pop("InteractionHint", None)
        block.pop("Interactions", None)
        block.update(states.pop("default"), VariantRotation="DoublePipe" if name == LEVER else "NESW",
                     HitboxType=key, ParticleColor="#123D8F",
                     BlockEntity={"Components": {"KineticControl": {}}}, State={"Definitions": states})
        if name in ("Pulse_Repeater", "Pulse_Extender"):
            block["BlockEntity"]["Components"]["KineticControl"] = {"Setting": 2, "Queue": False}
        if name.endswith("_Latch"):
            block.update(InteractionHint="kinetic.interactionHints.latch",
                         Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticLatch"}]}})
        else:
            block.update(InteractionHint="kinetic.interactionHints.control",
                         Interactions={"Use": {"RequireNewClick": True,
                                               "Interactions": [{"Type": "OpenCustomUI",
                                                                 "Page": {"Id": "KineticControlSettings"}}]}})
        write_json(ITEMS / f"{key}.json", item)


if __name__ == "__main__":
    build_signal_controls()
