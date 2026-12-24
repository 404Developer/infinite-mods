"""A rebuildable field loop, its instruments and the tabletop quantum observatory."""

import copy
import json
import math

import numpy as np

import build as b
import storage
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, qmul, quat, save_png, write_json
from infinite_art.particles import span
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from mining import miniature
from oil_processing import check_motion, rounded, snapshot
from steam_devices import frame, identify

ROOT = b.CIRCUITRY
ITEMS = ROOT / "Server/Item/Items/Infinite"
COMMON = ROOT / "Common"
BLOCKS = "Blocks/Infinite/Circuitry/Field/"
BOXES = ROOT / "Server/Item/Block/Hitboxes/Infinite"
PARTICLES = ROOT / "Server/Particles/Infinite/Circuitry"
ACCELERATOR, CHANNEL, BEND, DETECTOR = ("Field_" + s for s in ("Accelerator", "Channel", "Bend", "Detector"))
RESEARCH = "Quantum_Research"
COPPER, PRISMA, ONYX = (px.METALS[k] for k in ("Copper", "Prisma", "Onyxium"))
PALETTE = (*px.CIRCUITRY, TEAL, COPPER, PRISMA, ONYX)
LAYERS = [["FFF", "F*F"]]
REST = (0, 0, 0)
FIT, RISE, CYCLE = 60, 120, 120


@b.painter
def winding(face, w, h, seed, fired=False):
    """Paired bright and dark wire edges separated by graphite insulators."""
    x, y = px.grid(w, h)
    a, b0 = (x, y) if w >= h else (y, x)
    tone = np.array([0, 3, 2, 1])[a % 4] + (b0 == 1)
    result = px.image(AMBER if fired else COPPER, tone)
    result[a % 4 == 0, :3] = FRAME(1)
    return result


@b.painter
def lens(face, w, h, seed, ramp, lit=True):
    """A bevel, streak and pale core stay legible even on narrow indicators."""
    x, y = px.grid(w, h)
    u, v = (x, y) if w > h else (y, x)
    k = min(w, h)
    shade = 1 + int(lit) + (v * 2 < k) - (v == k - 1)
    result = px.image(ramp, shade)
    result[(u + v) % 9 == 1, :3] = PEARL(4) if lit else ramp(3)
    result[(u % 7 == 0) & (v + 1 == k), :3] = ramp(0)
    return result


@b.painter
def readout(face, w, h, seed, mode):
    """The ellipse closes with alignment. A gap and amber cross identify a broken loop."""
    x, y = px.grid(w, h)
    u, v = x - w // 2, y - h // 2
    trace = np.maximum(abs(u) - 2, abs(v)) + np.maximum(0, abs(u) + abs(v) - 5)
    img = px.image(DEEP_TEAL, ((x + y) % 5 == 0).astype(int))
    img[(x == 0) | (y == h - 1), :3] = FRAME(1)
    if mode == "Fault":
        img[(abs(u) == abs(v)) & (abs(v) <= 2), :3] = AMBER(4)
        img[(abs(u) == 6) & (abs(v) <= 2), :3] = AMBER(2)
    elif mode in ("Pulse", "Sense"):
        for i, level in enumerate((2, 4, 3, 5, 6)):
            bar = (x >= i * 3 + 1) & (x <= i * 3 + 2)
            img[bar & (y >= h - 1 - level) & (y < h - 1), :3] = TEAL(3) if mode == "Pulse" else EMERALD(2)
            img[bar & (y == h - 1 - level), :3] = AMBER(4)
    else:
        lit = mode in ("Working", "Ready")
        img[(trace == 2) & (lit | (u < 1)), :3] = EMERALD(3) if lit else TEAL(2)
        img[(abs(u) <= 1) & (v == 0), :3] = PEARL(4) if lit else AMBER(2)
        img[(abs(u) == 5) & (v == -1), :3] = VIOLET(3)
    return img


@b.painter
def coupler(face, w, h, seed):
    """Recessed service pins, with the two amber contacts on the outside."""
    x, y = px.grid(w, h)
    edge = np.minimum(np.minimum(x, w - 1 - x), np.minimum(y, h - 1 - y))
    img = px.image(FRAME, np.where(edge > 1, 0, 3 - 2 * edge))
    img[(edge >= 2) & (x % 3 != 0), :3] = AMBER(2)
    img[(edge >= 2) & (x % 3 == 1), :3] = AMBER(4)
    return img


@b.painter
def circuit(face, w, h, seed, powered):
    """Twin bus lines and mirrored pips read in either direction of travel."""
    x, y = px.grid(w, h)
    u, v = (x, y) if w > h else (y, x)
    u = np.minimum(u, max(w, h) - 1 - u)
    v = np.minimum(v, min(w, h) - 1 - v)
    img = px.image(FRAME, 1 + (u % 3 == 0).astype(int))
    img[v == 0, :3] = PEARL(2)
    img[v == 1, :3] = FRAME(0)
    img[v == 2, :3] = TEAL(3) if powered else COPPER(3)
    img[(u % 5 == 2) & (v == 3), :3] = VIOLET(3) if powered else PEARL(2)
    return img


@b.spatial
def turn_path(face, w, h, where, seed, live):
    """An unambiguous L inlay carries the two contacts into the other socket."""
    x, _, z = where.transpose(2, 0, 1)
    d = np.minimum.reduce([np.hypot(x + 16 * (1 - t)**2, z + 16 * t**2) for t in np.linspace(0, 1, 25)])

    img = px.image(FRAME, 1 + px.tiles(x, z, seed, p=.43))
    img[(d >= 4) & (d < 5), :3] = PEARL(2)
    img[(d >= 2) & (d < 4), :3] = TEAL(3) if live else COPPER(3)
    img[(d < 1) & ((x + z).astype(int) % 4 == 2), :3] = PEARL(4)
    return img


def lamp(name, pos, size, color, lit=True, **kw):
    return Box(name, pos, size=size, paint=lens(color, lit), shading="fullbright" if lit else "standard", **kw)


