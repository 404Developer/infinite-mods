"""Brass split-flap controller and six-key transmitter. Matching pictures and hit targets."""

from pathlib import Path

from . import pixel as px
from .control_screen import anchor, inset, label, plate
from .pixel import BRASS, COBALT, COPPER, GRAPHITE, RED, STEEL, TEAL
from .screen import LOOKS, box, clear, disc, paste, relief, save, tiled

DISPLAY = "Kinetic_Display_Desk"
REMOTE = "Kinetic_Remote_Desk"
PARTS = "Kinetic_Signal_Desk"
WORDS = "%kinetic.customUI.desk."
GOLD = "#ffdf94"
AQUA = "#88f0e9"
WHITE = "#fff7dc"
DARK = "#341e05"
PANELS = {DISPLAY: (350, 316), REMOTE: (274, 300)}
# Dimensions in painted pixels. The lamps on the keys are lit individually by the world.
CAPS = {
    "Face": (50, 17, COBALT), "Measure": (50, 17, BRASS), "Message": (102, 17, BRASS),
    "Channel": (15, 17, COBALT), "Row": (24, 17, COBALT), "All": (44, 17, COBALT),
    "Write": (46, 18, BRASS), "Erase": (42, 18, RED), "Preset": (125, 19, COBALT),
    "Send": (62, 19, BRASS), "Tune": (26, 17, COBALT), "Rename": (62, 19, BRASS),
}


def cap(kind, look):
    w, h, ramp = CAPS[kind]
    pressed = look == "Pressed"
    shade = (3 if ramp == BRASS else 2) + int(look == "Hovered") - int(pressed)
    key = relief(box(w, h, 2), ramp, tiled(w, h, 8119+w, shade, p=.07),
                 light=1 if pressed else 4, dark=3 if pressed else 1, rim=(ramp, 0))
    if kind not in ("Rename", "Erase", "Write"):
        px.rect(key, GRAPHITE, 0, 3, h-4, w-4, h-3)
        px.rect(key, GRAPHITE, 2, 3, h-4, w-4, h-4)
    return key


def lamp(ramp):
    img = relief(disc(9), GRAPHITE, 2, light=0, dark=3)
    paste(img, relief(disc(7), ramp, 1, light=3, dark=0), 1, 1)
    px.rect(img, ramp, 3, 3, 2, 4, 3)
    return img


def antenna(img, x, y):
    # Telescoping aerial with a knurled copper collar.
    paste(img, plate(5, 17, STEEL, 8153+x, cut=1), x+4, y+3)
    paste(img, relief(disc(7), RED, 2, light=4, dark=1), x+3, y)
    paste(img, plate(13, 8, BRASS, 8225+x), x, y+12)
    for i in range(3):
        px.rect(img, COPPER, 2+i % 2, x+2, y+13+2*i, x+10, y+13+2*i)


