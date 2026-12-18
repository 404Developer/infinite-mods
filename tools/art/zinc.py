"""Compile native zinc deposits and the raw zinc item. Run python tools/art/zinc.py."""
import numpy as np
import build as b
import farm_provisions as provisions
from building_cuts import Cuts
from infinite_art import pixel as px
from infinite_art.model import Box, save_png, write_json, quat
from power_colours import material
from stonework import STONE

HOSTS = ("Stone", "Basalt", "Slate", "Shale", "Calcite", "Lime", "Sandstone", "Volcanic")


@b.painter
def geode(face, w, h, seed, host):
    x, y = px.grid(w, h)
    a = (x * 11 + y * 17 + x // 4 * 9 - y // 3 * 5) % 37
    boulders = ((x // 4 + y // 4 * 3) % 11)
    tone = 2 + ((a < 4) | (boulders == 0)).astype(int) - ((a > 30) | (boulders == 2)).astype(int)
    img = px.image(host, tone)
    for u, v, radius in ((7, 10, 4), (13, 7, 3), (16, 12, 2), (8, 16, 2),
                                        (13, 19, 3), (21, 21, 5), (25, 14, 3), (18, 27, 2), (26, 25, 2)):
        dx, dy = x - u, y - v
        distance = np.maximum(np.maximum(abs(dx), abs(dy)), (np.abs(dx) + np.abs(dy)) * .72)
        level = np.where(dy < 0, 3, 2) - (dx > radius / 2)
        level[(dy < 0) & (dx < 0)] = 4
        crystal = px.image(provisions.ZINC, level)
        img[distance <= radius + 1, :3] = host(0)
        img[distance <= radius] = crystal[distance <= radius]
        img[(dy == -1) & (dx == -1), :3] = px.IVORY(3)
    return img


def ore(catalogue, rock):
    _, code = STONE[rock]
    ramp = material(rock, code)
    key = "Kinetic_Zinc_Ore_" + rock
    mesh, block = catalogue.cube(key.removeprefix("Kinetic_"), geode(ramp), (ramp, provisions.ZINC, px.IVORY))
    chip = "Rock_" + rock + ("" if rock == "Calcite" else "_Cobble")
    drops = [{"Type": "Single", "Item": {"ItemId": item}} for item in ("Kinetic_Raw_Zinc", chip)]
    block.update(Material="Solid", Group=rock, BlockSoundSetId="Ore", BlockParticleSetId="Ore",
                 ParticleColor="#87b6c4", PhysicalMaterialId="Stone",
                 Gathering={"Breaking": {"GatherType": "OreCopper",
                            "DropList": {"Container": {"Type": "Multiple", "Containers": drops}}}})
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(mesh, yaw=-32, pitch=27), b.KINETIC / "Common" / icon)
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", {
        "TranslationProperties": {"Name": "kinetic.items." + key + ".name",
                                  "Description": "kinetic.items.Kinetic_Zinc_Ore.description"},
        "Categories": ["Blocks.Ores"], "Tags": {"Type": ["Ore"], "Family": ["Zinc"]},
        "MaxStack": 100, "Icon": icon, "PlayerAnimationsId": "Block", "BlockType": block,
    })


def raw():
    # Split facets on a dark matrix. The tips keep the blue and white of the exposed seam.
    zinc = provisions.ZINC
    parts = [Box("Matrix", (0, 2, 0), size=(13, 4, 10), paint=b.metal(px.GRAPHITE))]
    for n, (x, z, side, height, angle) in enumerate((
            (-3, -2, 5, 9, 18), (3, -2, 5, 12, -14), (0, 2, 4, 8, 31), (-5, 2, 3, 5, 12), (5, 3, 3, 4, -21))):
        parts.append(Box(f"Prism{n}", (x, 4 + height / 2, z), quat("y", angle),
                         size=(side, height, side), paint=b.metal(zinc, 1 + n % 2)))
        parts.append(Box(f"Facet{n}", (x, 5 + height, z), quat("y", angle),
                         size=(side - 1, 2, side - 1), paint=b.metal(zinc, 3)))
    provisions.save("Raw_Zinc", parts, -36, 26)


def build():
    seed = b._made[0]
    try:
        b._made[0] = 1120000
        catalogue = Cuts("Zinc")
        for rock in HOSTS:
            ore(catalogue, rock)
        # Keep the handheld crystal texture stable when the list of hosts changes.
        b._made[0] = 1120006
        raw()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
