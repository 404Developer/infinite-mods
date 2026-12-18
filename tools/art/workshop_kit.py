"""Kinetic field equipment, folding toolboxes and workshop effects."""

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, qmul, quat, save_png, write_json
from infinite_art.particles import span, spawner
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from infinite_art.render import render_icon
from oil_processing import check_motion
from steam_devices import identify


ROOT = b.KINETIC
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
BLOCKS = "Blocks/Infinite/Kinetic/Workshop/"
GREEN = px.METALS["Thorium"]
FINISHES = {
    "Red": RED,
    "Blue": COBALT,
    "Green": GREEN,
    "Brass": BRASS,
    "Black": GRAPHITE,
    "Brown": px.Ramp("Brown Enamel", ["#281611", "#44241D", "#774127", "#985739", "#C08653"], 2),
    "Cyan": TEAL,
    "Gray": STEEL,
    "Light_Blue": px.Ramp("Light Blue Enamel", ["#14305A", "#1D5881", "#398EC4", "#62B5E0", "#9BDAEB"], 2),
    "Light_Gray": px.PEARL,
    "Lime": px.Ramp("Lime Enamel", ["#215019", "#4C8120", "#7FAB24", "#A4D149", "#CAE375"], 2),
    "Magenta": px.Ramp("Magenta Enamel", ["#4D1645", "#7C2068", "#AF358D", "#D95DB2", "#EC8ECA"], 2),
    "Orange": px.Ramp("Orange Enamel", ["#723409", "#AA4613", "#DF6B18", "#FA953C", "#FFC165"], 2),
    "Pink": px.Ramp("Pink Enamel", ["#732E42", "#AE475D", "#E2758D", "#F599A9", "#F8C5CE"], 2),
    "Purple": px.Ramp("Purple Enamel", ["#311345", "#522371", "#803DA0", "#A860C2", "#CA95DF"], 2),
    "White": IVORY,
    "Yellow": px.Ramp("Yellow Enamel", ["#8B500B", "#B87F13", "#ECBA12", "#FFDF50", "#FFF19A"], 2),
}
TINTS = {
    "Red": "Ingredient_Crystal_Red",
    "Blue": "Ingredient_Crystal_Blue",
    "Green": "Ingredient_Crystal_Green",
    "Brass": "Ingredient_Bar_Copper",
    "Black": "Ingredient_Charcoal",
    "Brown": "Ingredient_Bar_Bronze",
    "Cyan": "Ingredient_Crystal_Cyan",
    "Gray": "Ingredient_Bar_Iron",
    "Light_Blue": "Plant_Flower_Common_Blue",
    "Light_Gray": "Plant_Flower_Common_Grey",
    "Lime": "Plant_Flower_Common_Lime",
    "Magenta": "Plant_Flower_Common_Violet",
    "Orange": "Plant_Flower_Common_Orange",
    "Pink": "Ingredient_Crystal_Pink",
    "Purple": "Ingredient_Crystal_Purple",
    "White": "Ingredient_Crystal_White",
    "Yellow": "Ingredient_Crystal_Yellow",
}
PALETTE = px.KINETIC + (GREEN,) + tuple(t for t in FINISHES.values() if t not in px.KINETIC and t != GREEN)
LENS, GOGGLES, HELMET = "Polished_Lens", "Engineer_Goggles", "Diving_Helmet"
CLIPBOARD, CLOTH, GRIP = "Work_Clipboard", "Polishing_Cloth", "Extension_Grip"

# Nothing that can store items, air or a saved setting is consumed at the bench.
RECIPES = {
    "Conductor_Cap": [("Ingredient_Fibre", 6), ("Ingredient_Leather_Light", 1), ("Kinetic_Plate_Brass", 1)],
    "Stockkeeper_Cap": [("Ingredient_Fibre", 6), ("Kinetic_Paper", 1), ("Kinetic_Plate_Copper", 1)],
    GOGGLES: [("Kinetic_Polished_Lens", 2), ("Kinetic_Plate_Gold", 1), ("Ingredient_Fibre", 2)],
    HELMET: [("Kinetic_Polished_Lens", 1), ("Kinetic_Plate_Copper", 5),
             ("Kinetic_Fluid_Pipe", 2), ("Kinetic_Shaft", 1)],
    CLIPBOARD: [("Wood_Planks", 1), ("Ingredient_Fibre", 2), ("Ingredient_Bar_Iron", 1)],
    CLOTH: [("Ingredient_Fibre", 2), ("Soil_Sand", 1)],
    GRIP: [("Kinetic_Precision_Drive", 1), ("Kinetic_Extension_Pole", 2),
           ("Kinetic_Plate_Bronze", 2), ("Ingredient_Leather_Light", 1)],
}
for finish in FINISHES:
    tint = TINTS[finish]
    RECIPES["Toolbox_" + finish] = [("Wood_Planks", 4), ("Kinetic_Cogwheel", 1),
                                    ("Kinetic_Plate_Gold", 2), (tint, 1)]


def part(name, pos, size, ramp, *, tone=None, **paint):
    return Box(name, pos, size=size, paint={**b.metal(ramp, tone), **paint})


def shell(name, width, depth, low, high, ramp, x=0, z=0, steps=(2, 1), **paint):
    return sh.slab(name, sh.rounded(width, depth, steps), low, high,
                   {**b.metal(ramp, 2), **paint}, centre=(x, z))


def move(*keys):
    return anim._track(position=[anim._offset(t, offset) for t, offset in keys])


def turn(axis, *keys):
    return anim._track(orientation=[rotation(t, quat(axis, angle)) for t, angle in keys])


def rotation(t, q, curve="linear"):
    return {"time": t, "delta": dict(zip("xyzw", q)), "interpolationType": curve}


@b.painter
def enamel(face, w, h, seed, ramp):
    img = px.image(ramp, 2 + px.tiles(*px.grid(w, h), seed, 5, 3, .27))
    px.raised(img, ramp, 0, 0, w - 1, h - 1)
    if w >= 10 and h >= 6:
        px.inset(img, ramp, 1, 1, w - 2, h - 2, 1, 3)
        for x in (2, w - 4):
            for y in (2, h - 4):
                px.rivet(img, x, y, STEEL if ramp == BRASS else BRASS)
    return img


