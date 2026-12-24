"""A violet crystal rosette in a machined cradle, with an optical contact on every face."""

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, FRAME, PEARL, VIOLET

KEY = "Circuitry_Prism_Seed"
TEXTURE = "BlockTextures/Infinite/Circuitry/Prism_Seed.png"
ICON = f"Icons/ItemsGenerated/{KEY}.png"


@b.painter
def surface(face, w, h, seed):
    x, y = px.grid(w, h)
    u, v = np.abs(2*x-31)//2, np.abs(2*y-31)//2
    hi, lo = np.maximum(u, v), np.minimum(u, v)
    tint = px.tiles(x, y, seed, tw=4, th=3, p=.6)
    art = px.image(FRAME, 1 + tint + (y < 15))
    rim = (hi >= 13) & (u+v <= 24) & (lo >= 2)
    art[rim] = px.image(PEARL, 1 + tint + (hi == 14) + (y < 10))[rim]
    art[(lo >= 11) & (hi <= 13), :3] = DEEP_TEAL(0)
    art[(lo >= 12) & (hi <= 13), :3] = AMBER(2)
    ring = (hi < 12) & (u+v <= 16)
    art[ring] = px.image(DEEP_TEAL, 1 + tint + (u+v == 16))[ring]
    art[(lo <= 1) & (hi >= 12), :3] = VIOLET(0)
    art[(lo == 0) & (hi >= 12), :3] = VIOLET(3)
    for a, b in ((x, y), (y, 31-x), (31-x, 31-y), (31-y, x)):
        # Four bevels around a small light-coloured core.
        m, n = a-15, b-5
        edge = abs(2*m-1) + abs(n-4)
        art[(edge <= 8) & (n <= 8), :3] = FRAME(0)
        petal = (edge <= 6) & (n <= 7)
        art[petal] = px.image(VIOLET, 1 + (m <= 0) + (n < 4) - (n >= 6))[petal]
        art[(m == 0) & (n >= 1) & (n <= 3), :3] = PEARL(4)
    art[u+v <= 4, :3] = FRAME(0)
    art[u+v <= 3, :3] = VIOLET(1)
    art[u+v <= 2, :3] = VIOLET(3)
    art[u+v <= 1, :3] = PEARL(4)
    return art


def build_seed():
    b._made[0] = 151500
    model = Model([Box("Rosette", (0, 16, 0), paint=surface())])
    model.pack()
    b.write_report(KEY, model, px.CIRCUITRY)
    face = next(p for p in model.placed if p.face == "front")
    save_png(model.texture[face.y:face.y+32, face.x:face.x+32], b.CIRCUITRY / "Common" / TEXTURE)
    save_png(b.render_icon(model, yaw=-28, pitch=22, margin=.05), b.CIRCUITRY / "Common" / ICON)
    item = {
        "TranslationProperties": {tag: f"circuitry.items.{KEY}.{tag.lower()}" for tag in ("Name", "Description")},
        "Categories": ["Infinite.Machines"], "Icon": ICON, "PlayerAnimationsId": "Block",
        "BlockType": {"DrawType": "Cube", "Textures": [{"All": TEXTURE, "Weight": 1}],
                      "Material": "Solid", "BlockSoundSetId": "Crystal", "BlockParticleSetId": "Crystal",
                      "ParticleColor": "#AE7BFF", "PhysicalMaterialId": "Stone", "Light": {"Color": "#314"},
                      "Gathering": {"Breaking": {"GatherType": "Benches"}},
                      "BlockEntity": {"Components": {"CircuitryPrismSeed": {}}}}
    }
    write_json(b.CIRCUITRY / "Server/Item/Items/Infinite" / f"{KEY}.json", item)
    inputs = [("Ingredient_Crystal_Purple", 2), ("Circuitry_Exotic_Matter", 1), ("Circuitry_Phase_Crystal", 1)]
    out = {"ItemId": KEY, "Quantity": 1}
    recipe = {"Input": [{"ItemId": key, "Quantity": n} for key, n in inputs],
              "PrimaryOutput": out, "Output": [out],
              "BenchRequirement": [{"Type": "Processing", "Id": "Circuitry_Assembler"}], "TimeSeconds": 3.2}
    write_json(b.CIRCUITRY / "Server/Item/Recipes/Infinite/Circuitry/Assembling/Circuitry_Assembling_Prism_Seed.json", recipe)


if __name__ == "__main__":
    build_seed()
