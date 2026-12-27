"""The asset and runtime recipe source for Infinite Rootstock. Units are individual items."""
from dataclasses import dataclass
from pathlib import Path
import json
import re

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT/'mods/rootstock/src/main/resources'
TIERS = ('Inferium','Prudentium','Tertium','Imperium','Supremium','Awakened_Supremium')
COLORS = ('eab52c','8abc26','db6721','294cc3','a32739','362744')
IRON, GOLD, COPPER = ('Ingredient_Bar_'+s for s in ('Iron','Gold','Copper'))
DIAMOND = 'Rock_Gem_Diamond'
LIFE = 'Ingredient_Life_Essence'
STONE = 'Rock_Stone'
RED = 'Ingredient_Crystal_Red'
SOUL = 'Rootstock_Soulium_Dust'
SHARD = 'Rootstock_Prosperity_Shard'
BONE = 'Ingredient_Bone_Fragment'
VOID = 'Ingredient_Void_Essence'
ELEMENTS = ('Air','Earth','Water','Fire')
GEAR = {
    'Pickaxe':'Tool_Pickaxe_Thorium', 'Axe':'Tool_Hatchet_Thorium','Shovel':'Tool_Shovel_Thorium',
    'Hoe':'Tool_Hoe_Thorium','Sword':'Weapon_Sword_Thorium','Spear':'Weapon_Spear_Thorium',
    'Bow':'Weapon_Shortbow_Thorium','Crossbow':'Weapon_Crossbow_Iron','Staff':'Weapon_Staff_Crystal_Flame',
    'Shears':'Tool_Shears_Basic','Watering_Can':'Rootstock_Watering_Can',
    'Fishing_Rod':'Rootstock_Fishing_Rod','Sickle':'Rootstock_Diamond_Sickle','Scythe':'Rootstock_Diamond_Scythe',
    'Helm':'Armor_Thorium_Head','Cuirass':'Armor_Thorium_Chest',
    'Gauntlets':'Armor_Thorium_Hands','Greaves':'Armor_Thorium_Legs'
}
SLOTS = dict(Helm='Head',Cuirass='Chest',Gauntlets='Hands',Greaves='Legs')
MACHINES = ('Grafting_Bench','Tinkering_Table','Seed_Reprocessor','Soul_Extractor','Harvester',
            'Soulium_Spawner','Ore_Infuser','Furnace','Enchanter')

def rs(name): return 'Rootstock_'+name
def seed(name): return 'Plant_Seeds_Rootstock_'+name
def crop(name): return 'Plant_Crop_Rootstock_'+name+'_Block'
def essence(name): return rs(name+'_Essence')

@dataclass(frozen=True)
class Crop:
    tier: int
    material: str
    color: str
    consumed: int
    produced: int
    shape: str
    role: str = ''
    souls: int = 0
    spawn: int = 0
    extract: int = 0
    crux: str = ''
    environments: tuple = ()
    secondaryChance: float = .1
    respectsEffectiveFarmland: bool = True
    cluster: tuple = ()
    products: tuple = ()

    def row(self,name):
        data=(name,self.tier,self.material,self.role,self.souls,self.extract)
        if self.crux or self.environments or self.secondaryChance!=.1 or not self.respectsEffectiveFarmland:
            return (*data,self.crux,','.join(self.environments),self.secondaryChance,int(self.respectsEffectiveFarmland))
        return data

