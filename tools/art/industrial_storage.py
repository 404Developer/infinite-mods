"""Portable pressure vessels, hinged travel case and metered item vaults."""

import numpy as np

import build as b
import storage
from industrial_fluids import LIQUIDS
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import AMBER, COBALT, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from oil_processing import check_motion, rounded, snapshot
from steam_devices import identify
from tank_windows import mark

ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
BASE = "Blocks/Infinite/Circuitry/IndustrialStorage/"
ITEMS = ROOT / "Server/Item/Items/Infinite"
HITBOXES = ROOT / "Server/Item/Block/Hitboxes/Infinite"
SEED = 56820
TANK, CASE, STORE = "Portable_Tank", "Carry_Case", "Bulk_Store"
FLUIDS = {"Water": (TEAL, COBALT), "Lava": (AMBER, px.COPPER), **LIQUIDS}
RAMPS = px.CIRCUITRY + (TEAL, COBALT, px.IVORY, px.STEEL, px.COPPER, px.GRAPHITE, px.BRASS)

RECIPES = {
    TANK: [("Ingredient_Bar_Copper", 6), ("Circuitry_Fluid_Pipe", 2),
           ("Ingredient_Crystal_Cyan", 1), ("Circuitry_Plant_Resin", 1)],
    TANK + "_Large": [("Circuitry_Ingot_Steel", 6), ("Circuitry_Fluid_Pipe", 4),
                      ("Circuitry_Carbon_Fibre", 3), ("Circuitry_Optic_Lens", 2)],
    CASE: [("Ingredient_Bar_Iron", 4), ("Ingredient_Bar_Copper", 2),
           ("Circuitry_Item_Pipe", 1), ("Circuitry_Enamel_Casing", 1)],
    STORE: [("Circuitry_Ingot_Steel", 5), ("Circuitry_Item_Pipe", 2),
            ("Circuitry_Servo_Motor", 1), ("Circuitry_Logic_Board", 1)],
    STORE + "_Large": [("Circuitry_Ingot_Carbide", 6), ("Circuitry_Item_Pipe", 4),
                       ("Circuitry_Servo_Motor", 2), ("Circuitry_Logic_Array", 2), ("Circuitry_Carbon_Sheet", 2)],
}


def texture(label):
    return [{"Texture": BASE + label + ".png", "Weight": 1}]


