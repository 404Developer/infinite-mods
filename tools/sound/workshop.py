"""Original workshop, transport and laboratory sounds. Run separately with python tools/sound/workshop.py."""

import json

import numpy as np

import build as b
from machinery import chime, rub


def level(samples, db):
    """Match A-weighted RMS across takes. Leave headroom for the encoder on sharp attacks."""
    f2 = np.fft.rfftfreq(len(samples), 1 / b.RATE) ** 2
    weight = (12194 ** 2 * f2 ** 2 / ((f2 + 20.6 ** 2) * (f2 + 12194 ** 2)
              * np.sqrt((f2 + 107.7 ** 2) * (f2 + 737.9 ** 2))))
    rms = np.sqrt(2 * np.sum(abs(np.fft.rfft(samples) * weight) ** 2)) / len(samples)
    gain = min(10 ** ((db - 2) / 20) / rms, .72 / np.max(abs(samples)))
    return samples * gain


def strike(rng, pitch, decay=.025):
    """A sprung metal tongue over a hollow body. The tongue is the first to die away."""
    pitch *= rng.uniform(.97, 1.03)
    t = b.seconds(round(5 * decay * b.RATE))
    metal = np.sin(2 * np.pi * pitch * 3.21 * t) * np.exp(-2 * t / decay)
    body = np.sin(2 * np.pi * pitch * t) * np.exp(-t / decay)
    felt = b.band(rng.standard_normal(len(t)), 400, 2300) * np.exp(-t / .006)
    return b.faded(body + .62 * metal + 1.6 * felt, .0017, .012)


def splash(rng, pitch):
    """Water pinches off a bubble and the resonant pitch quickly rises."""
    t = b.seconds(round(.093 * b.RATE))
    phase = 2 * np.pi * pitch * (t + 3 * t * t)
    return b.faded((np.sin(phase) + .22 * np.sin(phase * 2)) * np.exp(-t / .024), .003, .02)


def action(duration, *parts, lead=.003):
    """Keep the last latch audible even on a twelve-frame gesture."""
    sound = np.zeros(round(duration * b.RATE))
    # Give Vorbis a little silence at each edge for its first and last windows.
    body = sound[round(lead * b.RATE):-round(.005 * b.RATE)]
    for at, voice, gain in parts:
        b.add(body, at, voice, gain)
    body[:] = b.faded(b.low(b.high(body, 50), 2450, 5), .0025, .018)
    return sound


