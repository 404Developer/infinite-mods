"""Build both vertical feed blocks, held items and drawers with python tools/art/kinetic_feed.py."""

import json

import numpy as np

import build as b
from infinite_art import pixel as px, routing_screen as routing, shapes as sh
from infinite_art.control_screen import anchor, button, inset, label, plate
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, GRAPHITE, RED, STEEL, TEAL
from infinite_art.screen import clear, paste, save


@b.painter
def indicator(face, w, h, seed, paused):
    img = px.fill(w, h, GRAPHITE, 1)
    px.border(img, STEEL, 0, 0, w - 1, h - 1, 0, 0, 3, 2)
    if paused:
        for x in (3, 7):
            px.rect(img, RED, 3, x, 2, x + 1, 7)
            px.rect(img, RED, 4, x, 2, x + 1, 2)
    else:
        for y in (1, 5):
            for x in range(3, 9):
                row = y + min(x - 3, 8 - x)
                px.rect(img, TEAL, 2, x, row, x, row + 1)
                img[row, x, :3] = TEAL(3)
    return img


def chute(paused=False):
    # Keep the same throat and flange as the plain chute so either fits the other.
    b._made[0] = 13000
    model = b.chute_model()
    enamel = b.enamel_wall(COBALT, b.MODEL, 16, 29, corner=(10, 10))

    @b.spatial
    def wall(face, w, h, where, seed):
        img = enamel(face, w, h, where)
        x, _, z = b.MODEL.local(where)
        if w == 20:
            for col in (0, 18):
                px.rivet(img, col, 2 if h == 6 else h - 4)
        img[np.maximum(abs(x), abs(z)) < 10.01, :3] = GRAPHITE(1)
        return img

    for part in model.nodes:
        if part.name.startswith(("Funnel_", "Mouth_")):
            part.paint["*"] = wall()
        if part.name.startswith("Funnel_"):
            part.paint["bottom"] = b.metal_top(COBALT, 1)
    for i in range(4):
        model.nodes.append(Node("Gate", rot=quat("y", 90 * i), children=[
            Box("Bezel", (0, 22.5, 14), size=(14, 12, 2), paint=b.metal(BRASS)),
            Box("Window", (0, 22.5, 15.5), size=(12, 10, 1),
                paint={"front": indicator(paused), "*": b.plain(STEEL)}),
            Box("Slide", (0, 8, 9.5), size=(8, 8, 1), paint=b.metal(COBALT)),
            Box("Pin", (0, 8, 10.5), size=(4, 4, 1), paint=b.metal(BRASS)),
        ]))
    return model


@b.painter
def parcel(face, w, h, seed):
    """A lit three-faced package, recessed in a steel surround."""
    img = px.fill(w, h, GRAPHITE, 1)
    px.border(img, STEEL, 0, 0, w - 1, h - 1, 0, 0, 3, 2)
    for x in range(2, 10):
        d = (min(x - 2, 9 - x) + 1) // 2
        px.rect(img, TEAL, 3, x, 4 - d, x, 4 + d)
        px.rect(img, TEAL, 2 if x < 6 else 1, x, 5 + d, x, 7 + d)
    return img


