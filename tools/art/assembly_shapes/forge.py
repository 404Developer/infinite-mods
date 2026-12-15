"""Controller-local surfaces for the Atomic Forge and the eight surrounding cores."""


def _axis():
    # The bearing, rotor and raised workpiece sweep successively narrower circles.
    for width, depth in ((16, 8), (14, 10), (12, 12), (10, 14), (8, 16)):
        yield (-width, 12, -depth), (width, 24, depth)
    for width, depth in ((7, 4), (5, 5), (4, 7)):
        yield (-width, 24, -depth), (width, 31, depth)
    yield (-4, 31, -4), (4, 32, 4)


def _press():
    # Rails stay on the deck. Cover the full 5.5 texel slide stroke above them.
    for x in (-6, 6):
        yield (x - 2, 12, 19), (x + 2, 14, 39)
    yield (-7, 15, 16.5), (7, 24, 25)
    yield (-10, 14, 19.5), (10, 23, 35)
    yield (-9, 23, 20), (9, 25, 34.5)
    yield (-6, 25, 22), (6, 26, 32.5)
    yield (-4.5, 16, 28.5), (4.5, 22, 44)
    yield (-9.5, 12, 37), (9.5, 24, 45)
    yield (-8.5, 24, 37.11), (8.5, 26, 44.89)
    yield (-6.5, 14, 45), (6.5, 22, 46)
    yield (-3.5, 15, 46), (3.5, 21, 47.9)


def _jacket():
    # Follow the low diagonal feed, then the diamond-shaped tank and its fins.
    yield (10, 12, 10), (20, 19, 20)
    yield (16, 12, 16), (24, 19, 24)
    yield (20, 12, 20), (28, 19, 28)
    yield (19, 12, 26), (40, 19, 33)
    yield (26, 12, 19), (33, 19, 40)
    yield (23, 12, 23), (36, 21, 36)
    yield (21, 19, 27), (38.5, 21, 32)
    yield (27, 19, 21), (32, 21, 38.5)


def bounds(item):
    if item != "Circuitry_Atomic_Forge":
        raise ValueError(item)
    # Keep the corner cutouts open below the projecting lip of the table.
    for width, depth in ((45, 33), (41, 37), (39, 39), (37, 41), (33, 45)):
        yield (-width, 0, -depth), (width, 12, depth)
    for width, depth in ((46, 34), (42, 38), (38, 42), (34, 46)):
        yield (-width, 10, -depth), (width, 12, depth)
    yield (-15, 3, 45), (15.5, 10, 47)
    yield from _axis()
    for (x, y, z), (u, v, w) in (*_press(), *_jacket()):
        for _ in range(4):
            yield (x, y, z), (u, v, w)
            x, z, u, w = z, -u, w, -x
