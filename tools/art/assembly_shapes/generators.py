"""Assembled generator profiles in model units, with +Z towards the controls."""


def _plate(x, z, bottom, top, half_x, half_z):
    return (x - half_x, bottom, z - half_z), (x + half_x, top, z + half_z)


def _bevel(x, z, bottom, top, radius, cut_x, cut_z):
    """Two overlapping bars leave the four corners open."""
    yield _plate(x, z, bottom, top, radius, radius - cut_z)
    yield _plate(x, z, bottom, top, radius - cut_x, radius)


def _bank(side):
    """One side of the engine, with three cylinders and their short supply pipes."""
    def panel(inner, outer, bottom, top, back, front):
        a, b = sorted((side * inner, side * outer))
        return (a, bottom, back), (b, top, front)

    yield panel(16, 47, 0, 3, -79, 15)
    yield panel(16, 44, 3, 27, -76, 11)
    yield panel(16, 46, 27, 30, -78, 14)

    # The recessed walls stand behind the vents and the spinning fan's guard.
    yield panel(19, 37, 5, 25, 11, 12)
    yield panel(20, 37, 6, 24, -77, -76)
    for z in (7, -77):
        yield panel(40, 45, 3, 27, z, z + 5)
    for z in (-12, -69):
        yield panel(44, 45, 6, 24, z, z + 17)
    for z in (-18, -50):
        yield panel(44, 45, 3, 27, z, z + 4)
    yield panel(44, 46.5, 4, 26, -43, -21)

    x = 32 * side
    for z in (0, -32, -64):
        yield _plate(x, z, 30, 32, 11, 11)
        yield from _bevel(x, z, 32, 46, 9, 1, 3)
        yield _plate(x, z, 46, 48, 6, 6)
        # The six heads run out of phase. Each rises to 63.38 at full travel.
        yield from _bevel(x, z, 48, 63.5, 7, 1, 3)
        yield panel(8 if z == -64 else 11, 24, 33.5, 39, z - 2, z + 3)
        yield panel(15, 18, 32.5, 40, z - 3, z + 4)


def _large():
    # Centre cabinet. The grate sits one texel behind the firebox surround.
    yield (-16, 0, -80), (16, 3, 16)
    yield (-16, 3, -77), (16, 27, 12)
    yield (-16, 27, -79), (16, 30, 16)
    yield (-8, 5, -78), (8, 22, -77)
    yield (-12, 3, 12), (12, 6, 16)
    yield (-12, 15, 12), (12, 18, 16)
    yield (-9, 6, 12), (9, 15, 15)
    yield (-10, 18, 12), (10, 19, 14)
    yield (-12, 20, 12), (12, 26, 14)
    for side in (-1, 1):
        yield _plate(10.5 * side, 14, 6, 15, 1.5, 2)
        yield _plate(14.5 * side, 13, 3, 27, 1.5, 1)
        yield from _bank(side)

    # Centre spine, rotating drum and its two bearing blocks.
    yield (-14, 30, -46), (14, 32, 13)
    yield (-11, 32, -44), (11, 43, 11)
    yield (-8, 34, 11), (8, 41, 13)
    yield (-13, 43, -46), (13, 45, 13)
    yield (-5, 47, -39), (5, 54, 6)
    yield (-4, 45.5, -39), (4, 55.5, 6)
    yield (-6, 45, 6), (6, 56, 10)
    yield (-6, 45, -43), (6, 56, -39)
    yield (-4, 46.5, 10), (4, 54.5, 11.5)
    yield (-5, 33, -57), (5, 41, -44)

    # Rear stack with a recessed mouth between the four raised rim pieces.
    yield _plate(0, -64, 30, 33, 12, 12)
    yield from _bevel(0, -64, 33, 50, 9, 1, 2)
    yield from _bevel(0, -64, 39.5, 43, 10, 1, 2)
    yield _plate(0, -64, 50, 58, 6, 6)
    yield _plate(0, -64, 57.5, 59.5, 8, 8)
    for side in (-1, 1):
        yield _plate(side * 6.5, -64, 59.5, 62, 1.5, 8)
        yield _plate(0, -64 + side * 6.5, 59.5, 62, 5, 1.5)


def _cabinet():
    """Shared lower cabinet, four recessed doors and corner fasteners."""
    yield _plate(0, 0, 0, 6, 15, 15)
    yield from _bevel(0, 0, 2, 4, 16, 1, 1)
    yield _plate(0, 0, 6, 26, 14, 14)
    yield _plate(0, 0, 7, 23, 16, 8)
    yield _plate(0, 0, 7, 23, 8, 16)
    for x in (-1, 1):
        for z in (-1, 1):
            yield _plate(12.5 * x, 12.5 * z, 6, 26, 2.5, 2.5)
            yield _plate(13 * x, 13 * z, 26, 31, 3, 3)
    yield _plate(0, 0, 26, 30, 15, 15)
    yield _plate(0, 0, 30, 32, 13, 13)


def _bio():
    yield from _cabinet()
    yield from _bevel(0, 0, 32, 34, 12, 2, 2)
    yield from _bevel(0, 0, 34, 52, 10, 2, 2)
    # Four stanchions carry the sliding clamps. The collar travels four
    # texels each way around the narrower culture chamber.
    for x in (-9, 9):
        for z in (-9, 9):
            yield _plate(x, z, 34, 52, 2.5, 2.5)
    yield from _bevel(0, 0, 38, 48, 11, 4, 4)
    yield from _bevel(0, 0, 52, 57, 12, 2, 2)
    yield _plate(0, 0, 57, 61, 10, 10)
    yield from _bevel(0, 0, 58, 61, 11, 5, 5)
    yield _plate(0, 0, 61, 63, 3, 3)


def _lava():
    yield from _cabinet()
    yield _plate(0, 0, 32, 35, 12, 11)
    yield _plate(0, 0, 35, 51, 11, 9)
    yield _plate(0, 0, 35, 51, 13, 5.5)
    yield _plate(0, 0, 36, 40, 10, 10)
    for bottom in (36, 40, 44, 48):
        yield _plate(0, 0, bottom, bottom + 2, 15, 6.5)
    # Separate swept heads preserve the slot between the two jackets.
    for x in (-6, 6):
        yield _plate(x, 0, 51, 53, 5, 9)
        yield _plate(x, 0, 53, 55, 4, 6)
        yield _plate(x, 0, 55, 63, 5, 7)
        yield _plate(x, 0, 63, 64, 4, 6)


def bounds(item):
    return {
        "Circuitry_Large_Generator": _large,
        "Circuitry_Bio_Generator": _bio,
        "Circuitry_Lava_Generator": _lava,
    }[item]()
