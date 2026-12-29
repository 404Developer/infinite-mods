"""Original processing fittings, using the workshop's common material ramps and atlas checks."""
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
    "Crafting_Grid": ("Keep a recipe on the fitting. Set materials and pack the missing costs from storage.",
                      [(BLANK, 1), ("Bench_WorkBench", 1), (art.HIDE_ID, 2)]),
    "Stonecutter": ("Cut stone with an eligible Builder's recipe. Select Recipes in Fittings.",
                    [(BLANK, 1), ("Bench_Builders", 1), (art.STEEL, 3)]),
    "Furnace": ("Smelt one timed furnace batch. Select a recipe and right-click a fuel sample in Recipes.",
                [(BLANK, 1), ("Bench_Furnace", 1), (art.COPPER, 2)]),
    "Smoker": ("Cook one campfire batch. Choose a fuel and leave room for returns.",
               [(BLANK, 1), ("Bench_Campfire", 1), (art.STEEL, 2)]),
    "Blast_Furnace": ("Smelt ore using tier two furnace timing. Paid heat stays with this fitting.",
                      [("Stowage_Furnace", 1), (art.COPPER, 5), (art.STEEL, 5),
                       ("Ingredient_Bar_Thorium", 5), ("Ingredient_Bar_Cobalt", 5)]),
}
for manual in ("Furnace", "Smoker", "Blast_Furnace"):
    ITEMS["Automatic_" + manual] = (
        "Repeat a selected " + manual.replace("_", " ").lower() + " recipe while loaded. Use Stop to change it.",
        [("Stowage_" + manual, 1), (GOLD, 2), (CRYSTAL, 1)])


def grid():
    pieces = [p("Planner", 0, 15, 0, 26, 26, 6, art.OAK),
              p("Binding", 0, 28, 0, 16, 4, 8, art.PLUM),
              p("Clip", 0, 27, 5, 8, 6, 2, art.BRASS)]
    for x in (-8, 0, 8):
        for y in (7, 15, 23):
            filled = y == 15 or (x == 0 and y == 7)
            pieces.append(p("Pocket", x, y, 4, 6, 6, 2, art.LINEN if filled else art.CEDAR))
            if filled:
                pieces.append(p("Token", x, y, 6, 4, 4, 2, art.TEAL if y == 15 else art.BRASS))
    return pieces


def cutter():
    pieces = [p("Base", 0, 4, 0, 28, 6, 16, art.DARK), p("Bed", 0, 8, 0, 30, 2, 18, art.OAK),
              p("Block", -7, 13, 4, 12, 8, 8, art.IRON, -1),
              p("Column", 6, 15, -6, 8, 12, 6, art.TEAL), p("Axle", 6, 19, 0, 6, 6, 6, art.BRASS),
              p("Wheel", 6, 19, 5, 14, 14, 4, art.IRON), p("Boss", 6, 19, 8, 6, 6, 2, art.DARK),
              p("Pin", 6, 19, 10, 3, 3, 2, art.BRASS)]
    for side in (-1, 1):
        pieces.extend([p("Edge", 6, 19 + side * 8, 5, 8, 2, 4, art.IRON, 1),
                       p("Edge", 6 + side * 8, 19, 5, 2, 8, 4, art.IRON, 1)])
    return pieces


def kiln(name):
    automatic = name.startswith("Automatic_")
    smoke = name.endswith("Smoker")
    blast = name.endswith("Blast_Furnace")
    metal = art.BRASS if automatic else art.IRON
    body = art.CEDAR if smoke else art.TEAL if blast else art.DARK
    pieces = [p("Foot", 0, 3, 0, 24, 4, 20, metal, -1),
              p("Jacket", 0, 13, 0, 20, 16, 16, body),
              p("Rim", 0, 22, 0, 24, 2, 20, metal),
              p("Door", 0, 13, 9, 16, 12, 2, art.DARK, -1),
              p("Fire", 0, 11, 10.5, 10, 4, 1, art.HIDE, 1),
              p("Ember", 0, 11, 11.5, 6, 2, 1, art.BRASS, 1),
              p("Latch", 0, 16, 11, 12, 2, 2, metal)]
    for side in (-1, 1):
        pieces.append(p("Rivet", side * 9, 13, 9, 2, 10, 2, metal))
        if blast:
            pieces.extend([p("Bellows", side * 12, 12, 0, 4, 12, 10, art.HIDE),
                           p("Cover", side * 15, 12, 0, 2, 14, 12, metal)])
        if smoke:
            pieces.append(p("Rail", side * 6, 24, 0, 2, 2, 16, art.OAK))
    if smoke:
        pieces.extend([p("Lid", 0, 27, 0, 16, 4, 14, art.OAK), p("Handle", 0, 30, 0, 10, 2, 6, metal)])
    else:
        for x in (-6, 6) if blast else (0,):
            pieces.extend([p("Flue", x, 26, -3, 7, 6, 8, body), p("Lip", x, 30, -3, 9, 2, 10, metal)])
    if automatic:
        pieces.extend([p("Regulator", 10, 20, 10, 8, 8, 4, art.BRASS),
                       p("Dial", 10, 20, 13, 6, 6, 2, art.TEAL), p("Hand", 11, 21, 14.5, 2, 3, 1, art.LINEN)])
    return pieces


def generate(res, renders):
    common = res / "Common"
    renders.mkdir(parents=True, exist_ok=True)
    lang = ["# Stowage processing fittings"]
    for suffix, (description, materials) in ITEMS.items():
        key = "Stowage_" + suffix
        stem = "Items/Infinite/Stowage/" + suffix
        icon = f"Icons/ItemsGenerated/{key}.png"
        parts = grid() if suffix == "Crafting_Grid" else cutter() if suffix == "Stonecutter" else kiln(suffix)
        model = Model(parts)
        model.pack()
        write_report(key, model, art.RAMPS)
        write_json(common / (stem + ".blockymodel"), model.to_json())
        h, w = model.texture.shape[:2]
        save_png(np.pad(model.texture, ((0, -h % 32), (0, -w % 32), (0, 0))), common / (stem + ".png"))
        render_preview(model, 320, -28, 26, background="#172030", supersample=2).save(renders / (suffix + ".png"))
        save_png(render_icon(model, yaw=-25, pitch=16), common / icon)
        lang.extend([f"items.{key}.name = {suffix.replace('_', ' ')}", f"items.{key}.description = {description}"])
        prefix = f"stowageprocessing.items.{key}"
        item = dict(TranslationProperties=dict(Name=prefix + ".name", Description=prefix + ".description"),
                    Categories=["Infinite.Tools"], Icon=icon, Model=stem + ".blockymodel", Texture=stem + ".png",
                    IconProperties=dict(Scale=1, Rotation=[22.5, 45, 22.5], Translation=[0, -3]), MaxStack=1,
                    PlayerAnimationsId="Item", ItemSoundSetId="ISS_Items_Ingots", DropOnDeath=True,
                    Interactions=dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseFitting")])),
                    Recipe=dict(Input=[dict(ItemId=material, Quantity=n) for material, n in materials], OutputQuantity=1,
                                BenchRequirement=[dict(Type="Crafting", Id="Workbench", Categories=["Workbench_Tinkering"])]))
        write_json(res / f"Server/Item/Items/Infinite/{key}.json", item)
    (res / "Server/Languages/en-US/stowageprocessing.lang").write_text("\n".join(lang) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate(art.RES, art.RENDERS)
