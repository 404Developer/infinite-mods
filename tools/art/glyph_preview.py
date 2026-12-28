"""Optional offline hardware catalogue. Run after glyph.py with ffmpeg on PATH."""
from pathlib import Path
from base64 import b64encode
from html import escape
import json
import subprocess
import numpy as np
from infinite_art.model import Model, Node, qmul
from infinite_art.render import render_preview
from glyph_catalog import BLOCKS, ITEMS, recipe
from glyph_models import build, rover
from glyph_rig import module, SPAN

ROOT=Path(__file__).resolve().parents[2]
OUT=ROOT/"build/glyph/previews"
ART=ROOT/"mods/glyph/src/main/resources/Common/Blocks/Infinite/Glyph"


def sample(keys, frame, duration, loop, quaternion):
    a=keys[0]
    if frame<=a["time"]:
        return np.array(list(a["delta"].values()))
    for key in keys[1:]:
        if key["time"]>frame:
            b=key
            break
        a=key
    else:
        if not loop:
            return np.array(list(a["delta"].values()))
        b=dict(keys[0],time=duration)
    t=(frame-a["time"])/(b["time"]-a["time"])
    u,v=(np.array(list(k["delta"].values())) for k in (a,b))
    if quaternion and np.dot(u,v)<0:
        v=-v
    result=(1-t)*u+t*v
    return result/np.linalg.norm(result) if quaternion else result


def movie(name, clip, model=None, start=0, angle=-24):
    if model is None:
        model=Model(build(name))
    moving={n.name:(n,n.pos,n.rot) for n,_,_ in model._walk() if n.name in clip["nodeAnimations"]}
    loop=not clip["holdLastKeyframe"]
    frames=31 if start else clip["duration"]
    dest=OUT/(name+".mp4")
    with subprocess.Popen(["ffmpeg","-y","-v","error","-f","rawvideo","-pix_fmt","rgb24","-s","320x320",
                           "-r","30" if loop else "60","-i","-","-vcodec","libx264","-threads","2",
                           "-pix_fmt","yuv420p","-crf","15","-movflags","+faststart",str(dest)],stdin=subprocess.PIPE) as proc:
        for frame in range(start,start+frames):
            for key,(node,pos,rot) in moving.items():
                track=clip["nodeAnimations"][key]
                if track["position"]:
                    node.pos=tuple(pos+sample(track["position"],frame,frames,loop,False))
                if track["orientation"]:
                    node.rot=qmul(rot,sample(track["orientation"],frame,frames,loop,True))
            lo,hi=model.bounds()
            assert (lo>=[-16.02,-.02,-16.02]).all() and (hi<=[16.02,32.02,16.02]).all(), (name,frame,lo,hi)
            model.pack()
            preview=render_preview(model,320,angle,37 if name=="Link_Plate" else 15,background="#fff4e4",supersample=2)
            if frame==start and start:
                preview.save(OUT/(name+".png"))
            rgb=preview.tobytes()
            proc.stdin.write(rgb)
        if not loop:
            for i in range(75):
                proc.stdin.write(rgb)
    assert proc.returncode==0
    return dest


def upgrade_examples():
    yield """</section><h2>Fit a Rover</h2>
<p>Place the first item in cargo slot 1 and the second in slot 2. Send <b>equip left 1</b>, then <b>equip right 2</b>. Select a pair below for the Lua action shown.</p><section>"""
    clip=json.loads((ART/"Equipment/Modules.blockyanim").read_text())
    for label,chassis,l,r,side,cmd in [
        ("Rift Radio + Pickaxe","Quarry_Rover",7,1,2,'turtle.dig("right")'),
        ("Hoe + Chime","Orchard_Rover",2,8,1,'turtle.dig("left")'),
        ("Workbench + Sword","Gilded_Rover",9,3,2,'turtle.attack("right")'),
        ("Hatchet + Shovel","Rover",4,5,1,'turtle.dig("left")')]:
        left=module(l,-1)
        pivot=Node("LeftPivot",left.pos).add(left)
        left.pos=(0,0,0)
        model=Model(rover(chassis,bare=True)+[pivot,module(r,1)])
        name=f"Rig{l}{r}"
        path=movie(name,clip,model,r*SPAN+32*side,-24 if side==1 else 24)
        poster=embed(OUT/(name+".png"))
        yield f'<figure><video muted loop playsinline aria-label="{label}" poster="{poster}" src="{embed(path)}"></video><details><summary>{label}</summary><div><code>{escape(cmd)}</code></div></details></figure>'


def embed(path):
    return "data:"+("image/png" if path.suffix==".png" else "video/mp4")+";base64,"+b64encode(path.read_bytes()).decode()


