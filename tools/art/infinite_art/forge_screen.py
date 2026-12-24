"""Forge operator's panel with a rotating induction collar and water quench."""

import math

from . import pixel as px
from .bank_screen import label
from .fuel_generator_screen import finish, picture
from .instrument_screen import PAGES, WORDS, hub, level_cell, levels, poses, tank
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, paste, save, well
from .service_screen import AQUA, GOLD, GREEN, cabinet, cycle, essentials, painted, slot, slots_at
from .solar_screen import anchor, glass, lamp, plate
from .upgrade_lab_screen import switch

ID = "Circuitry_Atomic_Forge"
EXTRA = 33


def collar(img, x, y, frame, cold=False):
    """The induction ring has six contacts turning around a central spindle."""
    colour = DEEP_TEAL if cold else AMBER
    a = cycle(frame)
    paste(img, hub(36, FRAME), x-18, y-18)
    paste(img, hub(32, colour, 2), x-16, y-16)
    paste(img, hub(25, FRAME), x-12, y-12)
    paste(img, hub(19, colour if frame else DEEP_TEAL), x-9, y-9)
    for i in range(6):
        angle = a+i*math.pi/3
        dx, dy = round(14*math.cos(angle)), round(14*math.sin(angle))
        paste(img, hub(5, EMERALD if frame and i == 0 else PEARL), x+dx-2, y+dy-2)
    h = round(2-2*math.cos(2*a))
    paste(img, plate(11, 13+h, FRAME if not frame else colour), x-5, y-5-h)
    paste(img, plate(9, 10+h, PEARL if frame else FRAME, 3), x-4, y-5-h)
    px.rect(img, EMERALD if cold else colour, 3 if frame else 0, x-1, y-3-h, x+1, y+3)


def forge(frame):
    img = clear(204, 42)
    paste(img, plate(204, 14, FRAME, cut=4), 0, 28)
    paste(img, plate(196, 10, PEARL, 3, 2), 4, 30)
    paste(img, plate(166, 8, DEEP_TEAL), 19, 32)
    for x in (7, 183):
        paste(img, plate(14, 12, AMBER, cut=2), x, 29)
        px.screw(img, x+6, 34, FRAME)
    for x in (24, 138):
        paste(img, plate(42, 24, DEEP_TEAL, cut=4), x, 7)
        for i in range(5):
            paste(img, plate(6, 25, PEARL), x+4+7*i, 6)
        paste(img, plate(42, 8, FRAME), x, 15)
        paste(img, lamp(34, 5, EMERALD if frame else DEEP_TEAL), x+4, 16)
    # Two opposed pairs of rams. Each pair retracts as the other closes.
    for i in range(2):
        y = 4+17*i
        slide = round(6-6*math.cos(cycle(frame)+math.pi*i)) if frame else 0
        for right in (False, True):
            x = 131-slide if right else 56+slide
            paste(img, plate(34, 8, FRAME), 125 if right else 45, y+4)
            paste(img, plate(17, 15, PEARL, 3, 2), x, y)
            paste(img, plate(11, 15, AMBER), x+1 if right else x+5, y)
            paste(img, plate(6, 11, FRAME), x-3 if right else x+14, y+2)
            px.rivet(img, x+6 if right else x+9, y+7, FRAME)
    collar(img, 102, 19, frame)
    for x in (24, 125):
        for i in range(9):
            colour = EMERALD if frame else FRAME
            level = max(1, 4 - ((i if x == 24 else 8-i)-frame) % 8)
            px.rect(img, colour, level, x+6*i, 34, x+6*i+3, 37)
    return painted(img)


def quench(index):
    """Swap only the hot collar. The four ram carriages keep their world-clock phase."""
    img = clear(64, 39)
    collar(img, 32, 19, 2*index-1, True)
    for i in range(8):
        t = (index+i*3) % 8
        x = 31+(-1 if i % 2 else 1)*(18+(i//2)*3+round(2*math.sin(t)))
        y = 22-t*3
        paste(img, hub(5 if t < 4 else 4, PEARL, 3 if t < 5 else 1), x, y)
    return finish(painted(img))


def chamber(img):
    paste(img, glass(122, 68), 34, 55)
    slots_at(img, 38, 58, 3)
    slots_at(img, 100, 91)
    tank(img, 139, 114, 10, 5)
    for y in (100, 115):
        paste(img, well(53, 7, FRAME, 0, (FRAME, 0), (FRAME, 3)), 39, y-1)
        for i in range(12):
            px.rect(img, DEEP_TEAL, 1, 42+4*i, y, 44+4*i, y+3)


def controls(folder):
    for row in essentials(EXTRA):
        if row.startswith("$M.@Status "):
            yield f"$M.@InputMode #InputMode {{ TooltipText: {WORDS}atomic.inputHint; }}"
            yield "$M.@InputStatus #Status {}"
        else:
            yield row
    for i in range(3):
        yield slot(f"Input{i+1}", 38+i*31, 58)
        yield label(f"Need{i+1}", 12+93*i, 205, 90, 12, 14, AQUA)
    yield slot("Output", 100, 91)
    yield label("Temperature", 38, 90, 56, 9, 13, GOLD)
    yield label("Percent", 38, 106, 56, 9, 13, GREEN)
    for field, y, colour in (("Heat", 100, AMBER), ("Progress", 115, EMERALD)):
        save(level_cell(3, 4, colour), folder / (field+"@2x.png"))
        for i in range(12):
            yield picture(field+str(i+1), ID+"/"+field, 42+i*4, y, 3, 4)
    save(level_cell(10, 4, DEEP_TEAL), folder / "Tank@2x.png")
    yield from levels(ID, "Tank", 139, 114, 10, 5)
    yield switch(folder, "Previous", 11, 187, 20)
    yield label("Recipe", 32, 188, 162, 15, 16, GOLD)
    yield switch(folder, "Next", 195, 187, 20)
    yield switch(folder, "Cancel", 219, 187, 70, [label("Vent", 1, 2, 68, 12, 14, "#ffdb8a")])
    yield label("Dose", 12, 219, 138, 13, 14, GOLD)
    yield label("Water", 151, 219, 138, 13, 14, AQUA)


def build_forge_screen():
    folder = PAGES / ID
    cabinet_art = cabinet(chamber, EXTRA)
    for x in (104, 197):
        px.rect(cabinet_art, DEEP_TEAL, 2, x, 206, x, 215)
    px.rect(cabinet_art, DEEP_TEAL, 1, 15, 217, 284, 217)
    rise = 22
    body = paste(clear(300, len(cabinet_art)+rise), finish(cabinet_art), 0, rise)
    art = list(poses(folder, body, [forge(i) for i in range(17)]))
    for i in range(1, 9):
        k = f"Quench{i}"
        save(quench(i), folder / (k+"@2x.png"))
        art.append(picture(k, f"{ID}/{k}", 118, 0, 64, 39))
    save(body, folder / "Front@2x.png")
    header = "\n    ".join(art)
    fields = "\n      ".join(controls(folder))
    layout = f"""// tools/art/infinite_art/forge_screen.py
$C = "../../Common.ui";
$M = "Circuitry_Machine.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: 600, Height: {len(body)*2});
    Background: "{ID}/Front.png";
    {header}
    Group {{
      LayoutMode: Full;
      {anchor(0, rise, 300, len(cabinet_art))}
      $M.@Title {{ @Text = {WORDS}atomic.title; }}
      $M.@Close #Close {{}}
      {fields}
    }}
  }}
}}
"""
    (PAGES / f"{ID}.ui").write_text(layout, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    build_forge_screen()
