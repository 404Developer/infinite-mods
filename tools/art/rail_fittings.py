"""Rolling stock, station equipment and furnishings for the workshop railway."""

import json
import math

import numpy as np

import build as b
import railway as rail
from held_rails import held_track
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from infinite_art.render import render_icon
from railway import SIGNS, model, part

FOLDER = "Blocks/Infinite/Kinetic/Railway/"
SIDES = ((-1, "West"), (1, "East"))
ORIGIN = (0, 0, 0)
RECIPES = {
    "Station_Post": (1, ("Kinetic_Rail_Stop", 1), ("Kinetic_Plate_Iron", 1)),
    "Signal_Post": (1, ("Kinetic_Rail_Signal", 1), ("Kinetic_Plate_Iron", 1)),
    "Detector_Post": (1, ("Kinetic_Detector_Rail", 1), ("Kinetic_Plate_Iron", 1)),
    "Seat": (1, ("Wood_Planks", 2), ("Ingredient_Leather_Light", 1), ("Ingredient_Fibre", 2)),
    "Train_Controls": (1, ("Kinetic_Analog_Lever", 1), ("Kinetic_Riveted_Casing", 1),
                       ("Kinetic_Precision_Drive", 1)),
    "Rail_Timetable": (1, ("Ingredient_Fibre", 3), ("Kinetic_Plate_Copper", 1), ("Ingredient_Leather_Light", 1)),
    "Rail_Signal": (1, ("Kinetic_Rail", 1), ("Kinetic_Contact", 1), ("Ingredient_Crystal_Red", 1),
                    ("Kinetic_Plate_Bronze", 1)),
    "Workshop_Cart": (1, ("Kinetic_Shaft", 2), ("Kinetic_Plate_Iron", 2), ("Wood_Planks", 2)),
    "Chest_Cart": (1, ("Kinetic_Workshop_Cart", 1), ("Kinetic_Mobile_Chest", 1)),
    "Furnace_Cart": (1, ("Kinetic_Workshop_Cart", 1), ("Kinetic_Ember_Cage", 1)),
    "Train_Bogie": (1, ("Kinetic_Workshop_Cart", 1), ("Kinetic_Cogwheel", 2), ("Kinetic_Plate_Bronze", 2)),
    "Cart_Assembler": (1, ("Kinetic_Rail", 1), ("Kinetic_Cogwheel", 2), ("Kinetic_Plate_Iron", 2),
                       ("Kinetic_Contact", 1)),
    "Workshop_Door": (2, ("Kinetic_Plate_Iron", 3), ("Kinetic_Cogwheel", 1), ("Kinetic_Plate_Copper", 1)),
}


def common(path):
    return b.KINETIC / "Common" / path


def item_file(name):
    return b.KINETIC / f"Server/Item/Items/Infinite/Kinetic_{name}.json"


def public_item(name, body, pitch, yaw, *, grip=None, recipe=None):
    key = "Kinetic_" + name
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(body, pitch=pitch, yaw=yaw), common(icon))
    count, *ingredients = recipe or rail.recipe(RECIPES, name)
    return {
        "TranslationProperties": {attr: f"kinetic.items.{key}.{attr.lower()}" for attr in ("Name", "Description")},
        "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block",
        **(grip(key, body) if grip else b.held_item(b.KINETIC, key, body, miniature=True, center_height=True)),
        "Categories": ["Infinite.Logistics"],
        "Recipe": {
            "Input": [{("ResourceTypeId" if item == "Wood_Planks" else "ItemId"): item, "Quantity": n}
                      for item, n in ingredients],
            "OutputQuantity": count,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
    }


def display(name, pieces, parent):
    """Props share the parent icon and name. Their pivot must survive the trip through the item atlas."""
    key = "Kinetic_" + name
    body = model(pieces)
    rail.check(key, body)
    write_json(item_file(name), {
        "TranslationProperties": {"Name": f"kinetic.items.Kinetic_{parent}.name"},
        "Variant": True, "Icon": f"Icons/ItemsGenerated/Kinetic_{parent}.png",
        **b.held_item(b.KINETIC, key, body),
        "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
    })


def motion(offsets, frames):
    """Take each sliding part from its source offset to its modelled end position."""
    tracks = {}
    for name, start in offsets.items():
        keys = []
        for i in range(frames + 1):
            f = .5 - .5 * math.cos(math.pi * i / frames)
            keys.append(anim._offset(i, [v * (1 - f) for v in start]))
        tracks[name] = anim._track(position=keys)
    return {"formatVersion": 1, "duration": frames, "holdLastKeyframe": True, "nodeAnimations": tracks}


def poses(body, clip):
    tracks = clip["nodeAnimations"]
    assert all(body.find(key) for key in tracks)
    for i in range(len(next(iter(tracks.values()))["position"])):
        yield {key: tuple(row["position"][i]["delta"][c] for c in "xyz") for key, row in tracks.items()}


def block(name, states, build, hint, component=None, interaction="KineticRailUse", *, pitch=27, yaw=-33):
    """One mesh per distinct pose, one texture per finish and a collision profile for each physical state."""
    key = "Kinetic_" + name
    data = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#235CA3",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
        "InteractionHint": "kinetic.interactionHints." + hint,
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": interaction}]}},
    }
    if component:
        data["BlockEntity"] = {"Components": component}
    if name == "Cart_Assembler":
        # The compact clamp accepts a native cart on the same centre line as straight rail.
        data["Rail"] = {"Points": [{"Point": {"X": .5, "Y": .1, "Z": z},
                                    "Normal": {"X": 0, "Y": 1, "Z": 0}} for z in (0, 1)]}
    variants, meshes, paints, bounds = {}, {}, {}, {}
    for state in ("", *states):
        body, boxes, clip = build(state)
        suffix = "_" + state if state else ""
        base = FOLDER + name + suffix
        body.pack()
        b.write_report(key + suffix, body, px.KINETIC + (px.EMERALD, px.AMBER), poses(body, clip) if clip else ())
        lo, hi = body.bounds()
        height = 64 if name == "Workshop_Door" else 32
        half = 44 if name in ("Wide_Cart_Assembler", "Wide_Rail_Signal") else 16
        if name == "Standard_Cart_Assembler":
            half = 36
        assert np.all(lo >= np.array([-half, 0, -16]) - .001) and np.all(hi <= np.array([half, height, 16]) + .001)
        mesh = body.to_json()
        path = next((p for p, m in meshes.items() if m == mesh), None)
        if not path:
            path = base + ".blockymodel"
            b.write_small_json(common(path), mesh)
            meshes[path] = mesh
        image = next((p for p, t in paints.items() if np.array_equal(body.texture, t)), None)
        if not image:
            image = base + ".png"
            save_png(body.texture, common(image))
            paints[image] = body.texture
        hit = next((k for k, group in bounds.items() if boxes == group), None)
        if not hit:
            hit = key + suffix
            write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{hit}.json", hitbox_json(boxes))
            bounds[hit] = boxes
        look = {"CustomModel": path, "CustomModelTexture": [{"Texture": image, "Weight": 1}],
                "HitboxType": hit, "InteractionHitboxType": hit}
        if clip:
            b.write_small_json(common(base + ".blockyanim"), clip)
            look.update(CustomModelAnimation=base + ".blockyanim", CustomModelAnimationSpeed=1, Looping=False)
        if state:
            variants[state] = look
        else:
            data.update(look)
            grip = held_track if component and "KineticRail" in component else None
            item = public_item(name, body, pitch, yaw, grip=grip)
    data["State"] = {"Definitions": variants}
    item["BlockType"] = data
    write_json(item_file(name), item)


