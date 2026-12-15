"""Fitted collision for the casting bench and rotary mill, in model texels."""


def _foundry():
    # The skid and rim project past the insulated cabinet. The door and
    # the end posts leave the long sides slightly recessed.
    for bottom, top in ((0, 3), (23, 26)):
        yield (-15, bottom, -47), (15, top, 15)
    yield (-14, 3, -45.5), (14, 23, 13.5)
    yield (-10, 4.5, 13), (10, 21.5, 15.5)
    yield (-14.5, 7, -6.5), (14.5, 19, 6.5)
    yield (-15, 5.5, -37.5), (15, 20.5, -22.5)
    for left, right in ((-15, -9.5), (9.5, 15)):
        yield (left, 3, -47), (right, 23, -41.5)
        yield (left, 3, 9.5), (right, 23, 15)

    # Fixed seat and two rails. Only the narrow die travels the nine
    # texels towards the front, leaving both edges of the tray clear.
    yield (-11.5, 26, -13.5), (11.5, 29, 11.5)
    yield (-10.5, 29, -13), (10.5, 30, 11)
    for x in (-9, 9):
        yield (x - 1.5, 30, -13), (x + 1.5, 31, 11)
    yield (-7, 30, -9), (7, 32, 10)
    yield (-3.5, 30, 10), (3.5, 32, 11)
    yield (-6, 32, -7.5), (6, 33, 8.5)

    # Cooler, stepped stack and cap. The two low hoses bridge the gap
    # to the supports but leave the space above them open.
    yield (-10, 26, -46), (10, 52, -40)
    yield (-8, 45, -46.5), (8, 57, -39.5)
    yield (-9, 57, -47), (9, 59, -39)
    yield (-7, 59, -46), (7, 61, -40)
    yield (-5, 61, -45), (5, 63, -41)
    for side in (-1, 1):
        x = 11.25 * side
        yield (x - 1.5, 30.5, -41.5), (x + 1.5, 33.5, -30.5)
        x = 12 * side
        yield (x - 3, 26, -32.5), (x + 3, 49, -19.5)
    yield (-16, 41, -29), (16, 47, -23)

    # The ladle pitches 35 degrees about (0, 44, -26). Step around the
    # swept bowl and mouth, then follow only the narrow lip over the die.
    yield (-7, 30.5, -29), (7, 33, -18)
    yield (-7.5, 33, -36), (7.5, 35, -18)
    yield (-9, 35, -36), (9, 53, -16)
    yield (-7.5, 35, -38.5), (7.5, 46.5, -36)
    yield (-9, 42, -16), (9, 52, -14)
    yield (-7, 43, -14), (7, 50, -13)
    yield (-9, 53, -35.25), (9, 56.5, -24)
    for bottom, top, back, front in (
        (34.75, 37, -7, -3), (37, 39, -9.5, -2), (39, 42, -13.5, -1.25), (42, 54, -18, -1.25)
    ):
        yield (-3.25, bottom, back), (3.25, top, front)


def _grinder():
    # Bench, vents and the recessed front controls, relative to the
    # spindle. Each corner guard stops just short of the cell boundary.
    for bottom, top in ((0, 3), (25, 28)):
        yield (-30, bottom, -29), (30, top, 29)
    yield (-28, 3, -28), (28, 25, 28)
    yield (-29, 6, -9), (29, 22, 9)
    yield (-16, 6, 28), (16, 22, 29)
    yield (-12.5, 8, 29), (6.5, 18, 31)
    yield (8, 13, 29), (14, 19, 30)
    for x in (-26, 26):
        for z in (-26, 26):
            yield (x - 2.5, 3, z - 3), (x + 2.5, 25, z + 3)
    for x in (-26.5, 26.5):
        for z in (-27, 27):
            yield (x - 3, 21, z - 3), (x + 3, 27, z + 3)

    # Two shallow steps up to the bed, with the feed and rear rack
    # kept separate so the four outside corners stay at deck height.
    for x, z in ((21, 17), (20, 20), (17, 21)):
        yield (-x, 28, -z), (x, 30, z)
    for x, z in ((19, 17), (17, 19)):
        yield (-x, 30, -z), (x, 32, z)
    yield (-15, 28, 21), (15, 30.5, 27)
    yield (-20, 28, -27), (20, 32, -21)

    # The posts and arched bridge leave the front and rear of the mill
    # open all the way down to the table outside the path of the shoes.
    for x in (-25, 25):
        yield (x - 4, 28, -10), (x + 4, 34, 10)
        yield (x - 3.5, 34, -8), (x + 3.5, 51, 8)
    for x in (-24.5, 24.5):
        yield (x - 3, 50.5, 4), (x + 3, 56.5, 10)
    yield (-30, 51, -8), (30, 56, 8)
    yield (-21, 49, -6.5), (21, 51, 6.5)
    yield (-26, 56, -6), (26, 58, 6)
    yield (-12, 56.5, -10), (12, 60.5, 10)
    yield (-9, 60.5, -7), (9, 63, 7)
    yield (-5, 63, -3), (5, 64, 3)
    yield (-8, 50, 7.5), (8, 58, 11.5)

    # The three rotating toes sweep a radius just under 18, including
    # the spindle's slight tilt. The motor above is much narrower.
    for x, z in ((17.75, 8), (16, 11.5), (13.5, 13.5), (11.5, 16), (8, 17.75)):
        yield (-x, 33, -z), (x, 43.125, z)
    yield (-7, 43, -6.5), (7, 49, 6.5)


def bounds(item):
    """Yield whole-machine boxes relative to the controller floor centre."""
    if item == "Circuitry_Foundry":
        yield from _foundry()
    elif item == "Circuitry_Grinder":
        # The spindle sits at the inside corner of the four lower cells.
        for (x0, y0, z0), (x1, y1, z1) in _grinder():
            yield (x0 - 16, y0, z0 - 16), (x1 - 16, y1, z1 - 16)
    else:
        raise KeyError(item)
