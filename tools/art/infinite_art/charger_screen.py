"""The charging pad's copper collector carries a pulse around a suspended cell."""

import math

from . import pixel as px
from .bank_screen import label
from .fuel_generator_screen import picture
from .instrument_screen import PAGES, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, paste, save, well
from .service_screen import (AQUA, GOLD, GREEN, base, cabinet, caption, chase, cycle,
                             essentials, meter, painted, slot, slots_at)
from .solar_screen import glass, lamp, plate

NAME = "Circuitry_Charge_Station"
EXTRA = 18


def arc(img, turn, start, active):
    """Front and rear halves pass on opposite sides of the cell."""
    for i in range(start, start+32):
        a = i*math.tau/64
        dx, dy = round(35*math.cos(a)), round(9*math.sin(a))
        x, y = 102+dx, 27+dy
        tone = (4, 3, 2, 1, 1, 0, 2, 3)[(i-turn) % 8]
        px.rect(img, FRAME, 0, x-2, y-1, x+2, y+3)
        px.rect(img, AMBER, tone, x-2, y, x+2, y+2)
        if active and (i-turn) % 32 in (0, 1, 2):
            px.rect(img, EMERALD, 4, x-2, y, x+1, y+1)


def coil(x, img, step):
    paste(img, plate(24, 27, FRAME, 2, 3), x, 15)
    paste(img, plate(18, 20, DEEP_TEAL), x+3, 17)
    for i in range(5):
        y = 32 - i*3
        hue = EMERALD if step and (step-i) % 8 < 4 else DEEP_TEAL
        px.rect(img, hue, 3, x+6, y, x+17, y+1)
        px.rect(img, hue, 4, x+6, y, x+7, y+1)
    for y in (14, 36):
        paste(img, plate(24, 6, PEARL, cut=2), x, y)
        px.rivet(img, x+4, y+2, FRAME)
        px.rivet(img, x+18, y+2, FRAME)
    paste(img, plate(14, 5, AMBER), x+5, 10)


def header(frame):
    img = base()
    angle = cycle(frame)
    turn = round(angle*32/math.pi)
    paste(img, plate(128, 10, PEARL, cut=3), 38, 32)
    paste(img, plate(88, 5, DEEP_TEAL), 58, 35)
    for x in (39, 141):
        coil(x, img, frame)
    arc(img, turn, 32, frame)
    y = 12 if not frame else 4+round(3*math.cos(angle))
    paste(img, plate(28, 23, FRAME, cut=3), 88, y+3)
    paste(img, plate(14, 6, AMBER, cut=2), 95, y)
    paste(img, plate(24, 20, PEARL, cut=2), 90, y+4)
    paste(img, well(18, 16, DEEP_TEAL, 0, (FRAME, 0), (PEARL, 4)), 93, y+6)
    for i in range(4):
        colour = EMERALD if frame and (frame-1)//4 >= i else DEEP_TEAL
        paste(img, lamp(14, 4, colour), 95, y+17-3*i)
    if frame:
        for i in range(8):
            x = 72+(i%4)*4 + (48 if i >= 4 else 0)
            z = (frame*2+i*5)%19
            px.rect(img, EMERALD, 2+z%3, x, 25-z, x+1, 26-z)
    arc(img, turn, 0, frame)
    chase(img, frame, bool(frame))
    return painted(img)


def panel(img):
    paste(img, glass(122, 68), 34, 55)
    for x in (43, 117):
        slots_at(img, x, 74)
    for i in range(3):
        x = 82+i*10
        for dy in range(-5, 6):
            p = x+5-abs(dy)
            px.rect(img, EMERALD, 3-i, p, 89+dy, p+2, 89+dy)


def equipment():
    controls = []
    for i, field in enumerate(("HeadGear", "ChestGear", "HandGear", "LegGear", "Offhand")):
        controls.append(slot(field, 7 + i*47, 0))
        controls.append(caption(field+"Label", "charger."+field.lower(), i*47, 30, 44, AQUA))
    rows = "\n      ".join(row.replace("\n", "\n  ") for row in controls)
    return f"""Group #Equipment {{
      LayoutMode: Full;
      Visible: false;
      Anchor: (Left: 68, Top: 284, Width: 464, Height: 84);
      Background: #123137;
      {rows}
    }}"""


def save_all(pages):
    folder = pages / NAME
    body = cabinet(panel, EXTRA)
    px.rect(body, DEEP_TEAL, 1, 11, 202, 288, 202)
    paste(body, lamp(8, 7, FRAME), 13, 207)
    save(lamp(8, 7, EMERALD), folder / "Occupied@2x.png")
    controls = [
        *essentials(EXTRA),
        "$M.@NameplateButton #Wear {}",
        equipment(),
        slot("Input", 43, 74), slot("Output", 117, 74),
        caption("Insert", "charger.input", 38, 59, 40, GOLD),
        caption("Collect", "charger.output", 112, 59, 40, GREEN),
        *meter(body, folder, 52, 112),
        label("ItemEnergy", 11, 189, 133, 12, 15, GREEN),
        label("Fluid", 145, 189, 144, 12, 14, AQUA),
        picture("Occupied", NAME+"/Occupied", 13, 207, 8, 7),
        label("Pad", 24, 204, 116, 12, 14, AQUA),
        "$M.@NameplateButton #PassSingles { @Left = 288; @Top = 406; }",
        label("Limit", 200, 204, 89, 12, 14, GOLD),
    ]
    write_page(pages, NAME, "charger", header, body, controls)


if __name__ == "__main__":
    save_all(PAGES)
