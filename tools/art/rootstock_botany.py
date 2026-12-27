"""Faceted plants in 32-unit Hytale blocks.

Keep the farm reference legible at row scale. Diamond starts as two shoots, grows a
branching stem with broad cyan-veined leaves, then opens an ivory flower around one gem.
Gold is a wheat-like plant with a single rough nugget. Amethyst hangs in distinct points
from a runner wrapped around a continuous wooden rail. Review new variants in the field
and against all eight stages with rootstock_preview.py.
"""
from functools import lru_cache
from math import atan2, degrees, hypot, pi, sin, cos, radians
import numpy as np
from infinite_art.model import Box, Node, quat, qmul

@lru_cache(None)
def rgb(key):
    return np.array(list(bytes.fromhex(key)),float)

def mix(a,b,t):
    f=np.clip(t,0,1)
    if isinstance(f,np.ndarray): f=f[...,None]
    return a*(1-f)+b*f

def surface(col,mask):
    return np.dstack((np.clip(col/255,0,1),mask.astype(float)))

def axes(w,h):
    y,x=np.mgrid[:h,:w]
    return ((x+.5)/w,1-(y+.5)/h)

def plane(title,pivot,rot,width,height,paint,texels,lit=False):
    # A single mapped face with alpha-cut edges. Its back is visible through the leaf canopy.
    w,h=texels
    return Box(title,pivot,rot=rot,size=(w,h,1),stretch=(width/w,height/h,.012),faces=('front',),
               double_sided=True,paint=paint,shading='fullbright' if lit else 'flat')

@lru_cache(None)
def wood(key,face):
    def paint(_,w,h):
        u,v=axes(w,h)
        grain=np.floor(4*u+.35*np.floor(v*3))
        tone=(.8,.98,.7,1.45,.92,.8)[face]
        f=tone*(.77+.29*v+.23*(u>.73)+.09*np.sin(grain*4+.3))
        return surface(rgb(key)*f[...,None]+np.array([31,19,7])*(u>.87)[...,None],u>0)
    return paint

def twig(a,b,width,col):
    x,y,z=np.subtract(b,a)
    yaw=degrees(atan2(x,z))
    tilt=degrees(atan2(hypot(x,z),y))
    return Box('Stem',tuple((np.array(a)+b)/2),rot=qmul(quat('y',yaw),quat('x',tilt)),
               size=(2*width,2*max(.1,hypot(x,y,z)+width*.28),2*width*.94),stretch=(.5,.5,.5),
               paint={face:wood(col,i) for i,face in enumerate(('front','left','right','top','back','bottom'))})

def folded(n,name,y,z,dy,dz,width,angle,brush,texels):
    # Both sides share a midrib and the same cross-section at the next bend.
    # Project the slanted quadrilateral into a native rectangular face and trim its margin.
    b=radians(angle)
    side=width*.5
    c,s=cos(b),sin(b)
    rise=hypot(c*dy,dz)
    for sign in (-1,1):
        roll=quat('z',-sign*angle)
        basis=qmul(roll,quat('x',degrees(atan2(dz,dy*c))))
        slip=-sign*s*dy
        center=(sign*side*c*.5,y+dy*.5-side*s*.5,z+dz*.5)
        n.add(plane(name,center,basis,side+abs(slip)+.05,rise+.08,
                    brush(sign,round(slip/side,2)),texels))

