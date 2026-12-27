"""Inspect the exported crop assets, their field scale and the actual animation keys."""
from bisect import bisect_right
from functools import lru_cache
import json
import math
import subprocess
from pathlib import Path
import sys
import numpy as np
from PIL import Image
from rootstock_catalog import RES, TIERS, crop
from infinite_art.render import render_preview, _camera, _faces, _raster, _light
from infinite_art.model import Box, Model, Placed, face_corners, face_size, qmatrix

COMMON=RES/'Common'

def vector(a):
    return np.array([a.get(k,0) for k in 'xyz'])

def rotation(a):
    q=[a[k] for k in 'xyzw']
    return qmatrix(np.asarray(q)/math.hypot(*q))

def asset(name,stage):
    """Read the shipped state, UVs, boxes and quads, without calling the crop designer."""
    blocks={'soil':'Rootstock_Prudentium_Farmland','bench':'Rootstock_Grafting_Bench'}
    key=blocks.get(name,crop(name))
    block=json.loads((RES/'Server/Item/Items/Infinite/Rootstock'/(key+'.json')).read_text())['BlockType']
    if name not in blocks:
        state='Stage'+str(stage) if stage!=7 else 'RipeDefault'
        block=block['State']['Definitions'][state]
    return read_mesh(block['CustomModel'],block['CustomModelTexture'][0]['Texture'],block.get('CustomModelAnimation'))

def read_mesh(path,texture,clip=None):
    mesh=Model([])
    doc=json.loads((COMMON/path).read_text())
    with Image.open(COMMON/texture) as atlas:
        mesh.texture=np.asarray(atlas.convert('RGBA'))/255
    moving=[]
    names=set()
    def walk(node,origin,basis,animated=False):
        assert node['name'] not in names and len(names)<255,(path,node['name'])
        names.add(node['name'])
        center=origin+basis@vector(node['position'])
        transform=basis@rotation(node['orientation'])
        if node['name']=='Motion':
            mesh.pivot=center
            animated=True
        shape=node['shape']
        if shape['type']!='none' and shape['visible']:
            size=vector(shape['settings']['size']).astype(int)
            extent=size*vector(shape['stretch'])
            box=Box(node['name'],double_sided=shape['doubleSided'],shading=shape['shadingMode'])
            offset=vector(shape['offset'])
            for side,uv in shape['textureLayout'].items():
                assert uv['angle']==0 and not any(uv['mirror'].values())
                pts=center+(face_corners(extent,side)+offset)@transform.T
                x,y=uv['offset']['x'],uv['offset']['y']
                w,h=face_size(size,side)
                assert 0<=x<=mesh.texture.shape[1]-w and 0<=y<=mesh.texture.shape[0]-h
                face=Placed(box,side,x,y,w,h,pts)
                mesh.placed.append(face)
                if animated: moving.append((face,pts))
        for child in node['children']: walk(child,center,transform,animated)
    for root in doc['nodes']: walk(root,np.zeros(3),np.eye(3))
    return mesh,moving,json.loads((COMMON/clip).read_text()) if clip else None

