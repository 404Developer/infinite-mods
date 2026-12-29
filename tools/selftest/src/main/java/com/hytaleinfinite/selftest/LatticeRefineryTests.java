package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;

/** No simulated production. A live refinery must perform two fermentations
 * before the independent industrial chiller has enough biofuel to work. */
record LatticeRefineryTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack WHEAT=new ItemStack("Plant_Crop_Wheat_Item");
    private static final ItemStack GEM=new ItemStack("Ingredient_Crystal_Green");
    private Device at(int i) { return Device.at(world,x+i,i==5 ? y+1 : y,z); }
    private void check(boolean ok,String label) { test.expect(ok,"Lattice refinery • "+label); }

    void build() {
        String[] row={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider",
            "Controller","Crafting_Terminal","Fluid_Export_Bus","Pattern_Provider","Interface"};
        test.place(x+5,y+1,z,"Lattice_Crafting_Storage_1K",Direction.UP);
        test.place(x+7,y,z+1,"Lattice_Sky_Stone_Tank",Direction.UP);
        for (int i=0;i<row.length;i++) test.place(x+i,y,z,"Lattice_"+row[i],Direction.UP);
        test.place(x+4,y,z-1,FluidProcessors.REFINERY,Direction.UP);
        test.place(x+8,y,z-1,FluidProcessors.CHILLER,Direction.UP);
        test.later(8,()->{
            for (int i:new int[]{4,8}) {
                var frames=Assemblies.of(world).missing(x+i,y,z-1);
                check(frames.size()==(i==4 ? 9 : 1),"assemble the "+(i==4 ? "refinery" : "chiller"));
                for (var f:frames) test.place(BlockPos.x(f.pos()),BlockPos.y(f.pos()),BlockPos.z(f.pos()),f.part(),Direction.UP);
            }
        });
    }

    private String install(int n,List<ItemStack> ingredients,ItemStack output) {
        var writer=at(3);
        var provider=at(n);
        provider.configure(Direction.NORTH,null,0,0);
        writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        if (!Crafting.encodeProcess(writer,ingredients,List.of(output))) return "";
        var pattern=writer.result().getItemStack(ZERO);
        String recipe=pattern.getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        if (Containers.move(writer.result(),ZERO,provider.bays(),ZERO,1)!=1) return "";
        writer.changed();
        provider.changed();
        return recipe;
    }

    private int stock(ItemStack sample) {
        var s=at(2).port(Direction.UP).extract(99,sample::isStackableWith,true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }

    void restart() {
        test.later(142,this::start);
    }

    private void start() {
        at(7).configure(Direction.SOUTH,new ItemStack(FluidContainers.LAVA),0,0);
        var refinery=FluidProcessors.at(world,x+4,y,z-1);
        var chiller=FluidProcessors.at(world,x+8,y,z-1);
        if (!test.expect(refinery!=null && chiller!=null && refinery.select("ferment") && chiller.select("crystal"),
                "Lattice refinery • select live fermentation and crystal recipes")) return;
        if (!refinery.sharedPipes()) refinery.togglePipes();
        refinery.setEnergy(50000);
        chiller.setEnergy(50000);
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        at(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        at(1).changed();
        String child=install(4,List.of(WHEAT,Crafting.fluidSample("Water",1000)),Crafting.fluidSample("Biofuel",500));
        String parent=install(8,List.of(Crafting.fluidSample("Biofuel",1000)),GEM);
        var liquid=at(2).fluidPort(Direction.UP);
        check(!child.isEmpty() && !parent.isEmpty() && liquid.insert("Water",2000,false)==2000
            && at(2).port(Direction.UP).insert(WHEAT.withQuantity(2),false)==2,"install both processes and supply only raw ingredients");
        var order=Crafting.request(at(6),parent,1);
        check(order.startsWith("Queued") && at(5).reserved(WHEAT)==2 && at(5).reserved(Crafting.fluidSample("Water",1))==2000,
            "a crystal order reserves two fermentation batches ("+order+")");
        test.when(()->at(5).reserved(Crafting.fluidSample("Biofuel",1))==500,world.getTps()*10,()->{
            check(at(5).reserved(Crafting.fluidSample("Biofuel",1))==500 && stock(GEM)==0 && at(5).pending()==1,
                "first 500 mB waits inside the CPU ("+at(5).status()+")");
        });
        test.when(()->stock(GEM)>0,world.getTps()*28,()->{
            check(stock(GEM)==1 && stock(WHEAT)==0 && liquid.extract("Water",1,true)==0
                && liquid.extract("Biofuel",1,true)==0 && at(5).pending()==0 && refinery.inlet().amount()==0
                && refinery.outlet(0).amount()==0 && chiller.inlet().amount()==0 && chiller.output().isEmpty(),
                "two real fermentations and one chiller run deliver one green crystal ("+at(5).status()+")");
            if (stock(GEM)>0) automate();
        });
    }

    private void supply() {
        check(at(2).fluidPort(Direction.UP).insert("Water",1000,false)==1000
            && at(2).port(Direction.UP).insert(WHEAT,false)==1,"supply a further fermentation batch");
    }

    private void automate() {
        var can=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Biofuel");
        var card=new ItemStack("Lattice_Crafting_Card");
        at(9).card().setItemStackForSlot(ZERO,card,false);
        check(at(9).online() && at(9).requestStock(0,can,true,250),"a separate controller branch has room for the stocking Interface");
        supply();
        test.when(()->at(9).fluidPort(Direction.UP).amount()==250,10*world.getTps(),()->{
            check(at(9).fluidPort(Direction.UP).amount()==250
                && at(2).fluidPort(Direction.UP).extract("Biofuel",500,true)==250,
                "an Interface requests a liquid process and holds only its target");
            at(9).requestStock(0,null,false,0);
            at(7).configure(Direction.SOUTH,can,0,0);
            at(7).card().setItemStackForSlot(ZERO,card,false);
            at(7).changed();
            supply();
            var tank=FluidLookup.find(world,x+7,y,z+1,Direction.NORTH);
            test.when(()->tank.amount()>=1000,10*world.getTps(),()->{
                check(tank.amount()==1000 && tank.fluid().equals("Biofuel") && at(5).pending()==0
                    && stock(WHEAT)==0 && at(2).fluidPort(Direction.UP).extract("Water",1,true)==0,
                    "an export bus sends existing biofuel, then crafts and exports another batch ("+tank.amount()+" mB)");
                at(7).eject(true);
                var network=at(2).fluidPort(Direction.UP);
                check(network.insert("Biofuel",313,false)==313,"retain an existing partial amount on the drive");
                supply();
                test.when(()->tank.amount()>=1500,world.getTps()*10,()->{
                    check(tank.amount()==1500 && network.extract("Biofuel",1000,true)==313,
                        "a fresh 500 mB goes straight to the tank without touching existing biofuel");
                    supply();
                    test.when(()->at(5).pending()>0 && stock(WHEAT)==0,world.getTps()*5,()->{
                        at(7).configure(Direction.UP,can,0,0);
                        test.when(()->network.extract("Biofuel",1000,true)>=813,world.getTps()*10,()->
                            check(tank.amount()==1500 && network.extract("Biofuel",1000,true)==813,
                                "changing the face before delivery returns 500 mB to the network"));
                    });
                });
            });
        });
    }
}
