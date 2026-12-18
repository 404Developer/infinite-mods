"""The particles of a fan's stream of air, and of what it treats, as the game reads them.

Air going any of the six ways shows as small wisps of specks, which it carries along: fast out of
the fan, slower as it gives out, at one of three paces, which the fan picks by where each wisp is.
Past water, fire or lava the wisps look like what the air has taken up there, and now and then
carry something with them: drops of water, soot, or flames and glowing bits. What's being treated
in the air puffs as it is: a splash of water, a puff of smoke, or dark smoke over lava.

The game multiplies the size and opacity each frame of an animation gives by those of the
particle's first frame; and it shows no particle picture whose sides aren't a multiple of 32
pixels, so the pictures' frames are 32 pixels. Sizes are in blocks, whatever the picture's size.
"""

from __future__ import annotations

from pathlib import Path

from .model import write_json
from .pixel import GRAPHITE, PEARL, RED, TEAL

# The ways air goes, as the fan code names them, and which way each is in the world.
WAYS = {"East": (1, 0, 0), "West": (-1, 0, 0), "Up": (0, 1, 0), "Down": (0, -1, 0), "South": (0, 0, 1), "North": (0, 0, -1)}
# How fast the air carries a wisp, in blocks a second, and how long it lasts, at each of its
# paces. The fan code knows how far each goes, at most: these times the longest they last.
PACES = {"Fast": (6.0, (0.4, 0.5)), "Mid": (3.5, (0.45, 0.55)), "Slow": (1.5, (0.5, 0.6))}
# How fast what a wisp carries goes with the air, in blocks a second.
DRIFT = 1.0
TEXTURES = "Particles/Textures/Infinite/"
FOLDER = "Server/Particles/Infinite/Kinetic"

# How each kind of wisp looks: its colour from first to last, how solid it is, how much the light
# where it is shows on it (none: it glows), its frames, from first to last, and what it carries.
# Plain air thins out as it goes; air that's taken something up flickers between its thick frames.
LOOKS = {
    "Air": dict(color=(PEARL.hex[4], PEARL.hex[3]), opacity=0.4, light=1, frames=((0, 1), (1, 2), (2, 3)), carries=()),
    "Washing": dict(color=(TEAL.hex[2], TEAL.hex[1]), opacity=1.0, light=1, frames=((0, 2), (0, 2), (0, 2)),
                    carries=("Drops",)),
    "Cooking": dict(color=(GRAPHITE.hex[3], GRAPHITE.hex[0]), opacity=0.95, light=1, frames=((0, 2), (0, 2), (0, 2)),
                    carries=("Soot",)),
    "Smelting": dict(color=(RED.hex[3], RED.hex[4]), opacity=0.6, light=1, frames=((0, 2), (0, 2), (0, 2)),
                     carries=("Flame", "Ember")),
}


def span(least, most):
    return {"Min": least, "Max": most}


def vector(way, speed, y=0.0):
    x, up, z = way
    return {"X": speed * x, "Y": speed * up + y, "Z": speed * z}


def spawner(texture, light, life, count, frames, start, animation, attractor, speed=(0, 0), pitch=(-90, 90),
            collide=False, spread=0.05) -> dict:
    """A spawner of a few particles at once, as the game reads it."""
    data = {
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
        "EmitOffset": {"X": span(0, spread), "Y": span(0, spread), "Z": span(0, spread)},
        "Attractors": [attractor],
        "Particle": {
            "Texture": TEXTURES + texture,
            "FrameSize": {"Width": 32, "Height": 32},
            "ScaleRatioConstraint": "OneToOne",
            "UVOption": "RandomFlipU",
            "Animation": animation,
            "InitialAnimationFrame": dict(start, FrameIndex=span(*frames)),
        },
    }
    if collide:
        # Like air, it stops at what's solid.
        data["ParticleCollision"] = {"BlockType": "Solid", "Action": "Expire"}
    return data


def wisp(way, pace, look) -> dict:
    """A wisp of air, carried along the way the air goes at a pace, of a size, shown and gone quickly."""
    speed, life = PACES[pace]
    first, middle, last = look["frames"]
    return spawner(
        "Kinetic_Air.png", look["light"], life, (1, 2), first,
        start={"Scale": {"X": span(0.18, 0.26)}, "Opacity": look["opacity"], "Color": look["color"][0]},
        animation={
            "0": {"FrameIndex": span(*first), "Opacity": 0, "Color": look["color"][0]},
            "10": {"Opacity": 1},
            "40": {"FrameIndex": span(*middle)},
            "70": {"FrameIndex": span(*last)},
            "85": {"Opacity": 1},
            "100": {"Opacity": 0, "Color": look["color"][1]},
        },
        attractor={"LinearImpulse": vector(WAYS[way], speed)},
        collide=True,
    )


