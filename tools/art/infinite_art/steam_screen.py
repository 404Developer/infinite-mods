"""A side view of the steam chests and the six-spoke turbine, with live instruments beneath."""

import math

import numpy as np

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .fuel_generator_screen import picture
from .instrument_screen import FRAMES, PAGES, WORDS, hub, level_cell, levels, power, tank, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, ink, paste, relief, save, well
from .solar_screen import glass, lamp, plate

ID = "Circuitry_Steam_Turbine"
TUBES = (("Steam", 42, AMBER, "#ffcf79"), ("Water", 99, DEEP_TEAL, "#89e2dd"))
DIALS = (("Speed", "speed"), ("Efficiency", "efficiency"), ("Chain", "chain"), ("Transfer", "limit"))
LOAD_STEPS = 20


def flywheel(frame):
    """One spoke pitch per loop. The six weights pass through the same seats at the seam."""
    wheel = hub(58, FRAME)
    live = frame != 0
    angle = math.tau * (frame-1 if live else 0) / (6 * FRAMES)
    x, y = px.grid(58, 58)
    dx, dy = x-28.5, y-28.5
    r = np.hypot(dx, dy)
    phi = (np.arctan2(dy, dx) - angle) % (math.tau/6)
    paste(wheel, hub(56, DEEP_TEAL, 3), 1, 1)
    paste(wheel, hub(46, FRAME, 0), 6, 6)
    scoop = (r < 22) & (phi > .1) & (phi < .18 + .027*r)
    paste(wheel, relief(scoop, DEEP_TEAL, 3 if live else 1, light=4, dark=1), 0, 0)
    edge = np.minimum(phi, math.tau/6 - phi) * r
    spoke = (edge < 2.1) & (r < 25)
    paste(wheel, relief(spoke, PEARL, 2, light=4, dark=0), 0, 0)
    weight = (edge < 3.1) & (r > 20) & (r < 27)
    paste(wheel, relief(weight, AMBER, 2, light=4, dark=0, rim=(FRAME, 0)), 0, 0)
    ink(wheel, (r > 24) & (r < 25.4) & (edge > 5), (DEEP_TEAL, 4 if live else 2))
    paste(wheel, hub(21, AMBER), 19, 19)
    paste(wheel, hub(15), 22, 22)
    paste(wheel, hub(9, EMERALD if live else FRAME), 25, 25)
    px.rivet(wheel, 27, 27, PEARL)
    return wheel


