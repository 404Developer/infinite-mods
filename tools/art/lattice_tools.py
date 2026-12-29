"""Hand tools. All work ends are built in local units about the grip at the origin."""
from infinite_art.model import Model, Node, qmatrix, quat
from infinite_art.pixel import Ramp, AMBER, CARBON, COBALT, FRAME, PEARL, STEEL, VIOLET
from lattice_catalog import GEAR, PALETTE
from lattice_models import box, plate, ICE, ORANGE, PLASMA


POWERED={"Charged_Staff","Matter_Cannon","Entropy_Manipulator","Colour_Applicator"}


def powered(name):
    if name=="Charged_Staff":
        parts=[box("Rod",(0,10,0),(3,48,3),FRAME),box("Drive",(0,7,0),(5,12,5),STEEL),
               box("Power",(0,8,3),(2,8,1),ICE,True),box("Butt",(0,-14,0),(5,4,5),PEARL),
               box("Collar",(0,30,0),(8,5,8),PEARL),box("Anode",(0,38,0),(7,14,7),PLASMA,True,quat("y",45))]
        for sign in (-1,1):
            parts.append(box(f"Rail{sign}",(sign*6,36,0),(2,15,3),STEEL,False,quat("z",sign*-12)))
            # The tip sleeves the angled rail. Leave a lip on all four sides
            # so the steel and luminous faces never share a depth plane.
            tip=box(f"Tip{sign}",(sign*7.7,44,0),(2,4,3),ICE,True,quat("z",-12*sign))
            tip.stretch=(1.2,1,1.16)
            parts.append(tip)
        return parts
    big=name=="Matter_Cannon"
    light=VIOLET if big else ICE if name=="Entropy_Manipulator" else AMBER
    parts=[box("Handle",(0,0,0),(5,13,6),FRAME,False,quat("x",12)),
           box("Case",(0,8,0),(10,9,17),PEARL),box("End",(0,8,9),(8,7,2),STEEL),
           box("Indicator",(0,9,10.5),(5,1,1),light,True),box("Knob",(0,13,5),(4,2,4),ORANGE),
           box("Grip",(0,0,-4),(3,3,3),CARBON)]
    reach=24 if big else 9
    for s in (-1,1):
        parts.append(box(f"Arm{s}",(4*s,8,-8-reach/2),(3,7,reach),STEEL))
        parts.append(box(f"Flux{s}",(5.75*s,8,-8-reach/2),(.5,2,reach-2),light,True))
    if big:
        parts.extend([box("Barrel",(0,8,-19),(4,5,21),FRAME),box("Muzzle",(0,8,-32),(12,9,4),PEARL),
                      box("Socket",(0,8,-34.5),(8,6,1),CARBON),box("Bore",(0,8,-35.5),(4,4,1),VIOLET,True),
                      box("Feed",(0,1,-10),(6,10,7),STEEL,False,quat("x",-16))])
    else:
        parts.append(box("Emitter",(0,8,-14),(4,4,10),light,True,quat("z",45)))
        if name=="Colour_Applicator":
            for i,c in enumerate([ICE,VIOLET,AMBER]):
                parts.append(box(f"Vial{i}",(3*i-3,14,-4),(2,6,3),c,True))
        else:
            for i in range(4):
                parts.append(box(f"Fin{i}",(0,14,-7+2*i),(8,3,1),STEEL))
    return parts


