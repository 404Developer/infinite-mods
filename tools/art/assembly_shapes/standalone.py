"""Stationary surfaces and swept parts of single-cell machines, in local texels."""


def _layer(bottom, top, x, z=None):
    z = x if z is None else z
    return (-x, bottom, -z), (x, top, z)


def _round(bottom, top, radius, edge, middle):
    """Three overlapping rectangles keep the corners free around a circular part."""
    yield _layer(bottom, top, radius, edge)
    yield _layer(bottom, top, edge, radius)
    yield _layer(bottom, top, middle)


def _ring(bottom, top, outer, inner):
    for side in (-1, 1):
        a, b = sorted((side * inner, side * outer))
        yield (-outer, bottom, a), (outer, top, b)
        yield (a, bottom, -inner), (b, top, inner)


def _corners(bottom, top, offset, half):
    for x in (-offset, offset):
        for z in (-offset, offset):
            yield (x - half, bottom, z - half), (x + half, top, z + half)


BOUNDS = {
    # The battery's outer charge bars are stationary. Its four gold caps sit
    # above the ring, leaving the central crystal just below the inner frame.
    "Circuitry_Battery": (
        *_round(0, 2, 15, 12, 14),
        _layer(2, 3, 14),
        _layer(3, 25, 12),
        _layer(25, 27, 13),
        _layer(27, 28, 12),
        *_ring(28, 30, 8, 4),
        _layer(28, 29, 4),
        *_corners(28, 31, 10, 2),
    ),
    # A raised pair of terminals with a clear notch between them.
    "Circuitry_High_Capacity_Battery": (
        _layer(0, 2, 15),
        _layer(2, 4, 16),
        _layer(4, 27, 15),
        _layer(5, 7, 16, 4),
        _layer(5, 7, 4, 16),
        _layer(27, 29, 14),
        *_corners(27, 30, 12, 2.5),
        _layer(29, 30, 10),
        *(((x - 4.5, 30, -7), (x + 4.5, 31, 7)) for x in (-5, 5)),
        *(((x - 2.5, 31, -5), (x + 2.5, 32, 5)) for x in (-5, 5)),
    ),
    # Side panes sit proud of the posts. The fill level stays inside the jacket.
    "Circuitry_Fluid_Tank": (
        _layer(0, 5, 16),
        _layer(5, 25, 15),
        _layer(6, 24, 16, 9),
        _layer(6, 24, 9, 16),
        _layer(25, 27, 16),
        _layer(27, 29, 14),
        *_corners(27, 30, 12, 2.5),
        *_round(29, 30, 9, 4, 7),
        _layer(30, 31, 7),
        _layer(31, 32, 5),
    ),
    # Four separate posts. The luminous crystal rises and turns between the pads.
    "Circuitry_Creative_Power_Source": (
        _layer(0, 5, 15),
        _layer(5, 6, 12),
        *_corners(5, 27, 12, 2.5),
        *_ring(15, 17, 16, 14),
        _layer(6, 26, 5),
        _layer(12, 20, 7),
        _layer(14, 18, 10),
        _layer(26, 30, 14.5),
        _layer(30, 31, 13),
        _layer(31, 32, 7),
    ),
    # The regulator, exhaust and rotating drum sit separately above the stepped deck.
    "Circuitry_Fuel_Generator": (
        _layer(0, 2, 15),
        _layer(2, 3, 14),
        _layer(3, 20, 13),
        ((-11, 2, 12), (3, 14, 16)),
        ((3, 3, 12), (9.5, 14, 16)),
        ((3, 16, 12), (11, 19, 14)),
        _layer(20, 22, 14),
        _layer(22, 23, 12),
        ((-11.5, 22, 5), (-8.5, 31, 13)),
        ((8.5, 22, 5), (11.5, 31, 13)),
        ((-9, 23.5, 5.5), (9, 30.5, 12.5)),
        ((-9, 23, -12), (9, 27, -6)),
        ((-7, 27, -11), (7, 28, -7)),
        _layer(23, 25, 5),
        _layer(25, 30, 4.5),
        _layer(30, 32, 5),
    ),
    # A tool aimed down through the hopper reaches the rollers below the rim.
    "Circuitry_Pulverizer": (
        _layer(0, 3, 15),
        _layer(3, 18, 13),
        ((-9, 4, -16), (9, 15, -12)),
        ((-8, 3, 12), (8, 14, 14)),
        ((-8, 2, 14), (8, 7, 16)),
        _layer(18, 20, 14),
        ((-14.5, 20, -5), (-10, 27, 5)),
        _layer(20, 26.5, 10),
        *_ring(25, 30, 12, 9.5),
        *_ring(30, 32, 13, 10),
    ),
    # The opposing piston pairs sweep the four guides between y=9 and y=21.
    "Circuitry_Fluid_Pump": (
        _layer(0, 4, 7),
        _layer(4, 6, 10),
        _layer(6, 8, 15),
        _layer(8, 22, 7),
        _layer(10, 22, 16, 6),
        _layer(10, 22, 6, 16),
        *_corners(8.5, 21.5, 11, 4),
        _layer(22, 24, 15),
        _layer(24, 28, 14.5),
        *_round(28, 31, 11.75, 5, 9.5),
        _layer(31, 32, 3),
    ),
    # Charging tests the height of the player's feet. Keep both treads and the
    # centre contact at y=16 even as the small coil lights move underneath.
    "Circuitry_Charge_Station": (
        *_round(0, 2, 16, 11, 14),
        _layer(2, 3, 15),
        _layer(3, 11, 14),
        _layer(4, 10, 8, 16),
        _layer(4.5, 9.5, 15, 7),
        *_round(11, 13, 16, 11, 14),
        *_corners(3, 16, 12.5, 2.5),
        _layer(13, 16, 15, 10),
        _layer(13, 16, 10, 15),
    ),
    # The four spray arms pass through the waist. Keep the space above and
    # below their path clear up to the feed pipe and the projecting display.
    "Circuitry_Fertilizer": (
        *_round(0, 10, 15, 9, 12),
        _layer(10, 18, 3.5),
        *_round(11.5, 16.5, 16, 7, 13),
        _layer(18, 21, 8.5),
        _layer(21, 25, 12, 9.5),
        _layer(21, 25, 9.5, 12),
        ((-6, 18, 11.5), (6, 28, 13.5)),
        *_round(25, 29, 14, 8, 11.5),
        _layer(29, 30, 7),
        _layer(30, 32, 3.5),
    ),
    # The pad travels six texels. Keep its full reach between the narrower guides.
    "Circuitry_Block_Placer": (
        ((-15, 0, -15.5), (15, 4, 13.5)),
        ((-14, 4, -15), (14, 6, 13)),
        ((-13.5, 6, -14.5), (13.5, 25, 2.5)),
        ((-6, 10, -15.5), (6, 20, -14.5)),
        ((-10, 6.5, 2.5), (10, 23.5, 3.5)),
        ((-14.5, 6, 0), (-9.5, 25, 10)),
        ((9.5, 6, 0), (14.5, 25, 10)),
        ((-15, 9.5, 6.5), (-9, 23, 13)),
        ((9, 9.5, 6.5), (15, 23, 13)),
        ((-7.5, 10.5, 3.5), (7.5, 20.5, 5.5)),
        ((-8.5, 7, 5.5), (8.5, 24, 14.5)),
        ((-7, 8.5, 14.5), (7, 22.5, 16)),
        ((-14.5, 25, -15), (14.5, 27, 11)),
        ((-11.5, 27, -13.5), (11.5, 31, 9.5)),
        ((-12, 30, -6), (-7, 32, 2)),
        ((7, 30, -6), (12, 32, 2)),
    ),
    # Rounded sweep of the cutter teeth between two fixed guide jaws.
    "Circuitry_Tree_Cutter": (
        ((-15, 0, -15.5), (15, 3, 1.5)),
        ((-13.5, 3, -15), (13.5, 21, -1)),
        ((-15, 1, -3), (-9, 19, 13)),
        ((9, 1, -3), (15, 19, 13)),
        ((-15.25, 0, 1), (-9.25, 6, 15)),
        ((9.25, 0, 1), (15.25, 6, 15)),
        ((-16, 6, 3), (-14, 14, 11)),
        ((14, 6, 3), (16, 14, 11)),
        ((-9, 1.75, 3.5), (9, 18.25, 11.5)),
        ((-9, 3.5, 1), (9, 16.5, 14)),
        ((-9, 6, -1), (9, 14, 15.75)),
        ((-15, 19, -15), (15, 22, 13.25)),
        ((-14, 22, -14), (14, 26, 12)),
        ((-10, 26, -13), (10, 29, 3)),
        ((-6.5, 29, -10.5), (6.5, 31, .5)),
        ((-6, 18, 12), (6, 28, 14)),
    ),
    # Local Y extends out from the mounting face. The hidden plug inside the
    # generator stays in its own cell, leaving the space beside the vessel open.
    "Circuitry_Steam_Boiler": (
        _layer(0, 2, 8),
        _layer(2, 3, 10),
        _layer(3, 6, 10.5, 11),
        _layer(6, 22, 8),
        _layer(9, 23, 9, 10),
        _layer(11, 21, 6, 12),
        _layer(14, 21, 10, 8.5),
        ((-8, 19, -7), (-4, 24, 7)),
        *(((s - 1.5, 21, -6), (s + 1.5, 24, 6)) for s in (-9.5, 9.5)),
        # The two cross pipes, union nuts and outward discharge.
        _layer(12.5, 19.5, 13, 3.5),
        _layer(12.5, 19.5, 3.5, 13),
        *(((x, 11, -5), (x + 3, 21, 5)) for x in (-16, 13)),
        *(((-5, 11, z), (5, 21, z + 3)) for z in (-16, 13)),
        _layer(22, 29, 3.5),
        _layer(29, 32, 5),
    ),
    # A low rotating brush ring surrounds the insulator. The cable itself has
    # no bearing on the contact post's shape.
    "Circuitry_Transmission_Terminal": (
        *_round(0, 10, 15, 9.5, 13.5),
        ((-7, 3, 13), (7, 8, 16)),
        *_round(10, 13, 15.5, 7, 12.5),
        _layer(13, 16, 8),
        _layer(16, 19, 7),
        _layer(19, 22, 6),
        _layer(22, 24, 5.5),
        _layer(24, 30, 4.5),
        _layer(24, 25, 3, 6.25),
        _layer(24, 29, 6.25, 2.5),
        _layer(30, 31, 5.5),
        _layer(31, 32, 3.5),
    ),
}
