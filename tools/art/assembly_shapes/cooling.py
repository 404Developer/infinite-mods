"""Assembled chiller and turbine surfaces in controller-local texels."""


def _chiller():
    # The casting is centred on the seam with the motor frame. Recess the
    # case between the skid and deck, leaving the corner guards proud.
    for bottom, top in ((0, 2), (11, 13)):
        yield (-14, bottom, -15), (46, top, 15)
    yield (-11.5, 2, -14), (43.5, 11, 14)
    yield (4, 3, 13.5), (30, 10, 15.5)  # Tray and screen
    for x in (-10, 42):
        for z in (-11, 11):
            yield (x - 3, 2, z - 3.5), (x + 3, 11, z + 3.5)

    # Bearing shoes, stems and collars. The left cap has cooling fins.
    # Only the motor's indicator reaches the block above.
    for x, top in ((-6, 28), (38, 30)):
        yield (x - 7, 13, -12), (x + 7, 15, 10)
        yield (x - 6, 15, -9.5), (x + 6, 24, 9)
        yield (x - 6, 24, -10.5), (x + 6, top, 8.5)
    yield (-10.5, 28, -7.5), (-1.5, 30, 5.5)
    yield (33.5, 30, -7), (42.5, 32, 5)
    yield (-13.5, 15, -7.5), (-11.5, 25, 5.5)  # Vent
    yield (42, 9.5, -6.5), (48, 22.5, 6.5)  # Module socket

    # Coolant return and the full collector stroke along the front rail.
    yield (-3.5, 13, -13), (35.5, 17, -9)
    yield (0, 13, 7.5), (32, 21.25, 13.25)
    # The frosted ribs sweep a radius of 8.39 about the horizontal shaft.
    for inset, height, depth in ((1, 8.5, 4.5), (1, 7.25, 7.25), (0, 4.5, 8.5)):
        yield (inset, 22 - height, -1 - depth), (32 - inset, 22 + height, -1 + depth)


def _turbine():
    # Long cabinet with a bevel at each end of the foot and rim.
    for bottom, top in ((0, 3), (23, 26)):
        yield (-15, bottom, -45.5), (15, top, 13.5)
        yield (-13.5, bottom, -47), (13.5, top, 15)
    yield (-14, 3, -45.5), (14, 23, 13.5)
    yield (-14.5, 3, 9.5), (14.5, 24.5, 15)  # Door between the front posts
    yield (-7, 6.5, 14.5), (7, 19, 15.5)
    for x in (-12, 12):
        yield (x - 2.5, 3, -46.5), (x + 2.5, 24.5, -41.5)
    yield (-14.5, 7, -6.5), (14.5, 19, 6.5)
    yield (-15, 5.5, -37.5), (15, 20.5, -22.5)

    # Paired steam chests. The sliding sleeves stay on the side bars
    # throughout their stroke. Narrow the necks below the collectors.
    for z in (-38, 6):
        yield (-11, 26, z - 6), (11, 31, z + 6)
        yield (-12, 26, z - 4), (12, 31, z + 4)
        yield (-10.5, 31, z - 5.25), (10.5, 51, z + 5.25)
        yield (-12.5, 31, z - 3), (12.5, 47, z + 3)
        yield (-7, 51, z - 4), (7, 57, z + 4)
        yield (-9.5, 56, z - 5), (9.5, 60, z + 5)
    yield (-6, 34, 11), (6, 46, 13)  # Dial
    yield (-8, 34, -44), (8, 46, -43)  # Rear vent

    # Keep the two overhead pipes separate under the intake.
    for x in (-5, 5):
        yield (x - 2.5, 57, -35.5), (x + 2.5, 61, 3.5)
    yield (-11, 61, -23.5), (11, 63, -8.5)
    yield (-5.5, 63, -19.5), (5.5, 64, -12.5)

    # The wheel straddles all four cells. Step around its swept rim
    # (radius 14.22) so neither steam chest touches it across the gap.
    for width, height, depth in ((13, 14.25, 7), (13, 12.5, 10.25),
                                 (13, 10.25, 12.5), (13.25, 7, 14.25)):
        yield (-width, 43 - height, -16 - depth), (width, 43 + height, -16 + depth)
    for x in (-14.25, 14.25):
        yield (x - 1, 26, -18.5), (x + 1, 42, -13.5)
    yield (-16, 38.75, -20.25), (16, 47.25, -11.75)  # Axle and rotating nuts


def bounds(item):
    if item == "Circuitry_Industrial_Chiller":
        return _chiller()
    if item == "Circuitry_Steam_Turbine":
        return _turbine()
    raise ValueError(item)
