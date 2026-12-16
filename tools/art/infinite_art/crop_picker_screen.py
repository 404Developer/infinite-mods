"""Harvest Module faceplate. Each read-only item preview has one full-size selection key."""

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .field_screen import button, sprig
from .fuel_generator_screen import finish, picture
from .instrument_screen import PAGES, WORDS
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import LOOKS, box, clear, disc, ink, paste, relief, save, symbol, well
from .service_screen import AQUA, GOLD, GREEN
from .solar_screen import anchor, glass, lamp, plate

NAME = "Circuitry_Harvest_Module"
TEXT = WORDS + "harvest."
WIDTH, HEIGHT = 300, 316
CARD_W, CARD_H = 66, 49
COLS, ROWS = 4, 3
WHITE = "#eef2ee"


def wheat():
    """An ear of grain between two folded leaves."""
    stalk = clear(15, 20)
    paste(stalk, px.fill(1, 16, AMBER, 2), 7, 4)
    grain = symbol(("###.", "####", ".###", "..##"), AMBER, (4, 2, 1))
    for i in range(3):
        paste(stalk, grain, 3, 2+4*i)
        paste(stalk, grain[:, ::-1], 8, 3+4*i)
    paste(stalk, symbol((".#.", "###", "###", ".#."), AMBER, (4, 3, 1)), 6, 0)
    leaf = symbol(("###....", "#####..", ".#####.", "...####", ".....##"), EMERALD, (3, 1, 0))
    paste(stalk, leaf, 0, 12)
    paste(stalk, leaf[:, ::-1], 8, 13)
    return stalk


def window(img):
    # A cutaway growing bed on top of the cabinet, clamped into the machine's pearl lid.
    plant = wheat()
    for i in range(-3, 4):
        paste(img, plant, 143+i*15, abs(i)*2)
    paste(img, plate(156, 8, FRAME, cut=3), 72, 14)
    paste(img, plate(124, 6, DEEP_TEAL), 88, 15)
    for x in (76, 209):
        paste(img, plate(15, 11, PEARL, 3, 2), x, 11)
        paste(img, lamp(9, 5, AMBER), x+3, 14)
    for x in range(100, 204, 6):
        px.rect(img, EMERALD, 1 if x % 4 else 2, x, 17, x+3, 18)


def lens():
    img = clear(13, 13)
    paste(img, relief(disc(10), PEARL, 2, light=4, dark=0), 0, 0)
    paste(img, relief(disc(6), DEEP_TEAL, 1, light=2, dark=3), 2, 2)
    px.rect(img, EMERALD, 4, 3, 3, 4, 3)
    for i in range(4):
        paste(img, px.fill(3, 3, AMBER, 3 if not i else 2), 7+i, 7+i)
    return img


def front():
    # Reuse the other field machines' lid, vents, close button and foot. No inventory drawer.
    case = machine.front(window, lambda _: None)
    img = clear(WIDTH, HEIGHT)
    paste(img, case[:machine.STRIP], 0, 0)
    paste(img, case[-9:], 0, HEIGHT-9)
    paste(img, plate(292, 264, PEARL, 3, 2), 4, 45)
    paste(img, plate(284, 256, DEEP_TEAL, 2, 2), 8, 49)
    for x in (5, 293):
        for y in (51, 103, 263, 300):
            px.screw(img, x, y, FRAME)
    # The filter persists while the search and page are local to this visitor.
    for y in (53, 79):
        paste(img, glass(197, 23), 12, y)
    paste(img, sprig(14, True)[4:], 15, 55)
    px.rect(img, DEEP_TEAL, 2, 94, 58, 94, 70)
    paste(img, glass(79, 23), 209, 79)
    paste(img, well(278, 159, FRAME, 1, (FRAME, 0), (DEEP_TEAL, 4), 2), 11, 104)
    # An unoccupied bay is a flush strip of graphite with a centred seam.
    for y in (156, 207):
        px.rect(img, FRAME, 0, 14, y, 285, y+1)
        for x in (14, 282):
            px.rect(img, FRAME, 3, x, y, x+3, y)
    paste(img, glass(108, 22), 96, 265)
    for x in (12, 208):
        paste(img, plate(80, 22, FRAME, cut=2), x, 265)
        for i in range(5):
            px.rect(img, FRAME, 1, x+23+i*7, 271, x+27+i*7, 279)
    paste(img, glass(276, 15), 12, 287)
    return finish(img)


def check():
    icon = relief(disc(12), EMERALD, 1, light=3, dark=0, rim=(FRAME, 0))
    tick = symbol(("......##", ".....###", "#...###.", "##.###..", ".####...", "..##...."),
                  EMERALD, (4, 4, 3))
    return paste(icon, tick, 2, 3)


def frame(w, h, metal, tone):
    """Hollow overlay leaves the item grid and label underneath visible."""
    shape = box(w, h, 3)
    shape[2:-2, 2:-2] &= ~box(w-4, h-4, 1)
    return ink(clear(w, h), shape, (metal, tone))


def card(look):
    if not look:
        cap = clear(CARD_W, CARD_H)
        for x in (5, CARD_W-11):
            paste(cap, lamp(6, 4, DEEP_TEAL), x, 26)
        return cap
    return frame(CARD_W, CARD_H, AMBER, 3 if look == "Hovered" else 1)


def face():
    tile = plate(CARD_W, CARD_H, FRAME, 2, 3)
    paste(tile, glass(34, 34), 16, 2)
    paste(tile, well(60, 11, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4), 1), 3, 35)
    return finish(tile)


