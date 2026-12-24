"""Large battery instruments. Run python -m tools.art.infinite_art.bank_screen at the repo root."""

from __future__ import annotations

from pathlib import Path

from . import pixel as px
from .battery_screen import board, pillar
from .machine_screen import LID, STRIP, digit_x, front as machine_front
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import LOOKS, box, clear, disc, paste, relief, save, symbol, well
from .solar_screen import anchor, glass, lamp, plate

NAME = "Circuitry_Large_Battery"
W, H = 300, 356
SPAN, ROOF = 256, 58
FRAMES = 16
DIGITS, CELLS = 9, 22
COLUMNS, LEVELS = 30, 8
GRAPH_X, ZERO = 78, 196
SIDES_Y = 291
WORDS = "%circuitry.customUI."


# --- Twin stacks and the bus between them ----------------------------------------------------

BOLT = (
    ".......####.",
    "......####..",
    ".....####...",
    "....####....",
    "...#####....",
    "..#####.....",
    ".###########",
    "############",
    ".....######.",
    ".....#####..",
    "....#####...",
    "....####....",
    "...####.....",
    "...###......",
    "..##........",
    "..#.........",
)


def insulator():
    cap = plate(9, 8, AMBER, cut=1)
    paste(cap, well(5, 4, FRAME, 1, (AMBER, 0), (AMBER, 4)), 2, 2)
    return cap


def stack(frame):
    """The glass sleeves carry a band of light upward through the six cells."""
    img = clear(58, ROOF)
    for x in (12, 35):
        paste(img, plate(11, 8, FRAME), x, 0)
        paste(img, lamp(7, 4, AMBER), x + 2, 1)
    paste(img, plate(46, 51, FRAME, cut=3), 6, 5)
    paste(img, plate(40, 44, DEEP_TEAL), 9, 10)
    for x in (5, 45):
        paste(img, plate(8, 44, PEARL, 3), x, 9)
        for y in (15, 43):
            px.screw(img, x + 3, y)
        for y in (22, 34):
            paste(img, plate(10, 5), x - 1, y)
    # Each cell has a dark seal and three ribs in the glass. The travelling band wraps at the top.
    for row in range(6):
        y = 44 - 6 * row
        phase = (frame - 1 - row * 2) % FRAMES
        glow = (2, 3, 3, 2)[phase] if phase < 4 else 1
        paste(img, plate(30, 6, FRAME, 1), 14, y)
        for x in (16, 25, 34):
            col = EMERALD if frame else DEEP_TEAL
            tone = glow if frame else 0
            pane = relief(box(8, 4), col, tone, light=tone + 1, dark=max(0, tone - 1))
            px.rect(pane, col, tone + 1, 1, 1, 2, 2)
            px.put(pane, col, tone + 2, 1, 1)
            paste(img, pane, x, y + 1)
    for y in (5, 50):
        paste(img, plate(54, 8, PEARL, 3, 2), 2, y)
        for x in (2, 47):
            paste(img, insulator(), x, y)
        paste(img, plate(26, 6), 16, y + 1)
        paste(img, lamp(20, 4, EMERALD if frame else DEEP_TEAL), 19, y + 2)
    return img


