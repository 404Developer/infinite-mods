"""Compare conditionally enabled recipes with generated bills in a throwaway provider."""
from collections import Counter
import json
from pathlib import Path
import sys
import tempfile

import rootstock_catalog as catalog


def provider_id(value):
    if 'tag' in value:
        tag=value['tag'].split(':')[-1]
        if tag=='rubbers': return 'Test_Rubber'
        form,kind=tag.split('/')
        return 'Test_'+form.removesuffix('s').title()+'_'+kind.title()
    return 'Test_'+value['id'].split(':')[-1].title()


def key(value):
    name=value.split(':')[-1].removesuffix('_essence')
    return {'flux_infused_ingot':'Flux_Infused','rock_crystal':'Rock','fiery_ingot':'Fiery',
            'blazing_crystal':'Blazing','niotic_crystal':'Niotic','spirited_crystal':'Spirited'}.get(name,name.title())


def verify(path,files,reprocessors):
    with tempfile.TemporaryDirectory() as tmp:
        root=Path(tmp)
        resources=root/'mods/test/src/main/resources'
        items=resources/'Server/Item/Items/Test'
        providers=resources/'Rootstock/Crops'
        items.mkdir(parents=True)
        providers.mkdir(parents=True)
        def supply(item,block=False):
            (items/(item+'.json')).write_text('{"BlockType":{}}' if block else '{}')
        expected={}
        flowers={}
        for file in files:
            data=json.loads((path/file).read_text(encoding='utf8'))
            q=data['result'].get('count',1)
            group=file.split('/')[0]
            rule=''
            if group=='ore_infusion':
                matrix,ore=data['ingredients']
                rock={'minecraft:stone':'Rock_Stone','minecraft:sand':'Soil_Sand'}[matrix['ingredient']]
                inputs={rock:matrix['count'],catalog.essence(key(ore['ingredient'])):ore['count']}
                page='Ore_Infuser'
                out=provider_id(data['result'])
                supply(out,True)
            elif group=='souls':
                name=key(data['result']['type'])
                material=provider_id({'id':data['input']})
                supply(material)
                declaration=dict(name=name,item=material,color='af78ad',role='Test_'+name)
                (providers/(name+'.json')).write_text(json.dumps(declaration))
                page='Soul_Extractor'
                inputs={catalog.rs('Soul_Jar'):1,material:1}
                out=catalog.rs(name+'_Soul_Jar')
                rule='extract:'+str(round(data['result']['souls']*20))
            else:
                raw=[data['key'][i] for row in data.get('pattern',[]) for i in row if i!=' ']+data.get('ingredients',[])
                if group=='essence':
                    assert all(k.endswith('_essence') for k in raw),file
                    page='Produce'
                    inputs=Counter(catalog.essence(key(k)) for k in raw)
                    out=provider_id(data['result'])
                    supply(out)
                    if out.endswith('_Mystical_Flower'):
                        flowers[out[5:-16].lower()]=out
                else:
                    assert file=='mystical_flower_agglomeratio.json',file
                    page='Craft'
                    inputs=Counter(provider_id({'id':v}) for v in raw)
                    out=catalog.rs('Mystical_Flower_Cluster')
            expected[file]=(page,out,q,rule,dict(inputs))
        if flowers:
            (providers/'flowers.json').write_text(json.dumps(dict(name='Mystical_Flower',flowers=flowers,color='e581ca')))
        # Inputs above come from upstream. Generate the host catalogue only after building
        # the provider, in a separate interpreter from the stock recipe comparison.
        stock=set(catalog.CROPS)
        catalog.discover(root)
        import rootstock_recipes as pack
        bills=[]
        for page,_,out,q,rule,items in pack.RECIPES:
            cost={k:int(n) for k,n in (p.split(':') for p in items.split(','))}
            bills.append((page,out,q,rule,cost))
        # Every registered crop also has an upstream generated reprocessing recipe.
        # Validate the shipped catalogue first, then the conditional crops from the fixture.
        for file,spec in reprocessors.items():
            name=spec['crop']
            assert name in catalog.CROPS and (name in stock)==spec['present'],(file,name)
            payment={catalog.seed(name):1}
            assert ('Seed_Reprocessor',catalog.essence(name),spec['count'],'',payment) in bills,file
        assert len(reprocessors)==136 and len(catalog.CROPS.keys()-stock)==65
        print('Matched',len(reprocessors),'generated reprocessor recipes across stock and provider crops.')
        missing=[(k,v) for k,v in expected.items() if v not in bills]
        assert not missing,(len(missing),missing[:5])
        print('Matched all',len(files),'conditional recipe files with temporary providers,',
              len(catalog.CROPS.keys()-stock),'extra crops.')


if __name__=='__main__':
    verify(Path(sys.argv[1]),**json.load(sys.stdin))
