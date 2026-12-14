"""Build the two compact Signals timing plates with python tools/art/timing_gates.py."""

import json

import build as b
import compact_gates as gates
from infinite_art import pixel as px
from infinite_art.model import save_png
from infinite_art.pixel import CABLE_RED, CARBON, CERAMIC, HONEY

# SignalLogic.Kind numbers and workbench ingredients.
PLATES = {
    "Timer": (24, [("Signals_Pulse_Gate", 1), ("Signals_NOT", 1), ("Signals_Wire", 1)]),
    "Pulse_Extender": (25, [("Signals_Repeater", 1), ("Signals_Latch", 1), ("Signals_Wire", 1)]),
}


def phases(name):
    """State suffix, live terminals and illuminated segments."""
    if name == "Timer":
        for count in range(8):
            yield "Dial" + str(count), 0, count
        yield "Pulse", gates.OUTPUT, 8
        yield "Last", gates.REAR | gates.OUTPUT, 8
        yield "Stopped", gates.REAR, 0
    else:
        yield "Ready", 0, 0
        yield "Armed", gates.REAR, 8
        yield "Live", gates.REAR | gates.OUTPUT, 8
        for count in range(1, 9):
            yield "Hold" + str(count), gates.OUTPUT, count


def dial(panel, lit, paused):
    # Clockwise looking down the line. Local +Z (the bottom of the texture) is the front.
    sectors = ((8, 13, 11, 14), (5, 11, 7, 13), (3, 8, 5, 10), (5, 5, 7, 7),
               (8, 4, 11, 5), (12, 5, 14, 7), (14, 8, 16, 10), (12, 11, 14, 13))
    for index, box in enumerate(sectors):
        ramp, tone = (CABLE_RED, 4) if lit == 8 else (HONEY, 7) if index < lit else (CARBON, 5)
        px.rect(panel, ramp, tone, *box)
    if paused:
        for x in (8, 11):
            px.rect(panel, CERAMIC, 5, x, 7, x + 1, 11)
    else:
        px.rect(panel, CERAMIC, 5, 9, 8, 10, 11)
        px.rect(panel, CERAMIC, 5, 7, 8, 8, 9)


def hold(panel, lit):
    # The long white pulse stays visible while the amber bars count down to release.
    for x in (3, 15):
        px.rect(panel, CERAMIC, 5, x, 5, x + 1, 12)
    px.rect(panel, CERAMIC, 5, 3, 12, 16, 13)
    px.rect(panel, CERAMIC, 5, 1, 5, 2, 6)
    px.rect(panel, CERAMIC, 5, 16, 5, 17, 6)
    for index in range(8):
        ramp, tone = (HONEY, 7) if index < lit else (CARBON, 4)
        px.rect(panel, ramp, tone, 6 + index, 5, 6 + index, 10)


@b.painter
def diagram(face, w, h, seed, name, delay, mask, lit):
    panel = px.fill(w, h, CARBON, 2)
    px.border(panel, CARBON, 0, 0, w - 1, h - 1, 0, 1, 4, 3)
    gates.lamps(panel, mask, False)
    if name == "Timer":
        dial(panel, lit, mask & gates.REAR)
    else:
        hold(panel, lit)
    for index in range(4):
        y = 4 + index * 3
        ramp = CERAMIC if index < delay else CARBON
        px.rect(panel, ramp, 5, 18, y, 20, y + 1)
    return panel


def plate(name, delay, mask, lit):
    model = gates.plate("Diode", mask)
    panel = next(node for node in model.nodes if node.name == "Diagram")
    panel.paint["top"] = diagram(name, delay, mask, lit)
    return model


def build_timing_gates():
    seed = b._made[0]
    try:
        b._made[0] = 32300
        mesh = json.loads((gates.OUT / "Inline_Gate.blockymodel").read_text(encoding="utf-8"))
        for name, (kind, ingredients) in PLATES.items():
            states = {}
            for delay in range(1, 5):
                for phase, mask, lit in phases(name):
                    model = plate(name, delay, mask, lit)
                    model.pack()
                    state = f"Time{delay}{phase}"
                    texture = f"{name}_{state}"
                    b.write_report(texture, model, px.SIGNALS)
                    assert model.to_json() == mesh, texture
                    save_png(model.texture, gates.OUT / (texture + ".png"))
                    states[state] = {
                        "CustomModel": gates.BASE + "Inline_Gate.blockymodel",
                        "CustomModelTexture": [{"Texture": gates.BASE + texture + ".png", "Weight": 1}],
                        "InteractionHint": "signals.interactionHints.timing" + str(delay),
                    }
            rest = states.pop("Time1Dial0" if name == "Timer" else "Time1Ready")
            b.logic_item(name, kind, plate(name, 1, 0, 0), gates.BOUNDS, rest, states, ingredients,
                         hint="timing1", rotation="NESW")
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_timing_gates()