def chest(frame):
    """A dark glass pressure column, twin clamping rods and a pearl intake collar."""
    img = clear(50, 58)
    paste(img, plate(44, 22, DEEP_TEAL, 2, 4), 3, 36)
    paste(img, plate(42, 34, PEARL, 3, 5), 4, 14)
    paste(img, plate(26, 18, DEEP_TEAL, 2, 3), 12, 2)
    paste(img, plate(38, 9, PEARL, 3, 3), 6, 0)
    paste(img, plate(50, 8, cut=2), 0, 10)
    for x in (5, 37):
        paste(img, plate(8, 33, AMBER), x, 15)
        for y in (16, 36):
            paste(img, plate(10, 8, DEEP_TEAL), x-1, y)
            px.rivet(img, x+3, y+3, PEARL)
    paste(img, glass(20, 26), 15, 19)
    for i in range(8):
        phase = (frame//2 + i) % 8
        tone = max(1, 4 - phase) if frame else 2
        px.rect(img, EMERALD if frame else FRAME, tone, 19, 23+i*2, 30, 23+i*2)
    paste(img, plate(48, 8, cut=2), 1, 46)
    for x in range(7, 44, 5):
        px.rect(img, FRAME, 0, x, 48, x+1, 51)
    return img


def header(frame):
    img = clear(248, 74)
    paste(img, plate(246, 14, cut=4), 1, 61)
    paste(img, plate(230, 11, PEARL, 3, 3), 9, 56)
    paste(img, plate(204, 10, AMBER, 1, 3), 22, 6)
    paste(img, plate(142, 6, AMBER), 53, 15)
    for x in (66, 173):
        paste(img, plate(9, 19, cut=2), x, 4)
        px.rivet(img, x+3, 8, PEARL)
        px.rivet(img, x+3, 16, PEARL)
    paste(img, plate(60, 12, DEEP_TEAL, 2, 4), 94, 0)
    paste(img, lamp(32, 7, EMERALD if frame else FRAME), 108, 2)
    for x in (100, 145):
        px.rivet(img, x, 4, PEARL)
    # One continuous steam bridge hangs above the rotor. Horizontal pipes meet the chests.
    for x in (52, 137):
        paste(img, plate(59, 32, cut=5), x, 26)
        for y in (29, 45):
            paste(img, plate(58, 9, DEEP_TEAL, 2), x+1, y)
            for i in range(10):
                phase = (i + frame * (1 if x == 52 else -1)) % 8
                px.rect(img, AMBER if frame else FRAME, max(0, 3-phase) if frame else 1,
                        x+5*i+4, y+3, x+5*i+7, y+5)
    side = chest(frame)
    paste(img, side, 12, 8)
    paste(img, side[:, ::-1], 186, 8)
    paste(img, plate(70, 61, PEARL, 3, 12), 89, 13)
    paste(img, plate(80, 12, DEEP_TEAL, 2, 3), 84, 63)
    paste(img, flywheel(frame), 95, 15)
    for x in (11, 67, 159, 215):
        paste(img, well(22, 5, FRAME, 0, (FRAME, 0), (PEARL, 4)), x, 63)
        for i in range(4):
            px.rect(img, FRAME, 3, x+2+5*i, 64, x+4+5*i, 65)
    return img


def panel(img):
    paste(img, glass(122, 68), 34, 55)
    px.rect(img, DEEP_TEAL, 1, 94, 60, 94, 117)
    for _, x, _, _ in TUBES:
        tank(img, x, 92, 45, 2)


def cabinet():
    case = machine.front(None, panel)
    img = clear(300, 248)
    paste(img, case[:191], 0, 0)
    paste(img, plate(288, 55, cut=5), 6, 186)
    paste(img, glass(262, 32), 19, 189)
    for x in (85, 149, 213):
        paste(img, plate(3, 26, cut=0), x, 192)
        px.rivet(img, x, 195, FRAME)
        px.rivet(img, x, 213, FRAME)
    paste(img, plate(300, 13, cut=3), 0, 235)
    paste(img, glass(262, 18), 19, 221)
    for x in (12, 285):
        for y in (196, 211, 227):
            px.screw(img, x, y, FRAME)
    # The bright index marks the efficient operating band, at seven tenths of full speed.
    paste(img, well(86, 11, FRAME, 0, (FRAME, 0), (FRAME, 3)), 24, 224)
    for i in range(LOAD_STEPS):
        px.rect(img, DEEP_TEAL, 1, 27+i*4, 227, 29+i*4, 231)
    for y in (224, 233):
        px.rect(img, AMBER, 3, 79, y, 85, y+1)
    return img


def controls():
    yield from power(generator=True)
    for field, x, _, colour in TUBES:
        yield label(field + "Label", x-4, 58, 53, 10, 14, colour, text=WORDS + "turbine." + field.lower())
        yield from levels(ID, field, x, 92, 45, 2)
        yield label(field + "Amount", x-5, 97, 55, 10, 13, "#e6e8ea")
        yield label(field + "Rate", x-5, 107, 55, 11, 14, colour)
    for i, (field, key) in enumerate(DIALS):
        x = 24 + 64*i
        yield label(field + "Label", x, 192, 59, 11, 14, "#b7bcc2", text=WORDS + "turbine." + key)
        yield label(field, x, 203, 59, 14, 18, "#8aeea8" if i % 2 == 0 else "#ffcf79")
    for i in range(LOAD_STEPS):
        yield picture(f"Load{i+1}", ID + "/Load", 27 + 4*i, 227, 3, 5)
    for field, x, _, _ in TUBES:
        yield f"$M.@Collect #Collect{field} {{ @Left = {2*(x-5)}; @Top = 116; @Width = 110; @Height = 120; }}"
    yield "$M.@NameplateButton #Pressure { @Left = 450; @Top = 446; TooltipText: %circuitry.customUI.turbine.pressureTip; }"
    yield "$M.@NameplateButton #WaterPolicy { @Left = 340; @Top = 446; TooltipText: %circuitry.customUI.turbine.waterTip; }"
    yield label("Ports", 112, 224, 54, 12, 14, "#a9d8d8", text=WORDS + "turbine.ports")


def save_all(pages):
    folder = pages / ID
    for field, _, ramp, _ in TUBES:
        save(level_cell(45, 1, ramp), folder / (field + "@2x.png"))
    save(level_cell(3, 5, EMERALD), folder / "Load@2x.png")
    write_page(pages, ID, "turbine", header, cabinet(), controls())


if __name__ == "__main__":
    save_all(PAGES)