CROPS = {}
def plant(name, tier, item, color, cost=8, amount=4, form='Bloom', role='', souls=0, spawn=0, extract=0,
          *, cluster=(), products=(), crux='', environments=(),
          secondaryChance=.1, respectsEffectiveFarmland=True):
    if name in CROPS or not re.fullmatch(r'[A-Za-z0-9_]+',name) or not 1<=tier<=5:
        raise ValueError(name)
    if not re.fullmatch('[0-9a-fA-F]{6}',color) or not 1<=amount<=100 or not 1<=cost<=100:
        raise ValueError((name,color,cost,amount))
    if not isinstance(environments,(list,tuple)) or any(not isinstance(k,str) or not re.fullmatch(r'[A-Za-z0-9_.-]+',k)
            for k in ([crux] if crux else [])+list(environments)):
        raise ValueError((name,crux,environments))
    if form not in ('Bloom','Grain','Vine') or not isinstance(respectsEffectiveFarmland,bool) or not 0<=secondaryChance<=1:
        raise ValueError((name,form,secondaryChance,respectsEffectiveFarmland))
    if role:
        if not re.fullmatch('[A-Za-z0-9_]+',role) or any(c.role==role for c in CROPS.values()):
            raise ValueError((name,role))
        if not all(type(v)==int for v in (souls,spawn,extract)) or not (souls>0 and spawn>=0 and extract>0) or cluster:
            raise ValueError((name,souls,spawn,extract))
    elif souls or spawn or extract:
        raise ValueError(name)
    if not all(isinstance(t,(list,tuple)) and all(re.fullmatch('[A-Za-z0-9_]+',k) for k in t)
               for t in (cluster,products)) or len(set(products))!=len(products) or item in products:
        raise ValueError((name,cluster,products))
    CROPS[name]=Crop(tier,item,color,cost,amount,form,role,souls,spawn,extract,cluster=tuple(cluster),
                     products=tuple(products),crux=crux,environments=tuple(environments),
                     secondaryChance=secondaryChance,respectsEffectiveFarmland=respectsEffectiveFarmland)

for name, color, out in zip(ELEMENTS,('eee9bb','a77849','3188cf','fa5729'),
                            ('Ingredient_Motes_Light','Soil_Clay','Ingredient_Water_Essence','Ingredient_Fire_Essence')):
    plant(name,1,out,color,4,2,'Vine')
plant('Inferium',1,essence('Inferium'),COLORS[0],1,1,'Grain')
plant('Stone',1,STONE,'96a4ae',8,20,'Grain')
plant('Dirt',1,'Soil_Dirt','986440',8,24,'Grain')
plant('Wood',1,'Wood_Oak_Trunk','c1834a',3,16,'Vine')
plant('Ice',1,'Rock_Ice','9cdbed',8,24)
plant('Slate',1,'Rock_Slate','59607c',8,20,'Grain')
plant('Nature',2,LIFE,'7eb939',4,4,'Vine')
plant('Dye',2,'Plant_Flower_Common_Blue','c86abc',3,6)
plant('Volcanic',2,'Rock_Volcanic','c84d21',8,16,'Grain')
plant('Charcoal',2,'Ingredient_Charcoal','53506b',8,12,'Grain')
plant('Coral',2,'Ingredient_Water_Essence','f48386',4,4,'Vine')
plant('Honey',2,'Kinetic_Honey_Block','ed9a15',3,2,'Grain')
# Chocolate is a food and an ingredient for Kinetic's heated mixer.
plant('Chocolate',4,'Kinetic_Chocolate_Bar','984f2e',8,4,'Grain')
plant('Amethyst',2,'Ingredient_Crystal_Purple','9e4ac8',8,20,'Vine')
plant('Marble',2,'Rock_Marble','efe4d1',3,6)
plant('Limestone',2,'Rock_Lime','d7c394',8,16)
plant('Basalt',2,'Rock_Basalt','57515b',8,16)
plant('Quartz',3,'Rock_Quartzite','eed3e6',8,12)
plant('Glowstone',3,'Ingredient_Crystal_Yellow','eeba4c',8,12,'Grain')
plant('Redstone',3,RED,'ea3853',8,12,'Vine')
plant('Obsidian',3,'Rock_Gem_Voidstone','503778',8,8)
plant('Prismarine',3,'Ingredient_Crystal_Cyan','28aab8',3,8,'Vine')
plant('Sculk',3,'Ingredient_Crystal_Void','205887',8,8)
plant('Lapis',4,'Ingredient_Crystal_Blue','374ace',8,12,'Vine')
plant('Void',4,VOID,'7a34b0',8,4,'Vine')
plant('Experience',4,rs('Experience_Droplet'),'76e74f',8,8,'Grain')
plant('Soulium',4,SOUL,'7d5134',8,4,'Grain')
for n, tier, color, amount in (
    ('Copper',3,'da773f',6),('Iron',3,'c5c6c8',6),('Bronze',3,'c18348',4),
    ('Silver',3,'a8c5df',4),('Gold',4,'ffb723',4),('Thorium',4,'41bb80',4),
    ('Cobalt',4,'3065d0',3),('Adamantite',5,'c23843',2),('Mithril',5,'8cd5f5',1),
    ('Onyxium',5,'5d4389',1),('Prisma',5,'ea8eda',1)):
    plant(n,tier,'Ingredient_Bar_'+n,color,8,amount,'Grain' if n in ('Copper','Iron','Gold','Silver','Bronze') else 'Bloom')
