"""Original sounds for the crystal works, arcane devices, trains and workshop.

Regenerate just these effects with python tools/sound/foundry.py.
"""

import numpy as np

import build as b
from machinery import chime, rub
from workshop import action, level, splash, strike


def bell(rng, pitch):
    """A small cast bell. Paired modes beat slightly as the clapper rebounds."""
    t = b.seconds(round(1.42 * b.RATE))
    shell = np.zeros_like(t)
    # The lip rings the longest. The crown and the first overtones die away first.
    for ratio, weight, life in ((.5, .24, .22), (1, 1, .30), (1.198, .26, .132),
                                (1.505, .28, .146), (2.007, .62, .103),
                                (2.61, .22, .07), (3.122, .17, .052), (4.18, .09, .043)):
        phase = 2 * np.pi * ratio * pitch * t
        split = rng.uniform(.18, .35)
        pair = np.sin(phase) + split * np.sin(phase + 2 * np.pi * (1.71 + .1 * ratio) * t)
        shell += weight * pair * np.exp(-t / life)
    hit = strike(rng, .78 * pitch, .013)
    return action(1.44, (0, hit, .58), (.002, b.faded(shell, .004, .18), .64),
                  (.043, hit, .093), lead=.007)


def whistle(rng):
    """Steam starts to escape before the two pipes speak, then the pressure drops."""
    t = b.seconds(round(.51 * b.RATE))
    pressure = 1 - .083 * np.exp(-t / .031) - .103 * np.exp((t - t[-1]) / .074)
    pressure += .005 * b.wobble(len(t), rng, 12)
    pipes = np.zeros_like(t)
    for pitch, onset, weight in ((369.99, .046, .83), (554.37, .093, .68)):
        phase = 2 * np.pi * pitch * np.cumsum(pressure) / b.RATE
        pipe = np.sin(phase) + .24 * np.sin(phase * 2) + .18 * np.sin(phase * 3)
        pipes += b.faded(pipe, onset, .133) * weight
    return action(.69, (0, strike(rng, 318), .28), (.006, b.steam(rng, .26), .66),
                  (.029, rub(rng, .52, 410, 1970, 8), .41), (.051, pipes, 1),
                  (.41, b.steam(rng, .24), .56))


def rail_roll():
    """Two wheelsets strike the joint over a short bed of low, uneven rolling noise."""
    files = []
    for take in range(4):
        rng = np.random.default_rng(51400 + take)
        gap = rng.uniform(.058, .081)
        note = rng.uniform(205, 229)
        sound = action(.32, (0, rub(rng, .296, 78, 828, 27), .46),
                       (.003, b.thud(rng, 90), .59), (.008, strike(rng, note, .035), .81),
                       (.014, chime(rng, 632, .033), .13), (gap, b.thud(rng, 104), .45),
                       (gap + .009, strike(rng, note * 1.06, .038), .67))
        file = f"{b.SOUNDS}/Rail_Roll_{take + 1}.ogg"
        b.write_ogg(b.KINETIC / "Common" / file, level(sound, -28))
        files.append(file)
    b.write_event("SFX_Kinetic_Rail_Roll", files, "SFX_Attn_Quiet", -3, pitch=.04,
                  max_instance=6, wobble_db=.5, history=3, folder=b.EVENTS)


def brake(rng):
    """A valve opens and friction fades out as the wheels slow to a stop."""
    t = b.seconds(round(.31 * b.RATE))
    spin = 1 - t / t[-1]
    phase = 2 * np.pi * np.cumsum(493 + 242 * spin + 17 * b.wobble(len(t), rng, 29)) / b.RATE
    scrape = (.27 * np.sin(phase) + .11 * np.sin(1.46 * phase)) * (1 + .51 * np.sin(phase / 41))
    return action(.48, (0, strike(rng, 220), .87), (.014, b.steam(rng, .34), .99),
                  (.032, rub(rng, .33, 180, 1530, 21), .52), (.048, b.faded(scrape, .092, .13), .74),
                  (.281, b.thud(rng, 97), .62), (.303, strike(rng, 314), .29))


