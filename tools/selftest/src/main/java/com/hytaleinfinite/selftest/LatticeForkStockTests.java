package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;

/** Two separate branches each carry local stock and both can reach a third Drive. */
record LatticeForkStockTests(SelfTest test,World world,int x,int y,int z) {
    private static final String COPPER="Ingredient_Bar_Copper",IRON="Ingredient_Bar_Iron";
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice split storage • "+msg); }
    private void put(int i,int j,String id) { test.place(x+i,y,z+j,"Lattice_"+id,Direction.UP); }
    private Device at(int i,int j) { return Device.at(world,x+i,y,z+j); }
    private void mount(int i,int j) {
        var rack=at(i,j);
        rack.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        rack.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        rack.changed();
    }

    void build() {
        put(-1,-4,"Drive");
        put(0,-4,"Creative_Energy_Cell");
        put(-1,-3,"Interface");
        put(0,-3,"Pattern_Terminal");
        put(1,-3,"Pattern_Provider");
        put(2,-3,"Crafting_Storage_1K");
        put(-1,0,"Interface");
        put(-1,1,"Storage_Bus");
        put(1,-2,"Interface");
        put(1,-1,"Creative_Energy_Cell");
        put(1,0,"Terminal");
        for (int i:new int[]{0,2}) {
            put(i,0,"Storage_Bus");
            put(i,1,"Interface");
            put(i,2,"Drive");
            put(i==0 ? -1 : 3,2,"Creative_Energy_Cell");
            put(i,3,"Storage_Bus");
            put(i,4,"Interface");
        }
        put(1,4,"Drive");
        put(1,5,"Creative_Energy_Cell");
        test.later(8,()->{
            mount(-1,-4);
            at(1,-3).configure(Direction.SOUTH,null,0,0);
            at(1,-3).access(1,false);
            at(-1,1).configure(Direction.NORTH,null,0,0);
            at(-1,1).access(2,false);
            mount(1,4);
            for (int i:new int[]{0,2}) {
                mount(i,2);
                at(i,0).configure(Direction.SOUTH,null,0,0);
                at(i,3).configure(Direction.SOUTH,new ItemStack(IRON),0,0);
            }
        });
        test.later(52,()->{
            check(seed(0,4,17,2300) && seed(0,1,5,100) && seed(2,1,9,200),"seed the three independent Drives");
            for (int i:new int[]{0,2}) at(i,3).configure(Direction.SOUTH,null,0,0);
        });
    }

