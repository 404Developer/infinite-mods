"""Offline Rootstock catalogue and add-on regression tests. No Hytale installation required."""
from collections import Counter
import json
from pathlib import Path
import tempfile
import rootstock_catalog as catalog


def rod_pose(common,frame):
    """Project from the hand animation, independently of the world-space beam.
    First-person lens and shoulder origin fitted to the supplied 90° captures.
    The visible character and the held item do not share a camera."""
    import numpy as np
    from infinite_art.model import qmatrix,quat
    anim=json.loads((common/'Characters/Animations/Items/Infinite/Rootstock/Fishing_Steady.blockyanim').read_text())
    nodes=anim['nodeAnimations']
    def xyz(key,axes):return np.array([key['delta'][k] for k in axes])
    p=xyz(nodes['R-Arm']['position'][frame],'xyz')+np.array([.5,-7.37,-23.88])
    r=np.eye(3)
    for name,joint in [('R-Arm',(0,-10,-1)),('R-Forearm',(0,-8,0)),('R-Hand',(0,-1,0))]:
        r=r@qmatrix(xyz(nodes[name]['orientation'][0],'xyzw'))
        p+=r@joint
    return p,r@qmatrix(quat('x',90)),878.

def check_visual_assets(items,gear):
    import struct
    import re
    core=catalog.RES
    folder=core/'Server/Item/Items/Infinite/Rootstock'
    common=core/'Common'
    from rootstock_models import MARKS
    from rootstock_species import SPECIES
    # Legacy item IDs stay fixed. Each registered creature must have one recognisable
    # mark on its three related items, and any role-specific harvest must match its jar.
    assert len(set(MARKS.values()))==len(MARKS)
    assert all(len(m.split())==9 and all(len(row)==9 for row in m.split()) for m in MARKS.values())
    for name,spec in catalog.CROPS.items():
        if not spec.role or name not in SPECIES: continue
        assert spec.role in MARKS,(name,spec.role)
        harvest=SPECIES[name][-1]
        if harvest in MARKS: assert harvest==spec.role,(name,spec.role,harvest)
        for key in (catalog.seed(name),catalog.essence(name),catalog.rs(name+'_Soul_Jar')):
            item=json.loads((folder/(key+'.json')).read_text())
            model=json.loads((common/item['Model']).read_text())
            assert any(n['name'].startswith('Stamp') for n in model['nodes']),key
    mature=set()
    textures=set()
    rigs=rods=0
    for key,(kind,*_) in items.items():
        if kind not in gear and kind not in ('Dagger','Crop'): continue
        path=folder/(key+'.json')
        if not path.exists(): continue  # Generated optional crops are checked in their own pack.
        doc=json.loads(path.read_text())
        if kind=='Crop':
            states=doc['BlockType']['State']['Definitions']
            for stage in [*range(7),7]:
                state=states['Stage'+str(stage) if stage<7 else 'RipeDefault']
                textures.add(state['CustomModelTexture'][0]['Texture'])
                if stage>=5:
                    assert state['Looping'] and (common/state['CustomModelAnimation']).is_file()
                    system=state['Particles'][0]['SystemId']
                    particle=core/'Server/Particles/Infinite/Rootstock'
                    assert (particle/(system+'.particlesystem')).is_file()
                    assert (particle/(system+'.particlespawner')).is_file()
                if stage==7:
                    model=common/state['CustomModel']
                    assert model.exists() and model not in mature,key
                    mature.add(model)
                    assert 'fullbright' not in model.read_text(),key
            continue
        rigs+=1
        model=json.loads((common/doc['Model']).read_text())
        assert model['format']=='character'
        for top in model['nodes']:
            assert top['shape']['settings']['isPiece'] and set(top['shape']['stretch'].values())=={1},key
        if 'Armor' not in doc:
            hand,=model['nodes']
            assert hand['name']==('L-Attachment' if kind=='Bow' else 'R-Attachment'),key
            assert hand['children'][0]['name']=='Origin_Projectile'
            assert hand['children'][0]['children'][0]['name']=='Origin_Item'
            assert doc['PlayerAnimationsId'] not in ('Item','Block'),key
        if kind in ('Spear','Staff'):
            tier=items[key][2]
            action=doc['Interactions']['Primary']['Interactions'][0]
            assert action['Type']=='Charging' and action['AllowIndefiniteHold']
            release=action['Next']
            if kind=='Spear':
                assert release['0']=='Spear_Stab' and release['1']['Next']['Type']=='RootstockThrow'
                path=core/'Server/Models/Infinite/Rootstock'/f'Rootstock_Spear_{tier}.json'
                assert (common/json.loads(path.read_text())['Model']).is_file()
            else:
                assert 'Parent' not in doc and len(release)==4
                for i in range(4):
                    shot=release[str(i*.5)]
                    assert shot['Type']=='RootstockBolt' and shot['Charge']==i
                    cfg=core/'Server/ProjectileConfigs/Infinite'/f'Rootstock_Bolt_{tier}_{i}.json'
                    impact=json.loads(cfg.read_text())['Interactions']['ProjectileHit']['Interactions'][0]
                    assert impact['DamageCalculator']['BaseDamage']['Projectile']==8+2*tier+10*i
        if kind=='Fishing_Rod':
            rods+=1
            anchor=hand['children'][0]
            origin=anchor['children'][0]
            top=max((n for n in origin['children'] if n['name'].startswith('Guide')),key=lambda n:n['position']['y'])
            assert all(abs(origin['position'][axis]+top['position'][axis])<.001 for axis in 'xyz'),key
            assert doc['PlayerAnimationsId']=='Rootstock_Fishing',key
            assert hand['name']=='R-Attachment' and all(hand['position'][a]==0 for a in 'xyz'),key
            # Compose the exported transforms down to the actual top ring.
            for n in (anchor,origin):
                assert n['orientation']==dict(x=0,y=0,z=0,w=1),key
            ring=tuple(sum(n['position'][a] for n in (anchor,origin,top))+top['shape']['offset'][a] for a in 'xyz')
            assert all(abs(x-y)<.001 for x,y in zip(ring,(0,105.6,15.9225))),(key,ring)
            for k in range(4):
                pos,rot,focal=rod_pose(common,k)
                x,y,z=pos+rot@ring
                assert z>0 and abs(-focal*x/z-129)<6 and abs(focal*y/z-260)<6,(key,k,x,y,z)
            cast=doc['Interactions']['Secondary']
            assert cast['RequireNewClick'] and cast['Interactions'][0]['Type']=='RootstockFish'
            swing=cast['Interactions'][0]['Next']
            assert swing['Effects']['ItemAnimationId']=='SwingDown' and swing['RunTime']>0
    assert rods==7
    family=json.loads((core/'Server/Item/Animations/Rootstock_Fishing.json').read_text())
    assert family['Parent']=='Sword' and 'SwingDown' not in family['Animations']
    grip=family['Animations']['Idle']['FirstPerson']
    assert (common/grip).is_file()
    for state in ('Idle','Crouch','Walk','WalkBackward','Run','RunBackward','Sprint',
                  'CrouchWalk','CrouchWalkBackward','FlyIdle','Fly','FlyFast','FlyBackward',
                  'FluidIdle','FluidWalk','FluidWalkBackward','FluidRun','Swim','SwimIdle',
                  'SwimBackward','SwimFast','SwimJump','SwimFloat','SwimSink','SwimDive',
                  'SwimDiveBackward','SwimDiveFast','ClimbIdle','ClimbUp','ClimbDown','ClimbLeft','ClimbRight'):
        pose=family['Animations'][state]
        assert pose['FirstPerson']==grip and pose['ThirdPerson'].endswith('.blockyanim'),state
    for part in ('Float','River_Darter'):
        ref=json.loads((core/'Server/Models/Infinite/Rootstock'/('Rootstock_'+part+'.json')).read_text())
        for field in ('Model','Texture'):
            assert ref[field].startswith('Items/') and (common/ref[field]).exists()
    bobber=json.loads((common/'Items/Infinite/Rootstock/Fishing/Float.blockymodel').read_text())
    eyelet,=[n for n in bobber['nodes'] if n['name']=='Float_Eyelet' and n['shape']['visible']]
    assert eyelet['position']==dict(x=0,y=7.4,z=0)
    silk=json.loads((core/'Server/Entity/Beams/Infinite/Rootstock_Silk_Line.json').read_text())
    from PIL import Image
    with Image.open(common/silk['TexturePath']) as strand:
        assert strand.size==(32,32) and strand.mode=='RGBA'
        assert strand.getcolors()==[(32*32,(41,46,52,255))]
    pixels=0
    for tex in textures:
        w,h=struct.unpack('>II',(common/tex).read_bytes()[16:24])
        assert max(w,h)<=2048,tex
        pixels+=w*h
    assert len(textures)<=len(mature)+2 and pixels<8_000_000,(len(textures),pixels)
    screen=(common/'UI/Custom/Pages/Infinite/Rootstock.ui').read_text()
    for control in ('Worn','Suit','Set','Fuel','FuelLabel','One','Eight','Max','In0','Out0'):
        row=next(s for s in screen.splitlines() if re.search(r'#'+control+r'\s*[{]',s))
        assert 'Visible: false;' in row and not re.search(r'Visible: false;\s*@\w+\s*=',row),row
    print('Checked',rigs,'equipment rigs,',len(mature),'mature models,',pixels,'crop texture pixels, machine defaults and fishing props.')


