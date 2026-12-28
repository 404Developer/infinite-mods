package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Test the native carried item as well as the Lua view on both independent mounts. */
record GlyphFieldCaseTests(SelfTest test,World world,int x,int y,int z) {
    void run() {
        test.place(x,y,z,"Glyph_Rover",Direction.UP);
        test.place(x,y,z+1,"Furniture_Crude_Chest_Small",Direction.UP);
        var d=GlyphNode.at(world,x,y,z);
        var tray=d.inventory();
        for (short i:new short[]{0,2,3}) tray.setItemStackForSlot(i,new ItemStack("Glyph_Field_Case"));
        tray.setItemStackForSlot((short)1,new ItemStack("Soil_Dirt",32));
        tray.setItemStackForSlot((short)4,new ItemStack("Ingredient_Charcoal"));
        d.save(world,"startup.lua","""
            if fs.exists("resume") then
                local a,b=assert(peripheral.wrap("left")),assert(peripheral.wrap("right"))
                assert(a.list()[27].count==16 and b.list()[1].count==16)
                print("both recovered")
                return
            end
            assert(turtle.equipLeft())
            local a=assert(peripheral.wrap("left"))
            assert(peripheral.hasType(a,"inventory") and a.size()==27 and not next(a.list()))
            assert(turtle.select(2) and a.pullItems()==32 and turtle.getItemCount()==0)
            assert(a.list()[1].name=="Soil_Dirt" and a.list()[1].count==32)
            assert(a.pushItems(1)==32 and turtle.getItemCount()==32 and not next(a.list()))
            print("case round trip")
            assert(a.pullItems()==32)
            assert(turtle.select(3) and turtle.equipRight())
            local b=assert(peripheral.wrap("right"))
            assert(turtle.select(4))
            assert(b.pullItems()==0 and turtle.getItemCount()==1)
            assert(a.pushItems("left",1,4,1)==0 and a.list()[1].count==32)
            assert(a.pushItems("left",1,4)==4 and a.list()[1].count==28 and a.list()[2].count==4)
            assert(a.pullItems("left",2)==4 and a.list()[1].count==32 and not a.list()[2])
            assert(b.pullItems("left",1,8,27)==8 and a.pushItems("right",1,8,27)==8)
            assert(b.list()[27].count==16 and a.list()[1].count==16)
            assert(a.pushItems("front",1,5)==5 and a.pullItems("front",1,5,1)==5)
            print("independent")
            assert(turtle.select(1) and turtle.equipLeft())
            assert(not peripheral.isPresent("left") and turtle.getItemDetail().name=="Glyph_Field_Case")
            print("packed")
            os.pullEvent("verified")
            assert(turtle.equipRight())
            assert(turtle.equipLeft() and turtle.getItemCount()==0)
            assert(turtle.select(5) and turtle.refuel() and turtle.up() and turtle.down())
            a,b=peripheral.wrap("left"),peripheral.wrap("right")
            assert(a.list()[27].count==16 and b.list()[1].count==16)
            fs.writeFile("resume","1")
            print("carried")
            """);
        d.boot(world,null);
        test.when(()->d.screen().contains("packed") || d.status().equals("Ready"),245,()->{
            String info=d.status()+" "+d.screen().replaceAll("\\s+"," ").strip();
            test.expect(d.screen().contains("case round trip"),"Glyph / pull and push 32 between Field Case and cargo / "+info);
            test.expect(d.screen().contains("independent"),"Glyph / two independent cases reject nesting and exchange with a chest / "+info);
            var item=tray.getItemStack((short)0);
            var nativeBag=ItemStack.isEmpty(item)?null:ItemStackItemContainer.getContainer(tray,(short)0);
            var first=nativeBag==null?null:nativeBag.getItemStack((short)0);
            test.expect(!ItemStack.isEmpty(first) && first.getItemId().equals("Soil_Dirt") && first.getQuantity()==16,
                "Glyph / unequipped Field Case contains 16 dirt in its native inventory");
            if (!d.screen().contains("packed")) { d.powerOff(world); return; }
            d.event("verified");
            test.when(()->{
                var home=GlyphNode.at(world,x,y,z);
                return home!=null && (home.screen().contains("carried") || home.status().equals("Ready"));
            },165,()->{
                var at=GlyphNode.at(world,x,y,z);
                test.expect(at!=null && at.screen().contains("carried") && "Rig10".equals(Blocks.state(world,x,y,z)),
                    "Glyph / Field Cases survive swapping mounts and travelling / "+
                    (at==null?"missing":at.screen().replaceAll("\\s+"," ")));
            });
        });
    }
}
