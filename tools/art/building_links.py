"""Joining rails, grilles and glazed dividers. Rebuild with python tools/art/building_links.py."""
import json
import architecture as a
import build as b
from infinite_art.model import Box, Model, hitbox_json, write_json
from site_access import FINISHES

# Each rail exposes all four sides to the next piece, regardless of its initial yaw.
JOINS = {
    "Straight": ("default", "EW"),
    "Corner": ("Corner", "WS"),
    "T_Junction": ("T", "EWS"),
    "Cross_Junction": ("Cross", "EWSN"),
}


RULES = "Kinetic_Workshop_Rails"


def rules(rule_id=RULES, kind="Railing", joins=JOINS, root=b.KINETIC):
    tag = "Infinite_" + kind
    write_json(root / f"Server/TagPatterns/{tag}.json", {"Op": "Equals", "Tag": "Infinite=" + kind})
    faces = {"E": "East", "W": "West", "N": "North", "S": "South", "U": "Up", "D": "Down"}

    def tags(sides):
        return {faces[side]: [tag] for side in sides}

    vertical = "Middle" in joins
    everywhere = tags("EWNSUD" if vertical else "EWNS")
    shapes = {kind: {"Type": "TagPattern", "TagPattern": tag, "FaceTags": everywhere}}
    for name in joins:
        shapes[name] = {"Type": "Templated", "TemplateId": name, "FaceTags": everywhere}
    patterns = []
    arrangements = [("Cross_Junction", "EWNS"), ("T_Junction", "EWS"), ("Corner", "WS"),
                    ("Straight", "EW"), ("End" if "End" in joins else "Straight", "E")]
    if vertical:
        arrangements.extend([("Middle", "UD"), ("Head", "D"), ("Foot", "U")])
    arrangements.append(("Pier" if "Pier" in joins else "Straight", ""))
    for name, sides in arrangements:
        match = {"Type": "FaceTag", "FaceTags": tags(sides) if sides else everywhere, "MatchType": "All" if sides else "Any"}
        patterns.append({"Rule": match if sides else {"Type": "Not", "Rule": match},
                         "TransformRulesWithOrientation": True, "RotationTransforms": [{"Yaw": "All"}],
                         "Output": {"ShapeId": name}})
    write_json(root / f"Server/Item/ConnectedBlockRuleSets/{rule_id}.json", {"Shapes": shapes, "Patterns": patterns})


def grille(arms, body, trim, accent):
    parts = [
        Box("Post", (0, 16, 0), size=(4, 32, 4), paint=b.metal(body)),
        Box("Sleeve", (0, 16, 0), size=(5, 5, 5), paint=b.metal(accent)),
    ]
    boxes = [((-2.5, 0, -2.5), (2.5, 32, 2.5))]
    for side in arms:
        along_x = side in "EW"
        sign = 1 if side in "ES" else -1

        def beam(name, d, y, length, height, depth, metal):
            center = (sign * d, y, 0) if along_x else (0, y, sign * d)
            size = (length, height, depth) if along_x else (depth, height, length)
            parts.append(Box(side + name, center, size=size, paint=b.metal(metal)))

        for n, y in enumerate((3, 29)):
            beam(f"Bar{n}", 9, y, 14, 3, 3, body)
            beam(f"Clip{n}", 4, y, 2, 4, 4, trim)
        for n, d in enumerate((7, 13)):
            beam(f"Rod{n}", d, 16, 2, 23, 2, trim)
            beam(f"Lock{n}", d, 16, 3, 3, 3, accent)
        low, high = sorted((2.5 * sign, 16 * sign))
        boxes.append(((low, 0, -2), (high, 32, 2)) if along_x else ((-2, 0, low), (2, 32, high)))
    return Model(parts), boxes


def shape(key, state, model, boxes, ramps):
    model.pack()
    b.write_report(key + "_" + state, model, ramps or a.px.KINETIC)
    name = key.removeprefix("Kinetic_") + "_" + state
    folder = "Blocks/Infinite/Kinetic/Fittings/"
    root = b.KINETIC / "Common" / folder
    model.save(root / (name + ".blockymodel"), root / (name + ".png"))
    collider = "Kinetic_" + name
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{collider}.json", hitbox_json(boxes))
    return {"CustomModel": folder + name + ".blockymodel",
            "CustomModelTexture": [{"Texture": folder + name + ".png", "Weight": 1}],
            "HitboxType": collider, "VariantRotation": "NESW"}


def connected(key, make, materials, count, ramps=None):
    variants = {}
    models = {}
    for pattern, (state, arms) in JOINS.items():
        model, boxes = make(arms)
        models[pattern] = {"State": state}
        if state == "default":
            a.block(key, model, materials, count, boxes, turn="Wall", building=True, ramps=ramps)
        else:
            variants[state] = shape(key, state, model, boxes, ramps)

    def join(block):
        block["ConnectedBlockRuleSet"] = {"Type": "Patterned", "RuleSetId": RULES, "TemplatedShapes": models}
        block["State"] = {"Definitions": variants}

    path = b.KINETIC / f"Server/Item/Items/Infinite/{key}.json"
    data = json.loads(path.read_text(encoding="utf-8"))
    data["Tags"] = {"Infinite": ["Railing"]}
    join(data["BlockType"])
    write_json(path, data)


def build():
    rules()
    seed = b._made[0]
    try:
        for n, (finish, (body, trim, accent, _)) in enumerate(FINISHES.items()):
            b._made[0] = 1020000 + 1000 * n
            connected(f"Kinetic_{finish}_Bars", lambda arms: grille(arms, body, trim, accent),
                      [(f"Kinetic_{finish}_Casing", 1), (a.IRON, 3)], 8)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