def save_model(name, model):
    model.pack()
    b.write_report(name, model, RAMPS)
    assert len(list(model._walk())) <= 143
    b.write_small_json(COMMON / (BASE + name + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / (BASE + name + ".png"))


def paint_state(label, model, panels):
    """Repaint only the packed readout faces, keeping the case and shared UVs fixed."""
    atlas = model.texture.copy()
    seen = set()
    for p in model.placed:
        tag = (p.box.name, p.face)
        if tag not in panels or p.shared:
            continue
        pixels = panels[tag](p.face, p.w, p.h)
        assert px.largest_flat(pixels)[0] <= px.FLAT_MAX and not px.off_palette(pixels, RAMPS)
        atlas[p.y:p.y + p.h, p.x:p.x + p.w] = pixels
        seen.add(tag)
    assert seen == set(panels), (label, set(panels) - seen)
    save_png(atlas, COMMON / (BASE + label + ".png"))
    return {"CustomModelTexture": texture(label)}


def clip(name, model, motion, frames):
    check_motion(name, model, motion, frames)
    b.save_animation("IndustrialStorage/" + name, model, motion)
    return {"CustomModelAnimation": BASE + name + ".blockyanim", "Looping": not motion["holdLastKeyframe"]}


def check_ports(name, model, boxes):
    """Each 10x10 pipe end must land on one solid face, in both the mesh and the outline."""
    lo, hi = model.bounds()
    assert np.allclose(lo, (-16, 0, -16)) and np.allclose(hi, (16, 32, 16)), name
    solids = model._solid()
    for axis in range(3):
        reach = np.full(3, 5)
        reach[axis] = 0
        for sign in (-1, 1):
            point = np.array((0, 16, 0))
            point[axis] += 16 * sign
            # Test the whole square in each box's local axes, allowing for rounded quaternions.
            assert any(np.all(np.abs(rot.T @ (point - pos)) + np.abs(rot.T) @ reach
                              <= np.array(box.extent) / 2 + .0001)
                       for box, rot, pos in solids), (name, "socket", axis, sign)
            assert any(np.all(point - reach >= a) and np.all(point + reach <= b)
                       for a, b in boxes), (name, "outline", axis, sign)


def publish(name, model, states, boxes, component, config, hint):
    check_ports(name, model, boxes)
    key = "Circuitry_" + name
    data = storage.template("Machine_Frame", name, 1, RECIPES[name])
    tank = name.startswith(TANK)
    data.update(MaxStack=1, Tags={"Infinite": ["FluidPort" if tank else "ItemPort"]})
    if tank:
        data["Interactions"] = {"Primary": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryTankPour"}]}}
    block = data["BlockType"]
    block.update(
        VariantRotation="NESW", CustomModel=BASE + name + ".blockymodel", CustomModelTexture=texture(name),
        BlockEntity={"Components": {"Circuitry" + component: config}},
        HitboxType=key, InteractionHitboxType=key,
        InteractionHint="circuitry.interactionHints." + hint,
        Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryStorageUse"}]}},
        State={"Definitions": states},
    )
    # The runtime emits one packed item with the stored contents.
    block["Gathering"]["Breaking"]["DropList"] = "Empty"
    write_json(HITBOXES / (key + ".json"), hitbox_json(boxes))
    # The six fixed connectors already centre the full assembly in one cell.
    data.update(b.held_item(ROOT, key, model), Scale=1.0)
    save_png(b.render_icon(model, yaw=-31, pitch=26, margin=.045), COMMON / data["Icon"])
    write_json(ITEMS / (key + ".json"), data)


@b.painter
def jewel(face, w, h, seed, ramp):
    x, y = px.grid(w, h)
    tones = np.where(y == 0, 3, np.where(y == h - 1, 1, 2))
    tones[(x + y) % 6 == 0] = 4
    return px.image(ramp, tones)


def lamp(name, pos, size, ramp):
    return Box(name, pos, size=size, shading="fullbright", paint=jewel(ramp))


# The six pipe ends are 10 by 10, centred on the faces of a 32-unit cell.
# Keep the seals on the storage body. Their outer faces stay fixed under every animation.
@b.painter
def socket(face, w, h, seed, liquid=False):
    """A keyed transfer port with a contrasting gasket and four recessed fasteners."""
    tint = TEAL if liquid else EMERALD
    img = px.fill(w, h, FRAME, 1)
    px.raised(img, FRAME, 0, 0, w - 1, h - 1)
    left, top = (w - 10) // 2, (h - 10) // 2
    plate = img[top:top + 10, left:left + 10]
    px.border(plate, PEARL, 0, 0, 9, 9, 4, 3, 1, 2)
    px.inset(plate, DEEP_TEAL, 1, 1, 8, 8)
    px.rect(plate, tint, 1, 3, 3, 6, 6)
    px.rect(plate, tint, 3, 3, 3, 6, 3)
    if liquid:
        px.rect(plate, COBALT, 2, 4, 2, 5, 6)
    for x in (1, 8):
        for y in (1, 8):
            px.put(plate, AMBER, 3, x, y)
    return img


def sole(parts, liquid=False):
    """The bottom already lands flush. Inlay its centre plate without lifting the feet."""
    middle = next(p for p in parts if p.pos[0] == 0 and p.pos[1] == p.extent[1] / 2)
    middle.paint = {**middle.paint, "bottom": socket(liquid)}


@b.painter
def sight(face, w, h, seed, fluid="", level=0):
    """Glazed depth marks and a fluid-specific meniscus, two texels per division."""
    x, y = px.grid(w, h)
    img = px.image(DEEP_TEAL, np.where((x + y) % 13 < 3, 1, 0))
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 0, 0, 3, 2)
    px.rect(img, FRAME, 1, 1, 1, 3, h - 2)
    px.rect(img, DEEP_TEAL, 2, w - 3, 2, w - 3, h - 3)
    top = h - 1 - 2 * level
    if fluid:
        fill, edge = FLUIDS[fluid]
        wet = (y >= top) & (y < h - 1) & (x > 3) & (x < w - 1)
        tone = np.where((x == 4) | (x == w - 2) | (y == h - 2), 0, 1)
        tone[(x == 6) | (x == w - 4)] = 2
        tone[(x * 3 + y * 7) % 17 == 0] += 1
        img[wet, :3] = fill.map(tone)[wet]
        px.rect(img, edge, 2, 4, top + 1, w - 2, top + 1)
        px.rect(img, fill, 3, 4, top, w - 2, top)
        px.rect(img, PEARL, 4, 5, top, 7, top)
    start = 0 if w == 14 else 1
    for index in range(8):
        row = h - 3 - index * 2
        px.rect(img, PEARL if index >= level else EMERALD, 3, start, row, start + (2 if index in (3, 7) else 1), row)
    for j in range(3):
        px.put(img, TEAL if j != 1 else PEARL, 3, w - 4 - j, 2 + j)
    return img


@b.painter
def lens(face, w, h, seed, fluid="", level=0):
    """The readable part of each sight glass continues through the centre of the pipe fitting."""
    img = px.fill(w, h, DEEP_TEAL, 0)
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    px.inset(img, DEEP_TEAL, 1, 1, w - 2, h - 2)
    if fluid:
        fill, edge = FLUIDS[fluid]
        # The connector spans y=11..21. Its first row is three below the top of the gauge.
        row = 14 - 2 * level
        px.rect(img, fill, 1, 1, max(1, row), w - 2, h - 2)
        if 1 <= row <= h - 2:
            px.rect(img, edge, 3, 1, row, w - 2, row)
        if fluid in LIQUIDS:
            mark(img, fluid)
        else:
            bits = (17, 17, 17, 21, 21, 10) if fluid == "Water" else (16, 16, 16, 16, 16, 31)
            for dx, dy in ((0, 1), (1, 0), (0, 0)):
                for j, line in enumerate(bits):
                    for i in range(5):
                        if line & (16 >> i):
                            px.put(img, FRAME if dx or dy else PEARL, 0 if dx or dy else 4, i + 2 + dx, j + 2 + dy)
    else:
        for i in range(3):
            px.rect(img, TEAL, 3 - i, 5 - i, 4 - i, 6 - i, 4 - i)
        px.rect(img, DEEP_TEAL, 2, 5, 7, 7, 7)
    for x in (1, w - 2):
        for y in (1, h - 2):
            px.put(img, AMBER, 3, x, y)
    return img


@b.painter
def tank_cap(face, w, h, seed, large):
    """Emboss the vessel rating on the filler plug."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, DEEP_TEAL, 0, 0, w - 1, h - 1, 3, 2, 1, 2)
    six = (7, 4, 7, 5, 7)
    digits = ((7, 1, 7, 4, 7), (7, 4, 7, 1, 7), six) if large else ((2, 6, 2, 2, 7), six)
    for x, glyph in zip((1, 5, 9) if large else (2, 6), digits):
        for j, line in enumerate(glyph):
            for i in range(3):
                if line & (4 >> i):
                    px.put(img, AMBER if large else PEARL, 3, x + i, j + 2)
    return img


def tank_model(large):
    """Four readable gauges recessed between steel tie rods and raised carrying hoops."""
    r = 13 if large else 10
    dark, end, teal = b.metal(FRAME, 1), b.enamel(), b.metal(DEEP_TEAL)
    trim = b.metal(VIOLET if large else DEEP_TEAL)
    w = 18 if large else 14
    skirt = 2 * r + 4
    parts = [
        *rounded("Foot", 0, 0, skirt - 2, skirt - 2, 0, 3, dark, (5, 3, 2, 1)),
        *rounded("Rim", 0, 0, skirt, skirt, 3, 5, end, (6, 4, 3, 2, 1)),
        *rounded("Seal", 0, 0, skirt - 2, skirt - 2, 5, 6, trim, (5, 3, 1)),
        *rounded("Barrel", 0, 0, 2 * r, 2 * r, 6, 24, teal, (5, 3, 2, 1)),
        *rounded("Collar", 0, 0, skirt - 2, skirt - 2, 24, 25, trim, (5, 3, 1)),
        *rounded("Lid", 0, 0, skirt, skirt, 25, 27, end, (6, 4, 3, 2, 1)),
        *rounded("Neck", 0, 0, 14, 14, 27, 29, teal, (3, 1)),
        *rounded("Cap", 0, 0, 12, 12, 29, 30, b.amber_cap(), (2, 1)),
        Box("Rating", (0, 31, 0), size=(13 if large else 11, 2, 10), paint={**dark, "top": tank_cap(large)}),
    ]
    sole(parts, liquid=True)
    glass = {**dark, "front": sight()}
    port = {**dark, "front": lens()}
    for tag, angle in b.SIDE_TAGS:
        panel = [
            Box("Sight" + tag, (0, 15, r + .5), size=(w, 18, 1), paint=glass),
            lamp("Float" + tag, (-7 if large else -5.5, 7.5, r + 1.5), (2, 1, 1), AMBER),
        ]
        if not large:
            panel.extend([
                Box("Gland" + tag, (0, 16, 12), size=(9, 9, 2), paint=dark),
                Box("Ferrule" + tag, (0, 16, 13.5), size=(10, 10, 1), paint=trim),
            ])
        panel.extend([
            Box("Seat" + tag, (0, 16, 14.5), size=(10, 10, 1), paint=end),
            Box("Lens" + tag, (0, 16, 15.5), size=(10, 10, 1), paint=port),
        ])
        parts.append(Node("Face" + tag, rot=quat("y", angle), children=panel))
    post = r - 1
    for sx, sz in b.CORNERS:
        x, z = sx * post, sz * post
        parts.append(Box("Rod", (x, 15, z), size=(4.2, 15, 4.2), paint=end))
        for y in (6, 24):
            parts.append(Box("Nut", (x, y, z), size=(5, 3, 5), paint=b.amber_cap()))
        if large:
            for y in (11, 19):
                parts.append(Box("Coupling", (x, y, z), size=(5, 2, 5), paint=trim))
    for sign in (-1, 1):
        x = sign * (r - 1)
        for z in (-5, 5):
            parts.append(Box("GripPost", (x, 28.5, z), size=(3, 3, 3), paint=teal))
            parts.append(Box("Grip", (x, 31, z), size=(3, 2, 3), paint=dark))
        parts.append(Box("Wrap", (x, 31, 0), size=(4, 2, 7), paint=b.amber_cap()))
    return identify(Model(parts))


def float_motion(level):
    # The scale is fixed. A rack on each face carries a gently bobbing index.
    height = level * 2 - .5
    moves = {"Float" + tag: [(t, (0, height + dh, 0)) for t, dh in
                            ((0, 0), (12, .22), (24, .28), (36, 0), (48, -.22), (60, -.28))]
             for tag, _ in b.SIDE_TAGS}
    return anim.machine({}, frames=72, moves=moves)


def build_tank(large):
    name = TANK + ("_Large" if large else "")
    model = tank_model(large)
    save_model(name, model)
    states = {}
    for level in range(1, 9):
        moving = clip(name + "_Index" + str(level), model, float_motion(level), (0, 24, 60))
        for fluid in FLUIDS:
            state = fluid + str(level)
            panels = {("SightS", "front"): sight(fluid, level), ("LensS", "front"): lens(fluid, level)}
            entry = paint_state(name + "_" + state, model, panels)
            entry.update(moving)
            if fluid == "Lava":
                entry["Light"] = {"Color": "#641"}
            states[state] = entry
    r = 13 if large else 10
    # Follow the octagonal foot, the two extended flanges and the open grips.
    boxes = [((-x, 0, -z), (x, 3, z)) for x, z in
             ((r + 1, r - 4), (r, r - 2), (r - 1, r - 1), (r - 2, r), (r - 3, r + 1))]
    boxes += [((-r - 1, 3, -r - 1), (r + 1, 27, r + 1)),
              ((-7, 27, -7), (7, 29, 7)), ((-6, 29, -6), (6, 30, 6))]
    half = 6.5 if large else 5.5
    boxes.append(((-half, 30, -5), (half, 32, 5)))
    for a, c in ((-16, -r - 1), (r + 1, 16)):
        boxes += [((a, 11, -5), (c, 21, 5)), ((-5, 11, a), (5, 21, c))]
    # The float rides the exposed strip just to the left of each socket.
    x, z = -7 if large else -5.5, r + 1.5
    dx, dz = 1, .5
    for _ in b.SIDE_TAGS:
        boxes.append(((x - dx, 7, z - dz), (x + dx, 24, z + dz)))
        x, z, dx, dz = z, -x, dz, dx
    for y in (3, 25):
        boxes += [((-r - 2, y, 4 - r), (r + 2, y + 2, r - 4)),
                  ((2 - r, y, -r - 2), (r - 2, y + 2, r + 2))]
    for x in (1 - r, r - 1):
        for z in (-5, 5):
            boxes.append(((x - 1.5, 27, z - 1.5), (x + 1.5, 30, z + 1.5)))
        boxes.append(((x - 2, 30, -6.5), (x + 2, 32, 6.5)))
    publish(name, model, states, boxes, "PortableTank", {"Capacity": 256000 if large else 16000}, "portableTank")


@b.painter
def felt(face, w, h, seed):
    """Two banks of nine padded recesses with pale inventory dividers."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, DEEP_TEAL, 0, 0, w - 1, h - 1, 4, 3, 1, 2)
    for row in (1, 7):
        for i in range(9):
            x = 2 + 2 * i
            px.rect(img, VIOLET, 0, x, row, x, row + 3)
            px.put(img, VIOLET, 2, x, row)
            px.put(img, FRAME, 3, x - 1, row + 1)
            px.put(img, PEARL if i in (0, 8) else FRAME, 2, x, row + 4)
    return img


@b.painter
def crest(face, w, h, seed):
    """Recessed parcel seal with a chevron split over the two halves of the box."""
    img = px.fill(w, h, DEEP_TEAL, 0)
    px.inset(img, FRAME, 0, 0, w - 1, h - 1)
    x, y = px.grid(w, h)
    dx, dy = abs(x - (w - 1) / 2), y - (h - 1) / 2
    img[(abs(dy) + dx * .55 <= 3.7) & (dx < 5), :3] = DEEP_TEAL(2)
    img[(abs(abs(dy) + dx * .55 - 3.1) < .65) & (dx < 5), :3] = PEARL(3)
    img[(abs(dy - dx * .55 + 1) < .65) & (dx < 5), :3] = AMBER(3)
    img[(dx < 1) & (dy > 0) & (dy < 3), :3] = PEARL(2)
    return img


def case_model():
    """Hinge pins, folding bail and independent toggle latches, all within one block."""
    dark, white, teal = b.metal(FRAME, 1), b.enamel(), b.metal(DEEP_TEAL)
    gold, lining = b.metal(AMBER), b.metal(VIOLET)
    lip = sh.rounded(28, 18, (4, 2, 1))
    lip[3:-3, 3:-3] = False
    parts = [
        *rounded("Boot", 0, 0, 26, 16, 0, 2, dark),
        *rounded("Band", 0, 0, 28, 18, 2, 4, white, (4, 2, 1)),
        *rounded("Tray", 0, 0, 26, 16, 4, 10, teal, (3, 1)),
        *sh.slab("Rim", lip, 10, 13, dark),
        Box("Lifter", (0, 8.6, 0), size=(19, 3, 10), paint=teal),
        Box("Insert", (0, 11, 0), size=(21, 2, 11.8), paint={**lining, "top": felt()}),
        Box("Axle", (0, 13, -9), size=(25, 2, 2), paint=dark),
    ]
    sole(parts)
    # The fixed sling takes the load from pipes. Its bridge clears the arc of the lid
    # and its centre socket stays at the top of the cell even with the handle folded.
    transfer = socket()
    parts.extend([
        Box("Bridge", (0, 30.5, 1), size=(28, 1, 4), paint=dark),
        Box("TopPort", (0, 31.5, 0), size=(10, 1, 10), paint={**teal, "top": transfer}),
        Box("Badge", (0, 7, 11), size=(10, 6, 6), paint=dark),
        Box("Catch", (0, 7, 14.5), size=(8, 4, 1), paint=white),
        lamp("Ready", (0, 7, 15.5), (4, 2, 1), EMERALD),
        Box("FrontSeat", (0, 10.5, 12.5), size=(9, 1, 5), paint=teal),
        Box("FrontGland", (0, 16, 12), size=(9, 10, 4), paint=teal),
        Box("FrontPort", (0, 16, 15), size=(10, 10, 2), paint={**white, "front": transfer}),
        Box("BackSeat", (0, 7, -11.5), size=(10, 6, 7), paint=dark),
        Box("BackGland", (0, 10.5, -14), size=(9, 1, 3), paint=teal),
        Box("BackPort", (0, 16, -15.5), size=(10, 10, 1), paint={**white, "back": transfer}),
    ])
    lid = Node("Lid", (0, 13, -9), children=[
        *rounded("Gasket", 0, 9, 28, 18, 0, 1, teal, (4, 2, 1)),
        *rounded("Shell", 0, 9, 27, 17, 1, 4, white, (3, 1)),
        Box("Medallion", (0, -.5, 9), size=(18, 1, 10),
            paint={**dark, "bottom": crest()}),
    ])
    handle = Node("Bail", (0, 5.25, 9), children=[
        Box("Handle", (0, 5, 0), size=(7, 2, 2), paint=gold),
        Box("Grip", (0, 5, 0), size=(6, 2.2, 2.2), paint=dark),
    ])
    for i, sign in enumerate((-1, 1)):
        parts.extend([
            Box("Spine", (sign * 11, 7, 0), size=(5, 7, 13), paint=white),
            Box("Skid", (sign * 14.5, 7.5, 0), size=(2, 5, 9), paint=teal),
            Box("Yoke", (sign * 15, 10.5, 0), size=(2, 1, 8), paint=gold),
            Box("SidePort", (sign * 15, 16, 0), size=(2, 10, 10),
                paint={**white, "right" if sign > 0 else "left": transfer}),
            Box("Stay", (sign * 15, 25.5, 1), size=(2, 9, 4), paint=teal),
            Box("Elbow", (sign * 15, 31, 1), size=(2, 2, 5), paint=gold),
            Box("Shoulder", (sign * 9.5, 31.5, 1), size=(9, 1, 4), paint=white),
            Box("Hinge", (sign * 8, 13, -9), size=(5, 3, 3), paint=gold),
            Box("Anchor", (sign * 9, 8.35, 8.5), size=(5.8, 5, 2), paint=dark),
            Box("Pin", (sign * 9, 10, 10), size=(5, 2, 2), paint=gold),
            Node(f"Latch{i}", (sign * 9, 10, 10), children=[
                Box("Tongue", (0, 3, 0), size=(4, 4, 2), paint=b.amber_cap()),
                Box("Release", (0, 3, 1.5), size=(2, 2, 1), paint=dark),
            ]),
        ])
        lid.children.extend([
            Box("Strap", (sign * 9, 3, 9), size=(4, 3, 17.2), paint=teal),
            Box("Socket", (sign * 9, 2.65, 17.5), size=(5.2, 3, 1), paint=dark),
            Box("Boss", (sign * 6, 5, 9), size=(2, 2, 4), paint=teal),
        ])
        handle.add(Box("Bow", (sign * 4.5, 2.5, 0), size=(2, 6, 2), paint=gold))
    lid.add(handle)
    parts.append(lid)
    return identify(Model(parts))


def case_motion(state):
    """Lift the insert after the lid clears it. Close the catches after it seats."""
    if state == "Opening":
        frames = 24
        bail = [(0, 0), (2, 14), (4, 58), (7, 90)]
        latch = [(0, 0), (2, 46), (4, 98), (6, 104)]
        lid = [(0, 0), (6, 0), (9, -11), (13, -47), (17, -78), (20, -87.5), (23, -86)]
        tray = [(0, 0), (11, 0), (15, .65), (20, 2.6), (23, 2.5)]
    elif state == "Closing":
        frames = 20
        bail = [(0, 90), (12, 90), (15, 65), (17, 16), (19, 0)]
        latch = [(0, 104), (14, 104), (17, 40), (19, 0)]
        lid = [(0, -86), (2, -87), (6, -68), (10, -22), (13, -3), (15, 0)]
        tray = [(0, 2.5), (3, 1.7), (6, .3), (8, 0)]
    else:
        frames = 1
        bail, latch, lid, tray = [(0, 90)], [(0, 104)], [(0, -86)], [(0, 2.5)]
    motion = anim.machine({}, frames=frames, moves={part: [(t, (0, y, 0)) for t, y in tray]
                                                   for part in ("Insert", "Lifter")})
    motion["holdLastKeyframe"] = True
    for tag, angles in (("Lid", lid), ("Bail", bail), ("Latch0", latch), ("Latch1", latch)):
        b.turn_joint(motion, tag, [(t, quat("x", angle)) for t, angle in angles])
    return motion


def build_case():
    model = case_model()
    save_model(CASE, model)
    body = [((-13, 0, -8), (13, 13, 8)), ((-14, 2, -6), (14, 13, 6)),
            ((-11, 2, -9), (11, 4, 9)), ((-11, 10, -9), (11, 13, 9)),
            ((-12.5, 12, -10.5), (12.5, 14.5, -7.5)),
            ((-5, 4, 8), (5, 11, 15)), ((-2, 6, 15), (2, 8, 16)), ((-5, 11, 10), (5, 21, 16)),
            ((-5, 4, -15), (5, 11, -8)), ((-5, 11, -16), (5, 21, -15)),
            ((-16, 30, -1), (16, 32, 3)), ((-5, 31, -5), (5, 32, 5))]
    for left, right in ((-16, -14), (14, 16)):
        body += [((left, 5, -5), (right, 21, 5)), ((left, 21, -1), (right, 30, 3))]
    closed = [*body, ((-13.5, 13, -7.5), (13.5, 17, 7.5)), ((-11.5, 13, -9), (11.5, 17, 9)),
              ((-5.5, 22, -1), (5.5, 24.5, 1))]
    opened = [*body, ((-11, 13, -6), (11, 14.5, 6)), ((-11.5, 13, -13.5), (11.5, 31, -7.75)),
              ((-13.5, 14.5, -13), (13.5, 29.75, -7.75)), ((-9, 17, -8.5), (9, 27, -7)),
              ((-7, 20, -14.5), (7, 24.5, -13)), ((-5.5, 22, -14.5), (5.5, 28.5, -13))]
    for x in (-5, 5):
        closed.append(((x - 1.5, 17, -1.5), (x + 1.5, 22, 1.5)))
    for x in (-9, 9):
        closed.append(((x - 2.5, 6, 8), (x + 2.5, 15, 12)))
        opened.append(((x - 2.5, 6, 8), (x + 2.5, 11, 15)))
    open_key = "Circuitry_Carry_Case_Open"
    write_json(HITBOXES / f"{open_key}.json", hitbox_json(opened))
    states = {}
    for state in ("Opening", "Open", "Closing"):
        motion = case_motion(state)
        last = motion["duration"] - 1
        states[state] = clip(CASE + "_" + state, model, motion, sorted({0, last // 3, last // 2, last}))
        if state == "Open":
            check_ports(open_key, snapshot(model, motion, last), opened)
            states[state].update(HitboxType=open_key, InteractionHitboxType=open_key)
    publish(CASE, model, states, closed, "CarryCase", {}, "carryCase")


@b.spatial
def dial(face, w, h, where, seed, cy):
    """A calibrated arc across all the stepped plates of the gauge."""
    x, y = where[..., 0], where[..., 1] - cy
    angle = np.degrees(np.arctan2(x, y))
    r = np.hypot(x, y)
    img = px.image(FRAME, np.where(r > 7.3, 2, 0))
    arc = (r > 5.6) & (r < 7.6) & (abs(angle) < 126)
    img[arc, :3] = EMERALD(2)
    img[arc & (angle < -79), :3] = PEARL(2)
    img[arc & (angle > 76), :3] = AMBER(2)
    img[arc & (r > 6) & (abs((angle + 15) % 30 - 15) < 5), :3] = PEARL(4)
    img[(abs(x) < 1.8) & (y < -5) & (y > -7.5), :3] = DEEP_TEAL(3)
    return img


@b.painter
def meter(face, w, h, seed, rows=0, surplus=False):
    """A four-step meter with a second column of square pilot lamps."""
    img = px.fill(w, h, FRAME, 1)
    px.inset(img, FRAME, 0, 0, w - 1, h - 1)
    for i in range(4):
        y = h - 4 - 3 * i
        bright = i < rows
        tint = (AMBER if surplus else EMERALD) if bright else DEEP_TEAL
        px.rect(img, tint, 1 if bright else 0, 2, y, w - 5, y + 1)
        px.rect(img, tint, 3 if bright else 1, 2, y, w - 5, y)
        px.put(img, PEARL if bright else FRAME, 3, w - 3, y)
    return img


@b.painter
def padlock(face, w, h, seed, locked=False):
    finish = AMBER if locked else PEARL
    img = px.fill(w, h, finish, 2)
    px.border(img, finish, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    px.rect(img, FRAME, 0, 1, 1, 3, 2)
    px.put(img, FRAME, 0, 2, 3)
    return img


@b.painter
def hatch(face, w, h, seed, large):
    """Stepped loading arrows on the inset hopper door."""
    img = px.fill(w, h, FRAME, 0)
    px.inset(img, DEEP_TEAL, 0, 0, w - 1, h - 1)
    for x in range(2, w - 2):
        y = 4 - int(abs(x - (w - 1) / 2) // 2)
        px.put(img, AMBER if large else PEARL, 3, x, y)
        px.put(img, DEEP_TEAL, 3, x, y + 2)
    return img


def store_model(large):
    """A central stock dial, lock bolt, three illuminated meters and a recessed loading well."""
    r, height = (12, 25) if large else (10, 24)
    w, d = 2 * r + 4, 2 * r
    cy = 16
    white, dark = b.enamel(), b.metal(FRAME, 1)
    teal, trim = b.metal(DEEP_TEAL), b.metal(VIOLET if large else DEEP_TEAL)
    shell = b.metal(PEARL if large else DEEP_TEAL, 2)
    gold = b.metal(AMBER)
    deck = (4, 2, 1)
    parts = [
        *rounded("Foot", 0, 0, w, d, 0, 3, dark, deck),
        *rounded("Bumper", 0, 0, w + 4, d + 4, 3, 5, white, deck),
        *rounded("Casing", 0, 0, w, d, 5, height, shell, deck),
        *rounded("Seal", 0, 0, w + 2, d + 2, height, height + 1, trim, deck),
        *rounded("Cornice", 0, 0, w + 4, d + 4, height + 1, height + 3, white, deck),
        *rounded("Shoulder", 0, 0, w - 2, d - 2, height + 3, height + 5, teal, deck),
        Box("Gate", (0, (height + 37) / 2, 0), size=(14, 27 - height, 10), paint={**dark, "top": hatch(large)}),
        Box("Spout", (0, 2.5, r + 1.5), size=(12, 4, 2), paint=dark),
    ]
    sole(parts)
    for x, z in b.CORNERS:
        at_x, at_z = (r + .5) * x, (r - 1.5) * z
        parts.append(Box("Tie", (at_x, (height + 5) / 2, at_z), size=(4, height - 6, 4), paint=dark))
        for y in (6.5, height - 1.5):
            parts.append(Box("Clasp", (at_x, y, at_z), size=(5, 3, 5), paint=b.amber_cap()))
        if large:
            parts.append(Box("Buffer", (at_x, cy, at_z), size=(5, 6, 5), paint=trim))
    for sign in (-1, 1):
        for i in range(2 if large else 1):
            parts.append(Box("Runner", (sign * (8.5 + i * 2), height + 6, 0), size=(2, 2, d - 8),
                             paint=gold if i == 0 else dark))
        parts.append(Box("Roller", (0, height + 5.5, sign * 6), size=(12, 1, 2), paint=dark))
    # A bright tick travels on the outer rails of the rear and side gauges.
    lights = meter()
    for tag, angle in b.SIDE_TAGS:
        if tag == "S":
            continue
        z = r if tag == "N" else r + 2
        parts.append(Node("Panel" + tag, rot=quat("y", angle), children=[
            Box("PanelFrame" + tag, (0, cy, (z + 15) / 2), size=(13, 16, 15 - z), paint=trim),
            Box("Meter" + tag, (0, cy, 15.5), size=(10, 15, 1),
                paint={**dark, "front": lights}, shading="fullbright"),
            lamp("Indicator" + tag, (-5.5, cy - 6, 15.5), (1, 2, 1), VIOLET),
        ]))
    # The fixed socket is the hub of the front dial. Its moving amber index rides
    # outside the hub where it can still be read with an item pipe attached.
    parts.append(Node("Instrument", (0, cy, r), rot=quat("x", 90), children=[
        *sh.slab("Bezel", sh.disc(16), 0, 13 - r, gold if large else white),
        *sh.slab("Face", sh.disc(16), 13 - r, 14 - r, {**dark, "top": dial(cy)}, shading="fullbright"),
    ]))
    parts += [
        Node("Needle", (0, cy, 14.5), children=[
            Node("Stop", rot=quat("z", 115), children=[lamp("Pointer", (0, 6.9, 0), (1, 2, 1), AMBER)]),
        ]),
        Box("Hub", (0, cy, 14.5), size=(8, 8, 1), paint=dark),
        Box("FrontPort", (0, cy, 15.5), size=(10, 10, 1), paint={**teal, "front": socket()}),
        Box("BoltSeat", (10.75, cy, r + .5), size=(5, 12, 2), paint=dark),
        Box("Bolt", (10.75, cy - 2, r + 2.5), size=(5, 5, 2), paint={**dark, "front": padlock()}),
        Node("Shackle", (10.75, cy, r + 2), children=[
            Box("Pivot", (-1.5, 1, 0), size=(1, 6, 1), paint=gold),
            Box("Crown", (0, 4.5, 0), size=(4, 1, 1), paint=gold),
            Box("Catch", (1.5, 3, 0), size=(1, 2, 1), paint=gold),
        ]),
    ]
    for i in range(3):
        parts.append(Box(f"Relay{i}", ((i - 1) * 3, 2.5, r + 3), size=(2, 1, 1),
                         paint={**dark, "front": jewel(DEEP_TEAL)}, shading="fullbright"))
    parts.append(Node("Overflow", (0, 6.25, r + 4)))
    return identify(Model(parts))


def store_motion(locked, mode):
    """Damp the dial near its indicated value. A faster chase marks queued overflow."""
    angle, level = {"": (0, 0), "Low": (-47, 2), "Half": (-115, 6),
                    "Full": (-226, 11), "Overflow": (-230, 11)}[mode]
    overflow = mode == "Overflow"
    steps = 36 if overflow else 84
    lamps = 3 if level >= 10 else 2 if level >= 6 else 1 if level else 0
    shown = {}
    for i in range(3):
        if overflow:
            shown[f"Relay{i}"] = [(0, i == 0), (12, i == 1), (24, i == 2)]
        else:
            shown[f"Relay{i}"] = [(0, i < lamps)]
    moves = {"Shackle": [(0, (0, -1.9 if locked else 0, 0))]}
    for tag in "ENW":
        moves["Indicator" + tag] = [(0, (0, level, 0)), (steps // 2, (0, level + .32, 0))]
    motion = anim.machine(shown, frames=steps, moves=moves)
    swing = 3.5 if overflow else 1.4
    b.turn_joint(motion, "Needle", [(i * steps // 4, quat("z", angle + delta))
                                    for i, delta in enumerate((0, swing, 0, -swing))])
    return motion


def build_store(large):
    name = STORE + ("_Large" if large else "")
    model = store_model(large)
    save_model(name, model)
    states = {}
    for locked in (False, True):
        for mode, bars in (("", 0), ("Low", 1), ("Half", 2), ("Full", 4), ("Overflow", 4)):
            state = ("Locked" if locked else "") + mode
            if not state:
                continue
            label = name + "_" + state
            panels = {("MeterE", "front"): meter(bars, mode == "Overflow"), ("Bolt", "front"): padlock(locked)}
            for i in range(3):
                panels[f"Relay{i}", "front"] = jewel(AMBER if mode == "Overflow" else EMERALD)
            entry = paint_state(label, model, panels)
            entry.update(clip(label, model, store_motion(locked, mode), (0, 9, 18, 27)))
            if mode == "Overflow":
                entry["Light"] = {"Color": "#541"}
                entry["Particles"] = [{"SystemId": "Circuitry_Storage_Overflow", "TargetNodeName": "Overflow"}]
            states[state] = entry
    r, height = (12, 25) if large else (10, 24)
    cy = 16
    boxes = [((-r - 2, 0, -r), (r + 2, height + 3, r)),
             ((-r - 3, 3, -r - .5), (r + 3, height + 3, r + .5)),
             ((-6.5, cy - 8, -15), (6.5, cy + 8, -r)), ((-5, cy - 7.5, -16), (6, cy + 7.5, -15)),
             ((-8, cy - 6, r), (8, cy + 6, 15)), ((-6, cy - 8, r), (6, cy + 8, 15)),
             ((-5, cy - 5, 15), (5, cy + 5, 16)),
             ((-6, .5, r), (6, 4.5, r + 3.5)),
             ((8.25, cy - 6, r), (13.25, cy + 6, r + 1.5)),
             ((8.25, cy - 4.5, r + 1.5), (13.25, cy + 5, r + 3.5)),
             ((-r - 1, height + 3, -r + 1), (r + 1, height + 5, r - 1)),
             ((-7, height + 5, -5), (7, 32, 5)), ((-6, height + 5, -7), (6, height + 6, 7))]
    for bottom, top in ((3, 5), (height, height + 3)):
        boxes += [((-r - 4, bottom, 2 - r), (r + 4, top, r - 2)),
                  ((-r - 1, bottom, -r - 2), (r + 1, top, r + 2))]
    for side in (-1, 1):
        start, end = sorted((side * (r + 2), side * 15))
        boxes.append(((start, cy - 8, -6.5), (end, cy + 8, 6.5)))
        start, end = sorted((side * 15, side * 16))
        boxes.append(((start, cy - 7.5, -5.5 + side * .5), (end, cy + 7.5, 5.5 + side * .5)))
        start, end = sorted((side * 7.5, side * (r - .5)))
        boxes.append(((start, height + 5, 4 - r), (end, height + 7, r - 4)))
    publish(name, model, states, boxes, "BulkStore", {"Capacity": 65536 if large else 8192}, "bulkStore")


def overflow_effect():
    """A short downward chevron at the outlet while surplus waits for room below."""
    name = "Circuitry_Storage_Overflow"
    folder = ROOT / "Server/Particles/Infinite/Circuitry"
    texture_path = f"Particles/Textures/Infinite/{name}.png"
    image = np.zeros((32, 32, 4))
    x, y = px.grid(32, 32)
    edge = abs(x - 15.5)
    row = y + edge // 2
    image[(edge < 13) & (row >= 14) & (row < 22)] = [*AMBER(0), 1]
    image[(edge < 11) & (row >= 15) & (row < 20)] = [*AMBER(3), 1]
    image[(edge < 9) & (row >= 15) & (row < 17)] = [*PEARL(4), 1]
    save_png(image, COMMON / texture_path)
    write_json(folder / f"Spawners/{name}.particlespawner", {
        "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard", "LinearFiltering": False,
        "LightInfluence": 0, "ParticleRotateWithSpawner": False, "MaxConcurrentParticles": 2,
        "SpawnRate": {"Min": 3, "Max": 3}, "TotalParticles": {"Min": -1, "Max": -1},
        "ParticleLifeSpan": {"Min": .36, "Max": .36},
        "InitialVelocity": {"Speed": {"Min": .5, "Max": .5}, "Pitch": {"Min": -90, "Max": -90},
                            "Yaw": {"Min": 0, "Max": 0}},
        "Particle": {
            "Texture": texture_path, "FrameSize": {"Width": 32, "Height": 32}, "ScaleRatioConstraint": "OneToOne",
            "InitialAnimationFrame": {"Scale": {"X": {"Min": .21, "Max": .21}}, "Opacity": 1},
            "Animation": {"0": {"Opacity": 0}, "15": {"Opacity": 1}, "65": {"Opacity": 1},
                          "100": {"Opacity": 0}},
        },
    })
    write_json(folder / f"{name}.particlesystem",
               {"Spawners": [{"SpawnerId": name, "FixedRotation": True}], "CullDistance": 24, "BoundingRadius": 1})


def build_industrial_storage():
    previous = b._made[0]
    try:
        overflow_effect()
        for i, (builder, args) in enumerate(((build_tank, (False,)), (build_tank, (True,)), (build_case, ()),
                                            (build_store, (False,)), (build_store, (True,)))):
            b._made[0] = SEED + i
            builder(*args)
    finally:
        b._made[0] = previous


if __name__ == "__main__":
    build_industrial_storage()
