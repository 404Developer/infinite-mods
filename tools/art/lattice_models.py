"""Original Lattice models. Units are 1/32 of a block. The front faces +Z."""
from functools import lru_cache
from math import cos, pi, sin
import numpy as np

from infinite_art import pixel as px
from infinite_art.model import Box, Model, Node, quat
from infinite_art.pixel import AMBER, BRASS, CARBON, COBALT, EMERALD, FRAME, GRAPHITE, PEARL, STEEL, VIOLET

PLASMA = px.Ramp("Suspended prism", ["#112F68", "#1946BC", "#2B8AEC", "#5CDBFF", "#D7F9FF"], 2)
ICE = px.Ramp("Lattice light", ["#06394F", "#08789E", "#11C2EA", "#69F4FF", "#CEFEFF"], 2)
ORANGE = px.Ramp("Lattice lock", ["#703016", "#C04E12", "#F97B1F", "#FFAE45", "#FFDB92"], 2)
TIERS = [EMERALD, ICE, AMBER, VIOLET, ORANGE]
FACES = [(0,-1,0), (0,1,0), (0,0,-1), (0,0,1), (-1,0,0), (1,0,0)]


@lru_cache(None)
def plate(ramp, key=-1, style=""):
    def face(_, w, h):
        x, y = px.grid(w, h)
        tone = key if key >= 0 else ramp.key
        a = px.image(ramp, tone + px.tiles(x, y, 741, tw=5, th=2, p=.24).astype(int))
        if min(w,h) >= 3:
            px.border(a, ramp, 0, 0, w-1, h-1, tone+1, tone, tone-2, tone-1)
        if style == "bay":
            px.inset(a, GRAPHITE, 2, 1, w-4, h-1)
            px.rect(a, EMERALD, 3, w-4, 1, w-3, 2)
            px.rect(a, ORANGE, 2, w-2, 1, w-1, h-1)
        if style == "display":
            px.inset(a, ICE, 4, 1, w-2, 4)
            px.rect(a, ICE, 3, 1, 2, 3, 4)
            for row in range(3):
                px.rect(a, ICE, 3-row%2, 1, 6+row*3, 3, 8+row*3)
                for col in range(4):
                    px.raised(a, [PEARL, AMBER, ICE, VIOLET, STEEL][(row*3+col)%5],
                              5+col*3, 6+row*3, 7+col*3, 8+row*3)
            for i in range(3):
                px.rect(a, ICE, 2, 18, 6+i*3, 25, 7+i*3)
                px.rect(a, ICE, 2, 18+i*3, 6, 19+i*3, 13)
            px.rect(a, AMBER, 2, 26, 8, 28, 10)
        if style in ("tree","sleep"):
            ink,tone=(PEARL,4) if style=="tree" else (STEEL,2)
            px.rect(a,ink,tone,12,11,12,13)
            px.rect(a,ink,tone,6,13,18,13)
            for col in (6,12,18):
                px.rect(a,ink,tone,col,14,col,16)
                px.border(a,ink,col-1,16,col+1,18,tone)
            px.border(a,ink,10,6,14,10,tone)
        if style=="conflict":
            # The warning diamond stays readable without colour.
            for row in range(15):
                edge=abs(row-7)
                for col in {5+edge,19-edge}:
                    px.rect(a,px.SCARLET,5,col,5+row,col,5+row)
            px.rect(a,PEARL,4,12,9,12,13)
            px.rect(a,PEARL,4,12,15,12,15)
        if style == "board":
            for i in range(1, w-1, 2):
                for start in (0, h-2):
                    px.rect(a, BRASS, 4, i, start, i+1, start+2)
        return a
    return face


def box(label, pos, size, paint, lit=False, rot=None):
    return Box(label, pos, rot=rot or quat("y", 0), size=size,
               paint=plate(paint) if isinstance(paint, px.Ramp) else paint,
               shading="fullbright" if lit else "standard")


def crystal(color, scale=1):
    pieces = []
    for i, (y, width, height) in enumerate([(0,6,8), (5,4,2), (-5,4,2), (7,2,2), (-7,2,2)]):
        pieces.append(box("Facet" + str(i), (0,y*scale,0), (width*scale,height*scale,width*scale),
                          {"*": plate(color,1), "front":plate(color,2), "top":plate(ICE,3)}, True, quat("y", 38)))
    return pieces


def job_monitor(field,accent=ICE):
    # Keep the central glass clear for the actual item displayed by the server.
    live=field!="Dark"
    active=field.startswith("Work")
    done=field=="Returning"
    level=8 if done else int(field[4:]) if active else -1
    tone=GRAPHITE if not live else EMERALD if done else AMBER if field=="Waiting" else accent
    trim=PEARL if accent is ICE else accent
    panel=Node("Panel",(0,20,1),quat("x",-12)).add(
        box("Back",(0,0,-.75),(31,19.5,2.5),plate(FRAME,2)),
        box("Shield",(0,0,-2.5),(26,15,1),plate(PEARL)),
        box("Gasket",(0,0,.75),(31,19,.5),plate(CARBON,1)),
        box("Glass",(0,.25,1.25),(28,16,.5),plate(CARBON,0)),
        box("Tray",(0,-7.5,1.75),(23,1.875,.5),plate(GRAPHITE,1)),
        box("Tab",(13.5,-9.125,2.125),(3,1.75,.75),ORANGE))
    for i in range(8):
        x=(i-3.5)*2.75
        lit=active and i<=level or done
        tint=EMERALD if done else ORANGE if active and i==level else accent if lit else FRAME
        panel.add(box("Step"+str(i),(x,-7.5,2.25),(2,1,.5),tint,lit))
    for side in (-1,1):
        tag=str(side)
        panel.add(box("Spine"+tag,(side*15.125,0,.25),(1.75,18,3.75),plate(trim)),
                  box("Rim"+tag,(0,side*9.375,0),(31.5,1.5,4),plate(STEEL,3)),
                  box("Rail"+tag,(side*12.875,.5,1.625),(.375,8,.25),plate(GRAPHITE)),
                  box("RearLight"+tag,(side*10,5.5,-3.125),(3.5,.5,.25),tone,live))
        for j in range(5):
            panel.add(box(f"Vent{side}_{j}",(side*9,2.75-j*1.5,-3.125),(5,.5,.25),GRAPHITE))
        for row in (-1,1):
            suffix=f"{side}_{row}"
            panel.add(box("Contact"+suffix,(side*15.125,row*7.875,2.25),(1,1,.25),FRAME),
                      box("Bracket"+suffix,(side*10.5,1+row*6.125,1.75),(4,.5,.5),tone,live),
                      box("Corner"+suffix,(side*12.25,1+row*4.75,1.75),(.5,2.25,.5),tone,live))
    return [box("Pad",(0,.5,0),(25,1,16),CARBON),
            box("Foot",(0,1.5,0),(26,1,17),plate(STEEL)),
            box("Lock",(0,2.375,-4),(12,.75,6),FRAME),
            box("Pedestal",(0,9.5,-4),(7,14,4),plate(PEARL)),
            box("Conduit",(0,9,-1.875),(3,12,.25),plate(GRAPHITE,1)),
            box("Pilot",(0,6,-1.625),(1,5,.25),tone,live),
            box("Pivot",(0,17.75,-3.5),(11,5,4),plate(STEEL)),panel]


def terminal_ports():
    """Local cable sockets on the pedestal. The front lead drops below the display."""
    result=[]
    def port(i,*nodes):
        result.append(Node("Port"+str(i),children=list(nodes)))
    # The foot already rests on the lower cable end. The collar locks into the stem.
    port(0,box("BaseCoupler",(0,2.55,-3),(9,1.5,7),GRAPHITE),
           box("BaseLed",(0,2.8,.6),(4,.55,.4),plate(ICE,ICE.key),True))
    port(1,box("RoofCoupler",(0,31,0),(7,2,7),STEEL),
           box("RoofElbow",(0,29.5,-2.5),(4,2.5,8),FRAME),
           box("RoofLead",(0,23,-5),(3,12,3),GRAPHITE),
           box("RoofLed",(0,26,-6.55),(1,5,.2),plate(ICE,ICE.key),True))
    port(2,box("RearCoupler",(0,16,-15),(7,7,2),STEEL),
           box("RearLead",(0,16,-10),(4,4,9),FRAME),
           box("RearLed",(0,18.1,-10),(1,.3,6),plate(ICE,ICE.key),True))
    port(3,box("FrontCoupler",(0,16,15),(7,7,2),STEEL),
           box("FrontDrop",(0,10.5,12.85),(4,14,3.4),GRAPHITE),
           box("FrontElbow",(0,3,9.5),(4.5,3.5,10.5),FRAME),
           box("FrontLed",(0,10,14.6),(1,9,.25),plate(ICE,ICE.key),True))
    for i,sign in ((4,-1),(5,1)):
        # Route behind the bezel and land on the vertical post.
        port(i,box("SideCoupler"+str(i),(sign*15,16,0),(2,7,7),STEEL),
               box("SideElbow"+str(i),(sign*13.5,16,-3.25),(3,4,6.5),FRAME),
               box("SideLead"+str(i),(sign*8.25,16,-4.75),(10.5,3.5,3.5),GRAPHITE),
               box("SideLed"+str(i),(sign*8,17.8,-4.75),(7,.25,1),plate(ICE,ICE.key),True))
    return result


