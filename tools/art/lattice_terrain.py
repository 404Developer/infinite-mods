"""Prism growth, impact rock and masonry. Freestanding pieces share their mesh and collision plan."""
from functools import lru_cache
from math import cos, pi, sin

from infinite_art import pixel as px
from infinite_art.model import Node, quat, qmul
from infinite_art.pixel import AMBER, CARBON, FRAME, PEARL, STEEL, VIOLET
from lattice_catalog import BUDS, BUDDING, TERRAIN
from lattice_models import box, plate, ICE, PLASMA, ORANGE

SKY = px.Ramp("Impact rock", ["#121825", "#202C3E", "#354157", "#43546B", "#697989"], 2)
FROST = px.Ramp("Prism rock", ["#3D6B91","#629BC0","#97CEED","#BCEDFF","#EEFFFF"], 2)


def properties(name, data):
    block = data["BlockType"]
    for field in ("BlockEntity","Interactions","InteractionHint"):
        block.pop(field, None)
    block.update(BlockSoundSetId="Stone", BlockParticleSetId="Stone", ParticleColor="#7acbe8")
    drop = {"GatherType":"Rocks"}
    if name in BUDDING:
        target = (*BUDDING, "Prism_Block")[BUDDING.index(name)+1]
        drop["ItemId"] = "Lattice_"+target
        block["RandomTickProcedure"] = {"Type":"LatticeGrowth"}
    if name in BUDS:
        drop.update(ItemId="Lattice_Prism" if name == BUDS[-1] else "Lattice_Prism_Dust",
                    Quantity=4 if name == BUDS[-1] else 1)
        block.pop("VariantRotation",None)
        block["Light"] = {"Color":"#136" if name == BUDS[-1] else "#123"}
    if name == "Amethyst_Cluster":
        drop.update(ItemId="Ingredient_Crystal_Purple", Quantity=4)
        block.update(VariantRotation="DoublePipe", Support={"Down":[{"FaceType":"Full"}]},
                     ParticleColor="#aa80ff", Light={"Color":"#326"})
    if name == "Meteor_Core":
        block["BlockEntity"]={"Components":{"LatticeMeteorBeacon":{}}}
        drop["DropList"] = "Lattice_Meteor"
        block["State"]={"Definitions":{"Barren":{"Gathering":{"Breaking":{
            "GatherType":"Rocks","DropList":"Lattice_Meteor_Barren"}}}}}
    if name in ("Radiant_Glass","Prism_Fixture"):
        block["Light"] = {"Color":"#bff"}
    block["Gathering"] = {"Breaking":drop}


