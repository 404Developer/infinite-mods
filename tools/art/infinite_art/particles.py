"""The particles of a fan's stream of air, as the game reads them.

Air going any of the six ways shows as wisps that drift a little way that way, swelling and fading.
Past water, fire or lava the wisps look like what the air has taken up there, and now and then
carry something with them: drops of water, soot, or glowing embers. Each wisp comes in all six
ways, alike but for its way; what they carry falls or rises whichever way the air goes.

The game multiplies the size and opacity each frame of an animation gives by those of the
particle's first frame, so that one is full size and fully seen; and it shows no particle picture
whose sides aren't a multiple of 32 pixels, so the pictures' frames are 32 pixels.
"""

from __future__ import annotations

from pathlib import Path

from .model import write_json
from .pixel import BRASS, GRAPHITE, RED, TEAL

# The ways air goes, as the fan code names them, and which way each is in the world.
WAYS = {"East": (1, 0, 0), "West": (-1, 0, 0), "Up": (0, 1, 0), "Down": (0, -1, 0), "South": (0, 0, 1), "North": (0, 0, -1)}
# How hard a wisp is pushed the way the air goes, in blocks a second each second.
PUSH = 5
TEXTURES = "Particles/Textures/Infinite/"

# How each kind of wisp looks: its texture and the size of each of its frames, how much the light
# where it is shows on it (none: it glows), how long it lasts, its colour from first to last, how
# solid it looks as it swells and as it fades, how big it starts and how much it swells, and how
# fast it rises as it goes.
# Sizes are in blocks, whatever the size of the picture.
AIR = dict(texture="Kinetic_Air.png", frame=32, light=1, life=(0.6, 0.7), color=("#f4f1ea", "#f4f1ea"),
           opacity=(0.6, 0.45), scale=(0.32, 0.4), grow=(1.4, 1.6), rise=0)
LOOKS = {
    "Air": (AIR, None),
    "Washing": (dict(AIR, color=(TEAL.hex[3], TEAL.hex[2]), opacity=(0.9, 0.7)), "Kinetic_Fan_Drops"),
    "Cooking": (dict(AIR, texture="Kinetic_Smoke.png", life=(0.7, 0.9), color=(GRAPHITE.hex[4], GRAPHITE.hex[2]),
                     opacity=(0.75, 0.55), scale=(0.28, 0.36), grow=(1.6, 2.0), rise=0.8), "Kinetic_Fan_Soot"),
    "Smelting": (dict(AIR, light=0, color=(BRASS.hex[4], RED.hex[3]), opacity=(0.8, 0.6)), "Kinetic_Fan_Glow"),
}


def span(least, most):
    return {"Min": least, "Max": most}


def wisp(way: tuple[int, int, int], look: dict) -> dict:
    """A wisp of air: it drifts out a little way, the way the air goes, swelling and fading."""
    x, y, z = way
    return {
        "RenderMode": "BlendLinear",
        "ParticleRotationInfluence": "Billboard",
        "LinearFiltering": False,
        "LightInfluence": look["light"],
        "ParticleRotateWithSpawner": False,
        "MaxConcurrentParticles": 2,
        "ParticleLifeSpan": span(*look["life"]),
        "SpawnRate": span(30, 30),
        "TotalParticles": span(1, 2),
        "InitialVelocity": {"Speed": span(0.3, 0.5), "Yaw": span(-180, 180), "Pitch": span(-90, 90)},
        "EmitOffset": {"X": span(0, 0.05), "Y": span(0, 0.05), "Z": span(0, 0.05)},
        "Attractors": [{
            "Position": {"X": 0, "Y": 0, "Z": 0},
            "Radius": 0,
            "DampingMultiplier": {"X": 1, "Y": 1, "Z": 1},
            "LinearAcceleration": {"X": PUSH * x, "Y": PUSH * y + look["rise"], "Z": PUSH * z},
        }],
        "Particle": {
            "Texture": TEXTURES + look["texture"],
            "FrameSize": {"Width": look["frame"], "Height": look["frame"]},
            "ScaleRatioConstraint": "OneToOne",
            "UVOption": "RandomFlipU",
            "Animation": {
                "0": {"FrameIndex": span(0, 3), "Opacity": 0, "Color": look["color"][0], "Scale": {"X": span(1, 1)}},
                "25": {"Opacity": look["opacity"][0]},
                "70": {"Opacity": look["opacity"][1]},
                "100": {"Opacity": 0, "Color": look["color"][1], "Scale": {"X": span(*look["grow"])}},
            },
            "InitialAnimationFrame": {"Scale": {"X": span(*look["scale"])}, "Opacity": 1, "Color": look["color"][0], "FrameIndex": span(0, 3)},
        },
    }


