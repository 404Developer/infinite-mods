"""Twin induction coils, a stepped radiation catcher, two angled guides and the field rifts."""

import json

import build as b
import field_accelerator as f
import storage
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from steam_devices import identify

MOTOR, ABSORBER, RIFT = "Linear_Motor", "Tachyon_Absorber", "Field_Rift"
MATERIALS = {
    MOTOR: [("Circuitry_Field_Channel", 1), ("Circuitry_Servo_Motor", 2),
            ("Circuitry_Capacitor", 2), ("Ingredient_Bar_Copper", 4)],
    ABSORBER: [("Circuitry_Field_Detector", 1), ("Circuitry_Phase_Processor", 1),
               ("Circuitry_Ingot_Mirror_Alloy", 2), ("Circuitry_Capacitor", 2)],
}


def linear_motor(live):
    parts = [f.socket("Left", -13, 0, live), f.socket("Right", 13, 0, live),
             Box("Bed", (0, 1.5, 0), size=(20, 3, 25), paint=b.metal(FRAME)),
             Box("Bus", (0, 3.75, 0), size=(17, 1.9, 18), paint=f.circuit(live)),
             f.collar("Primary", -6.5, live, hue=AMBER),
             f.collar("Secondary", 6.5, live, hue=AMBER)]
    for side in (-1, 1):
        parts.extend([
            Box("Plinth", (0, 5, 11.75 * side), size=(16, 4, 5), paint=b.enamel()),
            Box("Bridge", (0, 11.6, side * 12.12), size=(9, 11, 4), paint=b.metal(DEEP_TEAL)),
            Box("Intake", (0, 11.4, side * 14.7), size=(8, 8, 1), paint=f.coupler()),
            Box("Rail", (0, 21.5, side * 8), size=(8, 4, 4), paint=f.winding(live)),
            Box("Shield", (0, 24.4, side * 7), size=(8, 1.8, 7), paint=b.enamel()),
            f.lamp("Meter", (0, 16.3, side * 14.8), (7, 1.1, 1.1), TEAL, live),
        ])
    parts.append(Box("Step", (0, 27.6, 0), size=(8, 2, 4), paint=b.hazard()))
    return identify(Model(parts))


def catcher(live):
    parts = [Box("Base", (0, 1.5, 0), size=(25, 3, 26), paint=b.metal(FRAME)),
             Box("Foot", (0, 4.6, -4.5), size=(19, 3.2, 15), paint=b.enamel()),
             Box("Body", (0, 16.2, -7.5), size=(19.2, 20, 12), paint=b.metal(DEEP_TEAL)),
             Box("Grille", (0, 27.2, -8), size=(17, 2.2, 9), paint=b.vent_panel()),
             Box("Power", (0, 16, -14.5), size=(14, 14, 2), paint=f.coupler()),
             Node("Lens", rot=quat("y", -90), children=[
                 f.collar("Mouth", 11, live, hue=VIOLET),
                 f.collar("Collector", 4, live, narrow=True, hue=AMBER)]),
             Box("Receiver", (0, 16, .5), size=(13, 13, 4), paint=b.metal(PEARL)),
             f.lamp("Target", (0, 16, 3.5), (9, 9, 2), VIOLET, live),
             f.lamp("Focus", (0, 16, 5), (5, 5, 1), AMBER, live)]
    for side in (-1, 1):
        parts += [
            Box("Strut", (side * 11, 10, 1), size=(3.2, 14, 11), paint=b.metal(FRAME)),
            Box("Jacket", (side * 11.2, 18.5, 1.5), size=(4, 5, 13), paint=b.enamel()),
            Box("Winding", (side * 12, 13, -6.4), size=(4, 19, 5), paint=f.winding(live)),
            f.lamp("Charge", (side * 13.8, 19, 1), (1.2, 2, 10), EMERALD, live),
        ]
    return identify(Model(parts))


def guide(sign, live):
    parts = [f.socket("In", -13, 0, live),
             Box("Sill", (2, 1.5, sign * 1.5), size=(24, 3, 23), paint=b.metal(FRAME)),
             Box("Guide", (0, 4, 0), size=(18, 2, 16), paint=f.circuit(live)),
             f.collar("Inlet", -10, live, narrow=True),
             Node("Angle", rot=quat("y", -45 * sign), children=[
                 f.collar("Outlet", 9.5, live, narrow=True, hue=VIOLET),
                 Box("Shoe", (9, 4, 0), size=(8, 3, 9), paint=b.enamel())]),
             Box("Reflector", (4, 11.7, -sign * 9), size=(11, 17.2, 4), paint=b.enamel()),
             f.lamp("Edge", (4, 21.25, -sign * 9), (10, 1.9, 3), VIOLET, live)]
    return identify(Model(parts))


