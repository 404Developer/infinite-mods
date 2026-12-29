"""Open-frame ring blocks and thin, wall-mounted emitters."""
from infinite_art.model import quat, Model
from infinite_art import pixel as px
from infinite_art.pixel import AMBER, CARBON, FRAME, PEARL, STEEL, VIOLET
from lattice_models import ICE, PLASMA, ORANGE, box
from lattice_tools import pigment, PALETTE

PANELS={"Bright_Panel":15,"Illuminated_Panel":8,"Dark_Panel":3}
MACHINES={"Pulse_Charge","Quantum_Ring","Quantum_Link",*PANELS}


def indicator(channels,used,direction=None):
    # Eight points across, one row per bank. Keep the shared atlas layout.
    # Every visible face stands clear of the block mesh by 1/4 model unit.
    dense=channels==32
    span=14 if dense else 10
    side=span*2
    def display(_,w,h):
        image=px.fill(w,h,CARBON,0)
        image[:,:,3]=0
        x0=(w-18)//2
        y0=(h-(channels//8)*4-1)//2
        image[y0:y0+1+channels//2,x0:x0+18,3]=1
        for i in range(channels):
            x=x0+1+(i%8)*2+int(i%8>=4)
            y=y0+1+(i//8)*4
            light=ORANGE if used==channels else ICE
            px.rect(image,light if i<used else FRAME,3 if i<used else 1,x,y,x,y+2)
        return image
    board=box("Meter",(0,0,0),(side,)*3,display,True)
    board.stretch=((span+.5)/side,)*3
    if direction is not None:
        # The exposed sleeve starts outside the hub and stops short of the
        # ferrule. Keep the existing UV layout for every direction and dye.
        start,end=span/2+.5,13.5
        board=box("Branch",(0,0,0),(side,)*3,display,True)
        board.stretch=tuple((end-start if v else span-.5)/side for v in direction)
    return Model([board])


def researcher():
    # Docking assistant. Separate shell cheeks frame a recessed instrument visor.
    pieces=[
        box("Chassis",(0,15,0),(14,9,10),FRAME),
        box("Visor",(0,15.5,5.25),(14,7,1),CARBON),
        box("Brow",(0,20,0),(17,2,13),PEARL),
        box("Top",(0,21.5,-1),(12,1,9),STEEL),
        box("Vanes",(0,22.25,-2),(9,.5,5),FRAME),
        box("Chin",(0,11,0),(16,2,12),PEARL),
        box("Neck",(0,9,0),(6,2,7),STEEL),
        box("Console",(0,7,0),(12,3,9),PEARL),
        box("Badge",(3,7,4.75),(3,2,1),ORANGE),
        box("Motor",(0,4.5,0),(9,2,8),FRAME),
        box("Emitter",(0,3,0),(7,1,6),ICE,True),
        box("Aerial",(-6,23,-3),(1,6,1),FRAME),
        box("Ping",(-6,26,-3),(2,2,2),ORANGE,True),
        box("Reader",(0,7,5),(2.5,2,1),PLASMA,True,quat("z",45))]
    for s in (-1,1):
        pieces.extend([
            box(f"Cheek{s}",(s*8,15.5,0),(2,7,12),PEARL),
            box(f"Side{s}",(s*9.5,15,-1),(1,5,7),STEEL),
            box(f"Beacon{s}",(s*10.25,15,-1),(.5,1,5),ICE,True),
            box(f"Lens{s}",(s*3,16,5.875),(2,3.5,.5),ICE,True),
            box(f"Focus{s}",(s*3,16.75,6.25),(1,1,.25),PEARL,True),
            box(f"Pivot{s}",(s*7,8,0),(3,2,4),STEEL),
            box(f"Arm{s}",(s*9,7,1),(3,5,5),PEARL,False,quat("z",s*16)),
            box(f"Gripper{s}",(s*9.5,5,4),(4,2,3),FRAME),
            box(f"Clamp{s}",(s*8,5,5),(1,2,3),ORANGE)])
    return Model(pieces)


def face(name):
    if name=="Cable_Anchor":
        parts=[box("Mount",(0,0,-2),(12,7,5),STEEL),box("Strip",(0,0,1),(17,5,2),PEARL),
               box("Grip",(0,0,2.5),(11,2,1),ORANGE)]
        for s in (-1,1):
            parts.extend([box(f"Pin{s}",(s*7,0,2.5),(2,2,1),CARBON),
                          box(f"Support{s}",(s*8,0,-4),(2,4,10),FRAME)])
        return parts
    if name=="Facade":
        return [box("Cladding",(0,0,0),(32,32,2),PEARL),box("Seam",(0,-11,1.25),(32,1,.5),FRAME),
                box("Lamp",(-3,-11,1.5),(19,.5,.5),ICE,True),box("Key",(11,-11,1.5),(3,2,.5),ORANGE)]
    from lattice_terrain import stone
    return [box("Cladding",(0,0,0),(32,32,2),stone(name.removeprefix("Facade_")))]


def hull(name):
    if name in PANELS:
        return [((-14,2,-16),(14,30,-10))]
    if name=="Pulse_Charge":
        return [((-10,0,-9),(10,13,9)),((-4,13,-4),(4,16,4))]
    if name not in ("Quantum_Ring","Quantum_Link"):
        return []
    frame=[]
    for y in (0,27):
        for d in (-16,8):
            frame.extend([((-16,y,d),(16,y+5,d+8)),((d,y,-8),(d+8,y+5,8))])
    for x in (-16,11):
        for z in (-16,11):
            frame.append(((x,5,z),(x+5,27,z+5)))
    if name=="Quantum_Ring":
        frame.append(((-13,2,-13),(13,30,13)))
    else:
        frame.append(((-8,8,-8),(8,24,8)))
    return frame


def mesh(name,colour=None):
    if name in PANELS:
        intensity=PANELS[name]
        ramp=FRAME if colour is None else ICE if colour=="Clear" else pigment(colour)
        return [box("Back",(0,16,-15),(28,28,2),STEEL),box("Bezel",(0,16,-13),(26,26,2),CARBON),
                box("Screen",(0,16,-11.5),(24,24,1),ramp,colour is not None),
                box("Latch",(9,3,-11),(4,2,2),ORANGE)]+[
                box(f"Scale{i}",(-10+i*3,3,-11),(2,1,1),ICE,True) for i in range(1+intensity//7)]
    if name=="Pulse_Charge":
        parts=[box("Foot",(0,1,0),(20,2,18),STEEL),box("Clamp",(0,7,0),(20,10,16),FRAME),
               box("Seal",(0,12,0),(20,2,18),PEARL),box("Pin",(0,14,0),(8,2,8),CARBON),
               box("Button",(0,15.5,0),(6,1,6),AMBER if colour else ORANGE,bool(colour)),
               box("Charge",(0,7,8.5),(5,5,1),AMBER if colour else VIOLET,True,quat("z",45))]
        for side in (-1,1):
            parts.extend([box(f"Band{side}",(side*7,7,0),(3,10,18),ORANGE),
                          box(f"Spark{side}",(side*10,7,0),(1,5,2),ORANGE if colour else ICE,True)])
            if colour:
                parts.append(box(f"Fuse{side}",(side*7,13.5,0),(3,1,12),AMBER,True))
        return parts
    if name=="Entangled_Singularity":
        parts=[box("Bond",(0,11,0),(2,17,2),ICE,True,quat("z",-45))]
        for sign,c in ((-1,PLASMA),(1,VIOLET)):
            p=(5*sign,11+5*sign,0)
            parts.extend([box(f"Centre{sign}",p,(8,8,8),CARBON,False,quat("z",45)),
                          box(f"Orbit{sign}",p,(11,2,11),c,True,quat("z",45))])
        return parts

    return bridge(name,colour)


def bridge(name,state=None):
    from itertools import product
    from math import cos, sin, tau
    from infinite_art.model import Node
    from lattice_models import plate, GRAPHITE

    socket=name=="Quantum_Link"
    live=state=="Linked"
    warn=state=="Conflict"
    present=state in ("Primed","Linked")
    fault=px.Ramp("Fault",["#57151C","#C22421","#FF4939","#FF8470","#FFECCB"],2)
    glow=fault if warn else ICE if live else PLASMA if state else FRAME
    parts=[]
    # A through-frame leaves sight lines open on all three build planes.
    for a,b,c in product((-1,1),repeat=3):
        key=f"{a}_{b}_{c}"
        parts.append(box("Corner"+key,(a*13.5,16+b*13.5,c*13.5),(5,5,4.5),PEARL))
        parts.append(box("Fastener"+key,(a*13.5,16+b*13.5,c*15.875),(2.5,2.5,.25),
                         ORANGE if a*b==-1 else GRAPHITE))
    for a,b in product((-1,1),repeat=2):
        key=f"{a}_{b}"
        parts.extend([box("Beam"+key,(0,16+a*13.5,b*13.5),(22,4,4),PEARL),
                      box("Stay"+key,(a*13.5,16,b*13.5),(4,22,4),FRAME),
                      box("Brace"+key,(a*13.5,16+b*13.5,0),(4,4,22),PEARL),
                      box("Signal"+key,(a*14.625,16,b*14.625),(2,18,2),glow,bool(state))])
    if not socket:
        # The four ports and four corners share the same vented enclosure.
        parts.append(box("Body",(0,16,0),(23,22,23),GRAPHITE))
        for s in (-1,1):
            parts.extend([box(f"Collar{s}",(0,16+s*11,0),(24,3,24),STEEL),
                          box(f"Shell{s}",(0,16+s*13,0),(22,1,22),CARBON),
                          box(f"Edge{s}",(0,16+s*13.6,0),(14,.25,2),glow,bool(state))])
            for i in range(5):
                xx=i*4-8
                k=f"{s}_{i}"
                strip=VIOLET if live and i==2 else glow
                parts.extend([box("Outer"+k,(xx,16,s*12.25),(3,16,2),STEEL),
                              box("Read"+k,(xx,16,s*13.375),(1,12 if live else 5,.5),strip,bool(state)),
                              box("Side"+k,(s*12.25,16,xx),(2,16,3),STEEL),
                              box("Line"+k,(s*13.375,16,xx),(.5,12 if live else 5,1),strip,bool(state))])
        return parts

    for sign in (-1,1):
        for side in (-1,1):
            k=f"{sign}_{side}"
            y=16+sign*13
            parts.extend([box("CapX"+k,(0,y,side*10),(22,2.5,3),STEEL),
                          box("CapZ"+k,(side*10,y,0),(3,2.5,17),STEEL),
                          box("CoilX"+k,(0,y,side*8.25),(11,1.5,.5),glow,bool(state)),
                          box("CoilZ"+k,(side*8.25,y,0),(.5,1.5,11),glow,bool(state))])
    if warn:
        for i,angle in enumerate((45,-45)):
            parts.extend([box(f"Cross{i}",(0,16,0),(3,20,3),fault,True,quat("z",angle)),
                          box(f"CrossBack{i}",(0,16,0),(3,20,3),fault,True,quat("x",angle))])
        return parts
    if present:
        for i,w in enumerate((2,4,6,7,7,7,6,4,2)):
            parts.append(box(f"Well{i}",(0,12+i,0),(w,1,w),plate(CARBON,1 if i<6 else 2),False,quat("y",45)))
        for i in range(12):
            t=i*tau/12
            parts.append(box(f"Corona{i}",(5.6*cos(t),16,5.6*sin(t)),(.65,.65,2.5),VIOLET,True,quat("y",-i*30)))
    # Two concentric gimbals rotate about different axes, with a clear
    # channel between the black sphere, inner track and outer track.
    for label,count,radius,colour in (("Outer",20,9.45,ICE),("Inner",16,7.45,VIOLET)):
        if label=="Inner" and not present: continue
        rotor=Node(label,(0,16,0))
        bearing=Node(label+"Tilt",(0,0,0),rot=quat("x",28 if label=="Inner" else -18))
        for i in range(count):
            t=tau*i/count
            metal=i in (0,count//2)
            hot=live or present and label=="Inner"
            tint=colour if hot else STEEL
            if metal: tint=PEARL
            arc=box(label+str(i),(radius*cos(t),radius*sin(t),0),
                    (1.35 if metal else 1,2*radius*sin(tau/count/2)*.97,1.25),
                    tint,hot and not metal,quat("z",360*i/count))
            bearing.add(arc)
        parts.append(rotor.add(bearing))
    return parts


def panel_states(name,block,folder,save):
    states={}
    v=PANELS[name]
    for i,colour in enumerate(["Clear",*PALETTE]):
        path=folder+name+"_"+colour
        alt=Model(mesh(name,colour))
        alt.pack()
        save(path,alt)
        rgb=bytes.fromhex(PALETTE[colour][0]) if i else bytes([255,255,255])
        # Preserve brightness when a dark cable sets the hue.
        light="#"+"".join(format(max(1,int(v*c/max(rgb))),"x") for c in rgb)
        states["Lit"+str(i)]={"CustomModel":path+".blockymodel",
                               "CustomModelTexture":[{"Texture":path+".png","Weight":1}],
                               "Light":{"Color":light}}
    block["State"]={"Definitions":states}
