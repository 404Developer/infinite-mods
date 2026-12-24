"""Gantry tools, travelling stores and telescopic item and fluid couplings.

All these blocks point out along local Y. The deployer and the two types of
coupling can reach beyond their block, but their collision stays inside it.
"""

import numpy as np

import build as b
from infinite_art import anim, particles, pixel as px, shapes as sh
from infinite_art.model import Box, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from linear_motion import CORNERS, RACK_FACES, SIGNS, box, loading_face, model, part, plate, recipe, sliding_items

FOLDER = "Blocks/Infinite/Kinetic/Mobile"
COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"


def casing(name, width, low, high, color, depth=None):
    """Continuous paint around the cut corners of a casting."""
    depth = depth or width
    mask = sh.rounded(width, depth, (3, 2, 1))
    corners = (width / 2 - 3, depth / 2 - 3)
    rivets = [(sx * (corners[0] - 1) - 1, sz * (corners[1] - 1) - 1) for sx, sz in CORNERS]
    return sh.slab(name, mask, low, high, {
        "top": b.enamel_top(color, b.Outline(mask), rivets),
        "bottom": b.plinth_top(b.Outline(mask), bolts=rivets),
        "*": b.enamel_wall(color, b.MODEL, low, high, corner=corners, shaded_top=False),
    })


@b.painter
def tread(face, w, h, seed):
    """Four linked plates per repeat with a pair of brass pins in the master link."""
    x, y = px.grid(w, h)
    teeth = (y + np.abs(x - (w - 1) / 2).astype(int)) % 4
    picture = px.image(GRAPHITE, np.choose(teeth, [0, 4, 2, 1]))
    picture[(x == 0) | (x == w - 1), :3] = STEEL(1)
    for v in range(0, h, 16):
        for u in (1, w - 3):
            px.rivet(picture, u, v, BRASS)
    return picture


def strap(name, pos, length, roll):
    # A link strip in its own unturned frame for the vertical UV delta.
    return Box(name, pos, quat("z", roll), size=(6, length, 1), slides=16, paint=tread())


def cogs():
    """Half a tooth out of phase on parallel shafts in the carriage's viewing slot."""
    pair = []
    for side, phase in ((-1, 0), (1, 22.5)):
        parts = [*sh.slab("Boss", sh.disc(8), -1.1, 1.1, b.metal(BRASS)),
                 *sh.bars("Tooth", 8, 5.5, 1, 2, b.metal(BRASS), phase),
                 part("Well", (0, 1.5, 0), (5, 1, 5), GRAPHITE),
                 part("Crosspin", (0, 2.5, 0), (4, 1, 2), STEEL)]
        pair.append(sh.standing("Pinion", (5 * side, 19, 13), "+Z", parts))
    return pair


def carriage():
    """Tandem bogies sit on the rails with their tyres directly over the runners."""
    parts = [*plate("Truck", 30, 8, 10, STEEL), *casing("Skirt", 30, 10, 13, RED),
             Box("Housing", (0, 19, 0), size=(23, 12, 22), paint=b.field_panel(RED)),
             part("Well", (0, 19, 11.5), (23, 12, 1), GRAPHITE, 0),
             *cogs(), *casing("Shoulder", 28, 25, 28, COBALT), *loading_face(28, False)]
    for side in SIGNS:
        rollers = [part("Bar", (0, 0, 0), (4, 25, 4), STEEL)]
        for s in SIGNS:
            rollers.extend([
                *sh.slab("Tyre", sh.disc(8), s * 12 - 2, s * 12 + 2, b.metal(GRAPHITE)),
                *sh.slab("Rim", sh.disc(8), s * 14.5 - .5, s * 14.5 + .5, b.metal(BRASS)),
                part("Hub", (0, s * 15.5, 0), (4, 1, 4), RED),
            ])
        parts.extend([sh.standing("TruckAxle", (0, 4, 9 * side), "+X", rollers),
                      part("Journal", (0, 5.5, 9 * side), (12, 5, 7), COBALT),
                      part("Buckle", (12.5 * side, 19, 0), (2, 6, 12), BRASS),
                      part("BuckleSlot", (13.5 * side, 19, 0), (2, 3, 8), GRAPHITE)])
    for x, z in CORNERS:
        parts += [part("Jack", (12.5 * x, 19, 11 * z), (3, 12, 4), COPPER),
                  part("Brace", (12.5 * x, 16, 11 * z), (4, 4, 5), BRASS)]
    return model(parts)


def head_base(color):
    """The feed belts sit between bearing blocks, below the lip of the working head."""
    parts = [*plate("Mount", 28, 0, 2, STEEL), *casing("Hood", 28, 2, 12, color, 24),
             *plate("Rim", 30, 12, 13, BRASS), *casing("Deck", 28, 13, 14, color)]
    for side, name in ((1, "Feed"), (-1, "Return")):
        parts += [strap(name, (0, 7, side * 12.5), 18, 90 * side),
                  Box("Vent", (14.5 * side, 7, 0), size=(1, 8, 16), paint=b.field_panel(color))]
        for x in SIGNS:
            parts += [part("Block", (10.5 * x, 7, 12.5 * side), (3, 8, 3), BRASS),
                      part("Sleeve", (10.5 * x, 7, 14.5 * side), (3, 4, 1), STEEL)]
    return parts


def drill():
    """A reduced, fluted boring cone with a pair of feed belts below the chuck."""
    parts = head_base(COBALT)
    collar = sh.ring(24, 18)
    paint = {"top": b.brass_face(b.Outline(collar), lit=True), "*": b.brass_wall(b.MODEL, 14, 16)}
    parts += sh.slab("Bezel", collar, 14, 16, paint)
    bit = []
    for step in range(8):
        section = sh.disc(16 - step * 2)
        y = step * 2
        bit += sh.slab("Flute", section, y, y + 2, {
            "top": b.bit_top(b.Outline(section, b.ROTOR)), "*": b.bit_wall(b.ROTOR, y + 2),
        }, bottom=False)
    bit += sh.slab("Shank", sh.disc(16), -2, 0, b.metal(STEEL, 1))
    parts += [Node("Chuck", (0, 16, 0), children=bit), Node("Cut", (1, 31, 0))]
    return model(parts)


