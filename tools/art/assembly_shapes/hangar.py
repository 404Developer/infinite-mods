"""Permanent surfaces of the assembled Drone Station, in controller-local texels."""


def _sides(bottom, top, inner, outer, reach):
    """Matching strips on the left and right of the landing circle."""
    yield (-outer, bottom, -reach), (-inner, top, reach)
    yield (inner, bottom, -reach), (outer, top, reach)


def _ends(bottom, top, inner, outer, reach):
    yield (-reach, bottom, -outer), (reach, top, -inner)
    yield (-reach, bottom, inner), (reach, top, outer)


def _deck():
    """Work about the centre of the landing circle, one block behind the controller."""
    # The foot and landing surface share a stepped outline. Bridge the shutters
    # at a fixed height so a launch never changes a player's footing.
    yield (-44, 0, -47), (44, 5, 47)
    yield from _sides(0, 5, 44, 46, 43)
    yield from _sides(0, 5, 46, 47, 38)
    # Allow an eighth below the thin plates here and on the console. Rounding
    # their bounds to block fractions would otherwise make them under one texel.
    yield (-44, 30.875, -47), (44, 32, 47)
    yield from _sides(30, 32, 28, 46, 43)
    yield from _sides(30, 32, 46, 47, 38)

    # Leave the recessed bay hollow and widen it at the shutter tracks.
    yield from _sides(5, 25, 28, 44, 42)
    yield from _ends(5, 25, 27, 44, 42)
    yield from _sides(25, 30, 43, 46, 41)
    yield from _ends(25, 31, 28, 46, 44)

    # Service panels, link lights and the two exposed edges of each corner guard.
    for edge in (_sides, _ends):
        yield from edge(6, 24, 44, 46, 22)
        yield from edge(25.5, 29.5, 46, 47, 30)
    for a, b in ((-40, -36), (36, 40)):
        for c, d in ((-46, -44), (44, 46)):
            yield (a, 5, c), (b, 25, d)
            yield (c, 5, a), (d, 25, b)


def bounds(item):
    """Keep the drone, its flight path and the retractable skid clamps clear."""
    if item != "Circuitry_Drone_Station":
        raise ValueError(item)

    for (x0, y0, z0), (x1, y1, z1) in _deck():
        yield (x0, y0, z0 - 32), (x1, y1, z1 - 32)

    # Each mast sits on a single upper frame. The right plinth projects half a
    # texel beyond its frame at the back, where there is no fitted part.
    for x, z in ((-34, 4), (36, -42)):
        for bottom, top, radius in ((32, 36, 6.5), (36, 44, 4.5), (44, 49, 3),
                                    (49, 53, 6), (53, 61, 5), (61, 63, 6)):
            yield (x - radius, bottom, max(-48, z - radius)), (x + radius, top, z + radius)

    # The front console has a broad foot and an inset, sloping control panel.
    yield (-11.5, 32, -1), (11.5, 35, 13)
    yield (-10, 35, 0), (10, 41, 10)
    yield (-11, 41, -1), (11, 43, 10)
    yield (-8, 42.875, 2), (8, 44, 8)
    yield (-8, 35, 10), (8, 39, 13)
    yield (-8, 39, 10), (8, 43, 11.5)
