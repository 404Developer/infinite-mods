"""Workshop music box and interchangeable cylinders for the game's music component."""
import build as b
from handling import raised_plate, fluted
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, RED, STEEL, TEAL

COMMON = b.KINETIC / "Common"
SERVER = b.KINETIC / "Server/Item"
BASE = "Blocks/Infinite/Kinetic/Handling"
PLAYER = "Kinetic_Music_Box"
CYLINDERS = (
    ("Sunrise", "Track_Z1AD_Sunrise_Of_Lutes", "Yellow", BRASS),
    ("Temple", "Track_Forgotten_Temple", "Red", RED),
    ("Jungle", "Track_Z4J_Deep_Jungles", "Cyan", TEAL),
)


def barrel(enamel):
    parts = sh.slab("Roll", sh.disc(8), -8, 8, b.metal(enamel))
    for suffix, side in (("A", -1), ("B", 1)):
        parts.extend(sh.slab("Rim" + suffix, sh.disc(10), side * 8 - 1, side * 8 + 1, b.metal(COPPER)))
        parts.extend(sh.slab("Tip" + suffix, sh.disc(6), side * 9 - 1, side * 9 + 1, b.metal(BRASS)))
    for i, note in enumerate((1, 3, 2, 1, 0, 3, 2)):
        parts.append(Box("Pin" + str(i), (-1.375 + note, 2 * i - 6, 4.25), size=(1, 1, 1), paint=b.metal(STEEL)))
        parts.append(Box("Stud" + str(i), (4.125, 2 * i - 6, 1.375 - note), size=(1, 1, 1), paint=b.metal(STEEL)))
    return parts


def music_box():
    parts = [
        *sh.slab("Feet", sh.rounded(28, 22), 0, 2, b.metal(GRAPHITE)),
        *raised_plate("Base", 30, 24, 2, 4, BRASS),
        *raised_plate("Body", 28, 22, 4, 13, COBALT),
        *raised_plate("Rim", 30, 24, 13, 15, BRASS),
        Box("Speaker", (0, 8.5, 11.25), size=(20, 7, 1), paint=fluted(COPPER)),
        Box("Slot", (0, 8.5, 12), size=(16, 1, 1), paint=b.metal(GRAPHITE)),
        Box("Soundboard", (0, 15.5, 7), size=(21, 1, 7), paint=b.metal(GRAPHITE)),
        sh.standing("Barrel", (0, 21, -3), "+X", barrel(TEAL)),
    ]
    for side, s in (("A", -1), ("B", 1)):
        parts.append(Box("Post" + side, (s * 11.5, 18, -3), size=(3, 8, 6), paint=b.metal(RED)))
        parts.append(sh.standing("Axle" + side, (s * 11.5, 21, -3), "+X",
                                 sh.slab("Dial" + side, sh.disc(7), -2, 2, b.metal(BRASS))))
    for i in range(9):
        parts.append(Box("Reed" + str(i), (2 * i - 8, 16.75, 5.5 - .25 * (i % 4)),
                         size=(1, 1, 7 + i % 4), paint=b.metal(BRASS if i % 2 else STEEL)))
    return Model(parts)


def item(key, model, ingredients):
    model.pack()
    b.write_report(key, model, px.KINETIC)
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(model, yaw=-30, pitch=24, margin=.06), COMMON / icon)
    return {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Logistics"],
        "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block" if key == PLAYER else "Item",
        **b.held_item(b.KINETIC, key, model, miniature=True, center_height=True),
        "Recipe": {
            "Input": [{"ItemId": part, "Quantity": n} for part, n in ingredients],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
    }


def build_music():
    old = b._made[0]
    try:
        b._made[0] = 134700
        box = music_box()
        data = item(PLAYER, box, [("Kinetic_Riveted_Casing", 1), ("Kinetic_Cogwheel", 2), ("Kinetic_Plate_Brass", 2)])
        path = f"{BASE}/Music_Box"
        b.write_small_json(COMMON / (path + ".blockymodel"), box.to_json())
        save_png(box.texture, COMMON / (path + ".png"))
        data["BlockType"] = {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
            "CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
            "HitboxType": PLAYER, "ParticleColor": "#123D8F", "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
            "BlockEntity": {"Components": {
                "ItemContainerBlock": {"Capacity": 1},
                "MusicPlayerBlock": {"InsertSound": "SFX_Kinetic_Shift", "RemoveSound": "SFX_Kinetic_Shift",
                                     "StartDelaySeconds": .25, "StopDelaySeconds": .15, "ReferenceDistance": 5,
                                     "MaxDistance": 21, "SpatialBlend": .7, "ReverbSend": .15, "Volume": 0, "Loop": True}}},
            "InteractionHint": "kinetic.interactionHints.music", "Interactions": {"Use": "Open_Container"},
        }
        write_json(SERVER / f"Block/Hitboxes/Infinite/{PLAYER}.json",
                   hitbox_json([((-15, 0, -12), (15, 16, 12)), ((-14, 16, -9), (14, 26, 3))]))
        write_json(SERVER / f"Items/Infinite/{PLAYER}.json", data)
        for name, song, crystal, paint in CYLINDERS:
            key = f"Kinetic_{name}_Cylinder"
            spool = Model([sh.standing("Reel", (0, 6, 0), "+X", barrel(paint))])
            data = item(key, spool, [("Kinetic_Shaft", 1), ("Kinetic_Plate_Copper", 1), ("Ingredient_Crystal_" + crystal, 1)])
            data.update(MaxStack=1, Scale=.85, Music={"MusicContainer": song, "AudioCategoryOverride": "AudioCat_AmbientMusic"})
            write_json(SERVER / f"Items/Infinite/{key}.json", data)
    finally:
        b._made[0] = old


if __name__ == "__main__":
    build_music()
