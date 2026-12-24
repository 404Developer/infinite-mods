"""Steam turbine, boiler attachment and assembly motion for the workshop devices."""

import copy
import json

import numpy as np

import build as b
import storage
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, FACES, Model, Node, quat, save_png, write_json
from infinite_art.pixel import AMBER, COBALT, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL
from machine_modules import mount, mounting_hitbox
from oil_processing import check_motion, corner_bar, lamp, rounded, snapshot

TURBINE = "Steam_Turbine"
BOILER = "Steam_Boiler"
BREAKER = "Block_Breaker"
LAYERS = {TURBINE: [["F", "*"], ["F", "F"]], BREAKER: [["F", "*", "F"]]}
FIT, RISE, CYCLE = 60, 120, 120
REST = (0, 0, 0)
ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
BASE = "Blocks/Infinite/Circuitry/Devices/"
RAMPS = px.CIRCUITRY + (TEAL, COBALT, COPPER)


def controller(name):
    """Workshop case with two steam couplings or an amber runner on the lid."""
    parts = [n for n in b.workshop_base(False).nodes if not n.name.startswith(("Rail_", "Cell"))]
    if name == TURBINE:
        for i, z in enumerate((-6, 6)):
            parts += rounded(f"Socket{i}", 0, z, 14, 8, 30, 31, b.metal(COPPER), (2,))
            parts.append(Box(f"Seal{i}", (0, 31.5, z), size=(8, 1, 4), paint=b.metal(FRAME, 0)))
    else:
        for i, x in enumerate((-7, 7)):
            parts.append(Box(f"Guide{i}", (x, 31, 0), size=(4, 2, 20), paint=b.metal(AMBER)))
        parts.append(lamp("Lamp", (0, 31, 4), (5, 2, 8)))
    return Model(parts)


def identify(model):
    """Each moving shutter needs its own name even where the same fitting occurs twice."""
    seen = {}
    for p, _, _ in model._walk():
        key = p.name
        seen[key] = seen.get(key, 0) + 1
        if seen[key] > 1:
            p.name += f"_Part{seen[key]}"
    return model


def frame(index, outer):
    """Nested sleeves on all four corners of a machine frame."""
    tag = f"Frame{index}"
    lower = {"*": corner_bar(False), "bottom": b.amber_cap()}
    upper = {"*": corner_bar(True), "top": b.amber_cap()}
    parts = []
    for j, (sx, sz) in enumerate(b.CORNERS):
        x, z = 12.75 * sx, 12.75 * sz
        parts += [
            Box(f"Post{j}", (x, 8.5, z), size=(5.78, 16, 5.78), paint=lower),
            Box(f"Sleeve{j}", (x, 23.5, z), size=(6, 16, 6), paint=upper),
        ]
    for p in b.frame_model().nodes:
        if p.name.startswith(("Rail_", "Plate_")) and p.name.split("_")[1] in ("W", "E", outer):
            p.faces = FACES
            parts.append(p)
    return Node(tag, children=parts)


