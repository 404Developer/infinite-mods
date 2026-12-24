"""Working field machines above their faceplates, with inventory grids and plot controls."""

import math

import numpy as np

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .fuel_generator_screen import finish, picture
from .instrument_screen import FRAMES, PAGES, STEPS, WORDS, hub, level_cell, levels, power, rail, tank, write_page
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, paste, save, symbol, well
from .solar_screen import anchor, glass, lamp, plate

BREAKER = "Circuitry_Block_Breaker"
PLACER = "Circuitry_Block_Placer"
CUTTER = "Circuitry_Tree_Cutter"
FERTILIZER = "Circuitry_Fertilizer"
WIDTH, HEIGHT = 232, 44


def plinth(frame):
    img = clear(WIDTH, HEIGHT)
    paste(img, rail(WIDTH, 15, EMERALD, frame), 0, 30)
    return img


def stroke(frame):
    return .5 - .5 * math.cos(math.tau * frame / FRAMES)


def carrier(frame, distance):
    """Two straight guide rods behind the carriage. Its ram slides through a fixed gland."""
    img = plinth(frame)
    paste(img, plate(192, 10, cut=3), 21, 25)
    for y in (7, 25):
        paste(img, plate(132, 6, PEARL, 2), 43, y)
    paste(img, plate(47, 33, DEEP_TEAL, 2, 5), 14, 2)
    paste(img, plate(39, 27, PEARL, 3, 4), 18, 5)
    paste(img, well(22, 20, FRAME, 1, (FRAME, 0), (PEARL, 4), 2), 23, 8)
    for y in range(11, 26, 4):
        px.rect(img, FRAME, 4, 26, y, 41, y)
        px.rect(img, FRAME, 0, 26, y+1, 41, y+1)
    paste(img, plate(distance + 16, 11, PEARL, 2), 51, 13)
    paste(img, plate(11, 22, AMBER, 2, 2), 49, 7)
    paste(img, lamp(7, 11, EMERALD if frame else FRAME), 51, 12)
    right = 60 + distance
    paste(img, plate(19, 31, cut=3), right, 3)
    for y in (4, 23):
        paste(img, plate(21, 9, DEEP_TEAL), right-1, y)
        px.rivet(img, right+4, y+3, PEARL)
        px.rivet(img, right+13, y+3, PEARL)
    return img, right + 16


