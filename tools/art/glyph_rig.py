"""Modular Rover arms. The left-side meshes share a texture and right-side visibility track."""
from infinite_art import anim,pixel as px
from infinite_art.model import Model,Node,quat,qmul,hitbox_json,save_png,write_json
from glyph_models import rover,part,finish,BASE,COPPER,SHELL,LIGHT,GOLD,VIOLET,RUBBER
from glyph_models import TRACK
from glyph_font import INK

# Per right mount, eight 32-frame clips. The block has already moved to its
# destination. Animate its chassis from the previous pose to local zero.
SPAN=256
FORMS=11
STROKE=((0,0),(6,-16),(14,75),(18,66),(22,74),(30,0))


def module(index,side):
    name=("Left" if side<0 else "Right")+str(index)
    # From the driver's seat facing +Z, the right-hand tool sits at -X.
    side=-side
    tool=1<=index<=5
    root=Node(name,(side*13.4,17,-1),quat("x",-23 if tool else 0))
    def add(pos,size,mat,glow=False,rot=None):
        kwargs={} if rot is None else {"rot":rot}
        root.add(part(name+"Part"+str(len(root.children)),pos,size,mat,glow,**kwargs))
    if index==0:
        return root
    add((-side*1.25,-2,0),(4,4,5),COPPER)
    if tool:
        add((0,0,0),(2.6,17,2.6),finish(COPPER,1))
        if index==3:
            add((0,2,0),(3,2,9),GOLD)
            add((0,8.3,0),(2,10.6,4),LIGHT,True)
            add((0,13.5,0),(1.4,1.8,2),LIGHT,True)
        elif index==4:
            add((0,7,1),(3,5,7),px.STEEL)
            add((0,6,4.5),(2,7,2),SHELL)
        elif index==5:
            add((0,9,0),(3,6,6),px.STEEL)
            add((0,12,0),(2,2,4),SHELL)
        else:
            metal=COPPER if index==2 else px.STEEL
            add((0,8.7,0),(3.5,3,10),metal)
            for sign in ([1] if index==2 else [-1,1]):
                add((0,7.5,6*sign),(3,3,4),metal)
                add((0,5.5,8*sign),(2,3,2),metal)
    elif index==6:
        add((0,0,0),(4,7,9),BASE)
        add((0,6,-2),(1.5,10,1.5),COPPER)
        add((0,11,-2),(3,3,3),LIGHT,True)
        add((side*2,0,0),(.6,2,4),LIGHT,True)
    elif index==7:
        add((0,0,0),(4,5,10),BASE)
        for s in [-1,1]:
            add((0,4,4*s),(3,6,2),BASE)
            add((0,7,4*s),(2,2,2),GOLD)
        add((0,7,0),(4,4,4),VIOLET,True,quat("x",45))
        add((side*2.1,0,0),(.5,2,4),VIOLET,True)
    elif index==8:
        add((0,0,0),(3,10,10),COPPER)
        add((1.5*side,0,0),(1.2,8,8),RUBBER)
        add((2.1*side,0,0),(.7,4,4),BASE)
    elif index==9:
        add((0,0,0),(4,8,10),finish(COPPER,1))
        add((0,4.5,0),(4.5,2,11),GOLD)
        for z in [-3,0,3]:
            add((side*2,0,z),(.5,6,1),SHELL)
    elif index==10:
        add((0,0,0),(3.75,9,12),RUBBER)
        add((0,3.5,0),(4,3,12.5),COPPER)
        for z in [-4,4]:
            add((0,0,z),(4.25,10,1.5),SHELL)
        add((side*2,1,0),(.65,4,4),GOLD)
        add((side*2.4,1,0),(.35,1,2),LIGHT,True)
    return root


def stroke(frame):
    return [{"time":frame+t,"delta":dict(zip("xyzw",quat("x",degrees))),"interpolationType":"linear"}
            for t,degrees in STROKE]


