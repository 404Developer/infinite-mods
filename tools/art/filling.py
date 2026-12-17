"""Build the spout and item drain with python tools/art/filling.py."""

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from kinetic_pipes import socket
from industrial_fluids import ACCENTS, PORTABLE as LIQUIDS

COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
FOLDER = "Blocks/Infinite/Kinetic/Fluids"


@b.painter
def glass(face, w, h, seed, fluid):
    """A graduated window with reflected light above the liquid and a bright meniscus."""
    img = px.fill(w, h, GRAPHITE, 0)
    px.inset(img, STEEL, 0, 0, w - 1, h - 1, 0, 3)
    liquid, shine = colours_for(fluid)
    surface = 2 if fluid else h
    for y in range(1, h - 1):
        wet = y >= surface
        base = liquid if wet else COBALT
        px.rect(img, base, 1 if wet else 0, 1, y, w - 2, y)
        px.rect(img, base, 2 if wet else 1, 3, y, 5, y)
        px.rect(img, base, 0 if wet else 1, w - 5, y, w - 4, y)
        if y == surface:
            px.rect(img, shine, 3, 1, y, w - 2, y)
            px.rect(img, IVORY, 3, 3, y, 5, y)
        elif wet and fluid == "Lava":
            px.rect(img, COPPER, 3 if y % 3 else 2, 6 + y % 3, y, 10 + y % 4, y)
        px.rect(img, GRAPHITE, 1, 1, y, 2, y)
        if y % 2 == 0:
            px.rect(img, IVORY, 2, 1, y, 1 if y % 4 else 2, y)
    for x, y in ((4, 4), (5, 3), (6, 2), (7, 1), (w - 4, 4), (w - 3, 3)):
        px.put(img, shine if y >= surface else STEEL, 3 if y >= surface else 2, x, y)
    return img


@b.painter
def bezel(face, w, h, seed):
    img = px.fill(w, h, BRASS, 2)
    px.raised(img, BRASS, 0, 0, w - 1, h - 1, 4, 1)
    for x in (0, w - 2):
        for y in (0, h - 2):
            px.rivet(img, x, y, STEEL)
    return img


@b.painter
def port(face, w, h, seed):
    """Short rectangular ports leave the sight glass and nozzle unobstructed."""
    img = px.fill(w, h, GRAPHITE, 0)
    px.raised(img, COPPER, 0, 0, w - 1, h - 1)
    px.inset(img, STEEL, 1, 1, w - 2, h - 2, 0, 1)
    return img


@b.painter
def grate(face, w, h, seed):
    img = px.fill(w, h, STEEL, 2)
    px.rect(img, STEEL, 4, 1, 0, w - 2, 0)
    px.rect(img, STEEL, 1, 0, 1, w - 1, 1)
    for x in (0, w - 2):
        px.rivet(img, x, 0, BRASS)
    return img


def plate(name, width, y0, y1, ramp, steps=(2, 1), top=None, hole=0):
    mask = sh.square_ring(width, hole, steps) if hole else sh.rounded(width, width, steps)
    paint = b.metal(ramp)
    if ramp == COBALT:
        edge = width / 2 - steps[0]
        paint["*"] = b.enamel_wall(COBALT, b.MODEL, y0, y1, corner=(edge, edge), shaded_top=False)
        paint["top"] = b.enamel_top(COBALT, b.Outline(mask))
    if ramp == BRASS:
        paint["top"] = b.brass_face(b.Outline(mask), lit=True)
        paint["*"] = b.brass_wall(b.MODEL, y0, y1, tone=2)
    if top is not None:
        paint["top"] = top
    return sh.slab(name, mask, y0, y1, paint)


