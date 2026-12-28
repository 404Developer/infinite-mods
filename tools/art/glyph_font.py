"""Small fullbright character tiles for the in-world Glass display.

Each strip has 16 sockets. A glyph texture holds the same hand-lettered
tile in every ink colour. Its socket model selects the right UV rectangle.
"""
from copy import deepcopy
import unicodedata
import numpy as np
from infinite_art.model import Node, Model, save_png, write_json
from glyph_models import part, GLASS, display_tile

# One base-32 digit per scanline, most significant pixel on the left.
FONT={
    'A':'ehhhvhh','B':'uhhuhhu','C':'fhggghf','D':'uihhhiu','E':'vgguggv',
    'F':'vgguggg','G':'fggnhhf','H':'hhhvhhh','I':'e44444e','J':'72222ic',
    'K':'hikokih','L':'ggggggv','M':'hrllhhh','N':'hpnlthh','O':'ehhhhhe',
    'P':'uhhuggg','Q':'ehhhlif','R':'uhhukih','S':'fgg e11u','T':'v444444',
    'U':'hhhhhhe','V':'hhhhha4','W':'hhhllla','X':'hha4ahh','Y':'hha4444',
    'Z':'v1248gv','a':'00e1fhf','b':'gguhhhu','c':'00fgggf','d':'11fhhhf',
    'e':'00ehvgf','f':'368u888','g':'00fhhf1u','h':'gguhhhh','i':'40c444e',
    'j':'206222ic','k':'ggi ko ki','l':'c444443','m':'00qllll','n':'00uhhhh',
    'o':'00ehhhe','p':'00uhhugg','q':'00fhhf11','r':'00mo ggg','s':'00fg e1u',
    't':'88u8887','u':'00hhhhf','v':'00hhha4','w':'00hhlla','x':'00ha4ah',
    'y':'00hhhf1u','z':'00v248v',
    '0':'ehjlphe','1':'4c4444e','2':'eh1248v','3':'u11e11u','4':'26aiv22',
    '5':'vggu11u','6':'eg guhhe','7':'v122444','8':'ehhehhe','9':'ehhf11e',
    ' ':'0000000','!':'4444404','"':'aa00000','#':'aavaava','$':'4fk e5u4',
    '%':'ph248hj','&':'ciikpj d',"'":'4400000','(':'2488842',')':'8422248',
    '*':'04le l40','+':'004v400',',':'0000048','-':'000v000','.':'0000004',
    '/':'112448g',':':'0040040',';':'0040048','<':'1248421','=':'00v0v00',
    '>':'g84248g','?':'eh12404','@':'ehnllge','[':'e88888e','\\':'gg84421',
    ']':'e22222e','^':'4ah0000','_':'000000v','\x60':'8400000','{':'3448443',
    '|':'4444444','}':'o44244o','~':'009m000','\x7f':'4ahhhov',
    '×':'00ha4ah','÷':'040v040','°':'4a40000','£':'689u88v','©':'erlplre',
    '±':'004e40e','µ':'00iiimg','ß':'ciikiik','Ø':'f hjlp hu','Æ':'7ck kucn',
    'æ':'00qlu kn','ø':'00fjlpu','¡':'0404444','¿':'04048he','¶':'fllld55',
    '½':'gh6p2a7','¼':'gh6paq2','¥':'ha4e4e4','¢':'04fkkf4','§':'egg e11e',
    '\x18':'4al4444','\x19':'4444la4','\x1a':'042v240','\x1b':'048v840',
    '\x10':'gocucog','\x11':'137f731','\x1e':'004ahv0','\x1f':'0vha400',
    # Tiny faces, suits, notes and directional marks for the terminal byte set.
    '\x00':'0000000','\x01':'ehlhlre','\x02':'evavake','\x03':'0avvve4',
    '\x04':'04eve40','\x05':'4e4vv4e','\x06':'4evvl4e','\x07':'004e400',
    '\x08':'vvhrhvv','\x09':'0ehhhe0','\x0a':'vheeehv','\x0b':'752chhc',
    '\x0c':'ehhe4e4','\x0d':'0019v80','\x0e':'46744ss','\x0f':'f9f9bbr',
    '\x12':'4ae4ea4','\x13':'aaaaa0a','\x14':'fllld55','\x15':'egge11e',
    '\x16':'00vvv00','\x17':'4ae4a4v','\x1c':'ggggv00','\x1d':'00av a00',
    '¤':'h ehheh0','¦':'4440444','«':'005ak a5','»':'00ka5ak',
    '¬':'000v110','\xad':'000e000','®':'erlrlle','·':'0004000',
    'Ð':'uihvhiu','Þ':'gguhhug','ð':'2a5ehhe','þ':'gguhhug',
    '¹':'4c4e000','²':'e24e000','³':'e62e000','¾':'sho52u2',
    'ª':'e5f0v00','º':'ehe0v00','¨':'0a00000','´':'2400000',
    '¸':'0000024','¯':'v000000',
}
INK="e6f7ed ffac4c ef84df 86caff ffdf68 95de55 ffa2b0 758487 beccca 26ddd5 be8dfa 6888ed b98265 50b968 fe756a 0b1216"
# The shared artwork writer accepts normalized RGBA, including the block atlas.
RGBA=np.array([tuple(bytes.fromhex(c))+(255,) for c in INK.split()],dtype=np.float32)/255
# Matte pigments for the parchment in a Print Frame. Match the journal reader.
PIGMENT="847767 b5530b aa378e 2c759f 967008 568312 bb475f 554e50 776963 027579 7b4299 354daa 834721 286737 b52f28 382a2c"
PRINT_RGBA=np.array([tuple(bytes.fromhex(c))+(255,) for c in PIGMENT.split()],dtype=np.float32)/255


