"""Species sketches in block units. A profile selects the entire plant, not a tint for its fruit."""
from math import cos, sin, pi, radians, degrees, atan2
from rootstock_botany import leaf, twig, cut, Node, Box, quat, qmul
from rootstock_models import box

# Growth habit, leaf edge, mature junction height, stem, leaf blade, rim, harvest.
PROFILES = """
Air spiral fan 18 749d8f 518495 c0efe2 cloud
Earth root fork 10 7a5033 616333 bad657 earth
Water pad pad 12 2d7161 185864 4fc1b2 drop
Fire torch needle 15 622b37 812d30 f47730 fire
Inferium crown fork 16 89622c 68812d ffc04e sun
Stone stack disc 11 525b48 527350 91b979 cairn
Dirt root disc 9 754932 527232 a1cb49 peat
Wood tree fern 18 763d26 416a36 8db84a log
Ice pine needle 19 34547a 3d769f b7e9fa ice
Slate fan ribbon 14 41445d 364564 8095b2 plates
Nature bush fern 16 31612b 4a9038 c7f46a acorn
Dye spray disc 16 324e4d 3c7968 79a381 pigment
Volcanic stack needle 12 3f2e37 592f37 db552b volcano
Charcoal cane fork 15 492e32 48343e a96e4d char
Coral reef fan 12 b54a5f 1c7269 7bdabd coral
Honey hive disc 16 8f5927 6a792c ffb328 comb
Chocolate tree disc 14 703626 2e623e 92b758 cacao
Marble column fan 17 9f846e 668263 e7d9ae column
Limestone stack pad 13 84705a 7b894d e1c97f chalk
Basalt column needle 16 474554 393748 976650 basalt
Quartz crown ribbon 14 6e536d 745276 e9b8ce quartz
Glowstone lantern disc 19 806029 95852e edc446 lantern
Redstone circuit fork 15 62222b 5f343a d53343 switch
Obsidian thorn needle 12 382147 322747 8657bc glass
Prismarine reef pad 13 215962 228d86 94edcf conch
Sculk root fork 11 19263a 183655 22c6ba antenna
Lapis spray ribbon 15 183974 214d92 6197fa lapis
Void helix needle 17 331951 412453 995ab0 eclipse
Experience spiral disc 16 42722c 419537 bef255 orbs
Soulium lantern fork 18 593632 604438 d59954 ghost
Copper helix ribbon 15 8e502f 287567 e88956 copper
Iron column fork 17 44534c 496457 b6bfa8 rivet
Bronze hive needle 15 914e32 775b37 e48e3b cog
Silver spray fern 20 536883 4f7880 b9dfeb moon
Thorium thorn fork 15 235d45 15654e 71d685 shield
Cobalt pine needle 17 243774 1a4e83 4594ee pick
Adamantite thorn ribbon 16 602539 743144 e0493a sword
Mithril spiral fern 19 477c8d 356580 b8eef8 wings
Onyxium crown fork 14 2d233b 3e2658 ad6abe onyx
Prisma fan fan 17 6e3464 804976 f890c4 rainbow
Emerald cane fork 17 305039 157251 6dea80 emerald
Ruby bush needle 13 683232 3f633a e25150 ruby
Sapphire pad disc 12 243160 274470 558fff sapphire
Topaz spray needle 14 785025 706328 ffd260 topaz
Zephyr helix fern 17 336967 367c7c 7de1c4 wind
Pink_Crystal bush disc 14 7a4352 805073 f693aa rose
Green_Crystal fan fork 16 265436 427328 c5dc4b green
White_Crystal crown needle 12 697594 486384 e6dce1 white
Pig bush disc 13 58482e 417c3f e59082 pig
Chicken spray fern 15 886133 7a7d33 ffce6c chicken
Cow tree fork 16 623629 29633e e1d1a7 cow
Sheep hive disc 14 7c643c 567744 d6dfa8 sheep
Jellyfish pad ribbon 17 2a457c 254390 739afe Jellyfish_Blue
Fish reef fan 13 236956 266e78 52c8c0 fish
Frog pad pad 10 286333 3f893e 94cd4e frog
Crab reef fork 10 a34131 8c4336 e59141 crab
Armadillo root fan 10 914735 81553c dca679 armadillo
Zombie root fork 12 475442 285743 89b771 rot
Skeleton column ribbon 16 887f62 575449 cabd8e bones
Lobber bush fork 15 65412c 47652f d79949 Goblin_Lobber
Spider thorn needle 14 472237 282339 a13a50 spider
Bat lantern fork 18 302244 37264d 8574bc bat
Rabbit fan disc 11 874d38 44774f e4a081 rabbit
Thunder_Spirit spiral fork 18 4e4279 594598 e5dd56 thunder
Ember_Spirit torch fork 14 8f3925 8f3e24 f4a640 ember
Frost_Spirit pine ribbon 16 2d6376 3b779d c1f9f8 frost
Void_Spectre helix fork 17 352149 38215d af49c9 spectre
Burnt_Knight column fern 14 522f2d 69332a f27d3e Skeleton_Burnt_Knight
Deepslate stack ribbon 13 2f3348 3f4255 747ca7 deep
Nether torch fan 15 6d2735 7e2530 d1554c brimstone
Coal root needle 10 392d35 354849 878885 coal
Nether_Quartz thorn fork 13 9c3536 91292f f6b89d nquartz
Lapis_Lazuli column fan 16 2c3780 1c409a eaa75d feldspar
End tree fan 15 5f4172 754981 ddcf85 pearl
Netherite stack fork 15 60343d 4c3240 d9996b darkbar
Squid reef ribbon 18 16516c 1d7684 8ef0ea Jellyfish_Cyan
Slime root pad 11 461f2c 522532 f5802e Toad_Rhino_Magma
Turtle pad fan 10 605228 73732e b7bb56 Tortoise
Creeper cane needle 15 79392a 544833 ea9651 Goblin_Launcher
Phantom helix ribbon 16 243144 214459 56d9cd Wraith
Breeze thorn fork 15 4b4239 676035 f0ca4b Golem_Crystal_Thunder
Blaze torch fork 15 542734 782624 ff7825 Golem_Crystal_Flame
Ghast pine ribbon 14 38516d 356190 9bebf9 Golem_Crystal_Frost
Enderman crown needle 16 2c2244 3b2e65 849def Shadow_Knight
Wither_Skeleton fan fern 15 382b30 523c38 c68858 Skeleton_Burnt_Lancer
Zinc cane fan 17 51636f 457074 bdceca bolt
Brass spiral needle 15 935f2c 826638 deac42 bell
Uranium column needle 14 415727 507321 c3eb46 atom
Plutonium thorn disc 14 582a2b 813329 ff9a40 core
Silicon circuit ribbon 16 485376 3a4a6c 8faaca wafer
Quartz_Dust fan disc 15 795270 674773 dfb7d7 powder
Plastic cane ribbon 18 4c6b55 368883 cfedc4 spool
Resin tree needle 15 7f4630 3e6b38 e8a13e amber
Oil_Sand root ribbon 9 523833 514437 c29663 oil
Carbon hive fork 14 363447 303653 776fa7 chain
Prism_Dust spray fan 16 386975 308970 77ffd4 dust
Phase spiral needle 15 372567 4b2a75 8857f7 phase
Rune column fork 15 294463 26628c 71dcef rune
Echo lantern pad 17 275864 1d5461 35c1be echo
Soul_Bloom spray disc 17 7b355c 70446f e487ab lotus
Star_Flakes pine fan 17 91512d 823e31 f1b463 star
Ember_Rod cane fork 16 6b2d23 9d3421 fe802c torch
Lattice_Silicon circuit fern 15 4c5063 3e4c62 8195bc grid
Prism helix fan 16 3672ad 256980 80deff prism
Sky_Stone spiral pad 15 504768 484465 898bbe sky
Ember_Prism torch disc 15 933a27 993e29 ed954d sunstone
Rift_Dust lantern needle 16 4d295d 522c62 b55acb rift
Exotic_Matter helix disc 16 7e316e 6e3179 db68d3 knot
Phase_Crystal thorn fern 13 522492 472571 9666ef gate
Matter_Ball pad needle 13 565580 575994 a3b8ca globe
Arc_Alloy circuit fan 15 863b37 774337 ffbe7b arc
Carbide thorn fan 15 4e4958 63403a ce865c drill
Cerametal column pad 16 8c5646 855348 f4cb9b tile
Electrum spiral fern 17 a67e3b 57735d f2d97d spark
Mirror_Alloy pad ribbon 13 517082 436479 b9e9f0 mirror
Rose_Gold bush fan 13 a44742 954154 ffa08e petals
Silvered_Adamantite pine fork 16 704257 632b48 c1d6ec crest
Spring_Steel helix ribbon 15 464967 596374 bdbace spring
Starsteel spray fork 18 454577 50548b e6a6fc comet
Steel column disc 16 4f5b61 3a5653 90b6ac rail
Tool_Steel circuit needle 17 604439 63483b e4b070 hammer
"""
SPECIES={row[0]:row[1:] for row in (s.split() for s in PROFILES.splitlines() if s)}