def check_pack():
    from rootstock_recipes import ITEMS, RECIPES, AUGMENTS, ENCHANTMENTS, GEAR, TIERS, CROPS, seed, essence, rs
    assert len(AUGMENTS)==55 and len(ENCHANTMENTS)==43
    pages=Counter(row[0] for row in RECIPES)
    roles=[c.role for c in CROPS.values() if c.role]
    assert len(roles)==len(set(roles))
    assert pages['Soulium_Spawner']==sum(c.spawn>0 for c in CROPS.values())+2
    assert pages['Gear']==len(GEAR)*len(TIERS)
    check_gear()
    check_visual_assets(ITEMS,GEAR)
    assert pages['Enchanter']==len(ENCHANTMENTS)
    assert pages['Augments']==len(AUGMENTS)
    assert pages['Seeds']==len(CROPS)
    assert pages['Seed_Reprocessor']==len(CROPS)
    assert {'Kinetic_Zinc_Bar','Kinetic_Brass_Billet','Kinetic_Chocolate_Bar','Kinetic_Honey_Block'} <= {
        c.material for c in CROPS.values()}
    assert not any(c.material=='Kinetic_Coupler_Bar' for c in CROPS.values())
    visited=set()
    seeds={}
    for page,tier,out,count,rule,cost in RECIPES:
        parts=[pair.rsplit(':',1) for pair in cost.split(',')]
        key=(page,out,tuple(id for id,q in parts))
        assert key not in visited, key
        visited.add(key)
        if page=='Seeds':
            seeds[out]={id:int(q) for id,q in parts}
        if page=='Ore_Infuser':
            for item,q in parts:
                if item.startswith('Rootstock_') and item.endswith('_Essence'):
                    if CROPS[item[10:-8]].tier==5: assert int(q)>=8,key
    recycled=[(out,q,cost) for page,_,out,q,_,cost in RECIPES if page=='Seed_Reprocessor']
    assert sorted(recycled)==sorted((essence(name),2,seed(name)+':1') for name in CROPS)
    for name,c in CROPS.items():
        bill=seeds[seed(name)]
        if name=='Inferium':
            assert bill=={'Plant_Seeds_Wheat':1,essence('Inferium'):8}
            continue
        assert bill[rs('Soulium_Seed_Base' if c.role else 'Prosperity_Seed_Base')]==1
        assert bill[essence(TIERS[c.tier-1])]==4
        assert len(bill)==3 and sum(bill.values())==9,(name,bill)
        if c.role: assert bill[rs(name+'_Soul_Jar')]==4
    core=catalog.RES
    files={p.stem for p in (core/'Server/Item/Items').rglob('*.json')}
    # Generated add-on resources live outside the base pack.
    stock={row.split('\t')[0] for row in (core/'Rootstock/Crops.tsv').read_text().splitlines()}
    additions=set()
    for name in set(CROPS)-stock:
        additions.update((catalog.crop(name),seed(name),essence(name)))
        if CROPS[name].role: additions.add(rs(name+'_Soul_Jar'))
        if CROPS[name].cluster: additions.add(rs(name+'_Cluster'))
    assert set(ITEMS)-additions==files,(files-set(ITEMS),set(ITEMS)-files-additions)
    check_farming_assets(core,stock)
    # Follow the survival path. Implicit sources are terrain, vanilla workbench, harvesting,
    # XP earned while carrying a capsule, and Enlightenment boss loot. No creative-only inputs.
    known={part.split(':')[0] for row in RECIPES for part in row[-1].split(',')}-set(ITEMS)
    known.update(rs(k) for k in ('Field_Guide','Grafting_Bench','Inferium_Ore','Prosperity_Ore','Soulium_Ore',
                                 'Deepslate_Inferium_Ore','Deepslate_Prosperity_Ore',
                                 'Soulstone','Inferium_Essence','Prosperity_Shard','Soulium_Dust'))
    while True:
        size=len(known)
        for page,tier,out,count,rule,cost in RECIPES:
            if rule.startswith('spawn') or not all(p.split(':')[0] in known for p in cost.split(',')): continue
            if rule=='crystal' and rs('Master_Infusion_Crystal' if out.endswith('_Block') else 'Infusion_Crystal') not in known: continue
            if tier==6 and rs('Awakening_Core') not in known: continue
            if page in ('Furnace','Enchanter','Ore_Infuser','Soul_Extractor','Seed_Reprocessor') and rs(page) not in known: continue
            known.add(out)
            if page=='Seeds':
                name=out.removeprefix('Plant_Seeds_Rootstock_')
                known.update((essence(name),catalog.crop(name)))
                if name!='Inferium': known.add(rs('Fertilized_Essence'))
        if rs('Experience_Capsule') in known: known.add(rs('Full_Experience_Capsule'))
        if {rs('Mystical_Enlightenment_Scroll'),rs('Tinkering_Table'),rs('Inferium_Sword')}<=known:
            known.add(rs('Cognizant_Dust'))
        if size==len(known): break
    if rs('Frost_Walker_Scroll') in known: known.add(rs('Frosted_Ice'))
    assert set(ITEMS)-known=={rs('Creative_Soulium_Dagger')},sorted(set(ITEMS)-known)
    for lang in (core/'Server/Languages').glob('*/rootstock.lang'):
        lines=[s.partition('=') for s in lang.read_text(encoding='utf-8-sig').splitlines() if not s.startswith('#')]
        keys=[key.strip() for key,sep,value in lines if sep and value.strip()]
        assert len(keys)==len(set(keys)),lang
        required={f'items.{id}.{part}' for id in files for part in ('name','description')}
        required.update(f'guide.lesson.{i}.{p}' for i in range(11) for p in ('title','line1','line2','line3'))
        required.update(('interactionHints.open','species.Fish','species.Goblin_Launcher'))
        missing=required-set(keys)
        assert not missing,(lang,sorted(missing)[:4])
    player=json.loads((core/'Server/Item/Items/Infinite/Rootstock/Rootstock_Record_Player.json').read_text())
    states=player['BlockType']['State']['Definitions']
    rows=(core/'Rootstock/Records.tsv').read_text().splitlines()
    assert len(rows)==len(states)==len(catalog.RECORDS)==21
    for i,row in enumerate(rows,1):
        record,sound=row.split('\t')
        assert ITEMS[record][3]==1
        state=states['Playing'+str(i)]
        assert state.get('Looping') and (core/'Common'/state['CustomModelAnimation']).is_file()
        assert 'AmbientSoundEventId' not in state  # one tracked audio source per playing block
        for suffix,loop in [('',False),('_Player',True)]:
            data=json.loads((core/'Server/Audio/SoundEvents/Infinite/Rootstock'/(sound+suffix+'.json')).read_text())
            layer=data['Layers'][0]
            assert layer['Looping']==loop and data['AudioCategory']=='AudioCat_SFX'
            song=core/'Common'/layer['Files'][0]
            assert song.read_bytes().startswith(b'OggS'),song
    print('Verified',len(ITEMS),'items,',len(RECIPES),'bills,',len(CROPS),'crops and all seed costs.')