    void visit(PretendPlayer p,Runnable done) {
        var tank=at(1,-2).fluidPort(Direction.UP);
        check(tank.amount()==2600 && tank.extract("Water",5000,true)==2600,
            "restore separate branches and their return link after restart");
        at(0,0).access(1,false);
        at(2,3).configure(Direction.SOUTH,new ItemStack(IRON),0,0);
        check(tank.amount()==200 && tank.extract("Water",5000,true)==200,"block one branch and filter its peer");
        at(2,3).configure(Direction.SOUTH,null,0,0);
        at(0,0).access(0,false);
        at(0,0).configure(Direction.SOUTH,new ItemStack(COPPER),0,0);
        var water=new ItemStack("Infinite_Canister_Water")
            .withMetadata("LatticeFluidKey",Codec.STRING,"Water");
        at(2,0).configure(Direction.SOUTH,water,0,0);
        p.stand(x+1.5,y+1,z+.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
        test.later(7,()->{
            var slots=p.slots("Index");
            check(slots.contains("22 "+COPPER),"left branch and shared Drive only "+slots);
            p.click("Source");
        });
        test.later(15,()->{
            var slots=p.slots("Index");
            check(slots.stream().anyMatch(s->s.startsWith("2500 ")) && tank.amount()==2500,
                "right branch and shared reservoir only "+slots);
            p.dismiss();
            for (int i:new int[]{0,2}) at(i,0).configure(Direction.SOUTH,null,0,0);
            test.later(6,()->inspect(p,done));
        });
    }

    private boolean seed(int i,int j,int bars,int water) {
        var node=at(i,j);
        return node.port(Direction.UP).insert(new ItemStack(COPPER,bars),false)==bars
            && node.fluidPort(Direction.UP).insert("Water",water,false)==water;
    }
    private void process(Runnable done) {
        var remote=at(0,4).fluidPort(Direction.UP);
        var supply=at(-1,-3).fluidPort(Direction.UP);
        var cpu=at(2,-3);
        var encoder=at(0,-3);
        var provider=at(1,-3);
        var water=Crafting.fluidSample("Water",501);
        var lava=Crafting.fluidSample("Lava",500);
        var product=Crafting.fluidSample("Honey",390);
        var slot=(short)0;
        encoder.bays().setItemStackForSlot(slot,new ItemStack("Lattice_Blank_Pattern"),false);
        encoder.changed();
        if (!check(Crafting.encodeProcess(encoder,List.of(water,lava),List.of(product)),
                "encode a two-fluid job")) { done.run(); return; }
        var id=encoder.result().getItemStack(slot).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        check(Containers.move(encoder.result(),slot,provider.bays(),slot,1)==1,"mount the job on a separate provider");
        provider.changed();
        encoder.changed();
        check(remote.extract("Water",65000,false)==65000 && supply.insert("Water",501,false)==501
            && supply.insert("Lava",500,false)==500 && Crafting.request(encoder,id,1).startsWith("Queued"),
            "request 1001 mB with space for 1000 after type overhead");
        test.later(38,()->{
            int wet=remote.extract("Water",Integer.MAX_VALUE,true), hot=remote.extract("Lava",500,true);
            check(cpu.pending()==1 && wet==8063501 && hot==499
                && cpu.reserved(water)+supply.extract("Water",1000,true)==0
                && cpu.reserved(lava)+supply.extract("Lava",1000,true)==0,
                "share the last 1000 mB once and retain 1 mB on the provider "+wet+" / "+hot);
            check(remote.extract("Water",1,false)==1,"remove the last mB to make room");
            test.when(()->remote.extract("Lava",500,true)==500,90,()->{
                check(supply.amount()==0 && remote.extract("Water",Integer.MAX_VALUE,true)==8063500
                    && remote.extract("Lava",1000,true)==500 && cpu.pending()==1,
                    "deliver both inputs once "+cpu.status());
                check(provider.fluidPort(Direction.SOUTH).insert("Honey",390,false)==390,"accept one measured output");
                test.when(()->cpu.pending()==0 && supply.extract("Honey",500,true)==390,90,()->{
                    check(cpu.pending()==0 && supply.extract("Honey",500,true)==390
                        && remote.extract("Lava",1000,true)==500,"settle one order "+cpu.status()+" / "+supply.extract("Honey",500,true)+" mB returned");
                    done.run();
                });
            });
        });
    }

    private void capacity() {
        var node=at(1,-2);
        var port=node.port(Direction.UP);
        var tank=node.fluidPort(Direction.UP);
        var large=new ItemStack(COPPER,99);
        var half=large.withQuantity(32);
        for (int i:new int[]{0,2}) at(i,3).access(2,false);
        check(seed(0,1,8128,8128000) && seed(2,1,8128,8128000) && seed(2,4,8064,8064000),
            "leave room only on the shared Drive");
        for (int i:new int[]{0,2}) at(i,3).access(0,false);
        int items=port.insert(large,true),water=tank.insert("Water",99000,true);
        check(items==64 && water==64000 && tank.capacity()==24384000,"preview the last space once "+items+" / "+water+" / "+tank.amount()+" of "+tank.capacity());
        boolean fit=port.canInsertAll(List.of(half,half));
        boolean extra=port.canInsertAll(List.of(half,half.withQuantity(33)));
        check(fit && !extra,"64 fit and 65 do not across two stacks "+fit+"/"+extra);
        check(port.insert(large,false)==64 && tank.insert("Water",99000,false)==64000
            && tank.amount()==24384000 && port.insert(large,true)==0 && tank.insert("Water",1,true)==0,
            "fill the last space once "+tank.amount());
    }
    private void inspect(PretendPlayer p,Runnable done) {
        var node=at(1,-2);
        var tank=node.fluidPort(Direction.UP);
        var port=node.port(Direction.UP);
        int volume=tank.amount();
        int preview=tank.extract("Water",5000,true);
        check(volume==2600 && preview==volume && tank.amount()==volume,"read and simulate 2600 mB ("+volume+" / "+preview+")");
        p.stand(x+1.5,y+1,z+.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
        test.later(7,()->{
            var slots=p.slots("Index");
            check(slots.contains("31 "+COPPER),"31 distinct bars in the Terminal "+slots);
            p.click("Source");
        });
        test.later(15,()->{
            var slots=p.slots("Index");
            check(slots.stream().anyMatch(s->s.startsWith("2600 ")),"2600 mB in the Terminal "+slots);
            p.dismiss();
            int bars=0;
            for (int i=0;i<5;i++) {
                var part=port.extract(64,s->COPPER.equals(s.getItemId()),false);
                if (ItemStack.isEmpty(part)) break;
                bars+=part.getQuantity();
            }
            int actual=tank.extract("Water",5000,false);
            check(actual==2600 && bars==31 && tank.amount()==0,"withdraw the shared supply ("+bars+" / "+actual+")");
            capacity();
            test.later(3,()->process(done));
        });
    }
}
