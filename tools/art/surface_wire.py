"""Surface wire, with a two-texel profile that turns through a block edge.

All masks are local to the placed block. A single occupied plane has four directed
ports. At a shared corner the planes join at the bend. Only parallel planes
without a connecting side can carry separate signals.
"""
from __future__ import annotations

from copy import deepcopy

import numpy as np

import build as b
from infinite_art import pixel as px, shapes as sh, wire_flow
from infinite_art.model import (Box, Model, face_corners, face_size, hitbox_json, qmatrix, quat, save_png,
                                texel_positions, write_json)
from infinite_art.render import render_icon


ITEM = "Signals_Surface_Wire"
ICON = f"Icons/ItemsGenerated/{ITEM}.png"
FOLDER = "Blocks/Infinite/Signals/Surface_Wire"
DISPLAY_FOLDER = "Items/Infinite/Signals/Surface_Wire"

# Down, up, north, south, west, east, in the same order as the runtime directions.
SUPPORTS = ((0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1), (-1, 0, 0), (1, 0, 0))
MOUNTS = (quat("x", 0), quat("x", 180), quat("x", 90), quat("x", -90), quat("z", -90), quat("z", 90))
CENTRE = np.array((0, 16, 0))


def _patterns():
    """Pack a library in floor coordinates. Only one length per arm reaches a placed model."""
    skin = b.cable_skin(2)
    patterns = {}
    for mask in range(16):
        nodes = [Box("Centre", (0, 1, 0), size=(6, 2, 6), shading="fullbright",
                     paint={**skin, "top": b.cable_trace(2, mask)})]
        for i, (name, x, z) in enumerate(b.SIGNAL_SIDES):
            if not mask & (1 << i):
                continue
            # Continue the conductor over the end. At an outside bend this face
            # meets the separate square corner piece, flush with the block edge.
            cap = ("back", "right", "front", "left")[i]
            for length in (13, 11):
                part = "Lead" if length == 13 else "Fold"
                r = 3 + length / 2
                size = (length, 2, 6) if x else (6, 2, length)
                nodes.append(Box(f"{part}_{name}", (x * r, 1, z * r), size=size, shading="fullbright",
                                 paint={**skin, cap: skin["top"]}))
        model = Model(nodes)
        model.pack()
        patterns[mask, 0] = model
    return patterns


def _plane(patterns, sheet, support, occupied, links, inputs, static=False):
    """Rotate the floor pattern onto one support, remapping directed ports with it."""
    q = MOUNTS[support.bit_length() - 1]
    rotation = np.rint(qmatrix(q)).astype(int)
    assert tuple(rotation @ SUPPORTS[0]) == SUPPORTS[support.bit_length() - 1]
    ports = [1 << SUPPORTS.index(tuple(rotation @ (x, 0, z))) for _, x, z in b.SIGNAL_SIDES]
    # The runtime numbers the four tangent directions by ascending direction ordinal.
    order = sorted(ports)

    def remap(bits):
        return sum(1 << i for i, port in enumerate(ports) if bits & (1 << order.index(port)))

    mask = remap(links)
    mesh = sheet.mesh(patterns[mask, 0], mask, 0, remap(inputs))
    for node in mesh["nodes"]:
        name = node["name"]
        if name != "Centre":
            port = ports[wire_flow.SIDES.index(name[-1])]
            # At an inside corner the strip with the larger support bit owns
            # the two-texel seam. The other stops flush against its top.
            folded = bool(occupied & port) and support < port
            if name.startswith("Fold") != folded:
                continue
        position = np.array(list(node["position"].values()))
        node["position"] = dict(zip("xyz", (CENTRE + rotation @ (position - CENTRE)).tolist()))
        node["orientation"] = dict(zip("xyzw", q))
        if static:
            # A separate, unanimated dark tile below the bright atlas lets one
            # face of an opposing pair stay dark without a third texture.
            for layout in node["shape"]["textureLayout"].values():
                layout["offset"]["x"] -= (wire_flow.COLUMNS - 1) * sheet.width
                layout["offset"]["y"] += wire_flow.ROWS * sheet.height
        yield node


