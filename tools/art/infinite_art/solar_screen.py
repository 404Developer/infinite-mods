"""The solar array's folding roof and live instrument panel.

Run python -m tools.art.infinite_art.solar_screen from the repository root.
"""

from __future__ import annotations

import math
from pathlib import Path

import numpy as np

from . import pixel as px
from .battery_screen import board, pillar
from .machine_screen import LID, STRIP, front as machine_front
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import box, clear, disc, ink, paste, relief, save, symbol, tiled, well

NAME = "Circuitry_Solar_Panel"
W, H = 300, 252
ROOF = 74
SPAN = 256
FOLDS = 9
FRAMES = 16
CELLS = 20


def plate(w, h, metal=FRAME, tone=2, cut=1):
    return relief(box(w, h, cut), metal, tiled(w, h, 811 + w, tone, tw=5, p=.2),
                  light=4, dark=1, rim=(FRAME, 0))


def lamp(w, h, ramp=EMERALD):
    img = relief(box(w, h, 1), ramp, 2, light=3, dark=1, rim=(ramp, 0))
    px.rect(img, ramp, 4, 2, 2, w // 2, 2)
    return img


def sun(turn=0):
    """A rotating corona of eight rays, with a pale hot centre."""
    img = clear(25, 25)
    x, y = px.grid(25, 25)
    for i in range(8):
        angle = (i + turn) * math.pi / 4
        c, s = math.cos(angle), math.sin(angle)
        r = (x - 12) * c + (y - 12) * s
        d = (y - 12) * c - (x - 12) * s
        ray = (r >= 8) & (r <= 12) & (np.abs(d) <= 1.25)
        ink(img, ray, (AMBER, 1))
        ink(img, ray & (r <= 11) & (d < .6), (AMBER, 3))
    paste(img, relief(disc(15), AMBER, 2, light=4, dark=1, rim=(AMBER, 0)), 5, 5)
    paste(img, relief(disc(11), AMBER, 3, light=4, dark=2), 7, 7)
    paste(img, relief(disc(7), AMBER, 4), 9, 8)
    px.rect(img, PEARL, 4, 10, 10, 12, 10)
    return img


def moon():
    img = clear(65, 25)
    x, y = px.grid(21, 21)
    crescent = disc(21) & (np.hypot(x - 15, y - 7) > 9.5)
    paste(img, relief(crescent, PEARL, 2, light=4, dark=0, rim=(FRAME, 1)), 22, 2)
    for x, y in ((4, 15), (17, 5), (43, 8), (55, 18), (62, 4)):
        paste(img, symbol((".#.", "###", ".#."), PEARL, (3, 4, 1)), x - 1, y - 1)
    return img


def cloud():
    img = clear(41, 25)
    paste(img, sun(), 0, 0)
    x, y = px.grid(34, 19)
    mass = (np.hypot(x - 15, y - 9) <= 9) | (np.hypot(x - 25, y - 11) <= 7)
    mass |= (np.hypot(x - 6, y - 12) <= 6) | ((x >= 6) & (x < 26) & (y >= 10))
    paste(img, relief(mass, PEARL, 1, light=3, dark=0, rim=(FRAME, 1)), 7, 6)
    return img


def leaf(columns, back=False, lit=False):
    """The glass has clipped cells and silver bus bars. Its reverse is ribbed pearl steel."""
    w, h = 9 * columns + 5, 26
    img = plate(w, h, PEARL, 3, 2)
    if back:
        paste(img, plate(w - 6, h - 6, PEARL, 2), 3, 3)
        for x in range(8, w - 7, 6):
            paste(img, well(4, 12, FRAME, 1, (PEARL, 0), (PEARL, 4), 1), x, 7)
            px.rect(img, FRAME, 3, x + 2, 10, x + 2, 15)
    else:
        px.rect(img, FRAME, 0, 2, 2, w - 3, h - 3)
        for i in range(columns):
            for j in range(3):
                x, y = 3 + i * 9, 3 + j * 7
                tile = relief(box(8, 6, 1), DEEP_TEAL, 1, light=3 if lit else 2, dark=0)
                px.rect(tile, DEEP_TEAL, 2 if lit else 1, 1, 1, 4, 1)
                px.rect(tile, FRAME, 4 if lit else 2, 0, 3, 7, 3)
                px.put(tile, DEEP_TEAL, 4 if lit else 3, 1, 0)
                paste(img, tile, x, y)
    for x in (1, w - 4):
        for y in (1, h - 4):
            paste(img, relief(box(3, 3), AMBER, 2, light=4, dark=0), x, y)
    return img


def wing(angle, lit):
    """Rotate the outer collector about its long hinge, seen from above and in front."""
    panel = leaf(5, back=angle > math.pi / 2, lit=lit)
    run = round(math.cos(angle) * panel.shape[1])
    rise = round(math.sin(angle) * 40)
    if run == 0:
        return plate(4, panel.shape[0] + rise, PEARL, 2), -2, rise
    width = abs(run)
    img = clear(width, panel.shape[0] + rise)
    # Project each column onto the hinge's plane. At edge-on only the end rail shows.
    for col in range(width):
        u = col / max(width - 1, 1)
        start = round((1 - u) * rise)
        end = round((1 - (col + 1) / width) * rise)
        strip = panel[:, [round(u * (panel.shape[1] - 1))]]
        for y in range(min(start, end), max(start, end) + 1):
            paste(img, strip, col, y)
    return (img if run >= 0 else img[:, ::-1]), run, rise


def arm(img, x0, y0, x1, y1):
    """A ram with a graphite sleeve and a sliding steel piston."""
    x, y = px.grid(img.shape[1], img.shape[0])
    dx, dy = x1 - x0, y1 - y0
    length = math.hypot(dx, dy)
    along = ((x - x0) * dx + (y - y0) * dy) / length
    across = ((y - y0) * dx - (x - x0) * dy) / length
    for start, end, radius, metal in ((0, length, 2.5, PEARL), (0, 17, 4, FRAME), (13, 18, 4.5, AMBER)):
        part = (along >= start) & (along <= end) & (np.abs(across) <= radius)
        paste(img, relief(part, metal, np.where(across < 0, 3, 1), light=4, dark=0, rim=(FRAME, 0)), 0, 0)
    for x, y in ((x0, y0), (x1, y1)):
        paste(img, relief(disc(9), FRAME, 3, light=4, dark=1, rim=(FRAME, 0)), x - 4, y - 4)
        paste(img, relief(disc(5), AMBER, 2, light=4, dark=0), x - 2, y - 2)


def roof(fold, frame=0):
    """Lift the bed as the two leaves swing clear. Sunlight then sweeps across all three."""
    img = clear(SPAN, ROOF)
    progress = fold / (FOLDS - 1)
    top = 47 - round(21 * progress ** 3)
    angle = math.pi * (1 - progress)
    turn = (frame - 1) / FRAMES
    if frame:
        arc = math.sin(turn * math.tau)
        paste(img, sun(turn), 116 + round(24 * arc), round(3 * arc * arc))

    # A telescoping centre post with two sprung braces and a row of charge indicators.
    paste(img, plate(32, 27, PEARL, 2), 112, top + 15)
    paste(img, plate(48, 18, DEEP_TEAL), 104, 56)
    for x in (110, 119, 128, 137):
        paste(img, lamp(8, 8, EMERALD if frame else FRAME), x, 59)
    for side in (img, img[:, ::-1]):
        arm(side, 53, 66, 83, top + 24)
        paste(side, plate(38, 9, PEARL, 3, 2), 25, 66)
        paste(side, plate(20, 5), 30, 68)
        for i in range(3):
            px.rect(side, DEEP_TEAL, 4 if frame else 2, 32 + i * 6, 69, 35 + i * 6, 70)
    paste(img, plate(218, 6), 19, 69)
    paste(img, plate(88, 9, PEARL, 3), 84, 66)
    paste(img, lamp(60, 7, EMERALD if frame else FRAME), 98, 67)
    if frame:
        px.rect(img, EMERALD, 4, 103 + 3 * (frame - 1), 69, 108 + 3 * (frame - 1), 70)

    paste(img, leaf(10, lit=bool(frame)), 81, top)
    outer, run, rise = wing(angle, bool(frame))
    for side in (img, img[:, ::-1]):
        paste(side, outer, 176 + min(0, run), top - rise - (2 if run < 0 else 0))
        for y in (top + 3, top + 16):
            paste(side, plate(6, 8), 173, y)
            px.rect(side, AMBER, 2, 175, y + 1, 176, y + 5)
            px.put(side, AMBER, 4, 175, y + 1)

    # Hard-edged reflections cross the glass, leaving the frames and bus bars untouched.
    if frame:
        x, y = px.grid(SPAN, ROOF)
        glass = (y >= top) & (y < top + 26) & (x > 30) & (x < 225) & (img[..., 3] > 0)
        glass &= np.isin(img[..., 0], DEEP_TEAL.colours[:, 0])
        stripe = x + (y - top) // 2 - round(12 + 236 * turn)
        ink(img, glass & (np.abs(stripe) < 6), (DEEP_TEAL, 3))
        ink(img, glass & ((stripe == -4) | (stripe == 9)), (EMERALD, 3))
        ink(img, glass & (stripe == -3), (EMERALD, 4))
    return img


def glass(w, h):
    img = plate(w, h, cut=2)
    return paste(img, well(w - 4, h - 4, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4), 1), 2, 2)