def fitting(name, case):
    """Retract the controller and telescope frame uprights before seating the long rim."""
    parts, moves, shown = [], {}, {}

    def transient(node, end):
        for box, _, _ in Model(node.children)._boxes():
            box.name = node.name + "_" + box.name
            box.hidden = box.fleeting = True
            shown[box.name] = [(0, True), (end, False)]
        parts.append(node)

    steam = name == TURBINE
    cabinet = controller(name)
    # The upper casing slides over a narrower inner liner.
    for p in list(cabinet.nodes):
        if p.name.startswith(("Shell", "Post_")):
            x, _, z = p.pos
            w = p.size[0]
            p.pos, p.size = (x, 8.5, z), (w - .22, 11, w - .22)
            cabinet.nodes.append(Box("Slide" + p.name, (x, 19.45, z), size=(w, 11, w), paint=p.paint))
    transient(Node("Control", children=cabinet.nodes), 35)
    for p in cabinet.nodes:
        if p.pos[1] >= 23 or "Slide" in p.name:
            moves[p.name] = [(4, 33, REST, (0, -9.38, 0), "in")]
        elif p.name in ("Control_Inset", "Control_Display"):
            moves[p.name] = [(8, 33, REST, (0, -4.31, -.16), "in")]

    cells = [(0, -1), (1, 0), (1, -1)] if steam else [(0, -1), (0, 1)]
    for i, (y, z) in enumerate(cells):
        ribs = frame(i, "N" if z < 0 else "S")
        ribs.pos = (0, y * 32, z * 32)
        end = 54 if y else 35
        transient(ribs, end)
        inset = (.065 * (i + 1), -.06 - .1 * i if y else .12, -z * .1)
        seat = (inset[0], inset[1], -z * (3.17 + .15 * i) if z else -1.08)
        if y:
            # The upper frames stay on the descending corners of the bottom pair.
            seated = (seat[0], -12.52 - .1 * i, seat[2])
            moves[ribs.name] = [(6, 32, inset, seated, "in"),
                                (33, end, seated, (seat[0], -31.48 - .1 * i, seat[2]), "in")]
        else:
            moves[ribs.name] = [(1, 24, inset, seat)]
        for p in ribs.children:
            if "Sleeve" in p.name or ("Rail_" in p.name and p.name.endswith("_1")):
                moves[p.name] = [(6, 32, REST, (0, -11.62, 0), "in")]
            elif "Plate_" in p.name:
                moves[p.name] = [(2, 19, REST, (0, 6.2, 0))]
                shown[p.name] = [(0, True), (19, False)]
    # This exact case remains visible in every later state.
    parts.append(copy.deepcopy(case))
    lift = 3.24 if steam else 9.56
    for p, _, _ in Model([case])._boxes():
        shown[p.name] = [(0, False), (35, True)]
        if p.name.startswith("Rim_"):
            moves[p.name] = [(35, 57, (0, lift, 0), REST, "in")]
    center = (0, 23.92, -16) if steam else (0, 13.76, 0)
    liner = Box("Liner", center, size=(25, 6 if steam else 11, 56 if steam else 84), paint=b.metal(DEEP_TEAL),
                hidden=True, fleeting=True)
    parts.append(liner)
    moves["Liner"] = [(35, 57, REST, (0, -3.24 if steam else -8.24, 0), "in")]
    shown["Liner"] = [(0, False), (35, True), (57, False)]
    return Model(parts), anim.unfolding(moves, shown, FIT)


def unfold(model, moves, stages, axis, turns):
    """Deploy sections in order, test the drive and light the panel when it seats."""
    shown = {}
    for tag, time in stages.items():
        for p, _, _ in Model([model.find(tag)])._boxes():
            shown[p.name] = [(0, False), (time, True)]
    for p, _, _ in model._boxes():
        if p.name.startswith(("Cell", "Light")):
            shown.setdefault(p.name, [(0, True)])
            shown[p.name] += [(99, False), (102, True), (107, False), (112, True)]
    up = anim.unfolding(moves, shown, RISE)
    b.turn_joint(up, "Rotor", [(t, quat(axis, angle)) for t, angle in turns])
    down = copy.deepcopy(up)
    for track in down["nodeAnimations"].values():
        for field, keys in track.items():
            if not keys:
                continue
            if field == "shapeVisible":
                # Reversing a visibility change restores its previous value on the next frame.
                track[field] = [dict(keys[-1], time=0)] + [
                    dict(a, time=RISE - c["time"]) for a, c in reversed(list(zip(keys, keys[1:])))
                ]
            else:
                keys.append(dict(keys[-1], time=RISE - 1))
                track[field] = [dict(k, time=RISE - 1 - k["time"]) for k in reversed(keys)]
    return up, down