def carried(kind, way) -> dict:
    """Something a wisp carries now and then, going a little way with the air: none, or one."""
    along = WAYS[way]
    if kind == "Drops":
        # Water, falling as it goes.
        return spawner("Kinetic_Drops.png", 1, (0.35, 0.5), (0, 1), (0, 3),
                       start={"Scale": {"X": span(0.3, 0.36)}, "Opacity": 1},
                       animation={"0": {"Opacity": 1}, "70": {"Opacity": 1}, "100": {"Opacity": 0}},
                       attractor={"LinearImpulse": vector(along, DRIFT), "LinearAcceleration": {"X": 0, "Y": -9, "Z": 0}},
                       collide=True)
    if kind == "Soot":
        # A little dark smoke, rising.
        return spawner("Kinetic_Smoke.png", 1, (0.7, 1.0), (0, 1), (0, 3),
                       start={"Scale": {"X": span(0.12, 0.16)}, "Opacity": 0.7, "Color": GRAPHITE.hex[3]},
                       animation={"0": {"Opacity": 0, "Color": GRAPHITE.hex[3]}, "15": {"Opacity": 1}, "60": {"Opacity": 0.8},
                                  "100": {"Opacity": 0, "Color": GRAPHITE.hex[1], "Scale": {"X": span(1.4, 1.6)}}},
                       attractor={"LinearImpulse": vector(along, DRIFT, 0.5)})
    if kind == "Flame":
        # A small flame, rising and dying down.
        return spawner("Kinetic_Flame.png", 0, (0.4, 0.6), (0, 1), (0, 1),
                       start={"Scale": {"X": span(0.22, 0.28)}, "Opacity": 1},
                       animation={"0": {"FrameIndex": span(0, 1)}, "50": {"FrameIndex": span(1, 2)},
                                  "80": {"FrameIndex": span(3, 3), "Opacity": 1},
                                  "100": {"Opacity": 0, "Scale": {"X": span(0.6, 0.7)}}},
                       attractor={"LinearImpulse": vector(along, DRIFT, 0.4)})
    # A glowing bit, thrown up and falling back.
    return spawner("Kinetic_Sparks.png", 0, (0.5, 0.8), (0, 1), (0, 3),
                   start={"Scale": {"X": span(0.4, 0.5)}, "Opacity": 1},
                   animation={"0": {"Opacity": 1}, "70": {"Opacity": 1}, "100": {"Opacity": 0}},
                   attractor={"LinearImpulse": vector(along, DRIFT), "LinearAcceleration": {"X": 0, "Y": -7, "Z": 0}},
                   speed=(1.5, 2.5), pitch=(60, 90), collide=True)


# What's being treated puffs, now and then, just over it: each its spawners and their look.
PUFFS = {
    # Tiny drops of water thrown up, and a little white splash.
    "Kinetic_Fan_Wash": {
        "Kinetic_Fan_Wash_Drops": spawner(
            "Kinetic_Drops.png", 1, (0.4, 0.6), (1, 2), (0, 3),
            start={"Scale": {"X": span(0.24, 0.3)}, "Opacity": 1},
            animation={"0": {"Opacity": 1}, "70": {"Opacity": 1}, "100": {"Opacity": 0}},
            attractor={"LinearAcceleration": {"X": 0, "Y": -9, "Z": 0}},
            speed=(1.5, 2.2), pitch=(60, 90)),
        "Kinetic_Fan_Wash_Splash": spawner(
            "Kinetic_Smoke.png", 1, (0.3, 0.45), (1, 1), (0, 3),
            start={"Scale": {"X": span(0.1, 0.14)}, "Opacity": 0.85, "Color": PEARL.hex[4]},
            animation={"0": {"Opacity": 1, "Color": PEARL.hex[4]}, "50": {"Opacity": 0.8},
                       "100": {"Opacity": 0, "Color": PEARL.hex[2], "Scale": {"X": span(1.3, 1.4)}}},
            attractor={"LinearImpulse": {"X": 0, "Y": 0.5, "Z": 0}}),
    },
    # A puff of white smoke, rising and thinning.
    "Kinetic_Fan_Smoke": {
        "Kinetic_Fan_Smoke": spawner(
            "Kinetic_Smoke.png", 1, (0.45, 0.7), (1, 1), (0, 3),
            start={"Scale": {"X": span(0.18, 0.24)}, "Opacity": 0.9, "Color": PEARL.hex[4]},
            animation={"0": {"Opacity": 0, "Color": PEARL.hex[4]}, "10": {"Opacity": 1}, "50": {"Opacity": 0.85},
                       "100": {"Opacity": 0, "Color": PEARL.hex[1], "Scale": {"X": span(1.3, 1.5)}}},
            attractor={"LinearImpulse": {"X": 0, "Y": 1.2, "Z": 0}}),
    },
    # Dark smoke, rising and spreading.
    "Kinetic_Fan_Blast": {
        "Kinetic_Fan_Blast": spawner(
            "Kinetic_Smoke.png", 1, (0.8, 1.1), (1, 1), (0, 3),
            start={"Scale": {"X": span(0.22, 0.28)}, "Opacity": 0.85, "Color": GRAPHITE.hex[4]},
            animation={"0": {"Opacity": 0, "Color": GRAPHITE.hex[4]}, "10": {"Opacity": 1}, "50": {"Opacity": 0.85},
                       "100": {"Opacity": 0, "Color": GRAPHITE.hex[2], "Scale": {"X": span(1.4, 1.6)}}},
            attractor={"LinearImpulse": {"X": 0, "Y": 1.2, "Z": 0}}),
    },
}


