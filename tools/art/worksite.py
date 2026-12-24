"""Shop hardware, service hatches and low-profile lighting for both building ranges."""

import json

import architecture as a
import build as b
from infinite_art import anim, pixel as px
from infinite_art.model import Box, Model, Node, hitbox_json, quat, write_json

SHOP = {
    "Lacquer": (px.RED, px.GRAPHITE, px.BRASS, "Ingredient_Crystal_Red"),
    "Gilt": (px.BRASS, px.GRAPHITE, px.COPPER, "Ingredient_Bar_Gold"),
    "Porcelain": (px.IVORY, px.COBALT, px.BRASS, "Ingredient_Crystal_Cyan"),
}
SITE = {
    "Marine": (px.DEEP_TEAL, px.FRAME, px.PEARL, "Circuitry_Ingot_Arc_Alloy"),
    "Violet": (px.VIOLET, px.FRAME, px.PEARL, "Circuitry_Ingot_Electrum"),
    "Jade": (px.EMERALD, px.FRAME, px.PEARL, "Circuitry_Ingot_Carbide"),
}
FOLDER = "Blocks/Infinite/{}/Fittings/"


def profiles(body, trim, band):
    pieces = []
    for idx, (y, h, w, ramp) in enumerate(((29, 6, 6, body), (17, 2, 2, trim), (6, 4, 4, band))):
        half = w // 2
        pieces += [a.shape(f"West{idx}", ((half - 16) / 2, y, 0), (16 + half, h, w), ramp),
                   a.shape(f"North{idx}", (0, y, -8 - half / 2), (w, h, 16 - half), ramp)]
    for i, (x, z) in enumerate(((-13, 0), (0, -13), (0, 0))):
        pieces.append(a.shape(f"Foot{i}", (x, 1.5, z), (6, 3, 6), band))
        pieces.append(a.shape(f"Post{i}", (x, 14.5, z), (3, 23, 3), trim))
    yield "Corner_Rail", pieces, [((-16, 0, -3), (3, 32, 3)), ((-3, 0, -16), (3, 32, -3))]

    pieces = []
    for i, s in enumerate((-1, 1)):
        pieces += [a.shape(f"Mount{i}", (s * 12, 16 + s * 14.5, 0), (8, 3, 10), trim),
                   a.shape(f"Rivet{i}", (s * 12, 16 + s * 12, 0), (6, 2, 9), band)]
    web = Node("Truss", (0, 16, 0), quat("z", -45))
    web.add(a.shape("Web", (0, 0, 0), (4, 34, 4), trim))
    for i, s in enumerate((-1, 1)):
        web.add(a.shape(f"Face{i}", (0, 0, s * 3), (6, 33, 2), body),
                a.shape(f"Bolt{i}", (0, 0, s * 4.5), (4, 5, 1), band))
    pieces.append(web)
    yield "Brace", pieces, [((max(-16, x - 4), x + 16, -5), (min(16, x + 12), x + 24, 5))
                             for x in range(-16, 16, 8)]

    pieces = []
    for i, s in enumerate((-1, 1)):
        pieces += [a.shape(f"Edge{i}", (s * 14, 29, 0), (4, 6, 32), body),
                   a.shape(f"Sill{i}", (0, 29, s * 14), (24, 6, 4), trim),
                   a.shape(f"Tie{i}", (0, 27, s * 7), (24, 2, 2), band)]
    for i in range(6):
        pieces.append(a.shape(f"Web{i}", (-10 + i * 4, 30, 0), (2, 4, 24), body))
    yield "Grate", pieces, [((-16, 26, -16), (16, 32, 16))]


def light(mod, body, trim, band, lit):
    pieces = [a.shape("Base", (0, 16, -14), (32, 10, 4), trim),
              a.shape("Reflector", (0, 16, -11.5), (26, 8, 1), band)]
    for i, s in enumerate((-1, 1)):
        pieces += [a.shape(f"Cap{i}", (14.5 * s, 16, -10), (3, 8, 4), body),
                   a.shape(f"Screw{i}", (14.5 * s, 16, -7.5), (1, 2, 1), band),
                   a.shape(f"Fin{i}", (0, 16 + 4.5 * s, -10), (28, 1, 4), body)]
    tone = (px.IVORY if mod == "Kinetic" else px.PEARL) if lit else trim
    for i in range(6):
        panel = a.led if lit else a.shape
        pieces.append(panel(f"Lens{i}", (i * 4 - 10, 16, -9.5), (3, 6, 3), tone, 3 if lit else 2))
    return Model(pieces)


