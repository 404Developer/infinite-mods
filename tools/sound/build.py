"""Makes the Kinetic mod's sounds: every one synthesized here from scratch, so they are ours to
share under the art's licence. Writes Ogg Vorbis files (mono, 48 kHz) under Common/Sounds and the
sound events that play them under Server/Audio/SoundEvents.

Needs numpy, scipy and ffmpeg (with libvorbis) on the PATH. Fixed seeds: the same sounds every run.

    python tools/sound/build.py

Turning sounds are played over and over while a block turns, a new one every PERIOD seconds (see
KineticSounds), so each lasts a little longer and fades in and out: they run together.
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

RATE = 48_000
# A turning sound lasts this long, fading in and out over FADE; KineticSounds plays the next one
# PERIOD seconds after it (keep the two in step).
TURN_LENGTH = 1.6
FADE = 0.2
PERIOD = TURN_LENGTH - FADE
VARIANTS = 3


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


def ring(partials, rng: np.random.Generator, spread: float = 0.04, length: float = 0.06) -> np.ndarray:
    """A struck piece of metal: decaying partials (hz, decay seconds, level), each tuned a little
    differently every strike, over a short scrape of noise."""
    n = int(length * RATE)
    t = seconds(n)
    out = np.zeros(n)
    for hz, decay, level in partials:
        f = hz * (1 + rng.uniform(-spread, spread))
        out += level * np.exp(-t / decay) * np.sin(2 * np.pi * f * t + rng.uniform(0, 2 * np.pi))
    scrape = high(rng.standard_normal(n), 3000) * np.exp(-t / 0.0006) * 0.4
    return out + scrape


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


# --- the sounds --------------------------------------------------------------------------------

def gears(rng: np.random.Generator) -> np.ndarray:
    """Brass gears meshing: a quick, uneven patter of small metal ticks, a tooth at a time, with a
    stronger one each time round, over a soft whirr and a low rumble."""
    n = int(TURN_LENGTH * RATE)
    out = np.zeros(n)
    at = rng.uniform(0, 0.02)
    tooth = 0
    while at < TURN_LENGTH:
        level = rng.uniform(0.35, 0.75) * (1.6 if tooth % 8 == 0 else 1.0)
        tick = ring(((2150, 0.006, 1.0), (3480, 0.0045, 0.6), (5120, 0.003, 0.35), (7300, 0.002, 0.2)), rng)
        add(out, at, tick, level)
        tooth += 1
        at += (1 / 22) * rng.uniform(0.8, 1.2)
    whirr = band(rng.standard_normal(n), 250, 900) * (0.75 + 0.25 * wobble(n, rng, 6))
    rumble = low(rng.standard_normal(n), 140, order=4)
    out = peak(out, -6) + peak(whirr, -15) + peak(rumble, -24)
    return faded(loudness(out), FADE, FADE)


def motor(rng: np.random.Generator) -> np.ndarray:
    """An electric motor: a steady hum with its overtones, a thin whine above it and the hiss of
    its brushes, pulsing with the hum."""
    n = int(TURN_LENGTH * RATE)
    t = seconds(n)
    f0 = 118 * rng.uniform(0.98, 1.02)
    drift = 1 + 0.002 * np.sin(2 * np.pi * 5 * t + rng.uniform(0, 6.3))
    phase = 2 * np.pi * f0 * np.cumsum(drift) / RATE
    hum = np.zeros(n)
    for k in range(1, 13):
        hum += (1 / k ** 1.2) * (0.5 if k % 2 == 0 else 1.0) * np.sin(k * phase + rng.uniform(0, 6.3))
    whine = np.sin(14 * phase) * (0.8 + 0.2 * wobble(n, rng, 3))
    brush = band(rng.standard_normal(n), 2000, 7000) * np.abs(np.sin(phase / 2))
    out = peak(high(hum, 90), -10) + peak(whine, -16) + peak(brush, -20)
    return faded(loudness(low(out, 6000)), FADE, FADE)


def dynamo(rng: np.random.Generator) -> np.ndarray:
    """A dynamo: a deeper hum than the motor's, a high whine that rises and falls a little, and the
    crackle of sparks at its brushes."""
    n = int(TURN_LENGTH * RATE)
    t = seconds(n)
    f0 = 96 * rng.uniform(0.98, 1.02)
    phase = 2 * np.pi * f0 * t
    hum = np.zeros(n)
    for k in range(1, 9):
        hum += (1 / k ** 1.4) * np.sin(k * phase + rng.uniform(0, 6.3))
    whine_hz = 2200 * (1 + 0.004 * wobble(n, rng, 1.5))
    whine = np.sin(2 * np.pi * np.cumsum(whine_hz) / RATE) * (0.6 + 0.4 * wobble(n, rng, 2))
    sparks = np.zeros(n)
    at = 0.0
    while at < TURN_LENGTH:
        at += rng.exponential(1 / 30)
        snap = band(rng.standard_normal(int(0.004 * RATE)), 2500, 6000) * np.exp(-seconds(int(0.004 * RATE)) / 0.001)
        add(sparks, at, snap, rng.uniform(0.2, 1.0))
    out = peak(high(hum, 80), -10) + peak(whine, -16) + peak(sparks, -12)
    return faded(loudness(out), FADE, FADE)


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
    """A hand crank's ratchet: a soft knock of the handle, then the pawl clicking over two teeth."""
    n = int(0.25 * RATE)
    out = np.zeros(n)
    t = seconds(int(0.05 * RATE))
    add(out, 0.0, np.sin(2 * np.pi * 180 * t) * np.exp(-t / 0.025), 0.3)
    first = rng.uniform(0.005, 0.015)
    gap = rng.uniform(0.045, 0.07)
    for i, level in enumerate((1.0, 0.7)):
        click = ring(((1650, 0.012, 1.0), (2700, 0.008, 0.55), (4100, 0.005, 0.3), (6200, 0.003, 0.15)), rng, length=0.08)
        add(out, first + i * gap, click, level)
    return faded(peak(out, -3), 0.0, 0.02)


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


