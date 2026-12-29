"""Creative instruments and bench fixtures. A coloured lens identifies each function."""
from infinite_art.model import Node, quat
from infinite_art.pixel import AMBER, BRASS, CARBON, COBALT, EMERALD, GRAPHITE, PEARL, STEEL, VIOLET, FRAME
from lattice_models import box, crystal, plate, ICE, ORANGE

INK={"Supply": EMERALD, "Node": VIOLET, "Builder": ICE, "Dynamo": AMBER,
     "Probe": ICE, "Eraser": ORANGE, "Meteor": VIOLET, "Copier": EMERALD}


def hull(name):
    out=[((-15,0,-12),(15,5,13)),((-12,5,-11),(12,13,11)),
         ((-12,13,-11),(-9,22,9)),((9,13,-11),(12,22,9))]
    if name=="Lab_Supply":
        out.append(((-9,13,-10),(9,26,10)))
    elif name=="Lab_Builder":
        out.extend([((-10,13,-11),(10,23,-6)),((-7,21,-7),(7,26,4))])
    else:
        out.append(((-9,13,-8),(9,29,8)))
    return out


def mesh(name):
    kind=name[4:]
    light=INK[kind]
    if kind in ("Probe","Eraser","Meteor","Copier"):
        nodes=[box("Grip",(0,3,-5),(7,5,15),FRAME),
               box("Cover",(0,5,-2),(9,3,15),PEARL),
               box("Lens",(0,7,2),(7,1,6),CARBON),
               box("Latch",(3,7,-4),(2,1,2),ORANGE),
               box("Contact",(0,4,-12),(5,3,3),STEEL),
               box("Indicator",(0,6,-9),(4,1,1),light,True)]
        for side in (-1,1):
            nodes.append(box("Fork"+str(side),(side*4,4,8),(2,5,10),GRAPHITE))
            nodes.append(box("Tip"+str(side),(side*4,4,13),(2,4,1),light,True))
        if kind=="Meteor":
            nodes.append(Node("Sample",(0,5,9)).add(*crystal(VIOLET,.52)))
        elif kind=="Copier":
            for i in (0,1): nodes.append(box("Slide"+str(i),(0,3+3*i,10),(5,1,7),light,True))
        elif kind=="Eraser":
            nodes.append(box("Blade",(0,4,11),(5,4,4),ORANGE,True))
        else:
            nodes.extend([box("Needle",(0,4,10),(1,1,10),BRASS),box("Diode",(0,4,6),(3,3,2),ICE,True)])
        for i in range(3):
            nodes.append(box("Trace"+str(i),(-2+i*2,7.75,1+i*.5),(1,.5,1+i),light,True))
        return nodes

    nodes=[box("Base",(0,2,0),(30,4,24),GRAPHITE),
           box("Skirt",(0,4,0),(28,2,25),PEARL),
           box("Bed",(0,8,0),(24,6,22),PEARL),
           box("Inset",(0,8,11.5),(20,4,1),CARBON),
           box("Bar",(-2,8,12.25),(12,1,.5),light,True),
           box("Key",(8,8,12.5),(2,3,1),ORANGE),
           box("Table",(0,12,0),(22,2,20),FRAME)]
    for sign in (-1,1):
        nodes.extend([box("Rail"+str(sign),(sign*10.5,16,0),(3,8,18),PEARL),
                      box("Clasp"+str(sign),(sign*10.5,21,0),(3,2,13),STEEL),
                      box("Pin"+str(sign),(sign*10.5,19,9),(1,1,1),CARBON)])
        for i in range(5):
            nodes.append(box("Slot"+str(sign)+"_"+str(i),(sign*12,15,-6+i*3),(.5,4,1),CARBON))
    if kind=="Supply":
        nodes.append(box("Bank",(0,19,-1),(18,13,17),CARBON))
        for i in range(4):
            for j in range(4):
                k=str(4*j+i)
                x,y=4*i-6,14.5+3*j
                nodes.extend([box("Tray"+k,(x,y,8),(3,2,2),STEEL),
                              box("Label"+k,(x,y,9.5),(1,.5,1),EMERALD,True)])
        nodes.append(box("Lid",(0,26,-1),(18,1,17),PEARL))
    elif kind=="Builder":
        nodes.extend([box("Tower",(0,18,-8),(17,11,5),PEARL),box("Head",(0,24,-2),(12,4,12),STEEL),
                      box("Emitter",(0,21.5,0),(4,2,4),ICE,True),box("Target",(0,15,2),(6,4,6),COBALT)])
        for i in (-1,1): nodes.append(box("Line"+str(i),(i*4,13.25,2),(.5,.5,10),ICE,True))
    elif kind=="Node":
        for j in range(3):
            nodes.extend([box("Slice"+str(j),(0,15+5*j,0),(11,3,11),VIOLET if j==1 else GRAPHITE,rot=quat("y",45)),
                          box("Pulse"+str(j),(0,17+5*j,0),(8,1,8),ICE,True,quat("y",45))])
    else:
        for i in range(3):
            x=5*i-5
            nodes.append(box("Coil"+str(i),(x,20,0),(4,14,7),BRASS))
            for j in range(4):
                nodes.append(box("Tap"+str(i)+"_"+str(j),(x,15+j*3,0),(4.5,1,8),AMBER,True))
        nodes.append(box("Bridge",(0,28,0),(16,2,10),PEARL))
    return nodes