def saw():
    """Two independent cheek pieces leave a clear throat through the sole."""
    parts = []
    blade = b.saw_disc()
    disc = sh.slab("Disc", sh.disc(25), -1.1, 1.1,
                   {"top": blade, "bottom": blade, "*": b.plain(STEEL)})
    disc += sh.bars("Edge", 16, 15, 3, 2, b.plain(STEEL, 3))
    countershaft = []
    for side, end in ((-1, "L"), (1, "R")):
        parts += [part("Runner", (8 * side, 1, 0), (12, 2, 30), STEEL),
                  Box("Cheek", (7 * side, 10, 0), size=(10, 16, 26), paint=b.field_panel(RED)),
                  part("Sole", (7 * side, 19, 0), (11, 2, 30), BRASS),
                  part("Slide", (7 * side, 20.5, 0), (10, 1, 27), RED),
                  part("Guide", (2.5 * side, 21.5, 0), (1, 1, 26), STEEL),
                  part("Carrier", (12.5 * side, 11, 0), (1, 14, 10), GRAPHITE)]
        for z in SIGNS:
            parts += [part("Jamb", (11 * side, 10, 13 * z), (4, 16, 3), BRASS),
                      part("Foot", (11 * side, 4, 13 * z), (5, 4, 4), RED)]
        for z, branch in ((-1, "Rising"), (1, "Falling")):
            parts.append(Box(branch + end, (13.5 * side, 11, 3.25 * z), size=(1, 10, 2),
                             slides=16, paint=tread()))
        y = side * 14
        countershaft += [*sh.slab("Pulley", sh.disc(8), y - 1, y + 1, b.metal(COPPER)),
                         part("Follower", (0, 15.5 * side, 0), (2, 1, 4), BRASS)]
        disc.extend([
            part("Arbour", (0, 1.5 * side, 0), (5, 1, 5), STEEL),
            *sh.slab("Rim", sh.disc(10), y - 1, y + 1, b.metal(BRASS)),
            *sh.slab("Boss", sh.disc(6), 15.5 * side - .5, 15.5 * side + .5, b.metal(STEEL)),
            part("Key", (3.5, 15.4 * side, 0), (1, 1, 2), RED),
        ])
    parts += [sh.standing("Wheel", (0, 16, 0), "+X", disc, spin="Wheel"),
              sh.standing("Motor", (0, 6, 0), "+X", countershaft, spin="Motor"),
              Node("Cut", (0, 29, 8))]
    return model(parts)


def harvester():
    """A four-bar reel draws stalks through a sliding sickle against a fixed comb."""
    parts = [*casing("Housing", 30, 0, 9, COBALT),
             part("Feed", (0, 9.5, 0), (24, 1, 20), GRAPHITE),
             Box("Apron", (0, 19, -12), size=(29, 20, 4), paint=b.field_panel(COBALT)),
             part("Counter", (0, 29.5, -12), (29, 1, 4), BRASS),
             Node("Cut", (0, 31, -9))]
    for x in range(-12, 13, 3):
        parts.append(part("Guard", (x, 31, -12), (2, 2, 3), STEEL, 3))
    shear = [part("Sickle", (0, 28, -9.5), (25, 3, 1), STEEL)]
    for x in range(-12, 13, 3):
        shear.append(part("Knife", (x, 30, -9.5), (1, 1, 1), BRASS))
    parts.append(Node("SickleBar", children=shear))
    reel = sh.slab("Drum", sh.disc(8), -12, 12, b.metal(COBALT))
    for side in SIGNS:
        parts += [Box("Cheek", (13.5 * side, 16, 1), size=(3, 14, 15), paint=b.field_panel(COBALT)),
                  part("Trim", (13.5 * side, 12, 1), (4, 2, 16), BRASS),
                  part("Block", (13.5 * side, 21, 1), (3.08, 9, 10), COBALT),
                  part("Clip", (10 * side, 4.5, 15.5), (4, 9, 1), BRASS)]
        reel += [*sh.bars("Spoke", 4, 9, 2, 2, b.metal(BRASS), y=10 * side),
                 *sh.slab("Hub", sh.disc(6), 13.55 * side - 1.6, 13.55 * side + 1.6, b.metal(BRASS)),
                 part("Key", (0, 15.5 * side, 0), (5, 1, 3), STEEL)]
    for angle in range(0, 360, 90):
        rake = [part("Rake", (8.5, 0, 0), (2.1, 23, 2.1), STEEL, 3)]
        for y in range(-6, 7, 3):
            rake.append(part("Tine", (9, y, 2), (2, 1, 2), BRASS))
        reel.append(Node("Arm", rot=quat("y", angle), children=rake))
    parts.append(sh.standing("Reel", (0, 21, 1), "+X", reel, spin="Reel"))
    return model(parts)


