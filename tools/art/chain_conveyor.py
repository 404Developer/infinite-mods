"""Overhead freight wheels, lifting stations and travelling rigging."""

from copy import copy

import numpy as np

import build as b
import freight
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL


WHEEL = "Chain_Conveyor"
JUNCTION = "Chain_Junction"
STATION = "Chain_Station"
SPOOL = "Chain_Spool"
BLOCKS = "Blocks/Infinite/Kinetic/ChainConveyor/"
PROPS = "Items/Infinite/Kinetic/ChainConveyor/"
STROKE = 48
TRACK = 10
HEIGHT = 20
RECIPES = {
    WHEEL: (2, [("Kinetic_Large_Cogwheel", 1), ("Kinetic_Riveted_Casing", 4)]),
    JUNCTION: (1, [("Kinetic_Chain_Conveyor", 1), ("Kinetic_Chain_Drive", 1), ("Ingredient_Crystal_Red", 1)]),
    STATION: (1, [("Kinetic_Depot", 1), ("Kinetic_Plate_Bronze", 2), ("Kinetic_Cogwheel", 1),
                  ("Kinetic_Riveted_Casing", 1)]),
    SPOOL: (2, [("Kinetic_Plate_Iron", 2), ("Kinetic_Shaft", 1), ("Ingredient_Bar_Copper", 1)]),
}
LAMPS = {"Idle": STEEL, "Running": TEAL, "RunningBack": TEAL, "Jammed": RED, "Paused": BRASS,
         "Sending": TEAL, "Receiving": TEAL, "Full": RED}


