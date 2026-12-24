"""Colour-coded circuit cartridges. Each working head displays exactly its fitted effects."""

import json
from pathlib import Path
from runpy import run_path

import build as b
import power
from core_parts import block, lit, pad
from infinite_art import anim, module_control_screen, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from production_addons import fitting

# The same index that determines each crafting result determines the inlaid symbols.
CATALOG = run_path(str(Path(__file__).resolve().parents[1] / "recipes/splice_jobs.py"))
KEYS = {
    "Speed": (AMBER, ("#..#.", ".#..#", "..#.#", ".#..#", "#..#.")),
    "Efficiency": (EMERALD, ("..##.", ".##..", "#####", "..##.", ".##..")),
    "Capacitor": (VIOLET, ("..#..", "#####", ".....", "#####", "..#..")),
    "Processing": (DEEP_TEAL, ("####.", "#..#.", "#####", ".#..#", ".####")),
    "Yield": (PEARL, ("..#..", ".###.", "##.##", ".###.", "..#..")),
    "Range": (AMBER, ("##.##", "#...#", "..#..", "#...#", "##.##")),
    "Harvest": (EMERALD, ("..#..", "#.#.#", ".###.", "#.#.#", ".###.")),
    "Fluid": (DEEP_TEAL, ("..#..", ".###.", "##.##", "#####", ".###.")),
}


