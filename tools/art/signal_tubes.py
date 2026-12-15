"""Clear item conduits, six-way distributors and four directional transport devices."""

from itertools import product

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, save_png, write_json
from infinite_art.pixel import CARBON, CERAMIC, SCARLET
from signal_channels import DYES, NAMES, PALETTE, STRIPES

ROOT = b.SIGNALS
FOLDER = "Blocks/Infinite/Signals/Tubes/"
ART = ROOT / "Common" / FOLDER
ITEM = ROOT / "Server/Item"
HIT = ITEM / "Block/Hitboxes/Infinite"
TUBE = "Signals_Item_Tube"
DISTRIBUTOR = "Signals_Distributor"
# Saved tube numbers start with neutral, red, blue, yellow and green. Append
# the remaining wire colours without changing the meaning of any saved line.
CHANNELS = (14, 11, 4, 13, 0, 1, 2, 3, 5, 6, 7, 8, 9, 10, 12, 15)
COLOURS = (("Neutral", CERAMIC),) + tuple((NAMES[i], STRIPES[i]) for i in CHANNELS)
# InfiniteTube uses these world bits even on a line running up or down a wall.
SIDES = ("-Y", "+Y", "-Z", "+Z", "-X", "+X")
FACES = ("bottom", "top", "back", "front", "left", "right")
BENCH = [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]
IRON = "Ingredient_Bar_Iron"
WIRE = "Signals_Wire"


