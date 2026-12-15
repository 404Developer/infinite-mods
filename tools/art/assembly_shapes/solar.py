"""Solar array collision in texels, centred on the controller between the cable bays."""


def _lift():
    """One end of the central spine, including the sliding sleeve and saddle."""
    yield (-7, 10, 12), (7, 20, 20)     # Conduit to the controller
    yield (-12, 0, 19), (12, 4, 43)
    yield (-10, 4, 20), (10, 21, 42)
    yield (-6, 10.5, 42), (6, 13.5, 43)
    yield (-11, 21, 19.5), (11, 23, 42.5)
    yield (-8, 23, 23), (8, 35, 39)
    yield (-12, 27, 27), (12, 31, 35.5)
    yield (-12, 31, 24), (12, 51, 38)


def _outrigger():
    """One shoe, its pivot and the brace back to the piston."""
    yield (10, 4.5, 25), (27, 7.5, 37)
    yield (23, 0, 18), (45, 4, 44)
    yield (24, 4, 20), (44, 8, 42)
    yield (29, 5, 42), (39, 7, 43)
    yield (26, 8, 23), (42, 10, 39)
    yield (28.5, 10, 24), (39.5, 18, 38)
    yield (31, 11, 22), (37, 17, 40)

    # The cylinder pivots at (34, 14, 31). The pin at x=9 rises from 29 to 47.
    # Follow the sweep in steps, narrowing to the chrome rod above the collar.
    for left, right, low, high in (
        (11.5, 16, 20.5, 30.5), (16, 20, 18.5, 34), (20, 24, 16, 35.5),
        (24, 27, 14.5, 33), (27, 29, 13, 28.5), (29, 31, 12, 26),
        (31, 33, 11, 23), (33, 35, 12, 20.5),
    ):
        yield (left, low, 27.5), (right, high, 34.5)
    for left, right, low, high in (
        (8, 14, 25, 46), (14, 16, 30.5, 43), (16, 18, 34, 40.5), (18, 20, 34, 38),
    ):
        yield (left, low, 29.5), (right, high, 32.5)

    # Hinge pins run along the outermost texel of each end.
    yield (13.5, 36.5, 46.5), (18.5, 59.5, 47.5)
    yield (19.5, 48.5, 46.5), (35, 56.5, 47.5)


def _wing():
    # Both leaves fold through 76 degrees as the deck drops 18 texels. Their
    # lowest edges trace two dips, leaving room below the outermost panels.
    for inner, outer, bottom in (
        (16, 20, 38), (20, 22, 41), (22, 25, 43.5), (25, 33, 38),
        (33, 37, 39), (37, 40, 40), (40, 43.5, 41.5),
        (43.5, 45.5, 43.5), (45.5, 47.5, 45.5),
    ):
        yield (inner, bottom, -46.5), (outer, 57, 46.5)


def _mirror(boxes, x_sign, z_sign):
    for (x0, y0, z0), (x1, y1, z1) in boxes:
        if x_sign < 0:
            x0, x1 = -x1, -x0
        if z_sign < 0:
            z0, z1 = -z1, -z0
        yield (x0, y0, z0), (x1, y1, z1)


def bounds(item):
    """Use the same surfaces for the parked, moving and deployed array."""
    if item != "Circuitry_Solar_Panel":
        raise ValueError(item)

    # Bottom jack, casing and crown. Only the two plugs reach the side faces.
    for low, high, radius in ((0, 2, 6), (2, 6, 14), (6, 26, 12), (26, 28, 13), (28, 30, 14), (30, 31, 6)):
        yield (-radius, low, -radius), (radius, high, radius)
    yield (-14, 8, -8), (14, 24, 8)
    yield (-16, 11, -5), (16, 21, 5)

    # Centre glass and the narrow keel below its parked underside.
    yield (-15.5, 36, -46.5), (15.5, 57, 46.5)
    yield (-5, 33, -45), (5, 36, 45)
    for side in (-1, 1):
        yield from _mirror(_wing(), side, 1)
        yield from _mirror(_lift(), 1, side)
        for end in (-1, 1):
            yield from _mirror(_outrigger(), side, end)
