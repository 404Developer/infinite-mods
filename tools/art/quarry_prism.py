"""The Mining Laser's suspended turning mirror, centred on the ray intersection."""

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL

NAME = "Circuitry_Quarry_Prism"
PATH = "Items/Infinite/Circuitry/Mining/Quarry_Prism"
RAMPS = (*px.CIRCUITRY, TEAL)
SPINS = {"LeftFan": ("y", 2), "RightFan": ("y", -2)}


@b.painter
def objective(face, w, h, seed):
    """Sapphire glass, interrupted focusing ring and a bright spot under the ray."""
    x, y = px.grid(w, h)
    u, v = x - (w - 1) / 2, y - (h - 1) / 2
    r = np.hypot(u, v)
    glass = px.image(TEAL, np.where(r < 2.9, 2, 0))
    glass[r > 4.5, :3] = FRAME(1)
    glass[(r < 4.5) & (r > 3.6), :3] = TEAL(2)
    glass[(r < 3) & (u + v < -1), :3] = TEAL(3)
    glass[r <= 1.7, :3] = PEARL(4)
    glass[(np.minimum(abs(u), abs(v)) < 1) & (r > 3), :3] = PEARL(3)
    return glass


@b.painter
def silver(face, w, h, seed):
    """Silvered plate. The long dimension of the reflection follows the incline."""
    x, y = px.grid(w, h)
    u, v = x - (w - 1) / 2, y - (h - 1) / 2
    r = np.hypot(u, v * .707)
    shine = px.image(TEAL, np.where((x + y) % 9 < 2, 2, 1))
    shine[(x + y) % 9 == 2, :3] = TEAL(3)
    shine[r < 4, :3] = TEAL(2)
    shine[r < 2.6, :3] = TEAL(3)
    shine[r < 1.8, :3] = PEARL(4)
    return shine


@b.painter
def light_pipe(face, w, h, seed):
    x, y = px.grid(w, h)
    band = x if w < h else y
    result = px.image(TEAL, np.where(band == 0, 3, 2))
    result[band == 1, :3] = PEARL(4)
    return result


@b.painter
def coil(face, w, h, seed):
    x, y = px.grid(w, h)
    return px.image(EMERALD, 1 + (x % 3 != 0) + (y == 0))


@b.painter
def sight(face, w, h, seed):
    """The exposed edge of the reflector between two gold clamps."""
    x, y = px.grid(w, h)
    edge = np.minimum(x, w - 1 - x)
    rail = px.image(FRAME, np.where(y == 0, 3, 1))
    rail[y == 2, :3] = TEAL(2)
    rail[(y == 2) & (edge >= 7), :3] = TEAL(3)
    rail[(y == 2) & (edge >= 9), :3] = PEARL(4)
    rail[(edge == 2) | (edge == 3), :3] = AMBER(2)
    rail[(edge == 3) & (y == 0), :3] = AMBER(4)
    return rail


def port(name, pitch):
    # Both sockets are built along local +Y. The beam terminates flush with
    # the outer face of the glass, 12/32 of a block from the pivot.
    rim = b.metal(FRAME)
    parts = [
        *sh.slab(name + "Flange", sh.rounded(14, 14, (4, 2, 1, 1)), 7, 9, rim),
        *sh.slab(name + "Bezel", sh.rounded(12, 12, (3, 1, 1)), 9, 11, b.metal(DEEP_TEAL)),
        Box(name + "Lens", (0, 11.5, 0), size=(10, 1, 10),
            paint={"top": objective(), "*": b.metal_side(FRAME, 2, 1, 1)}, shading="fullbright"),
    ]
    shoulder = 5.6 if pitch == -90 else -5.6
    for side, s in (("Left", -1), ("Right", 1)):
        parts.append(Box(name + side + "Lock", (6 * s, 10.1, 0), size=(2, 2.2, 4), paint=b.amber_cap()))
        parts.append(Box(name + side + "Mount", (4.2 * s, 6, shoulder), size=(4, 3, 3), paint=b.enamel()))
    return Node(name, rot=quat("x", pitch), children=parts)


def mirror():
    # The coated face lies in y + z = 0. The two long rails tie the lens
    # flanges into the plate while leaving the reflected light visible.
    parts = [
        Box("Silver", (0, .5, 0), size=(10, 1, 18), shading="fullbright",
            paint={"bottom": silver(), "*": b.metal_side(TEAL, 2, 1, 1)}),
        Box("Backing", (0, 2, 0), size=(11, 2, 16), paint=b.metal(FRAME)),
        Box("Enamel", (0, 4, 0), size=(10, 2, 14), paint=b.enamel()),
        Box("Cooler", (0, 5.5, 0), size=(8, 1, 10),
            paint={**b.metal(DEEP_TEAL), "top": b.vent_panel()}),
        Box("Pilot", (0, 5.5, -6), size=(6, 1, 1), paint=coil(), shading="fullbright"),
    ]
    for i, z in enumerate((-3, 0, 3)):
        parts.append(Box(f"Fin{i}", (0, 6.5, z), size=(6, 1, 1), paint=b.metal(FRAME)))
    for side, s in (("Left", -1), ("Right", 1)):
        parts += [
            Box(side + "Rail", (s * 6, .5, 0), size=(2, 3, 20),
                paint={**b.metal(FRAME), side.lower(): sight()}),
            Box(side + "Strip", (s * 6, -.5, 0), size=(1, 2, 17), paint=b.metal(AMBER)),
        ]
    return Node("Reflector", rot=quat("x", 45), children=parts)


