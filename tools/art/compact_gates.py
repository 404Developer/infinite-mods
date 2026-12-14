"""Build inline and three-input Signals plates with python tools/art/compact_gates.py."""

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, save_png
from infinite_art.pixel import CABLE_RED, CARBON, CERAMIC, HONEY

BASE = "Blocks/Infinite/Signals/"
OUT = b.SIGNALS / "Common" / BASE
BOUNDS = [((-13, 0, -14), (13, 4, 14))]
LEFT, RIGHT, OUTPUT, REAR = 1, 2, 4, 8

# SignalLogic.Kind ordinal, ingredients. A third port upgrades an existing two-input plate.
WIRE = ("Signals_Wire", 1)
INLINE = {
    "Diode": (12, [("Ingredient_Bar_Iron", 1), WIRE]),
    "NOT": (13, [("Signals_Diode", 1), ("Signals_Torch", 1)]),
    "Pulse_Gate": (14, [("Signals_Diode", 1), ("Signals_Repeater", 1)]),
}
THREE_INPUT = {
    "Multiplexer": (15, [("Signals_Diode", 2), ("Signals_NOT", 1), WIRE]),
    "AND3": (16, [("Signals_AND", 1), WIRE]),
    "NAND3": (17, [("Signals_NAND", 1), WIRE]),
    "OR3": (18, [("Signals_OR", 1), WIRE]),
    "NOR3": (19, [("Signals_NOR", 1), WIRE]),
}


def lamps(panel, state, sides):
    # Top texture coordinates run from -Z to +Z. Looking along the arrow, +X is on the left.
    rear = CABLE_RED if state & REAR else CARBON
    px.rect(panel, rear, 4, 5, 0, 16, 1)
    if not sides:
        px.rect(panel, rear, 4, 8, 2, 13, 2)
    else:
        for bit, edge in ((LEFT, panel[:, ::-1]), (RIGHT, panel)):
            ink = CABLE_RED if state & bit else CARBON
            px.rect(edge, ink, 4, 0, 7, 2, 16)
            px.rect(edge, ink, 4, 3, 10, 3, 13)
            px.rect(edge, ink, 4, 4, 11, 4, 12)

    # The output changes one step after the inputs. The arrow follows the actual output.
    ink, tone = (CABLE_RED, 4) if state & OUTPUT else (CARBON, 5)
    for x in range(5, 17):
        y = 15 + min(x - 5, 16 - x) * 4 // 5
        px.rect(panel, ink, tone, x, y, x, y + 2)
    px.rect(panel, ink, tone, 5, 22, 16, 23)


def inline_symbol(panel, gate):
    if gate == "Pulse_Gate":
        # Draw the rising edge on the left when looking along the arrow.
        for edge in (panel, panel[:, ::-1]):
            px.rect(edge, CERAMIC, 5, 2, 5, 7, 6)
            px.rect(edge, CERAMIC, 5, 6, 5, 7, 12)
        px.rect(panel, CERAMIC, 5, 8, 11, 13, 12)
    else:
        for r in range(6):
            px.rect(panel, CERAMIC, 5, 5 + r, 4 + r, 16 - r, 4 + r)
        if gate == "NOT":
            px.border(panel, HONEY, 9, 10, 12, 13, 7)
        else:
            px.rect(panel, CERAMIC, 5, 5, 11, 16, 12)


def selector(panel, rear):
    """An amber switch blade points at the selected terminal even when both lines are low."""
    # With the selector off the right input passes. Mirror the entire switch for the left.
    if rear:
        panel = panel[:, ::-1]
    for edge in (panel, panel[:, ::-1]):
        px.rect(edge, CERAMIC, 5, 4, 8, 6, 10)
    for step in range(5):
        px.rect(panel, HONEY, 7, 6 + step, 8 + step, 7 + step, 9 + step)
    px.rect(panel, CERAMIC, 5, 9, 12, 12, 14)


def three_input_symbol(panel, gate):
    """Three slots in the white diagram distinguish these from two-input schematics."""
    is_and = gate.endswith("AND3")
    for x in range(5, 17):
        r = min(x - 5, 16 - x)
        start = 3 if is_and else 3 + (0, 0, 1, 1, 2, 2)[r]
        end = (7, 9, 10, 10, 11, 11)[r] if is_and else (6, 7, 8, 9, 10, 11)[r]
        px.rect(panel, CERAMIC, 5, x, start, x, end)
    for x in (8, 10, 12):
        px.rect(panel, CARBON, 2, x, 6, x, 8)
    if gate.startswith("N"):
        px.border(panel, HONEY, 9, 12, 12, 15, 7)


@b.painter
def diagram(face, w, h, seed, gate, state):
    panel = px.fill(w, h, CARBON, 2)
    px.border(panel, CARBON, 0, 0, w - 1, h - 1, 0, 1, 4, 3)
    lamps(panel, state, gate in THREE_INPUT)
    if gate in INLINE:
        inline_symbol(panel, gate)
    elif gate == "Multiplexer":
        selector(panel, state & REAR)
    else:
        three_input_symbol(panel, gate)
    return panel


def plate(gate, state):
    parts = sh.slab("Base", sh.rounded(26, 28), 0, 2, b.solid(CARBON, 2))
    parts += sh.slab("Panel", sh.rounded(24, 26), 2, 3, b.solid(CERAMIC, 3))
    for bit, label, x, z in ((REAR, "Rear", 0, -15), (OUTPUT, "Front", 0, 15),
                             (LEFT, "Left", 14.5, 0), (RIGHT, "Right", -14.5, 0)):
        if x and gate in INLINE:
            continue
        parts.append(Box(label, (x, 1, z), size=(3, 2, 6) if x else (6, 2, 2),
                         paint=b.cable_skin(5 if state & bit else 2), shading="fullbright"))
    parts.append(Box("Diagram", (0, 3.5, 0), size=(22, 1, 24), shading="fullbright",
                     paint={"top": diagram(gate, state), "*": b.solid(CARBON, 1)}))
    return Model(parts)


def build_group(gates, mesh_name, masks):
    mesh = None
    for gate, (kind, recipe) in gates.items():
        states = {}
        for mask in masks:
            model = plate(gate, mask)
            model.pack()
            name = f"{gate}_Gate{mask}"
            b.write_report(name, model, px.SIGNALS)
            if mesh is None:
                mesh = model.to_json()
                b.write_small_json(OUT / (mesh_name + ".blockymodel"), mesh)
            else:
                assert model.to_json() == mesh, name
            save_png(model.texture, OUT / (name + ".png"))
            states[f"Gate{mask}"] = {
                "CustomModel": BASE + mesh_name + ".blockymodel",
                "CustomModelTexture": [{"Texture": BASE + name + ".png", "Weight": 1}],
            }
        rest = states.pop("Gate0")
        b.logic_item(gate, kind, plate(gate, 0), BOUNDS, rest, states, recipe, rotation="NESW")


def build_compact_gates():
    seed = b._made[0]
    try:
        b._made[0] = 30700
        build_group(INLINE, "Inline_Gate", (0, OUTPUT, REAR, REAR | OUTPUT))
        build_group(THREE_INPUT, "Three_Input_Gate", range(16))
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_compact_gates()
