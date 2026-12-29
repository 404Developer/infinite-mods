"""Original, non-musical ambience for Stowage's Field Reels.

Generate deterministic mono Vorbis grains for a private player. The game has no stop
packet for one-shot effects, so no grain plays for longer than 600 milliseconds.
Run with the same numpy, scipy and ffmpeg setup as tools/sound/build.py.
"""
from pathlib import Path
import numpy as np
from build import RATE, add, at_rms, band, faded, pink, seconds, write_event, write_ogg

RES = Path(__file__).resolve().parents[2] / "mods/stowage/src/main/resources"
COUNT = 8
HOP = int(.55 * RATE)
SIZE = int(.6 * RATE)
N = (COUNT - 1) * HOP + SIZE


def scatter(buf, rng, rate, low, high, length, level):
    # Individual impacts have a short, soft attack and independently varying resonances.
    for _ in range(int(rate * N / RATE)):
        k = rng.uniform(low, high)
        t = seconds(int(length * rng.uniform(.5, 1.25) * RATE))
        burst = band(rng.normal(size=t.size), k * .6, k * 1.5)
        burst *= (1 - np.exp(-t * 3500)) * np.exp(-t * 8 / length)
        add(buf, rng.uniform(0, (N - t.size) / RATE), burst, level * rng.uniform(.25, 1.))


def rain(rng):
    cloth = band(pink(N, rng), 530, 4900)
    buf = at_rms(cloth, -25)
    scatter(buf, rng, 105, 900, 4400, .054, .31)
    scatter(buf, rng, 12, 270, 520, .13, .64)
    return buf


def hearth(rng):
    buf = at_rms(band(pink(N, rng), 74, 580), -24)
    for _ in range(13):
        t = seconds(int(RATE * rng.uniform(.16, .5)))
        hiss = band(rng.normal(size=t.size), 760, 6500) * np.exp(-t * 12)
        add(buf, rng.uniform(0, 3.9), faded(hiss, .012, .04), rng.uniform(.025, .085))
    scatter(buf, rng, 19, 1750, 6100, .041, .62)
    return buf


def shore(rng):
    t = seconds(N)
    swell = .12 + .88 * np.exp(-((t - 1.9) / 1.28) ** 2)
    rush = at_rms(band(pink(N, rng), 98, 1290), -21)
    foam = at_rms(band(pink(N, rng), 1100, 7600), -26)
    scatter(foam, rng, 67, 780, 2900, .036, .21)
    return rush * swell + foam * np.roll(swell, RATE // 3) ** 2


def generate(root=RES):
    folder = root / "Server/Audio/SoundEvents/Infinite/Stowage"
    for i, (name, make) in enumerate((("Rain", rain), ("Hearth", hearth), ("Shore", shore))):
        track = at_rms(make(np.random.default_rng(8350 + i)), -21)
        track *= min(1., .86 / np.max(np.abs(track)))
        assert track.size == N and np.isfinite(track).all()
        for frame in range(COUNT):
            offset = frame * HOP
            grain = faded(track[offset:offset+SIZE].copy(), .049, .049)
            stem = f"Reel_{name}_{frame}"
            path = f"Sounds/Infinite/Stowage/{stem}.ogg"
            write_ogg(root / "Common" / path, grain)
            write_event("SFX_Stowage_" + stem, [path], "SFX_Attn_Quiet", -3,
                        pitch=0, wobble_db=0, history=0, folder=folder)
        print(name, COUNT, "grains", SIZE, "frames each", RATE, "Hz")


if __name__ == "__main__":
    generate()