def _bend_links(support, other, extend):
    """The two in-line ends of an elbow can connect independently of one another."""
    # Removing the support axis from the local direction order deletes two entries.
    port = other.bit_length() - 1 - (2 if other > support else 0)
    return (1 << port) | (1 << (port ^ 1) if extend else 0)


class _BendSheet(wire_flow.Sheet):
    """One additional pulse sheet for all directed inside bends, using the normal wire clips."""

    def __init__(self, sheet):
        self.width, self.height = sheet.width, sheet.height
        self.source = sheet.base
        self.base = np.zeros_like(sheet.base)
        self.distance = np.zeros_like(sheet.distance)
        self.used = np.zeros_like(sheet.distance, dtype=bool)
        self.tiles = {}

    def _pack(self, tile, distance):
        key = tile.shape, tile.tobytes(), distance.tobytes()
        if key not in self.tiles:
            h, w = tile.shape[:2]
            # Keep a clear texel between tiles, as on the ordinary pulse sheet.
            empty = ~np.lib.stride_tricks.sliding_window_view(self.used, (h, w)).any((2, 3))
            assert empty.any(), "Inside bends exceed the wire pulse page"
            y, x = np.unravel_index(empty.argmax(), empty.shape)
            self.used[max(y - 1, 0):y + h + 1, max(x - 1, 0):x + w + 1] = True
            self.base[y:y + h, x:x + w] = tile
            self.distance[y:y + h, x:x + w] = distance
            self.tiles[key] = (int(x), int(y))
        return self.tiles[key]

    def turn(self, plane, other, incoming):
        """Trace one continuous phase along the lead, centre pad and folded end."""
        toward = SUPPORTS[other.bit_length() - 1]
        for node in deepcopy(plane):
            position = np.array(list(node["position"].values())) - CENTRE
            axis = np.rint(qmatrix(tuple(node["orientation"].values()))).T @ toward
            size = tuple(node["shape"]["settings"]["size"].values())
            for face, layout in node["shape"]["textureLayout"].items():
                w, h = face_size(size, face)
                u, v = layout["offset"].values()
                x, y = u % self.width, v % self.height
                tile = self.source[y:y + h, x:x + w]
                assert tile.shape[:2] == (h, w) and tile[:, :, 3].all(), (node["name"], face)
                # The two last visible texels meet at the crease (16 - 2 - .5).
                # Both are phase zero. The outer cap at -16 leads or trails
                # by half a wire, matching the next block on either surface.
                along = position @ toward + texel_positions(face_corners(size, face), w, h) @ axis
                phase = np.clip((13.5 - along) / 29.5, 0, 1) * (-.5 if incoming else .5)
                tx, ty = self._pack(tile, np.where(tile[:, :, 0] > .4, phase, 0))
                layout["offset"] = {"x": u - x + tx, "y": v - y + ty}
            yield node


def _collision(nodes):
    """Coalesce adjacent strips sharing a cross section, preserving every open gap."""
    boxes = []
    for node in nodes:
        centre = np.array(list(node["position"].values()))
        axes = np.abs(np.rint(qmatrix(tuple(node["orientation"].values()))))
        half = axes @ list(node["shape"]["settings"]["size"].values()) / 2
        lo, hi = centre - half, centre + half
        for box_lo, box_hi in boxes:
            same = (lo == box_lo) & (hi == box_hi)
            if same.sum() == 2 and ((lo == box_hi) | (hi == box_lo)).any():
                box_lo[:] = np.minimum(box_lo, lo)
                box_hi[:] = np.maximum(box_hi, hi)
                break
        else:
            boxes.append((lo, hi))
    return hitbox_json([(lo.tolist(), hi.tolist()) for lo, hi in boxes])


