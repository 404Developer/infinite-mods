package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.CompostBin;
import com.hytaleinfinite.glyph.GlyphNode;

/** An empty square must not let a tool, feed or bucket operate on a farther block. */
record GlyphReachTests(SelfTest test,World world,int x,int y,int z) {
    void run() {
        for (int n=0;n<4;n++) {
            int cx=x+6*n;
            test.place(cx,y,z,n==1?"Glyph_Orchard_Rover":"Glyph_Rover",Direction.UP);
            test.place(cx,y,z+1,n==2?"Rock_Stone":"air",Direction.UP);
            if (n<2) test.place(cx,y,z+2,n==0?"Circuitry_Compost_Bin":"Soil_Dirt",Direction.UP);
        }
        test.place(x+18,y-1,z,"air",Direction.UP);
        test.place(x+18,y-2,z,"air",Direction.UP);
        test.place(x+18,y-3,z,"Rock_Stone",Direction.UP);
        test.later(12,this::exercise);
    }

    private GlyphNode program(int dx,String held,String source) {
        var rover=GlyphNode.at(world,x+dx,y,z);
        if (held!=null) rover.inventory().setItemStackForSlot((short)0,new ItemStack(held));
        rover.save(world,"startup.lua",source);
        rover.boot(world,null);
        return rover;
    }

    private static String report(GlyphNode node) {
        return node.status()+" "+node.screen().replaceAll("\\s+"," ").strip();
    }

    private void exercise() {
        var bin=program(0,"Circuitry_Biomass","""
            local ok,reason=turtle.place()
            assert(ok==false and reason=="Cannot place item here",tostring(reason))
            assert(turtle.getItemCount()==1)
            print("kept")
            """);
        var hoe=program(6,null,"""
            local ok,reason=turtle.dig()
            assert(ok==false and reason=="Nothing to dig here",tostring(reason))
            print("untouched")
            """);
        var blocked=program(12,"Glyph_Disk_Dock","""
            local ok,reason=turtle.place()
            assert(ok==false and reason=="Cannot place block here",tostring(reason))
            assert(turtle.getItemCount()==1)
            print("blocked")
            """);
        var pail=program(18,LiquidMeasure.WATER,"""
            assert(turtle.placeDown() and turtle.getItemDetail().name=="Container_Bucket")
            print("poured")
            os.pullEvent("take")
            assert(turtle.placeDown())
            print("returned")
            """);
        test.when(()->pail.screen().contains("poured") || pail.status().equals("Ready"),140,()->{
            boolean source=Fluids.isSource(Fluids.fluid(world,x+18,y-1,z));
            boolean lower=Fluids.isSource(Fluids.fluid(world,x+18,y-2,z));
            pail.event("take");
            test.when(()->pail.screen().contains("returned") || pail.status().equals("Ready"),85,()->{
                test.expect(source && !lower && pail.screen().contains("returned") &&
                    !Fluids.isSource(Fluids.fluid(world,x+18,y-1,z)),
                    "Glyph / bucket creates and recovers a source only in the adjacent square / "+source+" "+lower+" "+report(pail));
                pail.powerOff(world);
            });
        });
        test.when(()->bin.screen().contains("kept") && hoe.screen().contains("untouched") && blocked.screen().contains("blocked"),
            145,()->{
                var remote=CompostBin.at(world,x,y,z+2);
                test.expect(bin.screen().contains("kept") && remote!=null && remote.stage()==0,
                    "Glyph / cannot feed a Compost Bin across a gap / "+report(bin));
                test.expect(hoe.screen().contains("untouched") && Blocks.type(world,x+6,y,z+2).getId().equals("Soil_Dirt"),
                    "Glyph / Orchard Rover cannot till across a gap / "+report(hoe));
                test.expect(blocked.screen().contains("blocked") && Blocks.type(world,x+12,y,z+1).getId().equals("Rock_Stone"),
                    "Glyph / blocked placement has no fallback action / "+report(blocked));
                bin.powerOff(world);
                hoe.powerOff(world);
                blocked.powerOff(world);
            });
    }
}