def turn_key(time,axis,angle):
    return {"time":time,"delta":dict(zip("xyzw",quat(axis,angle))),"interpolationType":"linear"}


def drive_tracks():
    # A step is 32 model units. A quarter turn rolls each track along
    # a 10-unit radius arc in the opposite direction to the other track.
    tracks={"Carriage":anim._track()}
    for i in range(FORMS):
        for clip,(dy,dz,yaw) in enumerate(((0,-32,0),(0,0,0),(0,0,0),(0,32,0),
                                            (-32,0,0),(32,0,0),(0,0,-90),(0,0,90))):
            start=i*SPAN+32*clip
            body=tracks["Carriage"]
            for t in (0,5,10,15,20,25,30):
                u=t/30
                left=1-u*u*(3-2*u)
                body["position"].append(anim._offset(start+t,(0,dy*left,dz*left)))
                body["orientation"].append(turn_key(start+t,"y",yaw*left))
            # Keep the carriage still at each held pose before the next step begins.
            body["position"].append(anim._offset(start+31,(0,0,0)))
            body["orientation"].append(turn_key(start+31,"y",0))
            for side,label in enumerate(("Port","Starboard")):
                steps={0:11,3:-11,6:5,7:-5}.get(clip,0)
                if not steps:
                    continue
                if side and yaw:
                    steps=-steps
                for n in range(3):
                    wheel=tracks.setdefault("Wheel"+str(side*3+n),anim._track())["orientation"]
                    # The six hub faces have fourfold rotational symmetry.
                    for k in range(abs(steps)+1):
                        wheel.append(turn_key(start+round(30*k/abs(steps)),"x",k*(72 if steps>0 else -72)))
                    wheel.append(turn_key(start+31,"x",0))
                for n,(height,depth,angle) in enumerate(TRACK):
                    shoe=tracks.setdefault(label+str(n),anim._track())
                    for k in range(abs(steps)+1):
                        y,z,rot=TRACK[(n+(k if steps>0 else -k))%len(TRACK)]
                        at=start+round(30*k/abs(steps))
                        shoe["position"].append(anim._offset(at,(0,y-height,z-depth)))
                        shoe["orientation"].append(turn_key(at,"x",rot-angle))
                    # Each shoe ends at the next shoe's identical rest position.
                    shoe["position"].append(anim._offset(start+31,(0,0,0)))
                    shoe["orientation"].append(turn_key(start+31,"x",0))
    return tracks


def rig_motion(right):
    tracks=drive_tracks()
    visible={}
    for i,root in enumerate(right):
        for box in root.children:
            visible[box.name]=[i==active for active in range(FORMS)]
        if 1<=i<=5:
            tracks[root.name]=anim._track(orientation=stroke(i*SPAN+64))
    tracks.update(anim.readings(visible,frames=SPAN)["nodeAnimations"])
    # At rest the server selects a pair of channel lights independently of the arm model.
    lamps={"LeftListening":(95,159),"RightListening":(127,159)}
    for name,frames in lamps.items():
        keys=[{"time":0,"delta":False}]
        for i in range(FORMS):
            for f in frames:
                keys.extend({"time":i*SPAN+f+shift,"delta":shift==0} for shift in (-1,0,1))
        tracks[name]=anim._track(visible=keys)
    tracks["LeftPivot"]=anim._track(orientation=[k for i in range(FORMS) for k in stroke(i*SPAN+32)])
    # A second bank rolls only the visual chassis. Yaw and travel still use the
    # world's axes, including lifts and descents, and the hitboxes stay put.
    offset=FORMS*SPAN
    for name,track in tracks.items():
        for channel,keys in track.items():
            flipped=[]
            for k in keys:
                value=k["delta"]
                if name=="Carriage" and channel=="position":
                    value=dict(value,y=value["y"]+32)
                elif name=="Carriage" and channel=="orientation":
                    turn=tuple(value[c] for c in "xyzw")
                    value=dict(zip("xyzw",qmul(turn,quat("z",180))))
                flipped.append(dict(k,time=offset+k["time"],delta=value))
            keys.extend(flipped)
    return {"formatVersion":1,"duration":2*offset,"holdLastKeyframe":True,"nodeAnimations":tracks}