def crate():
    b._made[0] = 14000
    parts = []
    for name, w, y0, y1, ramp in (
        ("Foot", 30, 0, 2, STEEL), ("Base", 32, 2, 5, BRASS),
        ("Seam", 30, 24, 26, STEEL), ("Lid", 32, 26, 29, BRASS), ("Crown", 28, 29, 30, RED)
    ):
        parts += sh.slab(name, sh.rounded(w, w), y0, y1, b.metal(ramp))
    parts.append(Box("Case", (0, 14.5, 0), size=(26, 19, 26), paint=b.metal(COBALT)))
    for i in range(4):
        parts.append(Node("Door", rot=quat("y", 90 * i), children=[
            Box("Post", (13, 14.5, 13), size=(5, 11, 5), paint=b.metal(BRASS)),
            Box("Boot", (13, 7, 13), size=(6, 4, 6), paint=b.metal(STEEL)),
            Box("Cap", (13, 22, 13), size=(6, 4, 6), paint=b.metal(STEEL)),
            *[Box("Slat", (0, y, 13.5), size=(20, 5, 1), paint=b.metal(RED)) for y in (8.5, 14.5, 20.5)],
            *[Box("Band", (x, 15, 14.5), size=(2, 18, 1), paint=b.metal(BRASS)) for x in (-9, 9)],
            Box("Latch", (0, 24, 15), size=(6, 4, 2), paint=b.metal(COBALT)),
            Box("Mount", (0, 15, 15), size=(14, 14, 1), paint=b.metal(BRASS)),
            Box("Glass", (0, 15, 15.5), size=(12, 12, 1), paint={"front": parcel(), "*": b.plain(STEEL)}),
        ]))
    for x in (-9, 9):
        parts.append(Box("Strap", (x, 31, 0), size=(3, 2, 26), paint=b.metal(BRASS)))
    parts.append(Box("Hatch", (0, 30.5, 0), size=(14, 1, 14), paint=b.metal(COBALT)))
    parts.append(Box("Grip", (0, 31.5, 0), size=(10, 1, 4), paint=b.metal(BRASS)))
    return Model(parts)


def item(smart):
    name = "Smart_Chute" if smart else "Creative_Supply_Crate"
    key = "Kinetic_" + name
    model = chute() if smart else crate()
    bounds = ([((-16, 16, -16), (16, 32, 16)), ((-11, 0, -11), (11, 16, 11))]
              if smart else [((-16, 0, -16), (16, 32, 16))])
    b.block(b.KINETIC, "Kinetic", name, key, model, bounds, px.KINETIC)
    items = b.KINETIC / "Server/Item/Items/Infinite"
    data = json.loads((items / "Kinetic_Chute.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    base = f"Blocks/Infinite/Kinetic/{name}"
    # These blocks are still in hand. Use the unpowered model and texture for both displays.
    data.update(Icon=f"Icons/ItemsGenerated/{key}.png", **b.held_item(b.KINETIC, key, model))
    block = data["BlockType"]
    block.update(CustomModel=base + ".blockymodel", CustomModelTexture=[{"Texture": base + ".png", "Weight": 1}],
                 HitboxType=key, ParticleColor="#123D8F" if smart else "#B21E1E",
                 InteractionHint="kinetic.interactionHints." + ("chute" if smart else "supply"),
                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [
                     {"Type": "OpenCustomUI", "Page": {"Id": "Kinetic_Feed"}}]}})
    if smart:
        data["Recipe"].update(OutputQuantity=1, Input=[{"ItemId": k, "Quantity": 1} for k in
                                                      ("Kinetic_Chute", "Kinetic_Plate_Brass", "Ingredient_Crystal_Cyan")])
        block["BlockEntity"]["Components"] = {"KineticChute": {"Smart": True}}
        block["Interactions"]["Use"]["Interactions"] = [{"Type": "Kinetic_Chute_Use"}]
        paused = chute(True)
        paused.pack()
        assert paused.to_json() == model.to_json()
        b.write_report(key + "_Paused", paused, px.KINETIC)
        path = base + "_Paused.png"
        save_png(paused.texture, b.KINETIC / "Common" / path)
        block["State"] = {"Definitions": {"Paused": {"CustomModelTexture": [{"Texture": path, "Weight": 1}]}}}
    else:
        del data["Recipe"]
        block.pop("Supporting", None)
        block["BlockEntity"]["Components"] = {"KineticSupplyCrate": {}}
    write_json(items / f"{key}.json", data)
    return key


