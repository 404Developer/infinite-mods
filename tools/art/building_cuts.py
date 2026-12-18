"""Shared builders' bench cuts. Geometry, collision and recipes for masonry and sheet metal."""
import build as b
from infinite_art.model import Box, Model, hitbox_json, write_json, save_png

FOLDER = "Blocks/Infinite/Kinetic/Stonework/"
CUTS = {
    "": "Bricks",
    "_Half": "HalfSlab",
    "_Stairs": "Stairs",
    "_Wall": "Wall",
}
STAIRS = {
    "": ("NW", "NE"),
    "Corner_Left": ("NW",),
    "Corner_Right": ("NE",),
    "Inverted_Corner_Left": ("NW", "NE", "SW"),
    "Inverted_Corner_Right": ("NW", "NE", "SE"),
}
WALLS = {
    "Straight": ("default", "EW"),
    "Corner": ("Corner", "WS"),
    "T_Junction": ("T", "EWS"),
    "Cross_Junction": ("Cross", "EWSN"),
    "Pier": ("Post", ""),
    "End": ("End", "E"),
}


def cuboid(name, lo, hi, paint):
    return Box(name, tuple((l + h) * .5 for l, h in zip(lo, hi)),
               size=tuple(h - l for l, h in zip(lo, hi)), paint=paint)


def stairs(state, paint):
    # The rotated stair collision has its upper step to the north and its foot to the south.
    parts = [cuboid("Tread", (-16, 0, -16), (16, 16, 16), paint)]
    for quadrant in STAIRS[state]:
        x = -16 if "W" in quadrant else 0
        z = -16 if "N" in quadrant else 0
        parts.append(cuboid(quadrant, (x, 16, z), (x + 16, 32, z + 16), paint))
    return Model(parts)


def wall(arms, paint):
    parts, bounds = [], []

    def section(label, lo, hi):
        parts.append(cuboid(label, lo, hi, paint))
        bounds.append((lo, hi))

    section("Core", (-7, 0, -7), (7, 28, 7))
    section("Coping", (-8, 28, -8), (8, 32, 8))
    for side in arms:
        a, d = (7, 16) if side in "ES" else (-16, -7)
        for y, top, r, tag in [(0, 20, 5, "Run"), (20, 24, 6, "Cap")]:
            if side in "EW":
                section(side + tag, (a, y, -r), (d, top, r))
            else:
                section(side + tag, (-r, y, a), (r, top, d))
    return Model(parts), bounds

