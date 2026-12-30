"""Run python tools/art/lattice.py to regenerate the Lattice assets and workbench recipes."""
import json
from pathlib import Path
import numpy as np

from infinite_art import anim, pixel as px
from infinite_art.states import visual_states
from infinite_art.model import Model, Node, quat, qmul, hitbox_json, save_png, write_json
from infinite_art.render import render_icon, render_preview
from lattice_catalog import CAPACITY, DEVICES, MATERIALS, PROCESSES, inputs, item, reachable
from lattice_models import cable, machine, material, MOUNTED, faceplate, terminal_ports, FACES, generator, box, cartridge, RACK_COLORS
from lattice_catalog import TERRAIN, GEAR, DYED_CABLES
import lattice_tools as tools
import lattice_flux as flux
import lattice_fittings as fittings
import lattice_lab as lab
import lattice_terrain as terrain
import lattice_ui

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "mods/lattice/src/main/resources"
COMMON = RES / "Common"
BLOCKS = "Blocks/Infinite/Lattice/"
ITEMS = "Items/Infinite/Lattice/"
HITBOX = RES / "Server/Item/Block/Hitboxes/Infinite/Lattice"
PREVIEWS = ROOT / "build/lattice-previews"


def compact(path, model):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(model, separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")


def chest_motion(opening):
    # Short lift, deceleration into the stop, then a faster return under gravity.
    keys = ([(0,0),(2,4),(5,22),(9,48),(13,64),(16,69),(18,70)] if opening else
            [(0,70),(2,69),(6,60),(10,40),(14,11),(16,0)])
    turn = [{"time":t,"delta":dict(zip("xyzw",anim.quat("x",-angle))),"interpolationType":"linear"}
            for t, angle in keys]
    return {"formatVersion":1,"duration":keys[-1][0],"holdLastKeyframe":opening,
            "nodeAnimations":{"Hinge":anim._track(orientation=turn)}}


def cell_reader_motion():
    frames=168
    def shuttle(span):
        keys=[anim._offset(t,(span*np.sin(2*np.pi*t/frames),0,0)) for t in range(0,frames+1,4)]
        return anim._track(position=keys)
    return {"formatVersion":1,"duration":frames,"holdLastKeyframe":False,
            "nodeAnimations":{"Cursor":shuttle(8.75),"Scanner":shuttle(7.75)}}


def generator_motion(name):
    def wave(frames, fn):
        return [anim._offset(t,tuple(round(float(b),4) for b in fn(t*2*np.pi/frames))) for t in range(0,frames,3)]
    if name=="Resonance_Generator":
        # Each fork pulses as the suspended prism crosses its centreline.
        motion=anim.spin(node="Suspension",frames=96)
        tracks=motion["nodeAnimations"]
        tracks["Suspension"]["position"]=wave(96,lambda a:(.23*np.sin(a),.6*np.sin(2*a),0))
        for side in (-1,1):
            tracks[f"Resonator{side}"]=anim._track(position=wave(96,lambda a:(0,4.55*side*np.cos(2*a),0)))
        return motion
    # Four independently breathing flames between the grate bars. The
    # sparks return behind the opaque burner before resurfacing at the bed.
    tracks={}
    for i in range(4):
        phase=i*1.73
        tracks[f"Flame{i}"]=anim._track(position=wave(72,lambda a:(
            0,1.3*np.sin(3*a+phase)+.6*np.sin(5*a-2*phase)+.25*np.cos(8*a+phase),0)))
        tracks[f"Heart{i}"]=anim._track(position=wave(72,lambda a:(
            0,.6*np.sin(3*a+phase-.4)+.37*np.cos(6*a+phase),0)))
        steps=[(0,0,-.7),(2,.15,0),(7,1.8,0),(12,4.35,0),(16,7,0),(18,7.5,-.7),(20,0,-.7)]
        delay=(0,36,18,51)[i]
        keys=[anim._offset(t+delay,(0,y,z)) for t,y,z in steps]
        if delay: keys.insert(0,anim._offset(0,(0,0,-.7)))
        tracks[f"Spark{i}"]=anim._track(position=keys)
    return {"formatVersion":1,"duration":72,"holdLastKeyframe":False,"nodeAnimations":tracks}


def assembler_motion():
    # Ease along the rails, settling at each row before a strip rises.
    def slide(keys,axis):
        return anim._track(position=[anim._offset(t,(0,v if axis=="y" else 0,v if axis=="z" else 0)) for t,v in keys])
    path=slide([(0,0),(5,0),(7,.7),(10,4.3),(12,5),(17,5),(19,5.7),(22,9.3),(24,10),
                (31,10),(34,8.9),(38,5),(42,1.1),(45,0),(48,0)],"z")
    motion={k:path for k in ("Bridge","Slider-1","Slider1")}
    for i in range(3):
        for part in ("Servo","Trace","Tip","Collar","Lens","Stream"):
            motion[f"{part}{i}"]=path
        t=1+12*i
        rise=slide([(0,0),(t,0),(t+4,1.5),(35,1.5),(39,1.25),(43,.25),(45,0),(48,0)],"y")
        for k in range(3):
            for part in ("Product","Contact"):
                motion[f"{part}{k}_{i}"]=rise
    return {"formatVersion":1,"duration":48,"holdLastKeyframe":False,"nodeAnimations":motion}


def io_motion(unload):
    # The six windows sweep towards the cable on unload and back on fill.
    def slide(keys):
        return anim._track(position=[anim._offset(t,(0,0,z)) for t,z in keys])
    motion=slide([(0,0),(5,0),(10,-.45),(16,-1.65),(21,-2),(31,-2),(36,-1.65),(42,-.45),(47,0),(48,0)])
    tracks={"Reader"+part:motion for part in ("","Grip","Latch","Eye")}
    for i in range(6):
        t=3+5*(i if unload else 5-i)
        tracks["Scan"+str(i)]=slide([(0,0),(t,0),(t+2,.5),(t+12,.5),(t+14,0),(48,0)])
    return {"formatVersion":1,"duration":48,"holdLastKeyframe":False,"nodeAnimations":tracks}


def radio_motion():
    # The pulse rises from the display to the two aerials. Both collars
    # travel down inside their sockets before the next sweep begins.
    tracks={}
    for i in range(3):
        delay=8*i
        keys=[(0,0),(delay+3,0),(delay+7,1),(delay+28,1),(delay+32,0),(96,0)]
        tracks["Ping"+str(i)]=anim._track(position=[anim._offset(t,(0,0,z)) for t,z in keys])
    for sign in (-1,1):
        keys=[(0,0),(22,0),(27,1.7),(37,6.8),(41,7.4),(45,6.8),(55,1.7),(60,0),(96,0)]
        tracks[f"Pulse{sign}"]=anim._track(position=[anim._offset(t,(0,y,0)) for t,y in keys])
    return {"formatVersion":1,"duration":96,"holdLastKeyframe":False,"nodeAnimations":tracks}


def charger_motion():
    # Keep the tip of the suspended crystal clear of both induction rings.
    motion=anim.spin(node="FieldRotor",frames=72)
    motion["nodeAnimations"]["FieldRotor"]["position"]=[
        anim._offset(i*6,(0,round(.68*np.sin(i*np.pi/6),4),0)) for i in range(12)]
    return motion


def growth_motion():
    # A travelling field lifts each coil in turn. The 2-unit clearance
    # between wafers accommodates the complete stroke without contact.
    def lift(keys):
        return anim._track(position=[anim._offset(t,(0,h,0)) for t,h in keys])
    tracks={}
    for i in range(4):
        # The top wafer rests against the upper ring. Recoil into the gap below.
        wave=lift([(5*i+t,h if i<3 else -.5*h) for t,h in [(0,0),(2,.2),(5,1.14),(7,1.35),(9,.96),(12,.13),(14,0)]])
        for node in ("Seat","Coil","Core"):
            tracks[node+str(i)]=wave
        for edge,delay in (("Sweep",0),("Wake",3)):
            tracks[edge+str(i)]=lift([(delay+t,h) for t,h in [(0,0),(3,2.3),(23,26.3),(26,28)]])
    return {"formatVersion":1,"duration":30,"holdLastKeyframe":False,"nodeAnimations":tracks}


def press_motion():
    # The sled retracts three units under the stamp. It stays locked until
    # the head clears the chip again. Contact is at frame 24 of 48 (60 Hz).
    def move(keys, axis):
        return anim._track(position=[anim._offset(frame, (0, v, 0) if axis == 'y' else (0, 0, v))
                                     for frame, v in keys])
    slide = move([(0,0),(2,-.25),(7,-2.75),(9,-3),(37,-3),(39,-2.75),(45,-.25),(48,0)],'z')
    ram = move([(0,0),(10,0),(13,-.15),(17,-.65),(21,-1.6),(23,-1.95),(24,-2),
                (27,-2),(29,-1.8),(34,-.25),(37,0),(48,0)],'y')
    tracks = {label:slide for label in ('Sled','Board','Chip','Handle','PullTab','ClaspL','ClaspR')}
    tracks.update({label:ram for label in ('Ram','Stamp','PressLight')})
    return {"formatVersion":1,"duration":48,"holdLastKeyframe":False,"nodeAnimations":tracks}


def properties(name, block, bill, count, stack):
    key = item(name)
    data = {
        "TranslationProperties": {"Name": f"lattice.items.{key}.name", "Description": f"lattice.items.{key}.description"},
        "Categories": ["Infinite.Machines" if block else "Infinite.Materials"],
        "Icon": f"Icons/ItemsGenerated/{key}.png",
        "IconProperties": {"Scale": .58823 if block else 1, "Rotation": [22.5,45,22.5],
                           "Translation": [0,-14 if block else -3]},
        "MaxStack": stack,
        "PlayerAnimationsId": "Block" if block else "Item"
    }
    if bill:
        data["Recipe"] = {"Input": inputs(bill), "OutputQuantity": count, "BenchRequirement": [
            {"Type": "Crafting", "Id":"Workbench", "Categories":["Workbench_Tinkering"]}]}
    if not block:
        data.update(Model=ITEMS+name+".blockymodel", Texture=ITEMS+name+".png",
                    ItemSoundSetId="ISS_Items_Ingots", Tags={"Type":["Ingredient"]}, DropOnDeath=True)
        if name in ("Index_Entry","Unavailable_Entry"):
            data.pop("Categories")
            data.pop("Tags")
            data["DropOnDeath"]=False
        if name.startswith("Lab_"):
            data.update(Categories=["Infinite.Tools"],Quality="Rare",DropOnDeath=False)
            data.pop("Tags",None)
            data["Interactions"]={button:{"RequireNewClick":True,"Interactions":[{"Type":"LatticeLabUse"}]}
                                  for button in ("Primary","Secondary")}
        if name in GEAR:
            tools.equipment(name,data)
        if name=="Network_Tool":
            data["Utility"]={"Compatible":True,"Usable":True}
            data["Interactions"]={
                "Primary":{"RequireNewClick":True,"Interactions":[{"Type":"Infinite_Wrench","Turn":True}]},
                "Secondary":{"RequireNewClick":True,"Interactions":[{"Type":"Infinite_WrenchRay","Failed":{"Type":"Infinite_Wrench"}}]},
                "Ability1":{"RequireNewClick":True,"Interactions":[{"Type":"LatticeHandheld"}]}}
        if name.startswith("Facade") or name in ("Cable_Anchor","Encoded_Pattern","Processing_Pattern","Smithing_Pattern","Stonecutting_Pattern"):
            data["Interactions"]={"Secondary":{"RequireNewClick":True,"Interactions":[{"Type":"LatticeHandheld"}]}}
        if name=="Memory_Card" or name.startswith("Memory_Card_"):
            data["Interactions"]={button:{"RequireNewClick":True,"Interactions":[{"Type":"LatticeHandheld"}]}
                                  for button in ("Primary","Secondary")}
        if name in tools.POWERED:
            data.update(Categories=["Infinite.Tools"], Quality="Rare")
            data.pop("Tags",None)
            data["Interactions"] = {button:{"RequireNewClick":True,"Interactions":[{"Type":"LatticeHandheld"}]}
                                    for button in ("Primary","Secondary")}
            if name=="Colour_Applicator":
                data["Utility"]={"Compatible":True}
            if name in ("Matter_Cannon","Colour_Applicator"):
                data["Interactions"]["Ability1"]={"RequireNewClick":True,"Interactions":[{"Type":"LatticeHandheld"}]}
        if name.endswith("_Knife") or name.startswith(("Item_Cell_","Fluid_Cell_","Portable_")) or name.endswith("_Terminal") or name in ("Survey_Compass","Meteorite_Compass","Guide"):
            data["Interactions"] = {"Secondary":{"RequireNewClick":True,"Interactions":[{"Type":"LatticeHandheld"}]}}
        return data
    components = {"LatticeDevice":{"Kind":name}}
    if name in ("Import_Bus","Export_Bus"):
        components["LatticeDevice"]["AdaptiveTransfers"] = True
    if name == "Pattern_Provider":
        components["LatticeDevice"]["Unfiltered"] = True
        components["LatticeDevice"]["Access"] = 1
    if name == "Interface":
        components["LatticeDevice"]["Mode"] = 2
    if name == "IO_Port":
        components["LatticeDevice"]["Access"] = 1
        components["LatticeDevice"]["TransferWhenFull"] = True
        components["LatticeDevice"]["SidedCells"] = True
        components["LatticeDevice"]["Eject"] = True
    if name == "Cell_Chest":
        components["LatticeDevice"]["Mode"] = 2
    if name in CAPACITY:
        components["LatticeEnergy"] = {"Capacity":CAPACITY[name]}
    tags = []
    if name in ("Quantum_Link","Charger","Inscriber","Assembler","Cell_Chest","Interface","Vibration_Chamber","IO_Port","Spatial_IO_Port","Condenser"):
        tags.append("ItemPort")
    if name in ("Interface","Cell_Chest","Condenser"):
        tags.append("FluidPort")
    if name in CAPACITY:
        tags.append("Energy")
    if tags:
        data["Tags"] = {"Infinite":tags}
    data["BlockType"] = {
        "Material":"Solid", "DrawType":"Model", "Opacity":"Transparent",
        "CustomModel": BLOCKS+name+".blockymodel", "CustomModelTexture":[{"Texture":BLOCKS+name+".png","Weight":1}],
        "BlockSoundSetId":"Metal", "BlockParticleSetId":"Metal", "ParticleColor":"#d6d8da",
        "Gathering":{"Breaking":{"GatherType":"Benches"}}, "BlockEntity":{"Components":components},
        "InteractionHint":"lattice.interactionHints.console",
        "Interactions":{"Use":{"RequireNewClick":True,"Interactions":[{"Type":"OpenCustomUI","Page":{"Id":"LatticeConsole"}}]}}
    }
    if (name in ("Charger","Crank","Cell_Chest","Storage_Monitor","Conversion_Monitor","Crafting_Unit","Crafting_Accelerator","Crafting_Monitor")
            or name.startswith("Crafting_Storage_") or name.endswith(("_Cable","_Tunnel"))):
        data["BlockType"]["Interactions"]["Use"]["Interactions"]=[{"Type":"LatticeFaceUse"}]
    if not name.endswith("_Cable") and name != "Power_Fibre":
        data["BlockType"]["VariantRotation"] = "NESW"
    block=data["BlockType"]
    if name=="Paint":
        for key in ("BlockEntity","VariantRotation","Interactions","InteractionHint"):
            block.pop(key,None)
        block.update(Material="Empty",HitboxType="Lattice_Paint",InteractionHitboxType="Lattice_Paint",
                     # The layer checks every painted face. The default support checks only the newest one.
                     Support={},BlockEntity={"Components":{"LatticePaintLayer":{}}},
                     Gathering={"Breaking":{"GatherType":"Benches","DropList":"Empty"}})
        write_json(HITBOX / "Lattice_Paint.json",hitbox_json([((-11,0,-11),(11,1,11))]))
    elif name in TERRAIN:
        terrain.properties(name,data)
    elif name.endswith("Sky_Stone_Chest"):
        block.update(BlockEntity={"Components":{"ItemContainerBlock":{"Capacity":36}}},
                     InteractionHint="server.interactionHints.openContainer", Interactions={"Use":"Open_Container"})
        states={}
        for verb in ("Open","Close"):
            path=BLOCKS+"Sky_Chest_"+verb+".blockyanim"
            compact(COMMON/path,chest_motion(verb=="Open"))
            states[verb+"Window"]={"InteractionSoundEventId":"SFX_Chest_Wooden_"+verb,
                                   "CustomModelAnimation":path,"Looping":False}
        block["State"]={"Definitions":states}
        data["Tags"]={"Infinite":["ItemPort"]}
    elif name=="Sky_Stone_Tank":
        block["BlockEntity"]={"Components":{"LatticeSkyTank":{}}}
        block["Interactions"]["Use"]["Interactions"]=[{"Type":"LatticeTankUse"}]
        data["Tags"]={"Infinite":["FluidPort","ItemPort"]}
    elif name in fittings.MEDIA:
        # Tuning never replaces the block entity or converts the physical drop.
        def housing(kind):
            return {"CustomModel":BLOCKS+kind+".blockymodel",
                    "CustomModelTexture":[{"Texture":BLOCKS+kind+".png","Weight":1}]}
        states={"Tuned_"+kind:housing(kind) for kind in fittings.MEDIA if kind!=name}
        for kind in fittings.MEDIA:
            for role in ("Send","Receive","Clash"):
                key=role+"_"+kind
                states[key]=housing(key)
                if role!="Clash":
                    states[key].update(CustomModelAnimation=BLOCKS+"Tunnel_"+role+".blockyanim",Looping=True)
        for i in range(1,16):
            states["Glow"+str(i)]={**states["Receive_Light_Tunnel"],"Light":{"Color":"#"+format(i,"x")*3}}
        block["State"]={"Definitions":states}
    return data


def outline(name):
    if name=="Crafting_Monitor":
        return [((-13,0,-8.5),(13,2,8.5)),((-6,2,-7),(6,2.75,-1)),
                ((-3.5,2.75,-6),(3.5,16.5,-1.5)),((-5.5,15,-5.5),(5.5,20.25,-1.5)),
                ((-16,9.5,-1.5),(16,16,5.75)),((-16,16,-3),(16,23,4.5)),
                ((-16,23,-4.5),(16,30.5,3))]
    if name.startswith("Lab_"):
        return lab.hull(name)
    if name in flux.MACHINES:
        return flux.hull(name)
    if name in TERRAIN:
        return terrain.pieces(name)
    if name.endswith("Sky_Stone_Chest"):
        return [((-14,0,-13),(14,21,13)),((-15,21,-10),(15,27,14)),((-13,27,-5),(13,29,11)),
                ((-3,16,13),(3,24,15.5)),((-16,11,-5.5),(-14,15,5.5)),((14,11,-5.5),(16,15,5.5)),
                ((-14,3,13),(-10,9,15)),((10,3,13),(14,9,15)),
                ((-12,14,-15),(-8,21,-13)),((8,14,-15),(12,21,-13))]
    if name=="Sky_Stone_Tank":
        return [((-15,0,-15),(15,4,15)),((-14,4,-14),(14,28,14)),((-15,28,-15),(15,32,15))]
    if name=="Spatial_Pylon":
        return terrain.pylon("Y",0,"Dark")[1]
    if name=="Growth_Accelerator":
        return terrain.accelerator_hull()
    if name=="Light_Detector":
        return [((-11,0,-11),(11,4,11)),((-10,4,-10),(10,9,10))]
    # Fit both aiming and collision to the cutouts. Coordinates are model units.
    if name=="IO_Port":
        return [((-16,0,-16),(16,7,16)),((-16,25,-16),(16,32,16)),
                ((-16,7,-16),(16,25,7.25)),((-16,7,7.25),(-9.25,25,16)),
                ((9.25,7,7.25),(16,25,16)),((-9.25,13,7.25),(9.25,19,16)),
                ((-9,8.25,7.25),(9,11.75,15.75)),((-9,20.25,7.25),(9,23.75,15.75))]
    if name.endswith("Energy_Cell"):
        return [((-16,0,-16),(16,3,16)),((-16,29,-16),(16,32,16)),
                ((-16,3,-16),(-13,29,16)),((13,3,-16),(16,29,16)),
                ((-13,3,-16),(13,29,4))]+[((x-2.6,3,6.4),(x+2.6,29,12)) for x in (-9,-3,3,9)]
    if name in ("Charger","Inscriber","Assembler","Vibration_Chamber","Resonance_Generator"):
        end = -3 if name == "Charger" else 5
        out = [((-16,0,-16),(16,4,16)), ((-16,26,-16),(16,32,16)),
               ((-13,4,-16),(13,26,-4)), ((-16,4,-16),(-13,26,end)), ((13,4,-16),(16,26,end))]
        for x in (-16,13):
            for y in (4,23):
                nose=end+(6 if name=="Charger" else 4)
                out.append(((x,y,end),(x+3,y+3,nose)))
                lip=4 if y==4 else 25
                out.append(((x,lip,nose),(x+3,lip+1,nose+2)))
        if name=="Assembler":
            return out + [((-12,4,-4),(12,10.5,16)),((-11.5,15,-1.5),(11.5,22.25,13.25)),
                          ((-12,20.5,-4),(-9,26,15)),((9,20.5,-4),(12,26,15)),
                          ((-12.5,5,-4),(-10.5,21,-1)),((10.5,5,-4),(12.5,21,-1))]
        if name=="Vibration_Chamber":
            return out + [((-10,4,-4),(10,22,13)),((-8,22,9),(8,22.5,13)),
                          ((-11,22,-4),(-7,25,7)),((7,22,-4),(11,25,7))]
        if name=="Resonance_Generator":
            return out + [((-12,4,-3.5),(-6,8,9.5)),((6,4,-3.5),(12,8,9.5)),
                          ((-11.5,8,-2.5),(-6.5,9,8.5)),((6.5,8,-2.5),(11.5,9,8.5)),
                          ((-5,4,-.5),(5,7,8.5)),((-3,7,1),(3,8,7)),
                          ((-11,9,1),(-6,24,7)),((6,9,1),(11,24,7)),
                          ((-4,8.4,0),(4,21.6,8)),((-5,22,-1),(5,26,9)),
                          ((-10,10,7),(-8,21,7.5)),((8,10,7),(10,21,7.5))]
        if name=="Charger":
            return out + [((-10,4,-4),(10,6,14)), ((-10,24,-4),(10,26,14)), ((-4,7,1),(4,23,9)),
                          ((-16,11.5,-3),(-12.2,20.5,4.5)),((12.2,11.5,-3),(16,20.5,4.5))]
        return out + [((-11,4,-4),(11,8,16)), ((-6,8,1),(6,10,13)), ((-6,18,-2),(6,26,10)),
                      ((-4,12,0),(4,18,8)), ((-11,8,-2),(-9,26,0)), ((9,8,-2),(11,26,0))]
    if name in ("Crank","Wireless_Access_Point"):
        out = [((-15,0,-12),(15,4,13)), ((-11,4,-9),(11,22,8)), ((-9,4,-16),(9,20,-9)),
               ((-16,11,-5),(-11,21,5)), ((11,11,-5),(16,21,5))]
        if name=="Crank":
            return out + [((-7,7,8),(7,21,14)), ((-7,18,12),(-1,24.2,16))]
        out[0]=((-15,0,-12.5),(15,4,13.5))
        out[1]=((-11.5,4,-9),(11.5,22,8))
        return out + [((-9,22,-6),(-5,32,-2)), ((5,22,-6),(9,32,-2)), ((-9,6,8),(9,18,9))]
    return []


def save_variant(path,model):
    compact(COMMON/(path+".blockymodel"),model.to_json())
    save_png(model.texture,COMMON/(path+".png"))


def carry_cable(name,base,data):
    # Keep the item origin at the hand. Pitch the span itself up from the
    # grip so the near ferrule sits below the fingers and the far one above.
    trim=tools.pigment(DYED_CABLES[name][1]) if name in DYED_CABLES else px.PEARL
    section=Node("Span",(0,-16,0),children=cable(base,48,trim)[0])
    pose=qmul(quat("x",-72),quat("z",20))
    grip=Node("Palm",(0,8,3),rot=pose,children=[section])
    model=Model([Node("Origin_Item",children=[grip])])
    model.pack()
    path=ITEMS+"Carry/"+base+".blockymodel"
    compact(COMMON/path,model.to_json())
    paint=ITEMS+"Carry/"+name+".png"
    prop_texture(model,paint)
    data.update(Model=path,Texture=paint,PlayerAnimationsId="Item")
    # Item supplies the primary action only. Restore the native use/drag/
    # place chain so Creative tools and ordinary stack payment still apply.
    data.setdefault("Interactions",{})["Secondary"]="Block_Secondary"


def carry_tool(name,model,data):
    dial=name.endswith("_Compass")
    if dial:
        grip=Node("Palm",(2,5,0),rot=qmul(quat("y",-45),quat("x",-17)),children=model.nodes)
    else:
        # The root is the attachment frame. Turn the display within that
        # frame so its glass faces the eye and its bottom edge meets the grip.
        panel=Node("Panel",(0,-9,0),children=model.nodes)
        pose=qmul(quat("y",168),qmul(quat("x",-33),quat("z",-21)))
        screen=Node("Palm",(2,10,2),rot=pose,children=[panel])
        grip=Node("Origin_Item",children=[screen])
    held=Model([grip])
    held.pack()
    root=ITEMS+name
    prop_texture(held,root+".png")
    compact(COMMON/(root+".blockymodel"),held.to_json())
    if not dial:return
    write_json(RES/"Server/Entity/Stats/Lattice_Bearing.json",
               dict(InitialValue=0,Min=0,Max=71,Shared=True,IgnoreInvulnerability=True))
    states=[]
    mesh=held.to_json()
    pointer=next(n for n in mesh["nodes"][0]["children"] if n["name"]=="Pointer")
    for i in range(1,72):
        pointer["orientation"]=dict(zip("xyzw",quat("y",-i*5)))
        path=f"{ITEMS}Bearing/{name}_{i}.blockymodel"
        compact(COMMON/path,mesh)
        states.append(dict(Condition=[i,i],Texture=root+".png",Model=path))
    data["ItemAppearanceConditions"]={"Lattice_Bearing":states}


def display_states(name,block):
    # Retain the icon and disconnected mesh. All plugged states share a
    # texture per terminal and contain only the connected local directions.
    model=Model(machine(name)+terminal_ports())
    model.pack()
    lo,hi=model.bounds()
    assert np.all(lo>=np.array([-16,0,-16])-.01) and np.all(hi<=np.array([16,32,16])+.01)
    atlas=model.to_json()
    texture=BLOCKS+name+"_Ports.png"
    save_png(model.texture,COMMON/texture)
    states={}
    for mask in range(1,64):
        prefix=BLOCKS+"Display/Join"+str(mask)
        variant=dict(atlas,nodes=[n for n in atlas["nodes"] if not n["name"].startswith("Port") or mask&(1<<int(n["name"][4:]))])
        path=COMMON/(prefix+".blockymodel")
        if name=="Terminal" or not path.exists():
            compact(path,variant)
        else:
            assert json.loads(path.read_text())==variant,(name,mask)
        states["Port"+str(mask)]={"CustomModel":prefix+".blockymodel",
                                 "CustomModelTexture":[{"Texture":texture,"Weight":1}]}
    block["State"]={"Definitions":states}


def geometry(name, data):
    block = data.get("BlockType")
    path = BLOCKS if block else ITEMS
    if name.endswith("_Cable") or name == "Power_Fibre":
        model = connected(name, block)
        carry_cable(name,name,data)
    else:
        if name=="Cable_Anchor" or name.startswith("Facade"):
            model=Model(flux.face(name))
        elif name in flux.MACHINES or name=="Entangled_Singularity":
            model=Model(flux.mesh(name))
            if name in flux.PANELS:
                flux.panel_states(name,block,BLOCKS,save_variant)
            elif name in ("Quantum_Ring","Quantum_Link"):
                states={}
                for phase,colour in (("Powered","#024"),("Primed","#305"),("Linked","#056"),("Conflict","#510")):
                    if phase=="Primed" and name=="Quantum_Ring": continue
                    prefix=BLOCKS+name+"_"+phase
                    variant=Model(flux.mesh(name,phase))
                    variant.pack()
                    save_variant(prefix,variant)
                    states[phase]={"CustomModel":prefix+".blockymodel",
                                   "CustomModelTexture":[{"Texture":prefix+".png","Weight":1}],
                                   "Light":{"Color":colour}}
                if name=="Quantum_Link":
                    path_motion=BLOCKS+"Quantum_Link_Orbit.blockyanim"
                    compact(COMMON/path_motion,anim.turns({"Outer":("y",1),"Inner":("x",-2)},frames=168))
                    states["Linked"].update(CustomModelAnimation=path_motion,Looping=True)
                block["State"]={"Definitions":states}
            elif name=="Pulse_Charge":
                prefix=BLOCKS+name+"_Armed"
                primed=Model(flux.mesh(name,"Armed"))
                primed.pack()
                save_variant(prefix,primed)
                hot={"CustomModel":prefix+".blockymodel","CustomModelTexture":[{"Texture":prefix+".png","Weight":1}],
                     "Light":{"Color":"#a52"}}
                block["ExplosionReactionState"]="Struck"
                block["State"]={"Definitions":{"Armed":hot,"Struck":hot,"Fuse":{"Light":{"Color":"#421"}}}}
        elif name in ("Energy_Cell","Dense_Energy_Cell"):
            model=Model(machine(name,0))
            states={}
            for charge in range(1,5):
                variant=Model(machine(name,charge))
                variant.pack()
                prefix=BLOCKS+name+"_Charge"+str(charge)
                save_variant(prefix,variant)
                states["Charge"+str(charge)]={"CustomModel":prefix+".blockymodel",
                    "CustomModelTexture":[{"Texture":prefix+".png","Weight":1}]}
            block["State"]={"Definitions":states}
        elif name.endswith("_Emitter"):
            model=Model(machine(name,field="Dark"))
            variant=Model(machine(name,field="Active"))
            variant.pack()
            path_id=BLOCKS+name+"_Active"
            save_variant(path_id,variant)
            block["State"]={"Definitions":{"Active":{
                "CustomModel":path_id+".blockymodel","CustomModelTexture":[{"Texture":path_id+".png","Weight":1}],
                "Light":{"Color":"#542" if name=="Energy_Emitter" else "#045"}}}}
        elif name=="Crank":
            model=Model(machine(name,field="Dark"))
            variant=Model(machine(name,field="Turning"))
            variant.pack()
            path_id=BLOCKS+name+"_Turning"
            save_variant(path_id,variant)
            # Ease away from the detent, sweep and brake before returning.
            angles=(0,-7,-28,-66,-118,-180,-242,-294,-332,-353,-360)
            keys=[{"time":3*i,"delta":dict(zip("xyzw",anim.quat("z",a))),"interpolationType":"linear"}
                  for i,a in enumerate(angles)]
            compact(COMMON/(path_id+".blockyanim"),{"formatVersion":1,"duration":30,"holdLastKeyframe":False,
                "nodeAnimations":{"Wheel":anim._track(orientation=keys)}})
            block["State"]={"Definitions":{"Turning":{
                "CustomModel":path_id+".blockymodel","CustomModelTexture":[{"Texture":path_id+".png","Weight":1}],
                "CustomModelAnimation":path_id+".blockyanim","Looping":True,"Light":{"Color":"#045"}}}}
        elif name == "Charger":
            model=Model(machine(name,field="Idle"))
            states={}
            for field,light in [("Charging","#058"),("Ready","#052")]:
                prefix=BLOCKS+name+"_"+field
                variant=Model(machine(name,field=field))
                variant.pack()
                save_variant(prefix,variant)
                states[field]={"CustomModel":prefix+".blockymodel",
                               "CustomModelTexture":[{"Texture":prefix+".png","Weight":1}],
                               "Light":{"Color":light}}
            motion=BLOCKS+name+"_Charging.blockyanim"
            compact(COMMON/motion,charger_motion())
            states["Charging"].update(CustomModelAnimation=motion,Looping=True,
                                      AmbientSoundEventId="SFX_Lattice_Charger_Coil")
            block["State"]={"Definitions":states}
        elif name == "Inscriber":
            model=Model(machine(name))
            stroke=BLOCKS+"Inscriber_Press.blockyanim"
            compact(COMMON/stroke,press_motion())
            block["State"]={"Definitions":{"Pressing":{
                "CustomModelAnimation":stroke,"Looping":False,"CustomModelAnimationSpeed":1}}}
        elif name in ("Vibration_Chamber","Resonance_Generator"):
            model=Model(generator(name))
            running=Model(generator(name,True))
            running.pack()
            hot=BLOCKS+name+"_Producing"
            save_variant(hot,running)
            colour="#075" if name=="Resonance_Generator" else "#952"
            motion=hot+".blockyanim"
            compact(COMMON/motion,generator_motion(name))
            block["State"]={"Definitions":{"Producing":{
                "CustomModel":hot+".blockymodel","CustomModelTexture":[{"Texture":hot+".png","Weight":1}],
                "CustomModelAnimation":motion,"Looping":True,"CustomModelAnimationSpeed":1,
                "Light":{"Color":colour}}}}
            render_preview(running,384,-25,16,background="#D8D9DF").save(PREVIEWS/(name+"_Producing.png"))
        elif name.startswith("Lab_"):
            model=Model(lab.mesh(name))
        elif name in tools.POWERED:
            model=Model(tools.powered(name))
        elif "Paintball_" in name or name=="Solvent":
            model=Model(tools.paintball(name))
        elif name=="Paint":
            model=paint_model(block)
        elif name in GEAR:
            model = Model(tools.mesh(name))
        elif name in TERRAIN:
            model = Model(terrain.mesh(name))
        elif name.endswith("Sky_Stone_Chest"):
            model = Model(terrain.chest(name))
            raised=Model(terrain.chest(name,70))
            raised.pack()
            render_preview(raised,384,-23,24,background="#D8D9DF").save(PREVIEWS/(name+"_Open.png"))
        elif name == "Sky_Stone_Tank":
            model = Model(terrain.tank())
            states={}
            for i in range(1,5):
                prefix=BLOCKS+name+"_"+str(i)
                variant=Model(terrain.tank(i))
                variant.pack()
                compact(COMMON/(prefix+".blockymodel"),variant.to_json())
                save_png(variant.texture,COMMON/(prefix+".png"))
                states["Level"+str(i)]={"CustomModel":prefix+".blockymodel",
                                        "CustomModelTexture":[{"Texture":prefix+".png","Weight":1}]}
            block["State"]={"Definitions":states}
        elif name=="Cell_Chest":
            model=Model(machine(name,field="Dark"))
            shared=BLOCKS+name+"_Online"
            compact(COMMON/(shared+".blockyanim"),cell_reader_motion())
            states={}
            for i,colour in enumerate(["Default",*tools.PALETTE]):
                variant=Model(machine(name,field="Online",**({"accent":tools.pigment(colour)} if i else {})))
                variant.pack()
                skin=shared if not i else BLOCKS+name+"_"+colour
                if i:
                    assert variant.to_json()==shape,colour
                    save_png(variant.texture,COMMON/(skin+".png"))
                else:
                    shape=variant.to_json()
                    save_variant(shared,variant)
                rgb=bytes.fromhex(tools.PALETTE[colour][0]) if i else bytes((16,199,236))
                shade="#"+"".join(format(int(v*5/max(rgb)),"x") for v in rgb)
                states["Lit"+str(i)]={"CustomModel":shared+".blockymodel",
                    "CustomModelTexture":[{"Texture":skin+".png","Weight":1}],
                    "CustomModelAnimation":shared+".blockyanim","Looping":True,"Light":{"Color":shade}}
            block["State"]={"Definitions":states}
        elif name=="Crafting_Monitor":
            model=Model(machine(name,field="Dark"))
            states={}
            for phase in ("Connected","Waiting","Returning",*(f"Work{i}" for i in range(8))):
                variant=Model(machine(name,field=phase))
                variant.pack()
                path_id=BLOCKS+name+"_"+phase
                save_variant(path_id,variant)
                tint={"Connected":"#012","Waiting":"#420","Returning":"#042"}.get(phase,"#045")
                states[phase]={"CustomModel":path_id+".blockymodel",
                               "CustomModelTexture":[{"Texture":path_id+".png","Weight":1}],
                               "Light":{"Color":tint}}
            # Reuse the uncoloured mesh at each step so the lamp sequence
            # and progress segments stay independent of the painted rails.
            for phase in ("Dark",*list(states)):
                shape=Model(machine(name,field=phase))
                shape.pack()
                path_id=BLOCKS+name+("_"+phase if phase!="Dark" else "")
                for i,colour in enumerate(tools.PALETTE,1):
                    variant=Model(machine(name,field=phase,accent=tools.pigment(colour)))
                    variant.pack()
                    assert shape.to_json()==variant.to_json(),(phase,colour)
                    skin=path_id+"_"+colour+".png"
                    save_png(variant.texture,COMMON/skin)
                    painted={**states.get(phase,{}),"CustomModel":path_id+".blockymodel",
                             "CustomModelTexture":[{"Texture":skin,"Weight":1}]}
                    if phase=="Connected" or phase.startswith("Work"):
                        rgb=bytes.fromhex(tools.PALETTE[colour][0])
                        painted["Light"]={"Color":"#"+"".join(format(int(v*5/max(rgb)),"x") for v in rgb)}
                    states[phase+"_"+str(i)]=painted
            block["State"]={"Definitions":states}
        elif name=="Assembler":
            model=Model(machine(name,field="Dark"))
            states={}
            for phase,light in (("Online","#023"),("Stalled","#420"),("Ready","#052"),("Printing","#068")):
                variant=Model(machine(name,field=phase))
                variant.pack()
                path_id=BLOCKS+name+"_"+phase
                save_variant(path_id,variant)
                state={"CustomModel":path_id+".blockymodel","CustomModelTexture":[{"Texture":path_id+".png","Weight":1}],
                       "Light":{"Color":light}}
                if phase=="Printing":
                    compact(COMMON/(path_id+".blockyanim"),assembler_motion())
                    state.update(CustomModelAnimation=path_id+".blockyanim",Looping=True)
                states[phase]=state
            block["State"]={"Definitions":states}
        elif name=="IO_Port":
            model=Model(machine(name,field="Dark"))
            states={}
            for phase,light in (("Online","#023"),("Waiting","#420"),("Finished","#052"),("Unload","#058"),("Fill","#426")):
                variant=Model(machine(name,field=phase))
                variant.pack()
                path_id=BLOCKS+name+"_"+phase
                save_variant(path_id,variant)
                state={"CustomModel":path_id+".blockymodel","CustomModelTexture":[{"Texture":path_id+".png","Weight":1}],
                       "Light":{"Color":light}}
                if phase in ("Unload","Fill"):
                    compact(COMMON/(path_id+".blockyanim"),io_motion(phase=="Unload"))
                    state.update(CustomModelAnimation=path_id+".blockyanim",Looping=True)
                states[phase]=state
            block["State"]={"Definitions":states}
        elif name=="Wireless_Access_Point":
            model=Model(machine(name,field="Dark"))
            states={}
            for phase,light in (("Waiting","#420"),("Broadcast","#056")):
                variant=Model(machine(name,field=phase))
                variant.pack()
                path_id=BLOCKS+name+"_"+phase
                save_variant(path_id,variant)
                state={"CustomModel":path_id+".blockymodel","CustomModelTexture":[{"Texture":path_id+".png","Weight":1}],
                       "Light":{"Color":light}}
                if phase=="Broadcast":
                    compact(COMMON/(path_id+".blockyanim"),radio_motion())
                    state.update(CustomModelAnimation=path_id+".blockyanim",Looping=True)
                states[phase]=state
            block["State"]={"Definitions":states}
        elif name=="Spatial_Pylon":
            model=Model(terrain.pylon("Y",0,"Dark")[0])
            states={}
            for axis in "YXZ":
                for ends in range(0 if axis=="Y" else 1,4):
                    shape=f"Lattice_Pylon{axis}{ends}"
                    for phase,colour in (("Dark",None),("Waiting","#420"),("Ready","#045")):
                        if not ends and phase!="Waiting": continue
                        parts,bounds=terrain.pylon(axis,ends,phase)
                        if phase=="Dark" or ends==0:
                            write_json(HITBOX/(shape+".json"),hitbox_json(bounds))
                        label=f"{phase}{axis}{ends}"
                        prefix=BLOCKS+name+"_"+label
                        variant=Model(parts)
                        variant.pack()
                        save_variant(prefix,variant)
                        spec={"CustomModel":prefix+".blockymodel",
                              "CustomModelTexture":[{"Texture":prefix+".png","Weight":1}],
                              "HitboxType":shape,"InteractionHitboxType":shape}
                        if colour: spec["Light"]={"Color":colour}
                        states[label]=spec
            block["State"]={"Definitions":states}
        elif name=="Spatial_Anchor":
            model=Model(terrain.spatial_anchor())
        elif name == "Light_Detector":
            model = Model(terrain.detector())
        elif name == "Controller":
            model=Model(machine(name,field="Idle"))
            states={}
            for field,light in (("Running","#058"),("Conflict","#811")):
                variant=Model(machine(name,field=field))
                variant.pack()
                path_id=BLOCKS+name+"_"+field
                save_variant(path_id,variant)
                state={"CustomModel":path_id+".blockymodel","CustomModelTexture":[{"Texture":path_id+".png","Weight":1}],
                       "Light":{"Color":light}}
                if field=="Running":
                    bars={face.box.name:(face.above,face.above) for face in variant.placed if face.above}
                    compact(COMMON/(path_id+".blockyanim"),anim.sliding(bars,{},frames=240))
                    state.update(CustomModelAnimation=path_id+".blockyanim",Looping=True)
                states[field]=state
            block["State"]={"Definitions":states}
        elif name == "Growth_Accelerator":
            model = Model(terrain.accelerator())
            running=Model(terrain.accelerator(True))
            running.pack()
            lit=BLOCKS+name+"_Powered"
            save_variant(lit,running)
            block["State"]={"Definitions":{"Powered":{
                "CustomModel":lit+".blockymodel","CustomModelTexture":[{"Texture":lit+".png","Weight":1}],
                "Light":{"Color":"#058"}}}}
            sweep=Model(terrain.accelerator(True,True))
            sweep.pack()
            effect=BLOCKS+name+"_Growth"
            save_variant(effect,sweep)
            compact(COMMON/(effect+".blockyanim"),growth_motion())
            block["State"]["Definitions"]["Growth"]={
                "CustomModel":effect+".blockymodel","CustomModelTexture":[{"Texture":effect+".png","Weight":1}],
                "CustomModelAnimation":effect+".blockyanim","Looping":False,"Light":{"Color":"#49A"}}
            render_preview(running,384,-25,16,background="#D8D9DF").save(PREVIEWS/(name+"_Powered.png"))
        elif name in fittings.MEDIA:
            model=Model(machine(name,field="Idle"))
            for role in ("Send","Receive","Clash"):
                variant=Model(machine(name,field=role))
                variant.pack()
                save_variant(BLOCKS+role+"_"+name,variant)
                if name=="Network_Tunnel" and role!="Clash":
                    spin=anim.turns({"Flow":("z",1 if role=="Send" else -1)},frames=120)
                    compact(COMMON/(BLOCKS+"Tunnel_"+role+".blockyanim"),spin)
        elif name.startswith("Memory_Card_"):
            model=Model(material("Memory_Card",tools.pigment(name.removeprefix("Memory_Card_"))))
        elif name.endswith("_Dust") or name in ("Survey_Compass","Meteorite_Compass","Phase_Pearl"):
            model = Model(terrain.portable(name))
        else:
            model = Model(machine(name) if block else material(name))
        model.pack()
        if block:
            lo, hi = model.bounds()
            assert all(a >= b-.01 for a,b in zip(lo,[-16,0,-16])) and all(a <= b+.01 for a,b in zip(hi,[16,32,16])), (name,lo,hi)
            hull = outline(name)
            if hull:
                ident = "Lattice_" + name
                block["HitboxType"] = block["InteractionHitboxType"] = ident
                write_json(HITBOX / (ident + ".json"), hitbox_json(hull))
            if name!="Crafting_Monitor" and name.endswith(("Terminal","Monitor")):
                display_states(name,block)
                block["HitboxType"] = "Lattice_Display"
                write_json(HITBOX / "Lattice_Display.json", hitbox_json([
                    ((-13,0,-8.5),(13,2,8.5)),((-4,2,-6),(4,11,0)),((-16,9,-4),(16,30,6))]))
        mesh=model.to_json()
        compact(COMMON / (path+name+".blockymodel"), facade_mesh(mesh) if name.startswith("Facade") else mesh)
        if name=="Facade_Sky_Stone":
            # The outer rectangle uses the full 32x32 wall tile. The other
            # edges sample two strips of that same installed texture.
            tile=model.to_json()
            for face,uv in tile["nodes"][0]["shape"]["textureLayout"].items():
                uv.update(offset={"x":30 if face=="right" else 0,"y":30 if face=="bottom" else 0},angle=0)
            compact(COMMON/(ITEMS+"Facade_Tile.blockymodel"),facade_mesh(tile))
        save_png(model.texture, COMMON / (path+name+".png"))
        if name in ("Wireless_Crafting_Terminal","Wireless_Terminal","Meteorite_Compass","Survey_Compass"):
            carry_tool(name,model,data)
        elif name=="Charged_Staff" or name.endswith("_Pickaxe"):
            pieces=tools.powered(name) if name=="Charged_Staff" else tools.mesh(name)
            rig,atlas=tools.carried(name,pieces)
            compact(COMMON/data["Model"],rig)
            save_png(atlas,COMMON/data["Texture"])
    if name in fittings.MEDIA or name.endswith("_Emitter") or name in ("Energy_Cell","Dense_Energy_Cell","Charger","Crank","Controller","Wireless_Access_Point","IO_Port","Assembler","Crafting_Monitor"):
        # Show active coils and charged banks in the inventory and catalogue.
        model=Model(machine(name))
        model.pack()
    if name in ("Drive","Cell_Chest"):
        # The catalogue shows the removable cells seated in the rails.
        nodes=machine(name)
        for i in range(10 if name=="Drive" else 1):
            nodes.extend(cartridge(name,i,"Used" if i in (1,5) else "Empty"))
        model=Model(nodes)
        model.pack()
    save_png(render_icon(model, yaw=-28, pitch=19 if block else 33, margin=.045), COMMON / data["Icon"])
    if name in ("Wireless_Crafting_Terminal","Wireless_Terminal","Level_Emitter","Energy_Emitter","Controller","Drive","Cell_Chest","Charger","Energy_Cell","Inscriber","Crafting_Terminal","Vibration_Chamber","Resonance_Generator",
                "Logic_Processor","Phase_Crystal","Smart_Cable","Glass_Cable","Item_Cell_1K",
                "Crank","Wireless_Access_Point","IO_Port","Assembler","Crafting_Monitor","Growth_Accelerator","Prism_Cluster","Amethyst_Cluster","Meteor_Core","Flawless_Budding_Prism",
                "Sky_Stone_Tank","Sky_Stone_Chest","Light_Detector","Network_Tunnel",
                "Prism_Pickaxe","Ember_Axe","Phase_Sword","Network_Tool","Spatial_Anchor","Spatial_Pylon",
                "Charged_Staff","Matter_Cannon","Entropy_Manipulator","Colour_Applicator","Quantum_Ring","Quantum_Link","Pulse_Charge","Entangled_Singularity",
                "Cable_Anchor","Facade","Portable_Item_Cell_1K","Portable_Fluid_Cell_256K"):
        render_preview(model, 384, -25, 16 if block else 32, background="#D8D9DF").save(PREVIEWS / (name+".png"))
        if name in ("Charger","Inscriber","Assembler"):
            render_preview(model, 384, 56, 10, background="#D8D9DF").save(PREVIEWS / (name+"_side.png"))


    if name=="Index_Entry":
        # Cosmetic item states for the existing non-collectible display service.
        # The actual fitting remains in its cable, with independent settings.
        panels={}
        for kind in MOUNTED:
            prefix=ITEMS+"Panel_"+kind
            base=Model(faceplate(kind))
            base.pack()
            compact(COMMON/(prefix+".blockymodel"),base.to_json())
            for colour in ["Default",*tools.PALETTE]:
                variant=base if colour=="Default" else Model(faceplate(kind,tools.pigment(colour)))
                if variant!=base:
                    variant.pack()
                    assert variant.to_json()==base.to_json(), (colour,kind)
                texture=prefix+"_"+colour+".png"
                save_png(variant.texture,COMMON/texture)
                panels[kind+"_"+colour]={"Variant":True,"Recipe":None,"Texture":texture,
                    "Model":prefix+".blockymodel","Icon":"Icons/ItemsGenerated/Lattice_"+kind+".png"}
                if colour in ("Cyan","Default"):
                    render_preview(variant,384,-28,18,background="#D8D9DF").save(PREVIEWS/("Panel_"+kind+"_"+colour+".png"))
        # A block state is not an item. Cable displays need their own item
        # variants, sharing the exact geometry of the powered wall panels.
        for kind in flux.PANELS:
            for colour in ["Default",*tools.PALETTE]:
                path=BLOCKS+kind+"_"+("Clear" if colour=="Default" else colour)
                panels[kind+"_"+colour]={"Variant":True,"Recipe":None,"Texture":path+".png",
                    "Model":path+".blockymodel","Icon":"Icons/ItemsGenerated/Lattice_"+kind+".png"}
        for kind in fittings.BANDS:
            for style in fittings.styles(kind):
                key=kind+"_"+style
                path=ITEMS+"Mount_"+key
                variant=Model(fittings.mount(kind,style))
                variant.pack()
                save_variant(path,variant)
                panels[key]={"Variant":True,"Recipe":None,"Texture":path+".png",
                             "Model":path+".blockymodel","Icon":"Icons/ItemsGenerated/Lattice_"+kind+".png"}
                render_preview(variant,320,-29,18,background="#D8D9DF").save(PREVIEWS/("Mount_"+key+".png"))
        # The four address lights share one mesh and sixteen paint textures.
        # Keep them independent of the physical tunnel and its block state.
        prefix=ITEMS+"Address"
        address=None
        for colour in tools.PALETTE:
            variant=Model([fittings.box("Lens",(0,0,0),(2.5,2.5,.5),tools.pigment(colour),True),
                           fittings.box("Collar",(0,0,-.375),(3,3,.25),fittings.CARBON)])
            variant.pack()
            if address is None:
                address=variant.to_json()
                compact(COMMON/(prefix+".blockymodel"),address)
            assert variant.to_json()==address
            texture=prefix+"_"+colour+".png"
            save_png(variant.texture,COMMON/texture)
            panels["Tone_"+colour.upper()]={"Variant":True,"Recipe":None,"Texture":texture,
                "Model":prefix+".blockymodel","Icon":"Icons/ItemsGenerated/Lattice_Network_Tunnel.png"}
        # Earlier paint marks use the same meshes and pigments as the active block.
        for colour in tools.PALETTE:
            for ink in ("Ink_", "Lumen_"):
                key="Paint_"+ink+colour
                panels[key]={"Variant":True,"Recipe":None,"Texture":BLOCKS+key+".png",
                             "Model":BLOCKS+key+".blockymodel","Icon":"Icons/ItemsGenerated/Lattice_Paint.png"}
        data["State"]=panels

    if name.startswith("Portable_"):
        skins={}
        for colour in tools.PALETTE:
            variant=Model(material(name,tools.pigment(colour)))
            variant.pack()
            assert variant.to_json()==model.to_json(), (name,colour)
            path=ITEMS+name+"_"+colour+".png"
            icon=data["Icon"][:-4]+"_"+colour+".png"
            save_png(variant.texture,COMMON/path)
            save_png(render_icon(variant,yaw=-28,pitch=33,margin=.045),COMMON/icon)
            skins[colour]={"Variant":True,"Recipe":None,"Texture":path,"Icon":icon}
        data["State"]=skins


def paint_lights(defs):
    # The top mark supplies the mesh. Hidden luminous paint still lights
    # the voxel. The two mixed ink states use neutral light so a plain mark
    # cannot tint the glow from a different pigment underneath it.
    for colour, (rgb, *_) in tools.PALETTE.items():
        ink, lumen = "Ink_"+colour, "Lumen_"+colour
        channels = bytes.fromhex(rgb)
        for intensity in (12, 15):
            emitted = "".join(format(round(c*intensity/max(channels)), "x") for c in channels)
            suffix = "_L"+str(intensity)
            defs[ink+suffix] = {**defs[ink], "Light": {"Color": "#"+format(intensity, "x")*3}}
            key = lumen if intensity == 12 else lumen+suffix
            defs[key] = {**defs[lumen], "Light": {"Color": "#"+emitted}}


def paint_model(block):
    defs={}
    for colour in tools.PALETTE:
        for lit in (False,True):
            state=("Lumen_" if lit else "Ink_")+colour
            model=Model(tools.splat(colour,lit))
            model.pack()
            path=BLOCKS+"Paint_"+state
            compact(COMMON/(path+".blockymodel"),model.to_json())
            save_png(model.texture,COMMON/(path+".png"))
            defs[state]={"CustomModel":path+".blockymodel","CustomModelTexture":[{"Texture":path+".png","Weight":1}]}
    paint_lights(defs)
    block["State"]={"Definitions":defs}
    return Model(tools.splat("Cyan",False))


def facade_mesh(mesh):
    """A full-size face with the four thin edges just behind adjoining faces."""
    from copy import deepcopy
    plate,*trim=mesh["nodes"]
    layout=plate["shape"]["textureLayout"]
    parts=[]
    def section(source,name,faces):
        node=deepcopy(source)
        node.update(name=name,id=str(len(parts)+1))
        shape=node["shape"]
        shape["textureLayout"]={side:shape["textureLayout"][side] for side in faces}
        parts.append(node)
        return node

    # A side strip at exactly 16 would fight the outward surface of a
    # perpendicular cover on the same cable. Keep its full length, but
    # recess the strip by 1/8 model unit. Never shrink the main surfaces.
    section(plate,"Cladding",("back",) if trim else ("front","back"))
    for axis,pair in (("x",("left","right")),("y",("top","bottom"))):
        section(plate,"Edge"+axis,pair)["shape"]["stretch"][axis]=31.75/32
    if trim:
        # The metal cover's stripe, lamp and key used to project past
        # the face. Inlay the same UVs into one plane, retaining the light.
        seam,lamp,key=trim
        def patch(src,name,x,y,w,h):
            node=section(src,name,("front",))
            shape=node["shape"]
            shape["settings"]["size"]={"x":w,"y":h,"z":2}
            shape["stretch"]={"x":1,"y":1,"z":1}
            node["position"]={"x":x+w/2-16,"y":16-y-h/2,"z":0}
            uv=shape["textureLayout"]["front"]["offset"]
            if src is plate:
                uv.update(x=layout["front"]["offset"]["x"]+x,y=layout["front"]["offset"]["y"]+y)
        patch(plate,"Upper",0,0,32,26)
        patch(plate,"Lower",0,28,32,4)
        patch(plate,"Left",0,26,26,1)
        patch(plate,"Right",29,26,3,1)
        patch(key,"Key",26,26,3,2)
        patch(seam,"SeamLeft",0,27,4,1)
        patch(lamp,"Lamp",4,27,19,1)
        patch(seam,"SeamMid",23,27,3,1)
        patch(seam,"SeamRight",29,27,3,1)
    return dict(mesh,nodes=parts)


def covered_shapes():
    # A face is open, connected or capped. A cap has a support arm whether
    # or not a second cable continues behind the panel. Share each shape
    # among its 24 rigid rotations and all five cable materials.
    turns=[]
    for right in FACES:
        for up in FACES:
            if np.dot(right,up):
                continue
            basis=np.array([right,up,np.cross(right,up)])
            faces=[FACES.index(tuple(basis @ v)) for v in FACES]
            turns.append([sum(1 << faces[i] for i in range(6) if mask & (1<<i)) for mask in range(64)])
    result={}
    for plates in range(1,64):
        for arms in range(64):
            if plates & arms != plates:
                continue
            key=min((turn[plates]<<6) | turn[arms] for turn in turns)
            if key in result:
                continue
            boxes=[]
            for i,direction in enumerate(FACES):
                if not (key & (64<<i)):
                    continue
                axis=np.array(direction)
                point=np.array([0,16,0])+axis*15
                radius=16-15*np.abs(axis)
                boxes.append((tuple(point-radius),tuple(point+radius)))
            result[key]=boxes
    return result


COVERED=covered_shapes()


def covered_mesh(atlas, key, dense):
    """Fit each socket, ferrule and light behind its plate. Keep the atlas UVs."""
    from copy import deepcopy
    nodes=[]
    start=7 if dense else 5
    for source in atlas["nodes"]:
        name=source["name"]
        if name=="Socket":
            nodes.append(source)
            continue
        i=int(name[4] if name.startswith("Link") else name[3] if name.startswith("Cap") else name[1])
        if not key & (1<<i):
            continue
        if not key & (64<<i):
            nodes.append(source)
            continue
        node=deepcopy(source)
        direction=FACES[i]
        axis=next(j for j,v in enumerate(direction) if v)
        coord="xyz"[axis]
        origin=16 if axis==1 else 0
        # The plate occupies 14..16. The inner link and its cap used
        # to end on the same plane at 16, visible through the cover.
        end=12.5 if name.startswith("Link") else 13.25
        scale=(end-start)/(16-start)
        base=origin+start*direction[axis]
        pos=node["position"]
        pos[coord]=round(base+(pos[coord]-base)*scale,6)
        node["shape"]["stretch"][coord]=round(node["shape"]["stretch"][coord]*scale,6)
        nodes.append(node)
    return dict(atlas,nodes=nodes)


def connected(name, block):
    # Pack once. All 64 six-face combinations reference subsets of identical UVs.
    whole = Model(cable(name,63)[0])
    whole.pack()
    atlas = whole.to_json()
    save_png(whole.texture, COMMON / (BLOCKS+name+".png"))
    states = {}
    colours = {}
    if name != "Power_Fibre":
        for i,colour in enumerate(tools.PALETTE,1):
            # Each colour keeps the socket, ferrule and tracer UV layout of the base cable.
            dyed=Model(cable(name,63,tools.pigment(colour))[0])
            dyed.pack()
            assert dyed.to_json()["nodes"]==atlas["nodes"]
            path=BLOCKS+name+"_"+colour+".png"
            save_png(dyed.texture,COMMON/path)
            colours[i]=[{"Texture":path,"Weight":1}]
    for mask in range(64):
        selected, hull = cable(name,mask)
        names = {node.name for node in selected}
        mesh = dict(atlas, nodes=[node for node in atlas["nodes"] if node["name"] in names])
        suffix = name if not mask else f"{name}_{mask}"
        path = BLOCKS+suffix+".blockymodel"
        compact(COMMON/path, mesh)
        shape = ("Lattice_Trunk" if "Dense" in name else "Lattice_Link") + str(mask)
        write_json(HITBOX / (shape+".json"),hitbox_json(hull))
        state = {"CustomModel":path,"HitboxType":shape,"InteractionHitboxType":shape}
        if mask:
            states["Join"+str(mask)] = state
        else:
            block.update(state)
        for i,texture in colours.items():
            states[f"C{i}Join{mask}"]=dict(state,CustomModelTexture=texture)
        if colours and mask & 60 != 60:
            # A horizontal anchor closes its own connection and doubles as a ladder rung.
            climbing={"IsClimbable":True}
            states[f"Join{mask}Rung"]=dict(state,MovementSettings=climbing)
            for i,texture in colours.items():
                states[f"C{i}Join{mask}Rung"]=dict(state,CustomModelTexture=texture,MovementSettings=climbing)
    if colours:
        for key,panels in COVERED.items():
            mask=key&63
            path=BLOCKS+name+f"_Shell_{key}.blockymodel"
            compact(COMMON/path,covered_mesh(atlas,key,"Dense" in name))
            shape=("Lattice_Dense_Shell_" if "Dense" in name else "Lattice_Shell_")+str(key)
            write_json(HITBOX/(shape+".json"),hitbox_json(cable(name,mask,covers=key>>6)[1]+panels))
            for i in range(17):
                label=(f"C{i}" if i else "")+"Shell"+str(key)
                state={"CustomModel":path,"HitboxType":shape,"InteractionHitboxType":shape}
                if i:
                    state["CustomModelTexture"]=colours[i]
                states[label]=state
                states[label+"Rung"]=dict(state,MovementSettings={"IsClimbable":True})
    block["State"] = visual_states(item(name), states) if colours else {"Definitions":states}
    held = Model(cable(name, (1<<5 | 1<<2) if name.startswith("Glass") else 48)[0])
    held.pack()
    return held


def prop_texture(model,path):
    # Hytale packs model props into the same tiled atlas as held items.
    h,w=model.texture.shape[:2]
    save_png(np.pad(model.texture,((0,-h%32),(0,-w%32),(0,0))),COMMON/path)


def rack_lights():
    """One model per visible rack. Every slot chooses its own cartridge attachment."""
    base="NPC/Infinite/Lattice/Lattice_Bays"
    core=Model([box("Carrier",(0,16,0),(1,1,1),px.GRAPHITE)])
    core.pack()
    compact(COMMON/(base+".blockymodel"),core.to_json())
    prop_texture(core,base+".png")
    for name,count in (("Drive",10),("Cell_Chest",1)):
        sets={}
        textures={}
        prefix=base+"_"+name
        for i in range(count):
            variants={}
            geometry=None
            path=f"{prefix}_{i}.blockymodel"
            for state in RACK_COLORS:
                cell=Model(cartridge(name,i,state))
                cell.pack()
                if geometry is None:
                    geometry=cell.to_json()
                    compact(COMMON/path,geometry)
                else:
                    assert geometry==cell.to_json()
                texture=f"{prefix}_{state}.png"
                if i==0:
                    prop_texture(cell,texture)
                    textures[state]=cell.texture
                else:
                    assert np.array_equal(textures[state],cell.texture)
                variants[state]=dict(Model=path,Texture=texture)
            sets["Bay"+str(i)]=variants
        write_json(RES/f"Server/Models/Infinite/Lattice_Bays_{name}.json",
                   dict(Model=base+".blockymodel",Texture=base+".png",EyeHeight=.5,
                        HitBox=dict(Min=dict(X=-.4,Y=.05,Z=-.4),Max=dict(X=.4,Y=.95,Z=.4)),
                        RandomAttachmentSets=sets))


def indicators():
    """Shared meshes keep all join shapes and cable dyes independent of the readout."""
    for channels in (8,32):
        base=f"NPC/Infinite/Lattice/Lattice_Load_{channels}"
        geometry=None
        for used in range(channels+1):
            model=flux.indicator(channels,used)
            model.pack()
            if geometry is None:
                geometry=model.to_json()
                compact(COMMON/(base+".blockymodel"),geometry)
            else:
                assert geometry==model.to_json()
            texture=f"{base}_{used}.png"
            prop_texture(model,texture)
            path=f"Server/Models/Infinite/Lattice_Load_{channels}_{used}.json"
            write_json(RES/path,dict(Model=base+".blockymodel",Texture=texture,EyeHeight=.15,
                       HitBox=dict(Min=dict(X=-.2,Y=0,Z=-.2),Max=dict(X=.2,Y=.4,Z=.2))))


def branch_meters():
    """Origin-centred channel lamps, placed at each actual cable segment."""
    for channels in (8,32):
        base=f"NPC/Infinite/Lattice/Lattice_Branches_{channels}"
        core=Model([box("Carrier",(0,0,0),(1,1,1),px.GRAPHITE)])
        core.pack()
        compact(COMMON/(base+".blockymodel"),core.to_json())
        prop_texture(core,base+".png")
        load=f"NPC/Infinite/Lattice/Lattice_Load_{channels}"
        def variants(geometry):
            return {f"N{i}":dict(Model=geometry,Texture=f"{load}_{i}.png") for i in range(channels+1)}
        sets={"Hub":variants(load+".blockymodel")}
        for face,direction in enumerate(FACES):
            sleeve=flux.indicator(channels,0,direction)
            sleeve.pack()
            hub=flux.indicator(channels,0)
            hub.pack()
            assert np.array_equal(sleeve.texture,hub.texture)
            path=f"{base}_{face}.blockymodel"
            mesh=sleeve.to_json()
            # Keep the texture packed like the hub but omit both end faces.
            layout=mesh['nodes'][0]['shape']['textureLayout']
            for side in (("top","bottom"),("front","back"),("left","right"))[face//2]:
                del layout[side]
            compact(COMMON/path,mesh)
            sets[f"Arm{face}"]=variants(path)
        write_json(RES/f"Server/Models/Infinite/Lattice_Branches_{channels}.json",
                   dict(Model=base+".blockymodel",Texture=base+".png",EyeHeight=.15,
                        HitBox=dict(Min=dict(X=-.48,Y=-.35,Z=-.48),Max=dict(X=.48,Y=.7,Z=.48)),
                        RandomAttachmentSets=sets))


def researcher():
    name="Lattice_Phase_Researcher"
    base="NPC/Infinite/Lattice/"+name
    model=flux.researcher()
    model.pack()
    compact(COMMON/(base+".blockymodel"),model.to_json())
    prop_texture(model,base+".png")
    write_json(RES/("Server/Models/Infinite/"+name+".json"),dict(
        Model=base+".blockymodel",Texture=base+".png",EyeHeight=.5,
        HitBox=dict(Min=dict(X=-.35,Y=.06,Z=-.21),Max=dict(X=.35,Y=.86,Z=.21))))
    write_json(RES/"Server/Item/RootInteractions/Infinite/Lattice_Research.json",
               dict(RequireNewClick=True,Interactions=[dict(Type="LatticeResearch")]))
    PREVIEWS.mkdir(parents=True,exist_ok=True)
    render_preview(model,384,-30,16,background="#D8D9DF").save(PREVIEWS/"Phase_Researcher.png")


def dyed_cables():
    # Each stack has its own inventory image. Once placed, CableShape uses
    # the base device's existing joint states for the entire palette.
    for name,(base,colour,index) in DYED_CABLES.items():
        data=properties(name,True,*DEVICES[name])
        block=data["BlockType"]
        block["Interactions"]["Use"]["Interactions"]=[{"Type":"LatticeFaceUse"}]
        block.pop("VariantRotation",None)
        block["BlockEntity"]["Components"]["LatticeDevice"]={"Kind":base,"Setting":index}
        block["CustomModel"]=BLOCKS+base+".blockymodel"
        block["HitboxType"]=block["InteractionHitboxType"]="Lattice_Link0"
        model=Model(cable(base,36 if base.startswith("Glass") else 48,tools.pigment(colour))[0])
        model.pack()
        carry_cable(name,base,data)
        save_png(render_icon(model,yaw=-28,pitch=19,margin=.045),COMMON/data["Icon"])
        write_json(RES/"Server/Item/Items/Infinite"/(item(name)+".json"),data)


def main():
    reachable()
    researcher()
    indicators()
    branch_meters()
    rack_lights()
    drops = [{"Type":"Single","Item":{"ItemId":item(k),"QuantityMin":1,"QuantityMax":1},"Weight":100}
             for k in ("Logic_Press","Engineering_Press","Silicon_Press","Calculation_Press","Guide","Spent_Core")]
    write_json(RES / "Server/Drops/Infinite/Lattice_Meteor.json", {"Container":{"Type":"Multiple","Containers":drops}})
    write_json(RES / "Server/Drops/Infinite/Lattice_Meteor_Barren.json", {"Container":drops[-1]})
    slot = px.fill(48, 48, px.CARBON, 2)
    px.border(slot, px.CARBON, 0, 0, 47, 47, 0, 0, 4, 4)
    px.rect(slot, px.TEAL, 1, 0, 0, 6, 1)
    save_png(slot, COMMON / "UI/Custom/Pages/Infinite/Lattice/Slot.png")
    lattice_ui.render(COMMON)
    import lattice_effects
    lattice_effects.generate(RES)
    import lattice_fleece
    lattice_fleece.generate(RES)
    PREVIEWS.mkdir(parents=True,exist_ok=True)
    for name, spec in (MATERIALS | DEVICES).items():
        if name in DYED_CABLES:
            continue
        data = properties(name, name in DEVICES, *spec)
        geometry(name,data)
        lattice_effects.attach(name,data)
        write_json(RES / "Server/Item/Items/Infinite" / (item(name)+".json"),data)
    dyed_cables()
    secondary_recipes()


def secondary_recipes():
    from lattice_catalog import PRISM, STONE

    folder=RES / "Server/Item/Recipes/Infinite/Lattice"
    def make(key,name,bill,count=1,station="Workbench",category="Workbench_Tinkering",seconds=0,metadata=None):
        bench={"Type":"Crafting","Id":station}
        if station=="Builders":
            bench.update(Type="StructuralCrafting",Categories=[category])
        elif station=="Workbench":
            bench["Categories"]=[category]
        else:
            bench["Type"]="Processing"
        out={"ItemId":item(name),"Quantity":count}
        if metadata:
            out["Metadata"]=metadata
        data={"Input":inputs(bill),"PrimaryOutput":out,"Output":[out],"BenchRequirement":[bench]}
        if seconds:
            data["TimeSeconds"]=seconds
        write_json(folder/(item(key)+".json"),data)

    for kind in ("Sword","Axe","Pickaxe","Shovel","Hoe"):
        name="Phase_"+kind
        make("Refit_Ember_"+kind,name,MATERIALS[name][0][:-1]+("Ember_"+kind,))
    from lattice_workshop import batches
    batches(make)
    make("Unpack_Phase_Crystal","Phase_Crystal",("Phase_Block",),4)
    for block in PRISM:
        make("Unpack_Prism" if block=="Prism_Block" else "Unpack_"+block,"Prism",(block,),4)
    for kind in ("Formation","Annihilation"):
        make("Direct_"+kind+"_Plane",kind+"_Plane",
             (("Phase_Crystal",3),("Ingredient_Bar_Iron",2),kind+"_Core"))
    make("Fixture_Anchor","Prism_Fixture",("Charged_Prism","Cable_Anchor"),2)
    for name,(base,colour,_) in DYED_CABLES.items():
        make("Wash_"+name,base,(name,"Solvent"))
        # Preserve the Paintball mix for shades without a native crystal.
        # Every crystal colours eight cables, including mixed batches.
        pigments=MATERIALS["Paintball_"+colour][0][1:]
        size=8*sum(quantity for _,quantity in pigments)
        make("Tint_"+name,name,((base,size),*pigments),size)
    make("Bundle_Smart","Smart_Dense_Cable",(("Smart_Cable",4),))
    for before,after in (("Bright_Panel","Dark_Panel"),("Dark_Panel","Illuminated_Panel"),
                         ("Illuminated_Panel","Bright_Panel"),("Toggle_Bus","Inverted_Toggle_Bus"),
                         ("Inverted_Toggle_Bus","Toggle_Bus")):
        make("Switch_"+before,after,(before,))

    # Either bring a housing or supply its exact parts with the component.
    # Never consume a populated, portable or bound device in a Workbench bill.
    for name,(bill,_,_) in MATERIALS.items():
        if name=="View_Cell" or name.startswith(("Item_Cell_","Fluid_Cell_","Spatial_Cell_")):
            expanded=[]
            for part in bill:
                if part in ("Fluid_Housing","Item_Housing"):
                    expanded.extend(MATERIALS[part][0])
                else:
                    expanded.append(part)
            assert expanded!=list(bill),name
            make("Build_"+name,name,expanded)

    for base in STONE+PRISM+("Phase_Block",):
        for style,tab,n in (("Slab","HalfSlab",2),("Stairs","Stairs",1),("Wall","Wall",1)):
            name=base+"_"+style
            make("Cut_"+name,name,(base,),n,"Builders",tab)
    for base,name,tab in (("Prism_Block","Cut_Prism","Smooth"),
                          ("Cut_Prism","Prism_Brick","Bricks"),
                          ("Cut_Prism","Prism_Pillar","Pillar"),
                          ("Cut_Prism","Chiseled_Prism","Decorative"),
                          ("Smooth_Sky_Stone","Sky_Stone_Brick","Bricks"),
                          ("Smooth_Sky_Stone","Sky_Stone_Small_Brick","Bricks")):
        make("Cut_"+name,name,(base,),1,"Builders",tab)

    extra={n:("Inscriber",(n,"Blank_Die"),1) for n in ("Logic_Press","Calculation_Press","Silicon_Press","Engineering_Press")}
    extra.update({"Prism_Dust":("Inscriber",("Prism",),1),"Phase_Dust":("Inscriber",("Phase_Crystal",),1),
                  "Sky_Dust":("Inscriber",("Sky_Stone",),1),"Rift_Dust":("Inscriber",("Phase_Pearl",),1)})
    # Keep the early Workbench routes as alternatives to charging the base items.
    extra.update({"Guide":("Charger",("Blank_Book",),1),
                  "Meteorite_Compass":("Charger",("Survey_Compass",),1)})
    for name,(machine_name,bill,count) in (PROCESSES|extra).items():
        make("Make_"+name,name,bill,count,item(machine_name),seconds=1)
    alternate={
        "Engineering_Print":("Engineering_Press","Rock_Gem_Diamond"),
        "Rift_Dust":("Ingredient_Void_Essence",),
    }
    for family in ("Calculation","Engineering","Logic"):
        alternate[family+"_Processor"]=(family+"_Print","Ingredient_Crystal_Red","Silicon_Print")
    # Kinetic compacts four iron bars into the native iron block. The
    # classic Blank Die recipe remains available on a standalone server.
    for press in ("Logic_Press","Calculation_Press","Silicon_Press","Engineering_Press"):
        alternate[press]=(press,"Metal_Iron")
    for name,bill in alternate.items():
        make("Print_"+name,name,bill,station=item("Inscriber"),seconds=1)
    # A native recipe also feeds the pack's powered furnace and blasting fan.
    smelting={"Silicon":"Prism_Dust","Sky_Stone":"Sky_Dust","Smooth_Sky_Stone":"Sky_Stone"}
    for name,raw in smelting.items():
        make("Smelt_"+name,name,(raw,),station="Furnace",seconds=10)
    print(f"{len(DEVICES)} Lattice devices, {len(MATERIALS)} materials, {len(PROCESSES|extra)+len(alternate)} processes, {len(smelting)} smelts")


if __name__ == "__main__":
    main()
