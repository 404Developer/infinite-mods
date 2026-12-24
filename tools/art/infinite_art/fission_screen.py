"""Map, roof feed and signal terminals on a common brass and enamel housing."""

import numpy as np

from . import machine_screen as machine, pixel as px
from .advanced_screen import WHITE, key
from .bank_screen import label
from .instrument_screen import PAGES, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, paste
from .service_screen import AQUA, GOLD, GREEN, base, chase, painted, slot, slots_at
from .solar_screen import glass, lamp, plate

PANEL = "Circuitry_Fission_Reactor"
FEED = "Circuitry_Fission_Feed"
SWITCH = "Circuitry_Fission_Switch"


def lid(frame):
    """A travelling green pulse passes the tops of three suspended stacks."""
    img = base()
    paste(img, plate(162, 27, FRAME, cut=5), 21, 14)
    paste(img, plate(156, 21, PEARL, cut=4), 24, 17)
    for x in (41, 89, 137):
        paste(img, plate(26, 39, DEEP_TEAL, cut=3), x, 3)
        paste(img, glass(16, 33), x+5, 5)
        for i in range(5):
            paste(img, lamp(12, 4, EMERALD if frame and (i + x//48*3 - frame) % 8 < 3 else FRAME), x+7, 8+i*6)
        for y in (2, 36):
            paste(img, plate(30, 6, AMBER), x-2, y)
            px.screw(img, x+2, y+1, FRAME)
    chase(img, frame, frame > 0)
    return painted(img)


def console(h):
    front = machine.front(None, lambda _: None)
    body = np.concatenate((front[:45], clear(300, h-59), front[-14:]))
    paste(body, plate(292, h-56, DEEP_TEAL, cut=4), 4, 44)
    return body


def shared_page(name, title, body, controls):
    """All three housings have the same width and interchangeable header."""
    write_page(PAGES, name, title, lid, body, controls)
    page = PAGES / f"{name}.ui"
    text = page.read_text(encoding="utf-8")
    for picture in (PAGES / name).glob("Top*@2x.png"):
        assert picture.read_bytes() == (PAGES / PANEL / picture.name).read_bytes()
        picture.unlink()
    page.write_text(text.replace(name + "/Top", PANEL + "/Top"), encoding="utf-8", newline="\n")


def panel():
    folder = PAGES / PANEL
    body = console(324)
    paste(body, glass(282, 23), 9, 48)
    paste(body, plate(158, 158, FRAME, cut=3), 9, 73)
    paste(body, glass(122, 158), 169, 73)
    controls = [label("Status", 14, 51, 272, 17, 19, GOLD)]
    for i in range(64):
        controls.append(key(folder, "Cell" + str(i), 12 + i % 8 * 19, 76 + i // 8 * 19, 19, marked=True))
    for i, (name, tint) in enumerate((("Size", WHITE), ("Power", GREEN), ("Stored", AQUA), ("Peak", GOLD),
                                     ("HeatMade", GOLD), ("CellName", WHITE), ("Temperature", GOLD),
                                     ("Pulse", AQUA), ("ColumnPower", AQUA), ("Reserve", GREEN))):
        controls.append(label(name, 173, 77 + 14*i + (8 if i >= 5 else 0), 114, 14, 16, tint))
    px.rect(body, DEEP_TEAL, 1, 175, 151, 285, 151)
    for i, name in enumerate(("West", "East", "North", "South")):
        controls.append(key(folder, name, 10 + 39 * i, 233, 39, "fission." + name.lower()))
    controls.extend([key(folder, "Lower", 169, 233, 25, "fission.lower"),
                     key(folder, "Raise", 266, 233, 25, "fission.raise"),
                     key(folder, "AlarmStep", 195, 233, 69)])
    paste(body, glass(73, 22), 9, 254)
    controls.append(label("Window", 11, 257, 69, 15, 15, AQUA))
    for i, name in enumerate(("Run", "Stop", "Safety")):
        controls.append(key(folder, name, 83 + i * 69, 255, 69, colour=AMBER if i == 2 else DEEP_TEAL))
    paste(body, glass(282, 26), 9, 278)
    controls.append(key(folder, "Range", 221, 280, 69, colour=AMBER))
    controls.append(label("Advice", 13, 282, 202, 16, 14, WHITE))
    write_page(PAGES, PANEL, "fission", lid, body, controls)


def terminals():
    body = machine.front(None, lambda _: None)
    paste(body, plate(292, 144, DEEP_TEAL, cut=4), 4, 44)
    paste(body, glass(282, 23), 9, 48)
    paste(body, glass(282, 68), 9, 74)
    paste(body, glass(282, 31), 9, 148)
    slots_at(body, 135, 94)
    controls = [label("Status", 14, 51, 272, 17, 19, GOLD), label("Hint", 14, 151, 272, 23, 18, AQUA),
                label("Info", 14, 188, 272, 14, 17, WHITE), slot("Input", 135, 94),
                "$M.@Pockets #Storage { @Top = 408; @Height = 236; }",
                "$M.@Pockets #Hotbar { @Top = 652; @Height = 56; }"]
    shared_page(FEED, "fissionFeed", body, controls)
    body = console(167)
    paste(body, glass(282, 55), 9, 51)
    controls = [label("Status", 14, 57, 272, 20, 20, GOLD), label("Info", 14, 79, 272, 19, 16, WHITE),
                key(PAGES / SWITCH, "Range", 88, 101, 124, colour=AMBER).replace(
                    "Button #Range {", "Button #Range {\n  Visible: false;"),
                key(PAGES / SWITCH, "Switch", 88, 124, 124, colour=AMBER)]
    shared_page(SWITCH, "fissionSwitch", body, controls)


if __name__ == "__main__":
    panel()
    terminals()