def cell(lit):
    img = lamp(9, 10, EMERALD if lit else DEEP_TEAL)
    if not lit:
        px.rect(img, DEEP_TEAL, 1, 1, 1, 7, 8)
        px.rect(img, DEEP_TEAL, 2, 1, 1, 7, 1)
    return img


def output():
    """A pair of emerald chevrons for power leaving the reserve."""
    img = clear(21, 15)
    arrow = symbol((
        "####......",
        ".####.....",
        "..####....",
        "...####...",
        "....####..",
        ".....####.",
        "......####",
        "......####",
        "......####",
        ".....####.",
        "....####..",
        "...####...",
        "..####....",
        ".####.....",
        "####......",
    ), EMERALD, (4, 2, 1))
    return paste(paste(img, arrow, 0, 0), arrow, 11, 0)


def unlit(icon):
    return relief(icon[..., 3] > 0, DEEP_TEAL, 2, light=3, dark=1)


def front():
    img = clear(W, H)
    # Use the same vented lid and recessed nameplate as the workshop's other machines.
    casing = machine_front(None, lambda _: None)
    paste(img, casing[LID[0]:STRIP], 0, ROOF)
    for x in (9, W - 26):
        paste(img, pillar(140, 2831 + x), x, 101)
    paste(img, plate(250, 140), 25, 101)
    paste(img, well(244, 136, DEEP_TEAL, 2, (FRAME, 0), (DEEP_TEAL, 4)), 28, 103)
    paste(img, board(240, 132), 30, 105)
    paste(img, plate(W, 15, cut=2), 0, H - 15)
    for x in (7, W - 9):
        px.rivet(img, x, 244, PEARL)
    for x in (18, 216):
        paste(img, well(66, 7, FRAME, 1, (FRAME, 0), (FRAME, 4), 1), x, 241)
        for i in range(10):
            px.rect(img, FRAME, 3, x + 4 + i * 6, 242, x + 7 + i * 6, 245)
    paste(img, plate(88, 9, DEEP_TEAL), 106, 240)
    for x in (111, 187):
        px.rivet(img, x, 243, PEARL)

    # A wide charge meter with marks every quarter and a dedicated bay for the exact charge.
    paste(img, glass(232, 50), 34, 109)
    paste(img, plate(16, 14, PEARL, 3), 42, 117)
    paste(img, lamp(12, 10), 44, 119)
    for i in range(3):
        px.rect(img, FRAME, 1, 47 + 3 * i, 120, 47 + 3 * i, 127)
    px.rect(img, PEARL, 2, 58, 121, 59, 126)
    paste(img, well(43, 18, FRAME, 1, (FRAME, 0), (DEEP_TEAL, 2), 2), 216, 115)
    for i in range(CELLS):
        paste(img, cell(False), 41 + 11 * i, 139)
    for x in range(40, 261, 11):
        quarter = (x - 40) % 55 == 0
        px.rect(img, PEARL if quarter else DEEP_TEAL, 1 if quarter else 2, x, 150, x, 153 if quarter else 151)

    # Independent live instruments for production and delivery.
    for x in (34, 152):
        paste(img, glass(114, 37), x, 161)
        px.rect(img, DEEP_TEAL, 1, x + 34, 167, x + 34, 191)
    paste(img, unlit(sun()), 40, 167)
    paste(img, unlit(output()), 160, 172)

    # The upper line gives the mechanical state and sunlight. The lower line describes the load.
    paste(img, glass(232, 34), 34, 200)
    paste(img, well(63, 13, DEEP_TEAL, 1, (FRAME, 0), (DEEP_TEAL, 3), 1), 40, 205)
    px.rect(img, DEEP_TEAL, 1, 107, 218, 257, 218)
    return img