@b.painter
def stamp(face, w, h, seed, key, on):
    colour, pattern = KEYS[key]
    image = px.fill(w, h, colour, 2 if on else 1)
    px.rect(image, colour, colour.top, 0, 0, w-1, 0)
    px.rect(image, colour, 0, 0, h-1, w-1, h-1)
    for j, row in enumerate(pattern):
        for i, p in enumerate(row):
            if p == "#":
                px.put(image, FRAME, 0, i+(w-5)//2, j+(h-5)//2+1)
    for j, row in enumerate(pattern):
        for i, p in enumerate(row):
            if p == "#":
                px.put(image, FRAME if colour == PEARL else PEARL, 0 if colour == PEARL else 4,
                       i+(w-5)//2, j+(h-5)//2)
    return image


def pattern(count):
    """Position, width and depth of each independent slide above the standard pad."""
    if count == 2:
        return [(-5, 0, 8, 14), (5, 0, 8, 14)]
    if count == 3:
        return [(-7, 0, 6, 12), (0, 0, 6, 16), (7, 0, 6, 12)]
    return [(-5, -5, 8, 8), (5, -5, 8, 8), (-5, 5, 8, 8), (5, 5, 8, 8)]


def cassette(on, keys):
    out = pad()
    out += sh.slab("Platen", sh.rounded(22, 22, (3, 2, 1)), 6, 9, b.metal(FRAME))
    count = len(keys)
    for i, (x, z, w, d) in enumerate(pattern(count)):
        key = keys[i]
        tint = KEYS[key][0]
        out.append(block("Boot", (x, 10.5, z), (w-2, 3, d-2), DEEP_TEAL))
        slide = [block("Shield", (0, 0, 0), (w, 3, d), tint),
                 Box("Inlay", (0, 2, 0), size=(w, 1, d),
                     paint={**b.metal(tint), "top": stamp(key, on)})]
        out.append(Node(f"Cam{i}", (x, 12, z), children=slide))
    if count < 4:
        for side in (-1, 1):
            out.append(block("Rail", (0, 10.5, 9*side), (16, 3, 2), PEARL))
            out.append(block("Bus", (0, 12.5, 9*side), (14, 1, 2), FRAME))
            for i, key in enumerate(keys):
                x = (i - (count-1)/2) * (8 if count == 2 else 5)
                out.append(lit("Lamp", (x, 13.5, 9*side), (4, 1, 2), KEYS[key][0], 3 if on else 1, on))
    else:
        # Two external conductors identify fittings that consume two slots.
        for side in (-1, 1):
            out.append(block("Rail", (side*10, 10.5, 0), (2, 3, 16), PEARL))
            out.append(lit("Coupler", (side*10, 12.5, 0), (2, 1, 10), VIOLET, 3 if on else 1, on))
    if count == 5:
        # The fifth head bridges all four slides on an independent centre post.
        out += [block("Post", (0, 12.5, 0), (2, 7, 2), VIOLET),
                block("Socket", (0, 16.5, 0), (8, 1, 8), FRAME),
                Box("Seal", (0, 18, 0), size=(7, 2, 7),
                    paint={**b.metal(PEARL), "top": stamp(keys[-1], on)})]
    return Model(out)


def splice(name, keys, recipe=()):
    count = len(keys)
    slides = pattern(count)
    boxes = [((-11, 6, -8), (11, 9, 8)), ((-8, 6, -11), (8, 9, 11)), ((-10, 6, -10), (10, 9, 10))]
    motions = {}
    for i, (x, z, w, d) in enumerate(slides):
        boxes.append(((x-w/2, 9, z-d/2), (x+w/2, 15.5, z+d/2)))
        # Each contact rises a pixel in sequence, leaving the space below the central seal clear.
        start = 16*i
        path = [(start+t, (0, h, 0)) for t, h in ((0, 0), (7, 1), (12, 1), (16, 0))]
        motions[f"Cam{i}"] = ([(0, (0, 0, 0))] if i else []) + path
    if count < 4:
        boxes.extend([((-8, 9, z), (8, 14, z+2)) for z in (-10, 8)])
    else:
        boxes.extend([((x, 9, -8), (x+2, 13, 8)) for x in (-11, 9)])
    if count == 5:
        boxes.append(((-4, 9, -4), (4, 19, 4)))
    fitting(name, lambda on: cassette(on, keys), anim.machine({}, moves=motions, frames=16*len(slides)+8), boxes, recipe)


def interaction(name, hint, page):
    path = power.ITEMS / f"Circuitry_{name}_Module.json"
    item = json.loads(path.read_text(encoding="utf-8"))
    action = {"Type": "OpenCustomUI", "Page": {"Id": f"Circuitry_{page}_Module"}}
    if name == "Heart":
        # The component returns only the housing actually supplied to the Splicer.
        item["BlockType"]["Gathering"]["Breaking"]["DropList"] = "Empty"
        item["BlockType"]["BlockEntity"]["Components"]["CircuitryModule"]["Heart"] = True
    item["BlockType"]["InteractionHint"] = "circuitry.interactionHints." + hint
    item["BlockType"]["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [action]}}
    write_json(path, item)


def expandable_modules():
    patterns = [
        ("Synergy", "Speed", "Efficiency", "Prism", VIOLET, "..#..|.#.#.|#.#.#|.#.#.|..#.."),
        ("Acceptor", "Capacitor", "Efficiency", "Silicon", DEEP_TEAL, "..#..|..#..|#.#.#|.###.|..#.."),
        ("Hunter", "Range", "Yield", "Cobalt", AMBER, ".###.|#...#|#.#.#|#...#|.###."),
        ("Burst", "Speed", "Processing", "Carbon", EMERALD, "...##|..##.|#####|.##..|##..."),
        ("Quarry", "Range", "Processing", "Steel", AMBER, "#.#.#|#.#.#|#.#.#|.###.|..#.."),
        ("Extender", "Range", "Efficiency", "Copper", EMERALD, "..#..|..#..|#####|..#..|..#.."),
        ("Bank", "Capacitor", "Range", "Steel", VIOLET, "#####|#...#|#####|#...#|#####"),
        ("Heart", "Processing", "Efficiency", "Prism", VIOLET, ".#.#.|#####|#####|.###.|..#.."),
        ("Specimen", "Harvest", "Efficiency", "Silicon", PEARL, "..#..|.###.|#...#|.###.|..#.."),
    ]
    for name, key, partner, core, color, marking in patterns:
        KEYS[name] = (color, marking.split("|"))
        parts = ["Circuitry_Capacitor" if k == "Capacitor" else f"Circuitry_{k}_Module" for k in (key, partner)]
        splice(name, [name, key], [(parts[0], 1), (parts[1], 1), (f"Circuitry_Core_{core}", 1)])


def build_module_splices():
    initial = b._made[0]
    try:
        expandable_modules()
        names = CATALOG["NAMES"]
        for mask, name in names.items():
            if mask not in CATALOG["EXISTING"]:
                splice(name, [names[bit] for bit in (1, 2, 4, 8, 16) if mask & bit])
        for name, keys in CATALOG["FIELD"].items():
            splice(name, keys)
        path = power.ITEMS / "Circuitry_Irrigation_Module.json"
        item = json.loads(path.read_text(encoding="utf-8"))
        item["Tags"] = {"Infinite": ["FluidPort"]}
        write_json(path, item)
        interaction("Cultivation", "harvestFilter", "Harvest")
        interaction("Heart", "heart", "Harvest")
        interaction("Control", "controlPanel", "Control")
        module_control_screen.save_all()
    finally:
        b._made[0] = initial


if __name__ == "__main__":
    build_module_splices()
