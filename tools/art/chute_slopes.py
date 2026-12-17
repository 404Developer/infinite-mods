"""Inclined and folded outlets for the Chute and Smart Chute."""

import numpy as np

import build as b
import kinetic_feed
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json

ID = "Kinetic_Chute"
SMART = "Kinetic_Smart_Chute"
DIR = "Blocks/Infinite/Kinetic/Chutes"
TURNS = {"South": 0, "West": -90, "North": 180, "East": 90}


@b.painter
def closed(face, w, h, seed):
    """A brass latch in place of the down arrows when the receiving path is blocked."""
    img = px.fill(w, h, px.GRAPHITE, 1)
    px.border(img, px.STEEL, 0, 0, w - 1, h - 1, 0, 0, 3, 2)
    px.border(img, px.BRASS, 4, 1, 7, 5, 4, 3, 3, 3)
    px.rect(img, px.BRASS, 3, 2, 4, 9, 8)
    px.raised(img, px.BRASS, 2, 4, 9, 8)
    px.rect(img, px.GRAPHITE, 0, 5, 5, 6, 6)
    px.put(img, px.GRAPHITE, 0, 5, 7)
    return img


def hopper(smart, paused, blocked):
    """Use the straight chute's riveted mouth and four smart indicators above the bend."""
    source = kinetic_feed.chute(paused) if smart else b.chute_model()
    mouth = [p for p in source.nodes if p.name.startswith(("Funnel", "Mouth", "Rim"))]
    # The slide and its pin belong to the straight pipe, which the new outlet replaces.
    for i, gate in enumerate(p for p in source.nodes if p.name == "Gate"):
        gate.children = [p for p in gate.children if p.name in ("Bezel", "Window")]
        for panel in gate.children:
            if panel.name == "Window":
                panel.shading = "fullbright"
                if blocked:
                    panel.paint["front"] = kinetic_feed.indicator(True) if paused else closed()
            panel.name += str(i)
        gate.name += str(i)
        mouth.append(gate)
    mouth.extend(sh.slab("Socket", sh.rounded(20, 20, (2, 1)), 13, 16, b.metal(px.BRASS)))
    return mouth


def drain(turn, steep, smart):
    """Seat the flange flush on the receiver's 20-unit opening, centred on its column.

    Only the vertical barrel changes for a two-block drop. It occupies the air above the
    receiving funnel, keeping the cell below the sending funnel free for a straight bypass.
    """
    base = -32 if steep else 0
    centre = (0, 0, 32)
    frame = b.Frame(sh.turned(centre, turn), quat("y", turn))
    steel = {**b.metal(px.STEEL), "*": b.pipe_wall(frame, base + 2, 8, 8)}
    parts = [
        *sh.slab("Skirt", sh.rounded(22, 22, (3, 1, 1)), base, base + 2, b.metal(px.BRASS)),
        *sh.slab("Spout", sh.rounded(16, 16), base + 2, 8, steel),
    ]
    if steep:
        collar = sh.rounded(18, 18)
        parts += sh.slab("Cuff", collar, -2, 1, b.metal(px.BRASS))
        parts += sh.slab("Sleeve", collar, -17, -12, b.metal(px.COBALT if smart else px.RED))
        for i in range(4):
            parts.append(Node(f"Clasp{i}", rot=quat("y", 90 * i), children=[
                Box(f"Saddle{i}", (0, -14.5, 9.5), size=(8, 3, 1), paint=b.metal(px.BRASS)),
                Box(f"Stud{i}", (0, -14.5, 10.5), size=(3, 2, 1), paint=b.metal(px.STEEL, 1)),
            ]))
    return Node("Drain", centre, children=parts)


def sloped(turn=None, *, smart=False, paused=False, steep=False):
    b._made[0] = 87410
    mouth = hopper(smart, paused, turn is None)
    if turn is None:
        mouth.extend(sh.slab("Stop", sh.rounded(18, 18, (2, 1)), 8, 13, b.metal(px.GRAPHITE)))
        mouth.extend(sh.slab("Lock", sh.rounded(20, 20, (2, 1)), 5, 8, b.metal(px.RED)))
        return Model(mouth)
    parts = [Box("Runner", size=(15, 28, 7), paint=b.metal(px.STEEL))]
    for i, y in enumerate((-7, 0, 7)):
        parts.append(Box(f"Strap{i}", (0, y, 0), size=(17, 2, 9),
                         paint=b.metal(px.BRASS if i != 1 else px.COBALT)))
    for i, x in enumerate((-7.75, 7.75)):
        parts.append(Box(f"Ridge{i}", (x, 0, .5), size=(1, 24, 3), paint=b.metal(px.GRAPHITE)))
    outlet = [
        Node("Incline", (0, 9, 16), quat("x", -69), children=parts),
        *sh.slab("Heel", sh.rounded(16, 16), 10, 13, b.metal(px.STEEL)),
        drain(turn, steep, smart),
    ]
    return Model(mouth + [Node("Outlet", rot=quat("y", turn), children=outlet)])


