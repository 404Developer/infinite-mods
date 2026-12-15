"""Assembled electrical machines in controller-local texels, facing +Z."""


def _battery():
    # A bank occupies each column of the two-by-two wall. Keep the radius
    # of the lit glass on every row even when the battery is empty.
    for x, outer in ((0, -1), (32, 1)):
        for bottom, top, r in ((0, 3, 14), (3, 7, 15), (7, 12, 13.5),
                               (12, 52, 11.5), (52, 59, 14), (54, 58, 15)):
            yield (x - r, bottom, -r), (x + r, top, r)

        # Four telescoping posts finish in raised clips at the corners of the lid.
        for dx in (-11.5, 11.5):
            for z in (-11.5, 11.5):
                yield (x + dx - 2.5, 12, z - 2.5), (x + dx + 2.5, 61, z + 2.5)

        # Opposite flanges and sockets share the solid glass between them.
        # The third jack points out of the end of the bank.
        jack = x + outer * 13.5
        for y in (16, 48):
            yield (x - 6, y - 5, -13.5), (x + 6, y + 5, 13.5)
            yield (x - 4, y - 4, -15.5), (x + 4, y + 4, 15.5)
            yield (jack - 2, y - 5.5, -6), (jack + 2, y + 5.5, 6)

        terminal = x + outer * 6
        yield (terminal - 4.5, 59, -6.5), (terminal + 4.5, 64, 6.5)

    # The shared lift narrows between the banks. Both lightning plates stand
    # proud of its guides. Keep the recesses above and below the plates open.
    for bottom, top, half, depth in ((.5, 7.5, 9, 10), (7.5, 23, 4.5, 8.5),
                                    (23, 41, 3.5, 11.5), (41, 59, 5, 6.5),
                                    (59, 64, 16.5, 3.5)):
        yield (16 - half, bottom, -depth), (16 + half, top, depth)
    for z in (-13.5, 13.5):
        yield (8.5, 23, z - 2), (23.5, 41, z + 2)


def _pole():
    # The two insulators have independent part shapes. These surfaces end
    # at their joints with the controller, on the local X cell boundaries.
    yield (-16, 0, -12), (16, 4, 12)
    yield (-15, 1, -15), (15, 4, 15)
    yield (-14, 4, -14), (14, 13, 14)
    yield (-8, 4.5, -15), (8, 12.5, 15)  # Window and rear grille
    yield (-16, 4, -8.5), (16, 10.5, 8.5)
    yield (-16, 10.5, -5.5), (16, 14, 5.5)
    yield (-15.5, 13, -14.5), (15.5, 15, 14.5)

    # The outer brush corners sweep a radius of 13.97. Step the perimeter
    # around the bearing and leave the corners of the cabinet top exposed.
    for x, z in ((14, 8), (11.5, 11.5), (8, 14)):
        yield (-x, 15, -z), (x, 18, z)

    # Transformer posts and four projecting indicator lenses, then the lid.
    yield (-8, 18, -8), (8, 26, 8)
    yield (-9.5, 18, -3), (9.5, 26, 3)
    yield (-3, 18, -9.5), (3, 26, 9.5)
    for bottom, top, r in ((26, 29, 8.5), (29, 31, 6.5), (31, 32, 4)):
        yield (-r, bottom, -r), (r, top, r)


def bounds(item):
    if item == "Circuitry_Large_Battery":
        return _battery()
    if item == "Circuitry_Transmission_Pole":
        return _pole()
    raise ValueError(item)