@b.painter
def symbol(face, w, h, seed, state):
    """Orientation and shape distinguish the two directions even without the lamp colour."""
    img = px.fill(w, h, GRAPHITE, 0)
    glyph = {
        "Idle": ("     ", "     ", "#####", "     ", "     "),
        "Running": ("# #  ", " # # ", "  # #", " # # ", "# #  "),
        "Jammed": ("#   #", " # # ", "  #  ", " # # ", "#   #"),
        "Paused": ("## ##",) * 5,
        "Sending": ("  #  ", " ### ", "# # #", "  #  ", "  #  "),
        "Full": ("#####", "# # #", "#####", "#   #", "#####"),
    }
    glyph["RunningBack"] = [row[::-1] for row in glyph["Running"]]
    glyph["Receiving"] = glyph["Sending"][::-1]
    for y, row in enumerate(glyph[state]):
        for x, mark in enumerate(row):
            if mark == "#":
                px.put(img, LAMPS[state], 3 if y < 3 else 2, (w - 5) // 2 + x, (h - 5) // 2 + y)
    return img


@b.painter
def fluted(face, w, h, seed, ramp):
    x, y = px.grid(w, h)
    image = px.image(ramp, 2 + px.tiles(x, y, seed, tw=2, th=3))
    px.raised(image, ramp, 0, 0, w - 1, h - 1)
    for i in range(2, w - 2, 3):
        px.rect(image, GRAPHITE, 1, i, 2, i, h - 3)
        px.rect(image, ramp, 3, i + 1, 2, i + 1, h - 3)
    return image


def lamp(name, pos, size, state, face=None):
    paint = b.lamp_glass(LAMPS[state]) if state != "Idle" else b.plain(STEEL, 1)
    if face:
        paint = {"*": b.plain(GRAPHITE, 1), face: symbol(state)}
    return Box(name, pos, size=size, paint=paint, shading="standard" if state == "Idle" else "fullbright")


def part(name, pos, size, ramp, **faces):
    return Box(name, pos, size=size, paint={**b.metal(ramp), **faces})


def disc(name, d, bottom, top, ramp):
    mask = sh.disc(d)
    outline = b.Outline(mask, b.MODEL)
    if ramp is BRASS:
        face = b.brass_face(outline)
        paint = {"*": b.brass_wall(b.MODEL, bottom, top, tone=2)}
    else:
        face = b.enamel_top(ramp, outline)
        paint = b.metal(ramp)
    return sh.slab(name, mask, bottom, top, {**paint, "top": face, "bottom": face})


@b.painter
def route_pin(face, w, h, seed, selected):
    """An arrow on top of the selected exit is visible even with a chain across the lamp."""
    img = px.fill(w, h, GRAPHITE, 1)
    if selected:
        px.rect(img, IVORY, 3, 1, 0, 2, 1)
        px.rect(img, TEAL, 3, 0, 2, 3, 2)
        px.rect(img, TEAL, 2, 1, 3, 2, 3)
    else:
        px.rect(img, STEEL, 1, 0, 1, 3, 2)
    return img


def chainwheel(junction, state, pin=None):
    """The upper crown and lower drive turn together. The two flights pass between them."""
    enamel = RED if junction else COBALT
    rim = sh.disc(22)
    face = b.gear_face(b.Outline(rim, b.MODEL), 5, 0, rim_w=2)
    rotor = [
        *b.shaft_parts(27, 32),
        *b.shaft_parts(0, 13, name="LowerAxle"),
        *sh.slab("Crown", rim, 23.5, 27.5,
                 {"top": face, "bottom": face, "*": b.brass_wall(b.MODEL, 23.5, 27.5, tone=2)}),
        *sh.teeth("Tooth", 8, [(9.5, 12.5, 6, 3), (12.5, 14.5, 4, 2)], b.TEETH, y=25.5),
        *disc("Drum", 12, 16, 24, GRAPHITE),
        *sh.teeth("Dog", 8, [(5, 9, 3, 3)], b.TEETH, phase=22.5, y=HEIGHT),
    ]
    # Articulated links wrap the shaft between the ends of the straight runs.
    # The dogs drive the eight pins. Offset the walls from the incoming plates.
    for i in range(8):
        angle = 45 * i
        rotor.append(Box(f"Pivot{i}", sh.turned((TRACK, HEIGHT, 0), angle + 22.5),
                         rot=quat("y", angle + 22.5), size=(2, 3.2, 3), paint=roller(BRASS)))
        for side in (-1, 1):
            rotor.append(Box(f"Rim{i}", sh.turned((9.25, HEIGHT + side * 1.27, 0), angle),
                             rot=quat("y", angle), size=(2, 1, 6), paint=b.metal(STEEL)))
    # Two enamel marks pass the fixed wings on each revolution.
    for i, sign in enumerate((-1, 1)):
        rotor.append(part(f"Key{i}", (sign * 10, 25.7, 0), (3, 4.2, 2), enamel))
    body = [
        Node("Rotor", children=rotor),
        *disc("Case", 16, 27.5, 30.5, enamel),
        *disc("Collar", 12, 30.5, 31.5, BRASS),
        *disc("Catch", 14, 14, 16, BRASS),
        *disc("Cap", 12, 13, 14, enamel),
        *[lamp("Indicator", (0, 12.5, side * 5), (4, 1, 1), state) for side in (-1, 1)],
    ]
    for i in range(4):
        wing = junction or i % 2 == 0
        z = 11 if wing else 7.5
        group = []
        if wing:
            group.extend([
                part("Bracket", (0, 29.5, 9.5), (9, 3, 7), enamel, top=freight.lid(enamel)),
                part("Flange", (0, 29.5, 13.5), (8, 3, 1), BRASS),
                part("Stud", (0, 31.5, 9.5), (4, 1, 4), BRASS),
            ])
        light = lamp("Glass", (0, 29, z + (3.5 if wing else 1)), (6, 2, 1), state)
        if pin is not None:
            # The wing starts at +Z and turns east. Branch zero is north.
            selected = pin == (2 - i) % 4
            stud = group[-1]
            stud.paint = {**b.metal(BRASS if selected else STEEL), "top": route_pin(selected)}
            light.paint = b.lamp_glass(TEAL) if selected else b.plain(GRAPHITE, 1)
            light.shading = stud.shading = "fullbright"
        group.append(light)
        body.append(Node(f"Wing{i}", rot=quat("y", 90 * i), children=group))
    return Model(body)


def wheel_bounds(junction):
    # The two rotating rings need room at every angle. Leave the four
    # corners clear outside the teeth, and the hook path open underneath.
    yield (-4, 0, -4), (4, 13, 4)
    yield (-5.5, 12, -5.5), (5.5, 16, 5.5)
    yield (-7, 14, -7), (7, 18, 7)
    for bottom, top, radius in ((18, 22, 11.25), (23.5, 27.5, 14.75)):
        edge, middle = round(radius * .5, 1), round(radius * .875, 1)
        for x, z in ((radius, edge), (middle, middle), (edge, radius)):
            yield (-x, bottom, -z), (x, top, z)
    yield (-7, 22, -7), (7, 23.5, 7)
    yield (-8.5, 27.5, -6), (8.5, 30.5, 6)
    yield (-6, 27.5, -8.5), (6, 30.5, 8.5)
    yield (-6, 30.5, -6), (6, 32, 6)
    yield (-4.5, 28, -15), (4.5, 31, 15)
    yield (-2, 31, -11.5), (2, 32, 11.5)
    if junction:
        yield (-15, 28, -4.5), (15, 31, 4.5)
        yield (-11.5, 31, -2), (11.5, 32, 2)


def consignment(state):
    """A short stroke of a transfer cradle, boxed and labelled on both open sides."""
    parcel = [
        Box("Carton", (0, 17.5, 0), size=(14, 9, 12),
            paint={"*": freight.paper(False), "top": freight.paper(False, True)}),
        part("Stamp", (0, 22.5, 0), (4, 1, 3), RED),
        part("Label", (-3, 17, 6.5), (6, 6, 1), IVORY, front=freight.bill()),
        part("Return", (3, 17, -6.5), (6, 6, 1), IVORY, back=freight.bill()),
    ]
    for box in parcel:
        box.hidden = state != "Full"
    return Node("Parcel", children=parcel)


def station(state, incoming, goggles=False):
    """A roller elevator with an open throat, a narrow brass lift and sprung clamps."""
    parts = [
        *freight.shelf("Skid", 30, 30, 0, 2, STEEL, steps=(4, 2, 1)),
        *freight.shelf("Band", 28, 28, 2, 3, BRASS),
        *freight.shelf("Shell", 27, 27, 3, 9, COBALT),
        *freight.shelf("Rail", 28, 28, 9, 11, BRASS),
        *freight.shelf("Well", 20, 18, 10.5, 11.5, GRAPHITE),
    ]
    # Keep both tray rails clear of the rack, including the last part of the lift.
    for i, sign in enumerate((-1, 1)):
        x = sign * 11.5
        parts.extend([
            part(f"Runner{i}", (x, 17.5, 0), (5, 13, 9), COBALT),
            part(f"Track{i}", (sign * 9.5, 18, 0), (2, 13, 6), GRAPHITE),
            part(f"Hood{i}", (x, 26.5, 0), (6, 3, 25), RED, top=freight.lid(RED)),
            part(f"Trim{i}", (x, 24.5, 0), (5, 1, 24), BRASS),
            lamp(f"Signal{i}", (x, 28.5, 0), (4, 1, 8), state),
            b.face_gear(f"Winch{i}", (sign * 13, 18, 0), "+X" if i else "-X",
                        8, 8, 4, thick=2, reach=2, rim_w=1),
        ])
        for j, end in enumerate((-1, 1)):
            z = end * 10
            parts.extend([
                part(f"Socket{i}{j}", (x, 12.5, z), (6, 3, 6), RED),
                part(f"Post{i}{j}", (x, 19, z), (4, 10, 4), STEEL),
                part(f"Ring{i}{j}", (x, 21, z), (5, 3, 5), BRASS),
                part(f"Bolt{i}{j}", (x, 28.5, z), (3, 1, 3), BRASS),
            ])
        parts.append(Node(f"Clamp{i}", (sign * 8, 21, 0), children=[
            part("Cylinder", (sign * 1.5, 0, 0), (3, 3, 5), BRASS),
            part("Grip", (0, 0, 0), (2, 5, 7), RED),
        ]))
        parts.append(Node(f"Gauge{i}", rot=quat("y", i * 180), children=[
            part("Bezel", (0, 6, 14), (13, 8, 1), BRASS),
            lamp("Face", (0, 6, 15), (9, 7, 1), state, "front"),
        ]))
        parts.append(part(f"Hatch{i}", (sign * 14, 6, 0), (2, 7, 16), STEEL,
                          **{("right" if i else "left"): fluted(COBALT)}))
        if goggles:
            parts.append(Node(f"Spectacles{i}", rot=quat("y", i * 180), children=[
                part("Bridge", (0, 10.5, 14.5), (14, 1, 1), STEEL),
                *[part("Rim", (s * 9.5, 7.5, 13.75), (6, 6, 1), BRASS) for s in (-1, 1)],
                *[part("Lens", (s * 9.5, 7.5, 14.5), (4, 4, 1), TEAL) for s in (-1, 1)],
                *[part("Glass", (s * 9.5 - 1, 8.5, 15.5), (1, 1, 1), IVORY) for s in (-1, 1)],
            ]))
    tray = [
        part("Lifter", (0, 7, 0), (8, 10, 8), STEEL),
        part("Blade", (0, 12, 0), (16, 2, 15), BRASS, top=freight.lid(BRASS)),
    ]
    parts.append(Node("Tray", children=tray))
    if incoming or state == "Full":
        parts.append(consignment(state))
    return Model(parts)


def station_bounds():
    yield (-15, 0, -11), (15, 2, 11)
    yield (-11, 0, -15), (11, 2, 15)
    yield (-14, 2, -14), (14, 11, 14)
    yield (-6.5, 2, -15.5), (6.5, 10, 15.5)
    yield (-15, 2.5, -8), (15, 9.5, 8)
    # The central tray lifts nine texels. The parcel above it is transient cargo.
    yield (-8, 11, -7.5), (8, 22, 7.5)
    for sign in (-1, 1):
        x = sign * 11.5
        yield (x - 4.5, 11, -5.5), (x + 4.5, 25, 5.5)
        yield (x - 3, 24, -12.5), (x + 3, 29, 12.5)
        for z in (-10, 10):
            yield (x - 2.5, 11, z - 2.5), (x + 2.5, 24, z + 2.5)


def lift(state):
    """On dispatch the parcel is already on the hook, so only the empty mechanism cycles."""
    sending = state == "Sending"

    def steps(axis, keys):
        order = keys if sending else [(STROKE - 1 - t, d) for t, d in reversed(keys)]
        return freight.move(axis, *order)

    tracks = {"Tray": steps((0, 1, 0), [(0, 0), (6, 0), (10, 1), (20, 8), (24, 9),
                                         (30, 9), (40, 1), (44, 0), (47, 0)])}
    for i, sign in enumerate((-1, 1)):
        tracks[f"Clamp{i}"] = steps((sign, 0, 0), [(0, 0), (4, 0), (9, 1.25), (32, 1.25), (43, 0), (47, 0)])
        direction = sign if sending else -sign
        tracks[f"Winch{i}"] = freight.swing("x", *[(t, a * direction) for t, a in
                                                       ((0, 0), (6, 0), (14, 60), (24, 140), (30, 140),
                                                        (37, 80), (44, 0), (47, 0))])
    if not sending:
        tracks["Parcel"] = steps((0, 1, 0), [(0, 0), (6, 0), (10, 1), (20, 8), (24, 9),
                                             (30, 9), (35, 10), (42, 16), (47, 19)])
        for name in ("Carton", "Stamp", "Label", "Return"):
            tracks[name] = anim._track(visible=anim._seen([(0, True)], STROKE))
    return {"formatVersion": 1, "duration": STROKE, "holdLastKeyframe": True, "nodeAnimations": tracks}


@b.painter
def winding(face, w, h, seed):
    """Rows of interlocking steel eyes around the spool."""
    x, y = px.grid(w, h)
    tooth = (x + 2 * (y // 3)) % 4
    tone = np.where(y % 3 == 0, 0, np.where(tooth < 2, 1, 3))
    img = px.image(STEEL, tone)
    img[(y % 3 == 2) & (tooth < 2), :3] = GRAPHITE(1)
    img[(y % 3 == 1) & (tooth == 2), :3] = BRASS(4)
    return img


def spool():
    """The loose end locks under a red latch. Leave the dark centre grip exposed."""
    body = [
        part("Handle", (0, 5.5, 0), (4, 9, 4), GRAPHITE, front=fluted(STEEL)),
        part("Pommel", (0, 1, 0), (5, 2, 5), BRASS),
        part("Shoulder", (0, 10, 0), (9, 3, 5), COBALT),
        part("Latch", (0, 13.5, 5), (5, 5, 3), RED),
        part("Lock", (0, 14, 7), (3, 2, 1), BRASS),
        *sh.slab("Windings", sh.disc(12), 11, 24, {"*": winding()}),
    ]
    for i, bottom in enumerate((8, 24)):
        body.extend(disc(f"End{i}", 17, bottom, bottom + 3, COBALT))
        body.extend(disc(f"Edge{i}", 18, bottom + 1, bottom + 2, BRASS))
    body.extend([
        *disc("Hub", 10, 27, 28, BRASS),
        *disc("Seat", 6, 28, 29, STEEL),
        part("Key", (0, 29.5, 0), (3, 1, 3), GRAPHITE),
    ])
    return Model(body)


@b.painter
def roller(face, w, h, seed, metal):
    image = px.fill(w, h, GRAPHITE, 1)
    px.border(image, STEEL, 0, 0, w - 1, h - 1, 3, 2, 0, 1)
    px.put(image, metal, 4, w // 2, h // 2)
    return image


def span():
    """A one-block repeat. Alternating eyes meet the next pin on each of the two flights."""
    parts = []
    steel = b.metal(STEEL, 2, 1, 2)
    pin = [{"*": roller(metal)} for metal in (BRASS, STEEL)]
    for side in (-1, 1):
        x = side * TRACK
        for index in range(8):
            z = index * 4 - 15
            cross = index % 2
            parts.append(Box("Pin", (x, 0, z), size=(3, 3, 2), paint=pin[cross]))
            for edge in (-1.5, 1.5):
                pos = (x + edge, 0, z + 2) if cross else (x, edge, z + 2)
                size = (1, 2, 2) if cross else (2, 1, 2)
                parts.append(Box("Eye", pos, size=size, paint=steel))
    return Model(parts)


def link():
    """A travelling brass link on the upper half, clear of the lower freight hooks."""
    return Model([
        part("Saddle", (0, 2.5, 0), (6, 1, 6), BRASS),
        part("ClipL", (-2.75, 2.35, 0), (1, 1, 5), BRASS),
        part("ClipR", (2.75, 2.35, 0), (1, 1, 5), BRASS),
        lamp("Trace", (0, 2.75, 0), (4, 1, 3), "Running"),
    ])


@b.painter
def boards(face, w, h, seed):
    x, y = px.grid(w, h)
    image = px.image(COPPER, 1 + (y % 3 > 0).astype(int) + px.tiles(x, y, seed))
    px.raised(image, COPPER, 0, 0, w - 1, h - 1)
    for col in (1, w - 3):
        px.rect(image, STEEL, 1, col, 0, col + 1, h - 1)
        for row in (1, h - 3):
            px.rivet(image, col, row, BRASS)
    return image


def hook(kind):
    """Attachment is at the chain centreline. The yaw and pitch pivot with the shackle."""
    large = kind == "Large_Hook"
    loose = kind == "Load_Hook"
    w, h, d = (16, 11, 16) if large else (14, 9, 12)
    band = RED if large else COBALT
    parts = [
        part("Lower", (0, -2.5, 0), (5, 1, 5), BRASS),
        part("ClevisL", (-2.5, -2.46, 0), (1, 1, 4), STEEL),
        part("ClevisR", (2.5, -2.46, 0), (1, 1, 4), STEEL),
        part("Shank", (0, -5, 0), (2, 4, 2), GRAPHITE),
        part("Swivel", (0, -7, 0), (4, 2, 4), BRASS),
        part("Offset", (4, -7.25, 0), (5, 1, 3), STEEL),
    ]
    # The hook follows its strand at radius 10. Bring the tray out another six pixels
    # so the inner clasp of a reinforced parcel can pass the rotating lower axle.
    tray = [
        part("Spreader", (0, -9.25, 0), (w + 2, 2, 4), band),
        part("Pin", (0, -8.5, 0), (3, 2, 5), BRASS),
        part("Tray", (0, -10.5 - h, 0), (w + 2, 1, d - 2), band),
    ]
    for sign in (-1, 1):
        x = (w + 1) * sign / 2
        tray.extend([
            part("Band", (x, -10.5 - h / 2, 0), (1, h - 1, 4), STEEL if loose else BRASS),
            part("Clasp", (x, -10, 0), (2, 3, 3), BRASS),
        ])
    if loose:
        tray.append(Box("Crate", (0, -10 - h / 2, 0), size=(w, h, d), paint=boards()))
    else:
        tray.append(Box("Wrap", (0, -10 - h / 2, 0), size=(w, h, d),
                         paint={"*": freight.paper(large), "top": freight.paper(large, True)}))
        for i, sign in enumerate((-1, 1)):
            face = "front" if sign == 1 else "back"
            tray.append(part(f"Waybill{i}", (0 if large else -sign * 3, -10 - h / 2, sign * (d + 1) / 2),
                              (7, 6, 1), IVORY, **{face: freight.bill()}))
    parts.append(Node("Carrier", (6, 0, 0), children=tray))
    return Model(parts)


def package(name, model, poses=()):
    # Each moving subassembly has a stable track name. Give repeated fasteners
    # individual names as well so attachment and visibility lookups are unique.
    seen = {}
    for node, _, _ in model._walk():
        key = node.name
        seen[key] = seen.get(key, 0) + 1
        if seen[key] > 1:
            node.name = f"{key}_{seen[key]}"
    assert len({node.name for node, _, _ in model._walk()}) == sh.count_nodes(model.nodes) <= 143
    model.pack()
    b.write_report(name, model, px.KINETIC, poses)


def use():
    return {"RequireNewClick": True, "Interactions": [{"Type": "KineticChainUse"}]}


def carried(name, model, preview=None):
    key = "Kinetic_" + name
    tool = name == SPOOL
    icon = f"Icons/ItemsGenerated/{key}.png"
    yaw, pitch = (-32, 19) if name == STATION else (-27, 27) if tool else (-37, 34)
    save_png(b.render_icon(preview or model, yaw=yaw, pitch=pitch, margin=.045), b.KINETIC / "Common" / icon)
    count, recipe = RECIPES[name]
    return {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Tools" if tool else "Infinite.Logistics"],
        "Icon": icon,
        "IconProperties": {"Scale": .75 if tool else .6, "Rotation": [22.5, 45, 22.5],
                           "Translation": [0, -5 if tool else -12]},
        "PlayerAnimationsId": "Item" if tool else "Block",
        **b.held_item(b.KINETIC, key, model, miniature=not tool, center_height=True),
        "Recipe": {
            "Input": [{"ItemId": ingredient, "Quantity": n} for ingredient, n in recipe],
            "OutputQuantity": count,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
    }


def publish(name, data):
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/Kinetic_{name}.json", data)


def variants(name):
    yield "Idle", "Idle", None
    if name == STATION:
        for state in ("Sending", "Receiving", "Full", "Paused"):
            yield state, state, None
        yield "ReadySend", "Sending", None
        yield "ReadyReceive", "Receiving", None
        yield "Approach", "Receiving", None
        for mode in ("Sending", "Receiving", "Full", "Paused", "ReadySend", "ReadyReceive", "Approach"):
            yield "Goggles" + mode, {"ReadySend": "Sending", "ReadyReceive": "Receiving",
                                     "Approach": "Receiving"}.get(mode, mode), None
        return
    for state in ("Running", "RunningBack", "Jammed", "Paused"):
        yield state, state, None
    if name == JUNCTION:
        for pin in range(4):
            yield f"Pinned{pin}", "Idle", pin
            yield f"Running{pin}", "Running", pin
            yield f"RunningBack{pin}", "RunningBack", pin


def save_block(kind, name):
    key = "Kinetic_" + name
    wheel = name != STATION
    common = b.KINETIC / "Common"
    definitions = {}
    meshes = {}
    seed = b._made[0]
    for state, mode, pin in variants(name):
        b._made[0] = seed
        pose = state.removeprefix("Goggles")
        model = chainwheel(name == JUNCTION, mode, pin) if wheel else station(mode, pose == "Receiving", state != pose)
        if pose == "Approach":
            model.find("Tray").pos = (0, 4, 0)
        variant = name if state == "Idle" else name + "_" + state
        package(variant, model, b.spin_poses({"Rotor": ("y", 1)}) if wheel and state == "Running" else ())
        mesh = model.to_json()
        # A single packed model can carry several lamp textures.
        model_path = BLOCKS + variant + ".blockymodel"
        for saved, previous in meshes.items():
            if mesh == previous:
                model_path = saved
                break
        else:
            meshes[model_path] = mesh
            b.write_small_json(common / model_path, mesh)
        skin = BLOCKS + variant + ".png"
        save_png(model.texture, common / skin)
        look = {"CustomModel": model_path, "CustomModelTexture": [{"Texture": skin, "Weight": 1}]}
        if state == "Idle":
            base = look
            item = carried(name, model)
            continue
        if state != pose and pose in ("Sending", "Receiving"):
            look = {**definitions[pose], **look}
        elif pin is not None and mode != "Idle":
            look = {**definitions[mode], **look}
        elif state in ("Running", "RunningBack", "Sending", "Receiving"):
            clip = anim.spin(reverse=state == "RunningBack") if wheel else lift(state)
            assert all(model.find(tag) for tag in clip["nodeAnimations"])
            path = BLOCKS + variant + ".blockyanim"
            b.write_small_json(common / path, clip)
            look.update(CustomModelAnimation=path, CustomModelAnimationSpeed=1, Looping=wheel)
            if wheel:
                look["AmbientSoundEventId"] = "SFX_Kinetic_Chain_Conveyor"
        definitions[state] = look

    components = {"KineticChainConveyor": {"Kind": kind}}
    if wheel:
        components["InfiniteKinetic"] = {"Shape": "Shaft", "Axis": "Y", "Impact": 1}
    else:
        item["Tags"] = {"Infinite": ["ItemPort"]}
    item["BlockType"] = {
        **base, "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        "HitboxType": key, "InteractionHitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
        "ParticleColor": "#B21E1E" if name == JUNCTION else "#123D8F",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
        "BlockEntity": {"Components": components}, "State": {"Definitions": definitions},
        "InteractionHint": "kinetic.interactionHints.chainConveyor", "Interactions": {"Use": use()},
    }
    shape = wheel_bounds(name == JUNCTION) if wheel else station_bounds()
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(list(shape)))
    publish(name, item)


def save_spool():
    preview = spool()
    package(SPOOL, preview)
    grip = Node("Grip", (0, -5, 0), children=preview.nodes)
    tilt = Node("Reel", rot=quat("x", -18), children=[grip])
    origin = Node("Origin_Item", rot=quat("y", 150), children=[tilt])
    # Keep the painted end faces in reel space when attaching the grip.
    held = copy(preview)
    held.nodes = [Node("R-Attachment", children=[origin])]
    held.fmt = "character"
    item = carried(SPOOL, held, preview)
    item.update(MaxStack=16, Interactions={"Secondary": use()})
    publish(SPOOL, item)


def display(name, model, icon):
    """Non-collectible props. Twice dropped scale restores one model texel per world texel."""
    package(name, model)
    base = PROPS + name
    b.write_small_json(b.KINETIC / f"Common/{base}.blockymodel", model.to_json())
    save_png(model.texture, b.KINETIC / f"Common/{base}.png")
    publish("Conveyor_" + name, {
        "TranslationProperties": {"Name": f"kinetic.items.Kinetic_{icon}.name"},
        "Icon": f"Icons/ItemsGenerated/Kinetic_{icon}.png", "Variant": True,
        "Model": base + ".blockymodel", "Texture": base + ".png",
        "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
    })


def build_chain_conveyor():
    initial = b._made[0]
    try:
        for kind, name in enumerate((WHEEL, JUNCTION, STATION)):
            b._made[0] = 66100 + kind * 500
            save_block(kind, name)
        b._made[0] = 67700
        save_spool()
        display("Span", span(), SPOOL)
        display("Link", link(), SPOOL)
        for label in ("Hook", "Large_Hook", "Load_Hook"):
            display(label, hook(label), STATION)
    finally:
        b._made[0] = initial


if __name__ == "__main__":
    build_chain_conveyor()