def section(body, trim, band, floor):
    def piece(name, x, y, z, width, height, depth, ramp):
        if floor:
            return a.shape(name, (x, 29 - z, 16 - y), (width, depth, height), ramp)
        return a.shape(name, (x, y, z), (width, height, depth), ramp)

    parts = [piece("Reel", 0, 30.5, 0, 32, 3, 6, body),
             piece("Lip", 0, 28.5, 0, 32, 1, 6, band)]
    for i, s in enumerate((-1, 1)):
        parts += [piece(f"Track{i}", s * 15, 14, 0, 2, 28, 4, trim),
                  piece(f"Liner{i}", s * 13.5, 14, 0, 1, 28, 3, band)]
    for i in range(7):
        slat = Node(f"Leaf{i}")
        slat.add(piece(f"Shutter{i}", 0, i * 4 + 2.5, 0, 26, 3, 2, body),
                 piece(f"Hinge{i}", 0, i * 4 + .5, 0, 26, 1, 2, trim if i else band))
        if i in (0, 3):
            for j, s in enumerate((-1, 1)):
                slat.add(piece(f"Latch{i}_{j}", 0, i * 4 + 2.5, s * 1.5, 10, 1, 1, band))
        parts.append(slat)
    return Model(parts)


def roll(floor, opened):
    tracks = {}
    for i in range(7):
        stop = 16 - 2 * i
        limit = 28 - 4 * i
        # Every leaf travels at the same speed until it disappears into the reel.
        keys = [(0, 0), (1, .5), (3, 2), (stop, limit), (18, limit)]
        if not opened:
            keys = [(18 - t, n) for t, n in reversed(keys)]
        tracks[f"Leaf{i}"] = anim._track(
            position=[anim._offset(t, (0, 0, -n) if floor else (0, n, 0)) for t, n in keys])
        names = [f"Shutter{i}", f"Hinge{i}"]
        if i in (0, 3):
            names.extend([f"Latch{i}_0", f"Latch{i}_1"])
        for name in names:
            at_lip = stop - 1 if name.startswith("Latch") else stop
            visible = [(0, True), (at_lip, False)] if opened else [(0, False), (19 - at_lip, True)]
            tracks[name] = anim._track(visible=anim._seen(visible, 19))
    return {"formatVersion": 1, "duration": 19, "holdLastKeyframe": True, "nodeAnimations": tracks}


def shutters(root, mod, floor):
    folder = FOLDER.format(mod)
    name = mod + ("_Floor_Hatch" if floor else "_Service_Shutter")
    opened = name + "_Open"
    bounds = [((-16, 26, -16), (16, 32, -12))] if floor else [((-16, 28, -3), (16, 32, 3))]
    for x in (-16, 13):
        bounds.append(((x, 26, -12), (x + 3, 32, 16)) if floor else ((x, 0, -2), (x + 3, 28, 2)))
    write_json(root / f"Server/Item/Block/Hitboxes/Infinite/{opened}.json", hitbox_json(bounds))
    states = {}
    for key in ("Closed", "Open"):
        path = folder + name + "_" + key + ".blockyanim"
        b.write_small_json(root / "Common" / path, roll(floor, key == "Open"))
        states[key] = {"CustomModelAnimation": path, "CustomModelAnimationSpeed": 1, "Looping": False}
    states["Open"]["HitboxType"] = opened
    states["Manual"] = dict(states["Open"])
    return states