@lru_cache(None)
def foliage(style,vein,tone,part,sign,skew):
    def paint(_,w,h):
        u,v=axes(w,h)
        # Each texture is a third of one folded leaf, with a continuous vein.
        t=((0,.28,.65)[part]+(.28,.37,.35)[part]*v)
        hw=np.interp(t,[0,.09,.28,.43,.61,.66,.8,1],[.12,.31,.82,1,.91,.72,.53,.022])
        if isinstance(style,tuple):
            pattern,_,_=style
            if pattern in ('disc','pad'): hw=np.sqrt(np.maximum(.001,1-(2*t-1)**2))
            elif pattern=='needle': hw=np.interp(t,[0,.4,.82,1],[.46,1,.48,.018])
            elif pattern=='fork': hw*=1-.29*((t>.4)&(t<.45) | (t>.63)&(t<.69))
            elif pattern=='fan': hw=np.interp(t,[0,.5,.86,1],[.18,.63,1,.34])
            elif pattern=='fern': hw*=1-.37*(np.mod(t*6,1)<.22)
            elif pattern=='ribbon': hw=np.interp(t,[0,.2,.86,1],[.4,.89,.82,.05])
        x=sign*.5+(u-.5)*(1+abs(skew))-skew*(v-.5)
        dist=np.abs(x)/hw
        if style=='green': dark,base,edge,light='082e2b','155951','298871','bad967'
        elif style=='sprout': dark,base,edge,light='164634','26774a','55a54e','c1dd64'
        elif style=='amber': dark,base,edge,light='774119','df9029','ffc148','ffde74'
        else: dark,base,edge,light='202d1c','42562a','728039','b5bb51'
        if isinstance(style,tuple):
            pattern,base,edge=style
            dark,light='092327',edge
        face=np.where(x<0,.08,-.08)
        cuts=np.floor(4*t+np.where(x>0,1.05,.75)*dist)
        tint=.05*np.cos(cuts*4.8+np.floor(2*dist))
        fold=.16+face+.26*t+.33*(part==1)+tint+.14*(dist>.55)
        color=mix(rgb(dark),rgb(base),fold*1.4)
        color=mix(color,rgb(edge),fold*.52+.34*(dist>.82)+.10*(t>.74))
        rim=(dist>.90)&(t>.34)&(t<.91)
        color=mix(color,rgb(light),(.22+.62*(x<0))*rim*(.32+.68*(part==1)))
        vein_x=np.interp(t,[0,.31,.47,.64,.75,1],[0,-.02,-.02,.088,-.018,0])
        stripe=np.abs(x-vein_x)<(.072+.005*(t<.48))*(1-.55*t)
        if style=='green':
            color=mix(color,rgb(vein),stripe*np.interp(t,[0,.15,.4,.8,1],[0,.45,.96,.86,.3]))
        elif style=='sprout': color=mix(color,rgb('a8d84a'),.71*stripe)
        elif style=='amber': color=mix(color,rgb(vein),.47*stripe)
        if style=='green':
            color=mix(color,rgb('06362d'),.46*((dist<.68)&(t<.53)&~stripe))
            color=mix(color,rgb('b0ffff'),.32*(x<vein_x)*stripe*((t>.3)&(t<.72)))
            noise=np.sin(np.floor(6*u+.2)+np.floor(v*4)*6.45)
            color+=noise[...,None]*[4,7,6]
            # Broad fields of colour on either side of the central fold.
            color+=((x<0)*.08+((x>.35)&(t>.37))*.045)[...,None]*np.array([65,110,82])
            color+=((~stripe)&(t>.24))[...,None]*np.floor(2*np.sin(cuts*3.6+np.floor(4*dist)))[...,None]*[3,7,5]
        if isinstance(style,tuple):
            rib=(np.abs(np.mod(t-dist*.115+.1,.2)-.1)<.012)&(t>.22)
            if pattern=='pad': rib=(np.mod(np.arctan2(x,t-.12)*5,1)<.11)
            if pattern=='fan': rib=(np.mod(x/np.maximum(hw,.18)*3.6,1)<.14)
            if pattern=='disc': rib=(np.hypot(np.mod(x*2.2,.85)-.45,np.mod(t*3,.8)-.4)<.2)
            stripe=np.abs(x)<.053*(1-.67*t)
            color=mix(color,rgb(vein),np.where(stripe,.78,np.where(rib,.26,.035)))
            color=mix(color,rgb(edge),.35*(dist>.88))
        return surface(color*tone/100,(dist<=1.036)&(x*sign>=-.032))
    return paint

def leaf(pos,yaw,pitch,length,width,vein,style='green',tone=100,roll=0,droop=0):
    # Curved, physically connected segments with a crisp shoulder and a falling tip.
    if isinstance(style,tuple): tone=102 if tone>=100 else 88
    n=Node('Frond',pos,qmul(quat('y',yaw),quat('z',roll)))
    y=z=0
    for i,(portion,slope) in enumerate(zip((.28,.37,.35),(pitch+23,pitch-10,pitch-47-droop))):
        size=length*portion
        dy,dz=size*sin(radians(slope)),size*cos(radians(slope))
        folded(n,'Blade',y,z,dy,dz,width,16 if style=='green' else 9,
               lambda side,skew:foliage(style,vein,tone,i,side,round(skew*8)/8 if isinstance(style,tuple) else skew),
               (46,34) if style=='green' else (24,18) if isinstance(style,tuple) else (32,26))
        y+=dy
        z+=dz
    return n

