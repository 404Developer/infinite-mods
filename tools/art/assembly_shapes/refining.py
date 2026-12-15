"""Fitted refinery and chamber surfaces, measured in controller-local texels."""


def _cabinet():
    # The plinth and worktop reach only into the right-hand rear cell.
    for y in (0, 25):
        yield (-14, y, -43), (46, y + 3, 11)
        yield (-12, y, -45), (44, y + 3, 13)
        yield (18, y, -76), (46, y + 3, -48)
        yield (21, y, -79), (43, y + 3, -45)
    yield (-12, 3, -44), (44, 25, 12)
    yield (-13, 6, -37), (45, 22, 3)
    yield (19, 3, -77), (45, 25, -43)
    yield (22.5, 6.5, -78), (41.5, 21.5, -77)
    for x in (-13.5, 39.5):
        for z in (-46, 8):
            yield (x, 21, z), (x + 6, 27, z + 6)

    # Projecting controls, delivery tray and screen on the front face.
    yield (0, 6, 12), (32, 22, 13)
    yield (3.5, 8, 13), (22.5, 18, 15)
    yield (24, 13, 13), (30, 19, 14)


def _pumps():
    yield (19.5, 28, -38.5), (42.5, 31, 10.5)
    yield (20.5, 31, -20.5), (41.5, 35, -7.5)
    yield (16.5, 47, -17), (45.5, 53, -11)
    for x in (22, 40):
        yield (x - 3.5, 33, -19.5), (x + 3.5, 55, -8.5)

    # The equalizer rocks through +/-13 degrees. Only the two heads and
    # their rods need the full sweep, leaving space around the pivot.
    yield (26, 45, -27), (36, 58, -1)
    for z in (-30, 2):
        yield (23, 31, z - 7), (39, 42, z + 7)
        yield (25.5, 42, z - 4.5), (36.5, 58, z + 4.5)

    # The covered version supports the next chamber on two narrow hangers.
    for x in (21, 42):
        yield (x - 2, 28, -26), (x + 2, 54, -22)
        yield (x - 3, 54, -27), (x + 3, 64, -21)


def _column(base, top):
    # Stepped foot, vessel, rear duct and the wider seal under the lid.
    # A stacked stage carries the vessel all the way to the next foot.
    yield (-11, base, -28.5), (13, base + 3, .5)
    yield (-12.5, base, -24), (14.5, base + 3, -4)
    yield (-8, base + 3, -25.5), (10, top, -2.5)
    yield (-10.5, base + 3, -22), (12.5, top, -6)
    yield (-4, base + 1, -31), (6, top - 1, -23)
    yield (-10.5, top - 10, -27.5), (12.5, top - 4, 0)
    yield (-12, top - 10, -23), (14, top - 4, -5)

    # Guide rails, glass and sliding indicator. Its centre moves five
    # texels higher when the lid gives way to another stage.
    mid = (base + top) / 2
    yield (-12, base + 3, -8.5), (14, top - 1, -4)
    yield (-6.5, base + 3, -4), (8.5, top - 1, 1)
    yield (-7.5, mid - 11, 0), (9.5, mid + 8, 3)


def _return(base, top):
    # Rear cooler and exhaust, with the vertical line on its inner face.
    yield (19.5, base, -72), (44.5, base + 3, -52)
    yield (22.5, base, -75), (41.5, base + 3, -49)
    yield (22, base + 2, -72.5), (42, top, -51.5)
    yield (42, base + 4, -70), (44, top - 2, -54)
    yield (29, base + 1, -52), (35, top - 1, -46)
    yield (20, top - 10, -74), (44, top - 6, -50)

    # The crossover has two elbows at the top of a clear span. Include the
    # fork supporting the next tray without filling in underneath it.
    yield (-2.5, top - 11.5, -39.5), (4.5, top - 4.5, -24.5)
    yield (-4, top - 13, -44), (6, top - 2, -34)
    yield (0, top - 11, -42.5), (32, top - 4, -35.5)
    yield (28, top - 11.5, -53.5), (36, top - 2, -36)
    yield (27, top - 13, -44), (37, top - 2, -34)
    yield (26, top - 4, -47.5), (38, top, -32.5)


def _collector():
    # Low dish and overhead rack with a separate stroke for each sample jar.
    yield (15, 0, -26), (46, 5, -3)
    yield (17, 0, -3), (44, 3, -1)
    yield (4.5, 1, -22), (15, 4.5, -9)
    for x in (20, 30, 40):
        yield (x - 4, 5, -15), (x + 4, 23, -7)
    yield (13.5, 23, -22), (46.5, 27, -6)
    yield (16, 23, -26), (45, 27, -2)
    yield (16, 27, -23.5), (44, 29, -4.5)
    yield (20, 29, -18.5), (40, 31, -9.5)
    yield (23, 31, -16), (37, 32, -11)
    for x in (17, 43):
        yield (x - 3, 21.5, -6.5), (x + 3, 26.5, -1.5)

    # The back rail, two posts and the lines to the cooler are open below
    # the upper feed and on either side of the floor line.
    yield (18.5, 3, -28), (41.5, 23, -23)
    yield (16, 3, -23), (18.5, 23, -19)
    yield (41.5, 3, -23), (44.5, 23, -19)
    yield (27.5, .5, -52), (36.5, 6.5, -24)
    yield (29.5, 14, -49), (34.5, 20, -25)
    yield (27.5, 15, -32.5), (36.5, 25, -23.5)


def _tap():
    # Rear separator carried over the notch in the refinery below it.
    yield (-11.5, .5, -67), (23.5, 6.5, -57)
    yield (-12, 4, -71), (12, 7, -53)
    yield (-10, 4, -74.5), (10, 7, -49.5)
    yield (-10.5, 7, -69), (10.5, 20, -55)
    yield (-8.5, 7, -72.5), (8.5, 22.5, -51.5)
    yield (-7.5, 6.5, -75), (7.5, 19.5, -69)
    yield (-5.5, 7.5, -76.5), (5.5, 18.5, -75)
    yield (-3.5, 9.5, -78), (3.5, 16.5, -76.5)
    yield (-4.5, 22.5, -66.5), (4.5, 27, -57.5)
    yield (0, 12, -65.5), (25, 18, -58.5)


def bounds(item):
    """Return one stable envelope per machine across working and stacked poses."""
    if item == "Circuitry_Refinery":
        yield from _cabinet()
        yield from _pumps()
        base, top = 28, 64
    elif item == "Circuitry_Refinery_Chamber":
        yield from _collector()
        yield from _tap()
        base, top = 0, 32
    else:
        raise ValueError(item)
    yield from _column(base, top)
    yield from _return(base, top)
