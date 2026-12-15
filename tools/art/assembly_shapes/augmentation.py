"""Laboratory collision and targeting in controller-local texels, front at +Z."""


def _band(x, radius, bottom, top, back, front):
    return (x - radius, bottom, back), (x + radius, top, front)


def _research():
    # Cut the corners of the long bench and step out to its display and card slot.
    yield _band(16, 30, 0, 19, -10, 10)
    yield _band(16, 29, 0, 19, -13, 13)
    yield _band(16, 26, 0, 19, -14, 14)
    yield _band(0, 8, 4, 15, 13, 15)
    yield _band(22, 10, 6, 15.5, 13, 14.5)
    yield _band(22, 7, 7.5, 11.5, 14, 16)
    for x in (-8, 40):
        yield _band(x, 5.5, 19, 23, -10, 10)
        yield _band(x, 4.5, 23, 36, -7.5, 8.5)
        yield _band(x, 5, 36, 48, -8, 7)
        yield _band(x, 4, 38, 46, 7, 10)

    # The lens cartridges sweep the inside of the annulus. Only the sample
    # needs extra depth as its facets turn about the vertical axis.
    for radius, height in ((21, 8), (20, 12), (18, 15), (15, 18), (12, 20), (8, 21)):
        yield _band(16, radius, 42-height, 42+height, -4, 5)
    yield _band(16, 8.5, 34, 50, -8.5, 8.5)


def _augmentation():
    # A low continuous floor with a recessed work area in the middle.
    yield _band(0, 46, 0, 10, -40, 8)
    yield _band(0, 45, 0, 10, -43, 11)
    yield _band(0, 43, 0, 10, -45, 13)
    yield _band(0, 40, 0, 10, -46, 14)
    yield _band(0, 12, 2, 8, 14, 15)
    for s in (-1, 1):
        x = 32*s
        yield _band(x, 11, 10, 14, -42.25, 12)
        yield _band(x, 8.5, 14, 22, -41.5, -22.5)
        yield _band(x, 8, 22, 51, -41.5, -23)
        yield _band(26*s, 3.5, 14, 20.5, -25.5, -4.5)
        yield _band(x, 4, 37.5, 44.5, -26, -4)

        # Two independent carriages move up to five texels towards the bay.
        # Their contacts stop exactly at the edge of the open upper cell.
        yield _band(x, 8, 14, 22, -8, 8)
        yield _band(x, 6, 22, 29.5, -6, 7)
        yield _band(x, 7, 29.5, 34.5, -7.5, 7.5)
        yield _band(x, 6.5, 34.5, 43.5, -9, 9)
        yield _band(x, 5, 43.5, 46.5, -7, 5)
        yield _band(22.5*s, 6.5, 35, 43, -6.5, 4.5)

    # Rear bridge, beacon, gauge and the stand under the calibration ring.
    yield _band(0, 39, 51, 59, -41, -23)
    yield _band(0, 18, 53.5, 58.5, -42, -41)
    yield _band(0, 11, 51, 59, -23, -20)
    yield _band(0, 22, 59, 62, -39, -25)
    yield _band(0, 12, 62, 64, -36, -28)
    yield _band(0, 9.5, 10, 16, -37.5, -24.5)
    # Leave the sightline through the rotating assembly clear.
    for s in (-1, 1):
        yield _band(15*s, 5, 24, 40, -35, -25.5)
        yield _band(12.5*s, 5.5, 21, 43, -35, -25.5)
        yield _band(0, 11, 30+9*s, 34+9*s, -35, -25.5)
        yield _band(0, 17, 29+13*s, 35+13*s, -35, -25.5)
        yield _band(0, 12, 29+17*s, 35+17*s, -35, -25.5)


def bounds(item):
    return {
        "Circuitry_Research_Station": _research,
        "Circuitry_Augmentation_Station": _augmentation,
    }[item]()
