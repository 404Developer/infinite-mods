"""Native keyframes. Each tread shoe wraps around both idlers without scaling the track."""
from infinite_art import anim
from infinite_art.model import quat
from glyph_models import TRACK


def offset(points):
    return [anim._offset(t,p) for t,p in points]


def movement(name):
    if name.endswith("_Head"):
        if name=="Lenskeeper_Head":
            look=[(0,(0,0,0)),(22,(0,0,0)),(27,(-1.9,.7,0)),(46,(-1.9,.7,0)),
                  (53,(1.9,0,0)),(72,(1.9,0,0)),(79,(0,-1,0)),(88,(0,0,0)),(119,(0,0,0))]
            tracks={node:anim._track(position=offset(look)) for node in ("Eye","Reflection")}
        else:
            blink=[(0,(0,0,0)),(48,(0,0,0)),(51,(0,-.85,0)),(55,(0,.2,0)),(61,(0,0,0)),(119,(0,0,0))]
            tracks={side+"Brow":anim._track(position=offset(blink)) for side in ("Left","Right")}
            glance=[(0,(0,0,0)),(23,(0,0,0)),(28,(.8,.25,0)),(48,(.8,.25,0)),(52,(-.8,-.25,0)),
                    (77,(-.8,-.25,0)),(82,(0,0,0)),(119,(0,0,0))]
            tracks.update({s+n:anim._track(position=offset(glance)) for s in ("Left","Right") for n in ("Iris","Gleam")})
        return {"formatVersion":1,"duration":120,"holdLastKeyframe":False,"nodeAnimations":tracks}
    if name=="Rift_Radio":
        clip=anim.spin(node="Prism",frames=120)
        clip["nodeAnimations"]["Prism"]["position"]=offset([
            (0,(0,0,0)),(15,(0,1.2,0)),(30,(0,1.6,0)),(45,(0,1.2,0)),
            (60,(0,0,0)),(75,(0,-1.2,0)),(90,(0,-1.6,0)),(105,(0,-1.2,0))])
        return clip
    tracks={}
    if name in ("Terminal","Gilded_Terminal","Runic_Terminal"):
        # A short mechanical stroke, then the two lamps and three paired
        # cooling fins rise in sequence. The glass stays fixed under live text.
        press=offset([(0,(0,0,0)),(4,(0,0,-.78)),(7,(0,0,-.78)),
                      (11,(0,0,0)),(13,(0,0,-.09)),(16,(0,0,0))])
        for part in ("Power","Switch"):
            tracks[part]=anim._track(position=press)
        for light,t in (("LED",7),("Lock",12)):
            tracks[light]=anim._track(position=offset([
                (0,(0,0,0)),(3,(0,0,-.78)),(t,(0,0,-.78)),
                (t+3,(0,0,.25)),(t+6,(0,0,0))]))
        for side,sign in (("Left",-1),("Right",1)):
            for i in range(3):
                t=5+3*i
                tracks["Vent"+side+str(i)]=anim._track(position=offset([
                    (0,(0,0,0)),(t,(0,0,0)),(t+5,(sign*1.08,0,0)),
                    (t+9,(sign*.96,0,0)),(t+15,(0,0,0))]))
        if name=="Runic_Terminal":
            for top in ("Seal","Enamel"):
                tracks[top]=anim._track(orientation=[
                    {"time":t,"delta":dict(zip("xyzw",quat("y",angle))),"interpolationType":"linear"}
                    for t,angle in ((0,0),(4,0),(10,54),(15,156),(20,258),(26,352),(30,360))])
    elif name.endswith("Rover"):
        tracks=anim.turns({"Wheel"+str(i):("x",1) for i in range(6)},frames=30)["nodeAnimations"]
        for i,(y,z,angle) in enumerate(TRACK):
            position,turns=[],[]
            for step in range(7):
                ny,nz,na=TRACK[(i+step)%len(TRACK)]
                position.append((step*5,(0,ny-y,nz-z)))
                q=quat("x",(na-angle)%360)
                turns.append({"time":step*5,"delta":dict(zip("xyzw",q)),"interpolationType":"linear"})
            for side in ("Port","Starboard"):
                tracks[side+str(i)]=anim._track(position=offset(position),orientation=turns)
    elif name=="Radio":
        tracks["Beacon"]=anim._track(position=offset([
            (0,(0,0,0)),(5,(0,-1.3,0)),(11,(0,1.4,0)),(20,(0,-.4,0)),(27,(0,0,0))]))
        for i in range(3):
            t=3+5*i
            tracks["Indicator"+str(i)]=anim._track(position=offset([
                (0,(0,0,0)),(t,(0,0,0)),(t+4,(0,.65,.45)),(t+10,(0,0,0))]))
    elif name=="Script_Stand":
        for i,side in enumerate((-1,1)):
            lift=offset([(0,(0,0,0)),(6,(side*1.25,.7,1.1)),(13,(side*1.25,.7,1.1)),
                         (18,(-side*.18,-.1,-.2)),(22,(0,0,0)),(30,(0,0,0))])
            for node in ("Clamp","Stud"):
                tracks[node+str(i)]=anim._track(position=lift)
        tracks["Gem"]=anim._track(position=offset([(0,(0,0,0)),(11,(0,0,.85)),(25,(0,0,0))]))
    elif name=="Print_Frame":
        for i,sign in enumerate((-1,1)):
            tracks["Clip"+str(i)]=anim._track(position=offset([
                (0,(0,0,0)),(6,(0,sign*1.7,.75)),(13,(0,sign*1.7,.75)),
                (18,(0,-sign*.25,0)),(23,(0,0,0)),(30,(0,0,0))]))
    elif name=="Link_Plate":
        for i in range(4):
            t=3+i*3
            tracks["Spark"+str(i)]=anim._track(position=offset([
                (0,(0,0,0)),(t,(0,0,0)),(t+4,(0,1.25,0)),(t+11,(0,0,0)),(30,(0,0,0))]))
    elif name=="Link_Port":
        tracks["Pin"]=anim._track(position=offset([
            (0,(0,0,0)),(4,(0,.5,-.4)),(10,(0,5.5,0)),(16,(0,6.5,0)),(24,(0,0,0)),(28,(0,.4,0)),(30,(0,0,0))]))
    elif name=="Disk_Dock":
        tracks["Output"]=anim._track(position=offset([
            (0,(0,0,0)),(6,(0,.4,-6)),(12,(0,.3,-2)),(20,(0,0,.2)),(26,(0,0,0))]))
    elif name=="Press":
        tracks["Output"]=anim._track(position=offset([
            (0,(0,0,0)),(3,(0,3,-7)),(11,(0,2,-4)),(15,(0,2,-4)),(27,(0,0,0))]))
        tracks["Stock"]=anim._track(position=offset([(0,(0,0,0)),(14,(0,-4,1)),(28,(0,0,0))]))
    elif name=="Chime":
        tracks["Driver"]=anim._track(position=offset([(i,(0,0,-1.5 if i%4==2 else 0)) for i in range(0,29,2)]))
    elif name=="Rune_Relay":
        tracks["Dial"]=anim._track(orientation=[
            {"time":t,"delta":dict(zip("xyzw",quat("z",a))),"interpolationType":"linear"}
            for t,a in [(0,0),(4,12),(8,-45),(12,-135),(16,-225),(20,-315),(24,-369),(28,-360)]])
    if tracks:
        return {"formatVersion":1,"duration":31,"holdLastKeyframe":True,"nodeAnimations":tracks}
