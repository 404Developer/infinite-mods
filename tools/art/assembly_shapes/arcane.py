"""Arcane machines in controller-local texels, including all moving surfaces."""

import math


def band(x, radius, bottom, top, back, front):
    return (x - radius, bottom, back), (x + radius, top, front)


def round_layer(bottom, top, radius):
    for x, z in ((radius, radius * .55), (.875 * radius, .875 * radius), (.55 * radius, radius)):
        yield band(0, x, bottom, top, -z, z)


def bounds(item):
    """The controller is above the sill, so all three lower frames have negative local Y."""
    if item != "Circuitry_Archive":
        raise ValueError(item)
    yield band(0, 46, -32, -24, -13, 13)
    yield band(0, 43, -32, -24, -14, 15)
    yield band(0, 47, -24, -21, -9, 9)
    yield band(0, 46, -24, -21, -12, 12)
    yield band(0, 45, -24, -21, -14, 14)
    yield band(0, 44, -24, -21, -15, 15)
    yield band(0, 45, -21, 12, -9, 4)
    yield band(0, 44, -21, 12, -11, 6)
    yield band(0, 43, -21, 12, -12, 7)
    yield band(0, 42, -21, 12, -13, 8)
    yield band(0, 41, -21, 12, -14, 9)
    yield band(0, 38, -21, 12, 9, 10)
    yield band(0, 13, -16, 6, -15, -14)
    yield band(0, 8, -8.5, -1.5, -16, -15)

    # The wheel turns around Z. Reserve its whole swept disc and the protruding lock.
    for x, y in ((13, 6), (11.625, 9.25), (9.25, 11.625), (6, 13)):
        yield band(0, x, -4.5 - y, -4.5 + y, 10, 14)
    yield band(0, 5, -9.5, .5, 14, 16)
    for s in (-1, 1):
        yield band(40 * s, 2, -21, 12, 9, 15)
        for y in (-18, 9):
            yield band(40 * s, 2, y - 3, y + 3, 15, 16)
        yield band(15 * s, 1, -21, 12, 10, 13)
        yield band(46 * s, 1, -18, 9, -9, 4)
        yield band(27 * s, 10.5, -18.5, 9.5, -15, -14)
        for y in (-14.5, -4.5, 5.5):
            yield band(27 * s, 10, y - 4.5, y + 4.5, 10, 16)
        yield band(28 * s, 7, 24, 26, -8, 8)

    # Reader, rail, shoulders and the one-block pad on top of the safe.
    yield band(0, 42, 12, 21, -9, 9)
    yield band(0, 41, 12, 21, -11, 11)
    yield band(0, 40, 12, 21, -13, 13)
    yield band(0, 39, 12, 21, 13, 16)
    yield band(0, 39, 21, 24, -9, 9)
    yield band(0, 38, 21, 24, -11, 11)
    yield band(0, 37, 21, 24, -12, 12)
    yield band(0, 20, 24, 28, -9, 9)
    yield band(0, 19, 24, 28, -11, 11)
    yield band(0, 18, 24, 28, -12, 12)
    yield band(0, 16, 28, 32, -13, 13)
    yield band(0, 15, 28, 32, -15, 15)
    yield band(0, 14, 28, 32, -16, 16)


def standalone(loom):
    deck = 12 if loom else 17
    yield band(0, 15, 0, 2, -12, 12)
    yield band(0, 14, 0, deck - 2, -14, 14)
    yield band(0, 12, 0, 2, -15, 15)
    yield band(0, 7, 3, deck - 3, -15, -14)
    yield band(0, 8, deck / 2 - 3.5, deck / 2 + 3.5, 14, 16)
    if not loom:
        yield band(0, 8, 3, deck - 3, 14, 15)
    for s in (-1, 1):
        yield band(15 * s, 1, 3, deck - 3, -10, 10)
    yield band(0, 15, deck - 3, deck, -12, 12)
    yield band(0, 12, deck - 3, deck, -15, 15)
    yield band(0, 16, deck - 2, deck, -11, 11)
    yield band(0, 15, deck - 2, deck, -13, 13)
    yield band(0, 14, deck - 2, deck, -14, 14)
    yield band(0, 13, deck - 2, deck, -15, 15)
    yield band(0, 11, deck - 2, deck, -16, 16)
    if loom:
        yield from round_layer(12, 16, 14.75)
        for low, high, radius in ((16, 18, 8), (18, 28, 10), (28, 30, 8), (30, 32, 6.25)):
            yield from round_layer(low, high, radius)
    else:
        yield from round_layer(17, 22, 9.5)
        yield from round_layer(22, 23, 8.25)
        yield band(0, 5, 23, 25, -5, 5)
        yield band(0, 3, 25, 29, -3, 3)
        yield band(0, 2, 29, 32, -2, 2)
        for i in range(6):
            angle = i * math.pi / 3
            x, z = 12.5 * math.sin(angle), 12.5 * math.cos(angle)
            across = 3.5 if i % 3 == 0 else 4
            depth = 3 if i % 3 == 0 else 4.5
            yield band(x, across, 17, 29, z - depth, z + depth)