def couple(rng):
    """The buffers meet, compress a spring, and a locking pin drops through the link."""
    return action(.51, (0, b.thud(rng, 111), .78), (.028, b.thud(rng, 84), .86),
                  (.039, rub(rng, .186, 174, 980, 32), .37), (.147, strike(rng, 442), .64),
                  (.202, strike(rng, 262, .06), 1.09), (.209, chime(rng, 369.99, .061), .31),
                  (.253, strike(rng, 624), .26))


def workshop_door(rng, opening):
    """Nested steel leaves slide into the jamb. Rollers hit the stop in the last two ticks."""
    drive = (134, 229) if opening else (229, 134)
    return action(.4, (0, strike(rng, 431 if opening else 254), .74),
                  (.023, b.slide(rng, .309, drive, (130, 590)), .24),
                  (.041, rub(rng, .28, 327, 1720, 27), .39),
                  (.107, strike(rng, 314, .014), .27), (.186, strike(rng, 419, .012), .26),
                  (.311, b.thud(rng, 167 if opening else 108), .69),
                  (.337, strike(rng, 413 if opening else 269), .71), lead=.006)


def ground(rng, plough):
    """A share cuts loose earth or a heavy drum packs a layer of stone."""
    if plough:
        parts = [(.006, strike(rng, 288), .39), (.018, rub(rng, .232, 158, 1540, 15), .58),
                 (.026, b.slide(rng, .213, (207, 92), (86, 412)), .25)]
    else:
        parts = [(0, b.thud(rng, 94), .68), (.049, rub(rng, .224, 115, 728, 19), .47),
                 (.144, b.thud(rng, 117), .48)]
    # Small clods and gravel break away at slightly different times on every pass.
    for at in rng.uniform(.026, .22, 11):
        grit = strike(rng, rng.uniform(173, 523), rng.uniform(.007, .017))
        parts.append((at, grit, rng.uniform(.1, .36) * (1 if plough else .65)))
    return action(.31, *parts)


def sow(rng):
    """A quick flick of the wrist, with a spray of grain pattering down behind it."""
    grain = np.zeros(round(.38 * b.RATE))
    t = b.seconds(round(.028 * b.RATE))
    for at in rng.triangular(.065, .127, .338, 37):
        seed = np.sin(2 * np.pi * rng.uniform(423, 1422) * t)
        seed += b.band(rng.normal(size=len(t)), 718, 2540)
        seed = b.faded(seed * np.exp(-t / .006), .001, .01)
        b.add(grain, at, seed, rng.uniform(.14, .57))
    return action(.41, (0, rub(rng, .133, 352, 1862, 11), .45),
                  (.058, rub(rng, .213, 510, 2344, 24), .26), (.014, grain, .73))


def hose(rng):
    """Water hits the surface and a last cluster of bubbles comes up."""
    drops = [(at, splash(rng, rng.uniform(217, 650)), rng.uniform(.35, .67))
             for at in rng.triangular(.027, .11, .224, 10)]
    return action(.32, (0, rub(rng, .225, 149, 840, 9), .51),
                  (.018, rub(rng, .124, 609, 2090, 23), .34), *drops)


def page(rng):
    """Paper lifts from the stack, wrinkles as it curls, and lands flat."""
    t = b.seconds(round(.216 * b.RATE))
    flutter = np.sin(2 * np.pi * (12 * t + 58 * t ** 2))
    fibre = b.pink(len(t), rng)
    sheet = b.at_rms(b.band(fibre, 450, 1180), -3) * (1 - t / t[-1])
    sheet += b.at_rms(b.band(fibre, 1080, 2480), -3) * t / t[-1]
    sheet *= 1 + .38 * flutter + .29 * b.wobble(len(t), rng, 51)
    return action(.33, (0, rub(rng, .058, 741, 1830, 24), .34),
                  (.017, b.faded(sheet, .059, .062), .61),
                  (.196, rub(rng, .095, 125, 1220, 7), .79),
                  (.231, rub(rng, .066, 206, 1482, 15), .39))