def gate(kind):
    collapsed = kind == "Collapsed"
    ramp = VIOLET if kind == "Astral" else TEAL if collapsed else AMBER
    halo = [f.facet("Halo", angle, 12, (3, 2, 8.9), f.lens(ramp, True), True)
            for angle in range(0, 360, 45)]
    halo += [f.facet("Scintilla", angle, 14, (2, 1, 4), f.lens(PEARL, True), True)
             for angle in range(0, 360, 90)]
    blade = b.metal(f.ONYX) if collapsed else f.lens(ramp, True)
    halo += [Box("Horizon", (0, 0, 0), size=(5, 17, 16), paint=blade),
             Box("HorizonTip", (0, 0, 0), size=(4, 21, 9), paint=blade),
             Box("HorizonEdge", (0, 0, 0), size=(4, 9, 21), paint=blade)]
    return identify(Model([Node("Plane", (0, 16, 0), rot=quat("y", -90), children=halo)]))


def write_device(name, model):
    key = "Circuitry_" + name
    base = model(False)
    f.save(name, base)
    f.save(name + "_Charged", model(True))
    data = storage.template("Machine_Frame", name, 1, MATERIALS[name])
    data.update(b.held_item(f.ROOT, key, base))
    data["Tags"] = {"Infinite": ["Energy"]}
    block = data["BlockType"]
    block.update(f.look(name), VariantRotation="NESW", HitboxType=key, InteractionHitboxType=key)
    block["BlockEntity"] = {"Components": {"CircuitryFieldPower": {"Absorber": name == ABSORBER}}}
    if name == MOTOR:
        block["BlockEntity"]["Components"]["InfiniteSides"] = {
            "Energy": dict.fromkeys(("Down", "Up", "North", "South", "West", "East"), "Import")
        }
    block["State"] = {"Definitions": {"Charged": {**f.look(name + "_Charged"), "Light": {"Color": "#354"}}}}
    write_json(f.BOXES / f"{key}.json", hitbox_json(f.bounds(name, base)))
    save_png(b.render_icon(base, yaw=-42 if name == MOTOR else -30, pitch=27, margin=.045), f.COMMON / data["Icon"])
    write_json(f.ITEMS / f"{key}.json", data)


def write_guides():
    path = f.ITEMS / "Circuitry_Field_Channel.json"
    data = json.loads(path.read_bytes())
    states = data["BlockType"]["State"]["Definitions"]
    for sign, turn in ((-1, "Left"), (1, "Right")):
        shape = f"Circuitry_Field_Channel_{turn}"
        for active in (False, True):
            model = guide(sign, active)
            state = turn + ("Pulse" if active else "")
            label = f"Field_Channel_{state}"
            f.save(label, model)
            states[state] = {**f.look(label), "HitboxType": shape, "InteractionHitboxType": shape}
            if active:
                states[state]["Light"] = {"Color": "#156"}
            else:
                write_json(f.BOXES / f"{shape}.json", hitbox_json(f.bounds(label, model)))
    write_json(path, data)


def write_gate():
    key = "Circuitry_" + RIFT
    base = gate("Thermal")
    f.save(RIFT, base)
    data = storage.template("Machine_Frame", RIFT, 1, [])
    data.pop("Recipe")
    data.pop("Categories", None)
    data.update(b.held_item(f.ROOT, key, base))
    block = data["BlockType"]
    block.update(f.look(RIFT), Material="Empty", HitboxType=key, InteractionHitboxType=key)
    block["Light"] = {"Color": "#831"}
    block["BlockEntity"] = {"Components": {"CircuitryFieldRift": {}}}
    states = {}
    for kind, hue in (("Astral", "#516"), ("Collapsed", "#024")):
        label = f"{RIFT}_{kind}"
        f.save(label, gate(kind))
        states[kind] = {**f.look(label), "Light": {"Color": hue}}
    block["State"] = {"Definitions": states}
    write_json(f.BOXES / f"{key}.json", hitbox_json(f.bounds(RIFT, base)))
    save_png(b.render_icon(base, yaw=-25, pitch=21, margin=.04), f.COMMON / data["Icon"])
    write_json(f.ITEMS / f"{key}.json", data)


def build_collisions():
    seed = b._made[0]
    try:
        b._made[0] = 87100
        write_device(MOTOR, linear_motor)
        write_device(ABSORBER, catcher)
        write_guides()
        write_gate()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_collisions()
