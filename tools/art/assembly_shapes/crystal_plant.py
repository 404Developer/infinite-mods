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

    # Stepped chamfer of the work surface. The front, rear and service ports
    # project beyond the lip by different amounts.
    for x, z in ((46, 33), (43, 37), (40, 40), (37, 43), (33, 46)):
        yield _box(-x, x, 0, 8, -z, z)
    yield _box(-14, 14, 3.5, 14.5, 40, 47.5)
    yield _box(-13, 13, 3.5, 13.5, -46.5, -40.5)
    for left, right in ((-47.5, -40.5), (40.5, 47.5)):
        yield _box(left, right, 3.5, 12.5, -8.5, 8.5)

    # Guide cylinders and octagonal crown. The gaps between the upper rails
    # and work surface are open even at the centre of each cardinal face.
    yield from _quarters(16.5, 37.25, 8, 27, 21, 33)
    yield from _quarters(21, 33, 8, 27, 16.5, 37.25)
    yield from _quarters(-16.5, 16.5, 25.5, 31.5, 33, 43)
    for x0, x1, z0, z1 in ((12, 21, 25.5, 42), (21, 28, 18.5, 40),
                            (28, 34, 12, 33), (34, 42, 12, 27)):
        yield from _quarters(x0, x1, 26, 32, z0, z1)

    # Plinth, revolving carriage and the annulus swept by the four shards.
    for x, z in ((26.5, 16), (21.5, 21.5), (16, 26.5)):
        yield _box(-x, x, 8, 12.5, -z, z)
    yield from _quarters(-10, 10, 12.5, 23.5, 16.7, 24.75)
    yield from _quarters(10, 16, 12.5, 23.5, 11, 22.6)
    yield from _quarters(-16, -10, 12.5, 23.5, 11, 22.6)
    yield from _quarters(16, 19, 12.5, 23.5, 16, 19)

    # Allow for the vertical bob, the angled fault shards and the opening turn.
    for low, high, radius in ((11.33, 15.33, 7.1), (15.33, 25.25, 11.4),
                              (25.25, 27.25, 9.6), (27.25, 29.25, 8), (29.25, 31.25, 6.2)):
        yield _box(-radius, radius, low, high, -radius, radius)
