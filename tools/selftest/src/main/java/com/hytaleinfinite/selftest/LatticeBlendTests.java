package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;

import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** The delivery Interface has one free cell type. The first fluid visible on
 * the pipe is unrelated to this order and must never be consumed. */
record LatticeBlendTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final String[] STORED={"CrudeOil","HeavyOil","Naphtha","Diesel","Biofuel","Steam","Poison","Slime","Slime_Red",
        "Tar","Tar_Void","Chocolate","BuildersTea","Milk","MosshornMilk","Potion_Health","Potion_Stamina"};
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice blend • "+msg); }
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private Device provider() { return at(4,0).part(SOUTH); }
    private Device cpu() { return at(5,0); }
    private FluidPort origin() { return at(2,0).fluidPort(UP); }
    private FluidPort destination() { return at(4,1).part(NORTH).fluidPort(NORTH); }
    private FluidPort tank() { return FluidLookup.find(world,x+6,y,z+2,WEST); }
    private int count(String liquid) { return destination().extract(liquid,2000,true); }
    private void put(int i,int k,String name) { test.place(x+i,y,z+k,"Lattice_"+name,UP); }
    private void mount(int k,com.hytaleinfinite.api.world.Direction side,String name) {
        var hub=at(4,k);
        hub.bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+name),false);
        hub.changed();
    }

    void run(boolean resume) {
        if (!resume) {
            String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Smart_Cable","Crafting_Storage_1K"};
            for (int i=0;i<line.length;i++) put(i,0,line[i]);
            put(4,1,"Smart_Cable");
            put(4,2,"Drive");
            put(4,3,"Creative_Energy_Cell");
            put(5,2,"Storage_Bus");
            put(6,2,"Sky_Stone_Tank");
            test.later(7,()->{
                mount(0,SOUTH,"Pattern_Provider");
                mount(1,NORTH,"Interface");
                at(4,1).part(NORTH).configure(NORTH,null,0,0);
                for (var drive:List.of(at(1,0),at(4,2))) {
                    drive.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Fluid_Cell_1K"),false);
                    drive.changed();
                }
                provider().access(2,false);
                at(5,2).configure(EAST,null,0,0);
                at(5,2).access(2,false);
            });
        }
        test.later(14,()->test.when(()->cpu()!=null && cpu().online() && provider()!=null && provider().online() && at(4,2).online(),110,()->{
            if (!check(cpu().online() && cpu().channels()==5 && at(4,2).channels()==3,"two distinct networks")) return;
            if (resume) receipt();
            else order();
        }));
    }

    private void order() {
        int inserted=0;
        for (String liquid:STORED) inserted+=destination().insert(liquid,1,false);
        check(inserted==17 && count("CrudeOil")==1 && tank().amount()==0,"seventeen types occupy a single fluid cartridge");
        var encoder=at(3,0);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        encoder.changed();
        var water=Crafting.fluidSample("Water",500);
        var lava=Crafting.fluidSample("Lava",300);
        if (!check(Crafting.encodeProcess(encoder,List.of(water,lava),List.of(Crafting.fluidSample("Honey",390))),
            "encode the two liquids as separate measured inputs")) return;
        var id=encoder.result().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        check(Containers.move(encoder.result(),ZERO,provider().bays(),ZERO,1)==1,"mount the measured contract");
        provider().changed();
        encoder.changed();
        check(origin().insert("Water",500,false)==500 && origin().insert("Lava",300,false)==300
            && Crafting.request(encoder,id,1).startsWith("Queued"),"issue one order");
        test.later(25,()->{
            check(cpu().pending()==1 && count("Water")==500 && count("Lava")==0 && tank().amount()==0
                && cpu().reserved(water)==0 && cpu().reserved(lava)==0 && origin().amount()==0,
                "one free type admits only water and the provider keeps the paid lava ("+cpu().status()+")");
        });
    }

    private void receipt() {
        check(cpu().pending()==1 && count("Water")==500 && count("Lava")==0 && origin().amount()==0,
            "a partially delivered batch survives restart without replay");
        at(5,2).access(0,false);
        test.when(()->tank().amount()>0,80,()->{
            check(count("Water")==500 && count("Lava")==300 && tank().amount()==300 && origin().amount()==0,
                "opening a storage bus drains the saved remainder exactly once");
            finishReceipt();
        });
    }

    private void finishReceipt() {
        if (!check(cpu().pending()==1 && count("Water")==500 && count("Lava")==300
            && destination().extract("Water",500,false)==500 && destination().extract("Lava",300,false)==300,
            "take both paid liquids once across restart")) return;
        var due=Crafting.fluidSample("Honey",1);
        check(destination().insert("Honey",190,false)==190 && !"Honey".equals(destination().fluid()),
            "the output is behind an unrelated liquid");
        test.when(()->cpu().reserved(due)==190,90,()->{
            check(cpu().reserved(due)==190 && cpu().pending()==1 && count("Honey")==0 && destination().insert("Honey",200,false)==200,
                "accept the first 190 and await the remaining 200 mB ("+cpu().status()+")");
            test.when(()->cpu().pending()==0,90,()->{
                int retained=0;
                for (String id:STORED) retained+=count(id);
                check(cpu().pending()==0 && origin().extract("Honey",1000,true)==390 && count("Honey")==0 && retained==17,
                    "one complete receipt with all seventeen unrelated liquids untouched ("+retained+" existing, "+origin().extract("Honey",1000,true)+" mB visible, "+cpu().reserved(due)+" held)");
            });
        });
    }
}
