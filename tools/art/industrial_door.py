"""Circuitry roller shutter sections for a row of industrial doors.

Run this file alone to rebuild the single door and its joined states.
"""
import numpy as np

import build as b
from infinite_art import anim, pixel as px
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, FRAME, PEARL


KEY = "Circuitry_Industrial_Door"
FOLDER = "Blocks/Infinite/Circuitry/Fittings/"
PREFIX = "Industrial_Door_"
# A four-texel guide at each outside end. No inset on an adjoining edge.
SPANS = {"West": (-12, 16), "Middle": (-16, 16), "East": (-16, 12)}
CLEAR = 61
# The lower seal is one texel high. Two-texel sections above it fit in the slot under the cap.
ROWS = [(0, 1)] + [(y, y + 2) for y in range(1, CLEAR, 2)]


@b.spatial
def enamel(face, w, h, where, seed, role):
    """Register the slats and stripes to the cell, including the cut edge next to each guide."""
    x, y, _ = where.transpose(2, 0, 1)
    # The reverse face reads left to right in its own view. An adjacent door turned
    # halfway around then has exactly the same pattern at the seam. All periods divide 32.
    u = np.floor(16 + (x if face == "front" else -x)).astype(int)
    y = np.floor(y).astype(int)
    course = np.where(y < 27, y - 3, y - 35)
    row = course % 6
    slat = course // 6
    # Offset the short lap joints and rivets between courses. The raised crown,
    # recessed return and bright top edge run unbroken from one jamb to the other.
    seam = (u - np.choose(slat % 4, [8, 23, 14, 20])) % 32
    tone = np.choose(row, [0, 1, 2, 3, 3, 4])
    img = px.image(PEARL, tone)
    img[row == 0, :3] = FRAME(3)
    img[(row == 1) & (slat % 2 == 1), :3] = PEARL(0)
    img[(seam == 0) & (row >= 2) & (row <= 4), :3] = PEARL(1)
    img[(seam == 1) & (row == 3), :3] = PEARL(4)
    for pin in (3, 29):
        img[(seam == pin) & (row == 3), :3] = FRAME(4)
        img[(seam == pin) & (row == 4), :3] = PEARL(4)

    # A single painted warning band on the broad centre slat.
    stripe = (y >= 27) & (y < 35)
    img[stripe, :3] = FRAME(0)
    tape = (y >= 28) & (y <= 33)
    phase = (u - y) % 16
    img[tape & (phase >= 8), :3] = FRAME(1)
    img[(y == 33) & (phase >= 8), :3] = FRAME(3)
    gold = tape & (phase < 8)
    img[gold, :3] = AMBER(2)
    img[gold & (y == 33), :3] = AMBER(4)
    img[gold & (y == 28), :3] = AMBER(1)
    img[gold & (phase == 0), :3] = AMBER(3)

    img[(y == 59) | (y == 60) | (y == 0), :3] = FRAME(0)
    img[y == 1, :3] = FRAME(2)
    img[y == 2, :3] = DEEP_TEAL(3)
    if role != "Middle":
        inset = x + 12 if role == "West" else 12 - x
        img[(inset < 1) & ~stripe, :3] = DEEP_TEAL(0)
        img[(inset < 2) & (inset > 1) & ~stripe & (row >= 2) & (y >= 3) & (y < 59), :3] = PEARL(1)
    return img


@b.spatial
def beam(face, w, h, where, seed):
    x, y, z = where.transpose(2, 0, 1)
    u = np.floor(16 + (x if face == "front" else -x)).astype(int)
    img = px.image(FRAME, np.where(y > 63, 4, np.where(y > 62, 2, 0)))
    if face in ("front", "back"):
        img[(y > 62) & (y < 63) & (u % 16 == 8), :3] = PEARL(1)
    if face == "top":
        img[abs(z) < 2, :3] = FRAME(2)
        img[(abs(z) < 1) & ((u + 4) % 16 < 8), :3] = FRAME(1)
    return img


@b.spatial
def guide(face, w, h, where, seed):
    x, y, _ = where.transpose(2, 0, 1)
    lane = np.floor(abs(x) - 12).astype(int).clip(0, 3)
    img = px.image(FRAME, np.choose(lane, [0, 3, 2, 1]))
    img[lane == 1, :3] = DEEP_TEAL(2)
    img[(y > 33) & (y < 45), :3] = FRAME(0)
    img[(lane == 2) & (np.floor(y).astype(int) % 16 == 12), :3] = PEARL(1)
    return img


@b.painter
def beacon(face, w, h, seed):
    img = px.fill(w, h, AMBER, 2)
    img[:, 0, :3] = AMBER(4)
    img[0, :, :3] = AMBER(3)
    img[-1, :, :3] = AMBER(1)
    return img


