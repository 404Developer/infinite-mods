"""Generates purpose-specific station bills. Optional products are resolved by the running server."""
from rootstock_catalog import *

ITEMS, RECIPES = {}, []
def add(id, kind='Material', color='be9353', grade=0, stack=100, parent=''):
    assert id not in ITEMS,id
    ITEMS[id]=(kind,color,grade,stack,parent)

def recipe(page, out, *inputs, count=1, tier=0, special=''):
    bill=[(i if isinstance(i,tuple) else (i,1)) for i in inputs]
    assert all(q > 0 for _,q in bill) and count>0
    RECIPES.append((page,tier,out,count,special,','.join(f'{key}:{q}' for key,q in bill)))

def mill(name,*args,**kw): recipe('Craft',rs(name),*args,**kw)

add(rs('Field_Guide'),'Guide','427461',stack=1)
add(rs('Blank_Book'),'Guide','865841')
mill('Field_Guide',rs('Blank_Book'),essence('Inferium'))
recipe('Craft','Soil_Dirt_Tilled','Soil_Dirt','Tool_Hoe_Crude',special='till')
for paper in ('Kinetic_Paper','Glyph_Paper','Plant_Reeds_Water'):
    mill('Blank_Book',(paper,3),'Ingredient_Leather_Medium')
add(rs('Frosted_Ice'),'Frost','83cde5')
for name in MACHINES: add(rs(name),'Station','a56d40',stack=1)
for name,color in [('Prosperity_Ore','90d8ed'),('Inferium_Ore',COLORS[0]),('Soulstone','754858'),
                   ('Deepslate_Prosperity_Ore','90d8ed'),('Deepslate_Inferium_Ore',COLORS[0]),
                   ('Soulium_Ore','bf6f55'),('Soul_Glass','baa3d8'),('Witherproof_Block','463c55'),
                   ('Witherproof_Bricks','453e46'),('Witherproof_Glass','604674')]:
    add(rs(name),'Block',color)
for name,color in [('Prosperity_Shard','96eaff'),('Soulium_Dust','90596a'),('Soul_Dust','a08092'),
                   ('Fertilized_Essence','c99c56'),('Mystical_Fertilizer','f3e8a9'),('Cognizant_Dust','f596ed'),
                   ('Experience_Droplet','b4e048'),('Machine_Frame','787c91'),('Awakening_Core','f0644a'),
                   ('Blank_Augment','cfe8e2'),('Upgrade_Base','9c8a64'),
                   ('Prosperity_Seed_Base','85c6e7'),('Soulium_Seed_Base','c47877'),
                   ('Experience_Capsule','6cb454'),('Full_Experience_Capsule','9cda6e'),('Soul_Jar','b1b7e1'),
                   ('Infusion_Crystal','b479d7'),('Master_Infusion_Crystal','ff5048')]:
    add(rs(name),'Jar' if name.endswith(('Jar','Capsule')) else 'Material',color,stack=1 if name.endswith(('Capsule','Crystal','Soul_Jar')) else 100)
for name in ['Soulium_Dagger','Passive_Soulium_Dagger','Hostile_Soulium_Dagger','Creative_Soulium_Dagger']:
    add(rs(name),'Dagger','a45149',stack=1,parent='Weapon_Daggers_Thorium')
for name,color in [('Prosperity','79cdf6'),('Soulium','8b5860'),*zip(TIERS,COLORS)]:
    tier=TIERS.index(name)+1 if name in TIERS else 0
    raw=SHARD if name=='Prosperity' else SOUL if name=='Soulium' else essence(name)
    if tier:
        add(raw,'Essence',color,tier)
        add(rs(name+'_Farmland'),'Soil',color,tier)
        add(rs(name+'_Growth_Accelerator'),'Accelerator',color,tier)
        add(rs(name+'_Upgrade'),'Upgrade',color,tier,1)
        mill(name+'_Farmland','Soil_Dirt_Tilled',raw)
        mill(name+'_Farmland','Soil_Dirt',raw,'Tool_Hoe_Crude',special='till')
        mill(name+'_Growth_Accelerator',(raw,4),(STONE,4),rs(name+'_Gemstone'),count=3)
        if tier<6: mill(name+'_Upgrade',(raw,4),(rs(name+'_Ingot'),4),rs('Upgrade_Base') if tier==1 else rs(TIERS[tier-2]+'_Upgrade'))
        if 1<tier<6:
            for end in ('_Essence','_Block'):
                a,b=rs(TIERS[tier-2]+end),rs(name+end)
                recipe('Refine',b,(a,4),tier=tier,special='crystal')
                recipe('Refine',a,b,count=4,tier=tier)
    add(rs(name+'_Nugget'),'Nugget',color,tier)
    recipe('Pack',rs(name+'_Nugget'),rs(name+'_Ingot'),count=9)
    recipe('Pack',rs(name+'_Ingot'),(rs(name+'_Nugget'),9))
    for suffix,core in [('',None),('_Ingot',IRON),('_Gemstone',DIAMOND)]:
        form=rs(name+suffix) if core else raw
        if core:
            add(form,'Material',color,tier)
            if name=='Prosperity': recipe('Craft',form,core,(SHARD,4))
            else: recipe('Craft',form,rs('Prosperity'+suffix),(raw,2))
        block=rs(name+suffix+'_Block')
        add(block,'Storage',color,tier)
        recipe('Pack',block,(form,9))
        recipe('Pack',form,block,count=9)