def flywheel(live):
    """Twin flywheel cheeks on a common shaft with six swept scoops visible between them."""
    teal, brass, white = b.metal(DEEP_TEAL), b.metal(AMBER, 2), b.metal(PEARL, 2)
    axle = [
        Box("Core", REST, size=(14, 10, 10), paint=b.metal(COPPER)),
    ]
    for sign in (-1, 1):
        wall = sh.slab("RimDisk", sh.rounded(26, 26, (8, 6, 4, 4, 2, 2, 1, 1)), -1.5, 1.5, teal)
        axle.append(Node("Wheel", (8.5 * sign, 0, 0), rot=quat("z", -90), children=wall))
        axle += [
            Box("Boss", (11.6 * sign, 0, 0), size=(3.2, 8, 8), paint=brass),
            Box("Nut", (14.14 * sign, 0, 0), size=(2, 6, 6), paint=b.metal(FRAME, 1)),
            lamp("Bearing", (15.5 * sign, 0, 0), (1, 4, 4), live),
        ]
    for i in range(6):
        vanes = [Box("Scoop", (0, 9, 1), size=(14, 9, 4), paint=b.metal(TEAL, 2))]
        for sign in (-1, 1):
            vanes += [
                Box("Spoke", (11 * sign, 8, 1), size=(2, 8, 3), paint=white),
                Box("Weight", (11.5 * sign, 12, -1), size=(3, 3, 4), paint=brass),
            ]
        axle.append(Node("Bucket", rot=quat("x", i * 60), children=vanes))
    return Node("Rotor", (0, 43, -16), children=axle)


def turbine(live=False):
    """A single pair of steam chests and a copper bridge spanning the rotor."""
    case = b.refinery_case(True)
    case.children = [p for p in case.children if not p.hidden and not p.name.endswith("_Bolt")
                     and not p.name.startswith("Insert_")]
    for p in case.children:
        if p.name.startswith(("Cell", "Bank")):
            p.paint, p.shading = b.lamp(live), "fullbright" if live else "standard"
            p.faces = FACES
    white, teal, dark = b.enamel(), b.metal(DEEP_TEAL), b.metal(FRAME)
    body, header = [], []
    for i, z in enumerate((-38, 6)):
        body += [
            *rounded("Chest", 0, z, 24, 12, 26, 31, teal, (2,)),
            Box("Steam", (0, 40, z), size=(20, 19, 10), paint=white),
            Box("Union", (0, 49, z), size=(22, 4, 11), paint=dark),
            Box("Seat", (0, 54, z), size=(14, 6, 8), paint=teal),
        ]
        for s in (-1, 1):
            body += [
                Box("Bar", (s * 10, 39, z), size=(4, 16, 5), paint=b.metal(COPPER, 3)),
                Box("Sleeve", (s * 10, 39, z), size=(5, 5, 6), paint=teal),
            ]
        header.append(Box("Collector", (0, 58, z), size=(19, 4, 10), paint=white))
    for s in (-1, 1):
        header.append(Box("Main", (s * 5, 59, -16), size=(5, 3, 39), paint=b.metal(COPPER, 3)))
        header.append(Box("Clip", (s * 5, 59, -16), size=(7, 4, 4), paint=dark))
    header.extend([
        *rounded("Intake", 0, -16, 22, 15, 61, 63, teal, (3,)),
        lamp("Light", (0, 63.5, -16), (11, 1, 7), live),
    ])
    body += [
        Box("Meter", (0, 40, 11.5), size=(12, 12, 1), paint=dark),
        Box("Dial", (0, 40, 12.5), size=(10, 8, 1), paint=b.small_screen(), shading="fullbright"),
        Box("Vent", (0, 40, -43.5), size=(16, 12, 1), paint=b.vent_panel()),
    ]
    # Outboard pedestals support the axle without crossing the rotating spokes.
    for s in (-1, 1):
        body.append(Box("BearingPost", (s * 14.3, 34, -16), size=(2, 16, 5), paint=dark))
    return identify(Model([case, Node("ChestPair", children=body), flywheel(live),
                           Node("Manifold", children=header)]))


def turbine_start(model):
    """Both end chests lift together under the header. The rotor tests a full turn."""
    dwell = (0, -14.37, 0)
    moves = {
        "Manifold": [(3, 34, (0, -28.45, 0), dwell), (39, 72, dwell, REST)],
        "ChestPair": [(3, 34, (0, -25.56, 0), dwell), (39, 72, dwell, REST)],
        "Rotor": [(6, 34, (0, -28.2, 0), dwell), (39, 72, dwell, REST)],
    }
    return unfold(model, moves, {"Manifold": 3, "ChestPair": 3, "Rotor": 6}, "x",
                  [(0, 0), (60, 0), (67, 18), (73, 65), (82, 155), (90, 252), (99, 330), (110, 360)])