for n,color in zip(('Diamond','Emerald','Ruby','Sapphire','Topaz','Zephyr'),
                   ('2bd9f5','18c574','eb2a48','2764db','e8a522','53c3bc')):
    amount=(8,6) if n in ('Ruby','Sapphire') else (9,1)
    plant(n,5 if n in ('Diamond','Emerald','Zephyr') else 4,'Rock_Gem_'+n,color,*amount)
for n,color in (('Pink','e282cf'),('Green','4ea234'),('White','dbe9ed')):
    plant(n+'_Crystal',3,'Ingredient_Crystal_'+n,color,8,8,'Vine')

# Live items and NPC role IDs. Extraction counts in twentieths of a soul.
for row in (
 ('Pig',2,'Food_Pork_Raw','e18c89','Pig',8,12,10),
 ('Chicken',2,'Food_Chicken_Raw','e4cb8b','Chicken',8,12,10),
 ('Cow',2,'Food_Beef_Raw','9b6252','Cow',8,12,10),
 ('Sheep',2,'Ingredient_Fabric_Scrap_Wool','eff0e4','Sheep',8,12,4),
 ('Jellyfish',2,'Ingredient_Motes_Light','436ae2','Jellyfish_Blue',6,12,5),
 ('Fish',2,'Food_Fish_Raw','72b4c0','Trout_Rainbow',6,12,10),
 ('Frog',2,'Ingredient_Tree_Sap','7bc348','Frog_Green',12,12,10),
 ('Crab',2,'Ingredient_Chitin_Sturdy','e44e30','Crab',6,12,10),
 ('Armadillo',2,'Ingredient_Hide_Scaled','b67b76','Armadillo',6,12,10),
 ('Zombie',3,'Ingredient_Fabric_Scrap_Linen','5c8864','Zombie',10,16,10),
 ('Skeleton',3,BONE,'c7c4bb','Skeleton_Fighter',10,16,10),
 ('Lobber',3,'Ingredient_Powder_Boom','c37c2e','Goblin_Lobber',10,16,10),
 ('Spider',3,'Ingredient_Spider_Silk','a13a50','Spider',10,16,5),
 ('Bat',3,'Ingredient_Hide_Dark','53558b','Bat',6,12,10),
 ('Rabbit',3,'Ingredient_Hide_Soft','dc9883','Rabbit',6,16,5),
 ('Thunder_Spirit',4,'Ingredient_Lightning_Essence','9a82f3','Spirit_Thunder',4,24,10),
 ('Ember_Spirit',4,'Ingredient_Fire_Essence','e78636','Spirit_Ember',10,24,10),
 ('Frost_Spirit',4,'Ingredient_Ice_Essence','a7d9f8','Spirit_Frost',4,24,10),
 ('Void_Spectre',4,'Ingredient_Voidheart','783892','Void_Spectre',8,24,10),
 ('Burnt_Knight',5,'Ingredient_Sinue_Cindersinue','ae5236','Skeleton_Burnt_Knight',8,32,10),
):
    name,tier,item,color,role,cap,spawn,extract=row
    cost,amount={'Skeleton':(8,12),'Spider':(3,8),'Rabbit':(3,8),'Crab':(8,4),
                 'Armadillo':(8,4),'Zombie':(3,12),'Sheep':(8,6),
                 'Void_Spectre':(8,4)}.get(name,(3,6 if tier<4 else 2))
    plant(name,tier,item,color,cost,amount,'Vine',role,cap,spawn,extract)

# These families have their own seeds, drops and bills. Existing native plants keep their IDs.
plant('Deepslate',1,rs('Deepslate'),'535571',8,20,'Grain')
plant('Nether',2,rs('Netherrack'),'ac3932',8,24,'Grain')
plant('Coal',2,rs('Coal'),'3e4555',8,12,'Grain')
plant('Nether_Quartz',3,rs('Nether_Quartz'),'ffd5cd',8,12)
plant('Lapis_Lazuli',4,rs('Lapis_Lazuli'),'3053e1',8,12,'Vine')
plant('End',4,rs('End_Stone'),'e0dd95',8,24)
plant('Netherite',5,rs('Netherite_Ingot'),'634156',8,1,'Grain')

