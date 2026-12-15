"""Signal posts, their linking reel, tripwires and floor sensors. Run python tools/art/sensing.py."""

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import CABLE_RED, CARBON, CERAMIC, HONEY, SCARLET


COMMON = b.SIGNALS / "Common"
ITEMS = b.SIGNALS / "Server/Item/Items/Infinite"
BLOCKS = "Blocks/Infinite/Signals/Sensing/"
DISPLAYS = "Items/Infinite/Signals/Sensing/"
SENSE = {"RequireNewClick": True, "Interactions": [{"Type": "Signals_Sense"}]}


def metal(ramp=CARBON, tone=2):
    """Keep the painted edges continuous across stepped curves."""
    return {"top": b.solid(ramp, tone + 1), "bottom": b.solid(ramp, tone - 1), "*": b.solid(ramp, tone)}


@b.spatial
def coil(face, w, h, where, seed):
    """Four winding grooves, each catching light on the upper right of the drum."""
    x, y, z = where.transpose(2, 0, 1)
    band = np.floor(x + 6).astype(int) % 3
    tone = np.choose(band, (1, 3, 4)) + ((y > 21) & (z > 3)) - (y < 16)
    return px.image(SCARLET, tone)


@b.spatial
def flange(face, w, h, where, seed):
    x, y, z = where.transpose(2, 0, 1)
    y = y - 19
    if face not in ("top", "bottom"):
        return px.image(CERAMIC, np.where(abs(x) > 8, 4, 2))
    r = np.hypot(y, z)
    color = px.image(CERAMIC, np.where(r > 9, 5, 3))
    color[(r < 7.5) & (r > 5) & (abs(y) > 1) & (abs(z) > 1), :3] = CARBON(2)
    color[r < 4, :3] = CERAMIC(1)
    color[(r > 7.5) & (abs(z) < 2), :3] = SCARLET(3)
    return color


def spool():
    """A crosswise reel on a hand grip, with a short crank on the exposed cheek."""
    drum = sh.slab("Winding", sh.disc(16), -6, 6, coil())
    for end, lo, hi in (("Far", -9, -6), ("Near", 6, 9)):
        drum.extend(sh.slab(end + "Flange", sh.disc(20), lo, hi, flange()))
    return Model([
        sh.standing("Drum", (0, 19, 0), "+X", drum),
        Box("Grip", (0, 4.5, 0), size=(5, 7, 6), paint=b.shell(CARBON, 3)),
        Box("GripBand", (0, .5, 0), size=(6, 1, 7), paint=b.solid(SCARLET, 3)),
        Box("Carrier", (-4, 8.5, 0), size=(14, 1, 6), paint=metal(CERAMIC, 2)),
        Box("Fork", (-10, 14.5, 0), size=(2, 11, 5), paint=b.shell(CARBON, 3)),
        Box("Bearing", (-11.5, 19, 0), size=(1, 4, 4), paint=b.shell(CERAMIC, 2)),
        Box("Hub", (10, 19, 0), size=(2, 5, 5), paint=b.shell(CARBON, 3)),
        Box("Crank", (12, 19, 3), size=(2, 3, 9), paint=metal(CARBON, 3)),
        Box("Pin", (13.5, 19, 0), size=(1, 2, 2), paint=metal(CERAMIC, 3)),
        Box("Knob", (15, 19, 6), size=(4, 4, 4), paint=b.shell(SCARLET, 4)),
        Box("Tail", (0, 16, 9), size=(4, 2, 5), paint=b.solid(CABLE_RED, 2)),
        Box("Socket", (0, 16, 13), size=(6, 4, 3), paint=b.shell(CARBON, 2)),
        Box("Plug", (0, 16, 15.5), size=(4, 2, 2), paint=metal(CERAMIC, 3)),
    ])


@b.spatial
def strand(face, w, h, where, seed, live):
    """A silver braided trip line with two register marks per length."""
    x, y, z = where.transpose(2, 0, 1)
    phase = (np.floor(z / 2) + (x + y > 0)) % 4
    ramp = SCARLET if live else CERAMIC
    img = px.image(ramp, np.where(phase == 0, 5, 3) if live else np.where(phase == 0, 3, 1))
    img[abs(abs(z) - 32) < 2, :3] = CERAMIC(5) if live else CARBON(2)
    return img