def _wire_states():
    out = b.SIGNALS / "Common" / FOLDER
    boxes = b.SIGNALS / "Server/Item/Block/Hitboxes/Infinite"
    patterns = _patterns()
    sheet = wire_flow.Sheet(patterns)
    bends = _BendSheet(sheet)
    save_png(sheet.texture(0), out / "Dark.png")
    live = np.pad(sheet.texture(3), ((0, sheet.height), (0, 0), (0, 0)))
    live[-sheet.height:, :sheet.width] = sheet.base
    assert not px.off_palette(live, px.SIGNALS)
    save_png(live, out / "Pulse.png")

    # All strips use the same UV shift. The actual direction is baked into
    # each arm's UVs, so a single clip per node count covers all orientations.
    clip = sheet.clip(patterns[0, 0])
    track = clip["nodeAnimations"]["Centre"]
    states = {}
    animations = set()

    def model(name, nodes):
        for i, node in enumerate(nodes, 1):
            node.update(id=str(i), name=f"Strip{i}")
        b.write_small_json(out / f"{name}.blockymodel", {"nodes": nodes, "format": "prop", "lod": "auto"})

    def appearance(name, shape, moving=0, texture="Pulse"):
        if not moving:
            texture = "Dark"
        hitbox = f"{ITEM}_{shape}"
        state = {"CustomModel": f"{FOLDER}/{name}.blockymodel",
                 "CustomModelTexture": [{"Texture": f"{FOLDER}/{texture}.png", "Weight": 1}],
                 "HitboxType": hitbox, "InteractionHitboxType": hitbox}
        if moving:
            file = f"Pulse_{moving}.blockyanim"
            state.update(CustomModelAnimation=f"{FOLDER}/{file}", Looping=True)
            if moving not in animations:
                tracks = {f"Strip{i}": track for i in range(1, moving + 1)}
                b.write_small_json(out / file, {**clip, "nodeAnimations": tracks})
                animations.add(moving)
        return state

    for occupied in range(1, 64):
        faces = [1 << i for i in range(6) if occupied & (1 << i)]
        if len(faces) == 1:
            # Each trit means absent, outgoing or incoming. Dark states share
            # the all-outgoing mesh of the same shape.
            for code in range(81):
                ports = [code // (3 ** i) % 3 for i in range(4)]
                links = sum(1 << i for i, trit in enumerate(ports) if trit)
                inputs = sum(1 << i for i, trit in enumerate(ports) if trit == 2)
                nodes = list(_plane(patterns, sheet, occupied, occupied, links, inputs))
                shape = f"F{occupied}_{links}"
                name = f"L{occupied}_{code}"
                model(name, nodes)
                states[name] = appearance(name, shape, len(nodes))
                if not inputs:
                    b.write_small_json(boxes / f"{ITEM}_{shape}.json", _collision(nodes))
                    states[shape] = appearance(name, shape)
            continue

        # In-line bends draw just the connected ends. Side branches and larger
        # junctions use complete crosses.
        elbow = len(faces) == 2 and occupied not in (3, 12, 48)
        for ends in ([None, 0, 1, 2, 3] if elbow else [None]):
            suffix = str(occupied) if ends is None else f"{occupied}_{ends}"
            shape = f"D{suffix}"
            planes = []
            for i, face in enumerate(faces):
                links = 15 if ends is None else _bend_links(face, occupied ^ face, ends & (1 << i))
                planes.append(list(_plane(patterns, sheet, face, occupied, links, 0)))
            nodes = [node for plane in planes for node in plane]
            model(shape, nodes)
            b.write_small_json(boxes / f"{ITEM}_{shape}.json", _collision(nodes))
            states[shape] = appearance(shape, shape)
            # The original two-ended P token takes its input on the lower
            # support bit. Other tokens default to a source at the centre.
            base = f"P{suffix}"
            source = f"{base}_0" if ends == 3 else base
            states[source] = appearance(shape, shape, len(nodes))
            for inputs in (1, 2, 3):
                if not ends or inputs & ~ends:
                    continue
                name = base if ends == 3 and inputs == 1 else f"{base}_{inputs}"
                directed = [node for i, (face, plane) in enumerate(zip(faces, planes))
                            for node in bends.turn(plane, occupied ^ face, inputs & (1 << i))]
                model(name, directed)
                states[name] = appearance(name, shape, len(directed), "Bend")
        if occupied in (3, 12, 48):
            for lit in faces:
                name = f"P{occupied}_{lit}"
                nodes = list(_plane(patterns, sheet, lit, occupied, 15, 0))
                moving = len(nodes)
                nodes.extend(_plane(patterns, sheet, occupied ^ lit, occupied, 15, 0, static=True))
                model(name, nodes)
                states[name] = appearance(name, shape, moving)
    pulse = bends.texture(3)
    assert not px.off_palette(pulse, px.SIGNALS)
    save_png(pulse, out / "Bend.png")
    assert len(states) == 858
    return states


def _ribbon(across, tone):
    """Wrap the conductor around the six-texel axis. Both narrow ends stay navy."""
    skin = {"*": b.solid(px.CARBON, 2)}
    for dim, faces in zip("XYZ", (("left", "right"), ("top", "bottom"), ("front", "back"))):
        if dim != across:
            skin.update(dict.fromkeys(faces, b.cable_trace(tone)))
    return skin


def _display_piece(name, node, size, shades):
    """A centred, item-only piece with one mesh shared by all its power states."""
    out = b.SIGNALS / "Common" / DISPLAY_FOLDER
    items = b.SIGNALS / "Server/Item/Items/Infinite"
    across = "XYZ"[size.index(6)]
    mesh = Model([Box(node, (0, 0, 0), size=size, shading="fullbright", paint=_ribbon(across, 2))])
    mesh.pack()
    b.write_small_json(out / f"{name}.blockymodel", mesh.to_json())
    # Use the same conductor mask as wire_flow.Sheet, leaving the navy rails
    # untouched when switching pulse shades, including in the UV padding.
    core = mesh.texture[:, :, 0] > .4
    for face in mesh.placed:
        strip = core[face.y:face.y + face.h, face.x:face.x + face.w]
        if 6 in (face.w, face.h):
            rows = strip if face.w == 6 else strip.T
            assert np.all(rows == [False, True, True, True, True, False]), (name, face.face)
        else:
            assert not strip.any(), (name, face.face)
    for power, shade in {"Off": None, **shades}.items():
        texture = mesh.texture.copy()
        if shade is not None:
            texture[core, :3] = shade
        assert not px.off_palette(texture, px.SIGNALS)
        save_png(texture, out / f"{name}_{power}.png")
        write_json(items / f"Signals_Surface_{name}_{power}.json", {
            "TranslationProperties": {"Name": f"signals.items.{ITEM}.name"},
            "Icon": ICON, "Variant": True, "Model": f"{DISPLAY_FOLDER}/{name}.blockymodel",
            "Texture": f"{DISPLAY_FOLDER}/{name}_{power}.png",
            "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
        })


def _risers():
    """The vertical strip on a step runs the full height of the tread."""
    for axis in "XYZ":
        for normal in "XYZ":
            if axis == normal:
                continue
            size = tuple(32 if a == axis else 2 if a == normal else 6 for a in "XYZ")
            _display_piece(f"Rise_{axis}_{normal}", "Riser", size, {"On": px.CABLE_RED(4)})


def _bends():
    """Fill the 2x2 notch outside the supporting block, along the common edge.

    A strip on either face ends at the block boundary. A single square corner
    meets both strips without extending any of the straight runs into a neighbour.
    """
    # SurfaceRisers samples the pulse at the joint. Surface Wire always uses
    # the bright band. Ordinary wire also uses the lower two as strength falls.
    shades = {
        band + tone: ramp(index)
        for band, ramp in zip(("Low_", "Warm_", ""), px.CABLE_PULSE)
        for tone, index in (("Base", 0), ("On", 3), ("Crest", 7))
    }
    for across in "XYZ":
        size = tuple(6 if axis == across else 2 for axis in "XYZ")
        _display_piece(f"Bend_{across}", "Bend", size, shades)


@b.spatial
def _cheek(face, w, h, where, seed):
    """Two red elbow marks on a ceramic inlay distinguish this flat reel in the hotbar."""
    x, y, z = where.transpose(2, 0, 1)
    r = np.hypot(x, z)
    if face not in ("top", "bottom"):
        img = px.image(px.CARBON, np.where((y > 18) | (y < 2), 4, 2))
        img[r < 5, :3] = px.CARBON(1)
        return img
    img = px.image(px.CARBON, np.where(r > 11, 4, 2))
    ring = (r >= 5) & (r < 11)
    img[ring, :3] = px.CERAMIC(3)
    img[ring & (r < 6), :3] = px.CERAMIC(1)
    for u, v in ((x, z), (-x, -z)):
        bend = ((u >= -1) & (u < 7) & (v >= 5) & (v < 8)) | ((v >= -1) & (v < 7) & (u >= 5) & (u < 8))
        img[bend, :3] = px.SCARLET(3)
    return img


def _reel():
    rim = sh.ring(24, 8)
    cheek = _cheek()
    liner = b.solid(px.CARBON, 1)
    parts = sh.slab("Lower", rim, 1, 3, cheek)
    parts += sh.slab("LinerLow", rim, 3, 4, liner)
    parts += sh.slab("Coil", sh.ring(20, 8), 4, 16, b.reel_winding())
    parts += sh.slab("LinerHigh", rim, 16, 17, liner)
    parts += sh.slab("Upper", rim, 17, 19, cheek)
    parts += [
        Box("Ribbon", (11, 10, 7), size=(2, 6, 10), paint=_ribbon("Y", 5)),
        Box("Turn", (8, 10, 13), size=(8, 6, 2), paint=_ribbon("Y", 5)),
        Box("Socket", (2.5, 10, 13), size=(3, 8, 4), paint=b.shell(px.CARBON, 2)),
        Box("Plug", (0, 10, 13), size=(2, 6, 4), paint=b.shell(px.CERAMIC, 3)),
        Box("Contact", (-1.5, 10, 13), size=(1, 4, 2), paint=b.solid(px.SCARLET, 4)),
    ]
    reel = Model(parts)
    reel.pack()
    b.write_report("Surface_Wire_Held", reel, px.SIGNALS)
    save_png(render_icon(reel, yaw=-28, pitch=29), b.SIGNALS / "Common" / ICON)
    return b.held_item(b.SIGNALS, ITEM, reel)


def build_surface_wire():
    """Generate the wire, carried reel, step risers and outer bends."""
    seed = b._made[0]
    try:
        held = _reel()
        _risers()
        _bends()
        states = _wire_states()
        write_json(b.SIGNALS / f"Server/Item/Items/Infinite/{ITEM}.json", {
            "TranslationProperties": {"Name": f"signals.items.{ITEM}.name",
                                      "Description": f"signals.items.{ITEM}.description"},
            "Categories": ["Infinite.Signals"], "Icon": ICON, **held,
            "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
            "PlayerAnimationsId": "Block", "MaxStack": 100,
            "Recipe": {"Input": [{"ItemId": "Signals_Wire", "Quantity": 1}],
                       "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench",
                                             "Categories": ["Workbench_Tinkering"]}],
                       "OutputQuantity": 1},
            "BlockType": {
                "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **states["F1_0"],
                "VariantRotation": "Pipe", "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
                # SurfaceWires returns each paid piece, including ordinary wire in a mixed corner.
                "ParticleColor": "#E91030", "Gathering": {"Breaking": {"GatherType": "Benches", "DropList": "Empty"}},
                "InteractionHint": "signals.interactionHints.surfaceUse",
                "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Signals_SurfaceUse"}]}},
                "BlockEntity": {"Components": {"InfiniteSignalPart": {}, "SignalsSurfaceWire": {}}},
            },
        })
        b.edit_item_of_many_states(b.SIGNALS, ITEM, lambda block: block.update(State={"Definitions": states}))
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_surface_wire()