def turbine_run(model):
    strokes = {p.name: ((0, 3.4 if p.pos[0] > 0 else -3.4, 0), 2, 0)
               for p, _, _ in model._boxes() if p.name.startswith("Sleeve")}
    return anim.machine({}, {"Rotor": ("x", 2)}, frames=CYCLE, strokes=strokes)


@b.painter
def water_column(face, w, h, seed, live):
    x, y = px.grid(w, h)
    y %= 12
    img = px.image(COBALT, 1 + live + px.tiles(x, y, seed, tw=2, th=3))
    img[(y + x) % 6 < 2, :3] = TEAL(1 + live)
    img[x == 1, :3] = TEAL(2 + live)
    img[((x == 2) & (y == 3)) | ((x == 3) & (y == 9)), :3] = PEARL(4)
    return img


def boiler_ports():
    """The pipe joints stop at the cell boundary. Meet each one on its centreline."""
    for name, axis, angle, length in (("Outlet", "x", 0, 6), ("Left", "z", 90, 9),
                                      ("Right", "z", -90, 9), ("Upper", "x", -90, 10),
                                      ("Lower", "x", 90, 10)):
        tube = [
            *rounded(name + "Tube", 0, 0, 7, 7, length, 13, b.metal(FRAME, 1), (1,)),
            *rounded(name + "Band", 0, 0, 9, 9, 13, 14, b.metal(COPPER, 3), (1,)),
            *rounded(name + "Joint", 0, 0, 10, 10, 14, 15, b.metal(PEARL, 2), (1,)),
            Box(name + "Seal", (0, 15.5, 0), size=(8, 1, 8),
                paint={**b.metal(FRAME, 1), "top": b.metal_top(DEEP_TEAL, 1)}),
        ]
        yield Node(name + "Port", (0, 16, 0), rot=quat(axis, angle), children=tube)


def boiler(live=False):
    """Keep the sight glass and moving valve indicators beside the five pipe sockets."""
    copper, dark, teal = b.metal(COPPER, 3), b.metal(FRAME, 1), b.metal(DEEP_TEAL)
    vessel = [
        *rounded("Wall", 0, 0, 16, 12, -8, 8, copper, (4, 2, 1, 1)),
        *rounded("Bottom", 0, 0, 18, 14, -10, -7, b.metal(PEARL, 2), (4, 2, 1, 1)),
        *rounded("Shoulder", 0, 0, 18, 14, 7, 10, b.metal(PEARL, 2), (4, 2, 1, 1)),
        *rounded("Cap", 0, 0, 12, 10, 10, 12, teal, (2, 1)),
        *rounded("Return", 0, 0, 12, 10, -12, -10, teal, (2, 1)),
        Box("Frame", (-6, 0, 5), size=(4, 14, 4), paint=dark),
        Box("Sight", (-6, 0, 7.5), size=(3, 12, 1), paint=water_column(live), slides=12,
            shading="fullbright" if live else "standard"),
    ]
    for s in (-1, 1):
        vessel += [
            Box("Rail", (s * 9, 0, 0), size=(2, 17, 4), paint=teal),
            Box("Guide", (s * 9, 0, 3.5), size=(2, 13, 3), paint=dark),
            Box("Regulator", (s * 9.5, 0, 6), size=(3, 4, 2), paint=b.amber_cap()),
            lamp("Level", (s * 9, 0, 7.5), (2, 2, 1), live),
        ]
    for p in vessel:
        if p.name in ("Level", "Regulator"):
            p.name += "L" if p.pos[0] < 0 else "R"
    base = [*mount(), *rounded("Back", 0, 0, 21, 22, 3, 6, b.enamel(), (3, 2, 1)),
            *rounded("Collar", 0, 0, 16, 16, 6, 9, teal, (3, 1)),
            Box("Intake", (0, 10, 0), size=(12, 2, 12), paint=dark)]
    return identify(Model([*base, Node("Vessel", (0, 16, 0), rot=quat("x", -90), children=vessel), *boiler_ports()]))