def reservoir(fluid, lower, upper, radius):
    """Pipe ends meet the block boundary on all four sides at the same height."""
    mid, height = (lower + upper) / 2, upper - lower
    parts = [Box("Vessel", (0, mid, 0), size=(radius * 2, height, radius * 2), paint=b.metal(GRAPHITE))]
    pane = {"front": glass(fluid), "*": b.plain(STEEL)}
    mount = {"front": bezel(), "*": b.plain(BRASS)}
    bore = {"front": port(), "*": b.solid(GRAPHITE, 1)}
    centre = max(lower, 16)
    enamel = b.metal(COBALT)
    stem = b.metal(COPPER)
    for i in range(4):
        tag = f"Side{i}"
        corner = radius + .75
        parts.append(Node(tag, rot=quat("y", 90 * i), children=[
            Box(tag + "Glass", (0, mid, radius + .5), size=(2 * radius - 2, height, 1), paint=pane),
            Box(tag + "Post", (corner, mid, corner), size=(4, height, 4), paint=enamel),
            Box(tag + "Neck", (0, centre - 1, (radius + 14) / 2), size=(8, 4, 14 - radius), paint=stem),
            Box(tag + "Flange", (0, centre, 14.5), size=(10, 8, 1), paint=mount),
            Box(tag + "Port", (0, centre, 15.5), size=(8, 6, 1), paint=bore),
        ]))
    return parts


def spout(fluid):
    """A suspended reservoir with a telescoping brass nozzle and a top inlet."""
    b._made[0] = 35200
    lid = sh.rounded(28, 28, (4, 2, 1, 1))
    studs = [(x, z) for x in (-11, 9) for z in (-11, 9)]
    cap = b.enamel_top(COBALT, b.Outline(lid, hole=b.hole_of(28, sh.disc(16))), rivets=studs)
    parts = [
        *reservoir(fluid, 18, 26, 10),
        *plate("Band", 26, 16, 18, BRASS),
        *plate("UpperBand", 26, 26, 27, BRASS),
        *plate("Hood", 28, 27, 30, COBALT, (4, 2, 1, 1), top=cap),
        *plate("Crown", 16, 30, 31, BRASS, (4, 2, 1, 1)),
        Box("Inlet", (0, 31.5, 0), size=(10, 1, 10), paint={"top": socket(), "*": b.solid(GRAPHITE, 1)}),
        *plate("Shoulder", 18, 15, 16, COBALT, (3, 2, 1)),
        Node("Nozzle", children=[
            Box("Piston", (0, 15, 0), size=(8, 6, 8), paint=b.metal(STEEL)),
            *sh.slab("Gland", sh.rounded(12, 12, (2, 1)), 11, 12, b.metal(BRASS)),
            Box("Tip", (0, 10, 0), size=(8, 2, 8), paint={"bottom": socket(), "*": b.plain(COPPER)}),
        ]),
    ]
    for i in range(4):
        parts.append(Node(f"Lock{i}", rot=quat("y", i * 90), children=[
            Box(f"Clip{i}", (11, 26, 11), size=(5, 3, 5), paint=b.metal(BRASS)),
            Box(f"Rivet{i}", (10, 30.5, 10), size=(3, 1, 3), paint=b.plate(STEEL)),
        ]))
    return parts


@b.spatial
def pan(face, w, h, where, seed):
    """Sloping copper ribs lead into a small central sump under the grate."""
    x, _, z = b.MODEL.local(where)
    d = np.maximum(np.abs(x), np.abs(z))
    t = 2 + px.tiles(x, z, seed, tw=3, th=2, p=.4)
    t = np.where(d > 11, 0, np.where(d > 10, 3, t))
    t = np.where(np.abs(np.abs(x) - np.abs(z)) < .1, 1, t)
    t = np.where(d < 8, np.where(d > 7, 0, 1), t)
    img = px.image(COPPER, t)
    img[d < 4, :3] = GRAPHITE(0)
    return img


