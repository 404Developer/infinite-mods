"""Paired laboratory instruments. A sweep of light analyses a facet before contacts seat a chip."""

import math

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .drone_screen import key
from .field_screen import button
from .fuel_generator_screen import picture
from .instrument_screen import PAGES, WORDS, hub, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from .screen import paste, save
from .service_screen import (AQUA, GOLD, GREEN, base, beacon, cabinet, caption, chase,
                             cycle, meter, painted, slot, slots_at)
from .solar_screen import glass, lamp, plate

RESEARCH = "Circuitry_Research_Station"
FITTING = "Circuitry_Augmentation_Station"


def stand(frame):
    img = base()
    for x in (28, 154):
        paste(img, plate(22, 31, DEEP_TEAL, cut=4), x, 10)
        paste(img, plate(16, 28, PEARL, 3, 3), x+3, 12)
        paste(img, plate(12, 22, FRAME, cut=2), x+5, 15)
        for i in range(5):
            y = 18+4*i
            px.rect(img, EMERALD if frame else FRAME, max(1, 4-(i+frame) % 8), x+7, y, x+14, y+1)
        beacon(img, x+5, 7, EMERALD, frame)
    return img


def scanner(frame):
    """A split brass optic orbits the sample. Its front ring passes over the crystal."""
    img = stand(frame)
    a = cycle(frame)
    for x in (51, 133):
        paste(img, plate(20, 35, FRAME, cut=4), x, 5)
        paste(img, plate(16, 33, PEARL, 3, 3), x+2, 6)
        paste(img, plate(8, 28, DEEP_TEAL), x+6, 9)
        px.rect(img, PEARL, 3, x+8, 10, x+9, 35)
    paste(img, plate(68, 8, FRAME, cut=2), 68, 34)
    paste(img, plate(36, 6, AMBER, cut=2), 84, 32)
    y = 16 + round(9*math.cos(a))
    for x in (50, 129):
        paste(img, plate(25, 12, AMBER, cut=2), x, y-3)
        paste(img, hub(11, FRAME), x+7, y-3)
        paste(img, hub(7, PEARL), x+9, y-1)
        for sign in (-1, 1):
            px.put(img, FRAME, 1, x+12+sign*round(2*math.cos(a)), y+2+sign*round(2*math.sin(a)))
    # Alternating faces of the crystal have a sharp ridge, dark edge and a tiny specular flash.
    for j in range(30):
        half = min(11, 2*j, 2*(30-j))
        ridge = round((half-1)*.55*math.sin(a))
        for dx in range(-half, half+1):
            shade = 3 if dx < ridge else 1
            if (j+dx) % 8 == 0:
                shade += 1
            if dx == ridge or j < 6:
                shade = 4
            if abs(dx) == half:
                shade = 0
            px.put(img, DEEP_TEAL, shade, 102+dx, 2+j)
    paste(img, plate(65, 5, DEEP_TEAL), 70, y)
    paste(img, plate(45, 8, PEARL, 3, 2), 80, y-1)
    paste(img, lamp(33, 5, EMERALD if frame else FRAME), 86, y)
    if frame:
        x = 101+round(11*math.sin(a))
        px.rect(img, PEARL, 4, x-1, y, x+1, y+4)
        for j in (-1, 1):
            px.rect(img, EMERALD, 3, x, y+2+j*5, x, y+2+j*6)
    chase(img, frame, bool(frame))
    return painted(img)


def calibrator(frame):
    img = stand(frame)
    a = cycle(frame)
    extension = round(6-6*math.cos(a))
    paste(img, plate(61, 8, FRAME, cut=2), 72, 34)
    # The double-ended gold pads are clamped around a socketed chip.
    paste(img, plate(40, 38, PEARL, 3, 4), 82, 3)
    paste(img, plate(37, 33, FRAME, cut=3), 83, 6)
    paste(img, plate(29, 26, DEEP_TEAL, cut=2), 87, 9)
    for x in (84, 112):
        for i in range(4):
            paste(img, plate(8, 4, AMBER), x, 12+6*i)
    paste(img, hub(22, FRAME), 91, 11)
    paste(img, hub(17, EMERALD if frame else DEEP_TEAL), 93, 13)
    paste(img, hub(9, PEARL), 97, 17)
    for i in range(4):
        x = 101+round(6*math.sin(a+i*math.pi/2))
        y = 21+round(6*math.cos(a+i*math.pi/2))
        px.rect(img, AMBER if i == 0 else DEEP_TEAL, 3 if i == 0 else 1, x, y, x+1, y+1)
    for right in (False, True):
        # The sliding contacts mirror one another on the two guide posts.
        for y in (13, 25):
            paste(img, plate(28, 6, FRAME), 128 if right else 48, y)
        x = 132-extension if right else 48+extension
        paste(img, plate(24, 31, PEARL, 3, 4), x, 6)
        paste(img, plate(16, 33, DEEP_TEAL, cut=2), x+4, 5)
        for i in range(4):
            paste(img, plate(15, 4, AMBER), x+4, 11+6*i)
        paste(img, plate(6, 26, AMBER), x if right else x+18, 9)
        for i in (12, 19, 26):
            paste(img, plate(8, 6, FRAME), x-5 if right else x+21, i)
        if extension > 9:
            px.rect(img, EMERALD, 4, 116 if right else 86, 13, 117 if right else 87, 29)
    chase(img, frame, bool(frame), AMBER)
    return painted(img)