def terminal(name):
    accents = {"Terminal": ICE, "Crafting_Terminal": ORANGE, "Pattern_Terminal": VIOLET,
               "Pattern_Access_Terminal": EMERALD, "Storage_Monitor": BRASS, "Conversion_Monitor": AMBER, "Crafting_Monitor": COBALT}
    panel = Node("Tilt", (0,20,1), quat("x", -12)).add(
        box("Bezel", (0,0,0), (32,20,3), GRAPHITE),
        box("Display", (0,0,2), (29,17,1), plate(CARBON,1,"display"), True),
        box("Latch", (13,-9,2), (3,1,1), accents[name]),
        box("Strip", (0,0,-2), (22,2,1), accents[name], True))
    return [box("Foot", (0,1,0), (26,2,17), FRAME),
            box("Stand", (0,10,-4), (7,16,4), STEEL),
            box("Joint", (0,18,-2), (9,4,3), FRAME), panel]


MOUNTED = {"Terminal": ICE, "Crafting_Terminal": ORANGE, "Pattern_Terminal": VIOLET,
           "Pattern_Access_Terminal": EMERALD, "Storage_Monitor": BRASS, "Conversion_Monitor": AMBER}


def faceplate(name, shell=PEARL):
    accent=MOUNTED[name]
    nodes=[box("Socket",(0,0,-5),(12,12,6),FRAME),
           box("HeatSink",(0,0,-2.5),(24,18,3),GRAPHITE),
           box("Liner",(0,0,0),(26,21,2),FRAME),
           box("Glass",(0,0,1.5),(23,16,1),plate(CARBON,1,"" if name.endswith("_Monitor") else "display"),True),
           box("Latch",(10,-10,3.75),(3,1.5,1.5),ORANGE),
           box("Reader",(-3,-9.85,3.8),(11,.75,.5),accent,True)]
    for sign in (-1,1):
        nodes.extend([box(f"Side{sign}",(sign*12.5,0,1.5),(3,18,4),shell),
                      box(f"Edge{sign}",(0,sign*9.75,1.5),(27,3.5,4),shell),
                      box(f"Seal{sign}",(0,sign*8,2.25),(22,1,1.5),GRAPHITE),
                      box(f"Grip{sign}",(sign*13.75,0,0),(1.5,9,4),FRAME)])
        for top in (-1,1):
            corner=f"{sign}_{top}"
            nodes.append(box("Screw"+corner,(sign*12.5,top*9.5,3.75),(1,1,.5),CARBON))
            if name.endswith("_Monitor"):
                nodes.extend([box("Dash"+corner,(sign*8,top*6.25,2.25),(3.5,.5,.5),ICE,True),
                              box("Bar"+corner,(sign*9.5,top*5,2.25),(.5,3,.5),ICE,True)])
    return nodes


def roof(front):
    # A recessed metal grille between four pieces of enamel coping.
    pieces = [box("RoofDeck",(0,30,(front-16)/2),(32,2,front+16),PEARL),
              box("RoofBack",(0,31.5,-14),(30,1,4),PEARL),
              box("RoofBrow",(0,31.5,(front+8)/2),(30,1,front-8),PEARL),
              box("Radiator",(0,31.18,-2),(20,.36,20),CARBON)]
    for side in (-1,1):
        pieces.append(box("Cap"+str(side),(12.5*side,31.5,-2),(5,1,20),PEARL))
    for i in range(9):
        pieces.append(box("Fin"+str(i),(2*i-8,31.54,-2),(1,.36,18),STEEL))
    return pieces


TRACE = px.Ramp("Controller trace", [
    "#30D4FF","#41E1FF","#72F0FF","#9AFFFF","#BAFFF5","#81FFEB",
    "#51F4E4","#2BE9E6","#30D4FF","#52BAFF","#7EA3FF","#A191FF",
    "#B692FF","#AA9BFF","#8BB8FF","#55CAFF"], 0)
TRACE_PERIOD=64