def continuous(rng, name):
    """Four two-second strokes, each with a slightly different load on the bearings."""
    length = 8
    t = b.seconds(length * b.RATE)
    stroke = np.pi * t
    load = b.round_sway(rng, .9, length)

    def air(lo, hi):
        return b.at_rms(b.round_noise(rng, lo, hi, 3, length), 0)

    def rotor(hz):
        # Whole turns, with a small phase change as the load comes on.
        angle = 2 * np.pi * hz * t + .52 * load
        return np.sin(angle) + .39 * np.sin(2 * angle) + .16 * np.sin(4 * angle)

    if name == "Research_Station":
        # A quiet scanner passing the three facets of the sample.
        arc = (.5 - .5 * np.cos(stroke)) ** 2
        mix = rotor(147) + .46 * air(165, 780) + arc * (.18 * air(570, 1720) + .23 * rotor(294))
        for start in range(0, length, 2):
            for index, hz in enumerate((440, 554.37, 659.25)):
                crystal = chime(rng, hz, .13, (1, 1.005, 2.51, 3.8))
                b.round_add(mix, start + .42 + .24 * index, crystal, .55 + .08 * index)
    elif name == "Augmentation_Station":
        # The two probe strokes reach the cradle at frames 36 and 80.
        pressure = (.5 - .5 * np.cos(stroke)) ** 3
        mix = rotor(98) * (.78 + .62 * pressure) + .38 * air(140, 610)
        mix += .18 * air(580, 1510) * np.sin(stroke) ** 2
        for start in range(0, length, 2):
            b.round_add(mix, start + 8 / 60, b.slide(rng, 28 / 60, (157, 265)), .31)
            b.round_add(mix, start + 36 / 60, strike(rng, 415, .034), 1.1)
            b.round_add(mix, start + 69 / 60, b.slide(rng, 11 / 60, (211, 265)), .23)
            b.round_add(mix, start + 80 / 60, strike(rng, 326, .046), 1.2)
            b.round_add(mix, start + 90 / 60, b.slide(rng, 20 / 60, (265, 157)), .22)
    elif name == "Atomic_Forge":
        # The ring rises twice per turn. Opposing shoes meet at frames 15 and 38 of each lift.
        field = (.5 - .5 * np.cos(2 * stroke)) ** 2
        mix = rotor(83) + .5 * air(95, 490) + .16 * air(490, 1210)
        mix += field * (.46 * rotor(166) + .42 * air(260, 1380))
        for start in range(length):
            for frame, pitch in ((15, 108), (38, 151)):
                b.round_add(mix, start + (frame - 15) / 60, b.slide(rng, .25, (110, 203)), .37)
                b.round_add(mix, start + frame / 60, b.thud(rng, pitch), 1.27)
            b.round_add(mix, start + 39 / 60, chime(rng, 332, .13, (1, 1.01, 2.67)), .41)
    elif name == "Atomic_Forge_Cooling":
        # A recirculation pump underneath a wash of steam and intermittent boiling.
        valve = (.5 - .5 * np.cos(stroke)) ** 3
        mix = .66 * rotor(83) + .55 * air(100, 640) + (.24 + .41 * valve) * air(540, 2090)
        for start in range(0, length, 2):
            b.round_add(mix, start + 42 / 60, b.steam(rng, .88), 1.4)
            for at in rng.uniform(.71, 1.56, 12):
                b.round_add(mix, start + at, splash(rng, rng.uniform(280, 674)), rng.uniform(.31, .82))
    elif name == "Chain_Conveyor":
        # Eight teeth at a nominal 60 RPM. Rollers settle against the teeth in pairs.
        angle = 2 * stroke
        mix = (.76 * rotor(89) + .56 * air(125, 680)) * (1 + .12 * np.cos(angle))
        mix += .22 * air(480, 1350) * (1 + .45 * np.sin(8 * angle))
        for i in range(8 * length):
            at = i / 8 + rng.uniform(.01, .016)
            b.round_add(mix, at, strike(rng, 209 + 24 * (i % 2), .04), rng.uniform(1.12, 1.76))
            b.round_add(mix, at + .027, strike(rng, 434), rng.uniform(.46, .88))
    else:
        raise ValueError(name)

    # Quiet joins chosen by measuring the step and change of slope after Vorbis decoding.
    # The first number selects an animation cycle, the second shifts it by under 10 ms.
    cycle, offset = {
        "Research_Station": (2, -348),
        "Augmentation_Station": (0, -437),
        "Atomic_Forge": (0, 202),
        "Atomic_Forge_Cooling": (2, -339),
        "Chain_Conveyor": (0, -457),
    }[name]
    mix = b.round_low(mix * (1 + .08 * load), 2550)
    return np.roll(mix, -(cycle * 2 * b.RATE + offset))


