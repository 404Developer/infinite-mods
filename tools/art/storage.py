"""Construction parts, capacitor modules and wiring for the large battery."""

import json
from copy import deepcopy

import build as b
import large_battery as bank
import power
from infinite_art import outline, pixel as px
from infinite_art.model import Box, Model, hitbox_json, qmatrix, qmul, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL


@b.painter
def glass(face, w, h, seed):
    """A bright reflection down the crown and a shadow under each copper turn."""
    img = px.fill(w, h, EMERALD, 0)
    for x, tone in enumerate((1, 3, 2, 2, 1, 0)):
        px.rect(img, EMERALD, tone, x, 0, x, h - 1)
    for y in (0, 5, 11, 13):
        px.rect(img, DEEP_TEAL, 1, 0, y, w - 1, y)
        px.put(img, EMERALD, 1, 1, y)
    for y in (1, 6, 12):
        px.put(img, EMERALD, 4, 1, y)
        px.put(img, EMERALD, 3, 2, y)
    return img


@b.painter
def winding(face, w, h, seed):
    """The two copper bands continue round the sides of each cell."""
    img = px.fill(w, h, DEEP_TEAL, 1)
    px.rect(img, EMERALD, 0, 0, 0, w - 1, 2)
    px.rect(img, EMERALD, 1, 0, 1, w - 1, 1)
    for x in (3, 9):
        px.rect(img, AMBER, 1, x, 0, x + 1, h - 1)
        px.rect(img, AMBER, 2, x, 0, x, h - 2)
    return img


@b.painter
def strap(face, w, h, seed):
    img = px.fill(w, h, AMBER, 1)
    for x, tone in enumerate((2, 3, 4, 4, 3, 3, 2, 1)):
        px.put(img, AMBER, tone, x, 0)
        px.put(img, AMBER, tone - 1, x, 1)
    return img


@b.painter
def fins(face, w, h, seed):
    return px.vent(px.fill(w, h, FRAME, 0), FRAME, 0, 0, w - 1, h - 1)


def capacitor():
    """Two glass cells clipped to the outside (+Y) of a flush mounting plate."""
    parts = power.body([("Back", 28, 0, 2, FRAME), ("Plate", 28, 2, 4, PEARL)])
    frame, teal = b.metal(FRAME, 1), b.metal(DEEP_TEAL, 0)
    parts += [
        Box("Socket", (0, 5, 0), size=(24, 2, 24), paint=frame),
        Box("Cradle", (0, 7, 0), size=(16, 2, 20), paint=teal),
    ]
    contact = b.amber_cap()
    for i, (dx, dz) in enumerate(b.CORNERS):
        parts.append(Box(f"Stud{i}", (10 * dx, 7, 10 * dz), size=(4, 2, 4), paint=contact))

    side, vent, ceramic = winding(), {**frame, "top": fins()}, b.metal(PEARL)
    crown = {"top": glass(), "*": b.solid(EMERALD, 1)}
    copper = {**b.metal(AMBER), "top": strap()}
    for sign, tag in bank.BANKS:
        x = 5 * sign
        parts += [
            Box("Vent" + tag, (10 * sign, 7, 0), size=(4, 2, 14), paint=vent),
            Box("Cell" + tag, (x, 10.5, 0), size=(8, 5, 14),
                paint={"left": side, "right": side, "*": b.solid(EMERALD, 0)}),
            Box("Glass" + tag, (x, 14, 0), size=(6, 2, 14), shading="fullbright", paint=crown),
        ]
        for z, end in bank.FACES:
            key = tag + end
            parts += [
                Box("Insulator" + key, (x, 10.5, z * 8.5), size=(8, 5, 3), paint=ceramic),
                Box("Terminal" + key, (x, 13.5, z * 8.5), size=(4, 1, 3), paint=contact),
                Box("Band" + key, (x, 15.5, z * 3), size=(8, 1, 2), paint=copper),
            ]
            for dx, edge in bank.BANKS:
                parts.append(Box("Clip" + key + edge, (x + dx * 3.5, 14, z * 3),
                                 size=(1, 2, 2), paint=b.metal(AMBER)))
    return Model(parts)


