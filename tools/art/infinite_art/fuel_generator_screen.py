"""The Bio and Lava generator instruments and their animated drives.

Run python -m tools.art.infinite_art.fuel_generator_screen from the repository root.
"""

import math
from pathlib import Path

import numpy as np

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, disc, ink, paste, relief, save, symbol, well
from .solar_screen import anchor, glass, lamp, plate
from .upgrade_screen import ARROWS, BOLT, CELLS

BIO = "Circuitry_Bio_Generator"
LAVA = "Circuitry_Lava_Generator"
SPAN, HEIGHT = 256, machine.LID[0] + machine.RISE
FRAMES = machine.TOP_FRAMES
WORDS = "%circuitry.customUI."
STEPS, ROWS = 10, 12


def chassis(frame, colour):
    """A pair of leads carry pulses out from the drive to the end contacts."""
    top = clear(SPAN, HEIGHT)
    paste(top, plate(SPAN, 9, cut=2), 0, 36)
    paste(top, plate(240, 8, PEARL, 3), 8, 31)
    for x in (5, 239):
        paste(top, plate(12, 15, AMBER, 2, 2), x, 29)
        paste(top, well(6, 7, FRAME, 1, (AMBER, 0), (AMBER, 4)), x + 3, 33)
        px.rivet(top, x + 5, 35, FRAME)
    lead = plate(105, 11, DEEP_TEAL)
    paste(lead, well(100, 7, FRAME, 0, (FRAME, 0), (DEEP_TEAL, 4)), 3, 2)
    for i in range(16):
        phase = (i + frame) % 8
        ramp = colour if frame else FRAME
        tone = max(0, 3 - phase) if frame else 1
        px.rect(lead, ramp, tone, 5 + i * 6, 4, 9 + i * 6, 6)
        px.rect(lead, ramp, tone + 1, 5 + i * 6, 4, 9 + i * 6, 4)
    if colour is AMBER:
        lead = lead[:, :72]
    paste(top, lead, 15, 21)
    paste(top, lead[:, ::-1], SPAN - 15 - lead.shape[1], 21)
    return top


def culture(frame, offset):
    """Aeration bubbles climb behind the glass of each digester."""
    jar = clear(55, 42)
    paste(jar, plate(43, 6, DEEP_TEAL), 6, 0)
    paste(jar, plate(51, 36, cut=3), 2, 4)
    pane = well(45, 26, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4))
    x, y = px.grid(45, 26)
    inside = (x >= 1) & (x < 44) & (y >= 1) & (y < 25)
    if frame:
        wave = 5 + np.rint(1.5 * np.sin(math.tau * ((frame + offset) / FRAMES + x / 38)))
        wet = inside & (y >= wave)
        ink(pane, wet, (EMERALD, 0))
        ink(pane, wet & (y < 21) & (x < 39), (EMERALD, 1))
        ink(pane, wet & (y < wave + 4), (EMERALD, 2))
        ink(pane, wet & (y == wave), (EMERALD, 3))
        for i, cx in enumerate((10, 18, 24, 32, 37)):
            age = (frame + offset + 7 * i) % FRAMES
            cy = 23 - age
            radius = 1 if i % 2 else 2
            dx = cx + round(math.sin(age * math.pi / 8))
            bubble = (x - dx) ** 2 + (y - cy) ** 2
            ink(pane, wet & (bubble <= radius ** 2), (EMERALD, 3))
            ink(pane, wet & (bubble < radius ** 2), (DEEP_TEAL, 3))
            px.put(pane, EMERALD, 4, dx, cy - radius)
    else:
        px.rect(pane, DEEP_TEAL, 1, 2, 19, 42, 24)
        px.rect(pane, DEEP_TEAL, 2, 2, 19, 42, 19)
    for i, tone in ((2, 1), (4, 3), (5, 2), (7, 1), (41, 1)):
        px.rect(pane, EMERALD if frame else DEEP_TEAL, tone, i, 2, i, 23)
    for i in range(5):
        px.rect(pane, PEARL, 2, 40 - i % 2, 4 + 4 * i, 43, 4 + 4 * i)
    paste(jar, pane, 5, 10)
    for yy in (4, 35):
        paste(jar, plate(55, 7, PEARL, 3, 2), 0, yy)
        for xx in (4, 49):
            px.screw(jar, xx, yy + 2, FRAME)
        paste(jar, plate(19, 5, FRAME), 18, yy + 1)
        px.rect(jar, EMERALD if frame else DEEP_TEAL, 3, 21, yy + 3, 33, yy + 3)
    return jar


