"""The two blocks for operators: the Command Relay runs a command, the Prefab Relay saves or loads a build.
A locked lid on both, and on their sides a page of script or a small house between corner marks. Also draws
their screens.

    python tools/art/signal_operator.py
"""

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.control_screen import anchor
from infinite_art.model import Box, Model, write_json
from infinite_art.screen import box, clear, paste, relief, save, tiled, well

OUT = b.SIGNALS / "Common/Blocks/Infinite/Signals"
ITEMS = b.SIGNALS / "Server/Item/Items/Infinite"
PAGES = b.SIGNALS / "Common/UI/Custom/Pages/Infinite"
SHEET = "Signals_Operator"

SCRIPT = ("#...........",
          "##..........",
          ".##.........",
          "..##........",
          "..##........",
          ".##.........",
          "##...#######",
          "#....#######",
          "............")
HOUSE = ("##........##",
         "#....##....#",
         "....####....",
         "...######...",
         "..########..",
         "...##..##...",
         "...##..##...",
         "#..##..##..#",
         "##........##")
LOCK = ("..####..",
        ".##..##.",
        ".#....#.",
        "########",
        "###..###",
        "###..###",
        "####.###",
        "########")


def stamp(img, rows, ramp, tone, x, y, size=1):
    for j, row in enumerate(rows):
        for i, mark in enumerate(row):
            if mark == "#":
                top = j == 0 or rows[j - 1][i] != "#"
                img[y + j * size:y + (j + 1) * size, x + i * size:x + (i + 1) * size, :3] = ramp(tone + top)