def enamel_paint(number):
    hexcode=INK.split()[number-1]
    rgb=bytes.fromhex(hexcode)
    def mix(value,amt):
        return "".join(f"{round(a*(1-amt)+b*amt):02x}" for a,b in zip(rgb,value))
    tones=[mix((12,6,23),.68),mix((23,12,28),.36),hexcode,
           mix((255,249,235),.26),mix((255,255,244),.64)]
    return finish(px.Ramp("Enamel "+str(number),tones,2))


def coat(chassis,number):
    enamel=enamel_paint(number)
    for panel in chassis:
        if panel.name in ("Lid","Cheek","TrackInset"):
            panel.paint=enamel


STRIPES = {
    1: ("fa5146","ff9736","ffdd53","49cd78","3f8fed","a565e6"),
    2: ("61cbee","f3a9c1","fff8f4","f3a9c1","61cbee"),
}


def bands(chassis,style):
    """Inlaid colour across the bumper and two riveted plates on the roof and rear."""
    tones=[px.rgb(c) for c in STRIPES[style]]
    def plate(name,base):
        def paint(face,w,h):
            image=base(face,w,h).copy()
            if name=="Bumper" and face=="front":
                x=w//2-len(tones)
                for i,tone in enumerate(tones):
                    image[1:h-1,x+2*i:x+2*i+2,:3]=tone
                for peg in (x-1,x+len(tones)*2):
                    image[1:h-1,peg,:3]=COPPER(2)
                    image[1,peg,:3]=GOLD(4)
            elif (name=="Cover" and face=="top") or (name=="Body" and face=="back"):
                a,b=w//2-5,(h-len(tones))//2
                image[b-1:b+len(tones)+1,a-1:a+11,:3]=COPPER(1)
                for i,tone in enumerate(tones):
                    image[b+i,a:a+10,:3]=tone
                    image[b+i,a+9,:3]=tone*.78
                    image[b+i,a,:3]=tone*.7+.3
                for row in (b-1,b+len(tones)):
                    for col in (a-1,a+10):
                        image[row,col,:3]=GOLD(4)
            return image
        return paint
    for panel in chassis:
        if panel.name in ("Bumper","Cover","Body"):
            panel.paint=plate(panel.name,panel.paint)


def enamels(atlas,chassis,base,common):
    # The shade order matches colors.toBlit. Keep the copper fittings, tool
    # metals, illuminated eyes and distinctive gold bumper on every finish.
    def layout():
        return [(p.box.name,p.face,p.x,p.y,p.w,p.h) for p in atlas.placed]
    original=layout()
    paths=[]
    plain=[(panel,panel.paint) for panel in chassis if hasattr(panel,"paint")]
    for number in range(1,51):
        for panel,paint in plain:
            panel.paint=paint
        style,ink=divmod(number,17)
        if ink:
            coat(chassis,ink)
        if style:
            bands(chassis,style)
        atlas.pack()
        assert layout()==original, "Painted panels cannot move the rig UVs"
        path=base+"_"+str(number)+".png"
        save_png(atlas.texture,common/path)
        paths.append(path)
    return paths


def miniatures(mesh,kind,common,compact):
    """Share the actual enamel atlas with static Rover items on a wall."""
    root=mesh["nodes"][0]
    socket=dict(root,name="Cell0",shape=dict(root["shape"],stretch=dict(x=1,y=1,z=1),settings=dict(isPiece=True)))
    out=common/"Characters/Infinite/Glyph/Rigs"
    parts={"Body":[]}
    for node in root["children"]:
        name=node["name"]
        if name in ("LeftListening","RightListening"):
            continue
        if name.startswith("LeftPivot"):
            parts[name.replace("Pivot","")]=[node]
        elif name.startswith("Right") and name[5:].isdigit():
            parts[name]=[node]
        else:
            parts["Body"].append(node)
    for key,children in parts.items():
        if key in ("Left0","Right0"):
            continue
        compact(out/(kind+"_"+key+".blockymodel"),dict(mesh,format="character",nodes=[dict(socket,children=children)]))


