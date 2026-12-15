"""Telescoping entrances, utility dispenser and a graded contact pad for Signals."""

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, save_png, write_json
from infinite_art.particles import span
from infinite_art.pixel import CABLE_RED, CARBON, CERAMIC, HONEY, SCARLET
from sensing import item, poses, stroke


COMMON = b.SIGNALS / "Common"
ITEMS = b.SIGNALS / "Server/Item/Items/Infinite"
HITBOXES = b.SIGNALS / "Server/Item/Block/Hitboxes/Infinite"
FOLDER = "Blocks/Infinite/Signals/Controls/"
DOOR, GATE = "Automatic_Door", "Automatic_Gate"
PAD, DISPENSER = "Target_Pad", "Utility_Dispenser"
TRAVEL = 24
CHAMFER = (4, 2, 1, 1)
FACE_CUTS = (3, 1)
# Offsets of the six sections from their common position inside the post.
# Their closed edges overlap by half a texel or more on adjacent tracks.
EXTENSIONS = (4, 8.5, 13, 17.5, 22, 26)


def collider(label, boxes):
    key = "Signals_" + label
    write_json(HITBOXES / (key + ".json"), hitbox_json(boxes))
    return {"HitboxType": key, "InteractionHitboxType": key}


def animation(label, model, clip):
    names = [node.name for node, _, _ in model._walk()]
    assert all(names.count(key) == 1 for key in clip["nodeAnimations"])
    path = FOLDER + label + ".blockyanim"
    b.write_small_json(COMMON / path, clip)
    return {"CustomModelAnimation": path, "Looping": False}


def appearance(label, model, *, mesh=None, light=None, motion=None):
    """Store one mesh where only the indicators change between variants."""
    model.pack()
    b.write_report(label, model, px.SIGNALS, poses(motion) if motion else ())
    assert sh.count_nodes(model.nodes) <= 143
    if mesh is None:
        mesh = label
        b.write_small_json(COMMON / (FOLDER + mesh + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / (FOLDER + label + ".png"))
    look = {"CustomModel": FOLDER + mesh + ".blockymodel",
            "CustomModelTexture": [{"Texture": FOLDER + label + ".png", "Weight": 1}]}
    if light:
        look["Light"] = {"Color": light}
    return look


def publish(name, base, model, states, recipe, hint):
    # The miniature has its own centered grip. Bake the neutral pose and omit all tracks.
    data = item(name, model, recipe, tilt=5 if name == DOOR else 9, pitch=18 if name == DOOR else 25)
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        "VariantRotation": "NESW", **base,
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#3A4B60",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
        "BlockEntity": {"Components": {"InfiniteSignalControl": {}}},
        "InteractionHint": "signals.interactionHints." + hint,
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Signals_Control"}]}},
        "State": {"Definitions": states},
    }
    if name in (DISPENSER, PAD):
        block["Supporting"] = {face: [{"FaceType": "Full"}] for face in ("Up", "Down")}
    data["BlockType"] = block
    write_json(ITEMS / f"Signals_{name}.json", data)


@b.painter
def jamb(face, w, h, seed, gate):
    """Porcelain motor cover with a slot for the moving red index."""
    img = px.fill(w, h, CARBON, 3)
    px.border(img, CARBON, 0, 0, w - 1, h - 1, 5, 1, 0, 1)
    px.rect(img, CERAMIC, 3, 1, 2, w - 2, h - 3)
    px.border(img, CERAMIC, 1, 2, w - 2, h - 3, 5, 2, 1, 2)
    end = h // 2
    start = end - (7 if gate else 10)
    px.rect(img, CARBON, 3, 1, start - 2, w - 2, end + 3)
    px.rect(img, CARBON, 0, 2, start - 1, w - 3, end + 2)
    for y in (4, h - 6):
        px.rect(img, CERAMIC, 1, 2, y, 3, y)
        px.rect(img, CERAMIC, 4, 2, y + 1, 3, y + 1)
    return img