def facet(name, angle, distance, size, paint, lit=False):
    """Tangent to a shaft along X. Neighbouring arcs step in depth to expose a cut metal edge."""
    a = math.radians(angle)
    return Box(name, (0, math.cos(a) * distance, math.sin(a) * distance),
               rot=quat("x", angle), size=size, paint=paint, shading="fullbright" if lit else "standard")


def collar(name, x, live, *, narrow=False, hue=TEAL):
    """Cut ceramic corner blocks pin the field winding to an octagonal yoke."""
    parts = []
    for i in range(8):
        a = i * 45
        corner = i % 2 == 1
        span_x = (3 if corner else 2) if narrow else (6 if corner else 5)
        r = 8 if narrow else 9.2
        jacket = b.metal(PEARL, 2) if corner else winding(live)
        parts.append(facet("Cap" if corner else "Wire", a, r, (span_x, 3, 7 if narrow else 7.8), jacket))
        if not corner:
            parts.append(facet("Rim", a, r + 2.05, (span_x + 1, 1.1, 7), b.metal(FRAME)))
            parts.append(facet("Prism", a, r + 3, (span_x - .2, .8, 5), lens(hue, live), live))
        else:
            parts.append(facet("Key", a, r - .1, (span_x + 1, 1.8, 4), b.metal(DEEP_TEAL)))
    return Node(name, (x, 16, 0), children=parts)


def socket(name, x, rotation, live):
    """The same paired rails meet exactly at the cell boundary on every track piece."""
    head = Node(name, rot=quat("y", rotation))
    head.add(Box("Foot", (x, 1.5, 0), size=(6, 3, 20), paint=b.metal(FRAME)),
             Box("Insulator", (x, 4.1, 0), size=(6, 2.2, 14), paint=b.enamel()),
             Box("Contact", (x, 5.7, 0), size=(6, 1, 10), paint=circuit(live)))
    for s in (-1, 1):
        head.add(Box("Guard", (x, 4.25, 8 * s), size=(6, 2.2, 2), paint=b.metal(COPPER)),
                 lamp("Rail", (x, 6.6, 3 * s), (6, .8, 1.2), TEAL if live else DEEP_TEAL, live))
    return head


def track(name, live=False):
    bend = name == BEND
    detector = name == DETECTOR
    dark = b.metal(FRAME)
    parts = [socket("West", -13, 0, live),
             socket("Return", -13 if bend else 13, -90 if bend else 0, live)]
    if bend:
        # The inside corner stays open. The reflector faces diagonally across the junction.
        parts += [
            *rounded("Shoe", 2, 2, 24, 24, 0, 3, dark, (5, 3, 2, 1, 1)),
            Box("Turntable", (0, 4, 0), size=(20, 2, 20), paint=b.metal(DEEP_TEAL)),
            Box("Guide", (0, 5.5, 0), size=(20, 1, 20), paint={**dark, "top": turn_path(live)}),
            collar("Intake", -13.7, live, narrow=True),
            Node("Quarter", rot=quat("y", -90), children=[collar("Outlet", -13.7, live, narrow=True)]),
        ]
        shield = Node("Deflector", (6.5, 0, 6.5), rot=quat("y", 45))
        shield.add(Box("Shield", (0, 15.5, 1), size=(15, 23, 4), paint=b.enamel()),
                   Box("RearGrille", (0, 15.5, 3.5), size=(11, 14, 1), paint=b.vent_panel()),
                   Box("Backing", (0, 16, -2), size=(13, 17, 2), paint=b.metal(FRAME)),
                   lamp("Mirror", (0, 16, -3.5), (10, 13, 1), VIOLET, live),
                   Box("Hood", (0, 27.5, 0), size=(16, 2, 7), paint=dark),
                   Box("Sign", (0, 29, 0), size=(12, 1, 5), paint=b.hazard()))
        for s in (-1, 1):
            shield.add(Box("Bracket", (s * 8, 15.5, .17), size=(2, 21, 6), paint=b.metal(DEEP_TEAL)),
                       lamp("Level", (s * 8, 18, 3.5), (1.8, 10, 1), EMERALD, live))
        parts.append(shield)
    else:
        parts += [Box("Plate", (0, 1.5, 0), size=(20, 3, 21), paint=dark),
                  Box("Slot", (0, 3.4, 0), size=(20, .8, 14), paint=circuit(live)),
                  collar("GuideRing", 0, live, hue=VIOLET if detector else TEAL)]
        for s in (-1, 1):
            parts += [
                Box("CapSill", (0, 4, 9 * s), size=(20, 2, 3), paint=b.enamel()),
                Box("SillLamp", (0, 5.5, 9 * s), size=(13, 1, 2), paint=circuit(live)),
                Box("Riser", (s * 7, 4.3, 0), size=(6, 2.8, 13), paint=b.metal(DEEP_TEAL)),
                Box("SlipRing", (s * 6, 6.6, 0), size=(4, 1.8, 10), paint=winding(live)),
                Box("Tie", (s * 3.75, 7, -7.45), size=(1.8, 8, 4), paint=b.metal(FRAME)),
            ]
        if detector:
            parts += [
                Box("Pedestal", (0, 3.4, 13), size=(16, 6.8, 5), paint=dark),
                Box("DisplayBox", (0, 11.8, 13.1), size=(20, 10, 4.2), paint=b.enamel()),
                Box("Display", (0, 12, 15.6), size=(16, 8, .8), paint=readout("Pulse" if live else "Sense"),
                    shading="fullbright"),
                Box("Signal", (0, 3.4, 15.6), size=(11, 6, .8), paint=coupler()),
                Box("AerialSeat", (0, 28.8, 0), size=(9, 2, 6), paint=b.metal(DEEP_TEAL)),
                lamp("Aerial", (0, 30.8, 0), (6, 2, 3), EMERALD, live),
            ]
            for s in (-1, 1):
                parts.append(Box("Pickup", (s * 8, 21, 11.9), size=(2, 9, 2), paint=b.metal(COPPER)))
                parts.append(lamp("ReadHead", (s * 8, 26.5, 11.9), (3, 3, 3), VIOLET, live))
    return identify(Model(parts))



