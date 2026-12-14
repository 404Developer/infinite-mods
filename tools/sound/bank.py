"""Synthesize the Large Battery fitting its parts and lifting its cell banks.

    python tools/sound/bank.py
"""

import numpy as np

from build import (RATE, add, at_rms, band, circuitry_event, circuitry_sound, faded,
                   low, once, pink, seconds, slide, steam, thud, wobble)

FPS = 60
NAME = "Unfold_Large_Battery"


def contact(rng: np.random.Generator, hz: float) -> np.ndarray:
    """A spring contact closes against a short strip of metal."""
    t = seconds(round(.16 * RATE))
    tap = at_rms(band(rng.standard_normal(len(t)), 390, 2010), -1.5) * np.exp(-t / .009)
    rebound = round(.012 * RATE)
    tap[rebound:] += .32 * tap[:-rebound]
    for ratio, decay, strength in ((1, .027, .60), (2.31, .025, .61), (3.87, .014, .44)):
        tap += strength * np.sin(2 * np.pi * hz * ratio * t) * np.exp(-t / decay)
    return faded(tap, .002, .025)


def lift(rng: np.random.Generator, frames: int) -> np.ndarray:
    """Two cylinders on one pump. The seals hiss as the rods pick up speed."""
    n = frames * RATE // FPS
    t = seconds(n)
    speed = 1 - .48 * np.exp(-t / .13) - .32 * np.exp((t - t[-1]) / .08)
    hz = (88 + 32 * t) * speed * (1 + .017 * wobble(n, rng, 6))
    phase = 2 * np.pi * np.cumsum(hz) / RATE
    pump = np.sin(phase) + .56 * np.sin(2 * phase) + .38 * np.sin(5 * phase) + .13 * np.sin(7 * phase)
    pump *= 1 + .18 * np.sin(phase / 9)
    for lo, hi in ((105, 490), (245, 1180)):
        seals = at_rms(band(pink(n, rng), lo, hi), -5)
        pump += seals * speed * (.9 + .34 * wobble(n, rng, 15))
    return faded(pump, .08, .12)


def light(frames: int, start: float, end: float, scan: bool = False) -> np.ndarray:
    """A soft electrical sweep for the lamp scan, shortened for the two test flashes."""
    t = seconds(frames * RATE // FPS)
    hz = start + (end - start) * (.5 - .5 * np.cos(np.pi * t / t[-1]))
    phase = 2 * np.pi * np.cumsum(hz) / RATE
    tone = np.sin(phase) + .19 * np.sin(2 * phase)
    if scan:
        tone *= .77 - .23 * np.cos(2 * np.pi * 5 * t / t[-1])
        tone += .80 * np.sin(phase / 2)
    return faded(tone, t[-1] * .14, t[-1] * .41)


def assembly() -> np.ndarray:
    rng = np.random.default_rng(841)

    def travel(first, last, hz, gain, air=(140, 900)):
        return first, slide(rng, (last - first) / FPS, hz, air), gain

    # Absolute animation frames. Fit runs from 0 to 90, Unfold from 90 to 270.
    parts = [
        # Terminals retract, frame rails fold and the two batteries slide down.
        travel(1, 12, (181, 107), .15, (230, 1220)),
        travel(5, 18, (195, 117), .13, (240, 1270)),
        travel(9, 35, (115, 69), .20, (90, 600)),
        (12, contact(rng, 493), .47),
        (18, contact(rng, 538), .46),
        travel(24, 46, (146, 78), .17),
        travel(34, 56, (138, 73), .17),
        (46, thud(rng, 111), .56),
        (46, contact(rng, 362), .35),
        (56, thud(rng, 103), .60),
        (56, contact(rng, 347), .37),

        # The halves meet in the middle and the case locks shut.
        travel(56, 75, (117, 60), .24, (91, 650)),
        (75, thud(rng, 67), 1.07),
        (75, steam(rng, .22), .14),
        (85, contact(rng, 287), .74),

        # Skids telescope on each side. Pressure escapes as each bank seats.
        travel(90, 117, (81, 133), .17),
        travel(99, 126, (84, 139), .17),
        (117, thud(rng, 113), .57),
        (124, steam(rng, .44), .15),
        (124, lift(rng, 187 - 124), .25),
        (126, thud(rng, 119), .54),
        travel(147, 179, (68, 104), .13, (100, 650)),
        travel(160, 194, (74, 111), .14, (120, 710)),
        (179, thud(rng, 82), .88),
        (179, contact(rng, 360), .46),
        (179, steam(rng, .16), .10),
        (194, thud(rng, 76), .96),
        (194, contact(rng, 324), .49),
        (194, steam(rng, .17), .105),

        # The jumpers swing down, then the front and rear trim snap on.
        travel(194, 203, (208, 122), .13, (235, 1100)),
        (203, contact(rng, 476), .61),
        travel(204, 213, (210, 125), .13, (235, 1100)),
        (213, contact(rng, 508), .58),
        (220, thud(rng, 119), .44),
        (220, contact(rng, 327), .42),
        (229, thud(rng, 105), .49),
        (229, contact(rng, 304), .41),
    ]
    sound = once(270 / FPS, ((frame / FPS, voice, gain) for frame, voice, gain in parts))
    # The lamp test continues after the metalwork has gone quiet.
    add(sound, 228 / FPS, light(255 - 228, 342, 498, scan=True), .050)
    add(sound, 257 / FPS, light(4, 498, 505), .071)
    add(sound, 265 / FPS, light(4, 665, 672), .062)
    # Match the other large assemblies at about -30 dBFS A-weighted.
    return faded(low(sound, 2400, order=4), .024, .018) * .66


def main() -> None:
    file = circuitry_sound(NAME, assembly())
    circuitry_event(NAME, {
        "Layers": [{"Files": [file], "Volume": 0}],
        "Volume": -1,
        "MaxInstance": 4,
        "Parent": "SFX_Attn_Moderate",
    })


if __name__ == "__main__":
    main()