def drain(fluid):
    """A short tank under a raised steel grate with open space to see the streams."""
    b._made[0] = 35300
    rim = sh.square_ring(30, 20, (3, 2, 1))
    bolts = [(x, z) for x in (-13, 10) for z in (-13, 10)]
    rim_face = b.brass_face(b.Outline(rim), lit=True, bolts=bolts)
    parts = [
        *plate("Skid", 28, 0, 2, STEEL, hole=10),
        Box("Outlet", (0, 1, 0), size=(10, 2, 10), paint={"bottom": socket(), "*": b.solid(GRAPHITE, 1)}),
        *plate("Foot", 30, 2, 5, COBALT, (3, 2, 1)),
        *plate("Band", 28, 5, 6, BRASS),
        *reservoir(fluid, 6, 16, 11),
        *plate("Catch", 28, 16, 18, COBALT),
        *plate("Funnel", 26, 18, 19, COPPER, top=pan()),
        *plate("Apron", 28, 25, 28, COBALT, (3, 2, 1), hole=20),
        *plate("GrateRim", 30, 28, 30, BRASS, (3, 2, 1), top=rim_face, hole=20),
    ]
    for i in range(4):
        parts.append(Node(f"Corner{i}", rot=quat("y", 90 * i), children=[
            Box(f"Column{i}", (11, 22, 11), size=(4, 2, 4), paint=b.metal(STEEL)),
            Box(f"Collar{i}", (11, 20, 11), size=(5, 2, 5), paint=b.metal(BRASS)),
            Box(f"Cap{i}", (11, 24, 11), size=(5, 2, 5), paint=b.metal(BRASS)),
        ]))
    for i in range(5):
        parts.append(Box(f"Bar{i}", (0, 29, 4 * i - 8), size=(20, 2, 2),
                         paint={"top": grate(), "*": b.plain(GRAPHITE, 1)}))
    return parts


def colours_for(fluid):
    return LIQUIDS.get(fluid, (RED, BRASS) if fluid == "Lava" else (TEAL, TEAL))


@b.painter
def liquid(face, w, h, seed, fluid, offset):
    """Eight rows of travelling highlights, continuous across the segments of each jet."""
    x, y = px.grid(w, h)
    row = (y + offset) % 8
    ramp, shine = colours_for(fluid)
    t = np.where(x == 0, 2, np.where(x == w - 1, 0, 1))
    img = px.image(ramp, np.where((row + x) % 4 == 1, t + 1, t))
    if fluid == "Lava":
        img[(row - x) % 4 <= 1, :3] = COPPER(3)
    img[(row + x) % 8 < 2, :3] = shine(4 if fluid == "Lava" else 3)
    img[(row == 5) & (x == 0), :3] = BRASS(4) if fluid == "Lava" else IVORY(3)
    return img


@b.painter
def eddy(face, w, h, seed, fluid):
    """Stepped arcs of light turn around the opening beneath the grate."""
    x, y = px.grid(w, h)
    dx, dy = x + .5 - w / 2, y + .5 - h / 2
    radius = np.hypot(dx, dy)
    line = np.mod(radius - np.arctan2(dy, dx) * (3 / np.pi), 3)
    ramp, shine = colours_for(fluid)
    img = px.image(ramp, np.where(line > 1, 1, 2))
    img[line < .6, :3] = shine(4 if fluid == "Lava" else 3)
    img[radius < 2, :3] = GRAPHITE(0)
    img[radius > w / 2, 3] = 0
    return img


