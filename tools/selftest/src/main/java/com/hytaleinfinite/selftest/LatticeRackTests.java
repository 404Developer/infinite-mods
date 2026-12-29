package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import java.util.Collections;
import java.util.List;

record LatticeRackTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron",COPPER="Ingredient_Bar_Copper";
    private static final ItemStack CELL=new ItemStack("Lattice_Item_Cell_1K"),TANK=new ItemStack("Lattice_Fluid_Cell_1K");
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private void check(boolean ok,String text) { test.expect(ok,"Lattice rack • "+text); }
    private ItemPort port(int i,Direction face) { return ItemLookup.find(world,x+i,y,z,face); }
    private Direction front(int i) { return Direction.of(Blocks.rotate(Blocks.rotation(world,x+i,y,z),0,0,1)); }
    private int count(ItemPort port,String key) {
        var stack=port.extract(100,s->s.getItemId().equals(key),true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }
    void build() {
        String[] rig={"Drive","Cell_Chest","Creative_Energy_Cell","Interface","Cell_Chest"};
        for (int i=0;i<rig.length;i++) test.place(x+i,y,z,"Lattice_"+rig[i],Direction.UP);
        test.place(x+6,y,z,"Lattice_Drive",Direction.UP);
        test.later(46,this::exercise);
    }

    private void exercise() {
        check(port(6,Direction.UP).insert(CELL,false)==1 && !node(6).online(),"load an offline drive");
        var drive=port(0,Direction.UP);
        var chest=port(1,front(1));
        var tank=port(4,front(4));
        check(drive!=null && chest!=null && tank!=null && drive.canInsertAll(Collections.nCopies(10,CELL))
            && !drive.canInsertAll(Collections.nCopies(11,CELL)) && !chest.canInsertAll(List.of(CELL,TANK)),
            "one bay versus ten, batch previews account for occupied media");
        check(drive.insert(new ItemStack("Lattice_View_Cell"),true)==0 && drive.insert(new ItemStack(COPPER),false)==0
            && chest.insert(new ItemStack(IRON),false)==0 && FluidLookup.find(world,x+4,y,z,front(4))==null,
            "the front slot refuses stock, view cells and liquid pipes");
        for (var side:Direction.ALL) {
            var media=port(0,side);
            check(media.insert(CELL,true)==1 && node(0).bays().isEmpty() && media.insert(CELL,false)==1
                && CELL.equals(media.extract(1,s->true,true)) && !node(0).bays().isEmpty()
                && CELL.equals(media.extract(1,s->true,false)) && node(0).bays().isEmpty(),"drive media through "+side);
        }
        node(0).priority(90);
        node(1).configure(Direction.DOWN,null,0,1);
        node(4).configure(Direction.DOWN,null,0,1);
        check(drive.insert(CELL,false)==1 && drive.insert(TANK,false)==1 && chest.insert(CELL,false)==1
            && chest.insert(TANK,false)==0 && tank.insert(TANK,false)==1,"fronts accept only one physical cell each");
        var whole=port(3,Direction.UP);
        var local=port(1,Direction.UP);
        var pipe=FluidLookup.find(world,x+4,y,z,Direction.DOWN);
        var source=FluidLookup.find(world,x+3,y,z,Direction.UP);
        check(whole.insert(new ItemStack(IRON,9),false)==9 && local.insert(new ItemStack(COPPER,7),true)==7
            && count(whole,COPPER)==0 && count(local,IRON)==0 && local.insert(new ItemStack(COPPER,7),false)==7
            && count(whole,COPPER)==7 && count(local,COPPER)==7,"stock ports isolate the fitted cell while sharing it with the grid");
        check(source.insert("Water",3123,false)==3123 && pipe.amount()==0 && pipe.insert("Lava",1234,true)==1234
            && pipe.amount()==0 && pipe.insert("Lava",1234,false)==1234 && pipe.amount()==1234
            && source.extract("Lava",1500,true)==1234 && pipe.extract("Water",100,true)==0,"individual liquid cells share only their own fluid");
        var old=chest.extract(1,s->true,true);
        var moved=chest.extract(1,s->{ local.insert(new ItemStack(COPPER),false); return true; },false);
        check(ItemStack.isEmpty(moved) && count(local,COPPER)==8 && !old.equals(chest.extract(1,s->true,true)),
            "a stale image cannot leave the slot if its contents changed inside a filter");
        var paid=chest.extract(1,s->true,false);
        check(count(whole,COPPER)==0 && count(whole,IRON)==9 && local.insert(new ItemStack(COPPER),false)==0
            && chest.insert(paid,false)==1 && count(whole,COPPER)==8,"cell removal stops local insertion and restores stock exactly once");
        var cartridge=drive.extract(1,s->s.getItemId().equals(CELL.getItemId()),false);
        check(count(whole,IRON)==0 && drive.insert(cartridge,false)==1 && count(whole,IRON)==9,
            "a drive swap immediately invalidates decoded images");
    }

    void visit(PretendPlayer p,Runnable done) {
        var local=port(1,Direction.UP);
        var pipe=FluidLookup.find(world,x+4,y,z,Direction.DOWN);
        check(count(local,IRON)==0 && count(local,COPPER)==8 && pipe.amount()==1234 && pipe.fluid().equals("Lava"),
            "both local ports keep their mode after a restart");
        p.stand(x+1.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
        test.later(6,()->{
            check(p.text("ModeText").equals("This cell only") && p.slots("Index").contains("8 "+COPPER)
                && !p.slots("Index").contains("9 "+IRON),"chest opens directly to the fitted cell ("+p.slots("Index")+")");
            p.click("Mode");
        });
        test.later(12,()->{
            check(p.text("ModeText").equals("Cell inlet only") && !local.canExtract()
                && p.slots("Index").contains("8 "+COPPER) && !p.slots("Index").contains("9 "+IRON),
                "the inlet-only setting keeps local stock visible without allowing pipe withdrawals");
            p.click("Mode");
        });
        test.later(20,()->{
            check(p.text("ModeText").equals("Network storage") && count(local,IRON)==9 && p.slots("Index").contains("9 "+IRON),
                "the same pipe and menu can reach the high-priority drive again");
            p.dismiss();
            lamps(p,done);
        });
    }

    private void lamps(PretendPlayer player,Runnable done) {
        check(node(0).displayedCell(0).equals("Used") && node(0).displayedCell(1).equals("Used")
            && node(0).displayedCell(2).isEmpty() && node(1).displayedCell(0).equals("Used")
            && node(4).displayedCell(0).equals("Used") && node(6).displayedCell(0).equals("Off"),
            "item and liquid bays light individually, an offline rack has a dark cartridge");
        var stock=port(3,Direction.UP);
        var drive=port(0,Direction.UP);
        int fitted=0;
        for (int i=2;i<10;i++) fitted+=drive.insert(CELL,false);
        check(fitted==8 && stock.insert(new ItemStack(IRON,8055),false)==8055,"ten fitted cells and 8064 bars");
        test.later(12,()->{
            check(node(0).displayedCell(0).equals("Types") && node(0).displayedCell(9).equals("Empty"),
                "insufficient header space and an empty tenth cartridge have different lights");
            int last=stock.insert(new ItemStack(IRON,64),false);
            int keys=0;
            for (int n=0;n<63;n++) keys+=stock.insert(new ItemStack(IRON).withMetadata("Lot",Codec.INTEGER,n),false);
            check(last==64 && keys==63,"fill the first by bytes and the third by variant count");
        });
        test.later(24,()->{
            check(node(0).displayedCell(0).equals("Full") && node(0).displayedCell(2).equals("Types")
                && node(0).displayedCell(9).equals("Empty"),"byte, type and empty lights on a single live model");
            check(!ItemStack.isEmpty(drive.extract(1,s->s.getItemId().equals(TANK.getItemId()),false)),
                "remove only the second cartridge");
        });
        test.later(36,()->{
            check(node(0).displayedCell(1).isEmpty() && node(0).displayedCell(2).equals("Types"),
                "a pulled cartridge leaves a gap without shifting the others");
            player.stand(x+.5,y+44,z+.5);
        });
        test.later(48,()->{
            check(node(0).displayedCell(0).isEmpty() && node(1).displayedCell(0).isEmpty()
                && node(6).displayedCell(0).isEmpty(),"rack displays leave with the last viewer");
            done.run();
        });
    }
}