def gear(dest):
    """Orthographic comparison of exported equipment. Pose the four armor slots on a neutral stand."""
    from infinite_art.model import quat
    def sheet(armor):
        samples=2
        w,h=1500*samples,(510 if armor else 735)*samples
        depth=np.full((h,w),-np.inf)
        alpha=np.zeros((h,w))
        rgb=np.empty((h,w,3))
        rgb[:]=np.linspace([.065,.07,.12],[.15,.16,.22],h)[:,None,:]
        for i,tier in enumerate(TIERS):
            for row,kind in enumerate(('Greaves','Cuirass','Gauntlets','Helm') if armor else ('Sword','Pickaxe','Axe')):
                name='Rootstock_'+tier+'_'+kind
                item=json.loads((RES/'Server/Item/Items/Infinite/Rootstock'/(name+'.json')).read_text())
                mesh=read_mesh(item['Model'],item['Texture'])[0]
                tex=mesh.texture
                th,tw=tex.shape[:2]
                view=_camera(-20,7 if armor else 10)
                if armor:
                    origin=np.array([(0,0,0),(0,46,-5),(0,24,0),(0,80,0)][row])
                    for face in mesh.placed:
                        side=np.sign(face.corners[:,0].mean()) if kind=='Gauntlets' else 0
                        face.corners+=origin+[12*side,0,0]
                    scale=3.25*samples
                    cx,cy=w*(i+.5)/len(TIERS),h-31*samples-16*scale
                else:
                    view=view@qmatrix(quat('z',-34))@qmatrix(quat('y',90))
                    pts=(np.concatenate([p.corners for p in mesh.placed])-[0,16,0])@view.T
                    middle=(pts.min(axis=0)+pts.max(axis=0))/2
                    scale=2.85*samples
                    cx=w*(i+.5)/len(TIERS)-middle[0]*scale
                    cy=h*(row+.5)/3+middle[1]*scale
                for p,a,normal in _faces(mesh,view):
                    if normal[2]<=0: continue
                    sx=cx+scale*a[:,0]
                    sy=cy-scale*a[:,1]
                    assert min(sx)>=w*i/len(TIERS) and max(sx)<w*(i+1)/len(TIERS) and min(sy)>=0 and max(sy)<h, name
                    uv=np.array([[p.x,p.y],[p.x+p.w,p.y],[p.x+p.w,p.y+p.h],[p.x,p.y+p.h]],float)
                    light=1 if p.box.shading=='fullbright' else _light(normal)
                    for tri in ((0,1,2),(0,2,3)):
                        _raster(tri,sx,sy,a[:,2],uv,tex,tw,th,light,rgb,alpha,depth)
        out=rgb.reshape(h//samples,samples,w//samples,samples,3).mean(axis=(1,3))
        Image.fromarray(np.uint8(np.clip(out*255,0,255))).save(dest/('ArmorProgression.png' if armor else 'ToolProgression.png'))
    sheet(True)
    sheet(False)

def check_depth(key,mesh):
    # Check the exported positions, including the final component rotations
    # and rounded JSON dimensions. Two overlapping, parallel faces at the same
    # depth render in a different order as the player turns.
    from infinite_art.model import _outward, _shared_polygon, _polygon_area_3d
    opaque=[(p.box.name,p.corners) for p in mesh.placed if not p.box.double_sided]
    if not opaque: return
    normals=np.array([_outward(pts) for _,pts in opaque])
    offsets=np.array([n@pts[0] for n,(_,pts) in zip(normals,opaque)])
    for i,(name,pts) in enumerate(opaque):
        n=normals[i]
        near=(normals[i+1:]@n>.9999999)&(np.abs(offsets[i+1:]-offsets[i])<.019)
        for j in np.flatnonzero(near)+i+1:
            other,quad=opaque[j]
            shared=_shared_polygon(pts,quad,n)
            if len(shared)>=3:
                assert _polygon_area_3d(shared,n)<.045,(key,name,other)

def check_crops():
    # Keep the agreed silhouettes at block scale, independent of preview camera zoom.
    from rootstock_catalog import CROPS
    sizes={}
    for name in CROPS:
        last=0
        for stage in range(8):
            mesh,moving,clip=asset(name,stage)
            check_depth((name,stage),mesh)
            assert bool(clip)==bool(moving)==(stage>=5),(name,stage)
            if clip:
                assert clip['duration']>0 and clip['nodeAnimations']['Motion']['orientation']
            if name not in ('Diamond','Gold','Amethyst'): continue
            points=np.concatenate([p.corners for p in mesh.placed])
            span=np.ptp(points,axis=0)
            if name!='Amethyst': assert span[1]>last,(name,stage)
            last=span[1]
            if name=='Diamond':
                petals=[p.corners for p in mesh.placed if p.box.name.startswith('Silk')]
                assert bool(petals)==(stage>=4),stage
            if stage<7: continue
            sizes[name]=np.round(span,1)
            if name=='Diamond':
                assert sum(p.box.name.startswith('Table') for p in mesh.placed)==1
                flower=np.ptp(np.concatenate(petals),axis=0)
                assert span[0]>=32 and flower[0]>=.65*span[0] and flower[2]>=.65*span[2]
                gem=np.concatenate([p.corners for p,_ in moving])
                assert np.ptp(gem,axis=0)[0]>=.38*flower[0]
                assert abs(gem[:,0].mean())<1 and gem[:,1].min()>16
            if name=='Amethyst':
                assert len([p for p,_ in moving if p.box.name.startswith('Plane')])==7*5*3
                assert abs(span[0]-32)<.5
            if name=='Gold':
                assert sum(p.box.name.startswith('Table') for p in mesh.placed)==3
                head=np.concatenate([p.corners for p in mesh.placed if p.box.name.startswith('Plane')])
                assert head[:,1].min()>19 and span[0]>22
    folder=RES/'Server/Item/Items/Infinite/Rootstock'
    gear=[p.stem for pattern in ('*_Gauntlets.json','*_Helm.json','*_Scythe.json') for p in folder.glob(pattern)]
    for name in gear+['Rootstock_Record_Player']:
        doc=json.loads((folder/(name+'.json')).read_text())
        if 'BlockType' in doc:
            b=doc['BlockType']
            mesh=read_mesh(b['CustomModel'],b['CustomModelTexture'][0]['Texture'])[0]
        else: mesh=read_mesh(doc['Model'],doc['Texture'])[0]
        check_depth(name,mesh)
        if name.endswith('_Helm'):
            hood=np.concatenate([p.corners for p in mesh.placed if p.box.name.startswith('Hood')])
            assert np.all(hood.min(axis=0)<np.array([-15,2,-15])) and np.all(hood.max(axis=0)>np.array([15,25,13])),name
            chin=np.concatenate([p.corners for p in mesh.placed if p.box.name.startswith('Chin')])
            assert chin[:,1].min()<1 and chin[:,2].max()>15,name
    print('Verified',len(CROPS),'crops in all eight stages. Mature bounds in Hytale units',sizes)

def animate(dest):
    mesh,moving,clip=asset('Amethyst',7)
    assert moving and clip
    track=clip['nodeAnimations']['Motion']['orientation']
    frames=clip['duration']
    ticks=[k['time'] for k in track]+[frames]
    with subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','rgb24','-s','512x512',
                           '-r','30','-i','-','-c:v','libx264','-crf','16','-pix_fmt','yuv420p',
                           '-movflags','+faststart',str(dest/'Amethyst.mp4')],stdin=subprocess.PIPE) as proc:
        for i in range(frames):
            j=bisect_right(ticks,i)-1
            t=(i-ticks[j])/(ticks[j+1]-ticks[j])
            a,b=track[j]['delta'],track[(j+1)%len(track)]['delta']
            basis=rotation({k:a[k]+(b[k]-a[k])*t for k in 'xyzw'})
            for face,points in moving:
                face.corners=(points-mesh.pivot)@basis.T+mesh.pivot
            frame=render_preview(mesh,512,-12,10,margin=.045,background='#1d2032',supersample=2)
            proc.stdin.write(frame.convert('RGB').tobytes())
        proc.stdin.close()
        if proc.wait()!=0: raise RuntimeError('ffmpeg failed')