IE=essence('Inferium')
SI=rs('Soulium_Ingot')
PI=rs('Prosperity_Ingot')
GLASS=rs('Soul_Glass')
mill('Prosperity_Seed_Base','Plant_Seeds_Wheat',(SHARD,4))
mill('Soulium_Seed_Base',rs('Prosperity_Seed_Base'),(SOUL,2))
mill('Infusion_Crystal',(SHARD,4),(IE,4),DIAMOND)
mill('Master_Infusion_Crystal',(SHARD,4),(essence('Supremium'),4),rs('Supremium_Gemstone'))
add(rs('Clear_Glass'),'Block','bde6ec')
recipe('Furnace',rs('Clear_Glass'),'Soil_Sand_White')
mill('Clear_Glass','Potion_Empty')
mill('Soul_Glass',(rs('Soul_Dust'),4),rs('Clear_Glass'))
mill('Soul_Jar',SI,(GLASS,3))
mill('Experience_Capsule',(SI,2),(GLASS,2))
mill('Full_Experience_Capsule',rs('Experience_Capsule'),(rs('Experience_Droplet'),120))
add(rs('Experience_Bottle'),'Jar','8ae441')
mill('Experience_Bottle','Potion_Empty',rs('Experience_Droplet'))
add(rs('Blank_Skull'),'Skull','e3dec9')
mill('Blank_Skull',(rs('Soul_Dust'),4),(BONE,9),count=4)
for monster in ('Skeleton','Zombie','Lobber','Burnt_Knight','Creeper','Wither_Skeleton'):
    trophy=rs(monster+'_Skull')
    add(trophy,'Skull',CROPS[monster].color)
    recipe('Produce',trophy,rs('Blank_Skull'),(essence(monster),8))
    recipe('Soul_Extractor',rs(monster+'_Soul_Jar'),rs('Soul_Jar'),trophy,special='extract:60')
add(rs('Record_Player'),'Block','985936',stack=1)
mill('Record_Player',('Wood_Oak_Trunk',8),DIAMOND)
add(rs('Blank_Record'),'Record','908387')
mill('Blank_Record',(essence('Creeper'),4),(essence('Skeleton'),4),IRON)
for i,(animal,pigment,*materials) in enumerate(RECORDS):
    record=rs(animal+'_Record')
    color=('646977','fadb57','e17e3d','8fd42b','ce4038','36c6e0','8d4bc5','ee96c1',
           '433d4f','f2e4c1','96c9d3','56964d')[i%12]
    add(record,'Record',color,stack=1)
    drops=materials or ('Creeper','Skeleton')
    tint=essence(pigment) if pigment in ('Gold','Diamond') else 'Soil_Clay_'+pigment
    recipe('Produce',record,rs('Blank_Record'),*[essence(n) for n in drops],tint)
    if pigment not in ('Gold','Diamond'):
        recipe('Produce',record,rs('Blank_Record'),*[essence(n) for n in drops],rs(pigment+'_Pigment'))
mill('Blank_Augment',(SHARD,6),(IRON,3))
mill('Upgrade_Base',(SHARD,4),(PI,4),DIAMOND)
mill('Mystical_Fertilizer',(IE,4),(BONE,4),DIAMOND,count=4)
mill('Mystical_Fertilizer',(IE,4),(rs('Fertilized_Essence'),4),DIAMOND,count=8)
mill('Soulium_Dagger',(SOUL,2),(SI,2),'Weapon_Sword_Iron',special='dagger')
for name,animals in [('Passive',('Pig','Chicken','Cow','Sheep')),('Hostile',('Zombie','Skeleton','Creeper','Spider'))]:
    mill(name+'_Soulium_Dagger',rs('Soulium_Dagger'),(SI,2),(rs('Soulium_Gemstone'),2),
         *[rs(c+'_Soul_Jar') for c in animals],special='dagger')
mill('Tinkering_Table',(STONE,7),(SOUL,2))
mill('Machine_Frame',(IRON,4),(RED,4),STONE)
mill('Awakening_Core',(rs('Soulstone'),20),(GLASS,4),(GOLD,18),rs('Supremium_Gemstone'))
mill('Enchanter',(rs('Soulstone'),3),SI,'Rock_Gem_Sapphire')
for device,component in [('Harvester',rs('Diamond_Scythe')),('Ore_Infuser','Tool_Pickaxe_Iron'),
                         ('Seed_Reprocessor','Tool_Hoe_Iron'),('Soul_Extractor',rs('Soulium_Dagger')),
                         ('Soulium_Spawner',rs('Wither_Skeleton_Skull')),('Furnace','Bench_Furnace')]:
    mill(device,(IRON,4),((PI if device=='Furnace' else SI),2),(component,2),rs('Machine_Frame'))
for key,base in [('Block',rs('Soulstone')),('Glass',GLASS)]:
    mill('Witherproof_'+key,base,(essence('Wither_Skeleton'),4))
mill('Witherproof_Bricks',(rs('Witherproof_Block'),4),count=4)
for key in ('','_Smooth','_Bricks','_Cobble','_Cracked_Bricks','_Chiseled_Bricks'):
    base='Soulstone'+key
    if key:
        add(rs(base),'Block','855b67')
    if key in ('','_Bricks','_Cobble','_Smooth'):
        for shape in ('Stairs','Slab','Wall'):
            if key=='_Smooth' and shape!='Slab': continue
            add(rs(base+'_'+shape),shape,'855b67')
            # The selectable bench supports individual stonecutting jobs.
            mill(base+'_'+shape,rs(base),count=2 if shape=='Slab' else 1)
            if key=='_Bricks': mill(base+'_'+shape,rs('Soulstone'),count=2 if shape=='Slab' else 1)