def transport(rng, name):
    def bell(hz, decay):
        return chime(rng, hz, decay, (1, 1.004, 2.43, 3.65))

    if name == "Elevator_Arrive":
        return action(.93, (0, b.thud(rng, 130), .43), (.028, bell(784, .125), .47),
                      (.274, bell(587.33, .15), .58))
    if name == "Elevator_Gate":
        return action(.2, (0, strike(rng, 379), .68), (.007, b.slide(rng, .153, (243, 167)), .31),
                      (.15, strike(rng, 193), 1), (.161, strike(rng, 480), .23))
    if name == "Chain_Dock":
        # The tray reaches its upper stop halfway through the 48-frame stroke.
        return action(.68, (.057, strike(rng, 384), .57), (.087, b.slide(rng, .29, (170, 254)), .26),
                      (.392, b.thud(rng, 160), .85), (.418, bell(524, .055), .3),
                      (.48, b.slide(rng, .19, (248, 159)), .14))
    if name == "Rail_Switch":
        return action(.27, (0, strike(rng, 425), .65), (.017, rub(rng, .11, 440, 1490, 13), .47),
                      (.098, strike(rng, 184, .05), 1), (.125, strike(rng, 338), .48))
    if name in ("Rail_Depart", "Rail_Arrive"):
        # The two axles, 3/8 of a block apart, pass a joint .15 s apart at cruising speed.
        # Leave room to depart after the shortest stop (.5 s) and reach a stop one block away.
        front = strike(rng, 181, .039)
        rear = strike(rng, 214, .039)
        if name == "Rail_Depart":
            return action(.37, (.013, front, 1), (.163, rear, .68), (.02, b.steam(rng, .28), .75),
                          (.043, b.slide(rng, .3, (108, 251), (160, 640)), .26))
        return action(.45, (.014, front, .58), (.164, rear, .78), (0, b.slide(rng, .194, (245, 100)), .24),
                      (.04, rub(rng, .14, 450, 1730, 25), .37), (.175, b.thud(rng, 108), .65),
                      (.199, bell(468, .052), .32))
    if name == "Order":
        return action(.44, (0, rub(rng, .119, 590, 2250, 26), .52), (.08, strike(rng, 210), .63),
                      (.131, b.thud(rng, 142), .68), (.157, bell(554, .062), .21))
    if name == "Sale":
        return action(.61, (0, strike(rng, 245), .83), (.021, b.slide(rng, .112, (203, 334)), .22),
                      (.09, bell(659.25, .087), .37), (.19, bell(987.77, .084), .29),
                      (.255, strike(rng, 427), .31))
    raise ValueError(name)


def workshop(rng, name):
    if name == "Toolbox_Open":
        return action(.2, (0, strike(rng, 371), .96), (.016, rub(rng, .135, 495, 1980, 26), .38),
                      (.085, strike(rng, 462), .34), (.154, strike(rng, 181), .62))
    if name == "Toolbox_Close":
        return action(.2, (0, rub(rng, .131, 387, 1780, 21), .3), (.089, strike(rng, 430), .25),
                      (.132, b.thud(rng, 127), .58), (.159, strike(rng, 344), .83), lead=.005)
    if name == "Polish":
        # Three cloth strokes, each a little slower, with a soft ring as the lens clears.
        return action(.84, (0, rub(rng, .18, 630, 2270, 14), .57),
                      (.177, rub(rng, .213, 510, 1810, 11), .63), (.38, rub(rng, .232, 590, 2190, 16), .53),
                      (.534, chime(rng, 880, .07, (1, 1.005, 2.74)), .26))
    if name == "Grip":
        return action(.4, (0, b.slide(rng, .16, (165, 432)), .34),
                      *((.008 + i * .033, strike(rng, 255 + 25 * i, .014), .43) for i in range(4)),
                      (.145, b.thud(rng, 178), .72), (.157, strike(rng, 390), .65),
                      (.187, b.slide(rng, .16, (432, 190)), .23), (.326, strike(rng, 206), .51))
    if name == "Air_Fill":
        return action(.8, (0, strike(rng, 230), .61), (.019, rub(rng, .6, 287, 1770, 33), .5),
                      (.035, b.slide(rng, .55, (136, 401)), .28),
                      *((.26 + i * .084, splash(rng, rng.uniform(397, 787)), .39) for i in range(5)),
                      (.59, strike(rng, 394), .66), (.605, b.steam(rng, .182), .63))
    if name == "Clipboard":
        return action(.35, (0, strike(rng, 391, .013), .46),
                      (.009, rub(rng, .092, 900, 2400, 18), .51),
                      (.098, rub(rng, .066, 610, 2400, 30), .38),
                      (.17, rub(rng, .117, 940, 2400, 12), .49), (.283, strike(rng, 256), .43))
    if name == "Dock":
        # The two sleeves meet after eight frames of travel.
        return action(.36, (0, b.slide(rng, 8 / 60, (135, 198)), .33),
                      (8 / 60, b.thud(rng, 108), 1), (.158, strike(rng, 263, .056), .82),
                      (.179, b.steam(rng, .171), .48))
    if name == "Mobile_Work":
        return action(.26, (0, b.slide(rng, .11, (193, 281)), .27),
                      (.026, rub(rng, .142, 240, 2350, 42), .51),
                      (.093, b.thud(rng, 139), .65), (.15, strike(rng, 315), .45))
    if name == "Blueprint":
        # Feed a short length of paper and stamp a single impression.
        return action(.32, (0, rub(rng, .133, 590, 2110, 29), .38),
                      (.008, b.slide(rng, .125, (260, 175)), .24), (.119, b.thud(rng, 143), .64),
                      (.137, strike(rng, 447), .42), (.204, strike(rng, 271), .38))
    raise ValueError(name)