def template(source, name, count, ingredients):
    data = json.loads((power.ITEMS / f"Circuitry_{source}.json").read_text(encoding="utf-8"))
    key = "Circuitry_" + name
    data["TranslationProperties"] = {k: f"circuitry.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    data["Recipe"].update(OutputQuantity=count, Input=[{"ItemId": k, "Quantity": n} for k, n in ingredients])
    return data


def fitting(model):
    """A short plug reaches recessed machine panels. The carried item and selection stay outside."""
    seed = b._made[0]
    try:
        b._made[0] = 25295
        fitted = Model([*model.nodes,
                        Box("Seat", (0, -1, 0), size=(14, 2, 14), paint=b.metal(FRAME, 1)),
                        Box("Plug", (0, -4.01, 0), size=(12, 4.02, 12), paint=b.metal(DEEP_TEAL, 1))])
    finally:
        b._made[0] = seed
    fitted.pack()
    return fitted


def save_fitting(name, model):
    fitted = fitting(model)
    b.write_report(name + "_Fitted", fitted, px.CIRCUITRY)
    power.save_block(name, fitted)


def held_fitting(key, model):
    """Present the idle face at an angle, filling the same hand space as a machine."""
    held = deepcopy(model)
    turn = quat("x", 38)
    matrix = qmatrix(turn)
    # Turn the packed model, keeping the surface artwork in the fitting's own axes.
    for node in held.nodes:
        node.pos = tuple(matrix @ node.pos)
        node.rot = qmul(turn, node.rot)
    for face in held.placed:
        face.corners = face.corners @ matrix.T
    return b.held_item(b.CIRCUITRY, key, held, miniature=True)


def part(name, model, count, ingredients):
    key = "Circuitry_" + name
    model.pack()
    b.write_report(name, model, px.CIRCUITRY)
    data = template("Machine_Frame", name, count, ingredients)
    block = data["BlockType"]
    block.update(CustomModel=power.BASE + name + ".blockymodel", CustomModelTexture=power.texture(name))
    if name == "Battery_Cell":
        power.save_block(name, model)
        data.update(b.held_item(b.CIRCUITRY, key, model))
        icon = b.render_icon(model, yaw=-33, pitch=24)
        effect = "Circuitry_Outline_" + name
        block["BlockEntity"]["Components"]["InfinitePart"]["Outline"] = effect
        outline.save(b.CIRCUITRY, "/Circuitry", effect, name, EMERALD, 3)
    else:
        save_fitting(name, model)
        block.update(VariantRotation="Pipe", HitboxType=key, BlockEntity={"Components": {"CircuitryModule": {}}})
        del block["State"]
        bounds = [((-14, 0, -14), (14, 4, 14)), ((-12, 4, -12), (12, 8, 12)),
                  ((-9, 8, -10), (9, 14, 10)), ((-9, 14, -7), (9, 16, 7))]
        write_json(b.CIRCUITRY / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
        data.update(held_fitting(key, model))
        icon = b.render_icon(model, yaw=-33, pitch=24, model_rotation=b.tilt("x", 90))
    save_png(icon, b.CIRCUITRY / "Common" / data["Icon"])
    write_json(power.ITEMS / f"{key}.json", data)


def build_storage():
    seed = b._made[0]
    try:
        b._made[0] = 25251
        part("Battery_Cell", bank.cell_model(), 2, [
            ("Circuitry_Ingot_Steel", 4), ("Ingredient_Crystal_Cyan", 6),
            ("Circuitry_Ingot_Electrum", 2), ("Ingredient_Bar_Copper", 4)])
        b._made[0] = 25270
        part("Capacitor", capacitor(), 1, [
            ("Circuitry_Battery_Cell", 1), ("Ingredient_Bar_Copper", 4), ("Circuitry_Ingot_Electrum", 2)])
    finally:
        b._made[0] = seed

    held, states = bank.build_large_battery()
    data = template("Solar_Panel", bank.NAME, 1, [
        ("Circuitry_Machine_Frame", 2), ("Circuitry_Ingot_Steel", 6),
        ("Circuitry_Ingot_Electrum", 4), ("Ingredient_Crystal_Cyan", 8)])
    data.update(held, MaxStack=1)
    block = data["BlockType"]
    base = bank.BASE + bank.NAME + "_Base"
    block.update(CustomModel=base + ".blockymodel", HitboxType="Circuitry_Machine_Part",
                 CustomModelTexture=[{"Texture": base + ".png", "Weight": 1}])
    block["BlockEntity"]["Components"] = {
        "CircuitryBattery": {"Capacity": 20_000_000, "MaxTransfer": 25_000, "Large": True},
        "InfiniteSides": {"Energy": {side: "Export" if side == "West" else "Import"
                                      for side in ("Down", "Up", "North", "South", "West", "East")}},
        "InfiniteAssembly": {
            "Key": {"F": "Circuitry_Machine_Frame", "C": "Circuitry_Battery_Cell"},
            "Layers": [["*F"], ["CC"]],
            "FitTime": bank.FIT_FRAMES / 60,
            "UnfoldTime": (bank.FIT_FRAMES + bank.UNFOLD_FRAMES) / 60,
            "Sound": "SFX_Circuitry_Unfold_Large_Battery",
            "Screen": bank.ITEM,
        },
    }
    for state in states.values():
        state["InteractionHint"] = "circuitry.interactionHints.machine"
    block["State"] = {"Definitions": states}
    write_json(power.ITEMS / f"{bank.ITEM}.json", data)


if __name__ == "__main__":
    build_storage()