def header(frame):
    img = clear(SPAN, ROOF)
    paste(img, plate(230, 10, cut=2), 13, 49)
    paste(img, plate(200, 10, PEARL, 2, 2), 28, 42)
    tower = stack(frame)
    for side in (img, img[:, ::-1]):
        # Two cable runs terminate at the outer lugs. The inner bus feeds each stack.
        for x, y in ((10, 26), (18, 18)):
            paste(side, plate(9, 51 - y, cut=2), x, y)
            paste(side, plate(28, 8, cut=2), x, y)
            paste(side, plate(13, 7, PEARL, 2), x - 2, 39)
        paste(side, plate(50, 13), 75, 27)
        paste(side, well(40, 7, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4)), 78, 30)
        for segment in range(7):
            distance = (frame - 1 - 2 * segment) % FRAMES
            tone = max(0, 3 - distance) if frame else 0
            x = 105 - 4 * segment
            px.rect(side, EMERALD if frame else DEEP_TEAL, tone + 1, x, 31, x + 2, 32)
            px.rect(side, EMERALD if frame else DEEP_TEAL, tone, x, 33, x + 2, 34)
        for x in (87, 99):
            paste(side, plate(9, 13, PEARL, 2), x, 39)
            px.screw(side, x + 3, 44)
    for x in (27, SPAN - 27 - 58):
        paste(img, tower, x, 0)

    # A recessed lightning emblem and a stepped crown over the nameplate.
    paste(img, plate(58, 14, PEARL, 3, 2), 99, 45)
    paste(img, plate(44, 32, FRAME, 2, 4), 106, 20)
    paste(img, plate(36, 11, PEARL, 3, 2), 110, 14)
    paste(img, plate(28, 8, cut=2), 114, 10)
    paste(img, lamp(20, 5, EMERALD if frame else DEEP_TEAL), 118, 11)
    paste(img, relief(disc(34), PEARL, 2, light=4, dark=0, rim=(FRAME, 0)), 111, 17)
    paste(img, relief(disc(28), FRAME, 1, light=0, dark=4), 114, 20)
    paste(img, relief(disc(24), DEEP_TEAL, 0, light=1, dark=2), 116, 22)
    paste(img, symbol(BOLT, EMERALD if frame else DEEP_TEAL, (4, 3, 1)), 122, 26)
    for x in (103, 151):
        px.screw(img, x, 49)
    paste(img, plate(38, 5), 109, 51)
    for i in range(8):
        tone = 3 if frame and (frame - 1) // 2 == i else 1
        px.rect(img, EMERALD if frame else FRAME, tone, 113 + 4 * i, 52, 114 + 4 * i, 53)
    return img


# --- The fixed face and lamps -----------------------------------------------------------------


def lens(w, h, colour):
    img = relief(box(w, h), colour, 2, light=3, dark=1)
    px.put(img, colour, 4, 1, 0)
    return img


def addon(bit):
    """Front and rear sockets as seen from the front. Bits 0 and 1 sit below 2 and 3."""
    return 129 + (bit // 4) * 77 + (bit % 2) * 18, 271 - (bit // 2 % 2) * 14


def cartridge(lit):
    img = plate(16, 12, PEARL if lit else FRAME, 2)
    paste(img, well(12, 10, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4)), 2, 1)
    if lit:
        for x in (4, 7, 10):
            paste(img, lens(2, 6, EMERALD), x, 3)
    else:
        for x in (5, 9):
            px.rect(img, FRAME, 3, x, 5, x + 1, 6)
    return img


def limit_key(up, look):
    """A raised graphite switch with a pearl sign. The rim lights when pointed at."""
    pressed = look == "Pressed"
    face = relief(box(15, 15, 2), FRAME, 1 if pressed else 2,
                  light=0 if pressed else 4, dark=3 if pressed else 1,
                  rim=(EMERALD, 2) if look == "Hovered" else (FRAME, 0))
    mark = ("...###...",) * 3 if up else ()
    sign = mark + ("#########",) * 3 + mark
    return paste(face, symbol(sign, PEARL, (4, 3, 1)), 3, (3 if up else 6) + int(pressed))