@lru_cache(None)
def polished(col,style,part,side,low,high):
    def paint(_,w,h):
        u,v=axes(w,h)
        width=low*(1-v)+high*v
        f=(u-.5)/np.maximum(.001,width)+.5
        c=rgb(col)
        lift=(1.16,.8,.98,.7,1.05,.82,.78,.94)[side%8]
        line=(f<.055)|(f>.955)
        if style=='cup':
            color=mix(rgb('947051'),rgb('fff5df'),.1+.47*v+.1*lift+.16*(f<.4))
        elif style=='brilliant':
            if part==0:
                # Deep blue shoulders, pale triangular reflections leading to the culet.
                base=c*lift*np.array([.33,.82,1.04])
                glow=(1-v)**1.24*.94
                edge=np.where(f<.26,.16,-.07)+.08*(f+v<.91)
                color=mix(base*(1+edge[...,None]),rgb('e4ffff'),glow)
                color=mix(color,rgb('eaffff'),(.04+.10*(side%3==0))*line)
                color=mix(color,rgb('c9ffff'),.27*((v>.32)&(v<.63)&(f<.63)))
            elif part==1:
                color=mix(c*lift,rgb('ffffff'),.44+.26*(f>.6))
            elif part==2:
                color=mix(c*lift*np.array([.56,.91,1.12]),rgb('f3ffff'),.06+.15*v+.31*(v>f)+.18*line)
                color=mix(color,rgb('ffffff'),.53*(v>.88))
            else:
                color=mix(c,rgb('d7feff'),.21+.39*(v<.16)+.11*(side%2))
        elif style=='nugget':
            factor=(.71,.94,1.13,1.29)[part]*(1.05,.77,1.18,.84,.97,1.15)[side%6]
            tone=np.where(f+.82*v<.64,.91,1.06)
            color=c*factor*tone[...,None]
            color=mix(color,rgb('fff6c6'),.1*(f>.84)+.40*((part==2)&(v>.83))+
                      .30*((part==2)&(f>.55)&(side%2==0)))
            if part==3: color=mix(c,rgb('fff6bc'),.52+.28*(v>.56))
        else:
            tint=[.97,.89,.80][part]*lift
            color=c*tint*(.73+.32*(f>.4)+.10*(f>v))[...,None]
            color=mix(color,rgb('ffe5ff'),.16*line+.11*(f<.21)+.26*((part==0)&(v<.39)))
            if part==2: color=mix(color,rgb('ffeaff'),.17*(f+.8*v>.82))
        return surface(color,np.abs(u-.5)<.5*width+.36/w)
    return paint

@lru_cache(None)
def table(col,style,sides):
    # A single continuous octagonal/polygonal table avoids a fan of nearly
    # coplanar triangles competing at the apex as the gem turns.
    def paint(_,w,h):
        u,v=axes(w,h)
        x,z=2*u-1,1-2*v
        r=np.maximum.reduce([sin(i*2*pi/sides)*x+cos(i*2*pi/sides)*z for i in range(sides)])/cos(pi/sides)
        ice=style=='brilliant'
        gleam=(.23+.13*(v>.62)+.28*(r>.84)+.09*(x+.4*z<-.4) if ice else
               .34+.16*(v>.64)+.25*(r>.84)+.05*(x-z>.2))
        return surface(mix(rgb(col),rgb('defdff' if ice else 'fff2bb'),gleam),r<=1.018)
    return paint

def cut(title,pos,col,rings,sides,style,tilt=0,yaw=0):
    # Horizontal polygon sections. Join neighbouring edges with ruled facets.
    n=Node(title,pos,qmul(quat('z',tilt),quat('y',yaw)))
    if style in ('brilliant','nugget') and rings[-1][1]==0:
        height,r=rings[-2]
        n.add(plane('Table',(0,height,0),quat('x',-90),2*r+.028,2*r+.028,table(col,style,sides),(88,88)))
        rings=rings[:-1]
    for i in range(sides):
        a=i*360/sides
        turn=quat('y',a)
        s,c=sin(radians(a)),cos(radians(a))
        for j,((y0,r0),(y1,r1)) in enumerate(zip(rings,rings[1:])):
            z0,z1=r0*cos(pi/sides),r1*cos(pi/sides)
            width=2*max(r0,r1)*sin(pi/sides)
            run=hypot(y1-y0,z1-z0)
            angle=degrees(atan2(z1-z0,y1-y0))
            brush=polished(col,style,j,i,round(r0/max(r0,r1),3),round(r1/max(r0,r1),3))
            n.add(plane('Plane',(s*(z0+z1)/2,(y0+y1)/2,c*(z0+z1)/2),qmul(turn,quat('x',angle)),
                        width+.034,run+.028,brush,(24,22) if title=='Geode' else (40,36) if style=='prism' else
                        (96,76 if run>1 else 12) if style in ('brilliant','nugget') else (64,48)))
    return n

