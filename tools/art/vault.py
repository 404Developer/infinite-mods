"""Build the Item Vault shell, the two rail directions and the assembled panel skins."""

import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL

KEY = "Kinetic_Item_Vault"
ROOT = "Blocks/Infinite/Kinetic/Vault/Item_Vault"
COMMON = b.KINETIC / "Common"


def lamp(img, x, y, level):
    """Three square jewels. One lights for stock, all three light at capacity."""
    px.rect(img, GRAPHITE, 0, x - 1, y - 1, x + 8, y + 2)
    for i in range(3):
        shade = TEAL if i < (0, 1, 3)[level] else GRAPHITE
        px.rect(img, shade, 1, x + i * 3, y, x + i * 3 + 1, y + 1)
        px.rect(img, shade, 3, x + i * 3, y, x + i * 3 + 1, y)


@b.painter
def hatch(face, w, h, seed, level, open_end, wide):
    """Copper slides hold the brass hatch. The crate mark remains legible at icon scale."""
    frame = COPPER if wide else BRASS
    img = px.fill(w, h, GRAPHITE, 1)
    px.raised(img, frame, 0, 0, w - 1, h - 1)
    px.inset(img, frame, 1, 1, w - 2, h - 2)
    if open_end:
        for y in range(3, 14):
            px.rect(img, COBALT, 2 if y % 4 else 1, 3, y, 14, y)
        px.raised(img, COBALT, 2, 2, 15, 15)
        # Folded flaps and two shaded sides of a carton.
        for i in range(5):
            top = 3 + abs(4 - i) // 2
            px.rect(img, BRASS, 4, 4 + i, top, 4 + i, top + 1)
            px.rect(img, BRASS, 4, 13 - i, top, 13 - i, top + 1)
            px.rect(img, BRASS, 3, 4 + i, 6 + i // 2, 4 + i, 9 + i // 2)
            px.rect(img, COPPER, 2, 13 - i, 6 + i // 2, 13 - i, 9 + i // 2)
        px.rect(img, IVORY, 3, 6, 4, 7, 4)
        px.rect(img, BRASS, 1, 9, 8, 9, 11)
        lamp(img, 5, 13, level)
    else:
        px.vent(img, STEEL, 3, 3, 14, 14, pitch=3)
    return img


@b.painter
def sides(face, w, h, seed, level, wide):
    img = px.fill(w, h, GRAPHITE, 1)
    px.raised(img, STEEL, 0, 0, w - 1, h - 1)
    px.inset(img, STEEL, 1, 1, w - 2, h - 2)
    px.rect(img, RED if wide else COBALT, 2, 2, 2, w - 3, 3)
    lamp(img, 3, 5, level)
    return img


@b.painter
def slats(face, w, h, seed, wide):
    x, y = px.grid(w, h)
    material = COBALT
    img = px.image(material, 2 + px.tiles(x, y, seed, tw=4, th=2, p=.32))
    for i in range(3, h - 2, 5):
        px.rect(img, material, 0, 0, i, w - 1, i)
        px.rect(img, material, 3, 0, i + 1, w - 1, i + 1)
    for i in (1, h - 2):
        px.rect(img, BRASS if wide else STEEL, 2, 0, i, w - 1, i)
    px.inset(img, material, 0, 0, w - 1, h - 1)
    return img


@b.painter
def roof(face, w, h, seed, level, wide):
    x, y = px.grid(w, h)
    img = px.image(GRAPHITE, 2 + px.tiles(x, y, seed, tw=2, th=4, p=.35))
    for col in (2, 5, 16, 19):
        px.rect(img, COBALT, 3, col, 0, col + 1, h - 1)
        px.rect(img, COBALT, 0, col, 0, col, h - 1)
    px.raised(img, BRASS if wide else STEEL, 5, 9, 16, 18)
    lamp(img, 7, 13, level)
    return img


def shell(cap="", wide=False, level=0, across=False):
    b._made[0] = 40100
    beam = b.metal(COBALT)
    metal = b.metal(STEEL)
    strap = b.metal(BRASS if wide else STEEL)
    dark = b.plain(GRAPHITE)
    badge = sides(level, wide)
    side_panel = slats(wide)
    crown = roof(level, wide)
    parts = [Box("Liner", (0, 16, 0), size=(28, 24, 28), paint=b.metal(GRAPHITE))]
    for sign in (-1, 1):
        parts.append(Box("Deck", (0, 16 + sign * 13.5, 0), size=(22, 3, 28),
                         paint={"top": crown, "bottom": crown, "*": dark}))
        for side in (-1, 1):
            parts.append(Box("Rail", (side * 13.5, 16 + sign * 14, 0), size=(5, 4, 28), paint=beam))
            parts.append(Box("RoofBand", (0, 16 + sign * 15.5, side * 9), size=(22, 1, 3), paint=strap))
        exposed = cap == "" or cap == ("Head" if sign == 1 else "Tail")
        rim = b.metal(BRASS if exposed else COBALT)
        end = [Box("Door", (0, 16, 14.5), size=(28, 24, 1), paint=beam),
               Box("Badge", (0, 16, 15.5), size=(18, 18, 1),
                   paint={"front": hatch(level, exposed, wide), "*": dark})]
        flank = [Box("Shutters", (0, 16, 14.5), size=(28, 24, 1), paint={"front": side_panel, "*": dark}),
                 Box("Counter", (0, 16, 15.5), size=(14, 10, 1), paint={"front": badge, "*": dark})]
        for side in (-1, 1):
            end.append(Box("Sill", (0, 16 + side * 14, 15), size=(32, 4, 2), paint=rim))
            end.append(Box("Post", (15 * side, 16, 15), size=(2, 24, 2), paint=rim))
            flank.append(Box("Band", (9 * side, 16, 15.5), size=(3, 24, 1), paint=strap))
            for height in (6, 26):
                end.append(Box("Corner", (11 * side, height, 15.5), size=(4, 4, 1), paint=metal))
            end.append(Box("Latch", (11 * side, 16, 15.5), size=(3, 8, 1), paint=b.metal(RED if exposed else GRAPHITE)))
        parts.append(Node("End", rot=quat("y", 0 if sign == 1 else 180), children=end))
        parts.append(Node("Side", rot=quat("y", sign * 90), children=flank))
    return Model([Node("Vault", rot=quat("y", 90 if across else 0), children=parts)])


def build_vault():
    seed = b._made[0]
    try:
        _build()
    finally:
        b._made[0] = seed


def _build():
    base = shell()
    base.pack()
    mesh = base.to_json()
    b.write_small_json(COMMON / f"{ROOT}.blockymodel", mesh)
    across = shell(across=True)
    across.pack()
    b.write_report(KEY + "_Across", across, px.KINETIC)
    b.write_small_json(COMMON / f"{ROOT}_Across.blockymodel", across.to_json())

    states = {}
    for wide in (False, True):
        for cap in ("", "Head", "Tail", "Middle"):
            for level, name in enumerate(("", "Loaded", "Full")):
                variant = ("Wide" if wide else "") + cap + name
                body = shell(cap, wide, level)
                body.pack()
                assert body.to_json() == mesh
                b.write_report(KEY + variant, body, px.KINETIC)
                texture = ROOT + ("_" + variant if variant else "") + ".png"
                save_png(body.texture, COMMON / texture)
                skin = [{"Texture": texture, "Weight": 1}]
                if variant:
                    states[variant] = {"CustomModelTexture": skin}
                states["Across" + variant] = {"CustomModel": ROOT + "_Across.blockymodel", "CustomModelTexture": skin}

    icon = f"Icons/ItemsGenerated/{KEY}.png"
    save_png(b.render_icon(base, yaw=-35, pitch=24, margin=.04), COMMON / icon)
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{KEY}.json",
               hitbox_json([((-16, 0, -16), (16, 32, 16))]))
    item = {
        "TranslationProperties": {k: f"kinetic.items.{KEY}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon, "Categories": ["Infinite.Logistics"], "Tags": {"Infinite": ["ItemPort"]},
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, KEY, base, miniature=True),
        "Recipe": {
            "Input": [{"ItemId": "Ingredient_Bar_Iron", "Quantity": 2},
                      {"ItemId": "Kinetic_Plate_Bronze", "Quantity": 1},
                      {"ResourceTypeId": "Wood_Planks", "Quantity": 4}],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
            "CustomModel": ROOT + ".blockymodel", "CustomModelTexture": [{"Texture": ROOT + ".png", "Weight": 1}],
            "HitboxType": KEY, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
            "ParticleColor": "#123D8F", "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"KineticItemVault": {}}},
            "State": {"Definitions": states},
        },
    }
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{KEY}.json", item)


if __name__ == "__main__":
    build_vault()
