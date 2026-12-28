"""Glyph hardware. +Z is the operator side. Dimensions are in 32nds of a block."""
from functools import lru_cache
from math import cos, sin, radians
import numpy as np
from infinite_art import pixel as px
from infinite_art.model import Box, Node, quat


def alloy(name, tones):
    return px.Ramp(name, tones.split(), 2)


SHELL = alloy("Bone ceramic", "594647 907574 c0a69c e4ccc1 fff1dd")
GOLD = alloy("Sun gold", "8d3d12 c36614 f5a221 ffcb4a fff79a")
COPPER = alloy("Copper clips", "612b21 9b4619 d87426 ff9e41 ffd179")
BASE = alloy("Basalt", "17151f 27232f 3c3543 534959 746877")
RUBBER = alloy("Tread", "0d0f18 161520 272530 383341 554c59")
GLASS = alloy("Sea glass", "051315 0b2121 113634 194541 245756")
LIGHT = alloy("Aurora", "025047 009489 00dfd0 74fff4 dffffb")
SCARLET = alloy("Garnet", "731322 b72632 fa3b37 ff7865 ffc783")
VIOLET = alloy("Rift", "321551 642290 a847e3 da70fc ffb0ff")
LEAF = alloy("Shoot", "254112 497417 74a923 a2d842 dbff6a")
PAGE = alloy("Parchment", "99776c c4aa96 edd6c1 ffeeda fffff8")
VELLUM = alloy("Reading surface", "96816f b8a083 beab93 c3b29c caba9f")
FACES = [(0,-1,0),(0,1,0),(0,0,-1),(0,0,1),(-1,0,0),(1,0,0)]


@lru_cache(None)
def finish(ramp, key=2):
    def paint(face, w, h):
        x, y = px.grid(w, h)
        tones = key + px.tiles(x,y,73,tw=4,th=3,p=.25).astype(int)
        img = px.image(ramp, tones)
        if min(w,h) >= 2:
            px.border(img, ramp, 0, 0, w-1, h-1, key+1, key, key-1, key-1)
            img[0,0,:3] = ramp(key+2)
        return img
    return paint


