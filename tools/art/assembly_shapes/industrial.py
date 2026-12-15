"""Assembled breaker and laser surfaces, in texels about the controller."""


def _center(half_width, bottom, top, back, front):
    return (-half_width, bottom, back), (half_width, top, front)


def _sides(inner, outer, bottom, top, back, front):
    yield (-outer, bottom, back), (-inner, top, front)
    yield (inner, bottom, back), (outer, top, front)


def _breaker():
    # Low bed, inset end caps and the two long lips along its sides.
    yield _center(14, 0, 11, -44, 44)
    yield _center(11.5, 0, 11, -47, -44)
    yield _center(11.5, 0, 11, 44, 47)
    yield _center(15, 0, 3, -42, 42)
    yield _center(15, 9, 11, -42, 42)
    yield from _sides(8.75, 13.75, 11, 15, -13.5, 41.5)
    yield from _sides(9.75, 15.75, 11, 16, 39.25, 44.25)

    # Motor, side controls, stepped lid and the lamp on its switch.
    yield _center(13, 11, 28, -41, -15)
    yield _center(12, 11, 28, -43, -13)
    yield _center(10, 11, 28, -45.5, -11)
    yield _center(7, 13.5, 22.5, -46, -45)
    yield _center(14, 13, 23, -38, -13)
    yield _center(14, 25, 28, -41, -15)
    yield _center(11.5, 28, 30, -41, -15)
    yield _center(9, 28, 30, -43.5, -12.5)
    yield _center(7, 30, 31, -37, -21)
    yield _center(5, 31, 32, -35, -23)

    # Keep the opening under the ram, socket and pushrod clear.
    yield _center(6.5, 15, 27, -11, 3)
    yield _center(7, 14.5, 27.5, 3, 7)
    yield _center(4, 17, 25, 7, 17.5)

    # The vice moves 4.5 texels either way from z=26. Its raised hood
    # overhangs the guides. The rotating head sweeps a radius of 10.5.
    yield _center(14, 13.5, 25, 16.5, 35.5)
    yield _center(9, 25, 28, 17.5, 34.5)
    yield _center(11, 28, 31, 16, 36.5)
    yield _center(6.5, 31, 32, 19, 33)
    yield _center(5, 11, 32, 31.5, 46.5)
    yield _center(8.5, 13.5, 29.5, 30.5, 47)
    yield _center(10.5, 16.5, 26.5, 30.5, 46.5)


def _laser():
    # Deck and rack. At the front only the two stops rise above the rails.
    yield _center(14.5, 0, 10, -45.5, 13.5)
    yield _center(11, 0, 10, -47, -45.5)
    yield _center(11, 0, 10, 13.5, 15)
    yield _center(9.25, 10, 12, -23.5, 11)
    yield from _sides(9.25, 14.25, 10, 15, -25, 12)
    yield from _sides(8.75, 14.75, 12, 17, 9.5, 14.5)

    # Coolant cabinet, side screens, upper fins and cell.
    yield _center(13.5, 10, 27, -42, -28)
    yield _center(11, 10, 27, -44.5, -25.5)
    yield _center(14.75, 14, 24, -41, -29)
    yield _center(11.5, 27, 30, -41, -29)
    yield _center(5, 30, 32, -39.5, -30.5)

    # Keep the three feed lines separate above the exposed rack.
    yield _center(6, 14.5, 25.5, -26, -24.5)
    yield _center(3, 17, 23, -24.5, -13.5)
    yield from _sides(6.75, 9.75, 17, 21, -28, -13.5)
    yield from _sides(5.75, 10.75, 16, 22, -27, -23.5)

    # The slide travels from z=-7 to 1.85. The focusing ring rotates
    # about y=22 and leaves a gap above the deck even at full extension.
    yield _center(10.5, 13, 27, -13.5, 8.5)
    yield _center(15, 14.5, 24, -13, 8)
    yield _center(7.5, 27, 30, -12, 6.5)
    yield _center(5, 12.5, 31.5, 0, 14.5)
    yield _center(8, 14.5, 29.5, 0, 15)
    yield _center(10, 17.5, 26.5, 0, 14.5)


def bounds(item):
    """Cover the stationary structure and working travel with one shape per machine."""
    if item == "Circuitry_Block_Breaker":
        return _breaker()
    if item == "Circuitry_Mining_Laser":
        return _laser()
    raise ValueError(item)