def clockwork():
    for i, (name, pitch) in enumerate((("Tick", 1190), ("Tock", 720))):
        rng = np.random.default_rng(53700 + i)
        clip = action(.1, (0, strike(rng, pitch, .006), .33), (.013, strike(rng, pitch * .53, .012), .66))
        file = f"{b.SOUNDS}/Clock_{name}.ogg"
        b.write_ogg(b.KINETIC / "Common" / file, level(clip, -36))
        b.write_event("SFX_Kinetic_Clock_" + name, [file], "SFX_Attn_Quiet", -9,
                      pitch=0, max_instance=3, wobble_db=0, folder=b.EVENTS)


def kinetic():
    clockwork()
    def write(name, seed, sound, db=-26.5, takes=3, fixed_pitch=False):
        files = []
        for i in range(takes):
            clip = sound(np.random.default_rng(seed * 100 + i))
            file = f"{b.SOUNDS}/{name}_{i + 1}.ogg"
            b.write_ogg(b.KINETIC / "Common" / file, level(clip, db))
            files.append(file)
        event = "SFX_Kinetic_" + name
        # Leave a little more headroom for three synchronized bells.
        volume = -5 if name.startswith("Chime") else -4
        b.write_event(event, files, "SFX_Attn_Quiet", volume, pitch=0 if fixed_pitch else .07,
                      max_instance=5, wobble_db=.5, history=2, folder=b.EVENTS)
        print(f"  {event}: {takes} files")

    # D4, A4 and D5 can sound as one chord when wired to the same input.
    write("Chime_Low", 501, lambda r: bell(r, 293.66), -27, fixed_pitch=True)
    write("Chime", 502, lambda r: bell(r, 440), -27, fixed_pitch=True)
    write("Chime_High", 503, lambda r: bell(r, 587.33), -27, fixed_pitch=True)
    write("Rail_Whistle", 504, whistle, -25.5, fixed_pitch=True)
    write("Rail_Brake", 505, brake)
    rail_roll()
    write("Rail_Couple", 506, couple)
    # Hold the same duration on every opening and closing stroke.
    write("Workshop_Door_Open", 507, lambda r: workshop_door(r, True), fixed_pitch=True)
    write("Workshop_Door_Close", 508, lambda r: workshop_door(r, False), fixed_pitch=True)
    write("Mobile_Plough", 509, lambda r: ground(r, True), -28, takes=5)
    write("Mobile_Roller", 510, lambda r: ground(r, False), -28, takes=5)
    write("Sow", 511, sow, -27, takes=4)
    write("Hose_Splash", 512, hose, -29, takes=5)
    write("Page_Turn", 513, page, -29, takes=4)


LENGTH = 8


def shimmer(rng, start, end, duration):
    """Two fine threads glide together, then the higher one fades first."""
    t = b.seconds(round(duration * b.RATE))
    speed = .5 - .5 * np.cos(np.pi * t / t[-1])
    pitch = start + (end - start) * speed + 3 * b.wobble(len(t), rng, 6)
    phase = 2 * np.pi * np.cumsum(pitch) / b.RATE
    voice = np.sin(phase) + .43 * np.sin(phase * 1.005) + .26 * (1 - speed) * np.sin(phase * 2)
    return b.faded(voice, duration * .37, duration * .48)