def catalogue():
    page="""<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Infinite Glyph • Workshop</title>
<style>
*{box-sizing:border-box}body{margin:auto;max-width:1280px;padding:clamp(18px,4vw,54px);background:#fff4e4;color:#322930;font:16px/1.48 "Segoe UI",sans-serif}header{display:flex;align-items:center;justify-content:space-between;gap:16px;border-bottom:4px solid #bb581e;padding:0 0 1em}h1,h2,summary{font:900 clamp(26px,5vw,60px)/1.05 "Arial Black","Segoe UI",sans-serif;letter-spacing:-.035em;text-transform:uppercase;margin:0}header div small{font:bold 14px/1.6 monospace;color:#903c17;letter-spacing:.16em;text-transform:uppercase}button{border:0;border-radius:5px;background:#173636;color:#83ffe6;padding:11px 16px;font:bold 14px monospace;cursor:pointer}button:hover{background:#225654}h2{font-size:24px;margin-top:36px;border-top:2px solid #d1b59c;padding-top:24px}section{display:grid;grid-template-columns:repeat(4,1fr);gap:16px}figure{margin:0}video,img{display:block;width:100%;aspect-ratio:1;object-fit:contain}summary{font-size:clamp(14px,1.4vw,19px);cursor:pointer;text-align:center;text-wrap:balance;list-style:none}summary:focus-visible,button:focus-visible{outline:3px solid #ac6611}summary:hover,details[open] summary{color:#97431d}summary:after{content:"\\00a0+";color:#bb581e}details[open] summary:after{content:"\\00a0−"}details div{margin:12px 0;padding:12px 15px;background:#f7e5cf;border-top:3px solid #bb581e;font-size:15px}ul{padding-left:19px;margin:5px 0}footer{font-size:14px;color:#614b47;border-top:1px solid #dabca0;padding-top:14px;margin-top:36px}
@media(max-width:820px){section{grid-template-columns:repeat(2,1fr)}}
@media(prefers-reduced-motion:reduce){video{pointer-events:none}}</style>
<header><div><small>Workshop &nbsp; / &nbsp; 0.9.0</small><h1>Infinite Glyph</h1></div><button>Pause motion</button></header>
<p>Select a name for its recipe. Craft at the Workbench under Tinkering. Use a placed Terminal to open its editor.</p><section>"""
    catalogue=BLOCKS|ITEMS
    catalogue["Disk"]=catalogue.pop("Disk")
    for name,(description,bill) in catalogue.items():
        if name=="Logic_Core":
            page+='</section><h2>Components and handhelds</h2><section>'
        if name=="White_Disk":
            page+='</section><h2>Coloured Disks</h2><p>The original Disk is blue. In a Disk Dock choose Dye Disk to recolour a saved Disk using one pigment from hotbar slot 1.</p><section>'
        label=name.replace("_"," ")
        poster=embed(OUT/(name+".png"))
        clip=ART/(name+".blockyanim")
        if clip.is_file():
            video=movie(name,json.loads(clip.read_text()),angle=24 if name.endswith("Rover") else -24)
            art=f'<video muted loop playsinline aria-label="{label}" poster="{poster}" src="{embed(video)}"></video>'
        else:
            art=f'<img alt="{label}" src="{poster}">'
        r=recipe(name,bill)
        steps="".join("<li>"+str(row["Quantity"])+" × "+row["ItemId"].removeprefix("Ingredient_").removeprefix("Glyph_").replace("_"," ")+"</li>" for row in r["Input"])
        how=("<b>Makes "+str(r["OutputQuantity"])+"</b><ul>"+steps+"</ul>") if bill else "<b>Use the Press</b>"
        if name=="Rune_Relay":
            how="<b>Server-issued equipment</b><p>Ask a server operator about availability and permitted commands.</p>"
        if name=="Runic_Terminal":
            how="<b>Rover Cargo</b><p>Refit one plain server-issued Rune Relay with seven Gold Bars and one Cyan Crystal. This spends the Relay. Command permissions stay the same.</p>"
        if name in ("Link_Port","Link_Plate"):
            other="Link Plate" if name=="Link_Port" else "Link Port"
            how+=f"<p>Or put one {other} by itself in Rover Cargo and choose Refit.</p>"
        if name=="Archive_Disk":
            how="<b>Treasure</b><p>Look in high-tier Zone 1 Goblin chests, Goblin portal caches and ancient Hollows portal chests. Try <code>disk/firefly</code> or <code>disk/survey</code> at the Terminal.</p>"
        if name.endswith("_Head"):
            hardware="Display" if name=="Lenskeeper_Head" else "Gilded Terminal"
            how=f"<b>Rover Cargo</b><p>Put eight Bone Fragments or one Pile of Skulls with a fresh {hardware} in Cargo. Send <code>craft</code>.</p>"
        if name=="Folio":
            how="<b>Read a Print or Folio</b><p>Put another one in the next hotbar slot. Keep one Fibre on the bar, then choose Add pages. Maximum 16 pages.</p>"
        if name=="Journal":
            how="<b>Read a Print or Folio</b><p>Keep one Fibre and one Leather on the hotbar. Choose Bind journal to seal the pages.</p>"
        page+=f'<figure>{art}<details><summary>{label}</summary><div>{escape(description)}<br><br>{how}</div></details></figure>'
        print(name,flush=True)
    page+="".join(upgrade_examples())
    page+="<style>code{overflow-wrap:anywhere}</style>"
    page+="""</section><footer>Local model renders sampled from the animation tracks. Activity repeats here for review. In play, the Rift Radio floats and both heads look around continuously. Other mechanisms move as they work.</footer>
<script>const b=document.querySelector("button");let playing=false;function play(active){playing=active;for(const v of document.querySelectorAll("video")){if(active)v.play().catch(()=>{});else v.pause()}b.textContent=active?"Pause motion":"Play motion"}b.onclick=()=>play(!playing);play(!matchMedia("(prefers-reduced-motion: reduce)").matches)</script></html>"""
    (OUT.parent/"Glyph-Workshop.html").write_text(page,encoding="utf-8")


if __name__=="__main__":
    catalogue()