def carried(name,parts):
    """Use the player's hand as pivot. Keep the picker swung through the YZ plane."""
    staff=name=="Charged_Staff"
    # Geometry is painted in icon space. Scale just the shapes and their
    # centres so the equipped view shares the original atlas and icon.
    for n in parts:
        x,y,z=n.pos
        if staff:
            n.pos=(x*1.75,y*1.75,z*1.75)
            n.stretch=tuple(axis*1.75 for axis in n.stretch)
            if n.name=="Rod":
                n.pos=(0,2,0)
                n.stretch=(1.75,114/48,1.75)
            elif n.name=="Butt":
                n.pos=(0,-55,0)
        else:
            # Put the head 30 units above the palm and retain a counterweight
            # below the fist. The long edge faces the target during Mine.
            n.pos=(x*1.8,y*1.6-11,z*1.65)
            n.stretch=(1.8,1.6,1.65)
            if n.name.startswith(("Arm","Face","Tip")):
                n.pos=(x*1.4,y*1.2-.8,0)
                n.stretch=(1.4,1.6,1.65)
            elif n.name=="Stock":
                n.pos=(0,4.5,0)
                n.stretch=(1.8,67/30,1.65)
            elif n.name.startswith("Wrap"):
                n.pos=(0,y*1.8,0)
            elif n.name in ("Ring-7","Stud"):
                n.pos=(0,-28 if n.name=="Ring-7" else -30.4,0)
            elif n.name=="Inlay":
                n.pos=(0,14,2.78)
                n.stretch=(1.8,1.14,1.65)
    if staff:
        # Place the idle spark gap above the crystal and both luminous tips.
        # A billboard at the crystal centre disappears inside the solid gem.
        parts.append(Node("Corona",(0,84,0)))
    height,centre,reach,angle=(39,18,(0,77,0),0) if staff else (17,15,(0,37,19),60)
    palm=Node("Grip",(0,-centre,0),quat("y",0 if staff else -90),parts)
    # The attachment tracks on the animation move the entire rig. Cancel
    # the projectile socket pitch before applying the local hand transform.
    inverse=quat("x",-angle)
    offset=qmatrix(inverse) @ (0,centre-reach[1],-reach[2])
    item=Node("Origin_Item",tuple(offset),inverse,[palm])
    tip=Node("Origin_Projectile",reach,quat("x",angle),[item])
    held=Model([Node("R-Attachment",(0,height,0),children=[tip])],fmt="character")
    held.pack()
    doc=held.to_json()
    socket=doc["nodes"][0]
    for key in ("R-Attachment","Origin_Projectile","Origin_Item","Grip"):
        assert socket["name"]==key
        socket["shape"]["settings"]["isPiece"]=key in ("R-Attachment","Origin_Projectile")
        socket["shape"]["stretch"]=dict(x=1,y=1,z=1)
        socket=socket["children"][0]
    return doc,held.texture


def pigment(colour):
    rgb=bytes.fromhex(PALETTE[colour][0])
    return Ramp(colour, ["#"+"".join(f"{min(255,int(c*t)):02x}" for c in rgb)
                         for t in (.4,.65,1,1.28,1.65)],2)


def paintball(name):
    lit=name.startswith("Lumen")
    p=pigment(name.split("Paintball_")[-1]) if name!="Solvent" else PEARL
    nodes=[box("Reservoir",(0,7,0),(12,10,12),p,lit),box("Crown",(0,13,0),(8,2,8),p,lit),
           box("Foot",(0,1,0),(8,2,8),p,lit),box("Spark",(3,10,6.25),(3,2,.5),PEARL,True)]
    for sign in (-1,1):
        nodes.append(box(f"Side{sign}",(7*sign,7,0),(2,7,8),p,lit))
        nodes.append(box(f"Band{sign}",(0,7,7*sign),(8,7,2),p,lit))
    if lit or name=="Solvent":
        nodes.append(box("Seal",(0,7,0),(17,2,17),ICE if lit else STEEL,lit))
    return nodes


def splat(colour,lit):
    paint=pigment(colour)
    return [box(f"Blot{i}",(x,.25,z),(w,.5,h),paint,lit) for i,(x,z,w,h) in enumerate(
        [(0,0,12,12),(2,7,5,2),(-5,-7,3,2),(7,-1,2,7),(-7,1,2,4),(10,5,2,2),(-10,-3,2,3),(-5,10,3,3)])]


def equipment(name, data):
    gem, kind = GEAR[name]
    phase = gem == "Phase"
    data.update(Categories=["Infinite.Tools"], Quality="Rare" if phase else "Uncommon")
    for key in ("ItemSoundSetId","Tags","PlayerAnimationsId"):
        data.pop(key,None)
    if kind == "Wrench":
        data.update(Parent="Infinite_Wrench")
        return
    data["MaxDurability"]={"Pickaxe":500,"Axe":500,"Hoe":300,"Sword":250,"Shovel":250,"Knife":250}[kind]*(3 if phase else 1)
    if kind == "Knife":
        data.update(PlayerAnimationsId="Item", ItemSoundSetId="ISS_Items_Ingots")
        return
    base={"Sword":"Weapon_Sword","Axe":"Tool_Hatchet"}.get(kind,"Tool_"+kind)
    # Give Phase the iron mining tier and a 20% work rate bonus. These are
    # gather strengths, so machines and players read the same values.
    data["Parent"] = base + ("_Thorium" if phase and kind=="Sword" else "_Iron")
    if phase and kind in ("Pickaxe","Axe","Shovel"):
        mining=kind=="Pickaxe"
        strengths={"SoftBlocks":1,"Soils":.5 if kind!="Axe" else .05,
                   "Woods":.30 if kind=="Axe" else .05,"Rocks":.5 if mining else .05,
                   "Benches":.5,"Metals":.001}
        if kind!="Shovel":
            strengths["VolcanicRocks"]=.17 if mining else .017
        if mining:
            strengths["GoblinMetal"]=.34
        for ores,power,secondary in (("Copper",.5,.046),("Iron Silver Gold",.25,.042),
                                     ("Thorium Cobalt",.125,.036),("Adamantite",.084,.032),
                                     ("Mithril",.063,.028)):
            for ore in ores.split():
                strengths["Ore"+ore]=power if mining else secondary
        specs=[]
        for gather,strength in strengths.items():
            spec={"GatherType":gather,"Power":round(strength*1.2,5)}
            if mining and gather=="Rocks": spec["Quality"]=3
            if gather=="Metals": spec["IsIncorrect"]=True
            specs.append(spec)
        data["Tool"]={"Specs":specs,"DurabilityLossBlockTypes":[{
            "BlockSets":["Stone","Rock","Ores","Soil","Wood"],
            "DurabilityLossOnHit":.05 if kind=="Shovel" else .25}]}