@b.painter
def binding(face, w, h, seed, ramp):
    """Leather edging with a double row of staggered saddle stitches."""
    x, y = px.grid(w, h)
    img = px.image(ramp, 1 + (x + y + seed) // 3 % 2)
    px.raised(img, ramp, 0, 0, w - 1, h - 1, 3, 0)
    if h >= 5:
        for i in range(1, w - 1, 3):
            px.put(img, COPPER, 4, i, 1)
            px.put(img, COPPER, 3, i + 1, h - 2)
    return img


@b.painter
def tool_roll(face, w, h, seed):
    """Socket set and a pair of keys clipped to the lining inside the lid."""
    img = px.image(COPPER, 2 + px.tiles(*px.grid(w, h), seed, 3, 3))
    px.inset(img, COPPER, 1, 1, w - 2, h - 2, 0)
    for x in (3, 7, 11, 15):
        px.rect(img, GRAPHITE, 0, x, 2, x + 2, h - 3)
        px.rect(img, STEEL, 3, x + 1, 2, x + 1, h - 4)
        px.rect(img, BRASS, 2, x, 3, x + 2, 5)
        px.rect(img, BRASS, 4, x, 3, x + 2, 3)
        px.put(img, GRAPHITE, 0, x + 1, 3)
    px.rect(img, RED, 2, 2, h - 5, w - 3, h - 4)
    px.rect(img, RED, 3, 2, h - 5, w - 3, h - 5)
    return img


def drawer(name, y, ramp):
    """Open-topped drawers with a deep, shadowed runner and a separate pull."""
    lining = GRAPHITE if name == "LowerSlide" else COPPER
    parts = [
        part("Bed", (0, .5, 1), (20, 1, 12), lining),
        part("Rail", (0, 2.5, -4.5), (20, 3, 1), STEEL),
        part("Fascia", (0, 2, 7.5), (20, 4, 1), ramp, front=enamel(ramp)),
        part("Inset", (0, 2, 8.5), (10, 2, 1), GRAPHITE, tone=0),
        part("Pull", (0, 2.5, 9.5), (8, 1, 1), BRASS),
    ]
    for x in (-9.5, -4.5, .5, 5.5, 9.5):
        parts.append(part("Fin", (x, 2.5, 1.5), (1, 3, 11), STEEL, tone=1))
    return Node(name, (0, y, 0), children=parts)


def toolbox(ramp):
    """Rear hinge, two telescoping trays and eight wells below a rolled enamel crown."""
    trim = COBALT if ramp == BRASS else BRASS
    parts = [
        *shell("Shoe", 28, 16, 0, 1, GRAPHITE, z=1),
        *shell("Plinth", 28, 16, 1, 2, trim, z=1),
        part("Back", (0, 6, -5.5), (26, 8, 1), ramp, back=enamel(ramp)),
        drawer("LowerSlide", 2, ramp),
        drawer("UpperSlide", 6, ramp),
        *shell("Deck", 26, 14, 10, 11, GRAPHITE, z=1),
    ]
    for side in (-1, 1):
        parts.extend([
            part("Cheek", (11.5 * side, 6, 1.5), (3, 8, 13), ramp, left=enamel(ramp), right=enamel(ramp)),
            part("Skid", (13.5 * side, 6, 1), (1, 8, 10), trim, left=enamel(trim), right=enamel(trim)),
            part("Loop", (14.5 * side, 7, 1), (1, 3, 6), GRAPHITE, tone=1),
            part("Pin", (15.5 * side, 7, 1), (1, 2, 4), STEEL),
            part("Keeper", (11.5 * side, 6, 8.5), (2, 8, 1), trim),
            part("Hinge", (9 * side, 12.7, -6.2), (6, 2, 2), STEEL),
            part("Bush", (12.6 * side, 12.7, -6.2), (1, 2, 2), BRASS),
        ])
    for z in (-5.5, 1, 7.5):
        parts.append(part("TrayLip", (0, 12, z), (26, 2, 2 if z == 1 else 1), ramp))
    for x in (-12.5, -6, 0, 6, 12.5):
        for z in (-2.5, 4.5):
            parts.append(part("Divider", (x, 12, z), (1, 2, 5), trim if abs(x) > 10 else STEEL))
    # The catch rides with the lid. Both halves pass clear of the drawer pulls.
    lid = [
        *shell("Welt", 26, 14, 0, 1, trim, z=7, bottom=tool_roll()),
        *shell("Cover", 26, 14, 1, 3, ramp, z=7),
        *shell("Crown", 24, 12, 3, 4, ramp, z=7, top=enamel(ramp)),
        part("Handle", (0, 6, 7), (12, 2, 2), COPPER, front=b.grip_paint(), top=b.grip_paint()),
        part("Boss", (0, 2, 14.5), (6, 2, 1), trim),
        part("Catch", (0, .5, 15.5), (4, 5, 1), BRASS),
        part("Keyway", (0, 0, 16.5), (2, 2, 1), GRAPHITE),
    ]
    for side in (-1, 1):
        x = 7 * side
        lid.extend([
            part("Lift", (x, 5.5, 7), (2, 3, 2), trim),
            part("Ferrule", (x, 4.5, 7), (3, 1, 4), BRASS),
            part("Buckle", (9 * side, 2, 14.5), (2, 2, 1), trim),
            part("Strake", (9 * side, 4.5, 7), (1, 1, 10), trim),
        ])
    parts.append(Node("Bonnet", (0, 13, -6), children=lid))
    return identify(Model(parts))


def box_animation(opening):
    def keys(samples):
        if not opening:
            return [(12 - t, n) for t, n in reversed(samples)]
        return samples

    tracks = {"Bonnet": turn("x", *keys([(0, 0), (1, -5), (4, -53), (7, -102), (9, -116), (12, -113)]))}
    for name, travel, delay in (("LowerSlide", 6, 3), ("UpperSlide", 3, 1)):
        samples = keys([(0, 0), (delay, 0), (delay + 3, travel * .68), (delay + 6, travel), (12, travel)])
        tracks[name] = move(*[(t, (0, 0, z)) for t, z in samples])
    return {"formatVersion": 1, "duration": 12, "holdLastKeyframe": True, "nodeAnimations": tracks}

@b.spatial
def crystal(face, w, h, where, seed, x, y, diameter, cage):
    """One reflection runs across all the facets of a curved lens."""
    u = where[..., 0] - x
    v = where[..., 1] - y
    rim = np.hypot(u, v) / (diameter / 2)
    facet = (u - v * .75) / diameter
    tones = np.where(v > .1 * diameter, 0, np.where(v > -.25 * diameter, 1, 2))
    tones = np.where((facet > -.47) & (facet < -.30), 3, tones)
    tones = np.where((facet > -.25) & (facet < -.19), 2, tones)
    tones = np.where(rim > .85, np.where(v > 0, 0, 1), tones)
    img = px.image(TEAL, tones)
    img[(abs(u + .22 * diameter) < 1.2) & (abs(v - .22 * diameter) < .9), :3] = IVORY(3)
    img[(v < -diameter * .35) & (abs(u) < .15 * diameter), :3] = TEAL(3)
    if cage:
        for i in (-5, 5):
            img[np.abs(u - i - .5) < .1, :3] = GRAPHITE(1)
            img[np.abs(u - i + .5) < .1, :3] = BRASS(3)
        img[np.abs(v + 2.5) < .1, :3] = GRAPHITE(1)
        img[np.abs(v + 1.5) < .1, :3] = BRASS(4)
    return img


def port(x, y, z, diameter, centre_y, guarded=False, two_sided=False):
    """A polished inset lens and concentric, stepped ferrules."""
    brass = {**b.metal(BRASS, 2), "top": b.metal_side(BRASS, 3, 1, 2)}
    glass = {**b.metal(TEAL), "top": crystal(x, centre_y + y, diameter, guarded)}
    gasket = b.metal(GRAPHITE, 1)
    parts = [
        *sh.slab("Bezel", sh.disc(diameter + 4), 0, 2, brass),
        *sh.slab("Gasket", sh.disc(diameter + 2), 2, 3, gasket),
        *sh.slab("Window", sh.disc(diameter), 3, 4, glass),
    ]
    if two_sided:
        parts += sh.slab("Seat", sh.disc(diameter + 2), -1, 0, gasket)
        parts += sh.slab("Back", sh.disc(diameter), -2, -1, {**glass, "bottom": glass["top"]})
    return Node("Scope", (x, y, z), quat("x", 90), parts)


def lens():
    return Model([port(0, 9, -1, 14, 0, two_sided=True)])


class Headgear(Model):
    """The grip positions the item in hand. When worn, its children follow the player's Head."""

    def __init__(self, parts):
        super().__init__([Node("Head", (0, 16, 1), children=parts)], fmt="character")

    def to_json(self):
        mesh = super().to_json()
        # A regular group named Head would also pull the player's hair onto the item.
        head, = mesh["nodes"]
        head["shape"]["settings"]["isPiece"] = True
        head["shape"]["stretch"] = {"x": 1, "y": 1, "z": 1}
        return mesh


def goggles():
    """Lens centres align to the two eye sockets. The head socket replaces the carrying offset."""
    parts = [part("Bridge", (0, -1, 16.75), (6, 3, 3), BRASS),
             part("Nose", (0, -1, 18.75), (3, 2, 1), RED)]
    leather = binding(COPPER)
    parts.extend([
        Box("Strap", (0, -2, -15.5), size=(34, 6, 2), paint=leather),
        part("Buckle", (0, -2, -17), (8, 7, 1), BRASS),
        Box("Keeper", (0, -2, -18), size=(5, 5, 1), paint=leather),
    ])
    for s in (-1, 1):
        parts.extend([
            Box("Band", (16 * s, -2, 0), size=(2, 6, 29), paint=leather),
            part("Lug", (16 * s, -2, 14), (4, 8, 5), RED),
            part("Bolt", (18.5 * s, -2, 14), (1, 4, 3), BRASS),
            part("Slide", (17.5 * s, -2, 3), (1, 8, 5), BRASS),
            Box("Cinch", (18.5 * s, -2, 3), size=(1, 5, 3), paint=leather),
            part("Cup", (7.5 * s, -2, 15.5), (13, 10, 2), GRAPHITE),
            port(7.5 * s, -2, 16.5, 10, 16),
            part("Rivet", (7.5 * s, 5, 18), (3, 2, 2), BRASS),
        ])
    return Headgear(parts)


@b.painter
def vent(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 1)
    px.inset(img, STEEL, 0, 0, w - 1, h - 1, 0, 2)
    px.vent(img, GRAPHITE, 1, 1, w - 2, h - 2, 3)
    return img


def helmet(metal=COPPER, trim=BRASS):
    """Bell helmet with a caged window, side valve and two air bottles on a common manifold."""
    parts = [
        *shell("Bell", 38, 36, -14, 13, metal, steps=(6, 4, 3, 2, 1, 1),
               front=enamel(metal), back=enamel(metal), left=enamel(metal), right=enamel(metal)),
        *shell("Collar", 40, 38, -16, -14, trim, steps=(6, 4, 3, 2, 1, 1)),
        *shell("Rim", 36, 34, 13, 15, trim, steps=(4, 2, 1, 1)),
        *shell("Cap", 32, 30, 15, 18, metal, steps=(4, 2, 1, 1), top=enamel(metal)),
        *shell("Dome", 26, 24, 18, 20, COBALT, steps=(4, 2, 1, 1), top=enamel(COBALT)),
        part("Crest", (0, 20.5, 0), (4, 1, 24), trim),
        port(0, -1, 18, 20, 16, True),
        part("Manifold", (0, 9, -19), (18, 4, 4), GRAPHITE),
        part("Supply", (0, 9, -22), (5, 6, 2), RED),
        part("Grille", (-19.5, 0, 1), (1, 14, 16), trim),
        part("Intake", (-20.5, 0, 1), (1, 12, 14), GRAPHITE, left=vent()),
        part("Seat", (19.5, 0, 1), (1, 10, 10), trim),
        part("Stem", (21, 0, 1), (2, 4, 4), STEEL),
    ]
    wheel = [
        *sh.slab("Rim", sh.ring(12, 8), 0, 2, b.metal(RED)),
        part("Spoke", (0, 1, 0), (8, 1, 2), trim),
        part("Spoke", (0, 1, 0), (2, 1.2, 8), trim),
        part("Nut", (0, 1.5, 0), (3, 3, 3), GRAPHITE),
    ]
    parts.append(Node("Hub", (22, 0, 1), quat("z", -90), [Node("AirValve", children=wheel)]))
    for s in (-1, 1):
        x = 9 * s
        parts.extend([
            part("AirLine", (x, 10.5, -20), (3, 5, 3), trim),
            *shell("Bottle", 10, 8, -10, 7, COBALT, x=x, z=-20, steps=(1,), back=enamel(COBALT)),
            *shell("Base", 10, 8, -12, -10, trim, x=x, z=-20, steps=(1,)),
            *shell("Neck", 8, 6, 7, 9, trim, x=x, z=-20, steps=(1,)),
            part("Clip", (x, -4, -24.5), (8, 2, 1), trim),
            part("Rivet", (s * 10, 9, 18.5), (2, 2, 1), STEEL),
            part("Rivet", (s * 10, -11, 18.5), (2, 2, 1), STEEL),
        ])
    return Headgear(parts)


def carried(parts):
    return Model([Node("R-Attachment", children=[Node("Origin_Item", (0, -3, 0), children=parts)])],
                 fmt="character")


@b.painter
def drawing(face, w, h, seed):
    """Paper work order with a piping diagram and three little checkboxes."""
    img = px.image(IVORY, 2 + px.tiles(*px.grid(w, h), seed, 4, 3, .09, up=.8))
    px.raised(img, IVORY, 0, 0, w - 1, h - 1)
    for k in range(3):
        y = 3 + k * 5
        px.border(img, STEEL, 2, y, 4, y + 2, 0)
        if k < 2:
            for dx, dy in enumerate((1, 2, 1, 0, -1)):
                px.put(img, RED, 2, 2 + dx, y + dy)
    for x, y in ((10, 4), (8, 12), (12, 15)):
        px.rect(img, COBALT, 2, x - 1, y - 1, x + 1, y + 1)
        px.put(img, TEAL, 2, x, y)
    px.rect(img, COBALT, 3, 8, 5, 10, 5)
    px.rect(img, COBALT, 3, 8, 6, 8, 10)
    px.rect(img, COBALT, 3, 10, 12, 12, 12)
    px.rect(img, COBALT, 3, 12, 13, 12, 13)
    px.rect(img, STEEL, 2, 2, h - 4, w - 4, h - 4)
    px.rect(img, STEEL, 3, 2, h - 3, w - 7, h - 3)
    return img[::-1, ::-1]


def clipboard():
    board = [
        *shell("Backing", 22, 30, 0, 2, COPPER, z=11, bottom=enamel(COPPER)),
        part("Leather", (0, 2.5, 11), (20, 1, 28), RED, top=binding(RED)),
        part("Fold", (-1, 3.5, 11), (17, 1, 24), IVORY, tone=1),
        part("Sheet", (-.5, 4.5, 11.5), (16, 1, 23), IVORY, top=drawing()),
        part("Hinge", (0, 4.5, 24), (10, 3, 2), GRAPHITE),
        part("Rib", (0, 6.5, 24), (12, 1, 2), BRASS),
        Node("Spring", (0, 5, 23), children=[
            part("Clip", (0, .5, -1.5), (8, 1, 3), STEEL),
            part("Clasp", (0, 1, -3.5), (10, 2, 1), BRASS),
        ]),
        part("Channel", (9, 3.5, 11), (3, 1, 19), BRASS),
        part("Post", (10.5, 5, 12), (1, 2, 3), BRASS),
        Node("Retainer", (10.5, 6, 12), children=[
            part("Keeper", (-1.5, .5, 0), (4, 1, 2), RED),
        ]),
        Node("Pencil", (9, 4, 4), children=[
            part("Point", (0, .5, .5), (1, 1, 1), GRAPHITE),
            part("Wood", (0, 1, 2), (2, 2, 2), COPPER),
            part("Lacquer", (0, 1, 8), (2, 2, 10), COBALT),
            part("Collar", (0, 1, 14), (2, 2, 2), BRASS),
            part("Rubber", (0, 1, 16), (2, 2, 2), RED),
        ]),
    ]
    for x in (-9, 9):
        board.append(part("Corner", (x, 4.2, -1), (2, 2, 3), BRASS))
    return carried(board)


@b.painter
def weave(face, w, h, seed, ramp):
    x, y = px.grid(w, h)
    tones = np.where((y + x) % 5 == 2, 3, 2) + px.tiles(x, y, seed, 2, 2, .2)
    img = px.image(ramp, tones)
    px.raised(img, ramp, 0, 0, w - 1, h - 1, 3, 0)
    if w > 9:
        for i in (2, w - 3):
            px.rect(img, IVORY, 1, i, 0, i, h - 1)
            for row in range(1, h, 3):
                px.put(img, IVORY, 3, i, row)
    return img


def cloth():
    """The folded pad has two free tails, each with a short unravelled hem."""
    pad = [
        Box("Wrap", (0, 0, 2), size=(14.2, 6, 12), paint=weave(COBALT)),
        Box("Roll", (0, 0, -5), size=(12, 4, 2), paint=weave(COBALT)),
        Box("Underlay", (0, -3.5, 3), size=(12, 1, 10), paint=weave(COPPER)),
        part("Binding", (0, 0, 5), (15, 9, 3), RED, top=binding(RED)),
        part("Tab", (0, 5, 5), (5, 1, 4), BRASS),
        part("Stud", (0, 6, 5), (2, 1, 2), STEEL),
    ]
    for name, y, d, x, ramp in (("Buff", -2, 14, 0, COPPER), ("Fold", 1.5, 10, -1, COBALT)):
        leaf = [
            Box("Tail", (0, 0, d / 2), size=(14, 3, d), paint=weave(ramp)),
            Box("Hem", (0, 0, d + .5), size=(14, 2, 1), paint=weave(IVORY)),
        ]
        for i in range(7):
            length = 1 + i % 3
            leaf.append(part("Fringe", (i * 2 - 6, 0, d + 1 + length / 2),
                             (1, 1, length), IVORY, tone=1))
        pad.append(Node(name, (x, y, 8), children=leaf))
    return carried(pad)


def grip():
    """A palm-operated cable reel drives three nested sleeves and two padded fingers."""
    body = [
        *shell("Grip", 6, 8, -7, 6, COPPER, steps=(1,), front=binding(COPPER), back=binding(COPPER)),
        *shell("Butt", 8, 10, -9, -7, BRASS),
        *shell("Yoke", 10, 14, 6, 8, BRASS, z=1),
        part("Trigger", (0, 3, 5), (3, 5, 2), RED),
        *shell("Housing", 12, 18, 8, 18, RED, z=1, left=enamel(RED), right=enamel(RED), top=enamel(RED)),
        part("Rail", (0, 18.5, 1), (4, 1, 14), BRASS),
        part("Heel", (0, 13, -8.5), (8, 8, 1), GRAPHITE, back=vent()),
        part("Mandrel", (0, 13, 10.5), (10, 10, 1), GRAPHITE),
    ]
    for s in (-1, 1):
        drum = [
            *sh.slab("Wheel", sh.disc(10), 0, 1, b.metal(GRAPHITE)),
            *sh.slab("Reel", sh.disc(8), 1, 2, b.metal(BRASS)),
            part("Cap", (0, 2.5, 0), (3, 1, 3), STEEL),
            part("Knob", (0, 3, 3), (2, 2, 2), COBALT),
        ]
        body.append(Node("Bearing", (s * 6, 13, 1), quat("z", -90 * s),
                         [Node("ReelLeft" if s < 0 else "ReelRight", children=drum)]))
    slide = body
    for i, (name, width, ramp) in enumerate((("Outer", 8, BRASS), ("Middle", 6, STEEL), ("Inner", 4, COPPER))):
        z = 6 + 3 * i
        # The small clearance keeps the slider inside the stepped opening of the yoke.
        parts = [part("Sleeve", (0, 13, z), (width - .2, width, 14), ramp),
                 part("Cuff", (0, 13, z + 7.5), (width + 1, width + 1, 1), GRAPHITE)]
        slide.append(Node(name, children=parts))
        slide = parts
    slide.extend([
        part("Crosshead", (0, 13, 21.5), (16, 5, 3), RED),
        part("Inset", (0, 13, 23.5), (6, 3, 1), GRAPHITE),
    ])
    for s in (-1, 1):
        slide.append(part("Axle", (6 * s, 13, 21.75), (2, 8, 2), STEEL))
        slide.append(Node("FingerLeft" if s < 0 else "FingerRight", (6 * s, 13, 22), children=[
            part("Jaw", (s, 0, 5.5), (3, 4, 11), BRASS),
            part("Shoe", (s * -.5, 0, 12), (6, 5, 2), BRASS),
            part("Pad", (-4 * s, 0, 11), (1, 4, 4), GRAPHITE, left=b.grip_paint(), right=b.grip_paint()),
        ]))
    return carried(body)

# Character clips play at 60 frames a second. Mechanisms share the player's action
# so a rejected use never sends a separate animation to nearby observers.
ACTIONS = {GRIP: ("Reach", 30), CLIPBOARD: ("Record", 30), CLOTH: ("Polish", 60), HELMET: ("Fill", 60)}


def mechanism(name):
    if name == CLIPBOARD:
        # Lift clear of the page, make two strokes, then tuck under the sprung keeper.
        pencil = move((0, (0, 0, 0)), (4, (0, 0, 0)), (8, (-4, 3, 4)),
                      (11, (-10, 1, 6)), (14, (-12, 1, 4)), (18, (-15, 1, 9)),
                      (21, (-9, 3, 5)), (26, (0, 0, 0)), (30, (0, 0, 0)))
        pencil.update(orientation=turn("x", (0, 0), (4, 0), (8, -44), (11, -59), (18, -63),
                                       (21, -46), (26, 0), (30, 0))["orientation"])
        return {
            "Pencil": pencil,
            "Retainer": turn("z", (0, 0), (3, -88), (26, -88), (28, -3), (29, -9), (30, 0)),
            "Spring": turn("x", (0, 0), (4, 20), (8, 0), (23, 0), (26, 12), (30, 0)),
        }
    if name == GRIP:
        tracks = {"Trigger": move((0, (0, 0, 0)), (4, (0, 0, -1.5)), (22, (0, 0, -1.5)), (30, (0, 0, 0)))}
        for delay, tag in enumerate(("Outer", "Middle", "Inner")):
            tracks[tag] = move((0, (0, 0, 0)), (2 + delay, (0, 0, 0)),
                               (9 + delay, (0, 0, 10)), (17 - delay, (0, 0, 10)),
                               (26 - delay, (0, 0, 0)), (30, (0, 0, 0)))
        for side, s in (("Left", -1), ("Right", 1)):
            tracks["Finger" + side] = turn("y", (0, 0), (6, 14 * s), (10, 14 * s), (14, -6 * s),
                                           (23, -6 * s), (27, 3 * s), (30, 0))
            tracks["Reel" + side] = turn("y", *[(t, s * a) for t, a in (
                (0, 0), (3, 60), (6, 180), (9, 300), (11, 360), (16, 360),
                (19, 270), (22, 150), (25, 30), (27, -12), (30, 0))])
        return tracks
    if name == CLOTH:
        buff = [(0, 0), (6, 8), (12, -6), (18, 12), (25, -4), (32, 11),
                (39, -7), (46, 10), (53, -5), (56, 3), (60, 0)]
        return {"Buff": turn("x", *buff),
                "Fold": turn("x", *[(t, angle - (6 if 0 < t < 60 else 0)) for t, angle in buff])}
    assert name == HELMET
    # The crank makes two full turns then seats in the detent. The rear plunger
    # follows its two high points, visible from the player's side of the helmet.
    return {
        "AirValve": turn("y", (0, 0), (7, 45), (12, 150), (17, 270), (22, 360),
                         (27, 450), (32, 570), (37, 645), (44, 730), (48, 720), (60, 720)),
        "Supply": move(*[(t, (0, y, 0)) for t, y in ((0, 0), (12, 2), (22, 0), (32, 2), (44, 0), (60, 0))]),
    }


# Frame, forward reach, lateral sweep, lift, wrist pitch and roll, in model units and degrees.
REST = (0, 0, 0, 0, 0, 0)
POSES = {
    GRIP: [(3, -3, 0, 0, 3, -3), (9, 8, 2, 2, 7, 2), (12, 11, 2, 2, 9, 1),
           (16, 10, 2, 2, 8, 0), (23, -1, 0, 1, -4, -4), (26, -3, 0, 0, -6, -2)],
    CLIPBOARD: [(4, -3, 4, 3, -10, 5), (9, -6, 9, 5, -18, 7), (14, -5, 9, 4, -16, 6),
                (18, -6, 10, 5, -18, 9), (22, -6, 8, 5, -16, 7), (27, -2, 3, 2, -6, 2)],
    CLOTH: [(5, 4, 1, -1, 10, -5), (12, 11, 12, -3, 17, 6), (18, 8, 1, -2, 12, -8),
            (25, 12, 13, -3, 16, 6), (32, 8, 0, -2, 13, -7), (39, 12, 13, -3, 17, 7),
            (46, 8, 0, -2, 14, -6), (53, 10, 11, -3, 16, 4), (56, 5, 4, -1, 7, 2)],
}


def gesture(name, first_person):
    duration = ACTIONS[name][1]
    tracks = mechanism(name)
    if name == HELMET:
        # Retain the two-handed stance from Block. Ease the helmet towards the drive.
        if first_person:
            tracks["R-Attachment"] = move((0, (0, 0, 0)), (9, (2, 1, 7)), (24, (2, 2, 7)),
                                          (38, (2, 1, 7)), (48, (2, 2, 6)), (60, (0, 0, 0)))
    else:
        shoulder, elbow, wrist, reach = [], [], [], []
        for t, push, across, lift, pitch, roll in (REST, *POSES[name], (duration, *REST[1:])):
            if first_person:
                arm = (-52 - .5 * lift, 12 + across * .32, -29 + roll * .15)
                bend = -42 + .35 * push
                reach.append(anim._offset(t, (-38 + across, -30 + lift, 63 + push)))
            else:
                arm = (-21 - push * 2.2 - lift * 3.2, 2 + across, -5 + .6 * across)
                bend = -35 - 1.1 * push - 3.6 * lift
            shoulder.append(rotation(t, angles(*arm), "smooth"))
            elbow.append(rotation(t, quat("x", bend), "smooth"))
            wrist.append(rotation(t, angles(pitch - 10 if first_person else pitch, -8 if first_person else 1, roll), "smooth"))
        tracks.update({
            "R-Arm": anim._track(position=reach, orientation=shoulder),
            "R-Forearm": anim._track(orientation=elbow),
            "R-Hand": anim._track(orientation=wrist),
            "R-Attachment": move((0, (0, 0, 5) if first_person else (2, -2, 2))),
        })
    return {"formatVersion": 1, "duration": duration, "holdLastKeyframe": False, "nodeAnimations": tracks}


def angles(pitch, yaw, roll):
    return qmul(quat("z", roll), qmul(quat("y", yaw), quat("x", pitch)))

def specks(kind):
    """Three cutout frames per effect. Each shrinks to a few pixels before fading."""
    atlas = np.zeros((32, 96, 4))
    x, y = px.grid(32, 32)
    for frame in range(3):
        tile = atlas[:, frame * 32:(frame + 1) * 32]
        if kind == "Polish":
            # Chips tumble, showing the bright edge of a freshly polished facet.
            dx, dy = x - 15 + y // 4 - 4, y - 16
            if frame == 1:
                dx, dy = dy, dx
            mask = (abs(dx) <= 5 - frame) & (abs(dy) <= 7 - frame)
            tile[mask, :3] = BRASS(2)
            tile[mask & (dx + dy < 2), :3] = BRASS(4)
            tile[mask & (dx + dy < -4), :3] = IVORY(3)
        elif kind == "Air":
            radius = np.hypot(x - 15.5, y - 15.5)
            mask = (radius < 9 + frame * 2) & (radius >= 6 + frame * 2)
            if frame == 2:
                mask &= (x % 7 > 1) | (y < 9)
            tile[mask, :3] = TEAL(2)
            tile[mask & (x + y < 25), :3] = TEAL(3)
            sparkle = (abs(11 - frame - x) <= 1) & (abs(12 - frame - y) <= 2)
            tile[sparkle, :3] = IVORY(3)
            mask |= sparkle
        else:
            # Short, parallel pencil strokes.
            dx, dy = x + y // 2 - 22, y - 16
            mask = (abs(dx) <= 2) & (abs(dy) < 11 - frame * 2)
            mask |= (abs(dx - 7) <= 1) & (abs(dy - 3) <= 6 - frame)
            tile[mask, :3] = COBALT(3)
            tile[mask & (dx < 0), :3] = TEAL(3)
        tile[mask, 3] = 1
    return atlas


def particles():
    root = ROOT / "Server/Particles/Infinite/Kinetic"
    for kind, count, size, rise, acceleration in (("Polish", 20, .11, (.7, 1.65), -6),
                                                  ("Mark", 3, .17, (.25, .48), 0),
                                                  ("Air", 7, .14, (.4, .7), .8)):
        key = "Kinetic_Workshop_" + kind
        save_png(specks(kind), COMMON / "Particles/Textures/Infinite" / (key + ".png"))
        emitter = spawner(
            key + ".png", .45, (.27, .44), (count, count), (0, 0),
            start={"Scale": {"X": span(.65 * size, size)}, "Opacity": 1},
            animation={
                "0": {"FrameIndex": span(0, 0), "Opacity": 1},
                "34": {"FrameIndex": span(1, 1)},
                "65": {"FrameIndex": span(2, 2), "Opacity": 1},
                "100": {"Opacity": 0, "Scale": {"X": span(.5, .6)}},
            },
            attractor={"LinearAcceleration": {"X": 0, "Y": acceleration, "Z": 0}},
            speed=rise, pitch=(35 if kind == "Polish" else 60, 90),
        )
        emitter["EmitOffset"] = {axis: span(-.125, .125) for axis in "XYZ"}
        emitter["SpawnRate"] = span(120, 120) if kind == "Polish" else span(26, 36)
        write_json(root / "Spawners" / (key + ".particlespawner"), emitter)
        write_json(root / (key + ".particlesystem"),
                   {"Spawners": [{"SpawnerId": key, "FixedRotation": True}], "CullDistance": 42})


def item(name, model, category, yaw, pitch, *, box=False):
    key = "Kinetic_" + name
    assert sh.count_nodes(model.nodes) <= 143
    model.pack()
    b.write_report(key, model, PALETTE)
    icon = "Icons/ItemsGenerated/" + key + ".png"
    save_png(render_icon(model, yaw=yaw, pitch=pitch, margin=.045), COMMON / icon)
    data = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite." + category],
        "Icon": icon,
        "IconProperties": {"Scale": .6 if name != LENS else .9,
                           "Rotation": [22.5, 45, 22.5], "Translation": [0, -8]},
        "MaxStack": 1,
        "PlayerAnimationsId": "Block",
        **b.held_item(ROOT, key, model, miniature=box, center_height=box),
    }
    if name in RECIPES:
        data["Recipe"] = {
            "Input": [{("ResourceTypeId" if k == "Wood_Planks" else "ItemId"): k, "Quantity": n}
                      for k, n in RECIPES[name]],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    return data


def write_action(data, name, model):
    table = "Kinetic_" + name
    action, frames = ACTIONS[name]
    joints = {node.name for node, _, _ in model._walk()}
    assert set(mechanism(name)) <= joints
    base = f"Characters/Animations/Infinite/Kinetic/Workshop_{action}"
    motion = {"FirstPerson": base + "_FPS.blockyanim", "ThirdPerson": base + ".blockyanim",
              "ThirdPersonMoving": base + ".blockyanim", "Looping": False, "BlendingDuration": .04}
    for view in ("FirstPerson", "ThirdPerson"):
        clip = gesture(name, view == "FirstPerson")
        write_json(COMMON / motion[view], clip)
    check_motion(name, model, clip, (frames // 4, frames // 2, frames * 3 // 4))
    write_json(ROOT / f"Server/Item/Animations/{table}.json",
               {"Parent": "Block" if name == HELMET else "Item", "Animations": {action: motion}})
    data["PlayerAnimationsId"] = table
    seconds = frames / 60
    effect = {"ItemAnimationId": action, "ClearAnimationOnFinish": True}
    if name == CLOTH:
        data.setdefault("Interactions", {})["Primary"] = {
            "RequireNewClick": True, "ClickQueuingTimeout": 0,
            "Interactions": [{"Type": "Charging", "DisplayProgress": True, "AllowIndefiniteHold": False,
                              "CancelOnOtherClick": True, "FailOnDamage": True, "OnItemChangeBehavior": "Cancel",
                              "Effects": effect, "Next": {"1.6": {"Type": "KineticWorkshopUse"}}}],
        }
    data.setdefault("Interactions", {})["Secondary"] = {
        "RequireNewClick": True, "ClickQueuingTimeout": 0, "Cooldown": {"Cooldown": seconds},
        "Interactions": [{"Type": "KineticWorkshopUse",
                          "Next": {"Type": "Simple", "RunTime": seconds, "Effects": effect}}],
    }


def cap(rail):
    """Peaked blue cap with a wing badge or a brick-red cloth cap with a folded manifest."""
    cloth, band = (COBALT, GRAPHITE) if rail else (RED, COPPER)
    round_top = (6, 4, 3, 2, 1, 1)
    pieces = [
        *shell("Band", 36, 36, 6, 10, band, steps=round_top, left=binding(band), right=binding(band)),
        *shell("Piping", 36, 36, 10, 11, BRASS, steps=round_top),
        *shell("Crown", 38, 36, 11, 17, cloth, steps=round_top, left=weave(cloth), right=weave(cloth)),
        *shell("Peak", 30, 8, 5, 7, GRAPHITE if rail else RED, z=22, steps=(3, 1)),
    ]
    if rail:
        pieces += [
            *shell("Top", 36, 34, 17, 20, COBALT, steps=round_top, top=weave(COBALT)),
            *shell("Seam", 34, 32, 20, 21, BRASS, steps=round_top),
            *shell("Lid", 32, 30, 21, 22, COBALT, steps=(4, 2, 1, 1)),
            part("Rosette", (0, 13, 19), (8, 8, 2), BRASS),
            part("Stone", (0, 13, 20.5), (4, 4, 1), TEAL),
        ]
        for sign in (-1, 1):
            pieces += [part("Wing", (sign * 8, 14, 18.5), (8, 2, 1), BRASS),
                       part("Feather", (sign * 6.5, 11.5, 18.5), (5, 1, 1), BRASS),
                       part("Stud", (sign * 18.5, 8, 4), (1, 3, 3), BRASS)]
    else:
        pieces += [
            *shell("Fold", 36, 34, 17, 19, RED, x=-1, z=-1, steps=round_top, top=weave(RED)),
            *shell("Dome", 30, 30, 19, 21, RED, x=-2, z=-2, steps=round_top, top=weave(RED)),
            part("Button", (-2, 22, -2), (6, 2, 6), BRASS),
            part("Pocket", (6, 9, 19), (12, 4, 2), GRAPHITE),
            part("Paper", (6, 14, 18.5), (10, 6, 1), IVORY),
            part("Line", (5, 15.5, 19.5), (6, 1, 1), GRAPHITE),
            part("Mark", (3, 13.5, 19.5), (2, 1, 1), RED),
            part("Rivet", (6, 9, 20.5), (3, 2, 1), BRASS),
            part("Tab", (-9, 9, 18.5), (4, 5, 1), TEAL),
        ]
    return Headgear(pieces)


def caps():
    for i, name in enumerate(("Conductor_Cap", "Stockkeeper_Cap")):
        b._made[0] = 187300 + i * 220
        data = item(name, identify(cap(i == 0)), "Tools", -26, 18)
        data.update(Tags={"Type": ["Armor"]},
                    Armor={"ArmorSlot": "Head", "BaseDamageResistance": 0,
                           "CosmeticsToHide": ["HeadAccessory", "EarAccessory", "Haircut"]},
                    Interactions={k: {"Interactions": [{"Type": "EquipItem"}]} for k in ("Primary", "Secondary")})
        write_json(ITEMS / f"Kinetic_{name}.json", data)


def equipment():
    for name, factory, yaw, pitch in (
        (LENS, lens, -27, 25), (GOGGLES, goggles, -24, 16), (HELMET, helmet, -34, 17),
        (CLOTH, cloth, 149, 54), (GRIP, grip, -58, 31), (CLIPBOARD, clipboard, 161, 68)
    ):
        model = identify(factory())
        data = item(name, model, "Materials" if name == LENS else "Tools", yaw, pitch)
        if name == LENS:
            data.update(MaxStack=64, PlayerAnimationsId="Item", Tags={"Type": ["Ingredient"]},
                        ItemSoundSetId="ISS_Items_Ingots", ItemEntity={"ParticleSystemId": None}, DropOnDeath=True)
            data["Interactions"] = {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "KineticWorkshopUse"}]}}
        if name in (GOGGLES, HELMET):
            hide = ["HeadAccessory", "EarAccessory"]
            if name == HELMET:
                hide += ["Haircut", "Ear"]
            data.update(Tags={"Type": ["Armor"]},
                        Armor={"ArmorSlot": "Head", "BaseDamageResistance": 0, "CosmeticsToHide": hide},
                        Interactions={k: {"Interactions": [{"Type": "EquipItem"}]}
                                      for k in ("Primary", "Secondary")})
            if name == HELMET:
                from diving import armour
                armour(data, "Head", hide, .05, 7 * 11)
        if name == GRIP:
            data.update(MaxDurability=200, Utility={"Compatible": True, "Usable": True},
                        InteractionConfig={"UseDistance": {"Adventure": 12, "Creative": 12}})
        if name in ACTIONS:
            write_action(data, name, model)
        if name in (GRIP, CLIPBOARD):
            data["Interactions"]["Primary"] = data["Interactions"]["Secondary"]
        write_json(ITEMS / f"Kinetic_{name}.json", data)


