"""Original conveyor, freight, extraction, equipment and signal sounds."""

import json

import numpy as np

import build as b


def chime(rng, pitch, decay, partials=(1, 2.01, 3.04)):
    t = b.seconds(int(b.RATE * decay * 4.6))
    out = sum(np.sin(2 * np.pi * t * ratio * pitch + rng.uniform(0, 2 * np.pi))
              * np.exp(-t * (1 + .35 * i) / decay) / (i + 1)
              for i, ratio in enumerate(partials))
    return b.faded(out, .003, .025)


def rub(rng, duration, lo, hi, speed):
    t = b.seconds(int(b.RATE * duration))
    friction = b.band(b.pink(len(t), rng), lo, hi)
    pressure = (.7 + .3 * np.cos(2 * np.pi * speed * t)) * (1 + .4 * b.wobble(len(t), rng, 25))
    return b.faded(b.at_rms(friction, -4) * pressure, .015, .04)


def mechanisms(rng, name):
    hit = lambda f: b.thud(rng, f)
    note = lambda pitch, loss: chime(rng, pitch, loss)
    if name == "Shutter":
        return b.once(.47, [(0, hit(283), .5), (.008, rub(rng, .286, 200, 1540, 23), .21),
                            (.03, b.slide(rng, .236, (172, 312)), .23), (.29, hit(158), .76)])
    if name == "Linear":
        return b.once(.36, [(0, hit(137), .55), (.01, b.slide(rng, .108, (113, 193)), .23),
                            (.089, hit(289), .43), (.101, hit(97), .95)])
    if name == "Bearing":
        return b.once(.37, [(0, hit(304), .42), (.02, note(580, .054), .22), (.045, hit(152), 1)])
    if name == "Arm":
        return b.once(.34, [(0, b.slide(rng, .117, (470, 222)), .23), (.072, hit(421), .36),
                            (.098, hit(241), .86)])
    if name == "Eject":
        return b.once(.49, [(0, hit(126), 1), (.016, b.slide(rng, .17, (165, 555)), .39),
                            (.029, b.steam(rng, .29), .82), (.205, hit(287), .32)])
    if name == "Pack":
        return b.once(.72, [(0, rub(rng, .25, 550, 3900, 19), .34), (.21, hit(102), 1),
                            (.25, rub(rng, .18, 890, 5300, 13), .31), (.403, hit(443), .49),
                            (.419, note(286, .1), .22)])
    if name == "Unpack":
        return b.once(.68, [(0, hit(332), .46), (.04, rub(rng, .24, 1050, 5160, 53), .57),
                            (.25, rub(rng, .14, 380, 2330, 10), .36), (.31, hit(93), .96), (.393, hit(145), .4)])
    if name == "Deliver":
        return b.once(.8, [(0, hit(311), .63), (.048, hit(139), .76),
                           (.09, chime(rng, 758, .17, (1, 1.004, 2.42)), .39)])
    raise ValueError(name)


def electronic(rng, name):
    hit = lambda f: b.thud(rng, f)
    if name in ("Piston_In", "Piston_Out"):
        back = name.endswith("In")
        drive = b.slide(rng, .14, (314, 113) if back else (111, 281))
        return b.once(.38, [(0, hit(209 if back else 145), .69), (.004, drive, .38),
                            (.02, b.steam(rng, .15), .5), (.098, hit(109 if back else 172), 1),
                            (.115, hit(275), .28)])
    if name == "Link":
        return b.once(.39, [(0, hit(418), .78), (.022, b.slide(rng, .092, (546, 850)), .24),
                            (.08, chime(rng, 610, .05), .35)])
    if name == "Trip":
        return b.once(.32, [(0, hit(363), .8), (.012, chime(rng, 810, .048, (1, 2.8)), .45),
                            (.046, hit(295), .39)])
    if name == "Echo":
        return b.once(.8, [(0, chime(rng, 623, .14, (1, 2.54, 4.5)), .5),
                           (.104, chime(rng, 934, .14, (1, 1.003)), .27)])
    if name.startswith("Drone_"):
        launch = name.endswith("Launch")
        t = b.seconds(int(b.RATE * 1.04))
        f = 62 + (t if launch else 1.04 - t) * 122
        rotor = np.cumsum(2 * np.pi * f) / b.RATE
        motor = sum(np.sin(rotor * k) * lvl for k, lvl in [(1, 1), (2, .43), (2.042, .46), (4, .13)])
        air = rub(rng, 1.04, 260, 2600, 16) * (1. + .28 * np.sin(rotor * 2))
        spinning = b.faded((motor + air) * f / 210, .1, .12)
        return b.once(1.22, [(0, spinning, .49), (.035 if launch else .92, hit(134), .88),
                             (.073 if launch else .965, hit(287), .43)])
    if name in ("Drill", "Forestry"):
        # Each accepted stroke starts exactly one motor pass, even when aimed at air.
        # Match two spindle turns or four cam cycles. Block contact has its own sound.
        duration, cycles, teeth, high = (.25, 2, 23, 3400) if name == "Drill" else (.60, 4, 15, 1750)
        t = b.seconds(round(b.RATE * duration))
        axle = 2 * np.pi * t * cycles / duration
        mesh = teeth * axle + .15 * np.sin(axle)
        motor = .55 * np.sin(mesh) + .24 * np.sin(2 * mesh) + .09 * np.sin(4 * mesh)
        brush = b.at_rms(b.band(b.pink(len(t), rng), 335, high), -10)
        load = 1 + .15 * np.cos(axle) + .08 * np.sin(4 * axle)
        return b.at_rms((motor + brush) * load, -17)
    if name in ("Transfer", "Transmission_Link"):
        a, b2 = (493, 739) if name == "Transfer" else (660, 987)
        return b.once(.64, [(0, hit(296), .68), (.02, chime(rng, a, .068), .33),
                            (.129, chime(rng, b2, .086), .31)])
    raise ValueError(name)