def jamb(role):
    """A pair of recessed lamps on the two faces of the outside guide only."""
    x = -14 if role == "West" else 14
    parts = [Box("Guide", (x, CLEAR / 2, 0), size=(4, CLEAR, 6),
                 paint={"*": b.shell(FRAME, 2), "front": guide(), "back": guide()})]
    for side, z in (("Near", 3.5), ("Far", -3.5)):
        parts.extend([
            Box(side + "Foot", (x, 2.5, z), size=(4, 5, 1), paint=b.shell(FRAME, 3)),
            Box(side + "Heel", (x, 5.5, z), size=(2, 1, 1), paint=b.solid(PEARL, 1)),
            Box(side + "Cap", (x, 59, z), size=(4, 4, 1), paint=b.shell(FRAME, 3)),
            Box(side + "Lip", (x, 56.5, z), size=(2, 1, 1), paint=b.solid(AMBER, 2)),
            Box(side + "Beacon", (x, 39, z), size=(2, 10, 1), paint=beacon(), shading="fullbright"),
        ])
    return parts


def section(role, opened=False):
    # The two fascia strips leave a real four-texel slot. A rising row can pass
    # behind both strips before disappearing, without touching the lid above.
    trim = beam()
    parts = [
        Box("Cover", (0, 63.5, 0), size=(32, 1, 8), paint=trim),
        Box("NearFascia", (0, 62, 3), size=(32, 2, 2), paint=trim),
        Box("FarFascia", (0, 62, -3), size=(32, 2, 2), paint=trim),
    ]
    if role != "Middle":
        parts.extend(jamb(role))
    left, right = SPANS[role]
    skin = enamel(role)
    paint = {"front": skin, "back": skin, "top": b.solid(PEARL, 3), "*": b.solid(FRAME, 1)}
    for i, (lo, hi) in enumerate(ROWS):
        start = 3 if lo < 27 else 35
        groove = (3 <= lo < 27 or 35 <= lo < 59) and (lo - start) % 6 == 0
        depth = 2 if groove else 4
        parts.append(Box(f"Leaf{i}", ((left + right) / 2, (lo + hi) / 2, 0),
                         size=(right - left, hi - lo, depth), paint=paint, hidden=opened))
    return Model(parts)


def roll(opened):
    """All sections travel together. Only hide a row when the whole row is inside the slot."""
    # Ease into a two-texel stride and take a short last step for the bottom seal.
    lift = [0, .5, *range(2, CLEAR, 2), CLEAR, CLEAR, CLEAR]
    last = len(lift) - 1
    tracks = {}
    for i, (lo, _) in enumerate(ROWS):
        stop = lift.index(CLEAR - lo)
        times = sorted({0, 1, 2, stop - 1, stop, last})
        points = [(t, lift[min(t, stop)]) for t in times]
        visibility = [(0, True), (stop, False)]
        if not opened:
            points = [(last - t, v) for t, v in reversed(points)]
            visibility = [(0, False), (last - stop, True)]
        tracks[f"Leaf{i}"] = anim._track(
            position=[anim._offset(t, (0, v, 0)) for t, v in points],
            visible=anim._seen(visibility, len(lift)))
    return {"formatVersion": 1, "duration": len(lift), "holdLastKeyframe": True, "nodeAnimations": tracks}


def collision(role, opened):
    bounds = [((-16, CLEAR, -4), (16, 64, 4))]
    left, right = SPANS[role]
    if left > -16:
        bounds.append(((-16, 0, -4), (left, CLEAR, 4)))
    if right < 16:
        bounds.append(((right, 0, -4), (16, CLEAR, 4)))
    if not opened:
        bounds.append(((left, 0, -2), (right, CLEAR, 2)))
    return bounds


def joined_states():
    out = b.CIRCUITRY / "Common" / FOLDER
    hit = b.CIRCUITRY / "Server/Item/Block/Hitboxes/Infinite"
    states, skins = {}, {}
    for action in ("Closed", "Open"):
        opened = action == "Open"
        clip = f"{PREFIX}Roll_{action}.blockyanim"
        b.write_small_json(out / clip, roll(opened))
        for role in SPANS:
            label = role + action
            model = section(role, opened)
            model.pack()
            b.write_report(PREFIX + label, model, px.CIRCUITRY)
            mesh = PREFIX + label + ".blockymodel"
            b.write_small_json(out / mesh, model.to_json())
            skin = PREFIX + role + ".png"
            if opened:
                assert np.array_equal(model.texture, skins[role]), label
            else:
                skins[role] = model.texture
                save_png(model.texture, out / skin)
            box = f"{KEY}_{role}_{action}"
            write_json(hit / f"{box}.json", hitbox_json(collision(role, opened)))
            states[label] = {"CustomModel": FOLDER + mesh,
                             "CustomModelTexture": [{"Texture": FOLDER + skin, "Weight": 1}],
                             "CustomModelAnimation": FOLDER + clip, "Looping": False, "HitboxType": box}
    return states


if __name__ == "__main__":
    from architecture import shutter_door
    shutter_door(KEY)
