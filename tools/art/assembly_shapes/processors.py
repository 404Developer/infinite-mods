"""Fitted processor collision in controller-local texels, with the console facing +Z."""


def _assembler():
    # The bench straddles the seam at x = -16. The plinth and deck overhang
    # the cabinet. Keep the little shelf separate from the inset console.
    for bottom in (0, 25):
        yield (-46, bottom, -13), (14, bottom + 3, 13)
    yield (-44, 3, -12), (12, 25, 12)
    yield (-45, 6, -9), (13, 22, 9)
    yield (-32, 6, 12), (0, 22, 13)
    yield (-28.5, 8, 13), (-9.5, 18, 14.5)
    yield (-27, 8, 14), (-11, 11, 15)
    yield (-8, 13, 13), (-2, 19, 14)
    for x in (-42, 10):
        for z in (-10.25, 10.25):
            yield (x - 2.5, 3, z - 3.25), (x + 2.5, 25, z + 3.25)
        yield (x - 3.5, 21, -14), (x + 3.5, 27, 14)

    # Jig, clamps, work surface and the two guide rails.
    yield (-40, 28, -11), (-10, 30, 11)
    yield (-38.5, 30, -9), (-11.5, 32, 9)
    for x in (-37, -13):
        yield (x - 1.5, 32, -7), (x + 1.5, 34, 7)
    for z in (-6, 0, 6):
        yield (-34, 32, z - 1), (-16, 33, z + 1)
    yield (-8, 28, -12), (12, 30, 12)
    for x in (-3, 7):
        yield (x - 1.5, 30, -11), (x + 1.5, 32, 11)

    # The column travels from z = 2 to -3.13. Its foot is wider than
    # the cylinder and only the pivot reaches past the front of the slide.
    yield (-7, 32, -10.25), (11, 36, 9)
    yield (-5, 36, -9.25), (9, 41, 8)
    yield (-5.5, 40.5, -9.75), (9.5, 43.5, 8.5)
    yield (-4, 43, -9.25), (8, 53, 8)
    yield (-1, 45, 8), (5, 51, 10.5)
    yield (-3, 53, -8.25), (7, 55, 7)
    yield (-1, 55, -6.25), (5, 56, 5)

    # The elbow swings over the inner edge of the jig. The wrist stays
    # level as the printer traverses it. Preserve the gap under the arm.
    yield (-16, 41.5, -8.25), (-5, 59.5, 7)
    yield (-14.5, 43, 7), (-6, 58, 9.5)
    yield (-7, 42, -6.75), (0, 56.5, 6)
    yield (-32.5, 41, -5.75), (-12, 60, 4.5)

    # Swept tool profile over the working loop. The nozzle descends much
    # closer to the jig than the chuck, print head and upper cover.
    yield (-30.5, 33.75, -3.5), (-21.5, 36, 3)
    yield (-31.75, 35.25, -5.25), (-19, 38, 4)
    yield (-32.5, 38, -6.25), (-18, 40, 5)
    yield (-33.5, 40, -7), (-16, 44, 6.5)
    yield (-33.5, 44, -8.25), (-16, 56.5, 8)
    yield (-30.5, 45, 8), (-18.5, 54.5, 9)
    yield (-34.5, 50.75, -6.5), (-29, 57, 7.5)
    yield (-33, 56, -5.5), (-26, 61, 8)
    yield (-29.5, 56, -9.25), (-14.5, 62.5, 8)
    yield (-27.5, 62.5, -7), (-16.5, 63.5, 6)


def _centrifuge():
    # Cabinet, front door and sample tray.
    for bottom in (0, 23):
        yield (-15, bottom, -15), (15, bottom + 3, 15)
    yield (-14, 3, -13.5), (14, 23, 13.5)
    yield (-10, 4.5, 13), (10, 21.5, 15.5)
    yield (-14.5, 7, -6.5), (14.5, 19, 6.5)
    for x in (-12, 12):
        for z in (-12, 12):
            yield (x - 3, 3, z - 3), (x + 3, 23, z + 3)

    # Motor flange, motor and shaft. Four narrow guards bridge the gap
    # to the lid, leaving the space around and above the samples open.
    yield (-13, 26, -13), (13, 28, 13)
    yield (-8.5, 28, -8.5), (8.5, 31, 8.5)
    yield (-2, 31, -2), (2, 54, 2)
    for x in (-11, 11):
        for z in (-11, 11):
            yield (x - 2, 26, z - 2), (x + 2, 54, z + 2)

    # The outer cap corners turn at radius hypot(11.5, 3). Step around
    # that circle so the open sides of the cage remain recessed.
    for x, z in ((12, 6.5), (10, 10), (6.5, 12)):
        yield (-x, 32.5, -z), (x, 51, z)
    for x, z in ((14, 10), (13, 13), (11, 14)):
        yield (-x, 54, -z), (x, 56, z)
    for x, z in ((13, 8), (12, 11), (11, 13)):
        yield (-x, 56, -z), (x, 59, z)
    yield (-9.5, 59, -9.5), (9.5, 61, 9.5)
    yield (-6, 61, -6), (6, 63, 6)


def _furnace():
    # Lower body and side vents. The tray projects to the edge of the
    # block. The mouth above it is set back between its two uprights.
    yield (-15, 0, -15), (15, 3, 15)
    yield (-12, 3, -12), (12, 28, 12)
    yield (-13, 5, -7), (13, 26, 7)
    for x in (-10.5, 10.5):
        for z in (-10.5, 10.5):
            yield (x - 2.5, 3, z - 2.5), (x + 2.5, 28, z + 2.5)
    yield (-8, 4, 12), (8, 7, 14)
    yield (-7, 5, 13), (7, 8, 16)
    for x in (-8, 6):
        yield (x, 7, 12), (x + 2, 14, 14)
    yield (-8, 14, 12), (8, 16, 14)
    yield (-8, 19, 12), (8, 26, 14)
    yield (-5, 4, -15), (5, 26, -12)

    # Belt crossing the joint between the two cells.
    for bottom in (28, 34, 56):
        yield (-14, bottom, -14), (14, bottom + 2, 14)
    yield (-13, 30, -13), (13, 34, 13)

    # Oven body, window frame and three coils in their recess.
    yield (-12.5, 36, -12.5), (12.5, 56, 6)
    yield (-5, 38, -14.5), (5, 54, -12)
    for x in (-12.5, 7):
        yield (x, 36, 6), (x + 5.5, 56, 12.5)
    for x in (-9, 7):
        yield (x, 38, 12), (x + 2, 54, 13.5)
    for bottom in (36, 52):
        yield (-7, bottom, 6), (7, bottom + 4, 13.5)
    for bottom in (41, 45, 49):
        yield (-7, bottom, 8), (7, bottom + 2, 10)
    yield (-12, 58, -12), (12, 59, 12)
    yield (-9, 59, -9), (9, 63, 9)


def bounds(item):
    """Return assembled bounds for the full controller item ID."""
    return {
        "Circuitry_Assembler": _assembler,
        "Circuitry_Centrifuge": _centrifuge,
        "Circuitry_Powered_Furnace": _furnace,
    }[item]()
