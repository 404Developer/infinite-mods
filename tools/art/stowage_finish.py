"""A joiner's trestle, colour samples and two independently finished surfaces."""
from functools import lru_cache
from itertools import product

import numpy as np
from infinite_art import pixel as px
from infinite_art.model import Model, save_png, write_json
from infinite_art.render import render_preview

RAMPS = {name: px.Ramp(name, colours.split(), 3) for name, colours in {
    "Lightwood": "644032 976342 BF8E5E E5BF88 F8DDA8 FFF2CF",
    "Blackwood": "171727 292337 353349 4A475C 69647F 928399",
    "Red": "401727 672537 9D303C BC4042 EC6957 FF9880",
    "Yellow": "672119 984720 C87920 E6A332 FFC854 FFE983",
    "Blue": "191D46 2A3468 325091 436FB7 6498E1 96D7FF",
    "Orange": "62202A 9A3626 BB512B E96D30 FF9448 FFC46A",
    "Green": "122934 204739 2F6448 42845B 78B665 B5DE79",
    "Violet": "281B3D 44295E 673E82 8D589E BE7AC5 E3A1DF",
}.items()}
SWATCHES = ("Natural", *RAMPS)
FOLDER = "Blocks/Infinite/Stowage/Finishes"


def bench(part, oak, plum, brass, iron, linen):
    parts = [part("Worktop", 0, 22, 0, 32, 4, 30, oak),
             part("Rail", 0, 18, 10, 26, 4, 3, plum),
             part("Shelf", 0, 6, 0, 22, 2, 20, oak, -1),
             part("Rack", 0, 25, -9, 28, 2, 10, plum),
             part("Scrap", 4, 24.5, 5, 14, 1, 11, linen),
             part("Test stroke", 5, 25.5, 5, 9, 1, 3, RAMPS["Green"]),
             part("Shaft", -8, 24.5, 4, 2, 1, 11, plum),
             part("Ferrule", -8, 25, 10.5, 5, 2, 2, brass),
             part("Hairs", -8, 25, 13, 5, 2, 3, linen)]
    for side in (-1, 1):
        parts.extend([part("Foot", side*12, 1.5, 0, 6, 3, 28, iron),
                      part("Crosspiece", side*12, 18, 0, 4, 4, 17, oak, -1),
                      part("Bolt", side*11, 18, 12, 2, 2, 1, brass, 1)])
        for back in (-1, 1):
            parts.append(part("Trestle", side*12, 11.5, back*11, 5, 17, 4, oak))
    for x, colour in zip((-9, 0, 9), ("Red", "Yellow", "Blue")):
        parts.extend([part("Pot", x, 28, -9, 6, 4, 6, RAMPS[colour]),
                      part("Rim", x, 30.5, -9, 7, 1, 7, brass),
                      part("Pigment", x, 31.5, -9, 5, 1, 5, RAMPS[colour], 1)])
    return parts


def brush(part, plum, brass, linen):
    parts = [part("Handle", 0, 8, 0, 4, 15, 4, plum),
             part("Tip", 0, 1, 0, 5, 2, 5, brass),
             part("Shoulder", 0, 17, 0, 9, 3, 4, plum),
             part("Ferrule", 0, 20.5, 0, 13, 4, 6, brass),
             part("Stud", 0, 20.5, 3.5, 3, 2, 1, plum)]
    for i in range(-3, 3):
        h = (5, 6, 6, 7, 6, 5)[i+3]
        parts.extend([part("Fibre", 2*i+1, 22.5+h/2, 0, 2, h, 5, linen, -(i%2)),
                      part("Stain", 2*i+1, 23.5+h, 0, 2, 2, 5, RAMPS["Green"], i%2)])
    return parts


BODY = {"Oak board", "Cap", "Joining boards", "Paired lid", "Stave", "Staves", "Head", "End board",
        "Cabinet", "Enamel", "Case", "Lower lip", "Front"}
TRIM = {"Binding", "Turn", "Band", "Loop", "Joining strap", "Hoop", "Strap", "Bail", "Rail", "Stile",
        "Pull", "End cap", "Pillar", "Post", "Rim"}


