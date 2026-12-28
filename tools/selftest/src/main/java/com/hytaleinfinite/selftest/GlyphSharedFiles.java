package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Keep a reader and a writer open while a second Terminal organises the same Disk. */
record GlyphSharedFiles(SelfTest test,World world,int x,int y,int z) {
    private static final String OWNER="""
        local function contents(path)
            local f=assert(fs.open(path,"rb"))
            local data=f.readAll()
            f.close()
            return data
        end
        local path="disk/log/latest"
        fs.writeFile(path,"start")
        local reader=assert(fs.open(path,"r"))
        local writer=assert(fs.open(path,"a"))
        assert(reader.read(2)=="st")
        fs.writeFile("disk/ready","")
        while not fs.exists("disk/renamed") do sleep(.05) end
        writer.write("+north")
        writer.close()
        assert(reader.readAll()=="art+north")
        reader.close()
        assert(contents(path)=="fresh" and contents("disk/archive/current")=="start+north")
        assert(contents("disk/copy")=="start")
        print("live rename")
        local old=assert(fs.open(path,"r+"))
        fs.writeFile("disk/replace","")
        while not fs.exists("disk/replaced") do sleep(.05) end
        assert(not pcall(old.write,"late"))
        assert(contents(path)=="new disk entry")
        print("new entry intact")
        fs.writeFile("notes/one","123")
        local first=assert(fs.open("notes/one","r+"))
        fs.copy("notes","backup")
        assert(not pcall(fs.move,"notes","backup"))
        assert(first.read()=="1")
        fs.move("notes","saved/notes")
        fs.move("saved/notes/one","two")
        fs.writeFile("notes/one","later")
        first.write("x")
        assert(first.readAll()=="3")
        first.close()
        assert(contents("two")=="1x3" and contents("notes/one")=="later" and contents("backup/one")=="123")
        local second=assert(fs.open("two","a"))
        fs.move("two","disk/two")
        fs.writeFile("two","local")
        assert(not pcall(second.write,"bad"))
        assert(contents("disk/two")=="1x3" and contents("two")=="local")
        local ok,why=pcall(fs.delete,"")
        assert(not ok and why:find("/: Access denied",1,true))
        ok,why=pcall(fs.copy,"","disk/root")
        assert(not ok and why:find("Can't copy a directory inside itself",1,true))
        assert(not fs.exists("disk/root"))
        print("local rename")
        """;
    private static final String SORTER="""
        while not fs.exists("disk/ready") do sleep(.05) end
        fs.copy("disk/log/latest","disk/copy")
        fs.move("disk/log","disk/archive")
        fs.move("disk/archive/latest","disk/archive/current")
        fs.writeFile("disk/log/latest","fresh")
        fs.writeFile("disk/renamed","")
        while not fs.exists("disk/replace") do sleep(.05) end
        fs.delete("disk/log")
        fs.writeFile("disk/log/latest","new disk entry")
        fs.writeFile("disk/replaced","")
        print("sorted")
        """;

    void run() {
        test.place(x-1,y,z,"Glyph_Terminal",Direction.UP);
        test.place(x,y,z,"Glyph_Disk_Dock",Direction.UP);
        test.place(x+1,y,z,"Glyph_Gilded_Terminal",Direction.UP);
        test.later(8,()->{
            var dock=GlyphNode.at(world,x,y,z);
            var a=GlyphNode.at(world,x-1,y,z);
            var b=GlyphNode.at(world,x+1,y,z);
            if (!test.expect(dock!=null && a!=null && b!=null,"Glyph / shared Disk station")) return;
            dock.inventory().setItemStackForSlot((short)0,new ItemStack("Glyph_Disk"));
            a.save(world,"startup.lua",OWNER);
            b.save(world,"startup.lua",SORTER);
            a.boot(world,null);
            b.boot(world,null);
            test.when(()->a.status().equals("Ready") && b.status().equals("Ready"),320,()->{
                String state=" / "+(a.screen()+" / "+b.screen()).replaceAll("\\s+"," ").trim();
                test.expect(a.screen().contains("live rename"),"Glyph / open reader and writer follow another Terminal's Disk renames"+state);
                test.expect(a.screen().contains("new entry intact") && b.screen().contains("sorted"),
                    "Glyph / a deleted directory's old writer cannot change a replacement"+state);
                test.expect(a.screen().contains("local rename"),"Glyph / local rename preserves position and cross-drive move protects both copies"+state);
                a.powerOff(world);
                b.powerOff(world);
            });
        });
    }
}
