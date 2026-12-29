"""Makes the mods' sounds: every one synthesized here from scratch, so they are ours to share under
the art's licence. Writes Ogg Vorbis files (mono, 48 kHz) under Common/Sounds and the sound events
that play them under Server/Audio/SoundEvents.

Needs numpy, scipy and ffmpeg (with libvorbis) on the PATH. Fixed seeds: the same sounds every run.

    python tools/sound/build.py

Kinetic's turning sounds are played over and over while a block turns, a new one every so often (its
block's SoundEvery, see KineticSounds), so each lasts a little longer and fades in and out: they
run together.

Circuitry's machines each have one long sound, which the game itself plays round and round for as
long as they work: its end runs on into its start. Those built from parts have another, which is
heard once, as they unfold.
"""

from __future__ import annotations

import json
import shutil
import subprocess
import tempfile
import wave
from pathlib import Path

import numpy as np
from scipy import signal

ROOT = Path(__file__).resolve().parents[2]
KINETIC = ROOT / "mods" / "kinetic" / "src" / "main" / "resources"
SOUNDS = "Sounds/Infinite/Kinetic"
EVENTS = KINETIC / "Server" / "Audio" / "SoundEvents" / "Infinite" / "Kinetic"
CIRCUITRY = ROOT / "mods" / "circuitry" / "src" / "main" / "resources"
SIGNALS = ROOT / "mods" / "signals" / "src" / "main" / "resources"

RATE = 48_000
# The water wheel's sound lasts this long, fading in and out over FADE; KineticSounds plays the
# next one PERIOD seconds after it: its block's SoundEvery (keep the two in step).
TURN_LENGTH = 1.6
FADE = 0.2
PERIOD = TURN_LENGTH - FADE
VARIANTS = 3
# The machines' sounds are short, so they stop soon after their block does: each lasts GRAIN
# seconds, fading in and out over GRAIN_FADE, and the next starts GRAIN_EVERY after it (their
# blocks' SoundEvery), as this one fades out.
GRAIN = 0.48
GRAIN_FADE = 0.14
GRAIN_EVERY = GRAIN - GRAIN_FADE
# Each band has this many to pick from, never one of the last two again: with only a few, one
# after another, the same few would be heard over and over and sound looped.
GRAIN_VARIANTS = 6
# A machine has a sound of its own for each of four speed bands (its block's SoundBySpeed Bands),
# made for the speed each starts at (KineticSounds.BAND_RPM): pitched as KineticSounds.pitch would
# pitch one sound, and quicker and a little louder the faster. The game plays each higher up to the
# next band's, and the plays closer together with it.
BAND_RPM = (16, 32, 64, 128)
SPEEDS = tuple(2 ** (np.log2(rpm / 64) / 4) for rpm in BAND_RPM)
SPEED_DB = (-1.5, -0.5, 0.5, 1.5)
# The crank's ratchet clicks four times a turn; it turns at 32 RPM.
CRANK_EVERY = 60 / 32 / 4


# --- building blocks ---------------------------------------------------------------------------

def seconds(n: int) -> np.ndarray:
    return np.arange(n) / RATE


def band(x: np.ndarray, lo: float, hi: float, order: int = 2) -> np.ndarray:
    sos = signal.butter(order, [lo, hi], btype="band", fs=RATE, output="sos")
    return signal.sosfilt(sos, x)


def low(x: np.ndarray, hz: float, order: int = 2) -> np.ndarray:
    return signal.sosfilt(signal.butter(order, hz, btype="low", fs=RATE, output="sos"), x)


def high(x: np.ndarray, hz: float, order: int = 2) -> np.ndarray:
    return signal.sosfilt(signal.butter(order, hz, btype="high", fs=RATE, output="sos"), x)


def add(buf: np.ndarray, at: float, sound: np.ndarray, level: float = 1.0) -> None:
    i = int(at * RATE)
    if i >= len(buf):
        return
    j = min(len(buf), i + len(sound))
    buf[i:j] += level * sound[: j - i]


def wobble(n: int, rng: np.random.Generator, hz: float) -> np.ndarray:
    """Slow random movement between -1 and 1, about hz times a second."""
    raw = low(rng.standard_normal(n + RATE), hz, order=2)[RATE:]
    return raw / (np.max(np.abs(raw)) + 1e-9)


def faded(x: np.ndarray, fade_in: float, fade_out: float) -> np.ndarray:
    n = len(x)
    env = np.ones(n)
    a = int(fade_in * RATE)
    b = int(fade_out * RATE)
    if a:
        env[:a] = 0.5 - 0.5 * np.cos(np.linspace(0, np.pi, a))
    if b:
        env[n - b:] = 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, b))
    return x * env


def peak(x: np.ndarray, db: float) -> np.ndarray:
    return x * (10 ** (db / 20) / (np.max(np.abs(x)) + 1e-12))


def loudness(x: np.ndarray, rms_db: float = -20.0) -> np.ndarray:
    """Sets a turning sound's loudness, measured away from its fades, so they all sit together;
    its loudest moments are rounded off softly short of full scale."""
    middle = x[int(FADE * RATE): len(x) - int(FADE * RATE)]
    x = x * (10 ** (rms_db / 20) / (np.sqrt(np.mean(middle ** 2)) + 1e-12))
    return 0.9 * np.tanh(x / 0.9)


def pink(n: int, rng: np.random.Generator) -> np.ndarray:
    """Noise falling off 3 dB an octave, softer than white."""
    spectrum = np.fft.rfft(rng.standard_normal(n))
    f = np.fft.rfftfreq(n, 1 / RATE)
    spectrum[1:] /= np.sqrt(f[1:])
    spectrum[0] = 0
    return np.fft.irfft(spectrum, n)


def hum(n: int, rng: np.random.Generator, partials, vibrato: float = 0.0) -> np.ndarray:
    """A steady hum: sine partials (hz, level dB), each starting where it likes, swaying in pitch
    by `vibrato` (a share of it) a little over once a second."""
    t = seconds(n)
    sway = 1 + vibrato * np.sin(2 * np.pi * 1.3 * t + rng.uniform(0, 2 * np.pi))
    out = np.zeros(n)
    for hz, db in partials:
        out += 10 ** (db / 20) * np.sin(2 * np.pi * hz * np.cumsum(sway) / RATE + rng.uniform(0, 2 * np.pi))
    return out


def at_rms(x: np.ndarray, db: float) -> np.ndarray:
    """x at a loudness of `db` against a full-scale sine's... near enough: against 1."""
    return x * 10 ** (db / 20) / (np.sqrt(np.mean(x ** 2)) + 1e-12)


