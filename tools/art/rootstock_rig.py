"""Hytale attachment sockets and animation families for Rootstock's authored equipment."""
from infinite_art.model import Node,quat,qmul

ANIMATIONS={'Sword':'Sword','Dagger':'Daggers','Axe':'Hatchet','Pickaxe':'Pickaxe','Hoe':'Hoe',
    'Shovel':'Shovel','Spear':'Spear','Scythe':'Sword','Sickle':'Hatchet','Bow':'Bow',
    'Crossbow':'Crossbow','Shears':'Shears','Staff':'Staff','Watering_Can':'Watering_Can',
    'Fishing_Rod':'Rootstock_Fishing'}
TRACKS={'R-Attachment','L-Attachment','Origin_Item','Origin_Projectile',
        'Bow-Top','Bow-Bot','Bow-Top2','Bow-Bot2','Rope-Top','Rope-Bot','ARROW-PLACEHOLDER'}

# Models are authored face-on for inventory icons. On the arm, +Y runs up the grip
# and +Z is the cutting edge. Distances on the player rig are 64 units per metre.
# length scale, yaw, local hand shift, projectile socket measured from grip
HAND={
  'Sword':(1.58,-90,(0,2,0),(0,68,0)),
  'Dagger':(1.5,-90,(0,2,0),(0,36,0)),
  'Pickaxe':(1.48,-90,(0,8,0),(0,36,21)),
  'Axe':(1.55,-90,(0,6,0),(0,36,20)),
  'Shovel':(1.84,0,(0,10,0),(0,73,0)),
  'Hoe':(1.6,90,(0,9,0),(0,40,16)),
  'Shears':(1.08,-90,(0,1,0),(0,36,5.5)),
  'Sickle':(1.43,90,(0,6,0),(0,33,18)),
  'Scythe':(1.85,90,(0,8,0),(0,43,36)),
  'Spear':(2,0,(0,0,0),(0,104,0)),
  'Bow':(1.0,0,(0,0,0),(0,36,-6)),
  'Crossbow':(1.0,0,(0,0,0),(0,11,30)),
  'Staff':(1.67,0,(0,0,0),(0,78,0)),
  'Watering_Can':(1.56,0,(0,0,20.28),(0,8,54)),
  'Fishing_Rod':(1.65,0,(0,0,0),(0,105.6,15.9225)),
}
def vector(t):return dict(zip('xyz',t))
def group(name,xyz,children,piece=False,yaw=0):
    return dict(name=name,position=vector(xyz),orientation=dict(zip('xyzw',quat('y',yaw))),
        shape=dict(type='none',offset=vector((0,0,0)),stretch=vector((1,1,1)),settings=dict(isPiece=piece),
                   unwrapMode='custom',visible=True,doubleSided=False,shadingMode='flat'),children=children)
def scale(node,k):
    for v in [node['position'],node['shape']['offset'],node['shape']['stretch']]:
        for a in v:v[a]=round(v[a]*k,5)
    if node['shape']['type']=='none': node['shape']['stretch']=vector((1,1,1))
    for c in node['children']:scale(c,k)
def bind(doc,kind):
    doc['format']='character'
    nodes=doc['nodes']
    if kind not in HAND:
        # Socket position is only used for the free-standing item. All child positions
        # are relative to the corresponding player's body segment when equipped.
        for n in nodes:
            n['shape']['settings']['isPiece']=True
            n['shape']['stretch']=vector((1,1,1))
        return
    size,yaw,offset,muzzle=HAND[kind]
    for n in nodes:scale(n,size)
    center=tuple(round(a-b,4) for a,b in zip(offset,muzzle))
    origin=group('Origin_Item',center,nodes,yaw=yaw)
    projectile=group('Origin_Projectile',muzzle,[origin],True)
    hand='L-Attachment' if kind=='Bow' else 'R-Attachment'
    doc['nodes']=[group(hand,(0,0,0),[projectile],True)]
    def visit(node):
        yield node
        for child in node['children']:yield from visit(child)
    for i,node in enumerate(visit(doc['nodes'][0]),1):
        node['id']=str(i)
        if node['name']=='ARROW-PLACEHOLDER':node['shape']['visible']=False
