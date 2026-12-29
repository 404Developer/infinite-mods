"""Original camp mat, strapped roll and field cages. Texture and model checks match the store pipeline."""
import numpy as np
from infinite_art.model import Model, save_png, write_json
from infinite_art.render import render_icon, render_preview
from build import write_report
import stowage as art

PART = art.part
ITEMS = {
    "Bedroll": ("Deploy beside a placed pack in Field kit. Use the mat at night. Fold before lifting.",
                [("Stowage_Blank_Fitting", 1), (art.HIDE_ID, 2), (art.FIBRE, 8)]),
    "Creature_Carrier": ("Reserve the last nine slots for a wild animal. Aim, then choose Field kit.",
                         [("Stowage_Blank_Fitting", 1), (art.STEEL, 3), (art.HIDE_ID, 3)]),
    "Advanced_Creature_Carrier": ("Reserve eighteen slots. Also carries spiders, scorpions, rats and grizzlies.",
                                  [("Stowage_Creature_Carrier", 1), ("Ingredient_Bar_Gold", 4),
                                   ("Ingredient_Crystal_Blue", 3)])
}


def mat():
    pieces = [PART("Oilcloth", 0, 1, 15, 26, 2, 62, art.HIDE),
              PART("Wadding", 0, 3, 15, 24, 2, 60, art.LINEN),
              PART("Pillow", 0, 6, 39, 22, 4, 10, art.LINEN, 1),
              PART("Cuff", 0, 5, 27, 24, 2, 6, art.LINEN),
              PART("Quilt", 0, 5, 6, 24, 2, 36, art.PLUM)]
    for x in (-9, 9):
        pieces.append(PART("Braid", x, 6.5, 6, 2, 1, 36, art.HIDE))
    for z in (-8, 18):
        pieces.append(PART("Gold stitching", 0, 6.5, z, 16, 1, 2, art.BRASS))
    for x in (-3, 3):
        for z in (1, 7):
            pieces.append(PART("Trail mark", x, 6.5, z, 4, 1, 4, art.LINEN))
    return pieces


def load():
    parts = [PART("Groundsheet", 0, 7, 0, 22, 6, 12, art.PLUM),
             PART("Roll", 0, 15, 0, 26, 10, 12, art.LINEN),
             PART("Crown", 0, 21, 0, 26, 2, 8, art.LINEN, 1)]
    for side in (-1, 1):
        parts.extend([PART("End grain", side*13.5, 15, 0, 1, 6, 8, art.LINEN, -1),
                      PART("Fold", side*14.5, 15, 0, 1, 2, 4, art.PLUM),
                      PART("Webbing", side*8, 13, 0, 3, 20, 14, art.HIDE),
                      PART("Clasp", side*8, 12, 8, 5, 5, 2, art.BRASS),
                      PART("Slot", side*8, 12, 9.5, 3, 1, 1, art.DARK)])
    return parts


def cage(advanced):
    trim = art.BRASS if advanced else art.IRON
    parts = [PART("Basket", 0, 5, 0, 22, 6, 16, art.PLUM),
             PART("Lining", 0, 9, 0, 18, 2, 12, art.LINEN),
             PART("Canopy", 0, 21, 0, 22, 4, 16, art.HIDE),
             PART("Handle", 0, 27, 0, 12, 2, 4, trim),
             PART("Latch", 0, 11, 9, 6, 6, 2, art.BRASS),
             PART("Keeper", 0, 11, 10.5, 2, 2, 1, art.TEAL if advanced else art.DARK)]
    for side in (-1, 1):
        parts.append(PART("Bail", side*5, 24.5, 0, 2, 3, 4, trim))
        for x in (-9, -3, 3, 9):
            parts.append(PART("Bar", x, 13.5, side*7, 2, 11, 2, trim))
        for z in (-3, 3):
            parts.append(PART("Side bar", side*10, 13.5, z, 2, 11, 2, trim))
        if advanced:
            parts.extend([PART("Armour", 0, 5, side*9, 22, 2, 2, trim),
                          PART("Seal", 0, 21, side*9, 14, 2, 2, art.TEAL)])
    return parts


def generate(res, renders):
    renders.mkdir(parents=True, exist_ok=True)
    common = res / "Common"
    lang = ["# Stowage wilderness fittings", "interactionHints.sleep = Sleep in this bedroll"]

    def model(name, stem, pieces):
        item = Model(pieces)
        item.pack()
        write_report("Stowage_" + name, item, art.RAMPS)
        write_json(common / (stem + ".blockymodel"), item.to_json())
        h, w = item.texture.shape[:2]
        save_png(np.pad(item.texture, ((0, -h % 32), (0, -w % 32), (0, 0))), common / (stem + ".png"))
        render_preview(item, 320, -28, 26, background="#172030", supersample=2).save(renders / (name + ".png"))
        return item

    for name, (desc, bill) in ITEMS.items():
        key = "Stowage_" + name
        stem = "Items/Infinite/Stowage/" + name
        icon = f"Icons/ItemsGenerated/{key}.png"
        item = model(name, stem, load() if name == "Bedroll" else cage(name.startswith("Advanced")))
        save_png(render_icon(item, yaw=-25, pitch=16), common / icon)
        lang.extend([f"items.{key}.name = {name.replace('_', ' ')}", f"items.{key}.description = {desc}"])
        bench = dict(Type="Crafting", Id="Workbench", Categories=["Workbench_Tinkering"])
        data = dict(TranslationProperties=dict(Name=f"stowagewilds.items.{key}.name", Description=f"stowagewilds.items.{key}.description"),
                    Categories=["Infinite.Tools"], Icon=icon, Model=stem + ".blockymodel", Texture=stem + ".png",
                    IconProperties=dict(Scale=1, Rotation=[22.5, 45, 22.5], Translation=[0, -3]), MaxStack=1,
                    PlayerAnimationsId="Item", ItemSoundSetId="ISS_Items_Ingots", DropOnDeath=True,
                    Interactions=dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseFitting")])),
                    Recipe=dict(Input=[dict(ItemId=ingredient, Quantity=n) for ingredient, n in bill],
                                OutputQuantity=1, BenchRequirement=[bench]))
        if name == "Bedroll":
            path = "Blocks/Infinite/Stowage/Bedroll"
            model("Mat", path, mat())
            data["BlockType"] = dict(Material="Solid", DrawType="Model", Opacity="Transparent",
                CustomModel=path + ".blockymodel", CustomModelTexture=[dict(Texture=path + ".png", Weight=1)],
                BlockSoundSetId="Cloth", BlockParticleSetId="Wood", ParticleColor="#803E65",
                Gathering=dict(Breaking=dict(GatherType="Benches", DropList="Empty")), HitboxType="Bed_Crude",
                Beds=[dict(Offset=dict(X=0, Y=-.32, Z=.76), Yaw=0)], BlockEntity=dict(Components=dict(StowageCamp={})),
                InteractionHint="stowagewilds.interactionHints.sleep",
                Interactions=dict(Use=dict(RequireNewClick=True, Interactions=[dict(Type="StowageCampSleep")])))
        write_json(res / f"Server/Item/Items/Infinite/{key}.json", data)
    (res / "Server/Languages/en-US/stowagewilds.lang").write_text("\n".join(lang) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate(art.RES, art.RENDERS)