@b.painter
def glass(face, w, h, seed, trim, cap=False):
    """Thin corner rails and two short reflections, with a clear sightline at the centre."""
    img = px.fill(w, h, CERAMIC, 1)
    img[..., 3] = 0
    img[:, (0, -1), 3] = 1
    img[:, 0, :3] = trim(2)
    img[:, -1, :3] = CARBON(3)
    img[:max(2, h // 3), 0, :3] = trim(4)
    img[h * 2 // 3:, -1, :3] = trim(1)
    if not cap:
        img[:, 1, :3] = CARBON(2)
        img[:, 1, 3] = 1
        img[:, -2, :3] = CERAMIC(2)
        img[:, -2, 3] = 1
    else:
        img[[0, -1], :, 3] = 1
        img[0, :, :3] = CERAMIC(2)
        img[-1, :, :3] = CARBON(3)
        for i in range(4):
            corner = np.rot90(img, i)
            corner[:4, :2, 3] = corner[:2, :4, 3] = 1
            corner[:4, :2, :3] = corner[:2, :4, :3] = CARBON(2)
            corner[1:3, 1, :3] = corner[1, 1:3, :3] = trim(3)
    # Black registration marks distinguish dedicated white from neutral ceramic.
    if trim is STRIPES[0]:
        for turn in (0, 1, 2, 3) if cap else (0, 2):
            edge = np.rot90(img, turn)
            edge[h // 2 - 2:h // 2 + 2, 0, :3] = CARBON(0)
            edge[h // 2 - 1:h // 2 + 1, 0, :3] = CERAMIC(5)
    if h >= 8:
        for x, y, tone in ((2, 5, 1), (3, 4, 4), (4, 3, 5), (5, 2, 2), (2, 8, 2), (3, 7, 3),
                           (w - 3, h - 5, 1), (w - 4, h - 4, 3), (w - 5, h - 3, 4)):
            if y < h:
                img[y, x, :3], img[y, x, 3] = CERAMIC(tone), 1
        if h > 16:
            for i in range(3):
                img[5 - i, 3 + i, :3] = CERAMIC(0)
                img[5 - i, 3 + i, 3] = 1
    return img


@b.painter
def aperture(face, w, h, seed):
    """A cutout aligned to the bore, including on the two ends of a straight run."""
    img = px.fill(w, h, CARBON, 2)
    edge = (w - 14) // 2
    px.inset(img, CARBON, 0, 0, w - 1, h - 1, 0, 4)
    img[edge:-edge, edge:-edge, 3] = 0
    return img


@b.painter
def compass(face, w, h, seed):
    """Four circulating arrowheads around the distributor's recessed inspection window."""
    img = px.fill(w, h, CARBON, 2)
    px.raised(img, CARBON, 0, 0, w - 1, h - 1, 4, 1)
    px.inset(img, CARBON, 4, 4, 17, 17, 0, 4)
    img[5:17, 5:17] = glass(CERAMIC)(face, 12, 12)
    for i in range(4):
        panel = np.rot90(img, i)
        ramp = SCARLET if i == 0 else CERAMIC
        px.rect(panel, ramp, 3, 6, 2, 12, 3)
        for j in range(3):
            px.rect(panel, ramp, 4, 12 + j, j, 13 + j, j)
            px.rect(panel, ramp, 2, 12 + j, 5 - j, 13 + j, 5 - j)
    return img


@b.painter
def band(face, w, h, seed, ramp):
    img = px.fill(w, h, ramp, 2)
    img[0, :, :3] = CARBON(1)
    img[-1, :, :3] = ramp(3)
    if w >= 10:
        img[1:, 0, :3] = ramp(4)
        img[1:, -1, :3] = ramp(1)
        img[1, 2:5, :3] = ramp(3)
        if ramp is STRIPES[0]:
            img[1:, [w // 2 - 2, w // 2 + 1], :3] = CARBON(0)
    return img


def collar(name, width, hole, y0, y1, wall, top=None, steps=(2, 1)):
    """A real hollow, chamfered sleeve. Inspect the lip, inside walls and underside separately."""
    lip = top or b.solid(CARBON, 4)
    lining = b.shell(CARBON, 1)
    paint = {"*": wall, "top": lip, "bottom": b.solid(CARBON, 1)}
    boxes = sh.slab(name, sh.square_ring(width, hole, steps), y0, y1, paint)
    for box in boxes:
        x, _, z = box.pos
        sx, _, sz = box.size
        inside = {}
        for side, near in (("left", x - sx / 2), ("right", -x - sx / 2),
                           ("back", z - sz / 2), ("front", -z - sz / 2)):
            if near == hole / 2:
                inside[side] = lining
        if inside:
            box.paint = {**paint, **inside}
    return boxes


def window(name, y0, y1, trim=CERAMIC):
    mouth = aperture()
    return Box(name, (0, (y0 + y1) / 2, 0), size=(16, y1 - y0, 16),
               paint={"*": glass(trim), "top": mouth, "bottom": mouth})


def turn(parts, bit):
    rotated = []
    for part in parts:
        box = sh.turned_node(part, sh.FACING[SIDES[bit]])
        box.name += "_" + str(bit)
        x, y, z = box.pos
        box.pos = (round(x, 4), round(y + 16, 4), round(z, 4))
        rotated.append(box)
    return rotated


@b.painter
def grip(face, w, h, seed, trim):
    img = px.fill(w, h, trim, 2)
    img[0, :, :3] = CARBON(2)
    img[1, :, :3] = trim(3)
    img[-2, :, :3] = trim(1)
    img[-1, :, :3] = CARBON(1)
    if w >= 12:
        px.rect(img, trim, 4, 1, 1, 4, 2)
        px.rect(img, CARBON, 2, w - 5, 0, w - 2, 2)
        px.rect(img, CERAMIC, 4, w - 4, 1, w - 3, 1)
        if trim is STRIPES[0]:
            img[1:-1, [w // 2 - 2, w // 2 + 1], :3] = CARBON(0)
    return img


def carried_tube(trim):
    """Only the inventory piece wears a grip. The installed glass stays unobstructed."""
    parts = [window("Glass", -13, 13, trim)]
    parts.extend(collar("Grip", 22, 16, -4, 4, grip(trim)))
    mouth = collar("Socket", 20, 14, 13, 16, band(trim), steps=(2,))
    model = Model(turn(parts, 5) + turn(mouth, 4) + turn(mouth, 5))
    model.pack()
    return model


def network(trim, distributor=False):
    """Pack one atlas for all 64 layouts. Changing channel replaces only the texture."""
    radius = 11 if distributor else 8
    closed = compass() if distributor else glass(trim, True)
    open_end = aperture()
    hubs = [Box("Housing", (0, 16, 0), size=(2 * radius,) * 3,
                paint={side: open_end if mask & (1 << i) else closed for i, side in enumerate(FACES)})
            for mask in range(64)]
    pads = []
    if distributor:
        corners = b.shell(CERAMIC, 3)
        for i, (x, y, z) in enumerate(product((-10, 10), repeat=3)):
            pads.append(Box("Corner" + str(i), (x, 16 + y, z), size=(4, 4, 4), paint=corners))

    mouth = collar("Socket", 20, 14, 13, 16, band(trim), steps=(2,))
    stem = window("Neck", radius, 13, trim)
    if distributor:
        stem.paint["*"] = b.solid(SCARLET, 3)
    arms = [turn([stem, *mouth], bit) for bit in range(6)]
    # A straight line has one uninterrupted sheet of glass between its two couplings.
    runs = {} if distributor else {3 << bit: turn([window("Glass", -13, 13, trim)], bit + 1)
                                   for bit in (0, 2, 4)}
    sheet = Model(hubs + pads + [part for group in [*arms, *runs.values()] for part in group])
    sheet.pack()
    for mask in range(64):
        parts = list(runs[mask]) if mask in runs else [hubs[mask], *pads]
        for bit, arm in enumerate(arms):
            if mask & (1 << bit):
                parts.extend(arm[1:] if mask in runs else arm)
        visible = {id(node) for node in parts}
        model = Model(parts)
        model.placed = [p for p in sheet.placed if id(p.box) in visible]
        model.texture = sheet.texture
        yield mask, model


def network_bounds(mask, distributor):
    r = 12 if distributor else 8
    bounds = [((-r, 16 - r, -r), (r, 16 + r, r))]
    for bit, side in enumerate(SIDES):
        if mask & (1 << bit):
            axis = "XYZ".index(side[1])
            direction = 1 if side[0] == "+" else -1
            for start, stop, size in ((r, 13, 8), (13, 16, 10)):
                low, high = [-size] * 3, [size] * 3
                low[axis], high[axis] = sorted((direction * start, direction * stop))
                low[1] += 16
                high[1] += 16
                bounds.append((tuple(low), tuple(high)))
    return bounds


@b.spatial
def rim(face, w, h, where, seed, ramp, width, hole):
    """Continuous finish over all the little steps making up one lip."""
    x, _, z = where.transpose(2, 0, 1)
    r = np.maximum(abs(x), abs(z))
    light = (x + z < 0)
    tone = np.where(r < hole / 2 + 1, 1, np.where(r > width / 2 - 1, 2 + light * 2, 3))
    img = px.image(ramp, tone)
    if width == 20 and ramp is CERAMIC:
        for u, v in ((x, z), (z, x)):
            tab = (abs(u) < 2) & (abs(v) >= width / 2 - 2)
            img[tab, :3] = SCARLET(4)
    return img


@b.painter
def arrow(face, w, h, seed, on, down=False):
    """One broad porcelain arrow on each side, pointing along the flow axis."""
    img = px.fill(w, h, CARBON, 2)
    px.raised(img, CARBON, 0, 0, w - 1, h - 1, 4, 0)
    if w >= 12:
        c = w // 2
        sign = img[::-1] if down else img
        for j in range(4):
            for x in (c - 1 - j, c + j):
                px.rect(sign, CERAMIC, 4 if j < 3 else 2, x, j + 1, x, j + 2)
        px.rect(sign, SCARLET, 5 if on else 3, c - 1, 4, c, h - 2)
        if w >= 16:
            for x in (2, w - 4):
                px.rect(img, CARBON, 0, x, 2, x + 1, h - 3)
                px.rect(img, SCARLET if on else CARBON, 4, x, 2, x + 1, 3)
    return img


@b.painter
def flutes(face, w, h, seed, on):
    img = px.fill(w, h, CARBON, 3)
    px.raised(img, CARBON, 0, 0, w - 1, h - 1, 4, 1)
    if w >= 12:
        for x in range(1, w - 2, 3):
            px.rect(img, CARBON, 1, x, 2, x + 1, h - 2)
            px.rect(img, CARBON, 4, x, 2, x, h - 3)
        px.rect(img, CARBON, 0, w // 2 - 4, 1, w // 2 + 3, h - 2)
        px.rect(img, SCARLET, 4 if on else 1, w // 2 - 3, 2, w // 2 + 2, h - 3)
        px.rect(img, SCARLET, 6 if on else 2, w // 2 - 3, 2, w // 2 - 2, 2)
    return img


@b.painter
def magazine(face, w, h, seed, on):
    img = px.fill(w, h, CARBON, 2)
    px.raised(img, CARBON, 0, 0, w - 1, h - 1, 4, 1)
    if w >= 12:
        for x in (w // 2 - 4, w // 2 - 1, w // 2 + 2):
            for y in (1, 3, 5):
                px.rect(img, SCARLET if on else CARBON, 4 if on else 0, x, y, x + 1, y)
    return img


@b.painter
def carriage(face, w, h, seed, on, white):
    img = px.fill(w, h, CARBON, 1)
    img[0, :, :3] = CERAMIC(4) if white else CARBON(4)
    img[-1, :, :3] = CARBON(0)
    img[1:-1, :, :3] = CERAMIC(2) if white else CARBON(2)
    if w >= 10:
        px.rect(img, CARBON, 0, 1, 0, w - 2, h - 1)
        px.rect(img, SCARLET, 4 if on else 2, 2, 1, w - 3, h - 2)
        px.rect(img, SCARLET, 6 if on else 3, w // 2 - 2, 1, w // 2 + 1, 1)
    return img


def output(y, down=False):
    pieces = collar("Outlet", 20, 14, y, y + 3, b.shell(CERAMIC, 3),
                    rim(CERAMIC, 20, 14))
    if down:
        # Keep the identifying red tabs on the exposed side when facing down.
        for part in pieces:
            part.paint = {**part.paint, "bottom": part.paint["top"], "top": b.solid(CARBON, 2)}
    return pieces


def filter_tube(on):
    # The scanning head runs on the glass and lights to show a sample has been set.
    parts = [
        *collar("Socket", 24, 14, 0, 3, b.shell(CARBON, 3), rim(CARBON, 24, 14)),
        window("Sample", 3, 22),
        Node("Scanner", children=collar("Lens", 22, 16, 8, 12, carriage(on, False),
                                       rim(CERAMIC, 22, 16))),
        *collar("Reader", 24, 14, 22, 29, arrow(on), rim(CARBON, 24, 14)),
        *output(29),
    ]
    for side in (-1, 1):
        parts.append(Box("Rail" + str(side), (11.5 * side, 12.5, 0),
                         size=(1, 19, 3), paint=b.shell(CARBON, 3)))
    return Model(parts)


def loading_tube(on):
    parts = [
        *collar("Socket", 20, 14, 0, 3, b.shell(CARBON, 3)),
        *collar("Pump", 28, 14, 3, 10, flutes(on), rim(CARBON, 28, 14)),
        window("Sight", 10, 22),
        Node("Shuttle", children=collar("Piston", 22, 16, 11, 15, carriage(on, True),
                                       rim(CERAMIC, 22, 16))),
        *collar("Head", 28, 14, 22, 29, arrow(on), rim(CARBON, 28, 14)),
        *output(29),
    ]
    for tag, sign in (("L", -1), ("R", 1)):
        parts.append(Box("Guide" + tag, (12 * sign, 16, 0), size=(2, 12, 8), paint=b.shell(CERAMIC, 2)))
        parts.append(Box("Track" + tag, (13.5 * sign, 16, 0), size=(1, 12, 4), paint=b.shell(CARBON, 3)))
    return Model(parts)


def hopper(on):
    parts = [
        *output(0, down=True),
        *collar("Spout", 20, 14, 3, 10, arrow(on, down=True)),
        window("Sight", 10, 17),
        Node("Lock", children=collar("Latch", 20, 16, 11, 14, carriage(on, False))),
    ]
    # Step the inside as well as the outside so the bowl really tapers to its throat.
    for i, width in enumerate(range(20, 30, 2)):
        y = 17 + 2 * i
        parts.extend(collar(f"Bowl{i}", width, width - 6, y, y + 2, b.shell(CARBON, 3),
                            rim(CARBON, width, width - 6)))
    parts.extend(collar("Shoulder", 30, 24, 27, 31, b.shell(CARBON, 2),
                        rim(CARBON, 30, 24), steps=(3, 2, 1)))
    parts.extend(collar("Lip", 30, 24, 31, 32, b.solid(CARBON, 5),
                        rim(CARBON, 30, 24), steps=(3, 2, 1)))
    for i, (x, z) in enumerate(product((-1, 1), repeat=2)):
        parts.append(Box("Clip" + str(i), (x * 11, 29, z * 15.5), size=(3, 4, 1),
                         paint=b.shell(CERAMIC, 3)))
    return Model(parts)


def dropper(on):
    # A broad magazine and a narrow spring-return head between two raised jaws.
    parts = [
        *collar("Socket", 20, 14, 0, 2, b.shell(CARBON, 3)),
        *collar("Magazine", 26, 14, 2, 9, magazine(on), rim(CARBON, 26, 14)),
        *collar("Coil", 28, 14, 9, 11, b.shell(CERAMIC, 3), rim(CERAMIC, 28, 14)),
        *collar("Relay", 26, 14, 11, 18, arrow(on), rim(CARBON, 26, 14)),
        window("Sight", 18, 29),
        Node("Ejector", children=collar("Shoe", 20, 16, 19, 23, carriage(on, False),
                                       rim(CERAMIC, 20, 16))),
        *output(29),
    ]
    for tag, sign in (("L", -1), ("R", 1)):
        parts.append(Box("Jaw" + tag, (11.5 * sign, 22, 0), size=(3, 8, 12), paint=b.shell(CARBON, 3)))
        parts.append(Box("Tip" + tag, (11.5 * sign, 26.5, 0), size=(3, 1, 10), paint=b.solid(CERAMIC, 3)))
        parts.append(Box("Pulse" + tag, (13.5 * sign, 22, 0), size=(1, 6, 4),
                         paint=b.shell(SCARLET, 4 if on else 1), shading="fullbright"))
    return Model(parts)


def texture(name):
    return {"CustomModelTexture": [{"Texture": FOLDER + name + ".png", "Weight": 1}]}


def recipe(inputs, count):
    return {"Input": [{"ItemId": key, "Quantity": qty} for key, qty in inputs],
            "OutputQuantity": count, "BenchRequirement": BENCH}


def write_item(key, kind, colour, held, base, variants, ingredients, count=1):
    icon = f"Icons/ItemsGenerated/{key}.png"
    horizontal = kind in (1, 2, 5)
    # The chest above a junction is placed before the upward arm can connect.
    # Both ends of a rotatable device can support it when turned vertically.
    supports = ("Up",) if kind in (0, 3) else ("Up", "Down")
    picture = b.render_icon(held, yaw=-34, pitch=34 if kind == 4 else 26,
                            model_rotation=b.tilt("z", -90) if horizontal else None)
    save_png(picture, ROOT / "Common" / icon)
    data = {
        "TranslationProperties": {t: f"signals.items.{key}.{t.lower()}" for t in ("Name", "Description")},
        "Categories": ["Infinite.Signals"], "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        **b.held_item(ROOT, key, held), "PlayerAnimationsId": "Block",
        "Recipe": recipe(ingredients, count),
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **base,
            "Supporting": {side: [{"FaceType": "Full"}] for side in supports},
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
            "ParticleColor": COLOURS[colour][1].hex[2] if kind == 0 else "#3A4B60",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"InfiniteTube": {"Kind": kind, "Color": colour}}},
            "InteractionHint": "signals.interactionHints.tube",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Signals_Tube_Use"}]}},
            "State": {"Definitions": {}},
        },
    }
    write_json(ITEM / f"Items/Infinite/{key}.json", data)
    b.edit_item_of_many_states(ROOT, key, lambda block: block["State"].update(Definitions=variants))


def build_network(distributor):
    layouts = {}
    name = "Distributor" if distributor else "Tube"
    prefix = DISTRIBUTOR if distributor else TUBE
    for colour, (dye, trim) in enumerate(COLOURS[:1] if distributor else COLOURS):
        key = prefix + ("_" + dye if colour else "")
        skin = name + ("_" + dye if colour else "")
        states = {}
        for mask, model in network(trim, distributor):
            label = name + str(mask)
            hitbox = f"{prefix}_{mask}"
            if colour == 0:
                layouts[mask] = model.to_json()
                b.write_small_json(ART / f"{label}.blockymodel", layouts[mask])
                write_json(HIT / f"{hitbox}.json", hitbox_json(network_bounds(mask, distributor)))
                if mask in (0, 3, 15, 48, 63):
                    b.write_report(label, model, PALETTE)
            else:
                assert layouts[mask] == model.to_json(), key
            if mask == 0:
                assert not px.off_palette(model.texture, PALETTE)
                save_png(model.texture, ART / f"{skin}.png")
                held = model
            states[f"Link{mask}"] = {"CustomModel": FOLDER + label + ".blockymodel", "HitboxType": hitbox}
        base = {**states.pop("Link0"), **texture(skin)}
        if distributor:
            write_item(key, 3, 0, held, base, states,
                       [(TUBE, 4), ("Rock_Stone_Cobble", 4), ("Signals_Junction", 1)])
        else:
            held = carried_tube(trim)
            b.write_report(key + "_Held", held, PALETTE)
            # The original neutral recipe takes one white crystal. A double
            # dose makes an isolated white tube. Mixed colours match insulated wire.
            dyes = DYES[CHANNELS[colour - 1]] if colour else "White"
            crystals = [("Ingredient_Crystal_" + shade, 2 if dye == "White" else 1)
                        for shade in dyes.split()]
            write_item(key, 0, colour, held, base, states, [("Ingredient_Bar_Copper", 2), *crystals], 2)
            output = {"ItemId": key, "Quantity": 8}
            write_json(ITEM / f"Recipes/Infinite/Tubes/{key}_Gold.json",
                       {**recipe([("Ingredient_Bar_Gold", 2), *crystals], 8),
                        "PrimaryOutput": output, "Output": [output]})


def profile(*sections):
    return [((-r, y0, -r), (r, y1, r)) for y0, y1, r in sections]


def device(name, kind, make, bounds, ingredients, part, keys, loop=False):
    key = "Signals_" + name
    plain, active = make(False), make(True)
    plain.pack()
    active.pack()
    assert plain.to_json() == active.to_json(), key
    poses = [{part: (0, distance, 0)} for distance in sorted({dy for _, dy in keys} - {0})]
    b.write_report(key, plain, PALETTE)
    b.write_report(key + "_On", active, PALETTE, poses)
    b.write_small_json(ART / f"{name}.blockymodel", plain.to_json())
    save_png(plain.texture, ART / f"{name}.png")
    save_png(active.texture, ART / f"{name}_On.png")
    write_json(HIT / f"{key}.json", hitbox_json(bounds))
    # One scan when programmed, one impulse per pulse and one latch stroke to lock.
    # Only the loading pump keeps cycling while the block stays active.
    motion = anim.machine({}, frames=keys[-1][0] + 1,
                          moves={part: [(t, (0, dy, 0)) for t, dy in keys]})
    motion["holdLastKeyframe"] = not loop
    write_json(ART / f"{name}.blockyanim", motion)
    base = {"CustomModel": FOLDER + name + ".blockymodel", "HitboxType": key, "VariantRotation": "DoublePipe",
            **texture(name)}
    on = {**texture(name + "_On"), "CustomModelAnimation": FOLDER + name + ".blockyanim", "Looping": loop}
    write_item(key, kind, 0, plain, base, {"On": on}, ingredients)


def build_signal_tubes():
    seed = b._made[0]
    try:
        build_network(False)
        build_network(True)
        device("Filter_Tube", 1, filter_tube,
               profile((0, 3, 12), (3, 22, 11), (22, 29, 12), (29, 32, 10))
               + [((-12, 3, -1.5), (12, 22, 1.5))],
               [(TUBE, 4), (IRON, 1), ("Signals_Diode", 1)],
               "Scanner", [(0, 0), (2, -3), (9, 8), (11, 8), (17, 0)])
        device("Loading_Tube", 2, loading_tube,
               profile((0, 3, 10), (3, 10, 14), (10, 22, 11), (22, 29, 14), (29, 32, 10))
               + [((-14, 10, -4), (14, 22, 4))],
               [(TUBE, 2), ("Rock_Stone_Cobble", 6), (IRON, 2), ("Signals_Diode", 1)],
               "Shuttle", [(0, 0), (2, 0), (6, 5), (8, 6), (10, 6), (14, 0)], loop=True)
        device("Hopper", 4, hopper,
               profile((0, 19, 10), (19, 21, 11), (21, 23, 12), (23, 25, 13),
                       (25, 27, 14), (27, 32, 15)) + [((-12.5, 27, -16), (12.5, 31, 16))],
               [(IRON, 5), ("Furniture_Crude_Chest_Small", 1)],
               "Lock", [(0, 0), (3, 3), (4, 2.5), (6, 3)])
        device("Dropper", 5, dropper,
               profile((0, 2, 10), (2, 9, 13), (9, 11, 14), (11, 18, 13), (18, 32, 10))
               + [((-14, 18, -6), (14, 27, 6))],
               [("Rock_Stone_Cobble", 7), (TUBE, 1), (WIRE, 1)],
               "Ejector", [(0, 0), (2, 5), (3, 5), (5, 2), (8, 0)])
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_signal_tubes()
