"""Two mining instruments. Draw a helical auger in elevation and a side view of the focus carriage."""

import math

from . import pixel as px
from .bank_screen import label
from .instrument_screen import PAGES, hub, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from .screen import clear, paste, save, well
from .service_screen import (AQUA, GOLD, base, beacon, cabinet, chase, cycle,
                             essentials, meter, painted, slot, slots_at)
from .solar_screen import anchor, glass, lamp, plate

DRILL = "Circuitry_Deep_Drill"
LASER = "Circuitry_Mining_Laser"


def drill(frame):
    img = base()
    step = cycle(frame)
    travel = round(4 - 4*math.cos(step))
    # A deep counterweight on each side of the two polished guide posts.
    for x in (42, 136):
        paste(img, plate(26, 17, DEEP_TEAL, 2, 3), x, 24)
        paste(img, plate(22, 13, PEARL, 3, 2), x+2, 26)
        for y in (29, 32, 35):
            px.rect(img, FRAME, 1, x+6, y, x+19, y+1)
            px.rect(img, FRAME, 3, x+7, y, x+18, y)
        beacon(img, x+7, 20, EMERALD, frame and (frame//4+x//32) % 2)
    for x in (66, 124):
        paste(img, plate(14, 37, cut=2), x, 4)
        paste(img, plate(8, 32, PEARL), x+3, 6)
        px.rect(img, PEARL, 0, x+9, 8, x+9, 34)
        paste(img, plate(14, 6, AMBER), x, 3)
        paste(img, plate(19, 7, DEEP_TEAL), x-2, 35)
    paste(img, plate(58, 5, FRAME), 73, 6)
    paste(img, plate(36, 7, DEEP_TEAL), 84, 3)
    paste(img, plate(24, 5, PEARL), 90, 1)
    paste(img, lamp(14, 5, EMERALD if frame else DEEP_TEAL), 95, 0)
    paste(img, plate(12, 11+travel, FRAME), 96, 8)
    # The cutting spiral narrows at the bottom. One ridge travels into the next each turn.
    shaft = clear(19, 20)
    for y in range(20):
        r = min(9, 20-y)
        for dx in range(-r, r+1):
            thread = (y + dx//3 - frame) % 8
            shade = (1, 4, 3, 2, 1, 0, 1, 1)[thread]
            if abs(dx) == r:
                ink, tone = FRAME, 0
            elif thread >= 6:
                ink, tone = FRAME, 2 if dx > 0 else 3
            else:
                ink, tone = AMBER, max(0, shade - int(dx > 3))
            px.put(shaft, ink, tone, dx+9, y)
    paste(img, painted(shaft), 93, 17+travel)
    y = 10+travel
    paste(img, plate(76, 10, PEARL, 3, 2), 64, y)
    for x in (65, 125):
        paste(img, plate(14, 8, DEEP_TEAL), x, y+1)
        px.screw(img, x+6, y+4, FRAME)
    paste(img, plate(32, 13, FRAME, 2, 3), 86, y-1)
    paste(img, plate(28, 9, DEEP_TEAL, 2, 2), 88, y+1)
    paste(img, lamp(14, 5, VIOLET if frame else FRAME), 95, y+3)
    if frame:
        marker = 101+round(5*math.sin(step))
        px.rect(img, PEARL, 4, marker, y+4, marker+1, y+6)
    for x in (83, 116):
        paste(img, plate(6, 9, AMBER), x, y)
    paste(img, plate(40, 5, FRAME), 82, 37)
    for x in (87, 112):
        paste(img, plate(6, 5, AMBER), x, 37)
    if frame and travel > 4:
        for i in range(6):
            dx = 6+(frame*3 + i*5) % 17
            y = 36-(frame + i*3) % 6
            x = 102+(-dx if i%2 else dx)
            px.rect(img, AMBER, 3+i%2, x, y, x+1, y+1)
    chase(img, frame, bool(frame), AMBER)
    return painted(img)


def laser(frame):
    img = base()
    angle = cycle(frame)
    offset = round(10 - 10*math.cos(angle))
    # Fixed saddle, cooling stack and polished track.
    paste(img, plate(128, 12, PEARL, 3, 3), 32, 30)
    paste(img, plate(120, 5, FRAME), 36, 34)
    paste(img, plate(65, 3, PEARL), 68, 35)
    for x in (35, 147):
        paste(img, plate(10, 12, AMBER), x, 30)
        px.rivet(img, x+4, 35, FRAME)
    paste(img, plate(35, 25, FRAME, 2, 4), 40, 8)
    for x in range(43, 67, 5):
        paste(img, plate(4, 22, PEARL), x, 10)
    paste(img, plate(33, 7, DEEP_TEAL), 41, 17)
    for i in range(5):
        px.rect(img, EMERALD if frame else FRAME, 2+(i-frame)%3, 45+i*5, 19, 47+i*5, 21)
    for y in (12, 23):
        paste(img, plate(55, 7, DEEP_TEAL), 67, y)
        px.rect(img, PEARL, 2, 70, y+2, 113, y+3)
        paste(img, plate(8, 9, AMBER), 67, y-1)
    # Crystalline deposit in its sampling shoe.
    paste(img, plate(21, 8, FRAME, 2, 2), 155, 34)
    for i, x in enumerate((158, 163, 168)):
        y = (16, 9, 19)[i]
        paste(img, plate(8, 36-y, DEEP_TEAL, 2, 2), x, y)
        px.rect(img, EMERALD, 2+i%2, x+2, y+2, x+4, y+9)
        px.put(img, PEARL, 4, x+3, y+2)
    # The travelling lens focuses a fine scan line back and forth across the seam.
    x = 78+offset
    paste(img, plate(36, 8, FRAME), x, 30)
    paste(img, plate(38, 25, PEARL, 3, 4), x-1, 8)
    paste(img, plate(28, 26, DEEP_TEAL, 2, 3), x+3, 7)
    paste(img, plate(16, 8, AMBER, 2, 2), x+9, 4)
    paste(img, hub(18), x+8, 11)
    paste(img, hub(12, EMERALD if frame else DEEP_TEAL), x+11, 14)
    paste(img, hub(6, PEARL), x+14, 17)
    paste(img, plate(10, 19, FRAME), x+33, 11)
    paste(img, plate(6, 22, AMBER), x+35, 9)
    paste(img, plate(5, 14, DEEP_TEAL), x+41, 13)
    beacon(img, x+11, 0, EMERALD, frame)
    if frame:
        end_y = 21+round(5*math.sin(angle))
        for t in range(x+45, 163):
            y = 20 + round((end_y-20)*(t-x-45)/(162-x-45))
            px.rect(img, DEEP_TEAL, 4, t, y-1, t, y+1)
            px.put(img, EMERALD, 4, t, y)
        for i in range(4):
            r = 3+(frame+i)%4
            a = angle+i*math.pi/2
            px.put(img, EMERALD, 4, 163+round(r*math.cos(a)), end_y+round(r*math.sin(a)))
        px.rect(img, PEARL, 4, 161, end_y-1, 164, end_y+1)
    chase(img, frame, bool(frame))
    return painted(img)


def panel(body, count):
    paste(body, glass(122, 68), 34, 55)
    left = 80 if count == 1 else 49
    slots_at(body, left, 76, count)
    if count == 1:
        for x in (52, 123):
            paste(body, plate(15, 29, FRAME, cut=2), x, 77)
            for i in range(5):
                paste(body, plate(11, 5, AMBER if i == 3 else DEEP_TEAL), x+2, 79+5*i)
    for x in (41, 146):
        px.rivet(body, x, 63, FRAME)


def quarry_keys(folder):
    """Four independent keys with a separate amber cut switch."""
    for variant, ramp in (("Survey", DEEP_TEAL), ("Cut", AMBER)):
        for state, tone in (("", 2), ("Hovered", 3), ("Pressed", 1)):
            cap = plate(68, 17, FRAME, cut=2)
            paste(cap, plate(66, 15, ramp, tone, 2), 1, 1)
            paste(cap, plate(60, 11, DEEP_TEAL, 1, 1), 4, 3)
            save(cap, folder / f"{variant}{state}@2x.png")
    for n, key in enumerate(("Perimeter", "Reach", "Mineral", "Excavate")):
        base_name = LASER + ("/Cut" if n == 3 else "/Survey")
        caption = label(key+"Label", 5, 3, 58, 11, 14, "#fbdb91" if n == 3 else "#daf7fa")
        yield f"""Button #{key} {{
      {anchor(10 + n*71, 204, 68, 17)}
      Style: (
        Default: (Background: "{base_name}.png"),
        Hovered: (Background: "{base_name}Hovered.png"),
        Pressed: (Background: "{base_name}Pressed.png"),
        Sounds: $C.@ButtonSounds
      );
      {caption}
    }}"""


def controls(count, extra):
    yield from essentials(extra)
    left = 80 if count == 1 else 49
    for i in range(count):
        yield slot("Output"+str(i+1), left+31*i, 76)
    yield label("Target", 45, 59, 99, 12, 16, GOLD)
    yield label("Stored", 38, 109, 114, 11, 13, AQUA)
    yield label("Mode", 10, 188, 82, 12, 14, AQUA)
    yield label("Cost", 198, 188, 91, 12, 14, GOLD)


def save_laser(pages):
    extra = 21
    body = cabinet(lambda img: panel(img, 3), extra)
    ui = [*controls(3, extra), *meter(body, pages/LASER, 101, 191), *quarry_keys(pages/LASER)]
    write_page(pages, LASER, "miningLaser", laser, body, ui)


def save_all(pages):
    body = cabinet(lambda img: panel(img, 1))
    ui = [*controls(1, 0), *meter(body, pages/DRILL, 101, 191)]
    write_page(pages, DRILL, "deepDrill", drill, body, ui)
    save_laser(pages)


if __name__ == "__main__":
    save_all(PAGES)
