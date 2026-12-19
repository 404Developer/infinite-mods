"""Running steel and cross-ties for freeform track.

FlexRails places each piece with its origin at the wheel contact plane.
One unit is 1/32 block at display scale 2. The rail's local +X always
points outwards, including when the opposite rail turns back on itself.
"""

import numpy as np

import build as b
import compact_rail
import railway as rail
import standard_rail
from infinite_art import pixel as px
from infinite_art.model import hitbox_json, write_json
from infinite_art.pixel import COBALT, COPPER, GRAPHITE, STEEL
from rail_fittings import display

PREFIXES = ("", "Standard_", "Wide_")
TARGET = "Kinetic_Flex_Track"


@b.spatial
def polish(face, w, h, where, seed):
    """Keep the bright wheel path and dark inner groove through both lap joints."""
    x, z = where[..., 0], where[..., 2]
    tones = np.select([x < -.75, x > .75, x > .25], [1, 2, 3], default=4)
    return px.image(STEEL, tones + px.tiles(x, z, seed, 2, 5, .3))


def running_rail(length, compact):
    """A nominal chord with 3/4 texel of additional reach at each end."""
    assert 1 <= length <= 32
    head, foot = (3, 4) if compact else (4, 6)
    # Compact track has a wider inner lip, so the foot sits half a texel
    # further out than the head. Standard and Wide share one cross section.
    offset = .5 if compact else 0
    pieces = []

    def section(z, depth, inset):
        # Stagger the tops, shoulders and soles of adjoining laps. Their
        # overlap covers the rounded chord length and the turn at the seam.
        top, shoulder, sole = -inset, -1 - inset / 2, -2 + inset
        pieces.extend([
            rail.part("Foot", (offset, (sole + shoulder) / 2, z),
                      (foot - 2 * inset, shoulder - sole, depth), GRAPHITE, tone=1,
                      top=b.plain(GRAPHITE, tone=2)),
            rail.part("Head", (0, (shoulder + top) / 2, z),
                      (head - 2 * inset, top - shoulder, depth), STEEL, tone=1, top=polish()),
        ])

    if length > 1:
        section(0, length - 1, 0)
    lap = 1.25
    end = (length - 1 + lap) / 2
    section(-end, lap, 1 / 32)
    section(end, lap, 1 / 16)
    return pieces


def sleeper(prefix):
    """Carry the same oak grain, gauges and shoe spacing as the fixed track."""
    if not prefix:
        parts = [compact_rail.sleeper(0, 0, 22)]
        parts.extend(compact_rail.clip(8 * side, 0) for side in rail.SIGNS)
    else:
        standard = prefix == "Standard_"
        half = standard_rail.HALF_GAUGE if standard else rail.GAUGE / 2
        width = standard_rail.TIE_WIDTH if standard else rail.TIE_WIDTH
        # Keep a full seat beneath the outer shoe. On the tightest Wide
        # turn the inside tips have only a four-texel radius. Step their
        # iron binding down to two texels without shortening the sleeper.
        tips = ((3, 4),) if standard else ((2, 5), (2, 4), (4, 2))
        seat = width / 2 - sum(length for length, _ in tips)
        parts = [rail.part("Sleeper", (0, 1.0625, 0), (seat * 2, 1.875, 6), COPPER, tone=1, top=rail.timber())]
        for side in rail.SIGNS:
            edge = seat
            for length, depth in tips:
                at = (edge + length / 2) * side, 1.0625, 0
                top = rail.chair() if depth == 4 else b.plain(GRAPHITE, tone=2)
                parts.append(rail.part("Ferrule", at, (length, 1.875, depth), GRAPHITE, top=top))
                edge += length
            for d in (-5, 5):
                parts.append(rail.clip((half + d) * side, 0))
        if standard:
            parts.append(rail.part("GaugePlate", (0, 2.4375, 0), (16, .875, 6), COBALT, top=standard_rail.stamp()))
        else:
            parts.append(rail.part("TieBar", (0, 2.4375, 0), (12, .875, 6), GRAPHITE, top=rail.chair()))
    for part in parts:
        x, y, z = part.pos
        part.pos = x, y - 4, z
    return parts


def _add_flex(block):
    definitions = block.setdefault("State", {}).setdefault("Definitions", {})
    ramp = block["HitboxType"].endswith("_Ramp_Rail")
    definitions["Flex"] = {
        "DrawType": "Empty", "Material": "Solid", "HitboxType": block["HitboxType"],
        "InteractionHitboxType": block["InteractionHitboxType"] if ramp else TARGET,
    }


def flex_states():
    """Leave the paid block mineable while the display pieces follow the curve."""
    # In a shallow diagonal a chord can cross a gap between the old sleepers.
    # Give the whole bed a thin pick target, keeping it inside its own cell.
    write_json(rail.ITEMS / f"Block/Hitboxes/Infinite/{TARGET}.json",
               hitbox_json([((-16, 0, -16), (16, 4, 16))]))
    for prefix in PREFIXES:
        for name in ("Rail", "Curved_Rail", "Ramp_Rail", "Crossing_Rail"):
            b.edit_item(b.KINETIC, f"Kinetic_{prefix}{name}", _add_flex)


def build_flex_track():
    """Run after the three fixed gauges and their sweep states are written."""
    seed = b._made[0]
    try:
        b._made[0] = 238000
        for prefix in PREFIXES:
            display(prefix + "Flex_Sleeper", sleeper(prefix), prefix + "Rail")
        for prefix in ("", "Standard_"):
            for length in range(1, 33):
                display(f"{prefix}Flex_Rail_{length}", running_rail(length, not prefix), prefix + "Rail")
        flex_states()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_flex_track()
