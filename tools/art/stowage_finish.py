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
WOODS = {name: px.Ramp(name, colours.split(), 3) for name, colours in {
    "Darkwood": "28131D 432339 613344 754257 9D5E70 BB8679",
    "Deadwood": "251C28 4B3B41 695650 92776B B6977F CDC2A7",
    "Drywood": "522E28 764630 A96843 C98553 E0AE73 F7D291",
    "Goldenwood": "64311A 995920 B97E25 D89B3C FACB6A FFE398",
    "Greenwood": "233023 36482B 557246 79975B 9EBD71 C8DB91",
    "Hardwood": "391824 5E2C2E 81402F A95939 D57944 EEAC6B",
    "Redwood": "3B1420 64232C 943331 B94B3B E0754E F2AB75",
    "Softwood": "66372D 8F5639 BC875C DAAD72 F0C488 FCE2B4",
    "Tropicalwood": "35172A 5A2835 893942 AC5350 CE7860 F0B283",
}.items()}
RAMPS.update(WOODS)
TIMBERS = (RAMPS["Lightwood"], RAMPS["Blackwood"], *WOODS.values())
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
        "Pull", "End cap", "Pillar", "Post", "Rim", "Surround"}


# 42 framed hosts share a single set of skins. The three regions follow the actual joinery.
PANEL_WOODS = ("Lightwood", "Blackwood", "Redwood")


def framed(name):
    return ("Drawer" in name or "_Limited_Barrel_" in name or name.startswith("Store_")
            or name in {"Wall_Link", "Armoury"})


def panel_zone(name):
    if name in {"Case", "Cabinet", "Lower lip"}:
        return 1
    if name in {"Front", "Enamel", "Panel", "Face", "Socket", "Surround"}:
        return 2
    return 3 if name == "Seat" or name in TRIM else 0


def region(node):
    """One extra UV mask channel selects the seven pieces of the cooper's inlay."""
    if node.name == "Hoop":
        return {2: 3, 16: 4, 30: 5}[node.pos[1]]
    return {"Stave": 1, "Staves": 1, "Head": 2, "End board": 2,
            "Clinch": 6, "Badge": 7}.get(node.name, 0)