def scale(n,s):
    n.pos=tuple(x*s for x in n.pos)
    if isinstance(n,Box):n.stretch=tuple(x*s for x in n.stretch)
    for c in n.children:scale(c,s)
    return n

def polar(a,r,y):
    a=radians(a)
    return (sin(a)*r,y,cos(a)*r)

def tint(a,b,f):
    return ''.join('%02x'%round(int(a[j:j+2],16)*(1-f)+int(b[j:j+2],16)*f) for j in (0,2,4))

def grow(name,spec,stage):
    # Unregistered add-on crops get a stable habit and a material-specific crown.
    seed=sum((i+1)*ord(c) for i,c in enumerate(name))
    profile=SPECIES.get(name)
    if profile is None:
        profile=(('cane','fan','bush','spiral','tree')[seed%5],('needle','ribbon','fork')[seed%3],
                 str(13+seed%6),'425939',tint('1f5943',spec.color,.25),spec.color,'seed')
    habit,blade,h,stem,base,edge,fruit=profile
    h=int(h)
    col=spec.color
    form=(blade,base,edge)
    # Leave green tissue visible on the animal stalks under the coloured leaf margins.
    if spec.role and name in ('Pig','Cow','Rabbit','Chicken','Armadillo','Sheep'):
        form=(blade,tint(base,'24824d',.67),tint(edge,'83c755',.66))
    stock=[]
    start=seed%43
    def bar(a,b,w=1.7,c=stem):
        stock.append(twig(a,b,w,c))
    def blade_at(p,yaw,angle,l,w,i,roll=0):
        stock.append(leaf(p,yaw,angle+(7-stage)*4,l,w,col,form,(83,105,95,118)[i%4],roll,5))
    if habit in ('root','pad','crown','torch','stack'):
        low=habit in ('pad','root')
        bar((0,.1,0),(0,h,0),3 if low else 3.6)
        for i in range(min(9,stage+3)):
            yaw=start+137.51*i
            y=2.6+i*(h-4)/9
            slope={'pad':12,'root':22,'torch':51,'stack':25,'crown':33}[habit]+i*2
            r=3.4 if low else 1.4
            p=polar(yaw,r,y+1.3)
            bar((0,y,0),p,1.8,base)
            blade_at(p,yaw,slope,13.7-.47*i,10.6 if low else 6.5,i,(i%3-1)*12)
            if habit=='stack' and i%2==0:
                stock.append(box('Scute',(0,y,0),(8.7-i*.45,2.2,7.9-i*.29),tint(stem,edge,i*.055),ry=yaw))
            if habit=='root' and i<5:bar((0,y,0),polar(yaw,9,.4),2,stem)
            if habit=='torch' and i<5:
                bar((0,2,0),polar(yaw,5,h*.67),2)
                bar(polar(yaw,5,h*.67),polar(yaw,4,h+2+i%3),1.4,edge)
    elif habit in ('spiral','helix','lantern','hive'):
        for j in range(2 if habit=='helix' else 1):
            a=(0,.3,0)
            for i in range(1,10):
                yaw=180*j+start+i*(49 if habit in ('spiral','helix') else 27)
                r=sin(pi*i/9)*(4.2 if habit=='helix' else 3)
                b=polar(yaw,r,i*h/9)
                bar(a,b,1.75 if j or habit=='helix' else 2.5)
                if i%2==1 or (habit!='helix' and i<6):
                    blade_at(b,yaw,25+4*i if habit!='lantern' else 30,14-i*.43,5.3 if habit=='helix' else 8.8,i+j,-21 if j else 18)
                a=b
        if habit=='lantern':
            for s in (-1,1):
                bar((0,4,0),(s*8,h-2,-2),2)
                bar((s*8,h-2,-2),(s*6,h+5,-2),1.5)
                blade_at((s*6,h+5,-2),s*73,-4,9,6,s)
        if habit=='hive':
            for j in range(3):
                stock.append(box('Whorl',(0,5+j*3.7,0),(8+j,3.6,8+j),base,ry=j*37))
    elif habit in ('tree','bush','fan','spray','reef','thorn'):
        bar((0,.4,0),(0,h,0),3.2 if habit=='tree' else 2.3)
        for i in range(min(7,stage+2)):
            s=1 if i%2 else -1
            yaw=(s*(89+17*(i//2))) if habit=='fan' else i*137.5+start
            y=(i+1)*.095*h if habit not in ('bush','fan','spray') else 1.4
            top=h*(.47+.13*(i%4))+(3 if habit in ('reef','spray') else 0)
            a=polar(yaw,6.5,(y+top)/2)
            b=polar(yaw,8.6 if habit!='thorn' else 10,top)
            bar((0,y,0),a,2 if habit!='spray' else 1.3)
            bar(a,b,1.6)
            if habit=='reef':
                bar(b,(b[0],top+4.2,b[2]),2.5,edge)
                bar(a,polar(yaw+28,9,top+.6),1.45,edge)
            if habit=='thorn':
                bar(a,polar(yaw,14,top-1),1.1,edge)
            blade_at(b,yaw+17*s,53 if habit in ('fan','thorn') else 30,10.9,8.8,i,s*14)
            if i<5 and stage>=4:
                blade_at(a,yaw-42*s,17,9.8,6.8,i+1,-s*14)
    else:
        bar((0,.5,0),(0,h,0),3)
        for i in range(min(stage+3,9)):
            y=2.4+i*(h-3)/9
            yaw=(90 if i%2 else -90) if habit=='circuit' else i*139+start
            length=14.6-(i if habit=='pine' else .6*i)
            r=6 if habit=='circuit' else 2.2
            a=polar(yaw,r,y)
            bar((0,y,0),a,1.5)
            if habit=='circuit':
                b=polar(yaw,r,y+3.2)
                bar(a,b,1.45,edge)
                stock.append(box('Contact',b,(2.2,2,2),col))
                a=b
            elif habit in ('column','cane') and i%2==0:
                stock.append(box('Node',(0,y,0),(4.6 if habit=='cane' else 6,1.4,4.7),edge,ry=yaw))
            blade_at(a,yaw,(-1 if habit=='pine' else 31)+2*i,length-r/2,7 if habit!='cane' else 4.7,i,i*5-19)
    if stage>=3 and spec.role and habit in ('tree','bush','spray','fan','pine','lantern','spiral','torch','helix'):
        for i in range(5):
            blade_at((0,h*.33,0),i*72+19,34,14.6,8.8,2*i,14)
    if stage>=3:
        # Clasped calyx, opening around the harvest. The whole shoot changes as the fruit sets.
        for i in range(4):
            blade_at((0,h-2,0),start+44+i*90,70-13*(stage-3),8.3,5.9,2*i)
    if stage>=4:
        size=(.23,.48,.73,1)[stage-4]
        fruit_nodes=mascot(fruit,col,edge) if spec.role else material(fruit,col,edge,base,seed)
        stock.append(Node('Harvest',(0,h+size*4.65,0),quat('x',-9),
                          children=[scale(n,size) for n in fruit_nodes]))
    return [scale(n,(0,0,.45,.6,.73,.82,.91,1)[stage]) for n in stock]

def mascot(f,col,edge):
    """A grown animal flower has a face, a silhouette above the canopy and side/back detail."""
    nodes=[]
    ink='271f35'
    ivory='f7e4bd'
    def b(x,y,z,w,h,d,c,rz=0,rx=0,ry=0):
        nodes.append(box('Pod',(x,y,z),(w,h,d),c,rz,'runner',ry=ry,rx=rx))
    def stick(a,d,c,w=1.4):
        nodes.append(twig(a,d,w,c))
    def face(c,w=13,h=10,d=10,y=0,eyes=ink,spacing=.29,blush=False):
        b(0,y,0,w,h,d,c)
        b(0,y+h*.45,-.5,w*.76,h*.25,d*.78,tint(c,ivory,.13))
        for s in (-1,1):
            b(s*w*spacing,y+.65,d/2,1.9,2.45,.65,eyes)
            b(s*w*spacing-.36,y+1.27,d/2+.38,.62,.65,.22,ivory)
            if blush:b(s*w*.34,y-1.15,d/2,2.35,.95,.4,'dc716a')
    def tuft(c,n=5):
        for i in range(n):
            yaw=360*i/n+9
            nodes.append(leaf((0,-2,0),yaw,46,12,6,c,('disc',tint(c,ink,.26),c),97,11))
    def ear(s,c,pink):
        b(6*s,4,0,4,4,4.6,c,30*s)
        b(6*s,4,2.3,2.5,2.5,.55,pink,30*s)
    if f=='pig':
        face('ee9992',14,10,11,blush=True)
        b(0,-1.7,6.1,6.6,4.1,2.7,'d66170')
        for s in (-1,1):
            b(1.58*s,-1.4,7.42,1.14,1.72,.48,'632c42')
            ear(s,'ed928e','bd4a60')
        for i in range(9):
            a=i*pi/4
            b(6-1.8*cos(a),-1+1.8*sin(a),-5-i*.37,1.3,1.5,1.5,'ee9186',45*i)
    elif f=='cow':
        face('ecdbb7',14,11,11)
        b(-4,1,5.54,5.45,6.8,.25,'66372d',-12)
        b(3,3,-4,6.5,5.6,4.7,'5d372f',6)
        b(-4,-1,-4.7,4.8,6.8,2,'5e382c')
        b(0,-2.68,6,9,4.9,3,'dc9082')
        for s in (-1,1):
            b(2.5*s,-2.36,7.58,1.5,1.3,.5,'74374a')
            b(8.55*s,2.7,0,5.2,2.65,4.2,'754232',s*16)
            b(6.8*s,5,0,2.5,4.4,2.6,'e4cc8d',s*-30)
            b(7.9*s,7.67,0,1.36,2.8,1.6,ivory,s*9)
    elif f=='sheep':
        for i in range(9):
            a=2*pi*i/9
            b(5.6*sin(a),4.9*cos(a),-.5,5.5,5.8,10,'efe7cf' if i%2 else 'd7d4c5',i*40)
        face('875646',10,8.2,12,y=-1.25)
        for s in (-1,1):
            b(6.3*s,.4,5.2,4.3,2.6,2.3,'c48772',s*16)
            b(2.1*s,3.3,5.4,4.5,3.6,3,ivory,9*s)
        b(0,-3.5,6.2,2.4,1.8,1.5,'ca8777')
    elif f=='rabbit':
        face('dfb192',12,9.8,10,blush=True)
        for s in (-1,1):
            b(3.7*s,8.7,-.6,3.45,10.7,3.5,'db9c71',-14*s)
            b(3.8*s,8.7,1.2,1.84,8,.45,'f18b8b',-14*s)
            b(s*1.5,-1.78,5.32,3,2.85,1.5,ivory)
            b(5.1*s,-1.7,5.45,4.8,.32,.36,'ead5be',s*12)
        b(0,-.4,6,1.65,1.58,.8,'874e58',45)
        b(0,-3,-5,5,5,5,ivory,25)
    elif f=='chicken':
        face('f3e2c4',11,10,10)
        for i in range(3):b(0,6.5-(i-1)**2,3-3*i,2.9,4,3.8,'df3e27',rx=i*9)
        b(0,-3,5.6,3,4.2,2.5,'b13333')
        b(0,-.6,6.6,5.2,2.65,4.8,'f4a21b',rx=7)
        for s in (-1,1):b(s*6.65,-2,-1,3.3,5,7.5,'f2cb72',s*18)
        for i in (-1,0,1):b(i*2,2,-6,2.5,8,3.6,'f3c763',i*-21,rx=-38)
    elif f=='frog':
        b(0,-1.4,0,15,7,11,'79bd40')
        b(0,-3.4,1,14,3.5,10,'e0df83')
        b(0,-1.35,5.8,9,.5,.42,'265336')
        for s in (-1,1):
            b(4.6*s,3,1,5.8,6.6,6.2,'90c847',s*9)
            b(4.6*s,3.4,4.3,4.32,4.45,1.55,'ffdb55')
            b(4.6*s,3.7,5.1,2.48,3,.7,ink)
            b(4.6*s-.6,4.56,5.6,.8,.8,.3,ivory)
            b(7.4*s,-3.8,-3.7,4.1,4.7,6,'4b842b',s*27)
            for j in range(3):b(s*(5+1.3*j),-4.75,5.2,1.15,1.32,3.8,'96c745',ry=s*18*j)
    elif f=='fish':
        face('4ca3ad',9,8,12,blush=True)
        b(0,-2,6,4,1.78,2,'ef9467')
        for s in (-1,1):
            b(5.5*s,-1,0,4,1.52,5.9,'ffae4e',s*28)
            b(s*1.9,2,-7.45,3.75,7.32,2.74,'f48b3d',s*-40,rx=-24)
            b(s*4.52,0,1.5,.25,7.81,2.3,ivory,rx=12)
        b(0,5,-1,2.4,3.67,7.4,'e58d35',rx=-16)
    elif f=='Tortoise':
        # Heavy ochre plates and stocky feet keep the shell above the broad ground leaves.
        b(0,-.3,-1,16,8,13,'5c4728')
        b(0,-3,-1,17,2.4,14,'cfaf66')
        for i in (-1,0,1):
            for j in (-1,0,1):
                b(i*5.15,4-i*i*1.8-j*j*1.3,j*4.5-1,5.3,4.5,4.6,
                  '907330' if (i+j)%2 else 'ac943b',-i*26,rx=j*21)
        for s in (-1,1):
            for j in (-1,1):
                b(s*6,-3.4,j*4.2-1,4.9,5,5,'827d38',s*13)
                for i in (-1,1):b(s*6+i,-5,j*4.2+1.6,1.1,1.5,1.64,'cfb97a',rx=12)
        b(0,-.8,7.65,8,6.8,6,'a9ac43')
        b(0,-2.52,8.8,7.7,2.6,5.3,'e5cb7c')
        b(0,-1.6,11.4,5.85,.58,.36,'523a24')
        for s in (-1,1):
            b(2.8*s,.4,10.68,1.45,1.88,.52,ink)
            b(2.8*s-.3,.88,10.98,.59,.6,.21,ivory)
    elif f=='Toad_Rhino_Magma':
        # Charred cheeks, a single horn over the nose and gold fissures down the back.
        b(0,-.46,-1,15.7,8,11.5,'47202e')
        b(0,-2.9,2,16,3.85,9.5,'9d3923')
        b(0,-2.18,6.76,13,.86,.41,'35192c')
        b(0,-.92,6.13,15.7,1.85,2.5,'e55a22')
        b(0,1.25,4.6,8,3.4,5.6,'58202a')
        nodes.append(cut('Geode',(0,4.1,6.6),'f3c180',[(-2.7,1.8),(-1,2.5),(3.05,.91),(4.8,0)],5,'prism'))
        for s in (-1,1):
            b(5.3*s,3,2,5.25,6.6,6,'752733',s*14)
            b(5.27*s,3,5.18,4.2,3.67,1.23,'ffb322')
            b(5.27*s,2.97,5.88,2.56,.93,.43,ink)
            b(5.27*s,5,5.31,5.8,1.6,2.5,'411e28',s*22)
            b(8*s,-2.8,-3.7,5.25,5.9,7.5,'582335',s*28)
            for j in range(3):
                b((3.2+j*1.18)*s,3.4-j*.2,-1.3-1.68*j,3,2.2,2.9,'ed5c1f',-s*24)
                b(s*(5+1.54*j),-4.5,5.6,1.45,1.57,3.86,'d14225',ry=s*14*j)
    elif f=='armadillo':
        for i in range(-2,3):
            b(0,.2-i*i*.52,i*3,15-i*i,10-i*i*.55,2.98,'995544' if i%2 else 'c87c5d',rx=i*8)
            b(0,4.9-i*i*.65,i*3,8,2,2.8,'e4a46c',rx=i*8)
        b(0,-2,7,8,6.5,5.7,'c9836b')
        b(0,-3.3,10.1,4,2.75,2.6,'632e35')
        for s in (-1,1):
            b(s*2.5,-1,9.85,1.2,1.8,.42,ink)
            b(3.6*s,1.1,7.6,2.45,4,2.2,'ee9776',-24*s)
    elif f=='crab':
        b(0,0,0,13,7,9,'d73823')
        b(0,-2,2,11,3.3,6.5,'ff8c42')
        for s in (-1,1):
            b(s*3.5,4,2,1.7,4,2,'f1562c')
            b(s*3.5,5.9,2.4,2.95,3.3,2.85,ink)
            b(s*3.5-.5,6.6,3.92,.85,.88,.2,ivory)
            for i in range(3):
                a=(s*(10+i),-1,3*i-4)
                stick((s*4,-2,i-3),a,'c83824',1.6)
                stick(a,(s*(11+i),-5,4*i-5),'f9682e',1.2)
            stick((s*5,-2,3),(s*10,4,3),'b43820',2.6)
            b(10.3*s,5.6,3,5.4,5.4,5,'f3492b',s*18)
            for k in (-1,1):b(10.4*s+1.76*k,8.5,3,2.2,4.6,3.3,'f46629',-21*k)
    elif f in ('Jellyfish_Blue','Jellyfish_Cyan'):
        blue=f=='Jellyfish_Blue'
        bell='3854cc' if blue else '32bacf'
        stripe='86a1fb' if blue else '92e4e6'
        # A lobed bell, scalloped fringe and alternating curled feelers.
        b(0,2,0,13,7,11,bell)
        b(0,5.72,0,10,3,8,stripe)
        b(0,7.4,0,6,1.25,5,'bbe7fb' if blue else 'd7fcf2')
        for s in (-1,1):
            b(6.5*s,1.74,0,3,5.7,9.2,bell,s*16)
            b(3.23*s,2.1,5.55,1.72,2.4,.58,'132847')
            b(3.23*s-.3,2.68,5.89,.65,.7,.27,'ecfdff')
            b(4.62*s,4.55,5.45,2.1,.65,.46,stripe,s*11)
        for i in range(9):
            a=40*i+8
            x,y,z=polar(a,6.5,-1.07)
            b(x,y,z,5.34,2.5+(i%2),3.84,stripe if i%2 else edge,ry=a)
            mid=polar(a+14,8,-4.5-i%2)
            end=polar(a-10,6.71,-7.5-i%4)
            stick((x,y,z),mid,bell,1.68)
            stick(mid,end,stripe,1.27)
            if i%2:stick(end,polar(a-24,7.3,-10.4-i%3),edge,.91)
    elif f=='spider':
        b(0,1,-3,12,10,9,'372034')
        b(0,0,3,10,7,6.7,'251c36')
        for s in (-1,1):
            for i in range(4):
                a=(s*(9+i),3.3,4-i*2.7)
                stick((s*4,0,2-i*2),a,'522643',1.45)
                stick(a,(s*13.5,-4.5,6-i*4),'382134',1.2)
            for i in range(3):b(s*(1.3+i*1.42),i*.52,6.45,2.1-i*.54,2.48-i*.57,.53,'ff4239')
            b(2*s,-3,6.8,1.3,2.9,1.3,ivory,s*14)
        b(0,5.65,-3.65,4.5,1,4.5,'cf3c41',ry=45)
    elif f=='bat':
        face(col,9,9,8,1,'ffd642')
        for s in (-1,1):
            ear(s,'423964','9a6383')
            b(1.36*s,-1.93,4.35,1,2,1.2,ivory,10*s)
            for i in range(4):
                b((5.5+2.4*i)*s,1.2+i*.87,0,3.2,7-i,2.6+i*.72,tint(col,ink,i*.15),s*24)
                b((5.5+2.4*i)*s,4.65+i*.44,.4,3,1.12,3.2,edge,s*19)
    elif f=='Goblin_Launcher':
        # This role is the goblin cannon. Flower and flared muzzle share one tilted axis.
        metal='4f4543'
        bronze='c48644'
        b(0,-3,-1,15.5,4.25,10,'783827')
        tube=Node('Trumpet',(0,1,0),qmul(quat('y',-29),quat('x',-26)))
        for z,r,d,shade in [(-6,5.2,3,'8a4629'),(-1,4.6,10,metal),(2.6,5.01,1.52,bronze),
                             (5,4.66,4,'67534a'),(7,5.95,2.61,bronze),(8.31,5.11,.81,'7d4b2c'),
                             (9.31,4.11,1.46,'261e29')]:
            for a in (0,45,90,135):
                tube.add(box('Bore',(0,0,z),(.77*r,1.85*r,d),shade,a,'runner'))
        tube.add(box('FrontSight',(0,6,6.72),(1.66,2.74,2.1),'e5a647',detail='rivet'))
        tube.add(box('RearSight',(0,6,-4.5),(4,2,3),'b3452a'))
        nodes.append(tube)
        for s in (-1,1):
            b(s*7,-2,-1,2.64,8,9,'9f4728')
            for a in (0,45):
                b(s*8.55,-2,-1,2.74,8.31,8.31,'5f3427',rx=a)
                b(s*10,-2,-1,1.89,4.8,4.8,bronze,rx=a)
        stick((2,4,-5),(4.81,9,-2),'efa53c',1.2)
        b(4.81,9,-2,2.62,3,2.75,'f66225',32)
    elif f=='Goblin_Lobber':
        face('ae732f',13.2,10,10,eyes='74452b')
        b(0,3.1,0,13.47,2.9,10.3,'6e3226')
        b(0,-.8,6.3,3.52,3.7,4.3,'cb7634',rx=17)
        b(0,-3,5.31,7.42,1.38,.74,'4b241e')
        b(1.5,-3.87,5.77,2.9,2.17,1.22,'ea7867',12)
        for s in (-1,1):
            b(8*s,1,0,5.3,4,2.8,'b57730',s*31)
            b(9.91*s,2.8,0,3.6,2,2.5,'e69e48',s*40)
            b(3.6*s,1.76,5.51,5.62,5.41,2.52,'643c2b')
            b(3.6*s,1.81,6.65,4.26,4.15,1.13,'e7b448')
            b(3.6*s,1.81,7.1,3.32,3.22,1.04,'344744')
            b(3.6*s-.67,2.45,7.68,1.55,.79,.28,'c9ece0',35)
            b(3.2*s,-2.45,5.81,1,1.6,.74,ivory,s*12)
        b(0,6.5,-3.22,6.68,6.25,5.85,'39323b',17)
        stick((-.7,9,-3.22),(2.5,11,-3),'c0904b',1)
        b(2.5,11,-3,1.8,1.87,1.81,'ff8040',34)
    elif f=='Wraith':
        # A hollow hood with a cold pendant and a ragged trailing mantle.
        b(0,0,-.6,13.8,12,10,'222036')
        b(0,0,4.27,10.45,9.6,2.47,'0e1122')
        b(0,6,0,10.95,4.6,11.6,'32344c')
        b(0,8,-2.34,6,2.94,8,'393951',rx=21)
        b(0,5.9,5.86,6.21,2.25,2.5,'4b526b')
        for s in (-1,1):
            b(5.9*s,.8,4.32,3,11.52,5.71,'414159',15*s)
            b(4.1*s,4.1,6.44,6.71,2.85,2.2,'575876',-37*s)
            b(2.28*s,1,5.62,2.65,1.52,.64,'59efe3',s*14)
            b(7.5*s,-4.5,0,5.1,4,7.7,'273550',-s*25)
            b(8.85*s,-7.83,-1,2.75,6.71,3.79,'227576',s*22,rx=32)
            stick((6*s,-2,5.51),(0,-5.3,6.36),'ac8759',.78)
        b(0,-5.2,6.39,3.4,3.4,1.75,'a78668',45)
        b(0,-5.2,7.2,2.3,2.3,1,'62dfd2',45)
    elif f.startswith('Golem_Crystal_'):
        # Related stone faces, with antler bolts, a volcanic crest or an icicle beard.
        element=f.removeprefix('Golem_Crystal_')
        rock,light,gem={
            'Thunder':('594732','ae8951','ffe361'),
            'Flame':('3c2831','82402e','ff7220'),
            'Frost':('385579','6d9ab2','84f3fb')
        }[element]
        shadow=tint(rock,'0a1027',.53)
        b(0,0,-1,14,11,10,rock)
        b(0,.1,4.23,13,4.91,2.1,shadow)
        b(0,-3.6,3.38,10.4,3.9,5.3,light)
        b(0,1,5.68,3.64,6.6,3.41,rock)
        b(0,4.21,5.64,4.46,4.46,2.7,light,45)
        b(0,4.21,7.11,2.6,2.6,1.1,gem,45)
        def crystal(x,y,z,r,h,angle):
            nodes.append(cut('Geode',(x,y,z),gem,[(-.4*h,.03),(-.14*h,r),(.29*h,.86*r),(.62*h,0)],5,'prism',angle,17))
        for s in (-1,1):
            b(3.97*s,.13,6.52,3.26,2.24,1.14,shadow,13*s)
            b(3.97*s,.12,7.11,2.52,1.58,.61,tint(gem,'ffffdc',.38),13*s)
            b(4.48*s,2.94,4.5,7.32,3.28,4.71,light,s*14)
            b(6.4*s,-2.2,3.1,3.46,4.8,6.2,rock,s*19)
            b(9.14*s,-3.68,-.5,4.87,5.76,7.51,rock,-s*18)
            b(9.68*s,-2.2,-.5,5.4,1.25,7.61,gem,-s*18)
            if element=='Thunder':
                b(7.6*s,5,-1,2.72,9.4,4.4,gem,-s*45)
                b(8.5*s,8,-1,2.83,5.22,3.8,'b0852e',s*31)
                b(9.29*s,11,-1,1.81,6.22,2.59,gem,-s*38)
                b(2.58*s,-3.5,6,2.86,2.7,1.51,rock,45)
            elif element=='Flame':
                crystal(5.29*s,6.5,-1,2.86,9.2,-s*32)
                b(2.41*s,-4.3,5.35,2.6,4.97,2.41,'cc3818',s*20)
            else:
                crystal(7.5*s,3.51,-2,2.96,10.7,-s*38)
                crystal(2.92*s,-4.08,5.51,1.81,5.63,180+s*19)
        if element=='Flame':
            crystal(0,7,.23,3.7,12,9)
            b(0,-5.2,5.44,3.5,4.39,2.55,'ffb433',45)
        elif element=='Frost':
            crystal(0,-5.42,5.36,1.95,8.3,180)
            b(0,5.69,-1,8.41,3.26,8.35,'a2d5e2')
        else:crystal(0,6.65,-1,3.2,8.2,0)
    elif f=='Shadow_Knight':
        b(0,.1,-1,13.1,12.7,10.4,'281d45')
        b(0,.1,4.39,11.83,9.32,2.1,'111127')
        b(0,5.71,0,10.5,3.44,10.92,'514070')
        b(0,2.12,6.31,2.2,8.67,1.7,'9fa8d5')
        b(0,5.4,6.3,3.36,3.36,2.5,'8363bd',45)
        for s in (-1,1):
            b(3.38*s,1,5.53,3.65,1.37,.84,'76efff',s*13)
            b(3.92*s,3,5.9,7.48,1.53,2.7,'b2c2e1',s*17)
            b(6*s,-1,4,3.21,10.18,5.28,'514176',-s*7)
            b(6.91*s,-3.5,6,1.7,6.4,1.78,'8796bd',-s*7)
            b(7.3*s,5,-1,3.2,9.01,6.2,'5e558d',-s*28,rx=-18)
            b(10*s,9.52,-3.2,2.1,6.3,3.62,'94a8cc',-s*21,rx=-31)
            b(3.4*s,-3.9,5.2,4.51,1.44,2.3,'7875a3',-s*38)
    elif f in ('Skeleton_Burnt_Knight','Skeleton_Burnt_Lancer'):
        lancer=f=='Skeleton_Burnt_Lancer'
        rust='704334' if lancer else '8c3b2b'
        b(0,.18,-1,12,11.7,9.8,'33272d')
        b(0,-.43,3.94,10.6,6.75,3.02,'48353a')
        b(0,-1.8,5.44,1.54,1.86,1.12,'161924',45)
        for j in range(-2,3):b(j*1.7,-4.33,4.62,1.46,3.54-j*j*.28,2.19,'a5856b')
        b(0,4.3,0,14.35,4.33,12.31,rust)
        b(0,6.23,0,10.79,2.6,9.1,'543031')
        b(0,3.2,6,14.79,1.54,1.6,'c07a46')
        for s in (-1,1):
            b(3.14*s,.72,5.44,4.32,3.28,1.54,'211f2a',s*11)
            b(3.14*s,.57,6.31,2.1,1.64,.91,'68e3fa',s*11)
            b(6.03*s,-1.23,2.31,2.4,8.73,7.8,rust,s*7)
            b(4.12*s,3.34,6.36,7.5,1.53,1.58,'472a29',s*18)
        if lancer:
            nodes.append(cut('Geode',(0,8.5,0),'cca56a',[(-2.3,1.78),(0,2.5),(4.43,0)],5,'prism'))
            stick((8.52,-8,5.66),(10.2,5.51,4.14),'8a4931',1.32)
            b(10.2,5.6,4.12,3.52,3.52,2.1,'adb4bc',45)
            nodes.append(cut('Geode',(10.6,7.6,4),'e2d5af',[(-2,2.39),(-.5,1.65),(3.9,0)],4,'prism',-8,45))
            b(11.9,2.82,4.38,5.1,2.88,1.34,'d34628',-14)
        else:
            for j in range(4):
                b(1.25*j,8.92+j*1.24-j*j*.24,1.75-2.82*j,4.05,5.4-j*.51,4.18,'d84e27' if j<2 else '96332a',rx=-34+19*j)
            for j in (-1,0,1):b(j*2.07,-2.81,6.42,1.22,5.62,1.61,'b6744e')
    else:
        wildflower(f,col,edge,face,tuft,b,stick)
    return nodes

def wildflower(f,c,rim,face,tuft,b,stick):
    # Monster essences grow as seed masks and spirit buds.
    night='272237'
    if f=='bones':
        face(c,11,10,10,0,night)
        b(0,-1.6,5.4,2,2,1.1,night,45)
        for j in (-1,0,1): b(j*2.1,-4.4,4.5,1.65,3.3,2.6,c)
        for s in (-1,1):
            b(s*3,2.6,5.42,5,1.5,1.9,rim,s*16)
            b(s*5.64,-2.6,-1,2.4,6.4,3,'ad956c',-24*s)
    elif f=='rot':
        face(c,13,10,11,0,night)
        for s in (-1,1):
            b(s*3.7,2.74,5.65,4,1.05,1.1,rim,19*s)
        b(2.3,-2.3,5.84,4.6,1.8,.5,night,14)
        for i in range(3):
            stick((-4+i*3,4,0),(-6+i*3,8+i%2*3,0),rim,1.1)
            b(-6+i*3,8+i%2*3,0,4.3,1.8,3.7,'af4a39',17)
    else:
        face('23213d',10,8.3,8,1,rim)
        if f=='ember':
            for j in (-1,0,1):b(j*3.5,6-j*j,0,3.35,6.7-j*j,2.6,'e44424',-j*19)
        else:tuft(c,5)
        b(0,3,4.6,2.4,2.4,1.4,c,45)
        if f=='spectre':
            for s in (-1,1):
                b(5*s,4,0,2.55,9,4,rim,-s*21)
                b(6*s,-4,0,2.1,7.2,3,c,s*13)
        elif f=='thunder':
            for s in (-1,1):
                for i in range(3):
                    b((7+i)*s,2+3*i,1,1.6,5,1.8,'ffbd48',s*(35 if i==1 else -38))
        elif f=='ember':
            for i in (-1,1):b(6.7*i,-.7,0,3.1,5.9,3.5,'ff9523',-i*27)
            b(0,7.2,0,4,7.5,4,'ffb42c',23)
        elif f=='frost':
            for i in range(5):b(i*3.1-6,5.2,0,2.5,9-abs(i-2)*2,2.5,'b2edff',-i*17+34)
        else:
            for i in range(8):
                a=45*i
                stick(polar(a,9,5.4+i*.43),polar(a+45,9,5.83+i*.43),rim,1.5)

def material(f,c,rim,base,seed):
    nodes=[]
    dark=tint(c,'22152c',.6)
    light=tint(c,'fff2cf',.55)
    def b(x,y,z,w,h,d,color=c,rz=0,ry=0,rx=0,detail='runner'):
        nodes.append(box('HarvestScale',(x,y,z),(w,h,d),color,rz,detail,ry=ry,rx=rx))
    def stone(x,y,z,r,h,color=c,tilt=0,n=6,waist=.68,cap=.45):
        nodes.append(cut('Geode',(x,y,z),color,[(-h*.5,0),(-h*.11,r),(h*.28,r*waist),(h*cap,0)],
                         n,'prism',tilt,seed%38))
    def band(a,r,width,col,tilt=0,x=0,y=0,z=0,count=12,axis='x',rise=0):
        rotation=qmul(quat(axis,tilt),quat('z',a)) if rise else qmul(quat('z',a),quat(axis,tilt))
        hoop=Node('Halo',(x,y,z),rotation)
        for i in range(count):
            angle=i*360/count
            hoop.add(box('Link',(r*cos(radians(angle)),r*sin(radians(angle)),i*rise/count),
                         (width,2*r*sin(pi/count)/cos(pi/count)+width*.18,width),col,angle,'runner'))
        nodes.append(hoop)
    def ray(i,n,r,length,w,color,z=0):
        a=360*i/n
        b(r*cos(radians(a)),r*sin(radians(a)),z,length,w,w,color,a)
    def petals(n,length,w,color,angle=21):
        for i in range(n):
            nodes.append(leaf((0,-3,0),360*i/n,angle+(i%2)*10,length,w,light,
                ('disc',tint(base,color,.63),color),90+i%3*12,10))
    def stem(a,d,color,width=1.3):nodes.append(twig(a,d,width,color))
    if f in ('cairn','earth','peat','plates','chalk','column','deep','sky','brimstone'):
        count={'cairn':3,'earth':4,'peat':2,'plates':5,'deep':6,'sky':3,'chalk':3,'column':4,'brimstone':4}[f]
        for i in range(count):
            w=15-i*6/count
            j=12/count
            color=base if i==count-1 and f in ('earth','peat') else tint(c,dark,.13+.21*(i%2))
            if f=='column':w=13 if i in (0,count-1) else 10
            b((-1)**i*(.1 if f=='column' else 1),i*j-4.8,0,w,j-.19,w*.83,color,
              (i%2*8-4 if f in ('plates','brimstone') else 0),i*(90 if f=='column' else 17),detail='chisel' if f=='sky' else 'fracture')
        if f in ('earth','peat'):
            for i in (-1,0,1):b(3*i,6,0,3,4,3,'87b545',-i*32)
        elif f=='sky':band(8,10,1.3,rim,74)
        elif f=='brimstone':stone(0,6,0,3.8,9,'f6954a',-12)
        elif f=='column':
            for s in (-1,1):b(5.3*s,0,4,1,10,1,'ffdb8c')
    elif f in ('volcano','basalt','coal','glass','char','nquartz'):
        for i in range(5):
            x,y,z=polar(i*72,4.7,-1.1+i%3)
            height=6+(i*7+seed)%5
            color=tint(c,dark,i*.125)
            if f=='volcano': color='413342'
            if f=='nquartz':color='813d44'
            b(x,y,z,5.8,height,5,color,(x*-3 if f!='basalt' else 0),i*43,detail='fracture')
            if f in ('char','volcano'): b(x,height*.5+y,z,4,.58,3.7,'ed5a27',ry=i*43)
        if f=='volcano':stone(0,5,0,4.7,10,'fa8a1e')
        elif f=='glass':stone(0,2,0,6,18,'7c46aa',-13,5,.59,.59)
        elif f=='nquartz':
            for i in (-1,0,1):stone(i*3,3,-i,2.6,12-abs(i)*4,c,-i*21,5)
        elif f=='coal':b(-1,4,1,8,6,7,'383747',28,47,detail='gem')
    elif f in ('log','acorn','cacao','amber'):
        if f=='log':
            for i in range(3):
                a=360*i/3
                x,y,z=polar(a,3,0)
                b(x,y,z,6,13,6,'794126',ry=a,detail='wood')
                b(x,6.55,z,5,.23,5,'e9b46f',ry=a,detail='rune')
            band(0,7,2,'b97e41',90)
        elif f=='acorn':
            stone(0,0,0,6.7,14,'d98a3d',n=8,waist=.9)
            b(0,3.4,0,11.6,4,11.6,'754121',ry=35,detail='wood')
            stem((0,4,0),(2,9,0),'4d672e',2.2)
            petals(6,11,6,'88ca46',50)
        else:
            for i in range(3):
                x,y,z=polar(i*120+10,4.3,i-1)
                stone(x,y,z,4.1,13 if f=='cacao' else 9,tint(c,rim,i*.21),12-i*11,n=7,waist=.8)
                if f=='cacao':
                    for j in (-1,1):b(x+j*1.37,y,z+3.6,.52,6.7,.64,'ec8f49',i*5-8)
                else:stem((x,y+2,z),(0,8,0),'72432a')
    elif f in ('ice','quartz','green','white','rose','topaz','ruby','sapphire','emerald','onyx','sunstone','lapis','feldspar','prism','gate'):
        # Different cuts, growth axes and supporting leaves for each mineral.
        count,n,h,r,waist={'ice':(5,5,15,3,.95),'quartz':(3,6,14,4,.9),'white':(6,4,13,3,.75),
            'green':(3,5,17,4,.65),'rose':(4,5,11,4.25,.65),'topaz':(3,5,11,4.3,.48),'ruby':(1,7,14,7,.81),
            'sapphire':(1,5,15,7,.4),'emerald':(1,6,15,6,.98),'onyx':(1,4,15,7,.65),'sunstone':(2,6,14,5,.77),
            'lapis':(4,5,10,4.2,.83),'feldspar':(1,8,14,7,.8),'prism':(1,3,14,8,.93),'gate':(2,5,16,4,.6)}[f]
        for i in range(count):
            a=360*i/count+(30 if count==2 else 10)
            x,y,z=polar(a,0 if count==1 else 4.5,2-(i*3)%5)
            angle=-x*4.3 if count>1 else 0
            stone(x,y,z,r,h,tint(c,rim,i*.08),angle,n,waist,.58 if count>1 else .42)
        if f in ('rose','white','ice','quartz','green'):
            stone(0,2,0,4,h+1.4,light,n=5,waist=.85,cap=.61)
        if f in ('ruby','rose'): petals(5 if f=='rose' else 8,10.6,8,'bc365c',20)
        if f=='sapphire':band(0,9,1.2,'86c6ff',65)
        if f=='emerald':
            for s in (-1,1):b(s*5.6,0,0,1.24,10,1.5,'dfa940',-18*s)
        if f=='onyx':band(45,8,1.6,'cfa470',0,count=4)
        if f=='gate':band(0,6.5,1,'d788ff',y=2)
        if f in ('feldspar','prism','sunstone'):
            for i in range(4):band(i*14,7.1,.83,('fd8c65','fbd36a','59dbca','b987ff')[i] if f=='prism' else rim,76,y=i-1.5)
    elif f in ('drop','oil','pearl','orbs','cloud','globe','core','seed'):
        if f in ('drop','oil'):
            nodes.append(cut('Dew',(0,1,0),c,[(-6.8,0),(-2,6.72),(1,5.6),(9,0)],9,'prism'))
            b(-2,.5,5.1,1,3,1,light,rz=-17)
            if f=='drop':band(0,8.6,.9,rim,90,y=-3)
            else:petals(6,10,6,'c09057')
        elif f=='cloud':
            for i in range(4):b(i*4.25-6,1-(i-1)**2*.44,i%2,7,6+(i%2)*3,8,tint(c,'ccedff',.5+i*.1),i*6-8,i*17)
            band(10,9,.9,'b4f9ff',86,y=-2)
        elif f=='orbs':
            for i in range(5):
                x,y,z=polar(i*144,5,1+i%3)
                stone(x,y,z,3+i%2,7,tint(c,'ffeb33',i*.16),n=6)
            stone(0,5,0,4.6,10,'adf52e')
        else:
            stone(0,1,0,7,14,c,n=9,waist=.81)
            band(seed%57,8.9,1.2,rim,64)
            if f=='globe':band(-25,9,1.36,light,23)
            elif f=='core':
                for i in range(3):band(45+i*60,8,1.1,'f77827',axis='y',tilt=47)
            elif f=='pearl':petals(6,12,4,'995cca',42)
    elif f in ('comb','chain','grid','wafer','switch','rune','tile'):
        if f=='comb':
            for x,y in ((-4,-1),(4,-1),(0,5),(0,-6)):
                band(0,4.26,1.68,'fcb531',x=x,y=y,count=6)
                b(x,y,-.45,6.7,6.8,1.5,'cd7316',ry=20)
            stone(4,-5,1,1.85,5,'ffb32b')
        elif f=='chain':
            for i in range(3):band(15,4.6,1.6,tint(c,rim,i*.21),x=4*i-4,axis='y',tilt=64*i,count=6)
        elif f=='grid':
            for i in (-1,0,1):
                for j in (-1,0,1):
                    b(0,i*5,j*5,11,1,1,c)
                    b(i*5,0,j*5,1,11,1,rim)
                    b(i*5,j*5,0,1,1,11,light)
        else:
            b(0,1,0,12,12,5,c,45 if f in ('tile','rune') else 0,detail='rune' if f!='switch' else 'gem')
            if f in ('tile','rune'):b(0,1,3,7.6,7.6,1.6,rim,45,detail='rune')
            if f=='switch':
                b(0,1,3,7,7,2.5,'682431')
                b(0,2,5,5.4,3.7,3.2,'fa3934',rx=23)
            if f=='wafer':
                for i in range(5):
                    for s in (-1,1):
                        b(i*2.2-4.4,7.42*s,0,1.16,4,2,'d7b666')
                        b(i*2.2-4.4,1,2.63,.44,10,.2,'99cdd8')
    else:
        finish(f,c,rim,base,seed,nodes,stone,band,b,stem,petals,ray,light,dark)
    return nodes

def finish(f,c,rim,base,seed,nodes,stone,band,b,stem,petals,ray,light,dark):
    gold='e9b04a'
    if f in ('lantern','ghost','bell','echo'):
        if f=='bell':
            stone(0,1,0,6.7,14,'eeae38',n=8,waist=.63,cap=.6)
            band(0,7.1,2,'faca5c',90,y=-2)
            b(0,-4,0,3.9,4,3.9,'c68728',45)
        else:
            for i in range(4):
                x,y,z=polar(i*90+45,6.8,0)
                b(x,y,z,1.3,10,1.3,dark)
            for s in (-1,1):b(0,5.1*s,0,11.8,1.6,11.8,rim)
            if f=='ghost':
                stone(0,0,0,5,12,'69f9cc')
                petals(5,12,4,'c2965b',53)
            elif f=='echo':
                for i in range(4):band(10,3.5+i*.6,1.35,c,90,y=2*i-3)
            else:b(0,0,0,8.4,9.5,8.4,'ffdc73',detail='gem')
        band(0,2.42,1.4,gold,y=7)
    elif f in ('sun','star','spark','comet','atom'):
        if f=='atom':
            for i in range(3):band(i*60,8.4,1.4,rim,axis='y',tilt=64)
            stone(0,0,0,4.9,10,'c9f44c')
        else:
            count={'sun':10,'star':5,'comet':6,'spark':8}[f]
            for i in range(count):
                ray(i,count,7,5 if i%2 or f=='star' else 7,3.4 if f!='spark' else 2,rim if i%2 else c)
            stone(0,0,0,6,12,c if f!='spark' else gold,n=8)
            if f=='sun':
                petals(9,10.8,6.3,'f6c541')
                b(0,0,5.1,6.6,6.6,2.5,'ffd759',45,detail='rune')
            if f=='comet':
                for i in range(3):stem((0,i,0),(-9,5+i*2,-5),rim,1.23)
    elif f in ('copper','spool','knot','spring','phase','wind','conch','arc','rift','eclipse','moon'):
        if f in ('spring','spool','copper','wind'):
            loops=5 if f=='spool' else 4
            col={'spring':'aec0cc','spool':'ecf6e4','copper':'f28b55','wind':'72edd9'}[f]
            for i in range(loops):
                band(i*20,5.8 if f!='wind' else 3+i*1.56,1.52 if f!='spool' else 2.3,col,90,y=-5.3+2.12*i if f=='spool' else -2+2.4*i,rise=2.12 if f=='spool' else 2.38)
            if f=='spool':
                for s in (-1,1):b(0,7.6*s,0,14,1.8,14,base)
            if f=='copper':b(0,.4,0,6,13,6,'397967',detail='rune')
            if f=='wind':stone(0,2,0,4,10,c)
        elif f=='conch':
            for i in range(17):
                a=i*.59
                r=1.2+i*.33
                b(r*cos(a),r*sin(a),-i*.18,2+i*.17,2+i*.17,5,rim if i%3 else c,degrees(a))
        elif f in ('eclipse','moon'):
            band(10,8.3,2.3,c)
            if f=='eclipse':
                stone(0,0,0,6.4,13,'321948',n=8)
                band(-21,9.2,1.1,'bc67f0',70)
            else:
                for i in range(8):ray(i+3,14,6.53,3.8,3.4,'cbebf7')
                b(2,2,1,3.6,3.6,3.6,'ffd890',45)
        else:
            for i in range(3):
                band(i*60,7.6,1.8,light if i==0 else c,56 if f!='phase' else 24,axis='y',count=4 if f=='knot' else 9)
            if f=='arc':
                for i in range(3):b(1-i,3*i-3,6,2.1,5.7,2.1,'ffbe6f',39 if i%2 else -37)
            if f=='rift':stone(0,0,0,3.45,17,'683198',-26,4)
            if f=='phase':b(0,0,0,7,7,7,'bb8bec',45,45,detail='gem')
    elif f in ('lotus','petals','rainbow','pigment','dust','powder'):
        tones=['ef5167','fd884a','fec950','58bf68','43bfcd','705bda','c75abb']
        if f in ('rainbow','pigment'):
            for i,color in enumerate(tones):
                x,y,z=polar(i*360/7,6.25,1 if f=='rainbow' else 1+i%3)
                stone(x,y,z,3.1,10 if f=='rainbow' else 6,color,-x*4,4)
            stone(0,3,0,4.2,8,'f0e8be')
        elif f in ('powder','dust'):
            petals(7,10,7,c)
            for i in range(12):
                x,y,z=polar(i*137.5,6.8-i*.39,i*.6)
                b(x,y,z,3.8-i*.12,3.8-i*.12,3.8-i*.12,light if i%2 else c,i*31,i*33,detail='gem')
        else:
            tone='ed8f74' if f=='petals' else c
            petals(8,12.3,8,tone)
            petals(6,10.4,7.2,tint(tone,'ffe4c5',.34),52)
            stone(0,3,0,4.4,10,gold if f=='petals' else '6de9ce',n=6)
    elif f in ('torch','fire','coral','antenna'):
        if f=='fire':
            for i in (-1,0,1):
                stone(i*4,1-i*i*2,0,4.46,16-i*i*5,'fa4e23',19-i*14,5,.4,.67)
            stone(0,-1,3,3.5,11,'ffbf30',-17,5,.38,.63)
        else:
            for i in range(5):
                a=i*72
                p=polar(a,5.6,-.8)
                q=polar(a+15,7,4+i%3)
                stem((0,-5,0),p,dark if f=='antenna' else c,2)
                stem(p,q,rim if f!='coral' else c,2.35)
                b(*q,3,3,3,rim if f=='antenna' else light,45)
                if f=='coral':stem(p,polar(a-26,9,3),c,2.2)
            if f=='antenna':b(0,0,0,9,10,9,'173849',detail='rune')
            if f=='torch':b(0,1,0,3.7,17,3.7,'ff9827',ry=30)
    elif f in ('rivet','cog','bolt','drill','rail','darkbar'):
        if f=='cog':
            band(0,6.1,3.5,c)
            for i in range(8):ray(i,8,8.1,3.8,3.4,rim)
            for i in range(4):ray(i,4,3,6,2,c)
            b(0,0,0,5,5,4,gold,45,detail='rivet')
        elif f=='rail':
            for s in (-1,1):b(0,s*4,0,15,2.5,10,'8f9ca6',detail='rivet')
            b(0,0,0,14.35,8.5,3,'506272')
        elif f=='drill':
            for i in range(6):b(0,-4+i*2.25,0,12-i*1.8,2.6,12-i*1.8,c if i%2 else dark,ry=i*26,detail='gem')
        elif f=='bolt':
            b(0,.45,0,6,12.9,6,c)
            for i in range(4):band(0,4,1.5,dark,90,y=-4+i*2.25,rise=2.25)
            b(0,6,0,11,4,11,rim,ry=37,detail='rivet')
        else:
            for i in (-1,0,1):
                b(0,4*i,0,14,3.85,8,tint(c,dark,.15*(i+1)),ry=i*36,detail='rivet')
            if f=='darkbar':b(0,6,0,6,.7,6,gold,ry=45,detail='rune')
    elif f in ('shield','crest','sword','hammer','wings','mirror','pick'):
        if f in ('shield','crest','mirror'):
            b(0,1,0,12,12,4,rim,45,detail='rivet')
            b(0,1,0,9,9,5.3,'badfec' if f=='mirror' else c,45,detail='gem')
            if f=='mirror':b(-2,1,2.74,1.6,8,.32,'e5faf8',-35)
            else:b(0,1,3,4.2,4.2,1,gold,45,detail='rune')
            if f=='crest':
                for s in (-1,1):b(5.7*s,4,0,2.1,11,2.3,'d4c8ef',-s*30)
        elif f=='wings':
            stone(0,1,0,4,13,c)
            for s in (-1,1):
                for i in range(4):
                    b(s*(4+i*2),2+i,0,2.8,12-i,4,tint(c,light,.22*i),-s*35)
        else:
            b(0,-1,0,3,14,3,'71432e',-16)
            if f=='pick':
                b(2,5,0,13,4,4,c,-16,detail='rivet')
                for s in (-1,1):b(2+s*6,3-s*1.8,0,3,5,3,rim,36*s-16)
            elif f=='hammer':
                b(1.7,5,0,15,7.2,7,'87533c',-16,detail='rivet')
                for s in (-1,1):b(1.7+s*6,5-s*1.7,0,3.5,8.2,8,'d49869',-16,detail='rivet')
            else:
                b(.1,-1,0,11,2,3,gold,-16)
                b(1.6,4,0,4.7,11.5,2.7,c,-16,detail='gem')
                b(3.1,9,0,3.45,3.45,2.7,rim,29)
    else:raise ValueError(f)