@lru_cache(None)
def stone(base):
    def draw(_, w, h):
        c = SKY if "Sky" in base or "Core" in base else VIOLET if "Phase" in base else FROST
        x,y = px.grid(w,h)
        smooth = "Smooth" in base
        scale = 9 if smooth else 4
        a = px.image(c, c.key + px.tiles(x,y,41,tw=scale,th=scale-1,p=.12 if smooth else .29).astype(int))
        if not smooth:
            px.border(a,c,0,0,w-1,h-1,3,2,1,1)
        if "Brick" in base or "Cut" in base:
            pitch = 6 if "Small" in base else 10 if "Brick" in base else 16
            for row in range(0,h,pitch):
                px.rect(a,c,1,0,row,w-1,row)
                for col in range(0 if "Cut" in base else (row//pitch)%2*pitch,w,pitch*2):
                    px.rect(a,c,0,col,row,col,row+pitch-1)
        elif "Pillar" in base:
            for col in range(2,w-1,4):
                px.rect(a,c,1,col,2,col,h-3)
                px.rect(a,c,4,col+1,2,col+1,h-3)
        elif "Chiseled" in base or "Core" in base:
            for k in (3,7,11):
                if 2*k+2<min(w,h):
                    px.border(a,c,k,k,w-1-k,h-1-k,1,1,4,3)
        elif base == "Sky_Stone":
            a[px.tiles(x,y,512,tw=2,th=2,p=.09)!=0,:3] = c.colours[1]
        return a
    return draw


def pieces(name):
    base,shape = TERRAIN[name]
    if shape == "Stairs":
        return [((-16,0,-16),(16,16,16)),((-16,16,-16),(16,32,0))]
    if shape == "Slab":
        return [((-16,0,-16),(16,16,16))]
    if shape == "Wall":
        return [((-16,0,-5),(16,28,5)),((-16,28,-6),(16,32,6))]
    if base=="Amethyst_Cluster":
        return [((-11,0,-10),(11,14,11)),((-6,14,-6),(6,28,5))]
    if base in BUDS:
        stage = BUDS.index(base)
        r=5+stage*2
        return [((-r,0,-r),(r,8+stage*6,r))]
    if base=="Prism_Fixture":
        return [((-5,0,-5),(5,3,5)),((-3,3,-3),(3,18,3))]
    return []


def amethyst():
    # Split facets catch the light on opposite edges of each violet spear.
    gem=px.Ramp("Amethyst", ["#231849","#4a2692","#7847db","#b377fb","#debaff","#f5ecff"], 2)
    @lru_cache(None)
    def facet(shade):
        def paint(_, w, h):
            x,y=px.grid(w,h)
            t=shade+(x*h>y*w).astype(int) + (x+y<h//3) - (y>h*.72)
            t+=px.tiles(x,y,113,tw=2,th=2,p=.13).astype(int)
            a=px.image(gem,t)
            if w>2:
                px.rect(a,gem,shade+2,0,0,1,h-1)
                px.rect(a,gem,5,0,h//4,1,h//4+2)
                px.rect(a,ICE,3,w//2,h*2//3,w//2,h*2//3)
            return a
        return paint

    nodes=[box("Vein",(0,1,0),(14,2,13),gem,False,quat("y",16))]
    for i,(x,z,yaw,lean,h,w) in enumerate(((0,-1,26,5,26,8),(-6,1,57,19,16,6),
            (6,-2,-95,17,18,5),(3,5,-143,25,11,5),(-2,6,155,12,8,4),(1,-6,5,28,10,4))):
        pieces=[]
        for j,(y,t,s) in enumerate(((h/2-2,h-4,w),(h-3,2,w-2),(h-1,2,max(1,w-4)))):
            pieces.append(box(f"Cut{i}_{j}",(0,y,0),(s,t,s),{
                "*":plate(gem,1+j) if j else facet(1),"front":plate(gem,2+j) if j else facet(2),"left":plate(gem,3) if j else facet(2),
                "top":plate(gem,4 if j<2 else 5)},j>0,quat("y",38)))
        nodes.append(Node(f"Spire{i}",(x,2,z),qmul(quat("y",yaw),quat("x",-lean)),children=pieces))
    return nodes


def mesh(name):
    base,shape = TERRAIN[name]
    if base=="Amethyst_Cluster":
        return amethyst()
    if base in BUDS or base=="Prism_Fixture":
        lamp = base=="Prism_Fixture"
        stage = 2 if lamp else BUDS.index(base)
        nodes=[box("Root",(0,1,0),(9,2,9),FRAME if lamp else FROST)]
        for i in range(1 if lamp else 1+stage):
            angle = 2*pi*i/3
            x,z = (0,0) if not i else (7*cos(angle),7*sin(angle))
            h = 16 if lamp else 6+stage*6 if i==0 else 6+3*stage-i
            width = 4 if lamp or i else 5+stage
            for j,(y,thick,span) in enumerate(((h/2-2,h-4,width),(h-3,2,width-1),(h-1,2,width-3))):
                nodes.append(box(f"Spire{i}_{j}",(x,y+2 if i==0 else y,z),(span,thick,span),
                                 {"*":plate(PLASMA,2),"front":plate(FROST,2+j),"top":plate(ICE,3)},
                                 True,quat("y",35+15*i)))
        return nodes
    if base in ("Prism_Glass","Radiant_Glass","Matrix_Frame"):
        frame = base=="Matrix_Frame"
        c = STEEL if frame else ICE if base=="Radiant_Glass" else FROST
        t=4 if frame else 1
        bars=[]
        for axis in range(3):
            for i in (-1,1):
                for j in (-1,1):
                    dims=[t,t,t]
                    dims[axis]=32 if axis==0 else 32-2*t
                    pos=[0,16,0]
                    pos[(axis+1)%3]+=i*(16-t/2)
                    pos[(axis+2)%3]+=j*(16-t/2)
                    bars.append(box(f"Rail{axis}_{i}_{j}",tuple(pos),tuple(dims),c,base=="Radiant_Glass"))
        if not frame:
            for i in range(4):
                bars.append(box(f"Reflection{i}",(-10+3*i,23+i*2,15),(4,1,1),FROST,True))
        return bars
    if base in BUDDING:
        n=BUDDING.index(base)
        nodes=[box("Mineral",(0,16,0),(30,30,30),stone("Prism_Block"))]
        for i in range(6):
            for k in range(4-n):
                pos=[0,16,0]
                axis=i//2
                pos[axis]+=15.5*(2*(i%2)-1)
                pos[(axis+1)%3]+=(k%2*2-1)*5
                pos[(axis+2)%3]+=(k//2*2-1)*5
                size=[6,6,6]
                size[axis]=1
                nodes.append(box(f"Bud{i}_{k}",tuple(pos),tuple(size),PLASMA if n else VIOLET,True))
        return nodes
    if base in ("Meteor_Core","Spent_Core"):
        lit=base=="Meteor_Core"
        nodes=[box("Core",(0,16,0),(30,30,30),stone(base))]
        for side in (-1,1):
            for k in range(3):
                dims=[10,10,10]
                dims[k]=1
                pos=[0,16,0]
                pos[k]+=side*15.5
                nodes.append(box(f"Seal{k}_{side}",tuple(pos),tuple(dims),AMBER if lit else CARBON,lit))
        return nodes
    nodes=[]
    for i,(lo,hi) in enumerate(pieces(name) or [((-16,0,-16),(16,32,16))]):
        nodes.append(box(f"Stone{i}",tuple((p+q)/2 for p,q in zip(lo,hi)),tuple(q-p for p,q in zip(lo,hi)),stone(base)))
    return nodes


def chest(name, angle=0):
    texture=stone(name.removesuffix("_Chest"))
    # The lid turns around a shaft just inside the back wall. Its bevel leaves
    # enough room for the raised crown to clear a neighbouring block at 70°.
    hinge=Node("Hinge",(0,21,-10),quat("x",-angle)).add(
        box("Lid",(0,3,12),(30,6,24),texture),
        box("Ridge",(0,7,13),(26,2,16),texture),
        box("Lining",(0,-.5,10),(20,1,18),CARBON),
        box("Latch",(0,-1,23.5),(6,8,2),STEEL),
        box("Key",(0,-1,25),(4,4,1),AMBER,True))
    body=[box("Base",(0,1,0),(29,2,27),FRAME),
          box("Floor",(0,3,0),(28,2,26),CARBON),
          box("Spine",(0,20,-11.5),(28,2,3),STEEL),
          box("Lip",(0,20,11.5),(27,2,2),ICE,True),
          box("Tray",(0,4.5,0),(20,1,18),FRAME)]
    for i in (-1,1):
        body.extend([box(f"Wall{i}",(0,11.5,i*11.5),(28,15,3),texture),
                     box(f"Side{i}",(i*12.5,11.5,0),(3,15,20),texture),
                     box(f"Seal{i}",(i*12.5,20,.5),(2,2,20),ICE,True),
                     box(f"Clamp{i}",(i*10,17.5,-14),(4,7,2),PEARL),
                     box(f"Brace{i}",(i*12,6,13.5),(3,6,1),STEEL),
                     box(f"Stud{i}",(i*12,7,14.5),(1,1,1),PEARL),
                     box(f"Loop{i}",(i*14.5,13,0),(1,4,11),FRAME),
                     box(f"Handle{i}",(i*15.5,14,0),(1,2,9),STEEL),
                     box(f"Rail{i}",(i*9,5.5,-.5),(1,1,15),STEEL)])
        hinge.add(box(f"Light{i}",(i*7,-1.5,10),(1,1,12),ICE,True))
    return [*body,hinge]


def tank(level=0):
    nodes=[]
    for i in (0,1):
        nodes.append(box(f"Cuff{i}",(0,2+i*28,0),(30,4,30),stone("Sky_Stone")))
        nodes.append(box(f"Fitting{i}",(0,4.5+i*23,0),(26,1,26),STEEL))
    for i in (-12,12):
        for j in (-12,12):
            nodes.append(box(f"Strut{i}_{j}",(i,16,j),(3,24,3),PEARL))
    nodes.append(box("Gauge",(0,16,0),(10,22,10),plate(FRAME,1)))
    for i in range(4):
        nodes.append(box(f"Grad{i}",(0,8+i*5,5.5),(6,1,1),FROST,True))
    if level:
        nodes.append(box("Contents",(0,5+2.5*level,0),(22,5*level,22),FROST))
        nodes.append(box("Waterline",(0,5.5+5*level,0),(22,1,22),ICE,True))
    return nodes


def pylon(axis,ends,phase):
    from infinite_art.pixel import GRAPHITE
    # Work along local Y, then permute the mesh and each collision slab together.
    def turn(p):
        x,y,z=p
        return (y,x,z) if axis=="X" else (x,z,y) if axis=="Z" else p
    def point(p):
        a,b,c=turn(p)
        return a,b+16,c
    parts=[]
    hull=[]
    def beam(name,p,sz,metal,lit=False):
        parts.append(box(name,point(p),turn(sz),metal,lit))
    def bounds(r,low,high):
        hull.append((point((-r,low,-r)),point((r,high,r))))
    low=-16 if ends&1 else -13
    high=16 if ends&2 else 13
    mid=(low+high)/2
    length=high-low
    on=phase=="Ready"
    light=ICE if on else AMBER if phase=="Waiting" else FRAME
    bounds(9,low,high)
    for sign,mask in [(-1,1),(1,2)]:
        if not ends&mask:
            y=sign*14.5
            bounds(12.25,y-1.5,y+1.5)
            beam("Closure"+str(mask),(0,sign*14.4,0),(24,2.8,24),PEARL)
            beam("Seal"+str(mask),(0,sign*15.75,0),(16,.5,16),GRAPHITE)
            for side in (-1,1):
                beam(f"Lock{side}_{mask}",(side*8,y,12*side),(3,1.5,.5),ORANGE)
        else:
            beam("Join"+str(mask),(0,15*sign,0),(12,2,12),STEEL)
    for i,j in ((-7,-7),(7,-7),(-7,7),(7,7)):
        key=str(i)+"_"+str(j)
        beam("Post"+key,(i,mid,j),(3,length,3),STEEL)
        beam("Rib"+key,(i*1.14,mid,j*1.14),(1.5,length,1.5),PEARL)
    beam("Guide",(0,mid,0),(9,length,9),VIOLET if on else CARBON,on)
    for y in (-10,0,10):
        beam("Cuff"+str(y),(0,y,0),(11,3,11),FRAME)
        beam("Line"+str(y),(0,y,0),(11.5,1.5,11.5),light,phase!="Dark")
    return parts,hull


def spatial_anchor():
    parts=[box(f"Cap{k}",(0,1.5+29*k,0),(32,3,32),PEARL) for k in range(2)]
    for x in (-12,12):
        for z in (-12,12):
            parts.append(box(f"Post{x}_{z}",(x,16,z),(3,26,3),STEEL))
    parts.append(box("Beacon",(0,16,0),(12,12,12),PLASMA,True,quat("y",45)))
    for i in range(8):
        a=pi*i/4
        parts.append(box(f"Stator{i}",(11*sin(a),16+11*cos(a),0),(8,3,7),FRAME,False,quat("z",-45*i)))
        parts.append(box(f"Band{i}",(11*sin(a),16+11*cos(a),4),(6,1,1),ICE,True,quat("z",-45*i)))
    return parts


def detector():
    return [box("Body",(0,2,0),(22,4,22),STEEL),box("Rim",(0,5,0),(19,2,19),PEARL),
            box("Face",(0,6.5,0),(16,1,16),FRAME),box("Eye",(0,8,0),(9,2,9),AMBER,True,quat("y",45))]


def accelerator(active=False, pulse=False):
    # Each wafer is set back from the caps. The central body and corner
    # standoffs remain visible through the spaces between the coils.
    nodes=[box("Spine",(0,16,0),(14,26,14),FRAME)]
    for i in range(2):
        nodes.append(box(f"Cap{i}",(0,1.5+29*i,-1 if i==0 else 0),(32,3,30 if i==0 else 32),PEARL))
        nodes.append(box(f"Ring{i}",(0,3.5+25*i,0),(24,1,24),STEEL))
        for k in range(4):
            x,z = [(0,13),(0,-13),(13,0),(-13,0)][k]
            nodes.append(box(f"Wire{i}_{k}",(x,3.5+i*25,z),(16,1,2) if x==0 else (2,1,16),
                             VIOLET if active else CARBON,active))
    for x in (-12,12):
        for z in (-12,12):
            nodes.append(box(f"Brace{x}_{z}",(x,16,z),(3,26,3),STEEL))
            for j in range(2):
                nodes.append(box(f"Boot{x}_{z}_{j}",(x,4.5+23*j,z),(5,3,5),FRAME))
    for i in range(4):
        y=7+6*i
        nodes.append(box(f"Seat{i}",(0,y-.5,0),(20,1,20),CARBON))
        nodes.append(box(f"Coil{i}",(0,y+1,0),(19,2,19),ICE if active else STEEL,active))
        nodes.append(box(f"Core{i}",(0,y+2.5,0),(16,1,16),PLASMA if active else FRAME,active))
    for x in (-11,11):
        nodes.append(box(f"Trim{x}",(x,1.5,15),(10,3,2),PEARL))
    if pulse:
        # At rest both edges of the travelling band are concealed in the caps.
        for i,(u,v) in enumerate([(0,1),(1,0),(0,-1),(-1,0)]):
            for edge,r,span,tint in (("Wake",11,14,plate(VIOLET,3)),("Sweep",11,18,plate(ICE,4))):
                nodes.append(box(f"{edge}{i}",(u*r,2,v*r),(1,1,span) if u else (span,1,1),tint,True))
    nodes.append(box("Socket",(0,1.5,14.5),(12,3,1),CARBON))
    nodes.append(box("Status",(0,1.5,15.5),(8,1,1),ICE if active else ORANGE,active))
    return nodes


def accelerator_hull():
    hull=[((-16,0,-16),(16,3,16)),((-16,29,-16),(16,32,16)),((-7,3,-7),(7,29,7))]
    for y in range(6,28,6):
        hull.append(((-10,y,-10),(10,y+4,10)))
    for x in (-12,12):
        for z in (-12,12):
            hull.append(((x-2,3,z-2),(x+2,29,z+2)))
    return hull


def portable(name):
    if name in ("Survey_Compass","Meteorite_Compass"):
        charged=name=="Meteorite_Compass"
        rim=PEARL if charged else STEEL
        accent=ICE if charged else ORANGE
        nodes=[box("Case",(0,2,0),(20,4,8.3),FRAME),
               box("CaseEnd",(0,2,0),(8.3,3.98,20),FRAME),
               box("Dial",(0,4,0),(16.5,1,7),CARBON),
               box("DialEnd",(0,3.99,0),(7,1,16.5),CARBON),
               box("Crown",(0,3,-10.5),(5,3,3),ORANGE),
               box("Stem",(0,3,-12.5),(3,2,1),STEEL)]
        for i in range(8):
            a=i*pi/4
            spin=quat("y",45*i)
            if i%2==1:
                nodes.append(box(f"Shoulder{i}",(7*sin(a),2,7*cos(a)),(8.3,3.96,6),FRAME,False,spin))
                nodes.append(box(f"Dial{i}",(5*sin(a),3.98,5*cos(a)),(6.85,1,6.5),CARBON,False,spin))
            nodes.extend([box(f"Rim{i}",(9*sin(a),5,9*cos(a)),(7.5,2,1.8),rim,False,spin),
                          box(f"Tick{i}",(7*sin(a),4.75,7*cos(a)),(1,.5,2 if i%2==0 else 1),
                              accent if i%2==0 else STEEL,charged and i%2==0,spin)])
        # +Z is the sight mark at the far edge of the dial. The hand models
        # rotate only the pointer. All 72 steps share the same island layout.
        nodes.append(box("Sight",(0,6.27,9),(1.25,.55,1.4),accent,True))
        pointer=Node("Pointer",(0,5.55,0))
        for s in (-1,1):
            c=accent if s>0 else PEARL
            pointer.add(box(f"Needle{s}",(0,0,s*2.75),(1.55,.8,5.5),c,s>0),
                        box(f"Tip{s}",(0,0,s*5.85),(1.9 if s>0 else 1,.72,1.9 if s>0 else 1),c,s>0,quat("y",45)))
        nodes.append(pointer)
        nodes.extend([box("Pivot",(0,6.5,0),(4,1,4),AMBER,False,quat("y",45)),
                      box("Jewel",(0,7.5,0),(2,1,2),VIOLET if charged else FRAME,charged,quat("y",45))])
        return nodes
    if name=="Phase_Pearl":
        return [box("Orb",(0,8,0),(12,12,12),VIOLET,True,quat("y",40)),box("Halo",(0,8,0),(16,2,16),ICE,True)]
    c={"Sky_Dust":SKY,"Phase_Dust":VIOLET,"Rift_Dust":PLASMA,"Prism_Dust":FROST}[name]
    return [box(f"Pile{i}",(0,1+2*i,0),(16-i*4,2,13-i*3),c,False,quat("y",i*27)) for i in range(4)]