def controller(mode=""):
    active = mode == "Working"
    healthy = mode in ("Ready", "Working")
    color = EMERALD if healthy else AMBER if mode == "Fault" else DEEP_TEAL
    dark = b.metal(FRAME)
    parts = [
        socket("West", -13, 0, active), socket("East", 13, 0, active),
        Box("Bed", (0, 1, 0), size=(20, 2, 21), paint=dark),
        Box("Underlay", (0, 2.4, 0), size=(18, .8, 19), paint=circuit(active)),
        collar("WestRotor", -6, active, hue=VIOLET),
        collar("EastRotor", 6, active),
        Box("Bridge", (0, 30, 0), size=(28, 2, 11), paint=b.enamel()),
        Box("Trace", (0, 31.5, 0), size=(22, 1, 8), paint=circuit(active)),
        Box("FrontRail", (0, 1.5, 13), size=(30, 3, 5), paint=dark),
        Box("RearRail", (0, 1.5, -13), size=(30, 3, 5), paint=dark),
        Box("Console", (0, 8, 14), size=(27, 10, 2), paint=b.enamel()),
        Box("Screen", (-2.5, 8, 15.5), size=(15, 8, 1), paint=readout(mode), shading="fullbright"),
        Box("Panel", (9, 8, 15.45), size=(6, 8, .9), paint=b.dark_back()),
        Box("Bus", (0, 8, -14), size=(27, 10, 2), paint=b.metal(DEEP_TEAL)),
        Box("Power", (0, 8.5, -15.5), size=(13, 8, 1), paint=coupler()),
        Box("Latch", (0, 14, 14), size=(17, 2, 2), paint=dark),
        lamp("Status", (0, 14, 15.5), (15, 1.8, 1), color, bool(mode)),
    ]
    for s in (-1, 1):
        parts += [
            Box("Grille", (s * 9.8, 8, -15.5), size=(6, 8, 1), paint=b.vent_panel()),
            Box("RearJack", (s * 12, 20.4, -10.7), size=(4, 20, 5), paint=dark),
            Box("Reach", (s * 11.5, 29.9, -6.5), size=(3, 2, 4), paint=b.metal(DEEP_TEAL)),
            Box("BusRod", (s * 11.5, 20.5, -13), size=(2, 14, 1), paint=winding(active)),
            Box("Clamp", (s * 11, 30.25, -7), size=(5, 3, 4), paint=b.metal(AMBER, 2)),
            Box("Corner", (s * 13, 8.3, 13.65), size=(3, 10, 4), paint=dark),
            Box("Key", (s * 10.7, 13, 12), size=(3, 2, 3), paint=b.hazard()),
        ]
    for i in range(3):
        parts.append(lamp(f"Count{i}", (9, 5.5 + 2.5 * i, 15.5), (4, 1, 1), color, healthy or i == 0))
    return identify(Model(parts))


def driving():
    """Counter-rotate while an opposed pair of slip bearings advances and releases."""
    motion = {}
    for name, sign in (("WestRotor", 1), ("EastRotor", -1)):
        motion[name] = [(0, 0), (9, .3), (22, 1.55), (30, 1.55), (41, .2), (50, 0),
                        (69, .3), (82, 1.55), (90, 1.55), (101, .2), (110, 0)]
        motion[name] = [(t, (sign * x, 0, 0)) for t, x in motion[name]]
    blink = {f"Count{i}": [(0, True), (10, False), (17 + 6 * i, True), (70, False), (77 + 6 * i, True)]
             for i in range(3)}
    data = anim.machine(blink, frames=CYCLE, moves=motion)
    for name, sign in (("WestRotor", 1), ("EastRotor", -1)):
        b.turn_joint(data, name, [(t, quat("x", sign * 6 * t)) for t in range(0, CYCLE, 10)])
    return data



@b.spatial
def traces(face, w, h, where, seed, live):
    """Continuous inlays across all the clipped edges of the observatory."""
    x, _, z = where.transpose(2, 0, 1)
    u, v = np.abs(x).astype(int), np.abs(z + 16).astype(int)
    d = np.hypot(x, z + 16).astype(int)
    img = px.image(FRAME, 2 + px.tiles(x, z, seed, tw=4, th=2, p=.4))
    edge = np.minimum(np.minimum(45 - u, 29 - v), 66 - u - v)
    img[edge == 0, :3] = PEARL(2)
    img[(edge == 2) | (d == 13) | (d == 17), :3] = FRAME(0)
    img[(edge == 3) | (d == 12), :3] = DEEP_TEAL(3)
    img[(edge == 4) & (u % 7 < 3), :3] = PEARL(3)
    # Four diagonal collector paths meet behind the central plinth.
    a = np.abs(np.minimum(u + 1, 21) - v)
    branch = (d > 15) & (u < 39)
    img[branch & (a <= 2), :3] = FRAME(0)
    img[branch & (a == 1), :3] = TEAL(2) if live else COPPER(3)
    img[(v == 4) & (u >= 10), :3] = EMERALD(2)
    img[(d == 15) & ((u + v) % 3 != 2), :3] = VIOLET(3) if live else PRISMA(1)
    for i, j in ((36, 21), (14, 14), (39, 17), (8, 19)):
        pin = np.maximum(abs(u - i), abs(v - j))
        img[pin < 3, :3] = FRAME(0)
        img[pin < 2, :3] = AMBER(2)
        img[pin == 0, :3] = FRAME(2)
    return img


def research_bed(live):
    steps = (8, 6, 4, 3, 2, 2, 1, 1)
    return Node("Bed", (0, 0, -16), children=[
        *rounded("Foot", 0, 0, 90, 58, 0, 3, b.metal(FRAME), steps),
        *rounded("Body", 0, 0, 88, 56, 3, 8, b.enamel(), (6, 4, 3, 2, 1, 1)),
        *rounded("Deck", 0, 0, 92, 60, 8, 10, {**b.metal(DEEP_TEAL), "top": traces(live)}, steps),
    ])