@b.painter
def quilt(face, w, h, seed, colour):
    """Diamond quilting with two rows of piping and recessed knots."""
    x, y = px.grid(w, h)
    a, d = (x + y + 2) % 8, (x - y + 2) % 8
    tones = np.select([(a == 0) | (d == 0), (a == 1) | (d == 7)], [1, 3], default=2)
    img = px.image(colour, tones)
    px.raised(img, colour, 0, 0, w - 1, h - 1, 4, 0)
    for y in range(4, h - 2, 4):
        for x in range(2 + y % 8, w - 2, 8):
            px.put(img, colour, 0, x, y)
            px.put(img, COPPER, 3, x, y + 1)
    return img


@b.painter
def nameplate(face, w, h, seed, on):
    img = px.fill(w, h, GRAPHITE, 1)
    px.raised(img, BRASS, 0, 0, w - 1, h - 1, 4, 1)
    for x in (1, w - 2):
        px.put(img, STEEL, 3, x, 2)
    for i in range(-3, 4):
        px.rect(img, TEAL if on else RED, 3, w // 2 + i, 1 + abs(i) // 3, w // 2 + i, 3 - abs(i) // 3)
    return img


@b.painter
def armrest(face, w, h, seed, fabric):
    """Stitch a pair of ivory chevrons towards +Z, the open end of the seat."""
    img = px.fill(w, h, fabric, 2)
    px.raised(img, fabric, 0, 0, w - 1, h - 1, 3, 1)
    px.rect(img, GRAPHITE, 1, 0, 3, w - 1, h - 1)
    for y in (h - 6, h - 3):
        px.put(img, IVORY, 3, 0, y)
        px.put(img, IVORY, 3, 1, y + 1)
        px.put(img, IVORY, 3, 2, y)
    return img


def chair(state, fabric=RED):
    """The padded seat meets the passenger mount at 12/32."""
    b._made[0] = 89000
    occupied = state == "Occupied"
    pieces = [
        *sh.slab("Pedestal", sh.rounded(18, 20), 0, 2, b.metal(GRAPHITE, 2)),
        part("Stand", (0, 4, -2), (10, 4, 8), COBALT),
        part("Collar", (0, 5.5, -2), (12, 1, 10), BRASS),
        part("Base", (0, 7, -2), (24, 2, 20), COPPER, top=rail.planking()),
        part("Piping", (0, 8.5, -1), (20, 1, 17), BRASS),
        part("Cushion", (0, 10.5, -1), (20, 3, 17), fabric, top=quilt(fabric)),
        part("ChairBack", (0, 19, -11), (20, 22, 3), COPPER, back=rail.planking()),
        part("Quilting", (0, 20, -8.5), (18, 16, 2), fabric, front=quilt(fabric)),
        part("Crown", (0, 30, -11.5), (24, 2, 5), BRASS),
        part("Headrest", (0, 29.5, -8), (16, 3, 2), fabric),
        part("Reservation", (0, 23.5, -13), (13, 5, 1), GRAPHITE, back=nameplate(occupied), lit=True),
    ]
    hit = [((-9, 0, -10), (9, 2, 10)), ((-6, 2, -7), (6, 6, 3)), ((-12, 6, -12), (12, 8, 8)),
           ((-10, 8, -9.5), (10, 12, 7.5)), ((-13, 8, -13), (13, 31, -7.5)),
           ((-6.5, 21, -14), (6.5, 26, -13))]
    moves = {}
    for s in SIGNS:
        x = 11.5 * s
        pieces += [
            part("Post", (x, 18.5, -11), (3, 21, 4), COBALT),
            part("Brace", (x, 12.5, 5), (3, 9, 3), STEEL),
            part("Grip", (x, 18, -1), (3, 2, 16), BRASS),
            part("GripPad", (x, 19.5, -2), (3, 1, 10), fabric, top=armrest(fabric)),
            part("Stud", (x, 23, -8.5), (2, 2, 1), BRASS),
            part("Catch", (x, 17.5, 7.5), (3, 3, 1), GRAPHITE),
            part("Lamp", (x, 17.5, 8.5), (2, 2, 1), TEAL if occupied else IVORY, lit=True),
        ]
        hit.append(((x - 1.5, 8, -9), (x + 1.5, 20, 9)))
    hit.append(((-3.5, 14, -15), (3.5, 21, -13)))
    pieces.append(Node("Ticket", (0, 16 if occupied else 19, -13.5), children=[
        part("Tab", (0, 0, 0), (7, 4, 1), BRASS), part("TicketStub", (0, 0, -.75), (5, 2, 1), IVORY)
    ]))
    moves["Ticket"] = (0, 3, 0)
    return model(pieces), hit, motion(moves, 12) if occupied else None


@b.painter
def timetable(face, w, h, seed):
    """A route drawn along the spine with a ruled time column and a conductor's punch."""
    img = px.image(IVORY, 2 + px.tiles(*px.grid(w, h), seed, 4, 2, .15))
    px.raised(img, IVORY, 0, 0, w - 1, h - 1, 3, 0)
    px.rect(img, COBALT, 2, 1, 1, w - 2, 4)
    for i in range(4):
        px.rect(img, IVORY, 3, 3 + i * 3, 2, 4 + i * 3, 3)
    px.rect(img, RED, 2, 4, 7, 4, 20)
    for i, y in enumerate((8, 12, 16, 20)):
        px.rect(img, COBALT, 2, 3, y - 1, 5, y + 1)
        px.put(img, IVORY, 3, 4, y)
        px.rect(img, GRAPHITE, 2, 7, y, 10 + i % 2, y)
        px.rect(img, RED if i == 1 else TEAL, 1, 13, y - 1, 14, y)
    return img


def ledger():
    b._made[0] = 88800
    return model([
        part("Cover", (0, 14, 0), (20, 28, 2), COBALT, back=rail.enamel()),
        part("Pages", (0, 14, 2), (16, 24, 2), IVORY, front=timetable()),
        part("Spine", (-9, 14, 2), (2, 24, 2), RED),
        part("Ribbon", (4, 1, 1.5), (3, 4, 1), RED),
        *[part("Ring", (-9, y, 1.5), (4, 2, 4), BRASS) for y in (5, 12, 19, 24)],
        *[part("Corner", (8, y, 1.5), (4, 2, 1), BRASS) for y in (1, 27)],
    ])


@b.painter
def shutter(face, w, h, seed, index, side, upper):
    """Continuous brass chevrons and kick plates across the nested slats."""
    x, y = px.grid(w, h)
    board = px.image(COBALT, 2 + px.tiles(x, y, seed, 2, 4, .3))
    px.raised(board, COBALT, 0, 0, w - 1, h - 1, 3, 0)
    u = (w - 1 - x if (side < 0) == (face == "front") else x) + index * w
    if upper:
        board[(y == 3) | (y == 4), :3] = BRASS(3)
    else:
        row = 5 + np.abs(7 - u)
        board[(y == row + 2), :3] = GRAPHITE(1)
        board[(y == row) | (y == row + 1), :3] = BRASS(3)
        board[(y == row) & (u % w != 0), :3] = BRASS(4)
        board[(y >= h - 9) & (y < h - 4), :3] = GRAPHITE(1)
        board[(y >= h - 9) & (y < h - 4) & ((u + y) % 6 < 3), :3] = COPPER(3)
    for y in (1, h - 2):
        px.put(board, STEEL, 3, 1, y)
    return board


def doorway(state):
    """Five interlocking steel leaves withdraw into each jamb, wholly within the door's footprint."""
    b._made[0] = 91000
    opened = state in ("Open", "Opening")
    pieces = [part("Lintel", (0, 63.5, 0), (32, 1, 16), BRASS)]
    moves = {}
    hit = [((-16, 63, -8), (16, 64, 8))]
    if state in ("", "Opening"):
        hit.append(((-13, 0, -5), (13, 63, 5)))
    for s, side in SIDES:
        x = 14.5 * s
        hit.append(((x - 1.5, 0, -9), (x + 1.5, 63, 9)))
        for d in SIGNS:
            pieces.extend([
                part("Jamb", (x, 31.5, d * 7), (3, 63, 2), GRAPHITE),
                part("JambEdge", (15 * s, 30.5, d * 8.5), (2, 49, 1), BRASS),
                part("Lock", (x, 58, d * 8.5), (3, 6, 1), COBALT),
                part("Light", (x, 58, d * 9.5), (2, 3, 1), TEAL if opened else RED, lit=True),
                part("Foot", (x, 3, d * 8.5), (3, 6, 1), STEEL),
            ])
        for i in range(5):
            name = side + "Leaf" + str(i)
            closed = s * (1.5 + 2.75 * i)
            lower = shutter(i, s, False)
            upper = shutter(i, s, True)
            leaf = [
                part("Panel", (0, 18, 0), (3, 36, 2), COBALT, front=lower, back=lower),
                part("Rail", (0, 37, 0), (3, 2, 2), BRASS),
                part("Rail", (0, 54, 0), (3, 2, 2), BRASS),
                part("Brow", (0, 59, 0), (3, 8, 2), COBALT, front=upper, back=upper),
                part("Mullion", (0, 45.5, 0), (2 if i in (0, 4) else 1, 15, 1), STEEL),
            ]
            # Door hardware sits on the outer faces of the stack and passes behind the end trim.
            if i in (0, 4):
                face = 1 if i == 0 else -1
                leaf.append(part("Pull", (0, 29, face * 1.5), (1, 10, 1), BRASS))
            moves[name] = (closed - x if opened else x - closed, 0, 0)
            pieces.append(Node(name, (x if opened else closed, 0, 4 - i * 2), children=leaf))
    # Twelve 30 Hz world ticks match 24 animation frames and the door motor sound.
    clip = motion(moves, 24) if state in ("Opening", "Closing") else None
    return model(pieces), hit, clip


@b.painter
def door_panel(face, w, h, seed, index):
    """One brass chevron running across a bank of ten sliding leaves."""
    x, y = px.grid(w, h)
    u = index * w + (w - 1 - x if face == "front" else x)
    img = px.image(COBALT, 2 + px.tiles(x, y, seed, 2, 4, .3))
    px.raised(img, COBALT, 0, 0, w - 1, h - 1, 3, 0)
    crest = 4 + np.abs(14 - u)
    img[y == crest + 3, :3] = GRAPHITE(1)
    img[(y >= crest) & (y <= crest + 2), :3] = BRASS(3)
    img[(y == crest) & (x == 1), :3] = BRASS(4)
    img[(y >= h - 9) & (y < h - 4), :3] = GRAPHITE(1)
    img[(y >= h - 9) & (y < h - 4) & ((u + y) % 6 < 3), :3] = COPPER(3)
    for row in (1, h - 2):
        px.put(img, STEEL, 3, 1, row)
    return img


@b.painter
def door_header(face, w, h, seed):
    """Two brass runners and a recessed track, continuous across the middle joint."""
    x, y = px.grid(w, h)
    edge = np.minimum(y, h - 1 - y)
    img = px.image(COBALT, 2 + px.tiles(x, y, seed, 4, 2, .3))
    for depth, ramp, tone in ((0, BRASS, 4), (1, BRASS, 2), (2, GRAPHITE, 0),
                              (3, STEEL, 3), (4, STEEL, 1), (5, GRAPHITE, 0)):
        img[edge == depth, :3] = ramp(tone)
    for at in (3, w - 5):
        for row in (7, h - 9):
            px.rivet(img, at, row, BRASS)
    return img


@b.painter
def door_seal(face, w, h, seed):
    """The leading edge becomes a recessed, bolted channel when the leaves are parked."""
    x, y = px.grid(w, h)
    edge = np.minimum(x, w - 1 - x)
    img = px.image(GRAPHITE, 1 + px.tiles(x, y, seed, 2, 4, .25))
    img[edge == 0, :3] = GRAPHITE(0)
    img[edge == 2, :3] = STEEL(3)
    img[edge == 3, :3] = STEEL(1)
    img[edge == 4, :3] = GRAPHITE(0)
    for row in (3, 21, 41, 56):
        px.rect(img, COBALT, 2, 5, row, w - 6, row + 3)
        px.raised(img, COBALT, 5, row, w - 6, row + 3, 3, 0)
        for at in (6, w - 8):
            px.rivet(img, at, row + 1, BRASS)
    return img


# Turn the outside post from -X to the end selected in each block's own axes.
DOOR_TURNS = {"Left": 0, "Right": 180, "CrossLeft": -90, "CrossRight": 90}
DOOR_PHASES = ("Closed", "Opening", "Open", "Closing")


def paired_door(end, phase):
    """A single bank stacks in the outer four texels, with no fixed post at the join."""
    b._made[0] = 91300
    opened = phase in ("Opening", "Open")
    angle = DOOR_TURNS[end]
    turn = quat("y", angle)

    def rotate(p):
        x, y, z = p
        for _ in range((angle // 90) % 4):
            x, z = z, -x
        return x, y, z

    hit = [((-16, 63, -14), (16, 64, 14)), ((-16, 0, -15), (-12, 63, 15))]
    if phase in ("Closed", "Opening"):
        hit.append(((-12, 0, -11), (16, 63, 11)))
    boxes = []
    for lower, upper in hit:
        a, d = rotate(lower), rotate(upper)
        boxes.append((tuple(map(min, a, d)), tuple(map(max, a, d))))

    frame = [
        part("Lintel", (0, 63.5, 0), (32, 1, 28), BRASS, top=door_header(), bottom=door_header()),
        part("Stop", (-14.5, 31.5, 0), (3, 63, 2), GRAPHITE),
    ]
    for side in SIGNS:
        frame += [
            part("Jamb", (-14, 31.5, side * 13), (4, 63, 2), GRAPHITE),
            part("JambEdge", (-15, 30.5, side * 14.5), (2, 49, 1), BRASS),
            part("Lock", (-14, 58, side * 14.5), (4, 6, 1), COBALT),
            part("Light", (-14, 58, side * 15.5), (2, 3, 1), TEAL if opened else RED, lit=True),
            part("Foot", (-14, 3, side * 14.5), (4, 6, 1), STEEL),
        ]
    pieces = [sh.turned_node(p, turn) for p in frame]
    moves = {}
    for i in range(10):
        # The two faces nest on either side of the stop. A .2 texel overlap
        # between consecutive leaves keeps the shut door light-tight.
        closed = 13.5 - i * 2.8
        parked = -14.5
        leaf = []
        front, back = door_panel(i), door_panel(i)
        upper = shutter(i, -1, True)
        for side in SIGNS:
            z = side * (10.5 - i)
            leaf += [
                part("Panel", (0, 18, z), (3, 36, 1), COBALT, front=front, back=back),
                part("Rail", (0, 37, z), (3, 2, 1), BRASS),
                part("Rail", (0, 54, z), (3, 2, 1), BRASS),
                part("Brow", (0, 59, z), (3, 8, 1), COBALT, front=upper, back=upper),
                part("Mullion", (0, 45.5, z), (2 if i in (0, 9) else 1, 15, 1), STEEL),
            ]
            if i == 0:
                leaf.append(part("Pull", (0, 29, side * 11.5), (2, 10, 1), BRASS))
        if i == 0:
            # The seal travels with the leading leaf. It is never a fixed middle post.
            leaf.append(part("Seal", (2, 31.5, 0), (1, 63, 22), GRAPHITE, right=door_seal()))
        name = f"Leaf{i}"
        moves[name] = rotate((closed - parked if opened else parked - closed, 0, 0))
        pieces.append(Node(name, rotate((parked if opened else closed, 0, 0)),
                           children=[sh.turned_node(p, turn) for p in leaf]))
    assert sh.count_nodes(pieces) <= 143
    clip = motion(moves, 24) if phase in ("Opening", "Closing") else None
    return model(pieces), boxes, clip


def workshop_door():
    pairs = {end + phase: (end, phase) for end in DOOR_TURNS for phase in DOOR_PHASES}

    def pose(state):
        return paired_door(*pairs[state]) if state in pairs else doorway(state)

    block("Workshop_Door", ("Opening", "Open", "Closing", *pairs), pose, "workshopDoor",
          {"KineticWorkshopDoor": {}}, "KineticWorkshopDoorUse", pitch=11, yaw=-23)

    def targets(data):
        # Keep the F target at the door plane even after the leaves clear it.
        variants = data["State"]["Definitions"]
        for prefix in ("", *DOOR_TURNS):
            closed = variants[prefix + "Closed"] if prefix else data
            for phase in ("Open", "Closing"):
                variants[prefix + phase]["InteractionHitboxType"] = closed["HitboxType"]

    b.edit_item(b.KINETIC, "Kinetic_Workshop_Door", targets)


ASPECTS = (RED, px.AMBER, px.EMERALD)
LAMP_STOPS = (-7, 0, 7)


@b.painter
def aspect(face, w, h, seed, row):
    """Five-texel glass. Read stop, caution and proceed by the mark as well as colour and position."""
    assert w == h == 5
    if row is None:
        glass = px.fill(w, h, GRAPHITE, 0)
        px.raised(glass, GRAPHITE, 0, 0, 4, 4, 1, 0)
        px.put(glass, GRAPHITE, 2, 1, 1)
        return glass
    colour = ASPECTS[row]
    glass = px.fill(w, h, colour, 2)
    px.raised(glass, colour, 0, 0, 4, 4, 3, 1)
    if row == 0:
        px.rect(glass, IVORY, 3, 1, 2, 3, 2)
    elif row == 1:
        px.rect(glass, IVORY, 3, 2, 0, 2, 2)
        px.put(glass, IVORY, 3, 2, 4)
    else:
        for x in range(5):
            px.put(glass, IVORY, 3, x, 1 + abs(x - 2))
    return glass


@b.painter
def slide_guide(face, w, h, seed):
    """Two enamel edges, a dark slot and brass stops for the side repeater."""
    img = px.fill(w, h, GRAPHITE, 0)
    for y in (0, h - 1):
        px.rect(img, COBALT, 2, 0, y, w - 1, y)
        for x in (3, 10, 17):
            px.put(img, BRASS, 3, x, y)
    for y in (1, h - 2):
        px.rect(img, STEEL, 1, 0, y, w - 1, y)
    return img


@b.painter
def direction(face, w, h, seed):
    plate = px.fill(w, h, COBALT, 1)
    for x in range(w):
        y = 1 + int(abs(x - 2.5))
        px.rect(plate, IVORY, 3, x, y, x, y + 1)
    px.rect(plate, IVORY, 3, 2, 2, 3, h - 2)
    return plate


def signal(state):
    """Low signal box between the rails. Outboard repeaters remain visible past the cab."""
    b._made[0] = 92200
    row = ("", "Approach", "Clear").index(state)
    active = ASPECTS[row]
    marker = aspect(row)
    pieces = rail.sleepers(6) + rail.rails(6, False) + [
        part("Cabinet", (0, 3, -3), (24, 2, 14), COBALT),
        part("Direction", (0, 3, 9), (6, 2, 10), COBALT, top=direction()),
        part("Guide", (0, 4.5, -6.5), (21, 1, 5), GRAPHITE, top=slide_guide()),
        Node("Shoe", (LAMP_STOPS[row], 5.5, -6.5), children=[
            part("Repeater", ORIGIN, (5, 1, 5), active, top=marker, lit=True),
        ]),
    ]
    for i, x in enumerate(LAMP_STOPS):
        on = row == i
        pieces += [
            part("Rim", (x, 4.5, -.5), (7, 1, 7), BRASS if on else GRAPHITE),
            part("Lens", (x, 5.5, -.5), (5, 1, 5), active if on else GRAPHITE,
                 top=marker if on else aspect(None), lit=on),
        ]
    for s in SIGNS:
        x = 41 * s
        pieces += [
            part("Footing", (x, 3, 0), (6, 2, 24), GRAPHITE),
            part("Case", (x, 6.5, 0), (6, 5, 18), COBALT),
            part("Band", (x, 9.5, 0), (6, 1, 18), BRASS),
            part("Cap", (x, 10.5, 0), (5, 1, 5), active, top=marker, lit=True),
            part("SideLamp", (x, 4.5, 11 * s), (5, 1, 2), active, lit=True),
        ]
        for side in SIGNS:
            pieces += [
                part("Lamp", (x, 6.5, 9.5 * side), (5, 5, 1), active, front=marker, back=marker, lit=True),
                part("Visor", (x, 9.5, 10 * side), (6, 1, 2), BRASS),
            ]
    body = model(pieces)
    hit = rail.surfaces(6, body) + [
        ((-12, 2, -10), (12, 4, 4)), ((-3, 2, 4), (3, 4, 14)),
        ((-10.5, 4, -9), (10.5, 6, 3)),
    ]
    travel = LAMP_STOPS[0] - LAMP_STOPS[row]
    return body, hit, motion({"Shoe": (travel, 0, 0)}, 6) if travel else None


@b.painter
def chequer(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.fill(w, h, GRAPHITE, 1)
    img[(x + y) % 6 < 3, :3] = BRASS(3)
    px.raised(img, GRAPHITE, 0, 0, w - 1, h - 1)
    return img


def cart_works(state, *, guide=40, track=None):
    """The two padded sliding clamps meet the outer edges of the bolster below the deck."""
    b._made[0] = 92600
    locked = state == "On"
    lamp = RED if locked else TEAL
    pieces = (track() if track else rail.sleepers(7) + rail.rails(7, False)) + [
        part("LockBed", (0, 3, 0), (24, 2, 20), GRAPHITE),
        part("Control", (0, 4.5, 0), (12, 1, 14), COBALT),
        part("LockLight", (0, 5.5, 0), (6, 1, 6), lamp, top=rail.glass(lamp), lit=True),
    ]
    moves = {}
    for s, side in SIDES:
        jaw = side + "Jaw"
        pieces += [
            part("Warning", (s * 9, 4.5, 0), (6, 1, 18), BRASS, top=chequer()),
            part("Anvil", (s * (guide + 1), 3.5, 0), (6, 3, 20), COBALT),
            part("Guide", (s * guide, 6.5, 0), (8, 3, 18), STEEL),
            part("Gearbed", (s * guide, 8.5, 0), (8, 1, 14), GRAPHITE),
            Node(jaw, (s * (guide + (-2 if locked else 2)), 9, 0), children=[
                part("Shoe", (0, .5, 0), (4, 1, 13), BRASS),
                part("Jaw", (0, 8, 0), (2, 14, 10), COBALT),
                part("Gripper", (-1.5 * s, 12.5, 0), (1, 5, 6), GRAPHITE),
                part("Lid", (0, 15.5, 0), (4, 1, 10), BRASS, top=chequer()),
                part("Badge", (1.5 * s, 8, 0), (1, 10, 6), GRAPHITE, left=chequer(), right=chequer()),
                *[part("Indicator", (0, 11, z * 5.5), (2, 4, 1), lamp, lit=True) for z in SIGNS],
            ]),
        ]
        for z in SIGNS:
            pieces.append(part("Ram", (guide * s, 8.5, 7.5 * z), (8, 1, 1), BRASS))
        moves[jaw] = (4 * s, 0, 0)
    body = model(pieces)
    # Only the floor plate is interactive. The outside jaws sit in the neighbouring cells.
    hit = rail.surfaces(7, body) + [((-12, 2, -10), (12, 5, 10)), ((-3, 5, -3), (3, 6, 3))]
    return body, hit, motion(moves, 12) if locked else None


# The display origin is eight texels above the ties' floor. The top of each
# running rail is at four. A seven-texel tyre puts the axle at eleven.
AXLE_Y = 3
AXLE_SPACING = 8
TREAD_CENTER = 31


@b.painter
def spider(face, w, h, seed, offset, width, depth):
    """Six recessed spokes and a white timing stripe on the outside of the wheel."""
    x, row = px.grid(w, h)
    y = offset + ((x + .5) / w - .5) * width
    z = ((row + .5) / h - .5) * depth
    r = np.hypot(y, z)
    spoke = np.cos(6 * np.arctan2(y, z))
    img = px.image(STEEL, np.where(y > 0, 4, 2))
    img[r < 5.8, :3] = GRAPHITE(0)
    img[(r < 5.2) & (spoke > -.15), :3] = COPPER(3)
    img[(r < 5.2) & (spoke > .65), :3] = BRASS(3)
    img[(r < 5.6) & (r >= 4.5), :3] = RED(3)
    img[(z < -4) & (np.abs(y) < 1), :3] = IVORY(3)
    img[r < 2.7, :3] = GRAPHITE(2)
    return img


def wheel_band(name, inner, outer, profile, *, spokes=None):
    """Concentric stepped discs. Constrain the corners as well as the flats during a full turn."""
    pieces = []
    start = 0
    for end, half in profile:
        for side in SIGNS if start else (0,):
            width = end - start if start else 2 * end
            offset = side * (start + end) / 2
            top = spokes(offset, width, 2 * half) if spokes else b.plain(GRAPHITE, tone=2)
            pieces.append(part(name, (offset, (inner + outer) / 2, 0),
                               (width, outer - inner, 2 * half), STEEL, tone=2, top=top))
        start = end
    return pieces


def wheelset():
    """Both wheels turn with the shaft. The deeper guide lips run inside the rails."""
    b._made[0] = 93200
    inner = TREAD_CENTER - 2.5
    pieces = [part("Shaft", ORIGIN, (2 * (inner - 2), 3, 3), STEEL)]
    for s in SIGNS:
        pieces.append(sh.standing("Wheel", ORIGIN, "-X" if s < 0 else "+X", [
            *wheel_band("Flange", inner - 2, inner,
                        ((1, 7.875), (4, 6.9), (6, 5.125), (7.875, 1))),
            *wheel_band("Tyre", inner, inner + 5,
                        ((1.125, 6.9), (3.375, 6.125), (5.625, 4.125), (6.85, 1.4)), spokes=spider),
            part("Journal", (0, 34.5, 0), (4, 2, 4), BRASS),
            part("Balance", (0, 34.5, 3), (6, 2, 2), RED),
            part("Crankpin", (0, 34.5, -3), (2, 2, 2), IVORY),
        ]))
    return pieces


@b.painter
def suspension(face, w, h, seed):
    """Layered steel leaves between a pair of copper hangers."""
    img = px.fill(w, h, GRAPHITE, 0)
    for row in range(3):
        px.rect(img, STEEL, 3 - row, 2 + row * 2, 1 + row, w - 3 - row * 2, 1 + row)
        px.put(img, STEEL, 2 - row, 1 + row * 2, row)
        px.put(img, STEEL, 2 - row, w - 2 - row * 2, row)
    for x in (0, w - 2):
        px.rivet(img, x, 1, COPPER)
    return img


@b.painter
def kingpin(face, w, h, seed):
    """Machined brass turntable in a riveted steel bed, with arrows towards the headlamps."""
    x, y = px.grid(w, h)
    a, d = x + .5 - w / 2, y + .5 - h / 2
    r = np.hypot(a, d)
    img = px.image(STEEL, 1 + px.tiles(x, y, seed, 3, 2, .35))
    px.raised(img, STEEL, 0, 0, w - 1, h - 1, 3, 0)
    img[r < 10.8, :3] = GRAPHITE(0)
    img[r < 9.8, :3] = BRASS(3)
    img[(r < 9.8) & (d > 0), :3] = BRASS(2)
    img[(r < 7.1) & (r > 4.3), :3] = COBALT(2)
    img[(r < 5.5) & (r > 4.3), :3] = COBALT(0)
    img[r < 3, :3] = GRAPHITE(1)
    img[r < 2, :3] = STEEL(3)
    for angle in range(0, 360, 45):
        px.rivet(img, round(w / 2 - 1 + 8.5 * math.sin(math.radians(angle))),
                 round(h / 2 - 1 + 8.5 * math.cos(math.radians(angle))), STEEL)
    for at in (3, w - 4):
        for v in (2, h - 4):
            px.rivet(img, at - 1, v)
        for dx in range(-2, 3):
            for v in (12, 16):
                px.rect(img, IVORY, 3, at + dx, v - abs(dx), at + dx, v + 1 - abs(dx))
    return img


@b.painter
def beam_face(face, w, h, seed, colour):
    """A deep, fluted buffer beam with bolted end plates and a central drawbar socket."""
    x, y = px.grid(w, h)
    edge = np.minimum(x, w - 1 - x)
    img = px.image(colour, 2 + px.tiles(x, y, seed, 4, 2, .45))
    px.raised(img, colour, 0, 0, w - 1, h - 1, 4, 0)
    for at in (1, w - 3, w // 2 - 7, w // 2 + 5):
        px.rivet(img, at, 2, BRASS)
    img[(edge > 3) & (edge < 11) & (y == 2), :3] = colour(0)
    img[(edge > 3) & (edge < 11) & (y == 3), :3] = colour(3)
    px.rect(img, GRAPHITE, 0, w // 2 - 4, 1, w // 2 + 3, h - 2)
    return img


def frame(bogie, paint=None):
    """Journal boxes hang from two transverse beams. Both car types accept the same top saddle."""
    b._made[0] = 93600 if bogie else 94000
    enamel = paint or (COBALT if bogie else RED)
    pieces = [
        part("Keel", (0, 9, 0), (12, 4, 26), GRAPHITE),
        part("Carrier", (0, 11.5, 0), (70, 1, 26), STEEL),
        part("Bolster", (0, 14, 0), (56, 4, 26), enamel),
        *sh.slab("Deck", sh.rounded(72, 28, (3, 2, 1)), 16, 18, b.metal(enamel)),
        part("PivotBed" if bogie else "CartBed", (0, 19, 0), (34, 2, 26), STEEL if bogie else COPPER,
             top=kingpin() if bogie else rail.planking()),
    ]
    for s in SIGNS:
        z = AXLE_SPACING * s
        pieces += [
            part("Crossbeam", (0, 6.5, z), (50, 1, 10), STEEL),
            part("Beam", (0, 13, 14 * s), (40, 6, 2), enamel,
                 front=beam_face(enamel), back=beam_face(enamel)),
            part("Hitch", (0, 13, 15.5 * s), (6, 4, 1), STEEL),
            part("Spring", (31 * s, 14, 0), (6, 4, 24), GRAPHITE,
                 left=suspension(), right=suspension()),
            part("SpringClip", (35 * s, 14, 0), (2, 4, 6), BRASS),
            part("Plank", (25 * s, 19, 0), (16, 2, 26), COPPER, top=rail.planking()),
            part("RubRail", (34.5 * s, 19, 0), (3, 2, 22), BRASS),
            part("Sill", (0, 19, 13.5 * s), (66, 2, 1), enamel),
        ]
        for side in SIGNS:
            x = 21 * side
            # The display's +Z end is the visible nose, matching the cab console.
            lamp = IVORY if s > 0 else RED
            pieces += [
                part("Transom", (12 * side, 9, z), (8, 4, 10), enamel),
                part("BearingCap", (x, -.5, z), (8, 1, 10), STEEL),
                *[part("Hanger", (x, 3, z + k), (8, 6, 2), GRAPHITE) for k in (-4, 4)],
                part("Bracket", (x, 9, z), (8, 4, 10), enamel),
                part("Lantern", (23 * side, 13.5, 14 * s), (6, 5, 2), GRAPHITE),
                part("Light", (23 * side, 13.5, 15.5 * s), (4, 3, 1), lamp,
                     front=rail.glass(lamp), back=rail.glass(lamp), lit=True),
            ]
    return pieces


@b.painter
def walkway(face, w, h, seed):
    """Step plates on both sides of a mounted chair show the same heading as its armrests."""
    img = rail.boards(w, h, seed)
    for at in (9, w - 10):
        px.rect(img, GRAPHITE, 0, at - 5, 2, at + 5, h - 3)
        px.raised(img, BRASS, at - 5, 2, at + 5, h - 3, 3, 1)
        for y in (4, h - 6):
            for x in (at - 4, at + 3):
                px.rivet(img, x, y, STEEL)
        for y in (8, 10, 22, 24):
            px.rect(img, STEEL, 2, at - 3, y, at + 3, y)
        for x in range(-3, 4):
            for y in (15, 20):
                px.rect(img, IVORY, 3, at + x, y - abs(x), at + x, y + 1 - abs(x))
    return img


def riser():
    """A broad load plate with bolted corner cleats, flush with a floor or a direct seat."""
    b._made[0] = 94300
    pieces = [
        part("ThrustPad", (0, 21, 0), (60, 2, 24), GRAPHITE),
        part("LoadPlate", (0, 23, 0), (68, 2, 32), COBALT, top=walkway()),
    ]
    for s in SIGNS:
        pieces += [
            part("Rail", (35 * s, 23, 0), (2, 2, 28), BRASS),
            part("Stripe", (0, 21, 13 * s), (60, 2, 2), STEEL),
            *[part("Cleat", (32 * s, 21, z), (4, 2, 8), BRASS) for z in (-8, 8)],
        ]
    return pieces


def rolling_stock(bogie, mounted=False, paint=None, kit=()):
    parts = frame(bogie, paint)
    parts.extend(kit)
    if mounted:
        parts.extend(riser())
    for name, z in (("Leading", -AXLE_SPACING), ("Trailing", AXLE_SPACING)):
        center = (0, AXLE_Y, z)
        parts.append(Node(name, center, children=wheelset()))
    return model(parts)


def workshop_cart():
    name = "Workshop_Cart"
    body = rolling_stock(False)
    roll = [{key: quat("x", a) for key in ("Leading", "Trailing")} for a in (15, 30, 45, 60, 90)]
    rail.check(name, body, roll)
    item = public_item(name, body, 24, -53)
    item["MaxStack"] = 16
    write_json(item_file(name), item)
    import compact_rail
    display(name + "_Frame", compact_rail.frame(False), name)
    service_carts()
    packed_cart()
    train_casing()
    fallen_frame()
    trackside()


def trackside():
    """Compact equipment built on the same bolted foot, without running rails."""
    b._made[0] = 96410

    def base(enamel):
        out = [
            part("Foot", (0, 1, 0), (18, 2, 14), GRAPHITE),
            part("Pedestal", (0, 3, 0), (12, 2, 10), enamel),
            part("Collar", (0, 4.5, 0), (10, 1, 8), BRASS),
        ]
        for side in SIGNS:
            for end in SIGNS:
                out.append(part("Bolt", (side * 7, 2.5, end * 5), (2, 1, 2), STEEL))
        return out

    def station(state):
        out = base(RED)
        board = rail.board(state or "Load")
        out.extend([
            part("Pillar", (0, 10, 0), (6, 10, 6), RED, left=rail.louvers(), right=rail.louvers()),
            part("Crown", (0, 15.5, 0), (12, 1, 8), BRASS),
            part("Sign", (0, 20, 0), (24, 8, 6), COBALT, front=board, back=board),
            part("Eave", (0, 24.5, 0), (28, 1, 12), BRASS),
            part("Roof", (0, 26, 0), (26, 2, 10), RED),
            part("Ridge", (0, 27.5, 0), (22, 1, 6), GRAPHITE),
        ])
        for side in SIGNS:
            out.extend([
                part("Rivet", (side * 11, 20, 0), (2, 2, 7), IVORY),
                part("Stop", (side * 12.5, 20, 0), (1, 8, 8), BRASS),
            ])
        return model(out), [((-9, 0, -7), (9, 5, 7)), ((-3, 5, -3), (3, 15, 3)),
                            ((-14, 15, -6), (14, 28, 6))], None

    def semaphore(state):
        row = ("", "Approach", "Clear").index(state)
        out = base(COBALT)
        out.extend([
            part("Mast", (0, 7.5, 0), (4, 5, 4), STEEL),
            part("Signal", (0, 20, 0), (9, 20, 5), GRAPHITE),
            part("Cap", (0, 30.5, 0), (11, 1, 8), COBALT),
        ])
        for i in range(3):
            y = 26 - 6 * i
            paint = aspect(i if i == row else None)
            for side in SIGNS:
                out.extend([
                    part("Hood", (0, y + 3, side * 4), (9, 1, 3), BRASS if i == row else COBALT),
                    part("Glass", (0, y, side * 3), (5, 5, 1), ASPECTS[i] if i == row else GRAPHITE,
                         front=paint, back=paint, lit=i == row),
                ])
        return model(out), [((-9, 0, -7), (9, 5, 7)), ((-2, 5, -2), (2, 10, 2)),
                            ((-5.5, 10, -5.5), (5.5, 31, 5.5))], None

    def observer(state):
        active = state == "Active"
        lens = px.EMERALD if active else BRASS
        out = base(TEAL)
        out.extend([
            part("Core", (0, 10, 0), (8, 10, 8), GRAPHITE),
            part("Shoulder", (0, 15.5, 0), (12, 1, 12), TEAL),
            part("Beacon", (0, 20, 0), (8, 8, 8), lens, lit=active),
            part("Shade", (0, 25, 0), (12, 2, 12), TEAL),
            part("Key", (0, 27, 0), (6, 2, 6), BRASS),
        ])
        for i in range(3):
            out.append(part("Coil", (0, 6.5 + 3 * i, 0), (10, 2, 10), COPPER))
        for side in SIGNS:
            for end in SIGNS:
                out.append(part("Guard", (side * 4.5, 20, end * 4.5), (1, 8, 1), BRASS))
        return model(out), [((-9, 0, -7), (9, 5, 7)), ((-6, 5, -6), (6, 26, 6)),
                            ((-3, 26, -3), (3, 28, 3))], None

    for name, kind, states, draw in [
        ("Station_Post", 5, ("Load", "Unload", "Waiting", "Active", "Blocked"), station),
        ("Signal_Post", 6, ("Approach", "Clear"), semaphore),
        ("Detector_Post", 4, ("Active",), observer),
    ]:
        block(name, states, draw, "trackside", {"KineticRailPost": {"Kind": kind}})


def fallen_frame():
    """An interaction surface under the existing wagon display, with no second frame or rail item."""
    write_json(item_file("Derailed_Frame"), {
        "TranslationProperties": {"Name": "kinetic.items.Kinetic_Derailed_Frame.name",
                                  "Description": "kinetic.items.Kinetic_Derailed_Frame.description"},
        "Variant": True, "Icon": "Icons/ItemsGenerated/Kinetic_Train_Casing.png",
        "PlayerAnimationsId": "Block",
        "BlockType": {
            "Material": "Solid", "DrawType": "Empty", "Opacity": "Transparent", "VariantRotation": "NESW",
            "HitboxType": "Kinetic_Rail", "InteractionHitboxType": "Kinetic_Rail",
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#8C8F94",
            "Gathering": {"Breaking": {"GatherType": "Benches", "DropList": "Empty"}},
            "BlockEntity": {"Components": {"KineticRail": {"Wreck": True}}},
            "InteractionHint": "kinetic.interactionHints.derailed",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticRailUse"}]}},
        },
    })


def train_casing():
    """A boxed running gear kit with flanged corners, adjustable shoes and a brass gauge scale."""
    b._made[0] = 94830
    pieces = [
        part("Sleeve", (0, 16, 0), (26, 20, 26), TEAL),
        part("Base", (0, 5, 0), (32, 4, 32), GRAPHITE),
        part("Rim", (0, 26, 0), (30, 4, 30), BRASS),
        part("Cap", (0, 29, 0), (26, 2, 26), STEEL),
        part("Scale", (0, 16, -13.5), (18, 8, 1), IVORY),
        part("Pointer", (0, 16, -14.5), (2, 8, 1), RED),
    ]
    for side in SIGNS:
        pieces.extend([
            part("Foot", (10 * side, 2, 0), (6, 4, 28), STEEL),
            part("Bolt", (10 * side, 30, 0), (4, 2, 4), BRASS),
            part("Mark", (6 * side, 18, -14.5), (2, 4, 1), GRAPHITE),
            part("Grip", (14.5 * side, 15, 0), (3, 8, 18), COPPER),
        ])
        for end in SIGNS:
            pieces.append(part("Corner", (12 * side, 16, 12 * end), (4, 18, 4), GRAPHITE))
    body = model(pieces)
    rail.check("Train_Casing", body)
    item = public_item("Train_Casing", body, 28, -34, recipe=(
        1, ("Kinetic_Train_Bogie", 1), ("Kinetic_Riveted_Casing", 1), ("Kinetic_Plate_Iron", 2), ("Kinetic_Plate_Brass", 1)))
    item["MaxStack"] = 16
    write_json(item_file("Train_Casing"), item)


def packed_cart():
    """This shell cannot be fed to a recipe that calls for an empty frame."""
    name = "Packed_Cart"
    parcels = [
        part("Parcel", (0, 30, 0), (46, 20, 20), BRASS),
        *[part("Cord", (15 * s, 30, 0), (3, 22, 22), IVORY) for s in SIGNS],
        part("Band", (0, 30, 0), (48, 3, 21), IVORY),
        part("Seal", (0, 30, -11.5), (9, 9, 2), RED),
        part("Label", (-8, 36, -11), (8, 4, 2), IVORY),
    ]
    body = rolling_stock(False, kit=parcels)
    rail.check(name, body)
    item = public_item(name, body, 24, -53, recipe=(1,))
    item.pop("Recipe")
    item.pop("Categories")
    item["MaxStack"] = 1
    write_json(item_file(name), item)


def service_carts():
    """Low saloon fittings distinguish the two cart kits in hand. Keep the deck clear for glued loads."""
    import compact_rail
    trunk = [
        part("Trunk", (0, 27, 0), (36, 14, 20), COPPER),
        part("Lid", (0, 36, 0), (38, 4, 22), TEAL),
        part("Catch", (0, 33, -11), (6, 8, 2), BRASS),
        *[part("Binding", (13 * s, 29.5, 0), (3, 19, 24), STEEL) for s in SIGNS],
    ]
    stove = [
        part("Firebox", (0, 29, 0), (26, 18, 20), GRAPHITE),
        part("Mouth", (0, 28, -11), (20, 10, 2), RED),
        part("Glow", (0, 26, -12.5), (18, 4, 1), BRASS),
        *[part("Grate", (6 * s, 28, -13.5), (2, 12, 1), STEEL) for s in (-1, 0, 1)],
        part("Crown", (0, 39, 0), (28, 2, 22), COPPER),
        part("Flue", (-6, 44, 0), (8, 8, 8), GRAPHITE),
        part("Lip", (-6, 49, 0), (10, 2, 10), BRASS),
    ]
    for name, paint, kit in (("Chest_Cart", TEAL, trunk), ("Furnace_Cart", GRAPHITE, stove)):
        body = rolling_stock(False, paint=paint, kit=kit)
        rail.check(name, body)
        item = public_item(name, body, 24, -53)
        item["MaxStack"] = 16
        write_json(item_file(name), item)
        display(name + "_Frame", compact_rail.frame(False, paint), name)


def rail_contact():
    """Only the model's runtime bounding box should appear on a moving train."""
    path = "Items/Infinite/Kinetic/Railway/Contact"
    contact = Model([Box("Contact", size=(1, 1, 1), hidden=True, faces=())])
    contact.texture = np.zeros((32, 32, 4))
    contact.save(common(path + ".blockymodel"), common(path + ".png"))
    write_json(b.KINETIC / "Server/Models/Infinite/Kinetic_Rail_Contact.json", {
        "Model": path + ".blockymodel", "Texture": path + ".png",
        "HitBox": {"Min": {"X": -.5, "Y": 0, "Z": -.5}, "Max": {"X": .5, "Y": .125, "Z": .5}},
        "EyeHeight": .0625,
    })


def upholstery():
    """Share both rigid seat meshes and the occupied clip across all wool colours."""
    from power_colours import WOOL, material
    seed = b._made[0]
    try:
        for colour, code in WOOL.items():
            name = "Seat_" + colour
            tint = material(colour, code)
            data = json.loads(item_file("Seat").read_text(encoding="utf-8"))["BlockType"]
            data["ParticleColor"] = "#" + code
            for state in ("", "Occupied"):
                model, _, clip = chair(state, tint)
                model.pack()
                pose = data["State"]["Definitions"][state] if state else data
                assert model.to_json() == json.loads(common(pose["CustomModel"]).read_text(encoding="utf-8"))
                key = name + ("_" + state if state else "")
                b.write_report(key, model, px.KINETIC + (tint,), poses(model, clip) if clip else ())
                path = FOLDER + key + ".png"
                save_png(model.texture, common(path))
                pose["CustomModelTexture"] = [{"Texture": path, "Weight": 1}]
                if not state:
                    item = public_item(name, model, 27, -33,
                                       recipe=(1, ("Kinetic_Seat", 1), ("Cloth_Block_Wool_" + colour, 1)))
            item["BlockType"] = data
            write_json(item_file(name), item)
    finally:
        b._made[0] = seed


def furnishings():
    import train_controls
    block("Seat", ("Occupied",), chair, "seat")
    upholstery()
    train_controls.build_train_controls()
    rail_contact()
    workshop_door()
    b._made[0] = 93900
    display("Seat_Pivot", [part("Pivot", ORIGIN, (4, 1, 4), BRASS, tone=1)], "Seat")


def railway():
    import bogie_items
    import compact_rail
    import standard_bogies
    block("Rail_Signal", ("Approach", "Clear"), compact_rail.signal, "railSignal", {"KineticRail": {"Kind": 6}}, pitch=22)
    block("Cart_Assembler", ("On",), compact_rail.cart_works, "cartAssembler", {"KineticRail": {"Kind": 7}}, pitch=37)
    block("Wide_Rail_Signal", ("Approach", "Clear"), signal, "railSignal",
          {"KineticRail": {"Kind": 6, "Wide": True}}, pitch=42)
    block("Wide_Cart_Assembler", ("On",), cart_works, "cartAssembler",
          {"KineticRail": {"Kind": 7, "Wide": True}}, pitch=37)
    book = ledger()
    rail.check("Rail_Timetable", book)
    item = public_item("Rail_Timetable", book, 19, -27)
    item["MaxStack"] = 1
    write_json(item_file("Rail_Timetable"), item)
    bogie_items.build_bogie_items()
    display("Train_Bogie_Frame", compact_rail.frame(True), "Train_Bogie")
    workshop_cart()
    display("Bogie_Wheel", compact_rail.wheelset(), "Train_Bogie")
    display("Bogie_Riser", compact_rail.riser(), "Train_Bogie")
    standard_bogies.build_standard_bogies()


def build_rail_fittings():
    seed = b._made[0]
    try:
        furnishings()
        railway()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_rail_fittings()