def span(trip, live):
    # The renderer places the model origin at each piece's midpoint and scales
    # its four-block length to fit. The wire has the same trace on both faces.
    if trip:
        return Model([Box("Line", size=(2, 2, 128), paint=strand(live), shading="fullbright")])
    skin = b.cable_skin(5 if live else 2)
    return Model([Box("Span", size=(6, 2, 128), shading="fullbright",
                      paint={**skin, "bottom": skin["top"]})])


def spans():
    for trip, name, source in ((False, "Wire_Span", "Wire_Spool"), (True, "Tripwire_Line", "Tripwire_Hook")):
        path = DISPLAYS + name + ".blockymodel"
        for live in (False, True):
            label = name + ("_On" if live else "")
            model = span(trip, live)
            model.pack()
            b.write_report(label, model, px.SIGNALS)
            if not live:
                mesh = model.to_json()
                b.write_small_json(COMMON / path, mesh)
            else:
                assert model.to_json() == mesh
            texture = DISPLAYS + label + ".png"
            save_png(model.texture, COMMON / texture)
            write_json(ITEMS / f"Signals_{label}.json", {
                "TranslationProperties": {"Name": f"signals.items.Signals_{source}.name"},
                "Icon": f"Icons/ItemsGenerated/Signals_{source}.png",
                "Variant": True, "Model": path, "Texture": texture,
                "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
            })


@b.painter
def arrow(face, w, h, seed, live):
    """A broad forward chevron on the output end of each directional base."""
    x, y = px.grid(w, h)
    u = abs(x - (w - 1) / 2)
    v = y + np.floor(u)
    panel = px.fill(w, h, CARBON, 1)
    panel[(v >= h - 3) & (v < h), :3] = CABLE_RED(4) if live else CERAMIC(4)
    return panel


@b.painter
def socket(face, w, h, seed, live):
    """Two retaining clips flank a four-texel contact at the edge of the block."""
    color = px.fill(w, h, CARBON, 2)
    color[:, 2:6, :3] = CABLE_RED(4 if live else 1)
    color[:, (0, -1), :3] = CERAMIC(1)
    return color


def foot(width, depth, live, reader=False):
    """The two narrow sockets touch adjoining devices at normal wire height."""
    parts = [
        *sh.slab("Foot", sh.rounded(width, depth, (3, 2, 1)), 0, 2, metal()),
        *sh.slab("Trim", sh.rounded(width - 2, depth - 2), 2, 3, metal(CERAMIC, 3)),
        Box("Arrow", (0, 3.5, 8), size=(10, 1, 6), shading="fullbright",
            paint={"top": arrow(live), "*": b.solid(CARBON, 2)}),
    ]
    for name, sign in (("In", -1), ("Out", 1)):
        if sign < 0 and reader:
            continue
        reach = 16 - depth // 2
        parts.append(Box(name, (0, 1, sign * (16 - reach / 2)), size=(8, 2, reach), shading="fullbright",
                         paint={"top": socket(live and sign > 0), "*": b.solid(CARBON, 2)}))
    return parts


@b.spatial
def cap(face, w, h, where, seed, live, relay):
    """A second arrow above the wire stays readable from either side of a busy line."""
    x, _, z = where.transpose(2, 0, 1)
    top = px.fill(w, h, CERAMIC, 4)
    edge = np.maximum(abs(x), abs(z)) if relay else np.hypot(x, z)
    top[edge > 5, :3] = CERAMIC(2)
    top[edge <= 4.5, :3] = CARBON(2)
    v = np.floor(abs(x)) + np.floor(z)
    mark = (v >= 1) & (v <= 2) if not relay else ((v >= 2) & (v <= 3)) | ((v >= -1) & (v <= 0))
    top[mark & (abs(x) < 4), :3] = CABLE_RED(4) if live else CERAMIC(4)
    return top