# Distinct Hytale roles let old and new jars coexist. No role is routed to two families.
for name,tier,raw,color,role,cap,spawn,extract,cost,qty in (
    ('Squid',2,'Ink_Sac','3fbed0','Jellyfish_Cyan',6,12,5,3,6),
    ('Slime',2,'Slime_Ball','e95f23','Toad_Rhino_Magma',12,12,10,3,8),
    ('Turtle',2,'Turtle_Scute','999948','Tortoise',6,12,10,8,4),
    ('Creeper',3,'Gunpowder','b95b32','Goblin_Launcher',10,16,10,3,6),
    ('Phantom',3,'Phantom_Membrane','36bbb6','Wraith',6,12,10,8,4),
    ('Breeze',4,'Breeze_Rod','ddb439','Golem_Crystal_Thunder',4,24,10,8,4),
    ('Blaze',4,'Blaze_Rod','f05019','Golem_Crystal_Flame',10,24,10,8,6),
    ('Ghast',4,'Ghast_Tear','7ccdda','Golem_Crystal_Frost',4,24,10,8,2),
    ('Enderman',4,'Ender_Pearl','7777cf','Shadow_Knight',8,24,10,8,4),
    ('Wither_Skeleton',5,'Coal','88533d','Skeleton_Burnt_Lancer',8,32,2,8,12),
):
    plant(name,tier,rs(raw),color,cost,qty,'Vine',role,cap,spawn,extract)

# Nonstandard resource IDs. Other Infinite ingots and bars are discovered below.
for row in (
 ('Zinc',3,'Kinetic_Zinc_Bar','a4b9bb',8,4),('Brass',3,'Kinetic_Brass_Billet','d8a838',8,4),
 ('Uranium',4,'Circuitry_Dust_Uranium','9ac344',8,2),
 ('Plutonium',5,'Circuitry_Dust_Plutonium','e77842',9,1),
 ('Silicon',2,'Circuitry_Silicon','6983a3',3,8),
 ('Quartz_Dust',3,'Circuitry_Quartz_Dust','f3ddeb',8,8),
 ('Plastic',3,'Circuitry_Plastic','e4e9d3',8,4),('Resin',2,'Circuitry_Plant_Resin','eaab43',3,8),
 ('Oil_Sand',3,'Circuitry_Oil_Sand','63464b',8,4),
 ('Carbon',3,'Circuitry_Carbon_Dust','463d5c',8,8),
 ('Prism_Dust',4,'Circuitry_Prism_Dust','67eac4',8,4),
 ('Phase',5,'Circuitry_Phase_Crystal','8454f3',9,1),
 ('Rune',4,'Circuitry_Rune_Crystal','479bdd',8,2),
 ('Echo',4,'Circuitry_Echo_Shard','3993a3',8,2),
 ('Soul_Bloom',4,'Circuitry_Soul_Bloom','df6fab',8,2),
 ('Star_Flakes',5,'Circuitry_Star_Flakes','f1aa73',9,1),
 ('Ember_Rod',4,'Circuitry_Ember_Rod','ff682f',8,3),
 ('Lattice_Silicon',2,'Lattice_Silicon','717e98',3,8),
 ('Prism',3,'Lattice_Prism','5cc5ff',8,6),
 ('Sky_Stone',3,'Lattice_Sky_Stone','6c6985',8,16),
 ('Ember_Prism',4,'Lattice_Ember_Prism','ed9256',8,4),
 ('Rift_Dust',5,'Lattice_Rift_Dust','a154b9',9,1),
 ('Exotic_Matter',5,'Circuitry_Exotic_Matter','bd50ad',9,1),
 ('Phase_Crystal',4,'Lattice_Phase_Crystal','8b55f4',8,6),
 ('Matter_Ball',4,'Lattice_Matter_Ball','97a4c9',8,4),
):
    plant(*row, 'Vine' if row[1]==4 else 'Bloom')

