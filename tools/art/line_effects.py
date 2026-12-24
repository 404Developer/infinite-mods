"""Connection markers, power indicators and live transmission lines."""

import json

import numpy as np
from PIL import Image, ImageDraw

import build as b
import transmission as t
from infinite_art import pixel as px
from infinite_art.model import Box, Model, save_png, write_json
from infinite_art.particles import span
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL


@b.painter
def live_wire(face, w, h, seed):
    """A continuous white filament inside a cyan sheath with short crimp sleeves."""
    u, v = px.grid(w, h)
    s, r = (u, v) if w > h else (v, u)
    img = px.image(TEAL, np.where(r == 0, 3, 2))
    img[s < 2, :3] = TEAL(1)
    img[s == 2, :3] = TEAL(3)
    img[r == 1, :3] = PEARL(4)
    return img


def live_spans():
    """Match the length, origin and diameter of the dark display at every scale."""
    end = b.solid(TEAL, 3)
    paint = {"*": live_wire(), "front": end, "back": end}
    for length in t.SPANS:
        pieces = [Box(f"Line{i}", (0, 0, (i + .5 - length / 2) * 32), size=(3.2, 3.2, 32),
                      paint=paint, shading="fullbright") for i in range(length)]
        t.display(f"Transmission_Span_{length}_Live", t.POLE, Model(pieces))


@b.painter
def band(face, w, h, seed, ramp):
    """The lip on each porcelain disc catches the light above a darker bevel."""
    x, y = px.grid(w, h)
    tone = np.where(y == 0, ramp.top, 2)
    tone[(x + y) % 8 == 0] -= 1
    tone[y == h - 1] = 1 if ramp == AMBER else 2
    return px.image(ramp, tone)