# The Pack page retains the larger crafting batches alongside one-block stonecutting.
recipe('Pack',rs('Soulstone_Bricks'),(rs('Soulstone'),4),count=4)
for base in ('Soulstone','Soulstone_Bricks','Soulstone_Cobble','Soulstone_Smooth'):
    recipe('Pack',rs(base+'_Slab'),(rs(base),3),count=6)
    if base!='Soulstone_Smooth': recipe('Pack',rs(base+'_Stairs'),(rs(base),6),count=4)
    if base in ('Soulstone_Bricks','Soulstone_Cobble'): recipe('Pack',rs(base+'_Wall'),(rs(base),6),count=6)
mill('Soulstone_Cobble',rs('Soulstone'))
mill('Soulstone_Bricks',rs('Soulstone'))
for base in ('Soulstone','Soulstone_Bricks'):
    mill('Soulstone_Chiseled_Bricks',rs(base))
recipe('Furnace',rs('Soulstone'),rs('Soulstone_Cobble'))
recipe('Furnace',rs('Soulstone_Smooth'),rs('Soulstone'))
recipe('Furnace',rs('Soulstone_Cracked_Bricks'),rs('Soulstone_Bricks'))
recipe('Craft','Weapon_Spear_Thorium',('Ingredient_Bar_Thorium',5),('Ingredient_Stick',4),('Ingredient_Leather_Medium',2))

# Materials shared by the field, the tinkering table and the enchanter.
for name,color in [('Nether_Quartz_Block','f4ebdf'),('Glowstone_Block','ffcb55')]:
    add(rs(name),'Block',color)
    material=rs('Nether_Quartz') if name.startswith('Nether') else 'Ingredient_Crystal_Yellow'
    mill(name,(material,4))
for name,color in [('Golden_Apple','ffc533'),('Golden_Carrot','ffad2a')]:
    add(rs(name),'Fruit',color)
mill('Golden_Apple','Plant_Fruit_Apple',(GOLD,8))
mill('Golden_Carrot',('Plant_Crop_Carrot_Item',9),(GOLD,8),count=9)
for name,color in [('Magma_Cream','ff752d'),('Rabbit_Foot','c59b7f'),('Rotten_Flesh','917952'),
                   ('Sugar','faf4e8'),('Blaze_Powder','ff9325'),('Wind_Charge','b4e7ff')]:
    add(rs(name),'Material',color)
mill('Blaze_Powder',rs('Blaze_Rod'),count=2)
mill('Wind_Charge',rs('Breeze_Rod'),count=4)
mill('Sugar','Plant_Reeds_Water')
mill('Magma_Cream',rs('Slime_Ball'),rs('Blaze_Powder'))
mill('Rabbit_Foot','Ingredient_Hide_Light','Ingredient_Bone_Fragment')
mill('Rotten_Flesh','Ingredient_Fabric_Scrap_Linen','Ingredient_Bone_Fragment')
# Each new material has a pre-crop source, and a way back into the rest of the pack.
for name,color,host in [
        ('Deepslate','50536a','Rock_Slate'),('Netherrack','973843','Rock_Volcanic'),
        ('End_Stone','d8d58b','Rock_Kenolite')]:
    add(rs(name),'Block',color)
    mill(name,host,{'Deepslate':'Rock_Basalt','Netherrack':'Soil_Sand_Ashen','End_Stone':VOID}[name])
    recipe('Craft',host,rs(name))
for name,color,host in [
        ('Coal','353544','Ingredient_Charcoal'),('Nether_Quartz','fbe5db','Rock_Quartzite'),
        ('Lapis_Lazuli','3259d3','Ingredient_Crystal_Blue'),('Ink_Sac','354077','Glyph_Ink'),
        ('Slime_Ball','94d857','Ingredient_Tree_Sap'),('Turtle_Scute','499d80','Ingredient_Hide_Scaled'),
        ('Gunpowder','686456','Ingredient_Powder_Boom'),('Phantom_Membrane','7886bc','Ingredient_Hide_Dark'),
        ('Breeze_Rod','96a9e5','Ingredient_Lightning_Essence'),('Blaze_Rod','ff9f37','Ingredient_Fire_Essence'),
        ('Ghast_Tear','e3d8ff','Ingredient_Ice_Essence'),('Ender_Pearl','3bc0ac','Ingredient_Voidheart')]:
    add(rs(name),'Material',color)
    recipe('Craft',host,rs(name))
    mill(name,host)
add(rs('Netherite_Ingot'),'Material','705464')
add(rs('Netherite_Block'),'Block','654954')
mill('Netherite_Ingot',('Ingredient_Bar_Adamantite',4),(GOLD,4))
recipe('Pack',rs('Netherite_Block'),(rs('Netherite_Ingot'),9))
recipe('Pack',rs('Netherite_Ingot'),rs('Netherite_Block'),count=9)
# Use the pack's Upgrade Base as the smithing template.
for tool in ('Sickle','Scythe'):
    mill('Adamantite_'+tool,rs('Diamond_'+tool),rs('Netherite_Ingot'),rs('Upgrade_Base'),special='smith')
