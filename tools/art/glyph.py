"""Regenerate Glyph's native items, hitboxes, materials and preview renders."""
import json
from pathlib import Path
import numpy as np
from infinite_art.model import Model, Node, hitbox_json, save_png, write_json
from infinite_art.render import render_icon, render_preview
from glyph_catalog import BLOCKS, ITEMS, DISK_TINTS, family, recipe
from glyph_models import build, cable, part, plate, SCARLET, maker_head, LIGHT, GLASS, GOLD, script_stand
from glyph_motion import movement
from glyph_ui import layout
from glyph_rig import fit_rover, enamel_paint
from glyph_font import blank_glass, lettering

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "mods/glyph/src/main/resources"
COMMON = RES / "Common"
HULLS = RES / "Server/Item/Block/Hitboxes/Infinite/Glyph"
PREVIEWS = ROOT / "build/glyph/previews"


def terminal_actions():
    keys = "Tab Up Down Left Right Home End PageUp PageDown Insert Delete LCtrl RCtrl LShift RShift LAlt RAlt".split()
    keys.extend("F"+str(i) for i in range(1,13))
    captions = {
        "Tab":"Complete", "Up":"Previous command or suggestion", "Down":"Next command or suggestion",
        "PageUp":"Page up", "PageDown":"Page down", "LCtrl":"Left Ctrl", "RCtrl":"Right Ctrl",
        "LAlt":"Left Alt", "RAlt":"Right Alt", "LShift":"Left Shift", "RShift":"Right Shift",
        "Save":"Save open file",
    }
    lines = ["# Terminal controls"]
    for key in keys+["Save"]:
        label="input."+key
        binding={"Ctrl":True,"Keycode":"S"} if key=="Save" else {"Scancode":key}
        write_json(RES/"Server/InputActions"/("Glyph_Terminal_"+key+".json"),
                   {"Name":"server.glyph."+label, **binding})
        lines.append(label+" = Terminal / "+captions.get(key,key))
    return lines


def compact(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, separators=(",",":"))+"\n", encoding="utf-8", newline="\n")


def outline(name, model):
    if name=="Script_Stand":
        return [((-12,0,-10),(12,5,10)),((-8,5,-5),(8,15,5)),
                ((-14.5,9,1),(14.5,16,10.25)),((-14.5,16,-3),(14.5,23,7)),
                ((-14.5,23,-7),(14.5,30.25,3))]
    if name=="Copper_Sign":
        return [((-9,0,-5),(9,3,5)),((-2,3,-2),(2,12,2)),((-15,12,-2),(15,28,2))]
    if name.endswith("Rover"):
        x = 0 if name=="Rover" else 2
        return [((-14,0,-12),(-6,9,12)), ((6,0,-12),(14,9,12)),
                ((x-11,8,-11),(x+11,23,12))] + ([] if x==0 else [((-14,11,-10),(-9,28,8))])
    if name in ("Radio","Rift_Radio"):
        return [((-15,0,-10),(15,9,11))] + ([((8,9,-7),(12,26,-3))] if name=="Radio"
                else [((-14,9,-4),(-8,21,4)),((8,9,-4),(14,21,4)),((-6,14,-6),(6,24,6))])
    if name in ("Press","Disk_Dock"):
        return [((-15,0,-14),(15,21,7)),((-8,6,7),(8,12,15))] + (
            [((-10,21,-10),(10,31,0))] if name=="Press" else [])
    lo, hi = model.bounds()
    return [(lo,hi)]