def check_farming_assets(core,stock):
    from rootstock_catalog import CROPS, TIERS, seed, crop, essence, rs
    items=core/'Server/Item/Items/Infinite/Rootstock'
    tables=core/'Server/Drops/Infinite/Rootstock'
    checked=set()
    for name in stock:
        block=json.loads((items/(crop(name)+'.json')).read_text())['BlockType']
        config=block['Farming']
        states=block['State']['Definitions']
        assert config['StageSetAfterHarvest']=='Default' and config['StartingStageSet']=='Default'
        for stage in range(7):
            assert states['Stage'+str(stage)]['Gathering']['Soft']['ItemId']==seed(name)
        for grade in range(7):
            inferium=name=='Inferium'
            spec=CROPS[name]
            effective=grade in (spec.tier,6)
            group='Default' if not grade else 'Matched' if effective else 'Enriched'
            if inferium and grade:
                group={1:'Enriched',2:'Matched'}.get(grade,'Yield'+str(grade))
            ripe='Ripe'+group
            assert [s['State'] for s in config['Stages'][group]]==['Stage'+str(i) for i in range(7)]+[ripe]
            chance=spec.secondaryChance+(.1 if effective and spec.respectsEffectiveFarmland else 0)
            rate=round(min(1,chance)*100,6) if grade else 0
            expected=[('Single',essence(name),max(1,(grade+1)//2) if inferium else 1,100)]
            if inferium:
                if grade in (2,4,6): expected.append(('Single',essence(name),1,50))
            else:
                expected.append(('RootstockBonus',rs('Fertilized_Essence'),1,10))
                if rate: expected.append(('Single',essence(name),1,rate))
            if rate: expected.append(('RootstockBonus',seed(name),1,rate))
            for action in ('Harvest','Soft'):
                drop=states[ripe]['Gathering'][action]['DropList']
                if action=='Soft': expected.append(('Single',seed(name),1,100))
                if drop not in checked:
                    rules=json.loads((tables/(drop+'.json')).read_text())['Container']
                    assert rules['Type']=='Multiple'
                    found=[]
                    for roll in rules['Containers']:
                        item=roll['Item']
                        assert item['QuantityMin']==item['QuantityMax']
                        found.append((roll['Type'],item['ItemId'],item['QuantityMin'],roll['Weight']))
                    assert Counter(found)==Counter(expected),(drop,found,expected)
                    checked.add(drop)
                assert drop=='Drops_Rootstock_'+name+'_'+group+('_Break' if action=='Soft' else '')
    for tier in ('',*TIERS):
        can=rs((tier+'_' if tier else '')+'Watering_Can')
        buttons=json.loads((items/(can+'.json')).read_text())['Interactions']
        assert not buttons['Secondary']['RequireNewClick']
        assert ('Ability1' in buttons)==bool(tier)
        for mode in ('Adventure','Creative'):
            assert buttons['Secondary']['Settings'][mode]['Cooldown']['Cooldown']==.25
    for tier in TIERS:
        for tool in ('Pickaxe','Axe','Shovel','Hoe'):
            controls=json.loads((items/(rs(tier+'_'+tool)+'.json')).read_text())['Interactions']
            use,=controls['Ability1' if tool=='Hoe' else 'Secondary']['Interactions']
            assert use['Type']=='RootstockUse'
            if tool in ('Hoe','Shovel'): assert use['Effects']['ItemAnimationId']==('Till' if tool=='Hoe' else 'Dig')
            for action in ('Ability2','Ability3'):
                assert controls[action]==dict(RequireNewClick=True,Interactions=[dict(Type='RootstockAim')])
    assert len(checked)==6*len(stock)+8
    print('Verified',len(checked),'harvest and break tables, seed returns, all soil grades and seven can controls.')


def check_extensions():
    # Separate import in a fresh interpreter ensures the catalog is discovered before baking assets.
    with tempfile.TemporaryDirectory() as tmp:
        root=Path(tmp)
        resources=root/'mods/example/src/main/resources'
        base=resources/'Server/Item/Items/Example'
        base.mkdir(parents=True)
        for item,obj in [('Tester_Ingot_Sunrise',{}),('Tester_Hidden_Bar',{'Variant':True}),
                         ('Tester_Candy_Bar',{'Consumable':True}),('Tester_Real_Bar',{'BlockType':{'State':{'Variant':True}}}),
                         ('Other_Bar_Midnight',{}),('New_Lunar_Ingot',{}),('Tester_Dust_Cosmos',{}),
                         ('New_Flux_Infused_Ingot',{}),('New_Gem_Flux_Infused',{}),
                         ('New_Tin_Ingot',{}),('New_Dust_Tin',{}),('New_Shard_Dawn',{}),('New_Gem_Apatite',{}),
                         ('New_Draconium_Dust',{}),('New_Spirited_Crystal',{}),('New_Crystal_Engine',{'BlockType':{'Material':'Solid'}}),
                         ('New_Crystal_Saw',{'Tool':{}}),('New_Quiet_Dust',{'Variant':True}),('New_Dust_Small_Ash',{})]:
            (base/(item+'.json')).write_text(json.dumps(obj))
        metals={}
        for material in sorted(set(catalog.ORE_COSTS)-{'ruby','sapphire','uranium','zinc'}):
            family=material.title()
            name='Rock' if family=='Rock_Crystal' else family
            if family not in ('Tin','Apatite','Draconium','Saltpeter','Aquamarine'):
                source='New_'+family+('' if family=='Rock_Crystal' else '_Gem')
                (base/(source+'.json')).write_text('{}')
            ore={'Aquamarine':'New_Aquamarine_Shale','Apatite':'New_Ore_Apatite',
                 'Lead':'New_Lead_Ore_Stone'}.get(family,'New_'+family+'_Ore')
            (base/(ore+'.json')).write_text('{"BlockType":{}}')
            metals[name]=(ore,'Soil_Sand' if family=='Aquamarine' else 'Rock_Stone',catalog.ORE_COSTS[material])
        for material in ('Menril_Berries','Menril_Log','Menril_Sapling','Aquamarine','Marble_Raw','Saltpeter_Dust',
                         'Dust_Niter','Grains_Of_Infinity','Rubber','Uraninite','Steel_Energized','Quartz_Enriched_Iron'):
            (base/('New_'+material+'.json')).write_text(json.dumps({'Consumable':material=='Menril_Berries'}))
        # A hidden ore must not win over a real block registered by the same provider.
        (base/'New_Apatite_Ore.json').write_text('{"Variant":true,"BlockType":{}}')
        folder=resources/'Rootstock/Crops'
        folder.mkdir(parents=True)
        for item,name in [('Tester_Dust_Cosmos','Cosmos'),('Tester_Hidden_Bar','Hidden')]:
            declaration=dict(name=name,tier=5,color='cafed0',item=item,cost=9,amount=1,crux='Rootstock_Soulstone',
                             environments=['Default','Env_Dungeon_Goblin_Arena'],secondaryChance=.0375,
                             respectsEffectiveFarmland=False)
            (folder/(name+'.json')).write_text(json.dumps(declaration))
        elemental=('Blitz','Blizz','Basalz')
        for name in elemental:
            rod='Test_'+name+'_Rod'
            (base/(rod+'.json')).write_text('{}')
            (folder/(name+'.json')).write_text(json.dumps(dict(name=name,item=rod,color='a9cdf2',role='Test_'+name)))
        colors='white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue brown green red black'
        flowers={color:'Test_Flower_'+color for color in colors.split()}
        for item in flowers.values(): (base/(item+'.json')).write_text('{}')
        (folder/'flowers.json').write_text(json.dumps(dict(name='Mystical_Flower',color='ed7fcd',flowers=flowers)))
        before=set(catalog.CROPS)
        catalog.discover(root)
        extra=set(catalog.CROPS)-before
        assert extra=={'Sunrise','Real','Cosmos','Midnight','Lunar','Tin','Apatite','Draconium','Spirited','Dawn',
                       'Flux_Infused','Flux_Infused_Gem','Mystical_Flower','Menril','Grains_Of_Infinity','Rubber',
                       'Uraninite','Energized_Steel','Quartz_Enriched_Iron',*elemental,*metals},extra
        assert catalog.CROPS['Tin'].material=='New_Tin_Ingot'
        for n,expected in [('Tin',(3,8,4)),('Apatite',(2,8,16)),('Draconium',(5,8,1)),('Spirited',(5,9,1)),('Dawn',(5,9,1)),
                           ('Flux_Infused',(4,8,3)),('Flux_Infused_Gem',(5,8,1))]:
            c=catalog.CROPS[n]
            assert (c.tier,c.consumed,c.produced)==expected
        import rootstock_extensions
        dest=root/'generated'
        rootstock_extensions.build(dest)
        seeds={p.stem for p in dest.rglob('Plant_Seeds_Rootstock*.json')}
        assert {catalog.seed(n) for n in extra}<=seeds
        rules={v[0]:v[6:] for v in (row.split('\t') for row in (dest/'Rootstock/ExtraCrops.tsv').read_text().splitlines())}
        assert rules['Cosmos']==['Rootstock_Soulstone','Default,Env_Dungeon_Goblin_Arena','0.0375','0']
        assert rules['Tin']==[]
        for group in ('Enriched','Matched'):
            drops=dest/'Server/Drops/Infinite/Rootstock'/('Drops_Rootstock_Cosmos_'+group+'.json')
            bonus=[v['Weight'] for v in json.loads(drops.read_text())['Container']['Containers']
                   if v['Item']['ItemId'] in (catalog.essence('Cosmos'),catalog.seed('Cosmos'))]
            assert bonus==[100,3.75,3.75],bonus
        bills=(dest/'Rootstock/ExtraRecipes.tsv').read_text().splitlines()
        participants=[{out,*(item.split(':')[0] for item in cost.split(','))}
                      for _,_,out,_,_,cost in (row.split('\t') for row in bills)]
        for name in extra:
            ids={catalog.seed(name),catalog.essence(name)}
            secondary={'Menril':2,'Saltpeter':1,'Aquamarine':1,'Mystical_Flower':15}.get(name,0)
            assert sum(bool(items & ids) for items in participants)==3+(name in metals)+secondary,name
        for output,n,ingredients in [('Menril_Berries',8,'Menril:3'),('Menril_Log',16,'Menril:3'),
                ('Menril_Sapling',8,'Menril:2,Nature:1'),('Marble_Raw',16,'Marble:8,Aquamarine:1'),
                ('Dust_Niter',8,'Saltpeter:3'),('Saltpeter_Dust',8,'Saltpeter:3')]:
            costs=','.join(catalog.essence(key)+':'+amount for key,amount in (x.split(':') for x in ingredients.split(',')))
            assert any(row.startswith('Produce\t') and row.endswith(f'\tNew_{output}\t{n}\t\t{costs}') for row in bills),output
        print('Verified dual saltpeter products, raw marble and three Menril outputs.')
        expected_ores={f'Ore_Infuser\t0\t{ore}\t1\t\t{host}:1,{catalog.essence(name)}:{cost}'
                       for name,(ore,host,cost) in metals.items()}
        observed={line for line in bills if line.startswith('Ore_Infuser\t')}
        assert observed==expected_ores,observed.symmetric_difference(expected_ores)
        print('Verified',len(metals),'add-on ore bills with temporary providers and a hidden variant.')
        for name in elemental:
            crop=catalog.CROPS[name]
            assert (crop.role,crop.souls,crop.extract,crop.tier,crop.consumed,crop.produced)==('Test_'+name,6,10,3,8,6)
            jar=catalog.rs(name+'_Soul_Jar')
            assert any(dest.rglob(jar+'.json'))
            assert any(row.startswith('Soul_Extractor\t') and jar in row and 'extract:10' in row for row in bills)
            assert any(row.startswith('Seeds\t') and jar+':4' in row for row in bills)
            assert not any(row.startswith('Soulium_Spawner\t') and jar in row for row in bills)
        cluster=catalog.rs('Mystical_Flower_Cluster')
        assert any(dest.rglob(cluster+'.json'))
        assert any(row.startswith('Seeds\t') and cluster+':4' in row for row in bills)
        assert any(row.startswith('Craft\t') and cluster in row and
                   all(flowers[k]+':1' in row for k in ('cyan','orange','pink','red')) for row in bills)
        outputs={row.split('\t')[2] for row in bills if row.startswith('Produce\t2\t') and
                 row.endswith('\t6\t\tRootstock_Mystical_Flower_Essence:3')}
        assert outputs==set(flowers.values()),outputs
        print('Verified three optional soul families and all 16 flower outputs with temporary providers.')
        assert all('Tester_Hidden_Bar' not in row and 'Tester_Candy_Bar' not in row for row in bills)


def check_production(files,recipes):
    """Require a distinct selectable product with the complete input bill for each base recipe."""
    # Host IDs omit the mod prefix here. Other Hytale items retain their native names.
    products={
        'amethyst':'ingredient_crystal_purple','armadillo_scute':'ingredient_hide_scaled',
        'arrow':'weapon_arrow_crude','basalt':'rock_basalt','blackstone':'rock_volcanic_cobble',
        'bone':'ingredient_bone_fragment','cactus':'plant_cactus_1','calcite':'rock_calcite',
        'charcoal':'ingredient_charcoal','chicken':'food_chicken_raw','chorus_fruit':'plant_fruit_spiral',
        'clay_ball':'soil_clay','cobbled_deepslate':'rock_slate_cobble','cobblestone':'rock_stone_cobble',
        'copper_ingot':'ingredient_bar_copper','creeper_head':'creeper_skull','zombie_head':'zombie_skull','diamond':'rock_gem_diamond',
        'dirt':'soil_dirt','dripstone':'rock_stone_stalactite_large','emerald':'rock_gem_emerald',
        'ender_eye':'ingredient_rune_shard','flint':'soil_pebbles','glow_ink_sac':'ingredient_motes_light',
        'glowstone_dust':'ingredient_crystal_yellow','gold_ingot':'ingredient_bar_gold',
        'grass_block':'soil_grass','gravel':'soil_gravel','heart_of_the_sea':'ingredient_life_essence_concentrated',
        'honey_bottle':'kinetic_honey_bottle','honeycomb':'kinetic_sealing_wax','ice':'rock_ice',
        'iron_ingot':'ingredient_bar_iron','kelp':'plant_seaweed_grass','lily_pad':'plant_flower_water_duckweed',
        'magma_cream':'magma_cream','mud':'soil_mud','mutton':'food_wildmeat_raw',
        'mycelium':'soil_dirt_poisoned','nautilus_shell':'ingredient_chitin_sturdy',
        'nether_bricks':'rock_volcanic_brick','nether_wart':'plant_reeds_poison','obsidian':'rock_gem_voidstone',
        'packed_ice':'rock_ice_permafrost','podzol':'soil_dirt_lush','pointed_dripstone':'rock_stone_stalactite_small',
        'poisonous_potato':'plant_fruit_poison','porkchop':'food_pork_raw','pufferfish':'fish_pufferfish_item',
        'pumpkin':'plant_crop_pumpkin_item','purpur_block':'rock_kenolite','quartz':'nether_quartz',
        'rabbit':'food_wildmeat_raw','rabbit_foot':'rabbit_foot','rabbit_hide':'ingredient_hide_soft',
        'redstone':'ingredient_crystal_red','resin_clump':'ingredient_tree_sap',
        'rotten_flesh':'rotten_flesh','sculk':'rock_gem_voidstone',
        'sculk_catalyst':'ingredient_void_essence','sculk_vein':'plant_vine_wall_poisoned','snow_block':'soil_snow',
        'soul_sand':'soil_sand_ashen','soul_soil':'soil_dirt_burnt','spider_eye':'ingredient_sac_venom',
        'stone':'rock_stone','string':'ingredient_spider_silk','sugar_cane':'plant_reeds_water','tuff':'rock_shale',
        'white_wool':'ingredient_fabric_scrap_wool','andesite':'rock_aqua','diorite':'rock_chalk',
        'granite':'rock_marble','apple':'plant_fruit_apple','beetroot':'plant_crop_turnip_item',
        'carrot':'plant_crop_carrot_item','cocoa_beans':'plant_fruit_coconut','potato':'plant_crop_potato_item',
        'wheat':'plant_crop_wheat_item','bamboo':'wood_bamboo_trunk','vine':'plant_vine_hanging',
        'beef':'food_beef_raw','leather':'ingredient_leather_medium','brown_mushroom':'plant_crop_mushroom_cap_brown',
        'red_mushroom':'plant_crop_mushroom_cap_red','cod':'food_fish_raw','salmon':'fish_salmon_item',
        'tropical_fish':'fish_clownfish_item','crimson_fungus':'plant_crop_mushroom_block_red',
        'warped_fungus':'plant_crop_mushroom_block_blue','crimson_nylium':'soil_grass_burnt',
        'warped_nylium':'soil_grass_cold','crimson_stem':'wood_fire_trunk','warped_stem':'wood_azure_trunk',
        'egg':'food_egg','feather':'ingredient_feathers_light','prismarine_crystals':'ingredient_crystal_cyan',
        'prismarine_shard':'ingredient_crystal_white','red_sand':'soil_sand_red','sand':'soil_sand',
        'sculk_sensor':'signals_vibration_sensor','sculk_shrieker':'signals_bell'
    }
    inputs={'glass_bottle':'potion_empty','bucket':'infinite_canister','nautilus_shell':'ingredient_chitin_sturdy',
            'potato':'plant_crop_potato_item'}
    for name in ('water','milk','lava'):
        products[name+'_bucket']='infinite_canister_'+name
    for source,tree in zip('acacia birch cherry dark_oak jungle mangrove oak pale_oak spruce'.split(),
                           'palo birch wisteria_wild redwood jungle banyan oak ash fir'.split(),strict=True):
        products[source+'_log']='wood_'+tree+'_trunk'
        products[source+'_leaves']='plant_leaves_'+tree
        products[source+('_propagule' if source=='mangrove' else '_sapling')]='plant_sapling_'+('spruce' if tree=='fir' else tree)
    for species,tint in zip('brain bubble fire horn tube'.split(),'pink purple red yellow blue'.split(),strict=True):
        for suffix,form in [('','bush'),('_block','block'),('_fan','model')]:
            products[species+'_coral'+suffix]='plant_coral_'+form+'_'+tint
    for name in 'black blue brown cyan gray green light_blue light_gray lime magenta orange pink purple red white yellow'.split():
        shade={'brown':'beige','gray':'grey','light_gray':'greylight','light_blue':'ocean','magenta':'scarlet'}.get(name,name)
        products[name+'_dye']=inputs['dyes/'+name]=shade+'_pigment'
        inputs[name+'_concrete_powder']='soil_clay_'+shade
        products[name+'_concrete']=shade+'_concrete' if shade in ('beige','greylight','ocean','scarlet') else 'soil_clay_smooth_'+shade
    discs='11 13 blocks cat chirp far mall mellohi stal strad wait ward 5 creator creator_music_box lava_chicken otherside pigstep precipice relic tears'
    wildlife='bat chick bunny frog fox duck owl flamingo raven lamb sparrow gecko golem_frost golem_earth golem_sand chicken wolf emberwulf bear_grizzly bison moose_bull'
    for name,call in zip(discs.split(),wildlife.split(),strict=True):
        products['music_disc_'+name]=call+'_record'
    def key(out,n,bill):
        return out,n,tuple(sorted(bill.items()))
    live=Counter(key(*r) for r in recipes)
    assert len(files)==219
    for name,data in files.items():
        parts=[data['key'][c] for row in data.get('pattern',[]) for c in row if c!=' ']+data.get('ingredients',[])
        items=[v.split(':')[-1] for v in parts]
        expected=key(products.get(name,name),data['result'].get('count',1),Counter(inputs.get(i,i) for i in items))
        assert live[expected]>0,(name,expected)
        live[expected]-=1
    print('Matched',len(files),'base produce recipes with host outputs, yields and complete ingredient lists.')
    return products


def check_machines(upstream):
    """Tie the energy budgets used on a live server to the upstream machines and tiers."""
    import re
    path=catalog.ROOT/'tools/selftest/src/main/java/com/hytaleinfinite/selftest/RootstockTests.java'
    test=path.read_text(encoding='utf8')
    def budget(name):
        match=re.search(r'int\[\] '+name+r'=\{([0-9,]+)\};',test)
        assert match, name
        return [int(t) for t in match[1].split(',')]
    source=(upstream/'api/machine/MachineUpgradeTier.java').read_text()
    tiers=re.findall(r'([A-Z_]+)\(CropTier\.\w+, ([\d.]+)D, (\d+), (\d+), (\d+)\)',source)
    assert [t[0] for t in tiers]==[t.upper() for t in catalog.TIERS]
    times=[1.0]+[float(t[1]) for t in tiers]
    costs=[1]+[int(t[2]) for t in tiers]
    assert [tuple(map(int,t[3:])) for t in tiers]==[(i+1,i) for i in range(1,7)]
    machines={'EssenceFurnace':3,'Reprocessor':3,'OreInfuser':4,'SoulExtractor':3,'SouliumSpawner':2,'Harvester':16}
    for name,slots in machines.items():
        src=(upstream/'tileentity'/(name+'TileEntity.java')).read_text()
        values={k:int(v) for k,v in re.findall(r'public static final int (\w+) = (\d+);',src)}
        assert values['FUEL_TICK_MULTIPLIER']==20 and values['FUEL_CAPACITY']==80000
        assert re.search(r'CItemStacksHandler\.create\('+str(slots)+',',src),name
        short=name in ('SoulExtractor','Harvester')
        assert [max(1,int(values['OPERATION_TIME']*m)) for m in times]==budget('shortCycle' if short else 'normal'),name
        assert [values['FUEL_USAGE']*m for m in costs]==[v*(2 if short else 1) for v in budget('price')],name
        if name=='Harvester':
            assert values['BASE_RANGE']==1 and values['SCAN_FUEL_USAGE']==10
        if name=='SouliumSpawner':
            assert values['SPAWN_RADIUS']==3
    print('Matched timing, power, capacity and slot counts for six machines at seven upgrade levels.')


def check_gear(recipes=None):
    """Check every cumulative bill, then expand upstream tier components independently."""
    from rootstock_recipes import RECIPES, RES, GEAR, TIERS, ELEMENTS, rs, essence
    gear=[row for row in RECIPES if row[0]=='Gear']
    shipped=[line for line in (RES/'Rootstock/Recipes.tsv').read_text().splitlines() if line.startswith('Gear\t')]
    assert shipped==['\t'.join(map(str,row)) for row in gear], 'Regenerate the shipped gear bills'
    source={'Helm':'helmet','Cuirass':'chestplate','Greaves':'leggings','Gauntlets':'boots'}
    upstream=0
    def spec(path):
        return json.loads((recipes/(path+'.json')).read_text())
    def host(id):
        return rs(id.split(':')[-1].title())
    for _,tier,out,count,tool,inputs in gear:
        assert count==1 and out==rs(TIERS[tier-1]+'_'+tool)
        can=tool=='Watering_Can'
        if tier<6:
            need=Counter({GEAR[tool]:1,rs('Prosperity_Ingot'):tier*(4 if can else 2)})
            need[rs('Mystical_Fertilizer') if can else rs('Prosperity_Gemstone')]=tier*(4 if can else 2)
            need.update({essence(t):8 for t in TIERS[:tier]})
        else:
            need=Counter({rs('Supremium_'+tool):1,rs('Awakened_Supremium_Ingot'):4 if can else 2})
            if not can: need[rs('Awakened_Supremium_Gemstone')]=2
            need.update({essence(e):40 for e in ELEMENTS})
        actual={a:int(b) for a,b in (entry.split(':') for entry in inputs.split(','))}
        assert actual==dict(need),(out,actual,need)
        if recipes is None or tool=='Staff': continue
        suffix=source.get(tool,tool.lower())
        parts=Counter()
        if tier==6:
            row=spec('gear/awakened_supremium_'+suffix)
            assert row['input']=='mysticalagriculture:supremium_'+suffix
            parts[rs('Supremium_'+tool)]=1
            parts.update(host(id) for id in row['ingredients'])
            for e in row['essences']: parts[host(e['ingredient'])]+=e['count']
        else:
            parts[GEAR[tool]]=1
            for i,t in enumerate(TIERS[:tier]):
                row=spec('gear/'+t.lower()+'_'+suffix)
                if i: assert row['key']['S']=='mysticalagriculture:'+TIERS[i-1].lower()+'_'+suffix
                for ch in ''.join(row['pattern']):
                    if ch in ' S': continue
                    part=row['key'][ch].split(':')[-1]
                    if part.endswith(('_ingot','_gemstone')):
                        parts.update(host(id) for id in spec(part)['ingredients'])
                    else: parts[host(part)]+=1
        assert parts==actual,(out,parts,actual)
        upstream+=1
    if recipes is not None:
        assert upstream==len(list((recipes/'gear').glob('*.json')))==102
        print('Matched',upstream,'upstream gear prices and all',len(gear),'cumulative equipment bills.')


def check_reference(root,coverage=None):
    """Compare public IDs and bill quantities from a local reference checkout. No external assets are imported."""
    import re
    from rootstock_recipes import RECIPES, AUGMENTS, CROPS, ITEMS
    main=root/'src/main'
    init=main/'java/com/blakebr0/mysticalagriculture/init'
    settings=(catalog.ROOT/'mods/rootstock/src/main/java/com/hytaleinfinite/rootstock/Settings.java').read_text()
    defaults=dict(re.findall(r'\b(?:boolean|double|int) (\w+)=([.\w]+);',settings))
    upstream=(init.parent/'config/ModConfigs.java').read_text()
    options=re.findall(r'\.define(?:InRange)?\("(\w+)", ([\w.]+)',upstream)
    assert len(options)==19
    for name,value in options:
        host=name.replace('witherDrops','bossDrops')
        expected=json.loads(value)
        actual=defaults[host]
        assert json.loads(('0' if actual.startswith('.') else '')+actual)==expected,(host,value,actual)
        assert '"'+host[0].upper()+host[1:]+'"' in settings,host
    print('Matched',len(options),'common configuration defaults.')
    check_machines(init.parent)
    terrain=(catalog.ROOT/'mods/rootstock/src/main/java/com/hytaleinfinite/rootstock/Deposits.java').read_text()
    gen=main/'resources/data/mysticalagriculture/worldgen'
    for name in ['prosperity_ore','inferium_ore','soulstone']:
        entries=json.loads((gen/'placed_feature'/(name+'.json')).read_text())['placement']
        by_type={v['type'].split(':')[-1]:v for v in entries}
        shape=json.loads((gen/'configured_feature'/(name+'.json')).read_text())['config']
        span=by_type['height_range']['height']
        assert span['type']=='minecraft:uniform' and 'in_square' in by_type
        offset=0 if name=='soulstone' else 64
        low,high=(span[k+'_inclusive']['absolute']+offset for k in ['min','max'])
        row=name.removesuffix('_ore').upper()+'('+','.join(map(str,[by_type['count']['count'],shape['size'],low,high]))+')'
        assert row in terrain,row
    print('Matched three terrain deposit sizes, uniform height bands and counts per 16 by 16 area.')
    shipped={item.lower() for item in ITEMS}
    # Both altar installations, their activation wand and their essence vessels are replaced as a unit.
    replaced={'infusion_altar','awakening_altar','infusion_pedestal','awakening_pedestal','essence_vessel','wand'}
    assert {'rootstock_grafting_bench','rootstock_awakening_core'}<=shipped
    excluded=replaced|{'mystical_flower_agglomeratio'}  # requires Botania
    registered=set()
    for registry in ('ModItems','ModBlocks'):
        text=(init/(registry+'.java')).read_text(encoding='utf8')
        registered.update(re.findall(r'\bregister\w*\("([a-z_0-9]+)"',text))
    assert excluded<registered and len(registered)==268
    equivalents={'_helmet':'_helm','_chestplate':'_cuirass','_leggings':'_greaves','_boots':'_gauntlets',
                 '_agglomeratio':'_cluster'}
    for name in sorted(registered-excluded):
        key=name
        for source,target in equivalents.items():
            if key.endswith(source): key=key.removesuffix(source)+target
        if name.endswith(('_scythe','_sickle')):
            key=key.replace('wooden_', 'wood_').replace('golden_', 'gold_').replace('netherite_', 'adamantite_')
        item='plant_crop_rootstock_inferium_block' if name=='inferium_crop' else 'rootstock_'+key
        assert item in shipped,(name,item)
    print('Matched',len(registered-excluded),'static items and blocks, plus the Grafting Bench and Awakening Core.')

    source=(main/'java/com/blakebr0/mysticalagriculture/lib/ModCrops.java').read_text(encoding='utf8')
    recipes=main/'resources/data/mysticalagriculture/recipe'
    check_gear(recipes)
    # The optional external integrations begin at Rubber on 26.1.
    assert 'public static final Crop RUBBER' in source
    base=source.split('public static final Crop RUBBER')[0]
    tiers='ELEMENTAL ONE TWO THREE FOUR FIVE'.split()
    types=re.findall(r'public static final Crop ([A-Z_]+) = .*?CropTier\.([A-Z]+), CropType\.([A-Z]+)',base)
    assert len(types)==52
    available={a.lower() for a in CROPS}
    mob_source=(main/'java/com/blakebr0/mysticalagriculture/lib/ModMobSoulTypes.java').read_text(encoding='utf8')
    sizes={k:int(v) for k,v in re.findall(r'new MobSoulType\(MysticalAgriculture.resource\("([a-z_]+)"\).*?, (\d+), ',mob_source)}
    for crop,level,kind in types:
        c=CROPS[crop.title()]
        assert c.tier==max(1,tiers.index(level)),crop
        assert bool(c.role)==(kind=='MOB'),crop
        if c.role: assert c.souls==sizes[crop.lower()],crop
    print('Matched',len(types),'direct base crops with tiers, types and jar capacities.')
    def rows(page):
        for group,tier,out,q,special,fees in RECIPES:
            if group==page:
                yield out.lower().removeprefix('rootstock_'),q,{
                    name.lower().removeprefix('rootstock_'):int(n) for name,n in
                    (part.rsplit(':',1) for part in fees.split(','))}
    def entries(group):
        files=list((recipes/group).glob('*.json'))
        assert files,group
        return {p.stem:json.loads(p.read_text(encoding='utf8')) for p in files}
    # Test reference tiers and exchange rates for future material integrations without
    # making unavailable external mods a dependency or baking test items into the release.
    optional=re.findall(r'public static final Crop ([A-Z_]+) = .*?CropTier\.([A-Z]+), CropType\.([A-Z]+)',source[len(base):])
    assert len(optional)==84
    rates={}
    for path in (recipes/'essence').glob('*/*.json'):
        spec=json.loads(path.read_text(encoding='utf8'))
        inputs=[spec['key'][a] for line in spec.get('pattern',[]) for a in line if a!=' ']+spec.get('ingredients',[])
        if inputs and isinstance(inputs[0],str) and inputs[0].endswith('_essence') and all(i==inputs[0] for i in inputs):
            key=inputs[0].split(':')[-1].removesuffix('_essence')
            rates.setdefault(key,set()).add((len(inputs),spec['result'].get('count',1)))
    hosts={'certus_quartz':'prism','fluix':'phase_crystal'}
    active={k.lower():v for k,v in CROPS.items()}
    conditional={'blizz','blitz','basalz','mystical_flower'}
    for name,level,kind in optional:
        key=name.lower()
        if key in conditional:
            if key=='mystical_flower':
                colors=[v for k,v in entries('essence/botania').items() if k.endswith('_mystical_flower')]
                assert len(colors)==16 and all(v['result']['count']==6 for v in colors)
                assert level=='TWO' and rates[key]=={(3,6)}
                cluster=json.loads((recipes/'mystical_flower_agglomeratio.json').read_text(encoding='utf8'))
                assert {v.split(':')[1].removesuffix('_mystical_flower') for v in cluster['key'].values()}=={'cyan','orange','pink','red'}
            else:
                assert level=='THREE' and kind=='MOB' and sizes[key]==6 and rates[key]=={(8,6)},key
                assert entries('souls')[key+'_rod']['result']['souls']==.5
            continue
        crop=active.get(hosts.get(key,key))
        if crop:
            assert bool(crop.role)==(kind=='MOB'),name
            tier,cost,output=crop.tier,crop.consumed,crop.produced
        else:
            tier,cost,output=catalog.OPTIONAL[key.removesuffix('_crystal').removesuffix('_ingot')]
        assert tier==tiers.index(level),name
        # Chisel's Basalt has no single-essence bill. The base ice + nether bill is checked below.
        if key!='basalt': assert (cost,output) in rates[key],(name,cost,output,rates[key])
    print('Matched',len(optional),'optional crop tiers and single-essence rates including conditional mob and flower providers.')
    produce=list(rows('Produce'))
    materials=check_production(entries('essence/minecraft'),produce)
    materials.update({'diamond_hoe':'tool_hoe_thorium','diamond_sword':'weapon_sword_thorium',
        'diamond_pickaxe':'tool_pickaxe_thorium','diamond_shovel':'tool_shovel_thorium',
        'iron_hoe':'tool_hoe_iron','iron_pickaxe':'tool_pickaxe_iron','iron_shovel':'tool_shovel_iron',
        'iron_sword':'weapon_sword_iron','iron_axe':'tool_hatchet_iron','golden_pickaxe':'tool_pickaxe_iron',
        'gems/diamond':'rock_gem_diamond','ingots/gold':'ingredient_bar_gold','torch':'furniture_crude_torch',
        'glowstone':'glowstone_block','mushroom_stew':'food_salad_mushroom','pumpkin_pie':'food_pie_pumpkin',
        'leathers':'ingredient_leather_light','nether_star':'cognizant_dust','quartz_block':'nether_quartz_block',
        'stairs':'rock_stone_stairs','wool':'ingredient_fabric_scrap_wool','amethyst_shard':'ingredient_crystal_purple',
        'bow':'weapon_shortbow_iron','cocoa_beans':'kinetic_chocolate_bar','firework_rocket':'ingredient_powder_boom',
        'fishes':'food_fish_raw','glass_bottle':'potion_empty','iron_block':'ingredient_bar_iron',
        'lead':'ingredient_strap_leather','lightning_rod':'ingredient_lightning_essence','piston':'kinetic_mechanical_piston',
        'prismarine_shard':'ingredient_crystal_cyan','rose_bush':'plant_flower_common_red','spectral_arrow':'weapon_arrow_iron'})
    def material(v):
        name=v.split(':')[-1]
        return materials.get(name,name)
    # Validate the resource itself, not just the four-by-four tier formula.
    seed_materials=materials|{'logs':'wood_oak_trunk','ingots/iron':'ingredient_bar_iron',
        'gems/emerald':'rock_gem_emerald','gems/lapis':'lapis_lazuli','gems/quartz':'nether_quartz',
        'dusts/redstone':'ingredient_crystal_red','dusts/glowstone':'ingredient_crystal_yellow',
        'sculk':'ingredient_crystal_void','experience_capsule':'full_experience_capsule'}
    specified=dict(re.findall(r'public static final Crop ([A-Z_]+) = .*?LazyIngredient\.\w+\("\w+:([^"]+)"',base))
    assert len(specified)==len(types)
    seeds={out.removeprefix('plant_seeds_rootstock_'):bill for out,q,bill in rows('Seeds') if q==1}
    for name,key in specified.items():
        if name=='INFERIUM': continue
        expected=seed_materials.get(key,key.replace('_agglomeratio','_cluster'))
        if key=='soul_jar':
            expected=name.lower()+'_soul_jar'
        assert seeds[name.lower()].get(expected)==4,(name,key,expected,seeds[name.lower()])
    tags=recipes.parent/'tags/block/always_effective_farmland.json'
    assert 'mysticalagriculture:awakened_supremium_farmland' in json.loads(tags.read_text())['values']
    for name in ('prudentium','tertium','imperium','supremium'):
        for suffix,crystal in [('block_combine','master_infusion_crystal'),('essence','infusion_crystals')]:
            ref=json.loads((recipes/f'{name}_{suffix}.json').read_text())
            key=ref['key']
            assert key['X'].split(':')[-1]==crystal
            out=ref['result']['id'].split(':')[-1]
            assert (out,1,{key['#'].split(':')[-1]:4}) in list(rows('Refine'))
    for name in ('inferium_ore','prosperity_ore','deepslate_inferium_ore','deepslate_prosperity_ore','soulium_ore'):
        loot=json.loads((recipes.parent/'loot_table/blocks'/(name+'.json')).read_text())
        drop=loot['pools'][0]['entries'][0]['children'][1]
        amount=drop['functions'][0]['count']
        path=catalog.RES/'Server/Drops/Infinite/Rootstock'/('Drops_Rootstock_'+name.title()+'.json')
        item=json.loads(path.read_text())['Container']['Item']
        assert item['ItemId'].lower()=='rootstock_'+drop['name'].split(':')[-1]
        assert (item['QuantityMin'],item['QuantityMax'])==(amount['min'],amount['max'])
    print('Matched all seed materials, master crystal gates, universal soil and five mining tables.')
    # Count shaped positions and shapeless stacks, including all four reverse refinements.
    table=[r for p in ('Craft','Refine','Pack') for r in rows(p)]
    craft_materials=materials|{
        'ingots/iron':'ingredient_bar_iron','dusts/redstone':'ingredient_crystal_red',
        'stones':'rock_stone','wheat_seeds':'plant_seeds_wheat','bone_meal':'ingredient_bone_fragment',
        'bone_block':'ingredient_bone_fragment','glass_blocks/colorless':'clear_glass',
        'farmland':'soil_dirt_tilled','furnace':'bench_furnace','enchanting_table':'rock_gem_sapphire',
        'wither_skeleton_skull':'wither_skeleton_skull','golden_sword':'weapon_sword_iron'}
    fixed=set(('infusion_crystal master_infusion_crystal upgrade_base machine_frame enchanter harvester '
               'ore_infuser seed_reprocessor soul_extractor soulium_spawner furnace soul_glass '
               'experience_bottle experience_capsule soul_jar blank_record blank_augment blank_skull '
               'tinkering_table mystical_fertilizer mystical_fertilizer_better prosperity_seed_base '
               'soulium_seed_base soulium_dagger witherproof_glass witherproof_block witherproof_bricks').split())
    tiered=re.compile(r'(?:prosperity|soulium|inferium|prudentium|tertium|imperium|supremium|awakened_supremium)_'
                      r'(?:block(?:_uncraft|_combine)?|ingot(?:_block(?:_uncraft)?|_recraft|_uncraft)?|'
                      r'gemstone(?:_block(?:_uncraft)?)?|growth_accelerator|farmland|upgrade|essence(?:_uncraft)?)$')
    covered=set()
    for p in recipes.glob('*.json'):
        if p.stem=='awakened_supremium_upgrade' or not (tiered.fullmatch(p.stem) or p.stem in fixed): continue
        doc=json.loads(p.read_text())
        layout=[doc['key'][ch] for row in doc.get('pattern',[]) for ch in row if ch!=' ']+doc.get('ingredients',[])
        request=Counter()
        for value in layout:
            raw=value.split(':')[-1]
            if raw not in ('master_infusion_crystal','infusion_crystals'):
                request[craft_materials.get(raw,raw)]+=9 if raw=='bone_block' else 1
        result=doc['result']
        expected=(result['id'].split(':')[-1],result.get('count',1),request)
        assert expected in table,(p.stem,expected)
        covered.add(p.stem)
    assert len(covered)==136
    print('Matched',len(covered),'core crafting, refining, upgrade and packing bills.')
    # Account for every top-level recipe, including alternate ways to make the same item.
    # A material key describes the pack equivalent used for crafting that particular product.
    extra=craft_materials|{
        'bowl':'container_bucket','hoes':'tool_hoe_crude','book':'blank_book','guide_book':'field_guide',
        'rods/wooden':'ingredient_stick','ingots/copper':'ingredient_bar_copper',
        'planks':'wood_oak_trunk','stone_tool_materials':'rock_stone',
        'netherite_upgrade_smithing_template':'upgrade_base','short_grass':'soil_grass',
        'purpur_block':'soil_clay_purple','nether_wart':'plant_crop_mushroom_cap_red',
        'prismarine_shard':'rock_quartzite','honeycomb':'kinetic_honey_block',
        'ores/prosperity':'prosperity_ore','ores/inferium':'inferium_ore','ores/soulium':'soulium_ore',
        **{'dyes/'+n:'plant_flower_common_'+n for n in ('cyan','orange','pink','lime')}}
    def component(value):
        if isinstance(value,dict):
            jar=value['components']['mysticalagriculture:soul_jar']
            name=jar['type'].split(':')[-1]
            assert CROPS[name.title()].souls==jar['souls'],name
            return name+'_soul_jar'
        name=value.split(':')[-1]
        if name.endswith(('_sickle','_scythe')):
            return name.replace('wooden_','wood_').replace('golden_','gold_').replace('netherite_','adamantite_')
        return extra.get(name,name.replace('_agglomeratio','_cluster'))
    extra_counts=Counter()
    for p in recipes.glob('*.json'):
        if p.stem in covered|excluded|{'awakened_supremium_upgrade','awakened_supremium_block_awakening','soul_jar_empty'}:
            continue
        data=json.loads(p.read_text())
        kind=data['type'].split(':')[-1]
        where='Craft'
        inputs=[data['key'][c] for row in data.get('pattern',[]) for c in row if c!=' ']+data.get('ingredients',[])
        target=component(data['result']['id'])
        if kind=='smelting':
            where='Furnace'
            inputs=[data['ingredient']]
        elif kind=='smithing_transform':
            inputs=[data[key] for key in ('base','addition','template')]
        elif kind=='infusion':
            inputs.append(data['input'])
        elif p.stem=='inferium_seeds':
            where='Seeds'
            target='plant_seeds_rootstock_inferium'
        elif p.stem.startswith('soulstone'):
            where='Pack'
        expected=(target,data['result'].get('count',1),Counter(component(i) for i in inputs))
        assert expected in rows(where),(p.stem,where,expected)
        covered.add(p.stem)
        extra_counts[where]+=1
    assert len(covered)==190,(len(covered),extra_counts)
    print('Matched',len(covered)-136,'additional recipes including tilling, clusters, smelting and Soulstone batches.')
    for liquid,crop in (('water','water'),('milk','cow'),('lava','fire')):
        source=json.loads((recipes/'essence/minecraft'/(liquid+'_bucket.json')).read_text(encoding='utf8'))
        n=''.join(source['pattern']).count('E')
        assert source['key']['E'].endswith(':'+crop+'_essence') and n==4
        assert ('infinite_canister_'+liquid,1,{'infinite_canister':1,crop+'_essence':n}) in produce
        if liquid!='lava':
            assert ('*container_bucket_state_filled_'+liquid,1,{'container_bucket':1,crop+'_essence':n}) in produce
    augments=entries('augment')
    assert set(augments)=={n.lower() for n in AUGMENTS}
    # Hytale equips one Legs item for both boots and leggings.
    slots=dict(HELMET='Helm',CHESTPLATE='Cuirass',LEGGINGS='Greaves',BOOTS='Greaves',ARMOR='armor',
               SWORD='Sword',AXE='Axe',PICKAXE='Pickaxe',SHOVEL='Shovel',HOE='Hoe')
    declarations=(init.parent/'lib/ModAugments.java').read_text()
    definitions=re.findall(r'new (\w+Augment)\(MysticalAgriculture.resource\("(\w+)"\),\s*(\d+)',declarations)
    assert {key for _,key,_ in definitions}==set(augments)
    for clazz,key,tier in definitions:
        source=(init.parent/'augment'/(clazz+'.java')).read_text()
        allowed={slots[name] for name in re.findall(r'AugmentType\.(\w+)',source)}
        grade,_,gear=next(value for name,value in AUGMENTS.items() if name.lower()==key)
        assert allowed and set(gear.split())==allowed and grade==int(tier),(key,tier,grade,allowed,gear)
    print('Matched tier and equipment restrictions for',len(definitions),'augments.')
    mods={k.removesuffix('_augment'):bill for k,_,bill in rows('Augments')}
    for name,spec in augments.items():
        expected=Counter(material(v) for v in [spec['input'],*spec['ingredients']])
        assert mods[name]==expected,(name,mods[name],expected)
    scrolls={k.removesuffix('_scroll'):bill for k,_,bill in rows('Enchanter')}
    enchantments=entries('enchanter')
    assert len(enchantments)==len(scrolls)
    for name,spell in enchantments.items():
        bill=scrolls[name.replace('soul_siphoner','soul_siphoning')]
        item,xp=spell['ingredients']
        # Iron blocks are paid as nine individual bars in the host game.
        unit=9 if item['ingredient']=='minecraft:iron_block' else 1
        assert bill=={material(item['ingredient']):unit*item['count'],'experience_essence':xp['count'],'blank_book':1},(name,bill)
    for name in ('soul_siphoner','mystical_enlightenment'):
        tag=recipes.parent/'tags/item/enchantable'/(name+'.json')
        accepted={n.split(':')[-1] for n in json.loads(tag.read_text())['values']}
        key='Soul_Siphoning' if name=='soul_siphoner' else 'Mystical_Enlightenment'
        grade,*_,slots=catalog.ENCHANTMENTS[key]
        expected={n.lower().removeprefix('rootstock_') for n,details in ITEMS.items()
                  if details[0] in slots.split() and (details[2] or details[0]=='Dagger')}
        definition=recipes.parent/'enchantment'/(name+'.json')
        assert grade==json.loads(definition.read_text())['max_level']
        assert accepted==expected,(key,accepted^expected)
    print('Matched the four Soul Siphoning daggers and 18 Mystical Enlightenment weapons.')
    # Independently count every base-game extraction bill. Fractional souls use twentieths.
    extraction=Counter()
    for name,spec in entries('souls').items():
        result=spec['result']
        role=result['type'].split(':')[-1]
        if role in ('blitz','blizz','basalz'): continue  # external Thermal mobs
        assert role in available,role
        extraction[role,int(result['souls']*20),material(name)]+=1
    live=Counter((out[10:-9].lower(),int(rule.split(':')[1]),
                  cost.split(',')[-1].split(':')[0].lower().removeprefix('rootstock_'))
                 for page,_,out,_,rule,cost in RECIPES if page=='Soul_Extractor')
    assert not extraction-live,extraction-live
    print('Matched',sum(extraction.values()),'base soul extraction types and quantities.')
    spawns=entries('soulium_spawner')
    costs={out:bill for out,_,bill in rows('Soulium_Spawner')}
    assert len(costs)>=len(spawns)
    for name,spec in spawns.items():
        key=spec['input']['ingredient'].split(':')[1].removesuffix('_essence')
        out='plant_seeds_rootstock_'+key if name in ('bee','guardian') else name+'_soul_jar'
        assert costs[out]=={key+'_essence':spec['input']['count']},name
    awakened=list(rows('Awaken'))
    for item in ('awakened_supremium_block_awakening','awakened_supremium_upgrade'):
        data=json.loads((recipes/(item+'.json')).read_text())
        cost=Counter(material(x) for x in [data['input'],*data['ingredients']])
        cost.update({material(x['ingredient']):x['count'] for x in data['essences']})
        assert (material(data['result']['id']),1,cost) in awakened,item
    cutting=entries('stonecutting')
    bench=list(rows('Craft'))
    for key,cut in cutting.items():
        out=cut['result']
        assert (out['id'].split(':')[1],out.get('count',1),{cut['ingredient'].split(':')[1]:1}) in bench,key
    infusions=entries('ore_infusion/minecraft')
    ores=[bill for _,_,bill in rows('Ore_Infuser')]
    for key,spec in infusions.items():
        host,raw=spec['ingredients']
        rock=host['ingredient'].split(':')[1]
        mineral=raw['ingredient'].split(':')[1]
        name=mineral.removesuffix('_essence')
        out='ore_'+name+'_stone' if rock=='stone' and name in ('iron','gold','copper') else rock+'_'+name+'_ore'
        cost={'rock_stone' if rock=='stone' else rock:host['count'],mineral:raw['count']}
        assert (out,spec['result']['count'],cost) in list(rows('Ore_Infuser')),key
        assert (CROPS[name.title()].material.lower().removeprefix('rootstock_'),1,{out:1}) in list(rows('Furnace')),key
    conditional_ores={}
    for path in (recipes/'ore_infusion').glob('*/*.json'):
        if path.parent.name=='minecraft': continue
        data=json.loads(path.read_text(encoding='utf8'))
        matrix,source=data['ingredients']
        name=source['ingredient'].split(':')[-1].removesuffix('_essence')
        assert matrix==dict(ingredient='minecraft:'+('sand' if name=='aquamarine' else 'stone'),count=1)
        assert data['result'].get('count',1)==1
        conditional_ores[name]=source['count']
    assert conditional_ores==catalog.ORE_COSTS
    print('Matched all',len(conditional_ores),'conditional ore infusion costs and matrices.')
    # Only integrations present in this pack. An absent external mod must not gate an unrelated seed.
    hosts={'certus_quartz':'prism','fluix':'phase_crystal'}
    aliases={'certus_quartz_crystal':'lattice_prism','gems/diamond':'rock_gem_diamond','ingots/gold':'ingredient_bar_gold',
             'silicon':'lattice_silicon'}
    products_by_crop={k.lower():c.material.lower().removeprefix('rootstock_') for k,c in CROPS.items()}
    integrated=set()
    for group in ('appliedenergistics2','create','common','chisel','gems','tconstruct','mysticalagriculture'):
        for name,data in entries('essence/'+group).items():
            family=hosts.get(name,name.removesuffix('_ingot'))
            if group=='appliedenergistics2':
                target={'certus_quartz':'prism','certus_quartz_dust':'prism_dust',
                        'fluix':'phase_crystal','fluix_dust':'phase_dust'}.get(name,name)
                product='lattice_'+target
            elif group=='create' and name!='limestone': product=name
            elif group=='mysticalagriculture': product='soulium_dust'
            elif group=='chisel' and name=='limestone': product='kinetic_masonry_lime_hewn'
            elif family in products_by_crop: product=products_by_crop[family]
            else: continue
            ingredients=[data['key'][k] for row in data.get('pattern',[]) for k in row if k!=' ']+data.get('ingredients',[])
            bill=Counter()
            for v in ingredients:
                raw=v.split(':')[-1]
                if raw.endswith('_essence'):
                    k=raw.removesuffix('_essence')
                    bill[hosts.get(k,k)+'_essence']+=1
                else: bill[aliases.get(raw,raw)]+=1
            expected=(product,data['result'].get('count',1),bill)
            assert expected in produce,(group,name,expected)
            integrated.add(f'essence/{group}/{name}.json')
    for group,minerals in [('appliedenergistics2',('certus_quartz',)),('common',('zinc','uranium')),('gems',('ruby','sapphire'))]:
        for mineral in minerals:
            host,raw=entries('ore_infusion/'+group)[mineral+'_ore']['ingredients']
            assert {'rock_stone':host['count'],hosts.get(mineral,mineral)+'_essence':raw['count']} in ores,mineral
            integrated.add(f'ore_infusion/{group}/{mineral}_ore.json')
    assert len(integrated)==34
    print('Checked',len(integrated),'integration recipes against the installed pack materials.')
    # Account for every file once. Direct calculations above and the provider fixture
    # compare recipe data. Equipment and bench replacements have their own progression.
    import subprocess,sys
    status={}
    gear={out.lower().removeprefix('rootstock_') for page,_,out,_,_,_ in RECIPES if page=='Gear'}
    for source in sorted(recipes.rglob('*.json')):
        rel=source.relative_to(recipes).as_posix()
        part=rel.split('/')
        key=source.stem
        if len(part)==1:
            if key in replaced: mode='bench_replacement'
            elif key=='mystical_flower_agglomeratio': mode='provider'
            elif key=='soul_jar_empty': mode='server_jar_recipe'
            else:
                assert key in covered or key in ('awakened_supremium_upgrade','awakened_supremium_block_awakening'),rel
                mode='pack'
        elif part[0]=='gear':
            for start,end in equivalents.items():
                if key.endswith(start): key=key.removesuffix(start)+end
            assert key in gear,rel
            mode='gear_replacement'
        elif part[0] in ('essence','ore_infusion'):
            mode='pack' if part[1]=='minecraft' or rel in integrated else 'provider'
        elif part[0]=='souls':
            mode='provider' if key in ('blitz_rod','blizz_rod','basalz_rod') else 'pack'
        else:
            assert part[0] in ('augment','enchanter','soulium_spawner','stonecutting'),rel
            mode='pack'
        status[rel]=mode
    assert set(status).issuperset(integrated) and len(status)==847
    files=[path for path,value in status.items() if value=='provider']
    status={'src/main/resources/data/mysticalagriculture/recipe/'+f:mode for f,mode in status.items()}
    generated=root/'src/generated/resources/data/mysticalagriculture/recipe'
    mappings={**hosts,'flux_infused_ingot':'flux_infused','rock_crystal':'rock','fiery_ingot':'fiery',
              'blazing_crystal':'blazing','niotic_crystal':'niotic','spirited_crystal':'spirited'}
    reprocessors={}
    for path in sorted(generated.rglob('*.json')):
        file=path.relative_to(root).as_posix()
        spec=json.loads(path.read_text(encoding='utf8'))
        name=path.stem
        assert spec['type']=='mysticalagriculture:reprocessor'
        assert spec['neoforge:conditions']==[{'type':'mysticalagriculture:crop_enabled','crop':'mysticalagriculture:'+name}]
        assert spec['input']==f'mysticalagriculture:{name}_seeds',file
        assert spec['result']['id']==f'mysticalagriculture:{name}_essence',file
        crop=mappings.get(name,name).title()
        present=crop in CROPS
        reprocessors[file]={'crop':crop,'count':spec['result']['count'],'present':present}
        status[file]='reprocessor_pack' if present else 'reprocessor_provider'
    assert len(reprocessors)==len({v['crop'] for v in reprocessors.values()})==136
    assert len(status)==983
    subprocess.run([sys.executable,Path(__file__).with_name('rootstock_provider_check.py'),recipes],
                   check=True,input=json.dumps(dict(files=files,reprocessors=reprocessors)),text=True)
    counts=dict(Counter(status.values()))
    print('Accounted for',len(status),'upstream recipe files:',counts)
    if coverage:
        coverage.write_text(json.dumps({'counts':counts,'files':status},indent=2)+'\n',encoding='utf8')
    print('Matched',len(augments),'augment bills,',len(enchantments),'enchantment costs,',len(spawns),
          'spawner bills,',len(cutting),'stonecutting bills and',len(infusions),'ore infusion mappings.')


if __name__=='__main__':
    import argparse
    import subprocess
    import sys
    parser=argparse.ArgumentParser()
    parser.add_argument('--fixtures',action='store_true',help=argparse.SUPPRESS)
    parser.add_argument('--reference',type=Path)
    parser.add_argument('--coverage',type=Path)
    options=parser.parse_args()
    if options.fixtures:
        check_extensions()
    else:
        check_pack()
        if options.reference: check_reference(options.reference,options.coverage)
        subprocess.run([sys.executable,__file__,'--fixtures'],check=True)
