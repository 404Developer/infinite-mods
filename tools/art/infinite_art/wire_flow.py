"""An animated red crest travels from each incoming arm to the outgoing arms of a wire.

One sheet per brightness band serves all the layouts. The direction of each arm is
encoded in its UVs. Its lighting advances by half a wire from the centre to the join.
The next wire starts half a wire early, so both sides meet at the same instant.
"""
from __future__ import annotations

import math

import numpy as np

from . import anim, pixel as px
from .model import texel_positions

# Match WirePulse in the signal network. Two animation frames per picture.
COLUMNS, ROWS = 8, 6
PERIOD = COLUMNS * ROWS
STEP = 8
SIDES = "NESW"


def _offsets(face, climbs, incoming):
    """Distance along the lead, including the upright and the short lip on a step."""
    name = face.box.name
    if name == "Centre":
        return np.zeros((face.h, face.w))
    x, y, z = texel_positions(face.corners, face.w, face.h).transpose(2, 0, 1)
    axis = abs(x if name[-1] in "EW" else z)
    if name.startswith("Rise"):
        distance = 11 + (y - 2) if face.face != "top" else 43 + axis - 14
    else:
        distance = np.minimum(axis - 3, 11 if climbs else 13)
    return (.5 if not incoming else -.5) * distance / (45 if climbs else 13)


class Sheet:
    """Pack both directions into one UV page, sharing equal faces and all static trim."""

    def __init__(self, models):
        tiles = {}
        self.lookups = {}
        for (mask, rise), model in models.items():
            for face in model.placed:
                name = face.box.name
                bit = 0 if name == "Centre" else 1 << SIDES.index(name[-1])
                for entering in ([False, True] if bit else [False]):
                    key = (name, face.face, mask if not bit else bool(rise & bit), entering)
                    if key in self.lookups:
                        continue
                    tile = model.texture[face.y:face.y + face.h, face.x:face.x + face.w]
                    red = tile[:, :, 0] > .4
                    offsets = np.where(red, _offsets(face, bool(rise & bit), entering), 0)
                    signature = (tile.shape, tile.tobytes(), offsets.tobytes())
                    self.lookups[key] = signature
                    tiles[signature] = (tile, offsets)
        self.width = 128
        x = y = row = 0
        positions = {}
        for key in sorted(tiles, key=lambda k: k[0], reverse=True):
            h, w, _ = key[0]
            if x + w > self.width:
                x, y, row = 0, y + row + 1, 0
            positions[key] = (x, y)
            row = max(row, h)
            x += w + 1
        self.height = math.ceil((y + row) / 16) * 16
        self.base = np.zeros((self.height, self.width, 4))
        self.distance = np.zeros((self.height, self.width))
        for key, (tile, offsets) in tiles.items():
            x, y = positions[key]
            h, w = tile.shape[:2]
            self.base[y:y + h, x:x + w] = tile
            self.distance[y:y + h, x:x + w] = offsets
        self.lookups = {key: positions[value] for key, value in self.lookups.items()}

    def mesh(self, model, mask, rise, inputs):
        data = model.to_json()
        for node in data["nodes"]:
            name = node["name"]
            bit = 0 if name == "Centre" else 1 << SIDES.index(name[-1])
            for face, layout in node["shape"]["textureLayout"].items():
                key = (name, face, mask if not bit else bool(rise & bit), bool(inputs & bit))
                x, y = self.lookups[key]
                x += (COLUMNS - 1) * self.width
                y += (ROWS - 1) * self.height
                layout["offset"] = {"x": x, "y": y}
        return data

    def texture(self, band):
        if not band:
            return np.pad(self.base, (((ROWS - 1) * self.height, 0), ((COLUMNS - 1) * self.width, 0), (0, 0)))
        shades = px.CABLE_PULSE[band - 1]
        red = self.base[:, :, 0] > .4
        frames = np.repeat(self.base[None], PERIOD, axis=0)
        time = np.arange(PERIOD)[:, None] - self.distance[red] * STEP
        wave = ((1 + np.cos(time * math.tau / PERIOD)) * .5) ** 2
        frames[:, red, :3] = shades.map(np.rint(wave * shades.top))
        assert np.array_equal(frames[:, ~red], np.repeat(self.base[None, ~red], PERIOD, axis=0))
        # Keep offsets valid in either texture coordinate convention.
        tiles = frames.reshape(ROWS, COLUMNS, self.height, self.width, 4)
        tiles = tiles[abs(np.arange(1 - ROWS, ROWS))][:, abs(np.arange(1 - COLUMNS, COLUMNS))]
        return tiles.transpose(0, 2, 1, 3, 4).reshape((2 * ROWS - 1) * self.height, (2 * COLUMNS - 1) * self.width, 4)

    def clip(self, model):
        keys = [{"time": t * 2, "delta": {"x": t % COLUMNS * self.width, "y": t // COLUMNS * self.height}}
                for t in range(PERIOD)]
        return {"formatVersion": 1, "duration": PERIOD * 2, "holdLastKeyframe": False,
                "nodeAnimations": {box.name: anim._track(slide=keys) for box in model.nodes}}
