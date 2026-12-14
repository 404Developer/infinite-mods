"""Synthesize the solar panel's two-second movements.

    python tools/sound/solar.py
"""

import numpy as np

from build import (RATE, at_rms, band, circuitry_event, circuitry_sound, faded, low,
                   once, pink, seconds, thud, wobble)

DURATION = 2.0


def drive(rng: np.random.Generator, opening: bool) -> np.ndarray:
    """One continuous stroke. The motor unloads as the wings rise and labours as they fold."""
    n = round(DURATION * RATE)
    t = seconds(n)

    def ramp(start, end):
        return .5 - .5 * np.cos(np.pi * np.clip((t - start) / (end - start), 0, 1))

    start = ramp(.045, .26 if opening else .21)
    travel = ramp(.15, 1.66)
    brake = ramp(1.55 if opening else 1.46, 1.84)
    cruise = 97 + 72 * travel if opening else 161 - 68 * travel
    # The linkage briefly loads up as it passes through the middle of its arc.
    strain = np.exp(-((t - (.84 if opening else 1.12)) / .115) ** 2)
    hz = cruise * (.56 + .44 * start) * (1 - .46 * brake)
    hz *= 1 - .065 * strain + .014 * wobble(n, rng, 7) + .004 * wobble(n, rng, 57)
    phase = 2 * np.pi * np.cumsum(hz) / RATE

    # The reduction gear and its teeth follow the shaft, even under braking.
    gear = phase / 11
    mesh = 53 * gear + .34 * np.sin(gear)
    motor = np.sin(phase) + .53 * np.sin(2 * phase) + .23 * np.sin(3 * phase)
    whine = np.sin(mesh) + .33 * np.sin(2 * mesh) + .16 * np.sin(3 * mesh)
    load = 1 - travel if opening else travel
    motor += (.39 + .13 * load + .12 * strain) * whine * (1 + .28 * np.sin(gear))

    # Two sliding surfaces, a low bearing rumble and a lighter brushing sound.
    rollers = at_rms(band(pink(n, rng), 94, 480), -3)
    rollers *= 1 + .14 * np.sin(gear) + .26 * wobble(n, rng, 18)
    rails = at_rms(band(pink(n, rng), 370, 1370), -9)
    rails *= .91 + .58 * strain + .33 * wobble(n, rng, 12)

    # A little play in the guide makes it rattle unevenly with each turn.
    bumps = (.5 + .5 * np.cos(gear)) ** 7
    chatter = at_rms(band(pink(n, rng), 490, 2020), -10)
    rails += chatter * bumps * (.62 + .45 * strain + .5 * wobble(n, rng, 19))
    power = ramp(.038, .195) * (1 - ramp(1.62, 1.84))
    return motor * power + (rollers + rails) * start * (1 - brake)


def catch(rng: np.random.Generator) -> np.ndarray:
    """A small steel catch hitting the frame, with the ring damped by the stop."""
    t = seconds(round(.16 * RATE))
    tap = at_rms(band(rng.standard_normal(len(t)), 410, 2030), -2) * np.exp(-t / .011)
    for hz, decay, strength in ((349, .038, .51), (817, .028, .49), (1512, .028, .42)):
        tap += strength * np.sin(2 * np.pi * hz * t) * np.exp(-t / decay)
    return faded(tap, .002, .035)


def movement(opening: bool) -> np.ndarray:
    rng = np.random.default_rng(731 if opening else 732)
    # The hook lifts first. At the far end the frame seats and the spring snaps back.
    sound = once(DURATION, (
        (.014, catch(rng), .43 if opening else .39),
        (.064, thud(rng, 114), .25),
        (0, drive(rng, opening), .20),
        (1.814, thud(rng, 99 if opening else 78), .48 if opening else .54),
        (1.855 if opening else 1.875, catch(rng), .56 if opening else .60),
    ))
    # Match the other unfolding mechanisms at about -30 dBFS A-weighted.
    return faded(low(sound, 2400, order=4), 0, .035) * (.42 if opening else .465)


def main() -> None:
    for name, opening in (("Solar_Open", True), ("Solar_Close", False)):
        file = circuitry_sound(name, movement(opening))
        # Fixed pitch keeps the travel and latch in step with the animation.
        circuitry_event(name, {
            "Layers": [{"Files": [file], "Volume": 0}],
            "Volume": -1,
            "MaxInstance": 4,
            "Parent": "SFX_Attn_Moderate",
        })


if __name__ == "__main__":
    main()
