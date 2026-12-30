"""Read the exported game assets. A valid PNG can still wash out every colour."""
from io import BytesIO
import json
import unittest
import zipfile

from PIL import Image
import glyph_ui

from glyph import COMMON, BLOCKS, HULLS, RES, ROOT
from glyph_font import INK, PIGMENT, RGBA, bitmap
from glyph_models import FACES, build, cable, display_tile, plate, script_stand
from infinite_art.model import Model


def colours(image):
    return {colour for _, colour in image.getcolors()}


class TrayTest(unittest.TestCase):
    def test_exposed_faces_do_not_fight_for_depth(self):
        for name in BLOCKS:
            with self.subTest(block=name):
                self.assertEqual(Model(build(name)).flickering(), [])
        for state in ("", "Pocket", "PocketLive", "GildedPocket", "GildedPocketLive", "Loaded"):
            with self.subTest(stand=state):
                self.assertEqual(Model(script_stand(state)).flickering(), [])
        self.assertEqual(Model(cable(63)[0]).flickering(), [])
        self.assertEqual(Model(plate(True)[0]+cable(62)[0]).flickering(), [])
        for gilded in (False, True):
            for mask in range(1,16):
                with self.subTest(gilded=gilded, joins=mask):
                    self.assertEqual(Model(display_tile(gilded,mask,RGBA[-1])).flickering(), [])

    def test_wired_contacts_and_held_cable(self):
        def asset(name):
            return json.loads((RES/f"Server/Item/Items/Infinite/Glyph_{name}.json").read_bytes())
        def mesh(path):
            return json.loads((COMMON/path).read_bytes())["nodes"]
        def contacts(nodes,face):
            # Local height begins at 0. The other two axes begin at -16.
            i=next(i for i,v in enumerate(face) if v)
            result=[]
            for node in nodes:
                shape=node["shape"]
                center=[node["position"][axis]+shape["offset"][axis]-(16 if axis=="y" else 0) for axis in "xyz"]
                radius=[shape["settings"]["size"][axis]*shape["stretch"][axis]/2 for axis in "xyz"]
                if abs(center[i]*face[i]+radius[i]-16)<.001:
                    result.append([(c-r,c+r) for j,(c,r) in enumerate(zip(center,radius)) if j!=i])
            return result
        def touches(port,other,direction):
            left=contacts(port,direction)
            right=contacts(other,tuple(-v for v in direction))
            self.assertTrue(any(all(min(b,d)>max(a,c) for (a,b),(c,d) in zip(p,q))
                                for p in left for q in right), direction)
        port=mesh(asset("Link_Port")["BlockType"]["CustomModel"])
        item=asset("Data_Cable")
        held=mesh(item["Model"])
        self.assertTrue(item["Model"].startswith("Items/"))
        with Image.open(COMMON/item["Texture"]) as image:
            self.assertIsNotNone(image.getbbox())
        for face in FACES[4:]:
            self.assertTrue(contacts(held,face))
        for face in FACES:
            opposite=FACES.index(tuple(-v for v in face))
            state=item["BlockType"]["State"]["Definitions"]["Join"+str(1<<opposite)]
            touches(port,mesh(state["CustomModel"]),face)
        for name in ("Terminal","Gilded_Terminal","Runic_Terminal"):
            touches(port,mesh(asset(name)["BlockType"]["CustomModel"]),(0,0,1))
        touches(port,mesh(asset("Chime")["BlockType"]["CustomModel"]),(-1,0,0))
        for name in ("Display","Gilded_Display"):
            wall=asset(name)["BlockType"]["State"]["Definitions"]["Wall14"]
            touches(port,mesh(wall["CustomModel"]),(1,0,0))

    def test_display_bounds_include_every_socket(self):
        root=COMMON/"Characters/Infinite/Glyph"
        for n in range(1,59):
            base,*sockets=json.loads((root/f"PanelLine{n}.blockymodel").read_bytes())["nodes"]
            shape=base["shape"]
            span=[shape["stretch"][k]*shape["settings"]["size"][k] for k in "xyz"]
            self.assertGreaterEqual(span[0],6*n)
            self.assertGreaterEqual(span[1],9)
            self.assertEqual([s["name"] for s in sockets],[f"Cell{i}" for i in range(n)])
            self.assertEqual([s["position"]["x"] for s in sockets],[6*i-3*(n-1) for i in range(n)])

    def test_item_families(self):
        root=RES/"Server/Item/Items/Infinite"
        families={}
        for asset in root.glob("Glyph_*.json"):
            tags=json.loads(asset.read_bytes()).get("Tags",{})
            for group in tags.get("Glyph",[]):
                families.setdefault(group,set()).add(asset.stem[6:])
        self.assertEqual({k:len(v) for k,v in families.items()},
                         dict(Terminal=3,Display=2,Rover=4,Pocket=2,Disk=17,Print=3,Radio=2,Link=3))
        self.assertIn("Archive_Disk",families["Disk"])
        self.assertIn("Runic_Terminal",families["Terminal"])
        self.assertIn("Gilded_Pocket_Terminal",families["Pocket"])
        self.assertEqual(families["Link"],{"Link_Plate","Link_Port","Data_Cable"})
        for name in families["Rover"]:
            self.assertIn("ItemPort",json.loads((root/("Glyph_"+name+".json")).read_bytes())["Tags"]["Infinite"])

    def test_terminal_boot_animation(self):
        for name in ("Terminal", "Gilded_Terminal", "Runic_Terminal"):
            with self.subTest(name=name):
                item=RES/"Server/Item/Items/Infinite"/f"Glyph_{name}.json"
                block=json.loads(item.read_bytes())["BlockType"]
                self.assertEqual(block["CustomModelAnimationSpeed"],0)
                self.assertFalse(block["Looping"])
                model=json.loads((COMMON/block["CustomModel"]).read_bytes())
                clip=json.loads((COMMON/block["CustomModelAnimation"]).read_bytes())
                self.assertEqual(clip["duration"],31)
                tracks=clip["nodeAnimations"]
                names=[node["name"] for node in model["nodes"]]
                self.assertNotIn("Glass",tracks)
                self.assertEqual(tracks["Switch"],tracks["Power"])
                self.assertLess(tracks["LED"]["position"][3]["time"],tracks["Lock"]["position"][3]["time"])
                for i in range(3):
                    left=tracks[f"VentLeft{i}"]["position"]
                    right=tracks[f"VentRight{i}"]["position"]
                    self.assertGreater(right[2]["delta"]["x"],0)
                    self.assertEqual([(k["time"],-k["delta"]["x"]) for k in left],
                                     [(k["time"], k["delta"]["x"]) for k in right])
                if name=="Runic_Terminal":
                    self.assertEqual(tracks["Seal"],tracks["Enamel"])
                    self.assertEqual(tracks["Seal"]["orientation"][-1]["time"],30)
                for part,track in tracks.items():
                    self.assertEqual(names.count(part),1)
                    for channel in ("position","orientation"):
                        keys=track[channel]
                        if not keys:
                            continue
                        times=[k["time"] for k in keys]
                        self.assertEqual(times,sorted(set(times)))
                        self.assertLess(times[-1],clip["duration"])
                        for key in (keys[0],keys[-1]):
                            for axis in "xyz":
                                self.assertAlmostEqual(key["delta"][axis],0)

    def test_initially_hidden_controls(self):
        pages=COMMON/"UI/Custom/Pages/Infinite"
        for name,controls in {
            "Radio":["Local","Rift","Previous","Next",*(f"Lamp{i}" for i in range(16))],
            "Reader":["Previous","Next","Binding","Sealed"],
            "Frame":["Previous","Next","OpenPocket"],
            "Cable":[f"Share{i}" for i in range(6)],
            "Device":["DyeDisk"],
            "Computer":["Editor","Program","Keys","PageBack","Stage","Transfer","ClearBatch","Save","Load","Run"],
        }.items():
            ui=(pages/f"Glyph_{name}.ui").read_text(encoding="utf-8")
            for key in controls:
                with self.subTest(page=name,control=key):
                    self.assertRegex(ui,"#"+key+r" \{[^{}]*Visible: false;")
        port=(pages/"Glyph_Port.ui").read_text(encoding="utf-8")
        self.assertNotRegex(port,r"#Share0 \{[^{}]*Visible: false;")

    def test_shell_opens_without_loading_the_workbench(self):
        root=COMMON/"UI/Custom/Pages/Infinite"
        for layout,rows in (("Prompt",19),("PocketPrompt",20)):
            ui=(root/f"Glyph_{layout}.ui").read_text(encoding="utf-8")
            self.assertEqual(ui,glyph_ui.prompt_page(pocket=rows==20))
            self.assertLess(len(ui.encode()),12000)
            self.assertEqual(ui.count("Label #WideRow"),rows-1)
            for unused in ("#Point","#Cell","#Slot","#Bench","#Source"):
                self.assertNotIn(unused,ui)
            self.assertEqual(ui.count("AutoFocus: true;"),1)
            field=ui.split("TextField #Type {")[1].split("}")[0]
            self.assertIn("TextColor: #e6f7ed",field)
            self.assertIn("AutoFocus: true;",field)
            self.assertLess(ui.index("#HistoryStop"),ui.index("#Type"))
            self.assertLess(ui.index("#Type"),ui.index("#TabStop"))
        glass=(root/"Glyph_Glass.ui").read_text(encoding="utf-8")
        self.assertEqual(glass,glyph_ui.prompt_page(hidden=True))
        self.assertNotIn("#Face",glass)
        self.assertNotIn("#Lip",glass)
        self.assertIn("#ShowUI",glass)

    def test_program_keyboard_matches_pocket_and_terminal_geometry(self):
        root=COMMON/"UI/Custom/Pages/Infinite"
        base=(root/"Glyph_Computer.ui").read_text(encoding="utf-8")
        self.assertNotIn("#Station",base)
        self.assertNotIn("SlotBackground:",base)
        self.assertEqual(base.count("@Well {"),16+36+9)
        for layout,pocket in (("Station",False),("PocketStation",True)):
            ui=(root/f"Glyph_{layout}.ui").read_text(encoding="utf-8")
            self.assertEqual(ui,glyph_ui.station_page(pocket))
            self.assertNotIn("#Bench",ui)
            self.assertNotIn("Button #Cell",ui)
            self.assertEqual(ui.count("AutoFocus: true;"),1)
            self.assertEqual(ui.count("Button #Point"),520 if pocket else 969)
            self.assertEqual("#QuickCargo" in ui,not pocket)

    def test_terminal_overlay_is_one_centered_group(self):
        ui=(COMMON/"UI/Custom/Pages/Infinite/Glyph_Station.ui").read_text(encoding="utf-8")
        # Middle stacks its children. A disconnected footer pushed the
        # terminal out through the top of the window in the game client.
        root,station=ui.split("Group #Station {")
        self.assertIn("LayoutMode: Middle;",root)
        self.assertIn("LayoutMode: Full;",station.split("Button #Close")[0])
        for control in ("Group #Face","Group #Lip","Group #KeyboardFocus","Button #Close"):
            before=station.split(control+" {")[0]
            self.assertIn(control+" {",station)
            self.assertEqual(before.count("{"),before.count("}"),control)
        self.assertEqual(ui.count("AutoFocus: true;"),1)
        self.assertIn("TextField #Type",station)
        self.assertLess(station.index("#HistoryStop"),station.index("#Type"))
        self.assertLess(station.index("#Type"),station.index("#TabStop"))
        # BlockScreen sends only true for an element's first visibility change.
        for part in ("Face","Lip","Close"):
            self.assertRegex(station,"#"+part+r" \{[^{}]*Visible: false;")
        self.assertIn('Text: "Prev";',station)
        self.assertIn('Text: "Next";',station)
        self.assertIn('Text: "Hide UI";',station)

    def test_terminal_proximity_prompt(self):
        hud=(COMMON/"UI/Custom/Hud/Infinite/Glyph_Use.ui").read_text(encoding="utf-8")
        self.assertIn('InputBindingKey: "BlockInteractAction"',hud)
        locale=(RES/"Server/Languages/en-US/glyph.lang").read_text(encoding="utf-8")
        self.assertIn("interactionHints.terminal = \u200b",locale.splitlines())
        for name in ("Terminal","Gilded_Terminal","Runic_Terminal"):
            item=RES/"Server/Item/Items/Infinite"/f"Glyph_{name}.json"
            block=json.loads(item.read_bytes())["BlockType"]
            self.assertEqual(block["InteractionHint"],"glyph.interactionHints.terminal")
            self.assertIn("Use",block["Interactions"])

    def test_native_alphabet(self):
        for code in range(256):
            with Image.open(COMMON/f"UI/Custom/Pages/Infinite/Glyph/Font/{code}.png") as image:
                self.assertEqual(image.size,(12,18))
                mask=Image.fromarray((bitmap(code)*255).astype("uint8"))
                self.assertEqual(image.getchannel("A").tobytes(),mask.resize(image.size,Image.Resampling.NEAREST).tobytes(),code)

    def test_held_pocket_states(self):
        for kind in ("Pocket_Terminal","Gilded_Pocket_Terminal"):
            data=json.loads((RES/f"Server/Item/Items/Infinite/Glyph_{kind}.json").read_bytes())
            states=data["ItemAppearanceConditions"]["Glyph_Pocket"]
            self.assertEqual([st["Condition"] for st in states],[[i,i] for i in range(1,85)])
            textures=[COMMON/data["Texture"]]+[COMMON/st["Texture"] for st in states]
            self.assertEqual(len({file.read_bytes() for file in textures}),85)
            for n,file in enumerate(textures[5:]):
                with Image.open(file) as image:
                    self.assertIn(tuple(bytes.fromhex(INK.split()[n//5])),colours(image.convert("RGB")))

    def test_modem_indicators(self):
        for name,lamp in (("Radio","Indicator0"),("Rift_Radio","Indicator2"),("Link_Port","Rivet"),("Link_Plate","Spark1")):
            with self.subTest(name=name):
                item=RES/f"Server/Item/Items/Infinite/Glyph_{name}.json"
                block=json.loads(item.read_bytes())["BlockType"]
                state=block["State"]["Definitions"]["Listening"]
                mesh=json.loads((COMMON/block["CustomModel"]).read_bytes())
                shape=next(p for p in mesh["nodes"] if p["name"]==lamp)["shape"]
                self.assertEqual(shape["shadingMode"],"fullbright")
                pos=shape["textureLayout"]["front"]["offset"]
                xy=pos["x"],pos["y"]
                with Image.open(COMMON/block["CustomModelTexture"][0]["Texture"]) as off, \
                     Image.open(COMMON/state["CustomModelTexture"][0]["Texture"]) as on:
                    self.assertEqual(off.size,on.size)
                    self.assertGreater(sum(on.getpixel(xy)[:3]),3*sum(off.getpixel(xy)[:3]))

    def test_pocket_hud(self):
        ui=(COMMON/"UI/Custom/Hud/Infinite/Glyph_Pocket.ui").read_text()
        self.assertIn("HitTestVisible: false",ui)
        self.assertEqual(26*20,ui.count("@Character #C11x"))
        for k in range(26*20):
            self.assertIn(f"#B11x{k} ",ui)
            self.assertIn(f"#C11x{k} ",ui)

    def test_link_plate_faces(self):
        base=json.loads((RES/"Server/Item/Items/Infinite/Glyph_Link_Plate.json").read_bytes())["BlockType"]
        self.assertEqual("Pipe",base["VariantRotation"])
        states=base["State"]["Definitions"]
        joined={"Join"+str(i) for i in range(0,64,2)}
        self.assertEqual(set(states),joined|{s+"Listening" for s in joined}|{"Listening"})
        for label in joined:
            lit=states[label+"Listening"]
            self.assertEqual(lit["CustomModelTexture"],states["Listening"]["CustomModelTexture"])
            self.assertEqual({k:v for k,v in lit.items() if k!="CustomModelTexture"},states[label])
        motion=json.loads((COMMON/base["CustomModelAnimation"]).read_bytes())["nodeAnimations"]
        self.assertEqual(set(motion),{"Spark"+str(i) for i in range(4)})
        for mask in [-1,*range(0,64,2)]:
            with self.subTest(mask=mask):
                variant=base if mask<0 else states["Join"+str(mask)]
                boxes=json.loads((HULLS/(variant["HitboxType"]+".json")).read_bytes())["Boxes"]
                self.assertEqual(len(boxes),2 if mask<0 else 4+mask.bit_count())
                mesh=json.loads((COMMON/variant["CustomModel"]).read_bytes())
                names={n["name"] for n in mesh["nodes"]}
                self.assertTrue(set(motion)<=names)
                self.assertEqual("Knot" in names,mask>=0)
                self.assertNotIn("Lead0",names)
                for i in range(1,6):
                    self.assertEqual("Lead"+str(i) in names,mask>=0 and bool(mask&(1<<i)))

    def test_disk_colours(self):
        items=RES/"Server/Item/Items/Infinite"
        dock=json.loads((items/"Glyph_Disk_Dock.json").read_bytes())["BlockType"]
        states=dock["State"]["Definitions"]
        icons,disks,trays,recipes=set(),set(),set(),set()
        for n,name in enumerate(("White Orange Magenta Light_Blue Yellow Lime Pink Gray Light_Gray "
                                 "Cyan Purple Blue Brown Green Red Black").split(),1):
            key="Glyph_Disk" if n==12 else "Glyph_"+name+"_Disk"
            data=json.loads((items/(key+".json")).read_bytes())
            self.assertEqual(data["MaxStack"],1)
            icons.add((COMMON/data["Icon"]).read_bytes())
            disks.add((COMMON/data["Texture"]).read_bytes())
            variant=states["Loaded" if n==12 else f"Loaded{n}"]
            texture=variant.get("CustomModelTexture",dock["CustomModelTexture"])[0]["Texture"]
            trays.add((COMMON/texture).read_bytes())
            inputs=data["Recipe"]["Input"]
            self.assertEqual(inputs[0],{"ItemId":"Ingredient_Bar_Copper","Quantity":1})
            self.assertTrue(all(r["Quantity"]==1 and r["ItemId"].startswith(("Ingredient_Crystal_","Plant_Petals_"))
                                for r in inputs[1:]))
            recipes.add(tuple(sorted(x["ItemId"] for x in inputs)))
        self.assertEqual([len(group) for group in (icons,disks,trays,recipes)],[16]*4)

    def test_contents_and_collision_boxes(self):
        expected = {
            "Disk_Dock": {"": (False,False,None), "Loaded": (False,True,"Pilot"), "Invalid": (False,False,"Error")},
            "Press": {"": (False,False,None), "Paper": (True,False,"Pilot"),
                      "Printed": (False,True,"Pilot"), "Both": (True,True,"Pilot")},
        }
        for n in range(1,17):
            if n!=12:
                expected["Disk_Dock"][f"Loaded{n}"]=(False,True,"Pilot")
        for name, cases in expected.items():
            item = RES / "Server/Item/Items/Infinite" / f"Glyph_{name}.json"
            base = json.loads(item.read_bytes())["BlockType"]
            states = {"": base, **base["State"]["Definitions"]}
            self.assertEqual(states.keys(), cases.keys())
            motion = json.loads((COMMON / base["CustomModelAnimation"]).read_bytes())
            for variant,(stock,output,lamp) in cases.items():
                with self.subTest(name=name,variant=variant):
                    entry = states[variant]
                    mesh = json.loads((COMMON / entry["CustomModel"]).read_bytes())
                    nodes = {n["name"]: n for n in mesh["nodes"]}
                    self.assertTrue(set(motion["nodeAnimations"]) <= nodes.keys())
                    self.assertEqual(bool(nodes["Output"]["children"]), output)
                    if name=="Press":
                        self.assertEqual(nodes["Stock"]["shape"]["type"]=="box", stock)
                    self.assertEqual(set(nodes) & {"Pilot","Error"}, {lamp} if lamp else set())
                    hull = RES / "Server/Item/Block/Hitboxes/Infinite/Glyph" / (entry["HitboxType"]+".json")
                    self.assertEqual(len(json.loads(hull.read_bytes())["Boxes"]),1+stock+output)


class RoverTest(unittest.TestCase):
    def test_packaged_held_rovers(self):
        """Gradle assembles held models and appearance conditions at build time."""
        jars=list((ROOT/"mods/glyph/build/libs").glob("Infinite-Glyph-[0-9]*.jar"))
        if not jars:
            self.skipTest("Build :glyph:jar first to check the held rigs")
        def ids(node):
            yield node["id"]
            for child in node.get("children",[]):
                yield from ids(child)
        with zipfile.ZipFile(max(jars,key=lambda f:f.stat().st_mtime)) as jar:
            paths=set(jar.namelist())
            def read(path):
                return json.loads(jar.read(path))
            folder="Items/Infinite/Glyph/Rigs/"
            skins={f for f in paths if f.startswith("Common/"+folder) and f.endswith(".png")}
            self.assertEqual(len(skins),3*17*3)
            for name in sorted(skins):
                block="Common/Blocks/Infinite/Glyph/Equipment/"+name.split("/")[-1]
                with self.subTest(texture=name), Image.open(BytesIO(jar.read(name))) as held, Image.open(BytesIO(jar.read(block))) as placed:
                    w,h=placed.size
                    self.assertEqual(held.size,((w+31)//32*32,(h+31)//32*32))
                    self.assertEqual(held.crop((0,0,w,h)).convert("RGBA").tobytes(),placed.convert("RGBA").tobytes())
                    self.assertIsNone(held.crop((w,0,held.width,h)).getchannel("A").getbbox())
                    self.assertIsNone(held.crop((0,h,held.width,held.height)).getchannel("A").getbbox())
            hardware={f for f in paths if f.startswith("Common/"+folder) and f.endswith(".blockymodel")}
            used=set()
            for name in ("Rover","Quarry_Rover","Orchard_Rover","Gilded_Rover"):
                item=read(f"Server/Item/Items/Infinite/Glyph_{name}.json")
                conditions=item["ItemAppearanceConditions"]["Glyph_Rig"]
                self.assertEqual(len(conditions),242*17*3)
                stem=folder+("Rover" if name=="Quarry_Rover" else name)
                for index,rule in enumerate(conditions):
                    enamel,rig=divmod(index,242)
                    self.assertEqual(rule["Condition"],[index+1,index+1])
                    self.assertEqual(rule["Texture"],stem+(f"_{enamel}" if enamel else "")+".png")
                    self.assertIn("Common/"+rule["Texture"],paths)
                    self.assertEqual(rule["Model"],f"{stem}_{rig+1}.blockymodel")
                    model="Common/"+rule["Model"]
                    if model in used:
                        continue
                    used.add(model)
                    root,=read(model)["nodes"]
                    inverted,pair=divmod(rig,121)
                    left,right=divmod(pair,11)
                    self.assertEqual(root["position"]["y"],inverted*32)
                    self.assertEqual(root["orientation"]["z"],inverted)
                    parts=[p["name"] for p in root["children"]]
                    self.assertEqual([p for p in parts if p.startswith("LeftPivot")],[f"LeftPivot{left}"] if left else [])
                    self.assertEqual([p for p in parts if p.startswith("Right")],[f"Right{right}"] if right else [])
                    keys=list(ids(root))
                    self.assertEqual(len(keys),len(set(keys)))
            self.assertEqual(len(used),726)
            self.assertEqual(used,hardware)

    def test_enamels_preserve_both_tool_mounts(self):
        for name in BLOCKS:
            if not name.endswith("Rover"):
                continue
            path=RES / "Server/Item/Items/Infinite" / f"Glyph_{name}.json"
            states=json.loads(path.read_bytes())["BlockType"]["State"]["Definitions"]
            self.assertEqual(len(states),11*17*3)
            from glyph_rig import STRIPES
            seen=set()
            for i in range(1,51):
                style,ink=divmod(i,17)
                png=COMMON / states[f"Coat{i}Rig0"]["CustomModelTexture"][0]["Texture"]
                self.assertNotIn(png,seen)
                seen.add(png)
                with Image.open(png) as tex:
                    tones={rgb for _,rgb in tex.convert("RGB").getcolors(65536)}
                    if ink:
                        self.assertIn(tuple(bytes.fromhex(INK.split()[ink-1])),tones)
                    for hexcode in STRIPES.get(style,()):
                        self.assertIn(tuple(bytes.fromhex(hexcode)),tones)
                for arm in range(11):
                    key=f"Coat{i}Rig{arm}"
                    state=states[key]
                    self.assertEqual(state["CustomModel"],states[f"Rig{arm}"]["CustomModel"])
                    self.assertEqual(state["CustomModelAnimation"],states[f"Rig{arm}"]["CustomModelAnimation"])
                    self.assertEqual(COMMON / state["CustomModelTexture"][0]["Texture"],png)
                    self.assertEqual(state.get("ExplosionReactionState"),key if name=="Gilded_Rover" else None)

    def test_translation_turns_and_stops(self):
        path = COMMON / "Blocks/Infinite/Glyph/Equipment/Modules.blockyanim"
        clip = json.loads(path.read_bytes())
        self.assertEqual(clip["duration"], 2 * 11 * 256)
        tracks = clip["nodeAnimations"]
        for name, track in tracks.items():
            for channel, keys in track.items():
                times = [key["time"] for key in keys]
                self.assertEqual(times, sorted(set(times)), (name, channel))
                if times:
                    self.assertTrue(0 <= times[0] <= times[-1] < clip["duration"], name)
        def samples(name, channel):
            return {key["time"]: key["delta"] for key in tracks[name][channel]}
        positions = samples("Carriage", "position")
        rotations = samples("Carriage", "orientation")
        port = samples("Port3", "position")
        starboard = samples("Starboard3", "position")
        for mount in range(11):
            base = mount * 256
            for n, offset in enumerate(((0,-32), (0,0), (0,0), (0,32), (-32,0), (32,0), (0,0), (0,0))):
                start = base + n * 32
                self.assertEqual((positions[start]["y"], positions[start]["z"]), offset)
                self.assertEqual(tuple(positions[start+30].values()), (0,0,0))
                self.assertAlmostEqual(rotations[start+30]["w"], 1)
                rolled=start+11*256
                self.assertEqual((positions[rolled]["y"], positions[rolled]["z"]), (offset[0]+32,offset[1]))
                self.assertAlmostEqual(abs(rotations[rolled+30]["z"]),1)
                self.assertAlmostEqual(rotations[rolled+30]["w"],0)
            self.assertLess(rotations[base+192]["y"], 0)
            self.assertGreater(rotations[base+224]["y"], 0)
            self.assertGreater(port[base+3]["z"], 0)
            self.assertLess(port[base+99]["z"], 0)
            for mask in range(4):
                tick=base+63+32*mask
                self.assertEqual(tuple(positions[tick].values()), (0,0,0))
                self.assertAlmostEqual(rotations[tick]["w"],1)
                for bit,name in enumerate(("LeftListening","RightListening")):
                    keys=samples(name,"shapeVisible")
                    self.assertEqual(keys[max(t for t in keys if t<=tick)],bool(mask & (1<<bit)))
            for start in (base+192, base+224):
                self.assertLess(port[start+6]["z"] * starboard[start+6]["z"], 0)

    def test_item_displays(self):
        folder=COMMON/"Characters/Infinite/Glyph/Rigs"
        for kind in ("Rover","Gilded_Rover","Orchard_Rover"):
            for part in ["Body"]+[s+str(i) for s in ("Left","Right") for i in range(1,11)]:
                doc=json.loads((folder/f"{kind}_{part}.blockymodel").read_bytes())
                self.assertEqual(doc["format"],"character")
                root,=doc["nodes"]
                self.assertTrue(root["shape"]["settings"]["isPiece"])
                self.assertEqual(root["name"],"Cell0")
                self.assertGreater(len(root["children"]),0)
                if part=="Body":
                    self.assertTrue(all(not n["name"].startswith(("LeftPivot","Right")) for n in root["children"]))
                else:
                    self.assertEqual(root["children"][0]["name"].replace("Pivot",""),part)

    def test_tool_side_from_driver_seat(self):
        folder = COMMON / "Blocks/Infinite/Glyph"
        for name in BLOCKS:
            if not name.endswith("Rover"):
                continue
            with self.subTest(name=name):
                body = json.loads((folder / f"{name}.blockymodel").read_bytes())
                nodes = {n["name"]: n["position"] for n in body["nodes"]}
                self.assertGreater(nodes["Visor"]["z"], 0)
                if name != "Rover":
                    self.assertLess(nodes["Arm"]["x"], 0)
                chassis = "Rover" if name == "Quarry_Rover" else name
                for left in range(11):
                    mesh = json.loads((folder / "Equipment" / f"{chassis}_{left}.blockymodel").read_bytes())
                    self.assertEqual(mesh["nodes"][0]["name"],"Carriage")
                    offsets = {n["name"]: n["position"]["x"] for n in mesh["nodes"][0]["children"]}
                    self.assertGreater(offsets["LeftPivot"], 0)
                    for right in range(11):
                        self.assertEqual(offsets[f"Right{right}"], -offsets["LeftPivot"])


class GlassTest(unittest.TestCase):
    def test_terminal_alphabet(self):
        folder=COMMON/"Characters/Infinite/Glyph"
        for code in range(256):
            mask=bitmap(code)
            with self.subTest(code=code):
                with Image.open(folder/f"Ink{code}.png") as image:
                    tile=image.crop((0,0,6,9)).getchannel("A")
                    self.assertEqual(tile.tobytes(),(mask*255).astype("uint8").tobytes())
                if code in (0,32,128,160):
                    self.assertFalse(mask.any())
                else:
                    self.assertTrue(mask.any())
        for text in ("♥→", "áàäãåâ", "«»", "¢£¤¥", "÷×"):
            codes=[3,26] if text=="♥→" else map(ord,text)
            self.assertEqual(len({bitmap(c).tobytes() for c in codes}),len(text))

    def test_letter_and_paper_sockets(self):
        folder=COMMON/"Characters/Infinite/Glyph"
        sockets=json.loads((folder/"Line.blockymodel").read_bytes())["nodes"][1:]
        self.assertEqual(len(sockets),58)
        for index,socket in enumerate(sockets):
            self.assertEqual(socket["name"],f"Cell{index}")
            self.assertEqual(socket["position"],dict(x=6*index,y=0,z=0))
            for colour in range(17):
                model=folder/f"Cell{index}_{colour}.blockymodel"
                root,=json.loads(model.read_bytes())["nodes"]
                self.assertEqual(root["name"],socket["name"])
                self.assertTrue(root["shape"]["settings"]["isPiece"])
                face,=root["children"]
                self.assertEqual(face["name"],("Paper" if colour==16 else "Letter")+str(index))
                self.assertEqual(face["position"]["z"],0 if colour==16 else .45)
                offset=face["shape"]["textureLayout"]["front"]["offset"]
                self.assertEqual(offset,dict(x=0,y=10*(colour%16)))

    def test_stand_materials(self):
        item=json.loads((RES/"Server/Item/Items/Infinite/Glyph_Script_Stand.json").read_bytes())
        block=item["BlockType"]
        states=block["State"]["Definitions"]
        self.assertEqual(set(states),{"Loaded","Pocket","PocketLive","GildedPocket","GildedPocketLive"})
        anim=json.loads((COMMON/block["CustomModelAnimation"]).read_bytes())
        self.assertEqual(set(anim["nodeAnimations"]),{"Stud0","Stud1","Clamp0","Clamp1","Gem"})
        textures=set()
        for key,state in [("",block),*states.items()]:
            mesh=json.loads((COMMON/state["CustomModel"]).read_bytes())
            names=[n["name"] for n in mesh["nodes"]]
            for channel in anim["nodeAnimations"]:
                self.assertEqual(names.count(channel),1)
            self.assertEqual("Marker" in names,key=="Loaded")
            self.assertEqual("Panel" in names,"Pocket" in key)
            with Image.open(COMMON/state["CustomModelTexture"][0]["Texture"]) as texture:
                textures.add(texture.convert("RGBA").tobytes())
        self.assertEqual(len(textures),6)

    def test_rover_backdrop(self):
        item=json.loads((RES/"Server/Item/Items/Infinite/Glyph_Print_Frame.json").read_bytes())
        states=item["BlockType"]["State"]["Definitions"]
        self.assertEqual(states["Loaded"]["CustomModel"],states["Mounted"]["CustomModel"])
        model=json.loads((COMMON/states["Mounted"]["CustomModel"]).read_bytes())
        liner=next(n["shape"] for n in model["nodes"] if n["name"]=="Parchment")
        at=liner["textureLayout"]["front"]["offset"]
        x,y=at["x"],at["y"]
        with Image.open(COMMON/states["Mounted"]["CustomModelTexture"][0]["Texture"]) as image:
            self.assertLess(max(image.getpixel((x+10,y+10))[:3]),60)
            self.assertLess(sum(image.getpixel((x,y))[:3]),sum(image.getpixel((x+10,y+10))[:3]))

    def test_all_wall_sizes_have_native_cells(self):
        import re
        ui = (COMMON / "UI/Custom/Pages/Infinite/Glyph_Display.ui").read_text()
        keys = {int(k) for k in re.findall(r"Group #Screen(\d+) ", ui)}
        for scale in range(1,11):
            self.assertIn(scale, keys)
            for cols in range(1,33):
                for rows in range(1,33):
                    w = int((cols * 64 - 20) / (3 * scale) + 0.5)
                    h = int((rows * 64 - 20) * 2 / (9 * scale) + 0.5)
                    widths = [w*(i+1)//cols - w*i//cols for i in range(cols)]
                    heights = [h*(j+1)//rows - h*j//rows for j in range(rows)]
                    self.assertEqual(sum(widths)*sum(heights), w*h)
                    self.assertTrue(all(x*32+y in keys for x in widths for y in heights))

    def test_socket_inks_and_paper(self):
        folder = COMMON / "Characters/Infinite/Glyph"
        with Image.open(folder / "Ink65.png") as letter:
            for i, hex_code in enumerate(INK.split()):
                with self.subTest(ink=i), Image.open(folder / f"Paper{i}.png") as paper:
                    rgba = tuple(bytes.fromhex(hex_code)) + (255,)
                    self.assertEqual(colours(paper.crop((0, 0, 6, 9))), {rgba})
                    tile = letter.crop((0, 10*i, 6, 10*i+9))
                    self.assertEqual(colours(tile), {(0, 0, 0, 0), rgba})

    def test_framed_pigments(self):
        pigments = PIGMENT.split()
        frame = json.loads((COMMON/"Blocks/Infinite/Glyph/Print_Frame_Loaded.blockymodel").read_bytes())
        sheet = next(node for node in frame["nodes"] if node["name"]=="Parchment")
        self.assertEqual(sheet["shape"]["shadingMode"],"fullbright")
        self.assertEqual(len(pigments),16)
        with Image.open(COMMON/"Characters/Infinite/Glyph/Print65.png") as glyph:
            for i, pigment in enumerate(pigments):
                rgba = tuple(bytes.fromhex(pigment)) + (255,)
                self.assertEqual(colours(glyph.crop((0,10*i,6,10*i+9))),{(0,0,0,0),rgba})

    def test_wall_bezels(self):
        for name in ("Display","Gilded_Display"):
            info=RES/f"Server/Item/Items/Infinite/Glyph_{name}.json"
            states=json.loads(info.read_bytes())["BlockType"]["State"]["Definitions"]
            for mask in range(1,16):
                with self.subTest(display=name, neighbours=mask):
                    tile=states["Wall"+str(mask)]
                    mesh=json.loads((COMMON/tile["CustomModel"]).read_bytes())
                    pane=next(n for n in mesh["nodes"] if n["name"]=="Glass")
                    def extent(node,axis,sign=1):
                        shape=node["shape"]
                        half=shape["settings"]["size"][axis]*shape["stretch"][axis]/2
                        return node["position"][axis]*sign+half
                    for part in mesh["nodes"]:
                        if part["name"]=="Pillar":
                            sign=1 if part["position"]["x"]>0 else -1
                            self.assertAlmostEqual(extent(part,"y"),32 if mask&4 else 29)
                            self.assertAlmostEqual(extent(part,"y",-1),0 if mask&8 else -3)
                            for back in mesh["nodes"]:
                                if back["name"] in ("Spine","Recess"):
                                    self.assertLess(extent(back,"x",sign),extent(part,"x",sign))
                    if name=="Gilded_Display" and not mask&2:
                        face=[extent(next(p for p in mesh["nodes"] if p["name"]==label
                            and p["position"]["x"]>0),"x") for label in ("Pillar","Socket","Lining","Contact")]
                        self.assertTrue(all(a<b for a,b in zip(face,face[1:])))
                    x,y=(pane["position"][k] for k in "xy")
                    w,h=(pane["shape"]["settings"]["size"][k] for k in "xy")
                    self.assertEqual((x-w/2,x+w/2,y+h/2,y-h/2),
                        (-16 if mask&1 else -12,16 if mask&2 else 12,32 if mask&4 else 28,0 if mask&8 else 4))
                    offset=pane["shape"]["textureLayout"]["front"]["offset"]
                    a,b=offset["x"],offset["y"]
                    with Image.open(COMMON/tile["CustomModelTexture"][0]["Texture"]) as atlas:
                        self.assertEqual(colours(atlas.crop((a,b,a+w,b+h))),{tuple(bytes.fromhex("0b1216ff"))})

    def test_lit_screen_background(self):
        expected = tuple(bytes.fromhex(INK.split()[-1])) + (255,)
        for name in BLOCKS:
            if not name.endswith(("Terminal", "Display")):
                continue
            with self.subTest(name=name):
                info = RES / "Server/Item/Items/Infinite" / f"Glyph_{name}.json"
                block = json.loads(info.read_bytes())["BlockType"]
                live = block["State"]["Definitions"]["Live"]
                mesh = json.loads((COMMON / block["CustomModel"]).read_bytes())
                shape = next(n["shape"] for n in mesh["nodes"] if n["name"] == "Glass")
                offset = shape["textureLayout"]["front"]["offset"]
                size = shape["settings"]["size"]
                x, y = offset["x"], offset["y"]
                with Image.open(COMMON / live["CustomModelTexture"][0]["Texture"]) as atlas:
                    glass = atlas.crop((x, y, x + size["x"], y + size["y"]))
                    self.assertEqual(colours(glass), {expected})


if __name__ == "__main__":
    unittest.main()
