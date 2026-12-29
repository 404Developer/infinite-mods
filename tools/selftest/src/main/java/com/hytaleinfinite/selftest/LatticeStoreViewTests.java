package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.api.item.ItemLookup;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.NORTH;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeStoreViewTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron",COPPER="Ingredient_Bar_Copper";
    private static final short ZERO=0;
    private void check(boolean ok,String label) { test.expect(ok,"Lattice read-only • "+label); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private void open(PretendPlayer p,int i) {
        p.stand(x+i+.5,y+1,z+2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+i,y,z)));
    }
    private boolean has(PretendPlayer p,String id) {
        return p.slots("Index").stream().anyMatch(s->s.endsWith(" "+id));
    }
    void run(boolean restart,Runnable done) {
        var p=new PretendPlayer(54);
        p.join();
        test.when(p::hasJoined,60*world.getTps(),()->{
            if (!test.expect(p.hasJoined(),"Lattice read-only • owner joined")) {done.run();return;}
            p.keepUp(true);
            test.later(2*world.getTps(),()->{
                if (restart) resume(p,done);
                else visit(p,done);
            });
        });
    }
    private void visit(PretendPlayer p,Runnable done) {
        String[] line={"Creative_Energy_Cell","Terminal","Interface","Level_Emitter","Storage_Bus","Inscriber"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],UP);
        test.later(7,()->{
            at(4).configure(EAST,null,0,0);
            at(3).configure(UP,new ItemStack(IRON),4,0);
            at(5).bays().setItemStackForSlot((short)1,new ItemStack(IRON,4),false);
            at(5).result().setItemStackForSlot(ZERO,new ItemStack(COPPER,2),false);
            at(5).changed();
            test.when(()->at(1).online() && at(4).online(),160,()->test.later(8,()->inspect(p,done)));
        });
    }
    private void inspect(PretendPlayer p,Runnable done) {
        var net=at(2).port(UP);
        open(p,1);
        test.later(7,()->{
            check(has(p,COPPER) && !has(p,IRON) && at(3).signal()==0,"products only by default "+p.slots("Index"));
            p.dismiss();
        });
        test.later(12,()->open(p,4));
        test.later(19,()->{
            check(p.text("PaceText").equals("Available"),"default read filter "+p.text("PaceText"));
            p.click("Pace");
        });
        test.later(26,()->{
            check(p.text("PaceText").equals("All stock"),"toggle visible stock "+p.text("PaceText"));
            p.dismiss();
        });
        test.later(31,()->open(p,1));
        test.later(38,()->{
            var rows=p.slots("Index");
            check(rows.contains("4 "+IRON) && rows.contains("2 "+COPPER) && at(3).signal()>0,"read-only inputs feed list and level "+rows+" "+at(3).status());
            if (has(p,IRON)) p.click("Index",rows.indexOf("4 "+IRON),false);
        });
        test.later(45,()->{
            check(at(5).bays().getItemStack((short)1).getQuantity()==4
                && ItemStack.isEmpty(net.extract(4,s->IRON.equals(s.getItemId()),false)),"click and pipe leave four inputs in place");
            var one=net.extract(1,s->COPPER.equals(s.getItemId()),false);
            check(!ItemStack.isEmpty(one) && one.getQuantity()==1 && at(5).result().getItemStack(ZERO).getQuantity()==1,"withdraw one finished product");
            at(4).access(1,false);
            p.dismiss();
        });
        test.later(50,()->open(p,1));
        test.later(57,()->{
            check(has(p,IRON) && has(p,COPPER) && ItemStack.isEmpty(net.extract(4,s->true,false)),
                "insert-only shows all with no extraction "+p.slots("Index"));
            p.dismiss();
            at(4).configure(EAST,new ItemStack("Rock_Stone"),0,0);
            test.later(5,()->partition(p,done));
        });
    }
    private void partition(PretendPlayer p,Runnable done) {
        open(p,4);
        test.later(7,()->p.click("Partition"));
        test.later(14,()->{
            check(p.text("Summary").contains("2 of 18"),"copy both working slots over an unrelated filter "+p.text("Summary"));
            p.click("Pace");
        });
        test.later(20,()->p.click("Partition"));
        test.later(27,()->{
            check(p.text("Summary").contains("1 of 18"),"available partition includes the output only "+p.text("Summary"));
            at(4).access(0,false);
            var net=at(2).port(UP);
            check(net.insert(new ItemStack(IRON),true)==0 && !ItemStack.isEmpty(net.extract(1,s->COPPER.equals(s.getItemId()),true)),
                "new partition filters subsequent transfers");
            p.click("Reset");
        });
        test.later(34,()->{
            check(p.text("Summary").contains("0 of 18"),"clear the partition "+p.text("Summary"));
            p.click("Pace");
        });
        test.later(41,()->p.click("Partition"));
        test.later(48,()->{
            check(at(2).port(UP).insert(new ItemStack(IRON),true)==1,"insert into the now matching press");
            p.dismiss();
            test.later(5,()->overflow(p,done));
        });
    }
    private void overflow(PretendPlayer p,Runnable done) {
        var bus=at(4);
        bus.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Void_Card"),false);
        bus.changed();
        open(p,4);
        test.later(7,()->{
            check(p.text("ActionText").equals("Filter both directions") && p.text("OverflowText").equals("Stop overflow loss"),
                "new Void Card enables overflow "+p.text("ActionText")+" "+p.text("OverflowText"));
            p.click("Action");
        });
        test.later(14,()->{
            check(p.text("ActionText").equals("Filter inserts only") && p.text("OverflowText").equals("Stop overflow loss"),
                "extraction change preserves overflow");
            bus.access(0,false);
            p.click("Overflow");
        });
        test.later(21,()->{
            check(p.text("OverflowText").equals("Stop overflow loss"),"ignore a stale request for overflow loss "+p.text("Reply"));
            p.click("Overflow");
        });
        test.later(28,()->{
            check(p.text("OverflowText").equals("Enable overflow loss"),"explicit pause "+p.text("Reply"));
            p.click("Partition");
        });
        test.later(35,()->{
            check(p.text("OverflowText").equals("Enable overflow loss"),"partitioning preserves the pause");
            p.dismiss();
            test.later(5,()->mixed(p,done));
        });
    }
    private Device north(int i) { return Device.at(world,x+2,y,z-i); }
    private void mixed(PretendPlayer p,Runnable done) {
        String[] line={"Storage_Bus","Interface","Drive","Creative_Energy_Cell"};
        for (int i=0;i<line.length;i++) test.place(x+2,y,z-i-1,"Lattice_"+line[i],UP);
        test.later(7,()->{
            north(1).configure(NORTH,new ItemStack(IRON),0,0);
            north(3).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
            north(3).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            north(3).changed();
            test.when(()->north(1).online() && north(2).online(),200,()->test.later(8,()->remote(p,done)));
        });
    }
    private void remote(PretendPlayer p,Runnable done) {
        var sub=north(2);
        var lead=at(2);
        String gold="Ingredient_Bar_Gold";
        var bar=new ItemStack(gold,9);
        check(sub.port(UP).insert(bar,false)==9 && sub.fluidPort(UP).insert("Water",1537,false)==1537,
            "supply a separate grid with gold and water");
        check(ItemStack.isEmpty(lead.port(UP).extract(1,bar::isStackableWith,true)) && lead.fluidPort(UP).amount()==0,
            "old filter hides both remote types");
        p.stand(x+2.5,y+1,z+.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z-1)));
        test.later(8,()->p.click("Partition"));
        test.later(16,()->{
            check(p.text("Summary").contains("2 of 18"),"remote item and measured fluid fill two filters "+p.text("Summary"));
            p.dismiss();
            var sample=lead.port(UP).extract(20,bar::isStackableWith,true);
            check(!ItemStack.isEmpty(sample) && sample.getQuantity()==9
                && lead.fluidPort(UP).extract("Water",2000,true)==1537,"new filters pass both remote types");
            check(lead.fluidPort(UP).insert("Lava",1000,true)==0 && sub.fluidPort(UP).insert("Lava",1000,true)==1000,
                "do not confuse a liquid with its canister");
            north(1).access(1,false);
        });
        test.later(22,()->{
            p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z-1)));
        });
        test.later(30,()->p.click("Pace"));
        test.later(36,p::dismiss);
        test.later(42,()->open(p,1));
        test.later(50,()->{
            check(p.slots("Index").contains("9 "+gold) && ItemStack.isEmpty(lead.port(UP).extract(9,bar::isStackableWith,true)),
                "list remote gold without granting access "+p.slots("Index"));
            p.click("Source");
        });
        test.later(58,()->{
            check(p.slots("Index").stream().anyMatch(s->s.startsWith("1537 "))
                && lead.fluidPort(UP).extract("Water",2000,true)==0 && sub.fluidPort(UP).amount()==1537,
                "list locked remote water with no drain "+p.slots("Index"));
            p.dismiss();
            test.later(6,()->basin(p,done));
        });
    }
    private void basin(PretendPlayer p,Runnable done) {
        test.place(x+3,y,z+1,"Lattice_Storage_Bus",UP);
        test.place(x+3,y,z+2,"Kinetic_Basin",UP);
        test.later(7,()->{
            var bus=Device.at(world,x+3,y,z+1);
            bus.configure(SOUTH,null,0,0);
            test.when(bus::online,200,()->test.later(8,()->kinetic(p,done)));
        });
    }
    private void kinetic(PretendPlayer p,Runnable done) {
        var net=at(2).port(UP);
        var basin=ItemLookup.find(world,x+3,y,z+2,NORTH);
        var key=new ItemStack("Lattice_Silicon",7);
        check(net.insert(key,false)==7 && !ItemStack.isEmpty(basin.extract(7,key::isStackableWith,true)),
            "supply seven items to a Kinetic Basin through the bus");
        open(p,1);
        test.later(8,()->{
            check(!has(p,key.getItemId()) && ItemStack.isEmpty(net.extract(7,key::isStackableWith,true)),
                "available mode excludes Kinetic ingredients");
            p.dismiss();
        });
        test.later(14,()->p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+3,y,z+1))));
        test.later(22,()->p.click("Pace"));
        test.later(29,()->p.click("Partition"));
        test.later(36,()->{
            check(p.text("Summary").contains("1 of 18"),"partition reads a Kinetic ingredient "+p.text("Summary"));
            p.dismiss();
        });
        test.later(42,()->open(p,1));
        test.later(50,()->{
            var retained=basin.extract(7,key::isStackableWith,true);
            check(p.slots("Index").contains("7 "+key.getItemId()) && ItemStack.isEmpty(net.extract(7,key::isStackableWith,false))
                && !ItemStack.isEmpty(retained) && retained.getQuantity()==7,"view but never drain the Basin inputs "+p.slots("Index"));
            p.dismiss();
            var faces=new LatticePressViewTests(test,world,x+3,y-7,z-2);
            var local=new LatticeLocalStockTests(test,world,x+4,y-10,z-2);
            test.later(5,()->faces.visit(p,()->local.visit(p,done)));
        });
    }
    void resume(PretendPlayer p,Runnable done) {
        test.when(()->at(4)!=null && at(4).online(),200,()->{
            open(p,4);
            test.later(8,()->{
                check(p.text("PaceText").equals("All stock") && p.text("Summary").contains("2 of 18"),
                    "restored filters and visibility "+p.text("Summary"));
                p.dismiss();
            });
            test.later(15,()->open(p,1));
            test.later(23,()->{
                check(p.slots("Index").contains("4 "+IRON) && p.slots("Index").contains("1 "+COPPER)
                    && at(3).signal()>0,"restored machine inventory and measurement "+at(3).status());
                check(ItemStack.isEmpty(at(2).port(UP).extract(4,s->IRON.equals(s.getItemId()),true)),
                    "no new access after restart");
                p.dismiss();
                test.later(5,done);
            });
        });
    }
}
