"""Build a local, self-contained palette selector from the Rover rig materials."""
from glyph_preview import OUT, embed, Model, render_preview, rover
from glyph_rig import coat, bands
from glyph_font import INK


COLOURS = ["White","Orange","Magenta","Light Blue","Yellow","Lime","Pink","Gray",
           "Light Gray","Cyan","Purple","Blue","Brown","Green","Red","Black"]
PETALS = ["White","Orange",None,"Azure","Yellow",None,"Pink","Storm",
          None,"Cyan","Purple","Blue",None,"Green","Red","Black"]
MODELS = ["Rover","Quarry Rover","Orchard Rover","Gilded Rover"]


def sheet():
    OUT.mkdir(exist_ok=True,parents=True)
    page="""<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Rover finishes • Infinite Glyph</title>
<style>
*{box-sizing:border-box}
body{max-width:1232px;padding:30px;margin:auto;background:#fff4e4;color:#322930;font:17px/1.5 "Segoe UI",sans-serif}
header{display:flex;gap:16px;align-items:center;justify-content:space-between;flex-wrap:wrap;border-bottom:4px solid #be571d;padding-bottom:14px}
h1,h2{font:900 clamp(30px,5vw,55px)/1.12 "Arial Black",sans-serif;letter-spacing:-.04em;margin:0;text-transform:uppercase}
h2{font-size:21px;letter-spacing:-.02em}
small{font:bold 13px/1.8 "Segoe UI",sans-serif;color:#924719;letter-spacing:.25em}
nav{display:flex;flex-wrap:wrap;gap:6px}
button{background:#ffebd0;color:#482c24;border:1px solid #b56732;border-radius:6px;font:700 15px "Segoe UI";padding:10px 13px;cursor:pointer}
button[aria-pressed=true]{background:#492e31;color:white;border-color:#492e31}
section{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:20px}
article{text-align:center;padding-bottom:10px}
img{display:block;width:100%;max-width:220px;aspect-ratio:1;margin:0 auto -5px}
[hidden]{display:none}
i{display:inline-block;width:16px;height:16px;box-shadow:inset 0 0 0 1px #0003;border-radius:3px;margin-right:8px}
span{font-size:15px;color:#634038}
footer{border-top:1px solid #cfa17b;margin-top:18px;padding-top:13px;color:#614b47}
@media(max-width:800px){section{grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}h2{font-size:17px}body{padding:16px}span{font-size:14px}}
@media(max-width:370px){section{grid-template-columns:1fr}}
</style>
<header><div><small>INFINITE GLYPH &nbsp; / &nbsp; WORKSHOP</small><h1>Rover finishes</h1></div>
<nav aria-label="Rover model">"""
    for k,label in enumerate(MODELS):
        page+=f'<button aria-pressed="{str(k==1).lower()}">{label}</button>'
    page+="""</nav></header>
<nav aria-label="Bands"><button aria-pressed="true">Plain</button><button aria-pressed="false">Rainbow</button><button aria-pressed="false">Trans pride</button></nav>
<p id="recipe">To add a pattern, pack the Rover into another Rover's Cargo with a Stick and the matching pigments. Choose Refit. A Stick alone removes the bands.</p>
<p>Open <b>Cargo</b>, put a pigment in the highlighted slot and choose <b>Dye Rover</b>. A matching Lattice paintball works for all 16 shades.</p>
<section aria-label="Colour samples">"""
    for n,(name,colour,petal) in enumerate(zip(COLOURS,INK.split(),PETALS),1):
        page+='<article>'
        for style,trim in enumerate(("Plain","Rainbow","Trans pride")):
            for k,label in enumerate(MODELS):
                chassis=rover(label.replace(" ","_"))
                coat(chassis,n)
                if style:
                    bands(chassis,style)
                path=OUT/f"Coat{n+17*style}-{k}.png"
                model=Model(chassis)
                model.pack()
                render_preview(model,320,25,21,background="#fff4e4",supersample=2).save(path)
                hidden="" if k==1 and not style else " hidden"
                page+=f'<img src="{embed(path)}" alt="{name} {label}, {trim}"{hidden}>'
        source=petal+" Petals" if petal else "Lattice paintball"
        page+=f'<h2><i style="background:#{colour}"></i>{name}</h2><span>{source}</span></article>'
    page+="""</section><footer>Use water in the selected slot to restore the original finish. A second Rover can rinse a packed Rover in a Kinetic Cauldron using 250 mB of water.</footer>
<script>
const selected=[1,0], recipe=document.getElementById('recipe');
const instructions=[recipe.textContent,
  'In another Rover’s Cargo, place the packed Rover, a Stick, and one each of Red, Orange, Yellow, Green, Blue and Purple Petals. Choose Refit.',
  'In another Rover’s Cargo, place the packed Rover, a Stick, and one each of Azure, Pink and White Petals. Choose Refit.'];
document.querySelectorAll('nav').forEach((nav,group)=>{
  const choices=nav.querySelectorAll('button');
  choices.forEach((choice,i)=>choice.onclick=()=>{
    selected[group]=i;
    choices.forEach((other,k)=>other.setAttribute('aria-pressed',String(k===i)));
    recipe.textContent=instructions[selected[1]];
    const index=selected[0]+4*selected[1];
    document.querySelectorAll('article').forEach(row=>row.querySelectorAll('img').forEach((img,j)=>img.hidden=index!==j));
  });
});
</script></html>"""
    path=OUT.parent/"Glyph-Finishes.html"
    path.write_text(page,encoding="utf-8")
    print(path)


if __name__=="__main__":
    sheet()
