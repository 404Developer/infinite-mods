package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import org.bson.BsonDocument;

record GlyphNumberTests(SelfTest test,World world,int x,int y,int z) {
    private GlyphNode at(int dx) { return GlyphNode.at(world,x+dx,y,z); }
    private void check(boolean pass,String text) { test.expect(pass,"Glyph / "+text); }

    void run() {
        test.place(x,y,z,"Glyph_Terminal",Direction.UP);
        test.place(x+1,y,z,"Glyph_Gilded_Terminal",Direction.UP);
        test.place(x+2,y,z,"Glyph_Disk_Dock",Direction.UP);
        test.place(x+3,y,z,"Glyph_Terminal",Direction.UP);
        test.later(4,this::first);
    }

    private void first() {
        var original=at(0);
        original.save(world,"seed","zero");
        var reader=at(1);
        reader.save(world,"startup.lua","""
            assert(os.getComputerID()==1)
            assert(disk.getID("right")==0)
            local f=assert(fs.open("disk/value","w"))
            f.write("stale")
            local r=assert(fs.open("disk/value","r"))
            assert(r.read()=="s")
            print("switch media")
            assert(select(2,os.pullEvent("disk_eject"))=="right")
            assert(select(2,os.pullEvent("disk"))=="right")
            assert(not pcall(r.readAll) and not pcall(f.write,"wrong disk") and not pcall(f.close))
            local seed=assert(fs.open("disk/seed","r"))
            assert(seed.readAll()=="zero") seed.close()
            assert(not fs.exists("disk/value"))
            print("equal IDs isolated")
            """);
        check(original.id()==0 && reader.id()==1,"first two saved IDs are zero and one / "+original.id()+" "+reader.id());
        var bay=at(2).inventory();
        bay.setItemStackForSlot((short)0,new ItemStack("Glyph_Disk"));
        reader.boot(world,null);
        test.when(()->reader.screen().contains("switch media") || reader.status().equals("Ready"),160,()->{
            var data=GlyphNode.CODEC.encode(original,new ExtraInfo()).asDocument();
            var item=new ItemStack("Glyph_Terminal",1,new BsonDocument("GlyphDrive",data.getDocument("GlyphDrive")));
            bay.setItemStackForSlot((short)0,item);
            test.when(()->reader.screen().contains("equal IDs isolated") || reader.status().equals("Ready"),130,()->{
                check(reader.screen().contains("equal IDs isolated"),"Disk 0 to Terminal 0 sends both events and rejects stale write / "+
                    reader.screen().replaceAll("\\s+"," "));
                reader.powerOff(world);
            });
        });
    }

    void resume() {
        var fresh=at(3);
        fresh.save(world,"seed","new");
        check(at(0).id()==0 && "zero".equals(at(0).file("seed")),"Terminal 0 kept its ID and file / "+at(0).id());
        check(at(1).id()==1 && at(1).file("startup.lua")!=null,"Terminal 1 kept its ID and program / "+at(1).id());
        check(fresh.id()>20,"numbers after restart continue the server sequence / "+fresh.id());
    }
}
