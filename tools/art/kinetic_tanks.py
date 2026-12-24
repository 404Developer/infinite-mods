"""Generate mechanical tanks and their four-sided liquid indicators."""

import build as b
from industrial_fluids import ACCENTS, PORTABLE as LIQUIDS
from tank_windows import mark
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL

ROOT = b.KINETIC
COMMON = ROOT / "Common"
BLOCKS = "Blocks/Infinite/Kinetic"


def dial(img, pressure):
    # Leave the graduated sight strip exposed at left. Each position matches an admission step.
    for dx in range(-6, 7):
        for dy in range(-6, 7):
            radius = dx * dx + dy * dy
            if radius > 40:
                continue
            material, tone = (GRAPHITE, 0) if radius >= 35 else (
                (BRASS, 4 if dx + dy < 0 else 2) if radius >= 23 else (IVORY, 2 if dy < 0 else 1))
            px.put(img, material, tone, 11 + dx, 8 + dy)
    ticks = ((-4, 1), (-3, -3), (0, -4), (3, -3), (4, 1))
    for i, (dx, dy) in enumerate(ticks):
        px.put(img, TEAL if i == 4 else GRAPHITE, 1, 11 + dx, 8 + dy)
    dx, dy = ticks[pressure]
    for step in range(1, 5):
        px.put(img, RED, 2, 11 + round(step * dx / 4), 8 + round(step * dy / 4))
    px.put(img, GRAPHITE, 0, 11, 8)


@b.painter
def pane(face, w, h, seed, level, lava, closed, drain, fluid, pressure):
    """Eight bucket marks beside a coloured sight glass, with highlight and meniscus."""
    img = px.fill(w, h, GRAPHITE, 0)
    px.inset(img, STEEL, 0, 0, w - 1, h - 1, 0, 2)
    if closed:
        for top in range(1, 17, 4):
            px.rect(img, COBALT, 2, 1, top, w - 2, top + 3)
            px.raised(img, COBALT, 1, top, w - 2, top + 3)
            for x in (2, 16):
                px.rivet(img, x, top + 1)
        if pressure is not None:
            dial(img, pressure)
        return img

    surface = h - 1 - 2 * level
    colour, sheen = LIQUIDS.get(fluid, (RED, BRASS) if lava else (TEAL, TEAL))
    for y in range(1, h - 1):
        wet = y >= surface
        base = colour if wet else COBALT
        px.rect(img, base, 1 if wet else 0, 2, y, w - 3, y)
        px.rect(img, base, 2 if wet else 1, 4, y, 6, y)
        px.rect(img, base, 0 if wet else 1, 14, y, 15, y)
        if y == surface:
            px.rect(img, sheen, 3, 2, y, w - 3, y)
            px.rect(img, IVORY, 3, 4, y, 6, y)
        elif wet and lava:
            px.rect(img, COPPER, 2 if y % 4 else 3, 7 + y % 3, y, 10 + y % 4, y)
        if y % 2:
            px.rect(img, IVORY, 1 if not wet else 3, 2, y, 4 if y % 8 == 1 else 2, y)
    for x, y in ((8, 5), (9, 4), (10, 3), (11, 2), (12, 3), (14, 13), (15, 12), (16, 11)):
        if not drain:
            px.put(img, STEEL if y < surface else sheen, 2 if y < surface else 3, x, y)
    mark(img, fluid)
    if pressure is not None:
        dial(img, pressure)
    if drain:
        for top in (4, 9):
            for x in range(6, 14):
                row = top + min(x - 6, 13 - x)
                px.rect(img, BRASS, 4, x, row, x, row + 1)
    return img


@b.painter
def cap(face, w, h, seed, lava, drain, fluid):
    img = px.fill(w, h, GRAPHITE, 1)
    px.inset(img, STEEL, 0, 0, w - 1, h - 1)
    if drain:
        px.vent(img, STEEL, 2, 2, w - 3, h - 3, pitch=2)
    else:
        colour, sheen = LIQUIDS.get(fluid, (RED, BRASS) if lava else (TEAL, TEAL))
        for y, half in enumerate((1, 1, 2, 3, 3, 3, 2), 2):
            px.rect(img, colour, 2 if y < 7 else 1, 6 - half, y, 5 + half, y)
            px.put(img, sheen, 3, 6 - half, y)
        px.put(img, IVORY, 3, 4, 5)
    return img


