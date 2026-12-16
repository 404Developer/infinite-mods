"""Crystal plant controls, removable ring stack, and the paired jaws of the cell reclaimer."""

import math

from . import pixel as px
from .advanced_screen import (LILAC, WHITE, key, meter, page, prism, progress, sockets, spark)
from .bank_screen import label
from .fuel_generator_screen import picture
from .instrument_screen import hub
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from .screen import paste, save, well
from .service_screen import AQUA, GOLD, GREEN, base, caption, chase, cycle, painted
from .solar_screen import glass, lamp, plate

PLANT = "Circuitry_Crystal_Reactor"
RECLAIMER = "Circuitry_Cell_Reclaimer"


def tower(frame):
    """The rear two satellites pass behind the prism. The front two clear its floating seat."""
    img = base()
    angle = cycle(frame)
    for x in (13, 157):
        paste(img, plate(34, 15, PEARL, 3, 4), x, 26)
        paste(img, plate(19, 12, DEEP_TEAL, 1, 2), x+7, 19)
        for y in (17, 21, 25):
            paste(img, plate(24, 5, AMBER), x+5, y)
        for i in range(5):
            px.rect(img, FRAME, 1, x+5+5*i, 32, x+7+5*i, 37)
    paste(img, plate(126, 33, FRAME, cut=5), 39, 8)
    paste(img, glass(90, 36), 57, 5)
    for x in (42, 139):
        paste(img, plate(23, 39, PEARL, 3, 6), x, 4)
        paste(img, plate(13, 31, DEEP_TEAL, cut=3), x+5, 8)
        for i in range(4):
            paste(img, plate(25, 4, AMBER), x-1, 12+i*6)
            paste(img, lamp(11, 4, EMERALD if frame else FRAME), x+6, 12+i*6)
    for y in (2, 35):
        paste(img, plate(100, 8, PEARL, 3, 3), 52, y)
        paste(img, plate(57, 10, DEEP_TEAL, 2, 3), 73, y-2)
        paste(img, lamp(35, 5, VIOLET if frame else FRAME), 84, y+1)
        for x in (64, 138):
            px.rivet(img, x, y+3, FRAME)
    for foreground in (False, True):
        for n in range(4):
            orbit = angle+n*math.pi/2
            if (math.sin(orbit) >= 0) != foreground:
                continue
            x = 102 + round(30 * math.cos(orbit))
            y = 22 + round(8 * math.sin(orbit))
            prism(img, x, y, 3, 5, orbit, EMERALD if frame else DEEP_TEAL, frame)
        if not foreground:
            prism(img, 102, 22+round(2*math.sin(angle)), 10, 15, angle, VIOLET, frame)
    if frame:
        spark(img, 98+round(4*math.sin(angle)), 16+round(4*math.cos(angle)), EMERALD)
    chase(img, frame, frame)
    return painted(img)


def jaws(frame):
    img = base()
    angle = cycle(frame)
    travel = round(7-7*math.cos(angle))
    paste(img, plate(168, 31, PEARL, 3, 6), 18, 9)
    paste(img, glass(146, 28), 29, 12)
    paste(img, plate(43, 41, FRAME, cut=6), 80, 1)
    paste(img, glass(35, 37), 84, 3)
    for y in (2, 35):
        paste(img, plate(46, 6, PEARL), 79, y)
        paste(img, lamp(23, 5, EMERALD if frame else FRAME), 90, y)
    prism(img, 102, 21, 7, 12, angle, VIOLET, frame)
    for side in (-1, 1):
        for y in (15, 26):
            paste(img, plate(51, 6, AMBER), 102 + side*38-26, y)
        x = 102 + side*(39-travel)
        paste(img, plate(25, 37, DEEP_TEAL, cut=4), x-12, 4)
        paste(img, plate(19, 29, PEARL, 3, 2), x-9, 8)
        for y in (9, 19, 29):
            paste(img, plate(22, 6, AMBER), x-11, y)
            paste(img, plate(8, 4, PEARL), x-15*side-4, y+1)
        paste(img, plate(6, 28, AMBER), x-11*side-3, 8)
        paste(img, hub(15, FRAME), x-7, 14)
        paste(img, hub(9, EMERALD if frame else FRAME), x-4, 17)
        px.rivet(img, x+round(3*math.cos(angle)), 21+round(3*math.sin(angle)), PEARL)
        paste(img, plate(20, 37, DEEP_TEAL, cut=4), 92+side*71, 5)
        for y in (10, 18, 26, 34):
            paste(img, plate(23, 5, PEARL), 90+side*71, y)
        if travel > 10:
            spark(img, 102 + side*6, 21+round(8*side*math.cos(2*angle)), EMERALD)
    chase(img, frame, frame, AMBER)
    return painted(img)


