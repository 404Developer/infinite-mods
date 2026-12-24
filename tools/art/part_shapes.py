"""Fit controller and part collision to complete machines, including all frame grades."""

import json
from collections import defaultdict
from importlib import import_module

import numpy as np

import build as b
import machine_layouts
import mining
from assembly_shapes.standalone import BOUNDS
from core_parts import CORES, FRAME_PART
from infinite_art.model import Model, hitbox_json, write_json


HITBOXES = b.CIRCUITRY / "Server/Item/Block/Hitboxes/Infinite"
FAMILIES = {
    "processors": ("Assembler", "Centrifuge", "Powered_Furnace"),
    "metallurgy": ("Foundry", "Grinder"),
    "generators": ("Large_Generator", "Bio_Generator", "Lava_Generator"),
    "refining": ("Refinery", "Refinery_Chamber"),
    "cooling": ("Industrial_Chiller", "Steam_Turbine"),
    "industrial": ("Block_Breaker", "Mining_Laser"),
    "solar": ("Solar_Panel",),
    "hangar": ("Drone_Station",),
    "electrical": ("Large_Battery", "Transmission_Pole"),
    "forge": ("Atomic_Forge",),
    "augmentation": ("Research_Station", "Augmentation_Station"),
    "crystal_plant": ("Crystal_Reactor", "Prism_Ring"),
    "quantum": ("Quantum_Research",),
    "arcane": ("Archive",),
    "workshop": ("Module_Splicer", "Tainted_Refinery"),
}
TRANSITIONS = {"Fit", "Unfold", "Fold"}


def drill_bounds():
    """Fixed surfaces and the swept volume of the carriage in controller space."""
    model = mining.drill(False)
    carriage = next(node for node, _, _ in model._walk() if node.name == "Carriage")
    rotor = next(node for node in carriage.children if node.name == "Rotor")
    moving = {part.name for part, _, _ in Model([carriage])._boxes()}
    rotating = {part.name for part, _, _ in Model([rotor])._boxes()}
    travel = mining.operating(mining.DRILL)["nodeAnimations"]["Carriage"]["position"]
    low = min(key["delta"]["y"] for key in travel)
    high = max(key["delta"]["y"] for key in travel)
    for part, rot, at in model._boxes():
        # The one-texel light sits against the gauge. Target the gauge itself
        # so the trim cannot make the clear space in front of it solid.
        if part.name in rotating or part.name == "DriveBand":
            continue
        half = np.abs(rot) @ (np.asarray(part.extent) / 2)
        lo, hi = at - half, at + half
        if part.name in moving:
            lo[1] += low
            hi[1] += high
        yield lo, hi

    # One continuous envelope for the revolving screw. Step the tip into
    # the well and leave the corners clear around the circular flights.
    for bottom, top, radius in ((18, 20, 6), (20, 24, 11), (24, 62, 16)):
        edge = radius * .5
        middle = radius * .875
        for x, z in ((radius, edge), (middle, middle), (edge, radius)):
            yield (-x, bottom + low, -32 - z), (x, top + high, -32 + z)


def clip_cell(bounds, dx, dy, dz):
    """Clip to a single frame, leaving the controller and neighbouring parts independent."""
    origin = np.array([dx, dy, dz]) * 32
    for lo, hi in bounds:
        start = np.maximum(lo - origin, (-16, 0, -16))
        end = np.minimum(hi - origin, (16, 32, 16))
        if np.all(end > start):
            yield tuple(start), tuple(end)


def quarter_turn(boxes):
    """Turn the front from +Z to +X about the part's own centre."""
    return [((z0, y0, -x1), (z1, y1, -x0)) for (x0, y0, z0), (x1, y1, z1) in boxes]


def drill_shapes():
    """Resolve the controller facing relative to the yaw of each installed part."""
    bounds = list(drill_bounds())
    names = {}
    for y, layer in enumerate(mining.PLANS[mining.DRILL]):
        for row, line in enumerate(layer):
            for col, part in enumerate(line):
                if part != "F":
                    continue
                boxes = list(clip_cell(bounds, col - 1, y, row - 2))
                assert bool(boxes) == (y == 0 or row == 1), (y, row, col)
                for turns in range(4):
                    slot = f"{y}{row}{col}R{turns}"
                    shape = tuple(sorted(boxes))
                    if shape not in names:
                        name = "Circuitry_Drill_" + (slot if boxes else "Clear")
                        names[shape] = name
                        # The codec requires positive bounds even for non-colliding Empty cells.
                        corner = ((-16, 0, -16), (-15.99, .01, -15.99))
                        write_json(HITBOXES / f"{name}.json", hitbox_json(shape or [corner]))
                    yield "BuiltDrill" + slot, names[shape], bool(boxes)
                    boxes = quarter_turn(boxes)


def pole_boxes():
    """The post is shared between both ends and all four frame rotations."""
    # The insulator tapers into a split lug. Only the bed and the short
    # crossarm joints meet the centre block at the edge of the cell.
    for y0, y1, r in ((3, 10, 12.5), (10, 13, 9.125), (13, 19, 8), (19, 24, 6),
                      (24, 29, 6.25), (29, 31, 5.5), (31, 32, 3.5)):
        yield (-r, y0, -r), (r, y1, r)
    for y0, y1, reach, width in ((0, 4, 16, 12), (3, 10.5, 16, 8.5), (10.5, 14, 16, 5.5), (14, 15, 13.5, 3)):
        yield (-reach, y0, -width), (reach, y1, width)
        yield (-width, y0, -reach), (width, y1, reach)


