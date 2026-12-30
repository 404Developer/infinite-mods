"""Build small, original test-only assets for Trial:Interop. Nothing is added to the modpack."""
from pathlib import Path

import numpy as np
from infinite_art.model import Model, Node, quat, save_png, write_json
from stowage_packs import encode
from infinite_art.render import render_icon
from stowage import BRASS, DARK, IRON, LINEN, PLUM, TEAL, part as p

ROOT = Path(__file__).resolve().parents[2] / "tools/interop/src/main/resources"
COMMON = ROOT / "Common"


def pearl(x, y):
    return [p("Seed", x, y, 0, 10, 10, 8, TEAL), p("Face", x, y, 0, 6, 6, 10, LINEN),
            p("Glint", x-2, y+2, 6, 2, 2, 2, IRON)]


def generate():
    objects = {
        "Bench": [p("Body", 0, 16, 0, 30, 24, 30, DARK),
                  p("Frame", 0, 27, 0, 32, 2, 32, BRASS), p("Rim", 0, 5, 0, 32, 2, 32, BRASS),
                  p("Socket", 0, 30, 0, 18, 4, 18, TEAL), p("Latch", 0, 2, 0, 12, 4, 12, PLUM)],
        "Filter": [p("Ring", 0, 16, 0, 20, 20, 4, BRASS), p("Mesh", 0, 16, 0, 16, 16, 6, DARK)]
                  + [p("Slot", x, 16, 4, 2, 12, 2, IRON) for x in (-4, 0, 4)],
        "Stopper": [p("Handle", 0, 19, 0, 18, 6, 18, PLUM), p("Seal", 0, 14, 0, 14, 4, 14, BRASS),
                    p("Plug", 0, 9, 0, 10, 6, 10, DARK)],
        "Lens": [p("Rim", 0, 16, 0, 20, 20, 4, BRASS), p("Glass", 0, 16, 0, 16, 16, 6, TEAL),
                 p("Glint", -4, 20, 0, 4, 4, 8, LINEN), p("Loop", 0, 28, 0, 8, 4, 4, DARK)],
        "Cup": [p("Base", 0, 10, 0, 12, 4, 12, PLUM), p("Bowl", 0, 15, 0, 14, 6, 14, BRASS),
                p("Lip", 0, 19, 0, 16, 2, 16, DARK)],
        "Tonic": [p("Flask", 0, 14, 0, 14, 16, 14, TEAL), p("Seal", 0, 24, 0, 10, 4, 10, BRASS),
                  p("Cross", 0, 14, 8, 4, 10, 2, LINEN), p("Arms", 0, 14, 10, 10, 4, 2, LINEN)],
        "Draught": [p("Flask", 0, 14, 0, 14, 16, 14, PLUM), p("Seal", 0, 24, 0, 10, 4, 10, DARK),
                    p("Warning", 0, 14, 8, 10, 4, 2, BRASS)],
        "Pearl": pearl(0, 16),
        "Bundle": [piece for x in (-6, 6) for y in (10, 22) for piece in pearl(x, y)]
                  + [p("Strap", 0, 16, 0, 2, 26, 14, BRASS)],
        "Casket": [p("Case", 0, 16, 0, 28, 16, 20, DARK), p("Lid", 0, 25, 0, 28, 4, 20, PLUM),
                   p("Rim", 0, 23, 0, 30, 2, 22, BRASS), p("Foot", 0, 8, 0, 28, 2, 20, BRASS)]
                  + [p("Band", x, 17, 0, 2, 22, 22, TEAL) for x in (-10, 10)]
                  + [p("Lock", 0, 18, 11, 8, 8, 2, BRASS), p("Pearl", 0, 18, 13, 4, 4, 2, LINEN)],
        "Harness": [p("Yoke", 0, 23, 0, 18, 4, 8, DARK), p("Keel", 0, 14, 0, 6, 14, 8, TEAL),
                    p("Plate", 0, 14, 0, 14, 6, 10, BRASS), p("Inlay", 0, 14, 0, 8, 2, 12, PLUM)],
        "Satchel": [p("Body", 0, 13, 0, 18, 14, 8, DARK), p("Flap", 0, 17, 3, 20, 8, 6, TEAL),
                    p("Button", 0, 14, 7, 4, 4, 2, BRASS), p("Strap", 0, 22, 0, 14, 4, 2, LINEN)],
        "Bag": [p("Pouch", 0, 14, 0, 16, 16, 14, PLUM), p("Collar", 0, 22, 0, 12, 2, 12, BRASS),
                p("Neck", 0, 25, 0, 10, 4, 10, TEAL)],
    }
    names = []
    for name, geometry in objects.items():
        key = f"Trial_{name}"
        path = f"Items/Trial/{name}"
        icon = f"Icons/ItemsGenerated/{key}.png"
        if name in ("Bag", "Harness"):
            pouch = Node("PouchMount", (0, -16, -17), rot=quat("y", 180), children=geometry)
            model = Model([Node("Chest", (0, 16, 6), children=[pouch])], fmt="character")
        else:
            model = Model(geometry)
        model.pack()
        write_json(COMMON / (path + ".blockymodel"), encode(model) if name in ("Bag", "Harness") else model.to_json())
        h, w = model.texture.shape[:2]
        save_png(np.pad(model.texture, ((0, -h % 32), (0, -w % 32), (0, 0))), COMMON / (path + ".png"))
        save_png(render_icon(model, yaw=-27, pitch=21), COMMON / icon)
        names.append(f"items.{key}.name = Trial {name}")
        item = dict(TranslationProperties=dict(Name=f"trial.items.{key}.name"), Icon=icon,
                    MaxStack=17 if name in ("Pearl", "Bundle") else 4 if name == "Tonic" else 1,
                    PlayerAnimationsId="Block" if name == "Bench" else "Item")
        if name == "Bench":
            item["BlockType"] = dict(Material="Solid", DrawType="Model", Opacity="Transparent",
                                     CustomModel=path+".blockymodel", VariantRotation="All",
                                     CustomModelTexture=[dict(Texture=path+".png", Weight=1)],
                                     BlockEntity=dict(Components=dict(TrialBench={})))
        else:
            item.update(Model=path+".blockymodel", Texture=path+".png")
        if name == "Lens":
            item["Recipe"] = dict(Input=[dict(ItemId="Trial_Pearl", Quantity=3)], OutputQuantity=1,
                                  BenchRequirement=[dict(Type="Crafting", Id="Workbench", Categories=["Workbench_Tinkering"])])
        if name in ("Tonic", "Draught"):
            item.update(Consumable=True, MaxStack=4)
            bitter = name == "Draught"
            effect = "Trial_Bitter" if bitter else "Trial_Restore"
            write_json(ROOT / f"Server/Entity/Effects/Trial/{effect}.json",
                       dict(StatModifiers=dict(Health=-5 if bitter else 12), ValueType="Percent",
                            OverlapBehavior="Overwrite", Duration=0.1, DamageCalculatorCooldown=0))
        if name == "Bag":
            item["Tags"] = dict(Infinite=["PortableStorage"], Type=["Armor"])
            item["Armor"] = dict(ArmorSlot="Chest", BaseDamageResistance=0)
        if name == "Harness":
            item["Tags"] = dict(Type=["Armor"])
            item["MaxDurability"] = 120
            item["Armor"] = dict(ArmorSlot="Chest", BaseDamageResistance=0)
        if name == "Casket":
            item["MaxStack"] = 7
        if name in ("Pearl", "Bundle", "Casket"):
            item["Tags"] = dict(Trial=["Pearlescent"])
        write_json(ROOT / f"Server/Item/Items/Trial/{key}.json", item)
    lang = ROOT / "Server/Languages/en-US/trial.lang"
    lang.parent.mkdir(parents=True, exist_ok=True)
    lang.write_text("\n".join(names) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate()
