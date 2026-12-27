"""Animate actual joints of the prop. All keys are deltas from its rest transform."""
from math import sin, pi
from infinite_art import anim
from infinite_art.model import Node, quat, qmul, write_json
from rootstock_catalog import RES, CROPS

def pivot(nodes, labels, xyz, joint='Motion'):
    moving=[n for n in nodes if n.name in labels]
    static=[n for n in nodes if n.name not in labels]
    if not moving: raise ValueError(labels)
    for n in moving: n.pos=tuple(v-b for v,b in zip(n.pos,xyz))
    return static+[Node(joint,xyz,children=moving)]

def wave(frames,angle=0,rise=0,axis='z',spin=False):
    keys=[]
    lift=[]
    for i in range(16):
        t=frames*i//16
        phase=2*pi*i/16
        rotation=quat(axis,360*i/16 if spin else angle*(sin(phase)+.14*sin(phase*2)))
        keys.append(dict(time=t,delta=dict(zip('xyzw',rotation)),interpolationType='linear'))
        lift.append(dict(time=t,delta=dict(x=0,y=round(rise*sin(phase*2),4),z=0),interpolationType='linear'))
    return dict(formatVersion=1,duration=frames,holdLastKeyframe=False,
                nodeAnimations={'Motion':anim._track(orientation=keys,position=lift if rise else ())})

def clip(key,motion):
    path='Blocks/Infinite/Rootstock/'+key+'.blockyanim'
    write_json(RES/'Common'/path,motion)
    return dict(CustomModelAnimation=path,CustomModelAnimationSpeed=1,Looping=True)

def fishing_pose():
    # Fishing needs a quiet tip while moving too. Bend the elbow to brace the grip,
    # then let the whole arm breathe a fraction of a unit without wrist sway.
    def angle(x,y=0,z=0):
        q=qmul(quat('z',z),qmul(quat('y',y),quat('x',x)))
        return [dict(time=0,delta=dict(zip('xyzw',q)),interpolationType='smooth')]
    breath=[dict(time=t,delta=dict(x=-47.36,y=h,z=63.41),interpolationType='smooth')
            for t,h in [(0,-31.90),(27,-31.72),(54,-31.90),(81,-32.08)]]
    joints={'R-Arm':anim._track(orientation=angle(-50,11,-12),position=breath),
            'R-Forearm':anim._track(orientation=angle(-29)),
            'R-Hand':anim._track(orientation=angle(15.62,.61,-2.44))}
    file='Characters/Animations/Items/Infinite/Rootstock/Fishing_Steady.blockyanim'
    write_json(RES/'Common'/file,dict(formatVersion=1,duration=108,holdLastKeyframe=False,nodeAnimations=joints))
    # The local line uses the sight, so don't let the sword gait move the
    # guide off it. Retain each native world clip and speed for other players.
    # Jump/fall already retain the previous first-person pose. Cast still swings.
    movement={
        'Idle':('Idle',.5), 'Walk':('Walk',1), 'WalkBackward':('Walk_Backward',1),
        'Run':('Run',.9), 'RunBackward':('Run_Backward',.9), 'Sprint':('Sprint',1.1),
        'Crouch':('Crouch',.5), 'CrouchWalk':('Crouch_Walk',.8),
        'CrouchWalkBackward':('Crouch_Walk_Backward',.8),
        'FluidIdle':('Idle',.3), 'FluidWalk':('Walk',.6),
        'FluidWalkBackward':('Walk_Backward',.6), 'FluidRun':('Run',.6),
    }
    for mode,variants in {
        'Fly':{'Idle':.5,'':1,'Backward':1,'Fast':1},
        'Swim':{'Idle':1,'':.6,'Backward':1,'Fast':.6,'Jump':.8,'Float':1,'Sink':1,
                'Dive':.6,'Dive_Backward':1,'Dive_Fast':.6},
        'Climb':{'Idle':.5,'Up':1,'Down':1,'Left':1,'Right':1},
    }.items():
        for suffix,speed in variants.items():
            clip=mode+'/'+mode+('_'+suffix if suffix else '')
            movement[mode+suffix.replace('_','')]=(clip,speed)
    poses={}
    for key,(suffix,speed) in movement.items():
        poses[key]=dict(FirstPerson=file,Looping=key!='SwimJump',Speed=speed,
            ThirdPerson='Characters/Animations/Items/Main_Handed/Sword/'+suffix+'.blockyanim')
        if key.startswith('Crouch') or key=='SwimJump':poses[key]['BlendingDuration']=.1
    weights={k:0 for k in ('X','Y','Z','Pitch','Roll')}
    weights.update({k+'Deceleration':.1 for k in tuple(weights)})
    write_json(RES/'Server/Item/Animations/Rootstock_Fishing.json',
               dict(Parent='Sword',Animations=poses,WiggleWeights=weights))

def plant(nodes,name,stage):
    if stage<5: return nodes,{}
    spec=CROPS[name]
    phase=sum(map(ord,name))%3
    if name not in ('Gold','Diamond','Amethyst'):
        bud=next(n for n in nodes if n.name=='Harvest')
        bud.name='Motion'
        return nodes,clip('Nod'+str(phase),wave(128+16*phase,2.8,.19,'y'))
    if spec.shape=='Vine':
        nodes=pivot(nodes,['Crystal'],(0,23.4,2.3))
        animation=wave(112+phase*16,3.2)
    elif spec.shape=='Grain':
        nodes=pivot(nodes,['Ear'],(0,0,0))
        animation=wave(96+phase*16,2.6)
    else:
        center=next(n.pos for n in nodes if n.name=='Heart')
        nodes=pivot(nodes,['Heart'],center)
        animation=wave(208+phase*32,rise=.18,axis='y',spin=True)
    return nodes,clip(spec.shape+'Breeze'+str(phase),animation)

def machine(nodes,name):
    if name in ('Harvester','Seed_Reprocessor'):
        nodes=pivot(nodes,['Blade','Spindle'],(0,24.5,7))
        animation=anim.turns({'Motion':('x',1)},frames=48)
    elif name in ('Furnace','Ore_Infuser'):
        nodes=pivot(nodes,['Heat'],(0,23,10))
        animation=wave(32,rise=.68)
    elif name=='Tinkering_Table': return nodes,{}
    else:
        nodes=pivot(nodes,['Heart','Crown','Facet'],(0,25.5 if name=='Grafting_Bench' else 26,0))
        animation=wave(64,rise=.77,axis='y',spin=True)
    on=clip(name+'Work',animation)
    on['Light']=dict(Color='#852' if name in ('Furnace','Ore_Infuser') else '#375')
    return nodes,dict(State=dict(Definitions={'Working':on}))
