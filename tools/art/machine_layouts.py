"""Keep fitted machines, animations and collision in the same local space as their assembly plans."""

import json
from itertools import product

from infinite_art.model import face_size, quat
from build import write_small_json


# Each plan is read from back to front, bottom to top. A positive turn takes +Z to +X.
LAYOUTS = {
    "Foundry": ([["*F"], ["PH"]], -90),
    "Steam_Turbine": ([["F*"], ["FF"]], 90),
    "Block_Breaker": ([["F*F"]], 90),
    "Large_Battery": ([["*", "F"], ["C", "C"]], -90),
    "Solar_Panel": ([["F F", "P*P", "F F"], ["SSS"] * 3], 90),
    "Mining_Laser": ([["*", "F"]], 0),
    "Drone_Station": ([["FFF", "FFF", "F*F"], ["   ", "F  ", " FF"]], 0),
    "Quantum_Research": ([["*F"], ["FF"]], 0),
}


def transform(name, x, y, z):
    if name == "Mining_Laser":
        return x, y, z + 32
    if name == "Drone_Station":
        return -x, y, z
    if name == "Quantum_Research":
        return 16 + x * 2 / 3, (16 - z) * 2 / 3, (y - 16) * 2 / 3
    turn = LAYOUTS[name][1] // 90
    return turn * z, y, -turn * x


def bounds(name, source):
    if name not in LAYOUTS:
        yield from source
        return
    for low, high in source:
        corners = list(zip(*(transform(name, *p) for p in product(*zip(low, high)))))
        yield tuple(map(min, corners)), tuple(map(max, corners))


def walk(nodes):
    for node in nodes:
        yield node
        yield from walk(node["children"])


def mirror(position, orientation):
    if position:
        position["x"] *= -1
    if orientation:
        orientation["y"] *= -1
        orientation["z"] *= -1


def reflect_shape(shape):
    """Reflect each painted surface about X, including exposed edges with no opposite face."""
    mirror(shape["offset"], None)
    layout = shape["textureLayout"]
    if not layout:
        return
    size = tuple(shape["settings"]["size"][axis] for axis in "xyz")
    swap = {"left": "right", "right": "left"}
    shape["textureLayout"] = {swap.get(side, side): face for side, face in layout.items()}
    for side, face in layout.items():
        # Blockymodel UVs begin at the first corner. A reversed row must start at
        # the far edge of its packed rectangle, even for a stretched box.
        assert not face["angle"]  # Model.pack writes unrotated box faces.
        width, _ = face_size(size, side)
        face["offset"]["x"] += -width if face["mirror"]["x"] else width
        face["mirror"]["x"] = not face["mirror"]["x"]


def scale(vector):
    for key in "xyz":
        vector[key] = round(vector[key] * 2 / 3, 6)


def vec(x, y, z):
    return dict(x=x, y=y, z=z)


def fit(name, path, model):
    nodes = model["nodes"]
    # Loose parts stay full size until the matching instant in the fitting animation.
    if name == "Mining_Laser" and path.stem.endswith("_Fit"):
        for node in nodes[0]["children"]:
            if node["name"] in ("Control", "Frame0"):
                node["position"]["z"] *= -1
    loose = []
    if name == "Quantum_Research" and path.stem.endswith("_Fit"):
        by_name = {n["name"]: n for n in nodes}
        loose = [by_name["Control"], by_name["Frame1"], by_name["Frame2"], by_name["Frame3"]]
        for node, (dx, dy) in zip(loose, [(0, 0), (1, 0), (0, 1), (1, 1)]):
            node["position"] = vec(dx * 32, dy * 32, 0)
        nodes = [n for n in nodes if n["name"] != "Control" and not n["name"].startswith("Frame")]
    for node in walk(nodes):
        if name == "Drone_Station":
            mirror(node["position"], node["orientation"])
            reflect_shape(node["shape"])
        if name == "Quantum_Research":
            scale(node["position"])
            scale(node["shape"]["offset"])
            scale(node["shape"]["stretch"])
    rotation = quat("x", 90) if name == "Quantum_Research" else quat("y", LAYOUTS[name][1])
    root = dict(name="AssemblyAxes", position=vec(*transform(name, 0, 0, 0)),
                orientation=dict(zip("xyzw", rotation)), children=nodes,
                shape=dict(type="none", offset=vec(0, 0, 0), stretch=vec(0, 0, 0),
                           settings=dict(isPiece=False), textureLayout={}, unwrapMode="custom",
                           visible=True, doubleSided=False, shadingMode="flat"))
    model["nodes"] = [root, *loose]
    for i, node in enumerate(walk(model["nodes"]), 1):
        node["id"] = str(i)
        if i > 255:
            raise ValueError(f"Too many nodes on {path}")
    write_small_json(path, model)
    return {n["name"] for n in walk(nodes)}


def apply(resources, name, block):
    if name not in LAYOUTS:
        return
    layers, turn = LAYOUTS[name]
    block["BlockEntity"]["Components"]["InfiniteAssembly"]["Layers"] = layers
    if name == "Large_Battery":
        sides = block["BlockEntity"]["Components"]["InfiniteSides"]["Energy"]
        sides.update(West="Import", North="Export")
    files = {}
    for state in block["State"]["Definitions"].values():
        if "CustomModel" in state:
            anims = files.setdefault(state["CustomModel"], set())
            if "CustomModelAnimation" in state:
                anims.add(state["CustomModelAnimation"])
    if turn:
        files.setdefault(block["CustomModel"], set())
    updated = set()
    for key, animations in files.items():
        path = resources / "Common" / key
        model = json.loads(path.read_bytes())
        if model["nodes"][0]["name"] == "AssemblyAxes":
            continue
        transformed = fit(name, path, model)
        if name not in ("Quantum_Research", "Drone_Station"):
            continue
        for key in animations - updated:
            updated.add(key)
            animfile = resources / "Common" / key
            animation = json.loads(animfile.read_bytes())
            tracks = animation["nodeAnimations"]
            for target in list(tracks):
                track = tracks[target]
                if name == "Quantum_Research":
                    if target.startswith(("Frame4", "Frame5")):
                        del tracks[target]
                    elif target in transformed:
                        for k in track.get("position", []):
                            scale(k["delta"])
                else:
                    for k in track.get("position", []):
                        mirror(k["delta"], None)
                    for k in track.get("orientation", []):
                        mirror(None, k["delta"])
            write_small_json(animfile, animation)


def carried(resources, name, item, surfaces):
    if name not in LAYOUTS:
        return
    states = item["BlockType"]["State"]["Definitions"]
    state = states["On" if name == "Solar_Panel" else "Built"]
    model = json.loads((resources / "Common" / state["CustomModel"]).read_bytes())
    lo = [min(a[i] for a, _ in surfaces) for i in range(3)]
    hi = [max(b[i] for _, b in surfaces) for i in range(3)]
    span = max(y - x for x, y in zip(lo, hi))
    item["Scale"] = round(min(1, 32 / float(span)), 6)
    root = model["nodes"][0]["position"]
    for axis, low, high in zip("xyz", lo, hi):
        root[axis] = round(float(root[axis] - (low + high) / 2 + (span / 2 if axis == "y" else 0)), 6)
    write_small_json(resources / "Common" / item["Model"], model)
