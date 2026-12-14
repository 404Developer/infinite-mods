"""Synthesize the solar panel's four-second assembly and two-second daily movements.

    python tools/sound/solar.py
"""

import numpy as np

from build import (RATE, add, at_rms, band, circuitry_event, circuitry_sound, faded, low,
                   once, pink, seconds, slide, steam, thud, wobble)

DURATION = 2.0


def drive(rng: np.random.Generator, opening: bool, duration: float = DURATION) -> np.ndarray:
    """One continuous stroke. The motor unloads as the wings rise and labours as they fold."""
    n = round(duration * RATE)
    # The shorter stroke when first fitted uses the same gears and motor pitch.
    t = seconds(n) * (DURATION / duration)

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


def lamp(hz: float) -> np.ndarray:
    """A soft chirp from the controller as each bank's indicator comes on."""
    t = seconds(round(.055 * RATE))
    phase = 2 * np.pi * hz * t * (1 + .48 * t)
    return faded((np.sin(phase) + .15 * np.sin(2 * phase)) * np.exp(-t / .031), .004, .018)


def assembly() -> np.ndarray:
    """The racks stow in the case, then the supports deploy and the wings lock at rest."""
    rng = np.random.default_rng(733)
    # Frame numbers in the 60 Hz animation. Fit ends at 96, Unfold ends at 240.
    parts = [
        (0, slide(rng, 24 / 60, (170, 107), (230, 1300)), .16),
        *((f, catch(rng), .38) for f in (8, 16, 24)),
        (10, slide(rng, 26 / 60, (118, 72), (90, 560)), .17),
        (20, slide(rng, 30 / 60, (138, 83)), .16),
        (36, thud(rng, 83), .65),
        (43, slide(rng, 27 / 60, (154, 89), (220, 1080)), .18),
        (50, thud(rng, 109), .49),
        *((f, catch(rng), .72) for f in (58, 64, 70)),
        (70, slide(rng, 19 / 60, (114, 66), (90, 620)), .22),
        (89, thud(rng, 69), 1.05),
        (94, catch(rng), .74),

        # A brief release of pressure, shoes sliding out on either side, then the jacks.
        (100, catch(rng), .62),
        (100, steam(rng, .51), .22),
        (100, slide(rng, 23 / 60, (83, 131)), .17),
        (110, slide(rng, 23 / 60, (86, 136)), .17),
        (123, thud(rng, 107), .63),
        (133, thud(rng, 113), .63),
        (128, slide(rng, 52 / 60, (65, 127), (100, 780)), .24),
        (180, thud(rng, 80), .70),
    ]
    for start in (157, 168):
        parts.append((start, drive(rng, True, 52 / 60), .24))
        parts.append((start + 52, catch(rng), .76))
    parts.append((224, thud(rng, 93), .98))
    sound = once(240 / 60, ((frame / 60, voice, level) for frame, voice, level in parts))
    # The lamp check is quieter than the locks and continues over the motor's fade.
    add(sound, 226 / 60, lamp(622), .099)
    add(sound, 236 / 60, lamp(830), .077)
    return faded(sound, .018, .02) * .555


def main() -> None:
    for name, samples in (("Solar_Open", movement(True)), ("Solar_Close", movement(False)),
                          ("Unfold_Solar", assembly())):
        file = circuitry_sound(name, samples)
        # Fixed pitch keeps the travel and latch in step with the animation.
        circuitry_event(name, {
            "Layers": [{"Files": [file], "Volume": 0}],
            "Volume": -1,
            "MaxInstance": 4,
            "Parent": "SFX_Attn_Moderate",
        })


if __name__ == "__main__":
    main()
