"""Airframe work suit, articulated fittings and twin flight jets."""

import numpy as np

import build as b
import equipment as gear
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.particles import span, spawner
from infinite_art.pixel import AMBER, COPPER, DEEP_TEAL, FRAME, PEARL, TEAL
from oil_processing import rounded
from steam_devices import identify


HELMET, HARNESS = "Airframe_Helmet", "Airframe_Harness"
GLOVES, GREAVES = "Airframe_Gloves", "Airframe_Greaves"
SERVO, IMPELLER = "Servo_Joint", "Lift_Impeller"
EXHAUST = "Circuitry_Suit_Exhaust"

# The sockets carry their children when worn. Root positions instead arrange the
# pieces around the centre of the block grip when held or dropped.
ARMOR = {
    HELMET: ("Head", .07, ["Ear", "EarAccessory", "Haircut", "HeadAccessory"]),
    HARNESS: ("Chest", .13, ["Overtop", "Cape"]),
    GLOVES: ("Hands", .055, ["Gloves"]),
    GREAVES: ("Legs", .095, ["Pants", "Shoes", "Overpants"]),
}

RECIPES = {
    SERVO: [("Servo_Motor", 1), ("Ingot_Spring_Steel", 2), ("Carbon_Fibre", 2)],
    IMPELLER: [("Induction_Motor", 1), ("Duct_Fan", 1), ("Ingot_Arc_Alloy", 2), ("Superconductor", 1)],
    HELMET: [("Optic_Lens", 1), ("Logic_Board", 1), ("Cell_Cartridge", 1), ("Carbon_Sheet", 2)],
    HARNESS: [(IMPELLER, 2), ("Power_Pack", 2), ("Cell_Cartridge", 2), ("Carbon_Lattice", 1)],
    GLOVES: [(SERVO, 2), ("Superconductor", 1), ("Cell_Cartridge", 1), ("Carbon_Fibre", 2)],
    GREAVES: [(SERVO, 2), ("Ingot_Spring_Steel", 2), ("Cell_Cartridge", 1), ("Carbon_Sheet", 2)],
}