def tray_models(name, path, block, model):
    """Keep the same attachment points and atlas on the empty, loaded and output trays."""
    press=name=="Press"
    extra=[] if press else [part("Error",(9,15,6.75),(2,2,.6),SCARLET,True)]
    combined=Model(build(name)+extra)
    combined.pack()
    mesh=combined.to_json()
    pivot=next(n["shape"] for n in mesh["nodes"] if n["name"]=="Output")
    save_png(combined.texture,COMMON/(path+".png"))
    definitions={}
    for mask,state in enumerate(["Empty","Paper","Printed","Both"] if press else ["Empty","Loaded","Invalid"]):
        paper=press and mask&1
        output=mask&2 if press else mask==1
        nodes=[]
        for node in mesh["nodes"]:
            label=node["name"]
            if (label=="Pilot" and not (paper or output)) or (label=="Error" and mask!=2):
                continue
            if label=="Output" and not output:
                node=dict(node,children=[])
            if label=="Stock" and not paper:
                node=dict(node,shape=pivot)
            nodes.append(node)
        suffix=("" if not mask else "_"+state)
        file=path+suffix+".blockymodel"
        compact(COMMON/file,dict(mesh,nodes=nodes))
        hull="Glyph_"+name+suffix
        boxes=outline(name,model)
        write_json(HULLS/(hull+".json"),hitbox_json(boxes[:1]+(boxes[1:2] if output else [])+(boxes[2:] if paper else [])))
        if mask:
            definitions[state]={"CustomModel":file,"HitboxType":hull,"InteractionHitboxType":hull}
    if not press:
        sheet=next(box for box,_,_ in combined._walk() if box.name=="Sheet")
        for n in DISK_TINTS.values():
            sheet.paint=enamel_paint(n)
            combined.pack()
            assert combined.to_json()==mesh, "The tray and inserted Disk must have identical UVs for every tint"
            file=f"{path}_Loaded{n}.png"
            save_png(combined.texture,COMMON/file)
            definitions[f"Loaded{n}"]=dict(definitions["Loaded"], CustomModelTexture=[{"Texture":file,"Weight":1}])
    block["State"]={"Definitions":definitions}


def wearable(name,data):
    file="Items/Infinite/Glyph/"+name
    rig=Model([Node("Head",(0,16,1),children=maker_head(name,True))],fmt="character")
    rig.pack()
    mesh=rig.to_json()
    joint=mesh["nodes"][0]["shape"]
    joint["settings"]["isPiece"]=True
    joint["stretch"]={"x":1,"y":1,"z":1}
    compact(COMMON/(file+".blockymodel"),mesh)
    save_png(rig.texture,COMMON/(file+".png"))
    data.update(Model=file+".blockymodel",Texture=file+".png",Tags={"Type":["Armor"]},
                Armor={"ArmorSlot":"Head","BaseDamageResistance":0,
                       "CosmeticsToHide":["EarAccessory","Ear","Haircut","HeadAccessory"]})


def listening_lamps(path,block,model):
    """Leave the centre light on. The outer lamps show an open receive channel."""
    off=model.texture.copy()
    on=model.texture.copy()
    for p in model.placed:
        lamp=p.box.name
        if not (lamp in ("Rivet","Indicator0","Indicator2") or lamp.startswith("Spark")):
            continue
        area=np.s_[p.y:p.y+p.h,p.x:p.x+p.w,:3]
        off[area]*=.23
        if lamp=="Rivet":
            on[area]=LIGHT(3)
        else:
            on[area]=np.minimum(1,on[area]*1.12+.08)
    save_png(off,COMMON/(path+".png"))
    save_png(on,COMMON/(path+"_Listening.png"))
    lit=[{"Texture":path+"_Listening.png","Weight":1}]
    states=block.setdefault("State",{"Definitions":{}})["Definitions"]
    for label,state in list(states.items()):
        states[label+"Listening"]=dict(state,CustomModelTexture=lit)
    states["Listening"]={"CustomModelTexture":lit}


def stand_models(path, block):
    states={}
    for name in ("","Pocket","PocketLive","GildedPocket","GildedPocketLive","Loaded"):
        model=Model(script_stand(name))
        model.pack()
        file=path+("_"+name if name else "")
        lo,hi=model.bounds()
        assert (lo >= [-16.001,-.001,-16.001]).all() and (hi <= [16.001,32.001,16.001]).all()
        compact(COMMON/(file+".blockymodel"),model.to_json())
        save_png(model.texture,COMMON/(file+".png"))
        if name:
            states[name]=dict(CustomModel=file+".blockymodel",
                              CustomModelTexture=[dict(Texture=file+".png",Weight=1)])
    block["State"]={"Definitions":states}
    key="Glyph_Script_Stand"
    write_json(HULLS/(key+".json"),hitbox_json(outline("Script_Stand",model)))
    block["HitboxType"]=block["InteractionHitboxType"]=key
    return model