def working(rng, name):
    """Eight seconds of work with variations in load and material."""
    t = b.seconds(LENGTH * b.RATE)
    angle = np.pi * t
    drift = b.round_sway(rng, .79, LENGTH)

    def air(lo, hi):
        return b.at_rms(b.round_noise(rng, lo, hi, 3, LENGTH), 0)

    def tone(hz):
        # Keep each partial periodic over the whole file, including phase modulation.
        phase = 2 * np.pi * (round(hz * LENGTH) / LENGTH) * t + .62 * drift
        return np.sin(phase) + .43 * np.sin(phase * 2) + .17 * np.sin(phase * 4)

    def crystal(hz, decay):
        return chime(rng, hz, decay, (1, 1.004, 2.31, 3.42))

    if name in ("Crystal_Reactor", "Crystal_Reactor_Warning"):
        # The deep note stays as the prism changes colour. The warning breaks its
        # even orbit with a pair of short descending tones on the red flashes.
        orbit = (.5 - .5 * np.cos(angle)) ** 2
        mix = tone(73.42) + .44 * air(89, 420) + .14 * air(379, 1020)
        mix += .34 * tone(110) * (1 - orbit) + .28 * tone(220) * orbit
        if name == "Crystal_Reactor":
            mix += .116 * tone(369.99) * (.5 + .5 * np.sin(2 * angle))
            for at in range(0, LENGTH, 2):
                b.round_add(mix, at + .42, crystal(587.33, .37), .31)
                b.round_add(mix, at + 1.41, crystal(440, .34), .28)
        else:
            mix += .24 * air(313, 1650) * (.5 + .5 * np.sin(4 * angle))
            for at in range(LENGTH):
                b.round_add(mix, at, shimmer(rng, 659.25, 622.25, 13 / 60), .82)
                b.round_add(mix, at + 19 / 60, shimmer(rng, 493.88, 466.16, 13 / 60), .82)
    elif name == "Cell_Reclaimer":
        # Compression at 0.5 s and lift at 1.5 s. A fine glass sound escapes the jaws.
        mix = .84 * tone(98) + .4 * air(113, 530) + .17 * air(511, 1390)
        for at in range(0, LENGTH, 2):
            b.round_add(mix, at + .062, b.slide(rng, .438, (121, 231)), .46)
            b.round_add(mix, at + .5, b.thud(rng, 126), 1.29)
            b.round_add(mix, at + .524, strike(rng, 368), .94)
            b.round_add(mix, at + .548, b.steam(rng, .48), 1.12)
            b.round_add(mix, at + .607, crystal(739.99, .16), .51)
            b.round_add(mix, at + 73 / 60, b.slide(rng, .6, (207, 127)), .34)
            b.round_add(mix, at + 90 / 60, strike(rng, 232, .049), 1.07)
            b.round_add(mix, at + 109 / 60, strike(rng, 319), .64)
    elif name == "Field_Accelerator":
        # Slip bearings close on frames 22 to 30 of each second. The pitch
        # falls as they release and the pulse leaves the controller.
        focus = 26 / 60
        sweep = (.5 + .5 * np.cos(2 * np.pi * (t - focus))) ** 5
        mix = .72 * tone(82.41) + .33 * air(109, 563)
        mix += (.12 + .39 * sweep) * air(448, 2010) + .38 * tone(164.81) * sweep
        for at in range(LENGTH):
            b.round_add(mix, at + focus - .339, shimmer(rng, 554.37, 246.94, .678), .69)
    elif name == "Quantum_Research":
        # The opposing lenses meet at frames 24 to 31 of each second.
        # Upper and lower traces alternate across one full revolution.
        focus = (.5 - .5 * np.cos(2 * angle)) ** 3
        mix = tone(123.47) + .35 * air(179, 680)
        mix += (.12 + .24 * focus) * air(620, 1570) + .24 * tone(369.99) * focus
        for at in range(LENGTH):
            b.round_add(mix, at + .035, shimmer(rng, 246.94, 369.99, .53), .31)
            b.round_add(mix, at + .119, shimmer(rng, 554.37, 369.99, .44), .27)
            b.round_add(mix, at + 27 / 60, crystal(493.88 if at % 2 else 739.99, .236), .55)
    elif name == "Rune_Loom":
        # Two engraved rings turn in opposite directions around a suspended gem.
        inner = .5 + .5 * np.sin(angle)
        pulse = (.5 - .5 * np.cos(2 * angle)) ** 2
        mix = .7 * tone(146.83) + .31 * air(130, 646) + .13 * air(659, 1760)
        mix += .31 * (tone(220) * inner + tone(293.66) * (1 - inner))
        mix += .18 * (tone(440) + .57 * tone(587.33)) * pulse
        for at in range(LENGTH):
            b.round_add(mix, at + .411, crystal(880 if at % 2 else 739.99, .24), .33)
    elif name == "Hatchery":
        # Six emitters pass behind the projector lens on each turn.
        spokes = (.5 + .5 * np.sin(6 * angle)) ** 2
        mix = .59 * tone(98) + .37 * air(126, 498) + (.11 + .13 * spokes) * air(431, 1230)
        mix += .34 * tone(196) * (.7 + .3 * spokes)
        for at in range(LENGTH):
            b.round_add(mix, at + .05, shimmer(rng, 293.66, 493.88, .86), .48)
            b.round_add(mix, at + .67, crystal(587.33, .147), .32)
    elif name == "Archive":
        # Three pairs of drawers follow the reader across the cabinet. There
        # is a slight difference in how the left and right catches return.
        mix = .66 * tone(131) + .25 * air(160, 629) + .11 * air(437, 1390)
        for start in range(0, LENGTH, 2):
            for i in range(3):
                at = start + i * 40 / 60
                b.round_add(mix, at, b.slide(rng, 12 / 60, (124, 237)), .23)
                b.round_add(mix, at + 12 / 60, strike(rng, 418 + 21 * i, .022), .63)
                b.round_add(mix, at + 24 / 60, b.slide(rng, 13 / 60, (237, 124)), .18)
                b.round_add(mix, at + 37 / 60, strike(rng, 231, .041), .87)
                b.round_add(mix, at + 38 / 60, strike(rng, 467, .019), .46)
    elif name == "Duct_Fan":
        # Six blades and a slightly uneven bearing, ten turns in eight seconds.
        hub = 2 * np.pi * t / .8
        blades = 6 * hub + .047 * np.sin(hub)
        mix = .6 * tone(90) + .53 * air(79, 438)
        mix += .23 * air(380, 1160) * (1 + .42 * np.sin(blades))
        mix *= 1 + .1 * np.sin(blades) + .04 * np.sin(hub)
    else:
        raise ValueError(name)
    return b.round_low(mix * (1 + .08 * drift), 2500)