def grain(source: np.ndarray, rng: np.random.Generator, rms_db: float, knocks: np.ndarray | None = None, knock_db: float = 0.0) -> np.ndarray:
    """A machine's sound: GRAIN seconds from somewhere in a longer, steady `source`, set to
    `rms_db` over the whole source, faded in and out over GRAIN_FADE so that one runs into the
    next. Knocks and clicks can't be faded into each other like that (where two sounds overlapped
    there would be twice as many), so `knocks`, a long run of them made the same way, come in
    unfaded from a stretch of it just as long as from one sound's start to the next's, between
    the middles of the fades: one after another they come evenly. `knock_db` is their loudness
    against the source's."""
    n = int(GRAIN * RATE)
    edge = int(GRAIN_FADE * RATE)
    trim = slice(RATE // 4, len(source) - RATE // 4)
    gain = 10 ** (rms_db / 20) / (np.sqrt(np.mean(source[trim] ** 2)) + 1e-12)
    start = rng.integers(RATE // 4, len(source) - n - RATE // 4)
    x = source[start: start + n] * gain
    env = np.ones(n)
    # Equal power, so that two overlapping, their loudness adds up to one's; and easing in and out
    # at the ends, where meeting silence at a corner would leave the encoder a click to smear.
    ease = 0.5 - 0.5 * np.cos(np.linspace(0, np.pi, edge))
    env[:edge] = np.sin(np.pi / 2 * ease)
    env[n - edge:] = np.cos(np.pi / 2 * ease)
    x = x * env
    if knocks is not None:
        level = gain * 10 ** (knock_db / 20) * np.sqrt(np.mean(source[trim] ** 2)) / (np.sqrt(np.mean(knocks[trim] ** 2)) + 1e-12)
        a, b = edge // 2, n - edge + edge // 2
        tail = min(n, b + edge // 2)
        at = rng.integers(RATE // 4, len(knocks) - n - RATE // 4)
        part = knocks[at: at + tail - a].copy()
        # The stretch comes in quickly but not all at once: starting in the middle of a knock, it
        # would click. Where it ends, the next sound's comes in, and what's left dies away within
        # a few thousandths.
        rise = int(0.003 * RATE)
        part[:rise] *= 0.5 - 0.5 * np.cos(np.linspace(0, np.pi, rise))
        part[b - a:] *= np.exp(-np.arange(tail - b) / (0.004 * RATE))
        x[a:tail] += level * part
    return x


def taps(n: int, rng: np.random.Generator, rate: float, partials, attack: float, jitter: float = 0.25) -> np.ndarray:
    """Soft knocks, about `rate` a second, a little uneven: each a short rise and then partials
    (hz, decay seconds, level) dying away."""
    out = np.zeros(n)
    m = int(0.12 * RATE)
    t = seconds(m)
    rise = np.minimum(1, t / attack)
    at = rng.uniform(0, 1 / rate)
    while at < n / RATE:
        knock = np.zeros(m)
        for hz, decay, level in partials:
            f = hz * rng.uniform(0.96, 1.04)
            knock += level * np.exp(-t / decay) * np.sin(2 * np.pi * f * t + rng.uniform(0, 2 * np.pi))
        add(out, at, knock * rise, rng.uniform(0.55, 1.0))
        at += (1 / rate) * rng.uniform(1 - jitter, 1 + jitter)
    return out


# --- the sounds --------------------------------------------------------------------------------

def gearing(k: int, rng: np.random.Generator, whirr: tuple, rate: tuple, partials: tuple, rumble: tuple, top: float, rms_db: float,
            knock_db: float = -8, rumble_db: float = -8, box: float = 0) -> np.ndarray:
    """Gears turning at speed band k: a soft, warm whirr of teeth meshing (pink noise in `whirr`
    hz), the teeth knocking gently and unevenly in it (`rate` a second at each speed, `partials`
    as taps'), a low rumble in `rumble` hz, nothing above `top` hz, and with `box` hz the hollow
    ring of a casing round them. Pitched up with the speed."""
    m = SPEEDS[k]
    n = 3 * RATE

    def shaped(x):
        if box:
            b, a = signal.iirpeak(box * m, 3, fs=RATE)
            x = x + 1.5 * signal.lfilter(b, a, x)
        return low(x, top * m, order=4)

    mesh = band(pink(n, rng), whirr[0] * m, whirr[1] * m)
    bed = shaped(at_rms(mesh, 0) + at_rms(band(rng.standard_normal(n), *rumble), rumble_db))
    knocks = shaped(taps(n, rng, rate[k], tuple((hz * m, decay, level) for hz, decay, level in partials), attack=0.003))
    return grain(bed, rng, rms_db + SPEED_DB[k], knocks, knock_db)


def gears(k: int, rng: np.random.Generator) -> np.ndarray:
    """A cogwheel's open brass gears: a warm whirr, soft tooth knocks, a low rumble."""
    return gearing(k, rng, (160, 1100), (6, 8, 11, 15), ((520, 0.022, 1.0), (980, 0.012, 0.45), (1650, 0.006, 0.15)), (55, 160), 3000, -20,
                   knock_db=-10)


def large_gears(k: int, rng: np.random.Generator) -> np.ndarray:
    """A large cogwheel: deeper and heavier, its bigger teeth knocking slower."""
    return gearing(k, rng, (110, 750), (3.5, 4.5, 6, 8.5), ((330, 0.03, 1.0), (640, 0.016, 0.45), (1100, 0.008, 0.15)), (40, 120), 2200, -20,
                   knock_db=-9, rumble_db=-5)


def gearbox(k: int, rng: np.random.Generator) -> np.ndarray:
    """A gearbox: gears closed up in a case, muffled, with its hollow ring."""
    return gearing(k, rng, (130, 900), (7, 9.5, 13, 17), ((420, 0.02, 1.0), (800, 0.011, 0.4)), (50, 150), 1500, -20, knock_db=-12, rumble_db=-6, box=280)


def motor(k: int, rng: np.random.Generator) -> np.ndarray:
    """The creative motor: a smooth, round electric hum over the soft rush of air round it; no
    whine or buzz. Higher the faster it turns."""
    m = SPEEDS[k]
    n = 3 * RATE
    f0 = 100 * m
    tone = hum(n, rng, ((f0, 0), (2 * f0, -7), (3 * f0, -15), (4 * f0, -22), (5 * f0, -20)))
    air = band(pink(n, rng), 120 * m, 1400 * m)
    out = at_rms(tone, 0) + at_rms(air, 0)
    return grain(low(out, 2500 * m, order=4), rng, -20 + SPEED_DB[k])


def dynamo(k: int, rng: np.random.Generator) -> np.ndarray:
    """A dynamo: a deeper hum than the motor's, a soft high whine that sways a little, and a quiet
    crackle of sparks at its brushes, over a rush of air."""
    m = SPEEDS[k]
    n = 3 * RATE
    f0 = 96 * m
    tone = high(hum(n, rng, tuple((j * f0, -28 * np.log10(j)) for j in range(1, 9))), 60)
    whine = hum(n, rng, ((2200 * m, 0),), vibrato=0.003)
    air = band(pink(n, rng), 100 * m, 1200 * m)
    bed = low(at_rms(tone, 0) + at_rms(whine, -19) + at_rms(air, -4), 5000, order=4)
    sparks = np.zeros(n)
    at = 0.0
    while at < n / RATE:
        at += rng.exponential(1 / (20 * m))
        q = int(0.004 * RATE)
        add(sparks, at, band(rng.standard_normal(q), 2000, 5000) * np.exp(-seconds(q) / 0.001), rng.uniform(0.2, 1.0))
    return grain(bed, rng, -20 + SPEED_DB[k], low(sparks, 6000, order=4), -15)


def millstone(k: int, rng: np.random.Generator) -> np.ndarray:
    """A millstone at work: stone rubbing heavily on stone, swelling a little and dying away as it
    turns, with grain crunching softly between, over a low rumble."""
    m = SPEEDS[k]
    n = 3 * RATE
    rub = band(pink(n, rng), 140 * m, 800 * m) * (0.75 + 0.25 * wobble(n, rng, 5 * m))
    rumble = band(rng.standard_normal(n), 45, 130)
    bed = low(at_rms(rub, 0) + at_rms(rumble, -5), 2200 * m, order=4)
    crunch = taps(n, rng, (22, 30, 40, 54)[k], ((300 * m, 0.012, 1.0), (620 * m, 0.007, 0.6), (1250 * m, 0.003, 0.25)), attack=0.003, jitter=0.7)
    return grain(bed, rng, -20 + SPEED_DB[k], low(crunch, 2200 * m, order=4), -8)


def sawing(k: int, rng: np.random.Generator) -> np.ndarray:
    """Soft grain tearing in short pulses over a spinning steel disc."""
    n, m = 3 * RATE, SPEEDS[k]
    teeth = (19, 28, 41, 57)[k]
    bite = band(pink(n, rng), 360 * m, 1950 * m) * (.76 + .24 * np.sin(2 * np.pi * teeth * seconds(n)))
    body = band(rng.standard_normal(n), 80 * m, 250 * m)
    bed = at_rms(body, -3) + at_rms(bite, 0) * (.8 + .2 * wobble(n, rng, 8))
    cuts = taps(n, rng, teeth, ((360 * m, .022, 1), (940 * m, .009, .38)), jitter=.17, attack=.002)
    return grain(low(bed, 2400, order=4), rng, -20 + SPEED_DB[k], low(cuts, 2100, order=4), -8)


def harvesting(k: int, rng: np.random.Generator) -> np.ndarray:
    """The reel brushes the crop, then the comb taps the drive."""
    return gearing(k, rng, (130, 1040), (3, 5, 8, 12), ((248, .03, 1.), (610, .014, .36)),
                   (62, 150), 1850, -20, knock_db=-7, rumble_db=-9, box=410)


def field_sounds() -> None:
    make_by_speed("Saw", sawing, "SFX_Attn_Quiet", -3, seed=29, pitch=.2, wobble_db=.5)
    make_by_speed("Harvester", harvesting, "SFX_Attn_Quiet", -4, seed=30, pitch=.2, wobble_db=.5)


def button_sounds() -> None:
    """A short spring click followed by the key hitting the lower or upper stop."""
    t = seconds(int(.14 * RATE))
    for name, pitch, gap in (("Press", 325, .036), ("Release", 470, .054)):
        files = []
        for i in range(2):
            rng = np.random.default_rng(6200 + pitch + i)
            hz = pitch * rng.uniform(.985, 1.015)
            strike = low(rng.standard_normal(len(t)), 2100) * np.exp(-t / .009)
            strike += sum(v * np.sin(2 * np.pi * hz * n * t) * np.exp(-t / decay)
                          for n, v, decay in ((1, .86, .019), (1.52, .5, .012), (3.18, .23, .008)))
            tick = band(rng.standard_normal(len(t)), 750, 2050) * np.exp(-t / .006)
            sound = .57 * once(.31, [(.005, tick, .8), (gap, strike, 1), (gap + .015, strike, .16)])
            file = f"Sounds/Infinite/Signals/{name}_{i + 1}.ogg"
            write_ogg(SIGNALS / "Common" / file, sound)
            files.append(file)
        write_event(f"SFX_Signals_{name}", files, "SFX_Attn_Quiet", -2, pitch=.15, max_instance=4,
                    folder=SIGNALS / "Server/Audio/SoundEvents/Infinite/Signals")


def crushing(k: int, rng: np.random.Generator) -> np.ndarray:
    """Crushing wheels at work: two heavy stone drums rolling hard against each other, a deep
    grinding rumble; and between them ore cracking, a few bits at a time, and grit crunching. All
    of it faster, and a little higher, the faster they turn."""
    m = SPEEDS[k]
    n = 3 * RATE
    rumble = band(rng.standard_normal(n), 38, 120) * (0.8 + 0.2 * wobble(n, rng, 2 * m))
    grind = band(pink(n, rng), 120 * m, 700 * m) * (0.7 + 0.3 * wobble(n, rng, 7 * m))
    bed = low(at_rms(rumble, 0) + at_rms(grind, -1), 1800 * m, order=4)
    cracks = np.zeros(n)
    q = int(0.12 * RATE)
    t = seconds(q)
    at = rng.uniform(0, 0.1)
    while at < n / RATE:
        # A piece of ore gives way: a short, dull crack, with a little grit in it.
        hz = rng.uniform(150, 340) * m
        crack = sum(
            level * np.exp(-t / decay) * np.sin(2 * np.pi * hz * times * rng.uniform(0.95, 1.05) * t + rng.uniform(0, 2 * np.pi))
            for times, decay, level in ((1, 0.018, 1.0), (2.1, 0.01, 0.5), (3.7, 0.005, 0.2))
        )
        crack += 0.8 * low(rng.standard_normal(q), 900 * m) * np.exp(-t / 0.01)
        add(cracks, at, crack * np.minimum(1, t / 0.003), rng.uniform(0.35, 1.0))
        at += rng.exponential(1 / (5, 7, 10, 14)[k])
    crunch = taps(n, rng, (18, 24, 32, 44)[k], ((260 * m, 0.012, 1.0), (540 * m, 0.007, 0.6), (1100 * m, 0.003, 0.25)), attack=0.003, jitter=0.7)
    knocks = low(at_rms(cracks, 0) + at_rms(crunch, -4), 2000 * m, order=4)
    return grain(bed, rng, -20 + SPEED_DB[k], knocks, -5)


def fan(k: int, rng: np.random.Generator) -> np.ndarray:
    """A fan: a soft, dark rush of air that flutters as its blades go by (its propeller turns five
    times as fast as its shaft, and has four blades), over a low rumble. Pitched up with the
    speed."""
    m = SPEEDS[k]
    n = 3 * RATE
    passing = BAND_RPM[k] * 5 * 4 / 60
    flutter = 1 + 0.3 * np.sin(2 * np.pi * passing * seconds(n) + rng.uniform(0, 2 * np.pi))
    rush = band(pink(n, rng), 90 * m, 1100 * m) * flutter
    rumble = band(rng.standard_normal(n), 40, 120)
    bed = low(at_rms(rush, 0) + at_rms(rumble, -9), 1800 * m, order=4)
    return grain(bed, rng, -20 + SPEED_DB[k])


def mixer(rng: np.random.Generator) -> np.ndarray:
    """A mixer at work: its whisk churning what's in the basin, a soft, gritty swish as each of its
    four blades goes by (it turns twice as fast as its shaft, at 64 RPM), with bits crunching
    softly in it, over a low rumble. It sounds the same at any speed, as long as it mixes."""
    n = 3 * RATE
    passing = 64 * 2 * 4 / 60
    swish = 1 + 0.35 * np.sin(2 * np.pi * passing * seconds(n) + rng.uniform(0, 2 * np.pi))
    churn = band(pink(n, rng), 120, 900) * swish * (0.85 + 0.15 * wobble(n, rng, 3))
    rumble = band(rng.standard_normal(n), 40, 120)
    bed = low(at_rms(churn, 0) + at_rms(rumble, -6), 1800, order=4)
    crunch = taps(n, rng, 26, ((380, 0.01, 1.0), (760, 0.006, 0.5), (1400, 0.003, 0.2)), attack=0.003, jitter=0.7)
    return grain(bed, rng, -20, low(crunch, 2000, order=4), -10)


def water_wheel(rng: np.random.Generator) -> np.ndarray:
    """Water turning a wheel: a running stream, a slap of water as each paddle dips with drops
    after it, and a creak of the axle once a turn."""
    length = TURN_LENGTH
    n = int(length * RATE)
    stream = low(rng.standard_normal(n), 1800, order=2)
    stream = band(stream, 150, 2500) * (0.7 + 0.3 * wobble(n, rng, 3))
    splashes = np.zeros(n)
    at = rng.uniform(0.05, 0.2)
    while at < length:
        m = int(0.25 * RATE)
        slap = band(rng.standard_normal(m), 300, 1800) * np.exp(-seconds(m) / 0.12)
        slap[: int(0.005 * RATE)] *= np.linspace(0, 1, int(0.005 * RATE))
        add(splashes, at, slap, rng.uniform(0.6, 1.0))
        for _ in range(rng.integers(2, 6)):
            d = int(rng.uniform(0.015, 0.04) * RATE)
            td = seconds(d)
            f = rng.uniform(1200, 1800) * (1 + td / td[-1])
            drop = np.sin(2 * np.pi * np.cumsum(f) / RATE) * np.exp(-td / 0.012)
            add(splashes, at + rng.uniform(0.02, 0.2), drop, rng.uniform(0.1, 0.25))
        at += rng.uniform(0.45, 0.6)
    # The creak: the axle sticking and slipping, faster and faster, ringing the wheel's frame.
    slips = np.zeros(n)
    start = rng.uniform(0.3, 1.0)
    k = 0.0
    while k < 0.25:
        i = int((start + k) * RATE)
        if i < n:
            slips[i] = rng.uniform(0.5, 1.0)
        k += 1 / (60 + 50 * k / 0.25)
    creak = np.zeros(n)
    for hz, q in ((380, 6), (760, 8), (1150, 10)):
        b, a = signal.iirpeak(hz, q, fs=RATE)
        creak += signal.lfilter(b, a, slips)
    out = peak(stream, -12) + peak(splashes, -6) + peak(creak, -16)
    return faded(loudness(out), FADE, FADE)


def crank(rng: np.random.Generator) -> np.ndarray:
    """The hand crank's ratchet: the faint tick of its pawl lifting, then a soft, low knock as it
    drops onto the next tooth."""
    n = int(0.25 * RATE)
    t = seconds(n)

    def knock(partials):
        x = np.zeros(n)
        for hz, decay, level in partials:
            f = hz * rng.uniform(0.96, 1.04)
            x += level * np.exp(-t / decay) * np.sin(2 * np.pi * f * t + rng.uniform(0, 2 * np.pi))
        return x * np.minimum(1, t / 0.0015)

    out = np.zeros(n)
    add(out, 0.002, knock(((1050, 0.004, 1.0), (1900, 0.002, 0.3))), 0.3)
    add(out, rng.uniform(0.018, 0.026), knock(((240, 0.03, 1.0), (620, 0.016, 0.7), (1400, 0.005, 0.25))), 1.0)
    return faded(peak(low(out, 3000), -3), 0.0, 0.03)


def press(rng: np.random.Generator) -> np.ndarray:
    """A press's die coming down: a heavy, dull thump, with a little of its steel dying away in it."""
    n = int(0.6 * RATE)
    t = seconds(n)
    hz = 64 * rng.uniform(0.97, 1.03)
    x = np.exp(-t / 0.1) * np.sin(2 * np.pi * np.cumsum(hz * (1 + 0.7 * np.exp(-t / 0.02))) / RATE)
    for times, decay, level in ((2.3, 0.09, 0.75), (3.7, 0.08, 0.7), (5.9, 0.07, 0.6), (8.7, 0.055, 0.4), (12.9, 0.03, 0.2)):
        x += level * np.exp(-t / decay) * np.sin(2 * np.pi * hz * times * rng.uniform(0.97, 1.03) * t + rng.uniform(0, 2 * np.pi))
    x += 0.9 * low(rng.standard_normal(n), 1000) * np.exp(-t / 0.02)
    return faded(peak(low(x * np.minimum(1, t / 0.003), 1800, order=4), -2), 0, 0.2)


def windmill_start(rng: np.random.Generator) -> np.ndarray:
    """A windmill starting: the axle of the sail on its axis sliding out to the bearing and locking
    home, then its sails locking on one after another, out from the middle, softer and softer."""
    locks = taps(int(0.6 * RATE), rng, 13, ((420, 0.014, 1.0), (980, 0.006, 0.4), (1900, 0.002, 0.1)), 0.002)
    locks *= np.linspace(1, 0.4, len(locks))
    return once(1.4, (
        (0.0, slide(rng, 0.5, (80, 125), air=(160, 700)), 0.3),
        (0.47, thud(rng, 70), 1.0),
        (0.55, locks, 0.45),
    ))


def windmill_stop(rng: np.random.Generator) -> np.ndarray:
    """A windmill stopping: its hub's knock as it lets go, and its sails settling where they were built."""
    settle = taps(int(0.3 * RATE), rng, 16, ((380, 0.012, 1.0), (900, 0.005, 0.35)), 0.002)
    settle *= np.linspace(1, 0.3, len(settle))
    return once(0.8, (
        (0.0, thud(rng, 60), 1.0),
        (0.06, settle, 0.35),
    ))


# --- sounds that go round and round --------------------------------------------------------------

# Each of Circuitry's machines' sounds lasts this long, in seconds, and then comes round again; but
# the large generator's lasts twelve strokes of its pistons.
ROUND = 9.0
STROKE = 0.8
LARGE_ROUND = 12 * STROKE


def round_noise(rng: np.random.Generator, lo: float, hi: float, order: int = 2, length: float = ROUND) -> np.ndarray:
    """Pink noise between lo and hi hz whose end runs on into its start."""
    n = int(length * RATE)
    f = np.fft.rfftfreq(n, 1 / RATE)
    spectrum = rng.standard_normal(len(f)) + 1j * rng.standard_normal(len(f))
    spectrum[0] = 0
    f[0] = 1
    return np.fft.irfft(spectrum / np.sqrt(f) / np.sqrt(1 + (lo / f) ** (2 * order)) / np.sqrt(1 + (f / hi) ** (2 * order)), n)


def round_low(x: np.ndarray, hz: float, order: int = 4) -> np.ndarray:
    """x without what's above hz, its end still running on into its start."""
    f = np.fft.rfftfreq(len(x), 1 / RATE)
    return np.fft.irfft(np.fft.rfft(x) / np.sqrt(1 + (f / hz) ** (2 * order)), len(x))


def round_sway(rng: np.random.Generator, hz: float, length: float = ROUND) -> np.ndarray:
    """Slow random movement between -1 and 1, about hz times a second, that runs on from its end."""
    n = int(length * RATE)
    f = np.fft.rfftfreq(n, 1 / RATE)
    spectrum = (rng.standard_normal(len(f)) + 1j * rng.standard_normal(len(f))) / np.sqrt(1 + (f / hz) ** 8)
    spectrum[0] = 0
    x = np.fft.irfft(spectrum, n)
    return x / np.max(np.abs(x))


def round_hum(rng: np.random.Generator, partials, length: float = ROUND) -> np.ndarray:
    """A steady hum of sine partials (hz, level dB), each brought to the nearest pitch that fits the
    sound's length a whole number of times."""
    t = seconds(int(length * RATE))
    out = np.zeros(len(t))
    for hz, db in partials:
        out += 10 ** (db / 20) * np.sin(2 * np.pi * round(hz * length) / length * t + rng.uniform(0, 2 * np.pi))
    return out


def round_add(buf: np.ndarray, at: float, sound: np.ndarray, level: float) -> None:
    """Adds a sound; what goes past the end comes in at the start."""
    i = (int(at * RATE) + np.arange(len(sound))) % len(buf)
    buf[i] += level * sound


def fire(rng: np.random.Generator) -> np.ndarray:
    """A fuel generator: a low, soft roar of fire that rises and falls, with embers crackling
    quietly in it, over the slow thrum of its drum."""
    n = int(ROUND * RATE)
    roar = round_noise(rng, 45, 260) * (0.8 + 0.2 * round_sway(rng, 1.5))
    breath = round_noise(rng, 180, 800) * (0.7 + 0.3 * round_sway(rng, 4))
    thrum = round_hum(rng, ((50, 0), (100, -5), (150, -13))) * (0.85 + 0.15 * np.sin(2 * np.pi * seconds(n) * round(ROUND / 1.6) / ROUND))
    embers = np.zeros(n)
    at = 0.0
    m = int(0.06 * RATE)
    t = seconds(m)
    while at < ROUND:
        # A few at once, then a pause.
        for _ in range(rng.integers(1, 4)):
            pop = sum(rng.uniform(0.3, 1) * np.exp(-t / rng.uniform(0.003, 0.009)) * np.sin(2 * np.pi * rng.uniform(260, 900) * t) for _ in range(3))
            round_add(embers, at + rng.uniform(0, 0.12), pop * np.minimum(1, t / 0.002), rng.uniform(0.25, 1.0) ** 2)
        at += rng.exponential(0.32)
    out = at_rms(roar, 0) + at_rms(breath, -9) + at_rms(thrum, -8) + at_rms(round_low(embers, 1600), -12)
    return at_rms(round_low(out, 1800), -20)


def digester(rng: np.random.Generator) -> np.ndarray:
    """The stirrer passes once per second. Clusters of bubbles rise through the slurry."""
    t = seconds(int(ROUND * RATE))
    motor = round_hum(rng, ((57, 0), (114, -6), (171, -10), (342, -22)))
    wash = round_noise(rng, 110, 490) * (0.65 + 0.28 * np.cos(2 * np.pi * t) + 0.07 * round_sway(rng, 3))
    bubbles = np.zeros_like(t)
    s = seconds(int(0.11 * RATE))
    for at in np.arange(0, ROUND, 0.5):
        for _ in range(rng.integers(2, 5)):
            pitch = rng.uniform(160, 440) * (s + 2.2 * s ** 2)
            pop = np.sin(2 * np.pi * pitch) * np.minimum(s / 0.003, 1) * np.exp(-s / 0.017)
            round_add(bubbles, at + rng.uniform(0, 0.32), pop, rng.uniform(0.45, 1))
    mix = at_rms(motor, -4) + at_rms(wash, 0) + at_rms(bubbles, -9)
    return at_rms(round_low(mix, 1400), -21)


def exchanger(rng: np.random.Generator) -> np.ndarray:
    """Two alternating piston seats against the low roar of a hot pressure vessel."""
    rumble = round_noise(rng, 53, 218) * (0.84 + 0.16 * round_sway(rng, 1.3))
    valve = round_noise(rng, 330, 1220)
    pistons = np.zeros_like(valve)
    s = seconds(int(0.32 * RATE))
    for k in range(int(2 * ROUND)):
        pitch = 83 if k % 2 else 103
        ring = np.sin(2 * np.pi * pitch * (s + 0.014 * (1 - np.exp(-s / 0.022))))
        impact = ring * np.exp(-s / 0.052) * np.minimum(s / 0.005, 1)
        puff = band(pink(len(s), rng), 190, 800) * np.minimum(s / 0.04, 1) * np.exp(-s / 0.074)
        round_add(pistons, k / 2, at_rms(impact, 0) + at_rms(puff, -6), rng.uniform(0.8, 1))
    mix = at_rms(rumble, 0) + at_rms(valve, -13) + at_rms(pistons, -4)
    return at_rms(round_low(mix, 1650), -20)


def tower_sounds():
    make_round("Bio_Generator", digester, -2, seed=77)
    make_round("Lava_Generator", exchanger, -2, seed=78)


def oven(rng: np.random.Generator) -> np.ndarray:
    """A powered furnace: the soft, low hum of its coils, with the air over them shimmering."""
    hum_ = round_hum(rng, ((60, 0), (120, -3), (180, -12), (240, -14), (360, -22)))
    air = round_noise(rng, 160, 900) * (0.85 + 0.15 * round_sway(rng, 2))
    out = at_rms(hum_, 0) * (0.93 + 0.07 * round_sway(rng, 0.7)) + at_rms(air, -8)
    return at_rms(round_low(out, 1500), -21)


def crusher(rng: np.random.Generator) -> np.ndarray:
    """A pulverizer: ore cracking softly, a few bits at a time, between its rollers, over their low
    rumble and the hum of what turns them."""
    n = int(ROUND * RATE)
    rumble = round_noise(rng, 45, 150) * (0.85 + 0.15 * round_sway(rng, 3))
    rub = round_noise(rng, 140, 600) * (0.7 + 0.3 * round_sway(rng, 5))
    hum_ = round_hum(rng, ((55, 0), (110, -4), (165, -11), (220, -16)))
    cracks = np.zeros(n)
    m = int(0.12 * RATE)
    t = seconds(m)
    at = 0.0
    while at < ROUND:
        # A piece of it is drawn in, and goes all at once or bit by bit.
        hz = rng.uniform(170, 380)
        for _ in range(rng.integers(2, 6)):
            crack = sum(
                level * np.exp(-t / decay) * np.sin(2 * np.pi * hz * times * rng.uniform(0.95, 1.05) * t + rng.uniform(0, 2 * np.pi))
                for times, decay, level in ((1, 0.02, 1.0), (2.1, 0.011, 0.5), (3.7, 0.006, 0.2))
            )
            crack += 0.8 * low(rng.standard_normal(m), 800) * np.exp(-t / 0.012)
            round_add(cracks, at + rng.uniform(0, 0.16), crack * np.minimum(1, t / 0.004), rng.uniform(0.35, 1.0))
        at += rng.uniform(0.12, 0.32)
    out = at_rms(rumble, 0) + at_rms(rub, -6) + at_rms(hum_, -5) + at_rms(round_low(cracks, 1300), -5)
    return at_rms(round_low(out, 1600), -20)


def engine(rng: np.random.Generator) -> np.ndarray:
    """A large generator: the deep, even chug of its pistons, three to a stroke, each with a soft
    puff of what it's burnt, over a low rumble and the rush of air through its fans."""
    n = int(LARGE_ROUND * RATE)
    every = STROKE / 3
    m = int(0.3 * RATE)
    t = seconds(m)
    chug, puffs = np.zeros(n), np.zeros(n)
    for k in range(round(LARGE_ROUND / every)):
        at = k * every + rng.uniform(-0.005, 0.005)
        loud = (1.0, 0.7, 0.82)[k % 3] * rng.uniform(0.92, 1.0)
        # It drops in pitch as it dies away, as a heavy thump does.
        hz = rng.uniform(0.97, 1.03) * (66 + 50 * np.exp(-t / 0.03))
        thump = np.sin(2 * np.pi * np.cumsum(hz) / RATE) * np.exp(-t / 0.07)
        thump += 0.4 * np.sin(2 * np.pi * np.cumsum(2.4 * hz) / RATE) * np.exp(-t / 0.045)
        thump += 0.15 * np.sin(2 * np.pi * np.cumsum(4.1 * hz) / RATE) * np.exp(-t / 0.025)
        round_add(chug, at % LARGE_ROUND, thump * np.minimum(1, t / 0.006) ** 2 * faded(np.ones(m), 0, 0.08), loud)
        puff = band(pink(m, rng), 150, 650) * np.minimum(1, t / 0.03) * np.exp(-t / 0.07)
        round_add(puffs, (at + 0.03) % LARGE_ROUND, puff * faded(np.ones(m), 0, 0.08), loud)
    rumble = round_noise(rng, 50, 170, length=LARGE_ROUND) * (0.85 + 0.15 * round_sway(rng, 1.5, LARGE_ROUND))
    air = round_noise(rng, 200, 900, length=LARGE_ROUND) * (0.9 + 0.1 * round_sway(rng, 2, LARGE_ROUND))
    thrum = round_hum(rng, ((60, 0), (120, -4), (180, -10)), LARGE_ROUND)
    out = at_rms(chug, 0) + at_rms(puffs, -4) + at_rms(rumble, -6) + at_rms(air, -13) + at_rms(thrum, -9)
    return at_rms(round_low(out, 1700), -20)


# --- sounds of machines unfolding ----------------------------------------------------------------


def thud(rng: np.random.Generator, hz: float) -> np.ndarray:
    """Something heavy locking home: a deep knock, with a little of the steel it's made of in it."""
    n = int(0.5 * RATE)
    t = seconds(n)
    x = np.exp(-t / 0.085) * np.sin(2 * np.pi * np.cumsum(hz * (1 + 0.5 * np.exp(-t / 0.02))) / RATE)
    for times, decay, level in ((2.7, 0.07, 0.9), (4.3, 0.05, 0.75), (6.9, 0.025, 0.4)):
        x += level * np.exp(-t / decay) * np.sin(2 * np.pi * hz * times * rng.uniform(0.97, 1.03) * t + rng.uniform(0, 2 * np.pi))
    x += 0.9 * low(rng.standard_normal(n), 1100) * np.exp(-t / 0.016)
    return faded(x * np.minimum(1, t / 0.003), 0, 0.1)


def slide(rng: np.random.Generator, length: float, hz: tuple[float, float], air: tuple[float, float] = (140, 900)) -> np.ndarray:
    """Steel sliding on steel, driven by a motor: a soft rush, over a hum that goes from one pitch
    to the other."""
    n = int(length * RATE)
    f = np.linspace(*hz, n)
    hum_ = sum(level * np.sin(2 * np.pi * k * np.cumsum(f) / RATE + rng.uniform(0, 2 * np.pi)) for k, level in ((1, 1.0), (2, 0.45), (3, 0.2), (4, 0.08)))
    rush = band(pink(n, rng), *air) * (0.8 + 0.2 * wobble(n, rng, 14))
    return faded(at_rms(hum_, 0) + at_rms(rush, -1), min(0.08, length / 3), min(0.1, length / 3))


def steam(rng: np.random.Generator, length: float) -> np.ndarray:
    """A breath of steam let out: all at once, then dying away."""
    n = int(length * RATE)
    t = seconds(n)
    x = low(band(pink(n, rng), 260, 1900), 2200)
    return faded(x / np.std(x) * (1 - np.exp(-t / 0.02)) * np.exp(-t / (length / 3.5)), 0, length / 3)


def once(length: float, parts) -> np.ndarray:
    """A sound of several: (when it starts, what it is, how loud)."""
    out = np.zeros(int(length * RATE))
    for at, sound, level in parts:
        add(out, at, sound, level)
    out = low(out, 2400, order=4)
    # A loud moment's as loud as it may be, give or take the very loudest, which are rounded off.
    out *= 0.6 / np.quantile(np.abs(out), 0.998)
    return faded(0.85 * np.tanh(out / 0.85), 0.004, 0.2)


def unfolding(rng: np.random.Generator) -> np.ndarray:
    """A powered furnace unfolding: its coil goes down into it and locks; then its oven rises, with
    a breath of steam, and its window and fins spring out (furnace_unfolds, in the art's build)."""
    return once(1.7, (
        (0.04, slide(rng, 0.34, (110, 74)), 0.12),
        (0.33, thud(rng, 84), 0.9),
        (0.36, steam(rng, 0.7), 0.11),
        (0.36, slide(rng, 0.58, (72, 112)), 0.13),
        (0.89, thud(rng, 94), 1.0),
        (1.00, thud(rng, 138), 0.3),
        (1.11, thud(rng, 118), 0.4),
        (1.11, steam(rng, 0.5), 0.07),
    ))


def large_unfolding(rng: np.random.Generator) -> np.ndarray:
    """A large generator unfolding: its body slides out, its cylinders rise, its pistons spring up
    one after another, and its chimney locks (large_unfolds, in the art's build)."""
    pistons = [(104 + 7 * row + side + 12) / 60 for row in range(3) for side in (0, 3)]
    return once(3.5, (
        (0.0, steam(rng, 1.0), 0.16),
        (0.0, thud(rng, 64), 0.6),
        (0.12, slide(rng, 0.72, (54, 78), (90, 600)), 0.16),
        (0.60, thud(rng, 70), 0.6),
        (0.83, thud(rng, 66), 0.8),
        (0.80, slide(rng, 0.52, (58, 88), (90, 600)), 0.18),
        (1.30, thud(rng, 60), 1.2),
        (1.28, slide(rng, 0.6, (74, 116)), 0.12),
        *((at, thud(rng, 94 + 6 * k), 0.35) for k, at in enumerate((1.63, 1.75, 1.87))),
        *((at, thud(rng, 112 + 6 * k), 0.32) for k, at in enumerate(pistons)),
        *((at, steam(rng, 0.3), 0.06) for at in pistons),
        (2.46, thud(rng, 78), 0.9),
        (2.50, steam(rng, 0.9), 0.14),
    ))


# --- writing -----------------------------------------------------------------------------------

def write_ogg(path: Path, samples: np.ndarray) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    pcm = (np.clip(samples, -1, 1) * 32767).astype("<i2")
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "sound.wav"
        with wave.open(str(wav), "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(RATE)
            w.writeframes(pcm.tobytes())
        subprocess.run(
            ["ffmpeg", "-loglevel", "error", "-y", "-i", str(wav), "-c:a", "libvorbis", "-q:a", "5",
             "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact", str(path)],
            check=True,
        )


def write_event(name: str, files: list[str], parent: str, volume: float, pitch: float = 0.5, max_instance: int = 8, wobble_db: float = 1,
                history: int = 1, folder: Path = EVENTS) -> None:
    event = {
        "Layers": [
            {
                "Files": files,
                "Volume": 0,
                "RoundRobinHistorySize": min(history, len(files) - 1),
                "RandomSettings": {"MinPitch": -pitch, "MaxPitch": pitch, "MinVolume": -wobble_db, "MaxVolume": 0},
            }
        ],
        "Volume": volume,
        "MaxInstance": max_instance,
        "Parent": parent,
    }
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{name}.json").write_text(json.dumps(event, indent=2) + "\n", encoding="utf-8", newline="\n")


def make(name: str, sound, variants: int, parent: str, volume: float, seed: int, pitch: float = 0.5, max_instance: int = 8, wobble_db: float = 1) -> None:
    files = []
    for v in range(variants):
        rng = np.random.default_rng(seed * 100 + v)
        file = f"{SOUNDS}/{name}_{v + 1}.ogg"
        write_ogg(KINETIC / "Common" / file, sound(rng))
        files.append(file)
    write_event(f"SFX_Kinetic_{name}", files, parent, volume, pitch, max_instance, wobble_db)
    print(f"  SFX_Kinetic_{name}: {variants} file(s)")


def make_by_speed(name: str, sound, parent: str, volume: float, seed: int, pitch: float = 0.0, wobble_db: float = 0) -> None:
    """A machine's sounds, one for each speed band: SFX_Kinetic_<name>_1 to _4."""
    for k in range(len(SPEEDS)):
        files = []
        for v in range(GRAIN_VARIANTS):
            rng = np.random.default_rng(seed * 1000 + k * 100 + v)
            file = f"{SOUNDS}/{name}_{k + 1}_{v + 1}.ogg"
            write_ogg(KINETIC / "Common" / file, sound(k, rng))
            files.append(file)
        write_event(f"SFX_Kinetic_{name}_{k + 1}", files, parent, volume, pitch, 6, wobble_db, history=2)
    print(f"  SFX_Kinetic_{name}_1 to _{len(SPEEDS)}: {GRAIN_VARIANTS} file(s) each")


def circuitry_sound(name: str, samples: np.ndarray) -> str:
    """Writes one of Circuitry's sounds, and returns what its event calls its file."""
    file = f"Sounds/Infinite/Circuitry/{name}.ogg"
    write_ogg(CIRCUITRY / "Common" / file, samples)
    return file


def circuitry_event(name: str, event: dict) -> None:
    path = CIRCUITRY / "Server" / "Audio" / "SoundEvents" / "Infinite" / "Circuitry" / f"SFX_Circuitry_{name}.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(event, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"  SFX_Circuitry_{name}")


def make_round(name: str, sound, volume: float, seed: int, length: float = ROUND, **more) -> None:
    """A Circuitry machine's sound, which goes round and round: SFX_Circuitry_<name>."""
    file = circuitry_sound(name, sound(np.random.default_rng(seed * 100)))
    circuitry_event(name, {
        "AudioCategory": "AudioCat_Ambient",
        # Machines side by side start at different places in it, so they don't beat together.
        "Layers": [{"Files": [file], "Looping": True, "Volume": 0, "RandomSettings": {"MinPitch": -0.2, "MaxPitch": 0.2, "MaxStartOffset": round(length - 1, 1)}}],
        "Volume": volume,
        "MaxInstance": 6,
        "Parent": "SFX_Attn_Quiet",
        "SpatialBlend": 0.4,
        **more,
    })


def clutch(k: int, rng: np.random.Generator) -> np.ndarray:
    """Two plates locked together, little more than a low whirr in the bearings."""
    return gearing(k, rng, (105, 720), (2, 3, 5, 8), ((335, .025, 1), (625, .011, .3)), (50, 165),
                   1400, -21, knock_db=-16, rumble_db=-6)


def gearshift(k: int, rng: np.random.Generator) -> np.ndarray:
    """The two pairs of small gears. A shorter, brighter knock than the gearbox."""
    return gearing(k, rng, (155, 940), (6, 9, 12, 16), ((445, .017, 1), (710, .013, .52), (1050, .008, .18)),
                   (55, 165), 1750, -21, knock_db=-11, rumble_db=-5, box=320)


def shift(rng: np.random.Generator, engage: bool) -> np.ndarray:
    """The catch lifting, the handle sliding and the detent clicking home."""
    return .72 * once(.4, [
        (.004, thud(rng, 215 if engage else 165), .45),
        (.025, slide(rng, .085, (156, 98) if engage else (98, 156)), .12),
        (.105, thud(rng, 108 if engage else 145), 1),
    ])


def signal_sounds() -> None:
    """A spring releases, then the handle seats on a high or low stop."""
    t = seconds(int(.13 * RATE))
    for name, hz in (("On", 360), ("Off", 240)):
        files = []
        for i in range(2):
            rng = np.random.default_rng(5100 + hz + i)
            f = hz * rng.uniform(.985, 1.015)
            tap = sum(v * np.sin(2 * np.pi * f * k * t) * np.exp(-t / decay)
                      for k, v, decay in ((1, 1, .032), (2.35, .7, .021), (4.1, .35, .009)))
            tap += low(rng.standard_normal(len(t)), 2300) * np.exp(-t / .007)
            tap *= np.minimum(1, t / .001)
            sound = .62 * once(.32, [(.004, tap[::2], .37), (.083, tap, 1), (.099, tap, .12)])
            file = f"Sounds/Infinite/Signals/{name}_{i + 1}.ogg"
            write_ogg(SIGNALS / "Common" / file, sound)
            files.append(file)
        write_event(f"SFX_Signals_{name}", files, "SFX_Attn_Quiet", -2, pitch=.2, max_instance=4,
                    folder=SIGNALS / "Server/Audio/SoundEvents/Infinite/Signals")


def transmission_sounds() -> None:
    make_by_speed("Clutch", clutch, "SFX_Attn_Quiet", -2, seed=25, pitch=.2, wobble_db=.5)
    make_by_speed("Gearshift", gearshift, "SFX_Attn_Quiet", -1, seed=26, pitch=.2, wobble_db=.5)
    make("Shift", lambda rng: shift(rng, False), 2, "SFX_Attn_Quiet", -2, seed=27, pitch=.3, max_instance=4)
    make("Engage", lambda rng: shift(rng, True), 2, "SFX_Attn_Quiet", -2, seed=28, pitch=.3, max_instance=4)


def make_once(name: str, sound, volume: float, seed: int, parent: str) -> None:
    """A sound that's heard once, as a machine unfolds: SFX_Circuitry_<name>."""
    file = circuitry_sound(name, sound(np.random.default_rng(seed * 100)))
    circuitry_event(name, {
        "Layers": [{"Files": [file], "Volume": 0, "RandomSettings": {"MinPitch": -0.3, "MaxPitch": 0.3}}],
        "Volume": volume,
        "MaxInstance": 4,
        "Parent": parent,
    })


def route_sound() -> None:
    """A short double detent when changing a routing rule."""
    def detent(rng):
        t = seconds(round(.13 * RATE))
        tap = low(rng.normal(size=t.shape), 2100) * np.exp(-115 * t)
        ping = np.sin(2 * np.pi * 940 * t) * np.exp(-53 * t)
        return .5 * once(.26, [(.005, tap, 1), (.047, tap + .11 * ping, .72)])

    make_once("Route", detent, -3, seed=95, parent="SFX_Attn_Quiet")


def flap_sound() -> None:
    """A hinge brushing open followed by the soft knock of a copper lip seating."""
    def flap(rng):
        t = seconds(round(.14 * RATE))
        brush = band(rng.normal(size=t.shape), 350, 1550) * np.exp(-35 * t)
        stop = low(rng.normal(size=t.shape), 1350) * np.exp(-90 * t)
        ring = np.sin(t * 2 * np.pi * rng.uniform(540, 600)) * np.exp(-57 * t)
        return .44 * once(.32, [(.005, brush, .46), (.158, stop + .095 * ring, 1)])

    make("Flap", flap, 2, "SFX_Attn_Quiet", -4, seed=97, pitch=.6, max_instance=4)


def workshop_loop(rng: np.random.Generator, grinder: bool, length: float) -> np.ndarray:
    """Eight shoes brushing the bed, or a servo sweep with two short welds per pass."""
    t = seconds(round(RATE * length))
    phase = t / length
    motor = round_hum(rng, ((57, 0), (114, -6), (171, -9), (342, -19)), length)
    air = round_noise(rng, 100, 510, length=length)
    if grinder:
        pulse = (.5 - .5 * np.cos(16 * np.pi * phase)) ** 2
        scrape = round_noise(rng, 175, 1120, length=length)
        out = at_rms(motor, -6) + at_rms(air, 0) + at_rms(scrape, -4) * (.4 + .75 * pulse)
        for k in range(8):
            round_add(out, (k + .55) * length / 8, thud(rng, rng.uniform(78, 100)), .68)
    else:
        out = at_rms(motor, -4) + at_rms(air, -5)
        for at, up in ((.083, True), (.50, False)):
            sweep = slide(rng, length * .36, (130, 260) if up else (250, 120))
            round_add(out, at * length, sweep, .85)
        for at in (.278, .722):
            weld = steam(rng, .14 * length)
            round_add(out, at * length, weld, 1.8)
            round_add(out, (at + .035) * length, thud(rng, 145), .7)
    # A short taper gives the decoder a quiet joint even after Vorbis compression.
    return faded(at_rms(round_low(out, 1700), -23), .007, .007)


def workshop_start(rng: np.random.Generator, grinder: bool) -> np.ndarray:
    """Match the two stages of the assembly. The lift begins 72 frames after the parts meet."""
    end = 6 if grinder else 4.44
    lift = 1.7 if grinder else 1.23
    parts = [
        (.03, slide(rng, .25, (125, 74)), .19),
        (.28, thud(rng, 106), .62),
        (.32, slide(rng, .69, (123, 66)), .24),
        (.63, thud(rng, 123), .45),
        (.78, thud(rng, 88), .76),
        (1.05, thud(rng, 72), 1.1),
        (1.15, steam(rng, .63), .27),
        (1.20, slide(rng, lift, (69, 142)), .33),
        (1.56, thud(rng, 137), .38),
        (1.90, thud(rng, 114), .45),
        (1.2 + lift, thud(rng, 77), 1.1),
    ]
    if grinder:
        parts.extend([
            (2.50, slide(rng, .5, (141, 187)), .2),
            (3.18, thud(rng, 123), .55),
            (3.35, thud(rng, 88), .68),
        ])
        # Each shoe turns a third of the way round and clicks into place.
        for i in range(3):
            start = (72 + 130 + i * 36) / 60
            parts.extend([
                (start, slide(rng, .5, (119, 78), (130, 650)), .32),
                (start + .50, thud(rng, 104 + i * 4), .66),
            ])
        parts.append((5.22, thud(rng, 83), .98))
    else:
        parts.extend([
            (2.08, slide(rng, .75, (174, 103)), .24),
            (2.70, thud(rng, 132), .57),
            (2.98, slide(rng, .68, (109, 188)), .27),
            (3.57, thud(rng, 117), .9),
        ])
    parts.extend([(end - .58, steam(rng, .48), .29), (end - .36, thud(rng, 142), .47)])
    return (.545 if grinder else .58) * once(end, parts)


def workshop_sounds() -> None:
    for name, grinder, length, seed in (("Grinder", True, 1.5, 51), ("Assembler", False, 1.2, 54)):
        make_once("Unfold_" + name, lambda rng: workshop_start(rng, grinder), -1, seed, "SFX_Attn_Moderate")
        for k, suffix in enumerate(("", "_Long")):
            sound = workshop_loop(np.random.default_rng(seed + k + 1), grinder, length * (k + 1))
            file = circuitry_sound(name + suffix, sound)
            # The strokes and their sounds always start together.
            circuitry_event(name + suffix, {
                "AudioCategory": "AudioCat_Ambient",
                "Layers": [{"Files": [file], "Looping": True, "Volume": 0}],
                "Volume": -2, "MaxInstance": 6, "Parent": "SFX_Attn_Quiet", "SpatialBlend": .4,
            })


def refinery_start(rng: np.random.Generator, casting: bool) -> np.ndarray:
    """The piston seats, the cabinet shuts and the new mechanism performs its first test."""
    duration = 268 / 60 if casting else 350 / 60
    parts = [
        (.01, slide(rng, .29, (163, 90)), .21), (.28, thud(rng, 124), .62),
        (.38, slide(rng, .56, (131, 74)), .29), (.6, thud(rng, 95), .62),
        (.98, thud(rng, 74), .89), (1.08, steam(rng, .54), .32),
        (1.20, slide(rng, .97 if casting else 1.39, (65, 136)), .35),
    ]
    if casting:
        parts += [
            (1.91, thud(rng, 103), .69), (2.15, thud(rng, 66), .8),
            (2.42, slide(rng, .45, (158, 84)), .24), (2.93, thud(rng, 119), .48),
            (3.05, slide(rng, .64, (102, 172)), .21), (3.77, thud(rng, 112), .7),
            (3.82, steam(rng, .44), .38),
        ]
    else:
        parts += [(2.36, thud(rng, 83), .81), (2.86, thud(rng, 138), .5)]
        for i in range(4):
            parts.append((2.93 + i * .1, thud(rng, 142 + 4 * i), .31))
        parts += [(3.33, slide(rng, .84, (95, 275)), .24), (4.02, slide(rng, 1.37, (274, 88)), .24),
                  (5.41, thud(rng, 83), .67)]
    return (.56 if casting else .50) * once(duration, parts)


def refinery_loop(rng: np.random.Generator, casting: bool, length: float) -> np.ndarray:
    t = seconds(round(RATE * length))
    motor = round_hum(rng, ((62, 0), (124, -5), (248, -14), (372, -22)), length)
    air = round_noise(rng, 85, 560, length=length)
    if casting:
        out = at_rms(motor, -5) + at_rms(air, 0)
        round_add(out, length * .08, slide(rng, length * .21, (123, 93)), .52)
        round_add(out, length * .27, steam(rng, length * .36), 1.6)
        round_add(out, length * .59, slide(rng, length * .19, (102, 159)), .42)
        for at, hz in ((.27, 99), (.74, 137), (.95, 81)):
            round_add(out, length * at, thud(rng, hz), .82)
    else:
        blade = round_noise(rng, 190, 1050, length=length)
        pulse = np.sin(2 * np.pi * t * 8 * (2 if length < 2 else 1))
        out = at_rms(motor, -3) + at_rms(air, -1) + at_rms(blade, -7) * (1 + .28 * pulse)
    return faded(at_rms(round_low(out, 1650), -23), .012, .022)


def refinery_sounds() -> None:
    for name, casting, fast, seed in (("Foundry", True, .8, 61), ("Centrifuge", False, 1.25, 65)):
        make_once("Unfold_" + name, lambda rng: refinery_start(rng, casting), -1, seed, "SFX_Attn_Moderate")
        for i, (suffix, length) in enumerate((("", fast), ("_Long", 2.5))):
            sound = refinery_loop(np.random.default_rng(seed + i), casting, length)
            file = circuitry_sound(name + suffix, sound)
            circuitry_event(name + suffix, {
                "AudioCategory": "AudioCat_Ambient",
                "Layers": [{"Files": [file], "Looping": True, "Volume": 0}],
                "Volume": -2, "MaxInstance": 6, "Parent": "SFX_Attn_Quiet", "SpatialBlend": .4,
            })


def factory_sounds() -> None:
    """Turbine bearings, independent field cycles and twelve air-column lengths."""
    def turbine(rng):
        t = seconds(int(RATE * ROUND))
        drive = round_hum(rng, ((78, 0), (156, -5), (312, -10), (624, -18)))
        hiss = round_noise(rng, 560, 2920) * (.65 + .2 * round_sway(rng, 2))
        bearings = round_noise(rng, 120, 720) * (1 + .4 * np.sin(2 * np.pi * 18 * t))
        return at_rms(at_rms(drive, -6) + at_rms(hiss, -14) + at_rms(bearings, -11), -23)

    def field(rng, tool):
        t = seconds(int(RATE * ROUND))
        base = (80, 122, 90, 72)[tool]
        out = at_rms(round_hum(rng, ((base, 0), (base * 2, -4), (base * 3, -9))), -16)
        times = (12, 6, 7, 9)[tool]
        bed = round_noise(rng, 330, 1800)
        for step in range(times):
            at = step * ROUND / times
            if tool == 0:
                for dt, hz in ((0, 122), (.084, 181), (.113, 211)):
                    round_add(out, at + dt, thud(rng, hz), .6 if dt else 1.1)
                round_add(out, at + .26, slide(rng, .38, (244, 120)), .19)
            elif tool == 1:
                round_add(out, at, slide(rng, .5, (128, 256)), .42)
                round_add(out, at + .45, thud(rng, 133), 1.2)
                round_add(out, at + .63, slide(rng, .6, (195, 115)), .24)
            elif tool == 2:
                round_add(out, at, slide(rng, .85, (240, 173), (310, 2700)), .26)
                round_add(out, at + .78, thud(rng, 103), 1.1)
            else:
                round_add(out, at, steam(rng, .73), .62)
                round_add(out, at + .82, thud(rng, 255), .32)
        pulse = np.sin(np.pi * t * times / ROUND) ** 2
        out += at_rms(bed, -13) * pulse * (.6 + .4 * np.cos(2 * np.pi * (8, 4, 39, 3)[tool] * t))
        return at_rms(round_low(out, 3200), -23)

    def exhaust(rng):
        return once(.68, [(0, thud(rng, 106), .83), (.03, steam(rng, .42), .4),
                          (.22, thud(rng, 168), .39), (.26, steam(rng, .25), .15)])

    make_round("Steam_Turbine", turbine, -2, seed=201)
    for tool, machine in enumerate(("Block_Breaker", "Block_Placer", "Tree_Cutter", "Fertilizer")):
        make_round(machine, lambda rng: field(rng, tool), -3, seed=202 + tool)
    make("Steam", exhaust, 3, "SFX_Attn_Quiet", -3, seed=207, pitch=.15, max_instance=4)
    whistle_sounds()


def whistle_sounds(only_new=False) -> None:
    """Three registers with a shared C between adjacent octaves."""
    def whistle(rng, note):
        t = seconds(int(.52 * RATE))
        f = 261.625565 * 2 ** (note / 12)
        angle = 2 * np.pi * f * (t + .0012 * np.exp(-t * 46)) + .09 * np.sin(2 * np.pi * 5 * t)
        pipe = np.sin(angle) + .21 * np.sin(2 * angle) + .1 * np.sin(3 * angle)
        breath = at_rms(band(rng.standard_normal(len(t)), 500, 4800), -19)
        return peak(faded(pipe + breath * (1 + 3 * np.exp(-t * 22)), .042, .11), -10 - note * .32)

    for register, semitones in (("Low_", -12), ("", 0), ("High_", 12)):
        for i in range(13):
            if only_new and not register and i < 12:
                continue
            make(f"Whistle_{register}{i + 1}", lambda rng: whistle(rng, i + semitones), 1,
                 "SFX_Attn_Quiet", -4, seed=210 + i + semitones, pitch=0, wobble_db=0, max_instance=4)


def fixture_sounds() -> None:
    """Fixed pitch across two octaves. Overtones depend on the supporting material."""
    def put(name, sound, db=-4):
        path = f"Sounds/Infinite/Signals/{name}.ogg"
        write_ogg(SIGNALS / "Common" / path, sound)
        write_event("SFX_Signals_" + name, [path], "SFX_Attn_Quiet", db, pitch=0, max_instance=8,
                    wobble_db=0, folder=SIGNALS / "Server/Audio/SoundEvents/Infinite/Signals")

    for timbre, ratios, decay in (("Keys", (1, 2, 3, 4.01), .3), ("Bass", (.5, 1, 1.5, 2), .22),
                                  ("Glass", (1, 2.76, 4.06, 6.77), .4), ("Wood", (1, 3.98, 6, 8), .105)):
        t = seconds(int(RATE * min(1.45, decay * 4)))
        for note in range(25):
            f = 184.99721 * 2 ** (note / 12)
            chord = sum(np.exp(-t * (i + 1) / decay) * np.sin(2 * np.pi * f * ratio * t) / (1 + i)
                        for i, ratio in enumerate(ratios))
            put(f"{timbre}_{note}", peak(faded(chord, .004, .085), -5))
    from notes import build_notes
    build_notes()

    t = seconds(2 * RATE)
    bell = sum(np.exp(-t * d) * np.sin(t * 2 * np.pi * 493.88 * ratio) / (1 + .45 * i)
               for i, (ratio, d) in enumerate(((1, 2), (1.003, 2.2), (2.43, 3), (3.87, 5), (5.2, 7))))
    put("Bell", peak(faded(bell, .003, .22), -5))
    rng = np.random.default_rng(239)
    for name, hz in (("Load", 230), ("Drop", 148)):
        put(name, once(.38, [(0, thud(rng, hz), .85), (.09, thud(rng, hz * 1.85), .5)]), -6)
    for name, pitch in (("Open", (150, 290)), ("Close", (210, 108))):
        put(name, once(.73, [(0, slide(rng, .39, pitch), .32), (.335, thud(rng, pitch[0]), .66)]))
    door_sounds()


def door_sounds() -> None:
    """One motor per curtain. The seal seats as the last slat reaches the end of its stroke."""
    def roller(rng, frames):
        travel = frames / 60
        return once(travel + .42, [(0, slide(rng, travel, (154, 196)), .38),
                                  (travel - .02, thud(rng, 130), .75)])

    make_once("Door", lambda r: roller(r, 32), -3, 243, "SFX_Attn_Quiet")
    make_once("Door_Tall", lambda r: roller(r, 64), -3, 244, "SFX_Attn_Quiet")


def production_sounds() -> None:
    """Geared grippers, a spring-loaded tray and steady pumps with different rhythms."""
    def hand(rng, tray=False):
        count = int(RATE * (.93 if tray else .72))
        out = np.zeros(count)
        t = seconds(count)
        glide = band(pink(count, rng), 380, 2450)
        strokes = ((.02, 155), (.20, 240), (.35, 290), (.49, 360), (.63, 118)) if tray else (
            (.025, 110), (.27, 193), (.305, 405), (.49, 164))
        for at, pitch in strokes:
            add(out, at, thud(rng, pitch), .65)
            out += at_rms(glide, -23) * np.exp(-np.abs(t - at) * 28)
        tooth = 420 if tray else 232
        out += .034 * np.sin(2 * np.pi * tooth * t * (1.26 - .48 * t)) * np.sin(np.pi * t / t[-1]) ** 4
        return peak(faded(out, .01, .05), -5)

    def distillation(rng):
        drive = round_hum(rng, ((95, 0), (190, -8), (380, -14)))
        steam = round_noise(rng, 360, 2400) * (.66 + .25 * round_sway(rng, 1))
        out = at_rms(drive, -2) + at_rms(steam, -10)
        for i in range(int(ROUND * 7)):
            when = (i + rng.uniform(.05, .92)) / 7
            t = seconds(int(.085 * RATE))
            pop = np.sin(2 * np.pi * rng.uniform(215, 450) * t * (1 + t * 3.2))
            round_add(out, when, pop * np.sin(np.pi * t / t[-1]) ** 2, .36)
        return at_rms(round_low(out, 2800), -22)

    def cold(rng):
        t = seconds(int(ROUND * RATE))
        air = round_noise(rng, 140, 1200) * (.76 + .15 * np.sin(2 * np.pi * 6 * t))
        fan = round_hum(rng, ((89, 0), (178, -4), (267, -15)))
        frost = round_noise(rng, 1800, 4100) * (.35 + .22 * round_sway(rng, 3))
        return at_rms(round_low(at_rms(air, -4) + at_rms(fan, 0) + at_rms(frost, -17), 4300), -23)

    make("Deployer", hand, 3, "SFX_Attn_Quiet", -3, seed=127, pitch=.3, max_instance=4)
    make("Crafter", lambda rng: hand(rng, True), 3, "SFX_Attn_Quiet", -3, seed=129, pitch=.2, max_instance=4)
    make_round("Refinery", distillation, -2, seed=145)
    make_round("Industrial_Chiller", cold, -2, seed=146)


def filling_sounds() -> None:
    """A nozzle closes over the rising pitch of a fill. A draining canister gulps more slowly."""
    def pour(rng, drain):
        t = seconds(RATE)
        out = np.zeros_like(t)
        add(out, .006, thud(rng, 141 if drain else 203), .44)
        flow = band(pink(len(t), rng), 240 if drain else 420, 1650 if drain else 2750)
        envelope = np.sin(np.pi * np.clip((t - .055) / .70, 0, 1)) ** .7
        out += at_rms(flow, -20) * envelope * (1 + .3 * wobble(len(t), rng, 11))
        count = 5 if drain else 12
        for i in range(count):
            a = i / count
            drop = seconds(int(RATE * (.128 if drain else .055)))
            hz = (294 - 100 * a if drain else 410 + 405 * a) * rng.uniform(.85, 1.15)
            bubble = np.sin(2 * np.pi * hz * drop * (1 + 2.3 * drop)) * np.sin(np.pi * drop / drop[-1]) ** 2
            add(out, .08 + .62 * a + rng.uniform(0, .022), bubble, .13 if drain else .075)
        add(out, .75, thud(rng, 191 if drain else 246), .38)
        return peak(faded(at_rms(out, -22), .006, .084), -5)

    for name, drain in (("Spout", False), ("Item_Drain", True)):
        make(name, lambda rng: pour(rng, drain), 3, "SFX_Attn_Quiet", -4, seed=111 + drain, pitch=.25, max_instance=4)


def pump_sound() -> None:
    """Four strokes a second, with water rushing back in between strokes."""
    def pump(rng: np.random.Generator) -> np.ndarray:
        t = seconds(int(ROUND * RATE))
        stroke = (1 - np.cos(2 * np.pi * 4 * t)) * .5
        motor = round_hum(rng, ((82, 0), (164, -5), (246, -9), (410, -17)))
        suction = round_noise(rng, 105, 465)
        water = round_noise(rng, 370, 1850) * (.85 + .15 * round_sway(rng, 3))
        out = at_rms(motor, -5) * (.72 + .28 * stroke)
        out += at_rms(suction, 0) * (.48 + .52 * stroke)
        out += at_rms(water, -7) * (1 - .57 * stroke)
        for i in range(int(ROUND * 4)):
            at = i / 4
            round_add(out, at, thud(rng, rng.uniform(107, 121)), .52)
            # Short rising bubbles, at different pitches and times on each intake.
            for _ in range(rng.integers(1, 4)):
                b = seconds(int(rng.uniform(.028, .064) * RATE))
                hz = rng.uniform(295, 720)
                bubble = np.sin(2 * np.pi * hz * b * (1 + 2.4 * b)) * np.sin(np.pi * b / b[-1]) ** 2
                round_add(out, at + rng.uniform(.16, .25), bubble, rng.uniform(.24, .65))
        return at_rms(round_low(out, 2100), -23)

    make_round("Fluid_Pump", pump, -2, seed=71)


def main() -> None:
    if shutil.which("ffmpeg") is None:
        raise SystemExit("ffmpeg isn't on the PATH")
    print("Kinetic sounds")
    # Machines' sounds overlap only as one fades out and the next in: no random pitch or loudness
    # on the hums, which would make them waver; a little on the gears' whirr.
    # Levels, to the ear (A-weighted) at their slowest: a cogwheel 7 dB under the water wheel, the
    # other machines 9 to 11.
    make_by_speed("Gears", gears, "SFX_Attn_Quiet", -2, seed=11, pitch=0.2, wobble_db=0.5)
    make_by_speed("Large_Gears", large_gears, "SFX_Attn_Quiet", -1, seed=16, pitch=0.2, wobble_db=0.5)
    make_by_speed("Gearbox", gearbox, "SFX_Attn_Quiet", -1, seed=17, pitch=0.2, wobble_db=0.5)
    make_by_speed("Motor", motor, "SFX_Attn_Quiet", -3.5, seed=12)
    make_by_speed("Dynamo", dynamo, "SFX_Attn_Quiet", -2, seed=13)
    make_by_speed("Millstone", millstone, "SFX_Attn_Quiet", -3, seed=18, pitch=0.2, wobble_db=0.5)
    make_by_speed("Fan", fan, "SFX_Attn_Quiet", -4, seed=20, pitch=0.2, wobble_db=0.5)
    make_by_speed("Crushing", crushing, "SFX_Attn_Quiet", -1, seed=24, pitch=0.2, wobble_db=0.5)
    field_sounds()
    make("Water_Wheel", water_wheel, VARIANTS, "SFX_Attn_Moderate", -2, seed=4)
    make("Crank", crank, 4, "SFX_Attn_Quiet", -3, seed=15, pitch=0.5, max_instance=4)
    make("Press", press, 4, "SFX_Attn_Quiet", -3, seed=19, pitch=0.4, max_instance=4)
    make("Mixer", mixer, GRAIN_VARIANTS, "SFX_Attn_Quiet", -3, seed=21, pitch=0.2, max_instance=6, wobble_db=0.5)
    make("Windmill_Start", windmill_start, 2, "SFX_Attn_Quiet", -3, seed=22, pitch=0.2, max_instance=4)
    make("Windmill_Stop", windmill_stop, 2, "SFX_Attn_Quiet", -3, seed=23, pitch=0.2, max_instance=4)
    transmission_sounds()
    print("Circuitry sounds")
    make_round("Generator", fire, -2, seed=31)
    tower_sounds()
    make_round("Furnace", oven, -3, seed=32)
    make_round("Pulverizer", crusher, -2, seed=34)
    # It's three blocks across, and its sound comes from the front of it.
    make_round("Large_Generator", engine, 0, seed=33, length=LARGE_ROUND, MaxInstance=4, StartAttenuationDistance=5, MaxDistance=18)
    make_once("Unfold", unfolding, -1, seed=41, parent="SFX_Attn_Quiet")
    make_once("Unfold_Large", large_unfolding, -1, seed=42, parent="SFX_Attn_Moderate")
    workshop_sounds()
    refinery_sounds()
    pump_sound()
    production_sounds()
    factory_sounds()
    from machinery import build_machinery_sounds
    build_machinery_sounds()
    from lattice import build_inscriber
    build_inscriber()
    from workshop import build_workshop_sounds
    build_workshop_sounds()
    from foundry import build_foundry_sounds
    build_foundry_sounds()
    fixture_sounds()
    filling_sounds()
    flap_sound()
    route_sound()
    signal_sounds()
    button_sounds()
    from bank import main as large_battery_sound
    large_battery_sound()


if __name__ == "__main__":
    main()