def model_for(name, path, block):
    if name=="Script_Stand":
        return stand_models(path,block)
    if name == "Link_Plate":
        nodes, bare = plate()
        fitted, hull = plate(True)
        atlas=Model(fitted+cable(62)[0])
        atlas.pack()
        mesh=atlas.to_json()
        states={}
        for mask in range(-2,64,2):
            wired=mask>=0
            pieces,boxes=cable(mask) if wired else ([],[])
            keys={n.name for n in ((fitted if wired else nodes)+pieces)}
            file=path+("_"+str(mask) if wired else "")+".blockymodel"
            compact(COMMON/file,dict(mesh,nodes=[n for n in mesh["nodes"] if n["name"] in keys]))
            key="Glyph_Link_Plate"+(str(mask) if wired else "")
            write_json(HULLS/(key+".json"),hitbox_json((hull if wired else bare)+boxes))
            state={"CustomModel":file,"HitboxType":key,"InteractionHitboxType":key}
            if wired:
                states["Join"+str(mask)]=state
            else:
                block.update(state)
        block["State"]={"Definitions":states}
        listening_lamps(path,block,atlas)
        model=Model(nodes)
        model.pack()
        return model
    if name != "Data_Cable":
        if name in DISK_TINTS:
            nodes=build("Disk")
            nodes[0].paint=enamel_paint(DISK_TINTS[name])
            model=Model(nodes)
        else:
            model=Model(build(name))
        model.pack()
        compact(COMMON / (path+".blockymodel"), model.to_json())
        if block:
            lo,hi = model.bounds()
            assert (lo >= [-16.001,-.001,-16.001]).all() and (hi <= [16.001,32.001,16.001]).all(), (name,lo,hi)
            key = "Glyph_"+name
            write_json(HULLS / (key+".json"), hitbox_json(outline(name,model)))
            block["HitboxType"] = block["InteractionHitboxType"] = key
        texture = model.texture
        if not block:
            h,w = texture.shape[:2]
            texture = np.pad(texture,((0,(-h)%32),(0,(-w)%32),(0,0)))
        if name in ("Radio","Rift_Radio","Link_Port"):
            listening_lamps(path,block,model)
        else:
            save_png(texture, COMMON / (path+".png"))
        return model
    atlas = Model(cable(63)[0])
    atlas.pack()
    h,w=atlas.texture.shape[:2]
    save_png(np.pad(atlas.texture,((0,-h%32),(0,-w%32),(0,0))), COMMON / (path+".png"))
    mesh = atlas.to_json()
    states = {}
    for mask in range(64):
        nodes, hull = cable(mask)
        keys = {n.name for n in nodes}
        file = path + ("_"+str(mask) if mask else "") + ".blockymodel"
        compact(COMMON / file, dict(mesh,nodes=[n for n in mesh["nodes"] if n["name"] in keys]))
        key = "Glyph_Link"+str(mask)
        write_json(HULLS / (key+".json"),hitbox_json(hull))
        state = {"CustomModel":file, "HitboxType":key, "InteractionHitboxType":key}
        if mask:
            states["Join"+str(mask)] = state
        else:
            block.update(state)
    block["State"] = {"Definitions":states}
    model = Model(cable(48)[0])
    model.pack()
    return model


def pocket_lamps(data,path,model):
    states=[]
    for index in range(17*5):
        ink,phase=divmod(index,5)
        texture=model.texture.copy()
        for p in model.placed:
            if ink and p.box.name=="Shell":
                panel=enamel_paint(ink)(p.face,p.w,p.h)
                # Leave the gilt or ceramic rim visible around the coloured shell.
                if min(p.h,p.w)>=5:
                    texture[p.y+1:p.y+p.h-1,p.x+1:p.x+p.w-1,:3]=panel[1:-1,1:-1,:3]
                else:
                    texture[p.y:p.y+p.h,p.x:p.x+p.w,:3]=panel[:,:,:3]
            if p.box.name.startswith("Pilot") and phase:
                ramp=GOLD if phase>=3 else LIGHT
                texture[p.y:p.y+p.h,p.x:p.x+p.w,:3]=ramp(4 if phase%2==0 else 2)
            if p.box.name=="Screen" and p.face=="front":
                glass=texture[p.y:p.y+p.h,p.x:p.x+p.w,:3]
                if not phase:
                    glass[:]=GLASS(1)
                    for y in range(p.h):
                        if y<p.w-1:
                            glass[y,p.w-y-2:p.w-y]=GLASS(2)
                elif phase%2:
                    glass[7,6:10]=GLASS(1)
        h,w=texture.shape[:2]
        image=path+("_"+str(index) if index else "")+".png"
        save_png(np.pad(texture,((0,(-h)%32),(0,(-w)%32),(0,0))),COMMON/image)
        if index:
            states.append(dict(Condition=[index,index],Texture=image,Model=path+".blockymodel"))
    data["ItemAppearanceConditions"]={"Glyph_Pocket":states}