@b.painter
def leaf(face, w, h, seed, index, mirror, upper):
    """Slatted slate door with a continuous blue observation strip on both faces."""
    x, y = px.grid(w, h)
    u = x if not mirror else w - 1 - x
    reach = EXTENSIONS[index] + u
    img = px.fill(w, h, CARBON, 3)
    px.border(img, CARBON, 0, 0, w - 1, h - 1, 5, 4, 0, 1)
    if upper:
        # Each pane continues the diagonal reflection where its neighbour leaves off.
        pane = (y >= 9) & (y < 23)
        img[pane, :3] = CARBON(1)
        img[pane & ((reach + y // 2) % 12 < 3), :3] = CARBON(2)
        img[(y == 9) | (y == 22), :3] = CARBON(0)
        img[y == 23, :3] = CARBON(5)
        img[(y >= 3) & (y <= 5), :3] = CERAMIC(2)
        img[y == 3, :3] = CERAMIC(4)
    else:
        img[(y >= h - 6) & (y <= h - 3), :3] = CARBON(1)
        img[y == h - 3, :3] = CARBON(4)
        for i in range(3):
            img[(y == h - 10 - i * 2) & (u > 0) & (u < 4), :3] = CARBON(1)
    if index == len(EXTENSIONS) - 1:
        img[u == 4, :3] = CARBON(0)
        grip = (u >= 1) & (u <= 3) & ((y >= h - 4) if upper else (y < 6))
        img[grip, :3] = CERAMIC(3)
        img[grip & (u == 3), :3] = CERAMIC(1)
    return img


def entrance(gate, right, opened):
    """Parallel tracks nest the leaves in a six-texel post, clearing the middle of a single door."""
    height, depth = (32, 5) if gate else (64, 6)
    sign = -1 if right else 1
    post = -13 * sign
    dark, trim = b.shell(CARBON, 2), b.shell(CERAMIC, 3)
    light = b.solid(CABLE_RED, 4) if opened else b.solid(SCARLET, 2)
    cover = {"*": dark, "front": jamb(gate), "back": jamb(gate)}
    parts = [
        Box("Sill", (post, .5, 0), size=(6, 1, depth * 2), paint=dark),
        Box("Crown", (post, height - .5, 0), size=(6, 1, depth * 2), paint=dark),
        Box("Spine", (-15.5 * sign, height / 2, 0), size=(1, height - 2, 2 * depth - 4), paint=dark),
    ]
    indicators = []
    for side, direction in (("Front", 1), ("Back", -1)):
        parts.append(Box("Rail" + side, (post, height / 2, direction * (depth - 1.5)),
                         size=(6, height - 2, 1), paint=cover))
        indicators.append(Box("Indicator" + side, (0, 0, direction * (depth - .5)),
                              size=(2, 2, 1), paint=light, shading="fullbright"))
    lift = 7 if gate else 10
    parts.append(Node("Index", (post, height / 2 + (lift if opened else 0), 0), children=indicators))
    boxes = [((post - 3, 0, -depth), (post + 3, height, depth))]
    for i, reach in enumerate(EXTENSIONS):
        x = (-12.5 + (0 if opened else reach)) * sign
        z = i - 2.5
        slats = []

        def rail(tag, y0, y1, paint, lit=False, dx=0, width=5):
            slats.append(Box(f"{tag}{i}", (dx, (y0 + y1) / 2, 0),
                             size=(width, y1 - y0, 1), paint=paint,
                             shading="fullbright" if lit else "standard"))

        if gate:
            tip = 1.5 * sign if i == len(EXTENSIONS) - 1 else 0
            rail("Runner", 4, 8, dark)
            rail("Picket", 8, 20, dark, dx=tip, width=2)
            rail("Beam", 20, 25, trim)
            rail("Ribbon", 25, 26, light, True)
            rail("Brow", 26, 28, dark)
            sections = ((x, 2.5, 4, 8), (x + tip, 1, 8, 20), (x, 2.5, 20, 28))
        else:
            for tag, y0, y1, upper in (("Apron", 1, 30, False), ("Window", 31, 63, True)):
                rail(tag, y0, y1, {"*": dark, "front": leaf(i, right, upper),
                                   "back": leaf(i, not right, upper)})
            rail("Ribbon", 30, 31, light, True)
            sections = ((x, 2.5, 1, 63),)
        if not opened:
            for center, half, y0, y1 in sections:
                boxes.append(((center - half, y0, z - .5), (center + half, y1, z + .5)))
        parts.append(Node(f"Leaf{i}", (x, 0, z), children=slats))
    return Model(parts), boxes


def slide(gate, right):
    """A common travel curve keeps the edges overlapped in either direction."""
    tracks = {}
    for i, reach in enumerate(EXTENSIONS):
        tracks[f"Leaf{i}"] = (reach if right else -reach, 0, 0)
    tracks["Index"] = (0, 7 if gate else 10, 0)
    motion = {}
    for name, delta in tracks.items():
        keys = []
        for t in range(0, TRAVEL + 1, 2):
            u = t / TRAVEL
            amount = u * u * (3 - 2 * u)
            keys.append(anim._offset(t, tuple(round(d * amount, 5) for d in delta)))
        motion[name] = anim._track(position=keys)
    return {"formatVersion": 1, "duration": TRAVEL, "holdLastKeyframe": True, "nodeAnimations": motion}


def doorway(gate):
    name = GATE if gate else DOOR
    states = {}
    for right in (False, True):
        side = "Right" if right else ""
        label = name + side
        closed, solid = entrance(gate, right, False)
        opened, clear = entrance(gate, right, True)
        look = {**appearance(label, closed), **collider(label, solid)}
        if not right:
            base, held = look, closed
        open_label = label + "_Open"
        lit = appearance(open_label, opened, light="#411")
        # The server selects a frame from the closed mesh and lights it with the open skin.
        def layout(m):
            return [(p.box.name, p.face, p.x, p.y, p.w, p.h) for p in m.placed]

        assert layout(closed) == layout(opened)
        states["Closed" + side] = look
        states["Moving" + side] = {
            **look, **animation(label, closed, slide(gate, right)), "CustomModelAnimationSpeed": 0,
            "CustomModelTexture": lit["CustomModelTexture"], "Light": {"Color": "#811"},
        }
        states["Open" + side] = {**lit, **collider(open_label, clear)}
    ingredients = [("Signals_Gate", 1), ("Signals_Button", 1), ("Ingredient_Bar_Copper", 1)]
    if not gate:
        ingredients.append(("Ingredient_Bar_Iron", 2))
    publish(name, base, held, states, ingredients, "autoDoor")


@b.spatial
def housing(face, w, h, where, seed):
    """Wrapped graphite case with a porcelain shoulder and a recessed service strip."""
    x, y, z = where.transpose(2, 0, 1)
    shell = px.image(CARBON, np.where(y > 16, 3, 2))
    shell[(y > 18) & (y < 26), :3] = CERAMIC(2)
    shell[(y > 25) & (y < 26), :3] = CERAMIC(4)
    shell[(y > 11) & (y < 17), :3] = CARBON(1)
    shell[(abs(x) > 12) & (y > 19) & (y < 24) & (z < -3) & (z > -11)
          & (np.floor(z) % 2 == 0), :3] = CARBON(4)
    shell[(z > 5) | (z < -12), :3] = CARBON(1)
    return shell


@b.painter
def readout(face, w, h, seed, level):
    """Two small seven-segment numerals on the rear of the pad."""
    img = px.fill(w, h, CARBON, 0)
    px.border(img, CARBON, 0, 0, w - 1, h - 1, 2, 1, 4, 2)
    segments = ((0, 0, 2, 0), (2, 0, 2, 2), (2, 2, 2, 4), (0, 4, 2, 4),
                (0, 2, 0, 4), (0, 0, 0, 2), (0, 2, 2, 2))
    masks = ("abcdef", "bc", "abdeg", "abcdg", "bcfg", "acdfg", "acdefg", "abc", "abcdefg", "abcdfg")
    for x, digit in zip((3, 8), divmod(level, 10)):
        for segment in masks[digit]:
            u, v, a, btm = segments[ord(segment) - ord("a")]
            px.rect(img, CABLE_RED if level else CARBON, 4, x + u, 2 + v, x + a, 2 + btm)
    return img


@b.painter
def level_bar(face, w, h, seed, level):
    img = px.fill(w, h, CARBON, 0)
    for i in range(15):
        ramp = CABLE_RED if i < level else CARBON
        x = (w - 15) // 2 + i
        px.rect(img, ramp, 4 if i < level else 3, x, 2, x, h - 3)
        if i in (4, 9, 14):
            px.put(img, CERAMIC, 2, x, 1)
    return img


DISPENSER_LAMPS = {"default": (CARBON, 6), "Ready": (CERAMIC, 4),
                   "Pulse": (CABLE_RED, 4), "Blocked": (HONEY, 7)}


@b.painter
def status(face, w, h, seed, state, intake, badges=()):
    """End-on views flank the status mark with opening or closing chevrons."""
    img = px.fill(w, h, CARBON, 0)
    y = h // 2
    if not badges:
        ramp, tone = DISPENSER_LAMPS[state]
        for i in range(-2, 3):
            inset = 2 - abs(i) if intake else abs(i)
            for x in (inset, w - 1 - inset):
                px.put(img, ramp, tone, x, y + i)
    for x in badges or ((w - 1) // 2,):
        if state == "Blocked":
            for i in range(-2, 3):
                px.put(img, HONEY, 7, x + i, y + i)
                px.put(img, HONEY, 7, x + i, y - i)
        elif state == "Ready":
            px.rect(img, CERAMIC, 3, x - 2, y - 1, x + 2, y + 1)
            px.rect(img, SCARLET, 4, x, y - 1, x, y + 1)
        elif state == "Pulse":
            # During a pulse the moving arrows occupy the entire side strip.
            if not badges or face == "top":
                for i, dy in enumerate((0, 1, 0, -1, -2)):
                    px.put(img, CERAMIC, 4, x + i - 2, y + dy)
        else:
            px.rect(img, CARBON, 4, x - 2, y, x + 2, y)
    return img


@b.spatial
def flow(face, w, h, where, seed, state, intake):
    """Project the outlet axis onto each display. Opposite faces need opposite UVs."""
    x, y, z = where.transpose(2, 0, 1)
    across = x if face == "top" else y
    along = z - z.mean()
    tip = np.rint(abs(across - across.mean()) + (-along if intake else along))
    img = px.fill(w, h, CARBON, 0)
    ramp, tone = DISPENSER_LAMPS[state]
    img[(tip == -1) | (tip == 3), :3] = ramp(tone)
    return img


def flow_displays(state, intake, trim, frame):
    """Recess the display backs 1/8 texel so the moving chevrons sit flush with the casing."""
    black, arrows = b.solid(CARBON, 0), flow(state, intake)
    parts = [
        Box("Top", (0, 30.9375, -3), size=(21, 1.875, 9),
            paint={"*": trim, "top": status(state, intake, (3, 17))}, shading="fullbright"),
        Box("Readout", (0, 16, -15.5), size=(14, 9, 1),
            paint={"*": frame, "back": status(state, intake)}, shading="fullbright"),
        Box("FlowTop", (0, 31.5, -3), size=(5, 1, 7),
            paint={"*": black, "top": arrows}, shading="fullbright"),
    ]
    for side, sign, face in (("L", -1, "left"), ("R", 1, "right")):
        badge = status(state, intake, (3 if sign < 0 else 15,))
        parts.append(Box("Strip" + side, (14.4375 * sign, 14, -3), size=(.875, 5, 19),
                         paint={"*": frame, face: badge}, shading="fullbright"))
        parts.append(Box("Flow" + side, (14.5 * sign, 14, 0), size=(1, 4.8, 7),
                         paint={"*": black, face: arrows}, shading="fullbright"))
    return parts


def cabinet(level=None, state=None, intake=False):
    """A common recessed chassis behind either contact surface."""
    trim, frame = b.shell(CERAMIC, 2), b.shell(CARBON, 2)
    pad = level is not None
    outline = sh.rounded(28, 28, CHAMFER)
    skin = housing()
    body = sh.slab("Case", outline, -14, 8 if pad else 2, skin)
    if not pad:
        # The roller bed parks six units inside the case.
        outline[8:20, 9:19] = False
        body.extend(sh.slab("Sleeve", outline, 2, 8, skin))
    parts = [
        *sh.slab("Base", sh.rounded(26, 22, (3, 1)), 0, 2, frame, (0, -3)),
        sh.standing("Body", (0, 16, 0), "+Z", [
            *body,
            *sh.slab("Gasket", sh.rounded(26, 26), -15, -14, frame),
        ]),
    ]
    if not pad:
        return parts + flow_displays(state, intake, trim, frame)
    indicator = level_bar(level)
    parts += [
        Box("Top", (0, 31, -3), size=(21, 2, 9), paint={"*": trim, "top": indicator},
            shading="fullbright"),
        Box("Readout", (0, 16, -15.5), size=(14, 9, 1), paint={"*": frame, "back": readout(level)},
            shading="fullbright"),
    ]
    for side, sign in (("L", -1), ("R", 1)):
        parts.append(Box("Strip" + side, (14.5 * sign, 14, -3), size=(1, 5, 19),
                         paint={"*": frame, "left": indicator, "right": indicator}, shading="fullbright"))
    return parts


def profile(width, z0, z1, steps=CHAMFER):
    """Use the same stepped corners as the mesh, coalescing symmetric shoulders."""
    half = width // 2
    for inset, cut in enumerate((*steps, 0)):
        if inset and cut == steps[inset - 1]:
            continue
        yield ((inset - half, 16 - half + cut, z0), (half - inset, 16 + half - cut, z1))


def case_bounds():
    return [
        ((-13, 0, -11), (13, 2, 5)), ((-12, 0, -13), (12, 2, 7)), ((-11, 0, -14), (11, 2, 8)),
        *profile(28, -14, 8), *profile(26, -15, -14, (2, 1)), ((-7, 11.5, -16), (7, 20.5, -15)),
        ((-10.5, 30, -7.5), (10.5, 32, 1.5)), ((-15, 11.5, -12.5), (15, 16.5, 6.5)),
    ]


@b.spatial
def contact(face, w, h, where, seed, level):
    """Concentric contact zones and a red focus ring at the registered distance."""
    x, y, _ = where.transpose(2, 0, 1)
    y = y - 16
    radius = np.hypot(x, y)
    img = px.fill(w, h, CARBON, 1)
    img[radius < 15, :3] = CARBON(4)
    img[radius < 14, :3] = CERAMIC(3)
    img[radius < 10, :3] = SCARLET(2)
    img[radius < 9, :3] = SCARLET(3)
    img[radius < 5, :3] = CERAMIC(4)
    img[radius <= 1, :3] = CABLE_RED(4)
    ticks = ((abs(x) < 1) | (abs(y) < 1)) & (radius >= 11) & (radius < 14)
    img[ticks, :3] = CARBON(2)
    if level:
        focus = (radius > 15 - level) & (radius <= 16 - level)
        img[focus, :3] = CABLE_RED(4) if level <= 5 or level >= 11 else HONEY(8)
        if level == 15:
            img[(radius <= 2) | ((radius > 3) & (radius < 4)), :3] = CABLE_RED(4)
        img[(abs(x) > 12) & (abs(y) > 12), :3] = CABLE_RED(4)
    return img


def target(level):
    parts = cabinet(level=level)
    rim = b.shell(CARBON, 3)
    parts += [
        sh.standing("Mount", (0, 16, 0), "+Z",
                    sh.slab("Shoulder", sh.square_ring(30, 20, CHAMFER), 8, 11, rim)),
        Node("Pad", children=[
            Box("Spring", (0, 16, 11.5), size=(20, 20, 4), paint=b.shell(CARBON, 1)),
            sh.standing("Board", (0, 16, 0), "+Z",
                        sh.slab("Face", sh.rounded(32, 32, FACE_CUTS), 13.5, 15.5,
                                {"*": rim, "top": contact(level)},
                                shading="fullbright" if level else "standard")),
        ]),
    ]
    return Model(parts)


def target_pad():
    neutral = target(0)
    base = {**appearance(PAD, neutral), **collider(PAD, [
        *case_bounds(), *profile(30, 8, 11), ((-10, 6, 11), (10, 26, 12)),
        *profile(32, 12, 15.5, FACE_CUTS),  # Recoil never shifts the scoring plane.
    ])}
    press = animation(PAD, neutral, stroke(12, Pad=[
        (0, (0, 0, 0)), (2, (0, 0, -1.5)), (4, (0, 0, -1.4)),
        (7, (0, 0, 0)), (10, (0, 0, -.18)), (12, (0, 0, 0)),
    ]))
    states = {}
    for level in range(1, 16):
        model = target(level)
        label = f"{PAD}_{level}"
        look = appearance(label, model, mesh=PAD + "_1" if level > 1 else None,
                          light=f"#{3 + level // 2:x}11")
        if level == 1:
            first = model.to_json()
        else:
            assert first == model.to_json()
        states[f"Power{level}"] = {**look, **press}
    publish(PAD, base, neutral, states, [("Signals_Pressure_Plate", 1), ("Ingredient_Fibre", 4),
                                        ("Ingredient_Bar_Copper", 1), ("Signals_Wire", 1)], "targetPad")


@b.painter
def shutter(face, w, h, seed, right, state):
    """Paired arrows spread for delivery and converge for intake."""
    img = px.fill(w, h, CARBON, 2)
    px.border(img, CARBON, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    ramp, tone = DISPENSER_LAMPS[state]
    for y in range(3, 9):
        x = 2 + min(y - 3, 8 - y)
        left = x if right else w - 2 - x
        px.rect(img, ramp, tone, left, y, left + 1, y)
    return img


@b.painter
def conveyor(face, w, h, seed):
    """Band of transverse rollers visible only during a handoff."""
    x, y = px.grid(w, h)
    img = px.image(CARBON, np.take([1, 5, 3, 2], y % 4))
    img[(x == 1) | (x == w - 2), :3] = CABLE_RED(4)
    return img


@b.spatial
def bezel(face, w, h, where, seed):
    """A single continuous porcelain facing around the delivery slot."""
    x, y, _ = where.transpose(2, 0, 1)
    u, v = abs(x), abs(y - 16)
    border = np.minimum(15 - u, 15 - v)
    slot = np.maximum(u - 8, v - 6)
    img = px.fill(w, h, CERAMIC, 3)
    img[border < 2, :3] = CERAMIC(2)
    img[(border < 1) & (y >= 16), :3] = CERAMIC(4)
    img[slot < 2, :3] = CERAMIC(1)
    img[slot < 1, :3] = CARBON(3)
    img[(u > 10) & (u < 12) & (v > 9) & (v < 11), :3] = CARBON(3)
    return img


def dispenser(state, intake=False):
    parts = cabinet(state=state, intake=intake)
    track = sh.rounded(32, 32, CHAMFER)
    track[1:31, 10:22] = False
    lip = sh.rounded(30, 30, CHAMFER)
    lip[7:23, 9:21] = False
    graphite, trim = b.shell(CARBON, 2), b.shell(CERAMIC, 3)
    parts += [
        sh.standing("Delivery", (0, 16, 0), "+Z", [
            *sh.slab("Guides", track, 8, 12, graphite),
            *sh.slab("Collar", lip, 12, 15, {"*": trim, "top": bezel()}),
        ]),
        Box("Status", (0, 26, 15.5), size=(13, 5, 1), paint={"*": graphite, "front": status(state, intake)},
            shading="fullbright"),
        Box("Chin", (0, 7, 15.5), size=(18, 4, 1), paint=graphite),
        Box("Handoff", (0, 16, 6), size=(12, 10, 8), paint={"*": graphite, "front": conveyor()},
            shading="fullbright"),
    ]
    for side, sign in (("Left", -1), ("Right", 1)):
        parts.append(Box(side + "Shutter", (sign * 4, 16, 11), size=(8, 12, 2),
                         paint={"*": graphite, "front": shutter((sign > 0) != intake, state)}, shading="fullbright"))
    return Model(parts)


def glints():
    """Three short glints above the outlet on a successful delivery."""
    label = "Signals_Delivery"
    texture = "Particles/Textures/Infinite/" + label + ".png"
    folder = b.SIGNALS / "Server/Particles/Infinite/Signals"
    img = np.zeros((32, 32, 4))
    x, y = px.grid(32, 32)
    dx, dy = abs(x - 15.5), abs(y - 15.5)
    img[((np.minimum(dx, dy) < 2) & (np.maximum(dx, dy) < 14)) | (dx + dy < 9)] = (*CABLE_RED(4), 1)
    img[dx + dy < 5] = (*SCARLET(6), 1)
    save_png(img, COMMON / texture)
    write_json(folder / f"Spawners/{label}.particlespawner", {
        "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard",
        "ParticleRotateWithSpawner": False, "LinearFiltering": False, "LightInfluence": 0,
        "SpawnBurst": True, "SpawnRate": span(3, 3), "TotalParticles": span(3, 3),
        "MaxConcurrentParticles": 3, "ParticleLifeSpan": span(.12, .18),
        "InitialVelocity": {"Speed": span(.5, 1.3), "Yaw": span(-180, 180), "Pitch": span(20, 68)},
        "Particle": {
            "Texture": texture, "FrameSize": {"Width": 32, "Height": 32}, "ScaleRatioConstraint": "OneToOne",
            "InitialAnimationFrame": {"Scale": {"X": span(.09, .14)}, "Opacity": 1},
            "Animation": {"0": {"Opacity": 1}, "60": {"Opacity": .95},
                          "100": {"Opacity": 0, "Scale": {"X": span(.2, .4)}}},
        },
    })
    write_json(folder / f"{label}.particlesystem",
               {"Spawners": [{"SpawnerId": label}], "LifeSpan": .2, "CullDistance": 32, "BoundingRadius": 1})
    return {"SystemId": label, "TargetNodeName": "Status"}


def handoff(intake):
    """One 0.2 s stroke. The shutters clear the rollers before they reach the opening."""
    # Present the rollers early for suction, late for discharge.
    peak = 5 if intake else 7
    motion = {"Handoff": [(0, (0, 0, 0)), (3, (0, 0, 0)), (peak, (0, 0, 6)),
                          (9, (0, 0, 0)), (12, (0, 0, 0))]}
    for side, sign in (("Left", -1), ("Right", 1)):
        motion[side + "Shutter"] = [(t, (sign * d, 0, 0)) for t, d in (
            (0, 0), (1, 1), (3, 7), (9, 7), (11, 1), (12, 0))]
    clip = stroke(12, **motion)
    # The next state swaps in stationary indicators. Avoid a return stroke against the flow.
    for name, center, travel in (("FlowL", -3, 5), ("FlowR", -3, 5), ("FlowTop", 0, .875)):
        reach = -travel if intake else travel
        keys = [anim._offset(t, (0, 0, center + f * reach)) for t, f in ((0, -1), (10, 1), (12, 1))]
        clip["nodeAnimations"][name] = anim._track(position=keys)
    return clip


def utility():
    neutral = dispenser("default")
    base = {**appearance(DISPENSER, neutral), **collider(DISPENSER, [
        *case_bounds(), *profile(32, 8, 12), *profile(30, 12, 15),
        ((-6.5, 23.5, 15), (6.5, 28.5, 16)), ((-9, 5, 15), (9, 9, 16)),
        ((-6, 11, 15), (6, 21, 16)),  # Reserve the roller bed at full extension.
    ])}
    states = {}
    flash = glints()
    variants = (("default", "EmptyIntake", None), ("Ready", "ReadyIntake", None),
                ("Pulse", "Intake", "#921"), ("Blocked", "BlockedIntake", "#531"))
    for state, inbound, color in variants:
        for intake, label in ((False, state), (True, inbound)):
            if label == "default":
                continue
            model = dispenser(state, intake)
            motion = handoff(intake) if state == "Pulse" else None
            look = appearance(DISPENSER + "_" + label, model, mesh=DISPENSER, light=color, motion=motion)
            assert neutral.to_json() == model.to_json()
            if motion:
                clip = DISPENSER + ("_Intake" if intake else "")
                look.update(animation(clip, model, motion))
                look["Particles"] = [{**flash, "TargetNodeName": "Top"} if intake else flash]
            states[label] = look
    publish(DISPENSER, base, neutral, states, [("Signals_Dropper", 1), ("Signals_Button", 1),
                                              ("Ingredient_Bar_Iron", 2), ("Signals_Wire", 1)], "dispenser")


def build_signal_output_devices():
    seed = b._made[0]
    try:
        b._made[0] = 57100
        doorway(False)
        doorway(True)
        utility()
        target_pad()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_signal_output_devices()