def hitboxes(item):
    # Wrench and filter hits belong to the sender, never to the empty cell beside it.
    boxes = [((-14, 16, -14), (14, 32, 14)), ((-10, 10, -10), (10, 16, 10))]
    if item == SMART:
        boxes += [((-7, 16.5, 14), (7, 28.5, 16)), ((-7, 16.5, -16), (7, 28.5, -14)),
                  ((14, 16.5, -7), (16, 28.5, 7)), ((-16, 16.5, -7), (-14, 28.5, 7))]
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{item}_Inclined.json", hitbox_json(boxes))


def variants():
    for kind in ("Slope", "Steep"):
        for side, turn in TURNS.items():
            yield kind, side, turn
    yield "Blocked", "", None


def looks(item):
    """Only the outlet turns. The smart casing stays upright and pause changes only the glass."""
    common = b.KINETIC / "Common" / DIR
    smart = item == SMART
    states, textures = {}, {}
    for kind, side, turn in variants():
        prefix = ("Smart" if smart else "") + kind
        model = prefix + side
        # Keep the original plain outlet paths. New directions share one atlas per drop.
        original = not smart and kind != "Steep"
        for mode in (("", "Paused") if smart else ("",)):
            skin = mode + (model if original else prefix)
            state = mode + kind + side
            body = sloped(turn, smart=smart, steep=kind == "Steep", paused=bool(mode))
            body.pack()
            b.write_report(mode + model, body, px.KINETIC)
            lo, hi = body.bounds()
            assert lo[1] == {"Slope": 0, "Steep": -32, "Blocked": 5}[kind] and hi[1] == 32
            assert max(abs(lo[0]), abs(lo[2]), hi[0], hi[2]) < 44
            if not mode:
                mesh = body.to_json()
                write = write_json if original else b.write_small_json
                write(common / f"{model}.blockymodel", mesh)
            else:
                assert body.to_json() == mesh, state
            if skin not in textures:
                textures[skin] = body.texture
                save_png(body.texture, common / f"{skin}.png")
            else:
                assert np.array_equal(textures[skin], body.texture), state
            states[state] = {
                "CustomModel": f"{DIR}/{model}.blockymodel",
                "CustomModelTexture": [{"Texture": f"{DIR}/{skin}.png", "Weight": 1}],
                "HitboxType": item + "_Inclined",
            }
    return states


def straight_finishes():
    from architecture import WORKSHOP, casing
    common = b.KINETIC / "Common"
    old = b._made[0]
    try:
        for item in (ID, SMART):
            def install(block):
                states = block["State"]["Definitions"]
                for style in ("Window", "Steel"):
                    for mode in (("", "Paused") if item == SMART else ("",)):
                        b._made[0] = 13000
                        model = kinetic_feed.chute(bool(mode)) if item == SMART else b.chute_model()
                        parts = [part for part in model.nodes if not part.name.startswith("Pipe_")]
                        for part in parts:
                            if part.name == "Gate":
                                part.children = [p for p in part.children if p.name not in ("Slide", "Pin")]
                        if style == "Window":
                            for i in range(4):
                                parts.append(Node("WindowFrame", rot=quat("y", i * 90), children=[
                                    Box("Upright", (7.5, 8, 7.5), size=(3, 10, 3), paint=b.metal(px.STEEL)),
                                    Box("Pin", (7.5, 8, 9.5), size=(2, 2, 1), paint=b.metal(px.BRASS)),
                                    Box("Sill", (0, 3.5, 8), size=(12, 1, 2), paint=b.metal(px.BRASS)),
                                ]))
                        else:
                            body, trim, band, _ = WORKSHOP["Steel"]
                            parts = [p for p in parts if not p.name.startswith(("Flange_", "Collar_"))]
                            parts.append(Box("Armour", (0, 8, 0), size=(32, 16, 32),
                                             paint=casing(body, trim, band, "Steel")))
                        mesh = Model(parts)
                        mesh.pack()
                        name = f"{item}_{style}"
                        if not mode:
                            geometry = mesh.to_json()
                            b.write_small_json(common / f"{DIR}/{name}.blockymodel", geometry)
                        assert geometry == mesh.to_json(), (item, style)
                        path = f"{DIR}/{name}{mode}.png"
                        save_png(mesh.texture, common / path)
                        states[mode + style] = {
                            "CustomModel": f"{DIR}/{name}.blockymodel",
                            "CustomModelTexture": [{"Texture": path, "Weight": 1}],
                            "HitboxType": "Kinetic_Chute_Steel" if style == "Steel" else item,
                        }
            b.edit_item(b.KINETIC, item, install)
        write_json(b.KINETIC / "Server/Item/Block/Hitboxes/Infinite/Kinetic_Chute_Steel.json",
                   hitbox_json([((-16, 0, -16), (16, 32, 16))]))
    finally:
        b._made[0] = old


def build_slopes():
    straight_finishes()
    def install(block):
        block["InteractionHint"] = "kinetic.interactionHints." + ("chute" if item == SMART else "chuteTake")
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Kinetic_Chute_Use"}]}}
        block.setdefault("State", {}).setdefault("Definitions", {}).update(states)

    original = b._made[0]
    try:
        for item in (ID, SMART):
            states = looks(item)
            hitboxes(item)
            b.edit_item(b.KINETIC, item, install)
    finally:
        b._made[0] = original


if __name__ == "__main__":
    build_slopes()
