"""The field guide is a stitched work journal. Three windows reveal each running cutaway in order."""

import math

import numpy as np

from . import pixel as px
from .model import save_png
from .pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from .screen import LOOKS, box, clear, disc, ink, paste, relief, symbol


NAME = "Kinetic_Field_Guide"
W, H = 510, 316
WINDOW, TRACK, FRAMES = 62, 26, 12
SCENES = ("DRIVE", "GEARS", "PRESS", "BELT", "PIPE", "TRAVEL", "HOIST", "TRAIN",
          "PULSE", "PLANT", "BUILD", "WIND", "FARM", "HEAT", "RING")
INK = "#33291e"
BLUE = "#0b3962"
CHALK = "#fff5d9"
GOLD = "#ffdb71"
WORDS = "%kinetic.customUI.guide."


def plate(w, h, ramp, tone, cut=2):
    return relief(box(w, h, cut), ramp, tone, light=min(ramp.top, tone+1), dark=max(0, tone-1))


def rule(pic, x, y, width, ramp=BRASS):
    for tone in (1, 3):
        px.rect(pic, ramp, tone, x, y, x+width-1, y)
        y += 1


def pin(pic, x, y):
    paste(pic, relief(disc(5), GRAPHITE, 0), x-2, y-2)
    paste(pic, relief(disc(3), BRASS, 3), x-1, y-1)
    px.put(pic, COPPER, 1, x, y)


def wheel(r, theta, ramp=BRASS, spokes=6):
    side = 2*r+1
    img = clear(side, side)
    x, y = px.grid(side, side)
    d = np.hypot(x-r, y-r)
    angle = np.arctan2(y-r, x-r) - theta
    teeth = (np.cos(2*spokes*angle) > 0) & (d > r-3)
    rim = (d >= r-3) & (d <= r-1)
    rays = (np.cos(spokes*angle) > .64) & (d <= r-2)
    outline = ((teeth | rim | rays) & (d <= r+.3)) | (d <= 2.5)
    paste(img, relief(outline, ramp, 2, light=4, dark=0), 0, 0)
    paste(img, relief(disc(3), TEAL, 2), r-1, r-1)
    return img


def strap(w, h, material):
    pic = plate(w, h, material, 2)
    for x in range(4, w-4, 4):
        px.rect(pic, COPPER, 4, x, 2, x+1, 2)
        px.rect(pic, COPPER, 3, x, h-3, x+1, h-3)
    return pic