@b.painter
def track(face, w, h, seed, live):
    color = px.fill(w, h, CARBON, 1)
    for i in range(4):
        px.rect(color, CABLE_RED if live else CARBON, 2 if live else 4, 1, i * 5 + 1, 2, i * 5 + 4)
    return color


def socket_light(state):
    """An amber band marks a link with no signal."""
    return b.solid(*{"default": (CARBON, 4), "Linked": (HONEY, 7), "On": (CABLE_RED, 4)}[state])


def post(state, relay=False):
    live = state == "On"
    light = socket_light(state)
    parts = foot(24, 28, live) if relay else foot(16, 26, live)
    profile = sh.rounded(12, 12) if relay else sh.disc(12)
    parts.extend([
        *sh.slab("Socket", sh.rounded(10, 10), 3, 5, metal()),
        *sh.slab("Boot", sh.disc(8), 5, 6, metal(CERAMIC, 2)),
        Box("Mast", (0, 9, 0), size=(4, 6, 4), paint=b.shell(CERAMIC, 2)),
        Node("Collar", (0, 9, 0), children=sh.slab("Band", sh.square_ring(8, 4), -1, 1, light,
                                                  shading="fullbright")),
        *sh.slab("Insulator", profile, 12, 14, metal(CERAMIC, 2)),
        *sh.slab("Contact", sh.rounded(10, 10), 14, 18, metal(CARBON, 1)),
        *sh.slab("Indicator", profile, 18, 19, light, shading="fullbright"),
        *sh.slab("Head", profile, 19, 21, {**metal(CERAMIC, 2), "top": cap(live, relay)}),
    ])
    if relay:
        for side, x in (("Left", -8), ("Right", 8)):
            parts.extend([
                Box(side + "Track", (x, 3.5, 0), size=(4, 1, 20), shading="fullbright",
                    paint={"top": track(live), "*": b.solid(CARBON, 2)}),
                Box(side + "Pulse", (x, 5, -8), size=(4, 2, 3), shading="fullbright",
                    paint=metal(SCARLET, 4 if live else 2)),
            ])
    return Model(parts)


def post_motion(relay):
    """A rising ring on the post. Twin runners sweep toward the output and reset together."""
    moves = {"Collar": [(0, (0, 0, 0)), (6, (0, -1.8, 0)), (18, (0, 1.8, 0)), (24, (0, 0, 0))]}
    if relay:
        for side in ("Left", "Right"):
            moves[side + "Pulse"] = [(0, (0, 0, 0)), (6, (0, 0, 0)), (31, (0, 0, 16)),
                                     (39, (0, 0, 16)), (46, (0, 0, 0))]
    clip = anim.machine({}, frames=48, moves=moves)
    for node, keys in clip["nodeAnimations"].items():
        if node.endswith("Pulse"):
            keys["shapeVisible"] = anim._seen([(0, True), (39, False)], 48)
    return clip


def hook(state):
    """The line may arrive on either axis. It seats in the swivel below the spring hook."""
    light = socket_light(state)
    # Draw the hook upright in the XY plane. Its pivot sits inside the bearing.
    jaw = np.array([list(row) for row in (
        "...#####..",
        "..#######.",
        ".###...###",
        "###.....##",
        "##......##",
        "##........",
        "###.......",
        ".###......",
        "..####....",
        "...###....",
    )]).T == "#"
    teeth = sh.slab("Claw", jaw, -1.5, 1.5, {**metal(CERAMIC, 2), "top": b.solid(CERAMIC, 4)})
    teeth.append(Box("Tip", (4, 0, .5), size=(2, 3, 1), paint=b.solid(SCARLET, 4), shading="fullbright"))
    spring = sh.standing("Spring", (0, 4.5, 0), "+Z", teeth)
    return Model([
        *sh.slab("Plate", sh.rounded(16, 16), 0, 2, metal()),
        *sh.slab("Trim", sh.rounded(14, 14), 2, 3, metal(CERAMIC, 2)),
        *sh.slab("Barrel", sh.disc(8), 3, 5, metal(CARBON, 1)),
        *sh.slab("Catch", sh.disc(10), 5, 6, light, shading="fullbright"),
        *sh.slab("Pivot", sh.disc(6), 6, 7, metal()),
        Node("Jaw", (0, 7, 0), children=[spring]),
    ])


