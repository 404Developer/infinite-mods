"""Original service fittings, using the workshop's common material ramps and atlas checks."""
import numpy as np
from infinite_art.model import Model, save_png, write_json
from infinite_art.render import render_icon, render_preview
from build import write_report
import stowage as art

p = art.part
BLANK = "Stowage_Blank_Fitting"
GOLD = "Ingredient_Bar_Gold"
CRYSTAL = "Ingredient_Crystal_Blue"
ITEMS = {
    "Feeding": ("Feed from matching cargo at your chosen health threshold. Set up in Fittings.",
                [(BLANK, 1), (art.HIDE_ID, 2), (art.FIBRE, 4)]),
    "Advanced_Feeding": ("Sixteen filter samples and a higher health threshold. Harmful food needs manual confirmation and permission.",
                         [("Stowage_Feeding", 1), (GOLD, 2), (CRYSTAL, 1)]),
    "Consumable": ("Set one condition or four personal potion rules. Leave room for the empty bottle.",
                   [(BLANK, 1), (art.COPPER, 2), ("Potion_Empty", 1)]),
    "Advanced_Consumable": ("Set up to eight personal potion rules or choose a health, stamina or antidote condition.",
                            [("Stowage_Consumable", 1), (GOLD, 2), (CRYSTAL, 1)]),
    "Portable_Anvil": ("Pack fitting. Select equipment in cargo to repair, combine or rename it.",
                       [(BLANK, 1), (art.STEEL, 6), (art.HIDE_ID, 1)]),
    "Portable_Smithy": ("Pack fitting. Upgrade metal gear using accessible recipes and materials from cargo.",
                        [(BLANK, 1), (art.STEEL, 4), (GOLD, 3), (art.HIDE_ID, 1)]),
    "Experience_Pump": ("Exchange personal XP with compatible vessels or mend eligible cargo. Requires an XP provider.",
                        [(BLANK, 1), (art.COPPER, 3), (CRYSTAL, 2), (GOLD, 2)]),
}


def feeder(advanced):
    trim = art.BRASS if advanced else art.HIDE
    pieces = [p("Hamper", 0, 6, 0, 22, 8, 14, art.OAK),
              p("Napkin", 0, 11, 0, 24, 2, 16, art.LINEN),
              p("Bun", -5, 15, -1, 12, 6, 10, art.OAK, 1),
              p("Crust", -5, 19, -1, 8, 2, 8, art.LINEN, -1),
              p("Fruit", 6, 16, 1, 10, 8, 10, art.PLUM, 1),
              p("Stalk", 6, 22, 1, 2, 4, 2, art.HIDE),
              p("Leaf", 9, 23, 1, 4, 2, 4, art.TEAL),
              p("Clasp", 0, 7, 8, 6, 6, 2, trim),
              p("Seal", 0, 7, 9.5, 2, 2, 1, art.TEAL if advanced else art.LINEN)]
    for x in (-8, 8):
        pieces.append(p("Band", x, 6, 8, 3, 8, 2, trim))
    if advanced:
        pieces.append(p("Plinth", 0, 1, 0, 24, 2, 16, trim))
    return pieces


def draught(advanced):
    trim = art.BRASS if advanced else art.IRON
    liquid = art.TEAL if advanced else art.PLUM
    return [p("Boot", 0, 3, 0, 14, 4, 12, trim), p("Flask", 0, 10, 0, 18, 10, 14, liquid, 1),
            p("Shoulders", 0, 16, 0, 14, 2, 10, liquid), p("Neck", 0, 19, 0, 8, 4, 8, art.LINEN),
            p("Mouth", 0, 22, 0, 12, 2, 10, trim), p("Cork", 0, 25, 0, 7, 4, 7, art.OAK),
            p("Label", 0, 10, 7.5, 10, 8, 1, art.LINEN), p("Heart", 0, 10, 8.5, 6, 4, 1, art.HIDE),
            p("Tip", 0, 7.5, 8.5, 2, 1, 1, art.HIDE),
            *[p("Lobe", x, 12.5, 8.5, 2, 1, 1, art.HIDE) for x in (-2, 2)],
            p("Catchlight", -7, 13, 7.5, 2, 3, 1, art.LINEN)]


