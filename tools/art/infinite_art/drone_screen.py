"""Flight station with two labelled trays, a channel selector and a moving four-rotor courier."""

import math
from textwrap import indent

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .field_screen import button
from .fuel_generator_screen import finish
from .instrument_screen import PAGES, WORDS, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from .screen import clear, paste, save
from .service_screen import (AQUA, GOLD, GREEN, base, beacon, cabinet, caption, chase, cycle,
                             essentials, meter, painted, slot, slots_at)
from .solar_screen import glass, lamp, plate

NAME = "Circuitry_Drone_Station"
EXTRA = 40
KEYS = (("Previous", 11, 20), ("Next", 90, 20), ("CopyFilter", 200, 50), ("ClearFilter", 252, 37),
        ("TrayBack", 11, 20), ("TrayNext", 62, 20))


def propeller(img, x, y, phase):
    """A shallow ellipse seen edge on. Opposite pairs turn in the same direction."""
    paste(img, plate(13, 7, PEARL, cut=2), x-6, y+1)
    paste(img, lamp(7, 4, DEEP_TEAL), x-3, y+3)
    for side in (-1, 1):
        for r in range(3, 17):
            a = phase + .01*r
            dx = round(r*math.cos(a))*side
            dy = round(r*.19*math.sin(a))*side
            px.rect(img, AMBER if r >= 14 else FRAME, 3 if side == 1 else 2,
                    x+dx-1, y+dy-1, x+dx+1, y+dy)
    paste(img, plate(7, 5, FRAME), x-3, y-2)
    px.rect(img, AMBER, 3, x-1, y-1, x+1, y)


def courier(img, x, y, phase, live):
    for direction in (-1, 1):
        paste(img, plate(18, 4, FRAME), x-23 if direction < 0 else x+6, y+4)
        propeller(img, x+20*direction, y, phase*direction)
        paste(img, plate(24, 5, DEEP_TEAL), x-34 if direction < 0 else x+11, y+10)
        propeller(img, x+34*direction, y+7, -phase*direction+.6)
        paste(img, plate(4, 10, FRAME), x+direction*11-2, y+13)
        paste(img, plate(10, 4, PEARL), x+direction*11-5, y+20)
    paste(img, plate(19, 11, AMBER, 2, 2), x-9, y+12)
    paste(img, plate(13, 8, FRAME), x-6, y+14)
    if live:
        paste(img, plate(9, 7, PEARL), x-4, y+15)
        px.rect(img, AMBER, 2, x-1, y+16, x+1, y+19)
    paste(img, plate(33, 13, PEARL, 3, 4), x-16, y+4)
    paste(img, plate(25, 9, DEEP_TEAL, 2, 3), x-12, y+7)
    paste(img, lamp(18, 5, EMERALD if live else DEEP_TEAL), x-9, y+9)
    paste(img, plate(16, 5, FRAME), x-8, y+1)
    px.rect(img, EMERALD, 3 if live else 1, x-5, y+2, x+5, y+3)
    for off in (-14, 13):
        px.rivet(img, x+off, y+9, FRAME)