class Cuts:
    """A family of cuts uses the same UV layout in every material."""

    def __init__(self, group):
        self.group = group
        self.models = {}
        self.names = {}

    def mesh(self, ref, model, name, ramps):
        model.pack()
        b.write_report(name, model, ramps)
        layout = model.to_json()
        shared = FOLDER + self.group + "_" + ref + ".blockymodel"
        if ref not in self.models:
            self.models[ref] = layout
            b.write_small_json(b.KINETIC / "Common" / shared, layout)
        else:
            assert self.models[ref] == layout, name + " changed a shared UV layout"
        texture = FOLDER + name + ".png"
        save_png(model.texture, b.KINETIC / "Common" / texture)
        return {"CustomModel": shared, "CustomModelTexture": [{"Texture": texture, "Weight": 1}]}

    def stair(self, name, paint, ramps):
        main = stairs("", paint)
        data = self.mesh("Stair", main, name, ramps)
        rules = {"Type": "Stair", "Straight": {"State": "default"}}
        variants = {}
        for state in STAIRS:
            if not state:
                continue
            item = self.mesh("Stair_" + state, stairs(state, paint), name + "_" + state, ramps)
            support = {"Down": [{}]}
            if state.startswith("Inverted"):
                support.update(North=[{}])
                support["West" if state.endswith("Left") else "East"] = [{}]
            item.update(HitboxType="Stairs_" + state, Supporting=support)
            variants[state] = item
            rules[state] = {"State": state}
        data.update(HitboxType="Stairs", VariantRotation="UpDownNESW", Supporting={"Down": [{}], "North": [{}]},
                    PlacementSettings={"RotationMode": "StairFacingPlayer"},
                    ConnectedBlockRuleSet=rules, State={"Definitions": variants})
        return main, data

    def partition(self, name, paint, ramps):
        main = data = None
        variants, shapes = {}, {}
        for pattern, (state, arms) in WALLS.items():
            model, bounds = wall(arms, paint)
            ref = "Wall_" + pattern
            hit = "Kinetic_" + self.group + "_" + ref
            if ref not in self.models:
                write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{hit}.json", hitbox_json(bounds))
            item = self.mesh(ref, model, name if arms == "EW" else name + "_" + state, ramps)
            item["HitboxType"] = hit
            shapes[pattern] = {"State": state}
            if state == "default":
                data, main = item, model
            else:
                variants[state] = item
        data.update(VariantRotation="Wall", State={"Definitions": variants}, ConnectedBlockRuleSet={
            "Type": "Patterned", "RuleSetId": "Kinetic_Stone_Walls", "TemplatedShapes": shapes})
        return main, data

    def slab(self, name, paint, ramps, tile):
        model = Model([cuboid("Slab", (-16, 0, -16), (16, 16, 16), paint)])
        data = self.mesh("Half", model, name, ramps)
        drop = {"ItemId": "Kinetic_" + name, "QuantityMin": 2, "QuantityMax": 2}
        pair = {"DrawType": "Cube", "Opacity": "Solid", "HitboxType": "Full", "Textures": tile,
                "Supporting": {"BlockSides": [{}]}, "Gathering": {"Breaking": {"GatherType": "Rocks",
                "DropList": {"Container": {"Type": "Single", "Item": drop}}}}}
        data.update(HitboxType="Block_Half", VariantRotation="DoublePipe", Supporting={"Down": [{}]},
                    State={"Definitions": {"Block": pair}})
        return model, data

    def cube(self, name, paint, ramps):
        model = Model([cuboid("Stock", (-16, 0, -16), (16, 32, 16), paint)])
        model.pack()
        b.write_report(name, model, ramps)
        texture = "BlockTextures/Infinite/Kinetic/" + name + ".png"
        front = next(f for f in model.placed if f.face == "front")
        y, x = front.y, front.x
        save_png(model.texture[y:y + 32, x:x + 32], b.KINETIC / "Common" / texture)
        return model, {"DrawType": "Cube", "Textures": [{"All": texture, "Weight": 1}]}

    def write(self, name, title, about, category, resource, count, body, attrs, tag, colour, *, metal=False):
        key = "Kinetic_" + name
        block = {"Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "Group": tag,
                 "BlockSoundSetId": "Metal" if metal else "Stone", "BlockParticleSetId": "Metal" if metal else "Stone",
                 "ParticleColor": "#" + colour, "Gathering": {"Breaking": {"GatherType": "Rocks"}}, **attrs}
        if block["DrawType"] == "Cube":
            del block["Opacity"]
        icon = f"Icons/ItemsGenerated/{key}.png"
        save_png(b.render_icon(body, pitch=27, yaw=-32), b.KINETIC / "Common" / icon)
        item = {
            "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
            "Icon": icon, "MaxStack": 100, "Categories": ["Infinite.Building"], "PlayerAnimationsId": "Block",
            "BlockType": block, "Tags": {"Type": ["Metal" if metal else "Rock"], "Family": [tag]},
            "Recipe": {"Input": [resource], "OutputQuantity": count, "TimeSeconds": 0,
                       "BenchRequirement": [{"Id": "Builders", "Type": "StructuralCrafting", "Categories": [category]}]},
        }
        if resource is None:
            del item["Recipe"]
        elif metal:
            item["Recipe"]["BenchRequirement"] = [
                {"Id": "Workbench", "Type": "Crafting", "Categories": ["Workbench_Tinkering"]}]
        if name.endswith("_Wall"):
            item["Tags"]["Infinite"] = ["Masonry"]
        if name.endswith("_Half"):
            match = {"Block": {"Id": key, "State": "default"}, "Face": "Up", "StaticFace": False}
            item["Interactions"] = {"Secondary": {"Interactions": [{"Parent": "Half_Block", "Matchers": [match]}],
                                                   "Cooldown": {"Id": "BlockInteraction", "Cooldown": .3, "ClickBypass": True}}}
        write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", item)
        self.names[key] = (title, about)

    def language(self):
        lang = b.KINETIC / "Server/Languages/en-US/kinetic.lang"
        before = lang.read_text(encoding="utf-8").splitlines()
        prefix = "items.Kinetic_" + self.group + "_"
        insert = next((i for i, line in enumerate(before) if line.startswith(prefix)), len(before))
        before = [line for line in before if not line.startswith(prefix)]
        extra = [f"items.{key}.{field} = {value}" for key, text in self.names.items()
                 for field, value in zip(("name", "description"), text)]
        lang.write_text("\n".join(before[:insert] + extra + before[insert:]) + "\n", encoding="utf-8", newline="\n")
