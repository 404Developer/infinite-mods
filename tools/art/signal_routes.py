"""Two insulated traces on a bridge and a four-way wire junction with individual shutters."""

import build as b
from infinite_art import shapes as sh
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import CARBON, CERAMIC, SIGNALS

ROOT = b.SIGNALS
BASE = "Blocks/Infinite/Signals/"
OUT = ROOT / "Common" / BASE


def lead(name, x, z, start, end, low, high, tone):
    radius = (start + end) / 2
    size = (end - start, high - low, 6) if x else (6, high - low, end - start)
    skin = b.cable_skin(tone) if tone else b.solid(CARBON, 1)
    return Box(name, (x * radius, (low + high) / 2, z * radius), size=size, paint=skin, shading="fullbright")


def crossing(along, across):
    # Lower wire goes straight under the ceramic insulator. The other climbs in two steps.
    tone = 5 if across else 2
    parts = [
        lead("Lower", 0, 1, -16, 16, 0, 2, 5 if along else 2),
        *sh.slab("Insulator", sh.rounded(14, 10, (1,)), 2, 3, b.shell(CERAMIC, 3)),
        lead("Upper", 1, 0, -7, 7, 3, 5, tone),
    ]
    for tag, x in (("E", 1), ("W", -1)):
        parts.extend([
            lead("Landing" + tag, x, 0, 9, 16, 0, 2, tone),
            lead("Step" + tag, x, 0, 7, 9, 0, 4, tone),
            Box("Foot" + tag, (x * 5, 1, 0), size=(4, 2, 8), paint=b.shell(CARBON, 2)),
        ])
    return Model(parts)


def junction(mask, lit):
    tone = 5 if lit else 2
    parts = [
        *sh.slab("Base", sh.rounded(16, 16), 0, 2, b.shell(CARBON, 2)),
        *sh.slab("Ring", sh.rounded(14, 14), 2, 3, b.shell(CERAMIC, 3)),
        Box("Junction", (0, 4, 0), size=(6, 2, 6), shading="fullbright",
            paint={**b.cable_skin(tone), "top": b.cable_trace(tone, mask)}),
    ]
    for i, (tag, x, z) in enumerate(b.SIGNAL_SIDES):
        active = bool(mask & (1 << i))
        parts.extend([
            lead("Contact" + tag, x, z, 8, 16, 0, 2, tone if active else None),
            lead("Tap" + tag, x, z, 3, 7, 3, 5, tone if active else None),
            lead("Riser" + tag, x, z, 7, 8, 2, 5, tone if active else None),
        ])
        if not active:
            parts.append(Box("Shutter" + tag, (x * 10, 2.5, z * 10),
                             size=(2, 1, 6) if x else (6, 1, 2), paint=b.solid(CERAMIC, 4)))
    return Model(parts)


def build_part(name, variants, idle, recipe):
    key = "Signals_" + name
    icon = f"Icons/ItemsGenerated/{key}.png"
    states = {}
    meshes = {}
    for state, (shape, model) in variants.items():
        model.pack()
        label = f"{name}_{state}"
        mesh = name + shape + ".blockymodel"
        if mesh not in meshes:
            meshes[mesh] = model.to_json()
            b.write_small_json(OUT / mesh, meshes[mesh])
        else:
            assert model.to_json() == meshes[mesh]
        b.write_report(label, model, SIGNALS)
        save_png(model.texture, OUT / f"{label}.png")
        states[state] = {"CustomModel": BASE + mesh, "CustomModelTexture": [
            {"Texture": BASE + label + ".png", "Weight": 1}]}
    plain = variants[idle][1]
    save_png(b.render_icon(plain, yaw=-32, pitch=47), ROOT / "Common" / icon)
    write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json([
        ((-8, 0, -8), (8, 5, 8)), ((-16, 0, -3), (16, 3, 3)), ((-3, 0, -16), (3, 3, 16))]))
    write_json(ROOT / f"Server/Item/Items/Infinite/{key}.json", {
        "TranslationProperties": {t: f"signals.items.{key}.{t.lower()}" for t in ("Name", "Description")},
        "Categories": ["Infinite.Signals"], "Icon": icon, "PlayerAnimationsId": "Block",
        **b.held_item(ROOT, key, plain),
        "Recipe": {"Input": [{"ItemId": item, "Quantity": count} for item, count in recipe],
                   "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]},
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "Pipe",
            "HitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#E91030",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"InfiniteSignalPart": {name: True}}},
            **states.pop(idle), "State": {"Definitions": states},
        },
    })


def build_routes():
    build_part("Crossing", {state: ("", crossing(i & 1, i & 2))
                            for i, state in enumerate(("Dark", "Along", "Across", "Both"))},
               "Dark", [("Signals_Wire", 2), ("Ingredient_Bar_Iron", 1)])
    build_part("Junction", {f"{status}{mask}": (str(mask), junction(mask, lit))
                            for lit, status in enumerate(("Dark", "Live")) for mask in range(lit, 16)},
               "Dark15", [("Signals_Wire", 4), ("Ingredient_Bar_Copper", 1)])


if __name__ == "__main__":
    build_routes()