@lru_cache(None)
def porcelain(section,shade,sign,skew):
    def paint(_,w,h):
        u,v=axes(w,h)
        x=sign*.5+(u-.5)*(1+abs(skew))-skew*(v-.5)
        t=(0,.42,.76)[section]+(.42,.34,.24)[section]*v
        half=np.interp(t,[0,.25,.42,.64,.76,.95,1],[.27,.72,.94,1,.74,.20,.018])
        q=x/half
        edge=np.abs(q)
        # Sun on the upper edge, amber in the overlap, cool bounce light in the bowl.
        warm=np.where(q>0,.09,-.09)+np.where(q>1.85*t-1,.05,-.035)
        light=np.clip(.09+t+.13*(t>.56)+warm-.24*(edge>.87),0,1)
        color=mix(rgb('936844'),rgb('fff3df'),light*.93+.03)
        color=mix(color,rgb('b9edfc'),.66*(1-t)*(1-edge)*(section!=2))
        color=mix(color,rgb('fffdf0'),.83*((edge>.68)&(edge<.89)&(t>.32)))
        color=mix(color,rgb('fffaf1'),.24*((q<.09)&(t>.63))+.33*(t>.9))
        color=mix(color,rgb('b59572'),.37*(q<-.91))
        return surface(color*shade/119,(edge<1.04)&(x*sign>=-.03))
    return paint

def petal(yaw,angle,length,width,shade):
    petal=Node('Petal',(0,0,0),quat('y',yaw))
    y,z=0,.2
    for i,portion in enumerate((.42,.34,.24)):
        slope=angle+(10,-8,10)[i]
        dy,dz=length*portion*sin(radians(slope)),length*portion*cos(radians(slope))
        folded(petal,'Silk',y,z,dy,dz,width,19,
               lambda side,skew:porcelain(i,shade,side,skew),(60,48))
        y+=dy
        z+=dz
    return petal

def shoot(stage):
    height=(2.1,3.1)[stage]
    stem=twig((0,.14,0),(0,height,0),1.1+.2*stage,'397140')
    return [stem,leaf((0,height-.35,0),-72,40,3.9+stage*.65,2.6+stage,'87c34b','sprout',100,-13),
            leaf((0,height-.6,0),107,47,4.45+stage,3.2+.7*stage,'adce57','sprout',115,8)]

