"""Rolling gear for the two broad railways. Dimensions are in 32nds of a block."""

import numpy as np

import build as b
import rail_fittings as fit
import railway as rail
import standard_rail
from infinite_art import pixel as px, shapes as sh
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL
from railway import SIGNS, part

# The axle is 7 above the rail. Its guide and the ornamental rim pass down
# either side of the head and must stay inside radius 8 even at the corners.
GUIDE = ((1, 7.875), (4, 6.9), (6, 5.125), (7.875, 1))
TYRE = ((1.125, 6.9), (3.375, 6.125), (5.625, 4.125), (6.85, 1.4))
RIM = ((1, 7.875), (3, 7.125), (5, 6.125), (6, 5), (7, 3.5), (7.875, 1))


@b.painter
def flywheel(face, w, h, seed, offset, width, depth):
    """A bright rolled edge, dark spoke pockets and a timing mark opposite the weight."""
    x, row = px.grid(w, h)
    u = offset + ((x + .5) / w - .5) * width
    v = ((row + .5) / h - .5) * depth
    radius = np.hypot(u, v)
    angle = np.arctan2(u, v)
    spoke = np.cos(8 * angle)
    img = px.image(BRASS, np.where(u + v < 0, 4, 3))
    img[radius < 6.4, :3] = BRASS(1)
    img[radius < 5.8, :3] = GRAPHITE(0)
    img[(radius < 5.8) & (spoke > -.1), :3] = RED(1)
    img[(radius < 5.8) & (spoke > .4), :3] = RED(3)
    img[(v < -5.5) & (np.abs(u) < 1), :3] = IVORY(3)
    img[radius < 3.25, :3] = RED(2)
    img[radius < 2.55, :3] = GRAPHITE(2)
    return img