def trip_motion():
    keys = [{"time": time, "delta": dict(zip("xyzw", quat("z", angle))), "interpolationType": "linear"}
            for time, angle in ((0, 0), (3, -33), (6, 10), (9, -4), (12, 0))]
    return {"formatVersion": 1, "duration": 12, "holdLastKeyframe": True,
            "nodeAnimations": {"Jaw": anim._track(orientation=keys)}}


@b.spatial
def pad(face, w, h, where, seed, heavy):
    """A stamped weight on graphite or a gold feather on porcelain."""
    x, _, z = where.transpose(2, 0, 1)
    u, v = abs(x), abs(z)
    field, ink = (CARBON, CERAMIC) if heavy else (CERAMIC, CARBON)
    color = px.fill(w, h, field, 3)
    color[(u > 10) | (v > 7), :3] = field(4)
    color[(u > 9) & (v < 4), :3] = field(1)
    if heavy:
        shape = (z >= -2) & (z < 5) & (u < 4 + np.floor((z + 2) / 2))
        loop = (u < 3) & (z >= -6) & (z < -2) & (u - z < 8)
        color[(loop & ((u > 1) | (z < -4))) | shape, :3] = ink(4)
        color[shape & (z > 4), :3] = ink(2)
    else:
        length = x - z
        feather = (length > -7) & (length < 12) & (abs(x + z) < 5) & (u < 7) & (v < 7)
        color[feather & ~(((length == -1) | (length == 4)) & (x + z > 0)), :3] = ink(3)
        color[(abs(x + z) <= 1) & (length >= -11) & (length < 9), :3] = HONEY(6)
    return color


@b.painter
def scale(face, w, h, seed, level):
    """Three banks of five. Read from the left, whichever end is nearest."""
    panel = px.fill(w, h, CARBON, 1)
    for i in range(15):
        x = 1 + i + i // 5
        panel[:, x, :3] = CABLE_RED(4) if i < level else CARBON(4)
    return panel


def plate(level, heavy):
    rim = sh.rounded(28, 28, (3, 2, 1))
    # Cut a real recess for the movable pad.
    rim[2:26, 5:23] = False
    field = CARBON if heavy else CERAMIC
    skirt = sh.rounded(24, 18)
    skirt[5:19, 4:14] = False
    key = [
        *sh.slab("Skirt", skirt, 0, 1, metal(field, 1)),
        *sh.slab("Pad", sh.rounded(24, 18), 1, 2, {**metal(field, 2), "top": pad(heavy)}),
    ]
    parts = [
        *sh.slab("Sole", sh.rounded(28, 28, (3, 2, 1)), 0, 1, metal(CARBON, 1)),
        *sh.slab("Surround", rim, 1, 2, metal()),
        Box("Seat", (0, 1.5, 0), size=(14, 1, 10), paint=metal()),
        Node("Plunger", (0, 1 if level else 2, 0), children=key),
    ]
    for end, sign in (("Front", 1), ("Back", -1)):
        parts.append(Box("Meter" + end, (0, 2.5, 11.5 * sign), rot=quat("y", 0 if sign > 0 else 180),
                         size=(19, 1, 3), paint={"top": scale(level), "*": b.solid(CARBON, 1)},
                         shading="fullbright"))
        for side, x in (("Left", -11), ("Right", 11)):
            parts.append(Box(side + end, (x, 2.5, 11 * sign), size=(2, 1, 2),
                             paint=metal(CERAMIC, 2) if heavy else metal(HONEY, 6)))
    return Model(parts)


def stroke(frames, **motions):
    """One-shot offsets from the baked pose. A finished clip settles exactly at rest."""
    assert all(keys[-1][1] == (0, 0, 0) for keys in motions.values())
    return {**anim.machine({}, frames=frames, moves=motions), "holdLastKeyframe": True}