def instruments(img):
    paste(img, glass(232, 58), 34, 92)
    px.rect(img, DEEP_TEAL, 1, 179, 98, 179, 143)
    px.rect(img, DEEP_TEAL, 1, 184, 121, 258, 121)
    paste(img, well(135, 11, FRAME, 0, (FRAME, 0), (DEEP_TEAL, 2), 1), 40, 134)
    for col in range(CELLS):
        paste(img, relief(box(5, 7), DEEP_TEAL, 1, light=2, dark=0), 42 + 6 * col, 136)

    # The net graph is centred on zero. Each vertical division spans five seconds.
    paste(img, glass(232, 86), 34, 152)
    px.rect(img, DEEP_TEAL, 1, 41, 169, 258, 169)
    paste(img, well(184, 53, FRAME, 1, (FRAME, 0), (DEEP_TEAL, 2)), GRAPH_X - 2, ZERO - 26)
    for col in range(0, COLUMNS, 5):
        x = GRAPH_X + col * 6 - 1
        px.rect(img, FRAME, 2, x, ZERO - 24, x, ZERO + 24)
    for y in (ZERO - 24, ZERO - 12, ZERO + 12, ZERO + 24):
        for x in range(GRAPH_X, GRAPH_X + COLUMNS * 6, 3):
            px.put(img, FRAME, 2, x, y)
    px.rect(img, DEEP_TEAL, 3, GRAPH_X - 1, ZERO, 257, ZERO)
    for x in range(GRAPH_X - 1, 258, 30):
        px.rect(img, PEARL, 0, x, ZERO - 1, x, ZERO + 1)

    paste(img, glass(232, 47), 34, 240)
    paste(img, well(59, 20, FRAME, 1, (FRAME, 0), (DEEP_TEAL, 2), 2), 42, 259)
    for x in (108, 184):
        px.rect(img, DEEP_TEAL, 1, x, 246, x, 280)
    for bit in range(8):
        paste(img, cartridge(False), *addon(bit))


def front():
    img = clear(W, H)
    # Align the shared lid, close button and six mode buttons with the rest of the workshop.
    casing = machine_front(None, lambda _: None)
    paste(img, casing[LID[0]:STRIP], 0, ROOF)
    for x in (9, W - 26):
        paste(img, pillar(253, 3143 + x), x, 85)
    paste(img, plate(250, 253), 25, 85)
    paste(img, well(244, 250, DEEP_TEAL, 2, (FRAME, 0), (DEEP_TEAL, 4)), 28, 87)
    paste(img, board(240, 246), 30, 89)
    instruments(img)
    paste(img, plate(W, 20, cut=2), 0, H - 20)
    paste(img, well(254, 14, FRAME, 1, (FRAME, 0), (FRAME, 4), 1), 23, H - 17)
    for x in (6, W - 18):
        paste(img, plate(12, 12, AMBER, 2, 2), x, H - 16)
        paste(img, well(8, 8, FRAME, 1, (AMBER, 0), (AMBER, 4)), x + 2, H - 14)
        px.rivet(img, x + 5, H - 11, FRAME)
    return img


# --- Layout -----------------------------------------------------------------------------------


def picture(name, texture, x, y, w, h):
    return f"""Group #{name} {{
      {anchor(x, y, w, h)}
      Background: "{NAME}/{texture}.png";
      Visible: false;
    }}"""


def label(name, x, y, w, h, size=15, colour="#d6d8da", align="Center", text="", hidden=False):
    value = text if text.startswith("%") else f'"{text}"'
    alignment = f"HorizontalAlignment: {align}, " if align else ""
    visible = "\n      Visible: false;" if hidden else ""
    return f"""Label #{name} {{
      {anchor(x, y, w, h)}
      Style: (FontSize: {size}, RenderBold: true, TextColor: {colour}, {alignment}VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
      Text: {value};{visible}
    }}"""


def column():
    """One second of history. The zero row is always visible on the glass."""
    parts = []
    middle = LEVELS * 3
    for level in range(1, LEVELS + 1):
        for sign, y in (("Gain", middle - 3 * level), ("Loss", middle + 3 * level - 1)):
            parts.append(picture(sign + str(level), sign, 0, y, 5, 2).replace("\n    ", "\n  "))
    bars = "\n  ".join(parts)
    return f"""@Column = Group {{
  @Left = 0;
  LayoutMode: Full;
  Anchor: (Left: @Left, Top: {(ZERO-middle)*2}, Width: 10, Height: {(2*middle+1)*2});

  {bars}
}};"""