def generate():
    write_json(RES/"Server/Entity/Stats/Glyph_Rig.json",dict(
        InitialValue=0,Min=0,Max=242*17*3,Shared=True,IgnoreInvulnerability=True))
    write_json(RES/"Server/Entity/Stats/Glyph_Pocket.json",dict(
        InitialValue=0,Min=0,Max=17*5-1,Shared=True,IgnoreInvulnerability=True))
    lettering(RES,compact)
    for slot in range(8):
        write_json(RES/f"Server/Audio/SoundEvents/Infinite/Glyph/SFX_Glyph_Stream_{slot}.json",
                   {"Parent":"SFX_Attn_Quiet","MaxInstance":1,"Volume":0,
                    "Layers":[{"Files":["Sounds/Infinite/Glyph/Silence.ogg"],"RoundRobinHistorySize":0,"Volume":0}]})
    layout(COMMON/"UI/Custom/Pages/Infinite")
    PREVIEWS.mkdir(parents=True,exist_ok=True)
    # An omitted hint falls back to the client's long-range generic Use label.
    # The viewer's short-range HUD supplies the local key and action instead.
    lang = ["# Infinite Glyph", "", "interactionHints.console = Press [{key}] to inspect or operate",
            "interactionHints.terminal = \u200b", ""]
    for name,(description,bill) in (BLOCKS|ITEMS).items():
        key = "Glyph_" + name
        placed = name in BLOCKS
        path = ("Blocks" if placed else "Items") + "/Infinite/Glyph/" + name
        lang += [f"items.{key}.name = {name.replace('_',' ')}", f"items.{key}.description = {description}"]
        data = {
            "TranslationProperties":{"Name":f"glyph.items.{key}.name","Description":f"glyph.items.{key}.description"},
            "Categories":["Infinite.Machines" if placed else "Infinite.Materials"],
            "Icon":f"Icons/ItemsGenerated/{key}.png",
            "IconProperties":{"Scale":.58823 if placed else 1,"Rotation":[22.5,45,22.5],"Translation":[0,-14 if placed else -3]},
            "MaxStack":100 if name in ("Data_Cable","Logic_Core","Ink","Paper","Copper_Sign") else
                       64 if name in ("Chime","Radio","Rift_Radio","Link_Plate","Terminal","Gilded_Terminal",
                                    "Runic_Terminal","Rover","Quarry_Rover","Orchard_Rover","Gilded_Rover",
                                    "Display","Gilded_Display","Disk_Dock","Press","Signal_Relay","Rune_Relay","Link_Port") else 1,
            "PlayerAnimationsId":"Block" if placed else "Item"
        }
        if bill:
            data["Recipe"] = recipe(name,bill)
        if placed:
            block = data["BlockType"] = {
                "Material":"Solid","DrawType":"Model","Opacity":"Transparent",
                "CustomModel":path+".blockymodel","CustomModelTexture":[{"Texture":path+".png","Weight":1}],
                "BlockSoundSetId":"Metal","BlockParticleSetId":"Metal","ParticleColor":"#d6ab91",
                "Gathering":{"Breaking":{"GatherType":"Benches"}},
                "BlockEntity":{"Components":{"GlyphNode":{"Kind":name}}}
            }
            if name!="Data_Cable":
                block["VariantRotation"]="Pipe" if name in ("Link_Plate","Display","Gilded_Display") else "NESW"
            block.update(InteractionHint="glyph.interactionHints.console",
                         Interactions={"Use":{"RequireNewClick":True,"Interactions":[
                             {"Type":"OpenCustomUI","Page":{"Id":"GlyphConsole"}}]}})
            # The client's built-in hint persists across the full Creative ray.
            # Placed terminals display their Use binding only in reach.
            if name.endswith("Terminal"):
                block["InteractionHint"]="glyph.interactionHints.terminal"
            if name.endswith("Rover") or name in ("Press","Disk_Dock","Print_Frame","Script_Stand"):
                data["Tags"]={"Infinite":["ItemPort"]}
            if name.endswith("_Head"):
                del block["Interactions"],block["InteractionHint"]
                wearable(name,data)
        else:
            data.update(Model=path+".blockymodel",Texture=path+".png",
                        ItemSoundSetId="ISS_Items_Ingots",Tags={"Type":["Ingredient"]},DropOnDeath=True)
            if "Pocket" in name or name in ("Print","Folio","Journal"):
                data["Interactions"]={"Secondary":{"RequireNewClick":True,"Interactions":[{"Type":"GlyphHandheld"}]}}
            elif name=="Field_Case":
                data["Container"]={"Capacity":27}
                data["Interactions"]={"Secondary":{"RequireNewClick":True,"Interactions":[{"Type":"OpenItemStackContainer"}]}}
        if group:=family(name):
            data.setdefault("Tags",{})["Glyph"]=[group]
        model = model_for(name,path,data.get("BlockType"))
        if name=="Data_Cable":
            # Hand and dropped stacks show a full length of cable, independent
            # of the tiny junction used for a lone placed block.
            held="Items/Infinite/Glyph/Data_Cable"
            compact(COMMON/(held+".blockymodel"),model.to_json())
            h,w=model.texture.shape[:2]
            save_png(np.pad(model.texture,((0,-h%32),(0,-w%32),(0,0))),COMMON/(held+".png"))
            data.update(Model=held+".blockymodel",Texture=held+".png")
        if "Pocket" in name:
            pocket_lamps(data,path,model)
        if placed and name.endswith(("Terminal","Display")):
            blank_glass(name,block,model,COMMON,compact)
            if name=="Display":
                write_json(HULLS/"Glyph_Display_Wall.json",hitbox_json([((-16,0,3),(16,32,15.75))]))
        if name.endswith("Rover"):
            fit_rover(name,block,COMMON,HULLS,compact)
        if name in ("Disk_Dock","Press"):
            tray_models(name,path,block,model)
        if name=="Print_Frame":
            filled=path+"_Loaded.blockymodel"
            mesh=model.to_json()
            compact(COMMON/filled,mesh)
            compact(COMMON/block["CustomModel"],dict(mesh,nodes=[n for n in mesh["nodes"] if n["name"]!="Parchment"]))
            # A soft velvet lining catches the silhouette without dazzling the viewer at night.
            lining=model.texture.copy()
            for p in model.placed:
                if p.box.name=="Parchment" and p.face=="front":
                    y,x=np.indices((p.h,p.w))
                    rim=np.minimum(np.minimum(x,p.w-1-x),np.minimum(y,p.h-1-y))
                    level=np.clip(rim,0,4).astype(np.float32)/4
                    lining[p.y:p.y+p.h,p.x:p.x+p.w,:3]=(np.array([22,19,32])+level[:,:,None]*[14,20,21])/255
            save_png(lining,COMMON/(path+"_Mounted.png"))
            block["State"]={"Definitions":{"Loaded":{"CustomModel":filled},
                "Mounted":{"CustomModel":filled,"CustomModelTexture":[{"Texture":path+"_Mounted.png","Weight":1}]}}}
        clip=movement(name)
        if placed and clip:
            names=[node.name for node,_,_ in model._walk()]
            assert all(names.count(k)==1 for k in clip["nodeAnimations"])
            loop=name=="Rift_Radio" or name.endswith("_Head")
            block.update(CustomModelAnimation=path+".blockyanim",CustomModelAnimationSpeed=1 if loop else 0,Looping=loop)
            compact(COMMON / (path+".blockyanim"),clip)
        view=1 if name.endswith("Rover") else -1
        pitch=38 if name=="Link_Plate" else 16
        save_png(render_icon(model,yaw=view*26,pitch=pitch,margin=.045),COMMON/data["Icon"])
        if name in ("Radio","Rift_Radio"):
            save_png(render_icon(model,size=128,yaw=view*26,pitch=pitch,margin=.025),
                     COMMON/"UI/Custom/Pages/Infinite/Glyph"/(name+".png"))
        render_preview(model,320,view*24,pitch-1,background="#fff4e4",supersample=2).save(PREVIEWS/(name+".png"))
        write_json(RES / "Server/Item/Items/Infinite" / (key+".json"),data)
    lang+=[""]+terminal_actions()
    file = RES / "Server/Languages/en-US/glyph.lang"
    file.parent.mkdir(parents=True,exist_ok=True)
    file.write_text("\n".join(lang)+"\n",encoding="utf-8",newline="\n")
    print(f"Glyph generated {len(BLOCKS)} blocks, {len(ITEMS)} items, 64 cable shapes and 32 cabled plates.")


if __name__=="__main__":
    generate()
