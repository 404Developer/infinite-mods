package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Monitor;
import org.joml.Vector3i;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Operate a full workshop in one chunk. The CPU, automatic chest order,
 * submerged rock former and water pump share the same controller. */
record LatticeWorkshopTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack CHEST=item("Sky_Stone_Chest");
    private static final ItemStack MAGMA=new ItemStack("Rock_Magma_Cooled");
    private static final String[] TERMS={"Crafting_Terminal","Terminal","Pattern_Access_Terminal","Pattern_Terminal"};
    private static ItemStack item(String name) { return new ItemStack("Lattice_"+name); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice workshop • "+msg); }
    private void put(int i,int j,int k,String kind) { test.place(x+i,y+j,z+k,"Lattice_"+kind,UP); }
    private void rock(int i,int j,int k) { test.place(x+i,y+j,z+k,"Rock_Stone",UP); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private Device cpu() { return at(0,1,0); }
    private Device encoder() { return at(6,0,1).part(NORTH); }
    private Device entry() { return at(7,1,1); }
    private Device fab(int n) { return at(8,2+n*3,5); }
    private Device emitter() { return at(5,1,10).part(DOWN); }
    private Device reactor() { return at(3,0,5); }
    private ItemPort box() { return ItemLookup.find(world,x+5,y,z+8,UP); }
    private int count(ItemPort port,ItemStack sample) {
        var stack=port.extract(99,sample::isStackableWith,true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }
    private int stored(ItemStack sample) { return count(entry().port(UP),sample); }
    private void fit(int i,int j,int k,Direction side,String part) {
        var hub=at(i,j,k);
        hub.bays().setItemStackForSlot((short)side.ordinal(),item(part),false);
        hub.changed();
    }
    private static ItemStack can(String liquid) { return FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),liquid); }

    void run(boolean resume,Runnable onWorkshopReady) {
        var ready=world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x,y,z);
        test.when(ready::isDone,150,()->{
            var ref=ready.getNow(null);
            if (!check(ref!=null,"load the upper workshop section")) return;
            ref.getStore().getComponent(ref,ChunkSection.getComponentType()).addKeepLoaded();
            new LatticeSurveyTests(test,world).run(resume);
            new LatticeChannelRuleTests(test,world,x+2,y+26,z+10).run(resume,()->{});
            // Leave the 16-cube admin work area empty for its later import.
            if (!resume) {
                new LatticeOrderProgressTests(test,world,x+1,y+23,z+19).build();
                new LatticeChestBufferTests(test,world,x+10,y+16,z+4).build();
            }
            new LatticeChestTransferTests(test,world,x+16,y+16,z+17).run(resume);
            new LatticeChestBusTests(test,world,x+11,y+23,z+19).run(resume);
            if (!resume) new LatticeForkStockTests(test,world,x-7,y+13,z+20).build();
            new LatticeFormTests(test,world,x+7,y+26,z+19).run(resume);
            new LatticeAmmoTests(test,world,x-7,y+26,z+20).run(resume);
            new LatticePigmentTests(test,world,x+9,y+24,z+7).run(resume);
            new LatticeOutletTests(test,world,x-8,y+11,z+14,false).run(resume);
            new LatticeOutletTests(test,world,x-8,y+11,z+19,true).run(resume);
            new LatticeNineOrdersTests(test,world,x-6,y+18,z+8).run(resume);
            new LatticeRegulatorTests(test,world,x-6,y+15,z+15).run(resume);
            new LatticeControllerTests(test,world,x-2,y+18,z+9).run(resume);
            onWorkshopReady.run();
            new LatticeGrowthLightsTests(test,world,x-5,y+5,z+15).run(resume);
            new LatticeAmethystTests(test,world,x+5,y+22,z+15).run(resume);
            new LatticeOreFarmTests(test,world,x-8,y+9,z+10).run(resume);
            new LatticePrismFarmTests(test,world,x+5,y+24,z+12).run(resume);
            new LatticeUpkeepTests(test,world,x+3,y+24,z+1).run(resume);
            new LatticeCellLimitsTests(test,world,x-6,y+7,z+1).run(resume);
            new LatticePowerWatchTests(test,world,x-6,y+10,z+1).run(resume);
            new LatticeOfflineTests(test,world,x-7,y+13,z+2).run(resume);
            new LatticeNodeTests(test,world,x-6,y+10,z+5).run(resume);
            new LatticeDispatchTests(test,world,x+4,y+14,z+2).run(resume);
            new LatticeCostTests(test,world,x+4,y+21,z+3).run(resume);
            new LatticeTransactionTests(test,world,x-6,y+20,z+1).run(resume);
            new LatticeMachineTransactionTests(test,world,x-7,y+17,z+2).run(resume);
            new LatticeRecoveryTests(test,world,x+1,y+1,z+22).run(resume);
            new LatticeDirectionTests(test,world,x+1,y+3,z+26).run(resume);
            new LatticeTiltTests(test,world,x+11,y+3,z+26).run(resume);
            new LatticeAssemblyCycleTests(test,world,x-8,y+8,z+26).run(resume);
            new LatticePairedTests(test,world,x-8,y+11,z+26).run(resume);
            new LatticePaceTests(test,world,x-8,y+14,z+26).run(resume);
            new LatticeBusBatchTests(test,world,x+3,y+24,z+26).run(resume);
            new LatticePowerFaceTests(test,world,x+18,y+16,z+26).run(resume);
            if (!resume) new LatticeWaterTests(test,world,x+19,y+14,z+8).run();
            new LatticeBuilderTests(test,world,x-3,y+20,z+1).run(resume);
            new LatticeResourceTests(test,world,x,y+24,z+1).run(resume);
            new LatticeKeyTests(test).run(resume);
            new LatticeCodecTests(test).run(resume);
            if (!resume) new LatticeWindowTests(test).run();
            if (!resume) new LatticeFrameTests(test).run();
            new LatticeServiceTests(test,world,x-7,y+24,z+1).run(resume);
            new LatticeLinkApiTests(test,world,x-7,y+26,z+1).run(resume);
            new LatticeConditionTests(test,world,x+13,y+15,z+6).run(resume);
            new LatticeHistoryTests(test,world,x+13,y+12,z+6).run(resume);
            new LatticeCapacitorTests(test,world,x+15,y+7,z+6).run(resume);
            new LatticeRankTests(test,world,x+16,y,z+1).run(resume);
            new LatticeOptionsTests(test,world,x-8,y,z+21).run(resume);
            new LatticeGearLoopTests(test,world,x-8,y,z+15).run(resume);
            new LatticeReusableTests(test,world,x+10,y,z+21).run(resume);
            new LatticeMultiRouteTests(test,world,x+10,y,z+14).run(resume);
            if (!resume) {
                build();
                test.later(8,this::wire);
            }
            test.later(24,()->test.when(()->cpu()!=null && cpu().online() && encoder()!=null && encoder().online()
                && fab(7).online() && at(1,1,5).part(DOWN).online(),75,()->runOrders(resume)));
        });
    }

    private void build() {
        for (int i=0;i<3;i++) for (int j=0;j<3;j++) for (int k=0;k<3;k++) {
            var part=j==0 ? "Crafting_Accelerator" : i==1 && j==1 && k==0 ? "Crafting_Monitor" :
                "Crafting_Storage_"+(j!=2 ? 64 : i==0 && k==0 ? 16 : i==2 && k==0 ? 4 : i==0 && k==2 ? 1 : 64)+"K";
            put(i,j,k,part);
        }
        for (int i=4;i<=5;i++) for (int j=0;j<2;j++) for (int k=4;k<=5;k++) put(i,j,k,"Controller");
        put(4,-1,4,"Creative_Energy_Cell");
        for (int i=3;i<=6;i++) put(i,0,1,"Smart_Cable");
        for (int k=2;k<=3;k++) put(4,0,k,"Smart_Dense_Cable");
        put(7,0,1,"Drive");
        put(7,1,1,"Interface");
        put(6,1,1,"Wireless_Access_Point");
        put(7,-1,0,"Cell_Workbench");
        for (int i=6;i<=8;i++) put(i,0,5,"Smart_Cable");
        for (int n=0;n<8;n++) {
            put(8,2+3*n,5,"Pattern_Provider");
            for (var side:Direction.ALL) put(8+side.dx,2+3*n+side.dy,5+side.dz,"Assembler");
        }

        put(3,0,5,"Pattern_Provider");
        put(2,0,5,"Smart_Cable");
        for (int i=1;i<=3;i++) put(i,1,5,"Smart_Cable");
        rock(1,-1,5);
        rock(0,0,5);
        put(1,0,4,"Formation_Plane");
        for (int i=1;i<=3;i++) put(i,-1,4,"Smart_Cable");
        rock(1,0,6);
        for (int k=6;k<=9;k++) put(4,0,k,"Smart_Dense_Cable");
        put(5,0,7,"Smart_Cable");
        put(5,0,8,"Sky_Stone_Chest");
        for (int k=9;k<=11;k++) for (int j=0;j<2;j++) put(5,j,k,"Smart_Cable");
        for (int i=4;i<=6;i++) {
            rock(i,-2,11);
            rock(i,-1,10);
            rock(i,-1,12);
        }
        rock(3,-1,11);
        rock(7,-1,11);
    }

    private void wire() {
        for (int i=0;i<4;i++) fit(i+3,0,1,NORTH,TERMS[i]);
        var drive=at(7,0,1);
        for (short n=0;n<4;n++) drive.bays().setItemStackForSlot(n,item(n<2 ? "Item_Cell_64K" : "Fluid_Cell_64K"),false);
        var bench=at(7,-1,0);
        for (short n=4;n<6;n++) {
            bench.bays().setItemStackForSlot(ZERO,item("Creative_Cell"),false);
            bench.configure(DOWN,n==4 ? item("Prism_Dust") : can("Lava"),0,0);
            check(CellWorkbench.apply(bench).endsWith("filters saved")
                && Containers.move(bench.bays(),ZERO,drive.bays(),n,1)==1,"program creative supply "+n);
        }
        bench.changed();
        drive.changed();
        encoder().bays().setItemStackForSlot(ZERO,item("Blank_Pattern").withQuantity(64),false);
        encoder().changed();
        reactor().configure(WEST,null,0,0);
        var lava=at(1,0,4);
        lava.configure(SOUTH,can("Lava").withMetadata("LatticeFluidKey",Codec.STRING,"Lava"),0,0);
        lava.access(2,false);
        fit(2,0,5,EAST,"Interface");
        fit(2,0,5,WEST,"Formation_Plane");
        fit(1,1,5,DOWN,"Annihilation_Plane");
        fit(2,1,5,DOWN,"Power_Fibre");
        fit(3,1,5,DOWN,"Storage_Bus");
        fit(3,1,5,EAST,"Power_Fibre");
        var water=can("Water");
        var sample=water.withMetadata("LatticeFluidKey",Codec.STRING,"Water");
        at(2,0,5).part(WEST).configure(WEST,sample,0,0);
        at(1,1,5).part(DOWN).configure(DOWN,MAGMA,0,0);
        at(3,1,5).part(DOWN).configure(DOWN,MAGMA,0,0);
        fit(5,0,7,SOUTH,"Export_Bus");
        var bus=at(5,0,7).part(SOUTH);
        bus.card().setItemStackForSlot(ZERO,item("Crafting_Card"),false);
        bus.configure(SOUTH,CHEST,0,0);
        fit(5,0,9,SOUTH,"Power_Fibre");
        fit(5,0,10,NORTH,"Toggle_Bus");
        fit(5,1,10,DOWN,"Level_Emitter");
        fit(5,1,10,SOUTH,"Interface");
        fit(5,1,11,NORTH,"Storage_Bus");
        fit(5,0,11,DOWN,"Annihilation_Plane");
        at(5,1,11).part(NORTH).configure(NORTH,sample,0,0);
        at(5,0,11).part(DOWN).configure(DOWN,sample,0,0);
        emitter().card().setItemStackForSlot(ZERO,item("Crafting_Card"),false);
        emitter().configure(DOWN,water,0,1);
        for (int i=4;i<=6;i++) Fluids.set(world,x+i,y-1,z+11,"Water_Source",9);
    }

    private String recipe(String name) {
        return MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && ("Lattice_"+name).equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_")
            && (!name.equals("Phase_Pickaxe") || MachineRecipes.ingredients(r).stream()
                .anyMatch(q->"Lattice_Prism_Pickaxe".equals(q.getItemId())))).findFirst().orElseThrow().getId();
    }

    private String program(Device target,String name) {
        if (name==null) {
            if (!Crafting.encodeProcess(encoder(),List.of(Crafting.fluidSample("Water",1000)),List.of(MAGMA))) return "";
        } else if (!Crafting.encode(encoder(),recipe(name))) return "";
        var pattern=encoder().result().getItemStack(ZERO);
        var id=pattern.getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (!check(Containers.move(encoder().result(),ZERO,target.bays(),ZERO,1)==1,
            pattern.getItemId()+" for "+(name==null ? "cooled magma" : name))) return "";
        target.changed();
        encoder().changed();
        return id;
    }

    private String report() {
        return " ("+cpu().status()+", "+reactor().status()+", "+emitter().status()+", "
            +at(5,0,11).part(DOWN).status()+", "+at(2,0,5).part(WEST).status()+", "
            +at(1,1,5).part(DOWN).status()+", "+Blocks.type(world,x+1,y,z+5).getId()+")";
    }
    private void runOrders(boolean resume) {
        int providers=0,assemblers=0;
        for (int n=0;n<8;n++) {
            if (fab(n).online()) providers++;
            for (var side:Direction.ALL) if (at(8+side.dx,2+n*3+side.dy,5+side.dz).online()) assemblers++;
        }
        check(cpu().online() && cpu().craftingMemory()==917*1024 && cpu().craftingThreads()==10,
            "a solid CPU reports 917 KiB and ten threads ("+cpu().craftingMemory()+", "+cpu().networkStatus()+")");
        check(providers==8 && assemblers==48 && at(8,0,5).channelLoad()==8,
            "eight channels run "+providers+" providers with "+assemblers+" adjacent assemblers, load "+at(8,0,5).channelLoad());
        check(at(3,0,1).part(NORTH).online() && at(4,0,1).part(NORTH).online() && at(5,0,1).part(NORTH).online()
            && at(6,1,1).online() && entry().online(),"four terminals, wireless access and the storage interface share the main trunk");
        if (!check(encoder().online() && emitter().online() && at(2,0,5).part(WEST).online()
            && at(1,1,5).part(DOWN).online(),"isolated pour and collection circuits powered by the controller"+report())) return;
        if (resume) { inventory();return; }
        var port=entry().port(UP);
        check(entry().fluidPort(UP).extract("Water",1000,true)==0 && emitter().signal()==0
            && entry().fluidPort(UP).extract("Lava",1000,true)==1000 && stored(item("Prism_Dust"))>0,"two infinite supplies and a dormant water pump");
        program(fab(0),"Sky_Stone_Chest");
        var cut=program(fab(1),"Prism_Block_Slab");
        var refit=program(fab(2),"Phase_Pickaxe");
        var cooling=program(reactor(),null);
        check(port.insert(item("Sky_Stone").withQuantity(8),false)==8 && port.insert(item("Prism_Block").withQuantity(3),false)==3
            && port.insert(item("Prism_Pickaxe"),false)==1 && port.insert(item("Phase_Crystal").withQuantity(3),false)==3
            && port.insert(item("Phase_Template"),false)==1,"stock automatic chest, cutting and refit ingredients");
        test.when(()->count(box(),CHEST)==1 && cpu().pending()==0,90,()->{
            if (!check(count(box(),CHEST)==1 && stored(CHEST)==0 && stored(item("Sky_Stone"))==0,
                "crafting card delivers one chest to its destination"+report())) return;
            order(cut,3,()->order(refit,1,()->cool(cooling)));
        });
    }

    private void order(String key,int batches,Runnable next) {
        var result=Crafting.request(at(3,0,1).part(NORTH),key,batches);
        if (!check(result.startsWith("Queued"),"request "+batches+" x "+key+"  ["+result+"]")) return;
        test.when(()->cpu().pending()==0,90,()->{
            if (check(cpu().pending()==0,"finished "+key+report())) next.run();
        });
    }
    private void cool(String key) {
        if (!check(primed(),"a second Formation Plane automatically draws a bucket of lava")) return;
        order(key,1,()->test.later(18,()->{
            if (check(stored(MAGMA)==1 && primed() && spring() && emitter().signal()==0
                && entry().fluidPort(UP).extract("Water",4000,true)==0,"one cooled block, reset basin, intact spring and pump off "+stored(MAGMA)
                    +" magma, "+entry().fluidPort(UP).extract("Water",4000,true)+" mB, spring "+spring()+report()))
                order(key,1,()->test.later(18,this::inventory));
        }));
    }
    private boolean spring() { return Fluids.renewableWater(world,x+5,y-1,z+11); }
    private boolean primed() {
        var lava=Fluids.fluid(world,x+1,y,z+5);
        return lava!=null && lava.getId().equals("Lava_Source");
    }
    void visit(PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var storage=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        storage.clear();
        player.stand(x+4.5,y+1,z-.5);
        if (!check(Monitor.use(player.ref(),world,new Vector3i(x+4,y,z+1),NORTH,false),"open the mounted stock terminal")) {
            done.run();
            return;
        }
        test.later(5,()->player.type("Search","Lattice_Prism_Dust"));
        test.later(12,()->{
            check(player.seen().contains("#Counts") && player.seen().contains("#Count0") && player.text("Count0").equals("2.1G")
                && player.slots("Index").getFirst().equals("1 Lattice_Prism_Dust"),
                "2,147,483,647 dust fits a single slot ("+player.text("Count0")+")");
            player.click("Index",0,true);
        });
        test.later(18,()->{
            check(Containers.stacks(storage).contains(item("Prism_Dust")) && player.text("Count0").equals("2.1G"),
                "take one real dust via the compact row");
            player.type("Search","Rock_Magma_Cooled");
        });
        test.later(25,()->{
            check(!player.seen().contains("#Counts") && !player.seen().contains("#Count0")
                && player.slots("Index").getFirst().equals("2 Rock_Magma_Cooled"),"a short result clears the old count");
            player.type("Search","");
        });
        test.later(31,()->player.click("Source"));
        test.later(37,()->player.click("Source"));
        test.later(43,()->{
            var slot=player.slots("Index").indexOf("2 Lattice_Prism_Block_Slab");
            check(slot>=0,"select the cutting pattern "+player.text("SourceText"));
            if (slot>=0) player.click("Index",slot,false);
        });
        test.later(48,()->player.type("Amount","8191 items"));
        test.later(53,()->player.click("Set"));
        test.later(58,()->player.click("Traffic"));
        test.later(63,()->{
            check(player.text("FaceText").equals("Fit stock") && player.text("SourceText").equals("Missing"),
                "round 8191 slabs to 4096 batches and offer a smaller order");
            player.click("Face");
        });
        test.later(68,()->{
            check(player.text("CostMore").contains("4096 batches") && player.text("Reply").contains("No smaller"),
                "zero affordable batches leave the original shortage visible");
            var blocks=item("Prism_Block");
            check(entry().port(UP).insert(blocks.withQuantity(547),false)==547,"supply exactly 547 blocks");
            player.click("Face");
        });
        test.later(74,()->{
            int recovered=0;
            while (recovered<547) {
                var stack=entry().port(UP).extract(547-recovered,item("Prism_Block")::isStackableWith,false);
                if (ItemStack.isEmpty(stack)) break;
                recovered+=stack.getQuantity();
            }
            check(player.text("CostMore").contains("547 batches") && player.text("SourceText").equals("Use")
                && player.slots("Index").contains("547 Lattice_Prism_Block") && cpu().pending()==0
                && recovered==547 && stored(item("Prism_Block"))==0,
                "fit the newly affordable 547 of 4096 without payment ("+player.text("CostMore")+")");
            player.dismiss();
            Runnable shared=()->new LatticeForkStockTests(test,world,x-7,y+13,z+20).visit(player,done);
            Runnable report=()->new LatticeControllerPanelTests(test,world,x-8,y+8,z+21).visit(player,shared);
            Runnable cistern=()->new LatticeTankTests(test,world,x+10,y+23,z+3).visit(player,report);
            Runnable anchors=()->new LatticeKnifeTests(test).visit(player,cistern);
            Runnable exchanges=()->new LatticeCellConversionTests(test,world,x+18,y+11,z+26).visit(player,anchors);
            Runnable handCharger=()->new LatticeHandChargeTests(test,world,x+18,y+19,z+26).visit(player,exchanges);
            Runnable catalogue=()->new LatticeFilterCatalogueTests(test,world,x+3,y+22,z+26).visit(player,handCharger);
            test.later(4,()->new LatticeOptionsTests(test,world,x-8,y,z+21).visit(player,
                ()->new LatticeHistoryTests(test,world,x+13,y+12,z+6).visit(player,
                    ()->new LatticePaletteTests(test).visit(player,
                        ()->new LatticeCpuRefitTests(test,world,x-6,y+2,z+2).visit(player,
                            ()->new LatticeEntropyTests(test,world,x-3,y+15,z+2).visit(player,
                                ()->new LatticePinTests(test,world,x+4,y+19,z+2).visit(player,
                                    ()->new LatticeCardTests(test,world,x+1,y,z+25).visit(player,
                                        ()->new LatticeCostTests(test,world,x+4,y+21,z+3).visit(player,
                                            ()->new LatticeWrenchTests(test,world,x+14,y+3,z+26).visit(player,catalogue))))))))));
        });
    }

    private void inventory() {
        check(stored(item("Prism_Block_Slab"))==6 && stored(item("Phase_Pickaxe"))==1
            && stored(item("Prism_Block"))==0 && stored(item("Prism_Pickaxe"))==0 && count(box(),CHEST)==1,
            "six slabs, one refit, one exported chest");
        check(stored(MAGMA)==2 && cpu().pending()==0 && emitter().signal()==0 && primed() && spring()
            && entry().fluidPort(UP).extract("Water",2000,true)==0,"two cooled blocks, reset basin, pump off "+stored(MAGMA)+" magma, "
            +entry().fluidPort(UP).extract("Water",4000,true)+" mB excess, "+emitter().signal()+" high"+report());
    }
}
