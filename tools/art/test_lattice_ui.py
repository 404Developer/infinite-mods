"""Check the Lattice pages, shared styles, art and English text as shipped."""
from pathlib import Path
import os
import re
import unittest
import zipfile
from PIL import Image

import lattice_ui as theme

UI = theme.SOURCE
RES = UI.parents[2]
JAVA = RES.parent / "java/com/hytaleinfinite/lattice"
GAME = Path(os.environ["APPDATA"]) / "Hytale/install/release/package/game/latest"
TOKEN = re.compile(r'//[^\n]*|"(?:[^"\\]|\\.)*"|\$\w+\.@\w+|[%$@#]?[\w.]+|-\d+|[^\s]')
ELEMENTS = {"Label", "Group", "Button", "TextField", "ItemGrid", "PrefabPreviewComponent", "$C.@PageOverlay"}


def page_tokens(body):
    return [word for word in TOKEN.findall(body) if not word.startswith("//")]


class Page:
    """Read the subset of Hytale UI used by these pages and resolve local templates."""

    def __init__(self, body):
        self.words = iter(page_tokens(body))
        self.word = next(self.words)
        self.types = {}
        self.styles = {}
        self.ids = {}
        self.includes = {}
        while self.word:
            if self.word.startswith("$") and "." not in self.word:
                namespace = self.take()
                self.take("=")
                self.includes[namespace] = self.take().strip('"')
                self.take(";")
            elif self.word.startswith("@"):
                name = self.take()
                self.take("=")
                kind, style = self.element()
                self.take(";")
                self.types[name] = kind
                self.styles[name] = style
            else:
                self.element()

    def take(self, expected=None):
        word = self.word
        if not word or (expected is not None and word != expected):
            raise ValueError(f"Expected {expected!r} at {word!r}")
        self.word = next(self.words, None)
        return word

    def value(self, scope):
        if self.word == "(":
            self.take("(")
            fields = {}
            while self.word != ")":
                key = self.take()
                self.take(":")
                fields[key] = self.value(scope)
                if self.word != ")":
                    self.take(",")
            self.take(")")
            return fields
        word = self.take()
        if word.startswith("@"):
            return scope[word]
        if word.startswith("#"):
            if not re.fullmatch("#[0-9a-fA-F]{6}", word):
                raise ValueError(f"Bad color {word}")
            if self.word == "(":
                self.take("(")
                opacity = self.take()
                if not 0 <= float(opacity) <= 1:
                    raise ValueError(f"Bad opacity {opacity}")
                self.take(")")
                return f"{word}({opacity})"
        return word

    def element(self):
        kind = self.take()
        base = self.types.get(kind, kind)
        if base not in ELEMENTS:
            raise ValueError(f"Missing element type {kind}")
        if self.word.startswith("#"):
            name = self.take()
            if name in self.ids:
                raise ValueError(f"Duplicate element ID {name}")
            self.ids[name] = base
        self.take("{")
        scope, fields = {}, {}
        # The client reads parameters only at the start of an element. Later
        # @ names introduce children, so a following '=' is a parse error.
        parameters = True
        while self.word != "}":
            if self.word in ELEMENTS or self.word in self.types:
                parameters = False
                self.element()
            elif self.word.startswith("@"):
                if not parameters:
                    raise ValueError(f"Late parameter {self.word} in {kind}")
                name = self.take()
                self.take("=")
                scope[name] = self.value(scope)
                self.take(";")
            else:
                parameters = False
                key = self.take()
                self.take(":")
                fields[key] = self.value(scope)
                self.take(";")
        self.take("}")
        return base, fields