def bio_top(frame):
    """The four leaf-shaped mixing paddles each advance to the next paddle's position."""
    top = chassis(frame, EMERALD)
    for i, x in enumerate((26, 175)):
        paste(top, culture(frame, 8 * i), x, 2)
    paste(top, plate(64, 14, PEARL, 3, 3), 96, 30)
    rotor = relief(disc(43), PEARL, 2, light=4, dark=0, rim=(FRAME, 0))
    paste(rotor, relief(disc(37), FRAME, 2, light=1, dark=4, rim=(FRAME, 0)), 3, 3)
    paste(rotor, relief(disc(33), DEEP_TEAL, 0, dark=2), 5, 5)
    x, y = px.grid(43, 43)
    phase = (frame - 1) / FRAMES if frame else 0
    for i in range(4):
        angle = math.tau * (i + phase) / 4
        c, s = math.cos(angle), math.sin(angle)
        along = (x - 21) * c + (y - 21) * s
        across = (y - 21) * c - (x - 21) * s
        bend = across + 1.5 - .034 * along ** 2
        blade = (along > 1) & (along < 14) & (np.abs(bend) <= 4 * np.sin((along - 1) * math.pi / 13))
        ramp = EMERALD if frame else DEEP_TEAL
        ink(rotor, blade, (ramp, 1))
        ink(rotor, blade & (bend < 0), (ramp, 2))
        ink(rotor, blade & (np.abs(bend) < .7), (ramp, 3))
    paste(rotor, relief(disc(9), AMBER, 2, light=4, dark=1, rim=(FRAME, 0)), 17, 17)
    px.bolt(rotor, 20, 20, FRAME)
    paste(top, rotor, 107, 1)
    return top


def heat_sink(frame, offset):
    """Opposed pistons travel inside the sleeves above the two hot jackets."""
    stack = clear(50, HEIGHT)
    phase = math.tau * ((frame - 1) / FRAMES + offset)
    stroke = round(4 - 4 * math.cos(phase)) if frame else 8
    paste(stack, plate(20, 14, FRAME, 3), 15, stroke + 2)
    px.rect(stack, PEARL, 1, 18, stroke + 4, 20, 15)
    px.rect(stack, FRAME, 1, 30, stroke + 4, 32, 15)
    paste(stack, plate(40, 6, PEARL, 3, 2), 5, stroke)
    paste(stack, plate(44, 4, FRAME), 3, stroke + 5)
    for x in (10, 38):
        px.screw(stack, x, stroke + 2, FRAME)
    paste(stack, plate(32, 8, DEEP_TEAL), 9, 15)
    paste(stack, plate(42, 24, FRAME, 1, 2), 4, 20)
    for i in range(4):
        level = round(1 + math.sin(phase - i))
        paste(stack, plate(40, 5, AMBER if frame else DEEP_TEAL, level if frame else 1), 5, 22 + 6*i)
        paste(stack, plate(50, 4, FRAME), 0, 19 + 6*i)
    paste(stack, plate(8, 25, PEARL, 2), 21, 19)
    paste(stack, lamp(8, 9, AMBER if frame else DEEP_TEAL), 21, 27)
    return stack


