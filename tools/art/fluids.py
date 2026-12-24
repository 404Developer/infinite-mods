"""Circuitry fluid blocks, workbench recipes and held items. Run with python tools/art/fluids.py."""

import math

import numpy as np

import build as art
from industrial_fluids import LIQUIDS
from tank_windows import mark
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import AMBER, COBALT, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL
from infinite_art.render import render_icon

FOLDER = "Blocks/Infinite/Circuitry/Fluids"
OUT = art.CIRCUITRY / "Common" / FOLDER
ITEMS = art.CIRCUITRY / "Server/Item"
RAMPS = px.CIRCUITRY + (COBALT, TEAL)
COPPER = "Ingredient_Bar_Copper"
CRYSTAL = "Ingredient_Crystal_Cyan"
PIPE = "Circuitry_Fluid_Pipe"


def texture(name):
    return {"CustomModelTexture": [{"Texture": f"{FOLDER}/{name}.png", "Weight": 1}]}


def item(name, model, look, states, ingredients, count=1):
    key = f"Circuitry_Fluid_{name}"
    tags = ["FluidPort"]
    components = {f"CircuitryFluid{name}": {}}
    if name == "Pump":
        tags.append("Energy")
        sides = ("Down", "Up", "North", "South", "West", "East")
        components["InfiniteSides"] = {"Energy": dict.fromkeys(sides, "Import")}
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **look,
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#3a4046",
        "Gathering": {"Breaking": {"GatherType": "Benches"}}, "BlockEntity": {"Components": components},
    }
    if name in ("Tank", "Pump"):
        if name == "Tank":
            tags.append("ItemPort")
        block["InteractionHint"] = "circuitry.interactionHints." + ("fluidTank" if name == "Tank" else "pump")
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryStorageUse"}]}}
    elif name == "Pipe":
        art.direct_control(block, "pipeEnd")
    data = {
        **art.held_item(art.CIRCUITRY, key, model),
        "TranslationProperties": {"Name": f"circuitry.items.{key}.name", "Description": f"circuitry.items.{key}.description"},
        "Categories": ["Infinite.Machines"],
        "Icon": f"Icons/ItemsGenerated/{key}.png",
        "IconProperties": {"Scale": 0.58823, "Rotation": [22.5, 45, 22.5], "Translation": [0, -14]},
        "PlayerAnimationsId": "Block",
        "Recipe": {
            "Input": [{"ItemId": k, "Quantity": n} for k, n in ingredients],
            "OutputQuantity": count,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "Tags": {"Infinite": tags}, "BlockType": block,
    }
    save_png(render_icon(model), art.CIRCUITRY / "Common" / data["Icon"])
    write_json(ITEMS / f"Items/Infinite/{key}.json", data)
    art.edit_item_of_many_states(art.CIRCUITRY, key, lambda b: b.update(State={"Definitions": states}))


@art.painter
def drop(face, w, h, seed, wet=True):
    """A water drop in the socket, legible even on the ten-texel pipe hub."""
    img = px.fill(w, h, COBALT, 0)
    px.raised(img, FRAME, 0, 0, w - 1, h - 1, 4, 0)
    px.inset(img, DEEP_TEAL, 1, 1, w - 2, h - 2)
    x, y = w // 2, h // 2 - 3
    ramp = TEAL if wet else FRAME
    for row, half in enumerate((1, 1, 2, 3, 3, 2)):
        px.rect(img, ramp, 2 if row < 5 else 1, x - half, y + row, x + half - 1, y + row)
        px.put(img, ramp, 3, x - half, y + row)
    px.put(img, PEARL, 4, x - 2, y + 3)
    return img


@art.spatial
def conduit(face, w, h, where, seed, axis):
    """Polished blue tube. The highlights follow the tube around vertical and horizontal bends."""
    if art.FACE_AXIS[face] == axis:
        return px.fill(w, h, COBALT, 1)
    along, across, _ = art.cable_place(face, where, axis)
    img = px.image(COBALT, np.where(across < -1, 2, 3))
    for row, tone in ((-3, 0), (-1, 1), (0, 2), (1, 2), (2, 3)):
        img[across == row, :3] = TEAL(tone)
    img[(along < 6) | (along > 10), :3] = COBALT(1)
    img[(across == 2) & (along > 7) & (along < 9), :3] = PEARL(4)
    return img


@art.painter
def union(face, w, h, seed):
    img = px.fill(w, h, COBALT, 0)
    px.raised(img, FRAME, 0, 0, w - 1, h - 1)
    px.inset(img, FRAME, 1, 1, w - 2, h - 2)
    px.border(img, TEAL, 2, 2, w - 3, h - 3, 0, 1, 2, 1)
    return img


def tip(side, paint):
    axis, sign = art.CABLE_SIDES[side]
    return {art.AXIS_FACES[axis][int(sign > 0)]: paint, "*": art.solid(FRAME, 2)}


def pipes():
    art._made[0] = 11000
    arms = []
    for side, (axis, sign) in art.CABLE_SIDES.items():
        def tube(name, span, radius, paint):
            return art.cable_box(name + side, axis, sign, span, ((-radius, radius),) * 2, paint, "io")

        band = tube("Pull_", (7, 10), 5, art.shell(AMBER, 2))
        band.hidden = True
        band.shading = "fullbright"
        arms.append([tube("Glass_", (5, 11), 4, conduit(axis)),
                     tube("Seal_", (11, 12), 5, art.solid(FRAME, 0)),
                     tube("Brace_", (12, 14), 5, art.shell(PEARL, 3)),
                     tube("Lip_", (14, 15), 5, art.solid(TEAL, 2)),
                     tube("Joint_", (15, 16), 5, tip(side, union())), band])
    whole = Model([Box("Hub", (0, 16, 0), size=(10, 10, 10), paint=drop()),
                   *(box for arm in arms for box in arm)])
    whole.pack()
    return [art.wire_variant(whole, arms, [], mask, 0) for mask in range(64)]


def build_pipes():
    # The two pipe families use the same arm bounds, DUNSWE bit order and amber band frames.
    def rules(pulling=False):
        return {**art.pipe_shapes(pulling), "RuleSetId": PIPE}

    art.write_small_json(ITEMS / f"ConnectedBlockRuleSets/{PIPE}.json", art.connection_rules("FluidPort", {}))
    models = pipes()
    art.write_report("Fluid_Pipe", models[63], RAMPS)
    save_png(models[63].texture, OUT / "Pipe.png")
    states = {}
    pulling = rules(True)
    for mask, model in enumerate(models):
        name = f"Pipe{mask}"
        assert model.seams() == ([], []), name
        art.write_small_json(OUT / f"{name}.blockymodel", model.to_json())
        look = {"CustomModel": f"{FOLDER}/{name}.blockymodel", **texture("Pipe"), "HitboxType": f"Circuitry_{name}"}
        states[name] = look
        if mask:
            states[f"Pull{mask}"] = {**look, "CustomModelAnimation": "Blocks/Infinite/Circuitry/Transport/Pull.blockyanim",
                                     "ConnectedBlockRuleSet": pulling, "CustomModelAnimationSpeed": 0, "Looping": True}
    held = Model([n for n in models[48].nodes if not n.hidden])
    held.placed = [p for p in models[48].placed if not p.box.hidden]
    held.texture = models[48].texture
    art.write_small_json(OUT / "Held.blockymodel", held.to_json())
    look = {**states["Pipe48"], "CustomModel": f"{FOLDER}/Held.blockymodel", "ConnectedBlockRuleSet": rules()}
    item("Pipe", held, look, states, [(COPPER, 6), (CRYSTAL, 3)], 6)


def side_box(name, side, span, width, low, high, paint, bright=False):
    """Centre a fitting on one of the four walls, measured up from the floor."""
    axis, sign = art.CABLE_SIDES[side]
    across = ((-width // 2, width // 2), (low - 16, high - 16))
    return art.cable_box(name + side, axis, sign, span, across if axis == 2 else across[::-1],
                         paint, "io", "fullbright" if bright else "standard")


@art.painter
def window(face, w, h, seed, level, liquid, fluid):
    """Two texels per division. Reflections stay fixed on the glass as the surface rises."""
    if w == 1:
        return px.fill(w, h, FRAME, 0)
    img = px.fill(w, h, COBALT, 0)
    px.inset(img, FRAME, 0, 0, w - 1, h - 1)
    px.rect(img, COBALT, 1, 3, 2, w - 5, h - 3)
    px.rect(img, COBALT, 2, w - 4, 2, w - 4, h - 4)
    top = h - 1 - 2 * level
    if level:
        px.rect(img, liquid, 0, 1, top, w - 2, h - 2)
        px.rect(img, liquid, 1, 3, top, w - 4, h - 3)
        px.rect(img, liquid, 2, 4, top, 5, h - 4)
        px.rect(img, liquid, 2, 2, top + 1, w - 3, top + 1)
        px.rect(img, liquid, 3, 1, top, w - 2, top)
        px.rect(img, PEARL, 4, 3, top, 6, top)
        for x, y in ((9, 13), (10, 11), (7, 6), (12, 4), (7, 15)):
            if y > top + 1:
                px.put(img, liquid, 2, x, y)
    for i in range(8):
        y = 1 + i * 2
        px.rect(img, PEARL, 3, 1, y, 3 if i % 4 == 0 else 2, y)
    for x, y in ((11, 2), (10, 3), (9, 4), (8, 5), (13, 4), (12, 5), (6, 12), (5, 13)):
        if y != top:
            px.put(img, liquid if y > top else COBALT, 3 if y > top else 4, x, y)
    mark(img, fluid)
    return img


def tank(level, liquid=TEAL, fluid=""):
    art._made[0] = 11100
    parts = [
        *art.machine_deck("Foot", 32, 0, 3),
        *sh.slab("Skirt", sh.rounded(32, 32), 3, 5, art.metal(DEEP_TEAL)),
        Box("Jacket", (0, 15, 0), size=(28, 20, 28), paint=art.metal(FRAME, 1)),
        *art.machine_pillars("Post", 5, 25, seams=(13,), screws=(2, 16), at=12.5, size=5),
        *art.machine_deck("Bracket", 32, 25, 27),
        *sh.slab("Cover", sh.rounded(28, 28), 27, 29, art.metal(PEARL, 2)),
        *sh.slab("Seat", sh.disc(18), 29, 30, art.metal(DEEP_TEAL)),
        *sh.slab("Cap", sh.disc(14), 30, 31, art.metal(FRAME)),
        Box("Valve", (0, 31.5, 0), size=(10, 1, 10), paint={"top": drop(), "*": art.solid(FRAME, 1)}),
    ]
    glass = {**dict.fromkeys(art.SIDES, window(level, liquid, fluid)), "*": art.solid(FRAME, 0)}
    for side in "NESW":
        parts += [side_box("Liner_", side, (14, 15), 20, 5, 25, art.shell(DEEP_TEAL, 2)),
                  side_box("Pane_", side, (15, 16), 18, 6, 24, glass)]
    for i, (x, z) in enumerate(art.CORNERS):
        parts.append(Box(f"Latch_{i}", (12 * x, 28.5, 12 * z), size=(5, 3, 5), paint=art.amber_cap()))
    return Model(parts)


@art.painter
def sleeve(face, w, h, seed, wet):
    """Borosilicate sight tube with a narrow glint and a shadow under each ferrule."""
    img = px.fill(w, h, TEAL if wet else COBALT, 1)
    px.rect(img, COBALT, 0, w - 1, 0, w - 1, h - 1)
    px.rect(img, TEAL if wet else COBALT, 3, 1, 0, 1, h - 1)
    px.rect(img, TEAL if wet else COBALT, 2, 2, 0, 2, h - 1)
    px.rect(img, PEARL if wet else COBALT, 4, 1, 2, 1, 4)
    for row in (0, h - 1):
        px.rect(img, FRAME, 0, 0, row, w - 1, row)
    return img


@art.painter
def piston(face, w, h, seed, running):
    img = px.fill(w, h, FRAME, 1)
    for y, (ramp, tone) in enumerate(((PEARL, 4), (PEARL, 2), (FRAME, 0),
                                      (EMERALD if running else DEEP_TEAL, 3 if running else 1), (FRAME, 1))):
        px.rect(img, ramp, tone, 0, y, w - 1, y)
    return img


def pump(running):
    """Two opposed pairs of pistons on guides, driven by a four-vane impeller above the deck."""
    art._made[0] = 11200
    parts = [
        Box("Intake", (0, 2, 0), size=(14, 4, 14), paint={"bottom": union(), "*": sleeve(True)}),
        *sh.slab("Flange", sh.disc(20), 4, 6, art.metal(PEARL)),
        *art.machine_deck("Base", 30, 6, 8),
        Box("Block", (0, 15, 0), size=(14, 14, 14), paint=art.metal(DEEP_TEAL)),
        *art.machine_deck("Deck", 30, 22, 24),
        *sh.slab("Housing", sh.rounded(28, 28), 24, 27, art.metal(PEARL, 2)),
        *sh.slab("Seat", sh.disc(26), 27, 28, art.metal(FRAME, 1)),
    ]
    for side in "NESW":
        parts += [side_box("Barrel_", side, (7, 12), 12, 10, 22, art.metal(FRAME)),
                  side_box("Casing_", side, (12, 14), 12, 10, 22, art.shell(PEARL, 2)),
                  side_box("Seal_", side, (14, 15), 12, 10, 22, art.solid(TEAL, 1)),
                  side_box("Outlet_", side, (15, 16), 10, 11, 21, tip(side, drop()))]
    rams = [Node("A", (0, 9, 0)), Node("B", (0, 16, 0))]
    cuff = {"top": art.metal_top(PEARL, 2), "bottom": art.solid(FRAME, 1), "*": piston(running)}
    for i, (u, v) in enumerate(art.CORNERS):
        x, z = 11 * u, 11 * v
        parts.append(Box(f"Guide_{i}", (x, 15, z), size=(4, 14, 4), paint=art.metal(DEEP_TEAL, 1)))
        parts.append(Box(f"Nut_{i}", (12 * u, 26, 12 * v), size=(5, 4, 5), paint=art.amber_cap()))
        rams[int(u == v)].add(*sh.slab(f"Piston_{i}", sh.square_ring(8, 4), 0, 5, cuff, centre=(x, z)))

    rotor = Node("Impeller", (0, 28, 0))
    rotor.add(*sh.slab("Hub", sh.disc(10), 0, 3, art.metal(DEEP_TEAL, 2)))
    for i in range(4):
        rotor.add(Node(f"Blade_{i}", rot=quat("y", i * 90), children=[
            Box(f"Root_{i}", (-1, 1.5, 7), size=(4, 3, 4), paint=art.metal(TEAL, 1)),
            Box(f"Scoop_{i}", (1, 1.5, 10), size=(6, 3, 2), paint=art.metal(PEARL, 2))]))
    core = art.gem_paint(art.MODEL) if running else art.shell(DEEP_TEAL, 1)
    parts.append(Box("Bearing", (0, 31.5, 0), size=(6, 1, 6),
                     paint={"top": core, "*": art.solid(DEEP_TEAL, 2)}, shading="fullbright"))
    return Model([*parts, *rams, rotor])


def motion():
    # Four intakes a second, each opposing pair makes two complete strokes.
    frames = 30
    poses = []
    for t in range(frames):
        lift = 3.5 * (1 - math.cos(4 * math.pi * t / frames))
        poses.append({"A": (0, lift, 0), "B": (0, -lift, 0), "Impeller": quat("y", 360 * t / frames)})
    moves = {name: [(t, pose[name]) for t, pose in enumerate(poses)] for name in ("A", "B")}
    return anim.machine({}, {"Impeller": ("y", 1)}, frames=frames, moves=moves), poses


def attachment(state):
    """Amber seals when detached, green when linked. Four sight tubes turn blue when primed."""
    art._made[0] = 11300
    ready = state == "Ready"
    lamp = EMERALD if state else AMBER
    parts = [
        *sh.slab("Foot", sh.rounded(16, 16), 0, 3, art.metal(FRAME)),
        *sh.slab("Tray", sh.rounded(24, 24), 3, 6, art.metal(PEARL, 2)),
        Box("Body", (0, 16, 0), size=(16, 20, 16), paint=art.metal(DEEP_TEAL, 1)),
        *sh.slab("Lid", sh.rounded(24, 24), 26, 28, art.metal(PEARL)),
        *sh.slab("Beacon", sh.rounded(18, 18), 28, 30, art.shell(lamp, 2), shading="fullbright"),
        Box("Lens", (0, 31, 0), size=(14, 2, 14), paint={"top": drop(ready), "*": art.shell(FRAME, 2)}),
    ]
    for side in "NESW":
        parts += [side_box("Neck_", side, (8, 12), 12, 10, 22, art.metal(FRAME)),
                  side_box("Port_", side, (12, 14), 14, 9, 23, art.shell(PEARL, 2)),
                  side_box("Link_", side, (14, 15), 12, 10, 22, art.solid(lamp, 2), True),
                  side_box("Mouth_", side, (15, 16), 10, 11, 21, tip(side, union()))]
    for i, (u, v) in enumerate(art.CORNERS):
        x, z = 9 * u, 9 * v
        parts += [Box(f"Tube_{i}", (x, 16, z), size=(5, 14, 5), paint=sleeve(ready), shading="fullbright"),
                  Box(f"Nut_{i}", (x, 7.5, z), size=(6, 3, 6), paint=art.metal(FRAME)),
                  Box(f"Cap_{i}", (x, 24.5, z), size=(6, 3, 6), paint=art.metal(FRAME))]
    return Model(parts)


def machine(name, base, variants, boxes, ingredients):
    """Reuse the same geometry and UVs for every texture of a machine."""
    key = f"Circuitry_Fluid_{name}"
    base.pack()
    art.write_report(key, base, RAMPS)
    art.write_small_json(OUT / f"{name}.blockymodel", base.to_json())
    save_png(base.texture, OUT / f"{name}.png")
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(boxes))
    look = {"CustomModel": f"{FOLDER}/{name}.blockymodel", **texture(name), "HitboxType": key}
    states = {}
    for state, variant in variants.items():
        label = f"{name}_{state}"
        variant.pack()
        assert variant.to_json() == base.to_json(), label
        states[state] = texture(label)
        poses = []
        if state == "Running":
            animation, poses = motion()
            write_json(OUT / f"{label}.blockyanim", animation)
            states[state].update(CustomModelAnimation=f"{FOLDER}/{label}.blockyanim", Looping=True,
                                 AmbientSoundEventId="SFX_Circuitry_Fluid_Pump")
        art.write_report(label, variant, RAMPS + px.KINETIC if name == "Tank" else RAMPS, poses)
        save_png(variant.texture, OUT / f"{label}.png")
    item(name, base, look, states, ingredients)


def build_tank():
    fills = {f"Fill{i}": tank(i) for i in range(1, 9)}
    fills.update({f"Lava{i}": tank(i, AMBER) for i in range(1, 9)})
    for fluid, (colour, _) in LIQUIDS.items():
        fills.update({f"{fluid}{i}": tank(i, colour, fluid) for i in range(1, 9)})
    machine("Tank", tank(0), fills,
            [((-16, 0, -16), (16, 29, 16)), ((-9, 29, -9), (9, 32, 9))],
            [(COPPER, 6), (PIPE, 2), (CRYSTAL, 1)])


def build_fluids():
    build_pipes()
    build_tank()
    machine("Pump", pump(False), {"Running": pump(True)},
            [((-10, 0, -10), (10, 6, 10)), ((-15, 6, -15), (15, 28, 15)),
             ((-16, 10, -6), (16, 22, 6)), ((-6, 10, -16), (6, 22, 16)), ((-12, 28, -12), (12, 32, 12))],
            [(COPPER, 2), ("Circuitry_Piston", 1), (CRYSTAL, 1), ("Circuitry_Machine_Frame", 1)])
    machine("Attachment", attachment(""), {s: attachment(s) for s in ("Linked", "Ready")},
            [((-8, 0, -8), (8, 3, 8)), ((-12, 3, -12), (12, 28, 12)), ((-9, 28, -9), (9, 32, 9)),
             ((-16, 9, -7), (16, 23, 7)), ((-7, 9, -16), (7, 23, 16))],
            [("Circuitry_Carbon_Fibre", 5), (PIPE, 1), ("Circuitry_Ingot_Electrum", 2), (CRYSTAL, 1)])


if __name__ == "__main__":
    build_fluids()