def sight_glasses(parts, fluid, draining, tracks):
    """Slide the liquid past fixed graduations during the transfer."""
    dry, wet = glass(""), glass(fluid)

    def film(face, w, h):
        return np.vstack([layer(face, w + 4, h // 2 + 2)[1:-1, 3:-1] for layer in (dry, wet)])

    model = Model(parts)
    paint = {"front": film, "back": film, "*": b.solid(GRAPHITE, 0)}
    for i in range(4):
        name = f"Level{i}"
        pane = model.find(f"Side{i}Glass")
        width, height = pane.size[0] - 4, pane.size[1] - 2
        model.find(f"Side{i}").add(Box(name, (1, pane.pos[1], pane.pos[2] + .1),
                                       size=(width, height, 1), paint=paint, slides=height))
        slide = []
        for row in range(height + 1):
            time = 15 + round(30 * row / height) if row else 0
            slide.append({"time": time, "delta": {"x": 0, "y": height - row if draining else row}})
        tracks[name] = anim._track(slide=slide)


def splash(parts, fluid, tracks):
    """Two staggered rings of droplets kick up from the canister at the handoff."""
    colours = ((COPPER, 3), (BRASS, 4), (RED, 3)) if fluid == "Lava" else ((TEAL, 2), (TEAL, 3), (TEAL, 1))
    if fluid in LIQUIDS:
        base, shine = colours_for(fluid)
        colours = ((base, 2), (shine, 3), (base, 1))
    glints = [b.solid(ramp, tone) for ramp, tone in colours]
    for i in range(20):
        angle = i * np.pi / 10
        dx, dz = np.cos(angle), np.sin(angle)
        radius = 3 if i % 2 else 5
        name = f"Splash{i}"
        parts.append(Box(name, (dx * radius, 6.9, dz * radius), size=(1, 1, 1), hidden=True,
                         paint=glints[i % 3], shading="fullbright"))
        start = 45 + i % 3
        speed = .42 + .03 * (i % 5)
        up = .65 + .11 * ((3 * i) % 6)
        positions = [anim._offset(start + t, (dx * speed * t, up * t - .14 * t * t, dz * speed * t))
                     for t in (0, 2, 4, 6, 8, 10)]
        visible = anim._seen([(0, False), (start, True), (start + 11, False)], 60)
        tracks[name] = anim._track(visible=visible, position=positions)


def flow(parts, fluid, draining):
    """A 60-frame stroke with a handoff at frame 45. No changes to the server's fluid state."""
    cycle = {"formatVersion": 1, "duration": 60, "holdLastKeyframe": True, "nodeAnimations": {}}
    tracks = cycle["nodeAnimations"]
    sight_glasses(parts, fluid, draining, tracks)

    def seen(start, stop):
        return anim._seen([(0, False), (start, True), (stop, False)], 60)

    def jet(name, x, z, top, width, depth, segments, length, start):
        # A staggered leading and trailing edge lets gravity carry the last of the liquid down.
        for i in range(segments):
            tag = name + str(i)
            paint = liquid(fluid, i * length)
            parts.append(Box(tag, (x, top - (i + .5) * length, z), size=(width, length, depth),
                             paint=paint, hidden=True, slides=8, shading="fullbright"))
            track = anim.sliding({tag: (40, 8)}, {})["nodeAnimations"][tag]
            track["shapeVisible"] = seen(start + 2 * i, 45 - 2 * (segments - i - 1))
            tracks[tag] = track

    if draining:
        # Pour through real gaps between the steel bars, clear of the canister above.
        jet("Middle", 0, 2, 29, 4, 2, 2, 5, 11)
        jet("Left", -5, -2, 29, 2, 2, 2, 5, 16)
        jet("Right", 5, -2, 29, 2, 2, 2, 5, 18)
        parts.append(Box("Eddy", (0, 18.75, 0), size=(14, 1, 14), hidden=True,
                         paint={"top": eddy(fluid), "*": b.solid(colours_for(fluid)[0], 1)}))
        turns = anim.turns({"Eddy": ("y", 1)})["nodeAnimations"]["Eddy"]
        turns["shapeVisible"] = seen(14, 49)
        tracks["Eddy"] = turns
    else:
        # The belt and depot are both seven texels below this block. End inside the canister.
        jet("Pour", 0, 0, 12, 3, 3, 2, 5, 14)
        lift = [(0, 0), (5, .5), (10, 2.5), (13, 3), (45, 3), (49, 2.5), (54, .5), (59, 0)]
        tracks["Nozzle"] = anim._track(position=[anim._offset(t, (0, dy, 0)) for t, dy in lift])
        parts.append(Box("Drop", (0, 10.75, 0), size=(2, 2, 2), paint=liquid(fluid, 0), hidden=True))
        fall = [anim._offset(44 + i, (0, -7 * (i / 8) ** 2, 0)) for i in range(9)]
        tracks["Drop"] = anim._track(visible=seen(44, 52), position=fall)
        splash(parts, fluid, tracks)
    return cycle


def hitboxes(draining):
    # Keep the fluid effects out of collision. Only the grate supports an item from above.
    def square(radius, bottom, top):
        return ((-radius, bottom, -radius), (radius, top, radius))

    if draining:
        boxes = [square(14, 0, 19), square(15, 2, 5), square(14, 25, 28), square(15, 28, 30)]
        boxes.extend(((x - 2.5, 19, z - 2.5), (x + 2.5, 25, z + 2.5))
                     for x in (-11, 11) for z in (-11, 11))
        centre, inside = 16, 13
    else:
        boxes = [square(6, 9, 15), square(9, 15, 16), square(13, 16, 27),
                 square(14, 27, 30), square(8, 30, 32)]
        centre, inside = 18, 12
    for lo, hi in ((-16, -inside), (inside, 16)):
        boxes.append(((-5, centre - 4, lo), (5, centre + 4, hi)))
        boxes.append(((lo, centre - 4, -5), (hi, centre + 4, 5)))
    return hitbox_json(boxes)


def station(name, make):
    key = "Kinetic_" + name
    draining = name == "Item_Drain"
    base = f"{FOLDER}/{name}"
    states = {}

    def texture(state):
        suffix = "_" + state if state else ""
        return [{"Texture": f"{base}{suffix}.png", "Weight": 1}]

    body = Model(make(""))
    body.pack()
    b.write_report(key, body, px.KINETIC + ACCENTS)
    b.write_small_json(COMMON / f"{base}.blockymodel", body.to_json())
    save_png(body.texture, COMMON / texture("")[0]["Texture"])
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitboxes(draining))
    working = f"{base}_Filling.blockymodel"
    motion = f"{base}_Filling.blockyanim"
    mesh = animation = None
    for fluid in ("Water", "Lava", *LIQUIDS):
        idle = Model(make(fluid))
        idle.pack()
        b.write_report(key + "_" + fluid, idle, px.KINETIC + ACCENTS)
        assert body.to_json() == idle.to_json()
        save_png(idle.texture, COMMON / texture(fluid)[0]["Texture"])
        states[fluid] = {"CustomModelTexture": texture(fluid)}

        state = "Filling" + fluid
        parts = make(fluid)
        stroke = flow(parts, fluid, draining)
        active = Model(parts)
        active.pack()
        b.write_report(key + "_" + state, active, px.KINETIC + ACCENTS)
        assert len(list(active._walk())) <= 143
        if mesh is None:
            mesh, animation = active.to_json(), stroke
            b.write_small_json(COMMON / working, mesh)
            write_json(COMMON / motion, animation)
        else:
            assert mesh == active.to_json() and animation == stroke
        save_png(active.texture, COMMON / texture(state)[0]["Texture"])
        states[state] = {
            "CustomModel": working, "CustomModelTexture": texture(state),
            "CustomModelAnimation": motion, "CustomModelAnimationSpeed": 1, "Looping": False,
        }

    item = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Logistics"], "Tags": {"Infinite": ["FluidPort"]},
        "Icon": f"Icons/ItemsGenerated/{key}.png",
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, body, miniature=not draining),
        "Recipe": {
            "Input": [
                {"ItemId": "Kinetic_Fluid_Tank", "Quantity": 1},
                {"ItemId": "Ingredient_Bar_Iron", "Quantity": 2} if draining else
                {"ItemId": "Ingredient_Leather_Light", "Quantity": 1},
            ],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "CustomModel": base + ".blockymodel", "CustomModelTexture": texture(""), "HitboxType": key,
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#123D8F",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"KineticItemDrain" if draining else "KineticSpout": {}}},
            "State": {"Definitions": states},
        },
    }
    if draining:
        item["BlockType"].update(InteractionHint="kinetic.interactionHints.itemDrain",
                                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Kinetic_UseDrain"}]}})
    else:
        item["BlockType"].update(InteractionHint="kinetic.interactionHints.tank",
                                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticTankUse"}]}})
    save_png(b.render_icon(body, yaw=-36, pitch=29 if draining else -14), COMMON / item["Icon"])
    write_json(ITEMS / f"Items/Infinite/{key}.json", item)


def build_filling():
    seed = b._made[0]
    try:
        station("Spout", spout)
        station("Item_Drain", drain)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_filling()