# Reference progression for compatible materials that may be supplied by a later pack.
# A name alone never creates a crop. A matching player item must exist in the build.
OPTIONAL={}
for tier,cost,yield_,names in (
        (2,3,8,'Rubber Silicon Sulfur Saltpeter Niter Grains_Of_Infinity Menril'),
        (2,8,8,'Aluminum Aluminium'),(2,8,16,'Apatite'),
        (3,8,4,'Tin Bronze Zinc Brass Silver Lead Amethyst_Bronze Slimesteel Pig_Iron Steeleaf Ironwood'),
        (3,8,5,'Graphite Redstone_Alloy Conductive_Alloy Manasteel'),
        (3,8,6,'Copper_Alloy Certus_Quartz'),(3,8,16,'Aquamarine Sky_Stone'),
        (3,8,8,'Quartz_Enriched_Iron'),
        (4,8,3,'Steel Flux_Infused Hop_Graphite Cobalt Rose_Gold Pulsating_Alloy Energetic_Alloy Refined_Glowstone Knightmetal Energized_Steel Blazing'),
        (4,8,4,'Nickel Constantan Electrum Invar Signalum Lumium Soularium Dark_Steel Elementium Osmium Starmetal'),
        (4,8,2,'Uranium Refined_Obsidian Fiery'),(4,8,6,'Ruby Sapphire Peridot Compressed_Iron Fluix'),(4,8,8,'Fluorite'),
        (5,8,2,'Starsteel Arc_Alloy Cerametal Silvered_Adamantite Mirror_Alloy Platinum Iridium Enderium Manyullyn Queens_Slime Hepatizon Vibrant_Alloy End_Steel Terrasteel Uraninite'),
        (5,8,1,'Draconium Rock Flux_Infused_Gem'),(5,8,4,'Yellorium'),(5,8,3,'Cyanite'),(5,9,1,'Niotic Spirited')):
    for key in names.split(): OPTIONAL[key.casefold()]=(tier,cost,yield_)

# An ore block needs its own provider. A dust or ingot by itself is never an ore.
ORE_COSTS={
    'certus_quartz':4,'aquamarine':4,'rock_crystal':8,'aluminum':3,'iridium':8,'lead':4,
    'nickel':6,'platinum':4,'saltpeter':3,'sulfur':3,'tin':4,'uranium':6,'zinc':4,
    'draconium':8,'yellorium':8,'apatite':6,'peridot':6,'ruby':6,'sapphire':6,'fluorite':6,'osmium':6,
}
INFUSIONS={}
EXTRA_PRODUCTS={}
MATERIAL_NAMES=dict(line.split('\t') for line in Path(__file__).with_name('rootstock_materials.tsv').read_text().splitlines())

