"""Build the filtered mechanical pipe with python tools/art/filtered_pipe.py."""

import json

import build as b
import kinetic_pipes as pipe
from industrial_fluids import GLYPHS, LIQUIDS, PORTABLE, ACCENTS
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL


ITEM = "Kinetic_Filtered_Fluid_Pipe"
ITEMS = pipe.SERVER / "Items/Infinite"
FOLDER = pipe.FOLDER + "/Filtered"
MODES = {"Any": IVORY, "Water": TEAL, "Lava": RED, "Sample": PORTABLE["Sample"][0]}


@b.painter
def casing(face, w, h, seed):
    """Red housing with folded brass corners around the six cartridge seats."""
    img = px.fill(w, h, RED, 2)
    px.raised(img, RED, 0, 0, 15, 15)
    px.inset(img, RED, 2, 2, 13, 13)
    for x, y in ((0, 0), (13, 0), (0, 13), (13, 13)):
        px.rect(img, BRASS, 3, x, y, x + 2, y + 2)
        px.raised(img, BRASS, x, y, x + 2, y + 2)
        px.put(img, STEEL, 3, x + 1, y + 1)
    return img


@b.painter
def window(face, w, h, seed, mode):
    """A porcelain screen, a water drop or a flame distinguish settings even without colour."""
    img = px.fill(w, h, GRAPHITE, 1)
    px.inset(img, COBALT, 0, 0, 9, 9)
    if mode == "Any":
        for y in range(1, 9):
            for x in range(1, 9):
                if (x + y) % 4 == 0 or (x - y) % 4 == 0:
                    px.put(img, IVORY, 3 if y < 5 else 1, x, y)
                elif (x + y) % 4 == 1:
                    px.put(img, STEEL, 1, x, y)
    elif mode == "Sample":
        # A stoppered violet sample vial. The sleeve stays visible on a six-way joint.
        px.rect(img, BRASS, 3, 3, 1, 6, 2)
        px.rect(img, IVORY, 2, 3, 3, 6, 4)
        px.rect(img, IVORY, 3, 2, 4, 7, 8)
        px.rect(img, MODES["Sample"], 2, 3, 5, 6, 7)
        px.put(img, MODES["Sample"], 4, 3, 5)
    elif mode in LIQUIDS:
        # Contrasting markings distinguish oil grades even on a dimly lit pipe.
        colour = LIQUIDS[mode][0]
        px.rect(img, colour, 2, 1, 1, 8, 8)
        px.rect(img, colour, 3, 1, 1, 8, 2)
        px.rect(img, colour, 0, 1, 8, 8, 8)
        for y, bits in enumerate(GLYPHS[mode], 2):
            for x in range(5):
                if bits & (16 >> x):
                    px.put(img, IVORY if mode in ("CrudeOil", "HeavyOil") else GRAPHITE, 3 if mode in ("CrudeOil", "HeavyOil") else 0, x + 2, y)
    elif mode == "Water":
        for y, radius in enumerate((1, 1, 2, 3, 4, 4, 3, 2), 1):
            px.rect(img, TEAL, 2 if y < 7 else 1, 5 - radius, y, 4 + radius, y)
            px.put(img, TEAL, 0, 4 + radius, y)
        px.rect(img, TEAL, 3, 2, 5, 2, 6)
        px.put(img, IVORY, 3, 3, 4)
    else:
        for y, (lo, hi) in enumerate(((5, 5), (4, 5), (4, 6), (3, 6), (1, 8), (1, 8), (2, 7), (3, 6)), 1):
            px.rect(img, RED, 2, lo, y, hi, y)
            px.put(img, RED, 3, lo, y)
        px.put(img, RED, 3, 1, 4)
        px.put(img, RED, 3, 8, 3)
        px.put(img, RED, 2, 8, 4)
        px.rect(img, BRASS, 3, 4, 4, 4, 7)
        px.rect(img, BRASS, 4, 3, 6, 6, 8)
        px.rect(img, IVORY, 3, 4, 7, 5, 8)
    return img


