"""Machine core progression, side upgrades, precision parts and field markers."""

import json
from copy import deepcopy

import numpy as np

import build as b
import industry_parts as parts
import machine_modules as mounts
import power
import storage
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, qmatrix, qmul, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, METALS, PEARL, TEAL, VIOLET

COPPER, COBALT, GOLD = (METALS[k] for k in ("Copper", "Cobalt", "Gold"))
SILVER, PRISM = METALS["Silver"], METALS["Prisma"]
RAMPS = px.CIRCUITRY + (TEAL, COPPER, COBALT, GOLD, SILVER, PRISM)
COMMON = b.CIRCUITRY / "Common"
FRAME_PART = "Circuitry_Machine_Frame"


def block(name, pos, size, ramp, tone=None, **faces):
    return Box(name, pos, size=size, paint={**b.metal(ramp, tone), **faces})


def disk(name, diameter, low, high, ramp, tone=None, **faces):
    # Keep the laminated cores light enough for an entire wall of frame sites.
    cuts = (4, 2, 1, 1) if diameter > 20 else (3, 1, 1) if diameter > 12 else (1,)
    return sh.slab(name, sh.rounded(diameter, diameter, cuts), low, high, {**b.metal(ramp, tone), **faces})


def lit(name, pos, size, ramp, tone, active=True):
    return Box(name, pos, size=size, paint=b.metal(ramp, tone),
               shading="fullbright" if active else "standard")


@b.painter
def meter(face, w, h, seed, tier, colour):
    """The seven slots are visible from any side of an unfinished machine."""
    img = px.fill(w, h, FRAME, 0)
    px.inset(img, FRAME, 0, 0, w - 1, h - 1)
    for i in range(7):
        x = 1 + 3 * i
        ramp = colour if i < tier else FRAME
        px.rect(img, ramp, ramp.top - 1 if i < tier else 1, x, 1, x + 1, 2)
        px.put(img, ramp, ramp.top if i < tier else 2, x, 1)
    return img


@b.painter
def rails(face, w, h, seed):
    img = px.fill(w, h, PEARL, 2)
    px.border(img, PEARL, 0, 0, w - 1, h - 1, 4, 4, 0, 1)
    for x in (2, w - 4):
        px.rect(img, FRAME, 1, x, 1, x + 1, 1)
    return img