def anvil():
    return [p("Foot", 0, 3, 0, 20, 4, 14, art.DARK), p("Flare", 0, 6, 0, 16, 2, 12, art.IRON, -1),
            p("Waist", 0, 10, 0, 12, 6, 10, art.DARK), p("Table", 0, 16, 0, 22, 6, 14, art.IRON),
            p("Face", 0, 20, 0, 22, 2, 14, art.IRON, 1), p("Horn", -14, 18, 0, 6, 4, 10, art.IRON),
            p("Beak", -19, 19, 0, 4, 2, 6, art.IRON, 1), p("Heel", 13, 19, 0, 4, 4, 14, art.IRON),
            p("Maker stamp", 3, 16, 7.5, 6, 4, 1, art.BRASS), p("Mark", 3, 16, 8.5, 2, 2, 1, art.DARK)]


def forge():
    pieces = [p("Hearth", 0, 4, 0, 24, 6, 18, art.DARK), p("Fireback", 0, 13, -4, 14, 12, 8, art.CEDAR),
              p("Coal", 0, 8, 4, 14, 2, 8, art.HIDE), p("Billet", 0, 11, 4, 10, 4, 6, art.BRASS),
              p("Heat", 0, 14, 4, 6, 2, 4, art.LINEN), p("Lintel", 0, 21, 0, 24, 4, 18, art.IRON),
              p("Vent", 4, 26, -3, 8, 6, 8, art.DARK), p("Lip", 4, 30, -3, 10, 2, 10, art.IRON)]
    for x in (-9, 9):
        pieces.extend([p("Pier", x, 13, 0, 4, 12, 16, art.CEDAR, 1),
                       p("Stud", x, 13, 9, 3, 6, 2, art.BRASS)])
    return pieces


def pump():
    pieces = [p("Drive", 0, 4, 0, 20, 6, 14, art.DARK),
              p("Well", 0, 14, 0, 12, 14, 10, art.TEAL), p("Lid", 0, 22, 0, 20, 2, 14, art.BRASS),
              p("Rod", 0, 26, 0, 4, 6, 4, art.IRON), p("Handle", 0, 30, 0, 14, 2, 6, art.HIDE),
              p("Intake", -13, 4, 0, 6, 4, 6, art.BRASS)]
    for x in (-8, 8):
        pieces.append(p("Column", x, 14, 0, 4, 14, 10, art.BRASS))
    for y in (10, 14, 18):
        pieces.append(p("Scale", -4, y, 5.5, 4, 1, 1, art.LINEN))
    return pieces


def generate(res, renders):
    common = res / "Common"
    renders.mkdir(parents=True, exist_ok=True)
    lang = ["# Stowage service fittings"]
    for suffix, (description, materials) in ITEMS.items():
        key = "Stowage_" + suffix
        stem = "Items/Infinite/Stowage/" + suffix
        icon = f"Icons/ItemsGenerated/{key}.png"
        advanced = suffix.startswith("Advanced_")
        if suffix.endswith("Feeding"):
            parts = feeder(advanced)
        elif suffix.endswith("Consumable"):
            parts = draught(advanced)
        else:
            parts = {"Portable_Anvil": anvil, "Portable_Smithy": forge, "Experience_Pump": pump}[suffix]()
        model = Model(parts)
        model.pack()
        write_report(key, model, art.RAMPS)
        write_json(common / (stem + ".blockymodel"), model.to_json())
        h, w = model.texture.shape[:2]
        save_png(np.pad(model.texture, ((0, -h % 32), (0, -w % 32), (0, 0))), common / (stem + ".png"))
        render_preview(model, 320, -28, 26, background="#172030", supersample=2).save(renders / (suffix + ".png"))
        save_png(render_icon(model, yaw=-25, pitch=16), common / icon)
        lang.extend([f"items.{key}.name = {suffix.replace('_', ' ')}", f"items.{key}.description = {description}"])
        prefix = f"stowageservices.items.{key}"
        item = dict(TranslationProperties=dict(Name=prefix + ".name", Description=prefix + ".description"),
                    Categories=["Infinite.Tools"], Icon=icon, Model=stem + ".blockymodel", Texture=stem + ".png",
                    IconProperties=dict(Scale=1, Rotation=[22.5, 45, 22.5], Translation=[0, -3]), MaxStack=1,
                    PlayerAnimationsId="Item", ItemSoundSetId="ISS_Items_Ingots", DropOnDeath=True,
                    Interactions=dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseFitting")])) if
                    not suffix.startswith("Portable_") else {},
                    Recipe=dict(Input=[dict(ItemId=material, Quantity=n) for material, n in materials], OutputQuantity=1,
                                BenchRequirement=[dict(Type="Crafting", Id="Workbench", Categories=["Workbench_Tinkering"])]))
        write_json(res / f"Server/Item/Items/Infinite/{key}.json", item)
    (res / "Server/Languages/en-US/stowageservices.lang").write_text("\n".join(lang) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate(art.RES, art.RENDERS)
