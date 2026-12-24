"""Powered workshop optics. A rotating engraving hoop, wildlife projector and cartridge archive."""

import copy
import json

import numpy as np

import build as b
import industry_parts
import steam_devices as devices
import storage
from assembly_shapes.arcane import standalone
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.particles import span, spawner
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from oil_processing import check_motion, lamp, rounded, snapshot
from steam_devices import identify

ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
CRYSTAL = "Circuitry_Rune_Crystal"
LOOM, HATCH, VAULT = "Rune_Loom", "Hatchery", "Archive"
CYCLE = 120
FIT, LIFT = 60, 120
REST = (0, 0, 0)


@b.painter
def display(face, w, h, seed, live, kind):
    """A diamond, a sprout or a bank of three drawers in the little instrument window."""
    icon = {
        LOOM: ("..#..", ".#.#.", "#.#.#", ".#.#.", "..#.."),
        HATCH: ("...##", "#.##.", ".##..", "..#..", ".###."),
        VAULT: ("#####", ".....", "#####", ".....", "#####"),
    }[kind]
    art = px.fill(w, h, FRAME, 0)
    px.border(art, FRAME, 0, 0, w - 1, h - 1, 1, 2, 4, 3)
    for j, row in enumerate(icon):
        for i, value in enumerate(row):
            if value == "#":
                px.put(art, EMERALD if live else VIOLET, 3 if j < 2 else 2, w // 2 - 3 + i, j + 1)
    for x in (2, w - 3):
        px.rect(art, DEEP_TEAL, 2, x, 2, x, h - 3)
        px.put(art, AMBER if not live else EMERALD, 3, x, 2)
    return art


@b.painter
def louvers(face, w, h, seed):
    """Short racks need narrow slats to fit between their upper and lower rails."""
    x, y = px.grid(w, h)
    across = x if w > h else y
    row = y if w > h else x
    art = px.image(FRAME, np.where(row % 2 == 0, 0, 3))
    art[across == 1, :3] = FRAME(1)
    art[(across == 0) | (row == 0), :3] = DEEP_TEAL(4)
    art[(across == max(w, h) - 1) | (row == min(w, h) - 1), :3] = DEEP_TEAL(1)
    return art


@b.painter
def crystal_glass(face, w, h, seed, live):
    """A long bright facet against blue-green glass, with a broken white glint."""
    x, y = px.grid(w, h)
    a = (x * 7 + y * 2) // max(2, w)
    tone = np.array([1, 3, 2, 2, 1, 1, 0, 2])[a % 8]
    art = px.image(EMERALD if live else TEAL, tone + int(live))
    art[(a == 1) & (y <= h // 2), :3] = PEARL(4)
    art[(y == h - 1) & (x > 0), :3] = DEEP_TEAL(3)
    return art


@b.painter
def column(face, w, h, seed, live):
    """Vertical energy cells with a line of reflected light and terminal collars."""
    x, y = px.grid(w, h)
    u = (x * 5) // w
    art = px.image(EMERALD if live else DEEP_TEAL, np.array([1, 4, 3, 2, 0])[u])
    art[(y == 0) | (y == h - 1), :3] = FRAME(0)
    art[(y % 5 == 1) & (x == 1), :3] = EMERALD(4 if live else 2)
    return art


@b.spatial
def engraving(face, w, h, where, seed, live, upright):
    """Continue each radial inscription across the individual steps of the ring."""
    x, y, z = where.transpose(2, 0, 1)
    v = y - 23 if upright else z
    r = np.hypot(x, v)
    outer = 9 if upright else 14
    angle = (np.arctan2(v, x) / (2 * np.pi) + 1) * (8 if upright else 12)
    arc = np.floor((angle % 1) * 7).astype(int)
    tone = np.where(r > outer - 1, 3, np.where(r > outer - 2.25, 2, 1))
    img = px.image(AMBER if upright else DEEP_TEAL, tone)
    img[arc == 0, :3] = FRAME(0)
    img[(arc == 1) & (r >= outer - 2), :3] = PEARL(3)
    lit = (arc >= 3) & (arc <= 5) & (r >= outer - 2.85) & (r < outer - .8)
    img[lit, :3] = EMERALD(4) if live else TEAL(2)
    img[(arc == 4) & (r >= outer - 1.1), :3] = AMBER(4)
    return img


def part(name, pos, size, ramp, tone=None, **faces):
    return Box(name, pos, size=size, paint={**b.metal(ramp, tone), **faces})


def glass(name, pos, size, paint, live):
    return Box(name, pos, size=size, paint=paint, shading="fullbright" if live else "standard")


def console(kind, deck, live):
    """Four corner posts sit in the cut-outs between the white door panels."""
    h = deck - 6
    body = [
        *rounded("Foot", 0, 0, 30, 30, 0, 2, b.metal(FRAME), (3, 2, 1)),
        *rounded("Seal", 0, 0, 28, 28, 2, 3, b.metal(DEEP_TEAL), (2, 1)),
        *rounded("Case", 0, 0, 28, 28, 3, deck - 3, b.enamel(), (4, 4, 4, 4)),
        *rounded("Band", 0, 0, 30, 30, deck - 3, deck - 2, b.metal(DEEP_TEAL), (3, 2, 1)),
        *rounded("Deck", 0, 0, 32, 32, deck - 2, deck, b.metal(FRAME), (5, 3, 2, 1, 1)),
        part("Back", (0, deck / 2, -14.5), (14, h, 1), FRAME, back=louvers()),
        part("Panel", (0, deck / 2, 14.5), (16, h, 1), DEEP_TEAL),
        part("Monitor", (0, deck / 2, 15.5), (14, 7, 1), FRAME, front=display(live, kind)),
    ]
    for sx, sz in b.CORNERS:
        body.append(part("Post", (12 * sx, (deck - 3) / 2, 12 * sz), (4, h - 3, 4), FRAME))
        body.append(Box("Catch", (12 * sx, deck - 4.5, 12 * sz), size=(4, 3, 4), paint=b.amber_cap()))
    for s in (-1, 1):
        body.append(Box("Grille", (14.5 * s, deck / 2, 0), size=(1, h, 14), paint=louvers()))
        for z in (-8.5, 8.5):
            body.append(part("Strut", (14.5 * s, deck / 2, z), (1, h, 3), FRAME))
            body.append(lamp("Strip", (15.5 * s, deck / 2, z), (1, h - 2, 2), live))
    return body


def jewel(live):
    """Faceted rune stone. Its narrow ends clear the inner orbit at every angle."""
    stone = []
    for low, high, size in ((-5, -4, 2), (-4, -2, 4), (-2, 2, 6), (2, 4, 4), (4, 5, 2)):
        stone.append(glass("Facet", (0, (low + high) / 2, 0), (size, high - low, size),
                           crystal_glass(live), live))
    return stone


def loom(live=False):
    """An upright engraving wheel turns through a second ring on the plinth."""
    nodes = console(LOOM, 12, live)
    nodes.extend(sh.slab("Pedestal", sh.disc(15), 12, 13, b.metal(PEARL, 2)))
    nodes.extend(sh.slab("Socket", sh.disc(10), 13, 14, b.metal(EMERALD, 1 + live)))
    ring = sh.slab("Inscription", sh.ring(28, 18), 0, 3,
                   {**b.metal(DEEP_TEAL), "top": engraving(live, False)})
    for i in range(6):
        turn = i * 60
        ring.append(Box("Index", sh.turned((0, 3.5, 11.5), turn), rot=quat("y", turn),
                        size=(3, 1, 4), paint=b.metal(AMBER if i % 2 else PEARL)))
    nodes.append(Node("Dial", (0, 12, 0), children=ring))
    marks = engraving(live, True)
    hoop = sh.slab("Hoop", sh.ring(18, 14), -1.5, 1.5, {**b.metal(AMBER), "top": marks, "bottom": marks})
    nodes.append(Node("Spindle", (0, 23, 0), children=[
        Node("Tilt", rot=quat("y", 20), children=[Node("Wheel", rot=quat("x", 90), children=hoop)]),
    ]))
    nodes.append(Node("Gem", (0, 23, 0), rot=quat("y", 45), children=jewel(live)))
    return identify(Model(nodes))


def loom_cycle(model):
    return anim.machine({}, {"Spindle": ("y", -1), "Dial": ("y", 1)}, CYCLE,
                        strokes={"Gem": ((0, .7, 0), 2, 0)})

def hatchery(live=False):
    """Six telescoping emitters surround a rotating lens and a stationary egg-shaped light."""
    nodes = console(HATCH, 17, live)
    nodes.extend(sh.slab("Seat", sh.disc(18), 17, 20, b.metal(DEEP_TEAL)))
    iris = sh.slab("Ceramic", sh.disc(16), 0, 2, b.metal(PEARL, 2))
    for i in range(6):
        a = i * 60
        iris.append(Box("Claw", sh.turned((0, 2.5, 7), a), rot=quat("y", a),
                        size=(4, 1, 2), paint=b.metal(DEEP_TEAL if i % 2 else AMBER)))
        # The cap travels with the emitter, exposing a pin inside its fixed sleeve.
        cap = Node(f"Focus{i}", (0, 25, 0), children=[
            part("Slide", (0, -1, 0), (4, 2, 3), FRAME),
            part("Lip", (0, .5, 0), (6, 1, 5), DEEP_TEAL),
            glass("Beam", (0, 1.5, 0), (4, 1, 3), crystal_glass(live), live),
        ])
        nodes.append(Node("Lens", sh.turned((0, 0, 12.5), a), rot=quat("y", a), children=[
            Box("Foot", (0, 18.5, 0), size=(7, 3, 5), paint=b.amber_cap()),
            part("Tower", (0, 22.5, 0), (6, 5, 4), PEARL, 2),
            glass("Line", (0, 22.5, 2.5), (3, 5, 1), column(live), live),
            cap,
        ]))
    nodes.append(Node("Iris", (0, 20, 0), children=iris))
    nodes.extend(sh.slab("Halo", sh.disc(10), 22, 24, b.metal(FRAME)))
    nodes.extend(sh.slab("Pool", sh.disc(8), 24, 25, b.metal(EMERALD, 1 + live)))
    for bottom, width, h in ((25, 4, 1), (26, 6, 3), (29, 4, 2), (31, 2, 1)):
        nodes.append(glass("Seed", (0, bottom + h / 2, 0), (width, h, width), crystal_glass(live), live))
    return identify(Model(nodes))


def hatchery_cycle(model):
    # Each emitter focuses twice per rotation. The resting height is the base of the stroke.
    pulses = {f"Focus{i}": ((0, 1, 0), 2, -.25) for i in range(6)}
    return anim.machine({}, {"Iris": ("y", 1)}, CYCLE, strokes=pulses)


@b.painter
def tracks(face, w, h, seed, live):
    """A series of perpendicular ceramic and signal tracks under the archive reader."""
    x, y = px.grid(w, h)
    image = px.image(FRAME, 1 + (x % 4 < 2).astype(int) + (x % 4 == 0))
    image[(y == 1) | (y == h - 2), :3] = DEEP_TEAL(3)
    image[(x % 4 == 0) & (abs(y - h // 2) < (x % 7) + 1), :3] = EMERALD(3) if live else TEAL(2)
    image[(x % 4 == 0) & (y == 1), :3] = PEARL(4)
    return image


@b.spatial
def dais(face, w, h, where, seed, live):
    """The pad's illuminated corners outline the footprint of a captured block."""
    x, _, z = np.abs(where.transpose(2, 0, 1))
    a, c = np.maximum(x, z), np.minimum(x, z)
    radius = np.hypot(x, z)
    image = px.image(FRAME, 1 + px.tiles(x, z, seed, tw=4, th=3))
    image[(a > 10) & (a < 15), :3] = DEEP_TEAL(3)
    image[(a > 11) & (a < 14) & (c > 5), :3] = EMERALD(3) if live else PEARL(2)
    image[(a > 10) & (a < 15) & (c < 1), :3] = AMBER(3)
    image[(radius < 9) & (radius >= 7), :3] = FRAME(4)
    image[(x + z < 7), :3] = EMERALD(3 if live else 1)
    image[(x + z < 4), :3] = EMERALD(4 if live else 3)
    return image


def case():
    """One continuous stepped sill, shared by the closing frames and the open archive."""
    body = [
        *rounded("Skid", 0, 0, 92, 28, -32, -30, b.metal(FRAME), (5, 3, 1)),
        *rounded("Foot", 0, 0, 90, 26, -30, -24, b.metal(DEEP_TEAL), (3, 1)),
        *rounded("Rim", 0, 0, 94, 30, -24, -21, b.metal(PEARL, 2), (6, 3, 1)),
        part("Intake", (0, -27, 13.5), (66, 6, 1), FRAME, front=louvers()),
    ]
    for s in (-1, 1):
        body.append(Box("Heel", (37 * s, -27, 14), size=(6, 6, 2), paint=b.amber_cap()))
    return Node("Sill", children=body)


def cabinet(live):
    """The storage banks share one recessed body and central combination wheel."""
    parts = [
        *rounded("Body", 0, -2.5, 90, 23, -21, 12, b.enamel(), (5, 3, 2, 1)),
        part("Recess", (0, -4.5, 9.5), (76, 33, 1), FRAME, 1),
        part("RearInlet", (0, -5, -14.5), (26, 22, 1), DEEP_TEAL, back=b.vent_panel()),
        part("Terminal", (0, -5, -15.5), (16, 7, 1), FRAME, back=display(live, VAULT)),
    ]
    for s in (-1, 1):
        parts += [
            part("Post", (40 * s, -4.5, 11.5), (4, 33, 5), PEARL, 2),
            part("Jamb", (40 * s, -4.5, 14.5), (3, 33, 1), FRAME),
            part("Guide", (15 * s, -4.5, 11.5), (2, 33, 3), DEEP_TEAL),
            part("Inlet", (45.5 * s, -4.5, -2.5), (1, 27, 13), DEEP_TEAL),
            part("Back", (27 * s, -4.5, -14.5), (21, 28, 1), FRAME, back=b.vent_panel()),
        ]
        for y in (-18, 9):
            parts.append(Box("Plug", (40 * s, y, 15.5), size=(4, 6, 1), paint=b.amber_cap()))
        for z in (-6.5, -2.5, 1.5):
            parts.append(glass("Cell", (46.5 * s, -4.5, z), (1, 21, 3), column(live), live))
        for i, accent in enumerate((TEAL, AMBER, EMERALD)):
            y = -14.5 + 10 * i
            parts.append(part("Runner", (27 * s, y, 10.875), (16, 6, 2.25), FRAME))
            parts.append(Box(f"Drawer{i}{'L' if s == -1 else 'R'}", (27 * s, y, 11.5),
                             size=(20, 9, 3), paint=b.metal(DEEP_TEAL), children=[
                part("Pull", (0, 0, 2), (11, 5, 1), PEARL, 2),
                part("Key", (-7.5 * s, 0, 2), (3, 5, 1), accent),
                lamp("Indicator", (7.5 * s, 0, 2), (2, 4, 1), live),
            ]))

    wheel = sh.slab("Wheel", sh.disc(24), 0, 3, b.metal(DEEP_TEAL))
    for i in range(6):
        a = i * 60
        wheel.append(Box("Spoke", sh.turned((0, 3.5, 8), a), rot=quat("y", a),
                         size=(4, 1, 6), paint=b.metal(PEARL if i % 2 else AMBER)))
    wheel += [
        part("Lock", (0, 4, 0), (7, 2, 7), FRAME),
        lamp("Heart", (0, 5.5, 0), (5, 1, 5), live),
    ]
    parts.append(Node("Dial", (0, -4.5, 10), rot=quat("x", 90), children=[Node("Tumbler", children=wheel)]))
    return Node("Cabinet", children=parts)


def canopy(live):
    """The scanner spans both banks. Its top pad stays still and flush with the next cell."""
    parts = [
        *rounded("Bridge", 0, 0, 84, 26, 12, 21, b.metal(FRAME), (4, 2)),
        part("Rail", (0, 16.5, 13.5), (76, 9, 1), DEEP_TEAL, front=tracks(live)),
        *rounded("Lid", 0, 0, 78, 24, 21, 24, b.metal(PEARL, 2), (3, 1)),
        *rounded("Table", 0, 0, 40, 24, 24, 28, b.metal(DEEP_TEAL), (3, 1)),
    ]
    # Keep one unbroken scan surface at the block boundary. Recess the bevel by a texel.
    pad = b.metal(FRAME)
    parts.extend(rounded("Pad", 0, 0, 32, 32, 28, 31, pad, (3, 1)))
    parts.append(Box("Scanner", (0, 31.5, 0), size=(30, 1, 30), paint={**pad, "top": dais(live)}))
    for s in (-1, 1):
        parts.extend([
            Box("Stop", (37.5 * s, 16.5, 15), size=(3, 9, 2), paint=b.amber_cap()),
            part("Contact", (28 * s, 25, 0), (14, 2, 16), FRAME, top=tracks(live)),
        ])
    parts.append(Node("Reader", (-30, 16.5, 14), children=[
        part("Carrier", (0, 0, .5), (10, 8, 1), PEARL),
        lamp("ReaderLight", (0, 0, 1.5), (6, 7, 1), live),
    ]))
    return Node("Canopy", children=parts)


def archive(live=False):
    return identify(Model([case(), cabinet(live), canopy(live)]))


def archive_cycle(model):
    pulls = {}
    for i, delay in enumerate((0, 40, 80)):
        for side in ("L", "R"):
            pulls[f"Drawer{i}{side}"] = [(delay, (0, 0, 0)), (delay + 12, (0, 0, 2)),
                                        (delay + 24, (0, 0, 2)), (delay + 37, (0, 0, 0))]
    return anim.machine({}, {"Tumbler": ("y", 1)}, CYCLE, moves=pulls,
                        strokes={"Reader": ((30, 0, 0), 1, -.25)})

def archive_fit(sill):
    """Nest all five frame sleeves and draw in the control case before the long rim seats."""
    parts, moves, shown = [], {}, {}
    for index, (x, y) in enumerate(((-1, -1), (0, -1), (1, -1), (-1, 0), (1, 0))):
        rack = devices.frame(index, "S")
        rack.pos = (32 * x, 32 * y, 0)
        rack.children = [p for p in rack.children if not p.name.startswith("Plate")]
        for p in rack.children:
            upper = p.name.startswith("Sleeve") or (p.name.startswith("Rail") and p.name.endswith("_1"))
            p.name = f"Frame{index}_" + p.name
            p.hidden = p.fleeting = True
            shown[p.name] = [(0, True), (36, False)]
            if upper:
                moves[p.name] = [(3, 29, REST, (0, -13.44, 0), "in")]
        if y == 0:
            moves[rack.name] = [(3, 29, REST, (x * .12, -13.44, .11), "in"),
                                (29, 35, (x * .12, -13.44, .11), (x * .16, -30.82, .19))]
        parts.append(rack)

    control = devices.controller(VAULT)
    for p in list(control.nodes):
        if p.name == "Shell" or p.name.startswith("Post"):
            x, _, z = p.pos
            w = p.size[0]
            p.pos, p.size = (x, 8.5, z), (w - .22, 11, w - .22)
            control.nodes.append(Box("Slide" + p.name, (x, 19.5, z), size=(w, 11, w), paint=p.paint))
    for p in control.nodes:
        p.name = "Loose" + p.name
        p.hidden = p.fleeting = True
        shown[p.name] = [(0, True), (36, False)]
        if p.pos[1] >= 19:
            moves[p.name] = [(3, 29, REST, (0, -9.31, 0), "in")]
        elif p.name in ("LooseDisplay", "LooseInset"):
            moves[p.name] = [(7, 29, REST, (0, -4.5, -.14))]
    parts.append(Node("Control", children=control.nodes))
    moves["Control"] = [(3, 29, REST, (.08, -13.44, -.14), "in"),
                        (29, 35, (.08, -13.44, -.14), (.11, -30.87, -.18))]

    parts.append(copy.deepcopy(sill))
    for p in sill.children:
        shown[p.name] = [(0, False), (36, True)]
        if p.name.startswith("Rim_"):
            moves[p.name] = [(36, 57, (0, 10, 0), REST, "in")]
    parts.append(Box("Sleeve", (0, -18.95, 0), size=(86, 10, 24), paint=b.metal(FRAME),
                     hidden=True, fleeting=True))
    shown["Sleeve"] = [(0, False), (36, True), (57, False)]
    moves["Sleeve"] = [(36, 57, REST, (0, -7.5, 0), "in")]
    return Model(parts), anim.unfolding(moves, shown, FIT)


def archive_lift(full):
    """Lift the scanner and drawer banks together, then prove the carriage and lock travel."""
    model = copy.deepcopy(full)
    moves, shown = {}, {}
    chamber = model.nodes[1]
    # Leave a fraction of a texel between the sliding skins and the seated rim.
    clearance = (.13, 0, -.16)
    moves["Sill"] = [(0, 2, REST, clearance), (67, 74, clearance, REST)]
    # Intermediate sleeves support the travelling bridge before the tall sides emerge.
    for i in range(3):
        chamber.children.append(Box(f"Liner{i}", (0, 6.5 - i * 11, -2.42), size=(87.8, 11, 20),
                                    paint=b.metal(DEEP_TEAL if i == 0 else FRAME), hidden=True, fleeting=True))
    step = [(2, 37, (0, -53, 0), (0, -27.4, 0), "in"), (37, 75, (0, -27.4, 0), REST)]
    keys = anim.unfolding({"Cabinet": step}, {}, LIFT)["nodeAnimations"]["Cabinet"]["position"]
    times = [key["time"] for key in keys]
    shifts = [key["delta"]["y"] for key in keys]

    def at(shift):
        return int(np.ceil(np.interp(shift, shifts, times)))

    wheel = {p.name for p, _, _ in Model([model.find("Dial")])._boxes()}
    drawers = {p.name for p, _, _ in Model([model.find(f"Drawer{i}{side}") for i in range(3)
                                          for side in ("L", "R")])._boxes()}
    for group in model.nodes[1:]:
        moves[group.name] = step
        for p, axes, centre in Model([group])._boxes():
            half = np.abs(axes[1]) @ np.asarray(p.extent) / 2
            low, high = centre[1] - half, centre[1] + half
            emerge = at(max(-21 - high + .02, -32 - low))
            shown[p.name] = [(0, False), (emerge, True)]
            if p.name.startswith("Liner"):
                shown[p.name] = [(0, False), (emerge, True), (at(-11), False)] if emerge < at(-11) else [(0, False)]
            elif p.name in wheel or p.name in drawers or p.name.startswith("Runner"):
                shown[p.name] = [(0, False), (at(-11), True)]

    moves["Dial"] = [(at(-11), 70, (0, 0, -6.12), REST)]
    moves["Reader"] = [(75, 91, REST, (60, 0, 0)), (94, 114, (60, 0, 0), REST)]
    for side in ("L", "R"):
        for i in range(3):
            moves[f"Drawer{i}{side}"] = [(56 - 3 * i, 72 - 3 * i, (0, .16, -.75), REST)]
        moves["Drawer1" + side] += [(77, 91, REST, (0, 0, 2)), (95, 110, (0, 0, 2), REST)]
    shown["ReaderLight"] += [(99, False), (103, True), (107, False), (112, True)]
    lift = anim.unfolding(moves, shown, LIFT)
    b.turn_joint(lift, "Tumbler", [(t, quat("y", angle)) for t, angle in
                                  ((0, 0), (65, 0), (86, 60), (96, -12), (112, 0))])
    return model, lift


def archive_motion(full, live):
    fitted, close = archive_fit(full.nodes[0])
    opened, rise = archive_lift(full)
    cycle = archive_cycle(live)

    def layout(model):
        return {p.name: (p.extent, tuple(np.round(centre, 4)), tuple(np.round(axes.ravel(), 4)))
                for p, axes, centre in model._boxes()}

    assert layout(snapshot(fitted, close, FIT - 1)) == layout(snapshot(opened, rise, 0))
    assert layout(snapshot(opened, rise, LIFT - 1)) == layout(full) == layout(live)
    check_motion(VAULT, fitted, close, (0, 12, 26, 32, 35, 36, 43, 52, 58))
    check_motion(VAULT, opened, rise, (0, 19, 34, 39, 43, 58, 72, 93, 107, 119))
    check_motion(VAULT, live, cycle, (0, 9, 23, 35, 48, 61, 76, 88, 103, 115))
    for suffix, model, clip in (("_Fit", fitted, close), ("_Unfold", opened, rise), ("_On", live, cycle)):
        devices.save(VAULT + suffix, model)
        b.save_animation("Devices/" + VAULT + suffix, model, clip)

def rune_crystal():
    """A blue-green stepped stone with a four-claw ferrule for the loom."""
    parts = []
    for low, high, size in ((1, 4, 4), (4, 7, 8), (7, 14, 12), (14, 18, 10), (18, 21, 6), (21, 23, 3)):
        parts.append(glass("Prism", (0, (low + high) / 2, 0), (size, high - low, size),
                           crystal_glass(False), False))
    parts.extend(sh.slab("Mount", sh.square_ring(16, 12, (2, 1)), 7, 10, b.metal(DEEP_TEAL)))
    for i in range(4):
        a = i * 90
        parts.append(Box("Claw", sh.turned((0, 11, 7), a), rot=quat("y", a),
                         size=(4, 2, 2), paint=b.metal(AMBER)))
    return identify(Model(parts))


def ingredient():
    model = rune_crystal()
    model.pack()
    b.write_report(CRYSTAL, model, devices.RAMPS)
    data = json.loads((industry_parts.ITEMS / "Circuitry_Optic_Lens.json").read_bytes())
    material = [("Ingredient_Crystal_Green", 1), ("Circuitry_Cable", 1)]
    recipe = storage.template("Machine_Frame", "Rune_Crystal", 1, material)
    data.update(b.held_item(ROOT, CRYSTAL, model), MaxStack=64, Recipe=recipe["Recipe"],
                TranslationProperties=recipe["TranslationProperties"], Icon=recipe["Icon"])
    save_png(b.render_icon(model, yaw=-31, pitch=18, margin=.04), COMMON / data["Icon"])
    write_json(ITEMS / f"{CRYSTAL}.json", data)


def effect(rune):
    """A brief cloud of small cut diamonds or sprouting leaves at the point of success."""
    key = "Circuitry_Rune_Glint" if rune else "Circuitry_Hatchery_Bloom"
    art = np.zeros((32, 128, 4))
    x, y = px.grid(32, 32)
    for frame, size in enumerate((7, 11, 8, 4)):
        tile = art[:, 32 * frame:32 * (frame + 1)]
        u, v = x - 16, y - 16
        if rune:
            d = abs(u) + abs(v)
            shape = ((d <= size) & (d >= size - 2)) | (d <= size // 3)
            shine = shape & (abs(u + v) < 3)
        else:
            shape = ((u + v) ** 2 + 4 * (u - v) ** 2 <= 2 * size ** 2)
            shine = shape & (abs(u - v) < 2)
        tile[shape, :3] = TEAL(2) if rune else EMERALD(2)
        tile[shine, :3] = PEARL(4) if rune else EMERALD(4)
        tile[shape, 3] = 1
    save_png(art, COMMON / "Particles/Textures/Infinite" / f"{key}.png")
    spec = spawner(
        key + ".png", 0, (.4, .7), (10, 12) if rune else (12, 18), (0, 0),
        start={"Scale": {"X": span(.11, .21)}, "Opacity": 1},
        animation={
            "0": {"FrameIndex": span(0, 0), "Opacity": 1},
            "25": {"FrameIndex": span(1, 1)},
            "53": {"FrameIndex": span(2, 2)},
            "78": {"FrameIndex": span(3, 3), "Opacity": 1},
            "100": {"Opacity": 0},
        },
        attractor={"LinearAcceleration": {"X": 0, "Y": .35, "Z": 0}},
        speed=(.08, .3) if rune else (.15, .45), pitch=(0, 90),
    )
    extent = .6 if rune else 1.2
    spec["EmitOffset"] = {"X": span(-extent, extent), "Y": span(-.12, extent), "Z": span(-extent, extent)}
    spec["SpawnRate"] = span(180, 180)
    folder = ROOT / "Server/Particles/Infinite/Circuitry"
    write_json(folder / "Spawners" / f"{key}.particlespawner", spec)
    write_json(folder / f"{key}.particlesystem",
               {"Spawners": [{"SpawnerId": key, "FixedRotation": True}], "CullDistance": 48})


def publish(name, kind, model, ingredient, amount):
    vault = name == VAULT
    key = "Circuitry_" + name
    inputs = [("Circuitry_Machine_Frame", 1), ("Circuitry_Processor", 1), (CRYSTAL, 1 if vault else 2),
              (ingredient, amount)]
    data = storage.template("Machine_Frame", name, 1, inputs)
    data.update(b.held_item(ROOT, key, model, miniature=vault, center_height=vault))
    data["Tags"] = {"Infinite": ["Energy", "ItemPort"]}
    save_png(b.render_icon(model, yaw=-30 if vault else -36, pitch=23 if vault else 29, margin=.035),
             COMMON / data["Icon"])
    ports = dict.fromkeys(("Down", "Up", "North", "South", "West", "East"), "Import")
    components = {"CircuitryArcane": {"Kind": kind}, "InfiniteSides": {"Energy": ports}}
    screen = {"Type": "OpenCustomUI", "Page": {"Id": key}}
    states = {}
    mode = "machine"
    shape = key
    if vault:
        ports["Down"] = "Export"
        components["InfiniteAssembly"] = {
            "Key": {"F": "Circuitry_Machine_Frame"}, "Layers": [["FFF"], ["F*F"]],
            "FitTime": FIT / 60, "UnfoldTime": (FIT + LIFT) / 60, "Screen": key,
            "Sound": "SFX_Circuitry_Unfold_Large", "Particles": "Circuitry_Unfold_Steam",
        }
        screen = {"Type": "Infinite_Assembly"}
        mode = "unbuilt"
        states = {"Fit": devices.look(name + "_Fit", name + "_Fit"),
                  "Unfold": devices.look(name + "_Unfold", name + "_Unfold"),
                  "Built": devices.look(name)}
        # The same controller case as the other workshop machines, with two top rails.
        shape += "_Base"
        boxes = [
            ((-15, 0, -13), (15, 3, 13)), ((-14, 0, -14), (14, 3, 14)),
            ((-13, 0, -15), (13, 3, 15)), ((-13, 3, -13), (13, 25, 13)),
            ((-9, 8, 13), (9, 20, 14)), ((-6, 11, 14), (6, 17, 15)),
            ((-14, 25, -12), (14, 28, 12)), ((-12, 25, -14), (12, 28, 14)),
            ((-12, 28, -10), (12, 30, 10)), ((-10, 28, -12), (10, 30, 12)),
            ((-2.5, 30, 0), (2.5, 32, 8)),
        ]
        for s in (-1, 1):
            boxes.append(((7 * s - 2, 30, -10), (7 * s + 2, 32, 10)))
            boxes.append(((11.8 * s - 3, 21, 9), (11.8 * s + 3, 27, 15.5)))
            for z in (-12.4, 12.4):
                boxes.append(((12.4 * s - 2, 3, z - 2), (12.4 * s + 2, 25, z + 2)))
    else:
        boxes = list(standalone(name == LOOM))
    write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{shape}.json", hitbox_json(boxes))
    states["Working"] = {**devices.look(name + "_On", name + "_On"), "Looping": True,
                         "AmbientSoundEventId": "SFX_" + key, "Light": {"Color": "#154"}}
    for state in states.values():
        state["InteractionHint"] = "circuitry.interactionHints.machine"
    data["BlockType"].update(
        devices.look(name + "_Base" if vault else name),
        VariantRotation="NESW", HitboxType=shape, InteractionHitboxType=shape,
        BlockEntity={"Components": components}, State={"Definitions": states},
        Interactions={"Use": {"RequireNewClick": True, "Interactions": [screen]}},
        InteractionHint="circuitry.interactionHints." + mode,
    )
    write_json(ITEMS / f"{key}.json", data)


def save_all():
    previous = b._made[0]
    try:
        b._made[0] = 34200
        ingredient()
        for rune in (True, False):
            effect(rune)
        publish(LOOM, "RUNE", devices.device(LOOM, loom, loom_cycle), "Ingredient_Bar_Copper", 2)
        publish(HATCH, "HATCH", devices.device(HATCH, hatchery, hatchery_cycle), "Circuitry_Optic_Lens", 1)
        b._made[0] = 34200
        full = archive(False)
        b._made[0] = 34200
        live = archive(True)
        archive_motion(full, live)
        devices.save(VAULT, full)
        devices.save(VAULT + "_Base", devices.controller(VAULT))
        publish(VAULT, "VAULT", full, "Ingredient_Bar_Iron", 3)
    finally:
        b._made[0] = previous


if __name__ == "__main__":
    save_all()