def distances(dest):
    """Show a row at screen pixel density for a 1280x720, 90 degree horizontal view."""
    @lru_cache(None)
    def placed(name,stage):
        mesh=asset(name,stage)[0]
        return mesh,_faces(mesh,np.eye(3))

    def scene(distance,width=400,height=272,samples=2,mode='field'):
        h,w=height*samples,width*samples
        rgb=np.zeros((h,w,3))
        rgb[:]=np.linspace([.25,.39,.46],[.82,.79,.6],h)[:,None,:]
        alpha=np.zeros((h,w))
        depth=np.full((h,w),-np.inf)
        yaw,elevation,focal=-9,1.15,640
        if mode=='growth': yaw,elevation,focal=-22,1.73,1200
        if mode=='farm': yaw,elevation,focal=-19,1.32,1210
        if mode=='creatures': yaw,elevation,focal=-9,2.65,1160
        view=_camera(yaw,math.degrees(math.atan2(elevation,distance)))
        def draw(name,stage,x,y,z,turn=0):
            mesh,faces=placed(name,stage)
            tex=mesh.texture
            th,tw=tex.shape[:2]
            offset=np.array([x,y,z])@view.T
            basis=view@_camera(turn,0)
            for p,pts,normal in faces:
                a=pts@basis.T/32+offset
                a[:,2]-=math.hypot(distance,elevation)
                if a[:,2].max()>-.12: continue
                scale=(focal*samples)/-a[:,2]
                sx=w/2+scale*a[:,0]
                sy=h/2-scale*a[:,1]
                if sx.min()>w or sx.max()<0 or sy.min()>h or sy.max()<0: continue
                area=(sx[1]-sx[0])*(sy[3]-sy[0])-(sx[3]-sx[0])*(sy[1]-sy[0])
                if area<=0 and not p.box.double_sided: continue
                uv=np.array([[p.x,p.y],[p.x+p.w,p.y],[p.x+p.w,p.y+p.h],[p.x,p.y+p.h]],float)
                light=1 if p.box.shading=='fullbright' else _light(basis@normal)
                for tri in ((0,1,2),(0,2,3)):
                    _raster(tri,sx,sy,a[:,2],uv,tex,tw,th,light,rgb,alpha,depth)
        if mode=='creatures':
            # Fixed scale on two tiers. Use the same crop keys the test garden has saved.
            for row,names in enumerate((('Jellyfish','Squid','Turtle','Slime','Lobber','Creeper','Phantom'),
                                        ('Breeze','Blaze','Ghast','Enderman','Wither_Skeleton','Burnt_Knight','Skeleton'))):
                for i,name in enumerate(names):
                    x,y,z=i-3,row*.82-.51,.55-1.35*row
                    draw('soil',0,x,y-1,z)
                    draw(name,7,x,y,z)
        elif mode=='farm':
            for z in range(-4,2):
                for x in range(-6,5):
                    draw('soil',0,x,-1,z,90*((x*3+z)%4))
                    if z==-2 and x>=-1: draw('Amethyst',7 if x%4!=3 else 6,x,0,z)
                    elif z<0 and x<-1: draw('Gold',7,x,0,z,90*((x+z)%4))
                    elif z==0 and x==-1: draw('bench',0,x,0,z)
                    elif z==1 and -3<=x<=2: draw('Diamond',(0,2,3,4,6,7)[x+3],x,0,z)
                    elif z==-1 and x>2: draw('Diamond',6,x,0,z)
        elif mode=='growth':
            for x in range(8):
                draw('soil',0,x-4,-1,0,x%4*90)
                draw('Diamond',x,x-4,0,0)
        else:
            for z in range(-3,min(distance,5)):
                for x in range(-5,6):
                    draw('soil',0,x,-1,z)
                    if z==0: draw('Amethyst',7 if x%3==0 else 6 if x%3==1 else 5,x,0,z)
                    elif z==-2: draw('Gold',7,x,0,z,x%4*90)
                    elif z==1: draw('Diamond',2+abs(x)%3,x,0,z,x%4*90)
        return rgb.reshape(height,samples,width,samples,3).mean(axis=(1,3))

    def save(image,name):
        Image.fromarray(np.uint8(np.clip(image*255,0,255))).save(dest/(name+'.png'))

    save(scene(6.8,1416,580,2,'creatures'),'CreatureField')
    save(scene(7.0,1420,410,2,'growth'),'DiamondGrowth')
    save(scene(5.9,1360,603,2,'farm'),'RootstockField')
    panels=[scene(d) for d in (3,6,10)]
    gutter=np.full((272,4,3),.12)
    save(np.concatenate([panels[0],gutter,panels[1],gutter,panels[2]],axis=1),'AmethystField')
    for name in ('Diamond','Gold','Amethyst'):
        mesh=placed(name,7)[0]
        for suffix,yaw,size in [('',-10,620),('Side',-55,520)]:
            render_preview(mesh,size,yaw,11,margin=.018,background='#242435',supersample=3).save(dest/(name+suffix+'.png'))
        if name=='Amethyst':
            for size in (128,64,32):
                render_preview(mesh,size,-10,11,margin=.018,background='#242435',supersample=4).save(dest/f'Trellis{size}.png')

if __name__=='__main__':
    path=Path(sys.argv[1])
    path.mkdir(parents=True,exist_ok=True)
    if '--check' in sys.argv: check_crops()
    elif '--field' in sys.argv: distances(path)
    elif '--gear' in sys.argv: gear(path)
    else: animate(path)