@b.painter
def flight_glass(face, w, h, seed):
    """Smoked blue glass with a reflected horizon, curved corners and a pair of glints."""
    x, y = px.grid(w, h)
    edge = np.minimum(x, w - 1 - x)
    band = y + np.maximum(3 - edge, 0) // 2
    out = px.image(DEEP_TEAL, np.where(band < h // 2, 1, 0))
    sky = np.where(band < 2, 0, np.where(band < h // 2, 1, 2))
    mask = (band <= h // 2) & (edge > 0)
    out[mask] = px.image(TEAL, sky)[mask]
    stripe = (x + y // 2) % 19
    out[((stripe == 4) | (stripe == 5) | (stripe == 7)) & mask, :3] = TEAL(2)
    out[(band == 2) & (stripe == 5), :3] = PEARL(4)
    out[(band == h - 2) & (edge > 3), :3] = DEEP_TEAL(2)
    return out


@b.painter
def flex(face, w, h, seed):
    """Woven rubber gussets with a stitched, raised rib every fourth row."""
    x, y = px.grid(w, h)
    tone = np.where(y % 4 == 0, 2, np.where(y % 4 == 1, 0, 1))
    tone += (x + y * 2 + seed) % 7 == 1
    return px.image(FRAME, tone)


@b.painter
def wing(face, w, h, seed, side):
    """Enamel with a swept gold stripe on the outside of each plate."""
    x, y = px.grid(w, h)
    lane = (x if side < 0 else w - 1 - x) + y // 2
    base = px.image(PEARL, np.where(y < h // 3, 3, np.where(y == h - 1, 1, 2)))
    base[lane == w // 2, :3] = AMBER(2)
    base[lane == w // 2 + 1, :3] = AMBER(3)
    base[lane == w // 2 + 2, :3] = DEEP_TEAL(2)
    return px.border(base, PEARL, 0, 0, w - 1, h - 1, 4, 3, 1, 0)


class Finish:
    """Keep matching fittings on the same UV islands across all charge bands."""

    def __init__(self, charge):
        self.white = b.enamel()
        self.steel = b.metal(PEARL, 1)
        self.teal = b.metal(DEEP_TEAL, 2)
        self.carbon = b.metal(FRAME, 1)
        self.gold = b.amber_cap()
        self.brass = b.metal(COPPER, 2)
        self.ribs = flex()
        self.slats = gear.fins()
        self.glass = flight_glass()
        self.bars = [gear.cell_glass(charge, i) for i in range(3)]
        self.sweep = {s: {**self.white, "front": wing(s)} for s in (-1, 1)}

    def light(self, name, pos, size, index=0):
        return Box(name, pos, size=size, paint=self.bars[index], shading="fullbright")

    def meter(self, pos, angle=0):
        """A graphite well with three independently lit glass bars."""
        return Node("Readout", pos, rot=quat("y", angle), children=[
            Box("MeterSeat", size=(10, 5, 1), paint=self.carbon),
            *[self.light("Pip", (3 * (i - 1), 0, .75), (2, 3, 1), i) for i in range(3)],
        ])


def helmet(p):
    """A brow lamp, a continuous visor under the brim and twin sealed radio housings."""
    parts = [
        *rounded("Seal", 0, 0, 33, 31, -15, -11, p.carbon, (4, 2, 1)),
        *rounded("Jaw", 0, 0, 34, 32, -11, -6, p.white, (4, 2, 1)),
        *rounded("Gasket", 0, 0, 33, 32, -6, 7, p.teal, (4, 2, 1)),
        *rounded("Brim", 0, 1, 36, 36, 7, 10, p.carbon, (5, 3, 2, 1)),
        *rounded("Dome", 0, 0, 36, 34, 10, 15, p.white, (5, 3, 2, 1)),
        *rounded("Crown", 0, 0, 30, 30, 15, 18, p.white, (4, 2, 1)),
        Box("Rail", (0, 18.5, 0), size=(8, 1, 22), paint=p.teal),
        Box("TopSlot", (0, 19.25, -3), size=(4, 1, 12), paint=p.slats),
        Box("FaceSeal", (0, .5, 16.2), size=(30, 13, 2), paint=p.carbon),
        Box("Visor", (0, .5, 17.5), size=(26, 11, 2), paint={**p.teal, "front": p.glass}),
        Box("Breather", (0, -10, 16.5), size=(14, 8, 4), paint=p.teal),
        Box("Filter", (0, -10, 19), size=(10, 5, 1), paint=p.slats),
        Box("LampMount", (0, 12, 17.5), size=(12, 8, 4), paint=p.steel),
        Box("LampRim", (0, 12, 20), size=(9, 6, 2), paint=p.carbon),
        *[p.light("Lamp", (3 * (i - 1), 12, 21), (2, 4, 1), i) for i in range(3)],
        p.meter((0, 2, -16.5), 180),
    ]
    for s in (-1, 1):
        parts += [
            Box("Temple", (s * 14.15, .5, 17.5), size=(2, 9, 1), paint=p.teal),
            Box("Clip", (s * 10, -8, 16.5), size=(5, 4, 2), paint=p.gold),
            Box("Stripe", (s * 12, 12.25, 16.75), size=(3, 5, 1), paint=p.teal),
            sh.standing("Comms", (s * 16.25, 0, -1), "+X" if s > 0 else "-X", [
                *sh.slab("EarSeal", sh.disc(16), 0, 2, p.carbon),
                *sh.slab("Radio", sh.disc(12), 2, 5, p.white),
                *sh.slab("Dial", sh.disc(8), 5, 6, p.brass),
                p.light("Pilot", (0, 6.5, 0), (4, 1, 4), 1),
            ]),
        ]
    return [Node("Head", (0, 16, -1), children=parts)]


def turbine(p):
    """A baffled intake narrows into the insulated bell. The plume begins at y=-20."""
    return [
        *rounded("Shroud", 0, 0, 14, 14, -10, 9, p.white, (3, 1)),
        *rounded("Rim", 0, 0, 15, 15, 9, 12, p.teal, (3, 1)),
        Box("Intake", (0, 12.5, 0), size=(9, 1, 9), paint=p.slats),
        *rounded("Band", 0, 0, 15, 15, -13, -10, p.brass, (3, 1)),
        *rounded("Throat", 0, 0, 11, 11, -16, -13, p.carbon, (2, 2)),
        *rounded("Bell", 0, 0, 13, 13, -20, -16, p.teal, (2, 2)),
        p.light("Ceramic", (0, -19.65, 0), (7, 1, 7)),
        Box("Cooler", (0, -.5, -7.5), size=(6, 16, 2), paint=p.carbon),
        Box("Radiator", (0, 1, -8.5), size=(4, 9, 1), paint=p.slats),
        p.light("DriveLamp", (0, -6, -8.5), (4, 2, 1), 1),
    ]


def harness(p):
    """A segmented cuirass, independent waist seal and paired outboard lift turbines."""
    body = [
        *rounded("Vest", 0, 0, 30, 22, -11, 10, p.carbon, (3, 2, 1)),
        *rounded("Collar", 0, 0, 24, 20, 10, 12, p.teal, (3, 1)),
        Box("Yoke", (0, 2.75, 11.75), size=(23, 13, 3), paint=p.teal),
        Box("Keel", (0, -3, 12.5), size=(10, 13, 3), paint=p.steel),
        Box("Catch", (0, 6.5, 13.5), size=(6, 5, 3), paint=p.gold),
        p.meter((0, .5, 14.5)),
        Box("Spline", (0, -6, 14.5), size=(6, 4, 1), paint=p.slats),
        Box("Dock", (0, 0, -12), size=(23, 18, 4), paint=p.steel),
        Box("MainCell", (0, -2, -19), size=(13, 26, 13), paint=p.teal),
        Box("Lid", (0, 10.75, -19), size=(14, 4, 14), paint=p.white),
        Box("Feed", (0, -1, -26), size=(9, 11, 3), paint=p.steel),
        Box("Baffle", (0, -1, -27.5), size=(6, 8, 1), paint=p.slats),
        p.meter((0, 7.5, -26), 180),
        Box("Handle", (0, -11, -26), size=(7, 3, 2), paint=p.gold),
    ]
    for s in (-1, 1):
        body += [
            Box("Plastron", (s * 9, 3.5, 13.5), size=(7, 12, 3), paint=p.sweep[s]),
            Box("BeltHook", (s * 10, -6, 11.5), size=(5, 6, 3), paint=p.teal),
            Box("Strap", (s * 10, 8.5, -.25), size=(5, 6, 24), paint=p.white),
            Box("Pin", (s * 10, 9.5, 12.5), size=(4, 3, 3), paint=p.brass),
            Box("Bridge", (s * 9, -.5, -15.5), size=(9, 15, 6), paint=p.carbon),
            Node("Lift", (s * 14, 0, -21), children=turbine(p)),
            Box("Guard", (s * 21, -1, -21), size=(2, 15, 5), paint=p.teal),
            Box("Lock", (s * 21.75, 3.5, -21), size=(2, 4, 7), paint=p.gold),
        ]
    waist = [
        *rounded("Flexion", 0, 0, 28, 20, -6, 5, p.ribs, (2, 2)),
        *rounded("Belt", 0, 0, 29, 21, -7, -2, p.teal, (2, 2)),
        Box("Clasp", (0, -4.5, 11.25), size=(8, 4, 2), paint=p.gold),
    ]
    roots = [Node("Chest", (0, 21, 6), children=body), Node("Belly", (0, 4.75, 6), children=waist)]
    for s, side in ((-1, "R"), (1, "L")):
        roots.append(Node(side + "-Arm", (s * 18.5, 20.25, 5.25), children=[
            *rounded("Sleeve", 0, 0, 10, 14, -10, 3, p.ribs, (2, 2)),
            *rounded("SleeveBand", 0, 0, 11, 15, -8, -5, p.steel, (2, 2)),
            *rounded("Pad", 0, 0, 12, 16, 1, 10, p.teal, (2, 2)),
            *rounded("Cap", 0, 0, 13, 17, 7.25, 11.25, p.white),
            Box("Tab", (s * 6.5, 5, 0), size=(2, 6, 8), paint=p.brass),
        ]))
    return roots


def servo(p):
    """Two fork plates sandwich the geared bearing of a spring return joint."""
    parts = [
        *sh.slab("Drum", sh.disc(18), -4, 4, p.teal),
        *sh.slab("Bearing", sh.disc(14), 4, 6, p.steel),
        *sh.slab("Bush", sh.disc(10), 6, 8, p.brass),
        Box("Key", (0, 8.5, 0), size=(5, 2, 5), paint=p.carbon),
        Box("Slot", (0, 9.5, 0), size=(3, 1, 1), paint=p.gold),
    ]
    for s in (-1, 1):
        parts += [
            Box("Bracket", (s * 9.5, 0, 0), size=(4, 10, 11), paint=p.white),
            Box("Hinge", (s * 13, 0, 0), size=(4, 7, 7), paint=p.carbon),
            Box("Washer", (s * 15, 0, 0), size=(2, 9, 9), paint=p.brass),
            Box("Prong", (s * 9, 0, 8), size=(4, 7, 9), paint=p.teal),
            Box("Return", (s * 9, 4, 9), size=(3, 3, 5), paint=p.gold),
        ]
    return gear.handheld([sh.standing("Swivel", (0, 0, 0), "+Z", parts)], offset=(0, 0, 0)).nodes


def impeller(p):
    """An open scroll of eight swept blades in a raised turbine rim."""
    parts = [
        *sh.slab("Wheel", sh.disc(26), -5, 2, p.teal),
        *sh.slab("Bore", sh.disc(23), 2, 3, p.carbon),
        *sh.slab("Outer", sh.ring(26, 22), 3, 6, p.white),
        *sh.slab("Motor", sh.disc(16), -9, -5, p.brass),
        *sh.slab("Boss", sh.disc(9), 3, 7, p.teal),
        *sh.slab("Hub", sh.disc(7), 7, 9, p.gold),
    ]
    for i in range(8):
        parts.append(Node("Rotor", rot=quat("y", 45 * i), children=[
            Box("Blade", (1, 4.25, 6.75), size=(3, 3, 7), rot=quat("y", 19), paint=p.steel),
            Box("Lip", (2.5, 5.75, 8.5), size=(2, 1, 3), rot=quat("y", 19), paint=p.white),
        ]))
    return gear.handheld([sh.standing("Blower", (0, 0, 0), "+Z", parts)], offset=(0, 0, 0)).nodes


def gloves(p):
    """An exposed wrist coupling keeps the hand free to turn below the power cuff."""
    roots = []
    for s, side in ((-1, "R"), (1, "L")):
        roots.append(Node(side + "-Forearm", (s * 8, 23, 0), children=[
            *rounded("Liner", 0, 0, 10, 14, -8, 7, p.ribs),
            *rounded("Cuff", 0, 0, 12, 16, -5, 5, p.white),
            *rounded("Seal", 0, 0, 13, 17, 5, 8, p.teal),
            *rounded("Wrist", 0, 0, 12, 16, -7, -5, p.brass),
            Box("Conduit", (s * 6.5, -.5, 0), size=(3, 12, 8), paint=p.teal),
            Box("Vent", (s * 8, 0, 0), size=(1, 8, 5), paint=p.slats),
            p.meter((0, 1, 8.5)),
            p.light("Contact", (0, -1, -8), (6, 2, 1), 1),
        ]))
        hand = [
            *rounded("Palm", 0, 0, 11, 15, -6, 6, p.ribs),
            *rounded("Grip", 0, 0, 13, 17, 3, 7, p.teal),
            Box("Thumb", (-s * 5.5, 0, 5.25), size=(3, 7, 5), paint=p.steel),
            Box("Gauntlet", (s * 5.75, 2, 0), size=(2, 7, 12), paint=p.white),
            Box("Button", (s * 7, 3, 0), size=(1, 3, 5), paint=p.gold),
            p.light("PickUp", (0, 5, 8.75), (4, 2, 1)),
        ]
        for i in range(4):
            z = (i - 1.5) * 3.5
            hand += [
                Box("Knuckle", (s * 6, -2.5, z), size=(2, 4, 3), paint=p.steel),
                Box("Finger", (s * 1.75, -6, z), size=(8, 2, 3), paint=p.carbon),
            ]
        roots.append(Node(side + "-Hand", (s * 8, 9.75, 0), children=hand))
    return roots


def greaves(p):
    """Shock absorbers above deep tread, mounted independently on each articulated leg."""
    roots = [Node("Pelvis", (0, 45, -1), children=[
        *rounded("Waist", 0, 0, 28, 20, -5, 6, p.carbon),
        *rounded("Webbing", 0, 0, 29, 21, 1, 5, p.ribs),
        Box("Buckle", (0, 2, 11), size=(7, 5, 2), paint=p.steel),
        Box("Stud", (0, 2, 12), size=(4, 3, 1), paint=p.gold),
    ])]
    for s, side in ((-1, "R"), (1, "L")):
        x = 8 * s
        roots.append(Node(side + "-Thigh", (x, 33, 0), children=[
            *rounded("Gusset", 0, 0, 11, 14, -10, 11, p.ribs),
            *rounded("Gaiter", 0, 0, 13, 15, -7, 6, p.teal),
            Box("ThighGuard", (0, .5, 7.5), size=(10, 12, 2), paint=p.sweep[s]),
            Box("Track", (s * 6.75, 0, 0), size=(2, 16, 7), paint=p.steel),
            Box("Stop", (s * 7.5, -1, 0), size=(2, 4, 6), paint=p.gold),
        ]))
        leg = [
            *rounded("Boot", 0, 0, 12, 15, -11, 12, p.carbon),
            *rounded("Shin", 0, 0, 13, 16, -7, 6, p.white),
            *rounded("Brace", 0, 0, 14, 17, 6, 10, p.teal),
            *rounded("Ankle", 0, 0, 14, 17, -9, -7, p.teal),
            Box("Knee", (0, 9, 8.75), size=(11, 9, 3), paint=p.steel),
            p.meter((0, 9, 10.75)),
            Box("Flute", (0, -.5, 8.5), size=(5, 9, 2), paint=p.teal),
            Box("Damper", (s * 7, 0, 0), size=(2, 17, 6), paint=p.carbon),
            Box("Piston", (s * 8, 0, 0), size=(1, 14, 3), paint=p.brass),
            Box("Lock", (s * 8, 3, 0), size=(2, 4, 5), paint=p.gold),
            p.light("HeelLamp", (0, 8, -8.5), (7, 2, 1)),
        ]
        roots.append(Node(side + "-Calf", (x, 11, 0), children=leg))
        roots.append(Node(side + "-Foot", (x, -2, 2), children=[
            *rounded("Sole", 0, 0, 14, 23, -4, -1, p.carbon),
            *rounded("Shoe", 0, 0, 14, 22, -1, 4, p.teal),
            *rounded("Toe", 0, 6, 13, 11, 0, 5, p.steel),
            Box("Heel", (0, 2, -10.5), size=(9, 5, 3), paint=p.brass),
            Box("Step", (0, 5.25, 6), size=(8, 2, 4), paint=p.ribs),
        ]))
    return roots


# Held icon angles favour the identifying feature of each part.
MODELS = {
    HELMET: (helmet, -32, 16), HARNESS: (harness, 147, 22),
    GLOVES: (gloves, -29, 19), GREAVES: (greaves, -31, 12),
    SERVO: (servo, -31, 25), IMPELLER: (impeller, -24, 22),
}


def plume(vapour):
    """Four original 32-pixel frames. The white core contracts as the wake breaks up."""
    strip = np.zeros((32, 128, 4))
    x, y = px.grid(32, 32)
    for i in range(4):
        tile = strip[:, 32 * i:32 * (i + 1)]
        if vapour:
            r = np.minimum.reduce([
                (x - 12 + i) ** 2 + (y - 14) ** 2,
                (x - 21) ** 2 + (y - 10 - i) ** 2,
                (x - 19 - i) ** 2 + (y - 21 - i) ** 2,
            ])
            tile[r < (9 - i) ** 2] = (*FRAME(4), .45)
            tile[r < (7 - i) ** 2] = (*PEARL(1), .7)
            tile[(r < (5 - i) ** 2) & (y < 16)] = (*TEAL(3), .8)
        else:
            depth = y - 2 - i
            width = 7 - depth // 5 - i + ((y + 2 * i) % 5 == 2)
            u = abs(x - 15 - ((y + i) // 5) % 2)
            mask = (depth >= 0) & (depth < 28 - 4 * i)
            tile[mask & (u <= width + 2)] = (*TEAL(1), .32)
            tile[mask & (u <= width)] = (*TEAL(2), .96)
            tile[mask & (u <= width - 2)] = (*TEAL(3), 1)
            tile[mask & (u <= width - 4) & (depth < 14)] = (*PEARL(4), 1)
        assert np.any(tile[:, :, 3])
    return strip


def exhaust():
    """Each live bell gets a short jet and a puff every three ticks. Neither repeats on its own."""
    folder = b.CIRCUITRY / "Server/Particles/Infinite/Circuitry"
    jets = []
    for vapour in (False, True):
        key = EXHAUST + ("_Mist" if vapour else "_Jet")
        save_png(plume(vapour), b.CIRCUITRY / "Common/Particles/Textures/Infinite" / f"{key}.png")
        jets.append({"SpawnerId": key, "FixedRotation": True})
        data = spawner(
            key + ".png", .5 if vapour else 0, (.23, .32) if vapour else (.14, .18),
            (1, 1) if vapour else (2, 2), (0, 0),
            start={"Scale": {"X": span(.17, .21) if vapour else span(.30, .36)}, "Opacity": 1},
            animation={
                "0": {"FrameIndex": span(0, 0), "Opacity": .18 if vapour else 1},
                "24": {"FrameIndex": span(1, 1), "Opacity": .65 if vapour else 1},
                "52": {"FrameIndex": span(2, 2), "Opacity": .52 if vapour else .95},
                "78": {"FrameIndex": span(3, 3)},
                "100": {"Opacity": 0, "Scale": {"X": span(1.5, 2) if vapour else span(.5, .7)}},
            },
            attractor={"LinearImpulse": {"X": 0, "Y": -1.3 if vapour else -2.2, "Z": 0}},
            speed=(.12, .30) if vapour else (0, .09), collide=True,
        )
        spread = .055 if vapour else .02
        data["EmitOffset"] = {"X": span(-spread, spread), "Z": span(-spread, spread),
                              "Y": span(-.22, -.18) if vapour else span(-.12, -.09)}
        write_json(folder / "Spawners" / f"{key}.particlespawner", data)
    write_json(folder / f"{EXHAUST}.particlesystem", {"Spawners": jets, "CullDistance": 44})


def item(name, suffix):
    base = "Circuitry_" + name
    wearable = name in ARMOR
    data = {
        "TranslationProperties": {k: f"circuitry.items.{base}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": f"Icons/ItemsGenerated/{base}{suffix}.png",
        "IconProperties": {"Scale": .5 if wearable else .8, "Rotation": [22.5, 45, 22.5], "Translation": [0, -4]},
        "Model": f"Items/Infinite/Circuitry/{name}_Held.blockymodel",
        "Texture": f"Items/Infinite/Circuitry/{name}{suffix}_Held.png",
        "MaxStack": 1 if wearable else 100,
    }
    if suffix:
        data["Variant"] = True
    else:
        data["Categories"] = ["Infinite.Tools" if wearable else "Infinite.Materials"]
        data["Recipe"] = {
            "Input": [{"ItemId": "Circuitry_" + key, "Quantity": n} for key, n in RECIPES[name]],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    if wearable:
        slot, resistance, hide = ARMOR[name]
        data["PlayerAnimationsId"] = "Block"
        data["Tags"] = {"Type": ["Armor"]}
        data["Armor"] = {
            "ArmorSlot": slot, "BaseDamageResistance": 0, "CosmeticsToHide": hide,
            "DamageResistance": {kind: [{"Amount": resistance, "CalculationType": "Percent"}]
                                 for kind in ("Physical", "Projectile")},
        }
        data["Interactions"] = {
            "Primary": {"Interactions": [{"Type": "EquipItem"}]},
            "Secondary": {"RequireNewClick": True, "ClickQueuingTimeout": 0,
                          "Interactions": [{"Type": "CircuitryEquipment"}]},
        }
    else:
        data.update(PlayerAnimationsId="Item", Tags={"Type": ["Ingredient"]}, ItemSoundSetId="ISS_Items_Ingots",
                    DropOnDeath=True, ItemEntity={"ParticleSystemId": None})
    return data


def model_for(name, level):
    factory, _, _ = MODELS[name]
    seed = b._made[0]
    try:
        b._made[0] = 84720
        model = identify(Model(factory(Finish(level)), fmt="character"))
        model.pack(pad=2)
    finally:
        b._made[0] = seed
    return model


def build_powered_suit():
    common = b.CIRCUITRY / "Common"
    for name, (_, yaw, pitch) in MODELS.items():
        mesh = None
        for level, suffix in enumerate(gear.LEVELS if name in ARMOR else ("",)):
            key = "Circuitry_" + name + suffix
            data = item(name, suffix)
            model = model_for(name, level)
            b.write_report(key, model, gear.RAMPS)
            assert len(list(model._walk())) <= 143, key
            encoded = model.to_json()
            if name in ARMOR:
                # Only the actual skeleton sockets are attachment pieces, never their trim.
                for socket in encoded["nodes"]:
                    socket["shape"]["settings"]["isPiece"] = True
                    socket["shape"]["stretch"] = {"x": 1, "y": 1, "z": 1}
            if mesh is None:
                mesh = encoded
                b.write_small_json(common / data["Model"], mesh)
            else:
                assert encoded == mesh, key
            save_png(model.texture, common / data["Texture"])
            save_png(b.render_icon(model, yaw=yaw, pitch=pitch, margin=.045), common / data["Icon"])
            write_json(b.CIRCUITRY / f"Server/Item/Items/Infinite/{key}.json", data)
    exhaust()


if __name__ == "__main__":
    build_powered_suit()
