"""Build optional pack crop assets outside the checked-in base catalog."""
from pathlib import Path
import json
import shutil
import sys
import tempfile
import rootstock as rs


def build(target):
    core=rs.RES
    known={row.split('\t',1)[0] for row in (core/'Rootstock/Crops.tsv').read_text().splitlines()}
    names=rs.CROPS.keys()-known
    if not names:
        return
    with tempfile.TemporaryDirectory() as tmp:
        stage=Path(tmp)
        rs.COMMON=stage/'Common'
        rs.SERVER=stage/'Server'
        rs.ITEMS_DIR=rs.SERVER/'Item/Items/Infinite/Rootstock'
        rs.motion.RES=stage
        rows=[]
        ids=set()
        lang=[]
        for name in sorted(names):
            c=rs.CROPS[name]
            rows.append(c.row(name))
            parts=[(rs.seed(name),'Seeds'),(rs.crop(name),'Crop'),(rs.essence(name),'Essence')]
            if c.role: parts.append((rs.rs(name+'_Soul_Jar'),'Soul Jar'))
            if c.cluster: parts.append((rs.rs(name+'_Cluster'),'Cluster'))
            for key,kind in parts:
                ids.add(key)
                rs.generate(key,rs.ITEMS[key])
                item=rs.ITEMS_DIR/(key+'.json')
                data=json.loads(item.read_text())
                data['TranslationProperties']={'Name':f'rootstock_additions.items.{key}.name'}
                item.write_text(json.dumps(data,indent=2)+'\n',encoding='utf8')
                lang.append(f'items.{key}.name = {name.replace("_"," ")} {kind}')
        tables=stage/'Rootstock'
        tables.mkdir()
        def table(key,values):
            (tables/(key+'.tsv')).write_text(''.join('\t'.join(map(str,v))+'\n' for v in values),encoding='utf8')
        table('ExtraCrops',rows)
        table('ExtraRecipes',[r for r in rs.RECIPES if r[2] in ids or any(pair.split(':')[0] in ids for pair in r[5].split(','))])
        language=rs.SERVER/'Languages/en-US/rootstock_additions.lang'
        language.parent.mkdir(parents=True,exist_ok=True)
        language.write_text('\n'.join(lang)+'\n',encoding='utf8')
        for src in stage.rglob('*'):
            rel=src.relative_to(stage)
            if not src.is_file() or (core/rel).is_file(): continue
            out=target/rel
            out.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(src,out)
    print('Rootstock generated',', '.join(sorted(names)))


if __name__=='__main__':
    build(Path(sys.argv[1]))
