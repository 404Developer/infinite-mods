"""Original workshop devices for harvesting, tending and planting blocks."""

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat
from infinite_art.pixel import AMBER, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL
from oil_processing import lamp, rounded
from steam_devices import BREAKER, CYCLE, REST, device, identify, item, unfold

CUTTER = "Tree_Cutter"
PLACER = "Block_Placer"
GROWER = "Fertilizer"


@b.painter
def instrument(face, w, h, seed, live, plant):
    """A seedling or three bars in the little recessed instrument window."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 1, 2, 4, 3)
    ramp = EMERALD if plant else TEAL
    if plant:
        for u, v in ((3, 3), (4, 3), (4, 4), (5, 4), (5, 5), (5, 6), (6, 3), (7, 3), (7, 2), (8, 2)):
            px.put(img, ramp, 2 + live, u, v)
        px.rect(img, AMBER, 2, 3, 7, 7, 7)
    else:
        for u, height in ((2, 3), (5, 5), (8, 2)):
            px.rect(img, ramp, 2 + live, u, 8 - height, u + 1, 7)
            px.rect(img, PEARL, 3, u, 8 - height, u + 1, 8 - height)
    return img


def bed(live):
    """A channel-section bed shared by the rear motor and sliding front carriage."""
    dark, teal, white = b.metal(FRAME), b.metal(DEEP_TEAL), b.enamel()
    parts = [
        *rounded("Foot", 0, 0, 30, 94, 0, 3, dark, (5, 3, 2, 1, 1)),
        *rounded("Waist", 0, 0, 27, 91, 3, 9, white, (3, 2, 1)),
        *rounded("Rim", 0, 0, 30, 94, 9, 11, teal, (5, 3, 2, 1, 1)),
        Box("Duct", (0, 6, 45.5), size=(18, 5, 2), paint=b.vent_panel()),
    ]
    for sx, sz in b.CORNERS:
        parts.append(Box("FootCap", (sx * 12, 6, sz * 40.72), size=(5, 6.2, 6), paint=b.amber_cap()))
    for s in (-1, 1):
        parts += [
            Box("Stripe", (s * 13.61, 6, 0), size=(1, 4, 73), paint=dark),
            Box("Inlet", (s * 14.25, 6, -16), size=(1, 3, 19), paint=b.vent_panel()),
            lamp("Cell", (s * 14.25, 6, 27), (1, 2, 11), live),
        ]
    return Node("Cabinet", children=parts)


def gearbox(live):
    """Low enamel motor and port covers spanning the guides at the back."""
    white, teal, dark = b.enamel(), b.metal(DEEP_TEAL), b.metal(FRAME)
    parts = [
        *rounded("Motor", 0, -28, 26, 34, 11, 25, white, (5, 3, 2, 1, 1)),
        *rounded("Trim", 0, -28, 28, 35, 25, 28, dark, (5, 3, 2, 1, 1)),
        *rounded("Lid", 0, -28, 23, 31, 28, 30, teal, (3, 2, 1)),
        Box("Switch", (0, 30.5, -29), size=(14, 1, 16), paint=dark),
        lamp("LightMotor", (0, 31.5, -29), (10, 1, 12), live),
        Box("Return", (0, 18, -45.5), size=(14, 9, 1), paint=b.vent_panel()),
        Box("Ram", (0, 21, -3), size=(12, 11, 18), paint=teal),
        Box("Socket", (0, 21, 5), size=(14, 13, 4), paint=dark),
    ]
    for s in (-1, 1):
        parts += [
            Box("Grille", (s * 13.5, 18, -32), size=(1, 10, 12), paint=b.vent_panel()),
            Box("Control", (s * 13.5, 18, -19), size=(1, 10, 12), paint={**dark, "left": instrument(live, False), "right": instrument(live, False)}),
        ]
    for z in (-9, -2):
        parts.append(Box("Band", (0, 21, z), size=(13, 12, 3), paint=b.metal(COPPER, 3)))
    return Node("Drive", children=parts)


def breaker_roll():
    """A blunt six-lobed harvester. The hub, treads and end weights turn as one."""
    dark, white, amber = b.metal(FRAME), b.metal(PEARL, 2), b.metal(AMBER, 2)
    hub = [
        Box("Seat", REST, size=(11, 11, 5), paint=dark),
        Box("Chuck", (0, 0, 3), size=(8, 8, 3), paint=amber),
        Box("Face", (0, 0, 5), size=(5, 5, 2), paint=b.metal(DEEP_TEAL)),
    ]
    for i in range(6):
        hub.append(Node("Finger", rot=quat("z", 60 * i), children=[
            Box("Arm", (0, 6.5, 0), size=(4, 5, 4), paint=white),
            Box("Heel", (0, 8, 2), size=(6, 4, 4), paint=amber),
            Box("Grip", (.5, 8, 4.5), size=(4, 3, 2), paint=dark),
        ]))
    return Node("Rotor", (0, .52, 11), children=hub)


def breaker(live=False):
    white, teal, dark = b.metal(PEARL, 2), b.metal(DEEP_TEAL), b.metal(FRAME)
    rails, slide = [], [
        Box("Pushrod", (0, 0, -13), size=(8, 8, 25), paint=white),
        Box("Vice", (0, 0, 0), size=(18, 14, 8), paint=dark),
        Box("Buffer", (0, 0, 5), size=(13, 12, 5), paint=teal),
        Box("DriveShaft", (0, 0, 8), size=(7, 7, 3), paint=white),
        *rounded("Hood", 0, 0, 23, 12, 7, 10, white, (3, 2, 1)),
        lamp("LightCarriage", (0, 10.5, 0), (13, 1, 5), live),
        breaker_roll(),
    ]
    for s in (-1, 1):
        rails.extend([
            Box("SlideRail", (s * 11.24, 12.5, 14), size=(5, 3, 55), paint=dark),
            Box("Polish", (s * 11, 14.5, 14), size=(3, 1, 52), paint=white),
            Box("Stop", (s * 12.7, 13.5, 41.75), size=(6, 5, 5), paint=b.amber_cap()),
        ])
        slide.extend([
            Box("Guide", (s * 10.83, -2, 0), size=(5, 12, 9), paint=teal),
            Box("Catch", (s * 11, .5, 0), size=(6, 6, 6), paint=b.amber_cap()),
            Box("Collar", (s * 11, -4.6, 0), size=(7, 4, 11), paint=white),
        ])
    return identify(Model([bed(live), Node("Rails", children=rails), gearbox(live),
                           Node("Slide", (0, 21, 26), children=slide)]))


def breaker_start(model):
    moves = {
        "Rails": [(3, 34, (0, -5.71, 0), REST)],
        "Drive": [(4, 43, (0, -10.22, 0), REST)],
        "Slide": [(18, 46, (0, -10.19, -16), (0, 0, -16)),
                  (48, 74, (0, 0, -16), (0, 0, 3.8)),
                  (78, 91, (0, 0, 3.8), (0, 0, -4.4), "in"),
                  (92, 112, (0, 0, -4.4), REST)],
    }
    return unfold(model, moves, {"Rails": 3, "Drive": 5, "Slide": 18}, "z",
                  [(0, 0), (46, 0), (56, 28), (65, 111), (73, 208), (83, 298), (94, 343), (108, 360)])


def breaker_run(model):
    return anim.machine({}, {"Rotor": ("z", 2)}, frames=CYCLE, strokes={"Slide": ((0, 0, 4.5), 2, 0)})


def cutter(live=False):
    """A low fluted drum under an overhanging green canopy, with a leaf on the fascia."""
    white, teal, dark = b.enamel(), b.metal(DEEP_TEAL), b.metal(FRAME, 1)
    green, amber = b.metal(EMERALD, 1), b.metal(AMBER, 2)
    parts = [
        *rounded("Skid", 0, -7, 30, 17, 0, 3, dark, (4, 2, 1, 1)),
        *rounded("Motor", 0, -8, 26, 14, 3, 21, white, (4, 2, 1, 1)),
        *rounded("Guard", 0, -.82, 30, 28, 19, 22, teal, (5, 3, 2, 1, 1)),
        *rounded("Top", 0, -1, 28, 26, 22, 26, green, (6, 4, 3, 2, 1, 1)),
        *rounded("Crown", 0, -5, 20, 16, 26, 29, b.metal(PEARL, 2), (4, 2, 1, 1)),
        Box("Recess", (0, 29.5, -5), size=(13, 1, 11), paint=dark),
        lamp("Cell", (0, 30.5, -5), (9, 1, 7), live),
        Box("Grille", (0, 12, -15), size=(16, 11, 1), paint=b.vent_panel()),
        Box("Leaf", (0, 23, 13), size=(12, 10, 2), paint={**dark, "front": instrument(live, True)}),
    ]
    for s in (-1, 1):
        parts.extend([
            Box("Arm", (12 * s, 10, 4), size=(5, 18, 14), paint=dark),
            Box("Palm", (12 * s, 11, 7), size=(6, 14, 12), paint=b.metal(PEARL, 2)),
            Box("Bolt", (15 * s, 10, 7), size=(2, 8, 8), paint=b.amber_cap()),
            Box("Jaw", (12.25 * s, 3.12, 8), size=(6, 6, 14), paint=teal),
            Box("Vent", (13 * s, 12, -7), size=(1, 11, 9), paint=b.vent_panel()),
            Box("Brow", (9.5 * s, 22.35, 9), size=(4, 6, 7), paint=b.amber_cap()),
        ])
    drum = [Box("Axle", REST, size=(19, 7, 7), paint=b.metal(FRAME, 2))]
    for i in range(6):
        # Three short, staggered rows feed the trunk inwards.
        group = [Box("Flute", (0, 5, 0), size=(17, 4, 3), paint=amber)]
        for x in (-5.75, 0, 5.75):
            group.append(Box("FluteTip", (x, 7.1, .7 if x == 0 else -.7),
                             size=(5, 2, 2), paint=b.metal(PEARL, 2)))
        drum.append(Node("Row", rot=quat("x", 60 * i), children=group))
    parts.append(Node("Roller", (0, 10, 7.5), children=drum))
    return identify(Model(parts))


def cutter_run(model):
    return anim.machine({}, {"Roller": ("x", -3)}, frames=CYCLE)


@b.painter
def target(face, w, h, seed, live):
    """Square locating marks on the face that seats a new block."""
    x, y = px.grid(w, h)
    d = np.maximum(np.abs(x - 6.5), np.abs(y - 6.5))
    img = px.image(DEEP_TEAL, np.where(d < 5, 0, 2 + px.tiles(x, y, seed)))
    img[(d == 4.5) & ((x < 5) | (x > 8)) & ((y < 5) | (y > 8)), :3] = PEARL(3)
    img[d < 3, :3] = TEAL(2 + live)
    img[d < 2, :3] = EMERALD(1 + live)
    return img


def placer(live=False):
    """A rack of guide fingers slides a square pressure pad along two plungers."""
    white, teal, dark = b.metal(PEARL, 2), b.metal(DEEP_TEAL), b.metal(FRAME)
    parts = [
        *rounded("Skid", 0, -1, 30, 29, 0, 4, dark, (4, 2, 1, 1)),
        *rounded("Ledge", 0, -1, 28, 28, 4, 6, teal, (3, 2, 1)),
        *rounded("Case", 0, -6, 27, 17, 6, 25, b.enamel(), (4, 2, 1, 1)),
        Box("Outlet", (0, 15, 2.5), size=(20, 17, 2), paint=dark),
        Box("Display", (0, 15, -15), size=(12, 10, 1), paint={**dark, "back": instrument(live, False)}),
        *rounded("Lintel", 0, -2, 29, 26, 25, 27, teal, (4, 2, 1, 1)),
        *sh.slab("Hopper", sh.square_ring(23, 15, (4, 2, 1, 1)), 27, 31, white, centre=(0, -2)),
        Box("Slot", (0, 27.5, -2), size=(15, 1, 15), paint=b.metal(FRAME, 0)),
        Box("Chute", (0, 29, -2), size=(11, 2, 11), paint=b.metal(TEAL, 2)),
    ]
    for s in (-1, 1):
        parts.extend([
            Box("Corner", (12 * s, 15.5, 5), size=(5, 19, 10), paint=dark),
            Box("Trim", (12 * s, 16, 9), size=(6, 13, 5), paint=white),
            Box("Vent", (13.5 * s, 15, -6), size=(1, 12, 8), paint=b.vent_panel()),
            Box("Clasp", (12 * s, 16, 12), size=(4, 7, 2), paint=b.amber_cap()),
            Box("Catch", (9.5 * s, 31, -2), size=(5, 2, 8), paint=b.amber_cap()),
            lamp("Cell", (12 * s, 22, 12), (3, 2, 2), live),
        ])
    plate = [
        Box("Pins", (0, 0, -5), size=(9, 10, 10), paint=teal),
        Box("Back", (0, 0, 0), size=(17, 17, 3), paint=dark),
        Box("Pad", (0, 0, 2), size=(14, 14, 2), paint={**teal, "front": target(live)},
            shading="fullbright" if live else "standard"),
    ]
    for s in (-1, 1):
        plate.append(Box("Piston", (6 * s, 0, -6), size=(3, 6, 10), paint=b.metal(COPPER)))
    parts.append(Node("Push", (0, 15.5, 7), children=plate))
    return identify(Model(parts))


def placer_run(model):
    return anim.machine({}, frames=CYCLE, moves={
        "Push": [(0, REST), (14, REST), (25, (0, 0, 6)), (32, (0, 0, 6)), (55, REST),
                 (74, REST), (85, (0, 0, 6)), (92, (0, 0, 6)), (115, REST)],
        "Chute": [(0, REST), (9, (0, -2.13, 0)), (34, (0, -2.13, 0)), (58, REST),
                  (69, (0, -2.13, 0)), (94, (0, -2.13, 0)), (118, REST)],
    })


@b.painter
def droplets(face, w, h, seed, live):
    """Blue coolant marks alternating with light glints in the skirt."""
    x, y = px.grid(w, h)
    img = px.image(DEEP_TEAL, 1 + px.tiles(x, y, seed, 3, 2))
    ink = (x + y * 2) % 7
    img[ink < 3, :3] = TEAL(1 + live)
    img[ink == 0, :3] = TEAL(2 + live)
    return img


def fertilizer(live=False):
    """A raised nutrient hopper over a spinning four-way watering head."""
    dark, teal, copper = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.metal(COPPER, 3)
    parts = [
        *rounded("Foot", 0, 0, 30, 30, 0, 3, dark, (6, 4, 3, 2, 1, 1)),
        *rounded("Reservoir", 0, 0, 27, 27, 3, 8, droplets(live), (6, 4, 3, 2, 1, 1)),
        *rounded("Seal", 0, 0, 29, 29, 8, 10, teal, (7, 4, 3, 2, 2, 1, 1)),
        Box("Feed", (0, 14, 0), size=(7, 8, 7), paint=b.metal(FRAME)),
        *rounded("Throat", 0, 0, 17, 17, 18, 21, copper, (5, 3, 2, 1, 1)),
        *rounded("Basin", 0, 0, 24, 24, 21, 25, b.enamel(), (5, 3, 2, 1, 1)),
        *rounded("Bowl", 0, 0, 28, 28, 25, 27, b.metal(PEARL, 2), (7, 5, 3, 2, 2, 1, 1)),
        *sh.slab("Lip", sh.ring(28, 22), 27, 29, teal),
        *sh.slab("Granules", sh.disc(22), 27, 28, b.metal(EMERALD, 1 + live)),
        Box("Sprout", (0, 23, 12.5), size=(12, 10, 2), paint={**dark, "front": instrument(live, True)}),
    ]
    for x, z in b.CORNERS:
        parts.extend([
            Box("Guard", (10 * x, 5.5, 10 * z), size=(4, 5, 4), paint=b.amber_cap()),
            Box("Nutrient", (4 * x, 29, 4 * z), size=(6, 2, 6), paint=b.metal(EMERALD, 2 + live)),
        ])
    parts.append(lamp("Heart", (0, 30, 0), (7, 4, 7), live))
    spinner = [Box("Hub", REST, size=(10, 5, 10), paint=teal)]
    for side, angle in b.SIDE_TAGS:
        spinner.append(Node(side, rot=quat("y", angle), children=[
            Box("Channel", (0, 0, 8), size=(4, 3, 7), paint=copper),
            Box("Jet", (0, 0, 12), size=(6, 5, 4), paint=b.metal(PEARL, 2)),
            Box("Nozzle", (0, 0, 14.5), size=(4, 3, 1), paint=dark),
            Box("Water", (0, 0, 15.42), size=(2, 2, 1), paint=b.metal(TEAL, 2 + live)),
        ]))
    parts.append(Node("Distributor", (0, 14, 0), children=spinner))
    return identify(Model(parts))


def fertilizer_run(model):
    return anim.machine({}, {"Distributor": ("y", 1)}, frames=CYCLE,
                        strokes={"Heart": ((0, 1.2, 0), 2, .25)})


def build_field_devices():
    frame = ("Circuitry_Machine_Frame", 1)
    piston = ("Circuitry_Piston", 1)
    silicon = ("Circuitry_Silicon", 1)
    copper = ("Ingredient_Bar_Copper", 3)
    breaker_body = device(BREAKER, breaker, breaker_run, breaker_start)
    item(BREAKER, breaker_body, {"CircuitryFieldMachine": {"Kind": "BREAKER"}},
         [frame, ("Circuitry_Pulverizer", 1), ("Circuitry_Piston", 2), ("Circuitry_Ingot_Steel", 3)],
         ["Energy", "ItemPort"], yaw=-48)

    # Selection follows the recessed shoulders and includes the complete working stroke.
    mill = device(CUTTER, cutter, cutter_run)
    cutter_boxes = [
        ((-15, 0, -15.5), (15, 19, 1)), ((-15.25, 0, 1), (15.25, 19, 15.82)),
        ((-16, 6, 3), (16, 14, 11)), ((-15, 19, -15), (15, 26, 14)),
        ((-10, 26, -13), (10, 29, 3)), ((-6.5, 29, -10.5), (6.5, 31, .5)),
        ((-6, 26, 12), (6, 28, 14)),
    ]
    item(CUTTER, mill, {"CircuitryFieldMachine": {"Kind": "CUTTER"}},
         [frame, piston, ("Ingredient_Bar_Iron", 3), ("Circuitry_Ingot_Electrum", 2)],
         ["Energy", "ItemPort"], boxes=cutter_boxes)

    shuttle = device(PLACER, placer, placer_run)
    placer_boxes = [
        ((-15, 0, -15.5), (15, 6, 13.5)), ((-15, 6, -15.5), (15, 25, 13)),
        ((-8.5, 7, 13), (8.5, 24, 14.5)), ((-7, 8.5, 14.5), (7, 22.5, 16)),
        ((-14.5, 25, -15), (14.5, 27, 11)),
        ((-12, 27, -13.5), (12, 32, 9.5)),
    ]
    item(PLACER, shuttle, {"CircuitryFieldMachine": {"Kind": "PLACER"}},
         [frame, piston, silicon, copper], ["Energy", "ItemPort"], boxes=placer_boxes)

    rotor = device(GROWER, fertilizer, fertilizer_run)
    spray_boxes = [
        ((-15, 0, -15), (15, 10, 15)), ((-16, 10, -16), (16, 18, 16)),
        ((-8.5, 18, -8.5), (8.5, 21, 8.5)), ((-12, 21, -12), (12, 25, 12)),
        ((-6, 18, 11.5), (6, 28, 13.5)), ((-14, 25, -14), (14, 29, 14)),
        ((-7, 29, -7), (7, 30, 7)), ((-3.5, 30, -3.5), (3.5, 32, 3.5)),
    ]
    item(GROWER, rotor, {"CircuitryFieldMachine": {"Kind": "FERTILIZER"}},
         [frame, ("Circuitry_Fluid_Pipe", 2), silicon, copper],
         ["Energy", "ItemPort", "FluidPort"], boxes=spray_boxes)


if __name__ == "__main__":
    build_field_devices()