def header(frame):
    """Three inspection windows. Each little cargo parcel travels down the next pipe in turn."""
    img = clear(256, 20)
    paste(img, plate(198, 11, COBALT, 1819), 29, 9)
    for x in (31, 91, 151, 211):
        paste(img, plate(14, 13, BRASS, 1821), x, 7)
        px.bolt(img, x + 5, 11, STEEL)
    for i, x in enumerate((50, 110, 170)):
        paste(img, plate(32, 17, STEEL, 1887), x + 2, 3)
        paste(img, inset(22, 15), x + 7, 4)
        pane = clear(18, 11)
        step = (frame - 1 - 5 * i) % 16
        if frame:
            parcel = plate(12, 9, RED, 1801)
            px.rect(parcel, BRASS, 3, 4, 0, 7, 8)
            px.rect(parcel, BRASS, 4, 4, 1, 4, 7)
            paste(pane, parcel, 3, step * 2 - 9)
        paste(img, pane, x + 9, 6)
        for side in (x + 4, x + 30):
            px.rect(img, TEAL if frame and step < 10 else GRAPHITE, 2, side, 9, side + 1, 13)
        paste(img, plate(36, 5, BRASS, 1849, 3, 1), x, 0)
        paste(img, plate(30, 3, BRASS, 1859, 3, 1), x + 3, 17)
    return img


def controls(smart):
    for i in range(17):
        name = f"Top{i or 'Idle'}"
        yield f"""Group #{name} {{
      {anchor(22, 0, 256, 20)}
      Background: "Kinetic_Feed/{name}.png";
      Visible: false;
    }}"""
    title = "smartChute" if smart else "supplyCrate"
    yield label(f"%kinetic.customUI.feed.{title}", 72, 24, 156, 16, 17, "#3a2205")
    if smart:
        yield routing.grid("Sample0", 34, 67)
        yield label("", 68, 62, 200, 19, 18, "#fff1d5", " #Choice")
        yield label("", 68, 81, 200, 17, 15, "#7cfbe3", " #Status")
        yield button("Limit", "Action", "", 29, 129, True)
        for name, x, text in (("Less", 83, "-8"), ("Minus", 108, "-"), ("Plus", 189, "+"), ("More", 214, "+8")):
            yield button(name, "Small", text, x, 129)
        yield label("", 134, 127, 50, 22, 18, "#7cfbe3", " #Amount")
        yield label("%kinetic.customUI.tools.items", 237, 129, 34, 19)
    else:
        yield routing.grid("Sample0", 136, 66)
        yield button("Intake", "Stop", "", 53, 69, True)
        yield button("Listing", "Swap", "", 194, 69, True)
        yield label("", 28, 98, 244, 19, 18, "#fff1d5", " #Choice")
        yield label("", 28, 119, 244, 18, 16, "#7cfbe3", " #Status")
        yield label("%kinetic.customUI.feed.fresh", 28, 140, 244, 17, 14)
    yield label("%kinetic.customUI.feed.choose", 26, 170, 248, 19, 14)
    yield routing.grid("Storage", 16, 204, 9, 118)
    yield routing.grid("Hotbar", 16, 326, 9)


def screens(folder):
    parts = folder / "Kinetic_Feed"
    for frame in range(17):
        save(header(frame), parts / f"Top{frame or 'Idle'}@2x.png")
    case = routing.case(False)
    paste(case, inset(256, 111), 22, 55)
    for x in (34, 175):
        paste(case, plate(91, 25, RED, 1883), x, 67)
        for xx in (x + 7, x + 77):
            paste(case, plate(7, 29, BRASS, 1907, 3, 1), xx, 65)
            for y in (69, 87):
                px.rivet(case, xx + 2, y, STEEL)
        for y in (74, 79, 84):
            px.rect(case, RED, 0, x + 15, y, x + 76, y)
    save(case, parts / "Crate@2x.png")
    for smart in (True, False):
        key = item(smart)
        background = "Kinetic_Routing/Kinetic_Filtered_Funnel" if smart else "Kinetic_Feed/Crate"
        rows = "\n\n    ".join(controls(smart))
        layout = f"""// tools/art/kinetic_feed.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: 600, Height: 744);
    Background: "{background}.png";

    {rows}

    Button #Close {{
      {anchor(270, 25, 15, 15)}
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
        (folder / f"{key}.ui").write_text(layout, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    screens(b.KINETIC / "Common/UI/Custom/Pages/Infinite")