def header(frame):
    img = base()
    angle = cycle(frame)
    paste(img, plate(148, 12, PEARL, cut=4), 28, 31)
    paste(img, plate(124, 10, DEEP_TEAL, cut=3), 40, 31)
    for radius, colour in ((52, AMBER), (39, EMERALD)):
        for i in range(88):
            a = i*math.tau/88
            x = 102+round(radius*math.cos(a))
            y = 35+round(radius*.095*math.sin(a))
            if i%11 < 8:
                bright = (i//11-frame) % 8
                px.rect(img, colour, max(1, 4-bright) if frame else 1, x-1, y, x+1, y+1)
    for i, x in enumerate((25, 160)):
        paste(img, plate(19, 11, DEEP_TEAL), x, 30)
        paste(img, plate(13, 21, PEARL, cut=2), x+3, 14)
        paste(img, plate(7, 15, FRAME), x+6, 17)
        for j in range(3):
            hue = EMERALD if frame and (j-frame//2+i)%3 == 0 else DEEP_TEAL
            px.rect(img, hue, 3, x+8, 27-j*4, x+10, 28-j*4)
        beacon(img, x+3, 10, AMBER, frame and (frame//4 + i) % 2)
    x = 102+round(5*math.sin(angle)) if frame else 102
    y = 5+round(3*(1+math.cos(angle))) if frame else 14
    courier(img, x, y, angle*3+.15, frame != 0)
    paste(img, plate(21, 6, FRAME), 92, 37)
    paste(img, lamp(15, 4, VIOLET), 95, 38)
    chase(img, frame, bool(frame))
    return painted(img)


def panel(img):
    paste(img, glass(122, 68), 34, 55)
    slots_at(img, 60, 58, 3, 2)
    for y, sign, metal in ((66, 1, AMBER), (97, -1, EMERALD)):
        px.rect(img, metal, 2, 40, y-1, 52, y+1)
        for i in range(-4, 5):
            x = 46 + sign*(6-abs(i))
            px.rect(img, metal, 3, x-1, y+i, x+1, y+i)


def key(width, look, arrow):
    img = plate(width, 17, FRAME, cut=2)
    brightness = {"": 2, "Hovered": 3, "Pressed": 1}[look]
    paste(img, plate(width-2, 15, DEEP_TEAL, brightness, 2), 1, 1)
    if arrow:
        for dy in range(-4, 5):
            dx = arrow*(2-abs(dy))
            y = 8+dy+int(look == "Pressed")
            px.rect(img, PEARL, 4, 9+dx, y, 11+dx, y)
    else:
        px.rect(img, DEEP_TEAL, 1, 5, 13, width-6, 13)
    return finish(img)


def save_all(pages):
    folder = pages / NAME
    body = cabinet(panel, EXTRA)
    px.rect(body, DEEP_TEAL, 1, 11, 202, 288, 202)
    paste(body, glass(86, 17), 112, 204)
    px.rect(body, DEEP_TEAL, 1, 11, 222, 288, 222)
    controls = [row.replace(WORDS+"machine.used", WORDS+"drone.rate") for row in essentials(EXTRA)
                if not row.startswith("$M.@Status")]
    controls.append(label("Status", 104, 125, 92, 15, 14, "#a9c4c6"))
    for field, x in (("Faces", 37), ("Dispatch", 197)):
        contents = [label(field+"Label", 2, 1, 62, 13, 14, "#f0f2f4")]
        controls.append(button(NAME, field, (x, 125, 66, 15), contents).replace(NAME+"/"+field, NAME+"/CopyFilter"))
    controls.extend([
        caption("Send", "drone.send", 36, 72, 20, GOLD, 13),
        caption("Receive", "drone.receive", 36, 103, 20, GREEN, 13),
        *meter(body, folder, 13, 192, pitch=4),
        label("Route", 88, 189, 92, 12, 14, AQUA),
        label("Cargo", 182, 189, 107, 12, 14, GOLD),
        label("Address", 32, 206, 57, 12, 14, AQUA),
        label("Filter", 115, 206, 80, 12, 14, GREEN),
        label("Tray", 32, 226, 29, 12, 14, AQUA),
        label("Routes", 84, 226, 67, 12, 12, GOLD),
        label("LiquidSend", 152, 226, 69, 12, 12, GOLD),
        label("LiquidTake", 221, 226, 68, 12, 12, GREEN),
    ])
    for i in range(3):
        controls.append(slot(f"Input{i+1}", 60+31*i, 58))
        controls.append(slot(f"Output{i+1}", 60+31*i, 89))
    for field, x, width in KEYS:
        arrow = {"Previous": -1, "Next": 1, "TrayBack": -1, "TrayNext": 1}.get(field, 0)
        for look in machine.LOOKS:
            save(key(width, look, arrow), folder / f"{field}{look}@2x.png")
        key_text = "drone.copy" if field == "CopyFilter" else "drone.clear"
        contents = [] if arrow else [caption(field+"Label", key_text, 2, 2, width-4, "#f0f2f4")]
        control = button(NAME, field, (x, 224 if field.startswith("Tray") else 204, width, 17), contents)
        controls.append("\n".join(line for line in control.splitlines() if line.strip()))
    controls.extend([
        "$M.@Collect #CollectSend { @Left = 304; @Top = 452; @Width = 138; @Height = 24; }",
        "$M.@Collect #CollectTake { @Left = 442; @Top = 452; @Width = 136; @Height = 24; }",
        "$M.@NameplateButton #Reader {}",
        """Group #ReaderPanel {
      Visible: false;
      Anchor: (Left: 68, Top: 110, Width: 244, Height: 136);
      Background: #102b36;
      Group { Anchor: (Left: 8, Top: 4, Width: 64, Height: 64); Background: #926936; }
      Group { Anchor: (Left: 8, Top: 68, Width: 64, Height: 64); Background: #317062; }
      $M.@MachineSlot #MarkIn { @Left = 10; @Top = 6; }
      $M.@MachineSlot #MarkOut { @Left = 10; @Top = 70; }""",
        *(indent(row, "  ") for row in (
            caption("MarkTitle", "drone.destination", 40, 5, 78, GOLD, 15),
            label("MarkStatus", 40, 18, 78, 12, 14, AQUA),
            "$M.@NameplateButton #TryMark { @Left = 107; @Top = 68; @Text = %circuitry.customUI.drone.retry; }",
            "$M.@NameplateButton #Relay { @Left = 107; @Top = 68; Visible: false; }",
            caption("ReturnHint", "drone.takeTool", 40, 51, 78, GREEN),
        )),
        "}",
    ])
    write_page(pages, NAME, "drone", header, body, controls)


if __name__ == "__main__":
    save_all(PAGES)