def models(mode):
    """Arm geometry is independent of the setting. A coloured sleeve remains visible at six-way joints."""
    b._made[0] = 28900
    body = [Box("Housing", (0, 16, 0), size=(16, 16, 16), paint=casing())]
    plates, branches = [], []
    bezel = b.metal(BRASS, 2)
    lens = {"top": window(mode), "*": b.metal_side(COBALT, 2, 1, 1)}
    sleeve = b.metal(LIQUIDS[mode][0] if mode in LIQUIDS else MODES[mode], 2, 1, 2)
    end = {"top": pipe.socket(), "*": b.solid(GRAPHITE, 1)}
    # The long pipe wall shadows both ends. On this two-texel neck that
    # would leave only shadow between the coloured band and the brass union.
    neck = b.metal(COPPER, 2, 1, 1)
    for bit, face in enumerate(pipe.FACES):
        tag = f"Joint{bit}"
        body += pipe.orient(sh.slab(tag + "Seat", sh.rounded(14, 14), 8, 9, bezel, bottom=False), face)
        turn = {"-Z": 180, "+X": 90, "-X": -90}.get(face, 0)
        cap = Box(tag + "Screen", (0, 9.5, 0), rot=quat("y", turn), size=(10, 1, 10), paint=lens)
        plates.append(pipe.orient([cap], face))
        branches.append(pipe.orient([
            *sh.slab(tag + "Band", sh.rounded(12, 12, (2,)), 9, 11, sleeve, bottom=False),
            *sh.slab(tag + "Neck", sh.rounded(8, 8, (1,)), 11, 13, neck, bottom=False, top=False),
            *sh.slab(tag + "Union", sh.rounded(12, 12), 13, 15, bezel),
            Box(tag + "Gasket", (0, 15.5, 0), size=(10, 1, 10), paint=end),
        ], face))

    # Give every mask the same UV coordinates, including the covers on the unused faces.
    packed = Model(body + [box for variants in (plates, branches) for side in variants for box in side])
    packed.pack()
    for mask in range(64):
        parts = body.copy()
        for i in range(6):
            parts.extend(branches[i] if mask & (1 << i) else plates[i])
        visible = {id(box) for box in parts}
        model = Model(parts)
        model.placed = [p for p in packed.placed if id(p.box) in visible]
        model.texture = packed.texture
        yield model


def bounds(mask):
    boxes = [((-8, 8, -8), (8, 24, 8))]
    for bit, (axis, sign) in enumerate(pipe.PORTS):
        reach = 16 if mask & (1 << bit) else 10
        lo, hi = [-6] * 3, [6] * 3
        lo[axis], hi[axis] = sorted((sign * 8, sign * reach))
        lo[1] += 16
        hi[1] += 16
        boxes.append((tuple(lo), tuple(hi)))
    return hitbox_json(boxes)


def build():
    make_filter(ITEM, MODES, "Any")
    make_filter("Kinetic_Industrial_Filter", LIQUIDS, "CrudeOil")


def make_filter(name, modes, initial):
    item = json.loads((ITEMS / "Kinetic_Fluid_Pipe.json").read_text(encoding="utf-8"))
    item["TranslationProperties"] = {k: f"kinetic.items.{name}.{k.lower()}" for k in ("Name", "Description")}
    item["Icon"] = f"Icons/ItemsGenerated/{name}.png"
    recipe = ("Kinetic_Fluid_Pipe", "Kinetic_Plate_Bronze", "Ingredient_Crystal_Cyan" if name == ITEM else "Ingredient_Crystal_Yellow")
    item["Recipe"].update(Input=[{"ItemId": key, "Quantity": 1} for key in recipe], OutputQuantity=1)
    block = item["BlockType"]
    block.update(BlockEntity={"Components": {"KineticFluidPipe": {"Filter": initial}}})
    block.update(InteractionHint="kinetic.interactionHints.filter",
                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticTankUse"}]}})
    states = {}
    for mode in dict.fromkeys([*modes, "Sample"]):
        texture = f"{FOLDER}/{mode}.png"
        for mask, model in enumerate(models(mode)):
            if mask == 0:
                save_png(model.texture, pipe.COMMON / texture)
            if mask in (0, 48, 63):
                b.write_report(f"{name}_{mode}{mask}", model, px.KINETIC + ACCENTS)
            mesh = f"{FOLDER}/Joint{mask}.blockymodel"
            key = f"{ITEM}_{mask}"
            if mode == "Any":
                pipe.check_ports(model, mask)
                assert model.seams() == ([], []), mask
                b.write_small_json(pipe.COMMON / mesh, model.to_json())
                write_json(pipe.HITBOXES / f"{key}.json", bounds(mask))
            else:
                assert model.to_json() == json.loads((pipe.COMMON / mesh).read_text(encoding="utf-8")), (mode, mask)
            if mode == initial and mask == 48:
                item.update(b.held_item(b.KINETIC, name, model, miniature=True))
                save_png(b.render_icon(model, yaw=-34, pitch=27), pipe.COMMON / item["Icon"])
            states[mode + str(mask)] = {"CustomModel": mesh, "HitboxType": key,
                                        "CustomModelTexture": [{"Texture": texture, "Weight": 1}]}
    block.update(states[initial + "0"], State={"Definitions": {}})
    write_json(ITEMS / f"{name}.json", item)
    b.edit_item_of_many_states(b.KINETIC, name, lambda block: block["State"].update(Definitions=states))


if __name__ == "__main__":
    build()