def boiler_run(model):
    strokes = {tag + side: ((0, 4 * sign, 0), 1, 0)
               for tag in ("Level", "Regulator") for side, sign in (("L", 1), ("R", -1))}
    data = anim.machine({}, frames=CYCLE, strokes=strokes)
    data["nodeAnimations"].update(anim.sliding({"Sight": (-24, 12)}, {}, frames=CYCLE)["nodeAnimations"])
    return data


def mist():
    """Use the workshop's own cloud sprites for a light, short-lived exhaust plume."""
    folder = ROOT / "Server/Particles/Infinite/Circuitry"
    name = "Circuitry_Turbine_Mist"
    template = folder / "Spawners/Circuitry_Generator_Smoke.particlespawner"
    cloud = json.loads(template.read_text(encoding="utf-8"))
    cloud.update(SpawnRate={"Min": 8, "Max": 10}, MaxConcurrentParticles=10,
                 ParticleLifeSpan={"Min": .45, "Max": .83},
                 EmitOffset={"X": {"Min": -.24, "Max": .24}, "Y": {"Min": .08, "Max": .16},
                             "Z": {"Min": -.12, "Max": .12}})
    cloud["InitialVelocity"]["Speed"] = {"Min": .41, "Max": .76}
    particle = cloud["Particle"]
    particle["InitialAnimationFrame"]["Color"] = "#d0edf3"
    for k, step in particle["Animation"].items():
        step["Color"] = "#c8e7ef" if int(k) < 50 else "#f6fcff"
        if "Opacity" in step:
            step["Opacity"] *= .52
    write_json(folder / "Spawners" / f"{name}.particlespawner", cloud)
    write_json(folder / f"{name}.particlesystem",
               {"Spawners": [{"SpawnerId": name, "FixedRotation": True}], "CullDistance": 60})


def look(model, animation=None):
    data = {"CustomModel": BASE + model + ".blockymodel",
            "CustomModelTexture": [{"Texture": BASE + model + ".png", "Weight": 1}]}
    if animation:
        data["CustomModelAnimation"] = BASE + animation + ".blockyanim"
    return data


