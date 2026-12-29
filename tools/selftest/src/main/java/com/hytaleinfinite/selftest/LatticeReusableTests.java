package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** A test machine on a separate network fills a real bucket, then consumes
 * the water and one dust. Only the bucket returns to the next iteration. */
record LatticeReusableTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack EMPTY=new ItemStack(LiquidMeasure.BUCKET);
    private static final ItemStack FULL=new ItemStack(LiquidMeasure.WATER);
    private static final ItemStack DUST=new ItemStack("Lattice_Prism_Dust");
    private static final ItemStack RESULT=new ItemStack("Lattice_Prism");
    private static final int N=100;
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private Device cpu() { return at(5,0); }
    private Device feed() { return at(2,0); }
    private Device provider() { return at(4,0).part(SOUTH); }
    private Device remote() { return at(4,1).part(NORTH); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice reuse • "+msg); }
    private ItemStack take(ItemPort port,ItemStack sample,int n,boolean simulate) {
        return port.extract(n,sample::isStackableWith,simulate);
    }
    private void mount(int k,Direction face,String part) {
        var host=at(4,k);
        host.bays().setItemStackForSlot((short)face.ordinal(),new ItemStack("Lattice_"+part),false);
        host.changed();
    }
    void run(boolean resume) {
        if (!resume) {
            String[] row={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Smart_Cable","Crafting_Storage_16K"};
            for (int i=0;i<row.length;i++) test.place(x+i,y,z,"Lattice_"+row[i],UP);
            test.place(x+4,y,z+1,"Lattice_Smart_Cable",UP);
            test.place(x+4,y,z+2,"Lattice_Drive",UP);
            test.place(x+4,y,z+3,"Lattice_Creative_Energy_Cell",UP);
            test.later(7,()->{
                mount(0,SOUTH,"Pattern_Provider");
                mount(1,NORTH,"Interface");
                remote().configure(NORTH,null,0,0);
                for (var rack:List.of(at(1,0),at(4,2))) {
                    rack.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_64K"),false);
                    rack.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_64K"),false);
                    rack.changed();
                }
                provider().access(2,false);
            });
        }
        test.later(15,()->test.when(()->cpu()!=null && cpu().online() && remote()!=null && remote().online(),100,()->{
            if (resume) cycle(0,true);
            else issue();
        }));
    }
    private String program(short slot,List<ItemStack> items,List<ItemStack> results) {
        var encoder=at(3,0);
        if (!Crafting.encodeProcess(encoder,items,results)) return "";
        var id=encoder.result().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (Containers.move(encoder.result(),ZERO,provider().bays(),slot,1)!=1) return "";
        provider().changed();
        encoder.changed();
        return id;
    }

    private void issue() {
        var encoder=at(3,0);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",2),false);
        encoder.changed();
        var water=Crafting.fluidSample("Water",1000);
        var fill=program(ZERO,List.of(EMPTY,water),List.of(FULL));
        var recipe=program((short)1,List.of(DUST,FULL),List.of(RESULT,EMPTY));
        var port=feed().port(UP);
        var tank=feed().fluidPort(UP);
        if (!check(!fill.isBlank() && !recipe.isBlank() && port.insert(DUST.withQuantity(N),false)==N && port.insert(EMPTY,false)==1
            && tank.insert("Water",1000*N-1,false)==1000*N-1,"load a single vessel and one mB less than needed")) return;
        check(Crafting.request(encoder,recipe,N).startsWith("Queued") && cpu().reserved(DUST)==0
            && EMPTY.equals(take(port,EMPTY,1,true)) && tank.amount()==1000*N-1 && Crafting.cancelJob(cpu()),
            "the shortage blocks the entire reservation");
        if (!check(tank.insert("Water",1,false)==1 && Crafting.request(encoder,recipe,N).startsWith("Queued")
            && cpu().reserved(EMPTY)==1 && cpu().reserved(water)==1000*N && cpu().reserved(DUST)==N
            && cpu().reserved(RESULT)==0 && tank.amount()==0,"reserve 100 fills and one physical bucket ("+cpu().status()+")")) return;
        test.when(()->remote().fluidPort(NORTH).amount()>0,90,()->check(remote().fluidPort(NORTH).amount()==1000
            && EMPTY.equals(take(remote().port(NORTH),EMPTY,1,true)) && cpu().reserved(EMPTY)==0 && cpu().pending()==N,
            "save the first real fill in the machine ("+cpu().status()+")"));
    }

    private void cycle(int done,boolean fill) {
        var part=fill ? EMPTY : FULL;
        test.when(()->!ItemStack.isEmpty(take(remote().port(NORTH),part,1,true)),80,()->{
            var port=remote().port(NORTH);
            var tank=remote().fluidPort(NORTH);
            var inlet=provider().port(UP);
            boolean paid=cpu().pending()==N-done && part.equals(take(port,part,1,false));
            if (fill) {
                var dose=LiquidMeasure.fill(EMPTY,"Water");
                paid&=dose!=null && dose.amount()==1000 && FULL.equals(dose.result())
                    && tank.extract("Water",1000,false)==1000 && inlet.insert(dose.result(),false)==1;
            } else {
                var dose=LiquidMeasure.drain(FULL);
                paid&=dose!=null && dose.amount()==1000 && EMPTY.equals(dose.result())
                    && DUST.equals(take(port,DUST,1,false)) && inlet.insert(dose.result(),false)==1
                    && inlet.insert(RESULT,false)==1 && cpu().pending()==N-done-1;
            }
            if (!paid) {
                check(false,"unexpected shipment "+done+" fill="+fill+" ("+cpu().status()+")");
                return;
            }
            if (!fill && done==N-1) {
                test.when(()->cpu().reserved(RESULT)==0,90,this::verify);
                return;
            }
            if (!fill && done%25==0) check(cpu().reserved(EMPTY)==1 && cpu().reserved(RESULT)==done+1,
                "same bucket, "+(done+1)+" real outputs so far");
            test.later(1,()->cycle(fill ? done : done+1,!fill));
        });
    }
    void verify() {
        var port=feed().port(UP);
        int count=0;
        while (count<N) {
            var found=take(port,RESULT,N-count,false);
            if (ItemStack.isEmpty(found)) break;
            count+=found.getQuantity();
        }
        check(count==N && cpu().pending()==0 && EMPTY.equals(take(port,EMPTY,1,false))
            && ItemStack.isEmpty(port.extract(1,s->true,true)) && ItemStack.isEmpty(remote().port(NORTH).extract(1,s->true,true))
            && feed().fluidPort(UP).amount()==0 && remote().fluidPort(NORTH).amount()==0,
            "after 200 paid operations recover a single bucket and all "+count+" outputs");
    }
}
