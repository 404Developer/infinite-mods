"""Low-profile insulated wiring, a four-strand trunk, and three channel readers."""
import itertools
import numpy as np

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import CARBON, CERAMIC, SCARLET

ROOT = b.SIGNALS
DIR = "Blocks/Infinite/Signals/Channels/"
OUT = ROOT / "Common" / DIR
NAMES = ["White","Orange","Magenta","Light_Blue","Yellow","Lime","Pink","Gray","Light_Gray","Cyan","Purple","Blue","Brown","Green","Red","Black"]
COLOURS = ["e1edf3","fc7620","c233c0","54b9ff","ffd436","8ce849","ff8fac","536474","a8b7bf","17c7c6","8957ed","2750e1","ab6438","199458","fa1235","1a1924"]
# Crystal combinations are unique, even where two neighbouring colours share a primary.
DYES = ("White", "Red Yellow", "Purple Pink", "Blue White", "Yellow", "Green Yellow",
        "Pink", "Blue Red Green", "White Blue Red", "Cyan", "Purple", "Blue",
        "Red Green", "Green", "Red", "Blue Red")


def jacket(name, rgb):
    base = np.array([int(rgb[i:i+2], 16) for i in (0, 2, 4)])
    def hex_at(gain, lift=0):
        return "#" + "".join(f"{v:02x}" for v in np.clip((base * gain + lift).astype(int), 0, 255))
    return px.Ramp(name, [hex_at(.44), hex_at(.71), hex_at(1), hex_at(1.28, 6), hex_at(1.25, 26)], 2)


STRIPES = tuple(jacket(*pair) for pair in zip(NAMES, COLOURS))
BANDS = [STRIPES[i] for i in (14, 4, 5, 3)]
PALETTE = px.SIGNALS + STRIPES


@b.spatial
def coil(face, w, h, where, seed, index):
    x, y, z = where.transpose(2, 0, 1)
    band = np.floor(y - 4).astype(int)
    tones = np.choose(band % 3, [0, 1, 2]) + ((x > 1) & (x < 5)) + ((z < -1) & (z > -5))
    img = px.image(STRIPES[index], tones)
    if index < 0:
        for i, color in enumerate(BANDS):
            take = band // 3 % 4 == i
            img[take, :3] = color.map(tones[take])
    img[np.hypot(x, z) < 5, :3] = CARBON(2)
    return img


def reel(index):
    rim = sh.ring(24, 8)
    cap = b.reel_cap()
    gasket = b.solid(CARBON, 1)
    copper = STRIPES[index] if index >= 0 else CERAMIC
    parts = sh.slab("Bottom", rim, 1, 3, cap)
    parts += sh.slab("BottomGasket", rim, 3, 4, gasket)
    parts += sh.slab("Coil", sh.ring(20, 8), 4, 19, coil(index))
    parts += sh.slab("TopGasket", rim, 19, 20, gasket)
    parts += sh.slab("Top", rim, 20, 23, cap)
    parts.extend([
        Box("End", (9, 14.5, 8), size=(3, 3, 10), paint=b.shell(copper, 2)),
        Box("Sleeve", (9, 14.5, 13.5), size=(5, 5, 3), paint=b.shell(CARBON, 2)),
        Box("Plug", (9, 14.5, 16), size=(5, 3, 2), paint=b.shell(CERAMIC, 3)),
        Box("Pin", (9, 14.5, 17.5), size=(3, 1, 1), paint=b.solid(copper, 3))])
    return Model(parts)


@b.painter
def strand(face, w, h, seed, index, live, mask=None):
    """Six wide for a straight handoff to standard wire, even on vertical bends."""
    color = STRIPES[index]
    img = px.fill(w, h, CARBON, 1)
    def stripe(lines):
        if index < 0:
            for lane, band in enumerate(BANDS, 1):
                lines[:, lane, :3] = band(3 if live else 1)
        else:
            lines[:, 1:5, :3] = color(3 if live else 1)
            lines[:, 2:4, :3] = color(4 if live else 2)
            if live:
                lines[:, 2:4, :3] = SCARLET(4)

    if mask is None:
        stripe(img if w == 6 else img.transpose(1, 0, 2))
    else:
        stripe(img[1:5])
        for i in range(4):
            if mask & (1 << i):
                stripe(np.rot90(img, i)[:1])
        if index < 0 and mask not in (5, 10):
            img[2:4, 2:4, :3] = CERAMIC(5 if live else 1)
        if mask == 10:
            stripe(img.transpose(1, 0, 2))
    return img