def press():
    return stroke(5, Plunger=[(0, (0, 1, 0)), (2, (0, 0, 0)), (3, (0, .15, 0)), (5, (0, 0, 0))])


@b.spatial
def waves(face, w, h, where, seed, state):
    """Two opposing sets of arcs follow the stepped edge of the resonator."""
    x, _, z = where.transpose(2, 0, 1)
    r = np.hypot(x, z)
    color = px.fill(w, h, CARBON, 2)
    color[r < 7, :3] = CARBON(0)
    echo = (abs(z) > abs(x)) & (((r >= 6) & (r < 7)) | ((r >= 8) & (r < 9)))
    color[echo, :3] = {"default": CERAMIC(2), "On": CABLE_RED(4), "Cooldown": HONEY(6)}[state]
    return color


def resonator(state):
    """Two white tuning tines flank a sliding diaphragm."""
    light = b.solid(*{"default": (SCARLET, 2), "On": (CABLE_RED, 4), "Cooldown": (HONEY, 7)}[state])
    parts = [
        *sh.slab("Foot", sh.disc(24), 0, 2, metal()),
        *sh.slab("Trim", sh.disc(22), 2, 3, metal(CERAMIC, 3)),
        *sh.slab("Bed", sh.disc(20), 3, 4, {**metal(), "top": waves(state)}, shading="fullbright"),
        *sh.slab("Seat", sh.disc(10), 4, 5, metal(CARBON, 1)),
        Box("Piston", (0, 6.5, 0), size=(4, 3, 4), paint=metal(CERAMIC, 1)),
        Node("Diaphragm", children=[
            *sh.slab("Sleeve", sh.square_ring(8, 4, (2, 1)), 5, 8, metal(CARBON, 3)),
            *sh.slab("Rim", sh.disc(8), 8, 9, metal(CERAMIC, 3)),
            *sh.slab("Beacon", sh.disc(6), 9, 11, light, shading="fullbright"),
        ]),
    ]
    for side, sign in (("Left", -1), ("Right", 1)):
        parts.extend([
            Box(side + "Hinge", (7.5 * sign, 4.5, 0), size=(4, 1, 6), paint=metal(CARBON, 4)),
            Node(side + "Tine", (7.5 * sign, 5, 0), children=[
                Box(side + "Arm", (0, 3.5, 0), size=(2, 7, 4), paint=metal(CERAMIC, 3)),
                Box(side + "Head", (0, 8, 0), size=(3, 2, 5), paint=metal(CERAMIC, 2)),
                Box(side + "Light", (0, 10, 0), size=(3, 2, 5), paint=light, shading="fullbright"),
                Box(side + "Tip", (0, 11.5, 0), size=(3, 1, 5), paint=metal(CERAMIC, 4)),
            ]),
        ])
    return Model(parts)


def resonance():
    # The two tines flex in opposite directions while the central sleeve rises.
    clip = anim.machine({}, frames=24, strokes={"Diaphragm": ((0, 1.25, 0), 2, -.25)})
    for name, sign in (("LeftTine", 1), ("RightTine", -1)):
        keys = [{"time": t, "delta": dict(zip("xyzw", quat("z", angle * sign))), "interpolationType": "linear"}
                for t, angle in enumerate([0, 3, 5, 6, 5, 3, 0, -3, -5, -6, -5, -3] * 2)]
        clip["nodeAnimations"][name] = anim._track(orientation=keys)
    return clip


@b.painter
def keyhole(face, w, h, seed, live):
    x, y = px.grid(w, h)
    u = abs(x - (w - 1) / 2)
    color = px.fill(w, h, CARBON, 1)
    color[(u > 5) | (y == h - 1), :3] = CARBON(3)
    mark = ((u < 2) & (y >= 1) & (y <= 3)) | ((u < 1) & (y >= 4) & (y <= 5))
    color[mark, :3] = CABLE_RED(4) if live else SCARLET(2)
    return color