for name in (*ELEMENTS,'Nature','Dye','Volcanic','Coral','Honey','Prismarine','Void','Nether','End'):
    spec=CROPS[name]
    add(rs(name+'_Cluster'),'Material',spec.color)
    if name in ELEMENTS:
        focus={'Air':'Potion_Empty','Earth':'Soil_Grass','Fire':'Infinite_Canister_Lava','Water':'Infinite_Canister_Water'}[name]
        mill(name+'_Cluster',focus,'Soil_Gravel','Soil_Dirt','Soil_Clay',
             special='empty_canister' if name in ('Water','Fire') else '')
    elif name=='Nether':
        mill('Nether_Cluster',rs('Netherrack'),'Soil_Sand_Ashen','Rock_Volcanic_Brick','Plant_Crop_Mushroom_Cap_Red')
    elif name=='End':
        mill('End_Cluster',(rs('End_Stone'),2),'Plant_Fruit_Spiral','Soil_Clay_Purple')
    elif name=='Nature':
        mill('Nature_Cluster','Plant_Crop_Pumpkin_Item','Plant_Crop_Potato_Item','Plant_Cactus_1','Plant_Reeds_Water')
    elif name=='Dye':
        mill('Dye_Cluster',*['Plant_Flower_Common_'+n for n in ('Cyan','Orange','Pink','Lime')])
    elif name=='Coral':
        mill('Coral_Cluster',*['Plant_Coral_Block_'+n for n in ('Pink','Blue','Red','Yellow')])
    elif name=='Honey':
        mill('Honey_Cluster',('Kinetic_Honey_Bottle',2),('Kinetic_Honey_Block',2))
    elif name=='Prismarine':
        mill('Prismarine_Cluster',('Ingredient_Crystal_Cyan',2),('Rock_Quartzite',2))
    else: mill(name+'_Cluster',(spec.material,4),(SHARD,4))
for name,spec in CROPS.items():
    add(seed(name),'Seed',spec.color,spec.tier)
    add(crop(name),'Crop',spec.color,spec.tier)
    recipe('Seed_Reprocessor',essence(name),seed(name),count=2)
    if name=='Inferium':
        recipe('Seeds',seed(name),'Plant_Seeds_Wheat',(IE,8),tier=1)
        continue
    add(essence(name),'Essence',spec.color,spec.tier)
    if spec.cluster:
        add(rs(name+'_Cluster'),'Material',spec.color)
        mill(name+'_Cluster',*spec.cluster)
    base=rs('Soulium_Seed_Base' if spec.role else 'Prosperity_Seed_Base')
    material=spec.material
    if spec.role:
        material=rs(name+'_Soul_Jar')
        add(material,'Jar',spec.color,spec.tier,stack=1)
        recipe('Soul_Extractor',material,rs('Soul_Jar'),spec.material,special='extract:'+str(spec.extract))
        if spec.spawn: recipe('Soulium_Spawner',material,(essence(name),spec.spawn),special='spawn')
    elif name=='Experience': material=rs('Full_Experience_Capsule')
    elif rs(name+'_Cluster') in ITEMS: material=rs(name+'_Cluster')
    recipe('Seeds',seed(name),base,(material,4),(essence(TIERS[spec.tier-1]),4),tier=spec.tier)
    extra=[essence('Coal')] if name in ('Stone','Deepslate') else [essence('Charcoal')] if name=='Slate' else []
    if name!='Wither_Skeleton':
        for product in (spec.material,*spec.products):
            recipe('Produce',product,(essence(name),spec.consumed),*extra,count=spec.produced,tier=spec.tier)

for output,(name,quantity,ingredients) in EXTRA_PRODUCTS.items():
    recipe('Produce',output,*ingredients,count=quantity,tier=CROPS[name].tier)

# Soul extraction runs one item per operation, with units expressed in twentieths.
for n,drop,units in (
    ('Chicken','Food_Egg',5),('Chicken','Ingredient_Feathers_Light',5),
    ('Cow','Ingredient_Leather_Medium',5),('Cow','Ingredient_Hide_Medium',5),
    ('Rabbit','Food_Wildmeat_Raw',10),('Skeleton','Weapon_Arrow_Crude',2),
    ('Spider','Ingredient_Sac_Venom',20),('Burnt_Knight','Ingredient_Charcoal',2),
    ('Fish','Fish_Trout_Rainbow_Item',10),('Fish','Fish_Catfish_Item',10),
    ('Fish','Fish_Bluegill_Item',10),('Fish','Fish_Frostgill_Item',10),
    ('Fish','Fish_Salmon_Item',10),('Fish','Fish_Clownfish_Item',10),('Fish','Fish_Pufferfish_Item',20),
    ('Zombie',rs('Rotten_Flesh'),10),('Rabbit',rs('Rabbit_Foot'),5),('Squid','Ingredient_Motes_Light',5),
    ('Squid','Fish_Jellyfish_Cyan_Item',5),('Jellyfish','Fish_Jellyfish_Blue_Item',5),
    ('Sheep','Ingredient_Bolt_Wool',10),('Sheep','Food_Wildmeat_Raw',10),('Rabbit','Ingredient_Hide_Light',5)):
    recipe('Soul_Extractor',rs(n+'_Soul_Jar'),rs('Soul_Jar'),drop,special='extract:'+str(units))
