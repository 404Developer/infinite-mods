"""Cable end pieces. Origin at the centre of the socket, +Z toward the attached machine."""
from infinite_art.pixel import SCARLET
from lattice_models import (box, plate, quat, PEARL, ICE, STEEL, GRAPHITE, FRAME, CARBON,
                            AMBER, ORANGE, VIOLET, EMERALD, PLASMA, BRASS)

MEDIA = {"Item_Tunnel": EMERALD, "Fluid_Tunnel": PLASMA, "Signal_Tunnel": ORANGE,
         "Power_Tunnel": AMBER, "Light_Tunnel": ICE, "Network_Tunnel": VIOLET}

BANDS = {**MEDIA, "Energy_Acceptor": AMBER, "Power_Fibre": AMBER,
         "Toggle_Bus": ICE, "Inverted_Toggle_Bus": VIOLET,
         "Import_Bus": EMERALD, "Export_Bus": ORANGE, "Storage_Bus": VIOLET,
         "Fluid_Import_Bus": PLASMA, "Fluid_Export_Bus": PLASMA,
         "Level_Emitter": ORANGE, "Energy_Emitter": AMBER, "Interface": ICE,
         "Pattern_Provider": VIOLET, "Annihilation_Plane": ORANGE, "Formation_Plane": ICE}


def styles(name):
    if name in MEDIA:
        return ["Send", "Receive", "IdleSend", "IdleReceive", "Clash"]
    if name.endswith("Toggle_Bus"):
        return ["Off", "On"]
    if name.endswith("Emitter"):
        return ["Idle", "Active"]
    return ["Face"]


def mount(name, style):
    band = BANDS[name]
    switch = name.endswith("Toggle_Bus")
    lit = not style.startswith("Idle") and style != "Off"
    stripe = SCARLET if style=="Clash" else band if lit else STEEL
    nodes = [box("Stem", (0,0,-4.5), (7,7,7), CARBON),
             box("Gasket", (0,0,-3), (9,9,1), FRAME),
             box("Heatsink", (0,0,-1), (11,11,3), GRAPHITE),
             box("Socket", (0,0,.75), (12,12,1), CARBON)]
    for sign in (-1, 1):
        nodes.extend([box(f"Strip{sign}", (sign*3.5,0,-5.5), (.5,2,4), stripe, lit),
                      box(f"Cheek{sign}", (sign*6,0,2), (2,11,5), PEARL),
                      box(f"Rim{sign}", (0,sign*6,2), (12,2,5), PEARL),
                      box(f"Bevel{sign}", (sign*6,0,4.625), (.75,6,.25), FRAME),
                      box(f"Runner{sign}", (0,sign*5,2.25), (10,.75,2.5), STEEL),
                      box(f"Pilot{sign}", (0,sign*6,4.625), (5,.75,.25), stripe, lit)])
        for high in (-1, 1):
            nodes.append(box(f"Key{sign}_{high}", (sign*5,high*6,4.625), (1,1,.25),
                             ORANGE if high == -1 and sign == 1 else CARBON))
    if name in MEDIA:
        # A deep bore is ringed by four rails. Arrow direction changes with the endpoint.
        d = 1 if style.endswith("Send") else -1
        for sign in (-1, 1):
            nodes.extend([box(f"TopSeal{sign}", (0,sign*3.75,2.5), (8,1,2.5), band, lit),
                          box(f"SideSeal{sign}", (sign*3.75,0,2.5), (1,6.5,2.5), band, lit)])
            if style=="Clash":
                nodes.append(box(f"Cross{sign}", (0,0,2.5), (6,1,1), SCARLET, True, quat("z",sign*45)))
            else:
                nodes.append(box(f"Chevron{sign}", (sign*1.1,d*.25,2), (3,1,1),
                                 ICE if lit else STEEL, lit, quat("z",-sign*d*38)))
        nodes.append(box("Throat", (0,0,1.375), (6,6,.25), plate(GRAPHITE,0)))
    elif switch:
        for side in (-1, 1):
            nodes.extend([box(f"Post{side}", (side*3,0,2), (1,7,1.5), BRASS),
                          box(f"Contact{side}", (side*3,side*3,3.125), (1.5,1.5,.75), AMBER)])
        y = 2.25 if lit else -2.25
        nodes.extend([box("Guide", (0,0,2), (3,8,1.5), GRAPHITE),
                      box("Slide", (0,y,3.25), (7.5,2.5,1.5), band, lit),
                      box("Grip", (0,y,4.25), (3,1.5,.5), PEARL)])
    elif name in ("Power_Fibre", "Energy_Acceptor"):
        for i in range(3):
            x = (i-1)*3
            nodes.extend([box(f"Well{i}", (x,0,2), (2.5,7,1.5), STEEL),
                          box(f"Contact{i}", (x,0,3.5), (1.5,5,1.5),
                              BRASS if name == "Energy_Acceptor" else AMBER, name == "Power_Fibre")])
    elif name.endswith("_Plane"):
        for sign in (-1, 1):
            nodes.extend([box(f"Beam{sign}", (sign*10,0,3.5), (2,21,2), PEARL),
                          box(f"Rail{sign}", (0,sign*10,3.5), (18,2,2), FRAME),
                          box(f"Arc{sign}", (sign*10,0,4.75), (1,16,.5), band, True),
                          box(f"Line{sign}", (0,sign*10,4.75), (14,1,.5), band, True),
                          box(f"Link{sign}", (sign*8,0,3), (2,4,2), GRAPHITE)])
        nodes.append(box("Lens", (0,0,2.25), (5,5,2), band, True, quat("z",45)))
    elif name.endswith("_Emitter"):
        nodes.extend([box("Shield", (0,0,2), (7,7,1.5), STEEL),
                      box("Lens", (0,0,3.25), (4,4,2), stripe, lit, quat("z",45)),
                      box("Point", (0,0,4.5), (1.5,1.5,.5), ICE if lit else GRAPHITE, lit)])
    elif name in ("Storage_Bus", "Pattern_Provider", "Interface"):
        for i in range(3):
            nodes.extend([box(f"Tray{i}", (0,3*i-3,2.5), (9,2.5,2), GRAPHITE),
                          box(f"Groove{i}", (-1,3*i-3,3.75), (5,1,.5), STEEL),
                          box(f"Activity{i}", (3,3*i-3,4), (1,1,1), band, True)])
    else:
        d = -1 if "Import" in name else 1
        for row in (-1, 1):
            for sign in (-1, 1):
                nodes.append(box(f"Flow{row}_{sign}", (sign*1.6,row*2,2.5), (4.5,1.5,2.5),
                                 band, True, quat("z",-sign*d*36)))
    return nodes