@b.painter
def hub(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 0)
    px.raised(img, BRASS, 0, 0, w - 1, h - 1, 4, 2)
    px.rivet(img, w // 2 - 1, h // 2 - 1, STEEL)
    return img


def wheelset(standard):
    """A display spins about X. The crankpin and cast counterweight turn with both tyres."""
    b._made[0] = 94200
    t = standard_rail.HALF_GAUGE if standard else fit.TREAD_CENTER
    pieces = [part("Sleeve", fit.ORIGIN, (5, 4, 4), GRAPHITE)]
    for s in SIGNS:
        pieces.extend([
            part("Collar", (s * 3.5, 0, 0), (2, 4, 4), BRASS),
            part("Shaft", (s * t / 2, 0, 0), (t - 9, 3, 3), STEEL),
        ])
        pieces.append(sh.standing("Wheel", fit.ORIGIN, "-X" if s < 0 else "+X", [
            *fit.wheel_band("Flange", t - 4.5, t - 2.5, GUIDE),
            *fit.wheel_band("Tyre", t - 2.5, t + 2.5, TYRE),
            *fit.wheel_band("Flywheel", t + 2.5, t + 3.5, RIM, spokes=flywheel),
            part("Boss", (0, t + 4, 0), (4, 1, 4), BRASS, top=hub()),
            part("Balance", (0, t + 4, 4.5), (6, 1, 3), RED),
            part("Crankpin", (0, t + 4, -4), (2, 1, 2), IVORY),
        ]))
    return pieces


@b.painter
def coils(face, w, h, seed):
    """Two sprung copper coils on a graphite bed with a steel retaining strap."""
    x, y = px.grid(w, h)
    edge = np.minimum(x, w - 1 - x)
    img = px.fill(w, h, GRAPHITE, 0)
    wire = (edge >= 1) & (edge <= 4) & ((y + (edge <= 2)) % 2 == 0)
    img[wire, :3] = COPPER(2)
    img[wire & (edge == 2), :3] = BRASS(4)
    return img


@b.painter
def socket(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 0)
    px.raised(img, STEEL, 0, 0, w - 1, h - 1, 4, 1)
    for x in (1, w - 3):
        px.rivet(img, x, 2)
    return img


def frame(bogie, standard):
    """Axles at local Y3, hitch at Y13 and flat deck at Y20. The display starts at rail base +8."""
    b._made[0] = 94600 if bogie else 95200
    enamel = COBALT if bogie else RED
    t = standard_rail.HALF_GAUGE if standard else fit.TREAD_CENTER
    clamp = 28 if standard else 36
    deck = 30 if standard else 37
    beam = t - 6
    parts = [
        part("Keel", (0, 9, 0), (10, 4, 26), GRAPHITE),
        part("Bolster", (0, 14, 0), (2 * (clamp - 8), 6, 26), enamel),
        part("PivotBed" if bogie else "CartBed", (0, 19, 0), (34, 2, 26), STEEL if bogie else COPPER,
             top=fit.kingpin() if bogie else rail.planking()),
        *sh.slab("Saddle", sh.rounded(2 * deck, 30, (3, 2, 1)), 17, 18, b.metal(enamel)),
    ]
    for s in SIGNS:
        z = fit.AXLE_SPACING * s
        lamp = IVORY if s > 0 else RED
        parts += [
            part("Crossbeam", (0, 6.5, z), (2 * beam, 1, 10), STEEL),
            part("Buffer", (0, 13, 14 * s), (2 * beam, 6, 2), enamel,
                 front=fit.beam_face(enamel), back=fit.beam_face(enamel)),
            part("Hitch", (0, 13, 15.5 * s), (10, 6, 1), GRAPHITE, front=socket(), back=socket()),
            part("Trim", (0, 16.5, 14 * s), (2 * t, 1, 2), BRASS),
            part("Sill", (0, 19, 14 * s), (2 * deck - 6, 2, 2), enamel),
            part("Plank", (s * (deck + 14) / 2, 19, 0), (deck - 20, 2, 26), COPPER,
                 top=rail.planking()),
            part("RubRail", (s * (deck - 1.5), 19, 0), (3, 2, 24), BRASS),
            part("SpringSeat", (s * (clamp - 5), 11.5, 0), (6, 1, 26), STEEL),
            part("LockPad", (s * (clamp - 4), 14.5, 0), (8, 5, 6), BRASS, left=hub(), right=hub()),
        ]
        for side in SIGNS:
            x = (beam - 4) * side
            parts += [
                part("BearingCap", (x, -.5, z), (8, 1, 10), STEEL),
                *[part("Hanger", (x, 3, z + k), (8, 6, 2), GRAPHITE) for k in (-4, 4)],
                part("JournalBox", (x, 9, z), (8, 4, 10), enamel),
                part("Lantern", ((beam + 3) * side, 13.5, 14 * s), (6, 5, 2), GRAPHITE),
                part("Lens", ((beam + 3) * side, 13.5, 15.5 * s), (4, 3, 1), lamp,
                     front=rail.glass(lamp), back=rail.glass(lamp), lit=True),
                part("Springs", (side * (clamp - 5), 14.5, z), (6, 5, 10), GRAPHITE,
                     left=coils(), right=coils()),
                part("Strap", (side * (clamp - 1), 14.5, z), (2, 5, 2), STEEL),
            ]
            if not standard:
                # The stop leaves a small running gap beyond the full-width corner guards.
                parts.append(part("Guard", (side * 37, 19, 13.5 * s), (6, 2, 3), BRASS))
    return parts


def riser(standard):
    """Four texels of seat support. Leave a waist for the station posts below the top flange."""
    b._made[0] = 95500
    half = 30 if standard else 40
    pad = 24 if standard else 32
    parts = [
        part("ThrustPad", (0, 21, 0), (2 * pad, 2, 26), GRAPHITE),
        part("LoadPlate", (0, 23, 0), (2 * (half - 3), 2, 32), COBALT, top=fit.walkway()),
    ]
    for s in SIGNS:
        parts += [
            part("Rail", ((half - 1.5) * s, 23.5, 0), (3, 1, 28), BRASS),
            part("Stripe", (0, 21, 14 * s), (2 * pad, 2, 2), STEEL),
            *[part("Cleat", ((pad + 2) * s, 21, z), (4, 2, 8), BRASS) for z in (-8, 8)],
        ]
    return parts


def cart_works(state):
    return fit.cart_works(state, guide=32, track=lambda: standard_rail.track_bed(7, False))


def build_standard_bogies():
    saved = b._made[0]
    try:
        for standard, prefix in ((True, "Standard_"), (False, "Wide_")):
            for bogie, parent in ((True, "Train_Bogie"), (False, "Workshop_Cart")):
                fit.display(prefix + parent + "_Frame", frame(bogie, standard), parent)
            fit.display(prefix + "Bogie_Wheel", wheelset(standard), "Train_Bogie")
            fit.display(prefix + "Bogie_Riser", riser(standard), "Train_Bogie")
        fit.block("Standard_Cart_Assembler", ("On",), cart_works, "cartAssembler",
                  {"KineticRail": {"Kind": 7, "Standard": True}}, pitch=37)
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build_standard_bogies()