for n,item,cost,count in [('Cow','Ingredient_Leather_Medium',3,6),('Chicken','Food_Egg',3,8),
        ('Chicken','Ingredient_Feathers_Light',3,8),('Spider','Ingredient_Sac_Venom',8,4),
        ('Skeleton','Weapon_Arrow_Crude',3,8),('Rabbit','Food_Wildmeat_Raw',3,6)]:
    recipe('Produce',item,(essence(n),cost),count=count,tier=CROPS[n].tier)
# A shared canister carries one bucket. Native buckets support water and milk, but not lava.
for liquid,name in [('Water','Water'),('Lava','Fire'),('Milk','Cow')]:
    recipe('Produce','Infinite_Canister_'+liquid,'Infinite_Canister',(essence(name),4),tier=CROPS[name].tier)
    if liquid!='Lava':
        recipe('Produce','*Container_Bucket_State_Filled_'+liquid,'Container_Bucket',(essence(name),4),tier=CROPS[name].tier)
# Selectable recipes use the native product ID to disambiguate equivalent grid shapes.
trees=('Amber Apple Ash Aspen Azure Bamboo Banyan Beech Birch Bottletree Burnt Camphor Cedar Crystal Dry '
       'Fig_Blue Fir Fire Gumboab Ice Jungle Maple Oak Palm Palo Petrified Poisoned Redwood Sadwillow '
       'Sallow Spiral Stormbark Windwillow Wisteria_Wild').split()
for n in trees:
    if n!='Oak':
        recipe('Produce','Wood_'+n+'_Trunk',(essence('Wood'),3),count=16,tier=1)
for n in [s for s in trees if s not in ('Fir','Burnt')]+['Spruce','Spruce_Frozen']:
    recipe('Produce','Plant_Sapling_'+n,(essence('Wood'),2),essence('Nature'),count=8,tier=2)
for n in [s for s in trees if s!='Ice']+['Autumn','Bramble','Dead','Fir_Tip','Fir_Red','Fir_Snow','Frostwood','Goldentree','Palm_Arid','Palm_Oasis','Snow']:
    recipe('Produce','Plant_Leaves_'+('Bottle' if n=='Bottletree' else n),(essence('Nature'),2),essence('Wood'),count=24,tier=2)
for n in 'Aubergine Carrot Cauliflower Chilli Corn Cotton Lettuce Onion Potato Pumpkin Rice Tomato Turnip Wheat'.split():
    recipe('Produce','Plant_Crop_'+n+'_Item',(essence('Nature'),8 if n=='Pumpkin' else 3),count=16 if n=='Pumpkin' else 8,tier=2)
for n in 'Apple Azure Berries_Red Coconut Mango Pinkberry Poison Spiral Windwillow'.split():
    recipe('Produce','Plant_Fruit_'+n,(essence('Nature'),3),count=8,tier=2)
for n in ('Cap_Brown','Cap_Red','Cap_Green','Cap_White','Common_Blue','Common_Lime'):
    recipe('Produce','Plant_Crop_Mushroom_'+n,(essence('Nature'),2),essence('Dirt'),count=8,tier=2)
for out,q,count in [('Cactus_1',7,16),('Reeds_Water',6,16),('Vine_Hanging',3,12)]:
    recipe('Produce','Plant_'+out,(essence('Nature'),q),count=count,tier=2)
for n in ('Grass','Grass_Green','Wet_Stack','Winter_Blue','Arid_Red'):
    recipe('Produce','Plant_Seaweed_'+n,(essence('Nature'),2),essence('Water'),count=8,tier=2)
for n in 'Blue Cyan Grey Lime Orange Pink Purple Red Violet White Yellow'.split():
    flower='Plant_Flower_Common_'+n
    if n!='Blue': recipe('Produce',flower,(essence('Dye'),3),count=6,tier=2)
    for form,q,count in [('Block',8,12),('Bush',4,8),('Model',4,6)]:
        recipe('Produce','Plant_Coral_'+form+'_'+n,(essence('Coral'),q),flower,count=count,tier=2)
# Map the sixteen dye colours to the nearest clay colours in this pack.
CLAY={'Beige':'966646','Black':'27202e','Blue':'324bc4','Cyan':'2098a0','Green':'45833d','Grey':'737080',
      'GreyLight':'b9b4bd','Lime':'97ce38','Ocean':'54bcf0','Orange':'eb8b38','Pink':'fa8db1','Purple':'8745bc',
      'Red':'bd302e','Scarlet':'cc47ac','White':'f8f6ee','Yellow':'edce42'}
for n,color in CLAY.items():
    tint=rs(n+'_Pigment')
    add(tint,'Material',color)
    recipe('Produce',tint,(essence('Dye'),3),count=6,tier=2)
    recipe('Produce','Soil_Clay_'+n,essence('Dye'),('Soil_Clay',8),count=8,tier=2)
    recipe('Craft','Soil_Clay_'+n,tint,('Soil_Clay',8),count=8)
    if n in ('Pink','Scarlet','Red','Yellow','Blue'):
        for form,q,count in [('Block',8,12),('Bush',4,8),('Model',4,6)]:
            recipe('Produce','Plant_Coral_'+form+'_'+('Purple' if n=='Scarlet' else n),(essence('Coral'),q),tint,count=count,tier=2)
