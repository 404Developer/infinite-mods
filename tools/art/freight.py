"""Kinetic shipping machines, parcels and Stock Link ledger. Run with python tools/art/freight.py."""

import json
import shutil

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.control_screen import anchor, button, inset, label, plate
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from infinite_art.render import render_icon
from infinite_art.routing_screen import grid
from infinite_art.screen import clear, paste, save

FOLDER = "Blocks/Infinite/Kinetic/Freight/"
LEDGER = "Kinetic_Stock_Ledger"
FRAMES = 24
LAMPS = {"Idle": STEEL, "Loaded": TEAL, "Active": TEAL, "Blocked": RED, "Paused": BRASS}


def block(name, pos, size, ramp, *, front=None, top=None, tone=None):
    paint = b.metal(ramp, tone)
    if front:
        paint["front"] = front
    if top:
        paint["top"] = top
    return Box(name, pos, size=size, paint=paint)


def shelf(name, w, d, y0, y1, ramp, z=0, steps=(2, 1)):
    paint = b.metal(ramp, 2 if ramp == BRASS else None)
    paint["top"] = lid(ramp)
    return sh.slab(name, sh.rounded(w, d, steps), y0, y1, paint, centre=(0, z))


@b.painter
def lid(face, w, h, seed, ramp):
    img = px.image(ramp, 2 + px.tiles(*px.grid(w, h), seed, 4, 3, .24))
    px.raised(img, ramp, 0, 0, w - 1, h - 1, 4, 1)
    if w >= 12 and h >= 9:
        px.inset(img, ramp, 1, 1, w - 2, h - 2, 1)
        for x in (2, w - 4):
            for y in (2, h - 4):
                px.rivet(img, x, y, BRASS if ramp != BRASS else STEEL)
    return img


def move(direction, *keys):
    return anim._track(position=[anim._offset(t, [a * distance for a in direction]) for t, distance in keys])


def swing(axis, *keys):
    return anim._track(orientation=[
        {"time": t, "delta": dict(zip("xyzw", quat(axis, angle))), "interpolationType": "linear"}
        for t, angle in keys
    ])


