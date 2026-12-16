"""Fitted plate, crown, pillars and swept crystal surfaces for each tower tier."""


def _box(x0, x1, y0, y1, z0, z1):
    # The prism stands one cell behind the controller.
    return (x0, y0, z0 - 32), (x1, y1, z1 - 32)


def _quarters(x0, x1, y0, y1, z0, z1):
    for _ in range(4):
        yield _box(x0, x1, y0, y1, z0, z1)
        x0, x1, z0, z1 = z0, z1, -x1, -x0


def bounds(item):
    if item not in ("Circuitry_Crystal_Reactor", "Circuitry_Prism_Ring"):
        raise ValueError(item)

    # Stepped chamfer and the shoes which sit on the next tier's crown.
    for x, z in ((46, 33), (43, 37), (40, 40), (37, 43), (33, 46)):
        yield _box(-x, x, .88, 8, -z, z)
    for x, z in ((33.24, 20.51), (20.51, 33.24)):
        yield from _quarters(x - 3.55, x + 3.55, 0, .88, z - 3.55, z + 3.55)
        yield from _quarters(x - 3.55, x + 3.55, 31.8, 32, z - 3.55, z + 3.55)
    yield _box(-13, 13, 1.5, 9.5, 40.2, 46.2)
    yield _box(-11.5, 11.5, 2, 9, 46.2, 48)

    # Keep each moving union's path selectable without filling the gaps between
    # the risers. A cable can be attached before its visual starts to rise.
    for x in (-32, 0, 32):
        yield from _quarters(x - 4, x + 4, 7.5, 20.2, 39.1, 44.4)
        yield from _quarters(x - 5, x + 5, 11, 21, 42.5, 48)
        for z in (-32, 0, 32):
            yield _box(x - 5.08, x + 5.08, 0, .88, z - 5.08, z + 5.08)
            yield _box(x - 5, x + 5, 26.25, 32, z - 5, z + 5)
            yield _box(x - 3.8, x + 3.8, 25.8, 26.25, z - 3, z + 3)
    yield _box(-26.25, 26.25, 25.8, 29.8, -3, 3)
    yield from _quarters(-3, 3, 27.1, 29.1, 25.9, 34)

    # Guide cylinders and octagonal crown. The gaps between the upper rails
    # and work surface are open even at the centre of each cardinal face.
    yield from _quarters(16.5, 37.25, 8, 27, 21, 33)
    yield from _quarters(21, 33, 8, 27, 16.5, 37.25)
    yield from _quarters(-16.5, 16.5, 25.5, 31.3, 33, 43)
    for x0, x1, z0, z1 in ((12, 21, 25.5, 42), (21, 28, 18.5, 40),
                            (28, 34, 12, 33), (34, 42, 12, 27)):
        yield from _quarters(x0, x1, 26, 31.8, z0, z1)

    # Plinth, revolving carriage and the annulus swept by the four shards.
    for x, z in ((26.5, 16), (21.5, 21.5), (16, 26.5)):
        yield _box(-x, x, 8, 12.5, -z, z)
    yield from _quarters(-10, 10, 12.5, 23.5, 16.7, 24.75)
    yield from _quarters(10, 16, 12.5, 23.5, 11, 22.6)
    yield from _quarters(-16, -10, 12.5, 23.5, 11, 22.6)
    yield from _quarters(16, 19, 12.5, 23.5, 16, 19)

    # Allow for the vertical bob, the angled fault shards and the opening turn.
    for low, high, radius in ((11.33, 15.33, 7.1), (15.33, 22.25, 11.4),
                              (22.25, 23.25, 9.6), (23.25, 24.25, 8), (24.25, 25.25, 6.2)):
        yield _box(-radius, radius, low, high, -radius, radius)