def instruments(live):
    parts = [
        Box("Terminal", (0, 7.5, 13.5), size=(30, 9, 3), paint=b.metal(FRAME)),
        Box("Status", (-1, 7.5, 15.5), size=(15, 7, 1), paint=readout("Working" if live else "Ready"),
            shading="fullbright"),
        Box("Dial", (10.5, 7.5, 15.5), size=(6, 7, 1), paint=b.small_screen(), shading="fullbright"),
        Box("Stack", (-11.5, 7.5, 15.5), size=(4, 7, 1), paint=winding(live)),
        Box("Visor", (0, 12, 10.31), size=(29, 2, 8), paint=b.enamel()),
        Box("Keyboard", (0, 13.5, 10), size=(25, 1, 5), paint=circuit(live)),
        Box("Rear", (0, 5.5, -45), size=(24, 5, 2), paint=b.vent_panel()),
        Box("Power", (0, 6, -47), size=(10, 6, 2), paint=coupler()),
    ]
    for s in (-1, 1):
        parts += [
            Box("Vent", (s * 28, 5.5, 12.5), size=(16, 4, 1), paint=b.vent_panel()),
            Box("Panel", (s * 26, 5.5, -44.5), size=(19, 4, 1), paint=b.metal(DEEP_TEAL)),
            Box("Input", (s * 45, 5.5, -16), size=(2, 5, 16), paint=coupler()),
            Box("Lock", (s * 39, 9.65, 4), rot=quat("y", -45 * s), size=(9, 3, 4), paint=b.hazard()),
        ]
    return Node("PanelGroup", children=parts)


def projector(side, live):
    """The dielectric hood, striped guide and telescoping focusing assembly form a single pod."""
    dark = b.metal(FRAME)
    base = [
        *rounded("Pedestal", 0, 0, 22, 30, 0, 3, dark, (4, 2, 1, 1)),
        Box("Mount", (2, 4, 0), size=(15, 2, 20), paint=b.metal(DEEP_TEAL)),
        Box("Case", (3, 11, 0), size=(14, 12, 18), paint=b.enamel()),
        Box("Lid", (3.62, 18, 0), size=(15, 2, 16), paint=dark),
        Box("Window", (3, 19.5, 0), size=(10, 1, 12), paint=winding(live)),
        Box("Port", (10.5, 11, 0), size=(1, 8, 12), paint=b.vent_panel()),
        Box("Housing", (-5, 11, 0), size=(2, 13, 13), paint=dark),
        Box("Guide", (-6.5, 11, 0), size=(1, 11, 11), paint=b.metal(AMBER, 2)),
    ]
    for s in (-1, 1):
        base += [
            Box("Cage", (2.5, 10, s * 10), size=(10, 12, 2), paint=b.metal(DEEP_TEAL)),
            Box("Rib", (1.5, 10.5, s * 11.5), size=(4, 10, 1), paint=dark),
            lamp("Capillary", (1.5, 11, s * 12.5), (2, 7, 1), TEAL, live),
            Box("Runner", (3, 19.5, s * 6), size=(13, 1.8, 2), paint=b.metal(PEARL, 2)),
            Box("Handle", (-5.5, 4, s * 12), size=(9, 2, 3), paint=b.metal(COPPER)),
        ]
    base += [Node("Focus" + str(side), (0, 11, 0), children=[
        Box("Piston", (-6, 0, 0), size=(10, 8, 8), paint=winding(live)),
        Box("Bezel", (-10.5, 0, 0), size=(2, 8, 8), rot=quat("x", 45), paint=b.metal(PRISMA)),
        Box("LensSeat", (-12, 0, 0), size=(1, 7, 7), paint=dark),
        lamp("Lens", (-13, 0, 0), (1, 5, 5), VIOLET, live),
    ])]
    return Node("Projector" + str(side), (31 if side else -31, 10, -16),
                rot=quat("y", 0 if side else 180), children=base)


def orbit(name, radius, width, tilt, color, live):
    """A lightweight gimbal with two opposed jewels on the bearing race."""
    parts = []
    for i in range(8):
        a = i * 45
        if i % 2:
            parts.append(facet("Pivot", a, radius, (2.2, 1.8, width), b.metal(PEARL, 2)))
        else:
            parts.append(facet("Band", a, radius, (1, 1, width), lens(color, live), live))
            if i in (2, 6):
                parts.append(facet("Jewel", a, radius, (3, 2, 2), b.metal(AMBER, 2)))
    normal = np.asarray(qmul(quat("y", -33), quat("z", tilt)))
    tilted = Node(name + "Plane", rot=tuple(normal / np.linalg.norm(normal)), children=parts)
    return Node(name, (0, 21, -16), children=[tilted])


def research(live=False):
    """The nested races precess independently around a lifted violet focus."""
    plinth = Node("Plinth", (0, 10, -16), children=[
        *rounded("Well", 0, 0, 22, 22, 0, 1, b.metal(ONYX), (6, 4, 3, 2, 1, 1)),
        lamp("Pool", REST, (10, 2.2, 10), VIOLET, live, rot=quat("y", 45)),
    ])
    crystal = Node("Seed", (0, 21, -16), children=[
        Box("Heart", REST, rot=quat("z", 45), size=(4, 4, 4), paint=lens(VIOLET, True), shading="fullbright"),
        lamp("Heartlight", REST, (2, 7, 2), TEAL, True),
    ])
    return identify(Model([research_bed(live), instruments(live), plinth, projector(0, live), projector(1, live),
                           orbit("Corona", 9.3, 7.8, 32, TEAL, live),
                           orbit("Meridian", 5.9, 5, -39, VIOLET, live), crystal]))