@b.painter
def indicator(face, w, h, seed, state):
    """Use the same signals at every station, even where adjacent blocks hide the side lamps."""
    img = px.fill(w, h, GRAPHITE, 0)
    px.inset(img, STEEL, 0, 0, w - 1, h - 1, 0, 2)
    motif = {
        "Idle": ("      ", "      ", " #### ", "      ", "      "),
        "Loaded": ("  ##  ", "######", "# ## #", "# ## #", "######"),
        "Active": ("#  #  ", "## ## ", "######", "## ## ", "#  #  "),
        "Blocked": ("##  ##", " #### ", "  ##  ", " #### ", "##  ##"),
        "Paused": ("##  ##",) * 5,
    }[state]
    for y, row in enumerate(motif):
        for x, value in enumerate(row):
            if value == "#":
                px.put(img, LAMPS[state], 4 if y < 2 else 2, w // 2 - 3 + x, h // 2 - 2 + y)
    return img


def lamp(state, y, z, x=0):
    return [
        block("Surround", (x, y, z + .5), (12, 9, 1), BRASS),
        block("Legend", (x, y, z + 1.5), (10, 7, 1), GRAPHITE, front=indicator(state)),
    ]


@b.painter
def arrows(face, w, h, seed, ramp):
    """Two ivory arrowheads pointing toward the outfeed."""
    img = px.fill(w, h, ramp, 2)
    px.raised(img, ramp, 0, 0, w - 1, h - 1)
    for x in range(-4, 5):
        for y in (h // 2, h // 2 + 4):
            row = y - abs(x) // 2
            px.rect(img, IVORY, 3, w // 2 + x, row - 1, w // 2 + x, row)
    return img


@b.painter
def vent(face, w, h, seed, ramp):
    img = px.fill(w, h, ramp, 2)
    px.raised(img, ramp, 0, 0, w - 1, h - 1)
    px.vent(img, ramp, 3, 2, w - 4, h - 3, 3)
    for x in (1, w - 3):
        for y in (1, h - 3):
            px.rivet(img, x, y)
    return img


@b.painter
def paper(face, w, h, seed, large, top=False):
    """Kraft folds and twine with a waxed waybill, sized to the carton including the travelling one."""
    img = px.image(COPPER, (3 if top else 2) + px.tiles(*px.grid(w, h), seed, 5, 2, .28))
    px.raised(img, COPPER, 0, 0, w - 1, h - 1, 4, 0)
    if not top:
        px.rect(img, COPPER, 1, 0, 2, w - 1, 2)
        for x in range(min(w // 3, h // 2)):
            for col in (x, w - 1 - x):
                px.put(img, COPPER, 1, col, h - 2 - x)
    else:
        px.rect(img, COPPER, 0, 0, h // 2, w - 1, h // 2)
    for x in ([w // 4, w - 1 - w // 4] if large else [w // 2]):
        px.rect(img, COPPER, 0, x - 2, 0, x + 1, h - 1)
        px.rect(img, IVORY if not large else COBALT, 2, x - 1, 0, x, h - 1)
        px.rect(img, IVORY if not large else COBALT, 3, x - 1, 0, x - 1, h - 2)
    if top:
        px.rect(img, IVORY, 1, 0, h // 2 - 1, w - 1, h // 2)
        px.rect(img, IVORY, 3, 0, h // 2 - 1, w - 1, h // 2 - 1)
    return img


@b.painter
def bill(face, w, h, seed):
    img = px.fill(w, h, IVORY, 2)
    px.raised(img, IVORY, 0, 0, w - 1, h - 1)
    for y, length in ((2, 4), (4, 3), (6, 2)):
        px.rect(img, STEEL, 1, 1, y, min(w - 3, length), y)
    x, y = w - 3, h - 3
    px.rect(img, RED, 1, x - 1, y - 1, x + 1, y + 1)
    px.rivet(img, x - 1, y - 1, RED)
    return img


def carton(large=False, size=None):
    w, h, d = size or ((24, 20, 24) if large else (20, 16, 20))
    side = paper(large)
    parts = [
        Box("Wrap", (0, h / 2, 0), size=(w, h, d),
            paint={"*": side, "top": paper(large, True), "bottom": paper(large, True)}),
        block("Waybill", (0 if large else -5, h * .5, d / 2 + .5), (8, 7, 1), IVORY, front=bill()),
        block("Fold", (0, h + .5, 0), (5, 1, 4), RED, tone=1),
        block("Wax", (0, h + 1.5, 0), (3, 1, 4), RED),
    ]
    if large:
        for s in (-1, 1):
            for e in (-1, 1):
                parts.append(block("Foot", (10 * s, 2, 12.5 * e), (4, 4, 1), BRASS))
                parts.append(block("Clasp", (12.5 * s, 2, 10 * e), (1, 4, 4), BRASS))
    return Model(parts)


# Special postal seals. Each glyph is seven rows of bits.
SEALS = [
    ("Sun", BRASS, GRAPHITE, [0x49, 0x2a, 0x1c, 0x77, 0x1c, 0x2a, 0x49]),
    ("Moon", COBALT, IVORY, [0x1c, 0x30, 0x62, 0x60, 0x61, 0x33, 0x1e]),
    ("Oak", TEAL, IVORY, [0x08, 0x3e, 0x7f, 0x6b, 0x3e, 0x08, 0x1c]),
    ("River", IVORY, COBALT, [0x02, 0x06, 0x0c, 0x18, 0x0c, 0x18, 0x70]),
    ("Crown", RED, BRASS, [0x08, 0x49, 0x5d, 0x77, 0x3e, 0x00, 0x3e]),
    ("Hearth", GRAPHITE, RED, [0x10, 0x18, 0x1a, 0x3e, 0x7f, 0x77, 0x36]),
    ("Anchor", COBALT, BRASS, [0x08, 0x14, 0x08, 0x3e, 0x49, 0x2a, 0x1c]),
    ("Gear", RED, IVORY, [0x08, 0x3e, 0x22, 0x6b, 0x22, 0x3e, 0x08]),
    ("Finch", IVORY, TEAL, [0x00, 0x06, 0x27, 0x3e, 0x7c, 0x28, 0x00]),
    ("Hare", TEAL, BRASS, [0x22, 0x22, 0x36, 0x3e, 0x2a, 0x3e, 0x1c]),
]


@b.painter
def crest(face, w, h, seed, base, ink, lines):
    img = px.fill(w, h, base, 2)
    px.raised(img, base, 0, 0, w - 1, h - 1)
    for y, row in enumerate(lines):
        for x in range(7):
            if row & (64 >> x):
                px.put(img, ink, 3, x + (w - 7) // 2, y + (h - 7) // 2)
    return img


def parcel_designs():
    old = b._made[0]
    try:
        b._made[0] = 76400
        for style, size in (("Flat", (26, 12, 22)), ("Tall", (18, 27, 18))):
            key = style + "_Package"
            save_item(key, common_item(key, carton(size=size), False))
        for style, base, ink, glyph in SEALS:
            side = paper(True)
            body = Model([
                Box("Wrap", (0, 11, 0), size=(24, 22, 24),
                    paint={"*": side, "top": paper(True, True), "bottom": paper(True, True)}),
                block("Band", (0, 11, 0), (25, 5, 25), base),
                block("Seal", (0, 11, 13), (11, 11, 2), base, front=crest(base, ink, glyph)),
                block("Waybill", (6, 24, 7), (8, 1, 7), IVORY, top=bill()),
                block("Lid", (0, 22, 0), (26, 3, 26), base, top=crest(base, ink, glyph)),
                block("Ribbon", (-8, 23.75, 0), (3, 1, 25), ink),
            ])
            key = style + "_Package"
            save_item(key, common_item(key, body, False))
    finally:
        b._made[0] = old


def floor_parcels():
    folder = b.KINETIC / "Server/Item/Items/Infinite"
    sizes = [("Package", 20, 18, 20), ("Large_Package", 26, 22, 26),
             ("Flat_Package", 26, 14, 22), ("Tall_Package", 18, 29, 18)]
    for style, *_ in SEALS:
        sizes.append((style + "_Package", 26, 25, 28))
    for design, w, h, d in sizes:
        key = "Kinetic_Placed_" + design
        data = json.loads((folder / f"Kinetic_{design}.json").read_text(encoding="utf8"))
        del data["Interactions"]
        # The two renderers use separate atlases even when the parcel keeps its exact size.
        base = FOLDER + "Parcels/" + design
        common = b.KINETIC / "Common"
        (common / base).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(common / data["Model"], common / (base + ".blockymodel"))
        shutil.copyfile(common / data["Texture"], common / (base + ".png"))
        write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json",
                   hitbox_json([((-w // 2, 0, -d // 2), (w // 2, h, d // 2))]))
        data["BlockType"] = {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "CustomModel": base + ".blockymodel", "CustomModelTexture": skin(base),
            "BlockSoundSetId": "Wood", "BlockParticleSetId": "Wood", "ParticleColor": "#B87333",
            "HitboxType": key, "InteractionHitboxType": key,
            "Gathering": {"Breaking": {"GatherType": "Benches", "DropList": "Empty"}},
            "BlockEntity": {"Components": {"KineticPlacedParcel": {}}},
            "InteractionHint": "kinetic.interactionHints.parcel",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticPlacedParcelUse"}]}},
        }
        write_json(folder / f"{key}.json", data)


def address_tag():
    # Diagonal shoulders below an open brass eye, bound with a strip of red enamel.
    nodes = [
        block("Card", (0, 11, 0), (14, 16, 3), IVORY, front=bill()),
        block("Shoulder", (0, 20, 0), (12, 2, 3), IVORY),
        block("Neck", (0, 22, 0), (8, 2, 3), RED),
        block("Binding", (0, 3, 0), (15, 2, 4), RED),
        block("Stamp", (3, 7, 2), (5, 5, 1), RED),
        block("Seal", (3, 7, 3), (3, 3, 1), BRASS),
        sh.standing("Eye", (0, 26, 0), "+Z", sh.slab("Loop", sh.ring(8, 4), -1, 1, b.metal(BRASS))),
    ]
    return Model(nodes)


@b.painter
def layers(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.image(COPPER, np.where(y % 3 == 2, 1, np.where(y % 3, 2, 3)) + px.tiles(x, y, seed))
    for j in range(0, h, 3):
        i = (seed + j * 7) % w
        px.rect(img, COPPER, 1, i, j, i, j + 2)
    return img


def bale():
    parts = []
    for x in (-12, 0, 12):
        parts.append(block("Runner", (x, 1.5, 0), (5, 3, 30), COPPER, tone=1))
    for z in (-12, -6, 0, 6, 12):
        parts.append(block("Slat", (0, 4, z), (31, 2, 5), COPPER))
    parts.append(Box("Board", (0, 17, 0), size=(28, 24, 28),
                     paint={"*": layers(), "top": paper(True, True), "bottom": paper(True, True)}))
    for x in (-7, 7):
        parts.append(block("Webbing", (x, 17.5, 0), (3, 25, 30), COBALT))
        parts.append(block("Buckle", (x, 16, 15.5), (5, 4, 1), BRASS))
    parts.append(block("Bill", (0, 20, 14.5), (8, 7, 1), IVORY, front=bill()))
    return Model(parts)


def payload(y, z, tracks, start, end, w=12, h=9, d=10):
    """A prop for the duration of a stroke. Inventory lives exclusively in the server block."""
    paper_box = Box("Carton", (0, y + h / 2, z), size=(w, h, d), hidden=True,
                    paint={"*": paper(False), "top": paper(False, True)})
    label = block("Dispatch", (-w / 4, y + h / 2, z + d / 2 + .5), (5, 5, 1), IVORY, front=bill())
    label.hidden = True
    for child in (paper_box, label):
        tracks[child.name] = anim._track(visible=anim._seen([(0, False), (start, True), (end, False)], FRAMES))
    return [paper_box, label]


def bed(state, paint, width=30, depth=30):
    parts = [
        *shelf("Skid", width - 2, depth - 2, 0, 2, STEEL),
        *shelf("Bed", width, depth, 2, 6, paint),
        *shelf("Bead", width, depth, 6, 7, BRASS),
    ]
    for side in (-1, 1):
        parts += [
            block("Toe", (side * (width / 2 - 3), 4, depth / 2 + .5), (4, 4, 1), BRASS),
            block("Jewel", (side * width / 2, 4, 0), (2, 2, depth - 12), LAMPS[state]),
        ]
    return parts


@b.painter
def pinion(face, w, h, seed):
    img = px.fill(w, h, BRASS, 3)
    px.raised(img, BRASS, 0, 0, w - 1, h - 1)
    px.rect(img, GRAPHITE, 1, 1, 1, w - 2, h - 2)
    px.rect(img, STEEL, 3, 0, h // 2 - 1, w - 1, h // 2)
    px.rect(img, STEEL, 2, w // 2 - 1, 0, w // 2, h - 1)
    px.rivet(img, w // 2 - 1, h // 2 - 1, BRASS)
    return img


def drive(side, tracks):
    """Two geared rollers per cheek. Half a tooth of offset and opposite half-turns."""
    nodes = []
    for i, z in enumerate((-5.2, 5.2)):
        name = ("Left" if side == -1 else "Right") + ("Feed" if i == 0 else "Return")
        phase = 22.5 * i
        parts = sh.slab("Wheel", sh.disc(8), 0, 2, {**b.metal(BRASS), "top": pinion()})
        parts += sh.bars("Cogs", 8, 5.5, 1, 1, b.metal(BRASS), phase, 1)
        parts.append(block("Boss", (0, 2.5, 0), (2, 1, 2), STEEL))
        nodes.append(sh.standing("Wheel", (side * 13, 15, z), "+X" if side > 0 else "-X", parts, spin=name))
        sign = 1 if i else -1
        tracks[name] = swing("x", (0, 0), (4, 12 * sign), (9, 78 * sign), (15, 150 * sign), (20, 180 * sign))
    return nodes


def press(state, split=False):
    """The blue press seals against a moving tray. The red machine peels the two sides apart."""
    enamel = RED if split else COBALT
    tracks = {}
    parts = bed(state, enamel)
    parts += [
        block("Guide", (0, 7.5, 1.5), (16, 1, 27), STEEL),
        block("Cleat", (0, 4, 15.5), (12, 4, 1), STEEL, front=vent(STEEL)),
        Node("Tray", (0, 0, -6), children=[
            block("Plate", (0, 9, 0), (16, 2, 13), BRASS, top=arrows(enamel)),
            block("Edge", (0, 9, 7), (14, 2, 1), enamel),
            *payload(10, 0, tracks, 2, 18),
        ]),
        block("Intake", (0, 15.5, -13.5), (18, 17, 2), GRAPHITE),
        Node("Inlet", (0, 14.5, -14.5), quat("y", 180), [
            block("Screen", (0, 0, .5), (16, 13, 1), enamel, front=vent(enamel))]),
    ]
    tracks["Tray"] = move((0, 0, 1), (0, 0), (2, 1), (6, 6), (12, 6), (16, 14), (18, 14), (23, 0))
    for side in (-1, 1):
        parts += [
            block("Cheek", (side * 11, 15.5, -1), (4, 17, 23), enamel),
            block("Spindle", (side * 11, 15, 12), (3, 16, 3), STEEL),
            block("Socket", (side * 11, 9, 12.5), (5, 4, 5), BRASS),
            block("Stop", (side * 11, 22, 12), (5, 4, 5), BRASS),
            block("CapBolt", (side * 11, 22, 15), (2, 2, 1), STEEL),
            block("FootBolt", (side * 11, 9, 15.5), (2, 2, 1), STEEL),
            *drive(side, tracks),
        ]
    parts += [
        *shelf("Beam", 28, 28, 24, 26, enamel),
        *shelf("Lip", 30, 26, 26, 28, BRASS),
        *lamp(state, 23.5, 14),
    ]
    if split:
        for s, name in ((-1, "WestJaw"), (1, "EastJaw")):
            parts.append(Node(name, children=[
                block("Tong", (s * 4.5, 23, 0), (4, 6, 9), STEEL),
                block("Grip", (s * 4.5, 20, 0), (5, 2, 12), BRASS),
                block("Slider", (s * 4.5, 28, 0), (4, 6, 15), RED),
                block("Ridge", (s * 4.5, 31.5, 0), (3, 1, 11), BRASS),
            ]))
            tracks[name] = move((s, 0, 0), (0, 0), (5, 0), (8, -2), (9, -2), (12, 1.5), (20, 1.5), (23, 0))
            wing = "LeftFold" if s < 0 else "RightFold"
            parts.append(Node(wing, (s * 9, 28.5, 0), children=[
                block("Flap", (s * 2.5, 0, 0), (5, 1, 15), RED),
                block("Trim", (s * 2.5, 1, 0), (1, 1, 13), BRASS),
            ]))
            for z in (-8.5, 8.5):
                parts.append(block("Knuckle", (s * 10, 29, z), (2, 2, 2), STEEL))
            tracks[wing] = swing("z", (0, 0), (5, 0), (8, s * 35), (12, s * 35), (16, 0))
        parts += [
            *shelf("Hood", 17, 24, 28, 29, RED),
            block("Splitter", (0, 29.5, -10), (14, 1, 3), STEEL),
        ]
    else:
        parts += [
            *shelf("Cap", 26, 24, 28, 30, enamel),
            block("Track", (0, 30.5, 0), (16, 1, 16), BRASS),
            block("Index", (0, 31.5, 0), (14, 1, 14), COBALT, top=arrows(COBALT)),
            Node("Die", children=[
                block("Shaft", (0, 26, 0), (5, 6, 5), STEEL),
                block("Stamp", (0, 23.5, 0), (14, 1, 12), BRASS),
                block("Seal", (0, 22.5, 0), (10, 1, 8), RED),
            ]),
        ]
        tracks["Die"] = move((0, -1, 0), (0, 0), (6, 0), (8, 3), (10, 3), (12, 0))
    return parts, tracks


def port(state):
    """A hinged dispatch hood. The tray advances before lifting the shipment clear of the lid."""
    tracks = {
        "Hood": swing("x", (0, 0), (2, -6), (5, -52), (7, -60), (16, -60), (21, -4), (23, 0)),
        "Carriage": move((0, 0, 1), (0, 0), (5, 0), (9, 8), (15, 8), (19, 0)),
        "Pusher": move((0, 1, 0), (0, 0), (9, 0), (11, 4), (13, 6), (16, 0)),
        "Flight": move((0, 1, 0), (0, 0), (9, 0), (11, 4), (13, 13), (14, 17)),
    }
    parts = bed(state, COBALT, 30, 28)
    parts += [
        *lamp(state, 4.5, 14),
        block("Track", (0, 7.5, 3), (16, 1, 23), STEEL),
        block("Rear", (0, 10.5, -11), (21, 7, 5), COBALT),
        Node("Inlet", (0, 10.5, -13.5), quat("y", 180), [
            block("Slot", (0, 0, .5), (18, 7, 1), BRASS, front=vent(BRASS))]),
        Node("Carriage", children=[
            block("Base", (0, 8.5, 0), (16, 1, 12), BRASS),
            Node("Pusher", children=[
                block("Platter", (0, 9.5, 0), (14, 1, 11), RED),
                block("Stem", (0, 6, 0), (5, 6, 5), STEEL),
            ]),
            Node("Flight", children=payload(10, 0, tracks, 3, 14, w=12, h=5, d=9)),
        ]),
        Node("Hood", (0, 15, -10), children=[
            *shelf("Eave", 21, 18, 0, 2, BRASS, 8),
            *shelf("Canopy", 20, 17, 2, 4, COBALT, 8),
            block("Cap", (0, 4.5, 8), (14, 1, 12), BRASS),
            block("Arrow", (0, 5.5, 8), (12, 1, 10), RED, top=arrows(RED)),
            block("Lip", (0, -2.5, 16), (17, 5, 2), RED),
            block("Mouth", (0, -2, 17.5), (13, 2, 1), BRASS),
        ]),
    ]
    for s in (-1, 1):
        parts += [
            block("Guide", (s * 11, 8.5, 1), (4, 3, 24), STEEL),
            block("Cheek", (s * 12.5, 11, -7.5), (3, 8, 12), COBALT),
            sh.standing("HingePin", (s * 10.5, 15, -10), "+X" if s > 0 else "-X",
                        sh.slab("Pin", sh.disc(8), 0, 4, b.metal(BRASS))
                        + sh.slab("Bolt", sh.disc(4), 4, 5, b.metal(STEEL))),
            block("Tube", (s * 11, 12, 6), (4, 4, 12), COPPER),
            block("Glass", (s * 13.5, 12, 6), (1, 2, 10), LAMPS[state]),
        ]
        for z in (0, 12):
            parts.append(block("Cuff", (s * 11, 12.5, z), (6, 5, 2), BRASS))
    return parts, tracks


@b.painter
def envelope(face, w, h, seed):
    img = px.fill(w, h, IVORY, 1)
    px.raised(img, IVORY, 0, 0, w - 1, h - 1)
    for x in range(1, w - 1):
        y = min(x, w - 1 - x) * 2 // 3
        px.rect(img, IVORY, 3, x, 1, x, y)
        px.put(img, COPPER, 1, x, y + 1)
        px.put(img, IVORY, 0, x, h - 1 - y)
    px.rect(img, RED, 2, w // 2 - 2, 3, w // 2 + 1, 5)
    px.rivet(img, w // 2 - 1, 3, RED)
    return img


def postbox(state, enamel=RED):
    """The shutter slides up the outside of the arch. The side flag swings from its own rivet."""
    tracks = {
        "Flag": swing("x", (0, 0), (4, -64), (6, -95), (8, -90), (15, -90), (21, 0)),
        "Door": move((0, 1, 0), (0, 0), (3, 5), (6, 11), (17, 11), (22, 0)),
        "Shelf": move((0, 0, 1), (0, 0), (5, 0), (9, 7), (11, 8), (15, 8), (19, 0)),
    }
    parts = bed(state, enamel, 26, 28)
    parts += [
        *lamp(state, 4.5, 14),
        block("Inner", (0, 13, -11.5), (18, 12, 3), GRAPHITE),
        block("Back", (0, 14, -13.5), (16, 14, 1), enamel),
        Node("Shelf", (0, 0, -2), children=[
            block("Slide", (0, 8, 0), (16, 2, 14), STEEL),
            *payload(9, 0, tracks, 5, 15),
        ]),
        Node("Door", children=[
            block("Frame", (0, 14.5, 13.5), (18, 11, 1), BRASS),
            block("DoorPlate", (0, 14, 14.5), (16, 10, 1), enamel),
            block("Emblem", (0, 14, 15.5), (12, 8, 1), IVORY, front=envelope()),
        ]),
        block("Lintel", (0, 20.5, 0), (24, 3, 24), BRASS),
        block("Arch", (0, 24, 0), (24, 4, 24), enamel),
        block("Cove", (0, 27, 0), (22, 2, 24), enamel),
        block("Rise", (0, 29, 0), (18, 2, 24), enamel),
        block("Crown", (0, 30.5, 0), (14, 1, 24), BRASS),
        block("Ridge", (0, 31.5, 0), (12, 1, 22), enamel, top=lid(enamel)),
        block("Keyhole", (0, 24, 12.5), (12, 2, 1), GRAPHITE),
        Node("Flag", (14, 16, -6), children=[
            block("Pole", (0, 0, 7), (2, 2, 10), BRASS),
            block("Pennant", (0, 2.5, 10), (2, 3, 5), RED),
            block("Tip", (0, 4.5, 10), (2, 1, 5), BRASS),
        ]),
        sh.standing("Hub", (12, 16, -6), "+X", sh.slab("Pivot", sh.disc(5), 0, 4, b.metal(STEEL))),
    ]
    for s in (-1, 1):
        parts += [
            block("Wall", (s * 10.5, 13, 0), (3, 12, 26), enamel),
            block("Trim", (s * 10.5, 13, 13.5), (3, 12, 1), BRASS),
            block("RearTrim", (s * 10.5, 13, -13.5), (3, 12, 1), BRASS),
        ]
    return parts, tracks


def link(state):
    """A brass counting rotor sweeps above a ruled stock book."""
    tracks = {"Reader": swing("y", (0, 0), (4, 32), (8, 105), (12, 180), (16, 255), (20, 328), (23, 360))}
    parts = bed(state, COBALT, 22, 20)
    parts += [
        *lamp(state, 4.5, 10),
        *shelf("Cover", 20, 18, 7, 9, COBALT),
        block("Ledger", (0, 9.5, 5), (18, 1, 8), RED),
        block("Backbone", (0, 10.5, 5), (2, 1, 8), BRASS),
        block("LeftPage", (-4.5, 10.5, 5), (7, 1, 7), IVORY, top=bill()),
        block("RightPage", (4.5, 10.5, 5), (7, 1, 7), IVORY, top=bill()),
        Node("Reader", (0, 19, -4), children=[
            block("Arm", (0, 0, 0), (18, 2, 3), BRASS),
            block("Fob", (8, 0, 0), (3, 4, 5), RED),
            block("Brush", (-8, 0, 0), (3, 4, 5), COBALT),
            block("Probe", (-8, -3, 0), (2, 2, 3), STEEL),
        ]),
    ]
    for name, diameter, y0, y1, ramp in (
        ("Plinth", 10, 9, 11, BRASS), ("Core", 6, 11, 16, COPPER), ("LowerLoop", 8, 12, 13, BRASS),
        ("Loop", 8, 14, 15, BRASS), ("Post", 4, 16, 18, STEEL), ("Spire", 4, 20, 22, STEEL), ("Foot", 7, 22, 23, BRASS),
        ("Beacon", 6, 23, 28, LAMPS[state] if state != "Idle" else TEAL),
        ("Dome", 5, 28, 29, BRASS), ("Cap", 3, 29, 30, RED),
    ):
        parts.extend(sh.slab(name, sh.disc(diameter), y0, y1, b.metal(ramp), centre=(0, -4)))
    return parts, tracks


@b.painter
def docket(face, w, h, seed):
    img = px.fill(w, h, IVORY, 2)
    px.raised(img, IVORY, 0, 0, w - 1, h - 1)
    for y in range(2, h - 1, 3):
        for x in (1, w - 2):
            px.put(img, GRAPHITE, 1, x, y)
        px.rect(img, STEEL, 2, 4, y, w - 4 - (y % 4), y)
    px.rect(img, RED, 2, w - 8, 2, w - 4, 5)
    px.rivet(img, w - 7, 2, RED)
    return img


def requester(state):
    """The push key punches down. The docket travels through the slot between two rollers."""
    tracks = {
        "Docket": move((0, 1, 0), (0, 0), (5, 0), (10, 6), (16, 6), (22, 0)),
        "Button": move((0, -1, 0), (0, 0), (4, 3), (6, 3), (9, 0)),
    }
    parts = bed(state, RED, 24, 24)
    parts += [
        *lamp(state, 4.5, 12),
        *shelf("Cover", 22, 22, 7, 9, RED),
        block("Platen", (0, 12.5, -5), (21, 7, 11), COBALT),
        block("Docket", (0, 18, -5), (16, 14, 1), IVORY, front=docket()),
        block("Intake", (0, 16.5, -5), (18, 1, 3), GRAPHITE),
        block("LeadingEdge", (0, 16.5, -3), (18, 1, 1), BRASS),
        Node("Button", children=[
            block("Stem", (0, 13, 6), (5, 6, 4), STEEL),
            *shelf("Rim", 12, 9, 15, 17, BRASS, 6),
            *shelf("Key", 10, 7, 17, 19, RED, 6, (1,)),
        ]),
        *shelf("Seat", 14, 10, 9, 11, BRASS, 6),
        *shelf("Spring", 8, 6, 11, 12, GRAPHITE, 6, (1,)),
    ]
    for s, name in ((-1, "WestWheel"), (1, "EastWheel")):
        parts.append(sh.standing("Guide", (s * 10.5, 15, -5), "+X" if s > 0 else "-X",
                                 sh.slab("Roller", sh.disc(10), 0, 2, b.metal(BRASS))
                                 + sh.slab("Axle", sh.disc(6), 2, 3, b.metal(COBALT))
                                 + [block("Handle", (3, 3, 0), (2, 2, 2), STEEL)], spin=name))
        tracks[name] = swing("x", (0, 0), (5, 0), (10, 70), (16, 70), (22, 0))
    return parts, tracks


MACHINES = (
    ("Packager", press, [((-15, 0, -16), (15, 32, 15))]),
    ("Repackager", lambda state: press(state, True), [((-15, 0, -16), (15, 32, 15))]),
    ("Delivery_Port", port, [((-15, 0, -16), (15, 14, 14)), ((-12, 14, -8), (12, 21, 13))]),
    ("Postbox", postbox, [((-13, 0, -16), (13, 26, 14)), ((-10, 26, -12), (10, 32, 12))]),
    ("Stock_Link", link, [((-11, 0, -12), (11, 11, 10)), ((-5, 11, -1), (5, 30, 9)),
                          ((-10, 16, 1), (10, 21, 7))]),
    ("Stock_Requester", requester, [((-12, 0, -14), (12, 11, 12)), ((-13, 11, -1), (13, 19, 11)),
                                    ((-8, 19, 4), (8, 25, 6)), ((-6, 11, -10), (6, 19, -2))]),
)
RECIPES = {
    "Packing_Bale": [("Ingredient_Fibre", 8), ("Wood_Planks", 2)],
    "Packager": [("Kinetic_Packing_Bale", 1), ("Ingredient_Bar_Iron", 4), ("Kinetic_Cogwheel", 2),
                 ("Ingredient_Crystal_Red", 2), ("Kinetic_Brass_Ferrule", 2)],
    "Repackager": [("Kinetic_Packager", 1)],
    "Delivery_Port": [("Kinetic_Item_Vault", 1), ("Kinetic_Plate_Bronze", 2), ("Kinetic_Cogwheel", 1)],
    "Postbox": [("Kinetic_Item_Vault", 1), ("Kinetic_Plate_Copper", 2), ("Ingredient_Stick", 1)],
    "Stock_Link": [("Kinetic_Wireless_Link", 1), ("Kinetic_Item_Vault", 1), ("Kinetic_Brass_Billet", 1)],
    "Stock_Requester": [("Kinetic_Stock_Link", 1), ("Ingredient_Bar_Iron", 1), ("Ingredient_Crystal_Red", 1)],
    "Address_Tag": [("Ingredient_Fibre", 2), ("Ingredient_Bar_Copper", 1)],
}


def parcel_actions():
    hold = {"Type": "Charging", "DisplayProgress": True, "AllowIndefiniteHold": True,
            "CancelOnOtherClick": True, "FailOnDamage": True, "OnItemChangeBehavior": "Cancel",
            "Next": {delay: {"Type": "KineticParcelUse", "Charge": strength}
                     for strength, delay in enumerate(("0.05", "0.35", "0.7", "1.0"), start=1)}}
    return {
        "Primary": {"RequireNewClick": True, "ClickQueuingTimeout": 0, "Interactions": [hold]},
        "Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "KineticParcelUse"}]},
    }


def common_item(name, model, block_item=True):
    key = "Kinetic_" + name
    icon = f"Icons/ItemsGenerated/{key}.png"
    model.pack()
    b.write_report(f"{key}_Held", model, px.KINETIC)
    save_png(render_icon(model, yaw=-34, pitch=24), b.KINETIC / "Common" / icon)
    data = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block",
        **b.held_item(b.KINETIC, key, model),
    }
    if name in RECIPES:
        data["Categories"] = ["Infinite.Logistics"]
        data["Recipe"] = {
            "Input": [{("ResourceTypeId" if part == "Wood_Planks" else "ItemId"): part, "Quantity": n}
                      for part, n in RECIPES[name]],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    else:
        # A package gets its identity and contents when a station seals it.
        data["Variant"] = True
        data["Interactions"] = parcel_actions()
    if not block_item:
        data["MaxStack"] = 1
    return data


def skin(base):
    return [{"Texture": base + ".png", "Weight": 1}]


def save_item(name, data, bounds=None):
    key = "Kinetic_" + name
    if bounds:
        write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
        data["BlockType"] = {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": (
                "Pipe" if name == "Stock_Link" else "All" if name in ("Packager", "Repackager") else "NESW"),
            "CustomModel": FOLDER + name + ".blockymodel", "CustomModelTexture": skin(FOLDER + name),
            "HitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
            "ParticleColor": "#B87333" if name == "Packing_Bale" else
                "#B21E1E" if name in ("Repackager", "Postbox", "Stock_Requester") else "#123D8F",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            **data.get("BlockType", {}),
        }
        if name == "Postbox":
            # The component returns the enamelled shell alongside the original mail.
            data["BlockType"]["Gathering"]["Breaking"]["DropList"] = "Empty"
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", data)


def station(kind, make, state):
    # Build toward the viewer, then face the local outfeed north for the world's NESW rotations.
    b._made[0] = 31000 + 1000 * kind
    parts, tracks = make(state)
    model = Model([Node("Station", rot=quat("y", 180), children=parts)])
    if state == "Loaded":
        model.find("Carton").hidden = model.find("Dispatch").hidden = False
        if kind < 2:
            model.find("Tray").pos = (0, 0, 8)
        elif kind == 3:
            model.find("Flag").rot = quat("x", -90)
            model.find("Door").pos = (0, 11, 0)
            model.find("Shelf").pos = (0, 0, 6)
    return model, tracks


def postbox_enamels(states):
    """Share the flag geometry and shutter tracks across all the enamel finishes."""
    from power_colours import WOOL, material
    base = FOLDER + "Postbox"
    original = {}
    for state in ("Idle", "Loaded"):
        model, _ = station(3, postbox, state)
        model.pack()
        original[state] = model.to_json()
    for name, colour in WOOL.items():
        if name == "Red":
            continue
        ramp = material(name, colour)
        for state in ("Idle", "Active", "Paused", "Blocked", "Loaded"):
            model, _ = station(3, lambda pose: postbox(pose, ramp), state)
            model.pack()
            assert model.to_json() == original["Loaded" if state == "Loaded" else "Idle"]
            path = base + "_" + name + "_" + state
            save_png(model.texture, b.KINETIC / "Common" / (path + ".png"))
            key = "Tint" + name.replace("_", "") + state
            states[key] = dict(states.get(state, {}), CustomModelTexture=skin(path), ParticleColor="#" + colour)


def machine(kind, name, make, bounds):
    base = FOLDER + name
    common = b.KINETIC / "Common"
    idle, tracks = station(kind, make, "Idle")
    idle.pack()
    assert sh.count_nodes(idle.nodes) <= 143
    assert all(idle.find(key) for key in tracks)
    b.write_report(name, idle, px.KINETIC)
    b.write_small_json(common / (base + ".blockymodel"), idle.to_json())
    save_png(idle.texture, common / (base + ".png"))
    clip = {"formatVersion": 1, "duration": FRAMES, "holdLastKeyframe": True, "nodeAnimations": tracks}
    b.write_small_json(common / (base + ".blockyanim"), clip)
    states = {}
    for state in ("Active", "Paused", "Blocked", "Loaded"):
        if state == "Loaded" and kind >= 4:
            continue
        variant, _ = station(kind, make, state)
        variant.pack()
        b.write_report(name + state, variant, px.KINETIC)
        path = base + "_" + state
        save_png(variant.texture, common / (path + ".png"))
        states[state] = {"CustomModelTexture": skin(path)}
        if state == "Loaded":
            b.write_small_json(common / (path + ".blockymodel"), variant.to_json())
            states[state]["CustomModel"] = path + ".blockymodel"
        else:
            assert variant.to_json() == idle.to_json()
        if state == "Active":
            states[state].update(CustomModelAnimation=base + ".blockyanim", CustomModelAnimationSpeed=1, Looping=False)
    if kind == 3:
        postbox_enamels(states)
    # Display the static parcel on the open presses and keep the postbox door closed in hand.
    sample, _ = station(kind, make, "Loaded" if kind < 2 else "Idle")
    held = Model(sample.nodes[0].children)
    if 2 <= kind < 4:
        # The preview renderer draws even hidden boxes. Omit the cargo from closed machines.
        tray = held.find("Flight" if kind == 2 else "Shelf")
        tray.children = [child for child in tray.children if not child.hidden]
    data = common_item(name, held)
    if kind < 4:
        data["Tags"] = {"Infinite": ["ItemPort"]}
    use = {"Type": "OpenCustomUI", "Page": {"Id": LEDGER}} if kind == 4 else {"Type": "KineticFreightUse"}
    data["BlockType"] = {
        "BlockEntity": {"Components": {"KineticFreight": {"Kind": kind, **({"NewStockGroup": True} if kind in (4, 5) else {})}}},
        "State": {"Definitions": states},
        "InteractionHint": "kinetic.interactionHints." + ("stockLedger" if kind == 4 else "freight"),
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [use]}},
    }
    save_item(name, data, bounds)


def build_freight():
    seed = b._made[0]
    try:
        for kind, (name, make, bounds) in enumerate(MACHINES):
            machine(kind, name, make, bounds)
        # Allow either press to be converted back into the other at the Workbench.
        output = {"ItemId": "Kinetic_Packager", "Quantity": 1}
        write_json(b.KINETIC / "Server/Item/Recipes/Infinite/Freight/Kinetic_Crafting_Reset_Packager.json", {
            "Input": [{"ItemId": "Kinetic_Repackager", "Quantity": 1}],
            "PrimaryOutput": output, "Output": [output], "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        })
        b._made[0] = 38000
        packing = bale()
        packing_data = common_item("Packing_Bale", packing)
        base = b.KINETIC / "Common" / FOLDER / "Packing_Bale"
        b.write_small_json(base.with_suffix(".blockymodel"), packing.to_json())
        save_png(packing.texture, base.with_suffix(".png"))
        save_item("Packing_Bale", packing_data, [((-15, 0, -15), (15, 30, 15))])
        tag = common_item("Address_Tag", address_tag(), False)
        tag["Interactions"] = {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "KineticAddressTagUse"}]}}
        save_item("Address_Tag", tag)
        save_item("Package", common_item("Package", carton(), False))
        save_item("Large_Package", common_item("Large_Package", carton(True), False))
        parcel_designs()
        floor_parcels()
        ledger()
    finally:
        b._made[0] = seed


def ledger_header(frame):
    """A dispatch scanner. The shuttle follows one label, stamps it and returns for the next."""
    img = clear(256, 30)
    step = max(frame - 1, 0)
    paste(img, plate(212, 8, STEEL, 121), 22, 22)
    for i in range(24):
        x = 32 + i * 8
        paste(img, plate(7, 6, GRAPHITE, 122, 2, 1), x, 23)
        px.rivet(img, x + 2, 25, STEEL)
        offset = 2 * step % 8
        px.rect(img, BRASS, 2, x + offset, 22, x + offset + 5, 23)
    # Shield the transition between the first and last frame behind the brass ends.
    line = clear(192, 14)
    if frame:
        for i in range(-1, 6):
            x = i * 32 + 2 * step
            paste(line, plate(20, 13, COPPER, 133, 2, 1), x, 1)
            px.rect(line, IVORY, 1, x + 12, 1, x + 14, 13)
            px.rect(line, IVORY, 3, x + 12, 1, x + 12, 12)
            paste(line, bill()("front", 7, 7) if x > 108 else plate(7, 7, IVORY, 145), x + 3, 4)
    paste(img, line, 32, 8)
    paste(img, plate(112, 4, STEEL, 127, cut=1), 72, 1)
    for x in (69, 181):
        paste(img, plate(6, 23, BRASS, 111 + x, 3, 1), x, 2)
        px.rivet(img, x + 2, 5, STEEL)
    head = 98 + (min(2 * step, 6 * (16 - step)) if frame else 0)
    drop = (0, 0, 1, 3, 5, 5, 5, 5, 5, 5, 4, 2, 0, 0, 0, 0)[step] if frame else 0
    paste(img, plate(10, 8, STEEL, 117, 2, 1), head + 7, drop)
    paste(img, plate(24, 4, RED, 151, 2, 1), head, 6 + drop)
    px.rect(img, TEAL if drop else GRAPHITE, 3, head + 5, 8 + drop, head + 18, 8 + drop)
    for x in (16, 208):
        paste(img, plate(32, 24, BRASS, 155, 3, 4), x, 6)
        paste(img, plate(28, 21, COBALT, 159), x + 2, 9)
        paste(img, inset(20, 15), x + 6, 12)
        for i in range(4):
            height = (4, 8, 6, 10)[(i + step // 2) % 4] if frame else 2
            left = x + 9 + 4 * i
            px.rect(img, TEAL if frame else STEEL, 1, left, 23 - height, left + 1, 23)
            px.rect(img, TEAL if frame else STEEL, 3, left, 23 - height, left + 1, 24 - height)
    return img


def ledger_front():
    img = clear(312, 356)
    paste(img, plate(304, 316, COBALT, 217, cut=5), 4, 31)
    paste(img, plate(310, 22, COBALT, 218, cut=3), 1, 29)
    for x in (3, 294):
        paste(img, plate(15, 285, STEEL, 231 + x), x, 54)
        paste(img, plate(9, 270, RED, 247 + x), x + 3, 61)
        for y in (55, 172, 322):
            paste(img, plate(17, 16, BRASS, 250 + y, 3), x - 1, y)
            px.bolt(img, x + 6, y + 6)
    paste(img, plate(312, 13, STEEL, 257), 0, 343)
    for y in (49, 310, 339):
        paste(img, plate(310, 5, BRASS, 229 + y, 3, 1), 1, y)
        for x in range(12, 308, 24):
            px.rivet(img, x, y + 1, STEEL)
    paste(img, plate(172, 16, BRASS, 267, 3), 70, 31)
    for x in (74, 235):
        px.screw(img, x, 38, BRASS)
    for x in (8, 299):
        px.bolt(img, x, 348)
    for width, h, x, y in ((155, 25, 22, 58), (106, 25, 184, 58), (268, 198, 22, 87),
                           (268, 22, 22, 287), (268, 20, 22, 317)):
        paste(img, inset(width, h), x, y)
    for i in range(6):
        y = 99 + 30 * i
        px.rect(img, GRAPHITE, 3, 28, y, 284, y)
        px.rect(img, GRAPHITE, 0, 28, y + 1, 284, y + 1)
        px.rect(img, GRAPHITE, 2, 210, y + 3, 210, y + 29)
    return img


def empty_ledger():
    """Show where the link mounts, with an intake on one side and the remote order key on the other."""
    img = px.fill(260, 182, GRAPHITE, 1)
    paste(img, plate(242, 134, COBALT, 407, 1, 5), 9, 21)
    paste(img, inset(232, 124), 14, 26)
    for x in (18, 238):
        for y in (31, 142):
            px.rivet(img, x, y, BRASS)
    # A dotted link from the antenna to the request key.
    for x in range(147, 206, 6):
        px.rect(img, TEAL, 1, x, 62, x + 2, 63)
    for i in range(3):
        px.rect(img, TEAL, 2, 204 - i * 3, 75 - i * 3, 205 - i * 3, 77 - i * 3)
        px.rect(img, TEAL, 2, 204 + i * 3, 75 - i * 3, 205 + i * 3, 77 - i * 3)
    px.rect(img, TEAL, 1, 204, 62, 205, 72)
    # Side view of a linked packing press with a vault directly behind it.
    paste(img, plate(200, 5, STEEL, 431, 2, 1), 30, 118)
    paste(img, plate(50, 46, STEEL, 433, 2, 4), 51, 72)
    paste(img, plate(44, 40, COBALT, 437), 54, 75)
    for x in (58, 87):
        paste(img, plate(5, 44, BRASS, 441, 3, 1), x, 73)
        px.rivet(img, x + 1, 79, STEEL)
        px.rivet(img, x + 1, 110, STEEL)
    paste(img, plate(22, 20, BRASS, 451), 64, 85)
    paste(img, plate(18, 16, RED, 453), 66, 87)
    px.bolt(img, 73, 93)
    paste(img, plate(51, 46, COBALT, 463), 101, 72)
    paste(img, inset(30, 26), 119, 84)
    paste(img, plate(51, 5, BRASS, 467, 3, 1), 101, 76)
    paste(img, plate(51, 5, BRASS, 468, 3, 1), 101, 110)
    paste(img, plate(19, 15, COPPER, 471, 2, 1), 129, 93)
    px.rect(img, IVORY, 3, 141, 93, 143, 107)
    paste(img, bill()("front", 7, 7), 132, 97)
    paste(img, plate(31, 10, COBALT, 473), 111, 62)
    paste(img, plate(11, 12, BRASS, 479), 121, 53)
    paste(img, plate(22, 3, STEEL, 483, 2, 1), 115, 56)
    paste(img, plate(9, 9, TEAL, 487), 122, 47)
    paste(img, plate(40, 13, RED, 491), 184, 105)
    paste(img, plate(24, 19, IVORY, 497), 186, 86)
    paste(img, docket()("front", 20, 15), 188, 88)
    paste(img, plate(16, 11, BRASS, 499), 204, 94)
    paste(img, plate(18, 6, RED, 503, 2, 1), 203, 90)
    return img


def ledger_controls():
    key = "%kinetic.customUI.ledger."
    for i in range(17):
        name = f"Top{i or 'Idle'}"
        yield f"""Group #{name} {{
      {anchor(28, 0, 256, 30)}
      Background: "{LEDGER}/{name}.png";
      Visible: false;
    }}"""
    yield button("Code", "Action", "", 26, 30, dynamic=True, hidden=True)
    yield label(key + "title", 78, 31, 156, 16, 18, "#3a2205")
    yield label(key + "network", 26, 61, 59, 18, 16)
    yield button("Minus", "Small", "-", 86, 61)
    yield label("", 108, 60, 39, 20, 19, "#7cfbe3", " #Network")
    yield button("Plus", "Small", "+", 149, 61)
    for order, x, caption in (("Name", 187, "sortName"), ("Count", 238, "sortCount")):
        yield button("Sort" + order, "Action", key + caption, x, 60)
        yield f"""Group #By{order} {{
      {anchor(x + 6, 79, 37, 2)}
      Background: "{LEDGER}/Sort.png";
      Visible: false;
    }}"""
    yield button("Catalogue", "Action", "", 235, 30, dynamic=True)
    yield f"""Group #ListCaption {{
      LayoutMode: Full;
      {anchor(0, 87, 312, 13)}
      {label(key + "items", 58, 0, 150, 13, 14, "#eecb6a")}
      {label(key + "quantity", 210, 0, 76, 13, 14, "#eecb6a")}
    }}"""
    yield label(key + "gridHint", 24, 87, 264, 13, 14, "#eecb6a", " #GridCaption")
    yield grid("Offers", 22, 101, 9, 178)
    for i in range(6):
        y = 101 + i * 30
        fields = grid("Icon" + str(i), 28, 0)
        fields += f"""
      Button #Pick{i} {{
        {anchor(59, 2, 149, 24)}
        Style: (
          Default: (Background: #292e36),
          Hovered: (Background: #3a5055),
          Pressed: (Background: #1c2226),
          Sounds: $C.@ButtonSounds
        );
        {label("", 0, 0, 149, 24, 16, "#fffaec", f" #Item{i}")}
      }}"""
        fields += "\n      " + label("", 212, 0, 73, 28, 17, "#7cfbe3", f" #Count{i}")
        yield f"""Group #Row{i} {{
      LayoutMode: Full;
      {anchor(0, y, 312, 28)}
      Visible: false;
      {fields}
    }}"""
    yield f"""Group #Empty {{
      LayoutMode: Full;
      {anchor(26, 101, 260, 182)}
      Visible: false;
      Background: "{LEDGER}/Empty.png";
      {label(key + "empty", 0, 28, 260, 18, 18, "#7cfbe3")}
      {label(key + "setup", 0, 126, 260, 18, 15)}
    }}"""
    yield f"""Group #NoResults {{
      LayoutMode: Full;
      {anchor(26, 101, 260, 182)}
      Visible: false;
      {label(key + "notFound", 0, 48, 260, 18, 18, "#7cfbe3")}
      {label(key + "tryAgain", 0, 88, 260, 18, 15)}
    }}"""
    yield f"""Group #StockPager {{
      LayoutMode: Full;
      {anchor(0, 288, 312, 21)}
      {label(key + "total", 27, 1, 56, 18)}
      {label("", 82, 0, 75, 19, 16, "#7cfbe3", " #Total")}
      {label(key + "page", 156, 1, 30, 18)}
      {button("Previous", "Small", "<", 187, 1)}
      {label("", 208, 0, 56, 19, 16, "#7cfbe3", " #Page")}
      {button("Next", "Small", ">", 264, 1)}
    }}"""
    for group, text, pos, w, colour in (
        ("Paused", "paused", 24, 264, "#eecb6a"), ("Online", "connected", 6, 62, "#7cfbe3"),

    ):
        y = 31 if group == "Online" else 318
        yield f"""Group #{group} {{
      LayoutMode: Full;
      {anchor(pos, y, w, 18)}
      Visible: false;
      {label(key + text, 0, 0, w, 18, 14, colour)}
    }}"""
    yield f"""Group #Order {{
      LayoutMode: Full;
      {anchor(24, 318, 264, 18)}
      {ledger_input("Search", "search", 0, 0, 130, 48)}
      {button("SearchSync", "Action", "", 133, -1, dynamic=True, width=79)}
      {button("Categories", "Action", "", 215, -1, dynamic=True)}
    }}"""
    groups = []
    for i in range(6):
        groups.append(f"""Group #GroupRow{i} {{
        LayoutMode: Full;
        {anchor(0, 14 + i*30, 312, 28)}
        Visible: false;
        {grid("GroupIcon" + str(i), 28, 0)}
        {label("", 56, 0, 107, 28, 15, "#fffaec", f" #GroupName{i}")}
        {button("Fold" + str(i), "Action", "", 164, 4, dynamic=True)}
        {button("Hide" + str(i), "Action", key + "hide", 215, 4)}
        {button("DropGroup" + str(i), "Small", "-", 266, 4)}
      }}""")
    yield f"""Group #CategoryPanel {{
      LayoutMode: Full;
      {anchor(0, 87, 312, 195)}
      Visible: false;
      {label(key+"categories", 28, 0, 256, 13, 14, "#eecb6a")}
      {label(key+"categoryHelp", 28, 75, 256, 25, 16, "#7cfbe3", " #GroupHelp")}
      {" ".join(groups)}
    }}"""
    yield button("NewGroup", "Action", key+"newGroup", 26, 288, hidden=True)
    yield button("Take", "Action", key+"take", 79, 288, hidden=True)
    yield label("", 129, 288, 54, 20, 15, "#eecb6a", " #Register")
    yield button("Outlet", "Action", "", 184, 288, hidden=True, dynamic=True)
    yield button("ShowAll", "Action", key+"restore", 237, 288, hidden=True)


def ledger_input(name, hint, x, y, w, limit):
    return f"""TextField #{name} {{
      {anchor(x, y, w, 18)}
      Padding: (Left: 10, Right: 10);
      Style: (FontSize: 16, TextColor: #fff3da);
      PlaceholderStyle: (FontSize: 15, TextColor: #adbdc9);
      PlaceholderText: %kinetic.customUI.ledger.{hint};
      MaxLength: {limit};
    }}"""


def ledger_cart():
    from infinite_art.timetable_screen import WHITE, key as pick, panel
    key = "%kinetic.customUI.ledger."
    yield button("Write", "Action", key+"write", 26, 30)
    yield button("Load", "Action", key+"load", 77, 30)
    yield label(key+"cart", 127, 31, 104, 16, 16, "#3a2205")
    yield button("Partial", "Action", "", 233, 30, dynamic=True)
    yield ledger_input("Destination", "address", 24, 61, 151, 25)
    yield button("Access", "Action", "", 187, 60, dynamic=True)
    yield button("Step", "Action", "", 238, 60, dynamic=True)
    yield label(key + "lines", 58, 87, 150, 13, 14, "#eecb6a")
    yield label(key + "amount", 210, 87, 76, 13, 14, "#eecb6a")
    for i in range(6):
        yield f"""Group #Cart{i} {{
      LayoutMode: Full;
      {anchor(0, 101 + i*30, 312, 28)}
      Visible: false;
      {grid("Product" + str(i), 28, 0)}
      {label("", 59, 0, 149, 28, 16, "#fffaec", f" #Line{i}")}
      {button("Less"+str(i), "Small", "-", 214, 4)}
      {label("", 235, 0, 28, 28, 14, "#7cfbe3", f" #Amount{i}")}
      {button("Add"+str(i), "Small", "+", 263, 4)}
    }}"""
    yield button("Clear", "Action", key+"clear", 26, 289)
    yield label("", 76, 288, 48, 19, 16, "#7cfbe3", " #LineTotal")
    yield button("CartPrev", "Small", "<", 126, 289)
    yield label("", 147, 288, 56, 19, 16, "#7cfbe3", " #CartPage")
    yield button("CartNext", "Small", ">", 203, 289)
    yield button("Send", "Action", key+"send", 238, 289)
    yield panel("Suggestions", [
        pick("Back", "Step", 28, 316, extra=label("‹", 0, 0, 22, 21, 22, WHITE)),
        pick("Suggest", "Call", 57, 316),
        pick("Forward", "Step", 262, 316, extra=label("›", 0, 0, 22, 21, 22, WHITE))
    ])
    yield label("", 24, 318, 264, 18, 15, "#fff1d5", " #Notice")


def ledger_program():
    key = "%kinetic.customUI.ledger."
    yield button("ReloadCode", "Action", key+"reload", 26, 30)
    yield button("BlankCode", "Action", key+"blank", 77, 30)
    yield label(key+"code", 127, 31, 104, 16, 16, "#3a2205")
    yield button("SampleCode", "Action", key+"sample", 233, 30)
    yield label("", 25, 61, 149, 18, 16, "#7cfbe3", " #ProgramLine")
    yield label("", 185, 61, 104, 18, 16, "#fff1d5", " #ProgramValue")
    yield label("", 27, 87, 258, 13, 15, "#eecb6a", " #ProgramStatus")
    for page in range(2):
        rows = []
        for i in range(6):
            n = page * 6 + i
            rows.append(f"""Group {{
        LayoutMode: Full;
        {anchor(26, 104 + i*30, 260, 22)}
        Background: #20262d;
        {label(str(n+1), 0, 2, 18, 18, 15, "#7cfbe3", f" #ScriptNumber{n}")}
        {ledger_input("Script"+str(n), "instruction", 19, 2, 240, 112)}
      }}""")
        group = "\n      ".join(rows)
        yield f"""Group #ProgramPage{page} {{
      LayoutMode: Full;
      {anchor(0, 0, 312, 284)}
      Visible: false;
      {group}
    }}"""
    for i, (action, caption) in enumerate((("Save", "save"), ("Run", "run"), ("Stop", "stop"), ("Tips", "tips"))):
        yield button(action+"Code", "Action", key+caption, 26 + 52*i, 289)
    yield button("PreviousCode", "Action", "‹", 234, 289, dynamic=True, width=23)
    yield button("PageCode", "Action", "›", 260, 289, dynamic=True, width=23)
    yield label("", 24, 318, 264, 18, 15, "#fff1d5", " #ProgramHint")


def ledger_right():
    yield f"""Group {{
      {anchor(28, 0, 256, 30)}
      Background: "{LEDGER}/TopIdle.png";
    }}"""
    for name, controls in (("CartPanel", ledger_cart()), ("ProgramPanel", ledger_program())):
        rows = "\n\n    ".join(controls)
        yield f"""Group #{name} {{
      LayoutMode: Full;
      {anchor(0, 0, 312, 356)}
      Visible: false;
      {rows}
    }}"""
    yield f"""Button #Close {{
      {anchor(287, 32, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}"""


def ledger():
    folder = b.KINETIC / "Common/UI/Custom/Pages/Infinite"
    save(ledger_front(), folder / LEDGER / "Front@2x.png")
    save(empty_ledger(), folder / LEDGER / "Empty@2x.png")
    save(px.fill(37, 2, TEAL, 3), folder / LEDGER / "Sort@2x.png")
    for frame in range(17):
        save(ledger_header(frame), folder / LEDGER / f"Top{frame or 'Idle'}@2x.png")
    rows = "\n\n    ".join(ledger_controls())
    cart = "\n\n    ".join(ledger_right())
    layout = f"""// tools/art/freight.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: 1248, Height: 712);

    Group {{
      LayoutMode: Full;
      Anchor: (Left: 0, Top: 0, Width: 624, Height: 712);
      Background: "{LEDGER}/Front.png";

      {rows}
    }}
    Group {{
      LayoutMode: Full;
      Anchor: (Left: 624, Top: 0, Width: 624, Height: 712);
      Background: "{LEDGER}/Front.png";

      {cart}
    }}
  }}
}}
"""
    (folder / f"{LEDGER}.ui").write_text(layout, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    build_freight()
