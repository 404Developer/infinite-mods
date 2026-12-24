"""Wall cassettes, column stacks, port keys, ores and fuel for the modular fission plant."""

import json

import numpy as np

import build as b
import crystal_plant as cp
import fission_motion as drives
from infinite_art import anim, pixel as px
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import AMBER, CABLE_RED, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from oil_processing import check_motion
from steam_devices import identify

PREFIX = "Circuitry_"
PANEL = "Fission_Reactor"
PATH = "Blocks/Infinite/Circuitry/Fission/"
WALL = "Reactor_Wall"
WINDOW = "Reactor_Window"
RODS = {"Reactor_Rod": [(0, 0)], "Reactor_Double_Rod": [(-5, 0), (5, 0)],
        "Reactor_Quad_Rod": [(x, z) for x in (-5, 5) for z in (-5, 5)]}
FLOW = 12
PORTS = {"Reactor_Fuel_Port": "FUEL", "Reactor_Coolant_Port": "COOLANT",
         "Reactor_Outlet": "OUTLET", "Reactor_Monitor": "SENSOR"}
CHARGES = {"Fission_Charge", "Nova_Charge"}
ORE = {"Uranium_Ore", "Uranite_Crystal"}

# Every Workbench bill names actual ingredients. The shell is inexpensive to scale up.
PARTS = {
    WALL: (8, ("Ingot_Steel", 3), ("Ingredient_Bar_Copper", 2), ("Rock_Stone", 4)),
    WINDOW: (4, (WALL, 4), ("Optic_Lens", 2)),
    PANEL: (1, (WALL, 2), ("Logic_Array", 2), ("Phase_Processor", 1), ("Servo_Motor", 1)),
    "Reactor_Fuel_Port": (1, (WALL, 1), ("Item_Pipe", 2), ("Servo_Motor", 1)),
    "Reactor_Coolant_Port": (1, (WALL, 1), ("Item_Pipe", 2), ("Rock_Ice", 2)),
    "Reactor_Outlet": (1, (WALL, 1), ("Advanced_Cable", 2), ("Power_Switch", 1)),
    "Reactor_Monitor": (1, (WALL, 1), ("Logic_Board", 1), ("Power_Switch", 1)),
    "Reactor_Rod": (2, (WALL, 1), ("Ingot_Steel", 1), ("Ingredient_Bar_Copper", 1)),
    "Reactor_Double_Rod": (1, ("Reactor_Rod", 2), ("Ingot_Carbide", 1)),
    "Reactor_Quad_Rod": (1, ("Reactor_Double_Rod", 2), ("Ingot_Cerametal", 1)),
    "Neutron_Reflector": (2, (WALL, 1), ("Ingot_Mirror_Alloy", 1)),
    "Reactor_Heat_Pipe": (4, (WALL, 1), ("Ingredient_Bar_Copper", 3)),
    "Reactor_Vent": (2, (WALL, 1), ("Field_Winding", 1), ("Ingot_Steel", 1)),
    "Reactor_Absorber": (2, (WALL, 1), ("Ingot_Steel", 1), ("Rock_Ice", 2)),
    "Fission_Charge": (1, (WALL, 2), ("Uranium_Pellet", 4), ("Power_Switch", 1), ("Phase_Crystal", 1)),
    "Nova_Charge": (1, (WALL, 2), ("Plutonium_Pellet", 4), ("Power_Switch", 1), ("Ingot_Starsteel", 1)),
}
FEEDS = ("Raw_Uranium", "Dust_Uranium", "Dust_Small_Uranium", "Dust_Plutonium", "Dust_Small_Plutonium",
         "Uranium_Gem", "Small_Uranium_Pellet", "Uranium_Pellet", "Small_Plutonium_Pellet", "Plutonium_Pellet")


def item_id(name):
    return name if name.startswith(("Rock_", "Ingredient_")) else PREFIX + name