def ambient(rng, name):
    t = b.seconds(int(b.RATE * b.ROUND))
    def wind(lo, hi, speed):
        return b.at_rms(b.round_noise(rng, lo, hi) * (.78 + .22 * b.round_sway(rng, speed)), 0)
    def tone(hz):
        return b.round_hum(rng, ((hz, 0), (2 * hz, -5), (3 * hz, -11), (5 * hz, -16)))
    if name == "Deep_Drill":
        mix = tone(67) + .65 * wind(105, 640, 3) + .28 * wind(470, 1790, 9)
        mix *= 1 + .13 * np.cos(2 * np.pi * 5 * t)
        for i in range(18):
            b.round_add(mix, i / 2, b.thud(rng, rng.uniform(88, 143)), 1.33)
            b.round_add(mix, i / 2 + .045, rub(rng, .22, 460, 2350, 19), .62)
    elif name == "Mining_Laser":
        field = (.5 + .5 * np.cos(2 * np.pi * 4 * t / 3)) ** 2
        mix = tone(112) + .55 * wind(175, 940, 5) + field * (.47 * tone(448) + .56 * wind(980, 2780, 13))
    elif name == "Charge_Station":
        mix = tone(126) + .49 * wind(211, 820, 2)
        mix += .32 * tone(377) * (.5 + .5 * np.sin(2 * np.pi * t)) ** 2
    elif name == "Veil_Flame":
        mix = .77 * wind(92, 538, 3) + .25 * wind(480, 1980, 8)
        mix += .34 * (tone(196) + tone(294)) * (1 + .48 * b.round_sway(rng, 1))
    else:
        raise ValueError(name)
    # Start at a quiet part of a cycle so the lossy encoder introduces as little
    # difference as possible between the last and first samples of the loop.
    seam = int(np.argmin(np.convolve(np.abs(mix), np.ones(72), "valid"))) + 36
    return b.at_rms(np.roll(mix, -seam), -23)


def cue(samples, reduction):
    return b.faded(samples * 10 ** (-reduction / 20), .003, .025)


def tool_pass(name, seed):
    # Keep pitch fixed to avoid overlap or gaps during held input.
    samples = electronic(np.random.default_rng(seed * 100), name)
    path = b.circuitry_sound(name, b.faded(samples, .005, .009))
    b.circuitry_event(name, {
        "Layers": [{"Files": [path], "Volume": 0}],
        "Volume": -4, "MaxInstance": 4, "Parent": "SFX_Attn_Quiet",
    })


def build_machinery_sounds():
    parent = "SFX_Attn_Quiet"
    def shutter(rng):
        return cue(mechanisms(rng, "Shutter"), 4)

    b.make("Shutter", shutter, 2, parent, -5, 340, pitch=.1, max_instance=4)
    b.make_once("Shutter", shutter, -5, 341, parent)
    for seed, name in enumerate(("Linear", "Bearing", "Arm", "Eject", "Pack", "Unpack", "Deliver"), 301):
        trim = {"Linear": 3, "Bearing": 4, "Arm": 6, "Eject": 4, "Pack": 2, "Unpack": 3, "Deliver": 3}
        b.make(name, lambda r: cue(mechanisms(r, name), trim[name]), 3, parent, -4, seed, pitch=.22, max_instance=5)
    for seed, name in enumerate(("Piston_In", "Piston_Out", "Link", "Trip", "Echo"), 310):
        paths = []
        for variant in range(2):
            path = f"Sounds/Infinite/Signals/{name}_{variant + 1}.ogg"
            signal = electronic(np.random.default_rng(100 * seed + variant), name)
            b.write_ogg(b.SIGNALS / "Common" / path, cue(signal, 3 if name.startswith("Piston") else 7))
            paths.append(path)
        b.write_event("SFX_Signals_" + name, paths, parent, -5, pitch=.1, max_instance=5, wobble_db=.5,
                      folder=b.SIGNALS / "Server/Audio/SoundEvents/Infinite/Signals")
    tool_pass("Drill", 320)
    tool_pass("Forestry", 321)
    for seed, name in enumerate(("Transfer", "Drone_Launch", "Drone_Land", "Transmission_Link"), 322):
        b.make_once(name, lambda r: cue(electronic(r, name), 2), -4, seed, parent)
    for seed, name in enumerate(("Deep_Drill", "Mining_Laser", "Charge_Station"), 330):
        b.make_round(name, lambda r: ambient(r, name), -3, seed)
    file = b.SOUNDS + "/Veil_Flame.ogg"
    b.write_ogg(b.KINETIC / "Common" / file, ambient(np.random.default_rng(33400), "Veil_Flame"))
    event = {
        "AudioCategory": "AudioCat_Ambient", "Layers": [{"Files": [file], "Looping": True, "Volume": 0,
            "RandomSettings": {"MaxStartOffset": b.ROUND - 1, "MinPitch": -.08, "MaxPitch": .08}}],
        "Volume": -5, "MaxInstance": 4, "Parent": parent, "SpatialBlend": .4,
    }
    (b.EVENTS / "SFX_Kinetic_Veil_Flame.json").write_text(json.dumps(event, indent=2) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    build_machinery_sounds()