def discover(root=ROOT):
    before=set(CROPS)
    items={path.stem:path for path in sorted(root.glob('mods/*/src/main/resources/Server/Item/Items/**/*.json'))
           if path.relative_to(root/'mods').parts[0]!='rootstock'}
    def properties(id):
        return json.loads(items[id].read_text(encoding='utf-8-sig')) if id in items else {}

    # A module can deliberately opt in a consumable. Hidden model variants are never sources.
    for path in sorted(root.glob('mods/*/src/main/resources/Rootstock/Crops/*.json')):
        declaration=json.loads(path.read_text(encoding='utf-8-sig'))
        # Opt-in providers supply the actual Hytale item IDs and NPC roles. Keep the
        # upstream economics for the three optional elemental creatures and flower set.
        name=declaration['name']
        if name in ('Blitz','Blizz','Basalz'):
            if not declaration.get('role'): raise ValueError(f'{name} needs an NPC role')
            declaration.update(tier=3,form='Vine',souls=6,extract=10,spawn=0,cost=8,amount=6)
        if name=='Mystical_Flower' and 'flowers' in declaration:
            flowers=declaration.pop('flowers')
            white=flowers.pop('white')
            declaration.update(tier=2,item=white,products=list(flowers.values()),cost=3,amount=6,
                               cluster=[flowers[k] for k in ('cyan','orange','pink','red')])
        sources=[declaration['item'],*declaration.get('cluster',()),*declaration.get('products',())]
        if not any(properties(k).get('Variant') for k in sources):
            plant(**declaration)
    existing={c.material for c in CROPS.values()}
    def available(item):
        if item not in items: return False
        info=properties(item)
        return not info.get('Variant') and not any(k in info for k in ('Weapon','Tool','Armor','Utility'))

    # Provider-specific names that a generic Ingot / Gem suffix cannot identify.
    # Order matters: when both dust names are present, prefer saltpeter for the seeds.
    for suffix,name in MATERIAL_NAMES.items():
        for item in items:
            if item.partition('_')[2]!=suffix or item in existing or not available(item): continue
            if name!='Menril' and properties(item).get('Consumable'): continue
            if name not in CROPS:
                tier,cost,amount=OPTIONAL[name.casefold()]
                shape='Grain' if suffix.endswith('Ingot') else 'Bloom'
                plant(name,tier,item,'80cebe' if name=='Menril' else '91bed6',cost,amount,shape)
            elif name=='Saltpeter' and name not in before:
                EXTRA_PRODUCTS[item]=(name,8,((essence(name),3),))
            existing.add(item)

    # Metal forms win over their dust or ore-processing intermediate. Never synthesize a
    # second crop from a derived form or match an infix in a finished machine name.
    for metallic in (True,False):
        forms='Ingot|Bar' if metallic else 'Crystal|Gem|Shard|Dust'
        for id in items:
            if id in existing or id in ('Kinetic_Crystal_Board','Lattice_Sky_Dust'): continue
            match=re.fullmatch(rf'([A-Za-z0-9]+)_(?:({forms})_(.+)|(.+)_({forms}))',id)
            if not match: continue
            mod,first,a,b,last=match.groups()
            raw=a or b
            # These are separate resources with different tiers, even when supplied together.
            if (first or last)=='Gem' and raw.casefold()=='flux_infused':
                raw+='_Gem'
            if raw.startswith('Small_') or not re.fullmatch('[A-Za-z0-9_]+',raw): continue
            item=properties(id)
            if item.get('Variant') or item.get('Consumable'): continue
            if not metallic:
                if raw in CROPS or item.get('BlockType') or item.get('MaxStack')==1: continue
                if any(k in item for k in ('Weapon','Tool','Armor','Utility')): continue
                if item.get('Categories') and not any(k.endswith(('.Materials','.Ingredients','.Resources')) for k in item['Categories']): continue
            form=first or last
            name=raw if raw not in CROPS else mod+'_'+raw
            if name in CROPS: continue
            tier,cost,amount=OPTIONAL.get(raw.casefold(),(4,8,4) if metallic else (5,9,1))
            colors=['a9cbd5','dbc285','689adc','a995cc','d68471','94bc98']
            shape='Grain' if metallic else 'Vine' if form in ('Crystal','Shard') else 'Bloom'
            plant(name,tier,id,colors[sum(map(ord,name))%len(colors)],cost,amount,shape)
            existing.add(id)
    for name in sorted(CROPS.keys()-before):
        material=CROPS[name].material
        if material not in items: continue
        mod=material.split('_',1)[0]
        if name=='Menril':
            for suffix,quantity,inputs in [('Log',16,((essence(name),3),)),
                    ('Sapling',8,((essence(name),2),essence('Nature')))]:
                output=f'{mod}_Menril_{suffix}'
                if available(output): EXTRA_PRODUCTS[output]=(name,quantity,inputs)
        if name=='Aquamarine':
            output=f'{mod}_Marble_Raw'
            if available(output): EXTRA_PRODUCTS[output]=(name,16,((essence('Marble'),8),essence(name)))
        mineral='Rock_Crystal' if name=='Rock' and material.endswith('_Rock_Crystal') else name
        family=mineral.casefold().replace('aluminium','aluminum')
        if family not in ORE_COSTS: continue
        source=items[material].relative_to(root/'mods').parts[0]
        host='Soil_Sand' if family=='aquamarine' else 'Rock_Stone'
        # Preserve explicit provider recipes for unusual matrices and alternative rock types.
        candidates=[f'{mod}_{mineral}_Ore',f'{mod}_Ore_{mineral}',f'Ore_{mineral}',f'{mod}_{mineral}_Ore_Stone']
        if family=='aquamarine': candidates=[f'{mod}_Aquamarine_Shale',*candidates[:-1]]
        for ore in candidates:
            if ore not in items or items[ore].relative_to(root/'mods').parts[0]!=source: continue
            block=properties(ore)
            if block.get('Variant') or block.get('Consumable') or not ('BlockType' in block or block.get('Parent')): continue
            INFUSIONS[ore]=(host,name,ORE_COSTS[family])
            break