def lava_top(frame):
    """Two streams spill into a refractory basin between the cooling stacks."""
    top = chassis(frame, AMBER)
    for x, offset in ((23, 0), (183, .5)):
        paste(top, heat_sink(frame, offset), x, 0)
    for x in (78, 161):
        paste(top, plate(17, 32, FRAME, 1, 2), x, 11)
        paste(top, plate(19, 7, PEARL, 3), x - 1, 8)
        paste(top, plate(13, 6, DEEP_TEAL), x + 2, 4)
    paste(top, plate(92, 19, FRAME, 2, 3), 82, 25)
    pit = well(78, 13, FRAME, 0, (FRAME, 0), (FRAME, 4))
    if frame:
        x, y = px.grid(78, 13)
        wave = 3 + np.rint(np.sin(math.tau * (x / 21 + frame / FRAMES)))
        wet = (y >= wave) & (y < 12) & (x > 0) & (x < 77)
        ink(pit, wet, (AMBER, 0))
        ink(pit, wet & (y < wave + 6), (AMBER, 1))
        ink(pit, wet & (y < wave + 3), (AMBER, 2))
        ink(pit, wet & (y == wave), (AMBER, 4))
        for i in range(9):
            age = (frame + 5 * i) % FRAMES
            size = 2 if age < 10 else 1
            xx = 102 + 6 * i + round(math.sin(age / 2) * 2)
            paste(top, px.fill(size, size, AMBER, 4 - age // 4), xx, 25 - age * 3 // 2)
    paste(top, pit, 89, 28)
    for x in (90, 156):
        if frame:
            for j in range(16):
                k = (j - frame) % 8
                paste(top, px.fill(10, 1, AMBER, 0), x, 17 + j)
                px.rect(top, AMBER, 2 if k else 3, x + 1, 17 + j, x + 7, 17 + j)
                px.rect(top, AMBER, 4 if k < 4 else 3, x + 2, 17 + j, x + 3, 17 + j)
            paste(top, lamp(14, 4, AMBER), x - 2, 32)
        paste(top, plate(16, 6, FRAME), x - 3, 15)
        px.rect(top, AMBER if frame else DEEP_TEAL, 2, x, 18, x + 9, 18)
    for x in (82, 166):
        paste(top, plate(8, 18, PEARL, 2), x, 26)
        px.rivet(top, x + 3, 30, FRAME)
    return top


# The instruments stay clear of the six side switches and the player's drawer.
FUEL = (45, 78)
CANISTER_X = (40, 120)
CANISTER_Y = 72
TANK_X, TANK_Y = 80, 102
SOCKET_X = (11, 76)
UPGRADE_Y = 185
MODULES = (("Speed", ARROWS, DEEP_TEAL), ("Efficiency", BOLT, AMBER), ("Capacitor", CELLS, EMERALD))


def burn_part(lava, lit):
    if not lava:
        return lamp(5, 9, EMERALD if lit else DEEP_TEAL)
    ramp = AMBER if lit else DEEP_TEAL
    part = px.fill(3, 7, ramp, 2 if lit else 1)
    px.border(part, ramp, 0, 0, 2, 6, 4 if lit else 2, 3 if lit else 1, 0, 1 if lit else 0)
    return part


def burn_at(lava, i):
    return (71 + 4 * i, 129) if lava else (89 + 6 * i, 99)


def tank_row():
    row = px.fill(30, 2, AMBER, 1)
    px.rect(row, AMBER, 2, 2, 0, 26, 0)
    px.rect(row, AMBER, 3, 3, 0, 5, 1)
    px.put(row, AMBER, 4, 4, 0)
    for x in (0, 27, 28, 29):
        px.rect(row, AMBER, 0, x, 0, x, 1)
    return row


def instruments(img, lava):
    paste(img, glass(122, 68), 34, 55)
    if lava:
        # A full canister goes in on the left and the empty shell returns on the right.
        for x in CANISTER_X:
            paste(img, machine._slot_frame(), x - 3, CANISTER_Y - 3)
        for x in (73, 113):
            paste(img, symbol(("##.", ".##", ".##", "##."), AMBER, (4, 2, 1)), x, CANISTER_Y + 13)
        paste(img, plate(36, 40, PEARL, 3, 2), TANK_X - 3, 67)
        paste(img, well(32, 37, FRAME, 0, (FRAME, 0), (FRAME, 3)), TANK_X - 1, 68)
        for i in range(ROWS):
            y = TANK_Y - 3 * i
            px.rect(img, DEEP_TEAL, 1, TANK_X, y, TANK_X + 29, y + 1)
            if i % 3 == 2:
                px.rect(img, FRAME, 4, TANK_X + 26, y, TANK_X + 29, y)
    else:
        px.rect(img, DEEP_TEAL, 1, 82, 60, 82, 117)
        paste(img, machine._slot_frame(), FUEL[0] - 3, FUEL[1] - 3)


def upgrades(img):
    """Two metal sockets followed by the fitted generation and output limits."""
    strip = plate(288, 18, cut=2)
    paste(strip, well(284, 14, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4), 1), 2, 2)
    for x in (71, 136, 211):
        paste(strip, plate(3, 14, cut=0), x - 6, 2)
        for y in (4, 12):
            px.rivet(strip, x - 6, y, FRAME)
    for x in SOCKET_X:
        paste(strip, well(14, 12, FRAME, 1, (FRAME, 0), (FRAME, 4), 1), x - 6, 3)
        px.rect(strip, FRAME, 3, x - 2, 8, x + 3, 9)
    paste(img, strip, 6, UPGRADE_Y)


def front(lava):
    img = machine.front(None, lambda body: instruments(body, lava))
    # The Lava tank now shares its row with two item slots. Its burn gauge sits beside the status.
    if lava:
        paste(img, well(43, 11, FRAME, 0, (FRAME, 0), (DEEP_TEAL, 2)), 69, 127)
        px.rect(img, DEEP_TEAL, 1, 134, 128, 134, 136)
    else:
        paste(img, well(63, 14, FRAME, 0, (FRAME, 0), (DEEP_TEAL, 2)), 87, 97)
        for x in (89, 118, 146):
            px.rect(img, FRAME, 4, x, 109, x + 1, 109)
    for i in range(STEPS):
        paste(img, burn_part(lava, False), *burn_at(lava, i))
    upgrades(img)
    body = clear(machine.SIZE[0], machine.SIZE[1] + machine.RISE)
    return paste(body, img, 0, machine.RISE)


def picture(name, texture, x, y, w, h):
    return f"""Group #{name} {{
      {anchor(x, y, w, h)}
      Background: "{texture}.png";
      Visible: false;
    }}"""


def upgrade_controls():
    for i, x in enumerate(SOCKET_X, start=1):
        # The two layouts share the same tiny cartridge pictures in the menu atlas.
        for kind, glyph, _ in MODULES:
            yield picture(f"{kind}{i}", f"{BIO}/{kind}", x + 2, UPGRADE_Y + 5, len(glyph[0]), len(glyph))
        yield label(f"Upgrade{i}", x + 15, UPGRADE_Y + 3, 44, 12, 14, "#d6d8da")
    for name, x, colour in (("Rate", 141, "#8aeea8"), ("Transfer", 216, "#ffc85b")):
        yield label(name + "Label", x, UPGRADE_Y + 3, 26, 12, 13, "#d6d8da", text=WORDS + "generator." + name.lower())
        yield label(name, x + 26, UPGRADE_Y + 3, 43, 12, 14, colour)


def controls(name):
    lava = name == LAVA
    group = "lavaGenerator." if lava else "bioGenerator."
    yield f"$M.@Title {{ @Text = {WORDS}{group}title; }}"
    yield "$M.@Close #Close {}"
    if lava:
        yield label("Volume", 37, 58, 36, 11, 13, "#ffdb8a")
        yield label("FuelLabel", 74, 58, 42, 9, 14, "#ffc85b", text=WORDS + group + "fuel")
        yield label("ReturnLabel", 117, 58, 36, 11, 14, "#d6d8da", text=WORDS + group + "return")
        for suffix, x in zip(("In", "Out"), CANISTER_X):
            yield f"$M.@MachineSlot #Canister{suffix} {{ @Left = {x*2}; @Top = {CANISTER_Y*2}; }}"
        for i in range(ROWS):
            yield picture(f"Tank{i+1}", name + "/Tank", TANK_X, TANK_Y - 3*i, 30, 2)
        yield label("TankAmount", 38, 107, 56, 11, 13, "#ffdb8a")
        yield label("Dose", 96, 107, 55, 11, 13, "#b7bcc2")
        yield label("BurnLabel", 37, 127, 31, 11, 13, "#ffc85b", text=WORDS + "generator.burnLeft")
        yield label("BurnTime", 112, 127, 22, 11, 15, "#ffdb8a")
        yield label("Status", 136, 127, 126, 11, 13, "#a9c4c6")
    else:
        yield label("FuelLabel", 39, 60, 43, 12, 14, "#8aeea8", text=WORDS + group + "fuel")
        yield f"$M.@MachineSlot #Fuel {{ @Left = {2*FUEL[0]}; @Top = {2*FUEL[1]}; }}"
        yield label("BurnLabel", 87, 60, 63, 12, 14, "#8aeea8", text=WORDS + "generator.burnLeft")
        yield label("BurnTime", 87, 72, 63, 24, 24, "#e6e8ea")
        yield "$M.@Status #Status {}"
    for i in range(STEPS):
        yield picture(f"Burn{i+1}", name + "/Burn", *burn_at(lava, i), 3 if lava else 5, 7 if lava else 9)
    # Keep the digit group entirely on the right, clear of the canister and fuel grids.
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
    for field, y, colour in (("Made", 189, "#8aeea8"), ("Out", 214, "#ffb02e")):
        yield f"$M.@Rate {{ @Top = {y}; @Color = {colour}; @Text = {WORDS}generator.{field.lower()}; }}"
        yield f"$M.@RateValue #{field} {{ @Top = {y}; }}"
    for i, side in enumerate(("Top", "Bottom", "Left", "Right", "Front", "Back")):
        yield f"$M.@Side #{side}Side {{ @Name = {WORDS}sides.{side.lower()}; @Left = {68 + 78*i}; }}"
    yield from upgrade_controls()
    if lava:
        yield "$M.@NameplateButton #FuelValve { TooltipText: %circuitry.customUI.lavaGenerator.valveTip; }"
        yield "$M.@Collect #CollectFuel { @Left = 148; @Top = 116; @Width = 84; @Height = 94; }"
        yield "$M.@Collect #CollectFuelAmount { @Left = 76; @Top = 214; @Width = 112; @Height = 22; }"
    yield "$M.@Collect #CollectWater { @Left = 282; @Top = 376; @Width = 138; @Height = 24; }"
    yield "$M.@Collect #CollectSteam { @Left = 432; @Top = 376; @Width = 138; @Height = 24; }"
    yield "$M.@Pockets #Storage { @Top = 408; @Height = 236; }"
    yield "$M.@Pockets #Hotbar { @Top = 652; @Height = 56; }"


def finish(img):
    """Keep the tooling marks on wide panels stationary under the moving parts."""
    tones = {tuple(FRAME(0)): FRAME(1), tuple(FRAME(2)): FRAME(1), tuple(PEARL(3)): PEARL(2),
             tuple(DEEP_TEAL(0)): FRAME(0), tuple(EMERALD(1)): EMERALD(0)}
    for y in range(3, len(img) - 1, 7):
        for x in range(3 + 3 * (y // 7 % 2), img.shape[1] - 1, 7):
            tone = tones.get(tuple(img[y, x, :3]))
            if tone is not None and np.all(img[y-1:y+2, x-1:x+2] == img[y, x]):
                img[y, x, :3] = tone
    assert not px.off_palette(img, px.CIRCUITRY)
    return img


def save_all(pages):
    for name, header in ((BIO, bio_top), (LAVA, lava_top)):
        folder = pages / name
        lava = name == LAVA
        body = finish(front(lava))
        save(body, folder / "Front@2x.png")
        save(burn_part(lava, True), folder / "Burn@2x.png")
        if lava:
            save(tank_row(), folder / "Tank@2x.png")
        else:
            for kind, glyph, ramp in MODULES:
                save(symbol(glyph, ramp, (4, 3, 2)), folder / f"{kind}@2x.png")
        poses = []
        for i in range(FRAMES + 1):
            pose = "Top" + str(i or "Idle")
            strip = finish(header(i))
            assert strip.shape[:2] == (HEIGHT, SPAN)
            save(strip, folder / f"{pose}@2x.png")
            poses.append(f'$M.@TallTop #{pose} {{ Background: "{name}/{pose}.png"; }}')
        top = "\n    ".join(poses)
        rows = "\n      ".join(row.replace("\n", "\n  ") for row in controls(name))
        layout = f"""// tools/art/infinite_art/fuel_generator_screen.py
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
    save_all(Path(__file__).resolve().parents[3] / "mods/circuitry/src/main/resources/Common/UI/Custom/Pages/Infinite")