def screen(style):
    def paint(_, w, h):
        x, y = px.grid(w, h)
        a = px.image(GLASS, 1 + ((x+y) % 21 < 3).astype(int))
        if style == "Terminal" or "Pocket" in style:
            for i in range(5):
                a[3+i,2+min(i,4-i),:3] = LIGHT(3)
            a[7,6:10,:3] = LIGHT(3)
        if style == "Gilded_Terminal":
            for i, length in enumerate([9,15,12,8,17,13,7]):
                y0 = 2 + i*2
                a[y0,2,:3] = (LIGHT if i%2 else GOLD)(3)
                a[y0,5:5+length,:3] = (LIGHT, VIOLET, LEAF)[i%3](3)
                a[y0,5:8,:3] = LIGHT(2)
        if style == "Runic_Terminal":
            for i in range(6):
                for side in (-1,1):
                    a[3+i,12+i*side,:3]=VIOLET(4)
                    a[13-i,12+i*side,:3]=VIOLET(3)
            a[6:11,12,:3]=GOLD(4)
            a[8,10:15,:3]=GOLD(3)
            a[15,4:21:2,:3]=LIGHT(2)
        if style == "Gilded_Display":
            for j in range(h):
                for i in range(w):
                    peak = 5 + abs(i-16)
                    if j > h*.67 + 1.4*sin(i/3):
                        col = LIGHT(3 if j%3 else 2) if abs(i-14+3*sin(j)) < 3 else LEAF(1+((j//2+i//3)%3))
                    elif j >= peak:
                        col = PAGE(3) if j < 9 else (SHELL if i > 16 else BASE)(3 if (j+i)%6 < 3 else 2)
                    else:
                        col = PAGE(4) if (j in (4,5) and 1<i<9) or (j==3 and 19<i<25) else px.rgb("45c9ef" if j<8 else "91e8f7")
                    a[j,i,:3] = col
        return a
    return paint


def part(label, pos, dims, material, glow=False, rot=None):
    return Box(label, pos, rot or quat("y",0), size=dims,
               paint=finish(material) if isinstance(material,px.Ramp) else material,
               shading="fullbright" if glow else "standard")


def socket(x, y, z, trim=COPPER):
    side = 1 if x>0 else -1
    return [part("Socket",(x,y,z),(1.5,10,10),trim),
            part("Lining",(x+side*.85,y,z),(.5,7,7),RUBBER),
            part("Contact",(x+side*1.24,y,z),(.4,4,3),LIGHT,True)]


def panel(name):
    runic = name=="Runic_Terminal"
    gold = name.startswith("Gilded") or runic
    shell = VIOLET if runic else GOLD if gold else SHELL
    monitor = "Display" in name
    back = 3 if monitor else -15
    floor, top = (0,30) if monitor else (2,31)
    bottom = floor+(3 if monitor else 7)
    cy = (bottom+top-3)/2
    height = top-3-bottom
    z = (back+15)/2
    depth = 15-back
    pieces = [
        part("Spine",(0,(floor+top)/2,z-1),(29,top-floor-1,depth-3),BASE),
        part("Recess",(0,cy,13),(27,height,1.5),RUBBER),
        part("Glass",(0,cy,13.9),(25,height-2,.5),{"*": finish(GLASS), "front":screen(name)},True),
        part("Brow",(0,top-1.5,z),(30,3,depth),shell),
        part("Chin",(0,(bottom+floor)/2,z),(30,bottom-floor,depth),shell),
        part("Hatch",(0,top+.25,z-1),(21,.5,depth-7),BASE)]
    for side in (-1,1):
        pieces.append(part("Pillar",(14*side,cy,z),(2,height,depth),shell))
        if gold or not monitor:
            for y in (bottom+1,top-1.75):
                pieces.append(part("Clasp",(13.65*side,y,12.8),(4.7 if gold else 3,4 if gold else 2,6), GOLD if gold else COPPER))
        if not monitor:
            for k in (-1,1):
                pieces.append(part("Foot",(side*12,1.35,k*12),(5,2.7,5),RUBBER))
            pieces.extend(socket(side*14.5,20,-1,GOLD if gold else COPPER))
            for i in range(3):
                vent="Vent"+("Left" if side<0 else "Right")+str(i)
                pieces.append(part(vent,(14.6*side,5+i*2.6,-1),(.5,1.5,17),RUBBER))
            pieces.append(part("RoofLatch",(side*9,31.5,side*11),(4,1,4),COPPER))
    if not monitor:
        pieces += [part("RearSocket",(0,16,-15),(12,12,2),COPPER),
                   part("Reader",(-6,5.5,15.15),(11,2,.7),RUBBER),
                   part("LED",(2,5.5,15.3),(1.5,1.5,.7),LEAF,True),
                   part("Lock",(5,5.5,15.3),(1.5,1.5,.7),GOLD,True),
                   part("Switch",(10,5.5,15.45),(4,4,1),COPPER),
                   part("Power",(10,5.5,15.91),(1,2,.18),GOLD,True)]
        if runic:
            pieces.extend([part("Seal",(0,31.375,0),(9,.75,9),GOLD,rot=quat("y",45)),
                           part("Enamel",(0,31.8,0),(6,.4,6),VIOLET,True,rot=quat("y",45))])
            for s in (-1,1):
                pieces.append(part("Bind",(s*14.9,16,-10),(.5,25,3),GOLD))
    else:
        for side in (-1,1):
            pieces.append(part("PortFoot",(side*14.75,15,4),(2.5,9,6),COPPER))
        if gold:
            pieces.extend(socket(14.5,15,9,GOLD))
    return pieces


def display_tile(gold, joined, shade):
    """Front-view neighbours are left, right, above, below. Only outside edges have trim."""
    shell = GOLD if gold else SHELL
    left, right, above, below = (joined & b for b in (1,2,4,8))
    x0, x1 = (-16 if left else -12), (16 if right else 12)
    y0, y1 = (0 if below else 4), (32 if above else 28)
    x, y = (x0+x1)/2, (y0+y1)/2
    def dark(face,w,h):
        return np.broadcast_to(shade,(h,w,4)).copy()
    # Full bleed at joined edges. Inset only the exposed edges so the frame,
    # backing and clasp never fight for the same face from a grazing angle.
    def backing(label, inset, z, depth, material):
        # The live pane spans the join. Step the hidden backing layers inwards.
        edge = inset-1.25
        a,b = -16+(edge if left else inset), 16-(edge if right else inset)
        c,d = edge if below else inset, 32-(edge if above else inset)
        return part(label,((a+b)/2,(c+d)/2,z),(b-a,d-c,depth),material)
    pieces = [backing("Spine",1.5,8,9,BASE),
              backing("Recess",2,13,1.5,RUBBER),
              part("Glass",(x,y,13.9),(x1-x0,y1-y0,.5),dark,True)]
    lo,hi = (-16 if left else -15.25), (16 if right else 15.25)
    for edge,level in ((above,30.375),(below,1.625)):
        if not edge:
            pieces.append(part("Rail",((lo+hi)/2,level,9),(hi-lo,2.75,12),shell))
    base,top = (0 if below else 3), (32 if above else 29)
    for edge,side in ((left,-1),(right,1)):
        if edge:
            continue
        pieces.append(part("Pillar",(14*side,(base+top)/2,9),(2,top-base,12),shell))
        if gold:
            for end,level in ((above,29.5),(below,2.5)):
                if not end:
                    pieces.append(part("Clasp",(13.5*side,level,13),(5,5,5.5),GOLD))
    for edge,side in ((left,-1),(right,1)):
        if not edge:
            pieces.append(part("PortFoot",(side*14.75,16,4),(2.5,9,6),COPPER))
    if gold and not right:
        pieces.extend(socket(14.5,16,9,GOLD))
    return pieces


def rover(name, bare=False):
    gold = name.startswith("Gilded")
    shell = GOLD if gold else SHELL
    tool = name != "Rover" and not bare
    x = 2 if tool else 0
    nodes = [part("Axle",(0,6,0),(24,5.5,16),BASE),
             part("Body",(x,15,0),(21,13,20),BASE),
             part("Bumper",(x,10,1),(22,4,21),shell),
             part("Lid",(x,21,0),(22,3,22),shell),
             part("Cover",(x,22.75,-1),(14,.5,14),BASE),
             part("Visor",(x,15.75,10.2),(18,7.5,1.2),RUBBER),
             part("Glass",(x,15.75,11),(15,5.5,.55),GLASS)]
    for s in (-1,1):
        nodes.extend([part("Eye",(x+4*s,16,11.5),(2.6,2.6,.6),LIGHT,True),
                      part("Cheek",(x+10*s,15.75,10),(2,7.5,3),shell),
                      part("Clip",(x+10*s,16,9.6),(3,2.5,5),COPPER),
                      part("Rim",(x+s*9,22.5,-6),(3,1.5,5),COPPER),
                      part("Track",(s*10,4.5,0),(7,8,22),RUBBER),
                      part("TrackInset",(s*13.5,4.5,0),(.5,6,18),BASE)])
        for i in (-1,0,1):
            nodes.append(part("Wheel"+str((s+1)//2*3+i+1),(s*14,4.5,6*i),(1.5,4.5,4.5),finish(SHELL,1)))
        for i,(y,z,angle) in enumerate(TRACK):
            pin=Node(("Port" if s<0 else "Starboard")+str(i),(s*10,y,z))
            nodes.append(pin.add(part("Shoe",(0,0,0),(7.4,1,1.9 if angle%90 else 2.65),BASE,rot=quat("x",angle))))
        if s>0 or not tool:
            nodes.extend(socket(x+s*10.5,16,-2))
    if tool:
        mount = Node("Arm",(-11,17.5,-1),quat("x",-23))
        mount.add(part("Handle",(0,0,0),(2.8,18,2.8),finish(COPPER,1)),
                  part("Clutch",(1,-3,0),(7,4,4),COPPER))
        if gold:
            mount.add(part("Guard",(0,2,0),(3,2,9),GOLD),
                      part("Blade",(0,8.5,0),(2,11,4),LIGHT,True),
                      part("Point",(0,14,0),(1.4,2,2),LIGHT,True))
        else:
            metal = px.STEEL if name=="Quarry_Rover" else COPPER
            mount.add(part("Head",(0,9,0),(3.5,3,10),metal))
            for side in (-1,1):
                if side < 0 and metal == COPPER:
                    continue
                mount.add(part("Edge",(0,7.5,6*side),(3,3,4),metal),
                          part("Tooth",(0,5.5,8*side),(2,3,2),metal))
        nodes.append(mount)
    if name == "Orchard_Rover":
        nodes += [part("Soil",(x,23.4,0),(12,1.5,11),finish(COPPER,0)),
                  part("Stem",(x,26,0),(1.5,5,1.5),LEAF)]
        for s in (-1,1):
            nodes.append(part("Leaf",(x+2.6*s,28,s*.2),(6,2.5,3.5),LEAF,rot=quat("z",s*25)))
    return nodes


TRACK = [(8.5,3*i,0) for i in range(-3,4)] + [(7.5,11,45),(4.5,12,90),(1.5,11,135)] + [
    (.5,3*i,180) for i in range(3,-4,-1)] + [(1.5,-11,225),(4.5,-12,270),(7.5,-11,315)]


def cabinet(name):
    drive = name in ("Disk_Dock","Press")
    top = 20 if drive else 30
    z = -4 if drive else 0
    front = 6 if drive else 15
    depth = (front-z)*2
    nodes = [part("Case",(0,top/2+1,z),(28,top-2.75,depth-1),BASE),
             part("Roof",(0,top-1,z),(29,2,depth),SHELL),
             part("Lid",(0,top+.35,z),(20,.7,depth-4),BASE)]
    for s in (-1,1):
        nodes += [part("Foot",(s*11,1,z),(5,2,depth-2),RUBBER),
                  part("Cheek",(s*13,top/2+1,front-1),(3,top-3,2.75),SHELL)]
        nodes.extend(socket(s*14.56,top/2+1,z))
        for y in (3,top-1):
            nodes.append(part("Cap",(s*13,y,front-1),(4,4,4),COPPER))
    if drive:
        for y in (5,16):
            nodes.append(part("Surround",(0,y,front-1),(24,6,3),SHELL))
        paper = name == "Press"
        nodes += [part("Mouth",(0,10.5,front-1),(22,5,2),RUBBER),
                  part("Lens",(9,15,front+.5),(2.6,2.6,.35),RUBBER),
                  part("Pilot",(9,15,front+.75),(2,2,.6),LEAF,True)]
        sheet = Node("Output",(0,9.5,10),quat("x",24 if paper else 9))
        sheet.add(part("Sheet",(0,0,0),(15, .5 if paper else 1.5,11),PAGE if paper else px.COBALT))
        if paper:
            nodes += [part("Feeder",(0,22,-6),(21,4,8),RUBBER),
                      part("Stock",(0,26,-6),(15,11,2),PAGE,rot=quat("x",-14))]
            for i in range(4):
                sheet.add(part("Type",(-1,.35,2*i-2),(11-i,.2,.9),finish(SHELL,1)))
        else:
            sheet.add(part("Label",(0,.85,2),(9,.3,4),PAGE))
        nodes.append(sheet)
    else:
        for i in range(8):
            a = radians(i*45)
            nodes.append(part("Siren",(11*sin(a),16+11*cos(a),15-i%2*.25),(9.15,3,2),COPPER,rot=quat("z",-45*i)))
            nodes.append(part("Cone",(7*sin(a),16+7*cos(a),14.7-i%2*.25),(6,3,1.6),RUBBER,rot=quat("z",-45*i)))
        nodes.append(part("Driver",(0,16,15.2),(5,5,1.6),BASE))
    return nodes


def network(name):
    if name=="Rune_Relay":
        pieces=[part("Case",(0,16,0),(27,26,25),BASE),
                part("Front",(0,16,12.3),(25,23,1.2),RUBBER),
                part("Cap",(0,29,0),(29,2,27),VIOLET),
                part("Sole",(0,1.5,0),(29,3,27),RUBBER)]
        for s in (-1,1):
            pieces+=socket(14*s,16,-1,GOLD)
            for d in (-1,1):
                pieces.append(part("Corner",(12*s,16,11*d),(5.5,28.5,5.5),GOLD))
            pieces.append(part("Line",(0,16+s*11,13.6),(19,1,.8),VIOLET,True))
        dial=Node("Dial",(0,16,14))
        for i in range(8):
            a=i*45
            dial.add(part("Runestone",(8*sin(radians(a)),8*cos(radians(a)),i%2*.2),(6.5,2,1.6),
                          GOLD if i%2 else VIOLET,i%2==0,rot=quat("z",-a)))
        dial.add(part("Needle",(0,3,.8),(1,7,1),LIGHT,True),
                 part("Jewel",(0,0,1),(5,5,1.6),VIOLET,True,rot=quat("z",45)))
        return pieces+[dial]
    if name == "Signal_Relay":
        nodes = [part("Core",(0,15,0),(26,26,26),BASE)]
        for x in (-11,11):
            for z in (-11,11):
                for y in (4,26):
                    nodes.append(part("Guard",(x,y,z),(6,6,6),SHELL))
        for axis in range(3):
            dim = [1.65+.25*axis]*3
            dim[axis] = 27
            for s in (-13,13):
                for k in (-1,1):
                    p = [0,15,0]
                    p[(axis+k)%3] += s
                    nodes.append(part("Line",p,dim,SCARLET,True))
        for i,(x,y,z) in enumerate(FACES):
            nodes += [part("Pad",(13.8*x,15+13.8*y,13.8*z),tuple(1.4 if v else 9 for v in FACES[i]),COPPER),
                      part("Lens",(15*x,15+15*y,15*z),tuple(2 if v else 5 for v in FACES[i]),SCARLET,True)]
        return [Node("Relay",(0,1,0)).add(*nodes)]
    if name == "Link_Port":
        # A full six-face junction. Every socket meets a cable at the block boundary.
        nodes = [part("Back",(0,16,0),(26,26,24),SHELL),
                 part("Jack",(0,16,13),(18,16,3),COPPER),
                 part("Socket",(0,16,14.75),(14,12,1.5),RUBBER),
                 part("Pin",(0,13,15.75),(8,2,.5),LIGHT,True)]
        for i,v in enumerate(FACES):
            if v==(0,0,1): continue
            for label,mid,length,width,metal in (("Mount",13.25,3,14,COPPER),("Collar",15.25,1.5,11,BASE)):
                pos=tuple(c+d*mid for c,d in zip((0,16,0),v))
                nodes.append(part(label+str(i),pos,tuple(length if d else width for d in v),metal))
        for x in (-10,10):
            for y in (6,26):
                nodes.append(part("Rivet",(x,y,12.5),(2,2,1.5),BASE,True))
        return nodes
    rift = name=="Rift_Radio"
    nodes = [part("Base",(0,4.5,0),(30,8,20),BASE if rift else SHELL),
             part("Hatch",(0,8.75,0),(22,.5,16),RUBBER),
             part("Lights",(0,4,10.3),(21,4,1),RUBBER)]
    for i in (-1,0,1):
        nodes.append(part("Indicator"+str(i+1),(4*i,4,11),(2.2,2.2,.6),VIOLET if rift else (LIGHT if i==0 else LEAF),True))
    for x in (-11,11):
        nodes.append(part("Feet",(x,.5,0),(5,1,19),RUBBER))
        if rift:
            nodes += [part("Bridge",(x,13,0),(4,13,6),BASE),
                      part("Tip",(x*.9,19.5,0),(5,3,5),VIOLET),
                      part("Coil",(x,11,0),(5,3,7),COPPER)]
    if rift:
        prism = Node("Prism",(0,19,0),quat("y",32))
        prism.add(part("Gem",(0,0,0),(8,8,8),VIOLET,True,quat("z",45)))
        nodes.append(prism)
    else:
        nodes += [part("Cuff",(10,9,-5),(5,3,5),COPPER),part("Mast",(10,16,-5),(2.5,14,2.5),BASE),
                  part("Beacon",(10,23,-5),(4.5,4.5,4.5),LIGHT,True)]
    return nodes


def plate(joined=False):
    # Recessed sea-glass socket on a ceramic tile. Local -Y is always the mounting surface.
    nodes=[part("Gasket",(0,.75,0),(20,1.5,20),RUBBER),
           part("Tile",(0,2.5,0),(22,2.5,22),SHELL),
           part("Lip",(0,4.25,0),(14,1.5,14),COPPER),
           part("Jack",(0,5,0),(11,1.5,11),GLASS),
           part("Core",(0,5.875,0),(7,1,7),LIGHT,True)]
    for x in (-1,1):
        for z in (-1,1):
            nodes.extend([part("Tab",(x*9,2.75,z*9),(4.5,3.5,4.5),COPPER),
                          part("Screw",(x*9,4.625,z*9),(2,.75,2),BASE)])
    for i,d in enumerate((-1,1)):
        nodes.extend([part("SocketX"+str(i),(d*9,3.875,0),(2,.75,10),BASE),
                      part("SocketZ"+str(i),(0,3.875,d*9),(10,.75,2),BASE),
                      part("Spark"+str(2*i),(d*9,4.4,0),(1.25,.75,7),LIGHT,True),
                      part("Spark"+str(2*i+1),(0,4.4,d*9),(7,.75,1.25),LIGHT,True)])
    hull=[((-11.25,0,-11.25),(11.25,4.75,11.25)),((-7,4.75,-7),(7,6.375,7))]
    if joined:
        nodes.extend([part("Sleeve",(0,7.25,0),(10,2.75,10),COPPER),
                      part("Lock",(0,8.5,0),(10.5,1,10.5),GOLD),
                      part("Stem",(0,10.5,0),(7,3,7),RUBBER)])
        hull.append(((-5.25,6.375,-5.25),(5.25,12,5.25)))
    return nodes,hull


def cable(mask):
    nodes = [part("Knot",(0,16,0),(8,8,8),BASE)]
    hull = [((-4,12,-4),(4,20,4))]
    for i, v in enumerate(FACES):
        if not mask & (1<<i):
            continue
        for name,offset,width,length,colour in (("Lead",8,7,8,RUBBER),("Ring",9,7.5,1,BASE),
                                                ("Collar",13.9,10,4,COPPER),("Band",15.5,10.5,1,GOLD)):
            pos = tuple(d*offset+c for d,c in zip(v,(0,16,0)))
            dims = tuple(length if d else width for d in v)
            nodes.append(part(name+str(i),pos,dims,colour))
        hull.append(tuple(tuple(c+(10*d+sign*(6 if d else 5.25)) for d,c in zip(v,(0,16,0))) for sign in (-1,1)))
    return nodes,hull


def copper_sign():
    nodes=[
        part("Foot",(0,1,0),(18,2,10),BASE),
        part("Step",(0,2.5,0),(12,1,7),COPPER),
        part("Post",(0,8,0),(4,11,4),finish(COPPER,1)),
        part("Collar",(0,10.5,0),(6,2,5),COPPER),
        part("Board",(0,20,-.4),(29,15,3),BASE),
        part("Enamel",(0,20,1.2),(26,12,.8),finish(GLASS,1)),
        part("Seal",(0,12.75,1.85),(6,2,.6),COPPER),
        part("Light",(0,12.75,2.2),(3,1,.4),LIGHT,True)]
    for side in (-1,1):
        nodes += [part("End",(side*13.75,20,0),(2,14,3.5),finish(COPPER,1)),
                  part("Rail",(0,20+7*side,0),(27,2,3.5),COPPER)]
        for row in (-1,1):
            nodes += [part("Bracket",(side*13.5,20+6.5*row,0),(3,3.5,4),COPPER),
                      part("Stud",(side*13.5,20+6.5*row,2),(1,1,.6),GOLD)]
    return nodes


def maker_head(name,worn=False):
    # The same faceted ceramic shell at prop and character scale. Leave the bottom open for the neck.
    parts=[]
    owl=name=="Archivist_Head"
    shell=SHELL if owl else BASE
    trim=GOLD if owl else COPPER
    def put(label,xyz,size,mat,lit=False,tilt=0):
        scale=2 if worn else 1
        cx,cy,cz=xyz
        pos=(cx*scale,(cy-10)*scale if worn else cy,cz*scale)
        parts.append(part(label,pos,tuple(v*scale for v in size),mat,lit,quat("z",tilt)))
    put("Crown",(0,19,0),(17,2,17),shell)
    put("Rear",(0,10,-8.5),(17.5,18,2),shell)
    put("Brow",(0,17.5,8.5),(19,4,3),shell)
    put("Chin",(0,2,8.5),(18.5,4,3),shell)
    put("Visor",(0,9.7,8.75),(16.5,13,1.5),GLASS)
    put("Mouth",(0,3,10.25),(8,1.5,1),BASE)
    for side,hand in ((1,"Left"),(-1,"Right")):
        put(hand+"Cheek",(side*8.75,9.5,0),(2,18,17),shell)
        put(hand+"Edge",(side*8,2.25,0),(2,4,18),trim)
        put(hand+"Temple",(side*10,10,0),(2,8,7),trim)
        put(hand+"Pivot",(side*11,10,0),(1.2,5,4),BASE)
        put(hand+"Rivet",(side*11.8,10,0),(.8,2,2),VIOLET if owl else LIGHT,True)
        if owl:
            put(hand+"Ear",(side*6.6,20,0),(5,7,6),trim,tilt=-side*22)
            put(hand+"Ring",(side*4.5,10.5,10),(8,8,2),GOLD)
            put(hand+"Window",(side*4.5,10.5,11),(6,6,1.25),RUBBER)
            put(hand+"Iris",(side*4.5,10.5,11.9),(3.5,4,.75),VIOLET,True)
            put(hand+"Gleam",(side*4.5-.6,11.5,12.4),(1.2,1.2,.5),PAGE,True)
            put(hand+"Brow",(side*5.2,15.5,11.5),(10,2.6,2),SHELL,tilt=side*15)
        else:
            put(hand+"Gasket",(side*8.7,10,9.25),(2.4,13,1.8),COPPER)
            put(hand+"Vent",(side*6.5,18,10),(2,2,1),GOLD)
    if owl:
        put("Beak",(0,7,11.8),(3.3,3.3,3.6),COPPER,tilt=45)
        put("Seal",(0,17,10.6),(3.3,3.3,2),GOLD,tilt=45)
        put("Jewel",(0,17,11.8),(2,2,.7),VIOLET,True,45)
    else:
        put("Lid",(0,19.5,0),(20,2.5,20.5),COPPER)
        put("Optic",(0,10.5,10.3),(13,12,2.5),GOLD)
        put("Socket",(0,10.5,11.8),(11,10,2),BASE)
        put("Lens",(0,10.5,13),(9,8,1),GLASS)
        put("Eye",(0,10.5,13.9),(4.5,5,1),LIGHT,True)
        put("Reflection",(-1,11.6,14.5),(1.5,1.5,.5),PAGE,True)
        put("Aerial",(6,23,-5),(1.5,6,1.5),GOLD)
        put("Tip",(6,26,-5),(3,3,3),LIGHT,True)
    return parts


def script_stand(state="Loaded"):
    """A sloping proofing cradle with spring clamps, a copper column and a brass page dial."""
    nodes=[part("Foot",(0,1.5,0),(23,3,19),BASE),
           part("Skirt",(0,3.5,0),(21,2,17),SHELL),
           part("Waist",(0,5,0),(15,1.5,13),COPPER),
           part("Pedestal",(0,11,-1),(10,12,9),SHELL),
           part("Inset",(0,8,3.75),(6,6,.75),BASE),
           part("Readout",(0,8,4.375),(3.5,3.5,.75),COPPER,False,quat("z",45)),
           part("Gem",(0,8,5),(2,2,1),LIGHT if state else GLASS,True,quat("z",45))]
    for side in (-1,1):
        for back in (-1,1):
            nodes.append(part("Toe",(side*9.5,2.125,back*7.5),(4.5,3.75,4.5),COPPER))
        nodes.extend([part("Rib",(side*5.25,11,-1),(2,11,7),BASE),
                      part("Hinge",(side*6,16,-1),(3,6,6),COPPER),
                      part("Pin",(side*7.7,16,-1),(1,3,3),GOLD)])
    # Positions on the cradle are in the local frame of the tilted back plate.
    theta=radians(-31)
    def desk(name,xyz,size,metal,lit=False):
        x,y,z=xyz
        nodes.append(part(name,(x,19.3+y*cos(theta)-z*sin(theta),y*sin(theta)+z*cos(theta)),
                          size,metal,lit,quat("x",-31)))
    desk("Tray",(0,0,0),(28,21,3),BASE)
    desk("Mat",(0,0,1.75),(25,18,.75),RUBBER)
    desk("Lip",(0,-10,2),(25,2,5),COPPER)
    desk("Edge",(0,-9,4.2),(22,.75,1),GOLD)
    for side in (-1,1):
        desk("Stile",(side*13.2,0,1),(2,20,2),SHELL)
        for end in (-1,1):
            desk("Binding",(side*12.5,end*9.5,.875),(4,3.25,4.5),COPPER)
            desk("Tack",(side*12.5,end*9.5,3.125),(1.5,1.5,.75),GOLD)
        desk("Clamp"+str(int(side>0)),(side*12,0,3.625),(4,5.5,1.75),GOLD)
        desk("Stud"+str(int(side>0)),(side*12,0,4.75),(2,2.5,.75),LIGHT if state else GLASS,True)
    if state=="Loaded":
        desk("Cover",(0,0,2.375),(23.5,17,.75),COPPER)
        desk("Spine",(0,.125,3.25),(1.5,16.25,1),VELLUM)
        for side in (-1,1):
            desk("Pages",(side*5.6,.125,3.15),(10.5,15.75,1.25),PAGE)
            desk("Header",(side*5.75,5.375,3.95),(6.5,1,.375),COPPER)
            for line,length in enumerate((7,5,7,6,4)):
                desk("Script",(side*5.6+(length-7)/2,2.75-1.75*line,3.95),(length,.625,.375),BASE)
        desk("Marker",(7,-7.5,4),(2,5.75,.5),SCARLET)
        desk("Tip",(7,-10.5,4.5),(2.25,1.5,1),GOLD)
    elif state:
        live=state.endswith("Live")
        desk("Shell",(0,0,3.125),(13.25,17.5,2.25),GOLD if state.startswith("Gilded") else SHELL)
        desk("Bezel",(0,1,4.5),(11.5,13.5,.75),RUBBER)
        desk("Panel",(0,1,5),(10,12,.5),{"*":finish(GLASS),"front":screen("Pocket")} if live else GLASS,live)
        desk("Key",(0,-7,4.625),(5,1.25,.75),COPPER)
        desk("Power",(4.5,-7,4.625),(1.25,1.25,.75),LIGHT if live else GLASS,True)
    return nodes


def build(name):
    if name=="Script_Stand":
        return script_stand()
    if name.endswith("_Head"):
        return maker_head(name)
    if name=="Field_Case":
        nodes=[part("Pack",(0,11,0),(24,19,14),RUBBER),
               part("Cap",(0,20,0),(25,6,15),COPPER),
               part("Bottom",(0,2,0),(25,4,15),BASE),
               part("Grip",(0,26,0),(12.5,2,3),BASE),
               part("Escutcheon",(0,14,7.75),(8,8,2),GOLD),
               part("Lock",(0,14,9),(5,5,1),GLASS),
               part("Pilot",(0,14,9.75),(3,2,1),LIGHT,True)]
        for s in (-1,1):
            nodes.extend([part("Stitch",(s*8,11.5,0),(3,22.5,16),SHELL),
                          part("Clasp",(s*8,16,8.125),(4.5,5,1.5),COPPER),
                          part("GripFoot",(s*5,24,0),(2,4,3.5),GOLD)])
        return nodes
    if name=="Print_Frame":
        nodes=[part("Backing",(0,16,-15),(26,30,2),BASE),
               part("Mat",(0,16,-13.75),(24,28,1),RUBBER),
               part("Parchment",(0,16,-13),(22,26,.75),VELLUM,True)]
        for s in (-1,1):
            nodes.extend([part("Stile",(s*12.5,16,-13),(2.5,30,4),COPPER),
                          part("Rail",(0,16+14*s,-13),(24,2.5,4),COPPER),
                          part("Clip"+str(int(s>0)),(0,16+13*s,-11.25),(7,2.25,1.5),GOLD),
                          part("Inlay",(s*11.3,16,-11.5),(.75,26,1.5),GOLD)])
            for t in (-1,1):
                nodes.extend([part("Cramp",(s*12.25,16+t*13.75,-12.875),(3.5,3.5,4.75),BASE),
                              part("Brass",(s*12.25,16+t*13.75,-10.25),(2.25,2.25,1),GOLD),
                              part("Stone",(s*12.25,16+t*13.75,-9.625),(1.25,1.25,.75),LIGHT,True)])
        return nodes
    if name=="Link_Plate":
        return plate()[0]
    if name=="Copper_Sign":
        return copper_sign()
    if "Pocket" in name:
        return [part("Shell",(0,12,0),(14,22,3),GOLD if name.startswith("Gilded") else SHELL),
                part("Screen",(0,14,1.75),(12,15,1),{"*":finish(GLASS), "front":screen(name)},True),
                part("Band",(0,19,-1.6),(12,3,1),BASE),
                part("Pilot",(3.5,19,-2.25),(3,1.5,.75),GLASS,True),
                part("PilotFront",(4.5,4,2),(1.75,1.75,.75),GLASS,True),
                part("Grille",(-2,19,-2.2),(5,1.5,.65),COPPER),
                part("Key",(0,4,2),(4,2,1),COPPER)]
    if name.endswith(("Terminal","Display")):
        return panel(name)
    if name.endswith("Rover"):
        return rover(name)
    if name in ("Disk_Dock","Press","Chime"):
        return cabinet(name)
    if name in ("Link_Port","Radio","Rift_Radio","Signal_Relay","Rune_Relay"):
        return network(name)
    if name=="Ink":
        return [part("Bottle",(0,8,0),(10,12,10),BASE),part("Cork",(0,15,0),(7,4,7),COPPER)]
    if name=="Logic_Core":
        return [part("Circuit",(0,9,0),(15,15,2),GLASS), part("Chip",(0,9,2),(8,8,2),LIGHT,True)] + [
            part("Pin",(3*i,3,1.5),(2,3,1),GOLD) for i in range(-2,3)]
    if name=="Disk":
        return [part("Disk",(0,9,0),(16,16,2),px.COBALT),part("Label",(0,6,1.25),(11,6,.5),PAGE),
                part("Shutter",(0,14,1.25),(10,5,.5),px.STEEL)]
    if name=="Archive_Disk":
        return [part("Disk",(0,9,0),(16,16,2),COPPER),
                part("Shutter",(0,14.7,1.25),(10,4.6,.5),GOLD),
                part("Inset",(2.5,14.5,1.65),(1.75,3,.4),BASE),
                part("Label",(0,6.8,1.3),(12.5,9,.6),GLASS),
                part("Seal",(0,6.8,1.8),(5,5,.5),GOLD,rot=quat("z",45)),
                part("Star",(0,6.8,2.2),(2.7,2.7,.5),LIGHT,True,quat("z",45))]+[
            part("Glint",(i*4.1,6.8,1.8),(1.2,1.2,.5),GOLD,True) for i in (-1,1)]
    if name=="Folio":
        pages=[part("Page"+str(i),(.35*i,10.3+.15*i,-.8*i),(15,19,.7),PAGE) for i in range(4)]
        return pages+[part("Twine",(-5.4,10.4,-1.2),(1.5,19.2,3.4),COPPER),
                      part("Knot",(-5.4,8.7,1),(3.6,2,1.4),GOLD)]+[
            part("Ink"+str(i),(1.2,16-i*3,.56),(9-i,.6,.25),BASE) for i in range(5)]
    if name=="Journal":
        return [part("Pages",(0,11,0),(15,19,3.6),PAGE),
                part("Spine",(-7.2,11,0),(3.2,20,5.3),BASE),
                part("Seal",(1,12,3.1),(6,6,1),GOLD,rot=quat("z",45)),
                part("Crystal",(1,12,3.9),(3,3,1),LIGHT,True,quat("z",45)),
                part("Front",(1,11,2.1),(14,20,1),COPPER),
                part("Back",(1,11,-2.1),(14,20,1),COPPER),
                part("Bookmark",(4,1,1.5),(2.3,2,.4),SCARLET)]+[
            part("Band"+str(i),(-7.2,5+i*12,0),(3.6,1.5,5.8),GOLD) for i in range(2)]
    return [part("Page",(0,10,0),(15,19,1),PAGE)] + ([
        part("Line",(-.5,16-i*3,.6),(11-i,.5,.25),BASE) for i in range(5)] if name=="Print" else [])
