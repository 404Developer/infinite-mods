"""The Note Block's voices beyond the first four. Each is made from its own small model of a struck,
plucked or blown thing, two octaves from F#. `python tools/sound/notes.py` rebuilds only these, or just the ones it's given by name.

A voice sits an octave or two from the written note where that suits it. Every note is set to the
same loudness by ear (A-weighted, over its loudest tenth of a second), so no voice drowns another."""

from __future__ import annotations

import sys
from concurrent.futures import ThreadPoolExecutor

import numpy as np

import build as b

NOTES = 25
FIRST = 184.99721
# A-weighted against full scale, near the middle of the Keys voice, and the most a peak may reach.
LOUDNESS = -17.0
CEILING = -3.0


def weighted(x: np.ndarray) -> float:
    """The A-weighted level of the loudest 100 ms."""
    f = np.fft.rfftfreq(len(x), 1 / b.RATE) ** 2
    curve = 1.2589 * 12194 ** 2 * f ** 2 / ((f + 20.6 ** 2) * np.sqrt((f + 107.7 ** 2) * (f + 737.9 ** 2)) * (f + 12194 ** 2))
    heard = np.fft.irfft(np.fft.rfft(x) * curve, len(x))
    size = b.RATE // 10
    total = np.concatenate([[0], np.cumsum(heard ** 2)])
    size = min(size, len(heard))
    return 10 * np.log10((total[size:] - total[:-size]).max() / size + 1e-12)


def level(x: np.ndarray) -> np.ndarray:
    x = x * 10 ** ((LOUDNESS - weighted(x)) / 20)
    top = 10 ** (CEILING / 20)
    return top * np.tanh(x / top)


def partials(t, f, parts):
    """Struck modes: (times the note, seconds to fade, level). Leave out what is too high to hear well."""
    return sum(a * np.exp(-t / d) * np.sin(2 * np.pi * f * r * t) for r, d, a in parts if f * r < 9000)


def string(rng, f, length, softness, damping, pick):
    """A plucked string: noise going round a loop as long as one wave, duller each time round."""
    n = int(length * b.RATE)
    period = b.RATE / f
    size = int(period - .5 - softness)
    slack = period - .5 - softness - size
    burst = b.low(rng.standard_normal(size * 3), 5200 if pick > .15 else 2600)[-size:]
    burst -= np.roll(burst, max(1, int(size * pick)))
    line = np.concatenate([burst, np.zeros(n)])
    for start in range(size, len(line), max(1, size - 2)):
        end = min(len(line), start + max(1, size - 2))
        at = np.arange(start, end)
        now, one, two = line[at - size], line[np.maximum(at - size - 1, 0)], line[np.maximum(at - size - 2, 0)]
        mild = .5 * (now + one) * (1 - softness) + softness * .5 * (one + two)
        later = .5 * (one + two)
        line[start:end] = damping * ((1 - slack) * mild + slack * later)
    return line[:n]


def drum(rng, n, f):
    t = b.seconds(int(.42 * b.RATE))
    hz = 62 * 2 ** (n / 12) * (1 + 1.6 * np.exp(-t / .018))
    skin = np.exp(-t / .1) * np.sin(2 * np.pi * np.cumsum(hz) / b.RATE)
    return skin + .22 * np.exp(-t / .006) * b.low(rng.standard_normal(len(t)), 2400)


def snare(rng, n, f):
    t = b.seconds(int(.3 * b.RATE))
    pitch = 2 ** (n / 24)
    wires = b.band(rng.standard_normal(len(t)), 900 * pitch, 3600 * pitch) * np.exp(-t / .055)
    shell = partials(t, 165 * 2 ** (n / 12), ((1, .05, 1), (1.6, .035, .5)))
    return .8 * wires + .6 * shell


def hat(rng, n, f):
    t = b.seconds(int(.13 * b.RATE))
    pitch = 2 ** (n / 24)
    plate = sum(np.sign(np.sin(2 * np.pi * 317 * r * pitch * t)) for r in (1, 1.483, 1.932, 2.546, 2.63, 3.897))
    return b.band(plate + 1.5 * rng.standard_normal(len(t)), 3300 * pitch, 7200 * pitch) * np.exp(-t / .022)


def flute(rng, n, f):
    t = b.seconds(int(.62 * b.RATE))
    f *= 2
    angle = 2 * np.pi * f * t + .05 * np.sin(2 * np.pi * 5.2 * t) * np.minimum(1, t / .25)
    breath = b.band(rng.standard_normal(len(t)), f * .9, min(9000, f * 2.4))
    tone = np.sin(angle) + .16 * np.sin(2 * angle) + .05 * np.sin(3 * angle)
    return b.faded((tone + .07 * breath * (1 + 4 * np.exp(-t / .03))) * np.exp(-t / .9), .035, .16)


def bell(rng, n, f):
    t = b.seconds(int(1.5 * b.RATE))
    return partials(t, 2 * f, ((.5, .55, .35), (1, .5, 1), (1.19, .3, .35), (2, .28, .45), (2.74, .16, .25), (4.07, .08, .12)))


def guitar(rng, n, f):
    return b.low(string(rng, f / 2, 1.1, .32, .994, .21), 2600)


def xylophone(rng, n, f):
    t = b.seconds(int(.5 * b.RATE))
    return partials(t, 4 * f, ((1, .09, 1), (3, .03, .3), (.5, .02, .25)))


