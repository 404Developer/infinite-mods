"""Static workshop materials. The inventory icon is a view of the same model held in the hand."""

import json

import numpy as np

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, qmul, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, METALS, PEARL, TEAL, VIOLET

ITEMS = b.CIRCUITRY / "Server/Item/Items/Infinite/Refining"
COPPER, COBALT, SILVER = METALS["Copper"], METALS["Cobalt"], METALS["Silver"]
RED, LEAF, STRAW = METALS["Adamantite"], METALS["Thorium"], METALS["Bronze"]
PALETTE = px.CIRCUITRY + (TEAL, COPPER, COBALT, SILVER, RED, LEAF, STRAW)


def block(name, pos, size, ramp, tone=None, **faces):
    return Box(name, pos, size=size, paint={**b.metal(ramp, tone), **faces})


def plate(name, width, depth, low, high, ramp, tone=None, *, centre=(0, 0), steps=(2, 1), **faces):
    return sh.slab(name, sh.rounded(width, depth, steps), low, high,
                   {**b.metal(ramp, tone), **faces}, centre)


def collar(name, diameter, bore, low, high, ramp, tone=None, **faces):
    return sh.slab(name, sh.ring(diameter, bore), low, high, {**b.metal(ramp, tone), **faces})


@b.painter
def chaff(face, w, h, seed, fibre):
    """Bent blades, pale cut ends and flecks of straw caught between layers of stalks."""
    x, y = px.grid(w, h)
    u = x + (y // 2) * 3
    img = px.image(fibre, 2 + (u // 3 + 2 * y) % 3 - (y % 2))
    img[(u + y) % 7 == 1, :3] = STRAW(2)
    img[(u - y * 2) % 11 == 3, :3] = STRAW(4)
    img[(x + y * 3) % 8 == 0, :3] = LEAF(1)
    return px.border(img, fibre, 0, 0, w - 1, h - 1, 4, 3, 0, 1)


def biomass():
    """Loose pulp in a paper wrap. A sprig and a pair of cut stems lie across the top."""
    pulp = chaff(LEAF)
    parts = sh.slab("Pulp", sh.disc(20), 0, 2, pulp)
    parts += collar("Wrap", 22, 0, 2, 6, STRAW)
    parts += collar("Binding", 22, 0, 6, 7, COPPER)
    parts += sh.slab("Pulp", sh.disc(20), 7, 9, pulp)
    parts += sh.slab("Clippings", sh.disc(16), 9, 11, pulp, (-1, 0))
    parts += [block("Stalk", (-3, 11.5, 0), (2, 1, 15), STRAW),
              block("Straw", (1, 11.5, 1), (2, 1, 12), AMBER)]
    # Taper to the tip in steps along the stem.
    mask = sh.rounded(9, 15, (6, 4, 2, 1))
    for turn, h, side in ((42, 12, -1), (-40, 14, 1)):
        leaf = sh.slab("Leaf", mask, 0, 1, b.metal(LEAF, 3), (0, -2))
        leaf.append(block("Vein", (0, 1.5, -1), (1, 1, 12), EMERALD, 2))
        parts.append(Node("Sprig", (2 * side, h, 2), rot=quat("y", turn), children=leaf))
    return Model(parts)


def drawer(wooden):
    """An open chest insert with a pull, bound corners and rails along the sides."""
    body, lip, grip = (STRAW, COPPER, AMBER) if wooden else (DEEP_TEAL, SILVER, VIOLET)
    parts = []
    for x in range(-9, 10, 6):
        parts.append(block("Base", (x, 2, 0), (6, 2, 18), body, 2))
    for sign in (-1, 1):
        x = sign * 11
        parts += [
            block("Rail", (x, 7, 0), (2, 8, 14), body),
            block("Lip", (x, 11.5, 0), (2, 1, 14), lip, 3),
            block("Runner", (sign * 13, 4, 0), (2, 2, 16), lip, 2),
            block("End", (0, 7, sign * 8), (24, 8, 2), body, 3),
            block("Trim", (0, 11.5, sign * 8), (24, 1, 2), lip, 4),
        ]
        for end in (-1, 1):
            parts.append(block("Strap", (x, 6, end * 9.5), (2, 10, 1), lip, 1))
            parts.append(block("Stud", (x, 9, end * 10.5), (1, 1, 1), grip, 4))
        parts.append(block("Mount", (sign * 4, 7, 10), (2, 2, 2), lip, 1))
    if not wooden:
        parts.append(block("Liner", (0, 3.5, 0), (20, 1, 14), VIOLET, 1))
        parts.append(block("Divider", (0, 7, 0), (2, 6, 14), grip, 2))
    parts.append(block("Pull", (0, 7, 12), (10, 2, 2), grip, 3))
    return Model(parts)


def orchid_bundle():
    """Three purple orchids with pale throats, folded leaves and a narrow tie."""
    parts = []
    for dx, dz, h, lean in ((-6, .6, 18, 13), (6, -.6, 17, -14), (0, -3, 24, 0)):
        # Each stem meets the other two below the blooms.
        parts.append(Node("Stem", (-dx / 2, 1, dz - .65), rot=quat("z", lean * 1.55), children=[
            block("Stalk", (0, h / 2, 0), (2, h, 2), LEAF)]))
        petals = [
            block("Lip", (0, -3, 2), (4, 3, 3), VIOLET, 4),
            block("Spot", (0, -2, 4), (2, 1, 1), PEARL),
            block("Crown", (0, 3, 0), (4, 4, 2), VIOLET, 3),
            block("Throat", (0, 0, 2), (4, 3, 3), PEARL),
            block("Pollen", (0, 1, 4), (2, 2, 1), AMBER, 4),
        ]
        for sign in (-1, 1):
            petals.append(Node("Wing", (sign * 2, 0, sign * .22), rot=quat("z", sign * 23), children=[
                block("Petal", (sign * 2, 0, 0), (5, 5, 2), VIOLET),
                block("Blush", (sign, 0, 1.5), (3, 3, 1), VIOLET, 4)]))
        parts.append(Node("Bloom", (dx, h, dz), rot=quat("z", lean), children=petals))
    for sign in (-1, 1):
        blade = sh.slab("Blade", sh.rounded(5, 13, (4, 2, 1)), 0, 2, b.metal(LEAF, 3))
        parts.append(Node("Leaf", (sign * 6, 9, 1), rot=qmul(quat("z", -sign * 34), quat("x", 90)), children=blade))
    parts += collar("Thread", 9, 0, 6, 9, STRAW)
    parts.append(block("Knot", (0, 7.5, 5), (3, 2, 2), AMBER))
    return Model(parts)


def briquette():
    """Three compressed fuel logs, round the draught holes and tied at both ends."""
    parts = []
    pulp = chaff(STRAW)
    for offset, y in ((-6, 6), (6, 6), (0, 17)):
        log = sh.slab("Husk", sh.ring(10, 4), -11, 11, {"*": pulp})
        for low in (-8, 5):
            log += collar("Tie", 12, 10, low, low + 3, DEEP_TEAL, 3)
        parts.append(sh.standing("Roll", (0, y, offset), "+X", log))
    return Model(parts)


@b.spatial
def syrup(face, w, h, where, seed):
    """A honey-coloured meniscus with a window reflection carried round the shoulder."""
    x, y, z = np.floor(where).astype(int).transpose(2, 0, 1)
    u = x + z
    img = px.image(AMBER, 1 + (y > 4) + (y > 10) - (u % 7 == 0).astype(int))
    img[(y == 13) | (y == 3), :3] = COPPER(1)
    img[(u % 14 <= 1) & (y >= 6) & (y <= 12), :3] = AMBER(4)
    img[(u % 14 == 1) & (y >= 10) & (y <= 12), :3] = PEARL(4)
    img[(x == 4) & (y == 8), :3] = AMBER(4)
    return img


def resin():
    parts = []
    liquid = syrup()
    for d, low, high in ((14, 0, 1), (18, 1, 3), (20, 3, 14), (18, 14, 16),
                         (16, 16, 17), (12, 17, 18), (8, 18, 20)):
        parts += sh.slab("Resin", sh.disc(d), low, high, liquid)
    parts += collar("Lip", 12, 0, 20, 21, PEARL)
    parts += collar("Stopper", 12, 0, 21, 24, DEEP_TEAL)
    parts += collar("Seal", 8, 0, 24, 25, EMERALD, 1)
    return Model(parts)


@b.spatial
def brushed(face, w, h, where, seed, metal, tone):
    """A continuous bevel highlight, two narrow reflected edges and a dark foot."""
    x, y, z = np.floor(where).astype(int).transpose(2, 0, 1)
    diag = (x + z - y // 2) % 15
    if face == "top":
        light = (diag < 3).astype(int) + (diag == 4) + (x < -7)
        return px.image(metal, tone + light + ((x - 2 * z) % 13 == 5))
    t = tone - 1 + (diag < 3) + (y % 3 == 0) - (y % 3 == 2)
    return px.image(metal, t)


def ingot(base, trim, pattern):
    """Bevelled billets, identified at a distance by the pattern on the casting."""
    parts = []
    for i, (w, d, bottom, top) in enumerate(((24, 14, 0, 2), (22, 12, 2, 6), (20, 10, 6, 8))):
        paint = brushed(base, 1 + i)
        parts += sh.slab("Billet", sh.rounded(w, d, (2, 1)), bottom, top, paint)
    if pattern == "ribs":
        for x in (-6, -2, 2, 6):
            parts.append(block("Rib", (x, 8.5, 0), (2, 1, 8), trim))
        parts.append(block("Spring", (0, 9.5, 0), (16, 1, 2), PEARL))
    if pattern == "carbide":
        parts += plate("Insert", 16, 8, 8, 9, FRAME)
        for x in (-5, 0, 5):
            parts.append(block("Jaw", (x, 10, 0), (3, 2, 6), trim))
    if pattern == "channel":
        for z in (-3, 3):
            parts.append(block("Rail", (0, 8.5, z), (16, 1, 2), DEEP_TEAL))
        parts.append(block("Core", (0, 8.5, 0), (20, 1, 4), trim))
        parts.append(block("Gleam", (0, 9.5, 0), (14, 1, 2), PEARL))
    if pattern == "bands":
        for x in (-6, 6):
            parts.append(block("Cap", (x, 8.5, 0), (4, 1, 12), trim))
            for sign in (-1, 1):
                parts.append(block("Bond", (x, 7, sign * 5.5), (4, 2, 1), trim))
                parts.append(block("Bond", (x, 4, sign * 6.5), (4, 4, 1), trim))
        parts += plate("Seal", 6, 6, 8, 9, trim, steps=(1,))
    return Model(parts)


@b.painter
def windings(face, w, h, seed):
    x, y = px.grid(w, h)
    t = np.where(y % 2 == 0, 3, 1) + (x == 0)
    return px.image(COPPER, t)


def winding():
    """Two cheeks and seven bright turns of enamelled wire round a hollow bobbin."""
    parts = collar("Spool", 14, 8, 0, 17, FRAME, 1)
    for low in (0, 15):
        parts += collar("Cheek", 22, 14, low, low + 2, DEEP_TEAL)
    turns = {**b.metal(COPPER), "*": windings()}
    parts += sh.slab("Turns", sh.ring(20, 14), 2, 15, turns)
    parts += collar("Bush", 14, 8, 17, 18, PEARL)
    for x in (-2, 2):
        parts.append(block("Lead", (x, 16, 13), (2, 2, 4), AMBER))
    return Model(parts)


def servo():
    """The copper can is visible between the two bearing blocks and their long tie rods."""
    motor = []
    for name, d, lo, hi, ramp in (
        ("Back", 14, -13, -11, FRAME), ("Cover", 18, -11, -8, DEEP_TEAL),
        ("Armature", 14, -8, 4, COPPER), ("Cap", 18, 4, 7, PEARL),
        ("Seat", 12, 7, 8, FRAME), ("Bearing", 8, 8, 10, AMBER),
    ):
        motor += collar(name, d, 0, lo, hi, ramp)
    motor.append(block("Axle", (0, 12.5, 0), (4, 5, 4), SILVER))
    for y in (-6, -3, 0, 3):
        motor += collar("Turn", 16, 14, y, y + 1, AMBER, 1)
    for x, z in ((-6, -6), (-6, 6), (6, -6), (6, 6)):
        motor.append(block("Rod", (x, -2, z), (2, 12, 2), FRAME))
        motor.append(block("Nut", (x, 7.5, z), (2, 1, 2), DEEP_TEAL))
    return Model([sh.standing("Servo", (0, 9, 0), "+X", motor),
                  block("Plug", (-5, 18, 0), (6, 2, 6), DEEP_TEAL),
                  block("Lug", (-5, 20, -1.5), (3, 2, 1), AMBER),
                  block("Lug", (-5, 20, 1.5), (3, 2, 1), AMBER)])


@b.painter
def tracks(face, w, h, seed):
    """Copper traces with right angle bends from the contacts to the two rows of pins."""
    img = px.fill(w, h, DEEP_TEAL, 2)
    px.border(img, DEEP_TEAL, 0, 0, w - 1, h - 1, 4, 4, 0, 0)
    for u in range(2, w - 1, 3):
        for y, step in ((0, 1), (h - 1, -1)):
            v = y + step * (2 + (u // 3) % 3)
            x = u + (1 if u < w // 2 else -1)
            px.rect(img, AMBER, 2, u, min(y, v), u, max(y, v))
            px.rect(img, AMBER, 3, min(x, u), v, max(x, u), v)
            px.rect(img, AMBER, 1, x, min(v, h // 2), x, max(v, h // 2))
            px.put(img, PEARL, 2, u, v)
    for x in (1, w - 3):
        for y in (1, h - 3):
            px.rivet(img, x, y, PEARL)
    return img


@b.painter
def contacts(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.image(AMBER, 2 + (x % 3 == 1).astype(int) + (y == 0) - (y == h - 1))
    img[x % 3 == 2, :3] = FRAME(0)
    return img


def board():
    trace, pins = tracks(), contacts()
    parts = plate("Laminate", 26, 18, 0, 2, DEEP_TEAL, steps=(1,), top=trace, bottom=trace)
    parts.append(block("Edge", (0, 1, 10.5), (20, 2, 3), FRAME, top=pins, front=pins, bottom=pins))
    parts.append(block("Pins", (-3, 2.5, -1), (12, 1, 10), SILVER, top=pins, back=pins, front=pins))
    parts.append(block("Chip", (-3, 4, -1), (10, 2, 7), FRAME, 1))
    parts.append(block("Light", (-5, 5.5, -1), (3, 1, 3), EMERALD))
    for z in (-5, 0, 5):
        parts += plate("Capacitor", 4, 4, 2, 6, COBALT, centre=(7, z), steps=(1,))
        parts.append(block("Tip", (7, 6.5, z), (2, 1, 2), PEARL))
    return Model(parts)


def power_switch():
    """A copper bridge between two ceramic posts with an amber grip above it."""
    parts = plate("Shoe", 22, 15, 0, 3, FRAME)
    parts += plate("Insulator", 20, 13, 3, 5, DEEP_TEAL)
    for sign in (-1, 1):
        x = 6 * sign
        for y in (5, 8):
            parts += plate("Skirt", 7, 9, y, y + 2, PEARL, centre=(x, 0), steps=(1,))
            parts += plate("Ceramic", 5, 7, y + 2, y + 3, PEARL, 1, centre=(x, 0), steps=(1,))
        parts.append(block("Contact", (x, 12, 0), (5, 2, 5), COPPER))
        parts.append(block("Terminal", (12 * sign, 1.5, 0), (2, 1, 7), AMBER))
        for z in (-3.5, 3.5):
            parts.append(block("Socket", (x, 13, z), (4, 4, 2), COPPER, 3))
    parts.append(block("Bridge", (0, 14, 0), (16, 2, 4), AMBER))
    parts.append(block("Stem", (0, 16.5, 0), (4, 3, 4), FRAME))
    parts += plate("Handle", 12, 6, 18, 21, EMERALD, 1, steps=(1,))
    return Model(parts)


@b.painter
def die(face, w, h, seed):
    """A dark die with a rectangular array of memory banks and a stepped highlight."""
    x, y = px.grid(w, h)
    img = px.image(COBALT, np.where((x + y) % 6 <= 1, 3, 1))
    img[(x % 4 == 0) | (y % 4 == 0), :3] = TEAL(2)
    img[(x + y == 4) | (x + y == 5), :3] = TEAL(3)
    return px.border(img, FRAME, 0, 0, w - 1, h - 1, 1, 1, 3, 3)


def processor():
    pins = contacts()
    parts = plate("Carrier", 22, 22, 2, 4, DEEP_TEAL, steps=(1,), top=tracks(), bottom=contacts())
    for turn in (0, 90, 180, 270):
        parts.append(Node("Side", rot=quat("y", turn), children=[
            block("Pins", (0, 1, 10.5), (17, 2, 3), FRAME, top=pins, front=pins, bottom=pins),
            block("Pads", (0, 2.5, 11.5), (17, 1, 1), FRAME, front=pins, top=pins),
        ]))
    parts += plate("HeatSpreader", 16, 16, 4, 6, SILVER)
    parts += [block("Die", (0, 6.5, 0), (12, 1, 12), FRAME, top=die()),
              block("Key", (8, 4.5, 8), (3, 1, 3), AMBER)]
    return Model(parts)


def logic_array():
    """Twin cores on a heavy finned heat sink. The gold fingers slot into an upgrade board."""
    pins = contacts()
    parts = plate("Base", 28, 18, 0, 2, RED, steps=(1,), bottom=tracks())
    parts.append(block("Edge", (0, 1, 10.5), (23, 2, 3), FRAME, top=pins, front=pins, bottom=pins))
    for x in range(-12, 13, 3):
        parts.append(block("Fin", (x, 4, 0), (2, 4, 16), SILVER))
    parts += plate("Deck", 28, 18, 6, 8, RED, steps=(1,), top=tracks())
    for x in (-6, 6):
        parts += plate("Case", 11, 12, 8, 10, FRAME, centre=(x, 0), steps=(1,))
        parts.append(block("Screen", (x, 10.5, 0), (8, 1, 8), VIOLET, 1))
        parts.append(block("Window", (x, 11.5, 0), (6, 1, 6), VIOLET, 0, top=die()))
    parts.append(block("Link", (0, 9, 0), (1, 2, 6), AMBER))
    return Model(parts)


@b.spatial
def glass(face, w, h, where, seed):
    u, _, v = where.transpose(2, 0, 1)
    r = np.sqrt(u * u + v * v)
    img = px.image(COBALT, 3 - (v < 0).astype(int) - (r > 7))
    img[(r > 5) & (r < 8) & (v > 0), :3] = TEAL(1)
    img[(r > 5) & (r < 7) & (v > 0), :3] = TEAL(2)
    img[(r < 4), :3] = TEAL(1)
    img[(r < 3), :3] = TEAL(2)
    img[(u + v < -3) & (u + v > -6) & (r < 7), :3] = TEAL(3)
    img[(u + v < -4) & (u + v > -6) & (r < 5), :3] = PEARL(4)
    img[(r < 1.5), :3] = TEAL(3)
    return img


def lens():
    parts = collar("Socket", 22, 16, 0, 5, FRAME)
    parts += collar("Bezel", 24, 16, 5, 7, AMBER)
    lens_paint = glass()
    for d, low, high in ((16, 0, 7), (14, 7, 8), (12, 8, 9), (8, 9, 10)):
        parts += sh.slab("Lens", sh.disc(d), low, high, lens_paint)
    for turn in (0, 90, 180, 270):
        parts.append(Node("Clamp", rot=quat("y", turn), children=[
            block("Clip", (0, 8, 10), (4, 2, 4), PEARL),
            block("Fastener", (0, 9.5, 10), (2, 1, 2), DEEP_TEAL)]))
    return Model(parts)


@b.painter
def charge(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.image(EMERALD, 1 + (x < w // 2).astype(int) + (x == 1) + (y % 4 == 1))
    img[y % 4 == 3, :3] = DEEP_TEAL(2)
    return img


def power_pack():
    """A portable stack of three tall cells with recessed contacts and an insulated bridge."""
    parts = plate("Foot", 24, 14, 0, 3, FRAME)
    parts += plate("Rail", 24, 14, 3, 4, AMBER)
    for x in (-7, 0, 7):
        parts += sh.slab("Cell", sh.rounded(6, 10, (1,)), 4, 16, charge(), (x, 0))
    for x in (-11, 11):
        parts.append(block("Brace", (x, 10, 0), (2, 12, 10), PEARL))
    parts += plate("Bus", 24, 14, 16, 18, DEEP_TEAL)
    parts += plate("Lid", 22, 12, 18, 20, FRAME)
    for x in (-6, 6):
        parts += plate("Post", 6, 6, 20, 21, PEARL, centre=(x, 0), steps=(1,))
        parts.append(block("Contact", (x, 22, 0), (4, 2, 4), AMBER))
    return Model(parts)


def sleeve():
    """A ceramic tube with cooling fins. Its open centre is visible from either end."""
    ceramic = collar("Bore", 12, 8, -12, 12, FRAME, 1)
    for y in range(-7, 8, 4):
        ceramic += collar("Fin", 20, 12, y, y + 2, PEARL)
    for lo, hi in ((-11, -8), (8, 11)):
        ceramic += collar("End", 16, 12, lo, hi, COBALT, 3)
    return Model([sh.standing("Sleeve", (0, 10, 0), "+X", ceramic)])


def superconductor():
    """Three charged strands run between gold contacts, held apart by two ribbed spacers."""
    parts = []
    for y, z in ((6, -5), (6, 5), (14, 0)):
        strand = []
        for name, d, lo, hi, material in (
            ("Jacket", 8, -11, 11, DEEP_TEAL), ("Cap", 8, -13, -11, AMBER),
            ("Contact", 8, 11, 13, AMBER), ("Core", 6, 13, 14, EMERALD),
        ):
            strand += collar(name, d, 0, lo, hi, material)
        strand.append(block("Window", (0, 14.5, 0), (3, 1, 3), PEARL))
        for turn in (0, 90, 180, 270):
            strand.append(Node("Bus", rot=quat("y", turn), children=[
                block("Lead", (0, 0, 4.5), (2, 22, 1), EMERALD, 2)]))
        parts.append(sh.standing("Strand", (0, y, z), "+X", strand))
    row, column = np.mgrid[-10.5:11, -10.5:11]
    top = (row + 4) ** 2 + column ** 2 < 38
    bottom = (row - 4) ** 2 + (np.abs(column) - 5) ** 2 < 38
    for x in (-7, 7):
        clamp = sh.slab("Band", top | bottom, -1.5, 1.5, b.metal(FRAME))
        parts.append(sh.standing("Spacer", (x, 10, 0), "+X", clamp))
        for z in (-11.5, 11.5):
            parts.append(block("Lock", (x, 6, z), (3, 4, 1), PEARL))
        parts.append(block("Rail", (x, 20.5, 0), (3, 1, 6), AMBER))
    return Model(parts)


# Names, factories and the angle that shows the defining detail at inventory size.
PARTS = (
    ("Biomass", biomass, -26, 42),
    ("Orchid_Bundle", orchid_bundle, -18, 15),
    ("Wooden_Drawer", lambda: drawer(True), -28, 34),
    ("Lined_Drawer", lambda: drawer(False), -28, 34),
    ("Bio_Briquette", briquette, -41, 25),
    ("Plant_Resin", resin, -26, 20),
    ("Ingot_Spring_Steel", lambda: ingot(LEAF, EMERALD, "ribs"), -30, 32),
    ("Ingot_Carbide", lambda: ingot(COBALT, SILVER, "carbide"), -30, 32),
    ("Ingot_Arc_Alloy", lambda: ingot(TEAL, EMERALD, "channel"), -30, 32),
    ("Ingot_Silvered_Adamantite", lambda: ingot(RED, SILVER, "bands"), -30, 32),
    ("Field_Winding", winding, -32, 39),
    ("Servo_Motor", servo, -37, 25),
    ("Logic_Board", board, -20, 52),
    ("Power_Switch", power_switch, -32, 28),
    ("Processor", processor, -28, 49),
    ("Logic_Array", logic_array, -23, 38),
    ("Optic_Lens", lens, -28, 46),
    ("Power_Pack", power_pack, -28, 24),
    ("Insulated_Sleeve", sleeve, -44, 24),
    ("Superconductor", superconductor, -48, 24),
)


def build_industry_parts():
    initial = b._made[0]
    try:
        for name, factory, yaw, pitch in PARTS:
            key = "Circuitry_" + name
            b._made[0] = 32700
            model = factory()
            model.pack()
            b.write_report(key, model, PALETTE)
            item = json.loads((ITEMS / "Circuitry_Ingot_Electrum.json").read_text(encoding="utf8"))
            item["TranslationProperties"] = {"Name": f"circuitry.items.{key}.name",
                                             "Description": f"circuitry.items.{key}.description"}
            if name in ("Biomass", "Bio_Briquette", "Orchid_Bundle"):
                item["ItemSoundSetId"] = "ISS_Blocks_Gravel"
            if name == "Biomass":
                item["Interactions"] = {"Secondary": "Root_Secondary_Consume_Food_T1"}
                item["InteractionVars"] = {"Effect": {"Interactions": [
                    {"Type": "ApplyEffect", "EffectId": "Food_Instant_Heal_T1"},
                    "HealthRegen_TierCheck_Raw",
                    {"Type": "CircuitryBiomassMeal"},
                ]}}
            item.update(b.held_item(b.CIRCUITRY, key, model))
            item["Icon"] = f"Icons/ItemsGenerated/{key}.png"
            save_png(b.render_icon(model, yaw=yaw, pitch=pitch, margin=.045), b.CIRCUITRY / "Common" / item["Icon"])
            if name == "Ingot_Spring_Steel":
                item["ResourceTypes"] = [{"Id": "Circuitry_Steel_Bars"}]
            write_json(ITEMS / f"{key}.json", item)
    finally:
        b._made[0] = initial


if __name__ == "__main__":
    build_industry_parts()