def station_base():
    """A pearl controller with a small faceted socket pointing to the central plinth."""
    parts = [p for p in b.workshop_base(False).nodes if not p.name.startswith(("Rail_", "Cell"))]
    parts += [
        Box("Diamond", (0, 30.5, 0), size=(12, 1, 12), rot=quat("y", 45), paint=b.metal(FRAME)),
        lamp("Shard", (0, 31.5, 0), (8, 1, 8), VIOLET, rot=quat("y", 45)),
    ]
    for s in (-1, 1):
        parts.append(Box("Finger", (10 * s, 31, 0), size=(2, 2, 8), paint=winding()))
    return identify(Model(parts))


def fit_station(full):
    """Seat all five extension sockets before lowering the one-piece work surface."""
    cabinet = station_base()
    for p in cabinet.nodes.copy():
        if p.name.startswith(("Shell", "Post_")):
            x, _, z = p.pos
            width = p.size[0]
            p.pos, p.size = (x, 8.5, z), (width - .22, 11, width - .22)
            cabinet.nodes.append(Box("Slide" + p.name, (x, 19.45, z), size=(width, 11, width), paint=p.paint))
    parts = [Node("Control", children=cabinet.nodes)]
    for row, layer in enumerate(LAYERS[0]):
        for col, part in enumerate(layer):
            if part == "F":
                post = frame(len(parts), "S" if row else "N")
                post.pos = ((col - 1) * 32, 0, (row - 1) * 32)
                parts.append(post)
    show, moves = {}, {}
    close = 36
    for group in parts:
        for p in group.children:
            p.name = group.name + "_" + p.name
            p.fleeting = p.hidden = True
            show[p.name] = [(0, True), (close, False)]
            if group.name == "Control":
                if p.pos[1] >= 23 or "Slide" in p.name:
                    moves[p.name] = [(5, close - 1, REST, (0, -11.3, 0), "in")]
                elif p.name in ("Control_Inset", "Control_Display"):
                    moves[p.name] = [(8, close - 1, REST, (0, -5.5, -.14), "in")]
            elif "Sleeve" in p.name or ("Rail_" in p.name and p.name.endswith("_1")):
                moves[p.name] = [(3 if group.pos[2] else 8, close - 1, REST, (0, -11, 0), "in")]
            elif "Plate_" in p.name:
                moves[p.name] = [(2, 17, REST, (0, 6.2, 0))]
                show[p.name] = [(0, True), (18, False)]
    bed = copy.deepcopy(full.find("Bed"))
    for p in bed.children:
        show[p.name] = [(0, False), (close, True)]
        if p.name.startswith("Deck_"):
            moves[p.name] = [(close, 56, (0, 10.7, 0), REST, "in")]
    liner = rounded("Liner", 0, -16, 82, 50, 7.55, 18.7, b.metal(DEEP_TEAL), (5, 3, 2, 1, 1))
    for p in liner:
        p.fleeting = p.hidden = True
        moves[p.name] = [(close, 56, REST, (0, -8.62, 0), "in")]
        show[p.name] = [(0, False), (close, True), (55, False)]
    return Model([*parts, bed, *liner]), anim.unfolding(moves, show, FIT)


def fold_station(up):
    """Reverse the mechanical moves, including the exact frame when a lamp appears."""
    down = copy.deepcopy(up)
    for track in down["nodeAnimations"].values():
        for field, keys in track.items():
            if not keys:
                continue
            if field == "shapeVisible":
                track[field] = [dict(keys[-1], time=0)] + [
                    dict(a, time=RISE - c["time"]) for a, c in reversed(list(zip(keys, keys[1:])))
                    if a["delta"] != c["delta"]
                ]
            else:
                if keys[-1]["time"] < RISE - 1:
                    keys.append(dict(keys[-1], time=RISE - 1))
                track[field] = [dict(k, time=RISE - 1 - k["time"]) for k in reversed(keys)]
    return down


def open_station(model):
    """Extend the ends, lift both races flat, tip them upright, then test the two projectors."""
    moves, shown = {}, {}

    def reveal(name, t):
        for p, _, _ in Model([model.find(name)])._boxes():
            shown[p.name] = [(0, False), (t, True)]

    reveal("PanelGroup", 2)
    for p in model.find("PanelGroup").children:
        x, y, z = p.pos
        if y >= 9:
            shift = (0, -3.71, 0)
        elif abs(x) > 42:
            shift = (-2.58 * np.sign(x), 0, 0)
        else:
            shift = (0, 0, -4.16 * np.sign(z + 16))
        moves[p.name] = [(2, 19, shift, REST)]
    reveal("Plinth", 12)
    moves["Plinth"] = [(12, 34, (0, -.81, 0), REST)]
    for side in range(2):
        head = "Projector" + str(side)
        t = 7 + side * 5
        reveal(head, t)
        moves[head] = [(t, t + 32, (0, -8.41, 0), REST)]
        for p in model.find(head).children:
            if p.pos[1] >= 17:
                moves[p.name] = [(t, t + 39, (0, -9.17, 0), REST)]
            elif p.pos[1] > 6:
                moves[p.name] = [(t, t + 34, (0, -5.13, 0), REST)]
        moves["Focus" + str(side)] += [
            (73, 86, REST, (-4, 0, 0), "in"), (94, 112, (-4, 0, 0), REST)]
    for name in ("Corona", "Meridian"):
        reveal(name, 27)
        moves[name] = [(27, 61, (0, -8.39, 0), REST, "in")]
    reveal("Seed", 39)
    moves["Seed"] = [(39, 73, (0, -13.11, 0), REST)]
    data = anim.unfolding(moves, shown, RISE)
    for name, tilt in (("Corona", 32), ("Meridian", -39)):
        sign = 1 if tilt > 0 else -1
        b.turn_joint(data, name + "Plane", [
            (t, qmul(quat("y", -33), quat("z", a * sign)))
            for t, a in ((0, 90), (47, 90), (60, 64), (74, abs(tilt)))])
        b.turn_joint(data, name, [(t, quat("y", sign * a)) for t, a in
                                  ((0, 0), (60, 0), (67, 20), (80, 104), (90, 188), (101, 275), (109, 339), (114, 360))])
    return data, fold_station(data)


