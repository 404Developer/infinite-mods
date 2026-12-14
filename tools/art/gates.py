"""Build the two-input gate plates with python tools/art/gates.py."""

from build import (SIGNALS, Box, Model, cable_skin, logic_item, painter, px, save_png, sh,
                   solid, write_report, write_small_json)


# SignalLogic.Kind ordinal and wire count for the recipe.
GATES = {
    "AND":  (4, 4),
    "NAND": (5, 3),
    "OR":   (6, 3),
    "NOR":  (7, 2),
    "XOR":  (8, 4),
    "XNOR": (9, 4),
}


@painter
def gate_display(face, w, h, seed, gate, state):
    """The symbol always points to the front. A ring at its tip marks inversion."""
    panel = px.fill(w, h, px.CARBON, 2)
    px.border(panel, px.CARBON, 0, 0, w - 1, h - 1, 0, 1, 4, 3)
    # Looking from the rear toward +Z, the left terminal is on the +X side.
    for bit, side in ((1, panel[:, ::-1]), (2, panel)):
        ink = px.CABLE_RED if state & bit else px.CARBON
        px.rect(side, ink, 4, 0, 7, 2, 16)
        px.rect(side, ink, 4, 3, 10, 3, 13)
        px.rect(side, ink, 4, 4, 11, 4, 12)

    # White schematics on a recessed graphite display.
    for x in range(5, 17):
        i = min(x - 5, 16 - x)
        if gate.endswith("AND"):
            start = 2
            stop = (7, 9, 10, 10, 11, 11)[i]
        else:
            arc = (0, 0, 1, 1, 2, 2)[i]
            start = 2 + arc
            if gate.startswith("X"):
                px.rect(panel, px.CERAMIC, 4, x, start - 1, x, start)
                start += 3
            stop = (5, 7, 8, 9, 10, 11)[i]
        px.rect(panel, px.CERAMIC, 5, x, start, x, stop)
    if gate in ("NAND", "NOR", "XNOR"):
        px.border(panel, px.HONEY, 9, 12, 12, 15, 7)

    # A wide arrow and front bar follow the output, including during a pending change.
    ink = px.CABLE_RED if state & 4 else px.CARBON
    tone = 4 if state & 4 else 5
    for x in range(5, 17):
        y = 15 + min(x - 5, 16 - x) * 4 // 5
        px.rect(panel, ink, tone, x, y, x, y + 2)
    px.rect(panel, ink, tone, 5, 22, 16, 23)
    return panel


def gate_model(gate, state):
    parts = sh.slab("Base", sh.rounded(26, 28), 0, 2, solid(px.CARBON, 2))
    parts += sh.slab("Panel", sh.rounded(24, 26), 2, 3, solid(px.CERAMIC, 3))
    for bit, x in ((1, 1), (2, -1)):
        parts.append(Box("Input", (x * 14.5, 1, 0), size=(3, 2, 6),
                         paint=cable_skin(5 if state & bit else 2), shading="fullbright"))
    parts.append(Box("Output", (0, 1, 15), size=(6, 2, 2),
                     paint=cable_skin(5 if state & 4 else 2), shading="fullbright"))
    parts.append(Box("Diagram", (0, 3.5, 0), size=(22, 1, 24), shading="fullbright",
                     paint={"top": gate_display(gate, state), "*": solid(px.CARBON, 1)}))
    return Model(parts)


def build_gates():
    base = "Blocks/Infinite/Signals/"
    out = SIGNALS / "Common" / base
    bounds = [((-13, 0, -14), (13, 4, 14))]
    geometry = gate_model("AND", 0)
    geometry.pack()
    shared_model = geometry.to_json()
    write_small_json(out / "Gate.blockymodel", shared_model)
    for gate, (kind, wires) in GATES.items():
        states = {}
        for state in range(8):
            variant = gate_model(gate, state)
            variant.pack()
            assert shared_model == variant.to_json()
            texture = f"{gate}_Gate{state}"
            write_report(texture, variant, px.SIGNALS)
            save_png(variant.texture, out / f"{texture}.png")
            states[f"Gate{state}"] = {
                "CustomModel": base + "Gate.blockymodel",
                "CustomModelTexture": [{"Texture": base + texture + ".png", "Weight": 1}],
            }
        rest = states.pop("Gate0")
        logic_item(gate, kind, gate_model(gate, 0), bounds, rest, states,
                   [("Ingredient_Bar_Iron", 1), ("Signals_Wire", wires)], rotation="NESW")


if __name__ == "__main__":
    build_gates()