def bitmap(code):
    pixels=np.zeros((9,6),dtype=bool)
    if code==127:
        for y in range(9):
            pixels[y,(-y)%3::3]=True
    elif 128<=code<=159:
        for i in range(5):
            if (code>>i)&1:
                x,y=i%2*3,i//2*3
                pixels[y:y+3,x:x+3]=True
    elif code==256:
        pixels[:]=True
    else:
        char=chr(code)
        base=unicodedata.normalize('NFKD',char)[0]
        rows=FONT.get(char,FONT.get(base,'vhlllhv')).replace(' ','')
        assert len(rows) in (7,8),(char,rows)
        for y,bits in enumerate(rows,1):
            for x in range(5):
                pixels[y,x]=bool(int(bits,32)&(16>>x))
        if char!=base and 192<=code<=255:
            mark=unicodedata.name(char,'').split(" WITH ")[-1]
            if mark=='CEDILLA':
                pixels[8,1:3]=True
            else:
                accents={'GRAVE':8,'ACUTE':2,'CIRCUMFLEX':14,'TILDE':13,'DIAERESIS':10,'RING ABOVE':4}
                for x in range(5):
                    pixels[0,x]=bool(accents.get(mark,4)&(16>>x))
    return pixels


def blank_glass(name, block, model, common, compact):
    # Keep the bezel, latches and side lights unchanged when the screen wakes.
    tex=model.texture.copy()
    for p in model.placed:
        if p.box.name=="Glass" and p.face=="front":
            tex[p.y:p.y+p.h,p.x:p.x+p.w,:3]=RGBA[-1,:3]
    path="Blocks/Infinite/Glyph/"+name+"_Live.png"
    save_png(tex,common/path)
    block["State"]={"Definitions":{"Live":{"CustomModelTexture":[{"Texture":path,"Weight":1}]}}}
    if name.endswith("Display"):
        for mask in range(1,16):
            key="Wall"+str(mask)
            tile=Model(display_tile(name.startswith("Gilded"),mask,RGBA[-1]))
            tile.pack()
            stem="Blocks/Infinite/Glyph/Wall/"+name+"_"+key
            compact(common/(stem+".blockymodel"),tile.to_json())
            save_png(tile.texture,common/(stem+".png"))
            block["State"]["Definitions"][key]=dict(CustomModel=stem+".blockymodel",
                CustomModelTexture=[dict(Texture=stem+".png",Weight=1)],
                HitboxType="Glyph_Display_Wall",InteractionHitboxType="Glyph_Display_Wall")