@b.painter
def casing(face, w, h, seed, part, kind, live):
    img = px.image(px.CARBON, tiled(w, h, seed % 97 + 11, 3, tw=8, th=6, p=.2))
    px.border(img, px.CARBON, 0, 0, w - 1, h - 1, 5, 4, 1, 1)
    for x in (2, w - 5):
        for y in (2, h - 5):
            img[y:y + 3, x:x + 3, :3] = px.CERAMIC(2)
            img[y, x:x + 3, :3] = px.CERAMIC(4)
            img[y + 1, x + 1, :3] = px.CERAMIC(0)
    if part == "base":
        return img
    if part == "lid":
        # A lock under a pale frame: nobody else may open it.
        px.inset(img, px.CARBON, 7, 7, w - 8, h - 8, 1, 5)
        img[8:h - 8, 8:w - 8, :3] = px.CARBON(1)
        img[8:h - 8:4, 8:w - 8, :3] = px.CARBON(2)
        stamp(img, LOCK, px.HONEY, 7, w // 2 - 8, h // 2 - 8, 2)
        return img
    px.inset(img, px.CARBON, 3, 8, w - 4, h - 9, 0, 5)
    img[9:h - 9, 4:w - 4, :3] = px.CARBON(1)
    img[9:h - 9:3, 4:w - 4, :3] = px.CARBON(0)
    rows = SCRIPT if kind == "Command" else HOUSE
    ramp, tone = (px.SCARLET, 5 if live else 2) if kind == "Command" else (px.CERAMIC, 4 if live else 1)
    stamp(img, rows, ramp, tone, w // 2 - 6, h // 2 - 4)
    # The input lamp, on every side.
    img[3:6, w // 2 - 5:w // 2 + 5, :3] = px.CARBON(0)
    img[4, w // 2 - 4:w // 2 + 4, :3] = px.SCARLET(5 if live else 1)
    img[h - 6:h - 4, 8:w - 8:3, :3] = px.CARBON(0)
    return img


def relay(kind, live):
    side = casing("side", kind, live)
    faces = {"top": casing("lid", kind, live), "bottom": casing("base", kind, live),
             **{face: side for face in ("front", "back", "left", "right")}}
    return Model([Box("Case", (0, 16, 0), size=(32, 32, 32), paint=faces, shading="fullbright" if live else "standard")])


# --- Screens -------------------------------------------------------------------------------------
# Half the size of the game's units, like the other screens.
WIDTH, KEY = 300, (48, 20)


def pieces():
    """Small pictures that stretch in the middle, as the game has little room left for menu art."""
    panel = relief(box(24, 24, 4), px.CARBON, 2, light=5, dark=0, rim=(px.CARBON, 0))
    title = relief(box(16, 18, 2), px.CERAMIC, 2, light=4, dark=0)
    lock = clear(8, 8)
    for j, row in enumerate(LOCK):
        for i, mark in enumerate(row):
            if mark == "#":
                lock[j, i, :3], lock[j, i, 3] = px.CARBON(1), 1
    bolt = clear(5, 5)
    px.bolt(bolt, 0, 0, px.CERAMIC)
    vent = clear(29, 4)
    for x in range(0, 29, 4):
        px.rect(vent, px.CARBON, 0, x, 0, x + 1, 3)
        px.rect(vent, px.CARBON, 4, x + 2, 0, x + 2, 3)
    for img in (bolt, vent):
        img[..., 3] = img[..., :3].any(axis=2)
    return {"Panel": panel, "Title": title, "Lock": lock, "Bolt": bolt, "Vent": vent,
            "Well": well(12, 12, px.CARBON, 1, (px.CARBON, 0), (px.CARBON, 5), 1)}


def picture(name, x, y, w, h, border=0):
    look = f'(TexturePath: "{SHEET}/{name}.png", Border: {border})' if border else f'"{SHEET}/{name}.png"'
    return f"""Group {{
      {anchor(x, y, w, h)}
      Background: {look};
    }}"""


def key(look, w=KEY[0], h=KEY[1]):
    base = {"": 2, "Hovered": 3, "Pressed": 1}[look]
    return relief(box(w, h, 2), px.CERAMIC, tiled(w, h, 71 + w, base, p=.08), light=1 if look == "Pressed" else 4, dark=0, rim=(px.CARBON, 0))


def cross(look):
    img = key(look, 14, 14)
    for i in range(4, 10):
        for x in (i, 13 - i):
            img[i, x, :3] = px.SCARLET(2)
    return img


def text(words, x, y, w, h, size=15, colour="#d9e7f3", name="", align="Center"):
    value = words if words.startswith("%") else f'"{words}"'
    return f"""Label{name} {{
      {anchor(x, y, w, h)}
      Style: (FontSize: {size}, RenderBold: true, TextColor: {colour}, HorizontalAlignment: {align}, VerticalAlignment: Center);
      Text: {value};
    }}"""


def pressable(name, picture, x, y, w, h, words=None, live=False):
    word = "" if words is None else text(words, 0, -1, w, h, 15, "#111925", f" #{name}Text" if live else "")
    return f"""Button #{name} {{
      {anchor(x, y, w, h)}
      Style: (
        Default: (Background: "{SHEET}/{picture}.png"),
        Hovered: (Background: "{SHEET}/{picture}Hovered.png"),
        Pressed: (Background: "{SHEET}/{picture}Pressed.png"),
        Sounds: $C.@{"ButtonsCancel" if name == "Close" else "ButtonSounds"}
      );
      {word}
    }}"""


def field(name, x, y, w, h, most, hint):
    return f"""TextField #{name} {{
      {anchor(x, y, w, h)}
      Padding: (Left: 10, Right: 10);
      Style: (FontSize: 17, TextColor: #f2f8ff);
      PlaceholderStyle: (FontSize: 15, TextColor: #8297aa);
      PlaceholderText: %signals.customUI.operator.{hint};
      MaxLength: {most};
    }}"""


def layout(kind):
    word = "%signals.customUI.operator."
    low = 60 if kind == "Command" else 102
    rows = [picture("Title", 6, 6, WIDTH - 12, 18, 6), picture("Lock", 13, 11, 8, 8), text(word + kind.lower(), 26, 6, WIDTH - 60, 17, 17, "#111925"), pressable("Close", "Cross", WIDTH - 24, 8, 14, 14)]
    if kind == "Command":
        wells = [(10, 30, 280, 24)]
        rows.append(field("Entry", 12, 31, 276, 22, 1024, "entry"))
    else:
        wells = [(10, 30, 176, 24), (10, 72, 134, 24), (154, 72, 136, 24)]
        rows += [field("Entry", 12, 31, 172, 22, 200, "name"), field("Offset", 12, 73, 130, 22, 20, "offset"),
                 field("Size", 156, 73, 132, 22, 20, "size"),
                 text(word + "offset", 12, 57, 130, 14, 14), text(word + "size", 156, 57, 132, 14, 14),
                 pressable("Mode", "Key", 190, 32, *KEY, "", True), pressable("Turn", "Key", 241, 32, *KEY, "", True)]
    rows += [pressable("Apply", "Key", 10, low, *KEY, word + "apply"), pressable("Run", "Key", 62, low, *KEY, word + "run"),
             f"""Group #Good {{
      {anchor(117, low + 6, 8, 8)}
      Background: "{SHEET}/Good.png";
      Visible: false;
    }}""", text("", 130, low - 1, 158, 22, 14, "#f2f8ff", " #Notice", "Start").replace("RenderBold: true", "Wrap: true")]
    height = low + 30
    frame = [picture("Well", *place, 4) for place in (*wells, (115, low + 4, 12, 12))]
    frame += [picture("Bolt", x, height - 9, 5, 5) for x in (4, WIDTH - 9)] + [picture("Vent", WIDTH // 2 - 15, height - 7, 29, 4)]
    body = "\n\n    ".join(frame + rows)
    (PAGES / f"Signals_{kind}_Relay.ui").write_text(f"""// tools/art/signal_operator.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {WIDTH * 2}, Height: {height * 2});
    Background: (TexturePath: "{SHEET}/Panel.png", Border: 12);

    {body}
  }}
}}
""", encoding="utf-8", newline="\n")


def build_relays():
    old, b._made[0] = b._made[0], 47500
    try:
        for kind in ("Command", "Prefab"):
            item, looks = f"Signals_{kind}_Relay", {}
            for live in (False, True):
                name = f"{kind}_Relay" + ("_On" if live else "")
                model = relay(kind, live)
                model.pack()
                b.write_report(name, model, px.SIGNALS)
                model.save(OUT / f"{name}.blockymodel", OUT / f"{name}.png")
                if not live:
                    b.save_png(b.render_icon(model), b.SIGNALS / f"Common/Icons/ItemsGenerated/{item}.png")
                looks[live] = {"CustomModel": f"Blocks/Infinite/Signals/{name}.blockymodel",
                               "CustomModelTexture": [{"Texture": f"Blocks/Infinite/Signals/{name}.png", "Weight": 1}]}
            # Nothing can dig it, like bedrock. Operators remove it in creative mode.
            write_json(ITEMS / f"{item}.json", {
                "TranslationProperties": {k: f"signals.items.{item}.{k.lower()}" for k in ("Name", "Description")},
                "Categories": ["Infinite.Signals"], "Icon": f"Icons/ItemsGenerated/{item}.png", "PlayerAnimationsId": "Block",
                "BlockType": {
                    "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **looks[False],
                    "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#263446",
                    "BlockEntity": {"Components": {"InfiniteSignalOperator": {}}},
                    "InteractionHint": "signals.interactionHints.operator",
                    "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "OpenCustomUI", "Page": {"Id": "Signals_Operator"}}]}},
                    "State": {"Definitions": {"On": looks[True]}}}})
            layout(kind)
        for name, img in pieces().items():
            save(img, PAGES / SHEET / f"{name}@2x.png")
        for look in ("", "Hovered", "Pressed"):
            save(key(look), PAGES / SHEET / f"Key{look}@2x.png")
            save(cross(look), PAGES / SHEET / f"Cross{look}@2x.png")
        save(relief(box(8, 8, 1), px.SCARLET, 4, light=6, dark=2), PAGES / SHEET / "Good@2x.png")
    finally:
        b._made[0] = old


if __name__ == "__main__":
    build_relays()