def box_shapes():
    """The compartment edges, pulls and side grips remain usable from every approach."""
    base = [
        ((-14, 0, -7), (14, 2, 9)), ((-13, 2, -6), (13, 13, 8)),
        ((-13.125, 11.5, -7.25), (13.125, 13.75, -5)),
        ((-12.5, 2, 8), (-10.5, 10, 9)), ((10.5, 2, 8), (12.5, 10, 9)),
    ]
    for left in (-14, 13):
        base.append(((left, 2, -4), (left + 1, 10, 6)))
    for left in (-16, 14):
        base.append(((left, 5.5, -2), (left + 2, 8.5, 4)))
    closed = [
        ((-13, 13, -6), (13, 16, 8)), ((-12, 16, -5), (12, 17, 7)),
        ((-8, 17, 0), (8, 20, 2)), ((-3, 11, 8), (3, 16, 11)),
        ((-9.5, 17, -4), (-8.5, 18, 6)), ((8.5, 17, -4), (9.5, 18, 6)),
        ((-8.5, 17, -1), (-5.5, 18, 3)), ((5.5, 17, -1), (8.5, 18, 3)),
        ((-10, 14, 8), (-8, 16, 9)), ((8, 14, 8), (10, 16, 9)),
        ((-5, 3, 8), (5, 5, 10)), ((-5, 7, 8), (5, 9, 10)),
    ]
    opened = [
        ((-10, 2, 8), (10, 6, 14)), ((-5, 3, 14), (5, 5, 16)),
        ((-10, 6, 8), (10, 10, 11)), ((-5, 7, 11), (5, 9, 13)),
        ((-13, 11.75, -10.5), (13, 13, -6)), ((-13, 13, -13), (13, 17, -6)),
        ((-13, 17, -14.875), (13, 21, -7.5)), ((-13, 21, -15.5), (13, 25, -9)),
        ((-12, 25, -15), (12, 26.5, -11)), ((-3, 25, -15), (3, 29.125, -10)),
        ((-8.5, 15, -15.75), (8.5, 20, -11)),
    ]
    for suffix, extra in (("", closed), ("_Open", opened)):
        # The default world facing is north. Bounds were drawn looking at the front (+Z).
        facing = [((-x1, y0, -z1), (-x0, y1, -z0)) for (x0, y0, z0), (x1, y1, z1) in base + extra]
        write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/Kinetic_Toolbox{suffix}.json", hitbox_json(facing))


