package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Both physical blocks and inventory items should work with the same family filter. */
record GlyphFamilyTests(SelfTest test,World world,int x,int y,int z) {
    void run() {
        test.place(x,y,z,"Glyph_Rover",Direction.UP);
        test.place(x,y,z+1,"Glyph_Gilded_Display",Direction.UP);
        test.place(x,y+1,z,"Glyph_Link_Port",Direction.UP);
        test.place(x,y-1,z,"Kinetic_Cauldron",Direction.UP);
        var unit=GlyphNode.at(world,x,y,z);
        String[] samples={"Glyph_Gilded_Pocket_Terminal","Glyph_Gilded_Terminal","Glyph_Runic_Terminal",
            "Glyph_Orchard_Rover","Glyph_Rift_Radio","Glyph_Archive_Disk","Glyph_Disk","Glyph_Red_Disk",
            "Glyph_Folio","Glyph_Journal","Glyph_Link_Plate","Glyph_Data_Cable","Glyph_Display",
            "Vehicle_Wood_Boat","Potion_Empty","Glyph_Logic_Core"};
        for (short i=0;i<samples.length;i++) unit.inventory().setItemStackForSlot(i,new ItemStack(samples[i]));
        unit.save(world,"startup.lua","""
            local groups={"Pocket","Terminal","Terminal","Rover","Radio","Disk","Disk","Disk",
                          "Print","Print","Link","Link","Display"}
            for i,group in ipairs(groups) do
                local item=turtle.getItemDetail(i,true)
                assert(item.tags.Glyph and item.tags["Glyph="..group],item.name.."/"..textutils.serialize(item.tags))
            end
            assert(not turtle.getItemDetail(1,true).tags["Glyph=Terminal"])
            assert(not turtle.getItemDetail(16,true).tags.Glyph)
            assert(turtle.getItemDetail(4,true).tags["Infinite=ItemPort"])
            for i=14,15 do assert(turtle.getItemDetail(i,true).tags["RoverAction=Place"]) end
            print("item groups")
            local ok,screen=turtle.inspect()
            assert(ok and screen.tags["Glyph=Display"],textutils.serialize(screen))
            local up,port=turtle.inspectUp()
            assert(up and port.tags["Glyph=Link"],textutils.serialize(port))
            local down,pot=turtle.inspectDown()
            assert(down and pot.tags["RoverAction=Use"],textutils.serialize(pot))
            print("block groups")
            """);
        unit.boot(world,null);
        test.when(()->unit.screen().contains("block groups") || unit.status().equals("Ready"),160,()->{
            var screen=unit.screen().replaceAll("\\s+"," ").strip();
            test.expect(screen.contains("item groups"),"Glyph / eight item families, retained ItemPort, bottle and boat tags / "+screen);
            test.expect(screen.contains("block groups"),"Glyph / Display, Link and cauldron tags on three faces / "+screen);
            unit.powerOff(world);
        });
    }
}