def reactor_controls(body, folder):
    yield from sockets(body, ("Fuel", "Spent", "Repair"), 80,
                       ("prism.fuel", "prism.spent", "prism.rod"), (LILAC, GOLD, AQUA))
    for i, (name, colour, tint) in enumerate((("Water", DEEP_TEAL, AQUA), ("Steam", AMBER, GOLD))):
        x = 9+i*141
        paste(body, glass(141, 44), x, 136)
        yield caption(name+"Label", "prism."+name.lower(), x+6, 139, 69, tint)
        yield label(name+"Rate", x+76, 139, 59, 12, 14, WHITE)
        yield from meter(body, folder, name, x+11, 154, 10, colour)
        yield label(name+"Amount", x+5, 163, 131, 12, 14, WHITE)
    paste(body, glass(76, 21), 9, 180)
    yield caption("Rods", "prism.rods", 13, 184, 68, GOLD)
    for i in range(4):
        yield key(folder, "Power"+str(25*(i+1)), 86+i*51, 181, 51, marked=True)
    for i, (name, tint) in enumerate((("Run", DEEP_TEAL), ("Stop", AMBER), ("Reset", DEEP_TEAL), ("Service", DEEP_TEAL))):
        text = {"Run": "panel.run", "Stop": "panel.stop", "Service": "prism.service"}.get(name, "")
        yield key(folder, name, 10+i*70, 202, 70, text, i < 2, tint)

    # Heat has its own scale. A pair of gold notches straddles the alarm point.
    for i, name in enumerate(("Heat", "Strain", "Layers")):
        y = (138, 161, 174)[i]
        yield caption(name+"Label", "prism."+name.lower(), 312, y, 47, AQUA)
        yield label(name, 361, y, 59, 12, 16, GOLD if i < 2 else WHITE)
    yield from meter(body, folder, "Thermal", 317, 152, 5, AMBER, 20)
    for y in (150, 157):
        px.rect(body, AMBER, 4, 385, y, 388, y+1)
    px.rect(body, DEEP_TEAL, 1, 314, 187, 419, 187)
    yield label("Rated", 312, 188, 109, 12, 14, GREEN)
    yield from meter(body, folder, "Life", 319, 202, 8, EMERALD)
    yield label("Remaining", 311, 212, 111, 13, 14, LILAC)


def reclaim_controls(body, folder):
    for i, name in enumerate(("Strip", "Recharge", "Resonate", "Phase")):
        yield key(folder, name, 10+i*70, 82, 70, "reclaim."+name.lower(), True)
    yield from sockets(body, ("Input", "Additive", "Output"), 103, ("", "", ""), (AQUA, LILAC, GREEN))
    paste(body, glass(282, 18), 9, 159)
    yield caption("ModeHint", "reclaim.hint", 14, 162, 272, GOLD)
    yield from progress(body, folder, 178)
    paste(body, glass(282, 21), 9, 201)
    yield caption("Automation", "reclaim.auto", 14, 205, 272, WHITE)
    for i, (name, text) in enumerate((("Cost", "panel.cost"), ("Time", "panel.time"), ("Batch", "panel.batch"))):
        y = 138+i*26
        yield caption(name+"Label", text, 312, y, 109, AQUA)
        yield label(name, 312, y+12, 109, 14, 16, WHITE)
    yield caption("YieldLabel", "reclaim.yield", 312, 216, 58, AQUA)
    save(lamp(14, 6, EMERALD), folder / "Yield@2x.png")
    for i in range(3):
        x = 373+16*i
        paste(body, lamp(14, 6, FRAME), x, 219)
        yield picture("Yield"+str(i+1), folder.name+"/Yield", x, 219, 14, 6)


def build_plant_screens():
    page(PLANT, "prism", tower, reactor_controls, export=True)
    page(RECLAIMER, "reclaim", jaws, reclaim_controls)


if __name__ == "__main__":
    build_plant_screens()