def wire_sheet(index, live):
    skin = {"top": strand(index, live), "*": b.solid(CARBON, 2)}
    centers = [Box("Core", (0, 1, 0), size=(6, 2, 6), shading="fullbright",
                   paint={**skin, "top": strand(index, live, mask)}) for mask in range(16)]
    arms = b.cable_ends(6, 6, skin)
    bends = []
    for label, x, z in b.SIGNAL_SIDES:
        faces = ("left", "right") if x else ("front", "back")
        colour = {**skin, **dict.fromkeys(faces, skin["top"])}
        bends.append([Box(label, (x * 15, 18, z * 15), size=(2, 32, 6) if x else (6, 32, 2),
                          paint=colour, shading="fullbright")])
    sheet = Model(centers + [box for side in arms + bends for box in side])
    sheet.pack()
    return sheet, centers, arms, bends


def look(mesh, texture, hit):
    return {"CustomModel": DIR + mesh + ".blockymodel",
            "CustomModelTexture": [{"Texture": DIR + texture + ".png", "Weight": 1}], "HitboxType": hit}


def make_item(part, held, ingredients, count, components, base, variants, hint=None):
    key = "Signals_" + part
    held.pack()
    b.write_report(key, held, PALETTE)
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(held, yaw=-28, pitch=45 if hint else 26), ROOT / "Common" / icon)
    data = {"TranslationProperties": {p: f"signals.items.{key}.{p.lower()}" for p in ("Name", "Description")},
            "Categories": ["Infinite.Signals"], "Icon": icon, "PlayerAnimationsId": "Block",
            **b.held_item(ROOT, key, held),
            "IconProperties": {"Scale": .60, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
            "Recipe": {"Input": [{"ItemId": item, "Quantity": qty} for item, qty in ingredients],
                       "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
                       "OutputQuantity": count},
            "BlockType": {"Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
                          "VariantRotation": "NESW" if hint else "Pipe", "BlockSoundSetId": "Metal",
                          "BlockParticleSetId": "Metal", "ParticleColor": "#3A4B60",
                          "Gathering": {"Breaking": {"GatherType": "Benches"}},
                          "BlockEntity": {"Components": components},
                          **base, "State": {"Definitions": {}}}}
    if hint:
        data["BlockType"].update(InteractionHint="signals.interactionHints." + hint,
                                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Signals_Switch"}]}})
    b.write_small_json(ROOT / f"Server/Item/Items/Infinite/{key}.json", data)
    b.edit_item_of_many_states(ROOT, key, lambda block: block["State"].update(Definitions=variants))


def cables():
    layouts = {}
    for i in range(-1, 16):
        name = "Bundled_Wire" if i < 0 else "Insulated_" + NAMES[i]
        variants = {}
        for lit in (False, True):
            sheet, centers, arms, bends = wire_sheet(i, lit)
            texture = name + ("_Live" if lit else "_Dark")
            assert not px.off_palette(sheet.texture, PALETTE)
            save_png(sheet.texture, OUT / f"{texture}.png")
            for mask, rise in itertools.product(range(16), repeat=2):
                if rise & ~mask:
                    continue
                suffix = f"{mask}Up{rise}" if rise else str(mask)
                label = "Lane" + suffix
                model = b.wire_variant(sheet, arms, bends, mask, rise, centers)
                if label not in layouts:
                    layouts[label] = model.to_json()
                    b.write_small_json(OUT / f"{label}.blockymodel", layouts[label])
                    assert model.seams() == ([], [])
                else:
                    assert layouts[label] == model.to_json()
                variants[("Live" if lit else "Dark") + suffix] = look(label, texture, "Signals_Wire_" + suffix)
        if i < 0:
            ingredients = [("Signals_Insulated_" + NAMES[k], 1) for k in (14, 4, 5, 3)]
            config = {"Bundled": True}
        else:
            ingredients = [("Signals_Wire", 4), ("Ingredient_Fibre", 1)]
            ingredients += [("Ingredient_Crystal_" + dye, 1) for dye in DYES[i].split()]
            config = {"Channel": i + 1}
        make_item(name, reel(i), ingredients, 4, {"InfiniteSignalPart": config}, variants.pop("Dark0"), variants)

# Seven pixel-wide symbols, oriented to read from the output side.
SIGNS = {"A": (14, 17, 17, 31, 17, 17, 17), "O": (14, 17, 17, 17, 17, 17, 14),
         "X": (17, 17, 10, 4, 10, 17, 17)}


@b.painter
def faceplate(face, w, h, seed, name, mode, bits):
    img = px.fill(w, h, CARBON, 1)
    px.inset(img, CARBON, 0, 0, w - 1, h - 1, 0, 4)
    # A four colour index strip distinguishes a bus socket from a standard terminal.
    def port(image, lit):
        px.rect(image, CARBON, 4, 7, 0, 14, 4)
        for i, band in enumerate(BANDS):
            px.rect(image, band, 3 if lit else 1, 7 + i * 2, 0, 8 + i * 2, 3)
    if name == "Ribbon_Display":
        port(img, bits > 0)
        for i in range(4):
            x = 2 + 5 * i
            ramp = STRIPES[(mode - 1) * 4 + i]
            on = bool(bits & (1 << i))
            px.rect(img, ramp, 2, x, 6, x + 2, 8)
            px.rect(img, ramp, 4 if on else 0, x, 10, x + 2, 15)
            if on:
                px.rect(img, CERAMIC, 5, x, 10, x + 2, 11)
            px.rect(img, CERAMIC if i + 1 == mode else CARBON, 3, x, 18, x + 2, 19)
    elif name == "Channel_Tap":
        port(img, bits)
        band = STRIPES[mode - 1]
        for row, half in enumerate((4, 5, 5, 5, 5, 5, 5, 4)):
            px.rect(img, band, 2 if row < 6 else 1, 11 - half, 6 + row, 10 + half, 6 + row)
        px.rect(img, CERAMIC, 3, 7, 7, 9, 7)
        for j in range(4):
            tone = CERAMIC if mode - 1 & (1 << j) else CARBON
            px.rect(img, tone, 4 if tone is CERAMIC else 1, 4 + 4 * j, 10, 5 + 4 * j, 11)
        for j in range(4):
            px.rect(img, SCARLET, 4 if bits else 1, 7 + j, 15 + j, 14 - j, 15 + j)
        px.rect(img, SCARLET, 4 if bits else 1, 10, 19, 11, 21)
    else:
        port(np.rot90(img), bits & 1)
        port(np.rot90(img, 3), bits & 2)
        port(np.rot90(img, 2), bits & 4)
        sign = SIGNS["AOX"[(mode - 1) % 3]]
        for y, row in enumerate(sign, 5):
            for x in range(5):
                if row & (16 >> x):
                    px.put(img, CERAMIC, 5, 8 + x, y)
        if mode > 3:
            px.rect(img, SCARLET, 4, 8, 3, 12, 3)
        for j in range(3):
            px.rect(img, SCARLET if bits & 4 else CARBON, 4, 8 + j, 13 + j, 13 - j, 13 + j)
    return img


def plate(name, mode, bits):
    form = sh.rounded(26, 26, (2, 1))
    skin = b.shell(CARBON, 3)
    parts = sh.slab("Foot", form, 0, 2, skin)
    parts.extend(sh.slab("Lip", form, 2, 3, b.shell(CERAMIC, 2)))
    parts.append(Box("Screen", (0, 3.5, 0), size=(22, 1, 22), shading="fullbright",
                     paint={"top": faceplate(name, mode, bits), "*": b.solid(CARBON, 1)}))
    for label, x, z in b.SIGNAL_SIDES:
        if name == "Ribbon_Display" and z != -1:
            continue
        if name == "Channel_Tap" and x or name == "Bundled_Gate" and z == -1:
            continue
        shape = (3, 2, 6) if x else (6, 2, 3)
        terminal = b.cable_skin(5 if bits else 2) if name == "Channel_Tap" and z == 1 else {
            "top": strand(-1, False), "*": b.solid(CARBON, 2)}
        parts.append(Box(label, (14.5 * x, 1, 14.5 * z), size=shape, paint=terminal, shading="fullbright"))
    return Model(parts)


def readers():
    for name, hint, component, modes, levels, ingredient in (
        ("Channel_Tap", "channel", {"InfiniteSignalPart": {"Tap": True, "Channel": 1}}, 16, 2, "Signals_Wire"),
        ("Ribbon_Display", "bank", {"InfiniteSignalPart": {"Ribbon": True}}, 4, 16, "Signals_Lamp"),
        ("Bundled_Gate", "operation", {"InfiniteSignalLogic": {"Kind": 26}}, 6, 8, "Signals_AND"),
    ):
        shape = base = None
        variants = {}
        for mode, bits in itertools.product(range(1, modes + 1), range(levels)):
            state = (("On" if bits else "Off") + str(mode) if name == "Channel_Tap"
                     else ("Bank" if name == "Ribbon_Display" else "Mode") + f"{mode}_{bits}")
            texture = name + "_" + state
            model = plate(name, mode, bits)
            model.pack()
            if shape is None:
                shape = model.to_json()
                b.write_small_json(OUT / f"{name}.blockymodel", shape)
                hitboxes = [((-13, 0, -13), (13, 4, 13))]
                for block in model.nodes:
                    if block.name in ("N", "E", "S", "W"):
                        p, r = np.array(block.pos), np.array(block.extent) * .5
                        hitboxes.append((tuple(p - r), tuple(p + r)))
                write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/Signals_{name}.json", hitbox_json(hitboxes))
                base = state
            else:
                assert shape == model.to_json()
            assert not px.off_palette(model.texture, PALETTE)
            save_png(model.texture, OUT / f"{texture}.png")
            variants[state] = look(name, texture, "Signals_" + name)
        held = plate(name, 1, 0)
        make_item(name, held, [("Signals_Bundled_Wire", 1), (ingredient, 1), ("Ingredient_Bar_Iron", 1)],
                  1, component, variants.pop(base), variants, hint)


def build_channels():
    seed = b._made[0]
    try:
        b._made[0] = 32010
        cables()
        readers()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_channels()