def equipment(rng, name):
    if name in ("Suit_Lift", "Suit_Land"):
        lift = name == "Suit_Lift"
        t = b.seconds(round(.54 * b.RATE))
        speed = .5 - .5 * np.cos(np.pi * t / .54)
        if not lift:
            speed = 1 - speed
        # Two closely pitched impellers spin up together behind a short rush of air.
        phase = 2 * np.pi * np.cumsum(102 + 214 * speed) / b.RATE
        blades = (np.sin(phase) + .66 * np.sin(1.017 * phase) + .24 * np.sin(2 * phase))
        air = rub(rng, .54, 283, 2040, 13) * (1 + .16 * np.sin(4 * phase))
        turbine = b.faded((.51 * blades + air) * (.35 + speed), .035, .11)
        if lift:
            return action(.61, (0, strike(rng, 251), .84), (.021, turbine, .68),
                          (.079, b.steam(rng, .433), .81))
        return action(.64, (0, turbine, .58), (.241, b.steam(rng, .28), .76),
                      (.312, b.thud(rng, 122), .86), (.361, strike(rng, 189, .049), .68))
    if name == "Case_Open":
        return action(.4, (0, strike(rng, 297), .74), (.031, strike(rng, 406), .63),
                      (.064, b.slide(rng, .278, (217, 338)), .22), (.331, strike(rng, 161), .66))
    if name == "Case_Close":
        return action(20 / 60, (0, b.slide(rng, .229, (338, 184)), .24), (.221, b.thud(rng, 117), .56),
                      (.248, strike(rng, 348), .72), (.272, strike(rng, 269), .79), lead=.005)
    if name == "Storage_Transfer":
        return action(.22, (0, strike(rng, 211, .033), .91), (.017, rub(rng, .104, 220, 1130, 19), .35),
                      (.067, strike(rng, 314, .021), .66))
    if name == "Storage_Fluid":
        return action(.43, (0, strike(rng, 157), .61), (.021, rub(rng, .318, 172, 920, 11), .36),
                      *((.035 + i * .038 + rng.uniform(0, .018), splash(rng, rng.uniform(264, 693)), .59)
                        for i in range(8)), (.341, strike(rng, 240), .39))
    raise ValueError(name)


def controls(rng, name):
    if name in ("Door_Open", "Door_Close"):
        opening = name == "Door_Open"
        motor = b.slide(rng, .315, (147, 262) if opening else (262, 147))
        return action(.4, (0, strike(rng, 328 if opening else 213), .86), (.011, motor, .38),
                      (.019, rub(rng, .314, 289, 1210, 23), .27),
                      (.321, b.thud(rng, 182 if opening else 105), .72),
                      (.348, strike(rng, 401 if opening else 273), .61))
    if name == "Dispense":
        return action(.2, (0, strike(rng, 269), .76), (.008, b.slide(rng, .086, (133, 306)), .43),
                      (.049, b.steam(rng, .121), .8), (.123, strike(rng, 174), .85))
    if name == "Target":
        return action(.2, (0, strike(rng, 187), .79), (.009, chime(rng, 587.33, .036), .37),
                      (.067, chime(rng, 880, .043, (1, 1.006, 2.05)), .27))
    raise ValueError(name)