def switch(folder, name, x, y, w, children=(), style=None):
    """Several keys with identical trim share one set of button backgrounds."""
    face = style or name
    if not style or name == "Pick1":
        arrow = {"Previous": -1, "Next": 1}.get(name, 0)
        for look in machine.LOOKS:
            cap = key(w, look, arrow)
            if not arrow:
                for dy in (5, 11):
                    for dx in range(dy % 7, w-2, 7):
                        px.put(cap, FRAME, 2, dx, dy)
            save(cap, folder / f"{face}{look}@2x.png")
    ui = button(folder.name, name, (x, y, w, 17), children).replace(f"/{name}", f"/{face}")
    return "\n".join(line for line in ui.splitlines() if line.strip())


def lenses(folder):
    for name, colour, w in (("Chosen", AMBER, 17), ("Learned", DEEP_TEAL, 6), ("Mounted", EMERALD, 6)):
        save(lamp(w, 4, colour), folder / f"{name}@2x.png")
    for i in range(6):
        x = 9+47*i
        n = str(i+1)
        keys = [label("Name"+n, 1, 1, 45, 10, 14, "#f0f2f4"),
                picture("Chosen"+n, folder.name+"/Chosen", 14, 11, 17, 4),
                picture("Learned"+n, folder.name+"/Learned", 5, 11, 6, 4),
                picture("Mounted"+n, folder.name+"/Mounted", 34, 11, 6, 4)]
        yield switch(folder, "Pick"+n, x, 84, 47, keys, "Tab")


def tray_panel(name, parts, background=""):
    controls = "\n      ".join(part.replace("\n", "\n  ") for part in parts)
    return f"""Group #{name} {{
      Anchor: (Left: 0, Top: 204, Width: 600, Height: 102);
      LayoutMode: Full;
      Visible: false;{background}
      {controls}
    }}"""


def chip_panel(research):
    parts = []
    for i in range(4):
        if not research and i in (1, 2):
            continue
        x = 11+70*i
        if i == 3:
            parts.append(caption("Out", "lab.output", x+2, 3, 65, GOLD))
        else:
            parts.append(label("Need"+str(i+1) if research else "Socket", x+2, 3, 65, 12, 13, AQUA))
        parts.append(slot("Output" if i == 3 else "Input"+str(i+1), x+19, 19))
    if not research:
        parts.append(caption("Lesson", "lab.lesson", 86, 9, 129, GOLD))
        parts.append(label("Unlock", 86, 27, 129, 12, 14, AQUA))
    return tray_panel("ChipTrays", parts)


def stock_panel(fitting):
    parts = [label("Material"+str(i+1), 12+70*i, 3, 67, 12, 13, AQUA) for i in range(4)]
    parts.append(caption("StockLabel", "lab.stock", 11, 27, 44, GOLD))
    parts.extend(slot("Stock"+str(i+1), 57+35*i, 18) for i in range(5))
    if fitting:
        combine = button(FITTING, "Combine", (233, 24, 53, 17),
                         [caption("CombineText", "lab.combine", 1, 2, 51, GREEN)])
        parts.append(combine.replace("/Combine", "/Fit").replace("Style: (", "Visible: false;\n      Style: (", 1))
    return tray_panel("StockPanel", parts, "\n      Background: #182633;")


def controls(body, folder, research):
    paste(body, plate(292, 141, DEEP_TEAL, cut=4), 4, 45)
    paste(body, glass(282, 34), 9, 49)
    yield switch(folder, "Previous", 12, 51, 20)
    yield switch(folder, "Next", 268, 51, 20)
    yield label("Selection", 34, 52, 99, 14, 19, GOLD)
    yield label("Personal", 134, 52, 132, 14, 15, GREEN)
    yield label("Effect", 14, 68, 272, 12, 15, "#f0f2f4")
    for y in (88, 96):
        px.rect(body, FRAME, 0, 9, y, 290, y)
    yield from lenses(folder)
    paste(body, plate(282, 51, FRAME, cut=2), 9, 102)
    for i in range(4):
        if not research and i in (1, 2):
            continue
        x = 11+70*i
        paste(body, glass(69, 16), x, 103)
        slots_at(body, x+19, 121)
    if not research:
        paste(body, glass(137, 44), 82, 106)
    yield chip_panel(research)
    if not research:
        yield stock_panel(True)
    paste(body, glass(282, 30), 9, 154)
    yield label("Capacity", 13, 157, 115, 12, 15, "#f0f2f4")
    yield label("In", 129, 157, 76, 12, 14, GREEN)
    yield label("Used", 206, 157, 81, 12, 14, GOLD)
    yield label("Cost", 13, 169, 115, 12, 14, AQUA)
    yield from meter(body, folder, 149, 172, pitch=9)
    yield label("Status", 12, 188, 276, 13, 15, GOLD)
    yield label("Advice", 12, 203, 168, 21, 14, "#f0f2f4")
    if research:
        yield switch(folder, "Research", 181, 205, 107, [caption("StartText", "lab.research", 1, 2, 105, GREEN)])
    else:
        for action, x in (("Fit", 181), ("Remove", 235)):
            yield switch(folder, action, x, 205, 53, [caption(action+"Text", "lab."+action.lower(), 1, 2, 51, GREEN)])
    yield "$M.@Pockets #Storage { @Top = 458; @Height = 236; }"
    yield "$M.@Pockets #Hotbar { @Top = 702; @Height = 56; }"


def build_upgrade_lab_screen():
    for name, title, header in ((RESEARCH, "lab.research", scanner), (FITTING, "lab.fit", calibrator)):
        body = cabinet(lambda img: None, 25)
        ui = list(controls(body, PAGES/name, name == RESEARCH))
        write_page(PAGES, name, title, header, body, ui)


if __name__ == "__main__":
    build_upgrade_lab_screen()
