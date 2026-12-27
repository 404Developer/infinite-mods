"""Rootstock models in Hytale units. Facing +Z, 32 units to the block.

Original visual studies live in the local hytale-infinite/handover/rootstock/art-reference
folder. Compare the equipped silhouette and the inlaid square on each tool with Armor-tiers
and Tools-and-weapons. Keep the progression from riveted yellow plate through layered
green, vented orange, silver-trimmed blue and gold-trimmed red. For plants compare the
field and all growth stages with rootstock_preview.py --field and --check.
"""
from functools import lru_cache
import math
import numpy as np
from infinite_art import pixel as px
from infinite_art.model import Node, Box, Model, quat, qmul, qmatrix
from rootstock_catalog import *
import rootstock_botany

OAK='955635'
BARK='563543'
WOOD='6b4130'
LEAF='237451'
MINT='69b440'
GILT='e5ad56'
IRON_EDGE='acacbe'
DARK='33283b'
BLACK='201d2e'
BONE_EDGE='f8eaca'
CYAN='63e7ed'
FIRE='ff9b22'

@lru_cache(None)
def pigment(col,detail):
    v=np.array(list(bytes.fromhex(col)))
    values=[v*.38,v*.65,v*.84,v,np.minimum(v*1.18+8,255),v*.62+96,v*.2+204]
    ramp=px.Ramp(col,['#'+bytes(x.astype('uint8')).hex() for x in values],3)
    def paint(face,w,h):
        x,y=px.grid(w,h)
        t=3+px.tiles(x,y,231,tw=4,th=2,p=.4).astype(int)
        if detail=='runner':
            rgb=v[None,None,:]*(.94+.09*(x+.5)/w+.05*(y<h*.3))[...,None]
            return np.dstack((rgb/255,np.ones((h,w))))
        if detail=='gem':
            t+=(x*h+y*w<w*h*.78).astype(int)-(y*w>x*h).astype(int)
        if detail=='wood': t-=(y%5==3).astype(int)
        if detail in ('brick','fracture','paver','chisel'):
            span=8 if detail=='paver' else 16
            course=y//8
            joint=((x+course*(span//2))%span)
            t=np.where((joint==0)|(y%8==0),1,np.where((joint==1)|(y%8==1),4,t))
            if detail=='fracture': t=np.where(((x+((y//3)%3)*2+course*3)%21==0)&(y%16<12),0,t)
            if detail=='chisel':
                d=np.abs(x-w//2)+np.abs(y-h//2)
                t=np.where((d==9)|(d==5),5,np.where(d<11,1,t))
        if detail=='rune':
            edge=np.minimum(np.minimum(x,w-x-1),np.minimum(y,h-y-1))
            t=np.where((edge==1)|(edge>=min(w,h)//2-1),6,2)
        if detail=='leaf': t+=np.where((y==h//2),1,np.where((x+y*2)%6<2,-1,0))
        data=px.image(ramp,t)
        if min(w,h)>=3 and detail!='leaf': px.border(data,ramp,0,0,w-1,h-1,5,4,1,2)
        if detail=='rivet' and min(w,h)>5:
            for cx in (1,w-2):
                for cy in (1,h-2): px.rect(data,px.STEEL,4,cx,cy,cx,cy)
        return data
    return paint

def box(label,pos,dims,color,rz=0,detail='',lit=False,ry=0,rx=0):
    return Box(label,pos,size=dims,rot=qmul(quat('y',ry),qmul(quat('z',rz),quat('x',rx))),
               paint=pigment(color,detail),shading='fullbright' if lit else 'standard')

def jewel(col,x,y,z,k=1):
    return [box('Heart',(x,y,z),(6*k,6*k,6*k),col,45,'gem',True,45),
            box('Crown',(x,y+1.1*k,z),(7*k,2.4*k,7*k),col,0,'gem',True,45),
            box('Facet',(x,y+2.65*k,z),(4.6*k,.9*k,4.6*k),col,0,'gem',True,45)]

def sprig(name,stage):
    if stage<2: return rootstock_botany.shoot(stage)
    if name in ('Gold','Diamond','Amethyst'): return rootstock_botany.sprig(CROPS[name],stage)
    from rootstock_species import grow
    return grow(name,CROPS[name],stage)

# A matching mark on each pouch, essence and jar keeps similar colours distinct in a tray.
# The NPC role is independent of the stable seed and jar identifiers in existing saves.
MARKS={
    'Pig':             'oo.....oo ooooooooo .ooooooo. .o.ooo.o. .ooooooo. ..o.o.o.. ..ooooo.. ......... .........',
    'Chicken':         '...o.o... ..ooooo.. ...ooo... .ooooooo. .o.ooo.o. .ooooooo. ...o.o... ....o.... .........',
    'Cow':             'o.......o o.......o .ooooooo. oo.ooo.oo .ooooooo. ..o...o.. ..o.o.o.. ...ooo... .........',
    'Sheep':           '...ooo... .ooooooo. ooooooooo oo.....oo o.o...o.o oo.....oo .oo...oo. ..ooooo.. .........',
    'Trout_Rainbow':   '......... ......... o...ooo.. oo.ooooo. oooooo.oo oo.ooooo. o...ooo.. ......... .........',
    'Frog_Green':      '......... .oo...oo. o..o.o..o ooooooooo ooooooooo o.......o .ooooooo. ......... .........',
    'Crab':            'o.o...o.o ooo...ooo .o.....o. .ooooooo. ..o.o.o.. ooooooooo ..ooooo.. .o.....o. .........',
    'Armadillo':       '......... ...ooo... ..o.o.o.. .o.o.o.o. .o.o.o.o. oo.o.o.oo .oo...ooo .o...o... .........',
    'Zombie':          '...oo.... .ooooooo. .ooooooo. .o.o...o. .ooooooo. .oo....o. .o..oooo. .ooooo... .........',
    'Skeleton_Fighter':'..ooooo.. .ooooooo. .ooooooo. .o..o..o. .o..o..o. ..oo.oo.. ...ooo... ..o.o.o.. .........',
    'Spider':          'o.......o .o.ooo.o. ..ooooo.. oo.ooo.oo ..ooooo.. oo.o.o.oo ..ooooo.. .o.....o. o.......o',
    'Bat':             '......... ...o.o... .o.ooo.o. oo.ooo.oo ooooooooo o.ooooo.o ...ooo... ....o.... .........',
    'Rabbit':          '..o...o.. .oo...oo. .oo...oo. ..o...o.. ..ooooo.. .o.ooo.o. .ooo.ooo. ..ooooo.. .........',
    'Spirit_Thunder':  '.o.....o. o.......o oo..o..oo .ooooooo. ..o.o.o.. ...ooo... ....o.... ...o..... .........',
    'Spirit_Ember':    '..o.o.o.. ..ooooo.. .ooooooo. .oo.o.oo. ..ooooo.. ...ooo... ...o.o... ......... .........',
    'Spirit_Frost':    '....o.... ..o.o.o.. o.ooooo.o .ooooooo. ..o.o.o.. ...ooo... ....o.... ......... .........',
    'Void_Spectre':    'o.......o .o.....o. .ooooooo. ..o.o.o.. ..ooooo.. .o.ooo.o. .o..o..o. o.......o .........',
    'Jellyfish_Blue':  '...ooo... ..ooooo.. .ooooooo. .o.ooo.o. .ooooooo. ..o.o.o.. .o..o..o. ..o.o.o.. .........',
    'Jellyfish_Cyan':  '...ooo... ..ooooo.. .ooooooo. .o.ooo.o. .ooooooo. ..o.o.o.. ...o.o.o. ..o.o.o.. .........',
    'Toad_Rhino_Magma':'....o.... ....o.... .oo.o.oo. .ooooooo. .o.ooo.o. .ooooooo. ......... ..ooooo.. .........',
    'Tortoise':        '......... ...ooo... ..o.oo.o. .ooo.o.o. .ooooooo. ooooooooo ..o...o.. .oo...oo. .........',
    'Goblin_Lobber':   '......... .o.....o. .ooooooo. oo.ooo.oo oo.ooo.oo .ooo.ooo. ...ooo... ....o.... .........',
    'Goblin_Launcher': '......o.. ....oooo. ...oooo.o ..oooooo. ..ooo.o.. .oo...... .o..ooo.. ...oo.oo. ....ooo..',
    'Wraith':          '....o.... ...ooo... ..oo.oo.. .oo...oo. .o.o.o.o. .o.....o. .oo...oo. o..o.o..o .........',
    'Golem_Crystal_Thunder':'.....oo.. ....oo... ...oo.... ..oooooo. ....ooo.. ...ooo... ..ooo.... ..oo..... .o.......',
    'Golem_Crystal_Flame':  '....o.... ....oo... ..o.oo... .oooooo.. .oooo.oo. .ooo..oo. .oo.o.oo. ..ooooo.. .........',
    'Golem_Crystal_Frost':  '....o.... .o..o..o. ..o.o.o.. ...ooo... ooooooooo ...ooo... ..o.o.o.. .o..o..o. ....o....',
    'Shadow_Knight':   'o.......o oo.....oo .oo.o.oo. .ooooooo. ..o.o.o.. ..o.o.o.. ..o...o.. ...o.o... .........',
    'Skeleton_Burnt_Knight':'...ooo... ..ooo.... ....o.... ..ooooo.. .ooooooo. ..o.o.o.. ..o.o.o.. ...ooo... .........',
    'Skeleton_Burnt_Lancer':'......o.. .....ooo. .....ooo. ....oo... ..ooo.... ...ooo... ..o...... .o....... .........',
}

def mark(role,col,y,z,size):
    mask=np.array([[ch=='o' for ch in row] for row in MARKS[role].split()])
    def stamp(face,w,h):
        panel=pigment(col,'gem')(face,w,h)
        if face not in ('front','back'):return panel
        ink=np.array(list(bytes.fromhex(col)))/255
        panel[1:-1,1:-1,:3]=np.where(mask[...,None],.83+.17*ink,.055+.22*ink)
        return panel
    return Box('Stamp',(0,y,z),size=(11,11,1),stretch=(size/11,size/11,.79),paint=stamp)

def component(id,kind,c,grade):
    if id in ('Rootstock_Breeze_Rod','Rootstock_Blaze_Rod'):
        core='ffed8c' if 'Blaze' in id else 'eeffff'
        p=[box('Rod',(0,4,0),(4,23,4),c,-30,'gem',False,14)]
        for n in (-1,0,1):
            p.extend([box('Band',(4*n,4+6.93*n,0),(5,1.6,5),GILT,-30),
                      box('Glyph',(4*n,4+6.93*n,2.6),(1.66,1.66,.7),core,15,'',True)])
        return p
    if id in ('Rootstock_Coal','Rootstock_Gunpowder'):
        return [box('Chunk',(-2,4,-2),(11,11,10),c,21,'gem',False,37),
                box('Fragment',(4,1,3),(7,6,7),c,-11,'gem',False,-12),
                box('Flake',(-4,7,3),(6,3,4),c,33,'gem',False,8)]
    if id in ('Rootstock_Slime_Ball','Rootstock_Ender_Pearl','Rootstock_Ghast_Tear','Rootstock_Ink_Sac','Rootstock_Magma_Cream','Rootstock_Wind_Charge'):
        p=[box('Heart',(0,3,0),(11,11,11),c,0,'gem'),
           box('Facet',(0,3,0),(10,10,10),c,45,'gem',False,45),
           box('Glint',(-2.2,6,5.7),(3.3,1.5,.6),'dafff5',18,'',True)]
        if id.endswith(('Sac','Tear')):
            p.append(box('Tip',(0,9,0),(6,7,6),c,45,'gem',False,45))
        if id.endswith('Ink_Sac'): p.append(box('Tie',(0,10,0),(6,2,6),GILT))
        return p
    if id.endswith(('Turtle_Scute','Phantom_Membrane')):
        return [box('Plate',(0,3,0),(12,12,3),c,45,'gem'),
                *[box('Fold',(x*4,6,1.6),(4,9,1.5),c,-x*31,'leaf') for x in (-1,1)],
                box('Ridge',(0,4,2),(2,13,1.6),BONE_EDGE)]
    if id in ('Rootstock_Lapis_Lazuli','Rootstock_Nether_Quartz'):
        return [box('Prism',(s*5,4-abs(s)*2,0),(5,14,5),c,-s*26,'gem',False,32) for s in (-1,0,1)]
    if kind=='Guide':
        p=[box('Leaves',(0,4,0),(13,17,3),'e4d4ac',0,'wood'),
           box('Binding',(-6.8,4,0),(2.8,18,4.6),BARK),
           box('Ribbon',(3,-4.4,0),(2,4,1),'bc4a34')]
        for side in (-1,1):
            p.append(box('Cover',(0,4,side*1.85),(14,18,.7),c))
            for y in (-2,10):
                p.append(box('Band',(-6.9,y,0),(3,1,4.9),GILT))
            p.append(box('Clasp',(6.9,4,0),(2.5,3,5.1),GILT))
        p.extend([box('Setting',(0,4,2.36),(7,7,.5),GILT,45,'rune'),
                  box('Kernel',(0,4,2.86),(3.2,4.8,.7),'94d553',-25,'gem',True),
                  box('Vein',(1.6,6.6,2.67),(1.8,2.8,.6),'d4fa89',-50,'gem')])
        return p
    if kind=='Nugget':
        return [box('Fold',(0,2,0),(10,5,8),c,-12,'gem',False,19),
                box('Chip',(-2,4,1),(7,4,7),c,20,'gem',False,7),
                box('Spark',(1.4,5,1),(3,1.2,3),BONE_EDGE,14)]
    if kind=='Skull':
        p=[box('Crown',(0,6,0),(14,11,12),c,0,'gem'),
           box('Jaw',(0,-.6,1),(10,4,9),c),box('Nose',(0,2,6.1),(2,2,1.3),DARK)]
        for s in (-1,1):
            p.extend([box('Eye',(s*3.65,5,6),(4,3,1.2),BLACK,s*11),
                      box('Tooth',(s*2,-2,5),(1.55,3,1.8),BONE_EDGE)])
            if 'Burnt_Knight' in id:
                p.extend([box('Iron',(s*6,10,0),(2.8,7,4),IRON_EDGE,-s*17),
                          box('Ember',(s*3.65,5,6.6),(2,1.1,.7),FIRE,s*11,'',True)])
        return p
    if kind=='Record':
        p=[box('Disc',(0,4,0),(16,16,1.8),DARK,45),box('Disc',(0,4,0),(16,16,1.95),BLACK)]
        for s in (-1,1):
            p.extend([box('Groove',(0,4,s*1.06),(12,12,.45),'43394d',45,'rune'),
                      box('Label',(0,4,s*1.34),(8,8,.64),c,45,'gem'),
                      box('Centre',(0,4,s*1.75),(2.45,2.45,.3),BLACK,45)])
        return p
    if kind=='Scroll':
        p=[box('Parchment',(0,4,0),(13,15,2),'eaca8e',0,'wood')]
        for s in (-1,1):
            p.extend([box('Roll',(0,4+s*7,0),(16,4,4),'f6dda8',0,'wood'),
                      box('Stick',(0,4+s*7,0),(19,2.2,2.3),WOOD)])
        p.extend([box('Ribbon',(0,4,0),(13.7,3,2.8),c),box('Seal',(0,4,2),(6,6,1.8),GILT,45),
                  box('Rune',(0,4,3.3),(4,4,1.3),c,45,'rune',True)])
        return p
    role=None
    if kind in ('Seed','Essence','Jar'):
        key=id.removeprefix('Plant_Seeds_Rootstock_').removeprefix('Rootstock_').removesuffix('_Essence').removesuffix('_Soul_Jar')
        source=CROPS.get(key)
        if source and source.role in MARKS: role=source.role
    if kind=='Seed':
        nodes=[box('Pouch',(0,2,0),(13,14,7),'ab814f',0,'wood'),
               box('Cord',(0,9,0),(11,2,7),WOOD),box('Collar',(0,11,0),(14,3,7),'d5b881'),
               box('Label',(0,2,3.9),(10,10,1),c,0,'gem'),
               box('Kernel',(0,1,4.7),(4,5,1),BONE_EDGE,30),
               box('Shoot',(1,4,4.8),(4,2,1),MINT,19)]
        if role:nodes[3:]=[mark(role,c,2,4,11)]
        for s in (-1,1): nodes.append(box('Fold',(s*6,2,0),(2.4,13,7.8),GILT,-s*4))
        return nodes
    if kind=='Essence':
        return [box('Petal',(s*3.3,3,0),(5,10,4),c,-33*s,'gem',True) for s in (-1,1)]+[
            box('Spark',(0,8,0),(6,11,6),c,0,'gem',True,45),
            box('Point',(0,13,0),(4,4,4),c,45,'gem',True),
            mark(role,c,4,4.6,9.3) if role else box('Flame',(0,3,3),(6,6,2),c,45,'rune',True),
            box('Root',(0,-1,0),(6,5,5),c,-37,'gem')]
    if kind=='Jar':
        return [box('Glass',(0,3,0),(10,13,10),c,0,'gem','Full' in id or id.endswith('Soul_Jar') and id!=rs('Soul_Jar')),
                box('Stopper',(0,11,0),(6,4,6),WOOD),
                *[box('Rim',(0,y,0),(11,2,11),GILT,0,'rivet') for y in (-3,9)],
                mark(role,c,3,5.4,8.98) if role else box('Seal',(0,3,5.25),(5,5,1),c,45,'rune',True)]
    if kind in ('Augment','Upgrade') or id.endswith(('Core','Frame')):
        return [box('Rim',(0,4,0),(14,14,5),GILT,45,'rivet'),box('Seat',(0,4,2),(12,12,4),DARK,45),
                box('Rune',(0,4,4),(10,10,2),c,45,'rune',True),
                *[box('Lock',(s*8,4,0),(4,4,4),c,45,'gem') for s in (-1,1)]]
    if id.endswith('_Ingot'):
        return [box('Bar',(0,2,0),(19,6,10),c,0,'gem'),box('Crest',(0,5,0),(17,2,8),c,0,'gem')]
    if id=='Rootstock_Golden_Apple':
        return [box('Apple',(0,3,0),(13,12,12),c,0,'gem'),box('Crown',(-3,9,0),(7,2,9),'ffe382',8),
                box('Stem',(0,11,0),(2,5,2),BARK,-19),box('Leaf',(4,12,0),(6,2,4),'69a338',28,'leaf')]
    if id=='Rootstock_Golden_Carrot':
        return [*[box('Root',(s*1.6,3+s*3,0),(6+s,3.7,6+s),c,-28,'gem') for s in range(-2,3)],
                *[box('Leaves',(6+d*2,13,0),(2.1,7,2.1),'8fad34',-28-d*31,'leaf') for d in (-1,0,1)]]
    if id=='Rootstock_Rabbit_Foot':
        return [box('Fur',(0,4,0),(7,12,5),c,-18),box('Paw',(-2,-1,1),(8,5,7),'efcd9f',-18),
                box('Tie',(2,9,0),(8,2,6),GILT,-18),box('Loop',(3,12,0),(4,4,2),GILT,27)]
    if id=='Rootstock_Rotten_Flesh':
        return [box('Strip',(0,4,0),(8,15,4),c,-32,'leaf'),box('Edge',(-4,2,0),(6,9,4),'90624b',-21),
                box('Flake',(2,8,2),(4,5,2),'aea049',-32)]
    if kind=='Fruit':
        p=[box('Rind',(0,0,0),(19,3,6),'437938'),box('Pith',(0,2,0),(18,1.5,5.6),'ccdc7b'),
           box('Wedge',(0,5,0),(15,5,5.4),c),box('Top',(0,8,0),(10,2,5),c)]
        for s in (-1,1):
            for x in range(-1,2):
                p.append(box('Pip',(x*4,6-abs(x),s*2.7),(1.2,2,.4),'4d2724',-20*x))
        return p
    if id.endswith(('Dust','Fertilizer','_Pigment','_Sugar','_Powder')):
        return [box('Powder',(0,0,0),(16,3,12),c),box('Pile',(0,3,0),(11,4,8),c),box('Peak',(-1,6,0),(6,3,4),c)]
    return jewel(c,0,4,0,1.95)

def grafting_bench():
    # A single carved bench with the inset seal and levitating seed from the farm study.
    stone='777382'
    top='a59da1'
    shade='484353'
    bronze='976126'
    brass='da9638'
    p=[box('Plinth',(0,1.6,0),(32,3.2,32),'645f71'),
       box('Casing',(0,9.45,0),(22.8,12.7,22.8),stone),
       box('Recess',(0,15.85,0),(22,.6,22),shade)]
    for a in range(4):
        n=Node('Face',(0,0,0),quat('y',a*90))
        n.add(box('Apron',(0,4.05,12),(23.6,1.8,3),stone),
              box('Panel',(0,9.64,11.55),(15.3,9.7,1.4),'483738'),
              box('Lintel',(0,14.7,12.13),(16.3,1.06,1.1),brass),
              box('Coping',(0,16.28,10.8),(23.2,1.56,2.63),top),
              box('Inset',(0,16.4,8.27),(18.3,1,2.35),brass),
              box('Capillary',(0,16.5,6.85),(13.6,.6,.87),'fff09c',0,'',True))
        for s in (-1,1):
            n.add(box('Return',(s*7.35,9.59,12.2),(1.09,9.88,1.07),bronze),
                  box('Buttress',(s*9.94,9.66,11.67),(3.94,10.25,1.55),stone))
        if a%2==0:
            n.add(box('Bezel',(0,9.6,12.65),(6.33,6.33,1.43),brass,45),
                  box('Hollow',(0,9.6,13.42),(4.36,4.36,.41),'563c32',45),
                  box('Pip',(0,9.6,13.81),(2.68,2.68,1.08),'ffcd62',45,'gem',True))
        else:
            n.add(box('Stalk',(0,9.55,12.52),(1.32,8,1.2),brass),
                  box('Leaf',(-1.51,9.31,12.72),(3.5,1.87,1.4),brass,-34),
                  box('Leaf',(1.6,10.49,12.72),(3.66,1.92,1.4),brass,34))
        n.add(box('Block',(12.6,4,12.6),(6.8,2.32,6.8),'676274'),
              box('Post',(12.6,7.29,12.6),(5.42,4.85,5.42),'89808a'),
              box('Cap',(12.6,9.63,12.6),(5.62,.63,5.62),top))
        p.append(n)
    p.extend([box('Earth',(0,16.28,0),(12.75,.56,12.75),'624035'),
              box('Well',(0,16.6,0),(7.57,.62,7.57),'f7a81c',0,'',True,45),
              box('Glow',(0,16.97,0),(6.28,.32,6.28),'fff6a3',0,'',True,45)])
    seed=Node('Heart',(0,25.5,0),quat('z',-24))
    for i,(y,w,h,col) in enumerate(((-3.4,2.6,1.63,'315d22'),(-1.6,4.36,2.1,'4e8d23'),
                                      (.2,4.63,1.72,'7fc822'),(1.83,3.15,1.71,'ace32e'),
                                      (3.48,1.53,1.72,'f4f97b'))):
        seed.add(box('Germ',(-.12*i,y,0),(w,h,w*.78),col,0,'gem',True,35))
    for s in (-1,1):
        seed.add(box('Husk',(s*1.2-.2,-.86,1.7),(1.63,4.93,1.64),'4f8e14' if s>0 else '639b22',-s*19,'gem',True,38),
                 box('Mote',(s*5.37,s*2,-1.6),(.6,.6,.6),'e8fc68',0,'',True))
    p.append(seed)
    return p

def station(name,c):
    if name=='Grafting_Bench': return grafting_bench()
    # Uninterrupted base, carved shoulders, separate front aperture and recessed working space.
    p=[box('Stone footing',(0,2,0),(31,4,30),'7e7480',0,'rivet'),
       box('Gold reveal',(0,4,0),(30,1.6,29),GILT),box('Cabinet',(0,11,-2),(26,13,21),WOOD,0,'wood')]
    for x in (-12.8,12.8):
        for z in (-11,11):
            p.extend([box('Leg',(x,11,z),(5,14,5),OAK,0,'wood'),
                      box('Foot',(x,6,z),(5.5,3,5.5),DARK,0,'rivet')])
    p.extend([box('Plank',(0,18,0),(32,4,30),OAK,0,'wood'),box('Lip',(0,16,0),(30,1,28),GILT),
              box('Front',(0,10.6,9.5),(20,10,2),'574045',0,'rivet'),
              box('Inset',(0,10.6,10.8),(7.6,7.6,1),GILT,45),
              box('Sigil',(0,10.6,11.7),(6,6,1),c,45,'rune',True)])
    if name in ('Harvester','Seed_Reprocessor'):
        p.append(box('Hopper',(0,23,-3),(24,6,16),DARK,0,'rivet'))
        for i in range(-3,4):
            p.append(box('Blade',(i*3.95,24,7),(2.4,11,10),IRON_EDGE,0,'rivet',False,0,26))
        p.append(box('Spindle',(0,24.5,7),(31,4,4),GILT))
    elif name in ('Furnace','Ore_Infuser'):
        for s in (-1,1): p.append(box('Chimney',(10*s,25,-6),(7,10,9),DARK,0,'rivet'))
        p.extend([box('Grate',(0,23,1),(27,6,17),BLACK),box('Heat',(0,23,10),(21,4,2),FIRE,0,'',True)])
        for x in range(-10,11,4): p.append(box('Bar',(x,23,11),(1,6,2),DARK))
    elif name=='Tinkering_Table':
        p.extend([box('Anvil',(0,23,0),(11,6,9),DARK),box('Face',(0,27,0),(24,4,12),IRON_EDGE,0,'rivet'),
                  box('Vice',(-12,22,10),(5,6,7),GILT)])
    else:
        for i in range(4):
            p.append(box('Stanchion',(10*(-1)**i,25,9*(-1)**(i//2)),(3,10,3),GILT))
        p.extend([box('Focus',(0,21,0),(15,2,15),DARK,45),*jewel(c,0,26,0,1.3)])
        if name=='Soulium_Spawner': p.append(box('Cage',(0,30,0),(24,2.5,22),GILT))
    return p

def block(name,kind,c):
    if kind=='Station': return station(name,('a7f044','ebc25a','eea342','79d7ec','98db46','ab6be7','ec6d2a','ff8822','5078db')[MACHINES.index(name)])
    if name=='Record_Player':
        cabinet=[box('Plinth',(0,3,0),(31,4,31),WOOD,0,'wood'),
                 box('Case',(0,13,0),(28,17,27.6),c,0,'wood'),
                 box('Soundbox',(0,13,14),(24,13,1),DARK),
                 box('Rim',(0,21,0),(31,2,31),GILT,0,'rivet'),
                 box('Deck',(0,23,0),(31,2,31),BARK,0,'wood'),
                 box('Medallion',(0,13,15),(8,8,1),GILT,45),
                 box('Jade',(0,13,15.55),(5,5,.8),'39c99f',45,'gem',True)]
        for side in (-1,1):
            for z in (-12,12):
                cabinet.extend([box('Foot',(side*12,1,z),(5,2,5),BARK),
                                box('Pillar',(side*13.5,13,z),(3,16,5),WOOD,0,'wood')])
            for y in range(8,20,2):
                cabinet.append(box('Louvre',(side*7, y, 14.5),(10,1.1,1.1),'c78544'))
            cabinet.append(box('Leaf',(side*14.1,13,0),(.95,7,7),GILT,rx=45))
        # A single grooved platter. Rotating coplanar slabs used to strobe.
        for i in range(-4,5):
            width=(19,18.5,17,14.5,10)[abs(i)]
            cabinet.append(box('Disc',(-1,25,i*2),(width,1.4,2),'22223b'))
        cabinet.extend([box('Label',(-1,25.85,0),(6,.6,6),'269781',ry=45),
                        box('Pin',(-1,26.6,0),(1,1.6,1),GILT),
                        box('Highlight',(5,25.86,0),(5,.32,1),'696087'),
                        box('ArmRest',(11,26,-9),(4,4,4),GILT,0,'rivet'),
                        box('Tonearm',(9,28,-2),(1.5,1.5,15),GILT,ry=-16),
                        box('Needle',(7,27,5),(3,2.2,4),IRON_EDGE,ry=-16)])
        return cabinet
    if kind=='Soil': return rootstock_botany.soil(c)
    if name in ('Netherrack','Deepslate','End_Stone','Netherite_Block'):
        return [box('Stone',(0,16,0),(32,32,32),c,0,{'Netherite_Block':'chisel','Deepslate':'runner',
                    'End_Stone':'paver','Netherrack':'fracture'}[name])]
    if kind=='Frost':
        p=[box('Ice',(0,.875,0),(32,1.75,32),c,0,'gem')]
        for i in range(6):
            angle=i*60+12
            pivot=box('Branch'+str(i),(0,1.8,0),(2,.22,24),'bce9f5',ry=angle)
            if i<3: p.append(pivot)
            for j in (-1,1):
                a=math.radians(angle)
                p.append(box('Bud'+str(i)+str(j+1),(8*math.sin(a)+j*1.45*math.cos(a),1.84,8*math.cos(a)-j*1.45*math.sin(a)),
                             (1.4,.22,5.5),'d2f6ff',ry=angle+j*42))
        return p
    if kind=='Accelerator':
        p=[box('Column',(0,16,0),(23,24,23),c,0,'gem',True)]
        for y in (3,29): p.append(box('Cap',(0,y,0),(32,6,32),'817786',0,'rivet'))
        for x in (-13,13):
            for z in (-13,13): p.append(box('Post',(x,16,z),(5,22,5),GILT))
        p.append(box('Heart',(0,16,0),(30,8,30),DARK,0,'rivet'))
        return p
    masonry=('chisel' if 'Chiseled' in name else 'fracture' if 'Cracked' in name else 'brick' if 'Bricks' in name
             else 'paver' if 'Cobble' in name else 'runner' if 'Smooth' in name else '')
    if kind=='Stairs': return [box('Step',(0,8,0),(32,16,32),c,0,masonry),box('Rise',(0,24,-8),(32,16,16),c,0,masonry)]
    if kind=='Slab': return [box('Slab',(0,8,0),(32,16,32),c,0,masonry)]
    if kind=='Wall': return [box('Wall',(0,16,0),(32,32,12),c,0,masonry)]
    if masonry: return [box('Block',(0,16,0),(32,32,32),c,0,masonry)]
    if name in ('Asurine','Crimsite','Ochrum','Veridium'):
        return [box('Strata',(0,16,0),(32,32,32),c,0,'runner')]
    if name=='Glowstone_Block':
        return [box('Core',(0,16,0),(32,32,32),c,0,'gem',True)]
    if name=='Nether_Quartz_Block':
        return [box('Quartz',(0,16,0),(32,32,32),c,0,'chisel')]
    if name.endswith('_Concrete'):
        return [box('Concrete',(0,16,0),(32,32,32),c)]
    if name.endswith('_Ore'):
        rock={'Soulium':'694455','Deepslate':'393744','Netherrack':'884042','Slate':'3f4157','Volcanic':'50363d'}.get(name.split('_')[0],'626072')
        p=[box('Matrix',(0,16,0),(31.9,31.9,31.9),rock)]
        for face in [quat('y',i*90) for i in range(4)]+[quat('x',s*90) for s in (-1,1)]:
            p.append(Node('Vein',(0,16,0),face,[box('Deposit',(x,y,15.5),(w,4,1),c,42,'gem')
                      for x,y,w in [(-9,5,6),(2,8,9),(-3,-3,8),(8,-7,6),(-8,-10,4)]]))
        return p
    if 'Glass' in name:
        p=[]
        for i in range(3):
            for s in (-14.5,14.5):
                for t in (-14.5,14.5):
                    xyz=[s,t]; xyz.insert(i,0); xyz[1]+=16
                    dims=[3,3]; dims.insert(i,32 if i==0 else 29)
                    p.append(box('Frame',tuple(xyz),tuple(dims),c))
        return p
    return [box('Block',(0,16,0),(32,32,32),c,0,'rivet' if kind=='Storage' else 'wood')]

def palette(g):
    return (COLORS[g-1] if g else 'b48b46',
            GILT if g>=5 else '83604c' if g==1 else IRON_EDGE,
            ['ffd627','fbc32d','b3ed19','ff7808','169dff','fe2335','e352ff'][g])

def inlay(x,y,z,span,depth,color):
    # Use a dedicated UV island so the inner square survives at inventory size.
    def paint(_,w,h):
        u,v=rootstock_botany.axes(w,h)
        r=2*np.maximum(abs(u-.5),abs(v-.5))
        base=rootstock_botany.rgb(color)
        a=.35+.33*(1-r)+.28*np.exp(-8*abs(r-.74))
        line=((r<.84)&(r>.66))|((r<.43)&(r>.26))
        return rootstock_botany.surface(np.where(line[...,None],base*.78+92,base*a[...,None]),r<=1)
    return Box('Heart',(x,y,z),size=(24,24,1),stretch=(span/24,span/24,depth),
               paint=paint,shading='fullbright')

def profile(name,origin,outline,depth,color,edge,rim=1,beams=(),hot=None):
    """Solid, edged silhouette. Cut the two opposing faces to a shared polygon and close each facet."""
    rgb=rootstock_botany.rgb
    x0,y0=np.min(outline,axis=0)
    width,height=np.ptp(outline,axis=0)
    sides=list(zip(outline,outline[1:]+outline[:1]))
    def surface(back):
        def draw(_,w,h):
            u,v=rootstock_botany.axes(w,h)
            x=x0+width*(1-u if back else u)
            y=y0+height*v
            inside=np.zeros((h,w),bool)
            distance=np.full_like(x,100)
            shine=np.zeros_like(x)
            def gap(a,b):
                dx,dy=b[0]-a[0],b[1]-a[1]
                f=np.clip(((x-a[0])*dx+(y-a[1])*dy)/(dx*dx+dy*dy),0,1)
                return np.hypot(x-a[0]-f*dx,y-a[1]-f*dy)
            for a,b in sides:
                if a[1]!=b[1]:
                    inside^=((a[1]>y)!=(b[1]>y))&(x<a[0]+(y-a[1])*(b[0]-a[0])/(b[1]-a[1]))
                d=gap(a,b)
                shine=np.where(d<distance, .86+.36*((a[1]+b[1])*.5>=y)+.09*((a[0]+b[0])*.5<x),shine)
                distance=np.minimum(d,distance)
            bevel=distance<rim
            body=(.64+.25*v+.14*(x<0)+.18*(distance>=rim+.5)+.08*(np.floor(x/2+y/5)%4==0))
            out=np.where(bevel[...,None],rgb(edge)*(shine+.22*(distance<.28))[...,None],rgb(color)*body[...,None])
            if beams:
                d=np.minimum.reduce([gap(a,b) for a,b in beams])
                out=rootstock_botany.mix(out,rgb(hot),np.minimum(1,1.5*np.exp(-1.9*d)))
                out=np.where((d<.36)[...,None],rgb(hot)+52,out)
            return rootstock_botany.surface(out,inside)
        return draw
    w,h=math.ceil(width*3),math.ceil(height*3)
    root=Node(name,origin)
    root.add(Box('Face',(x0+width/2,y0+height/2,0),size=(w,h,1),stretch=(width/w,height/h,depth),
                 faces=('front','back'),paint={'front':surface(False),'back':surface(True)}))
    for a,b in sides:
        dx,dy=b[0]-a[0],b[1]-a[1]
        root.add(box('Facet',((a[0]+b[0])/2,(a[1]+b[1])/2,0),
                     (math.hypot(dx,dy)+.08,.34,depth-.08),edge,math.degrees(math.atan2(dy,dx))))
    return root

def tool(kind,grade,c):
    metal,edge,hot=palette(grade)
    if not grade: metal=c
    p=[]
    def b(*args,**kw): p.append(box(*args,**kw))
    if kind=='Staff':
        b('Shaft',(0,8,0),(3.3,58,3.3),WOOD,0,'wood')
        for i in range(6): b('Binding',(0,-5+i*2.4,0),(3.9,1.75,3.9),BARK,7)
        for h in (-21,-16,12,27,33): b('Ferrule',(0,h,0),(4.6,2.4,4.6),edge)
        for s in (-1,1):
            b('Branch',(s*4.2,37,0),(3.2,13,4.4),metal,-s*37,'rivet')
            b('Tine',(s*8,45,0),(2.8,11,3.7),edge,s*12,'gem')
            if grade>=3: b('Spur',(s*10,43,0),(2.35,8,3.1),metal,-s*28,'gem')
        b('Gem',(0,44,0),(8,8,7),hot,45,'gem',True,12)
        b('Inlay',(0,32,2.28),(5,5,2),hot,0,'rune',True)
        return p
    if kind=='Watering_Can':
        b('Reservoir',(0,0,0),(15,16,18),metal,0,'rivet')
        b('Handle',(0,0,-13),(4,16,4),WOOD)
        for s in (-1,1): b('Rim',(0,s*7,-2),(16,2,25),edge)
        b('Spout',(0,1,14),(5,5,16),metal,0,'',False,0,-33)
        b('Rose',(0,5,21),(8,8,3),edge,0,'rivet',False,0,-33)
        for s in (-1,1): b('Seal',(s*7.6,0,0),(1,7,7),hot,0,'rune',True)
        return p
    if kind=='Spear':
        b('Lower',(0,-20,0),(3.6,45,3.6),WOOD,0,'wood')
        b('Butt',(0,-43,0),(4.6,6,4.6),edge)
    y=6 if kind in ('Sword','Dagger','Bow') else 30 if kind in ('Spear','Fishing_Rod') else 19
    b('Grip',(0,(y-9)/2,0),(3.6,y+9,3.6),WOOD,0,'wood')
    for z in range(-7,y-2,4): b('Wrap',(0,z,0),(3.9,2.75,3.9),BARK if z<3 else DARK,6)
    b('Pommel',(0,-10,0),(5,5,5),edge)
    b('Stone',(0,-10,2.6),(3,3,1),metal)
    b('Collar',(0,y-5,0),(5,2,5),edge)
    if kind in ('Sword','Pickaxe','Axe') and grade:
        rim=IRON_EDGE if grade<=3 else edge
        base=('','ebb52b','79a31b','864027','2543ad','981a33','512565')[grade]
        if kind=='Sword':
            half={
                1:[(4,0),(4,29),(0,34)],
                2:[(4,0),(4,7),(6,12),(4,13),(5.6,19),(3.7,20),(4.7,26),(0,34)],
                3:[(4,0),(5,7),(5,18),(4.2,19),(4.2,28),(0,34)],
                4:[(4,0),(5,6),(4,10),(3.1,14),(3.1,26),(4.2,28),(0,35)],
                5:[(4,0),(6.8,7),(4,6),(5.5,14),(3.5,12),(3.5,26),(5.3,27),(0,35)],
                6:[(4,0),(7,9),(4.5,7),(4,17),(5.5,23),(3,22),(5,28),(0,36)]
            }[grade]
            channel=[((0,3),(0,30))]
            if grade==1: channel=[]
            if grade==2: channel=[((0,3),(-.7,12)),((-.7,12),(.7,19)),((.7,19),(0,29))]
            if grade>=4: channel.extend([((0,8),(s*3,5)) for s in (-1,1)])
            p.append(profile('Sword',(0,y,0),half+[(-x,h) for x,h in half[-2::-1]],2.6,base,rim,1,channel,hot))
            if grade==1:
                for h in (8,16,24): b('Rivet',(0,y+h,0),(1.25,1.25,3.2),edge)
            if grade==3:
                for s in (-1,1):
                    for h in (9,23):
                        b('Strut',(s*3.25,y+h,0),(2.9,10,3.8),DARK,0,'rivet')
                        b('Furnace',(s*1.1,y+h,0),(.87,8,3.3),hot,0,'',True)
            quillon=[(1,-2),(8,-1.9),(9,1.9),(1,2)] if grade in (1,3) else [(0,-2),(7,-2),(11,2),(7,1),(4,2),(0,2)]
            for s in (-1,1):
                p.append(profile('Guard',(0,y,0),[(s*x,h) for x,h in quillon],4.3,
                                 edge if grade==1 else base,rim,.7))
                if grade in (1,3): b('Pin',(s*6.5,y,0),(1.4,1.4,5),rim)
        elif kind=='Pickaxe':
            for s in (-1,1):
                ridge=[(1,3),(8,3.1),(14,1.5),(19,-2),(22,-7.5)]
                under=[(17,-4.3),(11,-2.8),(1,-2.7)]
                if grade==2: ridge=[(1,3),(7,4.2),(12,3),(10,1.7),(16,1),(20,-2),(22,-8)]
                if grade>=4:
                    ridge=[(1,3),(8,4.1),(13,2.5),(16,3),(20,-1),(22.5,-8)]
                    under=[(18,-5),(14,-3.3),(11,-3.8),(7,-2.2),(1,-3)]
                if grade>=5: ridge=[(1,3),(6,5.6),(6,3.2),(13,3.7),(18,.5),(21,-3),(23,-9)]
                beam=[] if grade in (1,3) else [((s*3,.55),(s*12,.25)),((s*12,.25),(s*18,-2.1))]
                p.append(profile('Pick',(0,y,0),[(x*s,z) for x,z in ridge+under],3.6,base,rim,
                                 1 if grade>1 else .52,beam,hot))
                if grade==3:
                    for i in range(4):
                        b('Vent',(s*(6+2.1*i),y-.06*i*i,0),(1.15,3.4,3.9),hot,-s*9,'',True)
                if grade in (1,3):
                    b('Brace',(s*5,y,0),(2.6,7,4.5),edge,-s*6)
                    for h in (-2,2): b('Stud',(s*5,y+h,0),(1,1,5),rim)
        else:
            form=[(1,5),(8,6),(11,10),(16,7),(18,1),(17,-7),(12,-13),(11,-7),(7,-5),(1,-4)]
            if grade==3: form=[(1,5),(6,8),(15,8),(18,5),(18,-7),(13,-11),(12,-7),(5,-6),(1,-4)]
            if grade>=4: form=[(1,4),(8,5),(12,11),(16,7),(19,0),(17,-7),(10,-14),(10,-8),(7,-5),(1,-4)]
            if grade>=5: form=[(1,5),(4,6),(6,5),(10,7),(12,12),(17,7),(19,1),(18,-7),(9,-15),(10,-8),(7,-5),(1,-4)]
            tracks=[] if grade in (1,3) else [((1,0),(12,0)),((12,0),(14,5)),((12,0),(14,-5))]
            p.append(profile('Cheek',(0,y,0),form,4,base,rim,1.55,tracks,hot))
            if grade==3:
                for i in range(3): b('Vent',(7+2.7*i,y+.2,0),(1.4,8,4.55),hot,0,'',True)
            if grade in (1,3):
                for h in (4,-4): b('Rivet',(11,y+h,0),(1.35,1.35,4.75),edge)
            if grade>=2:
                p.append(profile('Beak',(0,y,0),[(-2,4),(-7,3),(-10,-2),(-6,-.8),(-2,-3)],3.5,base,rim,.74))
            else: b('Poll',(-5,y,0),(6,6,4),metal)
        if kind!='Sword': b('Wedge',(0,y+4,0),(4,3,4),edge)
    elif kind in ('Sword','Dagger','Spear','Shovel','Shears'):
        length={'Spear':18,'Sword':31,'Dagger':15,'Shovel':13,'Shears':10}[kind]
        width={'Spear':6,'Dagger':5,'Shovel':14,'Shears':6}.get(kind,8)
        b('Guard',(0,y,0),(18 if kind=='Sword' else 10,3,4.25),edge,0,'rivet')
        if kind=='Shears':
            for s in (-1,1):
                b('Shear',(s*4,y+8,0),(4,16,2),edge,-s*19)
        else:
            b('Blade',(0,y+length/2+1,0),(width,length,2.2),edge if grade>1 else IRON_EDGE)
            b('Fuller',(0,y+length/2+1,0),(width-2,length,2.7),metal,0,'rivet' if grade==1 else 'gem')
            b('Point',(0,y+length,0),(width*.71,width*.71,2.15),edge,45)
            if grade>1:
                b('Channel',(0,y+length/2+1,0),(1.3,length-1,3),hot,0,'',True)
                for s in (-1,1):
                    b('Quillon',(s*7,y+1,0),(7,2.8,4.4),metal,-s*24)
                    if grade==2 or grade>=5:
                        for i in (1,2):
                            b('Barb',(s*width*.44,y+5*i,0),(3.3,6,2),edge,-s*34)
                    if grade==3: b('Housing',(s*4,y+12,0),(2,15,4),DARK,0,'rivet')
    elif kind=='Bow':
        # Hytale's draw poses address the limbs and string segments by name in this basis.
        axle=Node('Riser',(0,0,0),(.5,.5,-.5,-.5))
        axle.add(box('Yew',(0,0,0),(42,4.6,5),metal,0,'wood'))
        for s,side in ((1,'Top'),(-1,'Bot')):
            b('GripRing',(0,s*9,0),(6,3,6),edge)
            b('Inlay',(0,s*16,0),(5.6,6,5.2),metal,0,'rune')
            limb=Node('Bow-'+side,(s*20,0,0),quat('z',s*22))
            outer=Node('Bow-'+side+'2',(s*13,0,0),quat('z',s*23))
            string=Node('Rope-'+side,(s*12,0,0),quat('z',-s*45))
            string.add(box('String',(-s*20.3,0,0),(40.6,.85,.85),hot))
            outer.add(box('Tip',(s*6,0,0),(13,3.6,4.6),edge),box('Nock',(s*12,0,0),(4,5.4,5.6),metal),string)
            limb.add(box('Arc',(s*6,0,0),(14,5,6),metal,0,'rivet'),outer)
            axle.add(limb)
        bolt=box('ARROW-PLACEHOLDER',(-3,-19,4),(54,1.7,1.7),BONE_EDGE,-90)
        axle.add(bolt)
        return p+[axle]
    elif kind=='Crossbow':
        p=[]
        b('Grip',(0,1.5,-1),(5,17,6),WOOD,0,'wood',False,0,14)
        b('Stock',(0,8,3),(8,7,44),WOOD,0,'wood')
        b('Rail',(0,11.5,6),(5,2,41),metal)
        b('Clasp',(0,9,19),(11,9,8),edge,0,'rivet')
        for s in (-1,1):
            b('Limb',(14*s,9,16),(24,4,5),metal,0,'rivet',False,s*15)
            b('Tip',(s*28,9,10),(9,3.5,4),edge,0,'',False,s*43)
            b('String',(s*15,12,7),(31,.8,.8),BONE_EDGE)
        b('ARROW-PLACEHOLDER',(0,14,48),(2,2,53),BONE_EDGE)
        return p
    elif kind=='Fishing_Rod':
        b('Rod',(0,38,1.1),(2.4,18,2.4),metal,0,'',False,0,7)
        b('Tip',(0,55.4,5.2),(1.55,19.5,1.55),edge,0,'',False,0,18)
        for h,d in ((30,1.65),(45,3.65),(55,6.65),(64,9.65)):
            b('Guide',(0,h,d),(2.8,1.25,2.8),GILT)
        b('Spool',(0,6,4),(7,7,5),GILT,0,'rivet')
        b('Reel',(0,6,4),(8,5,4),metal)
        b('Crank',(4,8,4),(1.5,5,1.25),edge)
        b('Knob',(5,10,4),(3,1.5,1.5),WOOD)
        b('Thread',(0,20,4.5),(.45,23,.45),BONE_EDGE,0,'',False,0,-4)
        b('Thread',(0,47,6.65),(.45,34,.45),BONE_EDGE,0,'',False,0,10)
    else:
        for s in (-1,1):
            if (kind=='Axe' and s==1) or (kind in ('Hoe','Scythe','Sickle') and s==-1):
                if kind=='Axe':
                    b('Cheek',(9,y,0),(12,11,4),metal,0,'rivet')
                    b('Edge',(15,y,0),(3,13,4.2),edge)
                    for i in (-1,1):
                        b('Beard',(13,y+i*6,0),(6,5,4),metal,i*34)
                        b('Toe',(14,y+i*7,0),(6,2,4.3),edge,-i*31)
                    if grade>1: b('Arc',(11,y,0),(1.4,9,4.4),hot,18,'',True)
                else:
                    length=17 if kind=='Scythe' else 11
                    b('Blade',(-length*.72,y-1,0),(length+3,5,3),metal,12)
                    b('Cut',(-length*.72,y-3,0),(length+3,1.75,3.25),edge,12)
                    b('Hook',(-length-3,y-7,0),(4,11,3.64 if kind=='Scythe' else 3),edge,26)
            elif kind=='Pickaxe':
                b('Shoulder',(s*8,y-.8,0),(11,5,4),metal,-s*9,'rivet')
                b('Wing',(s*15,y-4,0),(8,4,3.7),metal,-s*35)
                b('Tip',(s*19,y-8,0),(6,2.6,3.2),edge,-s*55)
                if grade>1:
                    b('Edge',(s*10,y+1.7,0),(13,1.3,4.1),edge,-s*13)
                    b('Fillet',(s*10,y-1,0),(10,1,4.3),hot,-s*14,'',True)
            else:
                b('Counterweight',(s*5,y,0),(6,5,4),edge)
            if grade>=4: b('Crest',(s*5,y+3,0),(6,2,3),edge,s*42)
            if grade==3:
                for i in range(3): b('Vent',(s*(5+i*2),y-1,0),(1.1,3,4.6),hot,-s*12,'',True)
    b('GuardStone',(0,y,0),(8,8,6),edge,0,'rivet')
    p.append(inlay(0,y,0,6.4,6.3,hot))
    return p

def helm(grade,col,edge,glow):
    trim=IRON_EDGE if grade in (1,3) else edge
    base=('','b8841c','4e721d','ae5221','222978','59132c','251b38')[grade]
    p=[]
    def b(*args,**kw): p.append(box(*args,**kw))
    def crest(name,path,z,d,color,rim=1):
        p.append(profile(name,(0,0,z),path,d,color,trim,rim))
    # The player head is 30 x 28 x 28. Cover the jaw under the visor
    # and carry the lining underneath the face, including its cosmetics.
    b('Hood',(0,-1.8,0),(32,29,31.6),BLACK)
    b('Chin',(0,-13.45,15.35),(29.4,5.7,3.75),'13101f')
    b('ChinRim',(0,-15.65,15.8),(30.5,1.65,3.6),base)
    b('Neck',(0,-7,-6),(33,13,23),base)
    b('Crown',(0,8,0),(34,10,34),col,0,'rivet' if grade==1 else '')
    b('Cap',(0,14,0),(30,4,30),base if grade>=4 else col)
    b('Visor',(0,-3,15.6),(28,19,3.8),'13101f')
    if grade<=3: b('Ridge',(0,11,0),(4,11,36),trim if grade!=3 else DARK)
    for s in (-1,1):
        b('Eye',(s*7,1,17.8),(5.6,2.15,.9),glow,s*(7 if grade==1 else 15),'',True)
        b('Temple',(s*15.6,-.8,1),(4.1,23,28),base,0,'rivet' if grade<=3 else '')
        b('Nape',(s*16,-7,-3),(4,8,21),col,s*10)
        if grade==1:
            b('Skirt',(s*17.3,2,0),(3.4,11,36),col,s*29)
            b('TurnedEdge',(s*19.5,-2.4,0),(2.2,1.2,36.6),trim,s*24)
            b('Cheek',(s*13.5,-6,16),(5,12,5.7),col)
            b('Pin',(s*13,10,17.5),(1.7,1.7,1),trim)
        elif grade==3:
            b('Band',(s*16.6,6,0),(3,5,36),DARK)
            b('Cheek',(s*14,-6,15.5),(5,13,6),WOOD)
            for i in range(3): b('Stud',(s*18.5,6,13-i*12),(1.5,2,2),trim)
        else:
            cheek=[(11,4),(17,9),(17,-8),(12,-9),(12,-14),(7,-14),(7,-6),(11,-4)]
            crest('Cheek',[(s*x,h) for x,h in cheek],17.1,4.6,base)
            if grade in (2,4):
                for i in range(3 if grade==2 else 2):
                    z=-4+i*6
                    path=[(12,7),(17,16),(23,20),(28,21),(24,17),(22,10),(15,5)]
                    if grade==4: path=[(14,4),(18,14),(26,23),(25,13),(22,6),(18,4)]
                    crest('Wing',[(s*(x-1.8*i),h-(6 if grade==2 else 7)*i) for x,h in path],
                          z,6.2,col if not i else base,.9 if grade==2 else 1.5)
            if grade>=5:
                path=[(13,6),(17,13),(21,18),(20,26),(23,33),(26,20),(23,9),(18,4)]
                crest('Horn',[(s*x,h) for x,h in path],2,8,col,1.32)
                if grade==6:
                    crest('Spur',[(s*x,h) for x,h in [(15,4),(23,8),(27,16),(27,6),(22,-1),(17,-4)]],9,4,col)
    if grade in (1,3):
        b('Brim',(0,5.5,17.8),(35,3 if grade==1 else 4,4),trim if grade==1 else DARK)
        for x in (-13,0,13): b('Bolt',(x,6,20),(1.8,1.8,1),trim)
    else:
        brim=[(0,1),(17,8),(17,13),(0,6),(-17,13),(-17,8)]
        crest('Brow',brim,19,3,trim if grade in (2,4) else col,1.24)
        if grade==2: crest('Spine',[(-2,5),(-2,15),(0,19),(2,15),(2,5)],18.5,3,base,.8)
    if grade==3:
        b('Mask',(0,-8,18.6),(30,12,4),'693728',0,'rivet')
        for i in range(-3,4):
            b('Vent',(4*i,-8,20.5),(2.2,8,1),BLACK)
            b('Ember',(4*i,-10.8,21.1),(1.25,1.5,.5),glow,0,'',True)
        for h in (-13,-3): b('Guard',(0,h,20.8),(30,1.8,2),col)
    if grade>=4:
        height=21 if grade==4 else 35
        crest('Spire',[(0,2),(4,12),(2.5,height-2),(0,height),(-2.5,height-2),(-4,12)],
              18,5,col,1.45)
        b('Flare',(0,(height+8)/2,20.7),(1.5,height-11,.8),glow,0,'',True)
        for s in (-1,1):
            b('Bastion',(s*10,14,12),(4,13,6),col,s*14)
    return [Node('Head',(0,16,-1),children=p)]

def armor(kind,grade):
    col,edge,glow=palette(grade)
    side=((-1,'R'),(1,'L'))
    trim=IRON_EDGE if grade in (1,3) else edge
    base=('','ae7a23','4e6d24','99441e','1d2a72','5b1429','291933')[grade]
    leather='4b2c24'
    def vents(x,y,z):
        return [box('Slot',(x+i*3,y,z),(1.36,5.7,1.1),glow,0,'',True) for i in (-1,0,1)]
    if kind=='Helm': return helm(grade,col,edge,glow)
    if kind=='Cuirass':
        p=[box('Mail',(0,0,0),(29.4,24,21),BLACK),
           box('Neck',(0,12,0),(19,7,17),BLACK),
           box('Plate',(0,-1,0),(25,22,21.4),base),
           box('Ribs',(0,3,0),(29.6,15,21.8),col),
           box('Boss',(0,1,11.1),(9,9,2),base),
           inlay(0,1,12.36,7.85,1.1,glow)]
        for s,_ in side:
            p.extend([box('Yoke',(s*7.7,8,11),(16.8,3.25,2.1),leather if grade==1 else edge,s*26),
                      box('Piping',(s*8.1,1,10.7),(1,11,1.15),glow,-s*34,'',True),
                      box('Channel',(s*5.1,-7,10.6),(1.25,10,1.15),glow,s*4,'',True)])
            if grade==1:
                p.extend([box('Strap',(s*10.8,9,12),(4.5,9,3.5),leather,-s*16),
                          box('Rivet',(s*10.3,7.4,13.8),(2.4,2.4,.9),trim)])
        if grade>=4:
            # Graduated mantle tucked beneath the collar, with a heavier woven lower hem.
            cloth=('262053','78192d','451963')[grade-4]
            for i in range(3):
                width=32+7*i
                y=2-i*20
                z=-13-i*3
                p.append(box('Mantle',(0,y,z),(width,21,2.1),cloth,0,'',False,0,8.5))
                for s,_ in side:
                    p.append(box('Braid',(s*(width/2-1.3),y,z),(1.3,21,2.6),edge,0,'',False,0,8.5))
            p.append(box('Hem',(0,-47,-20.4),(46.5,2,2.8),edge))
        belt=[box('Fauld',(0,0,0),(27,11,20),base),
              box('Belt',(0,-1,0),(28,5.4,22),leather if grade<3 else DARK,0,'rivet'),
              box('Buckle',(0,-1,11.5),(8.4,6.4,2),edge),
              box('Inset',(0,-1,12.4),(5.4,3.8,1),base if grade>=4 else leather)]
        if grade==3: belt.extend(vents(0,-1,13.25))
        roots=[Node('Chest',(0,21,6),children=p),Node('Belly',(0,4.75,6),children=belt)]
        for s,part in side:
            p=[box('Sleeve',(s,-1,0),(12,20,15),BLACK)]
            if grade==3:
                p.extend([box('Furnace',(s,3,0),(17,15,21),base,0,'rivet'),
                          box('Grille',(s,3,10.4),(14,10,1.6),BLACK)])
                for h in (-3,9): p.append(box('Rail',(s,h,0),(18.3,3,23.4),DARK))
                for x in (-6,6):
                    for h in (-3,9): p.append(box('Rivet',(s+x,h,11.9),(1.6,1.6,1),trim))
                p.extend(vents(s,3,11.4))
            elif grade<=2:
                for i in range(1 if grade==1 else 3):
                    y=5-i*4.6
                    p.append(box('Scale',(s*(i-.45),y,0),(15,8.7,19-i*.55),col if i!=1 else base,
                                 -s*20,'rivet' if grade==1 else ''))
                    p.append(box('Edge',(s*(i+.97),y+3.9,0),(15.5,1.4,19.6-i*.55),edge,-s*20))
            else:
                for i in range(2):
                    path=[(-6,9),(9,12),(7,8),(12,1),(1,3),(-5,1)]
                    points=[(s*(x-i),y-6*i) for x,y in path]
                    p.append(profile('Wing',(0,0,0),points,21-2*i,col if not i else base,
                                     edge,1.35,[((s*-4,5),(s*1,6)),((s*1,6),(s*8,4))] if not i else [],glow))
                if grade>=5: p.append(box('Crest',(s*4,12,0),(12,3,15),edge,s*32))
            roots.append(Node(part+'-Arm',(s*18.5,20.25,5.25),children=p))
        return roots
    if kind=='Gauntlets':
        roots=[]
        for s,part in side:
            p=[box('Bracer',(0,.25,0),(13.2,15.5,16.7),col,0,'rivet' if grade in (1,3) else ''),
               box('Cuff',(0,-6.55,0),(14.2,2.8,18),edge),
               box('Flange',(0,6,0),(14,3,18),edge if grade!=1 else leather,s*13)]
            if grade==3:
                p.extend([box('Plate',(0,.5,8),(10,9,1.4),DARK),*vents(0,.5,9)])
            if grade in (2,4,5,6):
                p.append(profile('Guard',(0,-1,8.6),[(0,-6),(-5,-2),(-6,5),(0,3),(6,5),(5,-2)],
                                 1.6,base,edge,.9,[((0,-4),(0,2))],glow))
            roots.extend([Node(part+'-Forearm',(s*8,23,0),children=p),
                          Node(part+'-Hand',(s*8,9.75,0),children=[box('Glove',(0,0,0),(12,13,15),BLACK),
                           box('Knuckles',(0,1.25,7.3),(11.4,4,2.5),base,0,'rivet')])])
        return roots
    roots=[Node('Pelvis',(0,45,-1),children=[box('Hip',(0,0,0),(27,12,19),DARK)])]
    for s,part in side:
        x=s*8
        p=[box('Thigh',(0,0,0),(12,23,15),BLACK),box('Guard',(s*2,4,7),(12,14,3),col,s*6,'rivet')]
        if grade>=2:
            p.extend([box('Tasset',(s*6,3,1),(5,18,17),base,s*12),
                      box('Braid',(s*7.6,-5,1),(5.4,2,18),edge,s*12)])
        shin=[box('Greave',(0,0,0),(13,20,16),base if grade>=4 else col),
              box('Knee',(0,8,0),(14,5,17),edge),
              box('Kneecap',(0,7,8.6),(9,8,2.6),col,45 if grade in (2,4,5,6) else 0,'rivet'),
              box('Band',(0,-7,0),(13.6,2,17),edge)]
        if grade>=2: shin.append(box('Piping',(0,-2,8),(2,10,1.4),glow,0,'',True))
        roots.extend([Node(part+'-Thigh',(x,33,0),children=p),
            Node(part+'-Calf',(x,11,0),children=shin),
            Node(part+'-Foot',(x,-2,2),children=[box('Sole',(0,-3,1),(14,3,22),edge),
              box('Foot',(0,1,1),(15,8,21),col,0,'rivet')])])
    return roots