class Screens(unittest.TestCase):
    paths = [UI / (name + suffix) for name in theme.LAYOUTS for suffix in (".ui", "_Light.ui")]

    def test_missing_layouts(self):
        java = "\n".join(file.read_text(encoding="utf8") for file in JAVA.glob("*.java"))
        refs = set(re.findall(r'"((?:Pages|Hud)/Infinite/Lattice_\w+)\.ui"', java))
        self.assertTrue(refs)
        self.assertEqual(refs, set(theme.LAYOUTS))
        self.assertEqual(set(self.paths), set(UI.rglob("Lattice_*.ui")))

    def test_all_layouts_parse(self):
        with zipfile.ZipFile(GAME / "Assets.zip") as assets:
            common = assets.read("Common/UI/Custom/Common.ui").decode("utf8")
        for path in self.paths:
            with self.subTest(path=path.name):
                text = path.read_text(encoding="utf8")
                page = Page(text)
                self.assertTrue(page.ids)
                for symbol in set(re.findall(r'\$C\.(@\w+)', text)):
                    self.assertEqual((path.parent / page.includes["$C"]).resolve(), UI / "Common.ui")
                    self.assertRegex(common, re.escape(symbol) + r"\s*=")
                if "_Light" not in path.stem:
                    light = path.with_stem(path.stem + "_Light").read_text(encoding="utf8")
                    self.assertNotEqual(light, text)
                    self.assertEqual(theme.light_page(text), light)
                    self.assertEqual(Page(light).ids, page.ids)

    def test_parameters_must_precede_properties_and_children(self):
        Page("@Grid = ItemGrid { @Drag = false; SlotsPerRow: 1; AreItemsDraggable: @Drag; };")
        for body in ("SlotsPerRow: 1;", "Label {}"):
            with self.subTest(body=body), self.assertRaisesRegex(ValueError, "Late parameter @Drag"):
                Page("@Grid = ItemGrid { " + body + " @Drag = false; AreItemsDraggable: @Drag; };")

    def test_broken_styles_are_rejected(self):
        for fragment in ("Group { Visible: true }", "Label { Text: @Unknown; }", "Group { @Absent {} }",
                         "Label { Style: (TextColor: #abcdef(1.1)); }", "Label #A {} Group #A {}"):
            with self.subTest(source=fragment), self.assertRaises((ValueError, KeyError)):
                Page(fragment)

    def test_translation_keys(self):
        raw = (RES / "Server/Languages/en-US/lattice.lang").read_text(encoding="utf8")
        entries = dict(re.findall(r"^([\w.]+)\s*=\s*(.+)$", raw, re.M))
        wanted = {"hint.condenser", "interactionHints.console", "interactionHints.research"}
        wanted |= {f"guide.{n}.{field}" for n in range(1, 126) for field in ("title", "items", "body", "details")}
        wanted |= {f"progress.group.{n}" for n in range(1, 6)}
        milestones = (JAVA / "Milestone.java").read_text(encoding="utf8")
        keys = re.findall(r'\b([A-Z_]+)\(\d,"', milestones)
        self.assertEqual(len(keys), 26)
        wanted |= {"progress." + key.lower() for key in keys}
        for path in self.paths:
            wanted.update(re.findall(r'%lattice\.([\w.]+)', path.read_text(encoding="utf8")))
        for file in JAVA.glob("*.java"):
            wanted.update(re.findall(r'(?:translation|translate)\("lattice\.([\w.]+)"[),]', file.read_text(encoding="utf8")))
        items = list((RES / "Server/Item/Items").rglob("Lattice_*.json"))
        self.assertTrue(items)
        wanted |= {f"items.{file.stem}.{prop}" for file in items for prop in ("name", "description")}
        self.assertFalse(sorted(key for key in wanted if not entries.get(key, "").strip()))
        self.assertEqual(set(re.findall(r"\{(\w+)\}", entries["hint.condenser"])), {"items", "volume"})

    def test_workbench_slots_and_text(self):
        page = Page((UI / "Pages/Infinite/Lattice_Console.ui").read_text(encoding="utf8"))
        expected = {"Targets", "OnHand", "Index", "Samples", "Example", "Storage", "Hotbar", "CraftGrid",
                    "CraftResult", "Focus", "Output", "Card", "ToolSlots", "ProductIcon"}
        expected |= {f"{prefix}{i}" for prefix in ("RecipeIcon", "Material") for i in range(6)}
        for prefix, count in (("Provider", 24), ("Fit", 12), ("Bay", 10), ("PortCard", 3), ("Card", 5)):
            expected |= {prefix + str(n) for n in range(int(prefix == "Card"), count)}
        self.assertEqual({name[1:] for name, kind in page.ids.items() if kind == "ItemGrid"}, expected)
        self.assertEqual(page.ids["#Title"], "Label")
        self.assertEqual(page.ids["#State"], "Label")
        self.assertEqual(page.styles["@Caption"]["Style"]["TextColor"], "#eff9ff")

    def test_wireless_outage_controls(self):
        for suffix in ("", "_Light"):
            body = (UI / f"Pages/Infinite/Lattice_Console{suffix}.ui").read_text(encoding="utf8")
            page = Page(body)
            self.assertEqual(page.ids["#RadioReason"], "Label")
            self.assertEqual(page.ids["#LeaveRadio"], "Button")
            panel, online = body.split("Group #Disconnected {", 1)[1].split("Group #Dock {", 1)
            self.assertTrue(panel.strip().startswith("Visible: false;"))
            self.assertTrue(online.strip().startswith("Visible: false;"))
            self.assertNotIn("ItemGrid", panel)
            self.assertNotIn("TextField", panel)
            self.assertIn("#RadioReason", panel)
            self.assertIn("#LeaveRadio", panel)
            self.assertIn("Button #Close", online)
            self.assertIn("#Storage", online)
            self.assertIn("#Hotbar", online)

    def test_button_centres(self):
        symbols = {f"#Tab{i}Icon" for i in range(12)}
        symbols |= {f"#{name}Icon" for name in ("Source", "Option", "Port", "Partition", "Traffic",
                                              "Tool", "Pin", "Cable", "Move", "Mounted")}
        for suffix in ("", "_Light"):
            source = (UI / f"Pages/Infinite/Lattice_Console{suffix}.ui").read_text(encoding="utf8")
            page = Page(source)
            self.assertEqual(set(re.findall(r"@Symbol (#\w+)", source)), symbols)
            self.assertTrue(all(page.ids[key] == "Group" for key in symbols))
            self.assertEqual(page.styles["@Symbol"]["HitTestVisible"], "false")
            self.assertEqual(page.styles["@Symbol"]["Anchor"], dict(Left="5", Top="5", Width="32", Height="32"))
            self.assertEqual(page.styles["@RecipeButton"]["Anchor"], dict(Left="0", Top="0", Width="464", Height="34"))
            for i in range(6):
                # Last sibling owns the icon area as well as the two labels.
                self.assertRegex(source, rf"@RecipeRow #RecipeRow{i} \{{\s*@Y = {i*36};\s*Visible: false;"
                                         rf"\s*@RecipeIcon #RecipeIcon{i} \{{\}}\s*@RecipeButton #Pick{i} \{{")
        layout = (JAVA / "ConsoleLayout.java").read_text(encoding="utf8")
        self.assertIn('v.background("#"+id+"Icon"', layout)
        self.assertNotIn('v.slots("#"+id+"Icon"', layout)
        console = (JAVA / "Console.java").read_text(encoding="utf8")
        tabs = console.split("private static String tabIcon", 1)[1].split("private void showTabs", 1)[0]
        required = set(re.findall(r'-> "(\w+)"', tabs)) | {"Import_Bus", "Assembler", "Level_Emitter"}
        for args in re.findall(r'icon\(v,(.*?)\);', layout, re.S):
            required.update(k for k in re.findall(r'"(\w+)"', args) if (RES / f"Common/Icons/ItemsGenerated/Lattice_{k}.png").exists())
        gradle = (RES.parents[2] / "build.gradle.kts").read_text(encoding="utf8")
        packaged = set(re.findall(r'"(\w+)"', gradle.split("val buttonArt = listOf(", 1)[1].split(")", 1)[0]))
        self.assertEqual(required, packaged)
        for item in packaged:
            self.assertTrue((RES / f"Common/Icons/ItemsGenerated/Lattice_{item}.png").is_file(), item)

    def test_drop_sections_and_inventory_order(self):
        console = (JAVA / "Console.java").read_text(encoding="utf8")
        ordered = re.findall(r'"(\w+)"', console.split("SECTIONS=List.of(", 1)[1].split(");", 1)[0])
        self.assertEqual(len(set(ordered)), len(ordered))
        self.assertEqual(ordered[:6], ["Storage", "Hotbar", "Index", "CraftGrid", "CraftResult", "ProductIcon"])
        for name, sections in (("Console", ordered), ("NetworkTool", ["Storage", "Hotbar", "Kit"])):
            for suffix in ("", "_Light"):
                source = (UI / f"Pages/Infinite/Lattice_{name}{suffix}.ui").read_text(encoding="utf8")
                bindings = re.findall(r'@(\w+) #(\w+) \{[^}\n]*InventorySectionId: (\d+);', source)
                self.assertEqual(len(bindings), len(sections))
                self.assertEqual({key: int(idx) for _, key, idx in bindings},
                                 {key: idx for idx, key in enumerate(sections, start=100)})
                for template, key, _ in bindings:
                    if name == "Console":
                        self.assertIn("AreItemsDraggable: true;", source.split(f"@{template} = ItemGrid {{", 1)[1].split("};", 1)[0])
                    else:
                        self.assertIn("@Drag = true;", source.split(f"#{key} {{", 1)[1].split("}", 1)[0])
                page = Page(source)
                self.assertEqual(page.ids["#PickPlace"], "Button")
                if name == "Console":
                    for control in ("TrayBag", "TraySystem", "CraftSystem", "SendBag", "SendSystem", "MountedMove"):
                        self.assertEqual(page.ids["#" + control], "Button")
                    self.assertLess(source.index("#IndexScroll"), source.index("#Middle"))
                    self.assertLess(source.index("#Middle"), source.index("#Pack {"))
                    layout = (JAVA / "ConsoleLayout.java").read_text(encoding="utf8")
                    stock = re.search(r'v.bounds\("#IndexScroll",24,(\d+),480,tray \? (\d+)', layout)
                    band = re.search(r'Group #Middle \{[^}]*?Top: (\d+), Width: \d+, Height: (\d+)', source)
                    player = re.search(r'Group #PackFrame \{[^}]*?Top: (\d+), Width: (\d+), Height: (\d+)', source)
                    self.assertLessEqual(sum(map(int, stock.groups())), int(band[1]))
                    self.assertLessEqual(sum(map(int, band.groups())), int(player[1]))
                    self.assertEqual(int(player[1])+int(player[3]), 690)
                    self.assertEqual(int(player[2]), 464 + 2 * 24)
                    for panel in ("HelpSheet", "Side", "Coach", "Machine", "ChooseRecipe"):
                        self.assertRegex(source, rf"#{panel} \{{\s*[^}}]*Visible: false;")
                    self.assertIn('Button #OpenInventory', source)
                    self.assertEqual(page.ids["#OpenInventory"], "Button")
                    self.assertEqual(source.count("@Symbol #Tab"), 12)
                    self.assertIn("TextTooltipStyle: $C.@DefaultTextTooltipStyle;", source)
                    self.assertNotIn("QUICK ACTIONS", source)
                    self.assertNotIn("LATTICE    /", source)

    def test_recipe_actions_and_materials(self):
        for suffix in ("", "_Light"):
            source = (UI / f"Pages/Infinite/Lattice_Console{suffix}.ui").read_text(encoding="utf8")
            page = Page(source)
            self.assertEqual(page.styles["@ActionLabel"]["Style"]["TextColor"], "#ffffff")
            self.assertEqual(page.ids["#ClearSearch"], "Button")
            for button in ("ChooseRecipe", "Action"):
                self.assertRegex(source, rf"@MainAction #{button} .*?@ActionLabel ")
            for i in range(6):
                self.assertRegex(source, rf"@Material #Material{i} .*?@Y = {100+i*30}; Visible: false;")
            for key in ("Shortage", "BillStatus", "RecipePanel", "FullPanel", "Welcome", "HowTo"):
                self.assertRegex(source, rf"#{key} \{{\s*[^}}]*Visible: false;")

    def test_personal_cell_tooltips(self):
        for suffix in ("", "_Light"):
            with self.subTest(theme=suffix):
                body = (UI / f"Pages/Infinite/Lattice_Settings{suffix}.ui").read_text(encoding="utf8")
                page = Page(body)
                for key in ("Contents", "Upgrades", "Fewer", "More", "ModNames", "LargeCounts", "FocusSearch"):
                    self.assertEqual(page.ids["#" + key], "Button")
                for key in ("EntriesText", "ContentsText", "UpgradesText", "ModNamesText", "LargeCountsText", "FocusSearchText"):
                    self.assertEqual(page.ids["#" + key], "Label")
                width, height = map(int, re.search(r"Anchor: \(Width: (\d+), Height: (\d+)\)", body).groups())
                self.assertLessEqual(height, 690)
                controls = {}
                for key, left, top, span in re.findall(r"@Key #(\w+) \{ @X = (\d+); @Y = (\d+); @W = (\d+);", body):
                    x, y, w = int(left), int(top), int(span)
                    self.assertLessEqual(x + w, width)
                    self.assertLessEqual(y + 34, height)
                    for other, (xx, yy, ww) in controls.items():
                        self.assertTrue(abs(y - yy) >= 34 or x + w <= xx or xx + ww <= x, (key, other))
                    controls[key] = x, y, w
                self.assertRegex(body, r"Button #Close \{\s*Anchor: \(Left: 484, Top: 3, Width: 32, Height: 32\)")
                self.assertEqual(set(controls) | {"Close"}, {k[1:] for k, kind in page.ids.items() if kind == "Button"})

    def test_network_meter_controls(self):
        for name, buttons, labels in (
            ("Console", ("Mode", "Face", "Action"), ("ModeText", "FaceText", "ActionText", "PartRate")),
            ("NetworkTool", ("Units", "EnergyUnits", "ExportGrid"), ("UnitText", "EnergyText", "PartRate")),
        ):
            for suffix in ("", "_Light"):
                path = UI / f"Pages/Infinite/Lattice_{name}{suffix}.ui"
                with self.subTest(layout=path.name):
                    body = path.read_text(encoding="utf8")
                    page = Page(body)
                    for key in buttons:
                        self.assertEqual(page.ids["#" + key], "Button")
                    for key in labels:
                        self.assertEqual(page.ids["#" + key], "Label")
                    template = "@MainAction" if name == "Console" else "@Key"
                    self.assertRegex(body, rf"{template} #{buttons[-1]} [^\n]*Visible: false;")
                    left, right = [re.search(rf"@Key #{key} .*?@X = (\d+); @Y = (\d+); @W = (\d+);", body)
                                   for key in buttons[:2]]
                    self.assertEqual(left[2], right[2])
                    self.assertLess(int(left[1]) + int(left[3]), int(right[1]))

    def test_palette_override(self):
        base = (UI / "Pages/Infinite/Lattice_Console.ui").read_text(encoding="utf8")
        caption = lambda page: Page(page).styles["@Caption"]["Style"]["TextColor"]
        self.assertEqual(caption(base), "#eff9ff")
        self.assertEqual(caption(theme.light_page(base)), "#122c3b")
        self.assertEqual(caption(theme.light_page(base, {"eff9ff": "345678"})), "#345678")

    def test_builtin_colors(self):
        self.assertEqual(theme.palette(), theme.LIGHT)
        for source, expected in theme.LIGHT.items():
            self.assertEqual(theme.light_page("#" + source), "#" + expected)

    def test_older_palette(self):
        old = {"101d28": "ffffff"}
        self.assertEqual(theme.palette(old)["eff9ff"], "122c3b")
        self.assertEqual(theme.light_page("#101d28 #eff9ff", old), "#ffffff #122c3b")
        for layout in theme.LAYOUTS:
            body = (UI / (layout + ".ui")).read_text(encoding="utf8")
            self.assertEqual(Page(theme.light_page(body, old)).ids, Page(body).ids)

    def test_distinct_variant_pixels(self):
        variants = list(UI.rglob("*Light.png"))
        self.assertTrue(variants)
        for path in variants:
            original = path.with_name(path.name.removesuffix("Light.png") + ".png")
            with Image.open(original) as dark, Image.open(path) as light:
                self.assertEqual(dark.size, light.size)
                self.assertNotEqual(dark.convert("RGBA").tobytes(), light.convert("RGBA").tobytes())

    def test_all_referenced_sprites(self):
        found = set()
        with zipfile.ZipFile(GAME / "Assets.zip") as archive:
            builtins = set(archive.namelist())
        for path in self.paths:
            for asset in re.findall(r'"([^"\n]+\.png)"', path.read_text(encoding="utf8")):
                sprite = path.parent / asset
                if asset.startswith("../"):
                    relative = sprite.resolve().relative_to(UI.resolve()).as_posix()
                    key = "Common/UI/Custom/" + relative
                    self.assertTrue(key in builtins or key[:-4]+"@2x.png" in builtins, key)
                    continue
                with Image.open(sprite) as image:
                    image.verify()
                found.add(sprite)
        self.assertEqual(found, set(UI.rglob("*.png")))

    def test_variant_name(self):
        self.assertEqual(theme.light_sprite("Pages/Slot.png"), "Pages/SlotLight.png")
        self.assertEqual(theme.light_sprite("Assets.v2/Slot"), "Assets.v2/SlotLight")


if __name__ == "__main__":
    unittest.main()
