package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.HashMap;
import java.util.Map;
import org.joml.Vector3d;

/** Face-mounted links, partial dismantling, and the site where parts land. */
record GlyphPlateTests(SelfTest test,World world,int x,int y,int z) {
    private static final String PLATE="Glyph_Link_Plate",CABLE="Glyph_Data_Cable";
    void run() {
        assembly();
        for (int mode=0;mode<3;mode++) release(x+6+mode*7,mode);
    }

    private void assembly() {
        test.place(x,y,z,"Glyph_Quarry_Rover",Direction.UP);
        test.place(x,y-1,z+1,"Rock_Stone",Direction.UP);
        var rover=GlyphNode.at(world,x,y,z);
        rover.inventory().setItemStackForSlot((short)0,new ItemStack(PLATE));
        rover.inventory().setItemStackForSlot((short)1,new ItemStack(CABLE));
        rover.save(world,"startup.lua","""
            assert(turtle.place())
            assert(not peripheral.isPresent("front"))
            turtle.select(2)
            assert(turtle.place())
            turtle.select(1)
            assert(turtle.dig())
            assert(turtle.detect() and turtle.getItemDetail().name=="Glyph_Data_Cable")
            print("wire only")
            assert(turtle.dig() and not turtle.detect())
            assert(turtle.getItemDetail(2).name=="Glyph_Link_Plate" and turtle.getItemCount(3)==0)
            assert(turtle.getItemCount(1)==1 and turtle.getItemCount(2)==1)
            print("both parts")
            assert(turtle.place())
            turtle.select(2)
            assert(turtle.place())
            assert(turtle.getItemCount(1)==0 and turtle.getItemCount(2)==0)
            print("reversed")
            """);
        rover.boot(world,null);
        test.when(()->rover.screen().contains("reversed") || rover.status().equals("Ready"),210,()->{
            String info=rover.status()+" "+rover.screen().replaceAll("\\s+"," ").strip();
            test.expect(rover.screen().contains("both parts"),"Glyph / two digs return one cable then one Link Plate / "+info);
            test.expect(rover.screen().contains("reversed") && Blocks.state(world,x,y,z+1).equals("Join0"),
                "Glyph / plate can also fit on an existing Data Cable / "+info);
            rover.powerOff(world);
        });
    }

    private void release(int cx,int mode) {
        for (int i=-2;i<=2;i++) for (int j=-2;j<=2;j++)
            test.place(cx+i,y-1,z+j,"Rock_Stone",Direction.UP);
        test.place(cx,y+1,z,"Glyph_Terminal",Direction.UP);
        test.place(cx,y,z,PLATE,Direction.DOWN);
        test.place(cx+1,y,z,CABLE,Direction.UP);
        if (mode==0) test.later(18,()->detach(cx,mode));
        else {
            test.place(cx,y,z-1,"Glyph_Rover",Direction.UP);
            var rover=GlyphNode.at(world,cx,y,z-1);
            rover.inventory().setItemStackForSlot((short)0,new ItemStack(CABLE));
            rover.save(world,"startup.lua","assert(turtle.place()) assert(not peripheral.isPresent('front')) print('fitted')");
            rover.boot(world,null);
            test.when(()->rover.screen().contains("fitted") || rover.status().equals("Ready"),85,()->{
                rover.powerOff(world);
                test.later(12,()->detach(cx,mode));
            });
        }
    }

    private void detach(int cx,int mode) {
        String before=Blocks.state(world,cx,y,z);
        boolean connected=!Blocks.DEFAULT_STATE.equals(Blocks.state(world,cx+1,y,z));
        if (mode==2) BlockBreaking.shatter(world,cx,y,z);
        else test.place(cx,y+1,z,"air",Direction.UP);
        test.later(18,()->{
            var items=new SimpleItemContainer((short)8);
            DroppedItems.collect(world,new Vector3d(cx-2,y-1,z-2),new Vector3d(cx+3,y+2,z+3),ContainerPort.of(items));
            var counts=new HashMap<String,Integer>();
            for (var item:Containers.stacks(items)) counts.merge(item.getItemId(),item.getQuantity(),Integer::sum);
            var block=Blocks.type(world,cx,y,z);
            boolean kept=mode==1;
            String info=before+" -> "+Blocks.withoutState(block).getId()+" "+counts;
            boolean state=kept?Blocks.withoutState(block).getId().equals(CABLE):Blocks.isClear(block);
            String label=mode==0?"unsupported Link Plate drops once":kept?"detach from ceiling preserves connected Data Cable":
                "breaking the whole fitting drops one plate and one cable";
            test.expect(connected==(mode!=0) && state && counts.equals(mode==2?Map.of(PLATE,1,CABLE,1):Map.of(PLATE,1)),
                "Glyph / "+label+" / "+info);
        });
    }
}
