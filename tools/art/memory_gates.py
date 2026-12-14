"""Build the four Signals memory plates with python tools/art/memory_gates.py."""

import json

import build as b
import compact_gates as gates
from compact_gates import LEFT, OUTPUT, REAR, RIGHT
from infinite_art import pixel as px
from infinite_art.model import save_png
from infinite_art.pixel import CABLE_RED, CARBON, CERAMIC, HONEY

# SignalLogic.Kind ordinals and workbench ingredients.
PLATES = {
    "Latch": (20, [("Ingredient_Bar_Iron", 1), ("Signals_Torch", 2), ("Signals_Wire", 2)]),
    "Toggle_Gate": (21, [("Signals_Latch", 1), ("Signals_Pulse_Gate", 1)]),
    "Data_Latch": (22, [("Signals_Latch", 1), ("Signals_Multiplexer", 1)]),
    "Data_Register": (23, [("Signals_Data_Latch", 1), ("Signals_Pulse_Gate", 1)]),
}


def latch(panel, state):
    # The gold pointer marks the front, even when it is dark. Each input trace
    # bends toward the output that it sets. Two dark arrows indicate a conflict.
    for view, bit, trim, tone in ((panel, OUTPUT, HONEY, 7), (panel[::-1, ::-1], REAR, CERAMIC, 5)):
        light = CABLE_RED if state & bit else CARBON
        px.rect(view, light, 4, 5, 22, 16, 23)
        for x in range(5, 17):
            y = 14 + min(x - 5, 16 - x) * 4 // 5
            px.rect(view, light, 5, x, y, x, y + 2)
            px.put(view, trim, tone, x, y - 1)
        px.rect(view, trim, tone, 5, 11, 8, 12)
        px.rect(view, trim, tone, 8, 12, 9, 14)


def toggle(panel, state):
    # Two detents on a rocker. A gold contact shows the one currently selected.
    for view in (panel, panel[:, ::-1]):
        px.rect(view, CERAMIC, 5, 4, 5, 10, 6)
        px.rect(view, CERAMIC, 5, 2, 7, 3, 10)
        px.rect(view, CERAMIC, 5, 4, 11, 10, 12)
    active = panel if state & OUTPUT else panel[:, ::-1]
    px.rect(active, HONEY, 7, 4, 7, 7, 10)
    px.rect(active, CARBON, 4, 15, 8, 16, 9)


def storage(panel, register, enabled):
    # The register's raised step marks an edge trigger. The latch shows an
    # open or closed bridge as its gate follows the enable signal.
    px.rect(panel, CERAMIC, 5, 5, 4, 16, 5)
    px.rect(panel, CERAMIC, 5, 5, 13, 16, 14)
    for view in (panel, panel[:, ::-1]):
        px.rect(view, CERAMIC, 5, 5, 6, 6, 8)
        px.rect(view, CERAMIC, 5, 5, 11, 6, 12)
    if register:
        px.rect(panel, HONEY, 7, 8, 7, 11, 8)
        px.rect(panel, HONEY, 7, 10, 7, 11, 11)
        px.rect(panel, HONEY, 7, 10, 10, 13, 11)
    elif enabled:
        px.rect(panel, HONEY, 7, 8, 9, 13, 10)
    else:
        px.rect(panel, HONEY, 7, 8, 9, 9, 10)
        px.rect(panel, HONEY, 7, 12, 9, 13, 10)


@b.painter
def diagram(face, w, h, seed, gate, state):
    panel = px.fill(w, h, CARBON, 2)
    px.border(panel, CARBON, 0, 0, w - 1, h - 1, 0, 1, 4, 3)
    gates.lamps(panel, state, gate != "Toggle_Gate")
    if gate == "Latch":
        # Replace both end indicators with matching outward arrows.
        for end in (panel, panel[::-1]):
            px.rect(end, CARBON, 2, 5, 0, 16, 8)
        latch(panel, state)
    elif gate == "Toggle_Gate":
        toggle(panel, state)
    else:
        storage(panel, gate == "Data_Register", state & (LEFT | RIGHT))
    return panel


def plate(gate, state):
    # Share the exact casing, conductor sockets and UV layout with the logic plates.
    model = gates.plate("Diode" if gate == "Toggle_Gate" else "Multiplexer", state)
    panel = next(node for node in model.nodes if node.name == "Diagram")
    panel.paint["top"] = diagram(gate, state)
    return model


def build_memory_gates():
    seed = b._made[0]
    try:
        b._made[0] = 31100
        for gate, (kind, ingredients) in PLATES.items():
            inline = gate == "Toggle_Gate"
            mesh_name = "Inline_Gate.blockymodel" if inline else "Three_Input_Gate.blockymodel"
            mesh = json.loads((gates.OUT / mesh_name).read_text(encoding="utf-8"))
            states = {}
            for mask in range(16):
                if inline and mask & (LEFT | RIGHT) or gate == "Latch" and mask & REAR and mask & OUTPUT:
                    continue
                model = plate(gate, mask)
                model.pack()
                name = f"{gate}_Gate{mask}"
                b.write_report(name, model, px.SIGNALS)
                assert model.to_json() == mesh, name
                save_png(model.texture, gates.OUT / (name + ".png"))
                states[f"Gate{mask}"] = {
                    "CustomModel": gates.BASE + mesh_name,
                    "CustomModelTexture": [{"Texture": gates.BASE + name + ".png", "Weight": 1}],
                }
            rest = states.pop("Gate0")
            b.logic_item(gate, kind, plate(gate, 0), gates.BOUNDS, rest, states, ingredients, rotation="NESW")
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_memory_gates()