def vibes(rng, n, f):
    t = b.seconds(int(1.4 * b.RATE))
    return partials(t, 2 * f, ((1, .5, 1), (4, .12, .22), (10, .02, .06))) * (1 + .22 * np.sin(2 * np.pi * 5.6 * t - np.pi / 2))


def cowbell(rng, n, f):
    t = b.seconds(int(.45 * b.RATE))
    clank = partials(t, 2 * f, ((1, .09, 1), (1.504, .075, .85), (2.68, .03, .3), (3.9, .015, .2)))
    return np.tanh(1.8 * clank)


def drone(rng, n, f):
    t = b.seconds(int(.85 * b.RATE))
    f /= 2
    throat = 420 + 260 * np.sin(2 * np.pi * 2.6 * t - .9)
    out = np.zeros(len(t))
    for k in range(1, 26):
        hz = f * k
        if hz > 3000:
            break
        mouth = 1 / (1 + ((hz - throat) / 170) ** 2) + .5 / (1 + ((hz - 1150) / 260) ** 2)
        out += (1 / k + mouth) * (1 if k % 2 else .55) * np.sin(2 * np.pi * hz * t + .4 * k)
    return b.faded(out, .03, .2)


def bit(rng, n, f):
    t = b.seconds(int(.42 * b.RATE))
    wave = sum(np.sin(2 * np.pi * f * k * t) / k for k in range(1, 40, 2) if f * k < 5200)
    return b.faded(wave * np.exp(-t / .22), .002, .08)


def banjo(rng, n, f):
    x = string(rng, f, .7, .12, .985, .07)
    # The drum head under the bridge gives it a short, nasal bark.
    return b.high(x, 300) + .9 * b.band(x, 750, 1900)


def pling(rng, n, f):
    """An electric piano: a tine whose bite fades sooner than its tone."""
    t = b.seconds(int(1.1 * b.RATE))
    bite = 1.5 * np.exp(-t / .16) * np.sin(2 * np.pi * f * 2 * t)
    return (np.sin(2 * np.pi * f * 2 * t + bite) + .5 * np.sin(2 * np.pi * f * t)) * np.exp(-t / .3)


def brass(rng, f, length, bright, breath, wobble):
    """Lips on a tube: the harder it's blown, the more of the high partials join in, a moment after the low ones."""
    t = b.seconds(int(length * b.RATE))
    slide = 1 - .018 * np.exp(-t / .022)
    sway = 1 + wobble * np.sin(2 * np.pi * 5.4 * t) * np.clip((t - .18) / .2, 0, 1)
    angle = 2 * np.pi * np.cumsum(f * slide * sway) / b.RATE
    blown = (1 - np.exp(-t / .028)) * (.78 + .5 * np.exp(-t / .07)) * np.exp(-t / (length * 1.1))
    out = np.zeros(len(t))
    for k in range(1, 30):
        hz = f * k
        if hz > 8500:
            break
        # The bell passes what lies near its formant and rolls off above it.
        horn = (1 + 1.6 * np.exp(-((hz - 1250) / 700) ** 2)) / (1 + (hz / bright) ** 2.4)
        out += horn * k ** -.35 * blown ** (1 + .22 * (k - 1)) * np.sin(k * angle + .7 * k * k)
    air = b.band(rng.standard_normal(len(t)), 700, 4200) * blown
    return b.faded(out / np.abs(out).max() + breath * air, .006, .14)


def trumpet(rng, n, f):
    return brass(rng, f, .8, 3000, .012, .0035)


def cornet(rng, n, f):
    """The same tube, worn: rounder, with more breath in it."""
    return b.low(brass(rng, f, .8, 1250, .03, .006), 3200)


VOICES = {"Drum": drum, "Snare": snare, "Hat": hat, "Flute": flute, "Bell": bell, "Guitar": guitar,
          "Xylophone": xylophone, "Vibraphone": vibes, "Cowbell": cowbell, "Drone": drone, "Bit": bit,
          "Banjo": banjo, "Pling": pling, "Trumpet": trumpet, "Cornet": cornet}


def note(voice: str, n: int) -> np.ndarray:
    make = VOICES[voice]
    # One seed for a voice, so its notes differ in pitch and in nothing else.
    rng = np.random.default_rng(600 + list(VOICES).index(voice))
    sound = make(rng, n, FIRST * 2 ** (n / 12))
    return b.faded(level(sound), .001, .045)


def build_notes(voices=tuple(VOICES)) -> None:
    # Encoding is a separate program for every file, so a few can run side by side.
    with ThreadPoolExecutor(4) as pool:
        written = []
        for voice in voices:
            for n in range(NOTES):
                path = f"Sounds/Infinite/Signals/{voice}_{n}.ogg"
                written.append(pool.submit(b.write_ogg, b.SIGNALS / "Common" / path, note(voice, n)))
                b.write_event(f"SFX_Signals_{voice}_{n}", [path], "SFX_Attn_Quiet", -4, pitch=0, max_instance=8, wobble_db=0,
                              folder=b.SIGNALS / "Server/Audio/SoundEvents/Infinite/Signals")
        for file in written:
            file.result()


if __name__ == "__main__":
    build_notes(sys.argv[1:] or tuple(VOICES))