@lru_cache(None)
def trace(start):
    def paint(_,w,h):
        _,y=px.grid(w,h)
        return px.image(TRACE,((y+start)%TRACE_PERIOD)//4)
    return paint


def controller_lamps(field):
    running=field=="Running"
    dark=field=="Idle"
    def bar(name,pos,length,phase,rotation=None,depth=.5,width=1):
        paint=trace(phase) if running else plate(GRAPHITE,2) if dark else plate(px.SCARLET,4)
        return Box(name,pos,size=(width,length,depth),rot=rotation or quat("y",0),paint=paint,
                   shading="standard" if dark else "fullbright",slides=TRACE_PERIOD if running else 0)
    for sign,side in [(-1,"Left"),(1,"Right")]:
        yield bar("Rail"+side,(10*sign,16,14.25),21,0)
        yield bar("Upper"+side,(6.5*sign,26,14.25),6,-6,quat("z",90*sign))
        yield bar("Lower"+side,(6.5*sign,6,14.25),6,21,quat("z",-90*sign))
        # The 31-unit strips are inset in the side vents.
        yield bar("Ribbon"+side,(sign*15.35,9.5,-.5),31,16,quat("x",90),1,.7)


def chest_lid(field, accent):
    """Inset touch surface. All trim is within the original 32-unit case."""
    live = field!="Dark"
    tint = accent if live else FRAME
    deck = [box("RoofDeck",(0,29.75,0),(32,1.5,32),PEARL),
            box("Bezel",(0,30.86,1),(26,.72,21),plate(STEEL,2)),
            box("Glass",(0,31.32,1),(25,.36,20),plate(CARBON,1)),
            box("Chin",(0,31.25,13.75),(30,1.5,4.5),PEARL),
            box("Cooler",(0,30.87,-12.75),(25,.74,6.5),GRAPHITE),
            box("BackRim",(0,31.25,-15.25),(30,1.5,1.5),PEARL)]
    for sign in (-1,1):
        deck.extend([box("Coping"+str(sign),(sign*14.5,31.25,-1.5),(3,1.5,26),PEARL),
                     box("Fastener"+str(sign),(sign*12,31.86,13.5),(1.5,.28,1.5),STEEL)])
    for i in range(12):
        deck.append(box("Grille"+str(i),(i*2-11,31.56,-12),(.875,.64,3.5),plate(STEEL,1)))
    # Separate capacitive keys and two columns of stacked stock readouts.
    def key(label,x,z,w,d,paint=tint,level=3):
        deck.append(box(label,(x,31.625,z),(w,.25,d),plate(paint,level) if live else plate(GRAPHITE,2),live))
    key("Filter",-1,-6.5,18,1,level=2)
    key("Menu",9.25,-6.5,2,1,ORANGE)
    for i in range(6):
        x=-8.5+4.75*(i%3)
        z=-2+i//3*5
        key("Item"+str(i),x,z,3.25,3.25, (accent,STEEL,VIOLET,ORANGE,PLASMA,EMERALD)[i],2)
        key("Count"+str(i),x+.25,z+1.95,2.75,.5,level=2)
    for i,width in enumerate((6,4,5,2)):
        key("Page"+str(i),4+width/2,-3+i*2.5,width,1,level=3 if i==0 else 2)
    key("Well",0,8.5,21,1,level=1)
    if live:
        # A scanner travels along a separate inset rail between the display and
        # the thumb rest. Its endpoints stay short of the raised enclosure.
        deck.append(box("Cursor",(0,31.875,8.5),(3,.25,1),plate(ICE,4),True))
    # Chamfered slot surround and a recessed reader in the front face.
    deck.extend([box("Shroud",(0,24.25,12.25),(26,9.5,2.5),plate(FRAME,1)),
                 box("Sill",(0,7.75,12.25),(26,9.5,2.5),plate(FRAME,1)),
                 box("Reader",(0,25,14.25),(25,7.5,1.5),plate(CARBON,1)),
                 box("Rail",(0,24.5,15.25),(21,1,.5),plate(tint,1),live),
                 box("Intake",(0,7,14.25),(25,7.5,1.5),PEARL),
                 box("Vent",(0,7.5,15.125),(20,4,.25),plate(CARBON,1))])
    for i in range(9):
        deck.append(box("Slat"+str(i),(i*2-8,7.5,15.375),(1,4,.25),plate(STEEL,1)))
    if live:
        deck.append(box("Scanner",(0,24.5,15.75),(5,1,.5),plate(accent,3),True))
    return deck


def housing(name,field=None,accent=ICE):
    assembled=name=="Assembler"
    generator_off=name in ("Resonance_Generator","Vibration_Chamber") and field=="Idle"
    glow=assembly_colour(field) if assembled else GRAPHITE if generator_off else ICE
    lit=not generator_off and (not assembled or field!="Dark")
    opened = name in ("Charger","Inscriber","Assembler","Resonance_Generator","Vibration_Chamber")
    front = 15 if opened else 16
    if name=="Cell_Chest" or name.endswith("_Emitter"):
        lit=field!="Dark"
        glow=accent if lit else GRAPHITE
    nodes = chest_lid(field,accent) if name=="Cell_Chest" else roof(front)
    nodes.extend([box("Foot", (0,.5,-.5), (30,1,29), plate(FRAME,1)),
                  box("Base", (0,2,-.5), (32,2,31), PEARL),
                  box("Latch", (12,2,15.5), (3,2,1), ORANGE)])
    if opened:
        # Keep a solid spine, with the sides cut back between the canopy and the work table.
        cutoff = -3 if name=="Charger" else 5
        nodes.extend([box("Spine",(0,15,-10.5),(26,22,11),GRAPHITE),
                      box("Liner",(0,15,-4.5),(24,21,1),plate(CARBON,1)),
                      box("Canopy",(0,27.5,-.5),(32,3,31),PEARL),
                      box("Apron",(0,3.5,-.5),(32,1,31),plate(STEEL,2)),
                      box("Recess",(0,27.5,15.25),(21,2,.5),GRAPHITE),
                      box("Pilot",(0,27.5,15.625),(19,1,.25),glow,lit)])
    else:
        cutoff = 15
        nodes.append(box("Back",(0,16,-14),(26,26,4),plate(FRAME,1)))
        if not name.endswith("Energy_Cell"):
            depth = 21 if name.endswith("_Emitter") else 17 if name=="IO_Port" else 19 if name.endswith("_Tunnel") else 23 if name in ("Drive","Pattern_Provider","Cell_Chest","Spatial_IO_Port","Controller") else 24
            nodes.append(box("Recess",(0,16,depth/2-12),(26,26,depth),GRAPHITE))
    side_height = 22 if opened else 26
    side_y = 15 if opened else 16
    for sign in (-1,1):
        side = "Left" if sign < 0 else "Right"
        # Recess the side lights and vent slats into the cover.
        span = cutoff+16
        mid = (cutoff-16)/2
        nodes.append(box("Inner"+side,(sign*14,side_y,mid),(2,side_height,span),
                         {"*":plate(FRAME,1),"front":plate(PEARL)}))
        floor = side_y-side_height/2
        nodes.append(box("Lower"+side,(sign*15.5,floor+3,mid),(1,6,span),PEARL))
        if name not in ("Controller","IO_Port") and not name.endswith("_Tunnel"):
            nodes.append(box("Ribbon"+side,(sign*15.35,floor+6.5,mid),(.7,1,span),glow,lit))
        y0, y1 = floor+7,side_y+side_height/2
        width = min(12,span-4)
        edge = (span-width)/2
        for k in (-1,1):
            nodes.append(box("Jamb"+side+str(k),(sign*15.5,(y0+y1)/2,mid+k*(width+edge)/2),
                             (1,y1-y0,edge),PEARL))
        for i, y in enumerate([y0+1.5,y1-1.5]):
            nodes.append(box(f"Frame{side}{i}",(sign*15.5,y,mid),(1,3,width),PEARL))
        for i in range(1,width,2):
            nodes.append(box(f"Louvre{side}{i}",(sign*15.45,(y0+y1)/2,mid-width/2+i),(.9,y1-y0-6,1),STEEL))
        if opened:
            for k, y in enumerate((5.5,24.5)):
                reach = 6 if name=="Charger" else 4
                nodes.append(box("Cowl"+side+str(k),(sign*14.5,y,cutoff+reach/2),(3,3,reach),PEARL))
                nodes.append(box("Step"+side+str(k),(sign*14.5,4.5+21*k,cutoff+reach+1),(3,1,2),PEARL))
        else:
            for t in (-1,1):
                nodes.append(box(f"Pin{side}{t+1}", (14.5*sign,16+t*11,15.375), (1,1,.75), FRAME))
    return nodes


def pedestal(name,field=None):
    # The foot carries the sockets. Leave the space above the shoulders open.
    wireless = name == "Wireless_Access_Point"
    active=wireless and field=="Broadcast"
    on=field!="Dark"
    light=FRAME if not on else AMBER if wireless and not active else ICE
    nodes = [box("Foot",(0,1,0),(29,2,24),GRAPHITE),
             box("Shoe",(0,3,0),(30,2,25),PEARL),
             box("Back",(0,12,-12.5),(18,16,7),FRAME),
             box("Body",(0,12,-1),(22,16,16),PEARL),
             box("Top",(0,20.75,-1),(20,1.5,14),STEEL),
             box("Brow",(0,21.75,-1),(18,.5,13),PEARL),
             box("Inset",(0,12,7.5),(18,13,1),plate(CARBON,1)),
             box("Key",(11,3,13),(3,1,1),ORANGE)]
    for sign in (-1,1):
        nodes.extend([box(f"Socket{sign}",(sign*12.5,16,0),(3,8,8),FRAME),
                      box(f"Jack{sign}",(sign*14.75,16,0),(1.5,9,9),STEEL),
                      box(f"Pin{sign}",(sign*15.75,16,0),(.5,5,5),CARBON),
                      box(f"Light{sign}",(sign*11.25,8,-1),(.5,1,13),light,on)])
    if wireless:
        for i in range(3):
            nodes.append(box("Wave"+str(i),(0,10+i*3,8.25),(4+i*5,1.4,.5),COBALT if active else FRAME,active))
            if active:
                nodes.append(box("Ping"+str(i),(0,10+i*3,7.7),(4+i*5,1.4,.4),ICE,True))
        nodes.append(box("Hub",(0,7,8.5),(2,2,1),ORANGE))
        for sign in (-1,1):
            nodes.extend([box(f"Base{sign}",(sign*7,23,-4),(4,2,4),FRAME),
                          box(f"Aerial{sign}",(sign*7,27.5,-4),(2,7,2),PEARL),
                          box(f"Beacon{sign}",(sign*7,31.5,-4),(2.5,1,2.5),light,on)])
            if active:
                nodes.append(box(f"Pulse{sign}",(sign*7,23,-4),(2.7,.8,2.7),ICE,True))
    else:
        # The handle projects beyond the shoe. Its arm clears the shoe and
        # the two shoulders at every angle, including the lowest point.
        nodes.extend([box("Collar",(0,14,9),(10,10,2),STEEL,rot=quat("z",45)),
                      box("Bearing",(0,14,10.25),(7,7,.5),light,on,rot=quat("z",45)),
                      box("Axle",(0,14,11.25),(6,6,1.5),FRAME),
                      Node("Wheel",(0,14,12.75),children=[
                          box("Arm",(-2.15,3.724,0),(3,10.25,1.5),PEARL,rot=quat("z",30)),
                          box("Stripe",(-2.05,3.55,.875),(.8,3.5,.25),light,on,rot=quat("z",30)),
                          box("Bolt",(0,0,1),(2.5,2.5,.5),FRAME),
                          box("Cap",(0,0,1.375),(1.25,1.25,.25),BRASS),
                          box("Handle",(-4.3,7.448,1.75),(4,4,2),ORANGE,rot=quat("z",30)),
                          box("Knob",(-4.3,7.448,3),(2,2,.5),BRASS,rot=quat("z",30))])])
    return nodes


def generator(name, running=False):
    nodes=housing(name,"Producing" if running else "Idle")
    if name=="Resonance_Generator":
        light=ICE if running else COBALT
        # Two tuning forks with bent feet. Leave daylight between the forks and the prism.
        for side in (-1,1):
            x=9*side
            nodes.extend([box("Isolator"+str(side),(x,6,3),(6,4,13),STEEL),
                          box("Base"+str(side),(x,8.5,3),(5,1,11),CARBON),
                          box("Stator"+str(side),(x,15.5,4),(3,13,5),FRAME),
                          box("Endcap"+str(side),(x,22.5,4),(4,2,6),BRASS),
                          box("Conductor"+str(side),(x,15.5,6.75),(1,11,.5),light,running)])
            if running:
                nodes.append(box(f"Resonator{side}",(x,15.5,7.25),(1.8,1.6,.5),plate(ICE,4),True))
            for i in range(3):
                nodes.append(box(f"Tap{side}_{i}",(side*7,11+i*4,4),(1,2,4),light,running))
        for top in (False,True):
            y=24.5 if top else 5.5
            nodes.append(box("Field"+str(top),(0,y,4),(10,3,9),CARBON))
            nodes.append(box("Emitter"+str(top),(0,22.5 if top else 7.5,4),(6,1,6),light,running))
        nodes.append(Node("Suspension",(0,15,4),children=crystal(PLASMA if running else VIOLET,.75)))
    else:
        # A horizontal combustion drum, brass bands and a recessed flame behind the grate.
        light=ORANGE if running else CARBON
        nodes.extend([box("Drum",(0,15,2),(17,14,12),FRAME),
                      box("Ashpan",(0,6,4),(20,4,15),STEEL),
                      box("AshGrip",(0,6,12),(10,1,1),GRAPHITE),
                      box("Throat",(0,15,9),(14,12,2),CARBON),
                      box("Burner",(0,15,10.25),(12,10,.5),plate(ORANGE,0) if running else light,running)])
        for i in range(5):
            x=i*2.5-5
            h=(5,8,6,9,4)[i]
            if not running:
                nodes.append(box(f"Coals{i}",(x,10+h/2,10.75),(1.5,h,.5),GRAPHITE))
            nodes.append(box(f"Grate{i}",(x,15,11.75),(1,11,1.5),STEEL))
        if running:
            for i in range(4):
                x=2.5*i-3.75
                nodes.extend([box(f"Flame{i}",(x,12.8,10.6),(1.5,5.6,.2),plate(ORANGE,2),True),
                              box(f"Heart{i}",(x,11.75,10.8),(1.15,3.5,.2),plate(AMBER,3),True),
                              box(f"Spark{i}",(x,12.25,10.95),(.58,.84,.1),plate(AMBER,4),True)])
        for side in (-1,1):
            x=9*side
            nodes.extend([box("Clamp"+str(side),(x,15,3),(2,14,14),plate(STEEL,1)),
                          box("Collector"+str(side),(x,23.5,1),(4,3,10),STEEL),
                          box("Band"+str(side),(0,15+side*6.5,11),(16,2,4),FRAME),
                          box("Cap"+str(side),(side*7.5,15,10.75),(2,11,3.5),plate(BRASS,1)),
                          box("Gauge"+str(side),(x,23.5,6.5),(2,1,1),light,running)])
            for k in range(4):
                nodes.append(box(f"Fin{side}_{k}",(side*9,10.5+3*k,10.6),(2,1.5,1.2),plate(FRAME,2)))
            for end in (-1,1):
                nodes.append(box(f"Bolt{side}_{end}",(side*7.5,15+end*4,12.75),(1,1,.5),STEEL))
            nodes.append(box(f"Slit{side}",(side*7.5,15,12.75),(.5,4.5,.5),light,running))
    return nodes


# A thumb latch and handle belong to the actual cartridge. The machine has
# open rails beneath them so removing a cell leaves a visibly empty socket.
RACK_COLORS = {"Off": (CARBON,0), "Empty": (EMERALD,3), "Used": (PLASMA,2),
               "Types": (ORANGE,2), "Full": (px.CABLE_RED,5)}


def bay(name, slot):
    if name=="Cell_Chest":
        return 0,16,23,6
    return (-6 if slot%2==0 else 6),26-5*(slot//2),11,4


def cartridge(name,slot,state):
    x,y,w,h=bay(name,slot)
    lamp,key=RACK_COLORS[state]
    tag=str(slot)
    return [box("Tray"+tag,(x,y,13.125),(w,h,2.25),plate(FRAME,1)),
            box("Grip"+tag,(x-1.25,y,14.75),(w-4.5,h-2,1),plate(CARBON,1)),
            box("Lens"+tag,(x+w/2-3,y+.5,15.375),(1.25,1,.5),plate(lamp,key),True),
            box("Latch"+tag,(x+w/2-1,y,15),(1.5,h-1,2),ORANGE)]


def tunnel_face(name,style):
    # The bore runs back to z=7. The raised address shelf meets the four
    # separate lenses without covering the direction marks above and below.
    band={"Item":EMERALD,"Fluid":PLASMA,"Signal":ORANGE,"Power":AMBER,
          "Light":ICE,"Network":VIOLET}[name.split("_")[0]]
    active=style in ("Send","Receive")
    clash=style=="Clash"
    strip=px.SCARLET if clash else ICE if active else FRAME
    yield box("Bore",(0,16,7.5),(26,26,1),plate(CARBON,1))
    yield box("Digits",(0,16,11.25),(13.5,3.75,6.5),plate(GRAPHITE,1))
    for side in (-1,1):
        yield box(f"Ribbon{side}",(side*15.35,9.5,-.5),(.7,1,31),strip,active or clash)
        yield box(f"Jewel{side}",(0,16+side*11.875,11.5),(10,1.75,7),FRAME)
        yield box(f"Lock{side}",(0,16+side*11.875,15.25),(5,.75,.5),band,active)
        for end in (-1,1):
            yield box(f"Liner{side}_{end}",(side*9.5,16+end*9.5,10),(7,7,4),plate(FRAME,1))
            yield box(f"Stud{side}_{end}",(side*11,16+end*11,12.5),(1.5,1.5,1),STEEL)
    for i in range(12):
        a=i*pi/6
        def arc(part,r,z,w,h,d,paint,lit=False):
            return box(part+str(i),(r*sin(a),16+r*cos(a),z),(w,h,d),paint,lit,quat("z",-30*i))
        yield arc("Lining",8.125,11,3.9,1.5,6,plate(STEEL,1))
        yield arc("Ceramic",9.875,11.25,4.6,2,6.5,plate(GRAPHITE,2))
        yield arc("Lens",9.875,14.75,4.4,1.5,.5,plate(band,3 if active else 1),active)
    if active:
        direction=1 if style=="Send" else -1
        for side in (-1,1):
            for end in (-1,1):
                yield box(f"Arrow{end}_{side}",(1.48*side,16+end*4.38,12.5),(4,1.25,1),
                          ICE,True,quat("z",-side*direction*36))
        # A balanced pair of white tracers moves in front of the segmented
        # coloured channel. Both tracks are confined to a radius of 11 units.
        rotor=Node("Flow",(0,16,15.5))
        for side in (-1,1):
            for tail in range(3):
                a=pi*(tail*direction/15+(1 if side<0 else 0))
                rotor.add(box(f"Tracer{side}_{tail}",(9.875*sin(a),9.875*cos(a),0),
                              (1.875,1.75-.5*tail,.5),plate(ICE,4-tail),True,quat("z",-12*tail*direction)))
        yield rotor
    if clash:
        for side in (-1,1):
            for end in (-1,1):
                yield box(f"Stop{side}_{end}",(0,16+end*4.375,12.5),(5.5,1.25,1),
                          px.SCARLET,True,quat("z",45*side))


def io_face(field):
    # Two cut-through mouths. A short powered stroke pulls the upper carrier
    # into the reader, and a green handle marks a collection in the lower one.
    working=field in ("Unload","Fill")
    output=field=="Finished"
    lit=field!="Dark"
    tint={"Waiting":AMBER,"Finished":EMERALD,"Fill":VIOLET}.get(field,ICE) if lit else FRAME
    for i,y in enumerate((5,16,27)):
        yield box(f"Bezel{i}",(0,y,10),(26,6 if i==1 else 4,10),plate(FRAME,1))
        if i!=1:
            yield box(f"Apron{i}",(0,y,15.25),(23,2,.5),plate(GRAPHITE,1))
            for side in (-1,1):
                yield box(f"Stud{i}_{side}",(side*10,y,15.75),(1,1,.5),STEEL)
            yield box(f"Guide{i}",(0,y,15.65),(14,.75,.3),tint,lit)
    for side in (-1,1):
        yield box("Ribbon"+str(side),(15.35*side,9.5,-.5),(.7,1,31),tint,lit)
    for i,y in enumerate((10,22)):
        yield box(f"Shadow{i}",(0,y,5.375),(21,6,.75),plate(CARBON,0))
        for side in (-1,1):
            yield box(f"Post{i}_{side}",(11.75*side,y,10),(2.5,6,10),plate(FRAME,2))
            yield box(f"Rail{i}_{side}",(9.875*side,y-2.5,10.5),(1.25,1,9),STEEL)
        for k in range(6):
            yield box(f"Pin{i}_{k}",((k-2.5)*2.5,y-.5,6.5),(1.25,.625,1.5),BRASS)
        if i==1 and (working or field=="Waiting") or i==0 and output:
            tray="Reader" if i==1 else "Pickup"
            z=11 if working or output else 9
            yield box(tray,(0,y,z),(18,3.5,6),plate(GRAPHITE,2))
            yield box(tray+"Grip",(-1,y,z+3.375),(14,2,.75),plate(CARBON,1))
            yield box(tray+"Latch",(7.5,y,z+3.875),(1.5,3,1.75),ORANGE)
            yield box(tray+"Eye",(4.5,y,z+3.875),(1.5,1,.25),tint,True)
    # A dark glass strip and two static end marks flank the moving readout.
    yield box("Strip",(0,16,15.25),(23,4,.5),plate(CARBON,0))
    for side in (-1,1):
        yield box("Mark"+str(side),(10*side,16,15.625),(1,2.5,.25),tint,lit)
    for k in range(6):
        yield box(f"Scan{k}",((k-2.5)*3,16,15.125 if working else 15.625),
                  (1.5,2,.25),tint if working or output or field=="Waiting" else FRAME,
                  working or output or field=="Waiting")


def assembler_face(field):
    # An open gantry over a three-by-three pallet. The two polished rails run
    # into the rear spine. The carriage travels along both rails as a unit.
    working=field=="Printing"
    finished=field=="Ready"
    live=field!="Dark"
    signal=assembly_colour(field)
    for side in (-1,1):
        x=side*10.5
        yield box("RailMount"+str(side),(x,23,-2.5),(3,5,3),plate(FRAME,1))
        yield box("Guide"+str(side),(x,23,6),(1.5,1.5,14),STEEL)
        yield box("Brace"+str(side),(x,24.5,13),(3,3,2),plate(PEARL))
        yield box("Stop"+str(side),(x,23,13.5),(2,2,2),plate(FRAME,1))
        yield box("Cap"+str(side),(x,23,14.75),(1,1,.5),ORANGE)
        yield box("Tower"+str(side),(11.5*side,13,-2.75),(2,16,2.5),plate(GRAPHITE,1))
        yield box("Glow"+str(side),(11.5*side,14,-1.25),(.75,10,.5),signal,live)
        yield box("Claw"+str(side),(11*side,6.5,6),(1.5,5,18),plate(STEEL,2))
        yield box("BedTrace"+str(side),(11*side,9.125,6),(1,.25,12),signal,live)

    yield box("Platform",(0,5.75,5.5),(20.5,3.5,19),plate(FRAME,2))
    yield box("Chuck",(0,7.875,6),(20,.75,18),plate(CARBON,0))
    yield box("RailLip",(0,6,15.375),(19,2.5,.75),plate(GRAPHITE,1))
    for i in range(3):
        yield box(f"Stage{i}",((i-1)*4,6,15.875),(3,.75,.25),signal,live)
    for k in range(3):
        x=(k-1)*6
        for j,z in enumerate((1,6,11)):
            yield box(f"Tile{k}_{j}",(x,8.5,z),(5.5,.5,4.5),plate(STEEL,1))
            yield box(f"Die{k}_{j}",(x,9,z),(4.5,.5,3.5),plate(CARBON,2,"board"))
            if working or finished or field=="Stalled":
                yield box(f"Product{k}_{j}",(x,8.375 if working else 9.875,z),(3.5,1.25,3),
                          plate(PLASMA,2) if working else plate(signal,2),True)
                yield box(f"Contact{k}_{j}",(x,8.5 if working else 10,z+1.625),(2,.625,.25),BRASS,True)

    z=1 if working else 6
    yield box("Bridge",(0,21.5,z),(23,1.5,3),plate(FRAME,1))
    for k in range(3):
        x=(k-1)*6
        yield box(f"Servo{k}",(x,20,z),(5.5,2,4),plate(PEARL,2))
        yield box(f"Trace{k}",(x,20,z+2.125),(4,.75,.25),signal,live)
        yield box(f"Tip{k}",(x,18,z),(3,2,3),plate(STEEL,2))
        yield box(f"Collar{k}",(x,16.5,z),(2.5,1,2.5),BRASS)
        yield box(f"Lens{k}",(x,15.625,z),(1.5,.75,1.5),ICE if working else FRAME,working)
        if working:
            yield box(f"Stream{k}",(x,12.25,z),(.5,6,.5),ICE,True)
    for side in (-1,1):
        yield box("Slider"+str(side),(side*10.5,23,z),(3,3,3),plate(STEEL,1))


def assembly_colour(field):
    return {"Dark":FRAME,"Stalled":AMBER,"Ready":EMERALD,"Printing":ICE,"Online":ICE}[field]


def emitter_face(energy,lit,accent):
    # The outer scale follows the digital output. The inner glyph identifies its sample.
    ink = accent if lit else STEEL
    yield box("Bezel",(0,16,10),(25,25,2),plate(FRAME,1))
    yield box("Lens",(0,16,11.25),(23,23,.5),plate(CARBON,1))
    for i in range(19):
        angle=(i-9)*15
        a=angle*pi/180
        long=i%3==0
        r=9.5 if long else 9.9
        yield box("Tick"+str(i),(-r*sin(a),17+r*cos(a),12),
                  (1.35,2.6 if long else 1.7,1),ink,lit,quat("z",angle))
    if energy:
        # Two offset arms and a horizontal step form the lightning bolt.
        for sign in (-1,1):
            yield box("Spark"+str(sign+1),(-.6*sign,17+3*sign,12.75),(2.5,5.7,2.5),ink,lit,quat("z",-29))
        yield box("Step",(0,17,13),(6.5,2.4,3),ink,lit)
    else:
        for i in range(3):
            h=3+3*i
            yield box("Level"+str(i),((i-1)*4,13+h/2,12.5),(2,h,2),ink,lit)
    yield box("Seat",(0,6.5,13.5),(11,3,4),GRAPHITE)
    yield box("Pilot",(0,6.5,15.75),(9,1.5,.5),ORANGE if lit else CARBON,lit)


def machine(name,charge=4,field=None,accent=ICE):
    if field is None:
        field="Send" if name.endswith("_Tunnel") else {
            "Controller":"Running","IO_Port":"Finished","Assembler":"Printing","Wireless_Access_Point":"Broadcast"}.get(name,"Charging")
    if name in ("Resonance_Generator","Vibration_Chamber"):
        return generator(name)
    if name=="Crafting_Monitor":
        return job_monitor("Work5" if field=="Charging" else field,accent)
    if name.endswith(("Terminal", "Monitor")):
        return terminal(name)
    if name in ("Crank","Wireless_Access_Point"):
        return pedestal(name,field)
    if name=="Energy_Emitter":
        accent=AMBER
    nodes = housing(name,field,accent)
    if name.endswith("_Emitter"):
        nodes.extend(emitter_face(name=="Energy_Emitter",field!="Dark",accent))
    elif name.endswith("_Tunnel"):
        nodes.extend(tunnel_face(name,field))
    elif name == "Controller":
        style={"Idle":"sleep","Running":"tree","Conflict":"conflict"}[field]
        nodes.append(box("Map",(0,16,12.5),(25,25,3),
                         {"*":plate(FRAME),"front":plate(CARBON,1,style)},field!="Idle"))
        nodes.extend(controller_lamps(field))
        for i in (-1,1):
            nodes.append(box("LipX"+str(i),(i*12.5,16,14.75),(1,26,1.5),plate(FRAME,2)))
            nodes.append(box("LipY"+str(i),(0,16+i*12.5,14.75),(24,1,1.5),plate(FRAME,2)))
    elif name in ("Drive","Cell_Chest"):
        for i in range(10 if name=="Drive" else 1):
            x,y,w,h=bay(name,i)
            nodes.append(box("Well"+str(i),(x,y,11.5),(w,h,1),plate(CARBON,0)))
            for end in (-1,1):
                nodes.append(box(f"Rail{i}_{end}",(x,y+end*(h/2+.22),13),(w+.5,.4,4),plate(FRAME,2)))
            nodes.append(box("Bus"+str(i),(x,y-.25,12.25),(w-3,.5,.5),plate(BRASS,1)))
        if name=="Drive":
            nodes.append(box("Spine",(0,16,13),(.5,25,4),plate(FRAME,2)))
    elif name=="Assembler":
        nodes.extend(assembler_face(field))
    elif name=="IO_Port":
        nodes.extend(io_face(field))
    elif name in ("Pattern_Provider","Spatial_IO_Port"):
        cols, rows = (3,3) if name=="Pattern_Provider" else (1,2)
        for i in range(cols*rows):
            x = (i%cols-(cols-1)/2) * (24//cols)
            y = 16+(i//cols-(rows-1)/2) * 7
            w,h = 24//cols-1, 6
            nodes.extend([box("Tray"+str(i), (x,y,12.5), (w,h,3),plate(FRAME,1)),
                          box("Grip"+str(i), (x-1,y,14.5), (w-4,h-2,1),plate(CARBON,1)),
                          box("LED"+str(i), (x+w/2-3,y+.5,15.25), (1,1,.5),EMERALD,True),
                          box("Lever"+str(i), (x+w/2-1,y,15), (1.5,h-1,2),ORANGE)])
        if name=="Spatial_IO_Port":
            for y in (6,26):
                nodes.append(box(f"Emitter{y}",(0,y,15),(18,1,1),PLASMA,True))
    elif name == "Charger":
        ring={"Idle":plate(FRAME,2),"Charging":ICE,"Ready":plate(EMERALD,3)}[field]
        # The open sides used to stop three units behind the Crank pin.
        # A socket bridges from the rear pillar to the centre of each side.
        for sign in (-1,1):
            nodes.extend([box(f"Conduit{sign}",(sign*13.6,16,-.5),(2.8,7,7),FRAME),
                          box(f"Receptacle{sign}",(sign*15.28,16,0),(1.2,9,9),STEEL),
                          box(f"Contact{sign}",(sign*15.94,16,0),(.12,5,5),BRASS),
                          box(f"Sleeve{sign}",(sign*13.7,16,3.4),(1.75,6,1),GRAPHITE),
                          box(f"ChargeBand{sign}",(sign*13.7,16,4),(1.25,4,.25),ring,field!="Idle")])
        for i, y in enumerate((4.5,25.5)):
            nodes.append(box("Coil"+str(i), (0,y,5), (20,1,18), FRAME))
            for n in range(12):
                theta = n*pi/6
                nodes.append(box(f"Field{i}x{n}", (7*sin(theta),y+(1 if i==0 else -1),5+7*cos(theta)),
                                 (3.5,1,1), ring, field!="Idle", quat("y",30*n)))
        gem = Node("Suspension",rot=quat("y",36))
        for i,(y,w,h) in enumerate(((0,6,7),(4.25,4.75,1.5),(-4.25,4.75,1.5),
                                    (5.75,3,1.5),(-5.75,3,1.5),(7.25,1.5,1.5),(-7.25,1.5,1.5))):
            gem.add(box(f"Gem{i}",(0,y,0),(w,h,w),{"*":plate(PLASMA,1),"front":plate(PLASMA,2 if y<1 else 3),
                    "top":plate(ICE,3),"right":plate(PLASMA,2)},True))
        gem.add(box("Glint",(-2,1.5,3.125),(.75,3,.25),ICE,True))
        nodes.append(Node("FieldRotor",(0,15,5)).add(gem))
    elif name == "Inscriber":
        nodes.extend([box("Cylinder",(0,22.5,4),(11,7,11),STEEL),
                      box("Collar",(0,18.5,4),(9,1,9),FRAME),
                      box("PistonRod",(0,17,4),(4,4,4),STEEL),
                      box("Ram",(0,16,4),(5,4,5),PEARL),
                      box("Stamp",(0,13,4),(8,2,8),GRAPHITE),
                      box("PressLight",(0,13.25,8.12),(5,.5,.24),ICE,True),
                      box("Bed",(0,5.5,3.5),(22,3,15),FRAME),
                      box("Sled",(0,7.5,7.5),(17,1,17),STEEL),
                      box("Board",(0,8.5,7),(11,1,10),plate(CARBON,2,"board")),
                      box("Chip",(0,9.5,7),(6,1,6),STEEL),
                      box("ClaspL",(-6.2,8.5,8),(1.4,1,8),STEEL),
                      box("ClaspR",(6.2,8.5,8),(1.4,1,8),STEEL),
                      box("Handle",(0,6,14.875),(12,2,1.75),GRAPHITE),
                      box("PullTab",(0,6,15.88),(7,1,.24),AMBER)])
        for sign in (-1,1):
            nodes.append(box("Guide"+str(sign),(sign*10,16,-1),(2,18,2),STEEL))
            nodes.append(box("Track"+str(sign),(sign*10,7.5,6),(2,1,16),CARBON))
        for i in range(4):
            nodes.append(box("Warning"+str(i),(-4.5+i*3,20,10),(1.5,2,1),AMBER,False,quat("z",-21)))
    elif name.endswith("Energy_Cell"):
        ramp = ICE if name == "Energy_Cell" else VIOLET if name.startswith("Dense") else AMBER
        nodes.append(box("Inset",(0,16,-4),(26,26,16),plate(CARBON,1)))
        # Each bank has a visible terminal, a recessed sleeve and two chamfered
        # end caps. The four separate columns light up from left to right.
        for i,x in enumerate((-9,-3,3,9)):
            lit=i<charge
            nodes.append(box("Pole"+str(i),(x,16,9),(2.6,26,2.6),STEEL))
            nodes.append(box("Tube"+str(i),(x,16,9),(3,17,5),plate(FRAME,1)))
            nodes.append(box("Jacket"+str(i),(x,16,9),(5,17,3),plate(GRAPHITE,2)))
            for sign in (-1,1):
                nodes.append(box(f"Bevel{i}_{sign}",(x+2*sign,16,11),(1.4,17,.4),STEEL,False,quat("y",45*sign)))
                end=(x,16+10*sign,9)
                nodes.append(box(f"Ring{i}_{sign}",end,(4,3,5),STEEL))
                nodes.append(box(f"Ferrule{i}_{sign}",end,(5,2.9,4),PEARL))
                nodes.append(box(f"Seal{i}_{sign}",(x,16+8.45*sign,9),(4,.45,5.2),GRAPHITE))
            for j in range(6):
                nodes.append(box(f"Charge{i}x{j}", (x,11+2*j,11.75), (2,1,.5),
                                 plate(ramp,3 if j%3==0 else 2) if lit else GRAPHITE,lit))
        nodes.extend([box("Gauge",(14,16,15.25),(3,12,.5),FRAME),
                      box("BatteryLatch",(14,13,15.75),(2,5,.5),ORANGE),
                      box("Status",(14,20,15.75),(1,1,.5),EMERALD if charge else GRAPHITE,charge>0),
                      box("Limit",(14,18,15.75),(1,1,.5),AMBER if charge==4 else GRAPHITE,charge==4)])
    elif name=="Crafting_Unit":
        nodes.extend([box("Shield",(0,16,13.5),(24,22,2),FRAME),
                      box("Core",(0,16,15),(12,12,1),PEARL,False,quat("z",45)),
                      box("Chip",(0,16,15.75),(6,6,.5),PLASMA,True,quat("z",45))])
        for s in (-1,1):
            nodes.append(box(f"Bus{s}",(s*10,16,15),(1,16,1),ICE,True))
    elif name.startswith("Crafting_Storage_"):
        tier = [1,4,16,64,256].index(int(name.split("_")[-1][:-1]))
        for i in range(5):
            nodes.append(box(f"Bank{i}",(0,6+i*5,13.5),(23,4,3),FRAME))
            nodes.append(box(f"Line{i}",(0,6+i*5,15.5),(16,1,1), TIERS[tier] if i<=tier else GRAPHITE, i<=tier))
    else:
        nodes.extend(panel(name))
    return nodes


def panel(name):
    accent = (VIOLET if "Quantum" in name or "Inverted" in name else EMERALD if "Import" in name else
              ORANGE if "Export" in name else AMBER if "Energy" in name or "Vibration" in name else ICE)
    items = [box("Port",(0,16,13),(23,23,2),plate(FRAME,1))]
    if name.endswith("_Plane"):
        color = EMERALD if name.startswith("Formation") else VIOLET
        for k in range(4):
            radius = 10 - 2*k
            items.append(box(f"BeamL{k}",(-radius,16,15),(1,2*radius,2),color,True))
            items.append(box(f"BeamR{k}",(radius,16,15),(1,2*radius,2),color,True))
            for sign in (-1, 1):
                items.append(box(f"Rail{k}_{sign}",(0,16+radius*sign,15),(2*radius-1,1,2),color,True))
    elif name.endswith("_Bus"):
        for i in range(3):
            sign = -1 if "Import" in name else 1
            items.append(box("Arrow"+str(i), ((i-1)*5*sign,16,14.5), (3,14-5*i,1), accent, True))
        items.append(box("Code",(0,7,14.5),(16,1,1),ICE if "Fluid" in name else STEEL))
    else:
        sigils = {"Energy_Acceptor":"010111010", "Cell_Workbench":"111101111",
                  "Quantum_Link":"101010101", "Interface":"101111101",
                  "Condenser":"101010010", "Crafting_Accelerator":"100110111"}
        for i,dot in enumerate(sigils[name]):
            items.append(box(f"Mark{i}", (i%3*6-6,22-i//3*6,15),(5,5,2),
                             accent if dot=="1" else GRAPHITE,dot=="1"))
    return items


def material(name, shell=PEARL):
    tier = [1,4,16,64,256].index(int(name.split("_")[-1][:-1])) if name.endswith("K") else 0
    if name.startswith("Wireless_") and name.endswith("Terminal"):
        return handheld_terminal("Crafting" in name)
    if name in ("Prism", "Ember_Prism", "Phase_Crystal", "Charged_Prism"):
        ramp = {"Prism":COBALT,"Ember_Prism":ORANGE,"Phase_Crystal":VIOLET,"Charged_Prism":ICE}[name]
        return [Node("Point",(0,12,0)).add(*crystal(ramp,1.5))]
    if name in ("Index_Entry","Unavailable_Entry"):
        fault=name=="Unavailable_Entry"
        body=[box("Rear",(0,11,-2),(17,19,2),STEEL),
              box("Core",(0,11,0),(15,17,2),CARBON),
              box("Tab",(-4,21,-2),(8,2,2),PEARL),
              box("Catch",(6,2,2),(4,2,2),ORANGE)]
        for side in (-1,1):
            body.extend([box(f"Rail{side}",(side*8,11,1),(2,19,3),PEARL),
                         box(f"Bar{side}",(0,11+9*side,1),(14,2,3),FRAME)])
        if fault:
            body.extend([box("Warning",(0,13,1.5),(3,8,1),ORANGE,True),
                         box("Dot",(0,6,1.5),(3,3,1),ORANGE,True)])
        else:
            for i,w in enumerate((7,11,11)):
                body.append(box(f"Entry{i}",((w-11)/2,7+4*i,1.5),(w,2,1),ICE,True))
        return body
    if name=="Fluid_Parcel":
        body=[box("Vessel",(0,10,0),(10,14,8),COBALT),
              box("Window",(0,10,4),(6,12,1),GRAPHITE),
              box("Level",(0,9,4.6),(4,9,1),ICE,True),
              box("Seal",(0,19,0),(7,3,6),FRAME),
              box("Pin",(0,21,0),(5,1,4),ORANGE)]
        for i in (2,17):
            body.extend([box(f"Rim{i}",(0,i,0),(13,3,11),PEARL),
                         box(f"Band{i}",(0,i,5.5),(8,1,1),FRAME)])
        for x in (-1,1):
            body.append(box(f"Guard{x}",(x*5.5,10,0),(2,13,6),STEEL))
        for i in range(3):
            body.append(box(f"Tick{i}",(-1.5,7+3*i,5.25),(2,1,.5),PEARL))
        return body
    if name.startswith("Portable_"):
        tint=COBALT if "_Fluid_" in name else STEEL
        body=[box("Deck",(0,3,0),(15,5,21),FRAME),
              box("Cover",(0,5.5,-2),(14,1,16),shell),
              box("Well",(0,6,-3),(12,1,11),GRAPHITE),
              box("Glass",(0,6.6,-3),(11,.5,10),CARBON),
              box("Terminal",(-1,7,-6),(7,.5,1),ICE,True),
              box("Status",(4,7,-6),(1,.5,1),ORANGE,True),
              box("Lip",(0,2.75,10.75),(14,5,1.5),tint),
              box("Slot",(-1,3,11.75),(9,2,1),CARBON),
              box("Tab",(5,3,11.75),(2,3,1.5),ORANGE),
              box("Rail",(0,6.5,7),(13,2,4),tint)]
        for i in (-1,1):
            body.extend([box(f"Guard{i}",(i*8,3.5,-2),(2,6,16),shell),
                         box(f"Grip{i}",(i*8,3,7),(2,5,4),FRAME),
                         box(f"Fastener{i}",(i*8,7,-8),(1,1,1),CARBON)])
        for i in range(5):
            body.append(box(f"Power{i}",(2*i-4,7.75,7),(1,.5,2),TIERS[tier] if i<=tier else CARBON,i<=tier))
        for i in range(3):
            for j in range(2):
                body.append(box(f"Cell{i}{j}",(3*i-3,7,2.75*j-3),(2,.5,2),TIERS[tier] if j else ICE,True))
        return body
    if name.startswith(("Spatial_Cell_","Spatial_Component_")):
        level=["2","16","128"].index(name.split("_")[-1])
        nodes=material(("Item_Cell_" if "_Cell_" in name else "Memory_")+str(4**level)+"K")
        nodes.append(box("Beacon",(0,8,-3),(6,1,6),VIOLET,True,quat("y",45)))
        return nodes
    if name in ("View_Cell","Creative_Cell"):
        ramp=EMERALD if name=="View_Cell" else VIOLET
        return [box("Tray",(0,3,0),(13,6,21),FRAME), box("Shield",(0,6.5,0),(12,1,20),PEARL),
                box("Insert",(0,7.5,0),(10,1,11),ramp,True),box("Aperture",(0,8.5,0),(6,1,6),CARBON,True,quat("y",45)),
                box("Latch",(4,3,11),(2,4,1),ORANGE)]
    if "_Cell_" in name or name.endswith("_Housing"):
        housing = name.endswith("_Housing")
        nodes = [box("Shell",(0,3,0),(13,6,21),STEEL if name.startswith("Item") else COBALT),
                 box("Tray",(0,3,11),(14,6,2),plate(FRAME,1,"bay")),
                 box("Shield",(0,6.5,0),(11,1,19),GRAPHITE if housing else PEARL),
                 box("Latch",(5,3,12.5),(2,4,1),ORANGE)]
        if not housing:
            for i in range(tier+1):
                nodes.append(box("Led"+str(i), (-3+i*1.5,7.5,5),(1,1,3), TIERS[tier],True))
        return nodes
    if name=="Blank_Book":
        return [box("Spine",(-9,3,0),(3,6,24),FRAME),
                box("Back",(1,.5,0),(18,1,24),CARBON),
                box("Leaves",(1,3,0),(17,4,22),PEARL),
                box("Cover",(1,5.5,0),(18,1,24),STEEL),
                box("Label",(1,6.25,-3),(10,.5,7),PEARL),
                box("Clasp",(9,3,4),(3,6,3),ORANGE),
                box("Tail",(3,4,11),(2,.5,5),CARBON),
                *[box("Stitch"+str(i),(-9,6.25,i),(3,.5,1),AMBER) for i in (-8,-5,5,8)]]
    if name=="Guide":
        return [box("Binding",(-9,3,0),(3,6,24),FRAME),box("Back",(1,.5,0),(18,1,24),STEEL),
                box("Pages",(1,3,0),(17,4,22),PEARL),box("Cover",(1,5.5,0),(18,1,24),CARBON),
                box("Bookmark",(5,3,11),(2,.5,6),ORANGE),box("Band",(0,6.5,-9),(20,1,2),ICE,True),
                box("Badge",(1,6.5,0),(8,1,8),VIOLET,True,quat("y",45)),
                box("Link",(1,7.5,0),(3,1,3),PEARL,True,quat("y",45))]
    if name=="Wireless_Receiver":
        parts=[box("Plate",(0,2,0),(16,2,16),STEEL),box("Stem",(0,5,0),(3,6,3),FRAME),
               box("Receiver",(0,10,0),(5,5,5),VIOLET,True,quat("z",45))]
        for s in (-1,1):
            parts.extend([box(f"Fold{s}",(s*9,4,0),(4,2,16),PEARL,False,quat("z",s*50)),
                          box(f"Rim{s}",(0,4,s*9),(16,2,4),PEARL,False,quat("x",-s*50))])
        return parts
    if name in ("Matter_Ball", "Singularity"):
        accent = VIOLET if name=="Singularity" else ICE
        nodes = [box("Centre",(0,8,0),(12,12,12),CARBON if name=="Singularity" else PEARL)]
        for i in range(3):
            extent = [9,9,9]
            extent[i] = 14
            nodes.append(box(f"Facet{i}",(0,8,0),tuple(extent),accent,True))
        return nodes
    if name == "Frame":
        return [box(f"Edge{i}", (x,7,z), size, PEARL) for i,(x,z,size) in
                enumerate([(0,6,(14,14,2)),(0,-6,(14,14,2)),(-6,0,(2,14,10)),(6,0,(2,14,10))])]
    if name == "Glass_Fibre":
        return [box("Rod",(0,3,0),(5,5,22),ICE),box("Ferrule",(0,3,10),(6,6,3),PEARL)]
    if name == "Silicon":
        return [box("Wafer",(0,2,0),(14,3,14),GRAPHITE,rot=quat("y",45))]
    ramp = {"Logic":AMBER, "Calculation":ICE, "Engineering":ORANGE, "Formation":EMERALD,
            "Processing":ORANGE, "Smithing":AMBER, "Stonecutting":VIOLET,
            "Annihilation":VIOLET, "Encoded":ICE, "Blank":PEARL, "Fuzzy":VIOLET, "Speed":ICE,
            "Inverter":ORANGE, "Silicon":FRAME, "Memory":AMBER, "Crafting":EMERALD, "Void":CARBON, "Capacity":COBALT,
            "Basic":STEEL, "Advanced":VIOLET, "Equal":ICE, "Energy":AMBER, "Signal":ORANGE}.get(name.split("_")[0], TIERS[tier])
    if name=="Memory_Card" and shell is not PEARL:
        ramp=shell
    metal = name.endswith("_Press")
    nodes = [box("Circuit",(0,2,0),(15,3,18),{"*":plate(STEEL if metal else CARBON),
             "top":plate(STEEL if metal else CARBON,2,"board")}),
             box("Contact",(0,4,0),(10,1,11),ramp)]
    if not name.endswith(("_Print","_Pattern")):
        nodes.append(box("Die",(0,5.5,0),(8,2,8),PEARL if name.endswith("_Processor") else shell if name=="Memory_Card" and shell is not PEARL else FRAME))
    if name.endswith("_Pattern") and name!="Blank_Pattern":
        for i in range(("Encoded","Stonecutting","Smithing","Processing").index(name.split("_")[0])+1):
            nodes.append(box(f"Track{i}",(-5.5+3.5*i,4,7),(2,1,2),ramp,True))
    if name.endswith("_Card"):
        n=sum(ord(c) for c in name)%8+1
        for j in range(4):
            if n & (1<<j):
                nodes.append(box(f"Pin{j}",(j*3-4.5,5,7),(2,2,2),ramp,True))
    if name.startswith("Memory_") and name.endswith("K"):
        for i in range(tier+1):
            nodes.append(box("Index"+str(i),(-3+1.5*i,7,0),(1,1,5),ramp,True))
    return nodes


def handheld_terminal(crafting):
    """A glass panel clamped between ceramic handles with a battery on the back."""
    accent=ORANGE if crafting else ICE
    def display(_,w,h):
        tex=px.fill(w,h,CARBON,1)
        px.inset(tex,FRAME,3,2,w-4,6)
        px.rect(tex,ICE,4,5,4,7,5)
        px.rect(tex,ICE,2,9,4,22,4)
        for i in range(3):
            px.rect(tex,accent,4,31+2*i,5-i,31+2*i,5)
        for r in range(3):
            y=9+r*5
            for col in range(4 if crafting else 7):
                x=3+col*5
                px.inset(tex,FRAME,x,y,4,4)
                px.raised(tex,[PEARL,BRASS,COBALT,VIOLET,EMERALD,STEEL,ICE][(col+r*3)%7],x+1,y,x+3,y+2)
        if crafting:
            for i in range(4):
                px.rect(tex,ICE,2,24+3*i,10,24+3*i,19)
                px.rect(tex,ICE,2,24,10+3*i,33,10+3*i)
            px.raised(tex,ORANGE,35,13,37,16)
        return tex

    nodes=[box("Backplate",(0,9,0),(21,14,2.6),GRAPHITE),
           box("Battery",(0,9,-1.7),(14,9,1.2),STEEL),
           box("BackGlass",(0,9,-2.5),(9,6,.5),FRAME),
           box("RearLine",(0,9,-2.83),(5,.8,.25),ICE,True),
           box("Gasket",(0,9,1.5),(20,13,1),CARBON)]
    screen=box("Glass",(0,9,2.18),(40,24,1),display,True)
    screen.stretch=(.47,.47,.4)
    nodes.append(screen)
    for sign in (-1,1):
        nodes.extend([box(f"Rail{sign}",(0,9+sign*7.3,0),(19.75,.7,3.4),STEEL),
                      box(f"Handle{sign}",(sign*11,9,0),(2.3,12,3.7),PEARL),
                      box(f"Grip{sign}",(sign*12.3,9,0),(.65,7,3.3),FRAME),
                      box(f"Edge{sign}",(sign*11,10.5,1.97),(.65,4.5,.32),ICE,True)])
        for end in (-1,1):
            nodes.append(box(f"Bumper{sign}_{end}",(sign*10.5,9+end*6.25,0),(2,2,3.5),
                             accent if sign==1 and end==-1 else PEARL,False,quat("z",45)))
            nodes.append(box(f"Rivet{sign}_{end}",(sign*11,9+end*5,1.95),(1,1,.38),GRAPHITE))
    nodes.extend([box("Selector",(10.96,6,2.1),(1.4,1.4,.7),accent,True,quat("z",45)),
                  box("Latch",(-6,16.9,0),(3,.6,2),accent),
                  box("Receiver",(7,16.95,0),(4,.65,1.8),FRAME),
                  box("Radio",(7,17.47,0),(2.75,.42,1.2),ICE,True)])
    return nodes


def cable(name, mask, trim=PEARL, covers=0):
    dense = "Dense" in name
    glass = "Glass" in name or name == "Power_Fibre"
    radius = 6 if dense else 4
    size = radius*2
    nodes = [box("Socket", (0,16,0), (size+2,)*3, trim)]
    hull = [((-radius-1,15-radius,-radius-1),(radius+1,17+radius,radius+1))]
    for i, direction in enumerate(FACES):
        if not mask & (1<<i):
            continue
        v = np.array(direction)
        axis = np.abs(v)
        mid = np.array([0,16,0])
        span = 15-radius
        # Bury the shaft one unit inside the ferrule. Only the ferrule
        # owns the outside plane, including the entire dense cable end.
        nodes.append(box(f"Link{i}", tuple(mid+(15-(span-1)/2)*v),
                         tuple(size+(span-1-size)*axis), STEEL if glass else FRAME))
        nodes.append(box(f"Cap{i}", tuple(mid+15*v),tuple(size+2-size*axis),trim))
        for j, side in enumerate(FACES):
            if np.dot(v,side):
                continue
            normal = np.array(side)
            thick = 2 if glass else 1
            dots = 3 if "Smart" in name else 1
            length = (span-2) if dots==1 else 1
            for k in range(dots):
                centre = mid + v*(14-(span-2)/2 + (k-1)*2 if dots==3 else 14-(span-2)/2)
                nodes.append(box(f"L{i}x{j}x{k}",tuple(centre+normal*(radius+.25)),
                                 tuple(thick+(length-thick)*axis+(0.5-thick)*np.abs(normal)),AMBER if name == "Power_Fibre" else ICE,True))
        # A cover owns both faces of the thin plate, including its centre.
        reach = 14 if covers & (1<<i) else 16
        length = reach-radius-1
        center = mid+v*(reach-length/2)
        half = radius+1+(length/2-radius-1)*axis
        hull.append((tuple(center-half),tuple(center+half)))
    return nodes, hull