class Atlas:
    """All states use the original shape. Share UVs across tiers, joins and profiles.

    Keep the same face painters throughout packing, including on the mask pass, so
    the deduplicated face positions (and the padding around them) cannot drift.
    """
    def __init__(self):
        self.shapes = {}

    def add(self, definitions, name, state, model):
        path = f"{FOLDER}/{name}_{state}"
        self.shapes[path] = model.nodes
        for body, trim in product(SWATCHES, repeat=2):
            if body == trim == "Natural":
                continue
            key = f"{body}_{trim}"
            definitions[f"{state}_Finish_{key}"] = dict(CustomModel=path + ".blockymodel",
                CustomModelTexture=[dict(Texture=f"{FOLDER}/{key}.png", Weight=1)])

    def write(self, common, previews, finish, base_ramps):
        @lru_cache(None)
        def surface(original, role):
            def paint(face, w, h):
                if colour == "mask":
                    return np.full((h, w, 4), (role == 1, role == 2, 0, 1), dtype=float)
                if colour == "Natural" or not role:
                    return original(face, w, h)
                return finish(RAMPS[colour], original.shade)(face, w, h)
            return paint

        nodes = []
        for path, shape in self.shapes.items():
            roles = set()
            for node in shape:
                role = 1 if node.name in BODY else 2 if node.name in TRIM else 0
                node.paint = surface(node.paint, role)
                roles.add(role)
                nodes.append(node)
            assert {1, 2} <= roles, path
        sheet = Model(nodes, flat_limit=None)
        colour = "mask"
        sheet.pack()
        mask = sheet.texture.copy()
        coordinates = [(p.x, p.y, p.w, p.h) for p in sheet.placed]
        sheet.flat_limit = px.FLAT_MAX
        layers = {}
        for colour in SWATCHES:
            sheet.pack()
            # A whole face comes from one layer. Test each source face once for each
            # colour. The original model checks already cover the unchanged geometry.
            assert coordinates == [(p.x, p.y, p.w, p.h) for p in sheet.placed]
            report = sheet.report(base_ramps + tuple(RAMPS.values()))
            if report["off_palette"] or report["widest_flat"] > px.FLAT_MAX or report["stretched"]:
                raise ValueError(f"Invalid finish layer {colour} {report}")
            layers[colour] = sheet.texture
        samples = {}
        for path, shape in self.shapes.items():
            model = Model(shape)
            ids = {id(node) for node in shape}
            model.placed = [p for p in sheet.placed if id(p.box) in ids]
            model.texture = layers["Natural"]
            write_json(common / (path + ".blockymodel"), model.to_json())
            samples[path.split("/")[-1]] = model
        for body, trim in product(SWATCHES, repeat=2):
            if body == trim == "Natural":
                continue
            tex = np.where(mask[:, :, 0:1], layers[body],
                           np.where(mask[:, :, 1:2], layers[trim], layers["Natural"]))
            assert not px.off_palette(tex, base_ramps + tuple(RAMPS.values()))
            save_png(tex, common / f"{FOLDER}/{body}_{trim}.png")
            if (body, trim) in (("Green", "Blackwood"), ("Blue", "Yellow"), ("Lightwood", "Violet")):
                for sample in ("Iron_Chest_JoinEast", "Copper_Barrel_CedarFlat", "Field_Limited_Barrel_3_Default"):
                    model = samples[sample]
                    model.texture = tex
                    render_preview(model, 320, -32, 20, background="#172030", supersample=2).save(
                        previews / f"{sample}_{body}_{trim}.png")
        print(f"  Stowage finishes on {len(samples)} shapes, {len(layers)**2 - 1} shared colour sheets, "
              f"{mask.shape[1]}x{mask.shape[0]} pixels each")


