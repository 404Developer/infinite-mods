"""Build just the valve handle and its angle selector with python tools/art/valve.py."""

import json

import numpy as np

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.control_screen import anchor, button, inset, label, lamp, plate
from infinite_art.model import Box, Model, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL
from infinite_art.screen import box, clear, disc, paste, relief, save

KEY = "Kinetic_Valve_Handle"
COMMON = b.KINETIC / "Common"


@b.spatial
def rim(face, w, h, where, seed, enamel=RED):
    """Paint the same lip and the index mark across all the steps of the wheel."""
    x, y, z = b.ROTOR.local(where)
    radius = np.hypot(x, z)
    level = 2 + px.tiles(x, z, seed, tw=4, th=3)
    if face == "top":
        level = np.where(radius > 14.1, 4, np.where(radius < 11.1, 1, level))
        level = np.where((x - z < -11) & (radius > 13), enamel.top, level)
    else:
        level = np.where(y > -4, 3, np.where(y < -6, 0, level))
        level = np.where(radius < 12, np.minimum(level, 1), level)
    img = px.image(enamel, level.clip(0, enamel.top))
    # A single brass strap with an ivory inlay shows even a short turn.
    mark = (np.abs(x) < 2) & (z < -9)
    img[mark] = px.image(BRASS, np.maximum(1, level).clip(0, BRASS.top))[mark]
    stripe = mark & (np.abs(x) < 1) & (y > -6)
    img[stripe] = px.image(IVORY, np.full_like(level, 3))[stripe]
    return img


def wheel(enamel=RED):
    foot = sh.rounded(16, 16)
    inset_foot = sh.rounded(14, 14)
    ring = sh.ring(30, 20)
    cross = sh.disc(20)
    x, z = np.ogrid[-9.5:10, -9.5:10]
    cross &= (np.abs(x) < 2) | (np.abs(z) < 2) | (x*x + z*z < 20)
    # The wheel, spokes and spindle share a pivot. The short socket stays bolted down.
    return Model([
        *sh.slab("Foot", foot, 0, 2, b.metal(STEEL, 1)),
        *sh.slab("Trim", foot, 2, 3, b.metal(BRASS)),
        *sh.slab("Socket", inset_foot, 3, 5, {**b.metal(COBALT),
                 "top": b.enamel_top(COBALT, b.Outline(inset_foot), rivets=[(5*i, 5*j) for i, j in b.CORNERS])}),
        b.rotor(
            *b.shaft_parts(-11, -7),
            *sh.slab("Bush", b.around(12, b.SHAFT), -11, -9, b.metal(BRASS, 2)),
            *sh.slab("Wheel", ring, -8, -3, {"*": rim(enamel)}),
            *sh.slab("Spokes", cross, -7, -4, b.metal(COPPER, 2)),
            *sh.slab("Hub", sh.disc(10), -4, -2, b.metal(BRASS, 2)),
            *sh.slab("Nut", sh.rounded(6, 6, (1,)), -2, 0, b.metal(STEEL, 1)),
            Box("Pin", (0, .5, 0), size=(4, 1, 4), paint=b.metal(COBALT)),
        ),
    ])