def carried(texture: str, frame: int, light: int, life: tuple, count: tuple, speed: tuple, pitch: tuple, rise: float,
            opacity: tuple, scale: tuple, grow: tuple = (1, 1), color: tuple | None = None) -> dict:
    """Something a wisp carries with it, now and then: none, or a few, each time a wisp is shown."""
    first = {"FrameIndex": span(0, 3), "Opacity": opacity[0]}
    last = {"Opacity": 0, "Scale": {"X": span(*grow)}}
    if color:
        first["Color"] = color[0]
        last["Color"] = color[1]
    start = {"Scale": {"X": span(*scale)}, "Opacity": 1, "FrameIndex": span(0, 3)}
    if color:
        start["Color"] = color[0]
    return {
        "RenderMode": "BlendLinear",
        "ParticleRotationInfluence": "Billboard",
        "LinearFiltering": False,
        "LightInfluence": light,
        "ParticleRotateWithSpawner": False,
        "MaxConcurrentParticles": count[1],
        "ParticleLifeSpan": span(*life),
        "SpawnRate": span(30, 30),
        "TotalParticles": span(*count),
        "InitialVelocity": {"Speed": span(*speed), "Yaw": span(-180, 180), "Pitch": span(*pitch)},
        "EmitOffset": {"X": span(0, 0.1), "Y": span(0, 0.05), "Z": span(0, 0.1)},
        "Attractors": [{"LinearAcceleration": {"X": 0, "Y": rise, "Z": 0}}],
        "Particle": {
            "Texture": TEXTURES + texture,
            "FrameSize": {"Width": frame, "Height": frame},
            "ScaleRatioConstraint": "OneToOne",
            "UVOption": "RandomFlipU",
            "Animation": {"0": first, "60": {"Opacity": opacity[1]}, "100": last},
            "InitialAnimationFrame": start,
        },
    }


# What wisps carry past water, fire and lava: drops that fall; soot and embers that rise.
CARRIED = {
    "Kinetic_Fan_Drops": carried("Kinetic_Drops.png", 32, 1, life=(0.35, 0.55), count=(0, 1), speed=(0.8, 1.4), pitch=(30, 80),
                                 rise=-9, opacity=(1, 1), scale=(0.45, 0.55)),
    "Kinetic_Fan_Soot": carried("Kinetic_Smoke.png", 32, 1, life=(1.0, 1.4), count=(0, 1), speed=(0.2, 0.35), pitch=(70, 110),
                                rise=0.7, opacity=(0.55, 0.4), scale=(0.35, 0.45), grow=(2.0, 2.4),
                                color=(GRAPHITE.hex[3], GRAPHITE.hex[1])),
    "Kinetic_Fan_Glow": carried("Kinetic_Sparks.png", 32, 0, life=(0.4, 0.7), count=(0, 2), speed=(0.4, 0.9), pitch=(50, 130),
                                rise=0.8, opacity=(1, 1), scale=(0.6, 0.8)),
}


def write_fan_particles(resources: Path) -> list[str]:
    """Writes the stream's particles into a mod's resources; returns the names of their systems."""
    folder = resources / "Server/Particles/Infinite/Kinetic"
    systems = []
    for name, spawner in CARRIED.items():
        write_json(folder / "Spawners" / f"{name}.particlespawner", spawner)
    for kind, (look, extra) in LOOKS.items():
        for way, vector in WAYS.items():
            name = f"Kinetic_Fan_{kind}_{way}"
            write_json(folder / "Spawners" / f"{name}.particlespawner", wisp(vector, look))
            spawners = [{"SpawnerId": name, "FixedRotation": True}]
            if extra:
                spawners.append({"SpawnerId": extra, "FixedRotation": True})
            write_json(folder / f"{name}.particlesystem", {"Spawners": spawners, "CullDistance": 60})
            systems.append(name)
    return systems