def circuitry():
    def write(name, seed, db, start, offset):
        loop = level(working(np.random.default_rng(seed * 100), name), db)
        # Start at a matching animation pass, shifted by less than 12 ms. These
        # sample offsets minimise the step and change of slope after Vorbis decoding.
        seam = round(start * b.RATE) + offset
        file = b.circuitry_sound(name, np.roll(loop, -seam))
        b.circuitry_event(name, {
            "AudioCategory": "AudioCat_Ambient",
            "Layers": [{"Files": [file], "Looping": True, "Volume": 0, "FadeIn": .025}],
            "Volume": -3,
            "MaxInstance": 4,
            "Parent": "SFX_Attn_Quiet",
            "SpatialBlend": .4,
        })

    write("Crystal_Reactor", 520, -29.5, 6, -541)
    write("Crystal_Reactor_Warning", 521, -27.5, 4, 394)
    write("Cell_Reclaimer", 522, -30, 6, 58)
    write("Field_Accelerator", 523, -29.5, 4, 474)
    write("Quantum_Research", 524, -30, 2, -179)
    write("Rune_Loom", 525, -31, 2, -544)
    write("Hatchery", 526, -31, 2, 314)
    write("Archive", 527, -31, 6, -91)
    write("Duct_Fan", 528, -32, 1.6, 238)


def build_foundry_sounds():
    kinetic()
    circuitry()


if __name__ == "__main__":
    build_foundry_sounds()