def research_cycle():
    travel = [(t + step, (-x, 0, 0)) for step in (0, 60)
              for t, x in ((0, 0), (9, .4), (19, 3.2), (24, 4), (31, 4), (43, .9), (51, 0))]
    moves = {"Focus0": travel, "Focus1": travel,
             "Seed": [(t, (0, .65 * math.sin(math.pi * t / 30), 0)) for t in range(0, CYCLE, 5)]}
    data = anim.machine({}, {"Corona": ("y", 1), "Meridian": ("y", -2)}, frames=CYCLE, moves=moves)
    b.turn_joint(data, "Seed", [(t, quat("y", 9 * t)) for t in range(0, CYCLE, 5)])
    return data



@b.painter
def crystal(face, w, h, seed, ramp):
    """Reflect a small four-point star in each long translucent facet."""
    x, y = px.grid(w, h)
    u = (x + y // 4) % w
    img = px.image(ramp, np.array([0, 1, 2, 3, 2, 1])[u * 6 // w] + (y < h / 3))
    if w >= 4 and h >= 4:
        a, c = abs(x - w // 3), abs(y - h // 3)
        img[(a * 3 + c <= 2) | (a + c * 3 <= 1), :3] = PEARL(4)
    return img


def exotic():
    """A captive diamond, suspended between two gold seal rings."""
    parts = [
        *rounded("Lower", 0, 0, 16, 16, 0, 3, b.metal(FRAME), (4, 2, 1, 1)),
        *rounded("Seal", 0, 0, 14, 14, 3, 4, b.metal(AMBER, 2)),
        *rounded("Lid", 0, 0, 16, 16, 16, 19, b.metal(ONYX), (4, 2, 1, 1)),
        *rounded("Cap", 0, 0, 14, 14, 15, 16, b.metal(AMBER, 2)),
        lamp("Lens", (0, 20, 0), (8, 2, 8), TEAL, rot=quat("y", 45)),
        Box("Sample", (0, 9.5, 0), rot=quat("z", 45), size=(7, 7, 7), paint=crystal(VIOLET), shading="fullbright"),
        lamp("SampleCore", (0, 9.5, 0), (4, 4, 9), TEAL),
    ]
    for s in (-1, 1):
        parts.append(Box("Yoke", (s * 6.5, 9.5, 0), size=(2, 11, 4), paint=b.metal(PRISMA)))
        parts.append(Box("Clip", (s * 7.25, 9.5, 0), size=(3, 4, 6), paint=b.metal(DEEP_TEAL)))
    return Model(parts)


def phase():
    parts = []
    for y0, y1, size, angle, ramp in (
        (0, 3, 4, 45, DEEP_TEAL), (3, 6, 8, 45, TEAL), (6, 9, 10, 45, TEAL),
        (9, 17, 12, 45, TEAL), (17, 21, 8, 45, EMERALD), (21, 24, 5, 45, TEAL), (24, 26, 2, 45, PEARL),
    ):
        parts.append(Box("Facet", (0, (y0 + y1) / 2, 0), size=(size, y1 - y0, size),
                         rot=quat("y", angle), paint=crystal(ramp), shading="fullbright"))
    for s in (-1, 1):
        parts.append(Box("Floater", (s * 10, 12 + s * 4, 0), rot=quat("z", 45),
                         size=(3, 3, 3), paint=crystal(VIOLET), shading="fullbright"))
    return Model(parts)


def echo():
    """Forked shards bound with a dark, chipped backing."""
    parts = [
        Box("Band", (0, 4.5, 0), size=(14, 5, 7), paint=b.metal(ONYX)),
        Box("Lock", (0, 4.5, 4), size=(6, 3, 1), paint=winding(True)),
        lamp("Point", (0, 1.5, 0), (7, 3, 5), VIOLET),
    ]
    for s in (-1, 1):
        shards = []
        height = 13 if s < 0 else 9
        for bottom, top, width, hue in ((0, height, 5, VIOLET), (height, height + 3, 3, PRISMA),
                                        (height + 3, height + 5, 1, TEAL)):
            shards.append(Box("Shard", (0, (bottom + top) / 2, 0), size=(width, top - bottom, width),
                              paint=crystal(hue), rot=quat("y", 45), shading="fullbright"))
        parts.append(Node("Prong", (s * 4.4, 6, 0), rot=quat("z", -s * 13), children=shards))
    return Model(parts)


def core():
    """A golden gyroscope cradled in a dark prismatic carrier."""
    parts = [
        *rounded("Plinth", 0, 0, 16, 14, 0, 3, b.metal(ONYX)),
        Box("Wafer", (0, 3.5, 0), size=(10, 1, 10), paint=winding(True)),
        lamp("Seed", (0, 13, 0), (7, 7, 7), VIOLET, rot=quat("z", 45)),
        lamp("Lens", (0, 13, 0), (3, 3, 9), TEAL),
    ]
    for s in (-1, 1):
        parts.append(Box("Stanchion", (s * 7.5, 9, 0), size=(3, 12, 6), paint=b.metal(DEEP_TEAL)))
        parts.append(Box("Axle", (s * 8, 13, 0), size=(6, 3, 3), paint=b.metal(PEARL)))
    arc = [facet("Arc", i * 45, 9, (2 if i % 2 else 3, 2, 7.8),
                 b.metal(AMBER if i % 2 else PRISMA)) for i in range(8)]
    parts.append(Node("Gyro", (0, 13, 0), rot=quat("y", -62), children=arc))
    return Model(parts)


PRODUCTS = {"Exotic_Matter": exotic, "Phase_Crystal": phase, "Echo_Shard": echo, "Quantum_Core": core}


def products():
    # These materials are earned in the two machines, never at a bench.
    for name, factory in PRODUCTS.items():
        key = "Circuitry_" + name
        model = identify(factory())
        model.pack()
        b.write_report(key, model, PALETTE)
        item = json.loads((ITEMS / "Refining/Circuitry_Ingot_Electrum.json").read_bytes())
        item["TranslationProperties"] = {p: f"circuitry.items.{key}.{p.lower()}" for p in ("Name", "Description")}
        item["Icon"] = f"Icons/ItemsGenerated/{key}.png"
        item.update(b.held_item(ROOT, key, model))
        save_png(b.render_icon(model, yaw=-26, pitch=23, margin=.045), COMMON / item["Icon"])
        write_json(ITEMS / "Field" / f"{key}.json", item)


def effects():
    """Each server pulse places one fast-fading comet. Arrivals scatter short teal streaks."""
    x, y = px.grid(32, 32)
    a, c = abs(x - 15.5), abs(y - 15.5)
    for kind in ("Pulse", "Impact", "Orbit"):
        tag = ("Circuitry_Quantum_" if kind == "Orbit" else "Circuitry_Field_") + kind
        texture = f"Particles/Textures/Infinite/{tag}.png"
        point, burst = kind == "Pulse", kind == "Impact"
        sprite = np.zeros((32, 32, 4))
        if point:
            d = np.minimum(np.hypot(a, c), (np.maximum(a, c) + 2 * np.minimum(a, c)) * .68)
            sprite[d <= 11, :3] = VIOLET(1)
            sprite[d <= 8, :3] = TEAL(3)
            sprite[d <= 5, :3] = PEARL(4)
            sprite[d <= 11, 3] = .52
            sprite[d <= 8, 3] = 1
        else:
            d = a * 3 + c if burst else np.minimum(a, c) * 4 + np.maximum(a, c)
            sprite[d < 11, :3] = TEAL(2) if burst else VIOLET(2)
            sprite[d < 7, :3] = PEARL(4)
            sprite[d < 11, 3] = 1
        save_png(sprite, COMMON / texture)
        life = span(.16, .18) if point else span(.26, .42) if burst else span(.36, .75)
        scale = span(.51, .53) if point else span(.15, .3) if burst else span(.09, .18)
        spawner = {
            "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard", "LinearFiltering": False,
            "ParticleRotateWithSpawner": False, "LightInfluence": 0, "MaxConcurrentParticles": 1 if point else 12,
            "ParticleLifeSpan": life, "SpawnRate": span(8, 11) if kind == "Orbit" else span(130, 130),
            "TotalParticles": span(1, 1) if point else span(8, 12) if burst else span(-1, -1),
            "InitialVelocity": {
                "Speed": span(0, 0) if point else span(1.25, 2.8) if burst else span(.18, .42),
                "Yaw": span(-180, 180), "Pitch": span(-55, 65),
            },
            "Particle": {
                "Texture": texture, "FrameSize": {"Width": 32, "Height": 32},
                "UVOption": "RandomFlipUV", "ScaleRatioConstraint": "OneToOne",
                "InitialAnimationFrame": {"Opacity": 1, "Scale": {"X": scale}},
                "Animation": {
                    "0": {"Opacity": 1}, "35": {"Opacity": 1, "Scale": {"X": span(.85, .85)}},
                    "100": {"Opacity": 0, "Scale": {"X": span(.15, .15)}},
                },
            },
        }
        write_json(PARTICLES / "Spawners" / f"{tag}.particlespawner", spawner)
        write_json(PARTICLES / f"{tag}.particlesystem", {
            "Spawners": [{"SpawnerId": tag, "FixedRotation": True}], "CullDistance": 48, "BoundingRadius": 2,
        })



RECIPES = {
    CHANNEL: (4, [("Circuitry_Machine_Frame", 1), ("Ingredient_Bar_Copper", 4), ("Circuitry_Ingot_Steel", 2)]),
    BEND: (2, [("Circuitry_Field_Channel", 2), ("Circuitry_Optic_Lens", 1), ("Circuitry_Ingot_Mirror_Alloy", 1)]),
    DETECTOR: (1, [("Circuitry_Field_Channel", 1), ("Circuitry_Logic_Board", 1), ("Circuitry_Optic_Lens", 1)]),
    ACCELERATOR: (1, [("Circuitry_Field_Channel", 2), ("Circuitry_Capacitor", 2), ("Circuitry_Servo_Motor", 2),
                      ("Circuitry_Phase_Processor", 1), ("Circuitry_Prism_Wafer", 1)]),
    RESEARCH: (1, [("Circuitry_Machine_Frame", 2), ("Circuitry_Exotic_Matter", 2), ("Circuitry_Prism_Matrix", 1),
                   ("Circuitry_Optic_Lens", 2), ("Circuitry_Phase_Processor", 1)]),
}


def save(label, model):
    model.pack()
    b.write_report(label, model, PALETTE)
    b.write_small_json(COMMON / BLOCKS / f"{label}.blockymodel", model.to_json())
    save_png(model.texture, COMMON / BLOCKS / f"{label}.png")


def look(name, animation=None):
    result = {"CustomModel": BLOCKS + name + ".blockymodel",
              "CustomModelTexture": [{"Texture": BLOCKS + name + ".png", "Weight": 1}]}
    if animation:
        result["CustomModelAnimation"] = BLOCKS + animation + ".blockyanim"
    return result


def bounds(name, model):
    """Reserve moving coils through a complete stroke. Leave the pulse bore open."""
    boxes, rotors = [], set()
    if name == ACCELERATOR:
        for s, rotor in ((1, "EastRotor"), (-1, "WestRotor")):
            rotors.update(p.name for p, _, _ in Model([model.find(rotor)])._boxes())
            low, high = sorted((.93 * s, 9.5 * s))
            # Each side is a stepped annulus about X, translated 1.55 texels inward at full stroke.
            for y0, y1, z0, z1 in sh.rects(sh.ring(26, 14)):
                # A quarter-texel allowance keeps the outer lens corners inside between steps.
                boxes.append(((low, 2.75 + y0, z0 - 13.25), (high, 3.25 + y1, z1 - 12.75)))
    for p, rotation, at in model._boxes():
        if p.name in rotors:
            continue
        half = np.abs(rotation) @ (np.array(p.extent) / 2)
        low = np.maximum((-16, 0, -16), at - half)
        high = np.minimum((16, 32, 16), at + half)
        boxes.append((tuple(low.round(4)), tuple(high.round(4))))
    # Shared volume reduction also keeps tiny rounding slivers out of the collision list.
    from part_shapes import volume_key
    return list(volume_key(boxes))


def install(name, base, complete, states, yaw):
    key = "Circuitry_" + name
    data = storage.template("Machine_Frame", name, *RECIPES[name])
    machine = name in (ACCELERATOR, RESEARCH)
    research_block = name == RESEARCH
    if research_block:
        data.update(miniature(name, key, complete))
    else:
        data.update(b.held_item(ROOT, key, complete))
    block = data["BlockType"]
    block.update(look(name + "_Base" if research_block else name), VariantRotation="NESW",
                 HitboxType=key, InteractionHitboxType=key)
    write_json(BOXES / f"{key}.json", hitbox_json(bounds(name, base)))
    if machine:
        data["Tags"] = {"Infinite": ["Energy", "ItemPort"]}
        parts = {("CircuitryQuantumResearch" if research_block else "CircuitryFieldAccelerator"): {},
                 "InfiniteSides": {"Energy": dict.fromkeys(("Down", "Up", "North", "South", "West", "East"), "Import")}}
        if research_block:
            parts["InfiniteAssembly"] = {
                "Key": {"F": "Circuitry_Machine_Frame"}, "Layers": LAYERS,
                "FitTime": FIT / 60, "UnfoldTime": (FIT + RISE) / 60, "Screen": key,
                "Sound": "SFX_Circuitry_Unfold_Large", "Particles": "Circuitry_Unfold_Steam",
            }
        action = {"Type": "Infinite_Assembly"} if research_block else {"Type": "OpenCustomUI", "Page": {"Id": key}}
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [action]}}
        block["InteractionHint"] = "circuitry.interactionHints." + ("unbuilt" if research_block else "machine")
        for state, props in states.items():
            props["InteractionHint"] = "circuitry.interactionHints." + ("unbuilt" if state == "Fold" else "machine")
        states["Working"]["AmbientSoundEventId"] = "SFX_" + key
    else:
        # The same component restores the short pulse after a reload, even on a plain segment.
        parts = {"CircuitryFieldDetector": {}}
        if name == CHANNEL:
            b.direct_control(block, "fieldChannel")
    block["BlockEntity"] = {"Components": parts}
    block["State"] = {"Definitions": states}
    save_png(b.render_icon(complete, yaw=yaw, pitch=31, margin=.04), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def loop_devices():
    for name, yaw in ((CHANNEL, -54), (BEND, 129), (DETECTOR, -46)):
        idle = track(name)
        save(name, idle)
        save(name + "_Pulse", track(name, True))
        pulse = {**look(name + "_Pulse"), "Light": {"Color": "#156"}}
        install(name, idle, idle, {"Pulse": pulse}, yaw)
    idle = controller()
    save(ACCELERATOR, idle)
    states = {}
    for mode, tint in (("Ready", "#142"), ("Working", "#175"), ("Fault", "#620")):
        label = ACCELERATOR + "_" + mode
        model = controller(mode)
        save(label, model)
        states[mode] = {**look(label), "Light": {"Color": tint}}
        if mode == "Working":
            running = driving()
            check_motion(label, model, running, (0, 7, 15, 22, 30, 42, 55))
            b.save_animation("Field/" + label, model, running)
            states[mode].update(look(label, label), Looping=True)
    install(ACCELERATOR, idle, idle, states, -42)


def station():
    base, idle, hot = station_base(), research(), research(True)
    fit, shut = fit_station(idle)
    up, down = open_station(idle)
    cycle = research_cycle()

    def pose(m):
        return {p.name: (p.extent, tuple(pos.round(5)), tuple(r.ravel().round(5))) for p, r, pos in m._boxes()}

    assert pose(snapshot(fit, shut, FIT - 1)) == pose(snapshot(idle, up, 0))
    assert pose(snapshot(idle, up, RISE - 1)) == pose(idle) == pose(hot) == pose(snapshot(idle, down, 0))
    assert pose(snapshot(hot, cycle, 0)) == pose(hot) == pose(snapshot(hot, cycle, CYCLE))
    for suffix, model in (("_Base", base), ("_Fit", fit), ("", idle), ("_On", hot)):
        save(RESEARCH + suffix, model)
    for suffix, model, motion, frames in (
        ("_Fit", fit, shut, (0, 17, 25, 35, 36, 50)),
        ("_Unfold", idle, up, (3, 12, 16, 28, 39, 55, 72, 94, 112)),
        ("_Fold", idle, down, (9, 48, 77, 105)),
        ("_On", hot, cycle, (5, 15, 23, 34, 47, 76)),
    ):
        check_motion(RESEARCH + suffix, model, motion, frames)
        b.save_animation("Field/" + RESEARCH + suffix, model, motion)
    states = {
        "Fit": look(RESEARCH + "_Fit", RESEARCH + "_Fit"),
        "Unfold": look(RESEARCH, RESEARCH + "_Unfold"),
        "Built": look(RESEARCH),
        "Fold": look(RESEARCH, RESEARCH + "_Fold"),
        "Working": {**look(RESEARCH + "_On", RESEARCH + "_On"), "Looping": True, "Light": {"Color": "#327"},
                    "Particles": [{"SystemId": "Circuitry_Quantum_Orbit", "TargetNodeName": "Seed"}]},
    }
    install(RESEARCH, base, idle, states, -31)


def build_field_accelerator():
    seed = b._made[0]
    try:
        b._made[0] = 83700
        loop_devices()
        effects()
        products()
        station()
        from field_collisions import build_collisions
        build_collisions()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_field_accelerator()
