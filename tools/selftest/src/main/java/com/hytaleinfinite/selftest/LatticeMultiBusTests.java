package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import java.util.List;

record LatticeMultiBusTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron",COPPER="Ingredient_Bar_Copper",GOLD="Ingredient_Bar_Gold";
    private void check(boolean ok,String text) { test.expect(ok,"Lattice shared stores • "+text); }
    private void put(int dx,int dz,String id) { test.place(x+dx,y,z+dz,"Lattice_"+id,Direction.UP); }
    private Device device(int dx,int dz) { return Device.at(world,x+dx,y,z+dz); }
    private ItemPort port(int dx,int dz) { return ItemLookup.find(world,x+dx,y,z+dz,Direction.UP); }
    private int count(ItemPort source,String key) {
        var stack=source.extract(100,s->key.equals(s.getItemId()),true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }
    private Device bus(int dx) { return device(dx,-1).part(Direction.SOUTH); }
    private static ItemStack fluid(String id) {
        return new ItemStack("Infinite_Canister_Water").withMetadata("LatticeFluidKey",Codec.STRING,id);
    }

    void build() {
        put(0,0,"Drive");
        put(1,0,"Interface");
        put(2,0,"Interface");
        put(3,0,"Creative_Energy_Cell");
        for (int i=1;i<=3;i++) put(i,-1,"Smart_Cable");
        put(4,-1,"Interface");
        put(5,-1,"Terminal");
        put(8,0,"Storage_Bus");
        put(9,0,"Sky_Stone_Chest");
        put(10,0,"Storage_Bus");
        put(11,0,"Storage_Bus");
        put(12,0,"Sky_Stone_Chest");
        put(8,-1,"Interface");
        put(9,-1,"Creative_Energy_Cell");
        put(10,-1,"Terminal");
        test.later(8,()->{
            for (int i=1;i<=3;i++) {
                var carrier=device(i,-1);
                carrier.bays().setItemStackForSlot((short)Direction.SOUTH.ordinal(),
                    new ItemStack(i==3 ? "Lattice_Power_Fibre" : "Lattice_Storage_Bus"),false);
                carrier.configure(Direction.UP,null,0,0);
            }
            bus(1).configure(Direction.SOUTH,new ItemStack(IRON),0,0);
            bus(2).configure(Direction.SOUTH,new ItemStack(COPPER),0,0);
            bus(1).priority(-5);
            bus(2).priority(5);
            check(bus(1).addSample(fluid("Water")) && bus(2).addSample(fluid("Lava")),"separate fluid filters on two cable fittings");
            var disk=device(0,0);
            disk.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            disk.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            disk.changed();
            device(8,0).configure(Direction.EAST,new ItemStack(IRON),0,0);
            device(10,0).configure(Direction.WEST,new ItemStack(COPPER),0,0);
            device(11,0).configure(Direction.EAST,null,0,0);
            device(11,0).priority(99);
        });
        test.later(54,()->test.when(()->device(4,-1).online() && device(8,-1).online() && device(1,0).online(),
            2*world.getTps(),this::exercise));
    }

    private void exercise() {
        var source=port(1,0);
        var subnet=port(4,-1);
        var local=port(8,-1);
        for (var id:List.of(IRON,COPPER,GOLD)) {
            source.insert(new ItemStack(id,64),false);
            port(9,0).insert(new ItemStack(id,32),false);
        }
        port(12,0).insert(new ItemStack(IRON,7),false);
        check(count(subnet,IRON)==64 && count(subnet,COPPER)==64 && count(subnet,GOLD)==0,
            "both filtered paths reach one drive and the fibre carries power alone");
        check(count(port(9,0),IRON)==32 && count(port(12,0),IRON)==7
            && count(local,IRON)==39 && count(local,COPPER)==32 && count(local,GOLD)==0,
            "one physical chest exposes complementary subsets on two faces");
        var fluid=FluidLookup.find(world,x+1,y,z,null);
        var drain=FluidLookup.find(world,x+4,y,z-1,null);
        check(fluid.insert("Water",1038,false)==1038 && fluid.insert("Lava",713,false)==713
            && drain.extract("Water",3000,true)==1038 && drain.extract("Lava",3000,true)==713,"two fluid filters reach the same drive");
        bus(2).addSample(fluid("Water"));
        bus(2).addSample(new ItemStack(IRON));
        device(10,0).addSample(new ItemStack(IRON));
        check(drain.amount()>0 && drain.extract("Water",3000,false)==1038 && drain.extract("Water",3000,true)==0
            && drain.insert("Water",1038,false)==1038,"overlapping liquid filters withdraw exactly once");
        var taken=subnet.extract(7,s->IRON.equals(s.getItemId()),false);
        check(!ItemStack.isEmpty(taken) && taken.getQuantity()==7 && count(source,IRON)==57
            && subnet.insert(taken,false)==7 && count(source,IRON)==64,"two read paths cannot pay the same withdrawal twice");
        device(8,0).access(1,false);
        check(count(local,IRON)==39 && count(local,COPPER)==32 && count(local,GOLD)==0,
            "an insert-only face cannot shadow the reading face or count the chest twice");
        device(8,0).access(0,false);
    }

    private void open(PretendPlayer player,int dx) {
        player.stand(x+dx+.5,y+1,z-1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+dx,y,z-1)));
    }

    void visit(PretendPlayer player,Runnable done) {
        open(player,5);
        test.later(6,()->{
            var slots=player.slots("Index");
            check(slots.contains("64 "+IRON) && slots.contains("64 "+COPPER) && slots.stream().noneMatch(s->s.endsWith(GOLD)),
                "after restart, both keys are visible and the shared key is counted once ("+slots+")");
            player.click("Source");
        });
        test.later(12,()->{
            var slots=player.slots("Index");
            check(slots.stream().anyMatch(s->s.startsWith("1038 ")) && slots.stream().anyMatch(s->s.startsWith("713 ")),
                "overlapping water and separate lava appear once each ("+slots+")");
            player.dismiss();
        });
        test.later(17,()->open(player,10));
        test.later(23,()->{
            var slots=player.slots("Index");
            check(slots.contains("39 "+IRON) && slots.contains("32 "+COPPER) && slots.stream().noneMatch(s->s.endsWith(GOLD)),
                "two sides count the first 32 once and another store adds seven ("+slots+")");
            player.dismiss();
            var buffer=device(8,-1);
            device(8,0).addSample(new ItemStack(COPPER));
            buffer.requestStock(0,new ItemStack(COPPER),false,32);
            buffer.requestStock(1,new ItemStack(COPPER),false,32);
            test.later(30,()->{
                int stored=count(buffer.stockSlot(0),COPPER)+count(buffer.stockSlot(1),COPPER);
                check(stored==32 && count(port(9,0),COPPER)==0 && count(port(12,0),COPPER)==0,
                    "two restock slots cannot withdraw the same 32 bars twice ("+stored+")");
            });
            test.later(4,done);
        });
    }
}
