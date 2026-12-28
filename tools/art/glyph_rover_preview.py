"""Render the exported fitted rig on a small four-tile turntable. No game install needed."""
import json
import subprocess
import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from infinite_art.model import Model, Node, quat, qmul
from infinite_art.render import _camera, _draw
from glyph_models import rover, part, finish, SHELL, BASE, COPPER, LIGHT, RUBBER
from glyph_preview import ART, OUT, sample
from glyph_rig import module, SPAN


def pedestal():
    parts=[part("Base",(0,-4,0),(76,5,76),BASE),
           part("Trim",(0,-2,0),(77,1,77),COPPER)]
    for a in (-1,1):
        for b in (-1,1):
            parts.extend([
                part("Tile",(a*16,-.8,b*16),(31.7,1.5,31.7),finish(SHELL,1)),
                part("Foot",(a*32,-7,b*32),(10,2,10),RUBBER),
                part("Corner",(a*35,-1,b*35),(7,3.5,7),COPPER),
                part("Bolt",(a*35,1,b*35),(3,1.2,3),SHELL),
                part("BoltCore",(a*35,1.7,b*35),(1,.3,1),BASE)])
        parts.extend([
            part("Rail",(a*35,-.7,0),(6,1.8,62),BASE),
            part("Rail",(0,-.7,a*35),(62,1.8,6),BASE)])
        for b in (-1,1):
            for n in (11,16,21):
                parts.extend([
                    part("Tick",(a*35,.3,b*n),(2,.5,3),LIGHT,True),
                    part("Tick",(b*n,.3,a*35),(3,.5,2),LIGHT,True)])
    return parts


def sequence():
    # Clips are relative to the new position and heading. The initial pose of
    # each action must match the previous end pose in world coordinates.
    yield -16,-16,0,1,12
    yield -16,16,0,0,4
    yield -16,16,0,2,9
    yield -16,16,90,6,2
    yield 16,16,90,0,3
    yield 16,16,0,7,8
    yield 16,-16,0,3,4
    yield 16,-16,-90,7,2
    yield -16,-16,-90,0,3
    yield -16,-16,0,6,10


def camera(width):
    # Use a constant orthographic frustum for the entire route. Keep the
    # stationary deck in a separate layer so the vehicle casts a moving shadow.
    res=width*2
    view=_camera(26,19)
    centre=np.array((0,16,0))
    limits=np.array([(-54,-49,0),(54,27,0)])
    extra=limits@view+centre
    deck=Model(pedestal())
    deck.pack()
    floor,alpha,project=_draw(deck,view,res,.044,extra=extra)
    def shadow(corners,blur):
        u,v=project(corners)
        mask=Image.new("L",(res,res),0)
        ImageDraw.Draw(mask).polygon(list(zip(u,v)),fill=255)
        return np.asarray(mask.filter(ImageFilter.GaussianBlur(blur)),dtype=float)[...,None]/255
    contact=shadow(np.array([(x,-8,z) for x,z in [(-37,-37),(-37,37),(37,37),(37,-37)]]),res/50)
    ground=np.array([255,244,228])/255*(1-contact*.45)
    stage=ground*(1-alpha[...,None])+floor*alpha[...,None]
    def draw(model,orientation,position):
        rgb,mask,screen=_draw(model,view,res,.044,extra=extra)
        assert np.allclose(project(extra),screen(extra),atol=1e-5)
        foot=np.array([(x,0,z) for x,z in [(-14,-11),(-14,11),(14,11),(14,-11)]])
        shade=shadow(foot@orientation.T+position,res/72)
        shaded=stage*(1-shade*.52*alpha[...,None])
        height=width*2//3
        crop=slice(width-height,width+height)
        alpha2=mask[crop,:,None]
        pixels=np.clip(shaded[crop]*(1-alpha2)+rgb[crop]*alpha2,0,1)
        return Image.fromarray(np.uint8(pixels*255+.5)).resize((width,height),Image.Resampling.BOX)
    return draw


def render(size=768):
    clip=json.loads((ART/"Equipment/Modules.blockyanim").read_text())
    left=module(7,-1)
    pivot=Node("LeftPivot",left.pos).add(left)
    left.pos=(0,0,0)
    chassis=Node("Carriage").add(*rover("Quarry_Rover",bare=True),pivot,module(1,1))
    vehicle=Node("Placement").add(chassis)
    model=Model([vehicle])
    draw=camera(size)
    tracks=clip["nodeAnimations"]
    moving=[(n, np.array(n.pos),n.rot,tracks[n.name]) for n,_,_ in model._walk() if n.name in tracks]
    OUT.mkdir(parents=True,exist_ok=True)
    path=OUT.parent/"Glyph-Rover.mp4"
    previous=None
    with subprocess.Popen(["ffmpeg","-y","-v","error","-f","rawvideo","-pix_fmt","rgb24",
          "-s",f"{size}x{size*2//3}","-r","30","-i","-","-vcodec","libx264","-threads","2","-crf","15",
          "-pix_fmt","yuv420p","-movflags","+faststart",str(path)],stdin=subprocess.PIPE) as proc:
        for index,(x,z,yaw,action,hold) in enumerate(sequence()):
            vehicle.pos=(x,0,z)
            vehicle.rot=quat("y",yaw)
            for i in range(13):
                frame=SPAN+(action*32+30*i/12 if index else 63)
                for node,pos,rot,track in moving:
                    if track["position"]:
                        node.pos=tuple(pos+sample(track["position"],frame,clip["duration"],False,False))
                    if track["orientation"]:
                        node.rot=qmul(rot,sample(track["orientation"],frame,clip["duration"],False,True))
                _,orientation,position=next(row for row in model._walk() if row[0] is chassis)
                if i==0 or i==12:
                    if i==0 and previous is not None:
                        assert np.allclose(position,previous[0],atol=1e-4)
                        assert np.allclose(orientation,previous[1],atol=1e-4)
                    previous=(position,orientation)
                if index and i==0:
                    continue
                model.pack()
                image=draw(model,orientation,position)
                if (index,i) in ((0,0),(1,6),(2,6),(3,6),(6,6)):
                    image.save(OUT/f"motion-{index}.png")
                rgb=image.tobytes()
                proc.stdin.write(rgb)
            for _ in range(hold):
                proc.stdin.write(rgb)
    assert proc.returncode==0
    print(path)


if __name__=="__main__":
    render()