def bloom(spec,stage):
    if stage<=1: return shoot(stage)
    k=(0,0,.37,.5,.61,.73,.87,1)[stage]
    bark=['327048','316144','37573a','655030','714630','754332'][stage-2]
    vein='15dbe6' if spec.color=='2bd9f5' else spec.color
    def point(x,y,z): return x*k,.818*y*k,z*k
    trunk=[point(-1.3,.5,0),point(-1,6.3,0),point(.45,8.1,0),point(.5,14,0),point(-.45,15,0),point(0,20.3,0)]
    p=[twig(a,b,(3.2-.21*i)*k,bark) for i,(a,b) in enumerate(zip(trunk,trunk[1:]))]
    for i,(heading,base,side,rise,pitch,length,width,roll,shade) in enumerate((
        (-47,4.4,4.6,6.1,22,17.5,15.8,-18,118),(65,6.4,4.5,2.9,11,14.4,13.2,15,111),
        (76,11.1,4.2,2.4,31,16,14.7,27,118),(-112,13.3,3.9,3.5,32,16.6,14.9,-23,109),
        (141,4,1.2,1.4,44,16.5,12,11,83),(38,2.6,1.7,1.3,13,8.7,7.5,17,110),
        (-138,5,1.1,1.4,44,14.9,12,-3,71))):
        if i>=(0,0,3,4,5,6,7,7)[stage]: break
        group=Node('Fork',(0,0,0),quat('y',heading))
        a=point(0,base,.05)
        b=point(0,base+rise*.54,side*.87)
        c=point(0,base+rise,side)
        group.add(twig(a,b,2.2*k,bark),twig(b,c,1.9*k,bark),
                  leaf(c,0,pitch+(7-stage)*3,k*length,width*k,vein,'green',shade,roll,9))
        p.append(group)
    if stage==2:
        p.append(leaf(point(0,14.6,0),-32,49,11.4*k,9.7*k,vein,'green',111,-21))
        return p
    # Veined sepals point upwards around a closed bud and fold down as the flower opens.
    for i in range(5):
        p.append(leaf(point(0,17.4,0),i*72+7,73-(stage-3)*13,7.8*k,6.5*k,vein,'green',85,-5))
    if stage==3: return p
    center=point(0,19.7,0)
    petals=Node('Corolla',center,quat('x',(stage-4)*4.6))
    for i,yaw in enumerate((37,92,155,209,269,323)):
        opened=(37,32,38,39,31,36)[i]
        a=opened+(78-opened)*(1,.51,.23,0)[stage-4]
        length=(10.4,12,13.5,15.1)[stage-4]*(1 if i not in (5,0) else .85)
        width=(7.4,10.1,12.6,14.8)[stage-4]*k
        if i in (5,0): width*=.8
        petals.add(petal(yaw,a,length*k,width,(109,116,111,108)[i%4]))
    if stage>=5:
        # Nest the point behind a folded lip, including at the top of its animation.
        petals.add(petal(2,40,7.3*k,7.5*k,109))
    petals.add(cut('Throat',(0,0,0),'f4daae',[(-1.3*k,.7*k),
                   (3.9*k,(2.22,3.8,5.1,6.8)[stage-4]),(.04*k,0)],8,'cup',0,15))
    p.append(petals)
    for yaw in (46,-75,151):
        p.append(leaf(point(0,11.5,0),yaw,44,8.65*k,6.5*k,vein,'green',79,-7))

    if stage>=5:
        r=(2.25,4,5.9)[stage-5]
        center_y=(7.45,7.6,7.85)[stage-5]*k+center[1]
        p.append(cut('Heart',(0,center_y,1.45*k),spec.color,
                     [(-r*1.23,0),(0,r),(.05*r,r),(.51*r,.48*r),(.55*r,0)],8,'brilliant',0,3))
    return p

def grain(spec,stage):
    if stage<2: return shoot(stage)
    k=(0,0,.27,.4,.62,.79,.9,1)[stage]
    dry=stage>=5
    wood='b97621' if dry else '698336'
    hue='ffc64e' if dry else '9aad40'
    style='amber' if dry else 'sprout'
    p=[]
    # One compact, rough gold cap with a high polished table.
    branch=Node('Ear')
    branch.add(twig((0,.4,0),(0,21.2*k,0),2.25*k,wood))
    for i,(heading,h,yaw,l,w) in enumerate([(-68,3.5,30,10,4),(68,5.4,46,13,5.1),
            (-86,9.8,34,13,5.3),(64,13.4,29,11.8,5.2),(158,8,47,15,5.4),
            (-146,15,40,12.1,4.5),(7,4,27,9,3.5),(-26,13,33,9,4.2),
            (-99,16,44,12,5.6),(95,18,47,13,5.8),(-29,18,36,8,5)]):
        branch.add(leaf((0,h*k,0),heading,yaw,l*k,w*k,hue,style,100+(i%3)*5,10 if i%2 else -15))
    for i in range(6):
        angle=i*60+20
        offset=4.2+1.4*(i%2)
        mid=Node('Shoot',(0,0,0),quat('y',angle))
        mid.add(twig((0,.4,2*k),(0,16*k,offset*k),1.45*k,wood))
        mid.add(leaf((0,15*k,offset*k),0,46,11*k,4.9*k,hue,style,106,-7))
        mid.add(leaf((0,7*k,offset*.6*k),(-1)**i*35,48,12*k,4.7*k,hue,style,85,-9))
        branch.add(mid)
    if stage>=4:
        r=(1.85,3.9,5.4,6.8)[stage-4]
        cap=spec.color if stage>5 else ('9bb14a' if stage==4 else 'd49b30')
        branch.add(twig((0,19*k,0),(0,24.5*k,0),2.3*k,wood))
        branch.add(cut('Nugget',(-.16*r,24.75*k,0),cap,[(-.58*r,.42*r),(-.25*r,.82*r),
                   (.11*r,.9*r),(.62*r,.54*r),(.62*r,0)],5,'nugget',-12,16))
        branch.add(cut('Shoulder',(.48*r,23.9*k,.31*r),cap,[(-.46*r,.21*r),(-.21*r,.53*r),
                   (.12*r,.51*r),(.36*r,.29*r),(.36*r,0)],5,'nugget',21,-17))
        branch.add(cut('Chip',(-.32*r,23.95*k,.56*r),cap,[(-.32*r,.18*r),(-.17*r,.42*r),
                   (.15*r,.45*r),(.37*r,.24*r),(.37*r,0)],4,'nugget',-21,27))
    p.append(branch)
    return p