def key(look, arrow):
    cap = plate(80, 22, FRAME, cut=2)
    tint = {"": 2, "Hovered": 3, "Pressed": 1}[look]
    paste(cap, plate(78, 20, DEEP_TEAL, tint, 2), 1, 1)
    if arrow:
        mark = symbol(("...###", "..###.", ".###..", "###...", ".###..", "..###.", "...###"),
                      AMBER, (4, 3, 2))
        paste(cap, mark if arrow < 0 else mark[:, ::-1], 7 if arrow < 0 else 67, 7+int(look == "Pressed"))
    else:
        paste(cap, lamp(8, 5, FRAME), 6, 8)
    return finish(cap)


def crop_card(i):
    x = 15 + i % COLS * 68
    y = 108 + i // COLS * 51
    # Bind only the key over each preview. No inventory or transfer events are involved.
    overlay = button(NAME, f"Pick{i}", (0, 0, CARD_W, CARD_H), ()).replace(f"/Pick{i}", "/Pick")
    title = label(f"Name{i}", 4, 35, 58, 11, 15, WHITE)
    chosen = picture(f"Chosen{i}", NAME+"/Chosen", 0, 0, CARD_W, CARD_H)
    layers = "\n      ".join(part.replace("\n", "\n  ") for part in (title, chosen, overlay))
    return f"""Group #Card{i} {{
      LayoutMode: Full;
      {anchor(x, y, CARD_W, CARD_H)}
      Background: "{NAME}/Card.png";
      Visible: false;
      $M.@MachineSlot #Icon{i} {{ @Left = 36; @Top = 8; }}
      {layers}
    }}"""


def controls():
    yield "$M.@Title { @Text = " + TEXT + "title; }"
    yield "$M.@Close #Close {}"
    yield label("Filter", 38, 55, 54, 19, 15, GOLD, text=TEXT+"selected")
    yield label("Selected", 96, 55, 109, 19, 18, GREEN)
    yield button(NAME, "All", (208, 53, 80, 22), (
        label("AllText", 16, 2, 59, 18, 16, WHITE, text=TEXT+"all"),
        picture("ChosenAll", NAME+"/Tick", 4, 5, 12, 12),
    ))
    yield f"""TextField #Search {{
      {anchor(15, 82, 191, 17)}
      Padding: (Left: 42, Right: 32);
      Decoration: (Default: (
        Icon: (Texture: "{NAME}/Search.png", Width: 26, Height: 26, Offset: 10),
        ClearButtonStyle: (
          Texture: (TexturePath: "Circuitry_Battery/Close.png"),
          HoveredTexture: (TexturePath: "Circuitry_Battery/CloseHovered.png"),
          PressedTexture: (TexturePath: "Circuitry_Battery/ClosePressed.png"),
          Width: 22, Height: 22, Side: Right, Offset: 6
        )
      ));
      Style: (FontSize: 16, TextColor: {WHITE});
      PlaceholderStyle: (FontSize: 15, TextColor: #a3c6c5);
      PlaceholderText: {TEXT}search;
      MaxLength: 64;
    }}"""
    yield label("Matches", 214, 81, 42, 19, 14, AQUA, text=TEXT+"matches")
    yield label("Count", 255, 81, 29, 19, 16, WHITE)
    for i in range(ROWS*COLS):
        yield crop_card(i)
    blank = label("Empty", 5, 28, 236, 16, 18, GOLD, text=TEXT+"empty")
    retry = label("Retry", 5, 44, 236, 13, 15, WHITE, text=TEXT+"retry")
    copy = "\n      ".join(part.replace("\n", "\n  ") for part in (blank, retry))
    yield f"""Group #NoResults {{
      LayoutMode: Full;
      {anchor(27, 150, 246, 66)}
      Visible: false;
      Background: "{NAME}/Empty.png";
      {copy}
    }}"""
    for name, x, inset in (("Previous", 12, 15), ("Next", 208, 5)):
        caption = label(name+"Text", inset, 2, 60, 18, 16, WHITE, text=TEXT+name.lower())
        markup = button(NAME, name, (x, 265, 80, 22), (caption,))
        yield markup.replace("Style: (", "Visible: false;\n      Style: (", 1)
    yield label("Page", 99, 267, 102, 18, 17, GOLD)
    yield label("Hint", 17, 288, 266, 13, 14, WHITE, text=TEXT+"hint")


def save_all(folder):
    save(front(), folder / "Front@2x.png")
    save(face(), folder / "Card@2x.png")
    save(check(), folder / "Tick@2x.png")
    save(lens(), folder / "Search@2x.png")
    empty = glass(246, 66)
    paste(empty, sprig(18, True), 111, 6)
    save(empty, folder / "Empty@2x.png")
    chosen = frame(CARD_W, CARD_H, EMERALD, 2)
    paste(chosen, check(), 52, 2)
    save(chosen, folder / "Chosen@2x.png")
    for look in LOOKS:
        save(card(look), folder / f"Pick{look}@2x.png")
        for name, arrow in (("All", 0), ("Previous", -1), ("Next", 1)):
            save(key(look, arrow), folder / f"{name}{look}@2x.png")
    rows = "\n    ".join(controls())
    rows = "\n".join(line.rstrip() for line in rows.splitlines() if line.strip())
    layout = f"""// tools/art/infinite_art/crop_picker_screen.py
$C = "../../Common.ui";
$M = "Circuitry_Machine.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {2*WIDTH}, Height: {2*HEIGHT});
    Background: "{NAME}/Front.png";
    {rows}
  }}
}}
"""
    (folder.parent / f"{NAME}.ui").write_text(layout, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    save_all(PAGES / NAME)
