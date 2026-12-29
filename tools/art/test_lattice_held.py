"""Checks on emitted geometry, item appearance states and Field Guide bounds."""
from pathlib import Path
import json
import math
import re
import unittest

from lattice import COMMON, RES, FACES, ITEMS, BLOCKS, DYED_CABLES
from infinite_art.model import quat, qmatrix


def read(f):
    return json.loads(f.read_text(encoding="utf8"))


def item(name):
    return read(RES / ("Server/Item/Items/Infinite/Lattice_"+name+".json"))


def mesh(f):
    return read(COMMON / f)["nodes"]


def index(nodes):
    return {n["name"]: n for n in nodes}


def face(n, axis, sign):
    s=n["shape"]
    return n["position"][axis]+sign*s["stretch"][axis]*s["settings"]["size"][axis]/2


class LatticeHeld(unittest.TestCase):
    def rig(self, name):
        import numpy as np
        stack=item(name)
        doc=read(COMMON/stack["Model"])
        self.assertEqual(doc["format"],"character")
        node,=doc["nodes"]
        transform=np.eye(3)
        centre=np.zeros(3)
        for key in ("R-Attachment","Origin_Projectile","Origin_Item","Grip"):
            self.assertEqual(node["name"],key)
            self.assertEqual(node["shape"]["settings"]["isPiece"],key in ("R-Attachment","Origin_Projectile"))
            if key!="R-Attachment":
                centre+=transform@np.array([node["position"][k] for k in "xyz"])
                transform=transform@qmatrix(tuple(node["orientation"][k] for k in "xyzw"))
            if key!="Grip":
                node,=node["children"]
        # Both socket translations must cancel at the wrist, even under
        # the projectile pitch used by the native mining animation.
        np.testing.assert_allclose(centre,0,atol=.001)
        return {part["name"]:centre+transform@np.array([part["position"][k] for k in "xyz"])
                for part in node["children"]}

    def test_pickaxe_grips_and_working_tips(self):
        for family in ("Prism","Ember","Phase"):
            name=family+"_Pickaxe"
            self.assertEqual(item(name)["Parent"],"Tool_Pickaxe_Iron")
            frame=self.rig(name)
            self.assertLess(max(abs(frame["Wrap2"])),.001)
            self.assertLess(frame["Stud"][1],-26)
            self.assertAlmostEqual(frame["Socket"][1],30.6,places=3)
            for sign in (1,-1):
                tip=frame["Tip"+str(sign)]
                self.assertLess(abs(tip[0]),.001)
                self.assertAlmostEqual(sign*tip[2],21,places=3)
                self.assertLess(tip[1],frame["Socket"][1])

    def test_charged_staff_socket_and_finite_bursts(self):
        stack=item("Charged_Staff")
        rig=self.rig("Charged_Staff")
        self.assertLess(rig["Butt"][1],-45)
        self.assertTrue(60<rig["Anode"][1]<rig["Tip1"][1])
        self.assertGreater(rig["Corona"][1],max(rig["Tip1"][1]+3.5,rig["Anode"][1]+12.25))
        self.assertEqual(stack["PlayerAnimationsId"],"Staff")
        for key in ("FirstPersonParticles","Particles"):
            for source in (stack,*(b["Interactions"][0]["Effects"] for b in stack["Interactions"].values())):
                burst,=source[key]
                self.assertEqual(burst["TargetEntityPart"],"PrimaryItem")
                self.assertEqual(burst["TargetNodeName"],"Corona" if source is stack else "Anode")
                self.assertEqual(burst["SystemId"],"Lattice_Staff_"+("Aura" if source is stack else "Cast"))
        base=RES/"Server/Particles/Infinite/Lattice"
        for family in ("Aura","Cast","Bolt","Impact"):
            system=read(base/("Lattice_Staff_"+family+".particlesystem"))
            for entry in system["Spawners"]:
                spec=read(base/"Spawners"/(entry["SpawnerId"]+".particlespawner"))
                self.assertTrue((COMMON/spec["Particle"]["Texture"]).is_file())
                if family=="Aura":
                    self.assertLessEqual(spec["MaxConcurrentParticles"],6)
                    if entry["SpawnerId"].endswith("_Current"):
                        self.assertGreater(spec["SpawnRate"]["Min"]*spec["ParticleLifeSpan"]["Min"],1)
                        self.assertEqual(spec["MaxConcurrentParticles"],2)
                        self.assertGreaterEqual(stack["FirstPersonParticles"][0]["Scale"],1)
                        frames=spec["Particle"]["Animation"]
                        self.assertEqual({f["FrameIndex"]["Min"] for f in frames.values()},set(range(8)))
                else:
                    self.assertEqual(spec["TotalParticles"]["Max"],spec["MaxConcurrentParticles"])
                    self.assertLess(spec["LifeSpan"],system["LifeSpan"])
                    self.assertLess(system["LifeSpan"],1)

    def test_paint_uses_the_top_mesh_and_counts_all_luminous_layers(self):
        from lattice import paint_lights, tools
        states = item("Paint")["BlockType"]["State"]["Definitions"]
        originals = {}
        for color in tools.PALETTE:
            for top, extra, level in (("Ink_", "", 0), ("Ink_", "_L12", 12), ("Ink_", "_L15", 15),
                                      ("Lumen_", "", 12), ("Lumen_", "_L15", 15)):
                name = top + color
                state = states[name + extra]
                channels = state.get("Light", {}).get("Color", "#000")
                self.assertEqual(max(int(c, 16) for c in channels[1:]), level)
                model = {k: v for k, v in state.items() if k != "Light"}
                self.assertEqual(model, originals.setdefault(name, model))
                self.assertTrue((COMMON / state["CustomModel"]).is_file())
                for texture in state["CustomModelTexture"]:
                    self.assertTrue((COMMON / texture["Texture"]).is_file())
        paint_lights(originals)
        self.assertEqual(states, originals)

    def test_entropy_heat_emits_eight_fading_puffs(self):
        from PIL import Image
        base = RES / "Server/Particles/Infinite/Lattice"
        system = read(base / "Lattice_Steam.particlesystem")
        burst, = system["Spawners"]
        spec = read(base / "Spawners" / (burst["SpawnerId"] + ".particlespawner"))
        self.assertTrue(spec["SpawnBurst"])
        self.assertEqual(spec["TotalParticles"], {"Min": 8, "Max": 8})
        self.assertEqual(spec["MaxConcurrentParticles"], 8)
        self.assertLess(spec["ParticleLifeSpan"]["Max"], spec["LifeSpan"])
        self.assertLess(spec["LifeSpan"], system["LifeSpan"])
        self.assertLess(system["LifeSpan"], 1)
        self.assertGreater(spec["InitialVelocity"]["Pitch"]["Min"], 0)
        particle = spec["Particle"]
        self.assertEqual(particle["Animation"]["100"]["Opacity"], 0)
        with Image.open(COMMON / particle["Texture"]) as texture:
            self.assertEqual(texture.size, (particle["FrameSize"]["Width"], particle["FrameSize"]["Height"]))
            self.assertGreater(texture.getchannel("A").getextrema()[1], 140)
            self.assertTrue(all(0 < edge < 32 for edge in texture.getbbox()))

    def test_cannon_bursts_are_finite_and_distinct(self):
        base = RES / "Server/Particles/Infinite/Lattice"
        textures = set()
        for name in ("Trace", "Paint", "Impact"):
            system = read(base / ("Lattice_Cannon_" + name + ".particlesystem"))
            self.assertLess(system["LifeSpan"], 1)
            for entry in system["Spawners"]:
                spec = read(base / "Spawners" / (entry["SpawnerId"] + ".particlespawner"))
                self.assertLessEqual(spec["LifeSpan"], system["LifeSpan"])
                self.assertTrue(spec["SpawnBurst"])
                particle = spec["Particle"]
                self.assertTrue((COMMON / particle["Texture"]).is_file())
                self.assertEqual(particle["Animation"]["100"]["Opacity"], 0)
                if name != "Impact":
                    textures.add(particle["Texture"])
                    self.assertEqual(spec["TotalParticles"]["Max"], 1)
        self.assertEqual(len(textures), 2)

    def test_bearing_mesh_follows_all_angles(self):
        stat=read(RES/"Server/Entity/Stats/Lattice_Bearing.json")
        self.assertEqual((0,71,True),(stat["Min"],stat["Max"],stat["Shared"]))
        for k in ("Survey_Compass","Meteorite_Compass"):
            stack=item(k)
            states=stack["ItemAppearanceConditions"]["Lattice_Bearing"]
            self.assertEqual(len(states),71)
            base=mesh(stack["Model"])[0]
            self.assertEqual(base["name"],"Palm")
            fixed=index(base["children"])
            fixed.pop("Pointer")
            for step,d in enumerate(states,1):
                self.assertEqual(d["Condition"],[step,step])
                self.assertEqual(d["Texture"],stack["Texture"])
                dial=mesh(d["Model"])[0]
                self.assertEqual(dial["orientation"],base["orientation"])
                faces=index(dial["children"])
                needle=faces.pop("Pointer")
                self.assertEqual(faces,fixed)
                self.assertEqual(needle["orientation"],dict(zip("xyzw",quat("y",-5*step))))
                self.assertGreater(index(needle["children"])["Tip1"]["position"]["z"],0)

    def hand(self,data):
        origin=mesh(data["Model"])[0]
        self.assertEqual(origin["name"],"Origin_Item")
        self.assertEqual(list(origin["position"].values()),[0,0,0])
        self.assertEqual(list(origin["orientation"].values()),[0,0,0,1])
        palm=origin["children"][0]
        self.assertEqual(palm["name"],"Palm")
        # First-person Item idle, right arm, forearm, hand and attachment.
        import numpy as np
        frame=np.eye(3)
        for q in ((.00266,-.06099,-.04354,.99718),(-.383857,.25147,-.216391,.861737),
                  (-.34202,0,0,.939693),(-.110718,-.097372,-.06111,.987181),(.70711,0,0,.70711)):
            frame=frame@qmatrix(q)
        pos=frame@np.array([palm["position"][k] for k in "xyz"])
        rot=frame@qmatrix(tuple(palm["orientation"][k] for k in "xyzw"))
        return palm,pos,rot

    def test_handheld_screen_faces_viewer(self):
        for name in ("Wireless_Terminal","Wireless_Crafting_Terminal"):
            body,center,axes=self.hand(item(name))
            self.assertLess(axes[2,2],-.85)
            self.assertGreater(axes[1,1],.90)
            self.assertLess(abs(axes[1,0]),.18)
            self.assertGreater(center[1]-6*axes[1,1],1)
            self.assertLess(abs(center[1]-8*axes[1,1]),1.5)
            self.assertEqual(item(name)["PlayerAnimationsId"],"Item")
            panels=index(body["children"][0]["children"])
            self.assertTrue({"Battery","Handle1","Handle-1","Glass","Radio","BackGlass"}<=panels.keys())
            self.assertGreater(face(panels["Glass"],"z",1),face(panels["Gasket"],"z",1))

    def test_every_cable_has_a_separate_full_held_mesh(self):
        plain=("Glass_Cable","Smart_Cable","Smart_Dense_Cable","Covered_Cable","Covered_Dense_Cable","Power_Fibre")
        seen=set()
        for name in (*plain,*DYED_CABLES):
            data=item(name)
            self.assertNotEqual(data["Model"],data["BlockType"]["CustomModel"])
            self.assertTrue((COMMON/data["Texture"]).is_file())
            seen.add(data["Texture"])
            self.assertEqual(data["PlayerAnimationsId"],"Item")
            self.assertEqual(data["Interactions"]["Secondary"],"Block_Secondary")
            palm,center,axes=self.hand(data)
            self.assertGreater(axes[1,2],.8)
            self.assertGreater(center[1]+15*axes[1,2],18)
            self.assertLess(center[1]-15*axes[1,2],0)
            span=palm["children"][0]
            parts=index(span["children"])
            self.assertEqual(parts["Socket"]["position"]["y"]+span["position"]["y"],0)
            self.assertEqual(sum(k.startswith("Cap") for k in parts),2)
            self.assertTrue({"Cap4","Cap5","Link4","Link5"}<=parts.keys())
        self.assertEqual(len(seen),86)

    def test_screen_sockets_follow_only_connected_faces(self):
        for name in ("Terminal","Crafting_Terminal","Pattern_Terminal","Pattern_Access_Terminal",
                     "Conversion_Monitor","Storage_Monitor"):
            block=item(name)["BlockType"]
            base=index(mesh(block["CustomModel"]))
            self.assertIn("Stand",base)
            self.assertFalse(any(key.startswith("Port") for key in base))
            states=block["State"]["Definitions"]
            self.assertEqual(len(states),63)
            for mask in range(1,64):
                view=states["Port"+str(mask)]
                self.assertTrue((COMMON/view["CustomModelTexture"][0]["Texture"]).is_file())
                nodes=index(mesh(view["CustomModel"]))
                wanted={"Port"+str(i) for i in range(6) if mask & (1<<i)}
                self.assertEqual(nodes.keys()-base.keys(),wanted)
                for i,direction in enumerate(FACES):
                    if mask & (1<<i):
                        axis,sign=next((a,s) for a,s in zip("xyz",direction) if s)
                        parts=nodes["Port"+str(i)]["children"]
                        end=max(sign*face(n,axis,sign) for n in parts)
                        if i==0:
                            self.assertEqual(face(nodes["Foot"],"y",-1),0)
                            self.assertGreater(end,-2)
                        else:
                            self.assertAlmostEqual(end,32 if i==1 else 16)

    def test_hidden_shafts_on_all_world_arms(self):
        for name in ("Glass_Cable","Smart_Cable","Smart_Dense_Cable","Covered_Cable","Covered_Dense_Cable","Power_Fibre"):
            for mask in range(1,64):
                parts=index(mesh(BLOCKS+name+"_"+str(mask)+".blockymodel"))
                for i,v in enumerate(FACES):
                    if not mask & 1<<i: continue
                    axis,sign=next((c,s) for c,s in zip("xyz",v) if s)
                    sleeve=parts["Link"+str(i)]
                    rim=parts["Cap"+str(i)]
                    self.assertLess(face(sleeve,axis,sign)*sign,face(rim,axis,sign)*sign)
                    self.assertGreater(face(sleeve,axis,sign)*sign,face(rim,axis,-sign)*sign)

    def test_meter_bands_have_no_end_surfaces(self):
        for width in (8,32):
            for i,v in enumerate(FACES):
                panel=mesh(f"NPC/Infinite/Lattice/Lattice_Branches_{width}_{i}.blockymodel")[0]
                self.assertEqual(set(panel["position"].values()),{0})
                sides=panel["shape"]["textureLayout"]
                self.assertEqual(len(sides),4)
                self.assertFalse(set(sides).intersection((("top","bottom"),("front","back"),("left","right"))[i//2]))
                axis=next(a for a,s in zip("xyz",v) if s)
                distance=10.5 if width==32 else 9.5
                self.assertAlmostEqual(face(panel,axis,1)+distance,13.5,places=4)
                self.assertGreater(face(panel,axis,-1)+distance,7 if width==32 else 5)

    def test_crank_contact_reaches_the_charger(self):
        for sign in (-1,1):
            for state in ("","_Turning"):
                pin=index(mesh(BLOCKS+"Crank"+state+".blockymodel"))["Pin"+str(sign)]
                for mode in ("","_Charging","_Ready"):
                    contact=index(mesh(BLOCKS+"Charger"+mode+".blockymodel"))["Contact"+str(-sign)]
                    self.assertAlmostEqual(face(pin,"x",sign),sign*32+face(contact,"x",-sign),places=5)
                    for axis in "yz":
                        self.assertEqual(pin["position"][axis],contact["position"][axis])
                        self.assertEqual(pin["shape"]["settings"]["size"][axis],contact["shape"]["settings"]["size"][axis])

    def test_header_padding_both_themes(self):
        for name in ("Lattice_Guide","Lattice_Guide_Light"):
            body=(COMMON/f"UI/Custom/Pages/Infinite/{name}.ui").read_text(encoding="utf8")
            template=re.search(r"@Navigation = Button \{(.*?)\n\};",body,re.S)[1]
            top,height=map(int,re.search(r"Top: (\d+), Width: @W, Height: (\d+)",template).groups())
            self.assertGreaterEqual(min(top,38-top-height),5)
            self.assertEqual(re.findall(r"@Navigation #(\w+)",body),["Progress","Earlier","Later"])
