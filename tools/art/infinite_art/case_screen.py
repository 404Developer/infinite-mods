"""The two violet-lined trays and brass handle of an open field case."""

import math

import numpy as np

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .instrument_screen import PAGES, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from .screen import paste
from .service_screen import AQUA, GOLD, base, caption, chase, cycle, painted, slot, slots_at
from .solar_screen import glass, lamp, plate

ID = "Circuitry_Carry_Case"


def lid(frame):
    img = base()
    # Recessed folding handle behind the lined lid, held on two shoulder bolts.
    paste(img, plate(80, 25, FRAME, cut=6), 62, 0)
    paste(img, plate(76, 23, AMBER, cut=5), 64, 1)
    paste(img, plate(60, 17, FRAME, cut=3), 72, 8)
    paste(img, plate(54, 15, DEEP_TEAL, cut=2), 75, 10)
    for x in range(82, 125, 5):
        px.rect(img, FRAME, 0, x, 2, x+2, 6)
        px.rect(img, FRAME, 4, x, 3, x+2, 4)
    paste(img, plate(170, 26, DEEP_TEAL, cut=5), 17, 15)
    paste(img, plate(162, 23, PEARL, 3, 4), 21, 16)
    paste(img, plate(126, 17, FRAME, cut=3), 39, 19)
    paste(img, plate(119, 11, VIOLET, 0, 2), 42, 22)
    for x in (23, 163):
        paste(img, plate(18, 29, FRAME, cut=3), x, 13)
        paste(img, plate(14, 26, AMBER, cut=2), x+2, 14)
        paste(img, plate(10, 12, FRAME), x+4, 22)
        px.screw(img, x+8, 27, PEARL)
    # A pair of rolling indicators and a reflected glint on the lock escutcheon.
    for x in (47, 122):
        for i in range(6):
            phase = (i*2-frame) % 16
            paste(img, lamp(6, 7, EMERALD if 0 < phase <= 4 and frame else FRAME), x+i*6, 24)
    paste(img, plate(35, 26, DEEP_TEAL, 2, 4), 85, 13)
    paste(img, plate(27, 24, PEARL, 3, 3), 89, 14)
    paste(img, plate(17, 18, FRAME, 2, 2), 94, 17)
    paste(img, lamp(11, 12, EMERALD), 97, 20)
    dx = round(3*math.sin(cycle(frame)))
    px.rect(img, PEARL, 4, 102+dx, 22, 103+dx, 28)
    chase(img, frame, bool(frame))
    return painted(img)


def build_case_screen():
    # A shorter case sits directly on the inventory drawer.
    front = machine.front(None, lambda img: None)
    body = np.concatenate((front[:149], front[187:]))
    paste(body, plate(292, 105, DEEP_TEAL, cut=4), 4, 45)
    paste(body, glass(282, 16), 9, 49)
    paste(body, plate(286, 68, VIOLET, 0, 3), 7, 66)
    slots_at(body, 11, 69, 9, 2)
    paste(body, glass(282, 14), 9, 134)
    controls = [
        caption("Occupation", "carry.slots", 14, 51, 82),
        label("Used", 96, 51, 44, 12, 16, GOLD),
        caption("Count", "carry.items", 150, 51, 63),
        label("Total", 214, 51, 71, 12, 16, AQUA),
        caption("Help", "carry.help", 14, 135, 272),
        "$M.@Pockets #Storage { @Top = 332; @Height = 236; }",
        "$M.@Pockets #Hotbar { @Top = 576; @Height = 56; }",
    ]
    for i in range(18):
        controls.append(slot(f"Tray{i+1}", 11+31*(i % 9), 69+31*(i//9)))
    write_page(PAGES, ID, "carry", lid, body, controls)


if __name__ == "__main__":
    build_case_screen()
