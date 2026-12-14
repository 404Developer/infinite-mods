"""Short-lived intake sleeves for a Fluid Pump. Run python tools/art/pump_intake.py."""

import numpy as np

import build as b
from infinite_art import outline, pixel as px
from infinite_art.model import save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, FRAME, PEARL, TEAL

ROOT = b.CIRCUITRY
PARTICLES = ROOT / "Server/Particles/Infinite/Circuitry"
# Half-second redraws overlap briefly to avoid a gap between consecutive packets.
LIFE = .68


def sleeve(count, tip=False):
    """One face of the intake, eight texels wide at every length."""
    n = 32 * count
    pic = np.zeros((n, n, 4))
    for i in range(count):
        strip = pic[32 * i:32 * (i + 1), n // 2 - 4:n // 2 + 4]
        strip[:, :, 3] = 1
        for u, (ramp, tone) in enumerate(((FRAME, 0), (DEEP_TEAL, 3), (TEAL, 2), (TEAL, 1),
                                          (DEEP_TEAL, 2), (DEEP_TEAL, 1), (FRAME, 2), (FRAME, 0))):
            px.rect(strip, ramp, tone, u, 0, u, 31)
        for v in range(6, 30, 6):
            px.rect(strip, DEEP_TEAL, 0, 1, v, 6, v)
            px.rect(strip, TEAL, 3, 2, v + 1, 2, v + 2)
        for v, (ramp, tone) in enumerate(((FRAME, 0), (PEARL, 3), (PEARL, 1), (FRAME, 1))):
            px.rect(strip, ramp, tone, 0, v, 7, v)
        px.put(strip, FRAME, 2, 5, 2)
        if tip:
            px.rect(strip, FRAME, 0, 0, 19, 7, 31)
            px.rect(strip, AMBER, 3, 0, 20, 7, 20)
            px.rect(strip, AMBER, 1, 0, 21, 7, 21)
            for u in (1, 3, 5):
                px.rect(strip, FRAME, 4, u, 23, u, 28)
            px.rect(strip, PEARL, 2, 0, 30, 7, 30)
    return pic


def strainer():
    pic = np.zeros((32, 32, 4))
    pic[12:20, 12:20, 3] = 1
    px.rect(pic, FRAME, 0, 12, 12, 19, 19)
    for v in (13, 15, 17):
        px.rect(pic, FRAME, 3, 13, v, 18, v)
    return pic


def spawner(name, image, flat=False):
    size = image.shape[0]
    assert image[:, :, 3].sum() == (64 if flat else size * 8), name
    texture = f"Particles/Textures/Infinite/{name}.png"
    save_png(image, ROOT / "Common" / texture)
    # The same fixed planes used by the assembly guide, with an opaque mechanical surface.
    data = outline._spawner(texture, size / 32, flat)
    data["LightInfluence"] = 1
    data["ParticleLifeSpan"] = {"Min": LIFE, "Max": LIFE}
    data["Particle"]["FrameSize"] = {"Width": size, "Height": size}
    data["Particle"]["Animation"] = {"0": {"Opacity": 1}, "100": {"Opacity": 1}}
    write_json(PARTICLES / f"Spawners/{name}.particlespawner", data)


def build_pump_intake():
    end = "Circuitry_Intake_End"
    spawner(end, strainer(), flat=True)
    for section in (1, 2, 4, 8, "Tip"):
        tip = section == "Tip"
        count = 1 if tip else section
        name = f"Circuitry_Intake_{section}"
        spawner(name, sleeve(count, tip))
        planes = []
        for axis in ("X", "Z"):
            for offset in (-.125, .125):
                pos = {"X": 0, "Y": 0, "Z": 0}
                pos[axis] = offset
                side = {"SpawnerId": name, "PositionOffset": pos}
                if axis == "X":
                    side["RotationOffset"] = {"Yaw": 90}
                planes.append(side)
        if tip:
            planes.append({"SpawnerId": end, "PositionOffset": {"X": 0, "Y": -.5, "Z": 0}})
        write_json(PARTICLES / f"{name}.particlesystem", {
            "Spawners": planes,
            "LifeSpan": LIFE + .25,
            "BoundingRadius": count // 2 + 1,
        })


if __name__ == "__main__":
    build_pump_intake()