def paper():
    """Fold, ruled edge and occasional handmade paper flecks, with quiet text areas."""
    pic = plate(231, 278, IVORY, 2, 4)
    x, y = px.grid(231, 278)
    inside = (x > 2) & (x < 227) & (y > 1) & (y < 275)
    ink(pic, inside & ((x*93 + y*53 + x*y) % 577 < 2), (IVORY, 1))
    for i in range(7):
        px.rect(pic, IVORY, 0 if i < 2 else 1, 230-i, 4-i//2, 230-i, 273+i//2)
    px.rect(pic, IVORY, 3, 221, 5, 221, 272)
    px.raised(pic, IVORY, 6, 6, 220, 271, 1, 3)
    return pic


def front():
    pic = clear(W, H)
    # Bound cover, page edges, folded place ribbons and reinforced corners.
    paste(pic, plate(498, 303, GRAPHITE, 0, 7), 6, 5)
    paste(pic, strap(494, 299, COBALT), 8, 7)
    for x in (16, W-20):
        for y in range(19, 291, 5):
            px.rect(pic, TEAL, 2, x-4 if x == 16 else x+7, y,
                    x-4 if x == 16 else x+7, y+1)
    for x in (28, 433):
        paste(pic, strap(18, 33, RED), x, 281)
        for i in range(4):
            pic[314-i:, x+8-i:x+10+i] = 0
    for left in (True, False):
        x = 17 if left else 261
        for d in (6, 4, 2):
            paste(pic, plate(233, 277, IVORY, 1, 5), x-1, 15+d)
        paste(pic, paper() if left else paper()[:, ::-1], x, 15)
        for sign in (-1, 1):
            xx = x-7 if left else x+223
            yy = 9 if sign < 0 else 281
            corner = clear(16, 21)
            a, b = px.grid(16, 21)
            paste(corner, relief(a+b < 16, BRASS, 3), 0, 0)
            pin(corner, 4, 4)
            paste(pic, corner[::(-sign), ::(1 if left else -1)], xx, yy)
    paste(pic, plate(12, 286, RED, 1), 249, 11)
    for y in range(28, 277, 25):
        for x in (243, 266):
            paste(pic, relief(disc(6), GRAPHITE, 0), x-2, y)
        paste(pic, plate(24, 5, BRASS, 3), 243, y)
        for x in (247, 260):
            paste(pic, plate(3, 7, COPPER, 2, 1), x, y-1)
    paste(pic, wheel(10, .12), 32, 24)
    rule(pic, 31, 46, 201)
    paste(pic, plate(204, 19, COBALT, 1), 30, 50)
    paste(pic, plate(204, 20, IVORY, 1), 30, 72)
    paste(pic, plate(200, 16, GRAPHITE, 1), 32, 74)
    for i in range(7):
        px.rect(pic, IVORY, 1, 32, 95+i*24, 230, 95+i*24)
        px.rect(pic, IVORY, 3, 32, 96+i*24, 230, 96+i*24)
    for i in range(6):
        paste(pic, plate(20, 20, COBALT, 1), 33, 98+24*i)
    rule(pic, 31, 264, 201)
    rule(pic, 276, 50, 202)
    # A blue drafting plate and separate item mounts, total width three inspection windows.
    paste(pic, plate(206, 88, BRASS, 2, 3), 274, 54)
    paste(pic, plate(202, 84, COBALT, 0), 276, 56)
    for x in range(284, 475, 8):
        px.rect(pic, COBALT, 1, x, 58, x, 137)
    for y in range(59, 138, 8):
        px.rect(pic, COBALT, 1, 278, y, 475, y)
    for x in (279, 474):
        for y in (59, 136):
            pin(pic, x, y)
    for i in range(3):
        x = 284 + i*62
        paste(pic, plate(58, 46, COBALT, 1, 3), x+2, 59)
        paste(pic, plate(52, 3, TEAL, 1, 1), x+5, 91)
    for x in (342, 404):
        paste(pic, arrow(1, BRASS), x, 73)
    px.rect(pic, COBALT, 3, 283, 107, 469, 107)
    rule(pic, 276, 159, 202)
    # Folded troubleshooting note pinned near the bottom of the right page.
    paste(pic, plate(203, 39, IVORY, 1), 275, 222)
    paste(pic, plate(201, 37, IVORY, 3), 276, 222)
    paste(pic, strap(11, 38, RED), 277, 221)
    paste(pic, symbol(("..####..", ".######.", "##....##", "......##", "....###.",
                       "...###..", "...##...", "........", "...##..."), IVORY, (3, 3, 2)), 278, 235)
    rule(pic, 276, 264, 202)
    return pic


def arrow(direction, ramp=IVORY):
    mark = symbol(("..##....", "..###...", "...###..", "#######.", "########", "#######.",
                   "...###..", "..###...", "..##...."), ramp, (ramp.top, ramp.top-1, 1))
    return mark if direction > 0 else mark[:, ::-1]


def bracket(w, h, ramp, tone):
    pic = clear(w, h)
    for i in range(2):
        px.border(pic, ramp, i, i, w-1-i, h-1-i, tone)
    pic[..., 3] = pic[..., :3].any(axis=2)
    return pic


def key(kind, w, h, look):
    lit = {"": 2, "Hovered": 3, "Pressed": 1}[look]
    if kind in ("Row", "Piece"):
        if look:
            return bracket(w, h, TEAL if kind == "Row" else BRASS, lit)
        # Keep the picture and label visible through the resting button.
        pic = clear(w, h)
        paste(pic, px.fill(2, 2, BRASS, 3), w-5, h//2-1 if kind == "Row" else 3)
        return pic
    if kind == "Close":
        pic = plate(w, h, BRASS, 2, 3)
        paste(pic, plate(w-4, h-4, RED, lit, 2), 2, 2)
        for p in range(-4, 5):
            for s in (-1, 1):
                px.rect(pic, IVORY, 3, w//2+p, h//2+s*p, w//2+p+1, h//2+s*p+1)
        return pic
    pic = plate(w, h, BRASS, lit, 2)
    ramp = RED if kind in ("Save", "Resume") else COBALT
    paste(pic, plate(w-4, h-4, ramp, lit, 1), 2, 2)
    if kind in ("Left", "Right"):
        paste(pic, arrow(-1 if kind == "Left" else 1), w//2-4, h//2-4)
    if kind == "Resume":
        paste(pic, wheel(6, .22), 6, 5)
    return pic


def line(pic, x1, y1, x2, y2, ramp, tone):
    n = max(abs(x2-x1), abs(y2-y1), 1)
    for t in range(n+1):
        px.put(pic, ramp, tone, round(x1+(x2-x1)*t/n), round(y1+(y2-y1)*t/n))


def cutaway(scene, frame):
    """Three equal windows, progressing from power to transmission to the output."""
    img = clear(WINDOW*3, TRACK)
    cycle = frame / FRAMES
    phase = math.tau * cycle
    lift = round((1-math.cos(phase))*6)

    def shaft(x, y, w):
        paste(img, plate(w, 5, STEEL, 2, 1), x, y-2)
        for i in range(x+frame % 5, x+w-2, 5):
            px.rect(img, TEAL, 3, i, y, i+1, y+1)

    def cog(x, y, r=9, multiple=1):
        paste(img, wheel(r, phase*multiple, BRASS if multiple > 0 else STEEL, 4), x-r, y-r)

    def belt(x, end):
        paste(img, plate(end-x, 8, STEEL, 2, 3), x, 16)
        for i in range(x+frame % 6, end-4, 6):
            paste(img, px.fill(3, 2, GRAPHITE, 1), i, 17)
        for i in range(x+4, end-1, 15):
            paste(img, relief(disc(4), GRAPHITE, 1), i-1, 19)

    def dial(x):
        paste(img, relief(disc(22), STEEL, 3), x-11, 2)
        paste(img, relief(disc(18), IVORY, 2), x-9, 4)
        for tick in (-6, -3, 0, 3, 6):
            px.put(img, GRAPHITE, 1, x+tick, 6+abs(tick)//2)
        line(img, x, 13, x+4+round(math.sin(phase)), 8, RED, 3)
        pin(img, x, 13)

    if scene == "DRIVE":
        shaft(5, 13, 176)
        for x in (20, 46, 129, 158):
            paste(img, plate(5, 13, BRASS, 2, 1), x, 7)
        dial(89)
        tip = 165+round(9*math.cos(phase)), 13+round(9*math.sin(phase))
        line(img, 165, 13, *tip, BRASS, 4)
        pin(img, *tip)
    elif scene == "GEARS":
        shaft(5, 12, 45)
        shaft(66, 19, 114)
        # The witness marks make the reverse, two-to-one motion visible even on a small dial.
        for x, y, r, angle, material, rays in ((50, 12, 12, phase, BRASS, 6),
                                               (66, 19, 6, -2*phase, STEEL, 3)):
            paste(img, wheel(r, angle, material, rays), x-r, y-r)
            dx, dy = round((r-2)*math.cos(angle)), round((r-2)*math.sin(angle))
            paste(img, px.fill(2, 2, RED, 3), x+dx, y+dy)
        dial(151)
    elif scene in ("PRESS", "BELT"):
        belt(3, 182)
        if scene == "PRESS":
            x = 87 + 20*(min(0, frame-4) + max(0, frame-7))
            if frame < 6:
                paste(img, plate(11, 6, COPPER, 3), x, 10)
            else:
                paste(img, plate(16, 3, COPPER, 3, 1), x-2, 13)
        else:
            paste(img, plate(11, 6, COPPER, 3), frame*15+4, 10)
        for post in (21, 150):
            paste(img, plate(5, 14, STEEL, 1), post, 2)
        if scene == "PRESS":
            paste(img, plate(6, 4+lift//2, STEEL, 3), 90, 1)
            paste(img, plate(19, 5, BRASS, 3), 84, 3+lift//2)
        else:
            cog(94, 7, 6)
    elif scene == "WIND":
        for x in (9, 69, 127):
            for y in (5, 13, 21):
                start = x + (frame*2 + y) % 20
                px.rect(img, TEAL, 2, start, y, start+8, y)
        for x, radius in ((35, 5), (93, 10), (155, 11)):
            shaft(x-19, 13, 17)
            for k in range(4):
                a = phase/4 + k*math.pi/2
                for offset in range(-2, 3 if x == 155 else -1):
                    dx = round(radius*math.cos(a)-offset*math.sin(a))
                    dy = round(radius*math.sin(a)+offset*math.cos(a))
                    line(img, x, 13, x+dx, 13+dy, IVORY if x == 155 else BRASS, 3)
            pin(img, x, 13)
    elif scene == "FARM":
        for x in range(6, 185, 12):
            paste(img, plate(11, 5, COPPER, 1, 1), x-5, 21)
            height = 3 + (x//12-frame) % 12
            px.rect(img, TEAL, 3, x, 21-height, x+1, 20)
            for d in (-1, 1):
                line(img, x, 22-height//2, x+4*d, 18-height//2, TEAL, 2)
            if height >= 11:
                paste(img, plate(5, 6, BRASS, 3, 1), x-2, 17-height)
        paste(img, plate(15, 5, STEEL, 3), frame*12, 1)
        px.rect(img, IVORY, 2, frame*12+7, 5, frame*12+8, 8)
    elif scene == "HEAT":
        cog(30, 13, 10)
        for x in range(42+frame % 6, 174, 12):
            for y in (6, 12):
                px.rect(img, BRASS if x >= 88 else TEAL, 3, x, y, x+5, y)
        paste(img, plate(24, 5, COPPER, 2), 80, 20)
        for i in range(5):
            x = 82+4*i
            px.rect(img, RED, 3, x, 9+(i+frame) % 6, x+3, 19)
            px.rect(img, BRASS, 4, x+1, 14+(i+frame) % 4, x+2, 19)
        paste(img, plate(29, 6, STEEL, 3), 138, 19)
        paste(img, plate(17, 9, BRASS if frame >= 6 else IVORY, 2, 3), 144, 10)
    elif scene == "RING":
        # The worked example has a five-by-four perimeter and its controller on the near edge.
        path = ((2, 3), (1, 3), (0, 3), (0, 2), (0, 1), (0, 0), (1, 0),
                (2, 0), (3, 0), (4, 0), (4, 1), (4, 2), (4, 3), (3, 3))
        for stage in range(3):
            for i, (u, v) in enumerate(path):
                x, y = 8+stage*WINDOW+10*u, 2+6*v
                if stage == 0 and i not in (0, 2, 5, 9, 12):
                    px.rect(img, TEAL, 2, x+3, y+1, x+5, y+2)
                    continue
                material = BRASS if i == 0 else TEAL if i in (3, 10) and stage == 2 else STEEL
                paste(img, plate(9, 5, material, 2, 1), x, y)
                if stage == 2 and i == int(cycle*len(path)):
                    paste(img, relief(disc(7), BRASS, 4), x+1, y-1)
                    px.rect(img, IVORY, 3, x+3, y+1, x+5, y+3)
        for x in (56, 118):
            paste(img, arrow(1, BRASS), x, 9)
    elif scene == "PIPE":
        for x in (11, 145):
            paste(img, plate(28, 24, STEEL, 2), x, 1)
            paste(img, plate(22, 19, COBALT, 0), x+3, 3)
            fill = (4+lift) if x == 145 else (16-lift)
            paste(img, px.fill(20, fill, TEAL, 2), x+4, 21-fill)
        shaft(39, 13, 106)
        cog(92, 13)
    elif scene in ("TRAVEL", "TRAIN"):
        shift = round((1-math.cos(phase))*74)
        y = 2 if scene == "TRAVEL" else 20
        shaft(2, y, 182)
        if scene == "TRAIN":
            for x in range(6, 180, 12):
                px.rect(img, COPPER, 3, x, 22, x+4, 25)
            paste(img, plate(28, 11, RED, 2), shift+4, 5)
            for x in (9, 26):
                cog(shift+x, 17, 4)
            paste(img, plate(7, 8, BRASS, 3), 173, 2)
            px.rect(img, STEEL, 3, 176, 10, 177, 18)
        else:
            paste(img, plate(24, 8, STEEL, 3), shift+6, 1)
            paste(img, plate(8, 10, BRASS, 3), shift+14, 8)
            cog(shift+18, 18, 6)
            px.rect(img, COPPER, 2, 5, 24, 181, 25)
    elif scene == "HOIST":
        for x in (25, 87, 154):
            paste(img, plate(5, 26, STEEL, 2), x, 0)
            px.rect(img, IVORY, 2, x+9, 0, x+9, lift+7)
            paste(img, plate(24, 6, COPPER, 3), x-2, lift+7)
            pin(img, x+9, 4)
        px.rect(img, STEEL, 3, 23, 23, 175, 24)
    elif scene == "PULSE":
        lit = frame < 7
        px.rect(img, TEAL, 3 if lit else 0, 23, 16, 163, 17)
        line(img, 25, 16, 33 if lit else 17, 6, IVORY, 2)
        pin(img, 33 if lit else 17, 6)
        for i in (25, 70, 110, 162):
            paste(img, plate(9, 6, BRASS, 2), i-4, 15)
        paste(img, relief(disc(14), BRASS if lit else STEEL, 4 if lit else 1), 155, 2)
    elif scene == "PLANT":
        for x in (28, 91, 151):
            paste(img, plate(24, 23, STEEL, 2), x-11, 1)
            paste(img, plate(20, 19, COBALT, 1), x-9, 3)
            for i in range(3):
                px.rect(img, TEAL, 1+(i+frame//2)%3, x-6+i*6, 6, x-3+i*6, 19)
        for x in (42, 105):
            shaft(x, 13, 31)
    else:
        for col in range(9):
            x = 4+col*20
            for row in range(1+(col+frame//4)%3):
                paste(img, plate(15, 7, (STEEL, BRASS, TEAL)[(row+col)%3], 2, 1), x, 18-row*8)
    # Pixel strokes supply RGB only. Preserve the transparency outside the cutaway.
    img[img[..., :3].any(axis=2), 3] = 1
    return img


CAPS = {"Row": (202, 23), "Piece": (58, 46), "Close": (21, 21),
        "Left": (29, 19), "Right": (29, 19), "Action": (64, 22),
        "Save": (37, 18), "Resume": (202, 22)}


def anchor(x, y, w, h):
    return f"Anchor: (Left: {2*x}, Top: {2*y}, Width: {2*w}, Height: {2*h});"


def label(name, x, y, w, h, size=16, color=INK, bold=False, middle=False, text=None, *, hidden=False):
    ident = " #"+name if name else ""
    align = "HorizontalAlignment: Center, " if middle else ""
    value = WORDS+text if text else '""'
    visibility = "\n      Visible: false;" if hidden else ""
    return f"""Label{ident} {{
      {anchor(x,y,w,h)}{visibility}
      Style: (FontSize: {size}, RenderBold: {str(bold).lower()}, TextColor: {color}, {align}VerticalAlignment: Center);
      Text: {value};
    }}"""


def picture(name, path, x, y, w, h):
    return f"""Group #{name} {{
      {anchor(x,y,w,h)}
      Background: "{NAME}/{path}.png";
      Visible: false;
    }}"""


def button(name, art, x, y, *, caption="", dynamic="", size=16, bounds=None, hidden=False):
    w, h = bounds or CAPS[art]
    visibility = "\n      Visible: false;" if hidden else ""
    child = ""
    if caption or dynamic:
        start = 20 if art == "Resume" else 1
        child = label(dynamic, start, 0, w-start-1, h, size, CHALK, True, True, caption)
    return f"""Button #{name} {{
      {anchor(x,y,w,h)}{visibility}
      Style: (
        Default: (Background: "{NAME}/{art}.png"),
        Hovered: (Background: "{NAME}/{art}Hovered.png"),
        Pressed: (Background: "{NAME}/{art}Pressed.png"),
        Sounds: $C.@ButtonSounds
      );
      {child}
    }}"""


def item(name, x, y, size):
    return f"""ItemGrid #{name} {{
      {anchor(x,y,size,size)}
      SlotsPerRow: 1;
      AreItemsDraggable: false;
      RenderItemQualityBackground: false;
      RenderEmptySlots: false;
      ShowScrollbar: false;
      Style: (SlotSize: {2*size}, SlotIconSize: {2*size-2}, SlotSpacing: 0, SlotBackground: "{NAME}/Slot.png");
    }}"""


def controls():
    # BlockScreen sends an initial visibility command only for controls that start on.
    yield label("GuideHeading", 54, 22, 121, 23, 17, BLUE, True, True, "title", hidden=True)
    yield label("GuideShort", 54, 22, 70, 23, 14, BLUE, True, True, "shortTitle", hidden=True)
    yield button("Goals", "Action", 126, 22, caption="goals", bounds=(50, 22), size=15, hidden=True)
    yield button("Recipes", "Action", 180, 22, caption="recipes", bounds=(53, 22), size=15)
    yield button("GroupPrev", "Left", 30, 50)
    yield label("Section", 60, 50, 144, 19, 17, GOLD, True, True)
    yield button("GroupNext", "Right", 205, 50)
    yield f"""TextField #Search {{
      {anchor(32,74,200,16)}
      Padding: (Left: 40, Right: 32);
      Decoration: (Default: (
        Icon: (Texture: "{NAME}/Search.png", Width: 24, Height: 24, Offset: 8),
        ClearButtonStyle: (
          Texture: (TexturePath: "{NAME}/Close.png"),
          HoveredTexture: (TexturePath: "{NAME}/CloseHovered.png"),
          PressedTexture: (TexturePath: "{NAME}/ClosePressed.png"),
          Width: 22, Height: 22, Side: Right, Offset: 6
        )
      ));
      Style: (FontSize: 16, TextColor: {CHALK});
      PlaceholderStyle: (FontSize: 15, TextColor: #b7c5c9);
      PlaceholderText: {WORDS}search;
      MaxLength: 48;
    }}"""
    for i in range(6):
        yield f"""Group #Row{i} {{
      LayoutMode: Full;
      {anchor(31,96+i*24,202,23)}
      Visible: false;
      {picture(f"Selected{i}", "Selected", 0, 0, 202, 23)}
      {item(f"RowIcon{i}", 3, 3, 18)}
      {label(f"RowName{i}", 26, 0, 171, 23, 17, BLUE, True)}
      {button(f"Read{i}", "Row", 0, 0)}
    }}"""
    yield f"""Group #Empty {{
      LayoutMode: Full;
      {anchor(31,144,202,50)}
      Visible: false;
      {label("", 0, 0, 202, 22, 19, BLUE, True, True, "empty")}
      {label("", 0, 21, 202, 16, 16, INK, False, True, "retry")}
    }}"""
    yield button("PrevIndex", "Left", 31, 242)
    yield button("NextIndex", "Right", 204, 242)
    yield label("IndexPage", 60, 242, 144, 19, 16, BLUE, True, True)
    yield button("Resume", "Resume", 31, 268, dynamic="Ribbon")
    yield label("Rubric", 277, 20, 117, 13, 14, "#804516", True)
    yield button("ModelOpen", "Save", 399, 16, caption="model", size=15, hidden=True)
    yield label("Lesson", 277, 32, 202, 17, 23, BLUE, True)
    yield button("Save", "Save", 441, 16, dynamic="MarkText", size=14)
    for i in range(3):
        x = 286+i*WINDOW
        yield item(f"Image{i}", x+13, 60, 32)
        yield label(f"Caption{i}", x+1, 94, 56, 11, 14, CHALK, True, True)
        yield picture(f"Active{i}", "Active", x, 59, 58, 46)
        yield button(f"Choose{i}", "Piece", x, 59)
    for name in SCENES:
        yield f"""Sprite #Scene{name} {{
      {anchor(284,110,3*WINDOW,TRACK)}
      Visible: false;
      TexturePath: "{NAME}/{name}.png";
      Frame: (Width: {3*WINDOW//2}, Height: {TRACK//2}, PerRow: 2, Count: {FRAMES});
      FramesPerSecond: 6;
    }}"""
    for i in (1, 2):
        yield picture(f"Veil{i}", "Veil", 284+i*WINDOW, 110, WINDOW, TRACK)
    yield label("Stage", 276, 143, 201, 15, 18, BLUE, True)
    for i in range(5):
        yield label(f"Line{i}", 277, 163+i*11, 200, 11, 17)
    for i in range(3):
        yield label(f"Tip{i}", 292, 224+i*11, 181, 11, 15, "#64350e")
    yield button("Back", "Action", 276, 268, caption="back")
    yield button("Play", "Action", 345, 268, dynamic="PlayText")
    yield button("Next", "Action", 414, 268, caption="next")


def hit(name, x, y, w, h):
    return f"""Button #{name} {{
      {anchor(x,y,w,h)}
      Style: (
        Default: (Background: "{NAME}/Row.png"),
        Hovered: (Background: "{NAME}/RowHovered.png"),
        Pressed: (Background: "{NAME}/RowPressed.png"),
        Sounds: $C.@ButtonSounds
      );
    }}"""


def milestones():
    yield label("GoalCount", 53, 22, 113, 23, 18, BLUE, True, True)
    yield button("GoalBook", "Action", 169, 22, caption="lessons")
    yield button("ChapterPrev", "Left", 30, 50)
    yield label("GoalChapter", 60, 50, 144, 19, 16, GOLD, True, True)
    yield button("ChapterNext", "Right", 205, 50)
    yield f"""TextField #GoalSearch {{
      {anchor(32,74,200,16)}
      Padding: (Left: 12, Right: 8);
      Decoration: (Default: (
        ClearButtonStyle: (
          Texture: (TexturePath: "{NAME}/Close.png"),
          HoveredTexture: (TexturePath: "{NAME}/CloseHovered.png"),
          PressedTexture: (TexturePath: "{NAME}/ClosePressed.png"),
          Width: 22, Height: 22, Side: Right, Offset: 6
        )
      ));
      Style: (FontSize: 16, TextColor: {CHALK});
      PlaceholderStyle: (FontSize: 15, TextColor: #b7c5c9);
      PlaceholderText: {WORDS}goalSearch;
      MaxLength: 48;
    }}"""
    for i in range(6):
        yield f"""Group #GoalRow{i} {{
      LayoutMode: Full;
      {anchor(31,96+i*24,202,23)}
      Visible: false;
      {picture(f"GoalActive{i}", "Selected", 0, 0, 202, 23)}
      {item(f"GoalIcon{i}", 3, 3, 18)}
      {label(f"GoalName{i}", 26, 0, 174, 13, 16, BLUE, True)}
      {label(f"GoalInfo{i}", 26, 12, 174, 10, 13, INK)}
      {button(f"GoalPick{i}", "Row", 0, 0)}
    }}"""
    yield f"""Group #NoGoals {{
      LayoutMode: Full;
      {anchor(31,140,202,56)}
      Visible: false;
      {label("", 0, 0, 202, 22, 19, BLUE, True, True, "noGoals")}
      {label("", 0, 21, 202, 16, 15, INK, False, True, "retryGoals")}
    }}"""
    yield button("GoalsPrev", "Left", 31, 242)
    yield button("GoalsNext", "Right", 204, 242)
    yield label("GoalsPage", 60, 242, 144, 19, 15, BLUE, True, True)
    yield button("GoalsFilter", "Action", 31, 268, dynamic="GoalsMode", size=15)
    yield button("GoalNext", "Action", 100, 268, caption="nextGoal", size=15)
    yield button("GoalsMute", "Action", 169, 268, dynamic="GoalsSound", size=14)
    yield f"""Group #GoalDetail {{
      LayoutMode: Full;
      {anchor(0,0,W,H)}
      Visible: false;
      {label("GoalGroup", 277, 19, 138, 13, 14, "#804516", True)}
      {label("GoalTitle", 277, 32, 202, 17, 20, BLUE, True)}
      {label("GoalStatus", 417, 19, 62, 13, 14, BLUE, True, True)}
      Group {{
        {anchor(282,58,190,78)}
        Background: #172c40(0.94);
      }}
      {label("GoalHint", 282, 116, 190, 16, 14, GOLD, True, True)}
      {label("GoalProgress", 276, 143, 133, 15, 17, BLUE, True)}
      Group #GoalPin {{
        {anchor(414, 139, 64, 22)}
        Visible: false;
        {button("GoalTrack", "Action", 0, 0, dynamic="GoalTracking")}
      }}
      {label("GoalAdvice0", 292, 224, 181, 11, 15, "#64350e")}
      {label("GoalAdvice1", 292, 235, 181, 11, 15, "#64350e")}
      {label("GoalAdvice2", 292, 246, 181, 11, 15, "#64350e")}
      {button("GoalLesson", "Action", 276, 268, caption="goalLesson")}
      {button("GoalRecipe", "Action", 345, 268, caption="recipes")}
      {button("GoalAdvance", "Action", 414, 268, caption="next")}
    }}"""
    parts = []
    for i in range(4):
        parts.append(f"""Group #GoalPart{i} {{
          LayoutMode: Full;
          Anchor: (Width: 94, Height: 106);
          Visible: false;
          {item(f"GoalPartIcon{i}", 7, 0, 33)}
          {label(f"GoalPartLabel{i}", 0, 35, 47, 15, 15, CHALK, True, True)}
          {hit(f"GoalTrace{i}", 0, 0, 47, 53)}
        }}""")
        yield label(f"GoalNeed{i}", 277, 162+i*14, 200, 14, 15, INK)
    yield f"""Group {{
      LayoutMode: Center;
      {anchor(283,62,188,53)}
      {" ".join(parts)}
    }}"""


def recipes():
    yield label("", 52, 22, 113, 23, 22, BLUE, True, True, "recipes")
    yield button("Lessons", "Action", 169, 22, dynamic="RecipeReturn")
    yield button("ProcessPrev", "Left", 30, 50)
    yield label("Process", 60, 50, 144, 19, 17, GOLD, True, True)
    yield button("ProcessNext", "Right", 205, 50)
    yield f"""Group #RecipeQuery {{
      LayoutMode: Full;
      {anchor(32,74,200,16)}
      Visible: false;
      TextField #RecipeSearch {{
        {anchor(0,0,117,16)}
        Padding: (Left: 12, Right: 8);
        Style: (FontSize: 16, TextColor: {CHALK});
        PlaceholderStyle: (FontSize: 15, TextColor: #b7c5c9);
        PlaceholderText: {WORDS}recipeSearch;
        MaxLength: 48;
      }}
      {button("SearchSync", "Action", 120, 0, dynamic="SearchSyncText", size=15, bounds=(80, 16))}
    }}"""
    yield f"""Group #RecipeFocus {{
      LayoutMode: Full;
      {anchor(32,74,200,16)}
      Visible: false;
      {label("FocusName", 5, 0, 176, 16, 15, CHALK, True)}
      {label("", 181, 0, 16, 16, 17, GOLD, True, True, "clear")}
      {hit("Unfocus", 0, 0, 200, 16)}
    }}"""
    for i in range(6):
        yield f"""Group #Result{i} {{
      LayoutMode: Full;
      {anchor(31,96+i*24,202,23)}
      Visible: false;
      {picture(f"Chosen{i}", "Selected", 0, 0, 202, 23)}
      {item(f"ResultIcon{i}", 3, 3, 18)}
      {label(f"Product{i}", 26, 1, 174, 12, 16, BLUE, True)}
      {label(f"Process{i}", 26, 12, 174, 10, 13, INK)}
      {button(f"ResultPick{i}", "Row", 0, 0)}
    }}"""
    yield f"""Group #NoRecipes {{
      LayoutMode: Full;
      {anchor(31,140,202,56)}
      Visible: false;
      {label("", 0, 0, 202, 22, 19, BLUE, True, True, "noRecipes")}
      {label("", 0, 21, 202, 16, 15, INK, False, True, "retryRecipe")}
    }}"""
    yield button("RecipesPrev", "Left", 31, 242)
    yield button("RecipesNext", "Right", 204, 242)
    yield label("RecipePage", 60, 242, 144, 19, 16, BLUE, True, True)
    yield button("MatchMode", "Action", 31, 268, dynamic="MatchLabel")
    yield button("AllProcesses", "Action", 100, 268, caption="allProcesses", size=15)
    yield button("History", "Action", 169, 268, caption="history", size=15)
    yield label("RecipeGroup", 277, 19, 134, 13, 14, "#804516", True)
    yield label("RecipeTitle", 277, 32, 134, 17, 20, BLUE, True)
    yield button("RecipeList", "Action", 414, 22, caption="recipeList", size=15)
    yield f"""Group #ProcessDiagram {{
      LayoutMode: Full;
      {anchor(284,59,186,79)}
      Visible: false;
      {item("Reagent", 15, 1, 32)}
      {item("Machine", 77, 1, 32)}
      {item("Made", 139, 1, 32)}
      {label("ReagentQty", 1, 35, 60, 11, 14, CHALK, True, True)}
      {label("", 63, 35, 60, 11, 14, CHALK, True, True, "station")}
      {label("MadeQty", 125, 35, 60, 11, 14, CHALK, True, True)}
      {label("MachineName", 2, 50, 182, 14, 17, GOLD, True, True)}
      {label("Variety", 2, 64, 182, 12, 14, CHALK, False, True)}
    }}"""
    squares = []
    for i in range(25):
        squares.append(f"""Group #Cell{i} {{
        LayoutMode: Full;
        {anchor(9+i%5*15,3+i//5*15,14,14)}
        Background: #254a72;
        Visible: false;
        {item(f"CellIcon{i}",0,0,14)}
      }}""")
    large = []
    for i in range(81):
        large.append(f"""Group #WideCell{i} {{
        LayoutMode: Full;
        {anchor(6+i%9*9,2+i//9*9,8,8)}
        Background: #254a72;
        Visible: false;
        {item(f"WideCellIcon{i}",0,0,8)}
      }}""")
    yield f"""Group #Pattern {{
      LayoutMode: Full;
      {anchor(277,56,199,84)}
      Background: #102e54;
      Visible: false;
      Group #SmallCells {{
        LayoutMode: Full;
        {anchor(0,0,91,84)}
        {" ".join(squares)}
      }}
      Group #LargeCells {{
        LayoutMode: Full;
        {anchor(0,0,91,84)}
        Visible: false;
        {" ".join(large)}
      }}
      {item("PatternResult",126,4,34)}
      {label("PatternAmount",91,38,103,12,15,GOLD,True,True)}
      {label("Dimensions",91,52,103,12,14,CHALK,True,True)}
      {label("",91,65,103,12,14,CHALK,False,True,"frontView")}
    }}"""
    for side, x in (("Take", 277), ("Give", 380)):
        yield label(side+"Heading",x,143,97,15,16,BLUE,True)
        yield hit(side+"Next",x,143,97,15)
        for i in range(3):
            key = side + str(i)
            yield f"""Group #{key} {{
      LayoutMode: Full;
      {anchor(x,161+i*19,98,19)}
      Visible: false;
      Group {{ {anchor(0,1,17,17)} Background: #10335c; }}
      {item(key+"Icon",0,1,17)}
      {label(key+"Name",19,0,79,10,14,INK,True)}
      {label(key+"Qty",19,9,79,9,13,"#77410d",True)}
      {hit(key+"Trace",0,0,98,19)}
    }}"""
    for i in range(3):
        yield label(f"RecipeNote{i}", 292, 224+i*11, 181, 11, 15, "#64350e")
    yield button("RecipePrev", "Action", 276, 268, caption="back")
    yield button("ThisMachine", "Action", 345, 268, caption="thisMachine", size=15)
    yield button("RecipeNext", "Action", 414, 268, caption="next")


def save_panel(pic, path):
    # Match the page density even for small controls so they share a modest atlas footprint.
    # Pixel primitives such as rect draw RGB only on the transparent selection overlays.
    pic[pic[..., :3].any(axis=2), 3] = 1
    save_png(pic.repeat(2, axis=0).repeat(2, axis=1), path)


def save_all(pages):
    folder = pages / NAME
    save_panel(front(), folder / "Front@2x.png")
    for name, (width, height) in CAPS.items():
        for look in LOOKS:
            save_panel(key(name, width, height, look), folder / f"{name}{look}@2x.png")
    active = bracket(58, 46, BRASS, 4)
    save_panel(active, folder / "Active@2x.png")
    selected = clear(202, 23)
    paste(selected, plate(180, 21, BRASS, 4), 22, 1)
    px.rect(selected, COPPER, 2, 22, 2, 24, 20)
    save_panel(selected, folder / "Selected@2x.png")
    slot = clear(32, 32)
    paste(slot, px.fill(2, 2, TEAL, 2), 1, 1)
    save_panel(slot, folder / "Slot@2x.png")
    glass = clear(12, 12)
    paste(glass, relief(disc(9), BRASS, 3), 0, 0)
    paste(glass, relief(disc(5), TEAL, 2), 2, 2)
    for i in range(5):
        paste(glass, px.fill(2, 2, BRASS, 3), 6+i, 6+i)
    save_panel(glass, folder / "Search@2x.png")
    veil = px.fill(WINDOW, TRACK, COBALT, 0)
    for x in range(2, WINDOW-3, 6):
        px.rect(veil, COBALT, 2, x, TRACK//2, x+3, TRACK//2)
    paste(veil, arrow(1, STEEL), WINDOW//2-4, TRACK//2-4)
    save_panel(veil, folder / "Veil@2x.png")
    for name in SCENES:
        sheet = clear(6*WINDOW, TRACK*(FRAMES//2))
        for f in range(FRAMES):
            paste(sheet, cutaway(name, f), 3*WINDOW*(f % 2), TRACK*(f//2))
        # Store each painted pixel once. The sprite's frame is in half-pixels of
        # the @2x source, while its anchor still spans three full windows.
        save_png(sheet, folder / f"{name}@2x.png")
    write_layout(pages)


def model_controls():
    # No scene blur or backing under the moving models. Only the two control strips are opaque.
    for y, height in ((0, 37), (238, 76)):
        yield f"""Group {{
      {anchor(2, y, 506, height)}
      Background: #111f2b(0.96);
    }}"""
    yield item("ModelIcon", 7, 3, 30)
    yield label("ModelName", 43, 1, 303, 19, 23, CHALK, True)
    yield label("ModelStep", 43, 19, 303, 14, 16, "#ecc27c", True)
    yield button("ModelHome", "Action", 349, 7, caption="resetModel")
    yield button("ModelBook", "Action", 417, 7, caption="backToBook")
    yield button("ModelLeft", "Left", 7, 128)
    yield button("ModelRight", "Right", 474, 128)
    yield label("ModelCue", 5, 239, 500, 22, 18, CHALK, True, True)
    yield button("ModelBack", "Action", 13, 263, caption="previousStep", size=15)
    yield button("ModelNext", "Action", 83, 263, caption="nextStep", size=15)
    yield button("ModelPlay", "Action", 153, 263, dynamic="ModelPlayLabel")
    yield button("ModelFrame", "Action", 223, 263, caption="modelFrame")
    yield button("ModelSpeed", "Action", 293, 263, dynamic="ModelSpeedLabel", size=15)
    yield button("ModelZoom", "Action", 363, 263, dynamic="ModelZoomLabel", size=15)
    yield button("ModelTilt", "Action", 433, 263, dynamic="ModelTiltLabel", size=15)
    yield label("", 10, 288, 490, 18, 15, "#b5c6d2", False, True, "modelHint")


def write_layout(pages):
    def panel(name, elements):
        body = "\n".join(line.rstrip() for line in "\n\n    ".join(elements).splitlines())
        return f"""Group #{name} {{
      LayoutMode: Full;
      Anchor: (Width: {2*W}, Height: {2*H});
      Visible: false;
      {body}
    }}"""

    text = f"""// tools/art/infinite_art/field_guide_screen.py
$C = "../../Common.ui";

Group {{
  LayoutMode: Full;
  Group #BookShade {{
    Background: #0a1018(0.64);
  }}
  Group {{
    LayoutMode: Middle;
    Group {{
      LayoutMode: Full;
      Anchor: (Width: {2*W}, Height: {2*H});
      Group #BookPaper {{
        {anchor(0,0,W,H)}
        Background: "{NAME}/Front.png";
      }}
      {panel("LessonPanel", controls())}
      {panel("RecipePanel", recipes())}
      {panel("JournalPanel", milestones())}
      {panel("ModelPanel", model_controls())}
      {button("Close", "Close", 485, 3)}
    }}
  }}
}}
"""
    text = "\n".join(line.rstrip() for line in text.splitlines()) + "\n"
    (pages / f"{NAME}.ui").write_text(text, encoding="utf-8", newline="\n")