def write_placement_arrows(resources: Path) -> None:
    """A small amber arrow that advances toward the next part. Keep the points in world space."""
    folder = resources / FOLDER
    name = "Kinetic_Placement"
    dot = spawner("Kinetic_Sparks.png", 0, (.29, .29), (1, 1), (0, 0),
                  start={"Scale": {"X": span(.43, .43)}, "Opacity": 1},
                  animation={"0": {"Opacity": .68}, "15": {"Opacity": 1},
                             "76": {"Opacity": 1}, "100": {"Opacity": 0}},
                  attractor={"LinearAcceleration": vector((0, 0, 0), 0)}, spread=0)
    write_json(folder / "Spawners" / f"{name}.particlespawner", dot)
    for way, direction in WAYS.items():
        points = []

        def point(along, across, radius):
            offset = {axis: round(a * along + b * radius, 4)
                      for axis, a, b in zip("XYZ", direction, across)}
            points.append({"SpawnerId": name, "FixedRotation": True, "PositionOffset": offset,
                           "StartDelay": round((along + .35) * .12, 4)})

        for i in range(11):
            point(-.35 + .07 * i, (0, 0, 0), 0)
        # Two perpendicular chevrons read from either side of a shaft or a vertical pole.
        for side in WAYS.values():
            if sum(a * b for a, b in zip(direction, side)) == 0:
                for i in range(1, 4):
                    point(.35 - i * .055, side, i * .055)
        write_json(folder / f"{name}_{way}.particlesystem",
                   {"Spawners": points, "CullDistance": 80, "BoundingRadius": .8})