def item(name, model, component, recipe, ports, boxes=None, yaw=-38):
    """Publish a static item and active state using the common metal workshop settings."""
    key = "Circuitry_" + name
    data = storage.template("Machine_Frame", name, 1, recipe)
    data["Tags"] = {"Infinite": ports}
    block = data["BlockType"]
    assembled = name in LAYERS
    attachment = name == BOILER
    block.update(look(name + "_Base" if assembled else name))
    block["VariantRotation"] = "Pipe" if attachment else "NESW"
    if boxes:
        block["HitboxType"] = key
        write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", mounting_hitbox(boxes))
    active = {**look(name + "_On", name + "_On"), "Looping": True,
              "Light": {"Color": "#154" if name != BOILER else "#148"}}
    states = {}
    if not attachment:
        active["AmbientSoundEventId"] = "SFX_" + key
        mode = "Export" if name == TURBINE else "Import"
        faces = ("Down", "Up", "North", "South", "West", "East")
        component["InfiniteSides"] = {"Energy": dict.fromkeys(faces, mode)}
        action = {"Type": "Infinite_Assembly"} if assembled else {"Type": "OpenCustomUI", "Page": {"Id": key}}
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [action]}}
        block["InteractionHint"] = "circuitry.interactionHints." + ("unbuilt" if assembled else "machine")
    if name == TURBINE:
        active["Particles"] = [{"SystemId": "Circuitry_Turbine_Mist", "TargetNodeName": "Collector"}]
    if assembled:
        component["InfiniteAssembly"] = {
            "Key": {"F": "Circuitry_Machine_Frame"}, "Layers": LAYERS[name],
            "FitTime": FIT / 60, "UnfoldTime": (FIT + RISE) / 60,
            "Sound": "SFX_Circuitry_Unfold_Large", "Particles": "Circuitry_Unfold_Steam", "Screen": key,
        }
        # Run the lamp test on the lit mesh, then let Built settle on dark glass.
        states = {"Fit": look(name + "_Fit", name + "_Fit"), "Unfold": look(name + "_On", name + "_Unfold"),
                  "Built": look(name), "Fold": look(name + "_On", name + "_Fold")}
    states["Working"] = active
    if assembled:
        for state, props in states.items():
            props["InteractionHint"] = "circuitry.interactionHints." + ("unbuilt" if state == "Fold" else "machine")
    block["State"] = {"Definitions": states}
    block["BlockEntity"] = {"Components": component}
    if attachment:
        data.update(storage.held_fitting(key, model))
        icon = b.render_icon(model, yaw=yaw, pitch=24, model_rotation=b.tilt("x", 90))
    else:
        data.update(b.held_item(ROOT, key, model, miniature=assembled, center_height=name == BREAKER))
        icon = b.render_icon(model, yaw=yaw, pitch=23, margin=.04)
    save_png(icon, COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def save(label, model):
    model.pack()
    assert len(list(model._walk())) <= 143
    b.write_report(label, model, RAMPS)
    b.write_small_json(COMMON / BASE / f"{label}.blockymodel", model.to_json())
    save_png(model.texture, COMMON / BASE / f"{label}.png")


def device(name, factory, running, start=None):
    """Test the case handoff and save the placed, carried and working models together."""
    seed = b._made[0]
    try:
        b._made[0] = 34200
        idle = factory(False)
        if start:
            save(name + "_Base", controller(name))
            fit, close = fitting(name, idle.nodes[0])
            up, down = start(idle)

            def layout(model):
                return {p.name: (p.extent, tuple(np.round(at, 5))) for p, _, at in model._boxes()}

            assert layout(snapshot(fit, close, FIT - 1)) == layout(snapshot(idle, up, 0))
            assert layout(snapshot(idle, up, RISE - 1)) == layout(idle) == layout(snapshot(idle, down, 0))
            assert layout(snapshot(idle, down, RISE - 1)) == layout(snapshot(idle, up, 0))
            check_motion(name, fit, close, (0, 16, 30, 36, 47, 59))
            check_motion(name, idle, up, (0, 12, 25, 34, 47, 56, 71, 88, 107, 119))
            save(name + "_Fit", fit)
            for part, model, motion in (("Fit", fit, close), ("Unfold", idle, up), ("Fold", idle, down)):
                b.save_animation(f"Devices/{name}_{part}", model, motion)
        if name == BOILER:
            idle.pack()
        save(name, storage.fitting(idle) if name == BOILER else idle)
        b._made[0] = 34200
        active = factory(True)
        if start:
            assert layout(active) == layout(idle)
        if name == BOILER:
            active = storage.fitting(active)
        cycle = running(active)
        check_motion(name, active, cycle, (0, 5, 13, 21, 30, 48, 61, 77, 90, 113))
        save(name + "_On", active)
        b.save_animation("Devices/" + name + "_On", active, cycle)
        return idle
    finally:
        b._made[0] = seed


def build_steam_devices():
    mist()
    wheel = device(TURBINE, turbine, turbine_run, turbine_start)
    item(TURBINE, wheel, {"CircuitrySteamTurbine": {}},
         [("Circuitry_Machine_Frame", 1), ("Circuitry_Piston", 2),
          ("Circuitry_Ingot_Steel", 4), ("Circuitry_Fluid_Pipe", 4)],
         ["Energy", "FluidPort"], yaw=-51)
    vessel = device(BOILER, boiler, boiler_run)
    from assembly_shapes.standalone import BOUNDS
    bounds = BOUNDS["Circuitry_Steam_Boiler"]
    item(BOILER, vessel, {"CircuitrySteamBoiler": {}},
         [("Circuitry_Heating_Coil", 1), ("Circuitry_Fluid_Tank", 1),
          ("Ingredient_Bar_Copper", 3), ("Circuitry_Fluid_Pipe", 2)],
         ["FluidPort"], boxes=bounds, yaw=-32)


if __name__ == "__main__":
    build_steam_devices()
