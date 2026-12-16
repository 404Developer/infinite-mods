"""Clipped work surface, separate optical heads and swept volume of the two inclined races."""


def _head():
    # A short shoe and the bent lamp retainers stand out past the enamel tower.
    for x, z in ((7, 15), (9, 14), (10, 13), (11, 11)):
        yield (31 - x, 10, -16 - z), (31 + x, 13, -16 + z)
    yield (21, 13, -29.5), (30, 15, -2.5)
    yield (25, 13, -26), (42, 27.5, -6)
    yield (28, 14, -29), (39, 26, -3)
    yield (27, 27, -24), (42.2, 29, -8)
    yield (27.5, 29, -23), (40.5, 30.4, -9)
    # Include all four texels of barrel travel towards the suspended sample.
    yield (14.5, 15.3, -21.7), (25, 26.7, -10.3)
    yield (13.5, 18.5, -18.5), (19, 23.5, -13.5)


def bounds(item):
    if item != "Circuitry_Quantum_Research":
        raise ValueError(item)
    # Controller at front centre. The second row sits one block behind it.
    for x, z in ((37, 29), (39, 28), (41, 27), (42, 26), (43, 25), (44, 23), (45, 21)):
        yield (-x, 0, -16 - z), (x, 8, -16 + z)
        yield (-x - 1, 8, -17 - z), (x + 1, 10, -15 + z)
    yield (-15, 3, 12), (15, 12, 16)
    yield (-14.5, 10, 6.3), (14.5, 14, 14.3)
    yield (-5, 3, -48), (5, 9, -46)
    yield (-12, 3, -46), (12, 8, -44)
    for lo, hi in _head():
        yield lo, hi
        yield (-hi[0], lo[1], lo[2]), (-lo[0], hi[1], hi[2])
    for side in (-1, 1):
        yield (45 * side - 1, 3, -24), (45 * side + 1, 8, -8)
        yield (39 * side - 4.6, 10, -.6), (39 * side + 4.6, 11.15, 8.6)
    for x, z in ((5, 11), (7, 10), (8, 9), (9, 8), (10, 7), (11, 5)):
        yield (-x, 10, -16 - z), (x, 11.1, -16 + z)
    # Horizontal slices leave the air outside each precessing hoop open.
    for radius, low, high in ((11, 17, 25), (10.25, 14, 28), (8.5, 11.8, 30.2)):
        for dx, dz in ((1, .5), (.87, .87), (.5, 1)):
            yield (-radius * dx, low, -16 - radius * dz), (radius * dx, high, -16 + radius * dz)