def digits():
    parts = []
    for i in range(DIGITS):
        x = digit_x(i, DIGITS, 42)
        parts.append(f"$M.@Digit #Digit{i+1} {{\n        @Left = {x*2};\n      }}")
        if i in (3, 6):
            comma = "Comma2" if i == 3 else "Comma"
            parts.append(f"$M.@Comma #{comma} {{\n        @Left = {(x-5)*2};\n      }}")
    rows = "\n      ".join(parts)
    return f"""Group #Digits {{
      LayoutMode: Full;
      {anchor(0, ROOF - LID[0], 175, 80)}
      Visible: false;
      {rows}
    }}"""


def sides():
    buttons = []
    for i, side in enumerate(("Top", "Bottom", "Left", "Right", "Front", "Back")):
        buttons.append(f"""$M.@Side #{side}Side {{
        @Name = {WORDS}sides.{side.lower()};
        @Left = {68 + 78*i};
      }}""")
    rows = "\n      ".join(buttons)
    return f"""Group {{
      LayoutMode: Full;
      {anchor(0, SIDES_Y - 142, W, 184)}
      {rows}
    }}"""


def arrow(control, direction, x, y):
    name = "Limit" + direction
    return f"""Button #{control}{direction} {{
      {anchor(x, y, 15, 15)}
      Style: (
        Default: (Background: "{NAME}/{name}.png"),
        Hovered: (Background: "{NAME}/{name}Hovered.png"),
        Pressed: (Background: "{NAME}/{name}Pressed.png"),
        Sounds: $C.@ButtonSounds
      );
    }}"""


def controls():
    for i in range(FRAMES + 1):
        name = f"Top{i or 'Idle'}"
        yield picture(name, name, 22, 0, SPAN, ROOF)
    yield f"""Group {{
      LayoutMode: Full;
      {anchor(0, ROOF - LID[0], W, 41)}
      $M.@Title {{
        @Text = {WORDS}bank.title;
      }}
      $M.@NameplateButton #OpenHistory {{ @Text = %circuitry.customUI.history.open; }}
      $M.@Close #Close {{}}
    }}"""
    yield digits()
    yield label("Exact", 42, 98, 131, 19, 32, "#8aeea8", "End", hidden=True)
    yield label("Percent", 42, 119, 39, 13, 17, "#8aeea8", "")
    yield label("Capacity", 81, 119, 92, 13, 16, "#dcffde", "End")
    for i in range(CELLS):
        yield picture(f"Cell{i+1}", "Cell", 42 + 6 * i, 136, 5, 7)
    for name, y, colour in (("In", 96, "#8aeea8"), ("Out", 108, "#ffc85b")):
        yield label(name + "Label", 184, y, 15, 12, 14, colour, "", WORDS + "battery." + name.lower())
        yield label(name, 199, y, 60, 12, 14, "#e6e8ea", "End")
    yield "$M.@LimitMode #LimitMode {}"
    yield label("Limit", 200, 131, 43, 15, 16, "#e6e8ea")
    yield arrow("Limit", "Down", 184, 131)
    yield arrow("Limit", "Up", 244, 131)
    yield """Group #Overview {
      LayoutMode: Full;
      Anchor: (Left: 0, Top: 0, Width: 600, Height: 712);
      Visible: false;"""
    yield from overview()
    yield "}"
    yield """Group #Charging {
      LayoutMode: Full;
      Anchor: (Left: 0, Top: 302, Width: 600, Height: 370);
      Visible: false;
      Group { Anchor: (Left: 20, Top: 0, Width: 560, Height: 370); Background: #15232f; }
      $M.@MachineSlot #Socket { @Left = 32; @Top = 4; }
      $M.@NameplateButton #SocketMode {
        @Left = 462; @Top = 16;
        TooltipText: %circuitry.customUI.battery.socketTip;
      }
      Label {
        Anchor: (Left: 108, Top: 8, Width: 348, Height: 24);
        Style: (FontSize: 16, RenderBold: true, TextColor: #8aeea8, VerticalAlignment: Center, ShrinkTextToFit: true);
        Text: %circuitry.customUI.bank.chargeEquipment;
      }
      Label {
        Anchor: (Left: 108, Top: 34, Width: 348, Height: 24);
        Style: (FontSize: 14, TextColor: #d6d8da, VerticalAlignment: Center, ShrinkTextToFit: true);
        Text: %circuitry.customUI.bank.crystal;
      }
      $M.@Pockets #Storage { @Top = 68; @Height = 236; }
      $M.@Pockets #Hotbar { @Top = 308; @Height = 56; }
    }"""
    yield """Button #ToggleSocket {
      Anchor: (Left: 50, Top: 678, Width: 126, Height: 28);
      Style: (
        Default: (Background: #1b5b60),
        Hovered: (Background: #267b7d),
        Pressed: (Background: #0c454a),
        Sounds: $C.@ButtonSounds
      );
      Label #SwitchLabel {
        Anchor: (Left: 4, Top: 2, Width: 118, Height: 24);
        Style: (FontSize: 14, RenderBold: true, TextColor: #dcffde, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true);
        Text: "";
      }
    }"""
    yield label("Hint", 91, H - 17, 184, 14, 14)


