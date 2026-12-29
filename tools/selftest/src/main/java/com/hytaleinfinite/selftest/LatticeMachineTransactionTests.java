package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Engraving;
import com.hytaleinfinite.lattice.MachineTransaction;
import java.util.UUID;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeMachineTransactionTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack SMALL=item("Item_Cell_1K"), BIG=item("Item_Cell_4K");
    private static ItemStack item(String id) { return new ItemStack("Lattice_"+id); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice machine transaction • "+msg); }
    private Device core(int i) { return Device.at(world,x+i,y,z); }
    private Device unit(int i) { return Device.at(world,x+i,y,z+4); }
    private void put(int i,int j,int k,String id) { test.place(x+i,y+j,z+k,"Lattice_"+id,UP); }

    void run(boolean resume) {
        if (resume) {
            test.later(37,this::separate);
            test.later(30,()->check(core(0).network()!=null && core(0).network()==core(4).network()
                && unit(0).condenserCredit()==1000 && unit(3).processingSteps()==0
                && item("Calculation_Print").equals(unit(3).result().getItemStack((short)0))
                && count(unit(1),COPPER)==1 && count(unit(2),BAR)==0,
                "only committed ring, press, credit and cartridge state survives reload"));
            return;
        }
        for (int center:new int[]{0,4}) for (int i=-1;i<=1;i++) for (int k=-1;k<=1;k++)
            put(center+i,0,k,i==0 && k==0 ? "Quantum_Link" : "Quantum_Ring");
        put(0,1,1,"Creative_Energy_Cell");
        put(0,0,4,"Condenser");
        put(1,0,4,"Cell_Chest");
        put(2,0,4,"Drive");
        put(3,0,4,"Inscriber");
        put(4,0,4,"Creative_Energy_Cell");
        test.when(()->unit(3)!=null && unit(3).online() && unit(0).online() && core(0).status().startsWith("Insert")
            && core(4).status().startsWith("Insert"),100,()->{
            bridge();
            condense();
            swap(1);
            swap(2);
            deposit();
            print();
        });
    }

    private void separate() {
        var a=core(0);
        var b=core(4);
        for (int center:new int[]{0,4}) for (int i=-1;i<=1;i++) for (int k=-1;k<=1;k++) {
            var tile=Device.at(world,x+center+i,y,z+k);
            String expected=i==0 && k==0 ? "Linked" : i!=0 && k!=0 ? "Bridge corner" : "Bridge port";
            check(tile.status().startsWith(expected),"formed "+expected+" at "+(center+i)+", "+k);
        }
        var key=a.port(Direction.SOUTH).extract(1,s->true,false);
        check(!ItemStack.isEmpty(key) && a.bays().isEmpty() && key.equals(b.bays().getItemStack((short)0)),
            "withdraw one key from the south face after the link remains stable");
        test.when(()->a.network()!=null && b.network()!=null && a.network()!=b.network(),70,()->check(
            a.bays().isEmpty() && a.online() && !b.online(),"clearing a single core separates the two formed networks"));
    }

    private void bridge() {
        var key=item("Entangled_Singularity").withMetadata("LatticePair",Codec.STRING,UUID.randomUUID().toString());
        var a=core(0);
        var b=core(4);
        try (var tx=new MachineTransaction()) {
            var first=tx.open(a,Direction.NORTH);
            var second=tx.open(b,Direction.NORTH);
            check(first.insert(key)==1 && second.insert(key)==1 && key.equals(first.bay(0)) && key.equals(second.bay(0))
                && a.network()!=null && b.network()!=null && a.network()!=b.network() && a.bays().isEmpty() && b.bays().isEmpty(),
                "both staged keys visible with grids still separate");
            check(tx.commit(),"publish both keys");
        }
        test.when(()->a.network()!=null && a.network()==b.network(),60,()->check(a.online() && b.online()
            && key.equals(a.bays().getItemStack((short)0)) && key.equals(b.bays().getItemStack((short)0)),
            "two formed rings share power and data only after commit"));
    }

    private void condense() {
        var machine=unit(0);
        machine.bays().setItemStackForSlot((short)0,item("Memory_1K"),false);
        machine.changed();
        try (var tx=new MachineTransaction()) {
            check(tx.open(machine,null).insert(BAR)==1 && machine.condenserCredit()==0,"pending credit stays zero");
            check(tx.commit() && machine.condenserCredit()==1000,"commit earns one unit");
        }
        try (var tx=new MachineTransaction()) {
            check(tx.open(machine,null).insert(BAR.withQuantity(4))==4,"preview four more units");
        }
        check(machine.condenserCredit()==1000,"abort preserves the original credit");
    }

    private long count(Device storage,ItemStack sample) {
        try (var cells=storage.beginCellTransaction()) { return cells.count(sample); }
    }

    private Direction front() {
        return Direction.of(Blocks.rotate(Blocks.rotation(world,x+1,y,z+4),0,0,1));
    }

    private void swap(int index) {
        var rack=unit(index);
        var face=index==1 ? front() : UP;
        var physical=rack.port(face);
        String label=index==1 ? "chest" : "drive";
        check(physical.insert(SMALL,false)==1,"fit a 1K cartridge in the "+label);
        try (var tx=rack.beginCellTransaction()) {
            check(tx.insert(rack,0,BAR,1)==1 && tx.commit() && count(rack,BAR)==1,"load the original "+label);
        }
        var loaded=physical.extract(1,s->true,true);
        for (boolean abort:new boolean[]{true,false}) {
            try (var tx=new MachineTransaction()) {
                var port=tx.open(rack,face);
                check(loaded.equals(port.extract(loaded,1)) && port.insert(BIG)==1 && port.bay(0).equals(BIG)
                    && count(rack,BAR)==1 && loaded.equals(physical.extract(1,s->true,true)),
                    label+" old stock visible during replacement");
                if (!abort) check(tx.commit() && count(rack,BAR)==0 && BIG.equals(physical.extract(1,s->true,true)),
                    label+" replacement invalidates the old stock only after commit");
            }
            if (abort) check(count(rack,BAR)==1 && loaded.equals(physical.extract(1,s->true,true)),label+" abort retains original media and stock");
        }
    }

    private void deposit() {
        var chest=unit(1);
        try (var tx=new MachineTransaction()) {
            var rear=tx.open(chest,front().opposite());
            check(rear.insert(COPPER)==1 && rear.count(COPPER)==1 && count(chest,COPPER)==0,
                "the rear input sees one pending bar while stored count stays zero");
            check(tx.commit() && count(chest,COPPER)==1,"chest publishes exactly one bar on commit");
        }
        var drive=unit(2);
        try (var tx=new MachineTransaction()) {
            var media=tx.open(drive,UP);
            var feed=tx.open(unit(0),null);
            check(BIG.equals(media.extract(BIG,1)) && feed.insert(BAR)==1,"stage a withdrawal and a credit");
            try (var change=drive.beginCellTransaction()) {
                check(change.insert(drive,0,BAR,1)==1 && change.commit(),"racing edit updates a cartridge image");
            }
            check(!tx.commit() && count(drive,BAR)==1 && unit(0).condenserCredit()==1000,
                "stale cartridge cancels the entire group without credit");
        }
        try (var change=drive.beginCellTransaction()) {
            check(change.extract(drive,0,BAR,1)==1 && change.commit(),"racing bar can be recovered once");
        }
    }

    private void print() {
        var machine=unit(3);
        try (var tx=new MachineTransaction()) {
            var port=tx.open(machine,UP);
            check(port.insert(item("Calculation_Press"))==1 && port.insert(item("Prism"))==1
                && machine.bays().isEmpty() && tx.commit(),"publish the calculation die and one prism together");
        }
        test.when(()->machine.processingSteps()>0,60,()->{
            int paid=machine.processingSteps();
            var plate=Engraving.press("Spare");
            try (var tx=new MachineTransaction()) {
                check(tx.open(machine,UP).insert(plate)==0 && machine.processingSteps()==paid,
                    "trial name press leaves the active cycle untouched");
            }
            check(machine.processingSteps()==paid && ItemStack.isEmpty(machine.bays().getItemStack((short)2)),
                "aborted tooling change preserves paid work");
            try (var tx=new MachineTransaction()) {
                check(tx.open(machine,UP).insert(plate)==0 && machine.processingSteps()==paid && tx.commit()
                    && machine.processingSteps()==paid && machine.result().isEmpty(),"incompatible tooling cannot interrupt a paid cycle");
            }
        });
    }
}