def breaker_top(frame):
    """The drive advances against the face, shedding chips only on contact."""
    distance = round(23 * stroke(frame))
    img, x = carrier(frame, distance + 23)
    paste(img, plate(49, 30, FRAME, 3, 5), 168, 5)
    for offset, y, w, h in ((2, 9, 15, 15), (15, 6, 19, 14), (33, 10, 14, 9),
                             (6, 22, 16, 11), (22, 19, 20, 12)):
        stone = plate(w, h, FRAME, 3, 2)
        px.rect(stone, FRAME, 2, 4, 5, 7, 7)
        px.rect(stone, FRAME, 4, 5, 5, 7, 5)
        px.rect(stone, FRAME, 2, 12, 6, 14, 8)
        paste(img, stone, 168 + offset, y)
    paste(img, plate(25, 25, DEEP_TEAL, 2, 4), x, 6)
    for i in range(3):
        paste(img, plate(6, 21, cut=1), x+3+i*7, 8)
    paste(img, plate(10, 33, AMBER, 2, 3), x+21, 2)
    for i in range(3):
        height = 29 - 6*i
        drum = plate(10, height, cut=2)
        for j in range(3):
            phase = math.tau * ((frame + 2*i)/FRAMES + j/3)
            y = (height-1) * .5 * (1 + math.sin(phase))
            if math.cos(phase) >= 0:
                paste(drum, plate(9, 6, AMBER, 2, 1), 1, round(y) - 3)
        paste(img, drum, x+30+i*8, 18-height//2)
    if frame:
        for i in range(5):
            age = frame - 6 - i % 4
            if 0 <= age < 6:
                y = 13 + i*3 - 6*age + age*age
                paste(img, px.fill(3, 2, PEARL, 2), 167 - age*(2+i), y)
    return img


def placer_top(frame):
    """The grips push a single tile along the rails and leave it on the receiving pad."""
    travel = round(62 * stroke(frame))
    img, x = carrier(frame, 13 + travel)
    paste(img, plate(65, 10, cut=2), 151, 25)
    for i in range(5):
        paste(img, hub(8), 158+11*i, 26)
    paste(img, plate(12, 33, DEEP_TEAL, 3, 2), x, 2)
    paste(img, lamp(7, 19, EMERALD if frame else FRAME), x+2, 9)
    opened = round(3 * max(0, 1-abs(frame-10)/3))
    for y in (4-opened, 28+opened):
        paste(img, plate(34, 6, AMBER, 2), x+5, y)
    tile = plate(21, 19, PEARL, 3, 2)
    paste(tile, plate(13, 11, DEEP_TEAL, 2, 2), 4, 4)
    paste(tile, lamp(7, 5, EMERALD if frame else FRAME), 7, 7)
    if frame < 9:
        paste(img, tile, x+12, 9)
    else:
        # The mouth of the conveyor hides the bottom of the outgoing and incoming tiles.
        drop = min(19, max(0, frame-11) * 5)
        paste(img, tile[:19-drop], 163 + min(frame-8, 4)*7, 9 + drop)
        if frame >= 13:
            rise = (16-frame)*5
            paste(img, tile[:19-rise], x+12, 9 + rise)
    return img


def sprig(size, bright):
    """Leaves are folded from the stem outwards."""
    plant = clear(23, 22)
    ramp = EMERALD if bright else DEEP_TEAL
    pxmask = px.fill(3, size, ramp, 1)
    px.rect(pxmask, ramp, 3, 1, 0, 1, size-1)
    paste(plant, pxmask, 10, 22-size)
    blade = symbol(("#####.....", "#######...", ".#######..", ".########.",
                    "..########", "....######", ".......###"), ramp, (4, 2, 0))
    for i, y in enumerate(range(22-size-3, 15, 6)):
        paste(plant, blade if i % 2 == 0 else blade[:, ::-1], 1 if i % 2 == 0 else 12, y)
    return plant


def cutter_top(frame):
    """A broad turning roller pulls the patterned bark under a green guard."""
    img = plinth(frame)
    timber = plate(190, 15, AMBER, 1, 4)
    for x in range(-10, 185, 12):
        shift = (3 * frame) % 12
        for y, length in ((4, 5), (9, 8)):
            start = x + shift + y % 3
            px.rect(timber, AMBER, 0, start, y, start+length, y+1)
            px.rect(timber, AMBER, 3, start+1, y, start+length-1, y)
    paste(img, timber, 21, 18)
    paste(img, sprig(16, True), 22, 3)
    paste(img, sprig(12, True), 41, 5)
    paste(img, hub(17, AMBER), 196, 17)
    paste(img, hub(11, AMBER, 3), 199, 20)
    paste(img, hub(5, AMBER, 0), 202, 23)
    paste(img, plate(114, 29, FRAME, 1, 8), 59, 8)
    drum = plate(94, 22, PEARL, 2, 5)
    for x in range(6, 90, 11):
        px.rect(drum, FRAME, 1, x+3, 1, x+6, 20)
        for i in range(4):
            angle = math.tau * (frame / (4*FRAMES) + i / 4 + x / 120)
            if math.cos(angle) > 0:
                y = round(8 + 8 * math.sin(angle))
                paste(drum, plate(9, 6, AMBER, 2, 1), x, y)
    paste(img, drum, 69, 13)
    paste(img, plate(100, 13, EMERALD, 1, 5), 66, 2)
    paste(img, plate(78, 8, DEEP_TEAL, 2, 2), 77, 1)
    paste(img, lamp(32, 7, EMERALD if frame else FRAME), 100, 3)
    for x in (56, 161):
        paste(img, plate(15, 29, PEARL, 3, 4), x, 7)
        paste(img, hub(11, DEEP_TEAL), x+2, 18)
        px.rivet(img, x+6, 22, AMBER)
    if frame:
        for i in range(6):
            age = (frame + 3*i) % 8
            paste(img, px.fill(2, 2, AMBER, 4), 175 + age * (2+i%2), 19 - 5*age + age*age//2)
    return img


def fertilizer_top(frame):
    img = plinth(frame)
    for sign in (-1, 1):
        for i in range(3):
            center = 116 + sign * (60+i*18)
            age = (frame - i*2) % FRAMES
            height = 8 + round(8*stroke(age)) if frame else 6
            paste(img, sprig(height, frame), center-11, 11)
        paste(img, plate(38, 8, DEEP_TEAL), 66 if sign < 0 else 128, 20)
        nozzle = 65 if sign < 0 else 167
        paste(img, hub(16, AMBER), nozzle-8, 16)
        paste(img, hub(10), nozzle-5, 19)
        px.rivet(img, nozzle-1, 23, AMBER)
        if frame:
            for i in range(5):
                t = (frame + 3*i) % FRAMES / FRAMES
                x = nozzle + sign * round(4+38*t)
                y = 22 - round((62+i*5) * t * (1-t))
                paste(img, px.fill(3, 2, EMERALD, 4 if i % 2 else 3), x-1, y)
    paste(img, plate(44, 23, cut=6), 94, 14)
    paste(img, plate(74, 23, PEARL, 3, 5), 79, 3)
    paste(img, glass(60, 22), 86, 4)
    # The crystal charge falls towards the point of the hopper.
    for i in range(8):
        phase = (3*i + frame) % FRAMES
        height = 9 - abs(i-4) + round(3*math.sin(phase * math.tau / FRAMES))
        paste(img, plate(7, height+4, EMERALD if frame else DEEP_TEAL, 2, 2), 89+i*7, 19-height)
    paste(img, plate(76, 6, DEEP_TEAL, 3, 2), 78, 0)
    paste(img, plate(68, 7, PEARL, 3, 2), 82, 22)
    paste(img, plate(43, 7, DEEP_TEAL, 2, 2), 95, 28)
    paste(img, lamp(25, 6, EMERALD if frame else FRAME), 104, 29)
    return img


# Layout positions are in painted texels. ItemGrid slots use the shared 30-texel size.
MACHINES = ((BREAKER, "breaker", breaker_top), (PLACER, "placer", placer_top),
            (CUTTER, "cutter", cutter_top), (FERTILIZER, "fertilizer", fertilizer_top))
INPUT_X, INPUT_Y = 50, 75
MODE = (38, 72, 46, 46)
SIZE = (207, 186, 84, 16)
WATER = (102, 92, 44, 2)
ARROW = ("###..", ".###.", "..###", "..###", ".###.", "###..")


def slot_at(name, i):
    columns = 2 if name == BREAKER else 3
    return (90 if columns == 2 else 49) + (i % columns)*31, 58 + (i // columns)*31


def panel(img, name):
    paste(img, glass(122, 68), 34, 55)
    if name in (BREAKER, CUTTER):
        n = 2 if name == BREAKER else 3
        x, y = slot_at(name, 0)
        paste(img, plate(n*31 + 5, 67, PEARL, 3, 2), x-3, y-3)
        if name == CUTTER:
            for x in (38, 143):
                paste(img, well(9, 54, FRAME, 1, (FRAME, 0), (FRAME, 4), 1), x, 62)
                for py in range(65, 114, 5):
                    px.rect(img, FRAME, 4, x+2, py, x+6, py+1)
                    px.rect(img, FRAME, 0, x+2, py+2, x+6, py+2)
    else:
        paste(img, machine._slot_frame(), INPUT_X-3, INPUT_Y-3)
        px.rect(img, DEEP_TEAL, 1, 94, 60, 94, 117)
        if name == FERTILIZER:
            tank(img, *WATER)
        else:
            paste(img, glass(48, 49), 100, 69)
            paste(img, plate(22, 6, PEARL), 113, 111)
            paste(img, lamp(10, 5, AMBER), 119, 111)


def face(name):
    img = machine.front(None, lambda body: panel(body, name))
    strip = plate(288, 18, cut=2)
    paste(strip, well(286, 16, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4), 1), 1, 1)
    for x in (65, 196):
        paste(strip, plate(3, 16, cut=0), x, 1)
        for y in (4, 12):
            px.rivet(strip, x, y, FRAME)
    paste(strip, well(66, 10, FRAME, 0, (FRAME, 0), (FRAME, 4)), 108, 4)
    for i in range(STEPS):
        px.rect(strip, DEEP_TEAL, 1, 111+i*5, 6, 114+i*5, 11)
    paste(img, strip, 6, 185)
    return img


def plot(size, miniature):
    """Nearest row touches the machine, width expands equally on each side of its centre."""
    pitch = 2 if miniature else 8
    width = 5*pitch - 1
    graph = clear(width, width)
    for z in range(5):
        for x in range(5):
            active = z < size and abs(x - 2) <= size//2
            if miniature:
                tile = px.fill(1, 1, PEARL if active else DEEP_TEAL, 4 if active else 0)
            else:
                tile = lamp(7, 7, EMERALD) if active else plate(7, 7, FRAME, 1)
            paste(graph, tile, x*pitch, (4-z)*pitch)
    return graph


def key(width, height, look):
    face = plate(width, height, cut=2)
    tone = 3 if look == "Hovered" else 1 if look == "Pressed" else 2
    paste(face, plate(width-2, height-2, DEEP_TEAL, tone, 2), 1, 1)
    y = 1 if look == "Pressed" else 0
    if height == SIZE[3]:
        paste(face, well(13, 13, FRAME, 1, (FRAME, 0), (DEEP_TEAL, 4)), 3, 1+y)
        paste(face, symbol(ARROW, AMBER, (4, 3, 1)), width-10, 5+y)
        for i in range(4, 15, 2):
            px.rect(face, FRAME, 2, i, 3+y, i, 11+y)
        px.rect(face, DEEP_TEAL, 1 if tone > 1 else 0, 17, 5, width-12, 5)
    else:
        paste(face, glass(30, 28), 8, 3+y)
        px.rect(face, DEEP_TEAL, 1 if tone > 1 else 0, 4, 42, 41, 42)
        paste(face, symbol(ARROW, AMBER, (4, 3, 1)), 39, 14+y)
    return finish(face)


def mode_icon(plant):
    if plant:
        return sprig(18, True)
    img = clear(23, 22)
    for x, y in ((2, 3), (11, 4), (6, 10)):
        paste(img, plate(13, 10, FRAME, 3, 2), x, y)
        px.rect(img, PEARL, 1, x+2, y+2, x+8, y+2)
        px.rect(img, FRAME, 2, x+6, y+5, x+10, y+5)
    return img


def button(name, field, bounds, content):
    path = f"{name}/{field}"
    children = "\n      ".join(part.replace("\n", "\n  ") for part in content)
    if children:
        children = "\n      " + children
    return f"""Button #{field} {{
      {anchor(*bounds)}
      Style: (
        Default: (Background: "{path}.png"),
        Hovered: (Background: "{path}Hovered.png"),
        Pressed: (Background: "{path}Pressed.png"),
        Sounds: $C.@ButtonSounds
      );{children}
    }}"""


def controls(name):
    yield from power()
    output = name in (BREAKER, CUTTER)
    if output:
        for i in range(4 if name == BREAKER else 6):
            x, y = slot_at(name, i)
            yield f"$M.@MachineSlot #Output{i+1} {{ @Left = {2*x}; @Top = {2*y}; }}"
    else:
        yield f"$M.@MachineSlot #Input {{ @Left = {2*INPUT_X}; @Top = {2*INPUT_Y}; }}"
    if name == BREAKER:
        yield label("ModeLabel", 38, 59, 46, 12, 14, "#b7bcc2", text=WORDS + "field.mode")
        yield button(name, "Mode", MODE, (
            picture("Crops", name + "/Crops", 12, 6, 23, 22),
            picture("Terrain", name + "/Terrain", 12, 6, 23, 22),
            label("ModeText", 2, 31, 42, 12, 14, "#f0f2f4")))
    elif name == PLACER:
        yield label("Material", 37, 59, 56, 12, 14, "#ffcf79", text=WORDS + "placer.material")
        yield label("AreaLabel", 97, 58, 55, 11, 14, "#8aeea8", text=WORDS + "field.area")
        for size in (1, 3, 5):
            yield picture(f"Plot{size}", f"{name}/Plot{size}", 105, 72, 39, 39)
    elif name == FERTILIZER:
        yield label("Boost", 37, 59, 56, 12, 14, "#8aeea8")
        yield label("WaterLabel", 97, 58, 55, 11, 14, "#89e2dd", text=WORDS + "field.water")
        yield from levels(name, "Water", *WATER)
        yield label("WaterAmount", 97, 96, 55, 11, 13, "#d6d8da")
        yield label("Dose", 97, 107, 55, 11, 13, "#89e2dd")
        yield "$M.@Collect #CollectWater { @Left = 194; @Top = 116; @Width = 110; @Height = 98; }"
    yield "$M.@NameplateButton #Ports { @Left = 29; @Top = 374; }"
    yield label("ProgressLabel", 75, 188, 38, 12, 14, text=WORDS + "field.progress")
    for i in range(STEPS):
        yield picture(f"Progress{i+1}", name + "/Progress", 117+i*5, 191, 4, 6)
    yield label("Percent", 180, 188, 21, 12, 14, "#8aeea8")
    if name == CUTTER:
        yield label("ItemsLabel", 208, 188, 38, 12, 14, text=WORDS + "field.stored")
        yield label("Items", 246, 188, 42, 12, 15, "#ffcf79")
    else:
        mini = [picture(f"Area{n}", f"{name}/Area{n}", 5, 3, 9, 9) for n in (1, 3, 5)]
        yield button(name, "Size", SIZE, [*mini, label("SizeText", 17, 2, 56, 12, 14, "#f0f2f4")])
    yield "$M.@Pockets #Storage { @Top = 408; @Height = 236; }"
    yield "$M.@Pockets #Hotbar { @Top = 652; @Height = 56; }"


def save_all(pages):
    for name, title, header in MACHINES:
        folder = pages / name
        save(level_cell(4, 6, EMERALD), folder / "Progress@2x.png")
        if name != CUTTER:
            for look in machine.LOOKS:
                save(key(*SIZE[2:], look), folder / f"Size{look}@2x.png")
            for n in (1, 3, 5):
                save(plot(n, True), folder / f"Area{n}@2x.png")
                if name == PLACER:
                    save(plot(n, False), folder / f"Plot{n}@2x.png")
        if name == BREAKER:
            for look in machine.LOOKS:
                save(key(*MODE[2:], look), folder / f"Mode{look}@2x.png")
            save(mode_icon(True), folder / "Crops@2x.png")
            save(mode_icon(False), folder / "Terrain@2x.png")
        if name == FERTILIZER:
            save(level_cell(WATER[2], WATER[3]-1, DEEP_TEAL), folder / "Water@2x.png")
        write_page(pages, name, title, header, face(name), controls(name))


if __name__ == "__main__":
    save_all(PAGES)
