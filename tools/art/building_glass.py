"""Edge-framed glass and thin leaded panes. Run python tools/art/building_glass.py."""
from itertools import combinations, product
import json
import architecture as a
import build as b
import building_links
from infinite_art import pixel as px
from infinite_art.model import Box, Model, write_json
from power_colours import WOOL, material

FOLDER = "Blocks/Infinite/Kinetic/Glazing/"
RULES = "Kinetic_Glass"


@b.painter
def glints(face, w, h, seed, tint, sheet=None):
    """Offset paired highlights and a fine coloured stipple keep views through the pane clear."""
    x, y = px.grid(w, h)
    img = px.fill(w, h, tint, 2)
    img[..., 3] = 0
    if sheet and face not in sheet:
        return img
    u = w - x - 1 if face in ("back", "left", "bottom") else x
    stripe = (u + y) % 32
    edge = (stripe == 6) | (stripe == 10) | (stripe == 11)
    img[(y % 4 == 0) & ((u + y // 2) % 4 == 0), :3] = tint.colours[1]
    img[edge, :3] = tint.colours[3]
    img[(stripe == 10) & ((u // 4) % 2 == 0), :3] = tint.colours[4]
    img[edge | ((stripe == 23) & ((u % 7) < 4)) | ((y % 4 == 0) & ((u + y // 2) % 4 == 0)), 3] = 1
    return img


def pane(arms, tint):
    parts = [
        Box("Came", (0, 16, 0), size=(4, 32, 4), paint=b.metal(tint)),
        Box("Tie", (0, 9, 0), size=(5, 3, 5), paint=b.metal(px.BRASS)),
    ]
    boxes = [((-2.5, 0, -2.5), (2.5, 32, 2.5))]
    for side in arms:
        along_x = side in "EW"
        sign = 1 if side in "ES" else -1
        faces = ("front", "back") if along_x else ("left", "right")

        def bar(name, y, height, depth, paint):
            center = (sign * 9, y, 0) if along_x else (0, y, sign * 9)
            size = (14, height, depth) if along_x else (depth, height, 14)
            parts.append(Box(side + name, center, size=size, paint=paint))

        bar("Glass", 19.5, 19, 1, glints(tint, faces))
        bar("Kick", 6, 6, 1, glints(tint, faces))
        bar("Head", 30.5, 3, 3, b.metal(tint))
        bar("Foot", 1.5, 3, 3, b.metal(tint))
        bar("Solder", 9.5, 1, 2, b.metal(px.BRASS))
        low, high = sorted((2.5 * sign, 16 * sign))
        boxes.append(((low, 0, -1.5), (high, 32, 1.5)) if along_x else ((-1.5, 0, low), (1.5, 32, high)))
    return Model(parts), boxes


def glass(tint):
    # An edge survives only when both of its adjoining faces are exposed.
    parts = [Box("Sheet", (0, 16, 0), size=(31, 31, 31), paint=glints(tint))]
    sides = {s: [] for s in b.CABLE_SIDES}
    for count in (2, 3):
        for axes in combinations(("WE", "DU", "NS"), count):
            for faces in product(*axes):
                at = [0, 16, 0]
                size = [28, 28, 28]
                for side in faces:
                    axis, sign = b.CABLE_SIDES[side]
                    at[axis] += sign * 15
                    size[axis] = 2
                member = Box("Bead" + "".join(faces), tuple(at), size=tuple(size),
                             paint=b.metal(tint if count == 2 else px.BRASS))
                for side in faces:
                    sides[side].append(member)
                parts.append(member)
    return Model(parts), list(sides.values())


def variants(model, sides, emit):
    models, states = {"Held": {"State": "default"}}, {}
    for mask, joined in enumerate(b.cable_side_sets()):
        state = "Join" + joined if mask else "default"
        models[joined or "None"] = {"State": state}
        if mask:
            filename = FOLDER + state + ".blockymodel"
            if emit:
                cut = b.wire_variant(model, sides, [], 63 ^ mask, 0)
                b.write_small_json(b.KINETIC / "Common" / filename, cut.to_json())
            states[state] = {"CustomModel": filename}
    return models, states


def finish(key, code, joins=None):
    path = b.KINETIC / f"Server/Item/Items/Infinite/{key}.json"
    data = json.loads(path.read_text(encoding="utf-8"))
    block = data["BlockType"]
    block.update(BlockParticleSetId="Glass", BlockSoundSetId="Glass", ParticleColor="#" + code)
    if joins:
        models, definitions = joins
        data["Tags"] = {"Infinite": ["Glazing"]}
        block["ConnectedBlockRuleSet"] = {"Type": "Patterned", "RuleSetId": RULES, "TemplatedShapes": models}
        block["State"] = {"Definitions": definitions}
    write_json(path, data)


def build():
    write_json(b.KINETIC / "Server/TagPatterns/Infinite_Glazing.json", {"Op": "Equals", "Tag": "Infinite=Glazing"})
    write_json(b.KINETIC / f"Server/Item/ConnectedBlockRuleSets/{RULES}.json", b.connection_rules("Glazing", {}))
    seed = b._made[0]
    try:
        for name, code in {"Clear": "85cad3", **WOOL}.items():
            b._made[0] = 1040000
            tint = material(name, code)
            ramps = px.KINETIC + (tint,)
            clear = name == "Clear"
            base = "Kinetic_Clear" if clear else "Kinetic_Stained_" + name
            costs = [("Soil_Sand", 4), ("Ingredient_Crystal_White", 1)] if clear else [
                ("Kinetic_Clear_Glass", 8), ("Cloth_Block_Wool_" + name, 1)]
            whole, sides = glass(tint)
            a.block(base + "_Glass", whole, costs, 8, turn=None, building=True, ramps=ramps)
            finish(base + "_Glass", code, variants(whole, sides, clear))
            building_links.connected(base + "_Pane", lambda arms: pane(arms, tint), [(base + "_Glass", 1)], 2, ramps)
            finish(base + "_Pane", code)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