@b.painter
def indicator(face, w, h, seed, state, ramp):
    """Readable from above on the caps and at eye level on the cabinet."""
    img = px.fill(w, h, DEEP_TEAL, 0)
    if state == "Paused":
        # Thin vertical bars on the narrow lamps, heavier ones on the front panel.
        width = 2 if w >= 10 else 1
        inset = 0 if h == 3 else 1
        for x in (w // 2 - width - 1, w // 2 + 1):
            px.rect(img, AMBER, 3, x, inset, x + width - 1, h - 1 - inset)
            px.rect(img, AMBER, 4, x, inset, x + width - 1, inset)
        return img
    if w > 8:
        for x in (0, w - 1):
            px.rect(img, ramp, 2, x, 0, x, h - 1)
            px.rect(img, ramp, 3, x, 0, x, 2)
    else:
        px.border(img, ramp, 0, 0, w - 1, h - 1, ramp.top, 2, 1, 2)
    if state == "Linked":
        # A short wire between two sockets.
        y = h // 2
        px.rect(img, ramp, 3, 2, y, w - 3, y)
        for x in (2, w - 3):
            px.rect(img, ramp, 4, x, y - 1, x, y + 1)
        return img
    if state == "Working":
        glyph = ("##...", ".##..", "..##.", ".##..", "##...")
        if w > 8:
            glyph = tuple(row + row for row in glyph)
    elif w > 8:
        glyph = ("....####", "..####..", ".######.", "....##..", "..###...", ".##.....")
    else:
        glyph = ("..##.", ".##..", "#####", "..##.", "..#..")
    for y, row in enumerate(glyph, (h - len(glyph)) // 2):
        for x, mark in enumerate(row, (w - len(row)) // 2):
            if mark == "#":
                px.put(img, PEARL, 4, x, y)
    return img


@b.painter
def rail(face, w, h, seed):
    """A recessed light strip runs around the base of every charged socket."""
    img = px.fill(w, h, FRAME, 0)
    img[-1, :, :3] = TEAL(2)
    img[-1, 1::5, :3] = TEAL(3)
    return img


def instruments(terminal, state):
    """Lower amber ring for a link, upper cyan ring for charge, green brushes for flow."""
    live = state in ("Charged", "ChargedSolo", "Working")
    linked = state in ("Linked", "Charged", "Working")
    ramp = EMERALD if state == "Working" else TEAL if live else AMBER
    model = t.power(terminal)
    lower, upper = band(AMBER), band(TEAL)
    glass, screen, strip = t.lens(ramp), indicator(state, ramp), rail()
    bezel = b.solid(FRAME, 0)
    for part, _, pos in model._walk():
        name = part.name
        if name.startswith("Skirt") and pos[1] == 15 and linked:
            part.paint = lower
        elif name.startswith("Skirt") and pos[1] == 21 and live:
            part.paint = upper
        elif live and name.startswith(("Girdle_", "Ring_")):
            part.paint = {"*": strip, "top": part.painter("top"), "bottom": part.painter("bottom")}
        elif name.startswith("Crown") or name == "Heart":
            part.paint = {"*": bezel if state == "Paused" else glass, "top": screen}
        elif name == "Window" and not terminal:
            part.paint = {"*": bezel, "front": screen}
        elif state == "Paused" and (name == "Bar" or name.startswith("Signal")):
            sides = ("left", "right") if part.size[0] == 1 else ("front", "back")
            part.paint = {"*": bezel, **dict.fromkeys(sides, screen)}
        elif name.startswith(("Signal", "Contact", "Trace")) or name == "Bar":
            part.paint = glass
        else:
            continue
        part.shading = "fullbright"
    return model


def controller(name):
    """Retain the original assembly, brush animation, crown spark and item in hand."""
    path = t.ITEMS / f"Circuitry_{name}.json"
    data = json.loads(path.read_text(encoding="utf-8"))
    states = data["BlockType"]["State"]["Definitions"]
    for state, color in (("Linked", "#431"), ("Paused", "#521"), ("Working", "#185"),
                         ("Charged", "#168"), ("ChargedSolo", "#168")):
        b._made[0] = t.SEED
        label = name + "_" + state
        t.save(label, instruments(name == t.TERMINAL, state))
        states.setdefault(state, {}).update(t.look(label, color=color))
    if name == t.POLE:
        # The fitted pole forwards Use to the network screen.
        for state, entry in states.items():
            if state in ("Fit", "Unfold"):
                entry.update(InteractionHint=None, Interactions={"Use": None})
            elif state != "Fold":
                entry.pop("Interactions", None)
                entry["InteractionHint"] = "circuitry.interactionHints.transmission"
    write_json(path, data)


def discharge():
    """One forked arc at the wire, then a few fragments that fall away."""
    label = "Circuitry_Line_Zap"
    texture = f"Particles/Textures/Infinite/{label}.png"
    folder = t.ROOT / "Server/Particles/Infinite/Circuitry"
    paths = (
        (((10, 10), (16, 13), (13, 15), (18, 17), (16, 19), (21, 22)),
         ((16, 16), (21, 13), (23, 14))),
        (((4, 3), (14, 8), (10, 11), (20, 15), (15, 19), (26, 27)),
         ((16, 14), (21, 9), (23, 11), (29, 5)),
         ((16, 18), (10, 22), (9, 20), (4, 25))),
        (((7, 2), (11, 6), (8, 9), (15, 12)),
         ((16, 13), (21, 8), (24, 9), (29, 3)),
         ((23, 29), (15, 22), (20, 20), (15, 17)),
         ((12, 21), (6, 22), (3, 27))),
        (((5, 3), (8, 6)), ((22, 6), (25, 4)), ((4, 28), (6, 25)), ((22, 27), (24, 29))),
    )
    sheet = np.zeros((32 * len(paths), 32, 4))
    for i, forks in enumerate(paths):
        mask = Image.new("L", (32, 32))
        draw = ImageDraw.Draw(mask)
        for width in (3, 1):
            for points in forks:
                draw.line(points, fill=width, width=width)
        frame = sheet[i * 32:(i + 1) * 32]
        strokes = np.asarray(mask)
        frame[strokes == 3] = (*TEAL(2 if i < 3 else 3), 1)
        frame[strokes == 1] = (*PEARL(4), 1)
    assert px.off_palette(sheet, t.RAMPS) == 0
    save_png(sheet, t.COMMON / texture)
    write_json(folder / f"Spawners/{label}.particlespawner", {
        "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard",
        "LinearFiltering": False, "LightInfluence": 0, "ParticleRotateWithSpawner": False,
        "SpawnBurst": True, "SpawnRate": span(30, 30), "TotalParticles": span(1, 1),
        "MaxConcurrentParticles": 1, "ParticleLifeSpan": span(.18, .23),
        "InitialVelocity": {"Speed": span(0, 0), "Yaw": span(0, 0), "Pitch": span(0, 0)},
        "Particle": {
            "Texture": texture, "FrameSize": {"Width": 32, "Height": 32},
            "ScaleRatioConstraint": "OneToOne", "UVOption": "RandomFlipUV",
            "InitialAnimationFrame": {"Scale": {"X": span(.64, .88)}, "Opacity": 1, "FrameIndex": span(0, 0)},
            "Animation": {
                "0": {"FrameIndex": span(0, 0), "Opacity": 1},
                "20": {"FrameIndex": span(1, 1)},
                "54": {"FrameIndex": span(2, 2), "Opacity": 1},
                "78": {"FrameIndex": span(3, 3), "Opacity": .9},
                "100": {"Opacity": 0},
            },
        },
    })
    write_json(folder / f"{label}.particlesystem", {
        "Spawners": [{"SpawnerId": label}], "LifeSpan": .3, "CullDistance": 60, "BoundingRadius": 1,
    })


def build_line_effects():
    seed = b._made[0]
    try:
        controller(t.POLE)
        controller(t.TERMINAL)
        live_spans()
        discharge()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_line_effects()