def trellis(spec,stage):
    # Half-width end posts meet the next trellis when it shares this row.
    p=[]
    def beam(x,y,z,w,h,d,col):
        return Box('Timber',(x,y,z),size=(w,h,d),paint={face:wood(col,i) for i,face in
               enumerate(('front','left','right','top','back','bottom'))})
    p.append(beam(0,26.9,-2.6,32,2.35,2.8,'714333'))
    for s in (-1,1):
        x=s*14.75
        p.extend([beam(x,15,-2.6,2.5,30,4,'623d2b'),beam(x,1.6,-2.6,2.53,3.2,5.8,'514954'),
                  beam(x,26.8,-.82,2.6,2.7,1.9,'84543c'),beam(x,26.8,.14,.7,.7,.35,'372631'),
                  beam(x,29.83,-2.6,2.5,.52,4.1,'9b6542')])
    # The runner winds in front of and behind the rail, then descends in an S bend.
    points=[(-11.6,.1,-1.2),(-11.4,4.1,0),(-9.4,6.2,1),(-10.2,9.1,1),(-12.9,12.2,.6),
        (-12.4,15.2,.4),(-10,17.1,.4),(-8,19.5,.4),(-9.8,22.5,0),(-10.3,25.5,-.1),(-8.5,28.5,-1.25),
        (-6.1,29,-3.25),(-3.1,27.2,-4.3),(-1.5,25.1,-2.1),(1.3,25,0),(3,27.7,.5),
        (6.3,29.3,-1.9),(9,28.1,-3.7),(9.8,24.3,-3.2),(8.2,21.4,-.8),
        (9.3,18.65,.5),(12.25,17.8,.3),(12.7,15.4,.6),(10,13.3,1.2),(8.7,10.4,.3),
        (10,7.7,-1.75),(12.2,5.55,-.4)]
    end=(3,6,10,15,21,24,26,26)[stage]
    for i,(a,b) in enumerate(zip(points,points[1:])):
        if i>=end: break
        p.append(twig(a,b,1.9 if i<21 else 1.55,('445523','56622c','647230','546729')[i%4]))
    for i,yaw,angle,roll,size,tone in [(1,89,14,20,6,78),(3,-74,12,-31,5,83),(5,82,-19,31,6.2,85),
            (8,-97,13,26,5.3,108),(10,51,-18,-25,5.8,110),(12,-31,2,12,5.3,105),(14,-69,9,32,5.7,98),
            (16,47,-38,-18,7.2,109),(19,91,12,-28,6.1,110),(21,-51,-24,40,5.3,95),
            (24,74,8,-38,6.7,87),(10,-42,-26,28,6.9,118),(15,62,-36,15,7.5,117)]:
        if i>end: continue
        size*=1.29 if i in (1,5,12,14,16,21,24) else 1.1
        p.append(leaf(points[i],yaw,angle,size,size*.93,'71812f','olive',tone,roll,14))
    if stage>=4:
        p.append(leaf(points[7],69,-27,11,9.5,'657932','olive',72,37,20))
    if stage>=6:
        p.append(twig(points[3],(-5,7.4,-2.8),1.06,'394e29'))
        p.append(twig((-5,7.4,-2.8),(-2,10.8,-2.6),.89,'405827'))
    if stage<4: return p
    k=(.45,.62,.79,1)[stage-4]
    p.append(twig((-.8,26,-1.9),(-.55*k,23.4,2.3),1.15,'697028'))
    # A compact raceme of distinct double-terminated points, with the brightest crystal at the bottom.
    group=Node('Crystal',(0,23.4,0))
    group.add(twig((-.55*k,0,2.3),(-4.85*k,-1.98*k,2.3+.8*k),.72,'535622'),
              twig((-.55*k,0,2.3),(4*k,-1.95*k,2.3+.7*k),.72,'535622'),
              twig((-.55*k,0,2.3),(-.25*k,-2.4*k,2.3+3.3*k),.72,'535622'))
    unripe=bytes((rgb(spec.color)*.68+rgb('899956')*.32).astype('uint8')).hex()
    for j,(x,y,z,r,h,tilt) in enumerate([(-.5,22.35,2.25,2.4,3.25,2),(-4.56,19.45,3.1,2.34,2.88,-13),
            (3.85,19.2,3,2.48,3.03,11),(-.38,19.05,5.64,2.74,3.65,1),
            (-2.38,16.3,3.61,2.19,3.2,-6),(1.87,15.65,4.18,2.19,3.24,7),(-.17,12.56,3.3,1.99,3.64,0)]):
        if j>=(3,4,6,7)[stage-4]: break
        col=('6f903a','83ab46',unripe,spec.color)[stage-4]
        if stage==7 and spec.color=='9e4ac8':
            col=('7632ac','7024b8','953dd4','a449e6','812dc1','a238e0','b14ff0')[j]
        r*=k*1.08
        h*=k
        group.add(cut('Shard',(x*k,(y-23.4)*k,2.3+(z-2.3)*k),col,[(-1.17*h,0),(-.4*h,r),(.29*h,r),(.92*h,0)],
                      5,'prism',tilt,11*j))
    p.append(group)
    return p