for n in ('Bluegill','Trout_Rainbow','Clownfish','Pufferfish','Catfish','Salmon'):
    recipe('Produce','Fish_'+n+'_Item',(essence('Fish'),8 if n=='Pufferfish' else 3),count=6,tier=2)
recipe('Produce','Kinetic_Honey_Bottle','Potion_Empty',essence('Honey'),tier=2)
recipe('Produce','Lattice_Prism_Dust',(essence('Prism'),3),count=3,tier=3)
for press,catalyst in [('Calculation','Lattice_Prism'),('Logic',GOLD),('Engineering',DIAMOND),('Silicon','Lattice_Silicon')]:
    recipe('Produce','Lattice_'+press+'_Press',(essence('Prism'),8),catalyst,tier=3)
recipe('Produce','Lattice_Sky_Dust',(essence('Sky_Stone'),3),count=3,tier=3)
recipe('Produce','Lattice_Phase_Dust',(essence('Phase_Crystal'),3),count=3,tier=4)
recipe('Produce','Glyph_Ink',essence('Charcoal'),essence('Nature'),count=3,tier=2)
for paper in ('Kinetic_Paper','Glyph_Paper'):
    recipe('Produce',paper,(essence('Nature'),3),essence('Wood'),count=8,tier=2)
recipe('Produce','Signals_Resin_Block',(essence('Frog'),2),essence('Wood'),essence('Glowstone'),count=2,tier=3)
recipe('Produce','Circuitry_Raw_Resin',(essence('Resin'),3),count=8,tier=2)
recipe('Produce','Kinetic_Sealing_Wax',essence('Honey'),essence('Nature'),count=2,tier=2)
for name,role,q in [('Honey','Finch_Green',12),('Prismarine','Shark_Hammerhead',16)]:
    recipe('Soulium_Spawner',seed(name),(essence(name),q),special='spawn:'+role)
for out,a,q,b,k,count in [
        ('Soil_Sand','Fire',2,'Dirt',2,16),('Soil_Sand_Red','Fire',2,'Dirt',2,16),
        ('Soil_Gravel','Dirt',2,'Stone',2,16),('Soil_Mud','Dirt',4,'Water',1,12),
        ('Soil_Grass','Dirt',8,'Nature',1,20),('Soil_Clay','Water',2,'Dirt',2,24),
        ('Rock_Basalt','Volcanic',8,'Ice',1,20),('Rock_Calcite','Stone',8,'Amethyst',1,20),
        ('Rock_Sandstone','Stone',8,'Fire',1,20),('Rock_Shale','Slate',8,'Dirt',1,20),
        ('Rock_Magma_Cooled','Volcanic',8,'Water',1,20),('Ingredient_Charcoal','Wood',8,'Charcoal',1,12)]:
    recipe('Produce',out,(essence(a),q),(essence(b),k),count=count,tier=max(CROPS[a].tier,CROPS[b].tier))
for out,a,cost,count in [('Soil_Snow','Ice',4,12),('Rock_Stone_Cobble','Stone',8,24),('Rock_Slate_Cobble','Slate',8,24)]:
    recipe('Produce',out,(essence(a),cost),count=count,tier=1)

# Resource conversions shared with Hytale's terrain, flora and machinery.
def produce(out,count,*inputs):
    tier=max([CROPS[e[0]].tier for e in inputs if isinstance(e,tuple) and e[0] in CROPS] or [1])
    parts=[(essence(e[0]),e[1]) if isinstance(e,tuple) and e[0] in CROPS else e for e in inputs]
    recipe('Produce',out,*parts,count=count,tier=tier)

for out in ('Rock_Aqua','Rock_Marble','Rock_Chalk'):
    produce(out,16,('Stone',4),('Nether_Quartz',1))
# Pack-specific stone families. Eight blocks can be reduced to one bar.
for name,metal,color in [('Asurine','Zinc','62849d'),('Crimsite','Iron','91434b'),
                         ('Ochrum','Gold','ae7748'),('Veridium','Copper','49897e')]:
    rock=rs(name)
    add(rock,'Block',color)
    produce(rock,16,('Stone',8),(metal,1))
    recipe('Furnace',CROPS[metal].material,(rock,8))
produce('Kinetic_Masonry_Lime_Hewn',6,('Limestone',3))
produce('Wood_Bamboo_Trunk',12,('Nature',3))
produce('Plant_Flower_Water_Duckweed',8,('Nature',7))
produce('Plant_Fruit_Poison',1,('Nature',1),'Plant_Crop_Potato_Item')
produce('Plant_Fruit_Spiral',8,('End',2),('Nature',1))
produce('Rock_Kenolite',8,('End',4))
produce('Soil_Dirt_Lush',12,('Dirt',4),('Nature',1))
produce('Soil_Dirt_Poisoned',20,('Dirt',6),('Nature',3))
produce('Rock_Stone_Stalactite_Small',16,('Stone',4),('Water',1))
produce('Rock_Stone_Stalactite_Large',12,('Stone',4),('Water',1))
produce('Rock_Shale',12,('Stone',4),('Fire',1))
produce('Soil_Pebbles',8,('Stone',2),('Fire',2))
produce('Rock_Ice_Permafrost',20,('Ice',9))
produce('Rock_Volcanic_Cobble',24,('Nether',8),('Stone',1))
produce('Rock_Basalt',20,('Nether',8),('Ice',1))
produce('Rock_Volcanic_Brick',8,('Nether',4))
produce('Soil_Sand_Ashen',16,('Nether',8),('Fire',1))
produce('Soil_Dirt_Burnt',16,('Nether',8),('Earth',1))
produce('Plant_Reeds_Poison',8,('Nether',2),('Nature',1))
for pigment,wood,soil in [('Red','Fire','Burnt'),('Blue','Azure','Cold')]:
    produce('Plant_Crop_Mushroom_Block_'+pigment,4,('Nature',2),('Nether',1))
    produce('Soil_Grass_'+soil,20,('Nether',6),('Nature',3))
    produce('Wood_'+wood+'_Trunk',12,('Wood',2),('Nether',1))
