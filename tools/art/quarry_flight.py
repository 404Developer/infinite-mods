"""Brief light effects for the Mining Laser's flying mirror and travelling beam front."""

import numpy as np

import build as b
from infinite_art.model import save_png, write_json
from infinite_art.particles import TEXTURES, span
from infinite_art.pixel import AMBER, CERAMIC, EMERALD, PEARL, TEAL, grid, off_palette

SIZE = 32
FRAMES = 8
PITCH = 2 * np.pi / 6
BLUE, CYAN, ICE, WHITE = TEAL(1), TEAL(2), TEAL(3), CERAMIC(5)

# A single centered sprite keeps the six teeth in register from every viewing direction.
_x, _y = grid(SIZE, SIZE)
U, V = _x - 15.5, _y - 15.5
R = np.hypot(U, V)
ANGLE = np.arctan2(V, U)


def _iris(t, closing):
    """Open a six-piece collar around the emerging mirror, then seat the returning pods in reverse."""
    image = np.zeros((SIZE, SIZE, 4))
    opening = 1 - t if closing else t
    # At a radius of twelve pixels the flash lines up with the 18/32 outer bezel.
    radius = 5 + 8 * (1 - (1 - opening) ** 1.4)
    turn = ANGLE - .65 * opening
    sector = (turn + PITCH / 2) % PITCH - PITCH / 2
    gold = np.cos(3 * turn) > 0
    band = R - radius
    arc = abs(sector) < .41 - .18 * opening
    image[(abs(band) < 2.6) & arc & (R < 15)] = (*BLUE, .20)
    image[(abs(band) < 1.6) & arc] = (*CYAN, .66)
    image[(abs(band) < .88) & arc] = (*ICE, .97)
    image[(abs(band) < .8) & arc & (sector < -.06)] = (*WHITE, 1)
    # Alternating pearl and amber tabs follow the teeth of the machine's focusing ring.
    tabs = (abs(sector) * radius < 1.12) & (band > .25) & (band < 2.9) & (R < 15)
    image[tabs] = (*PEARL(4), 1)
    image[tabs & gold] = (*AMBER(3), 1)
    # A second, slower ring trails the first. Its last points turn green at docking.
    inner = abs(R - radius * .66) < .76
    image[inner & ~arc] = (*(EMERALD(3) if closing else ICE), .84)
    if closing:
        image[(R < 4 * t) & (abs(U) + abs(V) < 4)] = (*EMERALD(2), .66)
        image[R < 1.8 * t] = (*EMERALD(4), 1)
    return image


def _pulse(image, strength, reach):
    """Bright central spot and a narrow horizontal glint, with a shorter vertical reflection."""
    tip = abs(U) + 4 * abs(V)
    cross = abs(V) + 3 * abs(U)
    image[R < 3 + strength * 5] = (*CYAN, .24)
    image[(tip < reach + 3) | (cross < .66 * reach + 2)] = (*CYAN, .56)
    image[(tip <= reach) | (cross <= .66 * reach) | (R <= 2 + strength * 2)] = (*ICE, .98)
    image[(tip < reach * .64) | (cross <= reach * .45) | (R <= 1 + strength * 1.6)] = (*WHITE, 1)


def _charge(t):
    """Six filaments converge on a two-pixel white core as the beam leaves the glass."""
    image = np.zeros((SIZE, SIZE, 4))
    # The peak comes early enough to meet the first advancing ray.
    power = max(0, 1 - abs(t - .3) * 1.6)
    _pulse(image, power, 3 + 11 * power)
    spiral = (ANGLE - .9 * t + .038 * R + PITCH / 2) % PITCH - PITCH / 2
    lead = 1.5 + 9 * (1 - t) ** 2
    distance = R - lead
    trail = (distance >= 0) & (distance < 4.3) & (R < 15)
    image[trail & (abs(spiral) * R < 2.2)] = (*BLUE, .32)
    image[trail & (abs(spiral) * R < 1.1)] = (*CYAN, .9)
    image[trail & (abs(spiral) * R < 1.1) & (distance < 2)] = (*ICE, 1)
    image[trail & (abs(spiral) * R < .86) & (distance < 1)] = (*WHITE, 1)
    return image


def _focus(t):
    """A compact flash and four separating arcs where the moving light meets a prism lens."""
    image = np.zeros((SIZE, SIZE, 4))
    _pulse(image, 1 - t, 14 - 9 * t)
    ring = abs(R - (4 + 10 * t))
    arcs = (np.minimum(abs(U), abs(V)) > 1 + 4 * t) & (R < 15)
    image[arcs & (ring < 1.55)] = (*CYAN, .49)
    image[arcs & (ring < .72)] = (*ICE, .94)
    image[arcs & (ring < .72) & (abs(abs(U) - abs(V)) < 1)] = (*WHITE, 1)
    return image


def _burst(name, draw, width, seconds, opacity):
    """Animate one sprite in place. Only the server moves the prism and the two beam endpoints."""
    sheet = np.vstack([draw(i / (FRAMES - 1)) for i in range(FRAMES)])
    assert off_palette(sheet, (TEAL, PEARL, AMBER, EMERALD, CERAMIC)) == 0
    assert len(opacity) == FRAMES and sheet.shape == (FRAMES * SIZE, SIZE, 4)
    frames = sheet.reshape(FRAMES, SIZE, SIZE, 4)
    assert not frames[:, (0, -1), :, 3].any() and not frames[:, :, (0, -1), 3].any(), name
    texture = TEXTURES + name + ".png"
    save_png(sheet, b.CIRCUITRY / "Common" / texture)
    keys = {str(round(i * 100 / FRAMES)): {"FrameIndex": span(i, i), "Opacity": alpha}
            for i, alpha in enumerate(opacity)}
    keys["100"] = {"Opacity": 0}
    folder = b.CIRCUITRY / "Server/Particles/Infinite/Circuitry"
    write_json(folder / "Spawners" / f"{name}.particlespawner", {
        "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard",
        "ParticleRotateWithSpawner": False, "LinearFiltering": False, "LightInfluence": 0,
        "SpawnBurst": True, "SpawnRate": span(30, 30), "TotalParticles": span(1, 1),
        "MaxConcurrentParticles": 1, "ParticleLifeSpan": span(seconds, seconds),
        "Particle": {
            "Texture": texture, "FrameSize": {"Width": SIZE, "Height": SIZE},
            "ScaleRatioConstraint": "OneToOne", "UVOption": "None", "SoftParticles": "Disable",
            "InitialAnimationFrame": {"Scale": {"X": span(width, width)}, "Opacity": 1, "FrameIndex": span(0, 0)},
            "Animation": keys,
        },
    })
    write_json(folder / f"{name}.particlesystem", {
        "Spawners": [{"SpawnerId": name, "FixedRotation": True}],
        "LifeSpan": .27, "BoundingRadius": 1, "CullDistance": 130,
    })


def build_quarry_flight():
    _burst("Circuitry_Quarry_Launch", lambda t: _iris(t, False), .75, .2, (.8, 1, 1, .96, .84, .7, .5, .26))
    # Two bright texels here align with six white texels on the .22-block mining beam.
    _burst("Circuitry_Quarry_Charge", _charge, .66, .16, (.72, 1, 1, .96, .86, .74, .52, .33))
    _burst("Circuitry_Quarry_Focus", _focus, .44, .13, (1, 1, .93, .79, .64, .5, .36, .22))
    _burst("Circuitry_Quarry_Stow", lambda t: _iris(t, True), .75, .2, (.36, .58, .8, .95, 1, 1, .88, .54))


if __name__ == "__main__":
    build_quarry_flight()