def write_event(name: str, files: list[str], parent: str, volume: float, pitch: float = 0.5, max_instance: int = 8) -> None:
    event = {
        "Layers": [
            {
                "Files": files,
                "Volume": 0,
                "RoundRobinHistorySize": 1 if len(files) > 1 else 0,
                "RandomSettings": {"MinPitch": -pitch, "MaxPitch": pitch, "MinVolume": -1, "MaxVolume": 0},
            }
        ],
        "Volume": volume,
        "MaxInstance": max_instance,
        "Parent": parent,
    }
    EVENTS.mkdir(parents=True, exist_ok=True)
    (EVENTS / f"{name}.json").write_text(json.dumps(event, indent=2) + "\n", encoding="utf-8", newline="\n")


def make(name: str, sound, variants: int, parent: str, volume: float, seed: int, pitch: float = 0.5, max_instance: int = 8) -> None:
    files = []
    for v in range(variants):
        rng = np.random.default_rng(seed * 100 + v)
        file = f"{SOUNDS}/{name}_{v + 1}.ogg"
        write_ogg(KINETIC / "Common" / file, sound(rng))
        files.append(file)
    write_event(f"SFX_Kinetic_{name}", files, parent, volume, pitch, max_instance)
    print(f"  SFX_Kinetic_{name}: {variants} file(s)")


def main() -> None:
    if shutil.which("ffmpeg") is None:
        raise SystemExit("ffmpeg isn't on the PATH")
    print("Kinetic sounds")
    make("Gears", gears, VARIANTS, "SFX_Attn_Quiet", -4, seed=1)
    make("Motor", motor, VARIANTS, "SFX_Attn_Quiet", -6, seed=2, pitch=0.2)
    make("Dynamo", dynamo, VARIANTS, "SFX_Attn_Quiet", -6, seed=3, pitch=0.2)
    make("Water_Wheel", water_wheel, VARIANTS, "SFX_Attn_Moderate", -2, seed=4)
    make("Crank", crank, 4, "SFX_Attn_Quiet", -6, seed=5, pitch=1.0, max_instance=4)


if __name__ == "__main__":
    main()
