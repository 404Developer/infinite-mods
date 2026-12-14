"""Instruments and animated mechanisms for the refinery, chiller and liquid fuel tank.

Run python -m tools.art.infinite_art.processing_screen from the repository root.
"""

import math
from pathlib import Path

import numpy as np

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .fuel_generator_screen import BIO, MODULES, finish, picture
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from .screen import box, clear, disc, ink, paste, relief, save, symbol, well
from .solar_screen import anchor, glass, lamp, plate

REFINERY = "Circuitry_Refinery"
CHILLER = "Circuitry_Industrial_Chiller"
GENERATOR = "Circuitry_Large_Generator"
PAGES = Path(__file__).resolve().parents[3] / "mods/circuitry/src/main/resources/Common/UI/Custom/Pages/Infinite"
SPAN, HEIGHT = 256, machine.LID[0] + machine.RISE
FRAMES = machine.TOP_FRAMES
STEPS = 12
WORDS = "%circuitry.customUI."


def manifold(frame, colour):
    """A low pair of vented cabinets, with the supply running over the top."""
    top = clear(SPAN, HEIGHT)
    paste(top, plate(252, 12, cut=2), 2, 32)
    paste(top, plate(244, 18, PEARL, 3, 3), 6, 20)
    paste(top, plate(230, 9, DEEP_TEAL, 2, 3), 13, 13)
    paste(top, well(220, 5, FRAME, 0, (FRAME, 0), (DEEP_TEAL, 4)), 18, 15)
    for x in range(21, 235, 4):
        phase = (abs(x - 127) // 4 - frame) % 8
        px.rect(top, colour if frame else FRAME, max(1, 4 - phase) if frame else 1, x, 16, x + 2, 17)
    for x in (16, 232):
        paste(top, plate(8, 22, AMBER), x, 18)
        px.rivet(top, x + 3, 22, FRAME)
        px.rivet(top, x + 3, 34, FRAME)
    for x in (29, 137):
        paste(top, well(90, 13, FRAME, 1, (FRAME, 0), (PEARL, 4)), x, 23)
        for dx in range(3, 88, 5):
            px.rect(top, FRAME, 4, x + dx, 25, x + dx + 1, 33)
            px.rect(top, FRAME, 0, x + dx + 2, 25, x + dx + 2, 33)
    for x in (5, 239):
        paste(top, plate(12, 10, cut=2), x, 34)
        paste(top, lamp(8, 6, colour if frame else FRAME), x + 2, 36)
    return top


def column(frame, index, colour):
    """Condensate rises through the sight glass under the steel rings."""
    h = 44 if index == 0 else 37
    tank = clear(46, h)
    paste(tank, plate(28, 10, cut=3), 9, 0)
    paste(tank, plate(40, h - 6, DEEP_TEAL, 2, 3), 3, 6)
    paste(tank, well(32, h - 14, FRAME, 0, (FRAME, 0), (DEEP_TEAL, 4)), 7, 8)
    w = 28
    liquid = px.fill(w, h - 18, FRAME, 1)
    t = (frame - 1) * math.tau / FRAMES + index * 2
    level = 5 + round(2 * math.sin(t)) if frame else h - 22
    if not frame:
        for x in (8, 15, 22):
            px.rect(liquid, FRAME, 2, x, 1, x, level - 1)
    ramp = colour if frame else DEEP_TEAL
    for x in range(w):
        y = level + (round(math.sin(t + x / 3)) if frame else 0)
        px.rect(liquid, ramp, 1 if 3 < x < w - 5 else 0, x, y, x, h)
        px.put(liquid, ramp, 3, x, y)
        px.put(liquid, ramp, 2, x, y + 1)
    if frame:
        for i, x in enumerate((5, 9, 14, 19, 23)):
            phase = (frame + i * 7 + index * 4) % FRAMES
            y = h - 18 - phase * (h - 18 - level) // FRAMES
            px.put(liquid, ramp, 3, x, y)
            if i % 2:
                px.put(liquid, ramp, 2, x + 1, y)
                px.put(liquid, ramp, 2, x, y + 1)
    for x, height in ((1, h - 20), (2, 6), (25, h - 27)):
        px.rect(liquid, PEARL if x == 2 else FRAME, 3, x, 1, x, height)
    paste(tank, liquid, 9, 10)
    for y in (3, h - 8):
        paste(tank, plate(46, 8, PEARL, 3, 2), 0, y)
        for x in (4, 38):
            paste(tank, plate(5, 8, cut=0), x - 1, y)
            px.rivet(tank, x, y + 3, AMBER)
    paste(tank, plate(40, 4, cut=1), 3, h // 2)
    paste(tank, lamp(14, 6, ramp if frame else FRAME), 16, h // 2 - 1)
    return tank


def gauge(frame, phase):
    dial = relief(disc(23), PEARL, 2, light=4, dark=0, rim=(FRAME, 0))
    ink(dial, np.pad(disc(17), 3), (FRAME, 0))
    for i in range(9):
        angle = (i - 4) * .39
        px.put(dial, AMBER if i > 6 else PEARL, 3, 11.5 + 7 * math.sin(angle), 12.5 - 7 * math.cos(angle))
    needle = .4 + .6 * math.sin(frame * math.tau / FRAMES + phase) if frame else -1.5
    for d in np.arange(0, 6.5, .5):
        px.put(dial, AMBER, 3, 11.5 + d * math.sin(needle), 12.5 - d * math.cos(needle))
    paste(dial, lamp(5, 5, EMERALD if frame else FRAME), 9, 10)
    return dial


def refinery_top(frame):
    top = manifold(frame, AMBER)
    for x, phase in ((69, 0), (164, math.pi)):
        paste(top, gauge(frame, phase), x, 19)
    for i, colour in ((-1, AMBER), (0, EMERALD), (1, VIOLET)):
        part = column(frame, i, colour)
        paste(top, part, 105 + i * 77, HEIGHT - len(part))
    return top


def fan(frame, direction):
    """A swept five-blade impeller with a stationary rim and bearing."""
    guard = plate(46, 44, PEARL, 3, 6)
    for x in (5, 39):
        for y in (5, 37):
            px.rivet(guard, x, y, FRAME)
    paste(guard, relief(disc(42), FRAME, 2, light=4, dark=0, rim=(FRAME, 0)), 2, 1)
    xx, yy = px.grid(36, 36)
    r = np.hypot(xx - 17.5, yy - 17.5)
    rotor = clear(36, 36)
    ink(rotor, disc(36), (DEEP_TEAL if frame else FRAME, 0))
    angle = np.arctan2(yy - 17.5, xx - 17.5) * direction - math.tau * frame / FRAMES
    phase = (angle + .038 * r) % (math.tau / 5)
    blade = (r < 16.5) & (phase < .76) & (r < 15.5 + 2 * np.sin(phase * 4))
    paste(rotor, relief(blade, DEEP_TEAL if frame else FRAME, 3, light=4, dark=1), 0, 0)
    ink(rotor, blade & (phase < .12), (EMERALD if frame else PEARL, 3))
    ink(rotor, blade & (r > 14.5), (PEARL, 3 if frame else 0))
    paste(guard, rotor, 5, 4)
    paste(guard, relief(disc(12), PEARL, 2, light=4, dark=0, rim=(FRAME, 0)), 17, 16)
    paste(guard, lamp(6, 6, EMERALD if frame else FRAME), 20, 19)
    return guard


def chiller_top(frame):
    top = manifold(frame, EMERALD)
    for x, direction in ((26, 1), (184, -1)):
        paste(top, fan(frame, direction), x, 0)
    paste(top, plate(62, 40, DEEP_TEAL, 2, 6), 97, 4)
    paste(top, plate(54, 36, PEARL, 3, 5), 101, 8)
    paste(top, well(46, 30, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4), 4), 105, 11)
    for x in (109, 143):
        for i in range(6):
            step = (i * 3 - frame) % FRAMES
            tone = max(0, 4 - step // 2) if frame else 2
            px.rect(top, EMERALD if frame else FRAME, tone, x, 15 + 4*i, x + 3, 16 + 4*i)
    # A six-point frost crystal with light travelling down the branches.
    for spoke in range(6):
        angle = spoke * math.tau / 6
        for reach in (0, 7):
            for fork in ((0,) if reach == 0 else (-1, 1)):
                for d in np.arange(0, 11.6 if reach == 0 else 5, .5):
                    x = 127 + reach * math.sin(angle) + d * math.sin(angle + fork)
                    y = 25 - reach * math.cos(angle) - d * math.cos(angle + fork)
                    glow = (frame - round(d + reach)) % FRAMES
                    tone = 4 if glow < 5 else 3
                    px.rect(top, EMERALD if frame else FRAME, tone, round(x), round(y), round(x)+1, round(y)+1)
    paste(top, lamp(8, 8, VIOLET if frame else FRAME), 124, 22)
    return top


# The cabinet uses the same inventory, side switches and energy display as the other machines.
# Twelve rows of coloured glass leave both the tank name and its exact volume readable.
STRIP_Y = 185
FRACTIONS = (("Feed", DEEP_TEAL, "#89e2dd"), ("Base", AMBER, "#ffcf79"),
             ("Middle", EMERALD, "#8aeea8"), ("Upper", VIOLET, "#ca9cff"))
PROGRESS_AT = (77, 89)
CHEVRON = ("##...", "###..", ".###.", "..###", "..###", ".###.", "###..", "##...")


def row(colour, width=9):
    band = px.fill(width, 1, colour, 2)
    for x, tone in ((0, 1), (2, 4), (width-2, 3), (width-1, 1)):
        px.put(band, colour, tone, x, 0)
    if colour is DEEP_TEAL:
        px.rect(band, DEEP_TEAL, 4, 1, 0, width-2, 0)
        px.put(band, EMERALD, 4, 2, 0)
    return band


def readout(divisions):
    img = plate(288, 18, cut=2)
    paste(img, well(286, 16, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4), 1), 1, 1)
    for x in divisions:
        paste(img, plate(3, 16, cut=0), x-7, 1)
        for y in (4, 12):
            px.rivet(img, x-7, y, FRAME)
    return img


def glass_tube(img, x):
    paste(img, well(11, 14, FRAME, 1, (FRAME, 0), (FRAME, 4)), x-6, 2)
    for y in (5, 8, 11, 14):
        px.rect(img, FRAME, 3, x+2, y, x+3, y)


def socket(img, x):
    paste(img, well(14, 12, FRAME, 1, (FRAME, 0), (FRAME, 4), 1), x-6, 3)
    px.rect(img, FRAME, 3, x-2, 8, x+3, 9)


def rail(name):
    if name == REFINERY:
        strip = readout((78, 150, 222))
        for i in range(4):
            glass_tube(strip, 10 + i*72)
    elif name == CHILLER:
        strip = readout((97, 170, 224))
        socket(strip, 102)
    else:
        strip = readout((84, 155, 224))
        glass_tube(strip, 10)
        for x in (160, 229):
            socket(strip, x)
    return strip


def panel(img, chiller):
    paste(img, glass(122, 68), 34, 55)
    paste(img, machine._slot_frame(), 117, 73)
    if chiller:
        paste(img, plate(34, 36, PEARL, 3, 3), 38, 73)
        paste(img, well(28, 28, FRAME, 0, (FRAME, 0), (FRAME, 4)), 41, 77)
        for i in range(STEPS):
            y = 101 - i*2
            px.rect(img, DEEP_TEAL, 1, 43, y, 66, y)
            if i % 3 == 2:
                px.rect(img, PEARL, 0, 64, y, 66, y)
        for y in (74, 105):
            for x in (41, 67):
                px.rivet(img, x, y, FRAME)
    else:
        paste(img, machine._slot_frame(), 37, 73)
    x, y = PROGRESS_AT
    paste(img, well(39, 10, FRAME, 0, (FRAME, 0), (FRAME, 4)), x-2, y-2)
    for i in range(STEPS):
        px.rect(img, DEEP_TEAL, 1, x + i*3, y, x + i*3 + 1, y+5)


def front(name):
    img = machine.front(None, lambda dest: panel(dest, name == CHILLER))
    paste(img, symbol(CHEVRON, AMBER, (4, 3, 1)), 81, 129)
    paste(img, rail(name), 6, STRIP_Y)
    return paste(clear(300, len(img) + machine.RISE), img, 0, machine.RISE)


def recipe_key(look):
    pressed = look == "Pressed"
    img = plate(114, 14, cut=2)
    paste(img, plate(112, 12, DEEP_TEAL, 3 if look == "Hovered" else 1 if pressed else 2, 1), 1, 1)
    px.rect(img, DEEP_TEAL, 3 if pressed else 1, 3, 10, 97, 10)
    for x in (100, 105):
        paste(img, symbol(CHEVRON, PEARL if pressed else AMBER, (4, 3, 2)), x, 4 if pressed else 3)
    return img


def recipe_button():
    caption = label("RecipeText", 3, 1, 95, 12, 14, "#f0f2f4").replace("\n", "\n  ")
    return f"""Button #Recipe {{
      {anchor(38, 58, 114, 14)}
      Style: (
        Default: (Background: "{REFINERY}/Recipe.png"),
        Hovered: (Background: "{REFINERY}/RecipeHovered.png"),
        Pressed: (Background: "{REFINERY}/RecipePressed.png"),
        Sounds: $C.@ButtonSounds
      );
      {caption}
    }}"""


def levels(field, texture, x, y, width=9, pitch=1):
    for i in range(STEPS):
        yield picture(field + str(i+1), texture, x, y - i*pitch, width, 1)


def module(x, suffix=""):
    for kind, glyph, _ in MODULES:
        yield picture(kind + suffix, f"{BIO}/{kind}", x+2, STRIP_Y+5, len(glyph[0]), len(glyph))
    yield label("Upgrade" + suffix, x+15, STRIP_Y+3, 47, 12, 14)


def tank_labels(name, amount, x, width, colour):
    yield label(name, x, STRIP_Y+1, width, 8, 14, colour)
    yield label(amount, x, STRIP_Y+9, width, 8, 13, "#e6e8ea")


def instruments(name):
    if name == REFINERY:
        for i, (field, _, colour) in enumerate(FRACTIONS):
            yield from levels(field, f"{name}/{field}", 11 + i*72, STRIP_Y+14)
            yield from tank_labels(field + "Name", field + "Amount", 21 + i*72, 54, colour)
    else:
        yield from levels("Feed", f"{name}/Feed", 43, 101, 24, 2)
        yield from tank_labels("FeedName", "FeedAmount", 11, 82, "#89e2dd")
        yield from module(102)
        for field, key, x, width, colour in (("SpeedFactor", "generator.rate", 173, 48, "#89e2dd"),
                                            ("Transfer", "generator.transfer", 227, 63, "#ffcf79")):
            yield label(field + "Label", x, STRIP_Y+1, width, 8, 13, text=WORDS + key)
            yield label(field, x, STRIP_Y+9, width, 8, 14, colour)


def controls(name):
    title = "refinery.title" if name == REFINERY else "chiller.title"
    yield f"$M.@Title {{ @Text = {WORDS}{title}; }}"
    yield "$M.@Close #Close {}"
    yield recipe_button()
    if name == REFINERY:
        yield "$M.@MachineSlot #Input { @Left = 80; @Top = 152; }"
    yield "$M.@MachineSlot #Output { @Left = 240; @Top = 152; }"
    yield label("Percent", 74, 75, 41, 12, 18, "#8aeea8")
    x, y = PROGRESS_AT
    for i in range(STEPS):
        yield picture(f"Progress{i+1}", f"{REFINERY}/Progress", x+i*3, y, 2, 6)
    yield label("WorkCost", 74, 97, 41, 11, 14, "#ffcf79")
    yield label("Status", 38, 109, 114, 11, 14, "#a9d8d8")
    yield label("Dose", 38, 127, 41, 11, 14, "#ffcf79")
    yield label("Batch", 89, 127, 173, 11, 14, "#d6d8da")
    # Crossing a million after fitting a capacitor replaces the digits with an exact value.
    left = 165
    digits = "\n      ".join(f"$M.@Digit #Digit{i+1} {{ @Left = {(machine.digit_x(i)-left)*2}; }}" for i in range(6))
    yield f"""Group #Digits {{
      LayoutMode: Full;
      {anchor(left, 0, 95, 80)}
      Visible: false;
      {digits}
      $M.@Comma #Comma {{ @Left = {422 - left*2}; }}
    }}"""
    yield label("Stored", 165, 59, 95, 21, 30, "#8aeea8", "End", hidden=True)
    yield "$M.@Capacity #Capacity {}"
    for field, top, colour in (("In", 189, "#8aeea8"), ("Used", 214, "#ffb02e")):
        yield f"$M.@Rate {{ @Top = {top}; @Color = {colour}; @Text = {WORDS}machine.{field.lower()}; }}"
        yield f"$M.@RateValue #{field} {{ @Top = {top}; }}"
    for i, side in enumerate(("Top", "Bottom", "Left", "Right", "Front", "Back")):
        yield f"$M.@Side #{side}Side {{ @Name = {WORDS}sides.{side.lower()}; @Left = {68 + 78*i}; }}"
    yield from instruments(name)
    yield "$M.@Pockets #Storage { @Top = 408; @Height = 236; }"
    yield "$M.@Pockets #Hotbar { @Top = 652; @Height = 56; }"


def generator_controls():
    yield label("Dose", 37, 127, 73, 11, 13, "#ffcf79")
    yield label("Status", 111, 127, 151, 11, 14, "#a9d8d8")
    yield f"""Group {{
      {anchor(6, STRIP_Y, 288, 18)}
      Background: "{GENERATOR}/FuelRail.png";
    }}"""
    yield from levels("Tank", f"{GENERATOR}/Tank", 11, STRIP_Y+14)
    yield from tank_labels("Liquid", "TankAmount", 21, 60, "#ffcf79")
    for field, top, colour in (("Rate", STRIP_Y+1, "#8aeea8"), ("Transfer", STRIP_Y+9, "#ffcf79")):
        yield label(field + "Label", 87, top, 23, 8, 13, text=WORDS + "generator." + field.lower())
        yield label(field, 111, top, 41, 8, 13, colour)
    for i, x in enumerate((160, 229), 1):
        yield from module(x, str(i))
    for i in range(STEPS):
        yield picture(f"Burn{i+1}", f"{GENERATOR}/Burn", 44 + i*8, 93, 6, 2)


def generator(pages):
    folder = pages / GENERATOR
    save(finish(rail(GENERATOR)), folder / "FuelRail@2x.png")
    save(row(AMBER), folder / "Tank@2x.png")
    save(np.vstack((px.fill(6, 1, AMBER, 4), px.fill(6, 1, AMBER, 2))), folder / "Burn@2x.png")
    path = pages / (GENERATOR + ".ui")
    start, end = "// Begin processing_screen.py", "// End processing_screen.py"
    # Keep the hand-authored piston and firebox controls, including for isolated previews.
    template = path if path.exists() else PAGES / path.name
    current = template.read_text(encoding="utf-8")
    before, after = current.split(start)
    _, after = after.split(end)
    rows = "\n      ".join(line.replace("\n", "\n  ") for line in generator_controls())
    layout = f"{before}{start}\n      {rows}\n      {end}{after}"
    if template != path or layout != current:
        path.write_text(layout, encoding="utf-8", newline="\n")


def save_all(pages):
    generator(pages)
    common = pages / REFINERY
    for look in machine.LOOKS:
        save(recipe_key(look), common / f"Recipe{look}@2x.png")
    save(relief(box(2, 6), EMERALD, 2, light=3, dark=1), common / "Progress@2x.png")
    for field, ramp, _ in FRACTIONS:
        save(row(ramp), common / f"{field}@2x.png")
    save(row(DEEP_TEAL, 24), pages / CHILLER / "Feed@2x.png")
    for name, header in ((REFINERY, refinery_top), (CHILLER, chiller_top)):
        folder = pages / name
        body = finish(front(name))
        save(body, folder / "Front@2x.png")
        poses = []
        for i in range(FRAMES + 1):
            pose = "Top" + str(i or "Idle")
            strip = finish(header(i))
            assert strip.shape[:2] == (HEIGHT, SPAN)
            save(strip, folder / f"{pose}@2x.png")
            poses.append(f'$M.@TallTop #{pose} {{ Background: "{name}/{pose}.png"; }}')
        top = "\n    ".join(poses)
        rows = "\n      ".join(line.replace("\n", "\n  ") for line in controls(name))
        layout = f"""// tools/art/infinite_art/processing_screen.py
$C = "../../Common.ui";
$M = "Circuitry_Machine.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {body.shape[1]*2}, Height: {body.shape[0]*2});
    Background: "{name}/Front.png";
    {top}
    Group {{
      LayoutMode: Full;
      {anchor(0, machine.RISE, machine.SIZE[0], len(body) - machine.RISE)}
      {rows}
    }}
  }}
}}
"""
        (pages / f"{name}.ui").write_text(layout, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    save_all(PAGES)