def lettering(res,compact):
    folder="Characters/Infinite/Glyph/"
    out=res/"Common"/folder
    # Fit a whole row even on a half-scale fine grid panel.
    columns=58
    # A visible mesh of zero alpha keeps empty attachment sockets on the base model.
    base=Model([part("GlassLine",(0,0,0),(1,1,1),GLASS,True)] +
               [Node("Cell"+str(i),(i*6,0,0)) for i in range(columns)],fmt="character")
    base.pack()
    mesh=base.to_json()
    for socket in mesh["nodes"][1:]:
        socket["shape"]["stretch"]=dict(x=1,y=1,z=1)
    compact(out/"Line.blockymodel",mesh)
    # A Display strip can straddle the edge of the camera frustum. Center
    # its origin and let its transparent parent cover every attached cell.
    # The last strip on a tile can be shorter than the others.
    for count in range(1,columns+1):
        row=deepcopy(mesh)
        row["nodes"]=row["nodes"][:count+1]
        base_shape=row["nodes"][0]["shape"]
        base_shape["stretch"].update(x=6*count,y=9,z=1)
        for index,socket in enumerate(row["nodes"][1:]):
            socket["position"]["x"]=6*index-3*(count-1)
        compact(out/f"PanelLine{count}.blockymodel",row)
    save_png(np.zeros((32,32,4),dtype=np.float32),out/"Clear.png")
    write_json(res/"Server/Models/Infinite/Glyph_Line.json",{
        "Model":folder+"Line.blockymodel","Texture":folder+"Clear.png","EyeHeight":0,
        "HitBox":{"Min":{"X":-.02,"Y":-.02,"Z":-.02},"Max":{"X":.02,"Y":.02,"Z":.02}}})
    for code in range(257):
        tex=np.zeros((160,32,4),dtype=np.float32)
        mask=bitmap(code)
        for name,colours in (("Ink",RGBA),("Print",PRINT_RGBA)):
            for row,rgba in enumerate(colours):
                tex[row*10:row*10+9,:6][mask]=rgba
            save_png(tex,out/(name+str(code)+".png"))
    # One tile per socket and ink. A separate socket for paper keeps foreground
    # and background from competing for the same depth.
    tile=Model([Node("Cell0").add(part("Letter",(0,0,.45),(6,9,1),GLASS,True))],fmt="character")
    tile.pack()
    template=tile.to_json()
    socket=template["nodes"][0]
    socket["shape"]["settings"]["isPiece"]=True
    socket["shape"]["stretch"]=dict(x=1,y=1,z=1)
    for index in range(columns):
        for ink in range(17):
            data=deepcopy(template)
            root=data["nodes"][0]
            root["name"]="Cell"+str(index)
            box=root["children"][0]
            box["name"]=("Paper" if ink==16 else "Letter")+str(index)
            shape=box["shape"]
            shape["stretch"]["z"]=.04
            if ink==16:
                box["position"]["z"]=0
            for face,layout in shape["textureLayout"].items():
                layout["offset"]=dict(x=0 if face=="front" else 15,y=ink*10 if ink<16 else 0)
            compact(out/("Cell"+str(index)+"_"+str(ink)+".blockymodel"),data)
    for index in range(16):
        single=np.zeros((32,32,4),dtype=np.float32)
        single[:9,:6]=RGBA[index]
        save_png(single,out/("Paper"+str(index)+".png"))
