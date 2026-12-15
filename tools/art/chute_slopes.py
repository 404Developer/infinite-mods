"""Four orientations of the Chute's inclined outlet, plus its folded stop."""
import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, hitbox_json, write_json

ID = "Kinetic_Chute"
DIR = "Blocks/Infinite/Kinetic/Chutes"


def sloped(turn=None):
    b._made[0] = 87410
    mouth = [p for p in b.chute_model().nodes if p.name.startswith(("Funnel", "Mouth", "Rim"))]
    mouth.extend(sh.slab("Socket", sh.rounded(20, 20, (2, 1)), 13, 16, b.metal(px.BRASS)))
    if turn is None:
        mouth.extend(sh.slab("Stop", sh.rounded(18, 18, (2, 1)), 8, 13, b.metal(px.GRAPHITE)))
        mouth.extend(sh.slab("Lock", sh.rounded(20, 20, (2, 1)), 5, 8, b.metal(px.RED)))
        return Model(mouth)
    parts = [Box("Runner", (0, 0, 0), size=(14, 24, 7), paint=b.metal(px.STEEL))]
    for i, y in enumerate((-7, 0, 7)):
        parts.append(Box(f"Strap{i}", (0, y, 0), size=(17, 2, 9),
                         paint=b.metal(px.BRASS if i != 1 else px.COBALT)))
    for i, x in enumerate((-7, 7)):
        parts.append(Box(f"Ridge{i}", (x, 0, .5), size=(1, 20, 3), paint=b.metal(px.GRAPHITE)))
    outlet = [Node("Incline", (0, 9.25, 13), quat("x", -60), children=parts)]
    outlet.extend(sh.slab("Heel", sh.rounded(16, 16, (2, 1)), 10, 13, b.metal(px.STEEL)))
    ferrule = sh.slab("Skirt", sh.rounded(13, 13, (2, 1)), .25, 2.25, b.metal(px.BRASS))
    ferrule.extend(sh.slab("Spout", sh.rounded(12, 12, (2, 1)), 2.25, 5.25, b.metal(px.STEEL)))
    outlet.append(Node("Drain", (0, 0, 25), children=ferrule))
    return Model(mouth + [Node("Outlet", rot=quat("y", turn), children=outlet)])


def build_slopes():
    common = b.KINETIC / "Common" / DIR
    common.mkdir(parents=True, exist_ok=True)
    states = {}
    original = b._made[0]
    try:
        for name, turn in (("SlopeSouth", 0), ("SlopeWest", -90), ("SlopeNorth", 180), ("SlopeEast", 90), ("Blocked", None)):
            body = sloped(turn)
            body.pack()
            b.write_report(name, body, px.KINETIC)
            lo, hi = body.bounds()
            assert lo[1] >= 0 and hi[1] <= 32 and max(abs(lo[0]), abs(lo[2]), hi[0], hi[2]) <= 32
            body.save(common / (name + ".blockymodel"), common / (name + ".png"))
            states[name] = {"CustomModel": f"{DIR}/{name}.blockymodel",
                            "CustomModelTexture": [{"Texture": f"{DIR}/{name}.png", "Weight": 1}],
                            "HitboxType": ID + "_Inclined"}
        boxes = [((-14, 16, -14), (14, 32, 14)), ((-10, 10, -10), (10, 16, 10))]
        write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{ID}_Inclined.json", hitbox_json(boxes))
        b.edit_item(b.KINETIC, ID, lambda block: block.update(State={"Definitions": states}))
    finally:
        b._made[0] = original


if __name__ == "__main__":
    build_slopes()
