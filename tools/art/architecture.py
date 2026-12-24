"""Workshop fittings. Render all three lines with python tools/art/architecture.py."""

import numpy as np
import build as b
from infinite_art import anim, shapes as sh, pixel as px
from infinite_art.model import Box, Node, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import (SCARLET, CARBON, CERAMIC, HONEY, BRASS, COPPER, COBALT,
                                GRAPHITE, TEAL, STEEL, IVORY, EMERALD, FRAME, DEEP_TEAL, PEARL, AMBER)
from signal_indicators import DIGITS

IRON = "Ingredient_Bar_Iron"
COPPER_BAR = "Ingredient_Bar_Copper"
WIRE = "Signals_Wire"
BASE = (0, 0, 0)


def block(key, model, costs, qty=1, bounds=None, interact=None, states=None, turn="NESW", component=None, building=False, ramps=None):
    mod, name = key.split("_", 1)
    root = getattr(b, mod.upper())
    directory = f"Blocks/Infinite/{mod}/Fittings/"
    ramps = ramps or getattr(px, mod.upper())
    model.pack()
    b.write_report(key, model, ramps)
    out = root / "Common" / directory
    model.save(out / f"{name}.blockymodel", out / f"{name}.png")
    icon = "Icons/ItemsGenerated/" + key + ".png"
    preview = b.render_icon(model, yaw=-32, pitch=28)
    save_png(preview, root / "Common" / icon)
    if key == "Circuitry_Enamel_Casing":
        save_png(preview, root / "Common/Icons/ResourceTypes/Circuitry_Casing.png")
    kind = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        "CustomModel": directory + name + ".blockymodel",
        "CustomModelTexture": [{"Texture": directory + name + ".png", "Weight": 1}],
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#3A4046",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
    }
    if turn:
        kind["VariantRotation"] = turn
    if bounds:
        write_json(root / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
        kind["HitboxType"] = key
    if states:
        kind["State"] = {"Definitions": states}
    if interact:
        kind["InteractionHint"] = "signals.interactionHints." + interact
        kind["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Signals_Switch"}]}}
    if component:
        kind["BlockEntity"] = {"Components": {component: {}}}
    data = {
        **b.held_item(root, key, model, miniature=key.endswith("_Door")),
        "TranslationProperties": {k: f"{mod.lower()}.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Building" if building else "Infinite.Signals" if mod == "Signals" else "Infinite.Machines"], "Icon": icon,
        "PlayerAnimationsId": "Block", "BlockType": kind,
        "IconProperties": {"Scale": .59, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "Recipe": {"Input": [{"ItemId": k, "Quantity": qty} for k, qty in costs], "OutputQuantity": qty,
                   "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]},
    }
    if mod == "Circuitry" and key.endswith("_Casing"):
        data["ResourceTypes"] = [{"Id": "Circuitry_Casing"}]
    if key == "Circuitry_Steel_Block":
        data["Recipe"]["Input"] = [{"ResourceTypeId": "Circuitry_Steel_Bars", "Quantity": 9}]
    write_json(root / f"Server/Item/Items/Infinite/{key}.json", data)


def plate(name, size, lo, hi, material, tone=None):
    return sh.slab(name, sh.rounded(size, size, (2, 1)), lo, hi, b.metal(material, tone))


def shape(label, xyz, size, ramp, tone=None):
    return Box(label, xyz, size=size, paint=b.metal(ramp, tone))


def led(label, xyz, size, ramp, tone):
    return Box(label, xyz, size=size, paint=b.solid(ramp, tone), shading="fullbright")


@b.painter
def speaker(face, w, h, seed, note, on):
    x, y = px.grid(w, h)
    u, v = x - (w - 1) / 2, y - (h - 1) / 2
    radius = np.hypot(u, v)
    img = px.image(CARBON, np.where((x + y) % 2, 1, 2))
    img[(radius > 9) & (radius < 10.1), :3] = CERAMIC(2)
    img[(radius > 7.6) & (radius < 8.9), :3] = SCARLET(4 if on else 1)
    img[radius < 7.6, :3] = CARBON(0)
    for i, code in enumerate(f"{note + 1:02d}"):
        for j, line in enumerate(DIGITS[int(code)]):
            for k, mark in enumerate(line):
                if mark == "1":
                    img[h // 2 - 3 + j, w // 2 - 5 + i * 6 + k, :3] = SCARLET(5) if on else CERAMIC(4)
    for col in range(5):
        img[1:3, 2 + col * 4:5 + col * 4, :3] = SCARLET(4) if col <= note // 5 else CARBON(4)
    return img


def note_block(note, on):
    parts = plate("Foot", 28, 0, 2, CARBON)
    parts += plate("Shell", 30, 2, 18, CERAMIC)
    parts += plate("Bezel", 30, 18, 20, CARBON)
    parts += [Box("Dial", (0, 20.5, 0), size=(24, 1, 24), shading="fullbright",
                  paint={"top": speaker(note, on), "*": b.solid(CARBON, 3)})]
    for side in (-1, 1):
        parts.append(shape(f"Grill{side}", (0, 10, side * 15.2), (22, 12, 1), CARBON, 1))
        for i in range(-4, 5):
            height = [8, 6, 4, 6, 3][abs(i)]
            parts.append(led(f"Pulse{side}_{i}", (i * 2, 10, side * 15.8), (1, height, .8),
                             SCARLET if on else CARBON, 4))
    return Model(parts)


def notes():
    states = {}
    directory = "Blocks/Infinite/Signals/Fittings/"
    for on in (False, True):
        for n in range(25):
            b._made[0] = 30301
            model = note_block(n, on)
            model.pack()
            if n == 0 and not on:
                base = model
                continue
            assert model.to_json() == base.to_json()
            label = ("Lit" if on else "Pitch") + str(n)
            texture = directory + "Note_" + label + ".png"
            save_png(model.texture, b.SIGNALS / "Common" / texture)
            states[label] = {"CustomModelTexture": [{"Texture": texture, "Weight": 1}]}
            if on:
                states[label]["Light"] = {"Color": "#300"}
    block("Signals_Note_Block", base, [(IRON, 2), (COPPER_BAR, 1), (WIRE, 2)],
          bounds=[((-15, 0, -15), (15, 21, 15))], interact="tune", states=states, component="InfiniteSignalTimer")


def bell():
    b._made[0] = 30302
    parts = plate("Foot", 26, 0, 2, CARBON)
    parts += plate("Plinth", 24, 2, 5, CERAMIC)
    parts += plate("Button", 20, 5, 6, CARBON)
    for side in (-1, 1):
        parts.append(shape(f"Stand{side}", (side * 12, 16, 0), (3, 24, 6), CARBON))
        parts.append(led(f"Glow{side}", (side * 12, 23, 3), (2, 4, 1), SCARLET, 4))
    parts.append(shape("Bridge", (0, 27, 0), (26, 3, 5), CERAMIC))
    parts.append(shape("Mount", (0, 23.5, 0), (4, 5, 4), CARBON))
    gong = []
    for i, (size, low, high, tone) in enumerate(((8, 18, 21, 7), (12, 13, 18, 6), (14, 11, 13, 5),
                                                   (18, 9, 11, 7), (16, 8, 9, 4), (4, 6, 8, 2))):
        gong += plate(f"Ring{i}_", size, low, high, HONEY, tone)
    parts.append(Node("Hammer", children=gong))
    path = "Blocks/Infinite/Signals/Fittings/Bell.blockyanim"
    strike = anim.unfolding({"Hammer": [(0, 3, BASE, (0, 1.8, 0)), (3, 8, (0, 1.8, 0), BASE, "in"),
                                       (8, 11, BASE, (0, .7, 0)), (11, 16, (0, .7, 0), BASE, "in")]}, {}, 18)
    write_json(b.SIGNALS / "Common" / path, strike)
    block("Signals_Bell", Model(parts), [(IRON, 1), (COPPER_BAR, 3), (WIRE, 1)], interact="ring",
          bounds=[((-14, 0, -11), (14, 29, 11))], component="InfiniteSignalTimer",
          states={"Ring": {"CustomModelAnimation": path, "Looping": False, "Light": {"Color": "#530"}}})


@b.painter
def shutter(face, w, h, seed, shell, rim, stripe):
    x, y = px.grid(w, h)
    img = px.image(shell, np.where((x * 3 + y) % 9 < 3, 2, 3))
    line = x if w < h else y
    span = y if w < h else x
    middle = max(w, h) // 2
    img[(line == 0) | (line == min(w, h) - 1), :3] = rim(2)
    img[(span - 2) % 9 == 0, :3] = shell(1)
    img[abs(span - middle) <= 3, :3] = rim(1)
    img[(abs(span - middle) <= 2) & ((x + y) % 6 < 3), :3] = stripe(3)
    return img


def shutter_door(key):
    """Industrial roller shutters and the two telescoping signal gates."""
    b._made[0] = 30310
    if key == "Circuitry_Industrial_Door":
        from industrial_door import roller_door
        model, bounds, states = roller_door()
        block(key, model, [(IRON, 4), ("Circuitry_Servo_Motor", 1)], bounds=bounds,
              states=states, component="CircuitryLight")
        return

    mod, name = key.split("_", 1)
    floor = name == "Trapdoor"
    root = b.SIGNALS
    shell, rim, stripe = CERAMIC, CARBON, SCARLET
    h = 32
    parts, open_bounds = [], []
    paths = {}
    for sign in (-1, 1):
        post = (sign * 15, h / 2, 0) if not floor else (0, 29, sign * 15)
        dims = (2, h, 6) if not floor else (32, 5.8, 2)
        parts.append(shape(f"Rail{sign}", post, dims, rim))
        if floor:
            parts.append(led(f"Edge{sign}", (0, 31.59, 15 * sign), (12, .82, 1), stripe, 4))
            open_bounds.append(((-16, 26, sign * 14 - 2), (16, 32, sign * 14 + 2)))
        else:
            parts.append(led(f"Edge{sign}", (sign * 15, h * .6, 3), (1, 9, 1), stripe, 4))
            parts.append(led(f"Rear{sign}", (sign * 15, h * .6, -3), (1, 9, 1), stripe, 4))
            open_bounds.append(((sign * 14 - 2, 0, -3), (sign * 14 + 2, h, 3)))
        for i in range(4):
            d = sign * (1.94 + 3.53 * i)
            lane = (1.5 - i) * 1.16
            tag = f"Shutter{sign}_{i}"
            at = (0, 29 + lane, d) if floor else (d, h / 2, lane)
            size = (31.8, 1.1, 3.88) if floor else (3.88, h - .2, 1.1)
            parts.append(Box(tag, at, size=size, paint=shutter(shell, rim, stripe)))
            travel = sign * (14 - .071 * i - abs(d))
            paths[tag] = (0, 0, travel) if floor else (travel, 0, 0)
    state = {}
    directory = f"Blocks/Infinite/{mod}/Fittings/"
    collision = key + "_Open"
    write_json(root / f"Server/Item/Block/Hitboxes/Infinite/{collision}.json", hitbox_json(open_bounds))
    for action in ("Open", "Closed"):
        motion = {}
        for tag, end in paths.items():
            start, stop = (BASE, end) if action == "Open" else (end, BASE)
            motion[tag] = [(0, 18, start, stop)]
        path = directory + name + "_" + action + ".blockyanim"
        write_json(root / "Common" / path, anim.unfolding(motion, {}, 20))
        state[action] = {"CustomModelAnimation": path, "Looping": False}
    state["Open"]["HitboxType"] = collision
    state["Manual"] = state["Open"]
    box = ((-16, 26, -16), (16, 32, 16)) if floor else ((-16, 0, -3), (16, h, 3))
    block(key, Model(parts), [(IRON, 3), (WIRE, 2)], bounds=[box], states=state, interact="slide",
          component="InfiniteSignalTimer")


def build_fixtures():
    saved = b._made[0]
    try:
        notes()
        bell()
        shutter_door("Signals_Gate")
        shutter_door("Signals_Trapdoor")
    finally:
        b._made[0] = saved


# A casing is the stock for all the other shapes in a matching architectural set.
WORKSHOP = {
    "Riveted": (COBALT, GRAPHITE, BRASS, "Kinetic_Plate_Bronze"),
    "Verdigris": (TEAL, GRAPHITE, COPPER, "Kinetic_Plate_Copper"),
    "Steel": (STEEL, GRAPHITE, IVORY, "Kinetic_Plate_Iron"),
}
FACTORY = {
    "Enamel": (PEARL, FRAME, DEEP_TEAL, "Circuitry_Plastic"),
    "Graphite": (FRAME, DEEP_TEAL, EMERALD, "Circuitry_Carbon_Sheet"),
    "Hazard": (AMBER, FRAME, PEARL, "Circuitry_Ingot_Spring_Steel"),
}


@b.painter
def casing(face, w, h, seed, body, trim, band, pattern):
    x, y = px.grid(w, h)
    u, v = np.minimum(x, w - 1 - x), np.minimum(y, h - 1 - y)
    d = np.minimum(u, v)
    grain = px.tiles(x, y, seed, tw=4, th=2, p=.48)
    tone = body.key + grain + (face == "top") - (face == "bottom")
    img = px.image(body, tone - (y % 8 == 7))
    if pattern == "Hazard":
        img[((x + y) % 12 < 5) & (d > 3), :3] = trim.map(1 + grain[((x + y) % 12 < 5) & (d > 3)])
    if pattern == "Riveted":
        img[(v == 6) & (u > 6), :3] = body(1)
        img[(u == 6) & (v > 6), :3] = body(1)
    if pattern == "Graphite":
        img[(v == 6) & (u > 10), :3] = band(3)
    if pattern == "Enamel":
        img[(v == 5) & (u > 3) & (u < 9), :3] = trim(2)
    if pattern == "Lacquer":
        img[(v == 6) & (u >= 6), :3] = band(3)
        img[(v == 8) & (u == 6), :3] = band(2)
    if pattern == "Gilt":
        img[(d == 7) | ((d == 6) & (u == v)), :3] = band(1)
        img[(d == 8) & (u + v < 20), :3] = body(4)
    if pattern == "Porcelain":
        img[(v == 5) & (u > 6), :3] = trim(2)
        img[(d > 5) & (u + v == 14), :3] = band(3)
    if pattern == "Marine":
        img[(u == 6) & (v > 5), :3] = band(2)
        img[(u == 8) & (v > 5) & (v < 10), :3] = body(3)
    if pattern == "Violet":
        img[(u + v == 17) & (d >= 5), :3] = trim(3)
        img[(u + v == 15) & (d >= 5), :3] = band(3)
    if pattern == "Jade":
        img[(v == 6) & (u > 8), :3] = band(3)
        img[(u == 6) & (v > 8), :3] = trim(2)
    img[d <= 3, :3] = trim(1)
    img[(d == 2) & (u + v > 5), :3] = band(2)
    img[(d == 1) & (u + v > 5), :3] = band(3)
    img[(u <= 3) & (v <= 3), :3] = trim(2)
    img[(u == 2) & (v == 2), :3] = band(4)
    img[(d == 4) & ((x + y) % 5 != 0), :3] = body(1)
    return img


@b.painter
def clear_glass(face, w, h, seed, tint):
    x, y = px.grid(w, h)
    img = px.fill(w, h, tint, 3)
    img[..., 3] = 0
    if face in ("front", "back"):
        a = (x + y) if face == "front" else (w - x - 1 + y)
        img[(a == 7) | (a == 10) | (a == 11) | (a == w + 14) | (a == w + 15), 3] = 255
    return img


def profiles(pattern, body, trim, band):
    """Bounds use the walking surface of each tread, sill, handrail and lattice."""
    def tile(tag, pos, size):
        return Box(tag, pos, size=size, paint=casing(body, trim, band, pattern))

    def span(w, low, high, depth):
        return ((-w, low, -depth), (w, high, depth))

    def trace(tag, pos, size):
        return shape(tag, pos, size, band, 3)

    shell = tile("Housing", (0, 16, 0), (32, 32, 32))
    yield "Casing", [shell], None, None
    yield "Slab", [tile("Plinth", (0, 8, 0), (32, 16, 32))], [span(16, 0, 16, 16)], "NESW"
    steps, bounds = [], []
    for i in range(4):
        lo, hi = -16 + 8 * i, -8 + 8 * i
        top = 8 * (4 - i)
        steps.append(tile(f"Step{i}", (0, top / 2, lo + 4), (32, top, 8)))
        bounds.append(((-16, 0, lo), (16, top, hi)))
    yield "Stairs", steps, bounds, "NESW"

    parts = plate("Foot", 24, 0, 3, trim) + plate("Socket", 22, 3, 5, band)
    parts += plate("Column", 18, 5, 27, body) + plate("Collar", 22, 27, 29, band)
    parts += plate("Cap", 24, 29, 32, trim)
    for s in (-1, 1):
        parts += [shape(f"Rib{s}", (s * 9, 16, 0), (2, 20, 4), trim),
                  shape(f"Spine{s}", (0, 16, s * 9), (4, 20, 2), trim)]
    yield "Pillar", parts, [span(12, 0, 3, 12), span(10, 3, 29, 10), span(12, 29, 32, 12)], "Pipe"

    parts = [shape("Web", (0, 16, 0), (4, 22, 32), trim)]
    for s in (-1, 1):
        parts += [tile(f"Flange{s}", (0, 16 + s * 12.5, 0), (18, 3, 32)),
                  trace(f"Rib{s}", (s * 2, 16, 0), (2, 18, 6))]
    yield "Girder", parts, [span(9, 2, 5, 16), span(3, 5, 27, 16), span(9, 27, 30, 16)], "NESW"

    parts = []
    for side in (-1, 1):
        parts.append(tile(f"Sill{side}", (side * 14, 3, 0), (4, 6, 32)))
        parts.append(trace(f"Border{side}", (side * 11, 4, 0), (2, 2, 32)))
    for i in range(8):
        parts.append(shape(f"Slat{i}", (0, 3, -14 + i * 4), (20, 4, 3), body))
    yield "Walkway", parts, [span(16, 0, 5, 16)], "NESW"

    parts = [tile("TopRail", (0, 29, 0), (32, 6, 6)), trace("BottomRail", (0, 6, 0), (32, 3, 3)),
             shape("Cable", (0, 17, 0), (32, 2, 2), trim)]
    for side in (-1, 1):
        parts.append(shape(f"Post{side}", (side * 13, 14, 0), (4, 24, 5), trim))
        parts.append(trace(f"Shoe{side}", (side * 13, 1.5, 0), (6, 3, 8)))
    yield "Railing", parts, [span(16, 0, 32, 3)], "NESW"

    parts = [tile("Duct", (0, 16, -2), (32, 32, 28)), shape("Inset", (0, 16, 12.5), (27, 27, 1), trim)]
    for i in range(6):
        parts.append(shape(f"Fin{i}", (0, 6 + i * 4, 14.5), (24, 2, 3), body))
    for side in (-1, 1):
        parts.append(trace(f"Edge{side}", (side * 13, 16, 13.5), (2, 26, 1)))
    yield "Vent", parts, None, "NESW"

    for thin in (False, True):
        depth = 4 if thin else 12
        parts = []
        for s in (-1, 1):
            parts += [tile(f"Post{s}", (s * 14, 16, 0), (4, 32, depth)),
                      shape(f"Bar{s}", (0, 16 + s * 14, 0), (24, 4, depth), body),
                      trace(f"Trim{s}", (s * 11, 16, 0), (2, 24, depth - 1))]
        parts.append(Box("Glass", (0, 16, 0), size=(20, 24, 1), paint=clear_glass(band)))
        if not thin:
            parts += [shape("Cross", (0, 20, 0), (20, 2, 4), trim), trace("Mullion", (0, 16, 0), (2, 24, 3))]
        yield "Pane" if thin else "Window", parts, [span(16, 0, 32, depth / 2)], "NESW"


def build_set(mod, families):
    saved = b._made[0]
    try:
        for i, (theme, (body, trim, band, ore)) in enumerate(families.items()):
            b._made[0] = 30400 + i * 1000
            base = f"{mod}_{theme}_"
            stock = base + "Casing"
            costs = {
                "Casing": ([(ore, 1), (IRON, 2)], 8),
                "Slab": ([(stock, 1)], 2),
                "Stairs": ([(stock, 6 if mod == "Circuitry" else 3)], 4),
                "Pillar": ([(stock, 2), (IRON, 1)], 4),
                "Girder": ([(stock, 1), (IRON, 1)], 3),
                "Railing": ([(stock, 2), (COPPER_BAR, 1)], 6),
                "Walkway": ([(stock, 1), (COPPER_BAR, 1)], 4),
                "Vent": ([(stock, 1), (ore, 1)], 2),
                "Pane": ([(base + "Window", 1)], 2),
                "Window": ([(stock, 1), ("Ingredient_Crystal_Cyan", 1)], 4),
            }
            for name, parts, bounds, turn in profiles(theme, body, trim, band):
                ingredients, count = costs[name]
                block(base + name, Model(parts), ingredients, count, bounds, turn=turn, building=True)
    finally:
        b._made[0] = saved


def copper_faces():
    """Additional copper finishes use the same casing mould, including the texture layout."""
    saved = b._made[0]
    try:
        directory = "Blocks/Infinite/Kinetic/Fittings/"
        states = {}
        for stage, body, band in (("Bright", COPPER, BRASS), ("Dull", COPPER, TEAL),
                                   ("Flecked", DEEP_TEAL, COPPER), ("Green", TEAL, COPPER)):
            for wax in (False, True):
                if not wax and stage == "Green":
                    continue
                b._made[0] = 31400
                state = ("Waxed" if wax else "") + stage
                name = "Verdigris_Casing_" + state
                _, parts, _, _ = next(profiles("Verdigris", body, BRASS if wax else GRAPHITE, band))
                model = Model(parts)
                model.pack()
                b.write_report(name, model, px.KINETIC + (TEAL, DEEP_TEAL, BRASS, COPPER))
                texture = directory + name + ".png"
                save_png(model.texture, b.KINETIC / "Common" / texture)
                states[state] = {"CustomModelTexture": [{"Texture": texture, "Weight": 1}]}
        b.edit_item(b.KINETIC, "Kinetic_Verdigris_Casing", lambda block: block.update(State={"Definitions": states}))
    finally:
        b._made[0] = saved


def build_workshop():
    build_set("Kinetic", WORKSHOP)
    copper_faces()


def build_factory():
    saved = b._made[0]
    try:
        shutter_door("Circuitry_Industrial_Door")
        build_set("Circuitry", FACTORY)
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build_fixtures()
    build_factory()
    build_workshop()