def toolboxes():
    box_shapes()
    states = {}
    for state in ("Open", "Closing"):
        path = BLOCKS + "Toolbox_" + state + ".blockyanim"
        states[state] = {"CustomModelAnimation": path, "CustomModelAnimationSpeed": 1, "Looping": False,
                         "HitboxType": "Kinetic_Toolbox_Open", "InteractionHitboxType": "Kinetic_Toolbox_Open"}
        write_json(COMMON / path, box_animation(state == "Open"))
    mesh_path = BLOCKS + "Toolbox.blockymodel"
    mesh = None
    for finish, ramp in FINISHES.items():
        # Shift the enamel grain for the brighter five-tone paints on the wide lid.
        b._made[0] = 73510 if ramp in px.KINETIC + (GREEN, px.PEARL) else 73511
        name = "Toolbox_" + finish
        model = Model([Node("Toolbox", rot=quat("y", 180), children=toolbox(ramp).nodes)])
        data = item(name, model, "Logistics", 148, 27, box=True)
        if mesh is None:
            mesh = model.to_json()
            b.write_small_json(COMMON / mesh_path, mesh)
            check_motion(name, model, box_animation(True), (3, 6, 9, 12))
        else:
            assert mesh == model.to_json()
        texture = BLOCKS + name + ".png"
        save_png(model.texture, COMMON / texture)
        data["Tags"] = {"Infinite": ["ItemPort"]}
        data["BlockType"] = {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
            "CustomModel": mesh_path, "CustomModelTexture": [{"Texture": texture, "Weight": 1}],
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": ramp.hex[2],
            "HitboxType": "Kinetic_Toolbox", "InteractionHitboxType": "Kinetic_Toolbox",
            "Gathering": {"Breaking": {"GatherType": "Benches", "DropList": "Empty"}},
            "BlockEntity": {"Components": {"KineticToolbox": {"Item": "Kinetic_" + name}}},
            "InteractionHint": "kinetic.interactionHints.toolbox",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticToolboxUse"}]}},
            "State": {"Definitions": states},
        }
        write_json(ITEMS / f"Kinetic_{name}.json", data)