def model(creative, level=0, lava=False, closed=False, drain=False, fluid="", pressure=None):
    b._made[0] = 29000
    enamel = RED if creative else COBALT
    parts = []
    for name, width, low, high, colour in (
        ("Shoe", 30, 0, 2, STEEL), ("Foot", 32, 2, 5, enamel), ("LowerRim", 30, 5, 7, BRASS),
        ("UpperRim", 30, 25, 27, BRASS), ("Lid", 32, 27, 30, enamel), ("Seal", 28, 30, 31, enamel)
    ):
        parts += sh.slab(name, sh.rounded(width, width, (4, 2, 1, 1)), low, high, b.metal(colour))
    parts += sh.slab("Collar", sh.square_ring(18, 12, steps=(4, 3, 2, 1)), 31, 32, b.metal(BRASS))
    parts.append(Box("Inlet", (0, 31.5, 0), size=(12, 1, 12), paint={"top": cap(lava, drain, fluid), "*": b.plain(STEEL)}))
    parts.append(Box("Drum", (0, 16, 0), size=(24, 18, 24), paint=b.metal(GRAPHITE)))
    glass = pane(level, lava, closed, drain, fluid, pressure)
    for i in range(4):
        parts.append(Node("Frame", rot=quat("y", i * 90), children=[
            Box("Window", (0, 16, 13), size=(20, 18, 2), paint={"front": glass, "*": b.plain(STEEL)}),
            Box("Column", (12.5, 16, 12.5), size=(5, 18, 5), paint=b.metal(enamel)),
            Box("Rib", (12, 16, 15.5), size=(2, 16, 1), paint=b.metal(STEEL)),
            Box("Edge", (-12, 16, 15.5), size=(2, 16, 1), paint=b.metal(STEEL)),
            *[Box("Clip", (13, y, 13), size=(5, 3, 5), paint=b.metal(BRASS)) for y in (5.5, 26.5)],
            *[Box("Clamp", (0, y, 15.5), size=(8, 2, 1), paint=b.metal(BRASS)) for y in (6, 26)],
            Box("Bolt", (10, 31.5, 10), size=(3, 1, 3), paint=b.metal(BRASS))
        ]))
    return Model(parts)


def tank(creative=False):
    name = "Creative_Fluid_Tank" if creative else "Fluid_Tank"
    key = "Kinetic_" + name
    base = f"{BLOCKS}/{name}"
    body = model(creative, 8 if creative else 0)
    b.block(ROOT, "Kinetic", name, key, body, [((-16, 0, -16), (16, 32, 16))], px.KINETIC)

    states = {}

    def texture(state=""):
        path = base + ("_" + state if state else "") + ".png"
        return [{"Texture": path, "Weight": 1}]

    def variant(state, **look):
        changed = model(creative, **look)
        changed.pack()
        b.write_report(key + "_" + state, changed, px.KINETIC + ACCENTS)
        assert body.to_json() == changed.to_json()
        tex = texture(state)
        save_png(changed.texture, COMMON / tex[0]["Texture"])
        states[state] = {"CustomModelTexture": tex}
        if look.get("lava"):
            states[state]["Light"] = {"Color": ("#421", "#521", "#632", "#742", "#852", "#a52", "#c62", "#f82")[look["level"] - 1]}

    if creative:
        variant("Lava", level=8, lava=True)
        variant("Drain", drain=True)
        for fluid in LIQUIDS:
            variant(fluid, level=8, fluid=fluid)
    else:
        variant("Covered", closed=True)
        for pressure in range(5):
            variant(f"Boiler{pressure}Covered", closed=True, pressure=pressure)
            for level in range(9):
                variant(f"Boiler{pressure}Water{level}", level=level, pressure=pressure)
        for level in range(1, 9):
            variant(f"Fill{level}", level=level)
            variant(f"Lava{level}", level=level, lava=True)
            for fluid in LIQUIDS:
                variant(f"{fluid}{level}", level=level, fluid=fluid)

    item = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Logistics"], "Tags": {"Infinite": ["FluidPort", "ItemPort"] if creative else ["FluidPort"]},
        "Icon": f"Icons/ItemsGenerated/{key}.png",
        "IconProperties": {"Scale": 0.6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(ROOT, key, body),
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "CustomModel": base + ".blockymodel", "CustomModelTexture": texture(), "HitboxType": key,
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
            "ParticleColor": "#B21E1E" if creative else "#123D8F",
            "InteractionHint": "kinetic.interactionHints.creativeTank" if creative else "kinetic.interactionHints.tank",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticTankUse"}]}},
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"KineticTank": {"Creative": creative}}},
            "State": {"Definitions": states},
        },
    }
    if not creative:
        item["Recipe"] = {
            "Input": [{"ItemId": "Kinetic_Plate_Copper", "Quantity": 2}, {"ResourceTypeId": "Wood_Planks", "Quantity": 6}],
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    write_json(ROOT / f"Server/Item/Items/Infinite/{key}.json", item)


if __name__ == "__main__":
    tank()
    tank(creative=True)
