"""Circuitry roller shutters with one curtain across one or two rows.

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
SPANS = {"Solo": (-12, 12), "West": (-12, 16), "Middle": (-16, 16), "East": (-16, 12)}
HEIGHT = 64
CLEAR = HEIGHT - 3


def rows(tier):
    # The two-texel strip straddling a stack joint belongs half to each asset.
    # Both halves disappear inside the head slot on the same frame.
    edges = [0, *range(1, HEIGHT if tier == "Lower" else CLEAR + 1, 2)]
    if tier == "Lower":
        edges.append(HEIGHT)
    return list(zip(edges, edges[1:]))


def offset(tier):
    return HEIGHT if tier == "Upper" else 0


def clearance(tier):
    return CLEAR + (HEIGHT if tier else 0)


def band(tier):
    return 45 if tier else 27


@b.spatial
def enamel(face, w, h, where, seed, role, tier):
    """Register the slats and stripes to the cell, including the cut edge next to each guide."""
    x, y, _ = where.transpose(2, 0, 1)
    # The reverse face reads left to right in its own view. An adjacent door turned
    # halfway around then has exactly the same pattern at the seam. All periods divide 32.
    u = np.floor(16 + (x if face == "front" else -x)).astype(int)
    y = np.floor(y).astype(int) + offset(tier)
    stripe_y = band(tier)
    top = clearance(tier)
    course = np.where(y < stripe_y, y - 3, y - stripe_y - 8)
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
    stripe = (y >= stripe_y) & (y < stripe_y + 8)
    img[stripe, :3] = FRAME(0)
    tape = (y >= stripe_y + 1) & (y <= stripe_y + 6)
    phase = (u - y) % 16
    img[tape & (phase >= 8), :3] = FRAME(1)
    img[(y == stripe_y + 6) & (phase >= 8), :3] = FRAME(3)
    gold = tape & (phase < 8)
    img[gold, :3] = AMBER(2)
    img[gold & (y == stripe_y + 6), :3] = AMBER(4)
    img[gold & (y == stripe_y + 1), :3] = AMBER(1)
    img[gold & (phase == 0), :3] = AMBER(3)

    img[(y >= top - 2) | (y == 0), :3] = FRAME(0)
    img[y == 1, :3] = FRAME(2)
    img[y == 2, :3] = DEEP_TEAL(3)
    if role != "Middle":
        left, right = SPANS[role]
        inset = np.minimum(x - left if left > -16 else 3, right - x if right < 16 else 3)
        img[(inset < 1) & ~stripe, :3] = DEEP_TEAL(0)
        img[(inset < 2) & (inset > 1) & ~stripe & (row >= 2) & (y >= 3) & (y < top - 2), :3] = PEARL(1)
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
def guide(face, w, h, where, seed, tier):
    x, y, _ = where.transpose(2, 0, 1)
    lane = np.floor(abs(x) - 12).astype(int).clip(0, 3)
    img = px.image(FRAME, np.choose(lane, [0, 3, 2, 1]))
    img[lane == 1, :3] = DEEP_TEAL(2)
    if tier != "Upper":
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


def jamb(side, tier, paired):
    """Continuous guides with one lamp on each face and no cap at the stack joint."""
    x = -14 if side == "West" else 14
    height = HEIGHT if tier == "Lower" else CLEAR
    prefix = side if paired else ""
    parts = [Box(prefix + "Guide", (x, height / 2, 0), size=(4, height, 6),
                 paint={"*": b.shell(FRAME, 2), "front": guide(tier), "back": guide(tier)})]
    for face, z in (("Near", 3.5), ("Far", -3.5)):
        name = prefix + face
        if tier != "Upper":
            parts.extend([
                Box(name + "Foot", (x, 2.5, z), size=(4, 5, 1), paint=b.shell(FRAME, 3)),
                Box(name + "Heel", (x, 5.5, z), size=(2, 1, 1), paint=b.solid(PEARL, 1)),
            ])
        if tier != "Lower":
            parts.extend([
                Box(name + "Cap", (x, 59, z), size=(4, 4, 1), paint=b.shell(FRAME, 3)),
                Box(name + "Lip", (x, 56.5, z), size=(2, 1, 1), paint=b.solid(AMBER, 2)),
            ])
        if tier != "Upper":
            parts.append(Box(name + "Beacon", (x, 39, z), size=(2, 10, 1), paint=beacon(), shading="fullbright"))
    return parts


def section(role, tier, opened=False):
    parts = []
    if tier != "Lower":
        # The curtain passes behind both fascia strips before disappearing.
        trim = beam()
        parts.extend([
            Box("Cover", (0, 63.5, 0), size=(32, 1, 8), paint=trim),
            Box("NearFascia", (0, 62, 3), size=(32, 2, 2), paint=trim),
            Box("FarFascia", (0, 62, -3), size=(32, 2, 2), paint=trim),
        ])
    left, right = SPANS[role]
    if left > -16:
        parts.extend(jamb("West", tier, role == "Solo"))
    if right < 16:
        parts.extend(jamb("East", tier, role == "Solo"))
    skin = enamel(role, tier)
    paint = {"front": skin, "back": skin, "top": b.solid(PEARL, 3), "*": b.solid(FRAME, 1)}
    for i, (lo, hi) in enumerate(rows(tier)):
        y = lo + offset(tier)
        start = 3 if y < band(tier) else band(tier) + 8
        groove = start <= y < clearance(tier) - 2 and (y - start) % 6 == 0
        depth = 2 if groove else 4
        parts.append(Box(f"Leaf{i}", ((left + right) / 2, (lo + hi) / 2, 0),
                         size=(right - left, hi - lo, depth), paint=paint, hidden=opened))
    return Model(parts)


def roll(tier, opened):
    """One lift curve shared by both rows. Lower slats travel all the way into the upper hood."""
    top = clearance(tier)
    lift = [0, .5, *range(2, top, 2), top, top, top]
    last = len(lift) - 1
    tracks = {}
    for i, (lo, _) in enumerate(rows(tier)):
        travel = top - offset(tier) - lo
        stop = next(t for t, distance in enumerate(lift) if distance >= travel)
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


def collision(role, tier, opened):
    height = HEIGHT if tier == "Lower" else CLEAR
    bounds = []
    if tier != "Lower":
        bounds.append(((-16, CLEAR, -4), (16, HEIGHT, 4)))
    left, right = SPANS[role]
    if left > -16:
        bounds.append(((-16, 0, -4), (left, height, 4)))
    if right < 16:
        bounds.append(((right, 0, -4), (16, height, 4)))
    if not opened:
        bounds.append(((left, 0, -2), (right, height, 2)))
    # LowerMiddleOpen has no visible parts. Its Empty material allows passage,
    # while a narrow two-cell footprint preserves the filler above its base.
    return bounds or [((-16, 0, -.5), (-15, HEIGHT, .5))]


def roller_door():
    out = b.CIRCUITRY / "Common" / FOLDER
    hit = b.CIRCUITRY / "Server/Item/Block/Hitboxes/Infinite"
    states = {}
    base = section("Solo", "")
    for tier in ("", "Lower", "Upper"):
        skins = {}
        for action in ("Closed", "Open"):
            opened = action == "Open"
            clip = f"{PREFIX}Roll_{tier + '_' if tier else ''}{action}.blockyanim"
            b.write_small_json(out / clip, roll(tier, opened))
            for role in SPANS:
                solo = not tier and role == "Solo"
                label = ("" if solo else tier + role) + action
                state = {"CustomModelAnimation": FOLDER + clip, "CustomModelAnimationSpeed": 1, "Looping": False}
                states[label] = state
                if solo and not opened:
                    # The default model, skin and collision are written by architecture.block.
                    continue
                model = section(role, tier, opened)
                model.pack()
                b.write_report(PREFIX + label, model, px.CIRCUITRY)
                mesh = PREFIX + label + ".blockymodel"
                b.write_small_json(out / mesh, model.to_json())
                state["CustomModel"] = FOLDER + mesh
                if not solo:
                    skin = PREFIX + tier + role + ".png"
                    if opened:
                        assert np.array_equal(model.texture, skins[role]), label
                    else:
                        skins[role] = model.texture
                        save_png(model.texture, out / skin)
                    state["CustomModelTexture"] = [{"Texture": FOLDER + skin, "Weight": 1}]
                box = f"{KEY}_{label}" if solo else f"{KEY}_{tier}{role}_{action}"
                write_json(hit / f"{box}.json", hitbox_json(collision(role, tier, opened)))
                state["HitboxType"] = box
                if label == "LowerMiddleOpen":
                    state["Material"] = "Empty"
    return base, collision("Solo", "", False), states


if __name__ == "__main__":
    from architecture import shutter_door
    shutter_door(KEY)