def layout(folder):
    """One page for the bench and brush. The sample is live, without a texture per combination."""
    lines = ['$C = "../../Common.ui";', '', '$C.@PageOverlay {', '  LayoutMode: Middle;',
             '  Group {', '    LayoutMode: Full;', '    Anchor: (Width: 788, Height: 490);']
    write = lines.append

    def rect(x, y, w, h):
        return f"Anchor: (Left: {x}, Top: {y}, Width: {w}, Height: {h});"

    def panel(x, y, w, h, colour, name=""):
        label = " #" + name if name else ""
        write(f'    Group{label} {{ {rect(x,y,w,h)} Background: #{colour}; }}')

    def text(name, x, y, w, h=26, size=15, value="", colour="f2e9d6", centre=False):
        label = " #" + name if name else ""
        align = "HorizontalAlignment: Center, " if centre else ""
        write(f'    Label{label} {{ {rect(x,y,w,h)} Text: "{value}";')
        write(f'      Style: (FontSize: {size}, RenderBold: true, TextColor: #{colour}, {align}VerticalAlignment: Center); }}')

    def button(name, x, y, w, title="", accent=False, swatch=None):
        normal, hover = ("236268", "2b8187") if accent else ("593858", "835175")
        write(f'    Button #{name} {{ {rect(x,y,w,36)}')
        if name == "Scope":
            write('      Visible: false;')
        write(f'      Style: (Default: (Background: #{normal}), Hovered: (Background: #{hover}),')
        write('              Pressed: (Background: #372139), Sounds: $C.@ButtonSounds);')
        offset = 0
        if swatch:
            panel(7, 7, 22, 22, "211b25")
            panel(9, 9, 18, 18, swatch)
            offset = 28
        text("" if title else name+"Text", offset, 0, w-offset, 36, 14, title, centre=True)
        write('    }')

    panel(0, 0, 788, 490, "191720")
    panel(3, 3, 782, 484, "b77d3f")
    panel(6, 6, 776, 478, "2d2933")
    panel(12, 12, 764, 50, "43283e")
    panel(12, 12, 6, 50, "e4ae52")
    text("Title", 30, 12, 356, 50, 21, colour="ffdb89")
    button("Close", 690, 19, 72, "Close")
    panel(16, 72, 272, 346, "191b25")
    text("", 26, 82, 252, 32, 14, "FINISH SAMPLE", "ffdb89", True)
    panel(45, 270, 214, 12, "101219")
    panel(55, 130, 194, 146, "12111b")
    panel(59, 134, 186, 134, "b87333", "BodyBase")
    panel(59, 134, 186, 6, "f8c568", "BodyLight")
    panel(59, 255, 186, 13, "73391f", "BodyShade")
    for y in (205, 230):
        panel(59, y, 186, 2, "211725(0.33)")
    for x, suffix in ((81, ""), (197, "R")):
        panel(x-3, 130, 32, 142, "211725")
        panel(x, 130, 26, 140, "b87333", "TrimBase" + suffix)
        panel(x, 130, 26, 8, "f8c568", "TrimLight" + suffix)
        panel(x, 258, 26, 12, "73391f", "TrimShade" + suffix)
        for y in (147, 243):
            panel(x+10, y, 6, 6, "ffce50")
    panel(55, 176, 194, 5, "231623")
    panel(131, 161, 42, 44, "30171a")
    panel(135, 165, 34, 36, "d4af37")
    panel(135, 165, 34, 5, "fff199")
    panel(147, 178, 10, 9, "65300f")
    panel(150, 185, 4, 10, "65300f")
    for name, y in (("Body", 315), ("Trim", 357)):
        text("", 44, y, 70, 30, 15, name, "d69b62")
        text(name+"Name", 127, y, 141, 30, 17)
    for group in ("Design", "Estimate"):
        write(f'    Group #{group} {{ {rect(298,72,474,346)} Background: #211e29; Visible: false;')
        if group == "Design":
            button("Body", 16, 14, 217)
            button("Trim", 241, 14, 217)
            for i, (name, title) in enumerate(zip(SWATCHES, ("Original", "Lightwood", "Blackwood", "Madder",
                                                             "Saffron", "Indigo", "Amber", "Fern", "Heather"))):
                colour = "b87333" if not i else "".join(f"{c:02x}" for c in np.rint(RAMPS[name](3)*255).astype(int))
                button(name, 16+i%3*150, 68+i//3*44, 142, title, swatch=colour)
            panel(16, 208, 442, 70, "171a22")
            text("Recipe", 20, 214, 434, 28, 15, colour="ffdb89", centre=True)
            text("Instruction", 20, 242, 434, 28, 14, centre=True)
            button("Wash", 16, 294, 122, "Wash both")
            button("Mix", 146, 294, 122)
            button("Save", 276, 294, 182, "Save to brush", True)
        else:
            text("Target", 18, 14, 241, 36, 19, colour="ffdb89")
            button("Scope", 270, 14, 188)
            text("Summary", 18, 56, 440, 32)
            panel(16, 99, 442, 175, "171a22")
            text("", 30, 107, 213, 28, 14, "MATERIAL", "ffdb89")
            text("", 265, 107, 185, 28, 14, "COST    /    HELD", "ffdb89", True)
            for i in range(4):
                text(f"Cost{i}", 30, 139+i*32, 226, 28, 15)
                text(f"Count{i}", 265, 139+i*32, 185, 28, 15, centre=True)
            button("Refresh", 16, 294, 154, "Refresh")
            button("Apply", 178, 294, 280, "Apply finish", True)
        write('    }')
    panel(16, 428, 756, 46, "171a22")
    text("Notice", 20, 428, 748, 46, 15, colour="ffdc9f", centre=True)
    lines.extend(['  }', '}'])
    (folder / "Stowage_Finishing.ui").write_text("\n".join(lines)+"\n", encoding="utf-8", newline="\n")