produce('Rock_Slate_Cobble',24,('Deepslate',8))
produce('Ingredient_Charcoal',12,('Wood',8),('Coal',1))
produce('Ingredient_Tree_Sap',6,('Nature',5))
produce('Kinetic_Sealing_Wax',6,('Honey',3))
produce('Ingredient_Crystal_White',8,('Prismarine',3))
produce('Food_Wildmeat_Raw',6,('Sheep',3))
produce('Ingredient_Hide_Light',3,('Rabbit',3))
produce('Ingredient_Motes_Light',4,('Squid',3))
produce(rs('Magma_Cream'),6,('Slime',4),('Blaze',1))
produce(rs('Rabbit_Foot'),3,('Rabbit',3))
produce(rs('Rotten_Flesh'),12,('Zombie',3))
produce('Rock_Magma_Cooled',6,('Slime',4),('Blaze',1))
produce('Ingredient_Rune_Shard',3,('Enderman',8),('Blaze',1))
produce('Rock_Gem_Voidstone',16,('Sculk',3))
produce('Plant_Vine_Wall_Poisoned',12,('Sculk',3))
produce('Ingredient_Void_Essence',3,('Sculk',8))
produce('Signals_Vibration_Sensor',2,('Sculk',7))
produce('Signals_Bell',2,('Sculk',7))
produce('Ingredient_Chitin_Sturdy',1,('Fish',4),('Prismarine',5))
produce('Ingredient_Life_Essence_Concentrated',1,('Diamond',4),('Prismarine',2),('Squid',2),'Ingredient_Chitin_Sturdy')
add(rs('Melon'),'Fruit','e7515b')
produce(rs('Melon'),16,('Nature',9))
for shade,color in CLAY.items():
    smooth='Soil_Clay_Smooth_'+shade
    if shade in ('Beige','GreyLight','Ocean','Scarlet'):
        smooth=rs(shade+'_Concrete')
        add(smooth,'Block',color)
    produce(smooth,8,('Water',1),('Soil_Clay_'+shade,8))

for ore,(host,name,cost) in INFUSIONS.items():
    recipe('Ore_Infuser',ore,host,(essence(name),cost))
hosts={'Mud':'Soil_Mud','Magma':'Rock_Magma_Cooled'}
veins=('Basalt Sandstone Shale Slate Stone Volcanic')
for name,cost,rocks in [
        ('Iron',4,veins),('Silver',4,veins),('Gold',6,'Basalt Calcite Sandstone Shale Stone Volcanic'),
        ('Copper',4,'Sandstone Shale Stone'),('Thorium',6,'Mud Sandstone'),('Cobalt',6,'Shale Slate'),
        ('Adamantite',8,'Magma'),('Mithril',8,'Stone'),('Zinc',4,'Basalt Calcite Lime Sandstone Shale Slate Stone Volcanic')]:
    for rock in rocks.split():
        ore='Kinetic_Zinc_Ore_'+rock if name=='Zinc' else 'Ore_'+name+'_'+rock
        units=4 if name=='Gold' and rock=='Volcanic' else cost
        recipe('Ore_Infuser',ore,hosts.get(rock,'Rock_'+rock),(essence(name),units))
        recipe('Furnace',CROPS[name].material,ore)
recipe('Ore_Infuser','Circuitry_Uranium_Ore',STONE,(essence('Uranium'),6))
recipe('Furnace','Circuitry_Dust_Uranium','Circuitry_Uranium_Ore')
for name in ('Onyxium','Prisma'):
    ore='Ore_'+name
    recipe('Ore_Infuser',ore,STONE,(essence(name),8))
    recipe('Furnace',CROPS[name].material,ore)
# Provide host-rock versions for products that have no mineable native ore.
for name,cost in [('Diamond',8),('Emerald',8),('Charcoal',3),('Lapis',6),('Redstone',4),('Quartz',4),
                  ('Copper',4),('Gold',6)]:
    for rock in (['Volcanic'] if name=='Quartz' else ['Slate'] if name in ('Copper','Gold') else ['Stone','Slate']):
        ore=rs(rock+'_'+name+'_Ore')
        add(ore,'Block',CROPS[name].color)
        recipe('Ore_Infuser',ore,'Rock_'+rock,(essence(name),cost))
        recipe('Furnace',CROPS[name].material,ore)
# Each missing ore has a matching mining drop and a furnace route.
for matrix,minerals in [
        ('Stone',{'Coal':3,'Lapis_Lazuli':6,'Prism':4,'Ruby':6,'Sapphire':6}),
        ('Deepslate',{'Coal':3,'Iron':4,'Copper':4,'Gold':6,'Redstone':4,'Lapis_Lazuli':6,'Diamond':8,'Emerald':8}),
        ('Netherrack',{'Nether_Quartz':4,'Gold':4})]:
    for name,cost in minerals.items():
        ore=rs(matrix+'_'+name+'_Ore')
        add(ore,'Block',CROPS[name].color)
        recipe('Ore_Infuser',ore,STONE if matrix=='Stone' else rs(matrix),(essence(name),cost))
        recipe('Furnace',CROPS[name].material,ore)
