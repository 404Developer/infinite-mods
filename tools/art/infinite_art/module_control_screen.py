"""An oscilloscope, three run keys and read-only slot selectors on the processor cabinet."""

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .crop_picker_screen import WHITE, frame
from .field_screen import button
from .fuel_generator_screen import finish, picture
from .instrument_screen import PAGES, WORDS
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import LOOKS, clear, paste, save, well
from .service_screen import AQUA, GOLD, GREEN
from .solar_screen import anchor, glass, lamp, plate

NAME = "Circuitry_Control_Module"
TEXT = WORDS + "controlPanel."
WIDTH, HEIGHT = 300, 282
RUN = ("High", "Low", "Pulse")
SEND = ("Charge", "Progress", "Active", "Stock")
CARDS = [(f"Input{i+1}", 13+38*i) for i in range(4)] + [(f"Output{i+1}", 175+38*i) for i in range(3)]


def scope(img):
    paste(img, glass(136, 22), 82, 0)
    for x in range(89, 215, 6):
        px.rect(img, DEEP_TEAL, 1, x, 4, x, 17)
    for y in (6, 11, 16):
        px.rect(img, DEEP_TEAL, 1, 86, y, 213, y)
    for i in range(5):
        x = 88+25*i
        px.rect(img, EMERALD, 2, x, 14, x+5, 15)
        px.rect(img, EMERALD, 3, x+5, 6, x+6, 15)
        px.rect(img, EMERALD, 2, x+7, 6, x+15, 7)
        px.rect(img, EMERALD, 4, x+7, 6, x+15, 6)
        px.rect(img, EMERALD, 2, x+15, 6, x+16, 15)
        px.rect(img, EMERALD, 2, x+16, 14, x+24, 15)
    paste(img, lamp(3, 16, AMBER), 157, 3)
    for x in (74, 216):
        paste(img, plate(10, 15, PEARL, 3, 2), x, 7)
        paste(img, lamp(6, 5, AMBER), x+2, 11)


def front():
    body = machine.front(scope, lambda _: None)
    img = clear(WIDTH, HEIGHT)
    paste(img, body[:machine.STRIP], 0, 0)
    paste(img, body[-9:], 0, HEIGHT-9)
    paste(img, plate(292, 230, PEARL, 3, 2), 4, 45)
    paste(img, plate(284, 222, DEEP_TEAL, 2, 2), 8, 49)
    for x in (5, 293):
        for y in (52, 156, 266):
            px.screw(img, x, y, FRAME)
    paste(img, glass(276, 34), 12, 53)
    for i in range(15):
        paste(img, well(10, 7, FRAME, 0, (FRAME, 1), (FRAME, 4)), 23+12*i, 74)
    for y in (89, 128, 167):
        paste(img, plate(276, 13, FRAME), 12, y)
        for x in (16, 276):
            paste(img, lamp(8, 4, AMBER if y == 89 else EMERALD), x, y+4)
    for _, x in CARDS:
        paste(img, plate(36, 48, FRAME, 1, 2), x, 182)
        for y in range(191, 221, 5):
            px.rect(img, FRAME, 0, x+7, y, x+28, y+1)
            px.rect(img, FRAME, 2, x+7, y+2, x+28, y+2)
    for x in (166, 170):
        paste(img, lamp(2, 42, DEEP_TEAL), x, 185)
    paste(img, glass(276, 33), 12, 234)
    return finish(img)


def key(width, ramp, look):
    cap = plate(width, 23, FRAME, cut=2)
    tone = {"": 2, "Hovered": 3, "Pressed": 1}[look]
    paste(cap, plate(width-2, 21, ramp, tone, 2), 1, 1)
    paste(cap, well(9, 9, FRAME, 0, (FRAME, 1), (FRAME, 4), 1), 4, 7)
    return finish(cap)


def preset(name, series, x, y, width):
    parts = (label("Name"+name, 13, 2, width-16, 19, 16, WHITE, text=TEXT+name),
             picture("Chosen"+name, NAME+"/Lamp", 5, 8, 7, 7))
    return button(NAME, name, (x, y, width, 23), parts).replace("/"+name, "/"+series)


def card(name, x):
    title = label("Name"+name, 2, 34, 32, 11, 13, WHITE, text=TEXT+name)
    selected = picture("Chosen"+name, NAME+"/Chosen", 0, 0, 36, 48)
    pick = button(NAME, name, (0, 0, 36, 48), ()).replace("/"+name, "/Pick")
    return f"""Group #Card{name} {{
      LayoutMode: Full;
      {anchor(x, 182, 36, 48)}
      Visible: false;
      Background: "{NAME}/Card.png";
      $M.@MachineSlot #Preview{name} {{ @Left = 6; @Top = 6; }}
      {title}
      {selected}
      {pick}
    }}"""


def controls():
    yield "$M.@Title { @Text = " + TEXT + "title; }"
    yield "$M.@Close #Close {}"
    yield label("Direction", 18, 55, 52, 16, 15, GOLD)
    yield label("Mode", 71, 55, 95, 16, 18, WHITE)
    yield label("Used", 195, 55, 86, 16, 15, AQUA)
    yield label("Level", 210, 71, 65, 12, 16, GREEN)
    for i in range(15):
        yield picture("Bar"+str(i+1), NAME+"/Bar", 24+12*i, 75, 8, 5)
    for title, y in (("Run", 89), ("Send", 128), ("Watch", 167)):
        yield label(title+"Title", 26, y, 248, 13, 14, GOLD if y == 89 else GREEN, text=TEXT+title)
    for i, name in enumerate(RUN):
        yield preset(name, "Gate", 12+93*i, 103, 90)
    for i, name in enumerate(SEND):
        yield preset(name, "Meter", 12+70*i, 142, 66)
    for name, x in CARDS:
        yield card(name, x)
    yield label("Detail", 17, 237, 266, 13, 15, WHITE)
    yield label("Hint", 17, 250, 266, 13, 14, AQUA, text=TEXT+"hint")


def save_all():
    folder = PAGES / NAME
    save(front(), folder / "Front@2x.png")
    save(lamp(8, 5, EMERALD), folder / "Bar@2x.png")
    save(lamp(7, 7, EMERALD), folder / "Lamp@2x.png")
    tile = plate(36, 48, FRAME, cut=2)
    paste(tile, glass(32, 12), 2, 34)
    save(finish(tile), folder / "Card@2x.png")
    save(frame(36, 48, EMERALD, 2), folder / "Chosen@2x.png")
    for look in LOOKS:
        save(key(90, FRAME, look), folder / f"Gate{look}@2x.png")
        save(key(66, DEEP_TEAL, look), folder / f"Meter{look}@2x.png")
        pick = frame(36, 48, AMBER, 3 if look == "Hovered" else 1) if look else clear(36, 48)
        if not look:
            for x in (3, 29):
                paste(pick, lamp(4, 3, AMBER), x, 32)
        save(pick, folder / f"Pick{look}@2x.png")
    rows = "\n    ".join(controls())
    rows = "\n".join(line.rstrip() for line in rows.splitlines() if line.strip())
    layout = f"""// tools/art/infinite_art/module_control_screen.py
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
    (PAGES / f"{NAME}.ui").write_text(layout, encoding="utf-8", newline="\n")
