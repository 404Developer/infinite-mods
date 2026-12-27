"""Regenerate Rootstock art, crops, stations and recipe tables with python tools/art/rootstock.py."""
import sys
from builtins import id as identity
from functools import lru_cache
from infinite_art.model import hitbox_json, save_png, write_json
from infinite_art.render import render_icon, render_preview
from rootstock_recipes import *
import rootstock_models as art
import rootstock_motion as motion
import rootstock_rig as rig
import numpy as np

COMMON = RES/'Common'
SERVER = RES/'Server'
ITEMS_DIR = SERVER/'Item/Items/Infinite/Rootstock'
PREVIEW = ROOT/'build/rootstock-previews'
PREVIEW.mkdir(parents=True,exist_ok=True)

def separate_faces(nodes):
    # Interlocking links, leaves on trellises and relief details can share exactly
    # the same depth. Offset only the conflicting box axis, preserving the joint,
    # the UV scale, and the unaltered silhouette on the other two axes.
    from infinite_art.model import _outward, face_corners, _shared_polygon, _polygon_area_3d
    from collections import defaultdict
    buckets=defaultdict(list)
    for node,rotation,origin in art.Model(nodes)._boxes():
        if node.double_sided: continue
        extent=list(node.extent)
        for axis,pair in enumerate((('left','right'),('top','bottom'),('front','back'))):
            # Test both faces together so moving one never aligns its opposite.
            for trial in range(48):
                offset=((trial+1)//2)*(.041 if trial%2 else -.041) if trial<=8 else (trial-9)*.0095-.08
                extent[axis]=node.extent[axis]+2*offset
                if extent[axis]<.5*node.extent[axis]: continue
                pending=[]
                for side in pair:
                    if side not in node.faces: continue
                    pts=face_corners(extent,side)@rotation.T+origin
                    n=_outward(pts)
                    depth=n@pts[0]
                    key=tuple(np.round(n,4))
                    lo,hi=pts.min(axis=0),pts.max(axis=0)
                    def conflicts(other):
                        d,corners,a,b=other
                        if abs(depth-d)>(.023 if trial<=8 else .004) or (lo>b+.025).any() or (hi<a-.025).any(): return False
                        shared=_shared_polygon(pts,corners,n)
                        return len(shared)>2 and _polygon_area_3d(shared,n)>.012
                    if any(conflicts(q) for q in buckets[key]): break
                    pending.append((key,(depth,pts,lo,hi)))
                else:
                    for key,q in pending: buckets[key].append(q)
                    break
            else: raise ValueError(f'Cannot separate {node.name} axis {axis}')
        node.stretch=tuple(a/b for a,b in zip(extent,node.size))

def crop_light(model):
    # Lift low and middle values in the painted surfaces while retaining native
    # day/night shading. Roll off the whites on petals and mineral highlights.
    rgb=model.texture[:,:,:3]
    rgb[:]=np.interp(rgb,[0,.08,.22,.42,.67,.86,1],[0,.12,.31,.55,.735,.84,.90])

def geometry(nodes,key,character=False,held=False,icon=None,tilt=False,show=False,plant=False,rig_kind=None,atlas=None):
    if key=='Record_Player' or rig_kind in ('Gauntlets','Helm','Scythe'): separate_faces(nodes)
    model=art.Model(nodes,fmt='character' if character else 'prop')
    if plant:
        # Preserve the painted alpha edges and midribs at their actual texel density.
        model.flat_limit=None
    names=set()
    for i,(node,_,_) in enumerate(model._walk()):
        # The skeleton binds only the top-level armor joints. Name the nested pieces
        # individually so two wings or cheek guards never share an animation target.
        joint=character and any(node is root for root in nodes)
        if node.name not in ('Motion','Float_Eyelet') and not joint and not (rig_kind and node.name in rig.TRACKS): node.name+=str(i)
        if node.name in names: raise ValueError(f'Duplicate node {node.name} in {key}')
        if i>=255: raise ValueError(f'Too many nodes in {key}')
        names.add(node.name)
    if plant:
        # Leave transparent gutters between unrelated masks, even in the first mip levels.
        # Unlit facets used to blow out to white in sunlight.
        for node,_,_ in model._walk():
            if isinstance(node,art.Box) and node.shading=='fullbright': node.shading='flat'
    if atlas is None:
        model.pack(pad=4 if plant else None)
    else:
        boxes={identity(n) for n,_,_ in model._walk()}
        model.placed=[f for f in atlas.placed if identity(f.box) in boxes]
        model.texture=atlas.texture
    if plant and atlas is None:
        crop_light(model)
    if held:
        h,w,_=model.texture.shape
        model.texture=np.pad(model.texture,((0,-h%32),(0,-w%32),(0,0)))
    path=('Items' if held else 'Blocks')+'/Infinite/Rootstock/'+key
    out=COMMON/(path+'.blockymodel')
    out.parent.mkdir(exist_ok=True,parents=True)
    doc=model.to_json()
    if plant: art.rootstock_botany.native_faces(doc['nodes'])
    if rig_kind: rig.bind(doc,rig_kind)
    out.write_text(json.dumps(doc,separators=(',',':'))+'\n',encoding='utf8',newline='\n')
    texture=path+'.png' if atlas is None else atlas.path
    if atlas is None: save_png(model.texture,COMMON/texture)
    if icon or show:
        opts=dict(yaw=-18 if held else -30,pitch=9 if held else 19,margin=.056,
                  model_rotation=art.qmatrix(art.quat('z',-36)) if tilt else None)
        if icon: save_png(render_icon(model,supersample=2,**opts),COMMON/icon)
        if show: render_preview(model,344,background='#181a2b',supersample=2,**opts).save(PREVIEW/(key+'.png'))
    if held: return dict(Model=path+'.blockymodel',Texture=path+'.png')
    return dict(CustomModel=path+'.blockymodel',CustomModelTexture=[dict(Texture=texture,Weight=1)])

def drops(key,entries):
    items=[dict(Type='Single',Item=dict(ItemId=id,QuantityMin=qty,QuantityMax=qty),Weight=round(100*chance,6)) for id,qty,chance in entries]
    for item in items:
        id=item['Item']['ItemId']
        if item['Weight']==int(item['Weight']): item['Weight']=int(item['Weight'])
        guaranteed=key.endswith('_Break') and item is items[-1]
        if id==rs('Fertilized_Essence') or id.startswith('Plant_Seeds_Rootstock_') and not guaranteed:
            item['Type']='RootstockBonus'
    write_json(SERVER/'Drops/Infinite/Rootstock'/(key+'.json'),dict(Container=dict(Type='Multiple',Containers=items)))
    return dict(DropList=key)

# The FarmingBlock clock can switch sets while growing. Each set has exactly the same
# timeline and a distinct terminal harvest table, including for mechanical harvesting.
def pollen(color):
    # One or two tiny climbing lights at a time. No dynamic world lights or server ticks.
    tones=['ffbb57','ff7863','c692f5','78cafa','63ddd6','ace275','e7d6b7','ff94bd']
    match=min(tones,key=lambda t:sum((int(t[i:i+2],16)-int(color[i:i+2],16))**2 for i in (0,2,4)))
    return pollen_system(match)

@lru_cache(None)
def pollen_system(tint):
    name='Rootstock_Pollen_'+tint.capitalize()
    path=SERVER/'Particles/Infinite/Rootstock'
    def span(low,high):return dict(Min=low,Max=high)
    def key(size,opacity,col):
        return dict(Scale=dict(X=span(size,size),Y=span(size,size)),Opacity=opacity,Color='#'+col)
    write_json(path/(name+'.particlesystem'),dict(CullDistance=16,Spawners=[dict(SpawnerId=name)]))
    write_json(path/(name+'.particlespawner'),dict(RenderMode='Erosion',ParticleRotationInfluence='Billboard',
        MaxConcurrentParticles=2,LightInfluence=.2,LinearFiltering=True,
        EmitOffset=dict(X=span(-.37,.37),Y=span(.22,.76),Z=span(-.37,.37)),
        ParticleLifeSpan=span(1.15,1.95),SpawnRate=span(.45,1.15),
        InitialVelocity=dict(Yaw=span(0,360),Pitch=span(68,90),Speed=span(.009,.016)),
        Particle=dict(Texture='Particles/Textures/Basic/Glow.png',FrameSize=dict(Width=32,Height=32),
            ScaleRatioConstraint='OneToOne',InitialAnimationFrame=key(.095,1,'ffffff'),
            Animation={'0':key(0,0,tint),'32':key(.88,.85,tint),'63':key(.46,.6,'fff4d1'),'100':key(.02,0,tint)})))
    return name

def plant_atlas(name,stages):
    # Reuse the same stem, leaf and fruit surfaces on the six growing meshes.
    # Hytale packs every referenced block texture together in a finite atlas.
    model=art.Model([n for nodes,_ in stages.values() for n in nodes],flat_limit=None)
    for node,_,_ in model._walk():
        if isinstance(node,art.Box) and node.name=='Stem':
            size=(3,10,3)
            node.stretch=tuple(a/b for a,b in zip(node.extent,size))
            node.size=size
    for nodes,_ in stages.values(): separate_faces(nodes)
    model.pack(pad=4)
    # Fold long shelves into adjacent columns at row boundaries. Do not allow a
    # high-detail texture to set the block atlas height for the entire modpack.
    height,width,_=model.texture.shape
    if height>768:
        bands=[]
        start=bottom=0
        for face in model.placed:
            if face.shared: continue
            if face.y+face.h-start>736:
                bands.append((start,bottom+1))
                start=face.y-1
            bottom=max(bottom,face.y+face.h)
        bands.append((start,height))
        stride=width+4
        rows=max(b-a for a,b in bands)
        pixels=np.zeros(((rows+15)//16*16,(len(bands)*stride+15)//16*16,4))
        for j,(a,b) in enumerate(bands):
            pixels[:b-a,j*stride:j*stride+width]=model.texture[a:b]
        for face in model.placed:
            j=next(i for i,(a,b) in enumerate(bands) if a<=face.y and face.y+face.h<=b)
            face.x+=j*stride
            face.y-=bands[j][0]
        model.texture=pixels
    # Leave a transparent boundary around the atlas and copy only the nearest
    # edge texels into its gutter. No unrelated colour alongside a cutout tip.
    height,width,_=model.texture.shape
    h=max(p.y+p.h for p in model.placed)
    w=max(p.x+p.w for p in model.placed)
    model.texture=np.pad(model.texture[:h,:w],((2,2+(-(h+4)%16)),(2,2+(-(w+4)%16)),(0,0)))
    for face in model.placed:
        face.x+=2
        face.y+=2
        if face.shared: continue
        x,y,w,h=face.x,face.y,face.w,face.h
        model.texture[y-1:y+h+1,x-1:x+w+1]=np.pad(model.texture[y:y+h,x:x+w],((1,1),(1,1),(0,0)),mode='edge')
    crop_light(model)
    model.path='Blocks/Infinite/Rootstock/'+name+'_Plant.png'
    save_png(model.texture,COMMON/model.path)
    return model

def farming(name,spec,data):
    states,sets={},{}
    b=dict(Material='Empty',DrawType='Model',Opacity='Transparent',BlockSoundSetId='Plant',
           BlockParticleSetId='Grass',ParticleColor='#'+spec.color,RandomRotation='YawStep90',
           Flags=dict(IsStackable=False),Support=dict(Down=[dict(TagId='SubType=Tilled'),dict(TagId='SubType=Planter')]),
           State=dict(Definitions=states),BlockEntity=dict(Components=dict(FarmingBlock={})))
    if name=='Amethyst' or spec.role: b.pop('RandomRotation')
    data.update(BlockType=b,Quality='Technical',Categories=['Blocks.Plants'],Tags=dict(Type=['Plant'],Family=['Crop'],WaterBreakable=[],Infinite=['RowCrop']))
    steps=[]
    stages={i:motion.plant(art.sprig(name,i),name,i) for i in range(2,8)}
    atlas=plant_atlas(name,stages)
    for i in range(8):
        key='Stage'+str(i)
        # The first true leaves show the mineral's colour before a flower appears.
        mesh=('Bloom' if i<2 else name)+'_'+str(i)
        if mesh not in MODELS:
            nodes,movement=stages[i] if i>=2 else (art.sprig(name,i),{})
            MODELS[mesh]=geometry(nodes,mesh,plant=True,atlas=atlas if i>=2 else None,icon=data['Icon'] if i==7 else None,
                                  show=i==7 and name in ('Diamond','Gold','Amethyst','Iron','Cow','Inferium'))|movement
        visual=dict(**MODELS[mesh],HitboxType='Plant_Medium' if name=='Amethyst' or i>=3 else 'Plant_Small')
        if i>=5:
            visual['Particles']=[dict(SystemId=pollen(spec.color),DetachedFromModel=False)]
        if i==7: break
        visual['Gathering']=dict(Soft=dict(IsWeaponBreakable=False,ItemId=seed(name)))
        states[key]=visual
        if not i: b.update(visual)
        steps.append(dict(Type='BlockState',State=key,Duration=dict(Min=7000,Max=10500)))
    for rank in range(7 if name=='Inferium' else 3):
        group=['Default','Enriched','Matched'][rank] if rank<3 else 'Yield'+str(rank)
        state='Ripe'+group
        matched=rank in (1,6) if name=='Inferium' else rank==2
        bonus=.1 if matched and spec.respectsEffectiveFarmland else 0
        chance=min(1,spec.secondaryChance+bonus) if rank else 0
        table=[(essence(name),max(1,(rank+1)//2) if name=='Inferium' else 1,1)]
        if name=='Inferium':
            if rank and rank%2==0: table.append((essence(name),1,.5))
        else:
            table.append((rs('Fertilized_Essence'),1,.1))
            if chance: table.append((essence(name),1,chance))
        if chance: table.append((seed(name),1,chance))
        id='Drops_Rootstock_'+name+'_'+group
        states[state]=dict(**visual,InteractionHint='server.interactionHints.harvest',
                           Gathering=dict(Harvest=drops(id,table),Soft=drops(id+'_Break',table+[(seed(name),1,1)])))
        sets[group]=steps+[dict(Type='BlockState',State=state,SoundEventId='SFX_Crops_Grow_Stage_Complete')]
    b['Farming']=dict(Stages=sets,StartingStageSet='Default',StageSetAfterHarvest='Default',ActiveGrowthModifiers=['Water','LightLevel'])

def solid(id,kind,c,tier,data):
    name=id.removeprefix('Rootstock_')
    nodes=art.block(name,kind,c)
    if name=='Record_Player':
        nodes=motion.pivot(nodes,['Disc','Label','Highlight'],(-1,25,0))
    nodes,movement=motion.machine(nodes,name) if kind=='Station' else (nodes,{})
    b=dict(Material='Solid',DrawType='Model',Opacity='Transparent',BlockSoundSetId='Stone',BlockParticleSetId='Stone',
           ParticleColor='#'+c,Gathering=dict(Breaking=dict(GatherType='Rocks')),
           **movement,**geometry(nodes,name,icon=data['Icon'],show=kind=='Station' or name=='Record_Player'))
    data.update(BlockType=b,PlayerAnimationsId='Block')
    shapes=[]
    if kind=='Station':
        components=dict(RootstockStation=dict(Kind=name,Control=2 if name in ('Harvester','Soulium_Spawner') else 0))
        powered=name not in ('Grafting_Bench','Tinkering_Table','Enchanter')
        tags=['ItemPort']
        if powered: components['RootstockPower']={}; tags.append('Energy')
        data.update(Tags=dict(Infinite=tags),Categories=['Infinite.Machines'])
        b.update(Gathering=dict(Breaking=dict(GatherType='Benches')),BlockEntity=dict(Components=components),
                 InteractionHint='rootstock.interactionHints.open',VariantRotation='NESW',
                 Interactions=dict(Use=dict(RequireNewClick=True,Interactions=[dict(Type='OpenCustomUI',Page=dict(Id='RootstockPage'))])))
        shapes=[((-16,0,-15),(16,20,15)),((-14,20,-12),(14,29,12))]
        if name=='Grafting_Bench':
            data['Recipe']=dict(Input=[dict(ItemId=key,Quantity=q) for key,q in [(STONE,20),(GOLD,18),('Ingredient_Fabric_Scrap_Wool',9)]],
                OutputQuantity=1,BenchRequirement=[dict(Type='Crafting',Id='Workbench',Categories=['Workbench_Tinkering'])])
            shapes=[((-16,0,-16),(16,4,16)),((-12,4,-12),(12,17,12)),((-4,17,-4),(4,30,4))]
            for x in (-13,13):
                for z in (-13,13): shapes.append(((x-3,4,z-3),(x+3,10,z+3)))
    if name=='Record_Player':
        data.update(Tags=dict(Infinite=['ItemPort']),Categories=['Infinite.Machines'])
        states={}
        spin=motion.clip('Turntable',motion.wave(48,axis='y',spin=True))
        for i,(animal,*_) in enumerate(RECORDS,1):
            event='SFX_Rootstock_'+animal
            for suffix,loop in [('',False),('_Player',True)]:
                layer=dict(Files=['Sounds/Infinite/Rootstock/'+animal+'.ogg'],Looping=loop,
                           Volume=0,RandomSettings=dict(MaxStartOffset=0))
                write_json(SERVER/'Audio/SoundEvents/Infinite/Rootstock'/(event+suffix+'.json'),
                           dict(AudioCategory='AudioCat_SFX',Layers=[layer],Volume=0,
                                MaxInstance=6,Parent='SFX_Attn_Moderate',SpatialBlend=1))
            states['Playing'+str(i)]=dict(**spin,Light=dict(Color='#475'))
        b.update(BlockEntity=dict(Components=dict(RootstockPlayer={})),InteractionHint='rootstock.interactionHints.open',
                 BlockSoundSetId='Wood',VariantRotation='NESW',State=dict(Definitions=states),
                 Gathering=dict(Breaking=dict(GatherType='Benches')),
                 Interactions=dict(Use=dict(RequireNewClick=True,Interactions=[dict(Type='RootstockRecord')])))
        shapes=[((-15.5,0,-15.5),(15.5,24,15.5)),((-11,24,-11),(14,28,11))]
    if kind=='Frost':
        data.update(Quality='Technical',Variant=True,Categories=[])
        b.update(BlockEntity=dict(Components=dict(RootstockFrost={})),BlockSoundSetId='Ice')
        b.pop('Gathering')
        shapes=[((-16,0,-16),(16,2,16))]
    if kind=='Soil':
        data.update(Tags=dict(Type=['Soil'],SubType=['Tilled','Planter']))
        # Native water and fertilizer clocks, without a soil decay target. Keep this bed permanent.
        states={}
        for state in ('Watered','Fertilized','Fertilized_Watered'):
            bed=art.rootstock_botany.soil(c,wet='Watered' in state,fed='Fertilized' in state)
            states[state]=geometry(bed,name+'_'+state)
        b.update(Gathering=dict(Breaking=dict(GatherType='Soils')),BlockSoundSetId='Dirt',BlockParticleSetId='Dirt',
                 BlockEntity=dict(Components=dict(TilledSoil={},RootstockMoisture={})),State=dict(Definitions=states))
    if kind=='Accelerator':
        b['BlockEntity']=dict(Components=dict(RootstockAccelerator=dict(Tier=tier)))
        shapes=[((-16,0,-16),(16,6,16)),((-15,6,-15),(15,26,15)),((-16,26,-16),(16,32,16))]
    if kind in ('Stairs','Wall','Slab'):
        b['VariantRotation']='NESW'
        shapes=[((-16,0,-16),(16,16,16)),((-16,16,-16),(16,32,0))] if kind=='Stairs' else [
            ((-16,0,-6),(16,32,6)) if kind=='Wall' else ((-16,0,-16),(16,16,16))]
    if name=='Glowstone_Block': b.update(Light=dict(Color='#ec8'))
    if name=='Soulstone':
        b['Gathering']['Breaking']['ItemId']=rs('Soulstone_Cobble')
    if name.endswith('_Ore'):
        raw={'Prosperity_Ore':(SHARD,1,4),'Inferium_Ore':(IE,2,4),'Soulium_Ore':(SOUL,1,3)}.get(name.removeprefix('Deepslate_'))
        if raw:
            material,low,high=raw
            write_json(SERVER/'Drops/Infinite/Rootstock'/('Drops_'+id+'.json'),dict(
                Container=dict(Type='Single',Item=dict(ItemId=material,QuantityMin=low,QuantityMax=high))))
            b['Gathering']['Breaking']['DropList']='Drops_'+id
        else:
            material=CROPS[name.split('_',1)[1].removesuffix('_Ore')].material
            b['Gathering']['Breaking'].update(drops('Drops_'+id,[(material,1,1)]))
    if shapes:
        b['HitboxType']=b['InteractionHitboxType']=id
        write_json(SERVER/'Item/Block/Hitboxes/Infinite/Rootstock'/(id+'.json'),hitbox_json(shapes))

def gear(id,kind,c,tier,parent,data):
    armor=kind in SLOTS
    nodes=art.armor(kind,tier) if armor else art.tool(kind,tier,c)
    data.update(geometry(nodes,id,armor,True,data['Icon'],not armor and kind!='Watering_Can',
                         kind in ('Sword','Pickaxe','Axe','Helm','Cuirass','Gauntlets','Greaves'),rig_kind=kind))
    data.update(Categories=['Infinite.Tools'],Quality=['Common','Uncommon','Uncommon','Rare','Epic','Legendary','Legendary'][tier],
                ItemLevel=20+tier*10,MaxDurability=[400,2000,2800,4000,6000,0,0][tier])
    if armor:
        part=SLOTS[kind]
        hide={'Head':['Ear','EarAccessory','Haircut','HeadAccessory'],'Chest':['Overtop','Cape'],
              'Hands':['Gloves'],'Legs':['Pants','Shoes','Overpants']}[part]
        protection={'Head':.22,'Chest':.37,'Hands':.16,'Legs':.25}[part]*(.32+tier*.078)
        data.update(PlayerAnimationsId='Block',ItemSoundSetId='ISS_Armor_Heavy',Tags=dict(Type=['Armor']),
                    Armor=dict(ArmorSlot=part,BaseDamageResistance=0,CosmeticsToHide=hide,
                    DamageResistance={k:[dict(Amount=round(protection,4),CalculationType='Percent')] for k in ['Physical','Projectile']},
                    StatModifiers=dict(Health=[dict(Amount=6+tier*4,CalculationType='Additive')])),
                    DurabilityLossOnHit=.5 if tier<6 else 0,MaxDurability=[0,480,640,850,1200,1750,0][tier])
    else:
        if kind=='Scythe': parent='Weapon_Sword_Thorium'
        if kind=='Sickle':
            # Use a native primary strike so only an actual plant break starts a cube.
            parent='Tool_Hatchet_Thorium'
            data['Interactions']=dict(Primary='Hatchet_Attack')
            data['Tool']=dict(Specs=[dict(GatherType='SoftBlocks',Power=1),
                                      dict(GatherType='Woods',Power=.05)],DurabilityLossBlockTypes=[])
        if id=='Rootstock_Creative_Soulium_Dagger': data['MaxDurability']=0
        if parent and not parent.startswith('Rootstock_'):
            data.update(Parent=parent,Recipe=None)
            data.pop('PlayerAnimationsId',None)
        data['PlayerAnimationsId']=rig.ANIMATIONS[kind]
        if kind in ('Bow','Crossbow'):
            speed=(1,1.1,1.2,1.35,1.55,1.8,2.1)[tier]
            bonus=(0,1,1.5,2,2.5,3,4)[tier]
            def shot(parent,base):
                # Apply the bonus to the projectile's own damage, independent of slot changes.
                return dict(Interactions=[dict(Parent=parent,DamageCalculator=dict(BaseDamage=dict(Projectile=base+bonus)))])
        if kind=='Bow':
            # The stock bow already handles returning its reserved arrow on cancellation.
            # Restore its reservation only after a paid shot, so a volley never mints arrows.
            data['InteractionVars']={f'Primary_Shoot_Strength_{i}':dict(Interactions=[
                dict(Parent=f'Weapon_Shortbow_Primary_Shoot_Strength_{i}'),
                dict(Type='RootstockRank',Family='Infinity',Next=dict(Type='ChangeStat',Behaviour='Set',StatModifiers=dict(Ammo=1)))])
                for i in range(5)}
            stages={'0.0':dict(Type='ChangeStat',Behaviour='Set',StatModifiers=dict(StaminaRegenDelay=-1))}
            for i,(time,base) in enumerate(zip((.1,.3,.6,.9,1.2),(1,2,5,8,23))):
                key=f'Primary_Shoot_Strength_{i}'
                stages[str(round(time/speed,6))]=dict(Type='ChangeStat',Behaviour='Set',StatModifiers=dict(Ammo=0,StaminaRegenDelay=-1),
                    Next=dict(Type='Replace',Var=key,DefaultValue=dict(Interactions=['Weapon_Shortbow_'+key])))
                var=f'Primary_Shoot_Damage_Strength_{i}'
                data['InteractionVars'][var]=shot('Weapon_Shortbow_'+var,base)
            data['InteractionVars'].update(
                Primary_Shoot_Charge=dict(Interactions=[dict(Parent='Weapon_Shortbow_Primary_Shoot_Charge',Next=stages)]),
                Signature_Volley_Damage=shot('Weapon_Shortbow_Signature_Volley_Damage',17))
        if kind=='Crossbow':
            delay=dict(Parent='Common_StatAmmoReload_Effects',RunTime=round(.3/speed,6))
            for n in range(1,4):
                delay=dict(Type='RootstockRank',Family='Quick_Charge',Level=n,
                           Next=dict(Parent='Common_StatAmmoReload_Effects',RunTime=round((.3-.06*n)/speed,6)),Failed=delay)
            data['InteractionVars']=dict(Reload_Effects=dict(Interactions=[delay]),
                Standard_Projectile_Damage=shot('Weapon_Crossbow_Damage_Standard_Projectile',10),
                Combo_Projectile_Damage=shot('Weapon_Crossbow_Damage_Combo_Projectile',13),
                Signature_BigArrow_Damage=shot('Weapon_Crossbow_Damage_Signature_Projectile',78),
                Standard_Projectile_Launch=dict(Interactions=[dict(Type='RootstockVolley'),'Weapon_Crossbow_Shot_Standard_Projectile']))
        if kind=='Staff':
            # The vanilla fire staff spends Fire Essence and relies on MagicCharges
            # and a deployable preview. This focus casts directly with the staff rig.
            data.pop('Parent',None)
            data.update(Weapon={},Tags=dict(Type=['Weapon'],Family=['Magic']),
                        ItemSoundSetId='ISS_Weapons_Wood',Reticle='DefaultMelee')
            steps={}
            for i in range(4):
                # Use a direct attributed projectile hit, independent of the
                # native flame staff's inventory, trap and charge conditions.
                hit=dict(Parent='DamageEntityParent_Hit_Interrupt',
                         DamageCalculator=dict(Class='Light',BaseDamage=dict(Projectile=8+2*tier+10*i)),
                         DamageEffects=dict(WorldParticles=[dict(SystemId='Explosion_Small',Scale=.58+.1*i)],
                                            WorldSoundEventId='SFX_Staff_Flame_Fireball_Impact'))
                key='Rootstock_Bolt_'+str(tier)+'_'+str(i)
                write_json(SERVER/'ProjectileConfigs/Infinite'/(key+'.json'),dict(
                    Parent='Projectile_Config_Fireball',LaunchForce=32,SpawnRotationOffset=dict(Pitch=0,Yaw=0,Roll=0),
                    SpawnOffset=dict(X=0,Y=0,Z=0),Interactions=dict(
                        ProjectileHit=dict(Interactions=[hit,'Common_Projectile_Despawn']),
                        ProjectileMiss=dict(Interactions=['Common_Projectile_Miss','Common_Projectile_Despawn']))))
                steps[str(.5*i)]=dict(Type='RootstockBolt',Charge=i,
                    Effects=dict(ItemAnimationId='CastSummonCharged' if i else 'CastSummon',
                                 WorldSoundEventId='SFX_Staff_Flame_Fireball_Launch',
                                 LocalSoundEventId='SFX_Staff_Flame_Fireball_Launch_Local'),
                    Next=dict(Type='Simple',RunTime=.45))
            data['Interactions']=dict(Primary=dict(RequireNewClick=True,Tags=dict(Attack=['Ranged']),
                Interactions=[dict(Type='Charging',DisplayProgress=True,AllowIndefiniteHold=True,
                    Effects=dict(ItemAnimationId='CastSummonCharging',ClearAnimationOnFinish=True),Next=steps)]))
        if kind=='Spear':
            # Use the release animation without inheriting the disposable spear's
            # ModifyInventory. One tracked flight owns the outbound and return path.
            throw=dict(Type='RootstockThrow',Effects=dict(ItemAnimationId='ThrowCharged',
                       LocalSoundEventId='SFX_Spear_Throw_Local',WorldSoundEventId='SFX_Spear_Throw'),
                       Next=dict(Type='Simple',RunTime=.35))
            data['Interactions']=dict(Primary=dict(RequireNewClick=True,Interactions=[
                dict(Type='Charging',DisplayProgress=True,Effects=dict(ItemAnimationId='ThrowCharging',ClearAnimationOnFinish=True),
                     AllowIndefiniteHold=True,Next={'0':'Spear_Stab','1':dict(Type='RootstockVolley',Next=throw)})]),
                     Secondary='Spear_Block')
            # Entity models point down local -Z. Attach the existing tier-specific
            # artwork at its centre, instead of using a generic projectile skin.
            shaft=art.Node('Flight',(0,0,0),art.quat('x',-90),children=art.tool(kind,tier,c))
            separate_faces([shaft])
            part=geometry([shaft],'Flight/Spear_'+str(tier),held=True)
            write_json(SERVER/'Models/Infinite/Rootstock'/('Rootstock_Spear_'+str(tier)+'.json'),dict(
                Model=part['Model'],Texture=part['Texture'],EyeHeight=0,
                HitBox=dict(Min=dict.fromkeys('XYZ',-.1),Max=dict.fromkeys('XYZ',.1))))
        if kind in ('Pickaxe','Shovel','Axe'):
            targets={'Pickaxe':['Rocks','Benches','VolcanicRocks','GoblinMetal']+['Ore'+n for n in
                      ('Copper','Iron','Silver','Gold','Thorium','Cobalt','Adamantite','Mithril')],
                     'Shovel':['Soils'],'Axe':['Woods']}[kind]
            specs=[dict(GatherType=g,Power=round([0,.55,.68,.86,1.15,1.5,2][tier]*
                        (.4 if g.startswith('Ore') else 1),3),Quality=4+tier) for g in targets]
            specs.append(dict(GatherType='SoftBlocks',Power=1))
            data['Tool']=dict(Specs=specs,DurabilityLossBlockTypes=[] if tier>=5 else
                [dict(BlockSets=['Stone','Rock','Ores','Soil','Wood'],DurabilityLossOnHit=.25)])
        if kind=='Watering_Can':
            use=[dict(Type='RootstockWater',Effects=dict(ItemAnimationId='Water'))]
            settings={mode:dict(Cooldown=dict(Id='RootstockWater',Cooldown=.25)) for mode in ('Adventure','Creative')}
            data['Interactions']=dict(Secondary=dict(RequireNewClick=False,Settings=settings,Interactions=use))
            if tier: data['Interactions']['Ability1']=dict(RequireNewClick=True,Interactions=use)
        if kind=='Fishing_Rod':
            # The same button handles both casts and strikes, even while aiming into air.
            data['Interactions']=dict(Secondary=dict(RequireNewClick=True,Interactions=[
                dict(Type='RootstockFish',Next=dict(Type='Simple',RunTime=.34,Effects=dict(ItemAnimationId='SwingDown')))]))
        if kind in ('Scythe','Pickaxe','Axe','Shovel','Hoe'):
            data['Interactions']={'Secondary' if kind not in ('Hoe',) else 'Ability1':USE}
            controls=data['Interactions']
            controls['Primary']={'Scythe':'Root_Weapon_Sword_Primary','Pickaxe':'Pickaxe_Attack','Axe':'Hatchet_Attack',
                'Shovel':dict(Interactions=['Shovel_Attack']),'Hoe':'Hoe_Attack'}[kind]
            if kind=='Hoe': controls['Secondary']='Hoe_Till'
            if kind in ('Scythe','Hoe','Shovel'):
                action='Ability1' if kind=='Hoe' else 'Secondary'
                controls[action]=dict(RequireNewClick=True,Interactions=[dict(Type='RootstockUse',
                    Effects=dict(ItemAnimationId={'Scythe':'SwingLeft','Hoe':'Till','Shovel':'Dig'}[kind]))])
            if tier and kind in ('Pickaxe','Axe','Shovel','Hoe'):
                for action in ('Ability2','Ability3'):
                    data['Interactions'][action]=dict(RequireNewClick=True,Interactions=[dict(Type='RootstockAim')])

USE=dict(RequireNewClick=True,Interactions=[dict(Type='RootstockUse')])
MODELS={}
def generate(id,spec):
    kind,c,tier,stack,parent=spec
    data=dict(TranslationProperties=dict(Name=f'rootstock.items.{id}.name',Description=f'rootstock.items.{id}.description'),
              Icon='Icons/ItemsGenerated/'+id+'.png',MaxStack=stack,Categories=['Infinite.Materials'],PlayerAnimationsId='Item')
    if kind=='Crop':
        name=id.removeprefix('Plant_Crop_Rootstock_').removesuffix('_Block')
        farming(name,CROPS[name],data)
    elif kind in ('Block','Station','Soil','Frost','Storage','Accelerator','Wall','Slab','Stairs'):
        solid(id,kind,c,tier,data)
    elif kind in GEAR or kind=='Dagger': gear(id,kind,c,tier,parent,data)
    else:
        data.update(geometry(art.component(id,kind,c,tier),id,False,True,data['Icon']))
        if kind=='Fruit':
            data.update(Parent='Template_Fruit',Quality='Common',Categories=['Items.Foods'],
                        BlockType=dict(CustomModel=data.pop('Model'),CustomModelTexture=[dict(Texture=data.pop('Texture'),Weight=1)],
                                       ParticleColor='#'+c,TextureComputedColor='#'+c))
        if id==rs('Coal'): data.update(ResourceTypes=[dict(Id='Fuel')],FuelQuality=6)
        if id==rs('Field_Guide'):
            data.update(Interactions={k:dict(RequireNewClick=True,Interactions=[dict(Type='RootstockRead')])
                                      for k in ('Primary','Secondary')},
                        Recipe=dict(Input=[dict(ItemId=i,Quantity=q) for i,q in
                                          [('Plant_Seeds_Wheat',1),('Ingredient_Fibre',4),('Ingredient_Stick',1)]],
                                    OutputQuantity=1,BenchRequirement=[dict(Type='Crafting',Id='Workbench',
                                                                         Categories=['Workbench_Tinkering'])]))
        if kind=='Seed':
            name=id.removeprefix('Plant_Seeds_Rootstock_')
            data.update(Parent='Template_Seeds',Quality='Common',InteractionVars={
                'SeedId':dict(Interactions=[dict(Parent='Seed_Place',BlockTypeToPlace=crop(name))])})
        if id==rs('Infusion_Crystal'): data.update(MaxDurability=1000)
        if id in (rs('Experience_Capsule'),rs('Full_Experience_Capsule')):
            data.update(Utility=dict(Compatible=True,Usable=True))
        if id==rs('Experience_Bottle'):
            data['Interactions']=dict(Secondary=dict(RequireNewClick=True,Interactions=[dict(Type='RootstockBottle')]))
            write_json(SERVER/'Models/Infinite/Rootstock_XP_Bottle.json',dict(Model=data['Model'],Texture=data['Texture'],
                       HitBox=dict(Min=dict(X=-.12,Y=-.12,Z=-.12),Max=dict(X=.12,Y=.12,Z=.12)),MinScale=.7,MaxScale=.7))
            impact=dict(Interactions=[dict(Type='RootstockSplash'),'Common_Projectile_Despawn'])
            write_json(SERVER/'ProjectileConfigs/Infinite/Rootstock_XP_Bottle.json',dict(
                Model='Rootstock_XP_Bottle',LaunchForce=14,
                Physics=dict(Type='Standard',Gravity=16,TerminalVelocityAir=50,TerminalVelocityWater=8,
                             RotationMode='VelocityDamped',Bounciness=0),
                Interactions=dict(ProjectileHit=impact,ProjectileMiss=impact)))
        if id in (rs('Experience_Capsule'),rs('Full_Experience_Capsule'),
                  rs('Experience_Droplet'),rs('Soul_Jar')) or id.endswith('_Soul_Jar') or kind=='Record' and id!=rs('Blank_Record'):
            data['Interactions']=dict(Secondary=dict(RequireNewClick=True,Interactions=[dict(Type='RootstockEssence')]))
        if id in (rs('Fertilized_Essence'),rs('Mystical_Fertilizer')) or kind=='Essence' and tier and id in {essence(n) for n in TIERS}:
            data.update(Interactions=dict(Secondary=USE))
    write_json(ITEMS_DIR/(id+'.json'),data)

def fishing_tackle():
    motion.fishing_pose()
    # A quiet trail of single rings, then a distinct burst at the float.
    effects=SERVER/'Particles/Infinite/Rootstock'
    for name,spawners in [('Wake',['Water_Splash_Circle']),
            ('Strike',['Water_Splash_Circle','Water_Splash_Drops','Watering_Can_Hit'])]:
        write_json(effects/('Rootstock_'+name+'.particlesystem'),dict(CullDistance=48,
            Spawners=[dict(SpawnerId=key) for key in spawners]))
    # 32 units per block for prop models. The float pivots at the waterline.
    b=art.box
    floats=[b('Keel',(0,-3,0),(2,6,2),'573932'),
            b('Cork',(0,0,0),(6.4,4.7,6.4),'e8ca88',ry=45),
            b('Band',(0,.9,0),(6.6,1,6.6),'452d35',ry=45),
            b('Cap',(0,2.4,0),(5.8,2.5,5.8),'f04426',ry=45),
            b('Pole',(0,5.2,0),(1,4,1),'ffb137'),
            b('Float_Eyelet',(0,7.4,0),(2,2.7,2),'ff391b',lit=True)]
    fish=[b('Body',(0,0,0),(5.4,6,12),'287577',detail='gem'),
          b('Back',(0,2.3,1),(4.8,2.3,10),'184851'),
          b('Belly',(0,-2,-1),(4.7,2.2,9),'c0deae'),
          b('Nose',(0,-.5,-6.7),(4.6,4.3,3),'6db5a1'),
          b('Sail',(0,4,1),(.9,2.8,4.7),'e89c52',rx=25),
          b('Tail',(0,0,7),(2,3,4),'165467')]
    for sign in (-1,1):
        fish.extend([b('Lateral',(2.7*sign,.55,0),(.3,1.4,10.6),'73c8ba'),
                     b('Gills',(2.7*sign,-.4,-2.7),(.5,2.4,1.2),'eaa172',rx=14),
                     b('Fin',(3.4*sign,-1,0),(2,.7,4.4),'62b9a3',ry=32*sign),
                     b('Eye',(2.5*sign,.7,-5.3),(1.2,1.6,1.6),'111627'),
                     b('TailFin',(0,1.6*sign,10),(1.4,2.8,5.2),'ee8846',rx=-34*sign),
                     b('Foam',(sign*4.9,3.5,4),(.39,.29,13.8),'a6dcce',ry=sign*24)])
    # Give the *geometry* its actual thin width. A transparent stripe on a
    # wider beam can separate into two projected edges as the view changes.
    silk=np.ones((32,32,4))
    silk[:,:,:3]=np.array([41,46,52])/255
    texture='Trails/Infinite/Rootstock/Silk_Line.png'
    save_png(silk,COMMON/texture)
    write_json(SERVER/'Entity/Beams/Infinite/Rootstock_Silk_Line.json',dict(TexturePath=texture))
    for label,nodes,radius in [('Float',floats,.13),('River_Darter',fish,.39)]:
        part=geometry(nodes,'Fishing/'+label,held=True)
        write_json(SERVER/'Models/Infinite/Rootstock'/('Rootstock_'+label+'.json'),dict(
            Model=part['Model'],Texture=part['Texture'],EyeHeight=0,
            HitBox=dict(Min=dict.fromkeys('XYZ',-radius),Max=dict.fromkeys('XYZ',radius))))

if __name__=='__main__':
    fishing_tackle()
    export()
    save_png(art.pigment('263f35','')('',48,48),COMMON/'UI/Custom/Pages/Infinite/Rootstock/Slot.png')
    for id,spec in ITEMS.items():
        if len(sys.argv)==1 or spec[0] in sys.argv[1:] or id in sys.argv[1:]: generate(id,spec)
