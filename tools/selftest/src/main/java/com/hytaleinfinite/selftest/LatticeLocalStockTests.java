package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeLocalStockTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron",7);
    private static ItemStack water() { return FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Water"); }
    private Device at(int dx,int dz) { return Device.at(world,x+dx,y,z+dz); }
    private void put(int dx,int dz,String id) { test.place(x+dx,y,z+dz,"Lattice_"+id,UP); }
    private void check(boolean ok,String label) { test.expect(ok,"Lattice local buffer • "+label); }
    private int count(Device face) {
        var held=face.port(UP).extract(64,IRON::isStackableWith,true);
        return ItemStack.isEmpty(held) ? 0 : held.getQuantity();
    }
    private int volume(Device face) { return face.fluidPort(UP).extract("Water",10000,true); }
    private void balance(Device a,Device b,int left,int water,String label) {
        int m=count(a),n=count(b),u=volume(a),v=volume(b);
        check(m==left && n==7-left && u==water && v==1257-water,label+" "+m+"+"+n+" / "+u+"+"+v);
    }
    void visit(PretendPlayer p,Runnable done) {
        put(0,0,"Creative_Energy_Cell");
        put(0,1,"Terminal");
        put(1,0,"Interface");
        for (int i=2;i<=4;i++) put(i,0,"Glass_Cable");
        for (int i:new int[]{1,3}) { put(i,1,"Storage_Bus"); put(i+1,1,"Interface"); }
        test.later(8,()->{
            for (int i:new int[]{1,3}) at(i,1).configure(EAST,null,0,0);
            test.when(()->at(2,1).online() && at(4,1).online() && at(1,0).online(),
                200,()->test.later(8,()->load(p,done)));
        });
    }
    private void load(PretendPlayer p,Runnable done) {
        var a=at(2,1);
        var b=at(4,1);
        var direct=at(1,0);
        check(at(1,1).online() && at(3,1).online() && count(direct)==0 && direct.port(UP).insert(IRON,true)==0,
            "unconfigured peers do not mount the network onto itself");
        for (var d:new Device[]{a,b}) {
            d.requestStock(0,IRON,false,7);
            d.requestStock(1,water(),true,1257);
            d.priority(10);
        }
        check(a.stockSlot(0).insert(IRON,false)==7 && a.fluidPort(UP).insert("Water",1257,false)==1257,
            "seed one item and liquid buffer");
        p.stand(x+.5,y+1,z+2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x,y,z+1)));
        test.later(16,()->{
            balance(a,b,7,1257,"equal peers leave each other alone");
            check(count(direct)==7 && volume(direct)==1257 && p.slots("Index").contains("7 "+IRON.getItemId()),
                "terminal sees the two buffers once "+count(direct)+" / "+volume(direct));
            p.dismiss();
            b.priority(11);
        });
        test.later(36,()->{
            balance(a,b,0,0,"higher priority draws from lower");
            a.priority(12);
        });
        test.later(56,()->{
            balance(a,b,7,1257,"changing priority reverses both flows");
            a.requestStock(0,IRON,false,3);
            a.requestStock(1,water(),true,450);
        });
        test.later(80,()->{
            balance(a,b,7,1257,"no surplus into either buffer even if a free slot exists");
            a.priority(9);
        });
        test.later(102,()->{
            balance(a,b,0,0,"priority still governs both items and liquid");
            check(count(direct)==7 && volume(direct)==1257,"one physical copy after repeated reversals");
            sprint(done);
        });
    }
    private Device bank(int dx) { return Device.at(world,x+dx,y,z-3); }
    private boolean pulse(int hz) { return WorldTicks.steps(world.getTick(),world.getTps(),hz)>0; }
    private void sprint(Runnable done) {
        put(0,-3,"Energy_Cell");
        put(1,-3,"Drive");
        put(2,-3,"Interface");
        put(3,-3,"Interface");
        test.later(8,()->{
            test.when(()->bank(0).networkEnergy().getCapacity()>=1000,120,()->{
                bank(0).networkEnergy().insert(1000,false);
            });
            bank(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            bank(1).changed();
            test.when(()->bank(3).online() && bank(2).online(),200,()->test.later(6,()->{
                int loaded=0;
                for (int i=0;i<9;i++) loaded+=bank(2).port(UP).insert(IRON.withQuantity(21),false);
                check(loaded==189,"seed exactly three refills for all nine slots");
                test.when(()->pulse(5),30,()->{
                    for (int i=0;i<9;i++) bank(3).requestStock(i,IRON,false,7);
                    refill(0,done);
                });
            }));
        });
    }
    private void refill(int step,Runnable done) {
        long before=world.getTick();
        long energy=bank(0).networkEnergy().getAmount();
        test.when(()->pulse(20),20,()->{
            int total=0;
            for (int i=0;i<9;i++) {
                var out=bank(3).stockSlot(i).extract(10,IRON::isStackableWith,false);
                if (!ItemStack.isEmpty(out)) total+=out.getQuantity();
            }
            check(total==63,"transfer tick "+step+" at "+(world.getTick()-before)+" frames moved "+total);
            long spent=energy-bank(0).networkEnergy().getAmount();
            check(spent==63,"pay just once for each moved item, spent "+spent);
            if (step<2) refill(step+1,done);
            else {
                check(count(bank(2))==0,"all 189 units delivered from the cell");
                fuzzy(done);
            }
        });
    }
    private void fuzzy(Runnable done) {
        var sink=bank(3);
        var source=bank(2).port(UP);
        for (int i=0;i<9;i++) sink.requestStock(i,null,false,0);
        sink.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Fuzzy_Card"),false);
        var tool=new ItemStack("Lattice_Prism_Pickaxe");
        var worn=tool.withDurability(20);
        var exact=tool.withDurability(412);
        var lot=IRON.withMetadata("Lot",com.hypixel.hytale.codec.Codec.INTEGER,71);
        check(source.insert(worn,false)==1 && source.insert(exact,false)==1 && source.insert(lot,false)==7
            && source.insert(IRON.withQuantity(3),false)==3,"stock a worn alternative and two lots of bars before requesting");
        sink.requestStock(0,exact,false,1);
        sink.requestStock(1,IRON,false,7);
        var picks=sink.stockSlot(0);
        var bars=sink.stockSlot(1);
        test.later(11,()->{
            var first=picks.extract(1,s->true,false);
            check(exact.equals(first),"exact durability first, got "+(ItemStack.isEmpty(first) ? "empty" : first.getDurability()));
            var stack=bars.extract(99,s->true,true);
            check(IRON.withQuantity(3).equals(stack),"keep the requested lot in the partially filled slot");
            check(source.insert(IRON.withQuantity(4),false)==4,"supply four more plain bars");
        });
        test.later(24,()->{
            check(worn.equals(picks.extract(1,s->true,false)),"allow wear once the exact pick runs out");
            check(IRON.equals(bars.extract(99,s->true,false)),"complete the partial stack without mixing the two lots");
        });
        test.later(37,()->{
            check(lot.equals(bars.extract(99,s->true,false)),"use the alternate lot only after the slot is empty");
            check(count(bank(2))==0,"no duplicate lot left in storage");
            done.run();
        });
    }
}