def build_workshop_sounds():
    roots = {"Kinetic": b.KINETIC, "Circuitry": b.CIRCUITRY, "Signals": b.SIGNALS}

    def write(mod, name, seed, voice, db, takes):
        root = roots[mod]
        sounds = f"Sounds/Infinite/{mod}"
        folder = root / "Server/Audio/SoundEvents/Infinite" / mod
        event = f"SFX_{mod}_{name}"
        files = []
        for i in range(takes):
            rng = np.random.default_rng(seed * 100 + i)
            stem = name if takes == 1 else f"{name}_{i + 1}"
            path = f"{sounds}/{stem}.ogg"
            b.write_ogg(root / "Common" / path, level(voice(rng, name), db))
            files.append(path)
        if voice is continuous:
            # Preserve the animation timing. Adjacent chain wheels can start out of phase.
            layer = {"Files": files, "Looping": True, "FadeIn": .025, "Volume": 0}
            chain = name == "Chain_Conveyor"
            if chain:
                layer["RandomSettings"] = {"MaxStartOffset": 7}
            data = {
                "AudioCategory": "AudioCat_Ambient", "Layers": [layer], "Volume": -5 if chain else -3,
                "MaxInstance": 4 if chain else 6, "Parent": "SFX_Attn_Quiet", "SpatialBlend": .4,
            }
            folder.mkdir(parents=True, exist_ok=True)
            (folder / f"{event}.json").write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")
        else:
            b.write_event(event, files, "SFX_Attn_Quiet", -4, pitch=.08, max_instance=5,
                          wobble_db=.5, history=2, folder=folder)
        print(f"  {event}: {len(files)} file(s)")

    write("Circuitry", "Research_Station", 401, continuous, -30.5, 1)
    write("Circuitry", "Augmentation_Station", 402, continuous, -30.5, 1)
    write("Circuitry", "Atomic_Forge", 403, continuous, -28.5, 1)
    write("Circuitry", "Atomic_Forge_Cooling", 404, continuous, -29.5, 1)
    write("Kinetic", "Chain_Conveyor", 405, continuous, -30, 1)

    write("Kinetic", "Elevator_Arrive", 410, transport, -25, 2)
    write("Kinetic", "Elevator_Gate", 411, transport, -27, 3)
    write("Kinetic", "Chain_Dock", 412, transport, -27, 3)
    write("Kinetic", "Rail_Switch", 413, transport, -27, 3)
    write("Kinetic", "Rail_Depart", 414, transport, -26, 2)
    write("Kinetic", "Rail_Arrive", 415, transport, -26, 2)
    write("Kinetic", "Order", 416, transport, -27.5, 3)
    write("Kinetic", "Sale", 417, transport, -26, 2)

    write("Kinetic", "Toolbox_Open", 420, workshop, -27, 2)
    write("Kinetic", "Toolbox_Close", 421, workshop, -27, 2)
    write("Kinetic", "Polish", 422, workshop, -26, 3)
    write("Kinetic", "Grip", 423, workshop, -26, 3)
    write("Kinetic", "Air_Fill", 424, workshop, -26.5, 2)
    write("Kinetic", "Clipboard", 425, workshop, -28, 3)
    write("Kinetic", "Dock", 426, workshop, -26, 3)
    write("Kinetic", "Mobile_Work", 427, workshop, -28, 4)
    write("Kinetic", "Blueprint", 428, workshop, -28.5, 5)

    write("Circuitry", "Suit_Lift", 430, equipment, -25, 2)
    write("Circuitry", "Suit_Land", 431, equipment, -26, 2)
    write("Circuitry", "Case_Open", 432, equipment, -27, 2)
    write("Circuitry", "Case_Close", 433, equipment, -27, 2)
    write("Circuitry", "Storage_Transfer", 434, equipment, -29, 3)
    write("Circuitry", "Storage_Fluid", 435, equipment, -27, 3)

    write("Signals", "Door_Open", 440, controls, -26, 3)
    write("Signals", "Door_Close", 441, controls, -26, 3)
    write("Signals", "Dispense", 442, controls, -27.5, 4)
    write("Signals", "Target", 443, controls, -27, 2)


if __name__ == "__main__":
    build_workshop_sounds()