def housing(kind):
    w, h = PANELS[kind]
    radio = kind == REMOTE
    img = clear(w, h)
    body = RED if radio else COBALT
    paste(img, plate(w-12, h-41, body, 8203, cut=6), 6, 36)
    paste(img, plate(w, 12, STEEL, 8207, cut=4), 0, h-12)
    paste(img, plate(w-14, 6, BRASS, 8213, 3, 1), 7, h-10)
    for x in (3, w-14):
        paste(img, plate(11, h-51, STEEL, 8218+x, cut=3), x, 40)
        paste(img, plate(7, h-64, body, 8232+x, cut=2), x+2, 46)
        for y in (50, h-27):
            px.screw(img, x+4, y, STEEL)
        for y in range(74, h-39, 8):
            px.rect(img, GRAPHITE, 1, x+2, y, x+8, y+1)
            px.rect(img, STEEL, 2, x+2, y+2, x+8, y+2)
        px.bolt(img, x+2, h-10, BRASS)
    for offset in (19, w-32):
        antenna(img, offset, 0)
    paste(img, plate(w-26, 15, body, 8281, cut=4), 13, 13)
    paste(img, plate(w-4, 26, body, 8287, cut=5), 2, 17)
    paste(img, plate(w-6, 5, BRASS, 8291, 3, 1), 3, 40)
    paste(img, plate(152, 17, BRASS, 8293, 3, 3), w//2-76, 21)
    for x in (w//2-71, w//2+68):
        px.screw(img, x, 28, BRASS)
    for x in range(12, w-11, 21):
        px.rivet(img, x, 41, BRASS)
    # The pair of copper bushings brings the aerial lead into the face.
    for x in (w//2-54, w//2+39):
        paste(img, plate(15, 6, COPPER, 8303+x, 2, 1), x, 11)
        for i in range(2, 14, 3):
            px.rect(img, COPPER, 4, x+i, 12, x+i, 14)
    paste(img, inset(w-30, h-56), 15, 45)
    paste(img, plate(17, 13, BRASS, 8307, 2, 3), 15, 23)
    paste(img, lamp(TEAL if radio else GRAPHITE), 19, 25)
    return img


def glass(w, h):
    img = inset(w, h)
    px.rect(img, GRAPHITE, 0, 2, 2, w-3, h-3)
    px.rect(img, GRAPHITE, 2, 3, 2, w-4, 2)
    return img


def display_face():
    img = housing(DISPLAY)
    for x in (19, 176):
        paste(img, glass(155, 20), x, 47)
    for y in (88, 128, 168, 255):
        px.rect(img, GRAPHITE, 0, 20, y, 329, y)
        px.rect(img, STEEL, 0, 20, y+1, 329, y+1)
    paste(img, glass(263, 21), 19, 188)
    paste(img, glass(47, 21), 284, 188)
    for y in (212, 233):
        paste(img, glass(162, 19), 72, y)
    paste(img, plate(312, 28, BRASS, 8311, 2, 2), 19, 260)
    for i in range(14):
        x = 22 + i*22
        paste(img, plate(20, 23, GRAPHITE, 8323+i, 1, 1), x, 262)
        px.rect(img, GRAPHITE, 0, x+1, 273, x+18, 274)
        for dx in (0, 18):
            px.rect(img, STEEL, 2, x+dx, 272, x+dx+1, 275)
    return img


def remote_face():
    img = housing(REMOTE)
    # Arched carrying handle and waxed copper feed cable.
    paste(img, plate(102, 9, STEEL, 8369, cut=3), 86, 3)
    for x in (87, 179):
        paste(img, plate(8, 11, STEEL, 8371+x, cut=1), x, 6)
        px.bolt(img, x+1, 10, COPPER)
    paste(img, plate(72, 11, GRAPHITE, 8383), 101, 2)
    for i in range(12):
        px.rect(img, GRAPHITE, 3, 105+5*i, 4, 106+5*i, 10)
    paste(img, glass(178, 18), 48, 47)
    for x in (23, 231):
        paste(img, plate(20, 14, STEEL, 8417+x), x, 49)
        for i in range(4):
            px.rect(img, GRAPHITE, 1, x+3+i*4, 52, x+4+i*4, 59)
    for i in range(6):
        paste(img, glass(34, 19), 153, 67+21*i)
    paste(img, plate(236, 4, COPPER, 8429, cut=1), 19, 194)
    paste(img, glass(163, 20), 22, 253)
    return img


def light(name, path, x, y, w, h):
    return f"""Group #{name} {{
      {anchor(x, y, w, h)}
      Background: "{PARTS}/{path}.png";
      Visible: false;
    }}"""


def button(name, kind, word, x, y, indicator="", dynamic="", size=15):
    w, h, ramp = CAPS[kind]
    path = f"{PARTS}/{kind}"
    text = label(word, 1, -1 if indicator else 0, w-2, h-1, size, DARK if ramp == BRASS else WHITE,
                 f" #{dynamic}" if dynamic else "")
    led = light(indicator, "Live" if ramp == COBALT else "Press", 3, h-4, w-6, 2) if indicator else ""
    children = "\n      ".join(part.replace("\n", "\n  ") for part in (text, led) if part)
    return f"""Button #{name} {{
      {anchor(x, y, w, h)}
      Style: (
        Default: (Background: "{path}.png"),
        Hovered: (Background: "{path}Hovered.png"),
        Pressed: (Background: "{path}Pressed.png"),
        Sounds: $C.@ButtonSounds
      );
      {children}
    }}"""


def field(name, hint, x, y, w, limit):
    return f"""TextField #{name} {{
      {anchor(x, y, w, 15)}
      Padding: (Left: 6, Right: 32);
      Decoration: (Default: (
        ClearButtonStyle: (
          Texture: (TexturePath: "Kinetic_Motor_Speed/Close.png"),
          HoveredTexture: (TexturePath: "Kinetic_Motor_Speed/CloseHovered.png"),
          PressedTexture: (TexturePath: "Kinetic_Motor_Speed/ClosePressed.png"),
          Width: 20, Height: 20, Side: Right, Offset: 6
        )
      ));
      Style: (FontSize: 16, TextColor: {WHITE});
      PlaceholderStyle: (FontSize: 15, TextColor: #a3c6c5);
      PlaceholderText: {WORDS}{hint};
      MaxLength: {limit};
    }}"""


def display():
    yield light("Online", "Online", 19, 25, 9, 9)
    yield label("", 21, 48, 151, 18, 16, GOLD, " #Source")
    yield label("", 178, 48, 151, 18, 16, AQUA, " #LiveValue")
    for i in range(6):
        yield button(f"Side{i}", "Face", WORDS+f"side{i}", 20+52*i, 69, f"SideLit{i}")
    for i in range(11):
        yield button(f"Mode{i}", "Measure", "", 20+52*(i % 6), 91+19*(i//6), f"ModeLit{i}", f"ModeText{i}", 14)
    yield button("Modes", "Face", "", 280, 110, dynamic="ModePage", size=14)
    yield label(WORDS+"channel", 19, 131, 51, 17, 15, GOLD)
    yield button("Rows", "All", WORDS+"row", 20, 150, size=14)
    for i in range(1, 17):
        yield button(f"Ch{i}", "Channel", str(i), 73+16*(i-1), 131, f"Tuned{i}", size=14)
    yield button("Line0", "All", WORDS+"all", 73, 150, "LineLit0")
    for i in range(1, 9):
        yield button(f"Line{i}", "Row", "", 122+26*(i-1), 150, f"LineLit{i}", f"LineText{i}")
    yield label(WORDS+"legend", 20, 171, 310, 15, 16, GOLD)
    yield field("Edit", "message", 22, 191, 257, 96)
    yield label("", 286, 190, 43, 17, 14, AQUA, " #Count")
    for i, (word, name, suffix) in enumerate((("normal", "Normal", ""), ("high", "High", "High"))):
        y = 212+21*i
        yield label(WORDS+word, 19, y, 51, 19, 15, GOLD)
        yield label("", 74, y, 158, 19, 15, AQUA, " #"+name)
        yield button("Write"+suffix, "Write", WORDS+"set", 239, y)
        yield button("Erase"+suffix, "Erase", WORDS+"clear", 289, y)
    for i in range(14):
        yield label("", 23+22*i, 262, 18, 22, 27, AQUA, f" #Flap{i}")
    yield label(WORDS+"hint", 18, 288, 314, 15, 15, WHITE)


def remote():
    yield label("", 50, 47, 174, 18, 17, AQUA, " #Active")
    for i in range(6):
        y = 67+21*i
        yield button(f"Key{i}", "Preset", "", 22, y, f"Chosen{i}", f"KeyText{i}", 17)
        yield label("", 154, y, 32, 19, 19, GOLD, f" #Frequency{i}")
        yield button(f"Send{i}", "Send", WORDS+"send", 190, y, f"Sending{i}")
    yield label(WORDS+"tuning", 18, 198, 238, 15, 15, WHITE)
    for i in range(16):
        yield button(f"Ch{i+1}", "Tune", str(i+1), 22+29*(i % 8), 214+19*(i//8), f"Tuned{i+1}")
    yield field("NameField", "name", 25, 256, 157, 12)
    yield button("Rename", "Rename", WORDS+"rename", 190, 253)
    yield label(WORDS+"controls", 19, 273, 236, 15, 15, GOLD)


def pair_panel():
    from .routing_screen import grid
    yield label(WORDS + "pair", 12, 8, 272, 19, 19, GOLD)
    for i, name in enumerate(("First", "Second")):
        x = 18 + 136*i
        yield button(name, "Preset", WORDS + name.lower(), x, 31, name + "Active")
        yield grid("Sample" + str(i), x + 48, 54)
        yield label("", x - 2, 82, 129, 16, 15, AQUA, " #" + name + "Name")
    yield label(WORDS + "sample", 8, 100, 282, 14, 14, WHITE)
    yield grid("Storage", 15, 118, 9, 118)
    yield grid("Hotbar", 15, 244, 9)
    yield label(WORDS + "restore", 8, 278, 282, 14, 14, GOLD)


def save_all(folder):
    parts = folder / PARTS
    for kind in CAPS:
        for look in LOOKS:
            save(cap(kind, look), parts / f"{kind}{look}@2x.png")
    save(px.fill(4, 2, TEAL, 3), parts / "Live@2x.png")
    save(px.fill(4, 2, RED, 3), parts / "Press@2x.png")
    save(lamp(TEAL), parts / "Online@2x.png")
    write_layouts(folder, True)


def write_layouts(folder, artwork=False):
    parts = folder / PARTS
    for name, title, front, controls in (
        (DISPLAY, "displayTitle", display_face, display),
        (REMOTE, "remoteTitle", remote_face, remote),
    ):
        w, h = PANELS[name]
        if artwork:
            save(front(), parts / f"{name}@2x.png")
        heading = label(WORDS+title, w//2-64, 21, 128, 16, 19, DARK)
        rows = "\n\n    ".join(controls())
        ui = f"""// tools/art/infinite_art/signal_desk_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {w*2}, Height: {h*2});
    Background: "{PARTS}/{name}.png";

    {heading}

    {rows}

    Button #Close {{
      {anchor(w-33, 22, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}
  }}
}}
"""
        if name == REMOTE:
            keys = "\n\n      ".join(pair_panel())
            ui = ui.replace(f"Anchor: (Width: {w*2}, Height: {h*2});", f"""Anchor: (Width: {(w+304)*2}, Height: {h*2});
    Group {{
      LayoutMode: Full;
      {anchor(0, 0, w, h)}""", 1)
            ui = ui.removesuffix("  }\n}\n") + f"""    }}
    Group {{
      LayoutMode: Full;
      {anchor(w + 6, 0, 298, h)}
      Background: #102942;
      {keys}
    }}
  }}
}}
"""
        (folder / f"{name}.ui").write_text(ui, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    save_all(Path(__file__).resolve().parents[3] / "mods/kinetic/src/main/resources/Common/UI/Custom/Pages/Infinite")