discover()

# The identifiers here double as persisted socket codes.
AUGMENTS={}
def augment(family, ranks, catalyst, slots):
    for i,rank in enumerate(ranks):
        key=family if len(ranks)==1 else family+'_'+('I','II','III','IV','V')[i]
        AUGMENTS[key]=(int(rank),catalyst[i] if isinstance(catalyst,list) else catalyst,slots)

augment('Absorption','12345',rs('Golden_Apple'),'armor')
augment('Health_Boost','12345',(rs('Golden_Apple'),rs('Wither_Skeleton_Skull')),'armor')
augment('Luck','135',GOLD,'armor')
augment('Speed','234',rs('Sugar'),'Greaves')
augment('Jump_Boost','234',rs('Rabbit_Foot'),'Greaves')
augment('Haste','345',RED,'Cuirass')
augment('Strength','345',[(rs('Nether_Quartz_Block'),'Weapon_Sword_'+metal) for metal in ('Iron','Iron','Thorium')],
        'Sword')
for spec in (('Mining','2345','Tool_Pickaxe','Pickaxe Axe Shovel'),
             ('Attack','345','Weapon_Sword','Sword'),
             ('Tilling','2345','Tool_Hoe','Hoe'),('Pathing','1234','Tool_Shovel','Shovel')):
    name,ranks,tool,where=spec
    augment(name+'_AOE',ranks,[tool+('_Iron' if i<2 else '_Thorium') for i in range(len(ranks))],where)
for name,tier,item,slot in (
 ('Nausea_Resistance','1',('Ingredient_Leather_Light','Infinite_Canister_Milk'),'Helm'),('Night_Vision','2',rs('Golden_Carrot'),'Helm'),
 ('Water_Breathing','2','Fish_Pufferfish_Item','Helm'),('Blindness_Resistance','2',('Furniture_Crude_Torch',rs('Glowstone_Block')),'Helm'),
 ('Fire_Resistance','3',rs('Magma_Cream'),'armor'),('Step_Assist','3','Rock_Stone_Stairs','Greaves'),
 ('No_Fall_Damage','3',(DIAMOND,'Ingredient_Fabric_Scrap_Wool'),'Greaves'),('Slow_Falling','3',rs('Phantom_Membrane'),'Greaves'),
 ('Weakness_Resistance','3',(rs('Nether_Quartz_Block'),'Tool_Hatchet_Iron'),'Cuirass'),('Slowness_Resistance','3',(rs('Rabbit_Foot'),rs('Sugar')),'Greaves'),
 ('Poison_Resistance','4','Infinite_Canister_Milk','armor'),('Mining_Fatigue_Resistance','4',(GOLD,'Tool_Pickaxe_Iron'),'armor'),
 ('Hunger_Resistance','4',('Food_Pie_Pumpkin','Food_Salad_Mushroom'),'Helm'),('Wither_Resistance','5',(rs('Wither_Skeleton_Skull'),rs('Cognizant_Dust')),'armor'),
 ('Flight','5',rs('Cognizant_Dust'),'Cuirass')):
    augment(name,tier,item,slot)