def anchor(x, y, w, h):
    return f"Anchor: (Left: {x*2}, Top: {y*2}, Width: {w*2}, Height: {h*2});"


def picture(name, texture, x, y, w, h):
    return f"""Group #{name} {{
      {anchor(x, y, w, h)}
      Background: "{NAME}/{texture}.png";
      Visible: false;
    }}"""


def label(name, x, y, w, h, size, colour, align="Center", key=None):
    text = "%circuitry.customUI.solar." + key if key else '""'
    title = 'FontName: "Secondary", RenderUppercase: true, ' if key == "title" else ""
    return f"""Label #{name} {{
      {anchor(x, y, w, h)}
      Style: ({title}FontSize: {size}, RenderBold: true, TextColor: {colour}, HorizontalAlignment: {align}, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 12);
      Text: {text};
    }}"""


def controls():
    # A single parked group contains every non-generating position, including the two strokes.
    folds = []
    for i in range(FOLDS):
        part = picture(f"Fold{i+1}", "TopIdle" if not i else f"Fold{i+1}", 0, 0, SPAN, ROOF)
        folds.append(part.replace("\n", "\n  "))
    children = "\n      ".join(folds)
    yield f"""Group #TopIdle {{
      LayoutMode: Full;
      {anchor(22, 0, SPAN, ROOF)}
      Visible: false;

      {children}
    }}"""
    for frame in range(1, FRAMES + 1):
        name = f"Top{frame}"
        yield picture(name, name, 22, 0, SPAN, ROOF)
    for sky, width in (("Moon", 65), ("Cloud", 41), ("Sun", 25)):
        yield picture(sky, sky, (W - width) // 2, 0, width, 25)

    yield f"$M.@CoreMeter #CoreGauge {{ @Top = {2 * ROOF + 4}; }}"
    yield label("Title", 102, ROOF + 3, 96, 15, 16, "#e6e8ea", key="title")
    yield label("StoredLabel", 62, 115, 36, 18, 16, "#d6d8da", key="stored")
    yield label("Stored", 99, 113, 63, 21, 31, "#8aeea8", "End")
    yield label("Capacity", 165, 115, 49, 18, 15, "#b7bcc2")
    yield label("Percent", 218, 116, 39, 16, 20, "#8aeea8")
    for i in range(CELLS):
        yield picture(f"Cell{i+1}", "Cell", 41 + 11 * i, 139, 9, 10)
    for name, x, colour, key in (("Made", 70, "#ffc85b", "made"), ("Out", 188, "#8aeea8", "out")):
        yield label(name + "Label", x, 165, 72, 12, 15, colour, key=key)
        yield label(name, x, 177, 72, 16, 19, "#e6e8ea")
    yield picture("Producing", "Sun", 40, 167, 25, 25)
    yield picture("Sending", "Output", 160, 172, 21, 15)
    yield label("Phase", 42, 205, 59, 13, 15, "#dcffde")
    yield label("Status", 107, 204, 150, 14, 16, "#ffdb8a")
    yield label("Load", 40, 219, 220, 11, 14, "#d6d8da")


def save_all(pages):
    folder = pages / NAME
    save(front(), folder / "Front@2x.png")
    save(cell(True), folder / "Cell@2x.png")
    save(output(), folder / "Output@2x.png")
    for name, sky in (("Sun", sun()), ("Moon", moon()), ("Cloud", cloud())):
        save(sky, folder / f"{name}@2x.png")
    for i in range(FOLDS):
        name = f"Fold{i+1}" if i else "TopIdle"
        save(roof(i), folder / f"{name}@2x.png")
    for frame in range(1, FRAMES + 1):
        save(roof(FOLDS - 1, frame), folder / f"Top{frame}@2x.png")

    rows = "\n\n    ".join(controls())
    layout = f"""// tools/art/infinite_art/solar_screen.py
$C = "../../Common.ui";
$M = "Circuitry_Machine.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {W*2}, Height: {H*2});
    Background: "{NAME}/Front.png";

    {rows}

    Button #Close {{
      {anchor(275, ROOF + 3, 15, 15)}
      Style: (
        Default: (Background: "Circuitry_Battery/Close.png"),
        Hovered: (Background: "Circuitry_Battery/CloseHovered.png"),
        Pressed: (Background: "Circuitry_Battery/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}
  }}
}}
"""
    (pages / f"{NAME}.ui").write_text(layout, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    save_all(Path(__file__).resolve().parents[3] / "mods/circuitry/src/main/resources/Common/UI/Custom/Pages/Infinite")
