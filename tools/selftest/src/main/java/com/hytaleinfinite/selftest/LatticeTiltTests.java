package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.BlockFrame;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeTiltTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack TOP=new ItemStack("Lattice_Logic_Press"), BOTTOM=new ItemStack("Lattice_Silicon_Press");
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold"), PRINT=new ItemStack("Lattice_Logic_Print");
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice tilt • "+msg); }
    private Device press() { return Device.at(world,x,y,z); }
    private Direction top() { return UP.toWorld(Blocks.rotation(world,x,y,z)); }
    private int contents(Direction side) {
        var port=ItemLookup.find(world,x+side.dx,y+side.dy,z+side.dz,side.opposite());
        var held=port.extract(2,PRINT::isStackableWith,true);
        return ItemStack.isEmpty(held) ? 0 : held.getQuantity();
    }

    void run(boolean resume) {
        if (!resume) {
            test.place(x,y,z,"Lattice_Inscriber",UP);
            test.place(x-1,y,z,"Lattice_Sky_Stone_Chest",UP);
            test.place(x,y+1,z,"Lattice_Sky_Stone_Chest",UP);
            test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",UP);
        }
        test.later(30,()->{
            if (resume) {
                check(top()==WEST && TOP.equals(press().port(WEST).extract(1,s->true,true))
                    && contents(WEST)==0 && contents(UP)==1,"saved rotation keeps the same tool and product faces");
                return;
            }
            var d=press();
            d.configure(DOWN,null,1,1);
            var upper=d.port(top());
            var lower=d.port(top().opposite());
            d.bays().setItemStackForSlot((short)0,TOP,false);
            check(lower.insert(TOP,true)==0 && lower.previewInsertFrom(upper,TOP)==1
                && upper.previewInsertFrom(upper,TOP)==0 && lower.previewInsertFrom(upper,BOTTOM)==0
                && lower.insert(TOP,false)==0 && TOP.equals(upper.extract(1,s->true,true))
                && ItemStack.isEmpty(lower.extract(1,s->true,true)),
                "preview a die changing ends without accepting a duplicate or moving it");
            var input=ItemLookup.find(world,x,y,z,top().opposite());
            var output=ItemLookup.find(world,x,y,z,top()).outputsOnly();
            check(input.previewInsertFrom(output,TOP)==1 && input.insert(TOP,true)==0
                && TOP.equals(output.extract(1,s->true,true)) && ItemStack.isEmpty(input.extract(1,s->true,true)),
                "external ports preview a transfer between trays and preserve the original die");
            d.bays().setItemStackForSlot((short)0,PRINT.withQuantity(2),false);
            check(lower.previewInsertFrom(upper,PRINT)==0 && lower.previewInsertFrom(upper,PRINT.withQuantity(2))==0
                && PRINT.withQuantity(2).equals(upper.extract(2,s->true,true)),
                "a one-item limit cannot split the same print across both ends");
            d.bays().setItemStackForSlot((short)0,TOP,false);
            d.bays().setItemStackForSlot((short)2,BOTTOM,false);
            check(lower.previewInsertFrom(upper,TOP)==0 && upper.previewInsertFrom(lower,BOTTOM)==0,
                "occupied ends cannot displace each other's dies");
            d.result().setItemStackForSlot((short)0,PRINT,false);
            var west=d.port(WEST);
            int seen=0;
            for (var frame:BlockFrame.all()) {
                Blocks.reorient(world,x,y,z,frame.rotation());
                boolean match=press()==d && top()==frame.top();
                for (var side:Direction.ALL) {
                    var expected=side==frame.top() ? TOP : side==frame.top().opposite() ? BOTTOM : PRINT;
                    var port=side==WEST ? west : d.port(side);
                    match &= expected.equals(port.extract(1,s->true,true));
                }
                if (match) seen++;
            }
            check(seen==24,"all six ports and a cached west port follow 24 rotations ("+seen+")");
            d.bays().clear();
            d.result().clear();
            var frame=BlockFrame.of(Blocks.rotation(world,x,y,z));
            if (frame.top()!=UP) Blocks.reorient(world,x,y,z,BlockFrame.facing(SOUTH,0).rotation());
            var target=BlockFrame.of(Blocks.rotation(world,x,y,z)).clockwise(NORTH);
            check(Blocks.reorient(world,x,y,z,target.rotation()) && top()==WEST && press()==d,"turn the head toward the west chest");
            d.eject(true);
            check(west.insert(TOP,false)==1 && d.port(EAST).previewInsertFrom(west,TOP)==1 && d.port(UP).insert(GOLD,false)==1
                && TOP.equals(d.bays().getItemStack((short)0)) && GOLD.equals(d.bays().getItemStack((short)1)),
                "feed the die from west and the workpiece from above");
            test.when(()->d.pressStroke()>0,world.getTps()*8,()->{
                check(d.pressStroke()>0 && top()==WEST && !west.canExtract() && d.port(UP).canExtract()
                    && d.port(EAST).previewInsertFrom(west,TOP)==0,
                    "the moving press protects the rotated die");
                test.when(()->d.pressStroke()==0,2*world.getTps(),()->check(top()==WEST && d.pressStroke()==0
                    && contents(WEST)==0 && contents(UP)==1 && d.result().isEmpty() && TOP.equals(west.extract(1,s->true,true)),
                    "sided press pushes through its local flank"));
            });
        });
    }
}