def stabilizer(name, sign):
    """Offset the lift pods behind the mirror to keep the centreline in view."""
    steel, shell = b.metal(FRAME), b.enamel()
    pod = sh.rounded(6, 7, (2, 1))
    fan = Node(name + "Fan", (0, 6, 0), children=[
        Box(name + "Blade", size=(6, 1, 2), paint=b.metal(AMBER)),
        Box(name + "Hub", size=(2, 2, 2.2), paint=steel),
    ])
    parts = [
        Box(name + "Axle", (-3.3 * sign, 1, -2), size=(4, 4, 5), paint=b.metal(AMBER)),
        *sh.slab(name + "Housing", pod, -1, 4, shell),
        *sh.slab(name + "Shoulder", pod, 4, 5, steel),
        fan,
        *sh.slab(name + "Upper", pod, -3, -1, b.metal(DEEP_TEAL)),
        *sh.slab(name + "Winding", sh.rounded(5, 6, (1,)), -5, -3, coil(), shading="fullbright"),
        *sh.slab(name + "Lower", pod, -6, -5, steel),
        *sh.slab(name + "Skirt", sh.rounded(4, 5, (1,)), -7, -6, b.metal(DEEP_TEAL)),
        Box(name + "Glow", (0, -7.5, 0), size=(2, 1, 3), paint=coil(), shading="fullbright"),
    ]
    return Node(name, (sign * 10, 2, 4.5), children=parts)


def prism():
    parts = [
        port("Input", -90), port("Output", 180), mirror(),
        Box("Incoming", (0, 0, -3), size=(3, 3, 8), paint=light_pipe(), shading="fullbright"),
        Box("Reflected", (0, -3, 0), size=(3.12, 8, 3), paint=light_pipe(), shading="fullbright"),
        stabilizer("Left", -1), stabilizer("Right", 1),
    ]
    return Model([Node("Prism", children=parts)])


def check_optics(model):
    """Check both ray endpoints and the actual reflecting plane in model space."""
    faces = {(p.box.name, p.face): p.corners for p in model.placed}
    inlet = faces["InputLens", "top"].mean(axis=0)
    outlet = faces["OutputLens", "top"].mean(axis=0)
    plate = faces["Silver", "bottom"]
    assert np.allclose(inlet, (0, 0, -12), atol=2e-5, rtol=0)
    assert np.allclose(outlet, (0, -12, 0), atol=2e-5, rtol=0)
    assert np.allclose(plate.mean(axis=0), 0, atol=2e-5)
    normal = np.cross(plate[1] - plate[0], plate[3] - plate[0])
    normal /= np.linalg.norm(normal)
    reflected = -inlet + 2 * (inlet @ normal) * normal
    assert np.allclose(reflected, outlet, atol=5e-5, rtol=0)

    # At 22/32 above the floor, even a full yaw sweep stays inside the cell.
    points = np.concatenate(list(faces.values()))
    assert -22 < points[:, 1].min() and points[:, 1].max() < 10
    assert np.hypot(points[:, 0], points[:, 2]).max() < .45 * 32
    names = []
    for node, _, pivot in model._walk():
        names.append(node.name)
        if node.name in SPINS:
            # Include the blade tips between animation keys in the clearance test.
            tips = np.concatenate([faces[part.name, "top"] for part in node.children]) - pivot
            reach = np.hypot(pivot[0], pivot[2]) + np.hypot(tips[:, 0], tips[:, 2]).max()
            assert reach < .45 * 32, node.name
    assert len(names) == len(set(names)) <= 143 and SPINS.keys() <= set(names)


def build_quarry_prism():
    seed = b._made[0]
    try:
        b._made[0] = 51521
        model = prism()
        model.pack()
        check_optics(model)
        b.write_report(NAME, model, RAMPS, b.spin_poses(SPINS))
        common = b.CIRCUITRY / "Common"
        b.write_small_json(common / (PATH + ".blockymodel"), model.to_json())
        save_png(model.texture, common / (PATH + ".png"))
        b.write_small_json(common / (PATH + ".blockyanim"), anim.turns(SPINS))
        # The runtime doubles the native entity scale. The visual bounds
        # below become 0.45 blocks either side of the reflector.
        write_json(b.CIRCUITRY / "Server/Models/Infinite" / (NAME + ".json"), {
            "Model": PATH + ".blockymodel", "Texture": PATH + ".png", "EyeHeight": 0,
            "HitBox": {"Min": dict.fromkeys("XYZ", -.225), "Max": dict.fromkeys("XYZ", .225)},
            "AnimationSets": {"Working": {"Animations": [{
                "Animation": PATH + ".blockyanim", "Speed": 1, "Looping": True, "BlendingDuration": .04,
            }]}},
        })
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_quarry_prism()