def reader(live):
    """A storage latch opens when the reader detects a viewer or an inventory change."""
    case = sh.rounded(18, 10)
    shackle = []
    for label, sign in (("Left", -1), ("Right", 1)):
        x = sign * 5
        case[8 + x:10 + x, 3:7] = False
        shackle.extend([
            Box(label + "Arm", (x, 10, 0), size=(2, 10, 4), paint=metal(CERAMIC, 3)),
            Box(label + "Corner", (sign * 4, 15.5, 0), size=(2, 1, 4), paint=metal(CERAMIC, 3)),
        ])
    shackle.append(Box("Bridge", (0, 17, 0), size=(8, 2, 4), paint=metal(CERAMIC, 3)))
    return Model([
        *foot(22, 28, live, reader=True),
        Box("Back", (0, 3, -15), size=(16, 6, 2), paint=metal()),
        Box("Sensor", (0, 6.5, -15), size=(12, 1, 2), paint=metal(CERAMIC, 3)),
        *sh.slab("Case", case, 3, 10, metal(CARBON, 3), centre=(0, -3)),
        Box("Lock", (0, 6.5, 2.5), size=(14, 7, 1), shading="fullbright",
            paint={"front": keyhole(live), "*": b.solid(CARBON, 2)}),
        Box("Strip", (0, 10.5, -3), size=(6, 1, 2), shading="fullbright",
            paint=b.solid(CABLE_RED, 4 if live else 1)),
        Node("Shackle", (0, 3 if live else 0, -3), children=shackle),
    ])


def unlock():
    return stroke(8, Shackle=[(0, (0, -3, 0)), (4, (0, .4, 0)), (6, (0, -.2, 0)), (8, (0, 0, 0))])


def item(name, model, recipe, count=1, tilt=12, pitch=34):
    """Pack before tilting, so model-space painting stays registered to the carried parts."""
    key = "Signals_" + name
    tool = name == "Wire_Spool"
    if model.texture is None:
        model.pack()
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(model, yaw=-49 if tool else -30, pitch=pitch), COMMON / icon)
    grip = Node("Carried", rot=quat("x", tilt), children=model.nodes)
    model.nodes = [grip]
    low, high = model.bounds()
    size = round(min(1.5, 30 / max(high - low)), 4)
    grip.pos = tuple(np.array([0, 15 / size, 0]) - (low + high) / 2)
    b.write_report(key + "_Held", model, px.SIGNALS)
    return {
        "TranslationProperties": {k: f"signals.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Signals"], "Icon": icon,
        "IconProperties": {"Scale": .8 if tool else .6, "Rotation": [22.5, 45, 22.5],
                           "Translation": [0, -4 if tool else -12]},
        "PlayerAnimationsId": "Item" if tool else "Block",
        **b.held_item(b.SIGNALS, key, model), "Scale": float(size),
        "Recipe": {"Input": [{"ItemId": k, "Quantity": n} for k, n in recipe],
                   "OutputQuantity": count,
                   "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench",
                                         "Categories": ["Workbench_Tinkering"]}]},
    }


def poses(clip):
    """Check keyed turns and slides for seams, including the far end of each stroke."""
    frames = {}
    for node, track in clip["nodeAnimations"].items():
        for key in track["position"] + track["orientation"]:
            frames.setdefault(key["time"], {})[node] = tuple(key["delta"].values())
    return list(frames.values())


