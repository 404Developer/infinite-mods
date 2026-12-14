"""Small fluid markings shared by both styles of sight glass."""

from industrial_fluids import GLYPHS
from infinite_art import pixel as px


def mark(img, fluid):
    """The ink stays visible when the liquid surface crosses the marking."""
    if not fluid:
        return
    x0 = (img.shape[1] - 5) // 2
    y0 = (img.shape[0] - 6) // 2
    ink = [(x0 + x, y) for y, bits in enumerate(GLYPHS[fluid], y0) for x in range(5) if bits & (16 >> x)]
    for x, y in ink:
        for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            px.put(img, px.GRAPHITE, 0, x + dx, y + dy)
    for x, y in ink:
        px.put(img, px.IVORY, 3, x, y)