def plan_cells(plan):
    """Yield offsets around the controller in the same order as Blueprint.read."""
    cells = [(x, y, z, char) for y, layer in enumerate(plan["Layers"])
             for z, row in enumerate(layer) for x, char in enumerate(row) if char != " "]
    (centre,) = [cell for cell in cells if cell[3] == "*"]
    for x, y, z, char in cells:
        yield (x - centre[0], y - centre[1], z - centre[2]), None if char == "*" else plan["Key"][char]


def volume_key(boxes):
    """Canonicalize detail boxes and discard duplicates and boxes fully covered by larger ones."""
    distinct = sorted({tuple(tuple(round(float(n), 4) for n in side) for side in box) for box in boxes})
    for low, high in distinct:
        if any(hi - lo < .004 for lo, hi in zip(low, high)):
            continue  # Avoid a zero size after rounding the block coordinates.
        if not any((a, b) != (low, high) and all(x <= u and v <= y for x, u, v, y in zip(a, low, high, b))
                   for a, b in distinct):
            yield low, high


def fit_machine(name, bounds, shapes, hitboxes):
    """Keep motion and charge changes from restoring the controller's full-block hitbox."""
    path = mining.ITEMS / f"Circuitry_{name}.json"
    data = json.loads(path.read_bytes())
    block = data["BlockType"]
    machine_layouts.apply(b.CIRCUITRY, name, block)
    plan = block["BlockEntity"]["Components"]["InfiniteAssembly"]
    bounds = list(machine_layouts.bounds(name, bounds))
    machine_layouts.carried(b.CIRCUITRY, name, data, bounds)
    for lo, hi in bounds:
        if not np.all(np.asarray(hi) > np.asarray(lo)):
            raise ValueError(f"{name}: invalid box {lo} to {hi}")
    for offset, part in plan_cells(plan):
        boxes = tuple(volume_key(clip_cell(bounds, *offset)))
        if part is None:
            if not boxes:
                raise ValueError(f"{name} has no controller surface")
            key = f"Circuitry_Fitted_{name}"
            write_json(HITBOXES / f"{key}.json", hitbox_json(boxes))
            for state, fields in block["State"]["Definitions"].items():
                if state not in TRANSITIONS:
                    fields.update(HitboxType=key, InteractionHitboxType=key)
        elif name != "Transmission_Pole":  # Keep the original fitted post states in existing saves.
            # The part may be turned independently from its controller. See AssemblyVariants.
            if any(abs(i) > 4 for i in offset):
                raise ValueError(f"{name}: part outside blueprint reach at {offset}")
            digits = "".join(str(i + 4) for i in offset)
            for turns in range(4):
                slot = f"{name}_{digits}R{turns}"
                if boxes not in hitboxes:
                    key = f"Circuitry_Fitted_{slot}"
                    write_json(HITBOXES / f"{key}.json", hitbox_json(boxes))
                    hitboxes[boxes] = key
                shapes[part].append(("Built" + slot, hitboxes[boxes], bool(boxes)))
                boxes = tuple(sorted(quarter_turn(boxes)))
    write_json(path, data)


def build_part_shapes():
    """Run last so the same plan drives every compatible part, including upgraded cores."""
    shapes = defaultdict(list)
    frames = shapes[FRAME_PART]
    initial = b._made[0]
    try:
        frames.extend(drill_shapes())
        # Empty cells use the validated tiny corner selector from the drill. Empty material
        # gives them no collision. Parts without a control surface have no menu action.
        hitboxes = {(): "Circuitry_Drill_Clear"}
        for family, names in FAMILIES.items():
            module = import_module("assembly_shapes." + family)
            for name in names:
                fit_machine(name, module.bounds("Circuitry_" + name), shapes, hitboxes)
    finally:
        b._made[0] = initial

    pole = "Circuitry_Pole_Post"
    write_json(HITBOXES / f"{pole}.json", hitbox_json(list(pole_boxes())))

    for core in CORES:
        shapes["Circuitry_Core_" + core[0]] = frames
    for item, variants in shapes.items():
        path = mining.ITEMS / f"{item}.json"
        data = json.loads(path.read_bytes())
        states = data["BlockType"]["State"]["Definitions"]
        built = states["Built"]
        quiet = {k: v for k, v in built.items() if k not in ("InteractionHint", "Interactions")}
        # Aiming through a gap should reach the same surface as a player
        # walking through it, even if a frame has its own selection box.
        if variants is frames:
            states["BuiltPole"] = dict(quiet, HitboxType=pole, InteractionHitboxType=pole)
        for name, hitbox, selectable in variants:
            states[name] = dict(built if selectable else quiet, HitboxType=hitbox, InteractionHitboxType=hitbox)
            if not selectable:
                states[name]["Material"] = "Empty"
        write_json(path, data)

    for item, bounds in BOUNDS.items():
        boxes = tuple(volume_key(clip_cell(bounds, 0, 0, 0)))
        if not boxes:
            raise ValueError(f"{item} has no surface")
        write_json(HITBOXES / f"{item}.json", hitbox_json(boxes))
        path = mining.ITEMS / f"{item}.json"
        data = json.loads(path.read_bytes())
        block = data["BlockType"]
        if block["HitboxType"] != item:
            raise ValueError(f"{item} must own its collision shape")
        block["InteractionHitboxType"] = item
        write_json(path, data)


if __name__ == "__main__":
    build_part_shapes()
