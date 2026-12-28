package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import org.bson.BsonDocument;

/** Exercise the Rover and peripheral paths on real items in the running server's asset store. */
record GlyphItemTests(SelfTest test,World world,int x,int y,int z) {
    private static ItemStack stamped(String data) {
        return new ItemStack("Glyph_Logic_Core").withMetadata("PrivateFixture",BsonDocument.parse(data));
    }

    void run(Runnable done) {
        test.place(x,y,z,"Glyph_Rover",Direction.UP);
        test.place(x+1,y,z,"Furniture_Crude_Chest_Small",Direction.UP);
        var ref=BlockModule.getBlockEntity(world,x+1,y,z);
        var base=world.getChunkStore().getStore().getComponent(ref,ItemContainerBlock.getComponentType());
        var old=base.getItemContainer();
        var wide=new SimpleItemContainer((short)512);
        for (short i=0;i<449;i++) wide.setItemStackForSlot(i,new ItemStack("Ingredient_Bar_Copper",2));
        var tag=new ItemDisplayMetadata(Message.raw("North Crane"),Message.raw("First bay\nKeep dry"));
        var named=new ItemStack("Glyph_Logic_Core").withMetadata(ItemDisplayMetadata.KEYED_CODEC,tag);
        wide.setItemStackForSlot((short)510,named);
        wide.setItemStackForSlot((short)511,new ItemStack("Ingredient_Fibre",37));
        base.setItemContainer(wide);
        var robot=GlyphNode.at(world,x,y,z);
        var bag=robot.inventory();
        bag.setItemStackForSlot((short)0,new ItemStack("Glyph_Logic_Core"));
        bag.setItemStackForSlot((short)1,named);
        bag.setItemStackForSlot((short)2,stamped("{b:2,a:[{x:7,y:1},1]}"));
        bag.setItemStackForSlot((short)3,stamped("{a:[{y:1,x:7},1],b:2}").withQuantity(3));
        bag.setItemStackForSlot((short)4,stamped("{b:2,a:[1,{x:7,y:1}]}"));
        bag.setItemStackForSlot((short)5,new ItemStack("Potion_Health"));
        bag.setItemStackForSlot((short)6,new ItemStack("Potion_Antidote"));
        bag.setItemStackForSlot((short)7,stamped("{size:12,fragile:true,loads:[{a:1,b:2},{b:2,a:1}]}"));
        wide.setItemStackForSlot((short)448,stamped("{loads:[{b:2,a:1},{a:1,b:2}],fragile:true,size:12}").withQuantity(4));
        bag.setItemStackForSlot((short)8,stamped("{size:12}"));
        bag.setItemStackForSlot((short)9,stamped("{size:'12'}"));
        bag.setItemStackForSlot((short)10,stamped("{size:12.0}"));
        bag.setItemStackForSlot((short)11,stamped("{size:[12]}"));
        bag.setItemStackForSlot((short)12,stamped("{size:{value:12}}"));
        robot.save(world,"startup.lua","""
            local chest=assert(peripheral.wrap("left"))
            local contents=chest.list()
            local total=0
            for _ in pairs(contents) do total=total+1 end
            assert(chest.size()==512 and total==451,tostring(chest.size()).."/"..total)
            assert(not contents[510] and contents[512].count==37 and contents[512].name=="Ingredient_Fibre")
            assert(chest.getItemDetail(511).nbt==contents[511].nbt)
            local function absent(...) return select("#",...)==1 and (...)==nil end
            assert(absent(chest.getItemDetail(510)) and absent(peripheral.call("left","getItemDetail",510)))
            assert(absent(turtle.getItemDetail(16)) and absent(turtle.getItemDetail(16,true)))
            assert(absent(turtle.getEquippedLeft()) and absent(turtle.getEquippedRight()))
            print("all 512")
            local raw=turtle.getItemDetail(1)
            assert(not raw.nbt and not raw.displayName and not raw.lore and not raw.itemGroups)
            local core=turtle.getItemDetail(1,true)
            print(core.displayName)
            assert(core.displayName=="Logic Core" and core.itemGroups[1]=="Infinite.Materials")
            assert(core.lore[1]:find("copper circuit"))
            local custom=chest.getItemDetail(511)
            assert(custom.displayName=="North Crane" and custom.lore[1]=="First bay" and custom.lore[2]=="Keep dry")
            assert(turtle.getItemDetail(2,true).displayName==custom.displayName)
            print("labels match")
            local a=turtle.getItemDetail(3,true)
            local b=turtle.getItemDetail(4)
            local c=turtle.getItemDetail(5)
            assert(#a.nbt==32 and a.nbt==b.nbt and a.nbt~=c.nbt and b.count==3)
            assert(not a.PrivateFixture and not a.a)
            print("tags match")
            local sensor=turtle.getItemDetail(8,true)
            assert(sensor.nbt and sensor.nbt==contents[449].nbt and contents[449].count==4)
            assert(chest.getItemDetail(449).nbt==sensor.nbt and sensor.loads==nil)
            local seen={}
            for i=9,13 do
                local tag=turtle.getItemDetail(i).nbt
                assert(tag and not seen[tag] and tag==turtle.getItemDetail(i,true).nbt)
                seen[tag]=true
            end
            print("typed tags")
            local effects=turtle.getItemDetail(6,true).potionEffects
            local duration={}
            for _,effect in ipairs(effects or {}) do
              print(effect.name,effect.duration)
              duration[effect.name]=effect.duration
            end
            assert(duration.Potion_Health_Instant==0.1 and duration.Potion_Health_Regen==5.05)
            local antidote=turtle.getItemDetail(7,true).potionEffects[1]
            assert(antidote.name=="Antidote" and antidote.duration==120 and antidote.displayName~="")
            print("effect seconds")
            """);
        robot.boot(world,null);
        test.when(()->robot.screen().contains("effect seconds") || robot.status().equals("Ready"),180,()->{
            String screen=robot.screen().replaceAll("\\s+"," ");
            test.expect(screen.contains("all 512"),"Glyph / sparse 512-slot chest with 451 occupied slots includes the last slot / "+screen);
            test.expect(screen.contains("labels match"),"Glyph / Rover and chest use displayed names, groups and multi-line descriptions / "+screen);
            test.expect(screen.contains("tags match"),"Glyph / nested key order and count preserve item variants, array order matters / "+screen);
            test.expect(screen.contains("typed tags"),"Glyph / matching chest and Rover variants across ordered records, distinct scalar and container types / "+screen);
            test.expect(screen.contains("effect seconds"),"Glyph / Health Potion and Antidote report actual effect durations / "+screen);
            robot.powerOff(world);
            base.setItemContainer(old);
            done.run();
        });
    }
}