# Per-level ingredients, XP essence and compatible sockets, including host-specific substitutes.
MELEE='Sword Axe Scythe Dagger Spear'
RANGED='Bow Crossbow Staff'
MINERS='Pickaxe Axe Shovel Hoe Shears'
ENCHANTMENTS={
    'Mystical_Enlightenment':(5,essence('Supremium'),3,64,'Sword Axe Scythe'),
    'Soul_Siphoning':(5,SOUL,8,64,'Dagger'),
    'Aqua_Affinity':(1,'Plant_Flower_Water_Duckweed',6,64,'Helm'),
    'Bane_Of_Arthropods':(5,'Ingredient_Sac_Venom',12,64,MELEE),
    'Blast_Protection':(4,rs('Gunpowder'),12,64,'armor'),
    'Breach':(4,COPPER,12,64,'Sword Axe Scythe'),
    'Channeling':(1,'Ingredient_Lightning_Essence',1,64,'Spear Staff'),
    'Density':(5,IRON,18,64,'Sword Axe Scythe'),
    'Depth_Strider':(3,'Ingredient_Crystal_Cyan',12,64,'Greaves'),
    'Efficiency':(5,RED,16,64,MINERS),
    'Feather_Falling':(4,'Ingredient_Feathers_Light',16,64,'Greaves'),
    'Fire_Aspect':(2,rs('Blaze_Rod'),8,64,MELEE),
    'Fire_Protection':(4,rs('Magma_Cream'),12,64,'armor'),
    'Flame':(1,rs('Blaze_Powder'),16,64,RANGED),
    'Fortune':(3,GOLD,12,64,'Pickaxe'),
    'Frost_Walker':(2,'Rock_Ice',24,64,'Greaves'),
    'Impaling':(5,IRON,12,64,'Spear'),
    'Infinity':(1,'Weapon_Arrow_Iron',32,64,'Bow'),
    'Knockback':(2,'Kinetic_Mechanical_Piston',4,64,MELEE),
    'Looting':(3,'Rock_Gem_Emerald',8,64,MELEE+' '+RANGED),
    'Loyalty':(3,'Ingredient_Strap_Leather',6,64,'Spear'),
    'Luck_Of_The_Sea':(3,rs('Lapis_Lazuli'),16,64,'Fishing_Rod'),
    'Lunge':(3,'Ingredient_Powder_Boom',32,64,'Spear'),
    'Lure':(3,'Food_Fish_Raw',16,64,'Fishing_Rod'),
    'Mending':(1,rs('Wither_Skeleton_Skull'),3,256,'any'),
    'Multishot':(1,'Weapon_Shortbow_Iron',3,128,'Crossbow'),
    'Piercing':(4,'Ingredient_Crystal_Purple',12,64,'Crossbow'),
    'Power':(5,'Soil_Pebbles',12,64,RANGED),
    'Projectile_Protection':(4,BONE,12,64,'armor'),
    'Protection':(4,'Ingredient_Leather_Medium',16,64,'armor'),
    'Punch':(2,'Ingredient_Spider_Silk',12,64,RANGED),
    'Quick_Charge':(3,rs('Sugar'),16,64,'Crossbow'),
    'Respiration':(3,'Potion_Empty',18,64,'Helm'),
    'Riptide':(3,rs('Ender_Pearl'),4,64,'Spear'),
    'Sharpness':(5,rs('Nether_Quartz'),16,64,MELEE),
    'Silk_Touch':(1,rs('Slime_Ball'),32,128,'Pickaxe'),
    'Smite':(5,rs('Rotten_Flesh'),16,64,MELEE),
    'Soul_Speed':(3,'Soil_Dirt_Burnt',16,64,'Greaves'),
    'Sweeping_Edge':(3,DIAMOND,4,64,MELEE),
    'Swift_Sneak':(3,'Kinetic_Chocolate_Bar',12,64,'Greaves'),
    'Thorns':(3,'Plant_Flower_Common_Red',12,64,'armor'),
    'Unbreaking':(3,'Rock_Gem_Voidstone',12,64,'any'),
    'Wind_Burst':(3,rs('Wind_Charge'),20,64,'Sword Axe Scythe')
}

# Creature records play on the Sound Effects channel. Keep this order stable for saved turntable states.
RECORDS=[
    ('Bat','Grey'),('Chick','Yellow'),('Bunny','Orange'),('Frog','Lime'),('Fox','Red'),
    ('Duck','Cyan'),('Owl','Purple'),('Flamingo','Scarlet'),('Raven','Black'),('Lamb','White'),
    ('Sparrow','Ocean'),('Gecko','Green'),('Golem_Frost','Cyan','Deepslate','End'),
    ('Golem_Earth','Cyan','Copper','Gold'),('Golem_Sand','Orange','Copper','Gold'),
    ('Chicken','Red','Chicken','Zombie'),('Wolf','Cyan','Stone','Enderman'),
    ('Emberwulf','Gold','Nether','Netherite'),('Bear_Grizzly','Cyan','Copper','Stone'),
    ('Bison','Diamond','Stone','Copper'),('Moose_Bull','White','Ghast','Nether')
]
