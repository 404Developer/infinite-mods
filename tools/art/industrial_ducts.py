"""Industrial service fittings. Run after transmission and factory so legacy item recipes stay intact."""

import copy
import json

import build as b
import storage
import transmission as tr
from infinite_art import anim
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import AMBER, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from oil_processing import rounded
from steam_devices import identify


def item_path(name):
    return tr.ITEMS / ("Circuitry_" + name + ".json")


def read(name):
    return json.loads(item_path(name).read_text(encoding="utf-8"))


def operated(block, hint):
    block.update(InteractionHint="circuitry.interactionHints." + hint,
                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Circuitry_FixturesUse"}]}})


def panel(tag, pos, rot, upper):
    height = 20 if upper else 23 if tag in (2, 3) else 22
    parts = [
        Box("EnameledSheet", size=(20, height, 2), paint=b.enamel()),
        Box("Belt", (0, 0, -1.5), size=(12, 4, 1), paint=b.metal(DEEP_TEAL)),
        Box("Catch", (0, 0, -2.5), size=(5, 4, 1), paint=b.amber_cap()),
    ]
    if upper:
        parts.extend([
            Box("Band", (0, 0, 1.5), size=(20, 5, 1), paint=b.metal(FRAME)),
            Box("Handle", (0, 0, 2.5), size=(5, 3, 1), paint=b.amber_cap())
        ])
    return Node("Panel" + str(tag), pos, rot=rot, children=parts)


def cladding():
    """Share one atlas and keep the face bits in local DOWN, UP, NORTH, SOUTH, WEST, EAST order."""
    item = read("Duct_Frame")
    model, bounds = tr.duct_frame(False)
    extra = []
    for face, sign in enumerate((-1, 1)):
        y = 16 + 13 * sign
        model.nodes.append(panel(face, (0, y, 0), quat("x", -90 * sign), True))
        extra.append(((-11, y - 2.5, -11), (11, y + 2.5, 11)))
    for face, degrees in enumerate((180, 0, -90, 90), 2):
        sx, sz = {180: (0, -1), 0: (0, 1), -90: (-1, 0), 90: (1, 0)}[degrees]
        model.nodes.append(panel(face, (sx * 9.25, 16, sz * 9.25), quat("y", degrees), False))
        low, high = sorted((6 * (sx + sz), 11 * (sx + sz)))
        extra.append(((low, 4, -10), (high, 28, 10)) if sx else ((-10, 4, low), (10, 28, high)))
    key = "Duct_Frame_Clad"
    identify(model)
    tr.pack(key, model)
    save_png(model.texture, tr.COMMON / (tr.BASE + key + ".png"))
    packed = model.to_json()
    states = {}
    for mask in range(1, 64):
        label = f"{key}_{mask}"
        visible = {f"Panel{n}" for n in range(6) if mask & (1 << n)}
        nodes = [n for n in packed["nodes"] if not n["name"].startswith("Panel") or n["name"] in visible]
        assert len(nodes) == len(model.nodes) - 6 + len(visible)
        path = tr.BASE + label + ".blockymodel"
        b.write_small_json(tr.COMMON / path, {**packed, "nodes": nodes})
        boxes = bounds + [box for n, box in enumerate(extra) if mask & (1 << n)]
        states["Panels" + str(mask)] = {**tr.look(key), "CustomModel": path,
                                        "HitboxType": tr.hitbox(label, boxes)}
    item["BlockType"]["State"] = {"Definitions": states}
    write_json(item_path("Duct_Frame"), item)


def sleeve(model, bounds, tone):
    """Open extension to the next casing. The rotor stays visible between four stepped rails."""
    for x, z in b.CORNERS:
        i, k = 12 * x, 12 * z
        model.nodes.extend([
            Box("Stanchion", (i, 16.5, k), size=(3, 23, 3), paint=b.metal(DEEP_TEAL)),
            Box("Shoe", (i, 9, k), size=(4, 5, 4), paint=b.metal(FRAME)),
            Box("Collar", (i, 26, k), size=(5, 4, 5), paint=b.enamel()),
            tr.light("Lens", (i, 22.5, k), (4, 3, 4), tone),
        ])
        bounds.append(((i - 2.5, 5, k - 2.5), (i + 2.5, 28, k + 2.5)))
    for s in (-1, 1):
        low, high = sorted((10.5 * s, 13.5 * s))
        model.nodes.extend([
            Box("End", (0, 30, 12 * s), size=(27, 4, 3), paint=b.metal(FRAME)),
            Box("End", (12 * s, 30, 0), size=(3, 4, 21), paint=b.metal(FRAME)),
            Box("Edge", (0, 30, 14 * s), size=(15, 2, 1), paint=b.amber_cap()),
            Box("Edge", (14 * s, 30, 0), size=(1, 2, 15), paint=b.amber_cap()),
        ])
        bounds.extend([((-13.5, 28, low), (13.5, 32, high)), ((low, 28, -10.5), (high, 32, 10.5))])


def valves():
    """Lined runs leave a band of sight glass. A closed damper has a solid amber stripe."""
    for name in ("Duct_Section", "Duct_Cover"):
        item = read(name)
        section = name == "Duct_Section"
        model, bounds = tr.duct_frame(True) if section else tr.duct_cover(False)
        if section:
            for n in model.nodes:
                if n.name.startswith("Side"):
                    n.children = []
                    for sign in (-1, 1):
                        n.children.extend([
                            Box("Shell", (0, 16 + 8 * sign, 12.5), size=(21, 8, 3), paint=b.enamel()),
                            Box("Rail", (0, 16 + 4.5 * sign, 14.5), size=(19, 3, 1), paint=b.metal(DEEP_TEAL)),
                            Box("Latch", (0, 16 + 4.5 * sign, 15.5), size=(6, 3, 1), paint=b.amber_cap()),
                        ])
            identify(model)
            tr.save(name, model)
            tr.publish(name, item, model)
        body = copy.deepcopy(model)
        if section:
            body.nodes.append(Box("Damper", (0, 16, 0), size=(22, 6, 22), paint=b.metal(FRAME)))
            for tag, angle in b.SIDE_TAGS:
                body.nodes.append(Node("Stop" + tag, rot=quat("y", angle), children=[
                    Box("Lock", (0, 16, 12), size=(18, 4, 2), paint=b.amber_cap()),
                    tr.light("Stripe", (0, 16, 13.5), (13, 2, 1), AMBER),
                ]))
            bounds.append(((-11, 13, -11), (11, 19, 11)))
        else:
            body.nodes.extend([
                Box("Shutter", (0, 7.5, 0), size=(24, 1, 22), paint=b.metal(FRAME)),
                Box("Seal", (0, 8.5, 0), size=(20, 1, 6), paint=b.amber_cap()),
                tr.light("Closed", (0, 9.5, 0), (12, 1, 2), AMBER),
            ])
            bounds.append(((-12, 6, -11), (12, 10, 11)))
        label = name + "_Shut"
        tr.save(label, identify(body))
        states = {"Shut": {**tr.look(label), "HitboxType": tr.hitbox(label, bounds)}}
        if not section:
            item["BlockType"]["BlockEntity"] = {"Components": {"CircuitryDuctOutlet": {}}}
            for state, closed in (("Connected", False), ("ConnectedShut", True)):
                extension, boxes = (copy.deepcopy(body), list(bounds)) if closed else tr.duct_cover(False)
                sleeve(extension, boxes, AMBER if closed else None)
                label = name + "_" + state
                tr.save(label, identify(extension))
                states[state] = {**tr.look(label), "HitboxType": tr.hitbox(label, boxes)}
        item["BlockType"]["State"] = {"Definitions": states}
        write_json(item_path(name), item)


def drive():
    item = read("Duct_Fan")
    block = item["BlockType"]
    block.pop("CustomModelAnimation", None)
    block.pop("Looping", None)
    block["BlockEntity"] = {"Components": {"CircuitryDuctDrive": {}}}
    operated(block, "ductDrive")
    states = {}
    for mode, tone in [("Idle", None), ("Blocked", AMBER), ("Working", EMERALD),
                       ("Connected", None), ("ConnectedBlocked", AMBER)]:
        model, bounds = tr.duct_cover(True)
        model.nodes[-1] = tr.light("Jewel", (0, 9.5, 0), (4, 1, 4), tone)
        for sign in (-1, 1):
            model.nodes.append(tr.light("Pilot", (sign * 14, 4.5, 0), (2, 1, 6), tone))
        name = "Duct_Fan_" + mode
        extended = mode == "Working" or mode.startswith("Connected")
        if extended:
            sleeve(model, bounds, tone)
        tr.save(name, identify(model))
        if mode == "Idle":
            block.update(tr.look(name))
        elif mode == "Working":
            states[mode] = {**tr.look(name, "Duct_Fan", True, "#142"),
                            "AmbientSoundEventId": "SFX_Circuitry_Duct_Fan"}
        else:
            states[mode] = tr.look(name, color="#210" if tone else None)
        if extended:
            states[mode]["HitboxType"] = tr.hitbox(name, bounds)
    block["State"] = {"Definitions": states}
    write_json(item_path("Duct_Fan"), item)
    for load, tone in [("Fluid", TEAL), ("Energy", VIOLET)]:
        parts = [
            Box("Cell", (0, 6, 0), size=(10, 10, 10), paint=b.metal(DEEP_TEAL)),
            tr.light("Charge", (0, 6, 0), (12, 5, 12), tone),
        ]
        for y in (1, 11):
            parts.append(Box("Cap", (0, y, 0), size=(11, 2, 11), paint=b.metal(PEARL)))
        tr.display("Duct_" + load + "_Pulse", "Duct_Fan", identify(Model(parts)))


def station(state):
    """Riveted wall switch with a sprung pushbutton and a sliding brass lock flag."""
    locked = state.startswith("Locked")
    live = state.endswith("On")
    lamp = EMERALD if live else AMBER if state == "Armed" else None
    trim, dark = b.metal(DEEP_TEAL), b.metal(FRAME, 1)
    parts = [
        *rounded("Back", 0, 0, 24, 28, 0, 3, dark, (3, 2, 1)),
        *rounded("Case", 0, 0, 22, 26, 3, 6, b.enamel(), (2, 1)),
        Box("Badge", (0, 6.5, -8), size=(16, 1, 5), paint=trim),
        Box("Slot", (0, 6.5, 10), size=(12, 1, 3), paint=dark),
        Box("Key", (3 if locked else -3, 7.5, 10), size=(5, 1, 3), paint=b.metal(COPPER)),
        tr.light("Latch", (3 if locked else -3, 8.5, 10), (3, 1, 1), AMBER if locked else None),
        *rounded("Dais", 0, 1, 16, 13, 6, 8, trim, (3, 2, 1)),
        *rounded("Socket", 0, 1, 14, 11, 8, 9, dark, (2, 1)),
        Node("Press", (0, 9, 1), children=[
            *rounded("Stud", 0, 0, 12, 9, 0, 3, b.metal(COPPER), (2, 1)),
            *rounded("Keytop", 0, 0, 10, 7, 3, 4, b.metal(TEAL), (1,)),
            tr.light("Bar", (0, 4.5, 0), (6, 1, 2), lamp)
        ]),
    ]
    for j in range(3):
        parts.append(tr.light("Lens", ((j - 1) * 4.5, 7.5, -8), (3, 1, 3), lamp))
    for x, z in b.CORNERS:
        parts.append(Box("Fastener", (x * 9.25, 6.5, z * 10.5), size=(2, 1, 2), paint=b.metal(PEARL)))
    return identify(Model(parts))


def controls():
    name = "Industrial_Switch"
    item = storage.template("Machine_Frame", name, 1, [
        ("Ingredient_Bar_Iron", 2), ("Circuitry_Servo_Motor", 1), ("Circuitry_Enamel_Casing", 1)])
    block = item["BlockType"]
    block.update(VariantRotation="Pipe", BlockEntity={"Components": {"CircuitryStation": {}}},
                 HitboxType=tr.hitbox(name, [((-12, 0, -14), (12, 6, 14)), ((-8, 6, -11), (8, 9, 12)),
                                              ((-6, 9, -4), (6, 14, 6))]))
    operated(block, "industrialSwitch")
    states = {}
    for state in ("", "Locked", "Armed", "On", "LockedOn"):
        model = station(state)
        label = name + ("_" + state if state else "")
        tr.save(label, model)
        appearance = tr.look(label)
        if state.endswith("On"):
            clip = anim.unfolding({"Press": [(0, 3, (0, 0, 0), (0, -2, 0), "in"),
                                              (3, 9, (0, -2, 0), (0, 0, 0))]}, {}, 10)
            tr.animation(label, model, clip, tuple(range(10)))
            appearance.update(tr.look(label, label))
        if state:
            states[state] = appearance
        else:
            block.update(appearance)
            item.update(storage.held_fitting("Circuitry_" + name, model))
            save_png(b.render_icon(model, yaw=-32, pitch=22, model_rotation=b.tilt("x", 90)), tr.COMMON / item["Icon"])
    block["State"] = {"Definitions": states}
    write_json(item_path(name), item)

    door = read("Industrial_Door")
    operated(door["BlockType"], "industrialDoor")
    door["BlockType"]["BlockEntity"]["Components"]["CircuitryDoorAccess"] = {}
    write_json(item_path("Industrial_Door"), door)


def build_industrial_ducts():
    saved = b._made[0]
    try:
        b._made[0] = 53416
        controls()
        drive()
        valves()
        cladding()
    finally:
        b._made[0] = saved
