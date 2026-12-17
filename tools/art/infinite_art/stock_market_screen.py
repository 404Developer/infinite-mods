"""The workshop's stock panel, shop counter and address gate."""

import build as b
from freight import bill
from . import pixel as px
from .control_screen import anchor, button, inset, label, plate
from .pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from .routing_screen import grid
from .screen import clear, paste, save

GAUGE = "Kinetic_Factory_Gauge"
TABLE = "Kinetic_Sale_Table"
FILTER = "Kinetic_Parcel_Filter"
COMMON = "Kinetic_Stock_Market"
KEY = "%kinetic.customUI.market."
WIDTH = 336
HEIGHT = {GAUGE: 350, TABLE: 350, FILTER: 210}
GOLD, MINT = "#ffdb7e", "#83f1dc"


def parcel(img, x, y):
    paste(img, plate(21, 15, COPPER, 921, cut=1), x, y)
    px.rect(img, IVORY, 2, x + 13, y, x + 15, y + 14)
    px.rect(img, IVORY, 4, x + 13, y, x + 13, y + 13)
    paste(img, bill()("front", 7, 7), x + 3, y + 4)


def header(machine, frame):
    """A rack indicator, printing till or sorting gate sits above the nameplate."""
    img = clear(220, 32)
    step = max(0, frame - 1)
    paste(img, plate(210, 5, STEEL, 902), 5, 27)
    if machine == GAUGE:
        paste(img, plate(134, 27, BRASS, 921, 3, 4), 43, 1)
        paste(img, inset(126, 19), 47, 5)
        pos = (0, 1, 2, 4, 6, 9, 12, 14, 15, 14, 13, 10, 8, 5, 3, 1)[step] if frame else 0
        for i in range(16):
            x = 55 + 7 * i
            tint = TEAL if frame and i <= pos else STEEL
            px.rect(img, tint, 1, x, 16 - i // 2, x + 4, 17)
            px.rect(img, tint, 3, x, 15 - i // 2, x + 3, 16)
            px.rect(img, IVORY, 2, x + 1, 19, x + 2, 20)
        paste(img, plate(5, 17, RED, 927, 3, 1), 55 + pos * 7, 6)
        paste(img, plate(11, 6, STEEL, 926, cut=1), 52 + pos * 7, 22)
        for x in (17, 178):
            paste(img, plate(25, 21, COBALT, 932, 3, 3), x, 9)
            paste(img, inset(17, 13), x + 4, 13)
            for i in range(3):
                px.rect(img, TEAL if frame and (step // 2 + i) % 3 == 0 else BRASS, 3,
                        x + 7 + i * 4, 16, x + 8 + i * 4, 22)
    elif machine == TABLE:
        for x in (29, 183):
            paste(img, plate(8, 23, BRASS, 935), x, 6)
        for i in range(11):
            paste(img, plate(15, 9 + i % 2, RED if i % 2 == 0 else IVORY, i + 940, 3), 28 + 15 * i, 1)
        for i in range(3):
            parcel(img, 44 + 23 * i, 12)
        feed = (0, 1, 3, 5, 6, 7, 7, 7, 6, 5, 4, 3, 2, 1, 0, 0)[step] if frame else 0
        paste(img, plate(20, 11, IVORY, 949, 3), 136, 18 - feed)
        for y in (3, 5, 7):
            px.rect(img, STEEL, 1, 139, 18 - feed + y, 152 - y % 3, 18 - feed + y)
        paste(img, plate(56, 10, COBALT, 954), 119, 18)
        paste(img, plate(40, 6, BRASS, 951, 3, 1), 127, 20)
        paste(img, plate(20, 4, TEAL if frame else STEEL, 972, 3, 1), 137, 22)
        px.rect(img, RED, 3, 47, 27, 174, 28)
        if frame:
            # Coins fall into the drawer while the receipt advances.
            for i in range(3):
                drop = step - 2 * i
                if 0 <= drop < 12:
                    paste(img, plate(4, 3, BRASS, 940, 3, 0), 113 + i * 4, 10 + drop * drop // 10)
    else:
        paste(img, plate(172, 7, GRAPHITE, 953), 24, 24)
        lane = clear(160, 17)
        for i in range(20):
            px.rivet(img, 32 + 8 * i, 27, STEEL)
        if frame:
            for i in range(-1, 5):
                parcel(lane, 32 * i + 2 * step, 1)
        paste(img, lane, 30, 8)
        height = (0, 1, 4, 8, 12, 13, 13, 13, 13, 13, 12, 11, 8, 5, 2, 1)[step] if frame else 0
        paste(img, plate(13, 16, BRASS, 956), 103, 8 - height)
        paste(img, plate(13, 4, RED, 975, 3, 1), 103, 20 - height)
        paste(img, plate(57, 11, RED, 958), 81, 0)
        for x in (84, 124):
            paste(img, plate(11, 7, TEAL if frame else STEEL, 959), x, 2)
    for x in (11, 204):
        px.rivet(img, x, 28)
    return img


def front(machine):
    h = HEIGHT[machine]
    body = RED if machine == TABLE else COBALT
    trim = COBALT if machine == TABLE else RED
    img = clear(WIDTH, h)
    paste(img, plate(WIDTH - 8, h - 41, body, 108, cut=6), 4, 31)
    paste(img, plate(WIDTH - 2, 21, body, 110, cut=3), 1, 30)
    paste(img, plate(170, 16, BRASS, 113, 3), 83, 32)
    for x in (87, 244):
        px.screw(img, x, 38, BRASS)
    for x in (5, WIDTH - 20):
        paste(img, plate(15, h - 66, STEEL, 123 + x), x, 54)
        paste(img, plate(9, h - 78, trim, 135 + x), x + 3, 60)
        for y in (58, h - 55, h - 31):
            paste(img, plate(17, 13, BRASS, 142 + y, 3), x - 1, y)
            px.bolt(img, x + 6, y + 4)
    for y in (50, h - 57, h - 15):
        paste(img, plate(WIDTH - 2, 5, BRASS, 148 + y, 3, 1), 1, y)
        for x in range(10, WIDTH - 8, 24):
            px.rivet(img, x, y + 1, STEEL)
    paste(img, plate(WIDTH, 11, STEEL, 152, 2, 2), 0, h - 11)
    for x in (8, WIDTH - 13):
        px.bolt(img, x, h - 8)
    paste(img, inset(288, 35), 24, h - 53)
    if machine == FILTER:
        paste(img, inset(288, 90), 24, 58)
        # Section through the bridge. The feed path stops at the address reader.
        for x in (33, 268):
            parcel(img, x + 7, 87)
            paste(img, plate(35, 5, STEEL, x + 154, cut=1), x, 103)
            for j in range(4):
                px.rivet(img, x + 4 + 8 * j, 104)
        for x in (68, 250):
            for i in range(5):
                px.rect(img, BRASS, 3, x + 3 + i, 91 + i, x + 4 + i, 92 + i)
                px.rect(img, BRASS, 3, x + 3 + i, 99 - i, x + 4 + i, 100 - i)
        paste(img, plate(100, 33, COBALT, 221), 118, 77)
        paste(img, inset(42, 26), 147, 80)
    else:
        for y, height in ((58, 97), (158, 75), (236, 54)):
            paste(img, inset(288, height), 24, y)
        if machine == TABLE:
            px.rect(img, STEEL, 1, 167, 61, 168, 128)
        else:
            for y in (95, 126):
                px.rect(img, GRAPHITE, 3, 30, y, 305, y)
            for x in (95, 161):
                px.rect(img, GRAPHITE, 0, x, 97, x, 124)
    return img


def caption(key, x, y, w, h, size=15, colour="#fff1d5"):
    return label(KEY + key, x, y, w, h, size, colour)


def field(name, x, y, w, h, size=16, colour=MINT):
    return label("", x, y, w, h, size, colour, " #" + name)


def action(name, x, y, text=None, kind="Action", public=False):
    word = text if text is not None else KEY + name.lower()
    return button(name, kind, word, x, y, dynamic=not word, hidden=not public)


def arrows(key, x, y, width):
    yield action("Prev" + key, x, y, "<", "Small")
    yield field(key, x + 21, y - 1, width - 42, 21, 18)
    yield action("Next" + key, x + width - 21, y, ">", "Small")


def gauge_selector(key, left, width, y=96):
    return f"""Button #{key} {{
      {anchor(left, y, width, 12)}
      Style: (
        Default: (Background: #393c42),
        Hovered: (Background: #505964),
        Pressed: (Background: #202630),
        Sounds: $C.@ButtonSounds
      );
      {field(key + "Text", 0, 0, width, 12, 14, GOLD)}
    }}"""


def gauge_controls():
    yield gauge_selector("Panel", 14, 72, 34)
    yield gauge_selector("Suggest", 31, 96, 51)
    yield gauge_selector("Stamp", 214, 89, 51)
    yield grid("Product", 31, 63)
    yield field("ItemName", 61, 63, 88, 28, 14, "#fff1d5")
    yield field("ReadMode", 151, 67, 151, 21)
    yield action("Sample", 151, 68)
    yield action("Mode", 204, 68, "", "Rate")
    yield action("Enable", 251, 67, "", "Go")
    yield gauge_selector("Scope", 31, 63)
    yield field("Current", 31, 108, 63, 16, 17)
    yield gauge_selector("Expiry", 96, 64)
    yield field("Pending", 96, 108, 64, 16, 17)
    yield caption("target", 164, 97, 140, 12, 14, GOLD)
    yield field("Target", 209, 108, 50, 16, 17)
    for name, x, text in (("Less", 164, "-16"), ("Lower", 187, "-"), ("Higher", 260, "+"), ("More", 283, "+16")):
        yield action(name, x, 104, text, "Small")
    for key, x in (("Network", 29), ("Address", 118)):
        if key == "Network":
            yield gauge_selector("AccessNetwork", x, 20, 133)
        else:
            yield caption(key.lower(), x, 128, 20, 23, 14, GOLD)
        yield from arrows(key, x + 21, 130, 64)
    yield action("Request", 207, 129, kind="Go")
    yield action("Reset", 264, 130, kind="Rate")


def table_controls():
    for title, icon, field_name, button_name, x in (("get", "Product", "ItemName", "Sample", 30),
                                                     ("pay", "Cost", "PriceName", "Price", 173)):
        yield caption(title, x, 60, 132, 15, 15, GOLD)
        yield grid(icon, x + 2, 77)
        yield field(field_name, x + 32, 77, 100, 28, 14, "#fff1d5")
        yield action(button_name, x + 2, 108)
    yield action("PriceDown", 174, 57, "-", "Small")
    yield action("PriceUp", 284, 57, "+", "Small")
    yield caption("stock", 82, 105, 40, 23, 14, GOLD)
    yield field("Current", 122, 105, 40, 23)
    yield caption("sales", 225, 105, 40, 23, 14, GOLD)
    yield field("Sales", 265, 105, 40, 23)
    yield field("BuyerGuide", 29, 130, 219, 21, 14, "#fff1d5")
    yield action("Enable", 32, 130, "", "Go")
    yield action("Collect", 90, 130, kind="Swap")
    yield f"""Button #Outlet {{
      {anchor(148,130,99,20)}
      Visible: false;
      Style: (
        Default: (Background: #393c42),
        Hovered: (Background: #505964),
        Pressed: (Background: #202630),
        Sounds: $C.@ButtonSounds
      );
      {field("Drawer", 0,0,99,20,15)}
    }}"""
    yield action("Buy", 251, 130, kind="Go", public=True)


def filter_controls():
    yield caption("routing", 45, 60, 246, 16, 16, GOLD)
    yield from arrows("Address", 121, 84, 94)
    yield caption("from", 29, 110, 46, 16, 14)
    yield caption("to", 258, 110, 53, 16, 14)
    yield field("ReadMode", 112, 119, 112, 21)
    yield action("Mode", 112, 120, "", "Action")
    yield action("Enable", 170, 119, "", "Go")


def list_controls(machine):
    yield caption("list", 31, 159, 91, 17, 15, GOLD)
    yield field("LineCount", 125, 159, 43, 17, 15)
    yield field("Paper", 169, 159, 134, 17, 14, "#fff1d5")
    yield grid("Lines", 34, 177, 9)
    for i, name in enumerate(("Add", "Clear", "Copy", "Read")):
        yield action(name, 34 + 54 * i, 209, public=name == "Copy")
    if machine == GAUGE:
        yield action("Order", 249, 208, kind="Go")
    if machine == TABLE:
        yield action("Ship", 249, 208, "", "Go")
    yield caption("slot", 32, 237, 116, 18, 15, GOLD)
    yield field("Chosen", 150, 237, 152, 18, 15)
    yield grid("Bar", 34, 256, 9)
    for i in range(9):
        # The grid only previews the player's real hotbar. A key chooses its slot without moving anything.
        x = 33 + 30 * i
        yield f"""Group #Selected{i} {{
      {anchor(x, 255, 30, 30)}
      Background: "{COMMON}/Selected.png";
      Visible: false;
    }}
    Button #Pick{i} {{
      {anchor(x, 255, 30, 30)}
      Style: (
        Default: (Background: "{COMMON}/Pick.png"),
        Hovered: (Background: "{COMMON}/Hover.png"),
        Pressed: (Background: "{COMMON}/Pressed.png"),
        Sounds: $C.@ButtonSounds
      );
    }}"""


def controls(machine):
    for i in range(17):
        name = f"Top{i or 'Idle'}"
        yield f"""Group #{name} {{
      {anchor(58, 0, 220, 32)}
      Background: "{machine}/{name}.png";
      Visible: false;
    }}"""
    title = {GAUGE: "factoryGauge", TABLE: "saleTable", FILTER: "parcelFilter"}[machine]
    yield label("%kinetic.customUI.title." + title, 93, 32, 150, 16, 18, "#3a2205")
    yield field("Access", 9, 32, 72, 16, 14, "#fff1d5")
    yield field("State", 255, 32, 53, 16, 14)
    yield from {GAUGE: gauge_controls, TABLE: table_controls, FILTER: filter_controls}[machine]()
    if machine != FILTER:
        yield from list_controls(machine)
    y = HEIGHT[machine] - 51
    yield field("Status", 29, y, 117, 15, 14, GOLD)
    yield field("Receipt", 148, y, 158, 15, 14, MINT)
    yield field("Help", 29, y + 15, 277, 15, 15, "#fff1d5")
    yield f"""Button #Close {{
      {anchor(311, 32, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}"""


def build_screen():
    root = b.KINETIC / "Common/UI/Custom/Pages/Infinite"
    for machine, h in HEIGHT.items():
        save(front(machine), root / machine / "Front@2x.png")
        for i in range(17):
            save(header(machine, i), root / machine / f"Top{i or 'Idle'}@2x.png")
        body = "\n\n    ".join(controls(machine))
        layout = f"""// tools/art/infinite_art/stock_market_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {WIDTH * 2}, Height: {h * 2});
    Background: "{machine}/Front.png";

    {body}
  }}
}}
"""
        (root / f"{machine}.ui").write_text(layout, encoding="utf-8", newline="\n")
    for name, ramp in (("Pick", STEEL), ("Hover", BRASS), ("Pressed", RED), ("Selected", TEAL)):
        img = clear(30, 30)
        if name == "Pick":
            px.rect(img, ramp, 3, 11, 29, 18, 29)
        else:
            px.border(img, ramp, 0, 0, 29, 29, 4, 3, 2, 3)
            px.border(img, ramp, 1, 1, 28, 28, 2, 1, 1, 2)
        # Pixel primitives draw RGB only. Keep the slot's contents visible inside the outline.
        img[:, :, 3] = img[:, :, :3].any(axis=2)
        save(img, root / COMMON / f"{name}@2x.png")