def posted_clipboard():
    b._made[0] = 73620
    key = "Kinetic_Posted_Clipboard"
    # The board's writing surface points along local +Y, the clip toward +Z.
    model = Model([Node("Board", (0, 0, -11), children=clipboard().nodes[0].children[0].children)])
    data = item("Posted_Clipboard", model, "Tools", 161, 68, box=True)
    del data["Categories"]
    data["Variant"] = True
    path = BLOCKS + "Posted_Clipboard"
    b.write_small_json(COMMON / (path + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / (path + ".png"))
    write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json([
        ((-11, 0, -15), (11, 5, 15)), ((-6, 5, 7), (6, 7, 14)), ((8, 5, -7), (12, 7, 10))
    ]))
    data["BlockType"] = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "DoublePipe",
        "CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": COPPER.hex[2],
        "HitboxType": key, "InteractionHitboxType": key,
        "Gathering": {"Breaking": {"GatherType": "Benches", "DropList": "Empty"}},
        "BlockEntity": {"Components": {"KineticPostedClipboard": {}}},
        "InteractionHint": "kinetic.interactionHints.clipboard",
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticPostedUse"}]}},
    }
    write_json(ITEMS / f"{key}.json", data)


def build():
    from infinite_art.clipboard_screen import build_screen

    seed = b._made[0]
    try:
        b._made[0] = 73500
        equipment()
        particles()
        toolboxes()
        posted_clipboard()
        import diving
        diving.build()
        import produce_cannon
        produce_cannon.build()
        import cardboard
        cardboard.build()
        caps()
        build_screen()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