def item():
    model = wheel()
    poses = b.spin_poses({"Rotor": ("y", 1)}, [i / 48 for i in range(1, 48)])
    b.block(b.KINETIC, "Kinetic", "Valve_Handle", KEY, model,
            [((-8, 0, -8), (8, 8, 8)), ((-15, 8, -15), (15, 14, 15)), ((-5, 14, -5), (5, 17, 5))],
            px.KINETIC, poses=poses)
    model.nodes[-1].name = "Handle"
    icon = f"Icons/ItemsGenerated/{KEY}.png"
    save_png(b.render_icon(model, pitch=51, yaw=-29), COMMON / icon)
    folder = b.KINETIC / "Server/Item/Items/Infinite"
    data = json.loads((folder / "Kinetic_Hand_Crank.json").read_text(encoding="utf-8"))
    data.update(TranslationProperties={k: f"kinetic.items.{KEY}.{k.lower()}" for k in ("Name", "Description")},
                Icon=icon, **b.held_item(b.KINETIC, KEY, model))
    data["Recipe"]["Input"] = [{"ItemId": "Kinetic_Plate_Copper", "Quantity": 3},
                               {"ItemId": "Ingredient_Bar_Bronze", "Quantity": 1}]
    block = data["BlockType"]
    path = "Blocks/Infinite/Kinetic/Valve_Handle"
    block.update(CustomModel=path + ".blockymodel", CustomModelTexture=[{"Texture": path + ".png", "Weight": 1}],
                 HitboxType=KEY, ParticleColor="#B21E1E", InteractionHint="kinetic.interactionHints.valve",
                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Kinetic_TurnValve"}]}})
    components = block["BlockEntity"]["Components"]
    del components["KineticHandCrank"]
    components["KineticValveHandle"] = {}
    write_json(folder / f"{KEY}.json", data)


def panel():
    """The configuration panel has a miniature of the handle and a twelve-division scale."""
    img = clear(276, 180)
    paste(img, plate(262, 170, COBALT, 107, cut=6), 7, 5)
    paste(img, plate(276, 12, STEEL, 109, cut=3), 0, 168)
    for x in (3, 259):
        paste(img, plate(14, 150, RED, 111 + x), x, 21)
        for y in (27, 146, 161):
            paste(img, plate(18, 6, BRASS, 131 + y, 3, 1), x - 2, y)
            px.rivet(img, x + 6, y + 2, BRASS)
        px.bolt(img, x + 5, 172, STEEL)
    paste(img, plate(272, 24, COBALT, 117, cut=4), 2, 2)
    paste(img, plate(268, 5, BRASS, 123, 3, 1), 4, 24)
    paste(img, plate(156, 16, BRASS, 127, 3), 60, 6)
    for x in (65, 208):
        px.screw(img, x, 12, BRASS)
    paste(img, relief(disc(80), BRASS, 2, light=4, dark=0), 23, 35)
    paste(img, relief(disc(74), GRAPHITE, 1, light=0, dark=3), 26, 38)
    paste(img, relief(box(9, 54, 1), COPPER, 2), 59, 48)
    paste(img, relief(box(54, 9, 1), COPPER, 2), 36, 71)
    paste(img, relief(disc(62) & ~np.pad(disc(42), 10), RED, 2, light=4, dark=0, rim=(RED, 0)), 32, 44)
    paste(img, plate(9, 13, BRASS, 139, 3, 1), 59, 43)
    paste(img, plate(4, 10, IVORY, 147, 2, 1), 61, 44)
    for d, ramp in ((24, BRASS), (16, STEEL), (10, COBALT)):
        paste(img, relief(disc(d), ramp, 2, light=4, dark=0, rim=(ramp, 0)), 63 - d // 2, 75 - d // 2)
    paste(img, plate(147, 55, BRASS, 149), 108, 35)
    paste(img, inset(141, 49), 111, 38)
    for i in range(12):
        paste(img, relief(box(10, 5), GRAPHITE, 2, light=1, dark=3), 116 + 11*i, 76)
    paste(img, inset(230, 24), 23, 117)
    paste(img, inset(230, 18), 23, 145)
    return img


def controls():
    yield label("%kinetic.customUI.valve.title", 70, 6, 136, 15, 17, "#3a2205")
    yield label("", 116, 37, 131, 25, 37, "#83f1dc", " #Angle")
    for name in ("Clockwise", "Counterclockwise"):
        word = label("%kinetic.customUI.valve." + name.lower(), 0, 0, 133, 14, 15, "#ffdf9e")
        yield f"""Group #{name} {{
      {anchor(115, 60, 133, 14)}
      LayoutMode: Full;
      Visible: false;
      {word}
    }}"""
    for i in range(12):
        yield lamp(f"Segment{i+1}", "Segment", 116 + i*11, 76, 10, 5)
    for name, text, x in (("Less", "-15", 108), ("Minus", "-1", 132), ("Plus", "+1", 210), ("More", "+15", 234)):
        yield button(name, "Small", text, x, 94)
    yield button("Reverse", "Go", "%kinetic.customUI.valve.reverse", 155, 93)
    for i, name in enumerate(("Eighth", "Quarter", "ThreeEighths", "Half")):
        yield button(name, "Rate", f"{45*(i+1)}°", 32 + 56*i, 120)
    yield label("%kinetic.customUI.valve.hint", 25, 145, 226, 17, 14)


def screen():
    folder = COMMON / "UI/Custom/Pages/Infinite"
    save(panel(), folder / f"{KEY}@2x.png")
    content = "\n\n    ".join(controls())
    layout = f"""// tools/art/valve.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: 552, Height: 360);
    Background: "{KEY}.png";

    {content}

    Button #Close {{
      {anchor(245, 6, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}
  }}
}}
"""
    (folder / f"{KEY}.ui").write_text(layout, encoding="utf-8", newline="\n")


def build_valve():
    seed = b._made[0]
    try:
        b._made[0] = 14
        item()
        from power_colours import handles
        handles(wheel)
        screen()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_valve()
