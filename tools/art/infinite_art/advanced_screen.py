"""Shared switchgear and instruments for the crystal and field machines."""

import math

import numpy as np

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .field_screen import button
from .fuel_generator_screen import finish, picture
from .instrument_screen import FRAMES, PAGES, WORDS, level_cell, poses
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, paste, save, well
from .service_screen import AQUA, GOLD, GREEN, cabinet, caption, slot, slots_at
from .solar_screen import anchor, glass, lamp, plate

W, EXTRA = 432, 25
WHITE, LILAC = "#f0f2f4", "#decaff"


def texture(img):
    """Small fixed inlay marks on solid crystal facets and the recessed button faces."""
    finish(img)
    marks = {tuple(ramp(t)): ramp(t - 1 if t else 1) for ramp in px.CIRCUITRY for t in range(ramp.top+1)}
    for y in range(3, len(img)-1, 7):
        for x in range(3 + 3*(y//7 % 2), img.shape[1]-1, 7):
            colour = img[y, x]
            if colour[3] and np.all(img[y-1:y+2, x-1:x+2] == colour):
                img[y, x, :3] = marks[tuple(colour[:3])]
    return img


def prism(img, x, y, radius, height, angle, colour, lit):
    """Project the ridges of a turning, pointed crystal on either side of the brightest facet."""
    for i in range(-height, height+1):
        span = round(radius * min(1, (height - abs(i)) / (.58 * height)))
        ridge = round(.68 * span * math.sin(angle))
        for dx in range(-span, span+1):
            tone = 1 if dx > ridge else 2
            if i < -.45 * height:
                tone += 1
            if i > .5 * height:
                tone -= 1
            if dx == ridge and lit and abs(i) < .86 * height:
                px.put(img, PEARL, 4, x+dx, y+i)
            else:
                px.put(img, colour, 0 if abs(dx) == span else tone - int(not lit), x+dx, y+i)


def spark(img, x, y, colour):
    px.rect(img, colour, 3, x-2, y, x+2, y)
    px.rect(img, colour, 3, x, y-2, x, y+2)
    px.put(img, PEARL, 4, x, y)


def sockets(body, fields, y, captions, colours, height=56):
    """Label socket openings individually. Their grids retain native item tooltips."""
    step = 282 // len(fields)
    for i, (field, key, tint) in enumerate(zip(fields, captions, colours, strict=True)):
        x = 9 + i*step
        paste(body, glass(step, height), x, y)
        pos = x + step//2 - 15
        slots_at(body, pos, y+19)
        yield slot(field, pos, y+19)
        yield label(field+"Label", x+4, y+3, step-8, 12, 15, tint, text=WORDS+key if key else "")
        for edge in (pos-8, pos+34):
            px.rect(body, DEEP_TEAL, 2, edge, y+22, edge+3, y+45)
            for i in range(4):
                px.rect(body, FRAME, 0, edge, y+24+i*6, edge+3, y+25+i*6)


def meter(body, folder, field, x, y, pitch, colour, count=12):
    """One texture repeated across a strip. The last cell is reserved for a full reading."""
    width = pitch * count
    paste(body, well(width+3, 9, FRAME, 0, (FRAME, 0), (FRAME, 4)), x-2, y-2)
    save(level_cell(pitch-1, 5, colour), folder / f"{field}@2x.png")
    for i in range(count):
        left = x+i*pitch
        px.rect(body, DEEP_TEAL, 1, left, y, left+pitch-2, y+4)
        yield picture(f"{field}{i+1}", folder.name+"/"+field, left, y, pitch-1, 5)


def key(folder, field, x, y, w, key="", marked=False, colour=DEEP_TEAL):
    """Latching keys carry an independent lit stripe so the selection survives hover and press."""
    face = f"Key{w}" + ("Amber" if colour is AMBER else "")
    for look, brightness in zip(machine.LOOKS, (1, 2, 0)):
        cap = plate(w, 19, cut=3)
        paste(cap, plate(w-2, 17, colour, brightness, 2), 1, 1)
        # The dark inset keeps the white lettering legible on the bright amber keys.
        paste(cap, well(w-7, 12, FRAME, 1, (FRAME, 0), (colour, 3)), 3, 3)
        save(texture(cap), folder / f"{face}{look}@2x.png")
    title = label(field+"Text", 4, 3, w-9, 12, 15, WHITE, text=WORDS+key if key else "")
    parts = [title]
    if marked:
        save(lamp(18, 4, AMBER), folder / "Selected@2x.png")
        parts.append(picture(field+"Lit", folder.name+"/Selected", (w-18)//2, 14, 18, 4))
    return button(folder.name, field, (x, y, w, 19), parts).replace(f"/{field}", f"/{face}")


def progress(body, folder, y, description="panel.progress"):
    paste(body, glass(282, 22), 9, y)
    yield caption("ProgressLabel", description, 14, y+5, 53, AQUA)
    yield from meter(body, folder, "Progress", 72, y+8, 15, EMERALD)
    yield label("Percent", 253, y+4, 32, 14, 16, GREEN)


def station(body, folder, export):
    """Keep the same energy and connection controls on the right of all four instruments."""
    paste(body, plate(292, 181, DEEP_TEAL, cut=4), 4, 44)
    paste(body, glass(282, 32), 9, 48)
    for x in (15, 277):
        paste(body, lamp(8, 8, FRAME), x, 54)
    for state, colour in (("Active", EMERALD), ("Alert", AMBER)):
        save(lamp(8, 8, colour), folder / f"{state}@2x.png")
        for i, x in enumerate((15, 277)):
            yield picture(f"{state}{i+1}", folder.name+"/"+state, x, 54, 8, 8)
    yield label("Status", 25, 51, 250, 14, 18, GOLD)
    yield label("Advice", 14, 65, 272, 12, 15, WHITE)
    yield f"$M.@Pockets #Storage {{ @Top = {408+EXTRA*2}; @Height = 236; }}"
    yield f"$M.@Pockets #Hotbar {{ @Top = {652+EXTRA*2}; @Height = 56; }}"

    # Brass hooks link the removable power panel to the machine and the drawer.
    for y in (55, 199, 359):
        paste(body, plate(24, 15, AMBER, cut=3), 289, y)
        px.screw(body, 294, y+6, FRAME)
    paste(body, plate(131, 377, FRAME, cut=5), 301, 20)
    paste(body, plate(129, 21, PEARL, 3, 2), 302, 20)
    paste(body, glass(90, 16), 311, 22)
    yield caption("EnergyLabel", "panel.power", 314, 24, 84, GREEN)
    yield f"Group {{ LayoutMode: Full; {anchor(132, 0, 300, 40)} $M.@Close #Close {{}} }}"
    paste(body, plate(125, 328, DEEP_TEAL, cut=3), 304, 44)
    paste(body, glass(119, 85), 307, 48)
    yield label("Stored", 312, 52, 109, 19, 24, WHITE)
    yield from meter(body, folder, "Energy", 319, 74, 8, EMERALD)
    yield label("Capacity", 312, 81, 109, 12, 15, GREEN)
    px.rect(body, DEEP_TEAL, 1, 314, 95, 418, 95)
    rates = ("Made", "Out") if export else ("In", "Used")
    for field, y, tint in zip(rates, (98, 113), (GREEN, GOLD)):
        yield caption(field+"Label", ("generator." if export else "machine.")+field.lower(), 311, y, 33, tint)
        yield label(field, 345, y, 75, 12, 15, WHITE, "End")

    paste(body, glass(119, 97), 307, 134)
    paste(body, glass(119, 135), 307, 232)
    yield caption("SidesLabel", "panel.sides", 312, 238, 109, AQUA, 16)
    for i, names in enumerate((("Left", "Top", "Right"), ("Front", "Bottom", "Back"))):
        keys = " ".join(f"$M.@Side #{name}Side {{ @Name = {WORDS}sides.{name.lower()}; @Left = {2+76*j}; }}"
                        for j, name in enumerate(names))
        yield f"Group {{ LayoutMode: Full; {anchor(309, 113+45*i, 116, 184)} {keys} }}"
    yield caption("SidesHint", "panel.cycle", 311, 347, 111, WHITE)
    if export:
        paste(body, glass(108, 18), 312, 374)
        yield label("Limit", 315, 377, 102, 12, 14, GOLD)
    else:
        for x in (314, 371):
            paste(body, well(48, 12, FRAME, 0, (FRAME, 0), (FRAME, 4)), x, 377)
            for i in range(8):
                px.rect(body, FRAME, 3, x+2+i*6, 379, x+4+i*6, 386)
    for x in (305, 425):
        px.screw(body, x, 382, FRAME)


def page(name, title, header, controls, export=False):
    folder = PAGES / name
    front = cabinet(lambda _: None, EXTRA)
    body = paste(clear(W, len(front)), front, 0, 0)
    rows = [*station(body, folder, export), *controls(body, folder)]
    frames = [texture(header(i)) for i in range(FRAMES+1)]
    assert len({frame.tobytes() for frame in frames}) == FRAMES + 1
    rise = len(frames[0]) - machine.LID[0]
    shell = paste(clear(W, len(front)+rise), texture(body), 0, rise)
    tops = "\n    ".join(poses(folder, shell[:, :300], frames))
    save(shell, folder / "Front@2x.png")
    lines = "\n      ".join(line.replace("\n", "\n  ") for line in rows)
    layout = f"""// tools/art/infinite_art/advanced_screen.py
$C = "../../Common.ui";
$M = "Circuitry_Machine.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {W*2}, Height: {len(shell)*2});
    Background: "{name}/Front.png";
    {tops}
    Group {{
      LayoutMode: Full;
      {anchor(0, rise, W, len(front))}
      $M.@Title {{ @Text = {WORDS}{title}.title; }}
      {lines}
    }}
  }}
}}
"""
    (PAGES / f"{name}.ui").write_text(layout, encoding="utf-8", newline="\n")