def block(name, hint, variants, motion, boxes, recipe, **held):
    key = "Signals_" + name
    clip_name = "Weighted_Press" if hint == "weight" else name
    clip_path = BLOCKS + clip_name + ".blockyanim"
    b.write_small_json(COMMON / clip_path, motion)
    states, meshes = {}, {}
    verify = poses(motion)
    for state, model in variants.items():
        active = state == "On" or state.startswith("Level")
        model.pack()
        label = name if state == "default" else f"{name}_{state}"
        b.write_report(label, model, px.SIGNALS, verify if active else ())
        mesh = model.to_json()
        # All brightnesses of a pressed pad share one model. Other devices
        # need a second mesh only when their end positions differ.
        path = next((path for path, saved in meshes.items() if saved == mesh), None)
        if path is None:
            path = BLOCKS + label + ".blockymodel"
            b.write_small_json(COMMON / path, mesh)
            meshes[path] = mesh
        texture = BLOCKS + label + ".png"
        save_png(model.texture, COMMON / texture)
        look = {"CustomModel": path, "CustomModelTexture": [{"Texture": texture, "Weight": 1}]}
        if active:
            assert sh.count_nodes(model.nodes) <= 143
            for target in motion["nodeAnimations"]:
                model.find(target)
            verify = ()  # further levels use the same stroke
            look.update(CustomModelAnimation=clip_path, Looping=not motion["holdLastKeyframe"],
                        Light={"Color": "#610" if hint == "weight" else "#912"})
        states[state] = look

    info = item(name, variants["default"], recipe, **held)
    info["BlockType"] = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        "VariantRotation": "NESW", "HitboxType": key,
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#3A4B60",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
        "BlockEntity": {"Components": {"InfiniteSignalSensor": {}}},
        "InteractionHint": "signals.interactionHints." + hint,
        "Interactions": {"Use": SENSE},
        **states.pop("default"), "State": {"Definitions": states},
    }
    write_json(b.SIGNALS / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(boxes))
    write_json(ITEMS / f"{key}.json", info)


def build_sensing():
    iron = ("Ingredient_Bar_Iron", 1)
    wire = ("Signals_Wire", 1)
    copper = ("Ingredient_Bar_Copper", 1)
    reel = item("Wire_Spool", spool(),
                [("Ingredient_Bar_Iron", 4), ("Signals_Wire", 3), ("Ingredient_Stick", 2)], tilt=0, pitch=25)
    reel.update(MaxStack=1, Interactions={"Secondary": SENSE})
    write_json(ITEMS / "Signals_Wire_Spool.json", reel)

    linked = ("default", "Linked", "On")
    for relay, name in ((False, "Wire_Post"), (True, "Wire_Relay")):
        width, depth, height = (12, 14, 6) if relay else (8, 13, 4)
        block(name, "relay" if relay else "post", {state: post(state, relay) for state in linked},
              post_motion(relay), [
                  ((-width, 0, -depth), (width, height, depth)), ((-4, 0, -16), (4, 2, 16)),
                  ((-6, height, -6), (6, 21, 6)),
              ], [("Signals_Wire_Post", 1), ("Signals_Repeater", 1), copper] if relay else [iron, wire])
    block("Tripwire_Hook", "hook", {state: hook(state) for state in linked}, trip_motion(), [
        ((-8, 0, -8), (8, 3, 8)), ((-5, 3, -5), (5, 7, 5)), ((-5, 7, -2), (5, 17, 2)),
    ], [iron, ("Ingredient_Stick", 1), ("Ingredient_Fibre", 2), wire], count=2, tilt=8, pitch=27)
    for heavy, weight in ((False, "Light"), (True, "Heavy")):
        levels = {f"Level{i}" if i else "default": plate(i, heavy) for i in range(16)}
        block(weight + "_Weighted_Pressure_Plate", "weight", levels, press(), [((-14, 0, -14), (14, 4, 14))],
              [("Signals_Pressure_Plate", 1), ("Ingredient_Bar_Iron" if heavy else "Ingredient_Bar_Gold", 2)],
              tilt=26, pitch=48)
    block("Vibration_Sensor", "vibration", {s: resonator(s) for s in ("default", "On", "Cooldown")},
          resonance(), [((-12, 0, -12), (12, 4, 12)), ((-10, 4, -5), (10, 17, 5))],
          [("Signals_Observer", 1), ("Ingredient_Crystal_Blue", 2), copper, wire])
    block("Trapped_Reader", "trapped", {"default": reader(False), "On": reader(True)}, unlock(), [
        ((-11, 0, -14), (11, 4, 14)), ((-8, 0, -16), (8, 7, -14)), ((-4, 0, 14), (4, 2, 16)),
        ((-9, 4, -8), (9, 11, 3)), ((-6, 11, -5), (6, 21, -1)),
    ], [("Signals_Comparator", 1), iron, copper, wire], pitch=28)
    spans()


if __name__ == "__main__":
    build_sensing()