def overview():
    yield arrow("Window", "Down", 86, 154)
    yield arrow("Window", "Up", 136, 154)

    yield label("History", 41, 156, 43, 12, 15, "#d6d8da", "", WORDS + "bank.history")
    yield label("Window", 102, 156, 33, 12, 14, "#e6e8ea", text="30 s")
    yield label("Net", 154, 156, 104, 12, 16, "#e6e8ea", "End")
    yield label("Upper", 38, 171, 37, 11, 12, "#8aeea8", "End")
    yield label("Zero", 38, 190, 37, 11, 12, "#b7bcc2", "End", "0")
    yield label("Lower", 38, 210, 37, 11, 12, "#ffc85b", "End")
    for age in range(COLUMNS):
        x = GRAPH_X + (COLUMNS - 1 - age) * 6
        yield f"@Column #Bar{age+1} {{\n      @Left = {x*2};\n    }}"
    for i in range(3):
        yield label(f"Time{i+1}", GRAPH_X - 10 + 60 * i, 223, 21, 10, 12, "#b7bcc2", text=f"-{30 - 10*i} s")
    yield label("Now", 231, 223, 27, 10, 12, "#dcffde", "End", WORDS + "bank.now")

    yield label("Addons", 41, 246, 60, 12, 15, text=WORDS + "bank.addons")
    yield label("Count", 44, 259, 55, 20, 21, "#8aeea8")
    for side, x in (("Front", 113), ("Back", 190)):
        yield label(side + "Label", x, 245, 66, 11, 14, text=WORDS + "sides." + side.lower())
    for bit in range(8):
        yield picture(f"Addon{bit+1}", "Addon", *addon(bit), 16, 12)
    yield sides()


def save_all(pages):
    folder = pages / NAME
    save(front(), folder / "Front@2x.png")
    save(cartridge(True), folder / "Addon@2x.png")
    save(lens(5, 7, EMERALD), folder / "Cell@2x.png")
    save(lens(5, 2, EMERALD), folder / "Gain@2x.png")
    save(lens(5, 2, AMBER), folder / "Loss@2x.png")
    for look in LOOKS:
        save(limit_key(False, look), folder / f"LimitDown{look}@2x.png")
        save(limit_key(True, look), folder / f"LimitUp{look}@2x.png")
    for frame in range(FRAMES + 1):
        save(header(frame), folder / f"Top{frame or 'Idle'}@2x.png")

    (pages / f"{NAME}.ui").write_text(layout(), encoding="utf-8", newline="\n")


def layout():
    rows = "\n\n    ".join(controls())
    return f"""// tools/art/infinite_art/bank_screen.py
$C = "../../Common.ui";
$M = "Circuitry_Machine.ui";

{column()}

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {W*2}, Height: {H*2});
    Background: "{NAME}/Front.png";

    {rows}
  }}
}}
"""


if __name__ == "__main__":
    save_all(Path(__file__).resolve().parents[3] / "mods/circuitry/src/main/resources/Common/UI/Custom/Pages/Infinite")
