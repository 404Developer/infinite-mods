package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.*;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeHallTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack PRISM=new ItemStack("Lattice_Prism"),BAR=new ItemStack("Ingredient_Bar_Copper"),
        FIBRE=new ItemStack("Lattice_Glass_Fibre"),PHASE=new ItemStack("Lattice_Phase_Crystal"),CABLE=new ItemStack("Lattice_Glass_Cable");
    private boolean check(boolean ok,String what) {return test.expect(ok,"Lattice hall • "+what);}
    private Device at(int i,int h,int k) {return Device.at(world,x+i,y+h,z+k);}
    private void put(int i,int h,int k,String name) {test.place(x+i,y+h,z+k,"Lattice_"+name,UP);}
    private Device terminal() {return at(0,0,2);}
    private Device cpu(int sign) {return at(sign,0,4);}
    private int stock(int drive,ItemStack key) {return CellContents.read(at(drive,0,0).bays().getItemStack(SLOT)).count(key);}
    private int total(ItemStack key) {return stock(-4,key)+stock(-5,key)+stock(-6,key);}
    private int active() {
        int n=0;
        for (int i=4;i<6;i++) for (int h=0;h<2;h++) for (int k=0;k<4;k++)
            if("Printing".equals(Blocks.state(world,x+i,y+h,z+k))) n++;
        return n;
    }

    void visit(Runnable done) {
        put(0,0,0,"Controller");
        put(0,1,0,"Wireless_Access_Point");
        put(0,0,-1,"Power_Fibre");
        put(0,0,-2,"Energy_Acceptor");
        put(0,0,-3,"Dense_Energy_Cell");
        put(0,0,1,"Pattern_Terminal");
        put(0,0,2,"Crafting_Terminal");
        put(0,0,3,"Interface");
        put(0,0,4,"Smart_Cable");
        for (int side:new int[]{-1,1}) {
            for (int i=1;i<=3;i++) put(side*i,0,0,"Smart_Cable");
            put(side,0,4,side<0 ? "Crafting_Storage_4K" : "Crafting_Storage_16K");
            put(side*2,0,4,"Crafting_Accelerator");
            put(side,1,4,"Crafting_Monitor");
            put(side*2,1,4,"Crafting_Accelerator");
        }
        put(-4,0,0,"Drive");
        put(-5,0,0,"Drive");
        put(-6,0,0,"Drive");
        put(-6,0,2,"Cell_Workbench");
        for (int i=4;i<6;i++) for (int h=0;h<2;h++) for (int k=0;k<4;k++)
            put(i,h,k,(i+h+k)%2==0 ? "Pattern_Provider":"Assembler");
        test.later(26,()->power(done));
    }

    private void power(Runnable done) {
        var acceptor=EnergyLookup.find(world,x,y,z-2,null);
        long quote=acceptor==null ? 0 : acceptor.insert(500000,true);
        long paid=acceptor==null ? 0 : acceptor.insert(500000,false);
        check(paid>0 && paid==quote,"500000 E offered at the acceptor, paid "+paid+" of "+quote);
        check(at(0,0,-3).networkEnergy().insert(400000,false)==400000,"charge dense reservoir");
        var bench=at(-6,0,2);
        bench.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_64K"),false);
        bench.configure(UP,BAR,0,0);
        check(CellWorkbench.apply(bench).endsWith("filters saved")
            && Containers.move(bench.bays(),SLOT,at(-6,0,0).bays(),SLOT,1)==1,"dedicate the large cell to copper");
        at(-6,0,0).priority(12);
        for (int i=-4;i>=-5;i--) {
            at(i,0,0).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_4K"),false);
            at(i,0,0).changed();
        }
        at(-6,0,0).changed();
        test.when(()->terminal().online() && at(4,0,0).online(),110,()->patterns(done));
    }

    private String recipe(ItemStack output) {
        return MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && output.getItemId().equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
    }

    private void patterns(Runnable done) {
        if (!check(terminal().online() && at(0,1,0).online() && at(4,0,0).online(),"core, radio and factory online "
                +terminal().networkStatus()+" "+at(4,0,0).networkStatus()+" "+terminal().networkEnergy().getAmount())) {
            done.run();
            return;
        }
        check(cpu(-1).craftingThreads()==3 && cpu(1).craftingThreads()==3,
            "two processors have three threads each "+cpu(-1).craftingThreads()+"/"+cpu(1).craftingThreads());
        check(at(1,0,0).channelLoad()==8 && at(-1,0,0).channelLoad()==3,"eight east and three west "
            +at(1,0,0).channelLoad()+"/"+at(-1,0,0).channelLoad());
        var encoder=at(0,0,1);
        encoder.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern",8),false);
        var fibres=recipe(FIBRE);
        var cables=recipe(CABLE);
        int loaded=0;
        for (int i=4;i<6;i++) for (int h=0;h<2;h++) for (int k=0;k<4;k++) {
            if ((i+h+k)%2!=0) continue;
            var provider=at(i,h,k);
            if (provider.online() && Crafting.encode(encoder,k<2 ? fibres : cables)
                && Containers.move(encoder.result(),SLOT,provider.bays(),SLOT,1)==1) loaded++;
            provider.changed();
        }
        check(loaded==8,"eight live patterns on the checkerboard ("+loaded+")");
        var inbound=at(0,0,3).port(UP);
        boolean paid=inbound.insert(PRISM.withQuantity(24),false)==24 && inbound.insert(BAR.withQuantity(24),false)==24
            && inbound.insert(PHASE.withQuantity(8),false)==8 && inbound.insert(FIBRE.withQuantity(8),false)==8;
        check(paid && stock(-6,BAR)==24 && stock(-6,PRISM)==0 && total(PRISM)==24,"one bulk partition and two general drives");
        var a=Crafting.request(terminal(),fibres,16);
        var b=Crafting.request(at(0,1,0),cables,8);
        if(!check(a.startsWith("Queued") && b.startsWith("Queued") && cpu(1).pending()>0 && cpu(-1).pending()>0,
                "local and wireless jobs reserved in parallel "+a+" / "+b+" "+cpu(-1).pending()+"+"+cpu(1).pending())) {
            done.run();
            return;
        }
        test.when(()->active()>1 && cpu(1).pending()+cpu(-1).pending()<24,110,()->outage(done));
    }

    private String report() {
        return "left "+cpu(-1).pending()+" right "+cpu(1).pending()+" busy "+active()
            +" fibre "+total(FIBRE)+" cable "+total(CABLE)+" copper "+total(BAR)+" prism "+total(PRISM)
            +" phase "+total(PHASE)+" supply "+terminal().networkEnergy().getAmount();
    }
    private void outage(Runnable done) {
        check(active()>1 && cpu(1).pending()>0 && cpu(-1).pending()>0,"distinct heads started together "+report());
        Blocks.place(world,x+2,y,z,"air",UP);
        test.later(45,()->{
            check(terminal().online() && at(0,1,0).online() && !at(4,0,0).online(),"only the east side loses supply "+report());
            check(total(BAR)==8 && total(PRISM)==8 && total(PHASE)==0,"all reserved inputs remain accounted for");
            put(2,0,0,"Smart_Cable");
            test.when(()->at(4,0,0).online() && cpu(-1).pending()==0 && cpu(1).pending()==0 && active()==0,650,()->{
                check(at(4,0,0).online() && active()==0 && cpu(-1).pending()==0 && cpu(1).pending()==0,
                    "both queues finish after replacing a single cable "+report());
                check(total(CABLE)==32 && total(FIBRE)==64 && total(BAR)==8 && total(PRISM)==8 && total(PHASE)==0,
                    "exactly 24 crafts and all remaining stock "+report());
                done.run();
            });
        });
    }
}