def mounting_plate(width, height, depth, color, rim=STEEL):
    """Riveted back, visible above a downward mount or behind a side-mounted attachment."""
    mask = sh.rounded(width, depth)
    rivets = [(x * (width // 2 - 4) - 1, z * (depth // 2 - 4) - 1) for x, z in CORNERS]
    paint = {**b.metal(rim), "bottom": b.enamel_top(color, b.Outline(mask), rivets)}
    return sh.slab("Mount", mask, 0, height, paint)


@b.painter
def socket(face, w, h, seed):
    """A brass tongue in a dark recess on the face of each steel lug."""
    image = px.image(STEEL, np.full((h, w), 2))
    px.raised(image, STEEL, 0, 0, w - 1, h - 1)
    image[1:-1, 1:-1, :3] = GRAPHITE(0)
    image[1:-1, w // 2 - 1:w // 2 + 1, :3] = BRASS(3)
    return image


@b.spatial
def mouldboard(face, w, h, where, seed):
    """The two ivory bands meet on the central rib of the red enamel scoop."""
    x, _, z = b.MODEL.local(where)
    u, v = np.floor(abs(x)).astype(int), np.floor(z).astype(int)
    red = RED.key + px.tiles(u, v, seed, tw=4, th=3, p=.35)
    paint = px.image(RED, red)
    paint[0, :, :3], paint[-1, :, :3] = RED(3), RED(1)
    stripe = v + u // 2
    paint[stripe == 2, :3] = IVORY(3)
    paint[stripe == 3, :3] = IVORY(2)
    paint[stripe == 4, :3] = RED(1)
    if w == 6 and v.min() > 4:
        px.rivet(paint, 2, 1, BRASS)
    return paint


def plough():
    """A shallow V in five bolted sections. The skids lie along local +Z, down on a forward mount."""
    parts = [*mounting_plate(26, 2, 24, RED), *casing("Gearbox", 28, 2, 7, RED, 24),
             part("Axle", (0, 11.5, -5), (24, 3, 3), STEEL)]
    hit = [box(26, 0, 2, 24), box(28, 2, 7, 24), ((-12, 10, -7), (12, 13, -3))]
    crank, blade = [], []
    for side in SIGNS:
        # Eccentric keys show the phase of the two rams on the exposed ends of the crank.
        x = side * 13
        crank += [*sh.slab("Flywheel", sh.disc(8), x - 1, x + 1, b.metal(BRASS)),
                  part("Boss", (0, 14.5 * side, 0), (5, 1, 5), GRAPHITE),
                  part("Key", (0, 15.5 * side, -1), (2, 1, 3), STEEL, 3)]
        parts += [part("Journal", (10 * side, 11, -5), (4, 8, 8), COBALT),
                  part("Cuff", (7 * side, 10, 4), (6, 6, 8), COPPER),
                  part("Seal", (7 * side, 14, 4), (7, 2, 9), BRASS),
                  Box("SideLug", (15 * side, 4.5, 0), size=(2, 5, 8),
                      paint={**b.metal(STEEL), "left": socket(), "right": socket()}),
                  Box("Clip", (0, 4.5, 14 * side), size=(8, 5, 4),
                      paint={**b.metal(STEEL), "front": socket(), "back": socket()})]
        blade += [part("Ram", (7 * side, 15, 4), (4, 8, 4), STEEL),
                  part("Buttress", (7 * side, 19.5, 3.5), (5, 1, 5), COBALT)]
        hit += [((12 * side - 4, 7, -9.5), (12 * side + 4, 16, -.5)),
                ((7 * side - 3.5, 7, -1), (7 * side + 3.5, 21, 9)),
                ((15 * side - 1, 2, -4), (15 * side + 1, 7, 4)),
                ((-4, 2, 14 * side - 2), (4, 7, 14 * side + 2))]
    paint = {**b.metal(RED), "top": mouldboard()}
    # The scoop curves forward again towards the steel wear strip. Each hitbox covers its stroke.
    for x, width, setback in ((-13, 6, 4), (-7, 6, 2), (0, 8, 0), (7, 6, 2), (13, 6, 4)):
        for low, high, reach, material in ((-10, -7, 26, BRASS), (-7, 1, 25, RED),
                                           (1, 6, 26, RED), (6, 10, 28, RED), (10, 14, 30, STEEL)):
            y = reach - setback
            pos = (x, y - 2, (low + high) / 2)
            blade.append(Box("Wing", pos, size=(width, 4, high - low),
                             paint=paint if material == RED else b.metal(material)))
            if x == 0:
                blade.append(part("Spine", (0, y + .5, pos[2]), (2, 1, high - low), BRASS))
            elif material == STEEL:
                blade.append(part("Bolt", (x, y + .5, 12), (2, 1, 2), GRAPHITE))
        for offset in SIGNS:
            blade.append(part("Skid", (x + width * offset / 4, 29 - setback, 15),
                              (width // 2 - 1, 4, 2), STEEL, 3))
        left, right = x - width / 2, x + width / 2
        hit += [((left, 20 - setback, -10), (right, 28 - setback, 6)),
                ((left, 23 - setback, 6), (right, 32 - setback, 16))]
    blade.append(Node("Cut", (0, 31, 15)))
    parts += [sh.standing("Crank", (0, 11.5, -5), "+X", crank, spin="Crank"),
              Node("Scoop", children=blade)]
    return model(parts), hit


@b.spatial
def rolled_steel(face, w, h, where, seed):
    """Riveted hoops and mirrored tread grooves wrap around the stepped drum."""
    x, y, z = b.MODEL.local(where)
    across = np.floor(abs(x)).astype(int)
    around = np.floor(36 * np.arctan2(z, y - 20) / np.pi).astype(int)
    groove = (around + across // 2) % 9
    tone = STEEL.key + px.tiles(across, around, seed, tw=5, th=2)
    tone[groove == 0], tone[groove == 1] = 0, 4
    surface = px.image(STEEL, tone)
    surface[across == 8, :3] = GRAPHITE(1)
    surface[across == 9, :3] = BRASS(4)
    surface[across == 10, :3] = BRASS(2)
    surface[(across == 10) & (around % 6 == 0), :3] = BRASS(0)
    return surface


@b.painter
def axle_key(face, w, h, seed):
    steel = px.image(GRAPHITE, np.full((h, w), 1))
    px.raised(steel, GRAPHITE, 0, 0, w - 1, h - 1)
    steel[1:3, :, :3] = STEEL(3)
    return steel


@b.spatial
def end_plate(face, w, h, where, seed):
    _, y, z = b.MODEL.local(where)
    radius = np.hypot(y - 20, z)
    angle = np.arctan2(z, y - 20)
    depth = np.floor(radius).astype(int)
    spokes = np.abs(np.sin(4 * angle) * radius) < 3
    plate = px.image(GRAPHITE, np.where(spokes, 3, 1))
    plate[radius >= 8, :3] = STEEL(1)
    plate[depth == 9, :3] = STEEL(3)
    plate[depth == 10, :3] = STEEL(2)
    plate[(depth == 9) & (abs(np.cos(4 * angle)) < .3), :3] = BRASS(4)
    return plate


def roller():
    """The paired gears drive a broad cylinder. A sprung screed seats the road behind it."""
    parts = [*mounting_plate(26, 2, 24, COBALT, BRASS),
             *casing("Case", 26, 2, 7, COBALT, 26),
             part("Rail", (0, 5, -14.5), (12, 4, 3), BRASS),
             part("Guide", (0, 5, 14.5), (18, 4, 3), BRASS),
             Node("Cut", (0, 31, 4))]
    hit = [box(26, 0, 2, 24), box(26, 2, 7), ((-6, 3, -16), (6, 7, -13)),
           ((-9, 3, 13), (9, 7, 16)), ((-11, 25, 12), (11, 32, 16))]
    # The corners of the rotating steps sweep an 11.7-unit radius, wider than the drum at rest.
    for radius, depth in ((12, 9), (11, 15), (9, 18), (7.5, 22), (4.5, 24)):
        hit.append(box(22, 20 - radius, 20 + radius, depth))
    end = end_plate()
    drum = sh.slab("Roll", sh.disc(22), -11, 11, {"top": end, "bottom": end, "*": rolled_steel()})
    drive = []
    shoe = [part("Crossbar", (0, 28, 14), (22, 2, 4), BRASS),
            part("Sole", (0, 29.5, 14), (22, 1, 4), STEEL)]
    for side in SIGNS:
        parts += [part("Arm", (12 * side, 14, 0), (2, 14, 10), COBALT),
                  part("Heel", (12 * side, 22.5, 0), (2, 3, 6), COBALT),
                  Box("SideLug", (14.5 * side, 5, 8), size=(3, 4, 6),
                      paint={**b.metal(STEEL), "left": socket(), "right": socket()}),
                  part("Brace", (0, 10.5, 14 * side), (4, 7, 4), COBALT),
                  part("TowLug", (0, 16.5, 14 * side), (6, 5, 4), BRASS),
                  part("Guide", (7 * side, 12, 14), (4, 10, 4), COBALT),
                  part("Band", (7 * side, 18, 14), (5, 2, 4), COPPER)]
        shoe.append(part("Rod", (7 * side, 22, 14), (2, 10, 2), STEEL))
        hit += [((13 * side - 3, 4.45, -5.55), (13 * side + 3, 25.55, 5.55)),
                ((14.5 * side - 1.5, 3, 5), (14.5 * side + 1.5, 7, 11)),
                ((-3, 7, 14 * side - 2), (3, 19, 14 * side + 2)),
                ((7 * side - 2.5, 7, 12), (7 * side + 2.5, 27, 16))]
        # Eight teeth with half a pitch of lead so that each tip meets the opposite root.
        for wheel, phase, color, y in ((drive, 0, COPPER, 10), (drum, 22.5, BRASS, 20)):
            axle = 14.1 * side
            wheel.extend([*sh.slab("Gear", sh.disc(8), axle - 1.1, axle + 1.1, b.metal(color)),
                          *sh.bars("Teeth", 8, 5.5, 1, 2, b.metal(color), phase, axle)])
            key = axle_key()
            parts.append(Box("Axle", (side * 15.6, y, 0), size=(.8, 4, 4),
                             paint={"left": key, "right": key, "*": b.plain(GRAPHITE)}))
    parts += [sh.standing("Drive", (0, 10, 0), "+X", drive, spin="Drive"),
              sh.standing("Drum", (0, 20, 0), "+X", drum, spin="Drum"),
              Node("Screed", children=shoe)]
    return model(parts), hit


def deployer():
    """The two shoes open independently while the central pad seats a block."""
    parts = head_base(RED)
    parts += [*plate("Bus", 20, 14, 16, STEEL), *plate("Gland", 16, 16, 17, BRASS)]
    for side in SIGNS:
        # A downward press rides beside the chest. Anchor all four sides to the stationary rim.
        parts += [part("MountLug", (15 * side, 16, 0), (2, 6, 8), STEEL),
                  part("MountLug", (0, 16, 15 * side), (8, 6, 2), STEEL),
                  part("Guide", (11 * side, 16, 0), (4, 4, 6), RED),
                  part("Retainer", (11 * side, 18.5, 0), (4, 1, 5), BRASS)]
    ram = [part("Piston", (0, 15, 0), (8, 12, 8), STEEL),
           *plate("Cuff", 12, 19, 21, COPPER), *plate("Palm", 24, 21, 24, RED, depth=13),
           part("Pad", (0, 25, 0), (10, 2, 8), IVORY)]
    for side, label in ((-1, "Left"), (1, "Right")):
        x = 10 * side
        ram += [part("Rod", (11 * side, 15, 0), (2, 12, 3), STEEL)]
        jaw = [part("Knuckle", (x, 25, 0), (5, 4, 10), BRASS),
               part("Finger", (x, 28, 0), (4, 2, 8), BRASS),
               part("Tip", (x - side, 30, 0), (6, 2, 8), STEEL),
               part("Shoe", (x - side, 31.5, 0), (6, 1, 6), GRAPHITE)]
        for z in SIGNS:
            jaw += [part("Knob", (x, 25, 5.5 * z), (3, 3, 1), STEEL)]
        ram.append(Node(label, children=jaw))
    parts.append(Node("Ram", children=ram))
    return model(parts)


@b.painter
def slats(face, w, h, seed):
    """Seasoned slats with a staggered grain and light along each top edge."""
    x, y = px.grid(w, h)
    grain = px.tiles(x, y, seed, tw=7, th=1, p=.4)
    tone = np.where(y % 5 == 0, 0, np.where(y % 5 == 1, 3, 2 + grain))
    panel = px.image(COPPER, tone)
    for i in range(3, h, 5):
        px.screw(panel, 2, i, BRASS)
        px.screw(panel, w - 4, i, BRASS)
    return panel


@b.painter
def witness(face, w, h, seed, loaded):
    """A mechanical shutter reveals the turquoise flag when there is cargo."""
    x, y = px.grid(w, h)
    if loaded:
        slot = px.image(TEAL, np.where((x + y) % 7 < 2, 3, 2))
        px.raised(slot, TEAL, 0, 0, w - 1, h - 1)
    else:
        slot = px.image(GRAPHITE, 1 + ((x + y) % 5 == 0))
        px.inset(slot, GRAPHITE, 0, 0, w - 1, h - 1)
    return slot


def chest(loaded):
    """A banded chest with twin catches and a fold-flat handle."""
    parts = [*plate("Shoe", 28, 0, 2, STEEL, depth=24), *casing("Sill", 30, 2, 5, RED, 26),
             Box("Planks", (0, 12.5, 0), size=(27, 15, 24), paint=slats()),
             *plate("Lip", 30, 20, 21, BRASS, depth=26), *casing("Lid", 30, 21, 25, RED, 26),
             *casing("Roll", 28, 25, 27, RED, 22), *casing("Crown", 26, 27, 29, RED, 16)]
    for side in SIGNS:
        parts += [part("Sash", (9 * side, 29.5, 0), (3, 1, 16), BRASS),
                  part("Hasp", (0, 18, 13 * side), (8, 11, 2), BRASS),
                  # The catch bridges both saw runners. The side windows meet the drill and docks.
                  part("Lock", (0, 17, 14.5 * side), (7, 7, 1), GRAPHITE),
                  Box("Latch", (0, 17, 15.5 * side), size=(6, 5, 1), paint=witness(loaded)),
                  part("Runner", (14 * side, 13, 0), (2, 8, 14), RED),
                  Box("Window", (15.5 * side, 13, 0), size=(1, 4, 8), paint=witness(loaded)),
                  part("Riser", (5 * side, 30, 0), (2, 2, 3), BRASS)]
    parts.append(part("Grip", (0, 31, 0), (13, 2, 3.1), STEEL))
    for x, z in CORNERS:
        parts += [part("Corner", (13 * x, 12.5, 11 * z), (3, 15.2, 3), RED),
                  part("Strap", (9 * x, 15.5, 13 * z), (3, 21, 2), BRASS),
                  part("Bend", (9 * x, 27, 11 * z), (3, 2, 4), BRASS),
                  part("Roll", (9 * x, 29, 9 * z), (3, 2, 2), BRASS)]
    return model(parts)


@b.spatial
def copper_shell(face, w, h, where, seed):
    """Polished ribs over a spun barrel, with a dark seam under each retaining hoop."""
    x, y, z = b.MODEL.local(where)
    sector = np.floor(np.arctan2(z, x) * 16 / np.pi)
    tone = np.choose((sector % 8).astype(int), [1, 2, 3, 4, 3, 2, 2, 1])
    tone += px.tiles(sector, y, seed, tw=2, th=4, p=.32)
    tone[(y < 7) | (y > 24)] = 0
    return px.image(COPPER, tone)


def tank(loaded):
    """Four glass indicators show presence only, independent of the liquid and mounting angle."""
    parts = [*casing("Cradle", 28, 0, 4, COBALT),
             *sh.slab("Vessel", sh.disc(24), 4, 26, copper_shell()),
             *casing("Cap", 26, 26, 28, COBALT),
             *sh.slab("Boss", sh.disc(16), 28, 30, b.metal(BRASS)),
             *sh.slab("Plug", sh.disc(12), 30, 31, b.metal(COBALT)),
             part("Key", (0, 31.5, 0), (8, 1, 3), COPPER)]
    for y in (4, 24):
        parts += sh.slab("Hoop", sh.disc(28), y, y + 2, b.metal(BRASS))
    for i in range(4):
        parts.append(Node("Port", rot=quat("y", i * 90), children=[
            part("Bezel", (0, 15, 12.5), (8.2, 18, 3), COBALT),
            part("Trim", (0, 15, 14.5), (7, 15, 1), BRASS),
            Box("Glass", (0, 15, 15.5), size=(5, 12, 1), paint=witness(loaded)),
        ]))
    for x, z in CORNERS:
        parts += [part("Post", (9 * x, 15, 9 * z), (3, 18, 3), STEEL),
                  part("CapNut", (9 * x, 28, 9 * z), (3, 2, 3), BRASS)]
    return model(parts)


@b.painter
def bellows(face, w, h, seed):
    x, y = px.grid(w, h)
    row = (h - y) % 4
    ribs = np.choose(row, [0, 1, 3, 2]) + px.tiles(x, y, seed, tw=4, th=2, p=.18)
    return px.image(GRAPHITE, ribs)


@b.spatial
def throat(face, w, h, where, seed, fluid, linked):
    """Square chute or round pipe, with a gleam inside the lip of the socket."""
    x, _, z = b.MODEL.local(where)
    d = np.hypot(x, z) if fluid else np.maximum(abs(x), abs(z))
    picture = px.image(GRAPHITE, np.clip(d - 3, 0, 2).astype(int))
    edge = d > 4.5
    picture[edge, :3] = (TEAL if linked else STEEL).map(np.where(z < x, 3, 1))[edge]
    return picture


@b.spatial
def receiver(face, w, h, where, seed, fluid):
    """The fixed end points to the adjacent tank or bin even when the nose is hidden."""
    x, _, z = b.MODEL.local(where)
    d = np.hypot(x, z) if fluid else np.maximum(abs(x), abs(z))
    rim = COPPER if fluid else BRASS
    steel = 2 + px.tiles(x, z, seed, tw=3, th=3, p=.4)
    picture = px.image(STEEL, np.where(np.maximum(abs(x), abs(z)) > 13, 0, steel))
    picture[d < 11, :3] = GRAPHITE(0)
    ring = (d < 10) & (d >= 7)
    picture[ring, :3] = rim.map(np.where(x + z < 0, 4, 2))[ring]
    picture[d < 6, :3] = (COBALT if fluid else RED).map(np.where(d > 5, 2, 0))[d < 6]
    for sx, sz in CORNERS:
        b.stamp(picture, x, z, sx * 11 - 1, sz * 11 - 1, b.rivet_pattern(rim))
    return picture


def coupling(fluid, travel):
    """The four nested sections take equal shares of the stroke. Each face travels half the gap."""
    color = COBALT if fluid else RED
    rim = COPPER if fluid else BRASS
    cut = sh.disc if fluid else lambda w: sh.rounded(w, w)
    seal = sh.ring(18, 12) if fluid else sh.square_ring(18, 12, (2, 1))
    linked = travel > 0
    foot = {**b.metal(STEEL), "bottom": receiver(fluid)}
    parts = [*sh.slab("Sole", sh.rounded(28, 28), 0, 2, foot), *casing("Casting", 30, 2, 12, color),
             *sh.slab("Flange", cut(26), 12, 14, b.metal(rim))]
    middle = [*sh.slab("Bellows", cut(16), 6, 21, bellows()),
              *sh.slab("Shoulder", cut(20), 21, 23, b.metal(rim))]
    head = [*sh.slab("Stem", cut(12), 14, 27, b.metal(STEEL)),
            *sh.slab("Saddle", cut(20), 27, 29, b.metal(color)),
            *sh.slab("Seal", seal, 29, 32, b.metal(rim)),
            # The rim masks the corners of this recessed plate on the round socket.
            Box("Socket", (0, 29.6, 0), size=(12, 1, 12),
                paint={"top": throat(fluid, linked), "*": b.plain(GRAPHITE)})]
    for i in range(4):
        turn = quat("y", i * 90)
        parts.append(Node("Band", rot=turn, children=[
            Box("Port", (0, 7, 15.5), size=(12, 6, 1), paint=witness(linked)),
            part("Runner", (0, 17, 11), (4, 6, 2), rim),
        ]))
        middle.append(Node("Blade", rot=turn, children=[
            part("Slide", (0, 14, 11), (2, 14, 1), STEEL),
            part("Stop", (0, 22, 11), (4, 2, 2), rim),
        ]))
        jaw = Node(f"Jaw{i}", (0, 0, 11 if linked else 13), children=[
            part("Clamp", (0, 28.5, 0), (6, 5, 3), rim),
            part("Pin", (0, 28, 2), (3, 2, 1), STEEL),
            part("Shoe", (0, 31.5, -.5), (5, 1, 3), GRAPHITE),
        ])
        head.append(Node("Grip", rot=turn, children=[
            part("Crossbar", (0, 27.5, 9), (4, 2, 6), color),
            jaw,
        ]))
    # A mounted model can turn a bone named Head independently of the machine.
    # Both socket ends must stay on the barrel axis for every carriage facing.
    # These tubes nest inside the casting at rest. Their overlaps at full reach
    # keep the bellows and nose connected even with two air cells between sockets.
    return model([*parts,
                  Node("Piston", (0, travel / 4, 0), children=[part("LowerTube", (0, 10.5, 0), (10, 13, 10), STEEL)]),
                  Node("Barrel", (0, travel / 2, 0), children=middle),
                  Node("Liner", (0, 3 * travel / 4, 0), children=[part("UpperTube", (0, 19.5, 0), (8, 11, 8), rim)]),
                  Node("SleeveTip", (0, travel, 0), children=head)])


def extension(travel):
    return {"Piston": travel / 4, "Barrel": travel / 2, "Liner": 3 * travel / 4, "SleeveTip": travel}


def dock_animation(action=None, travel=16):
    """Land at the midpoint of the measured gap, then tension the clamps."""
    # The travelling model starts retracted and stays mounted for the whole docking cycle.
    travelling = action is not None
    start = 0 if travelling else -1
    moves = {node: [(0, (0, d * start, 0)), (8, (0, d * (start + 1), 0))]
             for node, d in extension(travel).items()}
    for i in range(4):
        moves[f"Jaw{i}"] = [(t, (0, 0, gap - (2 if travelling else 0)))
                            for t, gap in ((0, 2), (8, 2), (10, .5), (11, 0))]
    if action == "Linked":
        # A model action ends even if its final key is held. Loop only the seated pose.
        seated = {node: [(0, keys[-1][1]), (60, keys[-1][1])] for node, keys in moves.items()}
        return anim.machine({}, moves=seated, frames=60)
    if travelling:
        # Leave time for the server's latch update to arrive after the 12-frame stroke.
        for keys in moves.values():
            keys.append((60, keys[-1][1]))
    clip = anim.machine({}, moves=moves, frames=60 if travelling else 12)
    clip["holdLastKeyframe"] = True
    return clip


def drive(tool):
    """A short working cycle, separate from the shaft's travel animation."""
    if tool == "Harvester":
        return anim.machine({}, spins={"Reel": ("x", -1)}, frames=48,
                            strokes={"SickleBar": ((1, 0, 0), 4, 0)})
    if tool == "Saw":
        belts = {key + side: (distance, 16) for side in ("L", "R")
                 for key, distance in (("Rising", -48), ("Falling", 48))}
        return anim.sliding(belts, {"Wheel": ("x", 2), "Motor": ("x", 2)})
    running = anim.sliding({"Feed": (32, 16), "Return": (32, 16)}, {}, frames=36)
    if tool == "Drill":
        motion = anim.turns({"Chuck": ("y", 1)}, frames=36)
    else:
        lift = ((0, 0), (3, 1), (7, 5), (9, 6), (12, 6), (16, 4), (21, 0))
        gap = ((0, 0), (3, -1), (9, -1), (12, 2), (22, 2), (29, 0))
        motion = anim.machine({}, frames=36, moves={
            "Ram": [(t, (0, h, 0)) for t, h in lift],
            "Left": [(t, (-d, 0, 0)) for t, d in gap],
            "Right": [(t, (d, 0, 0)) for t, d in gap],
        })
    running["nodeAnimations"].update(motion["nodeAnimations"])
    return running


def chips(tool):
    """A few short-lived chips at the cutting edge. The spawner runs only during work."""
    key = "Kinetic_Mobile_" + tool + "_Chips"
    color, length, width = {
        "Drill": (STEEL, 11, 8), "Saw": (COPPER, 16, 5), "Harvester": (BRASS, 14, 4),
        "Plough": (COPPER, 12, 10), "Roller": (STEEL, 9, 8),
    }[tool]
    picture = np.zeros((64, 64, 4))
    x, y = px.grid(32, 32)
    for i, angle in enumerate((.4, 1.15, 2.3, 2.8)):
        tile = picture[(i // 2) * 32:(i // 2 + 1) * 32, i % 2 * 32:(i % 2 + 1) * 32]
        u = (x - 16) * np.cos(angle) - (y - 16) * np.sin(angle)
        v = (x - 16) * np.sin(angle) + (y - 16) * np.cos(angle)
        edge = np.abs(v) + .15 * np.abs(u)
        mask = (edge < width / 2) & (abs(u) < length / 2)
        tile[mask] = px.image(color, np.where(v < -1, 4, np.where(v > .5, 1, 3)))[mask]
    save_png(picture, COMMON / particles.TEXTURES / f"{key}.png")
    span = particles.span
    emitter = particles.spawner(
        f"{key}.png", 1, (.22, .38), (1, 4), (0, 3),
        start={"Scale": {"X": span(.11, .19)}, "Opacity": 1},
        animation={"0": {"Opacity": 1}, "70": {"Opacity": 1},
                   "100": {"Opacity": 0, "Scale": {"X": span(.4, .6)}}},
        attractor={"LinearAcceleration": {"X": 0, "Y": -5, "Z": 0}},
        speed=(.5, 1.2), pitch=(-12, 65), spread=.04,
    )
    emitter.pop("TotalParticles")
    emitter["SpawnRate"] = span(7, 9)
    path = b.KINETIC / particles.FOLDER
    write_json(path / "Spawners" / f"{key}.particlespawner", emitter)
    write_json(path / f"{key}.particlesystem", {"Spawners": [{"SpawnerId": key}], "CullDistance": 36})
    return [{"SystemId": key, "TargetNodeName": "Cut", "Scale": 1}]


def hitboxes(name, boxes):
    for low, high in boxes:
        for a, z, lower, upper in zip(low, high, (-16, 0, -16), (16, 32, 16)):
            assert lower <= a < z <= upper, (name, low, high)
    key = "Kinetic_" + name
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(boxes))
    return key


def profile(d, low, high, round_body=True):
    """Three overlapping bands follow a stepped cylinder without filling its corners."""
    if not round_body:
        return [box(d, low, high)]
    cross = round(d * .55)
    return [box(d, low, high, cross), box(cross, low, high, d), box(round(d * .8), low, high)]


def mesh(name, body, poses=(), *, same_as=None):
    if body.texture is None:
        body.pack()
    b.write_report("Kinetic_" + name, body, px.KINETIC, poses)
    names = [node.name for node, _, _ in body._walk()]
    assert len(names) == len(set(names)) <= 143
    low, high = body.bounds()
    limit = 64 if name.endswith("_LinkedFar") else 48 if name.endswith("_Linked") else 32
    assert np.all(low >= np.array([-16, 0, -16]) - .001)
    assert np.all(high <= np.array([16, limit, 16]) + .001)
    path = f"{FOLDER}/{name}"
    save_png(body.texture, COMMON / (path + ".png"))
    look = {"CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}]}
    if same_as:
        assert body.to_json() == same_as.to_json()
    else:
        look["CustomModel"] = path + ".blockymodel"
        b.write_small_json(COMMON / look["CustomModel"], body.to_json())
    return look


def motion(name, clip, body):
    for target in clip["nodeAnimations"]:
        body.find(target)
    path = f"{FOLDER}/{name}.blockyanim"
    b.write_small_json(COMMON / path, clip)
    return {"CustomModelAnimation": path, "CustomModelAnimationSpeed": 1,
            "Looping": not clip["holdLastKeyframe"]}


def mounted_tool(name, item, states):
    """Keep the same mesh on the carriage during cutting, docking and travel."""
    folder = "Items/Infinite/Kinetic/Sliding"
    clips = {}
    for action, definition in list(states.items()):
        if "CustomModelAnimation" not in definition:
            continue
        source = definition["CustomModelAnimation"]
        path = folder + "/" + source.rsplit("/", 1)[1]
        if action in ("Linked", "LinkedFar"):
            far = action == "LinkedFar"
            travel = 32 if far else 16
            b.write_small_json(COMMON / path, dock_animation("Extending", travel))
            clips["ExtendingFar" if far else "Extending"] = {"Animations": [
                {"Animation": path, "Looping": False, "Speed": 1, "BlendingDuration": .04}]}
            path = f"{folder}/{name}_{action}.blockyanim"
            b.write_small_json(COMMON / path, dock_animation("Linked", travel))
            states["SlidingLinked"] = {"DrawType": "Empty", "HitboxType": definition["HitboxType"]}
        else:
            (COMMON / path).write_bytes((COMMON / source).read_bytes())
            if "Particles" in definition:
                states["SlidingWorking"] = {"DrawType": "Empty", "Particles": definition["Particles"]}
        clips[action] = {"Animations": [{"Animation": path, "Looping": action.startswith("Linked") or definition["Looping"],
                                         "Speed": definition["CustomModelAnimationSpeed"],
                                         "BlendingDuration": .04}]}
    for direction in RACK_FACES:
        key = f"{name}_{direction}"
        write_json(b.KINETIC / "Server/Models/Infinite" / f"Kinetic_Mounted_{key}.json", {
            "Model": f"{folder}/{key}.blockymodel", "Texture": item["Texture"], "EyeHeight": 0,
            "HitBox": {"Min": dict.fromkeys("XYZ", -.5), "Max": dict.fromkeys("XYZ", .5)},
            "AnimationSets": clips,
        })


def setting(block, interaction="Kinetic_Mobile_Setting", hint="mobileSetting"):
    block["InteractionHint"] = "kinetic.interactionHints." + hint
    block["Interactions"] = {"Use": {"Interactions": [{"Type": interaction}], "RequireNewClick": True}}


def emit(name, body, hit, craft, *, poses=(), states=None, loaded=None, rotation=None, yaw=-40, pitch=25):
    key = "Kinetic_" + name
    gather = {"GatherType": "Benches"}
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        **mesh(name, body, poses), "HitboxType": hitboxes(name, hit), "VariantRotation": "DoublePipe",
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#D4AF37",
        "Gathering": {"Breaking": gather},
    }
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(body, model_rotation=rotation, yaw=yaw, pitch=pitch), COMMON / icon)
    item = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon, "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, body, miniature=True, center_height=True),
        "BlockType": block, "Recipe": craft, "Categories": ["Infinite.Machines"],
    }
    if states:
        block["State"] = {"Definitions": states}
        if name == "Motion_Control":
            block["BlockEntity"] = {"Components": {"InfiniteFixture": {}}}
            setting(block, key, "motionControl")
        elif "Full" in states:
            fluid = name == "Mobile_Tank"
            item["Tags"] = {"Infinite": ["FluidPort" if fluid else "ItemPort"]}
            if fluid:
                # The sealed tank and its liquid are returned together by the block tracker.
                item["MaxStack"] = 1
                gather["DropList"] = "Empty"
            hold = {"Tank": True} if fluid else {}
            block["BlockEntity"] = {"Components": {"KineticMobileHold": hold}}
            block["InteractionHint"] = "kinetic.interactionHints.mobile" + ("Tank" if fluid else "Chest")
            block["Interactions"] = {"Use": {"Interactions": [{"Type": "Kinetic_Mobile_Access"}],
                                             "RequireNewClick": True}}
        else:
            block["BlockEntity"] = {"Components": {"KineticMobileTool": {}}}
        if "Full" in states or "Linked" in states:
            item["Categories"] = ["Infinite.Logistics"]
    if name in ("Mobile_Saw", "Mobile_Deployer", "Mobile_Plough", "Mobile_Roller"):
        setting(block)
    sliding_items(name, body, item, loaded=loaded)
    if name == "Work_Carriage":
        block["BlockEntity"] = {"Components": {"InfiniteKinetic": {"Shape": "Face", "Axis": "Y", "Impact": 0}}}
    if states and ("Working" in states or "Linked" in states):
        mounted_tool(name, item, states)
    write_json(ITEMS / f"Items/Infinite/{key}.json", item)
    return item


def carriage_and_holds():
    b._made[0] = 62000
    hit = [box(30, 8, 13), box(28, 13, 25, 26), box(29, 14, 22, 27),
           ((-11, 13, 13), (11, 25, 16)), box(28, 25, 28), box(30, 28, 30),
           box(22, 30, 31), box(18, 31, 32)]
    for z in (-9, 9):
        hit.append(((-10, 2, z - 4), (10, 8, z + 4)))
        for x in (-13, 13):
            hit.append(((x - 3, 0, z - 4), (x + 3, 8, z + 4)))
    emit("Work_Carriage", carriage(), hit,
         recipe(1, Kinetic_Gantry_Carriage=1, Kinetic_Cogwheel=1, Kinetic_Rugged_Frame=1), pitch=21)
    for fluid in (False, True):
        if fluid:
            name, maker = "Mobile_Tank", tank
            hit = [box(28, 0, 4), *profile(28, 4, 6), box(21, 6, 24), box(24, 6, 24, 12),
                   box(12, 6, 24, 24), box(8, 6, 24, 32), box(32, 6, 24, 8), *profile(28, 24, 26),
                   box(26, 26, 28), box(21, 28, 29), box(16, 29, 30), box(12, 30, 32)]
            craft = recipe(1, Kinetic_Fluid_Tank=1, Kinetic_Rugged_Frame=1, Kinetic_Plate_Copper=1)
        else:
            name, maker = "Mobile_Chest", chest
            # A drop can fall between stacked collision boxes as the chest moves.
            # Keep one continuous support from the base to the handle in every pose.
            hit = [box(30, 0, 32, 28)]
            craft = recipe(1, Kinetic_Rugged_Frame=1, Wood_Planks=6, Kinetic_Plate_Iron=2)
        b._made[0] = 62500
        empty = maker(False)
        b._made[0] = 62500
        full = maker(True)
        empty.pack()
        full_look = mesh(name + "_Full", full, same_as=empty)
        emit(name, empty, hit, craft, states={"Full": full_look}, loaded=full)


def ports():
    # Collision stays with the fixed hardware. The coupled sleeves do not
    # introduce a solid block in the empty cell between the two machines.
    for fluid in (False, True):
        name = "Portable_Fluid_Interface" if fluid else "Portable_Item_Interface"
        foot = [box(28, 0, 2), box(30, 2, 12), box(32, 4, 10, 12), box(12, 4, 10, 32),
                *profile(26, 12, 14, fluid), box(24, 14, 20, 4), box(4, 14, 20, 24)]
        base = [*foot, *profile(16, 14, 21, fluid), box(24, 20, 23, 4), box(4, 20, 23, 24),
                *profile(20, 21, 23, fluid), *profile(12, 23, 27, fluid), *profile(20, 27, 29, fluid),
                *profile(18, 29, 32, fluid), box(31, 26, 32, 6), box(6, 26, 32, 31)]
        linked = [*foot, *profile(16, 14, 29, fluid), box(23, 20, 29, 2), box(2, 20, 29, 23),
                  *profile(20, 29, 31, fluid), box(24, 29, 31, 4), box(4, 29, 31, 24),
                  *profile(12, 31, 32, fluid)]
        parts = {"Kinetic_Fluid_Pipe": 2, "Kinetic_Plate_Copper": 2} if fluid else {
            "Kinetic_Funnel": 1, "Kinetic_Plate_Iron": 2}
        craft = recipe(2, Kinetic_Chute=2, Kinetic_Extension_Pole=1, **parts)
        states = {}
        hit = hitboxes(name + "_Linked", linked)
        for key, travel in (("Linked", 16), ("LinkedFar", 32)):
            b._made[0] = 63000
            live = coupling(fluid, travel)
            poses = [{**{node: (0, dy, 0) for node, dy in extension(d).items()},
                      **{f"Jaw{i}": (0, 0, gap) for i in range(4)}}
                     for d, gap in ((-travel, 2), (-travel / 2, 2), (0, 2), (0, 1.25), (0, .5))]
            states[key] = {**mesh(name + "_" + key, live, poses),
                           **motion(name if travel == 16 else name + "_Far", dock_animation(travel=travel), live),
                           "HitboxType": hit}
        b._made[0] = 63000
        emit(name, coupling(fluid, 0), base, craft, states=states, pitch=30)


def heads():
    base = [box(28, 0, 2), box(28, 2, 12, 26), box(30, 12, 14), box(30, 3, 11, 16)]
    base += [((x - 1.5, 3, -15), (x + 1.5, 11, 15)) for x in (-10.5, 10.5)]
    drill_hit = [*base, *profile(24, 14, 16)] + [box(32 - y, y, y + 2) for y in range(16, 32, 2)]
    saw_hit = [box(2.2, 1, 31, 10), box(2.2, 3, 29, 18), box(2.2, 5, 27, 22),
               box(2.2, 7, 25, 26), box(2.2, 11, 21, 30)]
    for x in (-7, 7):
        saw_hit.extend([((x - 5, 2, -14), (x + 5, 18, 14)),
                        ((x - 5.5, 18, -15), (x + 5.5, 21, 15))])
    for side in SIGNS:
        x = 11 * side
        saw_hit.extend([((x - 2.5, 2, -15), (x + 2.5, 6, 15)),
                        ((x - 2, 6, -14.5), (x + 2, 18, 14.5)),
                        ((2.5 * side - .5, 21, -13), (2.5 * side + .5, 22, 13))])
    for x in (-8, 8):
        saw_hit.append(((x - 6, 0, -15), (x + 6, 2, 15)))
    for x in (-14, 14):
        saw_hit.append(((x - 2, 2, -5), (x + 2, 21, 5)))
    farm_hit = [box(30, 0, 9), box(24, 9, 10, 20), ((-14.5, 9, -14), (14.5, 32, -9)),
                ((-12, 10, -5), (12, 31.5, 7)), ((-12, 15, -9.5), (12, 27, 11.5)),
                ((-12, 13, -7), (12, 29, 9)), ((-16, 18, -2), (16, 24, 4))]
    for x in (-13.5, 13.5):
        farm_hit += [((x - 2, 9, -7), (x + 2, 25.5, 9))]
    for x in (-10, 10):
        farm_hit += [((x - 2, 0, 15), (x + 2, 9, 16))]
    ram_hit = [*base, box(20, 14, 17), box(26, 14, 21, 6), box(12, 17, 21, 12),
               box(24, 21, 24, 13), box(12, 24, 26, 8)]
    for p in (-15, 15):
        ram_hit.extend([((p - 1, 13, -4), (p + 1, 19, 4)), ((-4, 13, p - 1), (4, 19, p + 1))])
    for x in (-10, 10):
        ram_hit += [((x - 4.5, 24, -6), (x + 4.5, 32, 6))]
    farm_view = b.tilt("x", 90) @ b.tilt("y", 180)
    for tool, maker, hit, rotation, poses in (
        ("Drill", drill, drill_hit, b.FAN_ICON, b.spin_poses({"Chuck": ("y", 1)})),
        ("Saw", saw, saw_hit, None, b.spin_poses({"Wheel": ("x", 1), "Motor": ("x", 1)})),
        ("Harvester", harvester, farm_hit, farm_view,
         [{"Reel": quat("x", -deg), "SickleBar": (shift, 0, 0)} for deg, shift in ((15, 1), (45, 0), (67, -1))]),
        ("Deployer", deployer, ram_hit, None, [{"Ram": (0, d, 0), "Left": (-p, 0, 0), "Right": (p, 0, 0)}
                                             for d, p in ((1, -1), (5, -1), (6, 2), (3, 2))]),
    ):
        b._made[0] = 63500
        name = "Mobile_" + tool
        body = maker()
        working = motion(name, drive(tool), body)
        if tool == "Deployer":
            # Run the feed belts in transit, keeping the ram clear of adjacent builds.
            idle = anim.sliding({"Feed": (32, 16), "Return": (32, 16)}, {})
            moving = motion(name + "_Moving", idle, body)
        else:
            moving = {**working, "CustomModelAnimationSpeed": .5}
            working["Particles"] = chips(tool)
        source = "Kinetic_Mechanical_Saw" if tool == "Saw" else "Kinetic_" + tool
        craft = recipe(1, **{source: 1}, Kinetic_Belt=1, Kinetic_Plate_Bronze=1)
        emit(name, body, hit, craft, states={"Working": working, "Moving": moving}, poses=poses, rotation=rotation)


def road_heads():
    """Keep the drive turning at half speed in transit. Only the working tool strokes and sheds chips."""
    for tool, maker, spin, travel, craft, view in (
        ("Plough", plough, {"Crank": ("x", 2)}, {"Scoop": ((0, 1, 0), 2, 0)},
         recipe(1, Kinetic_Rugged_Frame=1, Kinetic_Plate_Iron=2, Kinetic_Plate_Bronze=1), b.FAN_ICON),
        ("Roller", roller, {"Drum": ("x", 1), "Drive": ("x", -1)}, {"Screed": ((0, 2, 0), 2, 0)},
         recipe(1, Kinetic_Rugged_Frame=1, Kinetic_Cogwheel=1, Kinetic_Belt=1, Kinetic_Plate_Iron=2),
         b.tilt("x", 180)),
    ):
        b._made[0] = 64000 if tool == "Plough" else 64500
        name = "Mobile_" + tool
        body, hit = maker()
        working = motion(name, anim.machine({}, spin, frames=48, strokes=travel), body)
        moving = motion(name + "_Moving", anim.turns(spin, frames=48), body)
        moving["CustomModelAnimationSpeed"] = .5
        working["Particles"] = chips(tool)
        poses = []
        for fraction in (1 / 48, 1 / 24, 1 / 8, 1 / 4, 3 / 8):
            pose = {target: quat(axis, n * 360 * fraction) for target, (axis, n) in spin.items()}
            for target, (reach, repeats, phase) in travel.items():
                pose[target] = tuple(n * anim.stroke_start(repeats * fraction + phase) for n in reach)
            poses.append(pose)
        emit(name, body, hit, craft, states={"Working": working, "Moving": moving}, poses=poses,
             rotation=view, yaw=-43, pitch=20)


@b.painter
def indicator(face, w, h, seed, paused):
    """A lit chevron becomes two stop bars when the catch drops."""
    x, y = px.grid(w, h)
    color = RED if paused else TEAL
    lens = px.image(color, 1 + ((x + y) % 7 < 2))
    px.raised(lens, color, 0, 0, w - 1, h - 1)
    if paused:
        mark = ((x == 2) | (x == 5)) & (abs(y - 4) <= 2)
    else:
        mark = (abs(y - 4) <= 2) & (x == 5 - abs(y - 4))
        mark |= (x >= 1) & (x <= 4) & (y == 4)
    lens[mark, :3] = IVORY(3)
    return lens


def panel(paused):
    """A spring-loaded mushroom button, a brass guard and a separate directional lens."""
    b._made[0] = 63800
    parts = [*mounting_plate(22, 1, 16, COBALT),
             *casing("Case", 24, 1, 5, COBALT, 18),
             *plate("Bead", 24, 5, 6, BRASS, (3, 2, 1), 18),
             *plate("Recess", 22, 6, 7, GRAPHITE, depth=16)]
    for x, z in CORNERS:
        parts.append(part("Screw", (9 * x, 7.5, 6 * z), (2, 1, 2), BRASS))
    parts += [*sh.slab("Guard", sh.disc(12), 7, 8, b.metal(BRASS), centre=(-4, 0)),
              *sh.slab("Seat", sh.disc(10), 8, 9, b.metal(STEEL), centre=(-4, 0)),
              part("Lamp", (6, 7.5, 0), (8, 1, 10), BRASS),
              Box("Lens", (6, 8.5, 0), size=(8, 1, 9), shading="fullbright",
                  paint={"top": indicator(paused), "*": b.plain(RED if paused else TEAL)})]
    cap = sh.disc(8)
    outline = b.Outline(cap, b.Frame((-4, 0, 0)))
    button = [part("Stem", (0, -1, 0), (6, 2, 6), COPPER),
              *sh.slab("Lip", sh.disc(10), 0, 1, b.metal(RED, 1)),
              *sh.slab("Button", sh.disc(10), 1, 3, b.metal(RED)),
              *sh.slab("Cap", cap, 3, 4, {"top": b.enamel_top(RED, outline), "*": b.plain(RED)})]
    parts.append(Node("Plunger", (-4, 9 if paused else 11, 0), children=button))
    return model(parts)


def motion_control():
    name = "Motion_Control"
    hit = [box(22, 0, 1, 16), box(24, 1, 6, 18), box(22, 6, 8, 16),
           ((2, 8, -4.5), (10, 9, 4.5)), ((-9, 8, -5), (1, 15, 5))]
    paused = panel(True)
    down = mesh(name + "_Paused", paused, [{"Plunger": (0, h, 0)} for h in (1, 2)])
    press = anim.unfolding({"Plunger": [(0, 7, (0, 2, 0), (0, 0, 0))]}, {}, 8)
    down.update(motion(name + "_Press", press, paused))
    craft = recipe(1, Kinetic_Contact=1, Kinetic_Plate_Copper=1, Kinetic_Plate_Iron=1)
    states = {"Paused": down, "SlidingPaused": {"DrawType": "Empty"}}
    item = emit(name, panel(False), hit, craft, states=states, rotation=b.FAN_ICON, yaw=-25, pitch=20)
    # A travelling control keeps its latched geometry and light, without replaying the press.
    path = f"Items/Infinite/Kinetic/Sliding/{name}_Paused.png"
    save_png(paused.texture, COMMON / path)
    sliding_items(name + "_Paused", paused, {**item, "Texture": path})


def build_mobile_workshop():
    saved = b._made[0]
    try:
        carriage_and_holds()
        ports()
        heads()
        road_heads()
        motion_control()
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build_mobile_workshop()