class Atlas:
    """All states use the original shape. Share UVs across tiers, joins and profiles.

    Keep the same face painters throughout packing, including on the mask pass, so
    the deduplicated face positions (and the padding around them) cannot drift.
    """
    def __init__(self, folder=FOLDER):
        self.folder = folder
        self.shapes = {}

    def add(self, definitions, name, state, model):
        path = f"{self.folder}/{name}_{state}"
        self.shapes[path] = model.nodes
        keys = [f"{body}_{trim}" for body, trim in product(SWATCHES, repeat=2) if body != trim or body != "Natural"]
        keys.extend("Frame_" + wood for wood in WOODS)
        if name.endswith("_Barrel"):
            keys.extend(f"Inlay_{mask}" for mask in range(128))
        if framed(name):
            keys.extend("Panels_" + "".join(wood[0] for wood in parts) for parts in product(PANEL_WOODS, repeat=3))
        for key in keys:
            definitions[f"{state}_Finish_{key}"] = dict(CustomModel=path + ".blockymodel",
                CustomModelTexture=[dict(Texture=f"{self.folder}/{key}.png", Weight=1)])

    def write(self, common, previews, finish, base_ramps):
        @lru_cache(None)
        def surface(original, role, section):
            def paint(face, w, h):
                if colour == "mask":
                    return np.full((h, w, 4), (role == 1, role == 2, section/8, 1), dtype=float)
                if colour == "Natural" or not (role or section or panelling):
                    return original(face, w, h)
                return finish(RAMPS[colour], original.shade)(face, w, h)
            return paint

        nodes = []
        panel_nodes = {}
        panelling = False
        for path, shape in self.shapes.items():
            if framed(path.rsplit("/", 1)[1].removesuffix("_Default")):
                zones = {id(n): panel_zone(n.name) for n in shape}
                assert {1, 2, 3} <= set(zones.values()), path
                # Finish.panelInput quotes the pieces from their old body, trim or bare wood.
                # Check that no shape silently paints an extra component or changes that price.
                face = 2 if "Fluid_Drawer" in path else 0 if "Echo_Drawer" in path or "Wall_Link" in path or (
                    "Store_" in path and "Store_Controller" not in path) else 1
                old = (0, 1, face, 0 if "Fluid_Drawer" in path else 2)
                for node in shape:
                    role = 1 if node.name in BODY else 2 if node.name in TRIM else 0
                    assert old[zones[id(node)]] == role, (path, node.name)
                panel_nodes.update(zones)
            roles = set()
            barrel = "_Barrel_" in path and "_Limited_" not in path
            if barrel:
                assert {region(node) for node in shape} >= set(range(1, 8)), path
            for node in shape:
                role = 1 if node.name in BODY else 2 if node.name in TRIM else 0
                if "_Cistern_" in path and node.name in {"Pillar", "Sill"}:
                    role = 1  # Stained frame, bright metal bindings, readable gauge glass
                node.paint = surface(node.paint, role, region(node) if barrel else 0)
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
        for colour in (*SWATCHES, *WOODS):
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
            save_png(tex, common / f"{self.folder}/{body}_{trim}.png")
            if (body, trim) in (("Green", "Blackwood"), ("Blue", "Yellow"), ("Lightwood", "Violet")):
                for sample in ("Iron_Chest_JoinEast", "Copper_Barrel_CedarFlat", "Field_Limited_Barrel_3_Default"):
                    if sample not in samples:
                        continue
                    model = samples[sample]
                    model.texture = tex
                    render_preview(model, 320, -32, 20, background="#172030", supersample=2).save(
                        previews / f"{sample}_{body}_{trim}.png")
        for wood in WOODS:
            tex = np.where(mask[:, :, 0:1] + mask[:, :, 1:2], layers[wood], layers["Natural"])
            save_png(tex, common / f"{self.folder}/Frame_{wood}.png")
        if panel_nodes:
            # A shared UV must never receive two distinct materials. Keep the existing
            # coordinates for old finishes and prove each new skin uses the same map.
            zones = np.zeros(mask.shape[:2], dtype=np.uint8)
            occupied = {}
            for p in sheet.placed:
                if id(p.box) not in panel_nodes:
                    continue
                zone = panel_nodes[id(p.box)]
                assert occupied.setdefault((p.x, p.y), zone) == zone, p.box.name
                zones[p.y-p.above:p.y+p.h+1, p.x:p.x+p.w+1] = zone
            panels = {}
            panelling = True
            for colour in PANEL_WOODS:
                sheet.pack()
                assert coordinates == [(p.x, p.y, p.w, p.h) for p in sheet.placed]
                report = sheet.report(base_ramps + tuple(RAMPS.values()))
                if report["off_palette"] or report["widest_flat"] > px.FLAT_MAX or report["stretched"]:
                    raise ValueError(f"Invalid panel layer {colour} {report}")
                panels[colour] = sheet.texture
            for parts in product(PANEL_WOODS, repeat=3):
                tex = layers["Natural"].copy()
                for i, wood in enumerate(parts, 1):
                    tex[zones == i] = panels[wood][zones == i]
                name = "Panels_" + "".join(wood[0] for wood in parts)
                save_png(tex, common / f"{self.folder}/{name}.png")
                if name == "Panels_LRB":
                    for shape in ("Drawer_4", "Fluid_Drawer_4", "Store_Controller"):
                        sample = samples[shape + "_Default"]
                        sample.texture = tex
                        render_preview(sample, 320, -32, 20, background="#172030", supersample=2).save(
                            previews / f"{shape}_{name}.png")
        regions = np.rint(mask[:, :, 2:3] * 8).astype(int)
        bits = np.where(regions, (1 << regions) >> 1, 0)
        inlays = 128 if "Copper_Barrel_CedarFlat" in samples else 0
        for value in range(inlays):
            tex = np.where(bits, np.where(bits & value, layers["Blackwood"], layers["Lightwood"]), layers["Natural"])
            save_png(tex, common / f"{self.folder}/Inlay_{value}.png")
            if value in (42, 83):
                model = samples["Copper_Barrel_CedarFlat"]
                model.texture = tex
                render_preview(model, 320, -32, 26, background="#172030", supersample=2).save(
                    previews / f"Barrel_Inlay_{value}.png")
        print(f"  Stowage finishes on {len(samples)} shapes, {len(SWATCHES)**2-1+len(WOODS)+inlays+(27 if panel_nodes else 0)} shared colour sheets, "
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
        if name in ("Scope", "Woods", "Inlay", "Partner"):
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
    text("Title", 30, 12, 184, 50, 19, colour="ffdb89")
    button("Partner", 216, 19, 149)
    button("Woods", 373, 19, 149)
    button("Inlay", 530, 19, 149)
    button("Close", 690, 19, 72, "Close")
    panel(16, 72, 272, 346, "191b25")
    text("", 26, 82, 252, 32, 14, "FINISH SAMPLE", "ffdb89", True)
    write('    Group #ChestProof { LayoutMode: Full; Visible: false;')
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
    write('    }')
    write('    Group #PanelProof { LayoutMode: Full; Visible: false;')
    panel(49, 129, 204, 165, "101219")
    panel(52, 132, 198, 159, "e5bf88", "PanelCase")
    panel(53, 146, 18, 145, "976342", "PanelEdge")
    panel(71, 146, 179, 145, "211725")
    panel(74, 149, 173, 139, "4a475c", "PanelRail")
    for n in range(4):
        x, y = 81 + (n % 2) * 83, 156 + (n // 2) * 66
        panel(x, y, 76, 59, "b94b3b", f"PanelFace{n}")
        panel(x, y, 76, 4, "f2ab75", f"PanelLight{n}")
        panel(x+22, y+38, 32, 10, "432119")
        panel(x+24, y+37, 28, 7, "df9645")
    for i, label in enumerate(("Sides", "Front", "Dividers")):
        text("", 44, 301 + i*31, 80, 28, 15, label, "d69b62")
        text("Zone"+str(i), 130, 301 + i*31, 143, 28, 16)
    write('    }')
    write('    Group #BarrelProof { LayoutMode: Full; Visible: false;')
    panel(66, 139, 172, 226, "13111d")
    panel(73, 155, 158, 206, "e5bf88", "Piece0")
    panel(82, 130, 140, 28, "e5bf88", "Piece1")
    for x in range(85, 230, 22):
        panel(x, 159, 2, 200, "211725(0.42)")
    for index, y in enumerate((335, 246, 158)):
        panel(60, y, 184, 22, "13111d")
        panel(62, y+2, 180, 18, "e5bf88", "Piece"+str(index+2))
        for side, x in enumerate((62, 220)):
            panel(x, y+2, 22, 18, "e5bf88", f"Clinch{index}{side}")
            panel(x+8, y+8, 6, 6, "ffce50")
    panel(123, 220, 58, 69, "13111d")
    panel(126, 223, 52, 63, "e5bf88", "Piece6")
    panel(136, 237, 32, 32, "65300f")
    panel(139, 240, 26, 26, "ffce50")
    panel(149, 249, 6, 12, "65300f")
    text("", 29, 372, 246, 30, 14, "LIGHTWOOD   /   BLACKWOOD", "ffdb89", True)
    write('    }')
    for group in ("Design", "Estimate"):
        write(f'    Group #{group} {{ {rect(298,72,474,346)} Background: #211e29; Visible: false;')
        if group == "Design":
            write('    Group #Colours { LayoutMode: Full; Visible: false;')
            button("Body", 16, 14, 217)
            button("Trim", 241, 14, 217)
            for i, (name, title) in enumerate(zip(SWATCHES, ("Original", "Lightwood", "Blackwood", "Madder",
                                                             "Saffron", "Indigo", "Amber", "Fern", "Heather"))):
                colour = "b87333" if not i else "".join(f"{c:02x}" for c in np.rint(RAMPS[name](3)*255).astype(int))
                button(name, 16+i%3*150, 68+i//3*44, 142, title, swatch=colour)
            write('    }')
            write('    Group #Frames { LayoutMode: Full; Visible: false;')
            for i, wood in enumerate(TIMBERS):
                colour = "".join(f"{c:02x}" for c in np.rint(wood(3)*255).astype(int))
                button("Frame"+str(i), 16+i%3*150, 20+i//3*46, 142, wood.name, swatch=colour)
            button("Panels", 316, 158, 142, "Frame pieces", True)
            write('    }')
            write('    Group #PanelParts { LayoutMode: Full; Visible: false;')
            for i in range(3):
                button("Panel"+str(i), 16, 20 + i*46, 442)
            button("SingleWood", 16, 158, 442, "Back to one timber", True)
            write('    }')
            write('    Group #Regions { LayoutMode: Full; Visible: false;')
            for i in range(7):
                button("Region"+str(i), 16+i%2*225, 20+i//2*46, 217)
            button("Reverse", 241, 158, 217, "Reverse all")
            write('    }')
            write('    Group #Offers { LayoutMode: Full; Visible: false;')
            text("OfferName", 18, 12, 438, 38, 19, colour="ffdb89", centre=True)
            text("OfferCode", 18, 52, 438, 28, 14, centre=True)
            text("OfferHost", 18, 90, 438, 36, 15, colour="7cd9d7", centre=True)
            button("PrevOffer", 16, 149, 132, "Previous")
            button("NextHost", 158, 149, 158)
            button("NextOffer", 326, 149, 132, "Next")
            write('    }')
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