@b.painter
def ceramic(face, w, h, seed, band, marked):
    """Recessed fasteners, a lined rim and a woven central panel."""
    x, y = px.grid(w, h)
    a, v = np.minimum(x, w - 1 - x), np.minimum(y, h - 1 - y)
    edge = np.minimum(a, v)
    tint = px.tiles(x, y, seed, tw=4, th=3)
    art = px.image(FRAME, 1 + tint)
    case = PEARL if marked else DEEP_TEAL
    mask = (edge > 1) & (a + v > 5)
    art[mask] = px.image(case, 2 + tint + (y < 4) - (y > h - 5))[mask]
    art[edge == 0, :3] = FRAME(0)
    art[(a == 4) & (v < 8), :3] = FRAME(1)
    art[(v == 4) & (a < 8), :3] = FRAME(1)
    art[(a == 4) & (v == 4), :3] = band(3)
    art[(edge == 6) & (v + a > 13), :3] = case(1)
    art[(a > 9) & (v == 3), :3] = band(2)
    return art


@b.painter
def emblem(face, w, h, seed, tag, lamp):
    x, y = px.grid(w, h)
    a, v = x - w // 2, y - h // 2
    r = np.maximum(abs(a), abs(v))
    img = px.image(FRAME, 1 + px.tiles(x, y, seed, tw=3, th=3))
    img[r >= w//2 - 2, :3] = DEEP_TEAL(2)
    img[(r == w//2 - 1) & (abs(a) + abs(v) < 16), :3] = PEARL(2)
    if tag == "OUTLET":
        mark = (abs(2*a + v) <= 3) & (abs(v) < 7) | ((abs(v) < 2) & (abs(a) <= 5))
    elif tag == "SENSOR":
        mark = (a % 4 < 2) & (v >= -a) & (v < 6) & (abs(a) < 6)
    elif tag == "FUEL":
        mark = (abs(a) < 3) & (abs(v) < 6) | (abs(v) == 5) & (abs(a) < 5)
    elif tag == "COOLANT":
        mark = (abs(a) + abs(v) < 7) & ((a == 0) | (v == 0) | (abs(a) == abs(v)))
    elif tag == "CHARGE":
        mark = (abs(a) <= 6) & (abs(v) < 6) & (abs(abs(a) - abs(v)) < 2)
    else:
        mark = ((abs(a) + abs(v) < 7) & (abs(a) + abs(v) >= 4)) | (r <= 1)
    img[mark] = px.image(lamp, 2 + (v < 0).astype(int) - (v > 3))[mark]
    img[mark & (v == -3), :3] = PEARL(4)
    return img


@b.painter
def plasma(face, w, h, seed):
    """The active rod's pulse repeats exactly across the UV seam."""
    x, y = px.grid(w, h)
    d = np.minimum(x, w - 1 - x)
    phase = (y + d // 2) % FLOW
    art = px.image(EMERALD, 1 + (d > 0).astype(int) + (phase <= 3) + (x == 1))
    art[(phase == 0) & (d > 0), :3] = PEARL(4)
    art[(phase == 1) & (d > 0), :3] = TEAL(3)
    art[(phase >= 9) & (d == 0), :3] = DEEP_TEAL(3)
    return art


def locks():
    """A pair of opposing catches on each axis of every possible controller face."""
    for normal in range(3):
        for sign in (-1, 1):
            for radial in ((normal + 1) % 3, (normal + 2) % 3):
                tangent = 3 - normal - radial
                for side in (-1, 1):
                    center = np.array([0., 16., 0.])
                    center[normal] += 15.5 * sign
                    center[radial] += 11 * side
                    size = [7, 7, 7]
                    size[normal], size[radial] = 1, 2
                    release = np.zeros(3)
                    release[radial] = 2.5 * side
                    sweep = np.zeros(3)
                    sweep[tangent] = 5.5 * sign * side * (1 if radial == (normal + 1) % 3 else -1)
                    yield f"Latch{normal}{sign+1}{radial}{side+1}", center, tuple(size), release, sweep


def shell(name, state=None):
    if name == WINDOW:
        return drives.window()
    tag = PORTS.get(name, "CHARGE" if name in CHARGES else "CONTROL")
    band = {"OUTLET": AMBER, "SENSOR": VIOLET, "FUEL": EMERALD, "COOLANT": TEAL,
            "CHARGE": CABLE_RED if name == "Nova_Charge" else AMBER}.get(tag, EMERALD)
    if name == PANEL:
        band = {None: DEEP_TEAL, "Sealed": TEAL, "Working": EMERALD, "Warning": CABLE_RED, "Cooling": TEAL}[state]
    paint = ceramic(band, name not in CHARGES)
    if name == WALL:
        return Model([Box("Shell", (0, 16, 0), size=(32, 32, 32), paint=paint)])
    panels = [Box("Case", (0, 16, 0), size=(30, 30, 30), paint=paint)]
    for axis in range(3):
        for side in (-1, 1):
            # A rotating centre disc must clear the catches, even part way through a turn.
            dim = [13 if name == PANEL and state else 19] * 3
            dim[axis] = 1
            pos = [0, 16, 0]
            pos[axis] += side * 15.5
            panels.append(Box("Badge", tuple(pos), size=tuple(dim), paint=emblem(tag, band),
                              shading="fullbright" if state else "standard"))
    for x in (-12, 12):
        for z in (-12, 12):
            panels.append(Box("Runner", (x, 16, z), size=(4, 32, 4), paint=b.metal(FRAME)))
    if name == PANEL:
        accent = b.metal(band)
        for key, center, dim, release, _ in locks():
            at = center if state else center + release
            panels.append(Box(key, tuple(at), size=dim, paint=accent, shading="fullbright" if state else "standard"))
    return identify(Model(panels))


def stack(name, burning=False):
    band = {"Reactor_Vent": DEEP_TEAL, "Reactor_Heat_Pipe": COPPER,
            "Reactor_Absorber": TEAL, "Neutron_Reflector": VIOLET}.get(name, EMERALD)
    nodes, collars = [], []
    for sign in (-1, 1):
        nodes.append(Box("Plate", (0, 16 + 14 * sign, 0), size=(26, 4, 26), paint=b.metal(FRAME)))
        # The collars carry the brushes. A fixed square hub would cut through them on each turn.
        hub = Box("Collar", (0, (0 if burning else 16) + 11 * sign, 0), size=(20, 2, 20), paint=b.metal(band))
        (collars if burning else nodes).append(hub)
    if name in RODS:
        for x, z in RODS[name]:
            w = 10 if name == "Reactor_Rod" else 6
            nodes.append(Box("Rod", (x, 16, z), size=(w, 20, w), paint=plasma() if burning else cp.jewel(EMERALD),
                             slides=FLOW if burning else 0, shading="fullbright" if burning else "standard"))
            for y in (9, 23):
                nodes.append(Box("Seal", (x, y, z), size=(w+2, 2, w+2), paint=b.metal(PEARL)))
        if burning:
            nodes.append(drives.collectors(collars))
    elif name == "Reactor_Vent":
        nodes.append(Box("Spine", (0, 16, 0), size=(10, 20, 10), paint=b.metal(FRAME)))
        for y in range(8, 25, 4):
            nodes.append(Box("Fin", (0, y, 0), size=(28, 2, 28), paint=b.metal(PEARL)))
    elif name == "Reactor_Heat_Pipe":
        nodes.append(Box("Pipe", (0, 16, 0), size=(12, 20, 12), paint=b.metal(COPPER)))
        for sign in (-1, 1):
            nodes.extend([Box("Branch", (11*sign, 16, 0), size=(10, 10, 10), paint=b.metal(COPPER)),
                          Box("Branch", (0, 16, 11*sign), size=(10, 10, 10), paint=b.metal(COPPER))])
    elif name == "Neutron_Reflector":
        nodes.append(Box("Spine", (0, 16, 0), size=(16, 20, 16), paint=b.metal(VIOLET)))
        for sign in (-1, 1):
            nodes.extend([Box("Mirror", (10*sign, 16, 0), size=(4, 18, 16), paint=b.metal(PEARL)),
                          Box("Mirror", (0, 16, 10*sign), size=(16, 18, 4), paint=b.metal(PEARL))])
    else:
        nodes.append(Box("Coolant", (0, 16, 0), size=(14, 20, 14), paint=cp.jewel(TEAL), shading="fullbright"))
        for x in (-9, 9):
            for z in (-9, 9):
                nodes.append(Box("Guard", (x, 16, z), size=(2, 20, 2), paint=b.metal(PEARL)))
    return identify(Model(nodes))


def material(name):
    colour = VIOLET if "Plutonium" in name else EMERALD
    small = "Small" in name
    if "Pellet" in name:
        w, h = (9, 10) if small else (13, 17)
        nodes = [Box("Capsule", (0, h/2+2, 0), size=(w, h, w), paint=cp.jewel(colour))]
        for y in (1, h+3):
            nodes.append(Box("Seal", (0, y, 0), size=(w+2, 2, w+2), paint=b.metal(COPPER if small else PEARL)))
        nodes.append(Box("Band", (0, h/2+2, 0), size=(w+1, 3, w+1), paint=b.metal(FRAME)))
    elif "Dust" in name:
        nodes = []
        for i, w in enumerate((10, 6, 2) if small else (18, 14, 10, 6, 2)):
            nodes.append(Box("Mound", (0, 1 + 2*i, 0), size=(w, 2, w), paint=cp.jewel(colour)))
    else:
        nodes = []
        for x, z, h in ([(0, 0, 17)] if name == "Uranium_Gem" else [(-4, -4, 10), (4, 1, 15), (-4, 4, 7)]):
            w = 13 if name == "Uranium_Gem" else 7
            nodes.extend([Box("Gem", (x, h/2, z), size=(w, h, w), paint=cp.jewel(colour)),
                          Box("Tip", (x, h+1.5, z), size=(w-4, 3, w-4), paint=cp.jewel(colour))])
    return identify(Model(nodes))


@b.painter
def vein(face, w, h, seed, rich):
    x, y = px.grid(w, h)
    art = px.image(FRAME, 1 + px.tiles(x, y, seed, tw=5, th=3, p=.65))
    for a, v, width in ((8, 6, 4), (22, 11, 6), (12, 22, 5), (26, 27, 3), (5, 14, 3)):
        u, t = x-a, y-v
        rim = abs(u) + abs(t) + abs(t-u)//3
        width += 2 if rich else 0
        art[rim <= width+1, :3] = FRAME(0)
        fill = rim < width
        art[fill] = px.image(EMERALD, 1 + (u > t).astype(int) + (t < 0) + (t == -2))[fill]
        art[fill & (u == t + 1), :3] = PEARL(4)
    return art


def assembling(name, plain):
    """One shot, followed by the same static block. Preserve collision and all port bindings."""
    asset = name + "_Unfold"
    if name == WINDOW:
        model, clip = drives.carriages(plain)
    elif name == WALL:
        model, clip = drives.pressure_plates(plain)
    else:
        model = plain
        clip = anim.unfolding({}, {}, drives.SEAT)
        drives.lock_badges(model, clip)
    state = {"CustomModel": PATH + name + ".blockymodel",
             "CustomModelTexture": [{"Texture": PATH + name + ".png", "Weight": 1}],
             "CustomModelAnimation": PATH + asset + ".blockyanim", "Looping": False}
    if model is not plain:
        model.pack()
        b.write_report(PREFIX + asset, model, cp.RAMPS)
        model.save(cp.COMMON / PATH / (asset + ".blockymodel"), cp.COMMON / PATH / (asset + ".png"))
        state.update(CustomModel=PATH + asset + ".blockymodel",
                     CustomModelTexture=[{"Texture": PATH + asset + ".png", "Weight": 1}])
    b.save_animation("Fission/" + asset, model, clip)
    return state


def fitted_panes(states, plain):
    # One atlas and one set of local tracks shared by all six orientations of each fitting.
    for key in ("Mounted", "Unfold"):
        model, clip = drives.fitted_window(plain, key == "Unfold")
        model.pack()
        asset = WINDOW + "_" + key + "Pane"
        b.write_report(PREFIX + asset, model, cp.RAMPS)
        save_png(model.texture, cp.COMMON / PATH / (asset + ".png"))
        if clip:
            b.save_animation("Fission/" + asset, model, clip)
        for side, rotation in drives.MOUNTS.items():
            model.nodes[0].rot = rotation
            mesh = PATH + WINDOW + "_" + key + side + ".blockymodel"
            b.write_small_json(cp.COMMON / mesh, model.to_json())
            state = {"CustomModel": mesh, "CustomModelTexture": [
                {"Texture": PATH + asset + ".png", "Weight": 1}]}
            if clip:
                state.update(CustomModelAnimation=PATH + asset + ".blockyanim", Looping=False)
            states[key + side] = state


def illuminated(name, state):
    """A closed shell locks once. Paid fuel drives the dial and the glowing rod surfaces."""
    asset = f"{name}_{state}"
    b._made[0] = 104000 + list(PARTS).index(name) * 250
    if name == PANEL:
        model = shell(name, state)
        if state == "Sealed":
            moves = {}
            for key, _, _, release, _ in locks():
                start = 20 if release[1] else 36
                moves[key] = [(start, start + 21, release, (0, 0, 0))]
            motion = anim.unfolding(moves, {}, drives.SEAT)
            drives.lock_badges(model, motion)
        else:
            strokes = {key: (sweep, 1, 0) for key, _, _, _, sweep in locks()}
            speed = {"Warning": 36, "Working": 84, "Cooling": 144}[state]
            spins = {key: (axis, sign * (-1 if state == "Cooling" else 1))
                     for key, axis, sign in drives.bearings(model)}
            motion = anim.machine({}, spins, frames=speed, strokes=strokes)
        check_motion(asset, model, motion, range(motion["duration"] + 1))
    else:
        model = stack(name, burning=True)
        slides = {p.name: (FLOW, FLOW) for p, _, _ in model._boxes() if p.name.startswith("Rod")}
        motion = anim.sliding(slides, {"Collectors": ("y", 1)}, frames=96)
    model.pack()
    if name in RODS:
        assert len(motion["nodeAnimations"]) == len(RODS[name]) + 1
        for face in model.placed:
            if face.box.name in motion["nodeAnimations"]:
                # The last UV step wraps to the first without pulling another part into the rod.
                assert face.above == FLOW
                strip = model.texture[face.y-FLOW:face.y+face.h, face.x:face.x+face.w]
                assert np.array_equal(strip[:-FLOW], strip[FLOW:])
    b.write_report(PREFIX + asset, model, cp.RAMPS)
    # A single seated controller mesh accepts all panel textures and animations.
    mesh = PANEL + "_Sealed" if name == PANEL else asset
    path = cp.COMMON / PATH / (mesh + ".blockymodel")
    if mesh == asset:
        b.write_small_json(path, model.to_json())
    else:
        assert json.loads(path.read_bytes()) == model.to_json()
    save_png(model.texture, cp.COMMON / PATH / (asset + ".png"))
    b.save_animation("Fission/" + asset, model, motion)
    return {"CustomModel": PATH + mesh + ".blockymodel",
            "CustomModelTexture": [{"Texture": PATH + asset + ".png", "Weight": 1}],
            "CustomModelAnimation": PATH + asset + ".blockyanim",
            "Looping": not motion["holdLastKeyframe"]}


def block_asset(name, model):
    count, *bill = PARTS[name]
    item = cp.craft(name, [(item_id(part), quantity) for part, quantity in bill])
    item["Recipe"]["OutputQuantity"] = count
    item["MaxStack"] = 100
    block = item["BlockType"]
    block["CustomModel"] = PATH + name + ".blockymodel"
    block["CustomModelTexture"] = [{"Texture": PATH + name + ".png", "Weight": 1}]
    # The sliding indicators sit on the housing. Their position never changes the collision hull.
    solid = Model([part for part in model.nodes if not part.name.startswith("Latch")]) if name == PANEL else model
    if name == WINDOW:
        key = PREFIX + name
        write_json(cp.BOXES / f"{key}.json", hitbox_json([((-16, 0, -16), (16, 32, 16))]))
        block.update(HitboxType=key, InteractionHitboxType=key)
    else:
        cp.shape(block, PREFIX + name, solid)
    components = {}
    if name == PANEL:
        components["CircuitryFissionReactor"] = {}
        block["VariantRotation"] = "NESW"
        block["State"] = {"Definitions": {
            "Sealed": illuminated(name, "Sealed"),
            "Cooling": {**illuminated(name, "Cooling"), "Light": {"Color": "#168"}},
            "Working": {**illuminated(name, "Working"), "Light": {"Color": "#173"},
                        "AmbientSoundEventId": "SFX_Circuitry_Crystal_Reactor"},
            "Warning": {**illuminated(name, "Warning"), "Light": {"Color": "#B30"},
                        "AmbientSoundEventId": "SFX_Circuitry_Crystal_Reactor_Warning"}}}
    elif name in RODS:
        block["Light"] = {"Color": "#132"}
        block["State"] = {"Definitions": {"Working": {**illuminated(name, "Working"), "Light": {"Color": "#6FB"}}}}
    elif name == "Neutron_Reflector":
        block["Light"] = {"Color": "#AFE"}
    elif name in PORTS:
        components["CircuitryFissionPort"] = {"Kind": PORTS[name]}
        if name == "Reactor_Outlet":
            item["Tags"] = {"Infinite": ["Energy"]}
        elif name.endswith("_Port"):
            item["Tags"] = {"Infinite": ["ItemPort"]}
    elif name in CHARGES:
        components["CircuitryFissionCharge"] = {"Large": name == "Nova_Charge"}
        block["State"] = {"Definitions": {"Armed": {"Light": {"Color": "#B20"},
            "AmbientSoundEventId": "SFX_Circuitry_Crystal_Reactor_Warning"}}}
    if components:
        block["BlockEntity"] = {"Components": components}
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [
            {"Type": "OpenCustomUI", "Page": {"Id": PREFIX + PANEL}}]}}
        block["InteractionHint"] = "circuitry.interactionHints.machine"
    if name == WINDOW:
        block.update(VariantRotation="NESW", Opacity="Transparent", BlockParticleSetId="Glass",
                     BlockSoundSetId="Glass", ParticleColor="#9ce7e9")
    if name in (WALL, WINDOW) or name in PORTS:
        block["State"] = {"Definitions": {"Unfold": assembling(name, model)}}
        if name == WINDOW:
            fitted_panes(block["State"]["Definitions"], model)
    b.write_small_json(cp.COMMON / PATH / (name + ".blockymodel"), model.to_json())
    save_png(model.texture, cp.COMMON / PATH / (name + ".png"))
    cp.place(item, name, model)


def build_fission():
    for n, name in enumerate((*PARTS, *FEEDS, *sorted(ORE))):
        b._made[0] = 104000 + n * 250
        is_shell = name in (WALL, WINDOW, PANEL) or name in PORTS or name in CHARGES
        if name in ORE:
            model = Model([Box("Stone", (0, 16, 0), paint=vein(name == "Uranite_Crystal"))])
        elif name in FEEDS:
            model = material(name)
        else:
            model = shell(name) if is_shell else stack(name)
        model.pack()
        b.write_report(PREFIX + name, model, cp.RAMPS)
        if name in PARTS:
            block_asset(name, model)
            continue
        key = PREFIX + name
        item = json.loads((cp.ITEMS / "Refining/Circuitry_Ingot_Electrum.json").read_bytes())
        if name in ORE:
            path = f"BlockTextures/Infinite/Circuitry/{name}.png"
            face = next(p for p in model.placed if p.face == "front")
            save_png(model.texture[face.y:face.y+32, face.x:face.x+32], cp.COMMON / path)
            item = {"Categories": ["Blocks.Ores"], "Tags": {"Type": ["Ore"], "Family": ["Uranium"]},
                    "MaxStack": 100, "PlayerAnimationsId": "Block",
                    "BlockType": {"DrawType": "Cube", "Textures": [{"All": path, "Weight": 1}],
                                  "Material": "Solid", "Group": "Stone", "BlockSoundSetId": "Ore",
                                  "BlockParticleSetId": "Ore", "ParticleColor": "#25d48a", "PhysicalMaterialId": "Stone",
                                  "Gathering": {"Breaking": {"GatherType": "OreCopper", "ItemId": "Circuitry_Raw_Uranium"}}}}
        else:
            item.update(b.held_item(cp.ROOT, key, model))
            if name in ("Dust_Uranium", "Dust_Plutonium", "Uranium_Pellet", "Plutonium_Pellet"):
                source = name.replace("Dust_", "Dust_Small_") if "Dust" in name else "Small_" + name
                item["Recipe"] = cp.craft(name, [(PREFIX + source, 9)])["Recipe"]
        item["TranslationProperties"] = {tag: f"circuitry.items.{key}.{tag.lower()}" for tag in ("Name", "Description")}
        item["Icon"] = f"Icons/ItemsGenerated/{key}.png"
        save_png(b.render_icon(model, yaw=-28, pitch=22, margin=.05), cp.COMMON / item["Icon"])
        write_json(cp.ITEMS / "Refining" / f"{key}.json", item)


if __name__ == "__main__":
    build_fission()
