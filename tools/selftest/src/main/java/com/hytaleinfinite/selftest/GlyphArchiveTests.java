package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.blockspawner.BlockSpawnerTable;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.BlockEntity;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Resolve the retail spawner entry and install its block and component bundle together. */
record GlyphArchiveTests(SelfTest test,World world,int x,int y,int z) {
    private static final String DISK="Glyph_Archive_Disk";

    private ItemContainerBlock chest(int at) {
        var ref=BlockModule.getBlockEntity(world,x+at,y,z);
        return world.getChunkStore().getStore().getComponent(ref,ItemContainerBlock.getComponentType());
    }

    private void generate(int at,String table) {
        var entry=BlockSpawnerTable.getAssetMap().getAsset(table).getEntries().get(.5);
        var section=Blocks.sectionRef(world,x+at,y,z);
        var store=world.getChunkStore().getStore();
        var type=BlockType.getAssetMap().getAsset(entry.getBlockName());
        var id=BlockType.getAssetMap().getIndex(entry.getBlockName());
        var config=world.getWorldConfig();
        boolean resolve=config.isBlockSpawnersResolved();
        config.setBlockSpawnersResolved(true);
        try {
            BlockOperations.setBlock(world.getChunkStore(),section,x+at,y,z,id,type,0,0,
                SetBlockSettings.NO_SEND_PARTICLES|SetBlockSettings.NO_UPDATE_STATE);
            BlockEntity.setBlockEntity(store,section,store.getComponent(section,BlockComponentSection.getComponentType()),
                x+at,y,z,type,0,entry.getBlockComponents().clone());
        }
        finally { config.setBlockSpawnersResolved(resolve); }
        var chest=chest(at);
        var items=Containers.stacks(chest.getItemContainer());
        boolean expected=at!=6;
        test.expect(items.stream().filter(s->s.getItemId().equals(DISK)).count()==(expected?1:0)
                && items.stream().anyMatch(s->!s.getItemId().equals(DISK)),
            "Glyph / "+table+" keeps native loot "+(expected?"with one Archive Disk":"without an Archive Disk")+
            " / "+chest.getDroplist()+" / "+items.stream().map(s->s.getItemId()).toList());
    }

    void resume() {
        var loaded=Containers.stacks(chest(0).getItemContainer());
        var left=Containers.stacks(chest(2).getItemContainer());
        test.expect(loaded.stream().noneMatch(s->s.getItemId().equals(DISK))
                && left.stream().filter(s->s.getItemId().equals(DISK)).count()==1
                && "print(123)".equals(GlyphNode.at(world,x+8,y,z).file("local.lua")),
            "Glyph / looted chest stays looted and the local archive copy persists");
    }

    void run() {
        for (int i=0;i<=9;i++) test.place(x+i,y-1,z,"Rock_Stone",Direction.UP);
        generate(0,"Zone1_Goblin_Tier3");
        generate(2,"Portals_Hollows_Ancient_Chest");
        generate(4,"Portals_Goblin_Chest_Cache");
        generate(6,"Zone1_Goblin_Tier1");
        test.place(x+8,y,z,"Glyph_Terminal",Direction.UP);
        test.place(x+9,y,z,"Glyph_Disk_Dock",Direction.UP);
        var disk=ContainerPort.of(chest(0).getItemContainer()).extract(1,s->s.getItemId().equals(DISK),false);
        if (disk==null) return;
        var dock=ItemLookup.find(world,x+9,y,z,Direction.WEST);
        test.expect(dock.insert(disk,false)==1,"Glyph / treasure fits the Dock");
        var terminal=GlyphNode.at(world,x+8,y,z);
        terminal.save(world,"startup.lua","""
            local d="right"
            assert(disk.hasData(d) and not disk.getID(d) and disk.getLabel(d)=="The Archivist")
            assert(not pcall(disk.setLabel,d,"Other") and disk.getLabel(d)=="The Archivist")
            local root=assert(disk.getMountPath(d))
            local file=root.."/firefly.lua"
            assert(fs.getDrive(file)==root and fs.isReadOnly(root) and fs.attributes(file).isReadOnly)
            assert(fs.getFreeSpace(root)==0 and fs.getCapacity(root)==nil)
            assert(not fs.open(file,"a") and not fs.open(file,"w"))
            assert(not pcall(fs.delete,file) and not pcall(fs.move,file,"taken"))
            assert(not pcall(fs.makeDir,root.."/a") and not pcall(fs.writeFile,file,"bad"))
            assert(not pcall(fs.copy,"startup.lua",root.."/bad"))
            assert(shell.run("copy",file,"local.lua"))
            assert(fs.getSize(file)==fs.getSize("local.lua"))
            fs.writeFile("local.lua","print(123)")
            assert(fs.getSize(file)>100 and fs.getSize("local.lua")==10)
            assert(shell.run(root.."/firefly"))
            assert(shell.run(root.."/survey"))
            print("sealed")
            """);
        terminal.boot(world,null);
        test.when(()->terminal.screen().contains("Lights 0/6") || terminal.status().equals("Ready"),180,()->{
            test.expect(terminal.screen().contains("Lights 0/6") && terminal.event("key","81","false"),
                "Glyph / Archive game draws the first frame and accepts Q / "+terminal.status());
            test.when(()->terminal.screen().contains("sealed") || terminal.status().equals("Ready"),105,()->{
                String screen=terminal.screen();
                test.expect(screen.contains("sealed") && screen.contains("Caught 0") && screen.contains("right  drive"),
                    "Glyph / run both Archive programs, reject writes and edit the local copy / "+screen.replaceAll("\\s+"," "));
                terminal.powerOff(world);
            });
        });
    }
}