def native_faces(nodes):
    # The common preview renderer lays out rectangles as a single front face.
    # Export those surfaces as the same double-sided quads used by native plants.
    for node in nodes:
        shape=node['shape']
        if shape['type']=='box' and shape['doubleSided'] and set(shape['textureLayout'])=={'front'}:
            shape['type']='quad'
            size=shape['settings']['size']
            shape['offset']['z']=size.pop('z')*shape['stretch']['z']*.5
            shape['stretch']['z']=1
            shape['settings']['normal']='+Z'
        native_faces(node['children'])

def sprig(spec,stage):
    if spec.shape=='Vine': return trellis(spec,stage)
    if spec.shape=='Grain': return grain(spec,stage)
    return bloom(spec,stage)


@lru_cache(None)
def loam(seed,accent,wet=False,fed=False):
    def paint(face,w,h,positions):
        u,v=axes(w,h)
        rng=np.random.default_rng(seed+13*w+41*h+sum(map(ord,face)))
        # Layer small irregular flecks over low-contrast patches of loam.
        a=rng.uniform(-.18,.25,((h+2)//3,(w+3)//4))
        tone=.84+.24*v+a.repeat(3,0).repeat(4,1)[:h,:w]+rng.uniform(-.08,.08,(h,w))
        if face=='top':
            tone=.95*tone+.13*(u<.18)+.09*(v>.78)-.14*(v<.16)
            color=rgb('493038' if wet else '73412f')*tone[...,None]
            if wet:
                color+=rgb('506477')*(.24*((u>.36)&(v<.22)&(tone>1.04)))[...,None]
            if fed:
                color[rng.random((h,w))<.034]=rgb('d0995a')
            if accent:
                x,y=rng.integers(1,w-2),rng.integers(1,h-2)
                color[y,x:x+2]=rgb(accent)*.87
                color[y+1,x+1]=rgb(accent)*.54
        else:
            color=rgb('35212a' if wet else '482624')*tone[...,None]
        return surface(color,u>0)
    # Different sides of the same box receive independent paint.
    paint.spatial=True
    return paint

def soil(tint,wet=False,fed=False):
    # Vary the width and height of clods so a planted row has a broken, dark silhouette.
    chunks=[Box('Bed',(0,15.2,0),size=(32,30.4,32),paint=loam(34,'',wet,fed))]
    for row,edges in enumerate(((-16,-9,-1,6,16),(-16,-6,3,9,16),(-16,-9,1,7,16),(-16,-5,3,8,16))):
        for i,(a,b) in enumerate(zip(edges,edges[1:])):
            j=4*row+i
            rise=(.56,1.2,1.59,1.03,.84)[(j*3+row*2+i//2)%5]
            if j in (5,10): rise=1.6
            chunks.append(Box('Clod',((a+b)/2,30.3+rise*.5,8*row-12),
                          size=(b-a-.36,rise+.2,7.67),paint=loam(j,tint if j in (2,4,11,13) else '',wet,fed)))
    return chunks