def fit_rover(name,block,common,hulls,compact):
    base="Blocks/Infinite/Glyph/Equipment/"
    # The Quarry and standard chassis differ only by their original tool.
    kind="Rover" if name=="Quarry_Rover" else name
    left=[module(i,-1) for i in range(FORMS)]
    right=[module(i,1) for i in range(FORMS)]
    stations=[Node("LeftPivot"+str(i),arm.pos).add(arm) for i,arm in enumerate(left)]
    for arm in left:
        arm.pos=(0,0,0)
    chassis=rover(kind,bare=True)
    indicators=[part(name,(s*13.4,17,4.15),(2.6,1.6,.8),GOLD,True)
                for name,s in (("LeftListening",1),("RightListening",-1))]
    atlas=Model([Node("Carriage").add(*chassis,*stations,*right,*indicators)])
    atlas.pack()
    mesh=atlas.to_json()
    if kind==name:
        miniatures(mesh,kind,common,compact)
    texture=base+kind+".png"
    save_png(atlas.texture,common/texture)
    animation=rig_motion(right)
    compact(common/(base+"Modules.blockyanim"),animation)
    # Validate rest and the endpoint rotations of each physical tool.
    for i in range(FORMS):
        for degrees in ([-16,0,75] if 1<=i<=5 else [0]):
            for s in [-1,1]:
                arm=module(i,s)
                arm.rot=qmul(arm.rot,quat("x",degrees))
                if not arm.children:
                    continue
                lo,hi=Model([arm]).bounds()
                assert (lo>=[-16,-.01,-16]).all() and (hi<=[16,32,16]).all(),(i,s,degrees,lo,hi)
    hitbox="Glyph_Fitted_Rover"
    write_json(hulls/(hitbox+".json"),hitbox_json([
        ((-14,0,-12),(-6,9,12)),((6,0,-12),(14,9,12)),((-11,8,-11),(11,23,12)),
        ((-15,10,-7),(-11,22,5)),((11,10,-7),(15,22,5))]))
    definitions={}
    for i in range(FORMS):
        file=base+kind+"_"+str(i)+".blockymodel"
        nodes=[]
        for node in mesh["nodes"][0]["children"]:
            if node["name"].startswith("LeftPivot"):
                if node["name"]!="LeftPivot"+str(i):
                    continue
                node=dict(node,name="LeftPivot")
            nodes.append(node)
        compact(common/file,dict(mesh,nodes=[dict(mesh["nodes"][0],children=nodes)]))
        definitions["Rig"+str(i)]={"CustomModel":file,"CustomModelTexture":[{"Texture":texture,"Weight":1}],
            "CustomModelAnimation":base+"Modules.blockyanim","CustomModelAnimationSpeed":0,
            "Looping":False,"HitboxType":hitbox,"InteractionHitboxType":hitbox}
    pigments=enamels(atlas,chassis,base+kind,common)
    for i,painted in enumerate(pigments,1):
        for arm in range(FORMS):
            definitions[f"Coat{i}Rig{arm}"]=dict(definitions[f"Rig{arm}"],
                CustomModelTexture=[{"Texture":painted,"Weight":1}])
    block["State"]={"Definitions":definitions}
    if name=="Gilded_Rover":
        # Native blasts can select a reaction state instead of breaking the block.
        # Stay on the current chassis to retain the running drive and its fitted arms.
        block["ExplosionReactionState"]="Rig0"
        for state,definition in definitions.items():
            definition["ExplosionReactionState"]=state
