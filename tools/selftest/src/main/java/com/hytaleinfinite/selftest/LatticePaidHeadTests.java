package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.component.ChunkSavingSystems;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.*;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticePaidHeadTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack PRISM=new ItemStack("Lattice_Prism"),BAR=new ItemStack("Ingredient_Bar_Copper"),
        FIBRE=new ItemStack("Lattice_Glass_Fibre");
    private boolean check(boolean ok,String what) {return test.expect(ok,"Lattice paid head • "+what);}
    private Device at(int i) {return Device.at(world,x+i,y,z);}
    private String recipe() {
        return MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && FIBRE.getItemId().equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
    }
    private int count(ItemStack key) {return CellContents.read(at(1).bays().getItemStack(SLOT)).count(key);}
    private String status() {
        return " CPU "+at(4).pending()+" "+at(4).status()+" head "+at(6).processingSteps()+" "+at(6).status()+
            " stock "+count(PRISM)+"/"+count(BAR)+"/"+count(FIBRE)+" power "+at(0).networkEnergy().getAmount();
    }
    void run(boolean again,Runnable done) {
        if (!again) {
            String[] parts={"Energy_Cell","Drive","Interface","Pattern_Terminal","Crafting_Storage_4K",
                "Pattern_Provider","Assembler","Crafting_Terminal"};
            for(int i=0;i<parts.length;i++) test.place(x+i,y,z,"Lattice_"+parts[i],UP);
        }
        test.later(32,()->{
            if (again) { restore(done); return; }
            at(1).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_4K"),false);
            at(1).changed();
            at(0).networkEnergy().insert(100000,false);
            test.when(()->at(6).online(),80,()->begin(done));
        });
    }
    private void begin(Runnable done) {
        at(3).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
        check(Crafting.encode(at(3),recipe()) && Containers.move(at(3).result(),SLOT,at(5).bays(),SLOT,1)==1,
            "install an ordinary pattern in an all-sides provider");
        at(5).changed();
        check(at(2).port(UP).insert(PRISM.withQuantity(2),false)==2 && at(2).port(UP).insert(BAR.withQuantity(2),false)==2
            && Crafting.request(at(7),recipe(),1).startsWith("Queued"),"reserve the first pair "+status());
        test.when(()->at(6).processingSteps()>=30,90,()->{
            at(0).networkEnergy().extract(Long.MAX_VALUE,false);
            check(at(6).processingSteps()==30 && at(4).reserved(BAR)==1 && at(4).reserved(PRISM)==1 && count(FIBRE)==0,
                "payment freezes after three pulses before any output "+status());
            test.later(24,()->{
                check(!at(6).online() && at(6).processingSteps()==30 && count(FIBRE)==0,"save a cold workshop "+status());
                done.run();
            });
        });
    }
    // The scale suite owns an empty world here. Put only the assembler
    // and the terminal in the far column, before any player loads the area.
    void split(Runnable done) {
        var ready=PeerWorld.prepare(world,x+6,y,z,()->true);
        test.when(ready::isDone,160,()->{
            if (!check(ready.isDone() && ready.join() && (x+6)%32==0,"wake the far side of a workshop")) {
                done.run();
                return;
            }
            run(false,()->unload(done));
        });
    }

    private void unload(Runnable done) {
        var chunks=world.getChunkStore();
        var store=chunks.getStore();
        var data=store.getResource(ChunkStore.SAVE_RESOURCE);
        var near=Blocks.sectionRef(world,x,y,z);
        var far=Blocks.sectionRef(world,x+6,y,z);
        var column=chunks.getChunkReference(ChunkUtil.indexChunkFromBlock(x+6,z));
        var machine=at(6);
        ChunkSavingSystems.saveChunk(column,data,true,store,world);
        var saved=data.waitForSavingChunks();
        test.when(saved::isDone,160,()->{
            if (!check(saved.isDone() && !saved.isCompletedExceptionally() && far!=near,
                    "saved only the independent machine column")) { done.run(); return; }
            chunks.removeSection(far,RemoveReason.UNLOAD);
            chunks.remove(column,RemoveReason.UNLOAD);
            test.when(()->at(0).networkEnergy().insert(100000,true)>=100000,80,()->{
                check(at(0).networkEnergy().insert(100000,false)==100000,"recharge the rebuilt near grid");
                test.later(32,()->isolated(near,far,machine,done));
            });
        });
    }

    private void isolated(Ref<ChunkStore> near,Ref<ChunkStore> far,Device machine,Runnable done) {
        check(!far.isValid() && near.isValid() && at(6)==null && Blocks.sectionRef(world,x+6,y,z)==null,
            "no loaded machine or section remains across the seam");
        check(at(4).online() && at(4).pending()==1 && at(4).reserved(PRISM)==1 && count(FIBRE)==0,
            "near processor alone keeps the order "+at(4).status()+" power "+at(0).networkEnergy().getAmount());
        at(0).networkEnergy().extract(Long.MAX_VALUE,false);
        var reload=PeerWorld.prepare(world,x+6,y,z,()->true);
        test.when(reload::isDone,120,()->{
            if (!check(reload.isDone() && reload.join() && at(6)!=null && at(6)!=machine,
                    "reload a different machine instance from the saved column")) {done.run(); return;}
            test.later(10,()->restore(done));
        });
    }

    private void restore(Runnable done) {
        check(!at(6).online() && at(6).processingSteps()==30 && at(4).reserved(BAR)==1 && at(4).pending()==1
            && count(FIBRE)==0,"reload retains the order and three paid pulses "+status());
        at(0).networkEnergy().insert(100000,false);
        test.when(()->at(4).pending()==0 && count(FIBRE)==4,120,()->{
            check(count(BAR)==1 && count(PRISM)==1 && count(FIBRE)==4 && at(6).processingSteps()==0,
                "one completed batch and the spare pair of ingredients "+status());
            check(Crafting.request(at(7),recipe(),1).startsWith("Queued"),"start a second batch");
            test.when(()->at(6).processingSteps()>=40,90,()->{
                check(at(6).processingSteps()==40 && Crafting.cancelJob(at(4)),"cancel after four pulses "+status());
                test.later(42,()->{
                    check(at(6).processingSteps()==0 && at(4).pending()==0 && count(PRISM)==1 && count(BAR)==1
                        && count(FIBRE)==4,"cancelled head returns no product "+status());
                    done.run();
                });
            });
        });
    }
}
