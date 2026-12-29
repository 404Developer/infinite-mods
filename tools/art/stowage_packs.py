"""Carried and worn Stowage packs share the same stitched shell and chest attachment."""
from infinite_art import pixel as px
from infinite_art.model import Model, Node, quat

TIERS = {"Field": (27, 1), "Copper": (45, 1), "Iron": (54, 2), "Gold": (81, 3),
         "Cobalt": (108, 5), "Adamantite": (120, 7)}
METALS = {name: px.METALS[name] for name in TIERS if name not in ("Field", "Iron")}


def supplies():
    entries = {}
    for tier, (slots, sockets) in TIERS.items():
        bill = [("Ingredient_Leather_Light", 4), ("Ingredient_Fibre", 6)] if tier == "Field" else []
        entries[tier + "_Pack"] = (
            f"{slots} slots and {sockets} socket{'s' if sockets != 1 else ''}. Primary places it. Secondary opens it."
            " Wear in the chest slot and use a Return Tag to open.", bill)
    entries["Refill"] = ("Top up a hotbar stack from unprotected cargo. The packing list sets the limit.",
                         [("Ingredient_Bar_Copper", 2), ("Ingredient_Fibre", 2)])
    return entries


def wearable(tier, base, part, hide, brass, steel, linen):
    """The player replaces the Chest pivot on equip. Positive local Z faces out from the back."""
    metal = METALS.get(tier, steel)
    parts = [p for p in base(tier == "Iron") if p.name not in ("Shoulder loop", "Upper loop", "Lower loop")]
    straps = [part("Chest strap", 0, -4, 11.5, 14, 3, 2, hide),
              part("Harness clasp", 0, -4, 13, 6, 4, 1, brass)]
    for s in (-1, 1):
        straps.extend([part("Yoke", 9*s, 12, -1, 4, 2, 26, hide),
                       part("Suspenders", 9*s, 4.5, 11.5, 4, 13, 2, hide),
                       part("Adjuster", 9*s, 3, 13, 4, 3, 1, brass if tier == "Field" else metal, 1),
                       part("Webbing", 9*s, -4, 11.5, 4, 4, 2, hide, 1)])
        if tier in METALS:
            parts.extend([part("Toe cap", s*7, 2, 8.5, 5, 4, 1, metal, 1),
                          part("Rivet", s*7, 3, 9.5, 1, 1, 1, linen)])
        if tier in ("Gold", "Cobalt", "Adamantite"):
            parts.extend([part("Reinforced strap", s*6, 8.5, 8.5, 3, 9, 1, metal, 1),
                          part("Flap trim", s*6, 18.5, 10.5, 3, 5, 1, metal, 1),
                          part("Pocket band", s*12, 12.5, 6, 6, 3, 1, metal, 1)])
        if tier in ("Cobalt", "Adamantite"):
            parts.extend([part("Shoulder plate", s*9, 21.5, 7.5, 3, 1, 5, metal, 1),
                          part("Side guard", s*14.5, 7, 0, 1, 8, 10, metal),
                          part("Lid band", s*15.5, 12.5, 0, 1, 3, 11, metal, 1),
                          part("Guard boss", s*15.5, 7, 0, 1, 3, 4, brass)])
        if tier == "Adamantite":
            parts.extend([part("Stepped cap", s*9, 22.5, 8.5, 2, 1, 3, metal, 2),
                          part("Boot plate", s*12, 2.5, 0, 7, 2, 11, metal, 1),
                          part("Flap stud", s*6, 19, 11.5, 1, 1, 1, linen)])
    if tier == "Adamantite":
        parts.append(part("Reinforced base", 0, 1, 9.5, 19, 2, 1, metal, 1))
        parts += [part("Base rivet", x, 1, 10.5, 1, 1, 1, linen) for x in (-7, -3, 3, 7)]
    straps.append(Node("Satchel", (0, -15, -17), rot=quat("y", 180), children=parts))
    return Model([Node("Chest", (0, 15, 6), children=straps)], fmt="character")


def encode(model):
    mesh = model.to_json()
    root = mesh["nodes"][0]
    assert root["name"] == "Chest" and root["shape"]["type"] == "none"
    root["shape"]["settings"]["isPiece"] = True
    root["shape"]["stretch"] = dict(x=1, y=1, z=1)
    return mesh


def equip(data):
    data.update(PlayerAnimationsId="Block", Tags=dict(Infinite=["PortableStorage", "ItemPort"], Type=["Armor"]),
                Armor=dict(ArmorSlot="Chest", BaseDamageResistance=0, CosmeticsToHide=["Overtop", "Cape"]),
                Interactions=dict(Primary=dict(RequireNewClick=True, Interactions=[dict(Type="PlaceBlock", RunTime=.125)]),
                                  Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageOpenPack")])))


def placed(worn):
    # The harness wraps the player. On the ground, folded straps rest against the back panel.
    satchel = next(child for child in worn.nodes[0].children if child.name == "Satchel")
    return Model(satchel.children)


def refill(part, brass, teal):
    parts = [part("Feed rail", 0, 6, 4, 12, 2, 2, brass)]
    for i in range(3):
        parts.append(part("Level", -4 + 4*i, 9+i*2, 4, 3, 4+4*i, 2, teal))
    return parts
