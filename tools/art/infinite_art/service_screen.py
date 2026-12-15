"""Fitted plates, readouts and inventory drawers for the four service stations."""

import math

import numpy as np

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .fuel_generator_screen import picture
from .instrument_screen import STEPS, WORDS, level_cell, power
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, paste, save, well
from .solar_screen import glass, lamp, plate

WIDTH, HEIGHT = 204, 50
AQUA = "#89e2dd"
GREEN = "#8aeea8"
GOLD = "#ffcf79"
MUTED = "#b7bcc2"


def cycle(frame):
    """The parked pose is separate. Frames 1 to 16 take equal steps around one turn."""
    return math.tau * (frame - 1) / machine.TOP_FRAMES if frame else 0


def painted(img):
    """Let individual sparks and cut edges extend beyond the plates they sit on."""
    img[np.any(img[:, :, :3] != 0, axis=2), 3] = 1
    return img


def base():
    img = clear(WIDTH, HEIGHT)
    paste(img, plate(WIDTH, 11, FRAME, 2, 3), 0, 39)
    paste(img, plate(194, 8, PEARL, 3, 2), 5, 40)
    paste(img, plate(164, 6, DEEP_TEAL), 20, 42)
    for x in (7, 183):
        paste(img, plate(14, 10, AMBER, 2, 2), x, 39)
        px.screw(img, x+6, 43, FRAME)
    for x in (26, 158):
        paste(img, well(20, 4, FRAME, 1, (FRAME, 0), (DEEP_TEAL, 4)), x, 43)
        for i in range(x+2, x+19, 4):
            px.rect(img, FRAME, 3, i, 44, i+1, 45)
    return img


def beacon(img, x, y, colour, bright):
    paste(img, plate(12, 6, FRAME, cut=2), x, y)
    paste(img, lamp(8, 5, colour if bright else DEEP_TEAL), x+2, y)
    if bright:
        px.rect(img, PEARL, 4, x+4, y+1, x+6, y+1)


def chase(img, phase, active, colour=EMERALD):
    """Pairs of progress lights housed in the central rail."""
    paste(img, well(106, 6, FRAME, 1, (FRAME, 0), (DEEP_TEAL, 4)), 49, 42)
    for i in range(17):
        light = (phase-abs(i-8)) % 8
        x = 52+i*6
        px.rect(img, colour if active else FRAME, max(0, 4-light) if active else 2, x, 43, x+3, 46)


def cabinet(panel, extra=0):
    """Insert a control strip above the drawer without moving the side buttons."""
    front = machine.front(None, panel)
    if extra:
        front = np.concatenate((front[:190], clear(300, extra), front[190:]))
    paste(front, glass(288, 19+extra), 6, 185)
    return front


def slots_at(img, x, y, columns=1, rows=1):
    paste(img, plate(31*columns+5, 31*rows+5, PEARL, 3, 2), x-3, y-3)
    for j in range(rows):
        for i in range(columns):
            paste(img, machine.slot(30, True), x+i*31, y+j*31)


def slot(field, x, y):
    return f"$M.@MachineSlot #{field} {{ @Left = {x*2}; @Top = {y*2}; }}"


def essentials(extra=0):
    yield from power()
    yield f"$M.@Pockets #Storage {{ @Top = {408+extra*2}; @Height = 236; }}"
    yield f"$M.@Pockets #Hotbar {{ @Top = {652+extra*2}; @Height = 56; }}"


def caption(field, key, x, y, w, colour=MUTED, size=14):
    return label(field, x, y, w, 12, size, colour, text=WORDS + key)


def meter(body, folder, x, y, colour=EMERALD, pitch=5):
    """A twelve-part glass bar and a separate exact percentage label."""
    paste(body, well(STEPS*pitch+4, 10, FRAME, 0, (FRAME, 0), (FRAME, 4)), x-2, y-2)
    save(level_cell(pitch-1, 6, colour), folder / "Progress@2x.png")
    for i in range(STEPS):
        left = x+i*pitch
        px.rect(body, DEEP_TEAL, 1, left, y, left+pitch-2, y+5)
        yield picture(f"Progress{i+1}", folder.name+"/Progress", left, y, pitch-1, 6)
    yield label("Percent", x+STEPS*pitch+3, y-3, 23, 12, 14, GREEN)