@b.painter
def weave(face, w, h, seed):
    x, y = px.grid(w, h)
    diagonal = (x + y) % 4
    tone = np.where(diagonal == 1, 3, np.where(diagonal == 0, 2, 1))
    tone[(x // 2 + y // 2) % 2 == 0] -= 1
    tone[0, :] = 3
    tone[-1, :] = 0
    return px.image(FRAME, tone)


@b.painter
def port(face, w, h, seed, ramp):
    """A recessed socket with a bright edge and a dark, keyed recess."""
    img = px.fill(w, h, ramp, ramp.key)
    px.raised(img, ramp, 0, 0, w - 1, h - 1)
    px.rect(img, FRAME, 0, 1, 1, w - 2, h - 2)
    px.rect(img, ramp, ramp.top, 2, 2, w - 3, h - 3)
    return img


def chassis(tier, trim, lights):
    """The same mounting dimensions as a frame, with an open inspection bay."""
    base = sh.slab("Foot", sh.rounded(32, 32, (4, 2, 1, 1)), 0, 3, b.metal(FRAME))
    base += sh.slab("Inset", sh.rounded(30, 30), 3, 5, b.metal(DEEP_TEAL))
    base += sh.slab("Header", sh.square_ring(30, 20, (2, 1)), 26, 29, b.metal(PEARL))
    for i, (sx, sz) in enumerate(b.CORNERS):
        x, z = 12.5 * sx, 12.5 * sz
        base += [
            block(f"Shoe{i}", (x, 6.5, z), (5, 3, 5), trim),
            block(f"Post{i}", (x, 16, z), (3, 16, 3), FRAME, 1),
            block(f"Shoulder{i}", (x, 25, z), (5, 2, 5), DEEP_TEAL),
            Box(f"Latch{i}", (x, 30.5, z), size=(5, 3, 5), paint=b.amber_cap()),
        ]
        if tier >= 3:
            base.append(block(f"Keeper{i}", (x, 13, z), (5, 4, 5), trim))
        if tier >= 5:
            base.append(block(f"Band{i}", (x, 20.5, z), (5, 3, 5), PEARL))
    gauge = meter(tier, lights)
    for i in range(4):
        base.append(Node(f"Side{i}", rot=quat("y", 90 * i), children=[
            block("TopRail", (0, 30, 12.5), (20, 2, 3), PEARL, top=rails()),
            block("Indicator", (0, 28, 15.5), (22, 4, 1), FRAME, front=gauge),
            block("Threshold", (0, 4, 15.5), (16, 2, 1), trim),
        ]))
    return base


@b.painter
def wound(face, w, h, seed):
    x, y = px.grid(w, h)
    level = np.where(y % 2 == 0, 3, 1)
    level[:, 0] += 1
    level[:, -1] -= 1
    return px.image(COPPER, level)


def copper():
    """Two exposed windings around one magnetic spindle."""
    out = []
    for j, y in enumerate((5, 15)):
        out += disk(f"Former{j}", 20, y, y + 2, FRAME, 3)
        out += sh.slab(f"Coil{j}", sh.rounded(22, 22, (5, 3, 2, 1, 1)), y + 2, y + 8,
                       {**b.metal(COPPER), "*": wound()})
        out += disk(f"Guard{j}", 20, y + 8, y + 10, COPPER, 1)
    out += disk("Cap", 18, 25, 28, FRAME)
    out += disk("Ring", 14, 28, 30, COPPER, 3)
    out += [block("Seal", (0, 30.5, 0), (8, 1, 8), DEEP_TEAL),
            lit("Contact", (0, 31.5, 0), (4, 1, 4), EMERALD, 2)]
    return out


@b.painter
def actuator(face, w, h, seed):
    img = px.fill(w, h, SILVER, 2)
    img[:, 1, :3] = SILVER(4)
    img[:, -1, :3] = SILVER(0)
    img[0, :, :3] = FRAME(2)
    img[-1, :, :3] = FRAME(1)
    return img


def steel():
    """Four independent polished rams with a common pressure plate."""
    out = [block("Manifold", (0, 6, 0), (20, 2, 20), FRAME, 3)]
    for i, (sx, sz) in enumerate(b.CORNERS):
        x, z = 5.5 * sx, 5.5 * sz
        out += [
            block(f"Cylinder{i}", (x, 10, z), (9, 6, 9), SILVER, 1),
            block(f"Clamp{i}", (x, 14, z), (8, 2, 8), FRAME),
            lit(f"Seal{i}", (x, 15.5, z), (7, 1, 7), TEAL, 2),
            Box(f"Ram{i}", (x, 19, z), size=(5, 6, 5), paint=actuator()),
            block(f"Head{i}", (x, 23.5, z), (9, 3, 9), SILVER),
            block(f"Nut{i}", (x, 29, z), (7, 4, 7), PEARL, top=port(DEEP_TEAL)),
        ]
    out += [block("Crosshead", (0, 26, 0), (20, 2, 20), FRAME),
            block("Spine", (0, 29, 0), (4, 4, 16), SILVER),
            lit("Line", (0, 31.5, 0), (2, 1, 12), EMERALD, 2)]
    return out


@b.painter
def traces(face, w, h, seed):
    img = px.fill(w, h, DEEP_TEAL, 1)
    px.raised(img, DEEP_TEAL, 0, 0, w - 1, h - 1)
    for i in range(2, w - 1, 3):
        for a in range(4):
            view = np.rot90(img, a)
            px.rect(view, GOLD, 2, i, 1, i, 2 + (i // 3) % 2)
            px.put(view, GOLD, 4, i, 1)
    return img


def silicon():
    """Porcelain wafer stack with etched contacts and a square emerald die."""
    out = [block("Board", (0, 6, 0), (20, 2, 20), DEEP_TEAL)]
    for j in range(4):
        y = 7 + j * 4
        out += [
            block(f"Chip{j}", (0, y + 1, 0), (16, 2, 16), TEAL, 1),
            block(f"Wafer{j}", (0, y + 3, 0), (20, 2, 20), PEARL, 3, top=traces()),
        ]
    out += [block("Bus", (0, 24.5, 0), (16, 3, 16), FRAME),
            block("Contacts", (0, 28, 0), (18, 4, 18), DEEP_TEAL, top=traces()),
            block("Socket", (0, 30.5, 0), (10, 1, 10), FRAME),
            lit("Die", (0, 31.5, 0), (8, 1, 8), EMERALD, 2)]
    return out


def cobalt():
    """Nested field rings bracket a blue-white induction arc."""
    out = []
    for j, (d, lo, hi, ramp, tone) in enumerate((
        (20, 5, 7, COBALT, 2), (16, 7, 10, COBALT, 3), (22, 10, 13, COBALT, 2),
        (18, 13, 14, TEAL, 2), (12, 14, 18, TEAL, 3), (18, 18, 19, TEAL, 2),
        (22, 19, 22, COBALT, 2), (16, 22, 25, COBALT, 3), (20, 25, 26, COBALT, 2),
        (18, 26, 29, FRAME, 2), (16, 29, 30, COBALT, 4), (10, 30, 31, DEEP_TEAL, 2),
    )):
        out += disk(f"Winding{j}", d, lo, hi, ramp, tone)
    out += [lit("Pole", (0, 31.5, 0), (6, 1, 6), EMERALD, 3)]
    for i in range(4):
        out.append(Node(f"Fork{i}", rot=quat("y", i * 90), children=[
            block("Bridge", (0, 16, 12), (6, 12, 2), COBALT, 4),
            lit("Trace", (0, 16, 13.5), (2, 8, 1), TEAL, 2),
        ]))
    return out


def carbon():
    """Carbon cages protect a bank of green vertical channels."""
    out = [block("Mount", (0, 6.5, 0), (20, 3, 20), FRAME, 1)]
    for i, (sx, sz) in enumerate(b.CORNERS):
        x, z = 5.5 * sx, 5.5 * sz
        out += [
            lit(f"Bank{i}", (x, 16, z), (9, 16, 9), EMERALD, 1),
            block(f"Rod{i}", (x, 27.5, z), (7, 1, 7), DEEP_TEAL),
            Box(f"Sleeve{i}", (x, 29.5, z), size=(9, 3, 9), paint=weave()),
            lit(f"Pad{i}", (x, 31.5, z), (5, 1, 5), EMERALD, 2),
        ]
    out += [Box("Head", (0, 25.5, 0), size=(20, 3, 20), paint=weave())]
    for i in range(4):
        out.append(Node(f"Web{i}", rot=quat("y", i * 90), children=[
            Box("Basket", (0, 16, 11), size=(6, 16, 2), paint=weave()),
            Box("Binder", (0, 16, 12.5), size=(20, 4, 1), paint=weave()),
            block("Lock", (0, 16, 13.5), (6, 6, 1), PEARL, front=port(EMERALD)),
        ]))
    return out


@b.painter
def facet(face, w, h, seed):
    x, y = px.grid(w, h)
    tone = np.where(x < w // 3, 4, np.where(x < 2 * w // 3, 3, 1))
    tone = np.minimum(4, tone + (x + y == w // 2))
    img = px.image(PRISM, tone)
    img[:, -1, :3] = TEAL(2)
    return img


def prism():
    """A faceted crystal between gold sockets with four amber retaining arms."""
    out = disk("LowerCup", 20, 5, 7, GOLD, 2) + disk("Collar", 12, 7, 9, DEEP_TEAL)
    for i, width in enumerate((8, 12, 16, 20, 16, 12, 8)):
        y = 9 + 2 * i
        out += sh.slab(f"Crystal{i}", sh.rounded(width, width, (3, 1, 1) if width > 12 else (1,)), y, y + 2,
                       {**b.metal(PRISM, 3), "*": facet()}, shading="fullbright")
    out += disk("UpperSocket", 12, 23, 25, DEEP_TEAL) + disk("UpperCup", 20, 25, 26, GOLD)
    out += disk("Cap", 18, 26, 29, FRAME) + disk("Bezel", 16, 29, 30, GOLD, 3)
    out += disk("Lens", 12, 30, 31, TEAL, 2) + disk("Aperture", 8, 31, 32, EMERALD, 3)
    for i in range(4):
        out.append(Node(f"Prong{i}", rot=quat("y", i * 90), children=[
            block("Foot", (0, 7, 11.5), (8, 4, 3), GOLD, 2),
            block("Guide", (0, 16, 12), (4, 14, 2), DEEP_TEAL),
            lit("Filament", (0, 16, 13.5), (2, 12, 1), GOLD, 4),
            block("Clasp", (0, 24.5, 11.5), (8, 3, 3), GOLD, 2),
        ]))
    return out


CORES = (
    ("Copper", copper, COPPER, AMBER, ((FRAME_PART, 1), ("Ingredient_Bar_Copper", 2), ("Circuitry_Cable", 2))),
    ("Steel", steel, SILVER, PEARL, (("Circuitry_Core_Copper", 1), ("Circuitry_Ingot_Steel", 2), ("Circuitry_Piston", 1))),
    ("Silicon", silicon, PEARL, TEAL, (("Circuitry_Core_Steel", 1), ("Circuitry_Silicon", 2), ("Circuitry_Processor", 1))),
    ("Cobalt", cobalt, COBALT, PRISM, (("Circuitry_Core_Silicon", 1), ("Ingredient_Bar_Cobalt", 2), ("Circuitry_Servo_Motor", 1))),
    ("Carbon", carbon, FRAME, EMERALD, (("Circuitry_Core_Cobalt", 1), ("Circuitry_Carbon_Lattice", 1), ("Circuitry_Ingot_Carbide", 1))),
    ("Prism", prism, GOLD, GOLD, (("Circuitry_Core_Carbon", 1), ("Circuitry_Prism_Array", 1), ("Circuitry_Superconductor", 1))),
)


def static_part(name, model, count, recipe, *, flat=False):
    """Use the standard frame's assembled state and dedicated static artwork in hand."""
    key = "Circuitry_" + name
    model.pack()
    b.write_report(name, model, RAMPS)
    power.save_block(name, model)
    data = storage.template("Machine_Frame", name, count, recipe)
    data["BlockType"].update(CustomModel=power.BASE + name + ".blockymodel", CustomModelTexture=power.texture(name))
    data.update(carry_plate(key, model) if flat else b.held_item(b.CIRCUITRY, key, model))
    save_png(b.render_icon(model, yaw=-34, pitch=41 if flat else 23, margin=.044), COMMON / data["Icon"])
    return data


def carbon_lattice():
    """A pair of crossed fibre grids held under deep teal compression rails."""
    out = []
    for x in (-9, -3, 3, 9):
        out += [
            Box("Thread", (x, 1.5, 0), size=(3, 3, 16), paint=weave()),
            Box("Crossbar", (0, 4.5, x), size=(24, 3, 3), paint=weave()),
        ]
    for side in (-1, 1):
        out += [
            block("Clip", (side * 10, 7, 0), (4, 2, 24), DEEP_TEAL),
            block("Lock", (0, 1.5, side * 10), (24, 3, 4), FRAME, 1),
        ]
        for z in (-9, 9):
            out.append(block("Button", (side * 10, 8.5, z), (4, 1, 3), AMBER))
    return Model(out)


def prism_array():
    """A matched set of lenses pinned to an etched board."""
    out = parts.plate("Carrier", 26, 20, 0, 2, DEEP_TEAL, top=parts.tracks())
    out += [block("GoldEdge", (0, 1, 11.5), (18, 2, 3), FRAME, top=parts.contacts()),
            block("Spine", (0, 3, 0), (2, 2, 18), GOLD)]
    for i, (u, v) in enumerate(b.CORNERS):
        x, z = 6 * u, 4.5 * v
        out += parts.plate(f"Frame{i}", 9, 9, 2, 4, FRAME, centre=(x, z), steps=(1,))
        out += parts.plate(f"Socket{i}", 7, 7, 4, 5, GOLD, centre=(x, z), steps=(1,))
        out += [block(f"Lens{i}", (x, 6, z), (5, 2, 5), PRISM, 2, top=facet()),
                lit(f"Glass{i}", (x, 7.5, z), (3, 1, 3), TEAL if u == v else EMERALD, 2)]
    return Model(out)


def material(name, model):
    key = "Circuitry_" + name
    model.pack()
    b.write_report(key, model, RAMPS)
    data = json.loads((parts.ITEMS / "Circuitry_Logic_Array.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {prop: f"circuitry.items.{key}.{prop.lower()}" for prop in ("Name", "Description")}
    data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    data.update(b.held_item(b.CIRCUITRY, key, model))
    save_png(b.render_icon(model, yaw=-28, pitch=45, margin=.044), COMMON / data["Icon"])
    write_json(parts.ITEMS / f"{key}.json", data)


def carry_plate(key, model):
    """Put the outer face towards the eye and fit the angled outline in the hand."""
    held = deepcopy(model)
    turn = quat("x", -40)
    matrix = qmatrix(turn)
    for node in held.nodes:
        node.pos = tuple(matrix @ node.pos)
        node.rot = qmul(turn, node.rot)
    for face in held.placed:
        face.corners = face.corners @ matrix.T
    return b.held_item(b.CIRCUITRY, key, held, miniature=True, center_height=True)


def marker():
    """A walking-height boundary rail. Parallel lights meet on adjacent tiles."""
    name = "Area_Marker"
    key = "Circuitry_" + name
    out = sh.slab("Rim", sh.square_ring(32, 22, (2, 1)), 0, 3, b.metal(FRAME))
    for i in range(4):
        out.append(Node(f"Side{i}", rot=quat("y", i * 90), children=[
            block("Trim", (0, 3.5, 13), (22, 1, 4), PEARL),
            lit("Line", (0, 4.5, 13), (22, 1, 2), AMBER, 2),
            block("Spoke", (0, 2, 8.5), (6, 2, 5), DEEP_TEAL),
            block("Channel", (0, 3.5, 8.5), (2, 1, 5), EMERALD, 2),
            Box("Catch", (13, 4.5, 13), size=(4, 3, 4), paint=b.amber_cap()),
        ]))
    out += [block("Base", (0, 1.5, 0), (12, 3, 12), FRAME),
            block("Top", (0, 4, 0), (12, 2, 12), DEEP_TEAL, top=port(EMERALD)),
            lit("Eye", (0, 5.5, 0), (6, 1, 6), EMERALD, 3)]
    model = Model(out)
    data = static_part(name, model, 8, [("Ingredient_Bar_Iron", 2), ("Ingredient_Bar_Copper", 2),
                                        ("Ingredient_Crystal_Yellow", 1)], flat=True)
    block_type = data["BlockType"]
    del block_type["State"], block_type["BlockEntity"]
    block_type["HitboxType"] = key
    bounds = [((-16, 0, -16), (16, 6, 16))]
    write_json(b.CIRCUITRY / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", mounts.mounting_hitbox(bounds))
    write_json(power.ITEMS / f"{key}.json", data)


@b.spatial
def bed(face, w, h, where, seed):
    """Recessed socket bed with a porcelain flange and dark screw holes."""
    u, v = np.abs(where[..., 0]), np.abs(where[..., 2])
    edge = np.maximum(u, v)
    img = px.image(FRAME, np.where(edge < 9, 1, 2))
    img[(u < 1) | (v < 1), :3] = DEEP_TEAL(3)
    img[edge > 10, :3] = PEARL(2)
    img[edge > 11, :3] = PEARL(4)
    img[(u >= 9) & (u < 11) & (v >= 9) & (v < 11), :3] = FRAME(0)
    return img


def pad(cuts=(3, 2, 1)):
    return mounts.mount() + sh.slab("Body", sh.rounded(24, 24, cuts), 3, 6,
                                    {**b.metal(PEARL), "top": bed()})


@b.painter
def crystal(face, w, h, seed, colour, active):
    x, y = px.grid(w, h)
    tones = np.where(x < y, 1, 2) + (x + y < w - 1)
    tones[-1, :] = 0
    tones[:, 0] = 2
    return px.image(colour, tones + int(active))


def yield_module(on):
    """The two little recovery pistons take turns lifting a fleck of refined ore."""
    out = pad()
    for j, x in enumerate((-5.5, 5.5)):
        ramp = AMBER if not j else EMERALD
        out += sh.slab(f"Bore{j}", sh.square_ring(10, 8), 6, 11, b.metal(DEEP_TEAL), (x, 0))
        out.append(Node(f"Lift{j}", (x, 7, 0), children=[
            block("Piston", (0, 2, 0), (8, 4, 8), FRAME),
            *sh.slab("Fleck", sh.rounded(8, 8, (2, 1)), 4, 7, crystal(ramp, on)),
            lit("Glint", (0, 7.5, 0), (4, 1, 4), ramp, 3 if on else 2, on),
        ]))
    for z in (-8, 8):
        out += [
            block("Rail", (0, 8, z), (18, 4, 4), PEARL),
            block("Track", (0, 10.5, z), (14, 1, 2), FRAME),
            lit("Input", (0, 11.5, z), (4, 1, 2), AMBER, 3 if on else 1, on),
        ]
        for sign in (-1, 1):
            out.append(lit("Output", (sign * 5, 11.5, z), (3, 1, 2), EMERALD, 3 if on else 1, on))
    return Model(out)


@b.painter
def flutes(face, w, h, seed, ramp, on):
    img = px.fill(w, h, ramp, 2 if on else 1)
    img[:, 0, :3] = ramp(4 if on else 3)
    for y in (2, 6, 10):
        px.rect(img, FRAME, 1, 0, y, w - 1, y)
    return img


def processing_module(on):
    """Two opposed fluted rolls process parallel lanes through the central nip."""
    out = pad((2, 1))
    for j, z in enumerate((-4.5, 4.5)):
        ramp = EMERALD if j else AMBER
        wheel = [block("Axle", (0, 0, 0), (4, 14, 4), FRAME)]
        for tooth in range(4):
            wheel.append(Node("Jaw", rot=quat("y", tooth * 90), children=[
                block("Fin", (0, 0, 3), (2, 14, 2), ramp, front=flutes(ramp, on)),
            ]))
        out.append(Node(f"Bearing{j}", (0, 11, z), rot=quat("z", 90), children=[
            Node(f"Roller{j}", children=wheel),
        ]))
    for s in (-1, 1):
        out += [
            block("Yoke", (9 * s, 10, 0), (4, 8, 18), DEEP_TEAL),
            block("Cowl", (9 * s, 15, 0), (4, 2, 18), PEARL),
            block("Gate", (0, 8, s * 10), (14, 4, 2), FRAME),
            lit("Beam", (0, 10.5, s * 10), (10, 1, 2), EMERALD, 3 if on else 1, on),
        ]
        for z in (-4.5, 4.5):
            out.append(Box("Rivet", (9 * s, 16.5, z), size=(4, 1, 4), paint=b.amber_cap()))
    return Model(out)


@b.spatial
def sweep_dial(face, w, h, where, seed, on):
    u, v = where[..., 0], where[..., 2]
    r = np.hypot(u, v)
    img = px.image(DEEP_TEAL, np.where(r > 9, 2, 0))
    img[(np.abs(r - 7) < .42) | (np.abs(r - 4) < .48), :3] = EMERALD(1 if on else 0)
    img[(np.minimum(abs(u), abs(v)) < 1) & (r > 2), :3] = DEEP_TEAL(3)
    for x, z in ((-3, 3), (5, -2), (-4, -5)):
        img[(abs(u - x) < 1) & (abs(v - z) < 1), :3] = EMERALD(4 if on else 2)
    return img


def range_module(on):
    """A bright sweeping pointer above a stepped circular survey dial."""
    out = mounts.mount()
    out += sh.slab("Disk", sh.disc(24), 3, 7, b.metal(PEARL))
    out += sh.slab("Scope", sh.disc(20), 7, 9, {**b.metal(FRAME), "top": sweep_dial(on)})
    out += [block("Pin", (0, 9.5, 0), (3, 1, 3), FRAME),
            Node("Pointer", (0, 10, 0), children=[
                block("Bridge", (0, 1, 2), (2, 2, 12), AMBER),
                lit("Needle", (0, 2.5, 5), (2, 1, 6), EMERALD, 3 if on else 1, on),
                block("Hub", (0, 3.5, 0), (4, 3, 4), PEARL),
                lit("Lens", (0, 5.5, 0), (2, 1, 2), EMERALD, 4 if on else 2, on),
            ])]
    for i in range(4):
        out.append(Node(f"Index{i}", rot=quat("y", i * 90), children=[
            block("Sight", (0, 9, 11), (6, 4, 2), DEEP_TEAL),
            Box("Notch", (0, 11.5, 11), size=(4, 1, 2), paint=b.amber_cap()),
        ]))
    return Model(out)


@b.painter
def drawer(face, w, h, seed):
    img = px.fill(w, h, FRAME, 1)
    px.inset(img, FRAME, 0, 0, w - 1, h - 1)
    px.rect(img, PEARL, 3, 3, 1, w - 4, h - 2)
    px.rect(img, DEEP_TEAL, 0, 4, 2, w - 5, 2)
    px.put(img, EMERALD, 2, w - 2, 2)
    return img


def inventory_module(on):
    """Three recessed slots with a sliding selector on double guides."""
    out = pad((2, 1))
    for i, z in enumerate((-6, 0, 6)):
        out += [
            block(f"Bay{i}", (0, 9, z), (14, 6, 5), DEEP_TEAL),
            block(f"Slot{i}", (0, 12.5, z), (14, 1, 5), FRAME, top=drawer()),
        ]
    for s in (-1, 1):
        out += [
            block("Rail", (9 * s, 10, 0), (4, 8, 20), PEARL),
            block("Channel", (9 * s, 14.5, 0), (2, 1, 16), DEEP_TEAL),
            block("Stop", (0, 9, s * 10), (14, 6, 2), FRAME),
        ]
    out.append(Node("Selector", (0, 15, -6), children=[
        block("LeftJaw", (-9, 1, 0), (4, 2, 4), AMBER),
        block("RightJaw", (9, 1, 0), (4, 2, 4), AMBER),
        block("Reader", (0, 1, 0), (14, 2, 2), FRAME),
        lit("Scanner", (0, 2.5, 0), (10, 1, 2), VIOLET, 3 if on else 1, on),
    ]))
    return Model(out)


@b.painter
def reservoir(face, w, h, seed, ramp, on):
    x, y = px.grid(w, h)
    tones = np.where(x == 1, 3, np.where(x == 2, 2, 1))
    tones[y % 5 == 0] -= 1
    img = px.image(ramp, tones + int(on))
    img[2, 1, :3] = PEARL(4)
    return img


def spliced_module(on):
    """One spindle with alternating amber and emerald vanes and two supply rails."""
    out = pad()
    out += sh.slab("Motor", sh.disc(16), 6, 8, b.metal(FRAME))
    out += sh.slab("Duct", sh.ring(16, 14), 8, 11, b.metal(DEEP_TEAL))
    out.append(block("Boss", (0, 8.5, 0), (4, 1, 4), FRAME))
    blades = [block("Core", (0, 2.5, 0), (4, 5, 4), PEARL),
              block("Bearing", (0, 6, 0), (4, 2, 4), DEEP_TEAL),
              lit("Cap", (0, 7.5, 0), (2, 1, 2), EMERALD, 3 if on else 2, on)]
    for i in range(4):
        ramp = EMERALD if i % 2 else AMBER
        blades.append(Node(f"Blade{i}", rot=quat("y", i * 90), children=[
            block("Stem", (0, 2.5, 3), (2, 3, 2), ramp),
            lit("Scoop", (.5, 3, 5), (3, 4, 2), ramp, 3 if on else 2, on),
        ]))
    out.append(Node("Spindle", (0, 9, 0), children=blades))
    for x, ramp in ((-10, AMBER), (10, EMERALD)):
        out += [
            block("Bed", (x, 7, 0), (4, 2, 16), FRAME),
            block("Reservoir", (x, 10.5, 0), (4, 5, 12), ramp, top=reservoir(ramp, on)),
        ]
        for z in (-7, 7):
            out.append(block("Plug", (x, 11, z), (4, 6, 2), PEARL))
    for z in (-9, 9):
        out += [block("Strut", (0, 7.5, z), (12, 3, 2), PEARL),
                block("Inlet", (0, 9.5, z), (6, 1, 2), FRAME)]
    return Model(out)


def upgrade(label, factory, animation, shoulders, ingredients=()):
    """Only the installed models carry the recessed machine plug and working mechanism."""
    name = label + "_Module"
    key = "Circuitry_" + name
    idle = power.asset(name, factory, False)
    tracks = animation["nodeAnimations"]
    curves = {node: keys["position"] or keys["orientation"] for node, keys in tracks.items()}
    times = sorted({key["time"] for keys in curves.values() for key in keys})
    poses = [{node: tuple(key["delta"].values()) for node, keys in curves.items()
              for key in keys if key["time"] == time} for time in times]
    active = power.asset(name + "_On", factory, True, poses=poses)
    storage.save_fitting(name, idle)
    storage.save_fitting(name + "_On", active)
    write_json(power.OUT / f"{name}_On.blockyanim", animation)
    bounds = [((-8, 0, -8), (8, 2, 8)), ((-10, 2, -10), (10, 3, 10))]
    bounds += [((-x, low, -z), (x, high, z)) for low, high, x, z in shoulders]
    write_json(b.CIRCUITRY / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", mounts.mounting_hitbox(bounds))

    data = storage.template("Machine_Frame", name, 1, ingredients)
    if not ingredients:
        # Splicing is a job for the Assembler.
        del data["Recipe"]
    data.update(carry_plate(key, idle))
    icon = b.render_icon(idle, yaw=-30, pitch=23, margin=.045, model_rotation=b.tilt("x", 90))
    save_png(icon, COMMON / data["Icon"])
    on = {"CustomModel": power.BASE + name + "_On.blockymodel", "CustomModelTexture": power.texture(name + "_On"),
          "CustomModelAnimation": power.BASE + name + "_On.blockyanim", "Looping": True}
    data["BlockType"].update(CustomModel=power.BASE + name + ".blockymodel", CustomModelTexture=power.texture(name),
                             VariantRotation="Pipe", HitboxType=key, BlockEntity={"Components": {"CircuitryModule": {}}},
                             State={"Definitions": {"On": on}})
    write_json(power.ITEMS / f"{key}.json", data)


def upgrades():
    frame = (FRAME_PART, 1)
    cable = ("Circuitry_Cable", 2)
    base = (3, 6, 12, 12)
    # The ore lifts alternate. Each piston stays inside its own guide at full extension.
    lifts = {}
    for i in range(2):
        start = i * 60
        lifts[f"Lift{i}"] = [(start + t, (0, h, 0)) for t, h in ((0, 0), (12, 2), (30, 2), (48, 0))]
    lifts["Lift1"].insert(0, (0, (0, 0, 0)))
    upgrade("Yield", yield_module, anim.machine({}, moves=lifts, frames=120),
            [base, (6, 12, 11, 10), (12, 17, 10, 4)],
            [frame, ("Circuitry_Carbon_Lattice", 1), ("Circuitry_Optic_Lens", 1), ("Circuitry_Servo_Motor", 1)])
    upgrade("Processing", processing_module, anim.turns({"Roller0": ("y", 1), "Roller1": ("y", -1)}, frames=84),
            [base, (6, 11, 11, 11), (11, 17, 11, 9)],
            [frame, ("Circuitry_Processor", 1), ("Circuitry_Servo_Motor", 2), cable])
    upgrade("Range", range_module, anim.spin(node="Pointer", frames=120),
            [(3, 12, 12, 12), (12, 13, 9, 9), (13, 16, 3, 3)],
            [frame, cable, ("Ingredient_Crystal_Cyan", 1), ("Circuitry_Silicon", 1)])
    scanner = [(t, (0, 0, z)) for t, z in ((0, 0), (20, 0), (36, 6), (56, 6), (72, 12), (92, 12),
                                            (108, 6), (128, 6))]
    upgrade("Inventory", inventory_module, anim.machine({}, moves={"Selector": scanner}, frames=144),
            [base, (6, 12, 11, 11), (12, 14, 11, 10), (14, 17, 11, 8), (17, 18, 5, 7)],
            [frame, ("Circuitry_Item_Pipe", 2), ("Circuitry_Ingot_Steel", 1), ("Ingredient_Bar_Copper", 2)])
    upgrade("Spliced", spliced_module, anim.spin(node="Spindle", frames=72),
            [base, (6, 10, 12, 10), (10, 14, 12, 8), (14, 17, 3, 3)])


def build_core_parts():
    initial = b._made[0]
    try:
        for tier, (metal, factory, trim, lights, recipe) in enumerate(CORES, start=2):
            b._made[0] = 41300
            name = "Core_" + metal
            model = Model(chassis(tier, trim, lights) + factory())
            data = static_part(name, model, 1, recipe)
            write_json(power.ITEMS / f"Circuitry_{name}.json", data)
        b._made[0] = 41321
        material("Carbon_Lattice", carbon_lattice())
        material("Prism_Array", prism_array())
        marker()
        upgrades()
    finally:
        b._made[0] = initial


if __name__ == "__main__":
    build_core_parts()