def build(mod, families, added):
    saved = b._made[0]
    try:
        a.build_set(mod, added)
        root = getattr(b, mod.upper())
        folder = FOLDER.format(mod)
        travel = [shutters(root, mod, floor) for floor in (False, True)]
        for i, (theme, (body, trim, band, _)) in enumerate((families | added).items()):
            b._made[0] = 44600 + i * 500
            base = f"{mod}_{theme}_"
            stock = base + "Casing"
            extra = {"Corner_Rail": (base + "Railing", 1), "Brace": (base + "Girder", 2), "Grate": (a.IRON, 3)}
            for tag, parts, bounds in profiles(body, trim, band):
                item, qty = extra[tag]
                materials = [(item, 1)] if tag != "Grate" else [(stock, 1), (item, 1)]
                a.block(base + tag, Model(parts), materials, qty, bounds, building=True)
            key = base + "Strip_Light"
            name = key.split("_", 1)[1] + "_Lit"
            on = light(mod, body, trim, band, True)
            on.pack()
            b.write_report(key + "_Lit", on, getattr(px, mod.upper()))
            on.save(root / "Common" / folder / (name + ".blockymodel"), root / "Common" / folder / (name + ".png"))
            state = {"CustomModel": folder + name + ".blockymodel",
                     "CustomModelTexture": [{"Texture": folder + name + ".png", "Weight": 1}],
                     "Light": {"Color": "#DB8" if mod == "Kinetic" else "#9DD"}}
            a.block(key, light(mod, body, trim, band, False), [(stock, 1), ("Ingredient_Crystal_Cyan", 1),
                    (a.COPPER_BAR, 1)], 4, [((-16, 11, -16), (16, 21, -7))], states={"On": state, "Manual": dict(state)},
                    component="InfiniteFixture", building=True)
            for floor, tag in enumerate(("Service_Shutter", "Floor_Hatch")):
                bounds = [((-16, 26, -16), (16, 32, 16))] if floor else [((-16, 0, -3), (16, 32, 3))]
                a.block(base + tag, section(body, trim, band, floor), [(stock, 2), (a.IRON, 1), (a.COPPER_BAR, 1)],
                        2, bounds, states=travel[floor], component="InfiniteFixture", building=True)
    finally:
        b._made[0] = saved


def build_kinetic_fittings():
    build("Kinetic", a.WORKSHOP, SHOP)


def pressure_plate(theme, body, trim, band, down):
    # The two runners frame an independently sprung tread. Its lamps show the switch position.
    top = 2 if down else 3
    parts = [a.shape("Base", (0, .5, 0), (30, 1, 30), trim),
             Box("Tread", (0, (top + 1) / 2, 0), size=(22, top - 1, 26),
                 paint=a.casing(body, trim, band, theme))]
    for i, sign in enumerate((-1, 1)):
        side = 13 * sign
        parts.append(a.shape(f"Guide{i}", (side, 1.5, 0), (3, 1, 28), band))
        for j, along in enumerate((-10, 10)):
            parts.append(a.shape(f"Fastener{i}{j}", (side, 2.5, along), (2, 1, 2), trim))
        for j, along in enumerate((-4, 0, 4)):
            lamp = a.led if down else a.shape
            parts.append(lamp(f"Contact{i}{j}", (side, 2.5, along), (2, 1, 3),
                              px.PEARL if down else trim, 4 if down else 1))
        for j, along in enumerate((7, 10)):
            parts.append(a.shape(f"Grip{i}{j}", (0, top + .5, sign * along), (16, 1, 1), trim))
    return Model(parts)


def build_pressure_plates():
    """Rebuild just the Circuitry switches without touching other worksite hardware."""
    saved = b._made[0]
    try:
        folder = FOLDER.format("Circuitry")
        root = b.CIRCUITRY
        for i, (theme, (body, trim, band, _)) in enumerate((a.FACTORY | SITE).items()):
            b._made[0] = 51000 + i * 100
            key = "Circuitry_" + theme + "_Pressure_Plate"
            stock = "Circuitry_" + theme + "_Casing"
            name = key.split("_", 1)[1] + "_Pressed"
            pressed = pressure_plate(theme, body, trim, band, True)
            pressed.pack()
            b.write_report(key + "_Pressed", pressed, px.CIRCUITRY)
            pressed.save(root / "Common" / folder / (name + ".blockymodel"),
                         root / "Common" / folder / (name + ".png"))
            state = {"CustomModel": folder + name + ".blockymodel",
                     "CustomModelTexture": [{"Texture": folder + name + ".png", "Weight": 1}]}
            a.block(key, pressure_plate(theme, body, trim, band, False), [(stock, 2)],
                    bounds=[((-15, 0, -15), (15, 4, 15))], turn=None,
                    states={"Pressed": state}, component="CircuitryPressurePlate", building=True)
            item = root / f"Server/Item/Items/Infinite/{key}.json"
            data = json.loads(item.read_text(encoding="utf-8"))
            data["BlockType"]["Support"] = {"Down": [{"FaceType": "Full"}]}
            write_json(item, data)
    finally:
        b._made[0] = saved


def build_circuitry_fittings():
    build("Circuitry", a.FACTORY, SITE)
    build_pressure_plates()


if __name__ == "__main__":
    build_kinetic_fittings()
    build_circuitry_fittings()
