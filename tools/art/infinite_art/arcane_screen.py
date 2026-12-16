"""Animated machine faces for the Rune Loom, Habitat Projector and Pattern Archive."""

import math

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .drone_screen import key
from .field_screen import button
from .fuel_generator_screen import picture
from .instrument_screen import PAGES, WORDS, hub, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import paste, save, well
from .service_screen import (AQUA, GOLD, GREEN, base, cabinet, caption, chase,
                             cycle, meter, painted, slot, slots_at)
from .solar_screen import glass, lamp, plate


def stand(frame):
    img = base()
    paste(img, plate(134, 12, PEARL, cut=4), 35, 30)
    paste(img, plate(114, 9, DEEP_TEAL, cut=3), 45, 32)
    for side in (37, 145):
        paste(img, plate(22, 17, FRAME, cut=4), side, 24)
        paste(img, plate(18, 12, PEARL, cut=3), side+2, 26)
        for x in (side+4, side+13):
            px.screw(img, x, 30, FRAME)
    chase(img, frame, bool(frame))
    return img


def loom(frame):
    """Etched double wheel around the floating, faceted blank."""
    img = stand(frame)
    phase = cycle(frame)
    for x in (48, 135):
        paste(img, plate(21, 24, DEEP_TEAL, cut=4), x, 10)
        paste(img, plate(14, 22, PEARL, cut=3), x+3, 12)
        for i in range(4):
            tone = AMBER if frame and (frame+i) % 4 else FRAME
            paste(img, lamp(12, 3, tone), x+4, 15+4*i)
    for d, ramp, tone in ((40, FRAME, 2), (36, PEARL, 3), (34, DEEP_TEAL, 2), (24, FRAME, 0)):
        paste(img, hub(d, ramp, tone), 102-d//2, 20-d//2)
    for i in range(12):
        a = phase+math.tau*i/12
        x, y = 102+round(14*math.cos(a)), 20+round(14*math.sin(a))
        ramp = EMERALD if i % 3 and frame else AMBER if i % 3 == 0 else PEARL
        px.rect(img, ramp, 3, x-1, y-1, x+1, y+1)
        px.put(img, ramp, 1, x+1, y+1)
    stone = EMERALD if frame else DEEP_TEAL
    for dy in range(-9, 10):
        w = round((9-abs(dy))*.76)
        split = round(w*math.sin(phase)*.65)
        highlight = 4 if frame and dy == (frame-9) else 3
        px.rect(img, stone, highlight, 102-w, 20+dy, 102+split, 20+dy)
        px.rect(img, stone, 1, 102+split, 20+dy, 102+w, 20+dy)
        if dy <= 1:
            px.put(img, PEARL, 4, 102-w, 20+dy)
    for i in range(29):
        x = 60+3*i
        y = 35-round(3*((x-102)/42)**2)
        px.rect(img, FRAME, 0, x, y, x+2, y+4)
        px.rect(img, EMERALD if frame and (frame+i) % 8 < 3 else PEARL, 3, x, y, x+1, y+2)
    return painted(img)


def hatchery(frame):
    """The emitter caps lift in pairs as the egg-shaped light rises from the lens."""
    img = stand(frame)
    phase = cycle(frame)
    paste(img, plate(82, 12, PEARL, cut=5), 61, 28)
    paste(img, plate(68, 8, DEEP_TEAL, cut=3), 68, 30)
    for side in (-1, 1):
        for i in range(3):
            x = 96+side*(25+16*i)
            y = 14+round(5*math.cos(phase+i*math.tau/3)) if frame else 21
            paste(img, plate(8, 34-y, FRAME), x+2, y)
            paste(img, plate(4, 32-y, AMBER), x+4, y)
            paste(img, plate(14, 7, DEEP_TEAL), x-1, y-4)
            paste(img, lamp(10, 4, EMERALD if frame else FRAME), x+1, y-4)
            paste(img, plate(13, 12, PEARL, cut=2), x, 25)
            px.rivet(img, x+5, 29, FRAME)
    bottom = 29-round(2*math.sin(phase)) if frame else 32
    for dy in range(24):
        w = round(9*math.sin((dy+1)*math.pi/25)**.55*(.74+dy/51))
        y = bottom-23+dy
        colour = EMERALD if frame else PEARL
        px.rect(img, colour, 1, 102-w, y, 102+w, y)
        px.rect(img, colour, 3 if dy < 14 else 2, 102-w, y, 102+w//3, y)
        if 3 < dy < 10:
            px.rect(img, PEARL, 4, 103-w, y, 104-w, y)
    for i in range(9):
        x = 80+i*5
        px.rect(img, AMBER if frame and (frame-i) % 4 == 0 else FRAME, 3, x, 32, x+2, 35)
    return painted(img)


def archive(frame):
    """Three pairs of drawers travel in sequence. The reader sweeps across the sealed core."""
    img = base()
    paste(img, plate(174, 40, FRAME, cut=6), 15, 2)
    paste(img, plate(168, 37, PEARL, cut=5), 18, 3)
    paste(img, plate(156, 32, DEEP_TEAL, cut=3), 24, 6)
    for x in (27, 134):
        for i in range(3):
            y = 8+10*i
            extend = max(0, round(3*math.cos(cycle(frame)-i*math.tau/3))) if frame else 0
            paste(img, plate(43+extend*2, 9, FRAME, cut=2), x-extend, y)
            paste(img, plate(39+extend*2, 6, PEARL, cut=2), x+2-extend, y)
            paste(img, lamp(12, 4, AMBER if extend else FRAME), x+15, y+2)
    paste(img, glass(56, 29), 74, 7)
    paste(img, plate(20, 21, DEEP_TEAL, cut=4), 92, 11)
    paste(img, plate(14, 15, EMERALD if frame else PEARL, cut=2), 95, 14)
    paste(img, plate(8, 8, FRAME, cut=2), 98, 17)
    x = 100+round(22*math.sin(cycle(frame))) if frame else 78
    paste(img, plate(5, 31, AMBER, cut=2), x, 6)
    paste(img, lamp(3, 17, PEARL), x+1, 13)
    chase(img, frame, bool(frame))
    return painted(img)


def action(folder, field, x, y, w, text="", colour=AQUA, chosen=None):
    """All equal-width controls share one set of keycaps in the atlas."""
    face = "Key" + str(w)
    rows = [label(field+"Text", 2, 1, w-4, 13, 15, colour, text=WORDS+"arcane."+text if text else "")]
    if chosen is not None:
        rows.append(picture("Chosen"+str(chosen), folder.name+"/Selected", w//2-11, 12, 22, 3))
    return button(folder.name, field, (x, y, w, 17), rows).replace("/"+field, "/"+face)


def controls(body, folder, kind):
    widths = {"loom": (69,), "habitat": (69, 93), "archive": (69, 70)}
    for width in widths[kind]:
        for look in machine.LOOKS:
            save(key(width, look, 0), folder / f"Key{width}{look}@2x.png")
    paste(body, plate(292, 141, DEEP_TEAL, cut=4), 4, 45)
    paste(body, glass(282, 33), 9, 49)
    yield label("Selection", 15, 51, 270, 14, 19, GOLD)
    yield label("Detail", 15, 66, 270, 13, 15, "#f0f2f4")
    if kind == "archive":
        paste(body, glass(282, 68), 9, 84)
        slots_at(body, 14, 86, 8)
        for i in range(8):
            yield slot("Input"+str(i), 14+i*31, 86)
        paste(body, lamp(12, 4, AMBER), 271, 94)
        paste(body, lamp(12, 4, EMERALD), 271, 103)
        slots_at(body, 253, 121)
        yield slot("Output0", 253, 121)
        yield caption("Shelf", "arcane.shelf", 15, 128, 152, AQUA, 15)
        yield action(folder, "Return", 173, 127, 70, "return", GOLD)
        actions = (("Pipes", ""), ("Share", ""), ("Filter", ""), ("Capture", "capture"))
    else:
        loom_mode = kind == "loom"
        options = ("temper", "renew", "repair", "recover") if loom_mode else ("chicken", "rabbit", "sheep")
        save(lamp(22, 3, EMERALD), folder / "Selected@2x.png")
        for i, text in enumerate(options):
            step = 282//len(options)
            yield action(folder, "Choice"+str(i), 10+step*i, 84, step-1, text, GREEN, i)
        paste(body, plate(282, 51, FRAME, cut=2), 9, 102)
        fields = (("Input0", "gear"), ("Input1", "crystal"), ("Output0", "result"), ("Output1", "refund"))
        if not loom_mode:
            fields = (("Input0", "crystal"),)
            paste(body, glass(205, 44), 82, 106)
            for i, tone in enumerate((GOLD, AQUA)):
                yield caption("Rule"+str(i), "arcane.rule"+str(i), 86, 111+16*i, 197, tone, 15)
        for i, (name, text) in enumerate(fields):
            x = 11+i*70
            paste(body, glass(69, 16), x, 103)
            slots_at(body, x+19, 121)
            yield caption(name+"Title", "arcane."+text, x+1, 105, 67, GREEN if i < 2 else GOLD)
            yield slot(name, x+19, 121)
        actions = (("Pipes", ""), ("Repeat", "") if loom_mode else ("Three", "three"),
                   ("Stop", "stop"), ("Start", "start" if loom_mode else "one"))
    paste(body, glass(282, 30), 9, 154)
    yield label("Capacity", 13, 157, 135, 12, 15, "#f0f2f4")
    yield label("In", 148, 157, 68, 12, 14, GREEN)
    yield label("Used", 217, 157, 69, 12, 14, GOLD)
    yield label("Cost", 13, 169, 127, 12, 14, AQUA)
    yield from meter(body, folder, 149, 172, pitch=9)
    yield label("Status", 12, 188, 276, 13, 15, GOLD)
    for i, (name, text) in enumerate(actions):
        yield action(folder, name, 10+i*70, 205, 69, text, (AQUA, AQUA, GOLD, GREEN)[i])
    yield "$M.@Pockets #Storage { @Top = 458; @Height = 236; }"
    yield "$M.@Pockets #Hotbar { @Top = 702; @Height = 56; }"


def build_arcane_screen():
    for name, kind, header in (("Circuitry_Rune_Loom", "loom", loom),
                               ("Circuitry_Hatchery", "habitat", hatchery),
                               ("Circuitry_Archive", "archive", archive)):
        body = cabinet(lambda _: None, 25)
        ui = list(controls(body, PAGES/name, kind))
        write_page(PAGES, name, "arcane."+kind, header, body, ui)


if __name__ == "__main__":
    build_arcane_screen()