for name,drop in [('Prosperity_Ore',SHARD),('Inferium_Ore',IE),('Soulium_Ore',SOUL),('Soulstone_Smooth',rs('Soul_Dust')),
                  ('Deepslate_Prosperity_Ore',SHARD),('Deepslate_Inferium_Ore',IE)]:
    recipe('Furnace',drop,rs(name))
for name in ('Beef','Chicken','Pork','Fish','Wildmeat'):
    recipe('Furnace','Food_Fish_Grilled' if name=='Fish' else 'Food_Wildmeat_Cooked','Food_'+name+'_Raw')

def awaken(out,base,q,*inputs):
    recipe('Awaken',rs(out),rs(base),*inputs,*[(essence(el),q) for el in ELEMENTS],tier=6)
awaken('Awakened_Supremium_Block','Supremium_Block',10,(rs('Cognizant_Dust'),4))
awaken('Awakened_Supremium_Upgrade','Supremium_Upgrade',20,(rs('Awakened_Supremium_Ingot'),4))
for key,(rank,material,slots) in AUGMENTS.items():
    id=rs(key+'_Augment')
    add(id,'Augment',COLORS[rank-1],rank,1)
    ingredients=[(k,2) for k in material] if isinstance(material,tuple) else [(material,4)]
    containers=any(k=='Infinite_Canister_Milk' for k,q in ingredients)
    family,_,level=key.rpartition('_')
    previous={'II':'I','III':'II','IV':'III','V':'IV'}.get(level)
    core=rs(family+'_'+previous+'_Augment') if previous else rs('Blank_Augment')
    recipe('Augments',id,core,*ingredients,(essence(TIERS[rank-1]),4),tier=rank,
           special='empty_canister' if containers else '')
for name,mat in [('Wood','Wood_Oak_Trunk'),('Stone',STONE),('Copper',COPPER),('Iron',IRON),
                 ('Gold',GOLD),('Diamond',DIAMOND),('Adamantite','Ingredient_Bar_Adamantite')]:
    for tool in ('Sickle','Scythe'):
        add(rs(name+'_'+tool),tool,'bc9044',stack=1)
        if name!='Adamantite':
            mill(name+'_'+tool,('Ingredient_Stick',3 if tool=='Scythe' else 1),(mat,2 if tool=='Scythe' else 3))
for name,bill in [('Watering_Can',[(IRON,4),'Container_Bucket',BONE]),('Fishing_Rod',[('Ingredient_Stick',3),('Ingredient_Spider_Silk',2)])]:
    add(rs(name),name,'7899bd',stack=1)
    mill(name,*bill)
for name,base in GEAR.items():
    for tier,t in enumerate(TIERS,1):
        id=rs(t+'_'+name)
        add(id,name,COLORS[tier-1],tier,1,base)
        # The first line represents the target. Equipment already paid for is credited at runtime.
        if tier==6:
            inputs=[(rs('Awakened_Supremium_Ingot'),4)] if name=='Watering_Can' else [(rs('Awakened_Supremium_Ingot'),2),(rs('Awakened_Supremium_Gemstone'),2)]
            recipe('Gear',id,rs('Supremium_'+name),*inputs,*[(essence(e),40) for e in ELEMENTS],tier=6,special=name)
        else:
            # Expand each tier's four infused components into their base materials.
            parts=[(PI,4*tier),(rs('Mystical_Fertilizer'),4*tier)] if name=='Watering_Can' else [
                (PI,2*tier),(rs('Prosperity_Gemstone'),2*tier)]
            recipe('Gear',id,base,*parts,*[(essence(i),8) for i in TIERS[:tier]],tier=tier,special=name)

for name,(limit,item,count,xp,slots) in ENCHANTMENTS.items():
    color='d88039' if slots=='armor' or slots in SLOTS else '8b72f2' if 'Bow' in slots else '58caba'
    add(rs(name+'_Scroll'),'Scroll',color,stack=100)
    recipe('Enchanter',rs(name+'_Scroll'),(item,count),(essence('Experience'),xp),rs('Blank_Book'),special='spell')

def export():
    dest=RES/'Rootstock'
    dest.mkdir(exist_ok=True,parents=True)
    def save(name,rows):
        (dest/(name+'.tsv')).write_text(''.join('\t'.join(map(str,row))+'\n' for row in rows),encoding='utf8',newline='\n')
    save('Recipes',RECIPES)
    save('Crops',[c.row(name) for name,c in CROPS.items()])
    save('Augments',[(key,v[0],v[2]) for key,v in AUGMENTS.items()])
    save('Gear',GEAR.items())
    save('Enchantments',[(n,v[0],v[4]) for n,v in ENCHANTMENTS.items()])
    save('Records',[(rs(n+'_Record'),'SFX_Rootstock_'+n) for n,*_ in RECORDS])
    print(len(ITEMS),'items,',len(RECIPES),'recipes,',len(CROPS),'crops,',len(AUGMENTS),'augments')

if __name__=='__main__': export()