def mesh(name):
    gem, kind=GEAR[name]
    colour,edge={"Ember":(ORANGE,AMBER),"Prism":(COBALT,ICE),"Phase":(VIOLET,PLASMA)}[gem]
    nodes=[]
    def add(n,pos,size,paint,glow=False,angle=0):
        nodes.append(box(n,pos,size,paint,glow,quat("z",angle)))
    short=kind in ("Sword","Knife","Wrench")
    high=7 if short else 23
    add("Stock",(0,(high-7)/2,0),(3,high+7,3),FRAME)
    for i in range(4):
        add(f"Wrap{i}",(0,i*2-4,0),(3.8,1.6,3.8),plate(CARBON,2),False,-9)
    for y in (-7,high):
        add(f"Ring{y}",(0,y,0),(5,2,5),PEARL)
    add("Stud",(0,-8.5,0),(3,1,3),edge,True)
    add("Pilot",(0,high,2.75),(3,1,.5),edge,True)
    if not short:
        add("Inlay",(0,14,1.75),(1,14,.5),edge,True)
        add("Collar",(0,high-2,0),(4,2,4),STEEL)
    if kind in ("Sword","Knife"):
        blade=30 if kind=="Sword" else 12
        add("Guard",(0,9,0),(12 if kind=="Sword" else 7,2,4),STEEL)
        add("Tang",(0,10+blade/2,0),(5,blade,2),colour)
        add("Core",(0,11+blade/2,1.25),(1,blade-3,.5),edge,True)
        for s in (-1,1):
            add(f"Edge{s}",(3*s,10+(blade-4)/2,0),(1,blade-4,1),PEARL)
            if kind=="Sword":
                add(f"Wing{s}",(6*s,10,0),(5,2,3),colour,False,s*35)
        add("Tip",(0,blade+10.5,0),(3,3,1.5),colour)
        add("Point",(0,blade+13,0),(1,2,1),edge,True)
    elif kind=="Wrench":
        add("Jaw",(0,10,0),(11,4,4),STEEL)
        for s in (-1,1):
            add(f"Prong{s}",(5*s,14,0),(3,8,4),colour)
            add(f"Key{s}",(4*s,17,0),(4,3,4),PEARL)
        if name=="Network_Tool":
            add("Panel",(0,4,4),(13,10,2),PEARL)
            add("Readout",(0,4,5.5),(11,8,1),plate(CARBON,1,"tree"),True)
    elif kind=="Shovel":
        add("Spade",(0,30,0),(11,10,2),colour)
        add("Keel",(0,29,1.5),(3,9,1),PEARL)
        add("Cut",(0,36,0),(9,2,1),STEEL)
        add("Edge",(0,38,0),(6,2,1),edge,True)
    else:
        add("Socket",(0,26,0),(7,4,6),STEEL)
        if kind=="Axe":
            add("Cheek",(6,26,0),(7,8,4),colour)
            add("Beard",(10.5,25,0),(4,14,3),colour)
            add("Edge",(13,25,0),(1,16,2),edge,True)
            add("Poll",(-5,26,0),(3,5,5),PEARL)
        else:
            for s in ((1,-1) if kind=="Pickaxe" else (1,)):
                add(f"Arm{s}",(7*s,25,0),(8,4,4 if kind=="Pickaxe" else 8),colour,False,-s*12)
                add(f"Face{s}",(12*s,23,0),(5,3,3 if kind=="Pickaxe" else 10),colour,False,-s*30)
                add(f"Tip{s}",(15*s,21,0),(4,1.5,2 if kind=="Pickaxe" else 10),edge,True,-s*42)
    return nodes