def write_drive_particles(resources: Path) -> None:
    """Two fading trails around a positive rotation axis, in a single packet per part."""
    from math import cos, sin, tau
    write_placement_arrows(resources)
    folder = resources / FOLDER

    for name, colour in (("Kinetic_Overload", "#6B3A32"), ("Kinetic_Recovery", "#F6F7EC")):
        smoke = name == "Kinetic_Overload"
        cloud = spawner("Kinetic_Smoke.png", .5, (.43, .72) if smoke else (.22, .37), (4, 4) if smoke else (9, 9), (0, 3),
                        start={"Scale": {"X": span(.31, .48)}, "Color": colour, "Opacity": .85},
                        animation={"0": {"Opacity": 1}, "50": {"Opacity": .8}, "100": {"Opacity": 0}},
                        attractor={"LinearAcceleration": vector((0, 1, 0), .55)},
                        speed=(.35, .86) if smoke else (1.9, 2.5), pitch=(50, 90) if smoke else (-75, 75), spread=.18)
        cloud["SpawnRate"] = span(180, 180)
        write_json(folder / "Spawners" / f"{name}.particlespawner", cloud)
        spawners = [{"SpawnerId": name, "FixedRotation": True, "PositionOffset": {"Y": .52 if smoke else 0}}]
        if smoke:
            # A translucent wash over each face leaves the stopped mechanism and its fitted parts visible.
            warning = spawner("Kinetic_Smoke.png", 0, (.56, .64), (1, 1), (0, 3),
                              start={"Scale": {"X": span(.94, 1.04)}, "Color": "#FF4527", "Opacity": .42},
                              animation={"0": {"Opacity": .9}, "40": {"Opacity": 1}, "100": {"Opacity": 0}},
                              attractor={"LinearAcceleration": vector((0, 0, 0), 0)}, spread=0)
            write_json(folder / "Spawners" / "Kinetic_Overload_Glow.particlespawner", warning)
            spawners.extend({"SpawnerId": "Kinetic_Overload_Glow", "FixedRotation": True,
                             "PositionOffset": vector(way, .53)} for way in WAYS.values())
        write_json(folder / f"{name}.particlesystem", {"Spawners": spawners, "CullDistance": 32, "BoundingRadius": 1.8})

    for tier, colour, duration in (("Slow", "#88E49F", .65), ("Moderate", "#6AD9FF", .43), ("Fast", "#FFC15D", .28)):
        name = "Kinetic_Ring_" + tier
        dot = spawner("Kinetic_Sparks.png", 0, (.16, .16), (1, 1), (0, 3),
                      start={"Scale": {"X": span(.12, .14)}, "Color": colour, "Opacity": 1},
                      animation={"0": {"Opacity": 1}, "30": {"Opacity": .95}, "100": {"Opacity": 0}},
                      attractor={"LinearAcceleration": vector((0, 0, 0), 0)}, spread=0)
        write_json(folder / "Spawners" / f"{name}.particlespawner", dot)
        for way, (x, y, z) in WAYS.items():
            # u and v span the plane perpendicular to the axle. v = axis cross u.
            u = (1, 0, 0) if y else (0, 1, 0)
            v = (0, 0, -y) if y else (-z, 0, x)
            trail = []
            for i in range(24):
                angle = tau * i / 24
                offset = {axis: round(.75 * (a * cos(angle) + b * sin(angle)), 4)
                          for axis, a, b in zip("XYZ", u, v)}
                trail.append({"SpawnerId": name, "FixedRotation": True, "PositionOffset": offset,
                              "StartDelay": round(duration * (i % 12) / 12, 4)})
            write_json(folder / f"{name}_{way}.particlesystem",
                       {"Spawners": trail, "CullDistance": 32, "BoundingRadius": 1.1})


def write_liquid_splashes(resources: Path) -> None:
    """One short, gravity-driven burst per measured liquid exchange."""
    folder = resources / FOLDER
    for style, colour in (("Water", "#D3FFFF"), ("Cream", "#FFF9DB"), ("Amber", "#FFD673"), ("Ember", "#FFA43A")):
        name = "Kinetic_Splash_" + style
        fire = style == "Ember"
        data = spawner(
            "Kinetic_Sparks.png" if fire else "Kinetic_Drops.png", 0 if fire else 1,
            (0.19, 0.38), (20, 20), (0, 3),
            start={"Scale": {"X": span(0.09, 0.17)}, "Color": colour, "Opacity": 1},
            animation={"0": {"Opacity": 1}, "62": {"Opacity": 1}, "100": {"Opacity": 0}},
            attractor={"LinearAcceleration": {"X": 0, "Y": -10, "Z": 0}},
            speed=(0.9, 2.1), pitch=(25, 80), spread=0.11)
        data["SpawnRate"] = span(240, 240)
        write_json(folder / "Spawners" / f"{name}.particlespawner", data)
        write_json(folder / f"{name}.particlesystem",
                   {"Spawners": [{"SpawnerId": name, "FixedRotation": True}], "CullDistance": 36})


def write_fan_particles(resources: Path) -> list[str]:
    """Writes the fan's particles into a mod's resources, in place of all it had; returns the
    names of their systems."""
    folder = resources / FOLDER
    for old in list(folder.glob("Kinetic_Fan_*.particlesystem")) + list(folder.glob("Spawners/Kinetic_Fan_*.particlespawner")):
        old.unlink()
    systems = []

    def system(name, spawners):
        write_json(folder / f"{name}.particlesystem", {
            "Spawners": [{"SpawnerId": each, "FixedRotation": True} for each in spawners], "CullDistance": 60})
        systems.append(name)

    for way in WAYS:
        for kind in ("Drops", "Soot", "Flame", "Ember"):
            write_json(folder / "Spawners" / f"Kinetic_Fan_{kind}_{way}.particlespawner", carried(kind, way))
        for kind, look in LOOKS.items():
            for pace in PACES:
                name = f"Kinetic_Fan_{kind}_{way}_{pace}"
                write_json(folder / "Spawners" / f"{name}.particlespawner", wisp(way, pace, look))
                system(name, [name] + [f"Kinetic_Fan_{each}_{way}" for each in look["carries"]])
    for name, spawners in PUFFS.items():
        for each, data in spawners.items():
            write_json(folder / "Spawners" / f"{each}.particlespawner", data)
        system(name, list(spawners))
    return systems
