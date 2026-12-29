package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** The quoted order has four bars and two buckets across two external batches. */
record LatticeOrderProgressTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"),BAR=new ItemStack("Ingredient_Bar_Copper");
    private static final short SLOT=0;
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice job progress • "+msg); }
    private Device cpu() { return at(5); }
    private boolean deliver(int items,int mb,boolean simulate) {
        return at(4).port(UP).insert(BAR.withQuantity(items),simulate)==items
            && at(4).fluidPort(UP).insert("Water",mb,simulate)==mb;
    }
    private boolean paid() {
        var box=ItemLookup.find(world,x+4,y,z+1,UP);
        return IRON.equals(box.extract(1,IRON::isStackableWith,false));
    }
    private boolean screen(String state,String text) {
        var monitor=Device.at(world,x+5,y+1,z);
        String mode=com.hytaleinfinite.api.world.Blocks.state(world,x+5,y+1,z);
        return test.expect(state.equals(mode) && text.equals(monitor.monitorCaption()),
            "Lattice job monitor • "+mode+"  "+monitor.monitorCaption()+" expected "+state+"  "+text);
    }
    private Device watcher(int offset) { return Device.at(world,x+offset,y,z-1); }
    private void openWatcher(PretendPlayer p,int offset) {
        p.stand(x+offset+.5,y+1,z-2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+offset,y,z-1)));
    }
    private void signals(String expected,String note) {
        var actual=new StringBuilder();
        for (int i=0;i<expected.length();i++) actual.append(watcher(i).signal()==15 ? '1' : '0');
        check(expected.contentEquals(actual),"demand "+note+" "+actual+" expected "+expected);
    }
    void build() {
        String[] rig={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider","Crafting_Storage_1K","Crafting_Terminal"};
        for (int i=0;i<rig.length;i++) test.place(x+i,y,z,"Lattice_"+rig[i],UP);
        for (int i=0;i<5;i++) test.place(x+i,y,z-1,"Lattice_Level_Emitter",UP);
        test.place(x+4,y,z+1,"Lattice_Sky_Stone_Chest",UP);
        test.place(x+5,y+1,z,"Lattice_Crafting_Monitor",UP);
        test.later(10,()->{
            for (int i=0;i<5;i++) {
                var d=watcher(i);
                d.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Crafting_Card"),false);
                d.configure(UP,i==1 ? new ItemStack("Infinite_Canister_Water") : i==2 ? null : BAR,0,0);
                d.watchIncoming(i<3);
            }
            at(4).configure(SOUTH,null,4,0); // Keep one explicit receipt in transit for this UI test.
            at(1).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            at(1).changed();
            test.when(()->at(6).online() && at(4).online(),80,this::start);
        });
    }
    private void start() {
        var terminal=at(3);
        terminal.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
        terminal.changed();
        check(Crafting.encodeProcess(terminal,List.of(IRON),List.of(BAR.withQuantity(2),Crafting.fluidSample("Water",1000))),
            "encode a mixed return");
        if (terminal.result().isEmpty()) return;
        var recipe=terminal.result().getItemStack(SLOT).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        check(Containers.move(terminal.result(),SLOT,at(4).bays(),SLOT,1)==1,"install the pattern");
        at(4).changed();
        check(at(2).port(UP).insert(IRON.withQuantity(2),false)==2 && Crafting.request(at(6),recipe,2).startsWith("Queued"),
            "start two batches");
        test.when(()->cpu().awaiting(BAR)==2,110,()->{
            check(paid() && deliver(1,500,true) && cpu().awaiting(BAR)==2 && cpu().reserved(BAR)==0,"preview advances nothing");
            check(deliver(1,500,false) && cpu().awaiting(BAR)==1 && cpu().reserved(BAR)==1,"one bar and half a bucket paid");
            test.later(16,()->screen("Work2","3   /   25%"));
        });
    }


    private void fluidFirst(Runnable done) {
        var terminal=at(3);
        terminal.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
        terminal.changed();
        var bucket=Crafting.fluidSample("Water",1000);
        check(Crafting.encodeProcess(terminal,List.of(IRON),List.of(bucket)),"encode water as the primary product");
        if (terminal.result().isEmpty()) { done.run(); return; }
        var recipe=terminal.result().getItemStack(SLOT).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        check(Containers.move(terminal.result(),SLOT,at(4).bays(),(short)1,1)==1,"install fluid pattern");
        at(4).changed();
        var tank=at(2).fluidPort(UP);
        check(tank.insert("Water",Integer.MAX_VALUE,false)>0,"no room for finished water");
        int full=tank.amount();
        check(Crafting.request(at(6),recipe,1).startsWith("Queued"),"queue water and wait for iron");
        test.later(20,()->{
            screen("Waiting","1000 mB");
            signals("00000","no delivery until iron arrives");
            check(at(2).port(UP).insert(IRON,false)==1,"supply missing bar");
            test.when(()->cpu().awaiting(bucket)==1000,90,()->{
                var inlet=at(4).fluidPort(UP);
                check(paid() && inlet.insert("Water",375,false)==375,"the machine returns part of the water");
                test.later(16,()->{
                    screen("Work3","625 mB   /   37%");
                    signals("01100","specific and blank liquid watchers");
                    check(inlet.insert("Water",625,false)==625,"the machine returns the rest");
                    test.later(16,()->{
                        screen("Returning","");
                        signals("00000","water held for storage is no longer outstanding");
                        check(cpu().reserved(bucket)==1000 && tank.extract("Water",1000,false)==1000,"free one bucket of space");
                        test.later(20,()->{
                            screen("Connected","");
                            check(cpu().reserved(bucket)==0 && tank.amount()==full,"release one bucket to the network");
                            done.run();
                        });
                    });
                });
            });
        });
    }

    void visit(PretendPlayer p,Runnable done) {
        signals("11111","restart, half of each material still due");
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        var saved=bag.getItemStack((short)0);
        bag.setItemStackForSlot((short)0,new ItemStack("Lattice_Memory_Card"),false);
        openWatcher(p,4);
        test.later(7,()->{
            check(p.text("TrafficText").equals("Whole job"),"default follows whole order");
            p.click("Mode");
        });
        test.later(15,()->{
            check(p.text("TrafficText").equals("This farm") && watcher(4).signal()==0,"targeted farm ignores other providers");
            p.click("Traffic");
        });
        test.later(25,()->{
            check(p.text("TrafficText").equals("Shared demand") && watcher(4).signal()==15,"shared demand sees another provider");
            p.click("Storage",0,false);
        });
        test.later(31,()->{
            check(p.text("Reply").equals("Settings saved"),"save shared supply settings");
            p.dismiss();
        });
        test.later(36,()->openWatcher(p,0));
        test.later(43,()->{
            check(p.text("TrafficText").equals("Waiting only"),"saved watcher restores waiting policy");
            p.click("Traffic");
        });
        test.later(50,()->p.click("Storage",0,true));
        test.later(58,()->{
            check(p.text("TrafficText").equals("Shared demand") && watcher(0).signal()==15,"memory copies the delivery policy");
            p.click("Mode");
        });
        test.later(68,()->{
            check(p.text("TrafficText").equals("Waiting only") && watcher(0).signal()==15,"return to passive monitoring");
            p.dismiss();
            bag.setItemStackForSlot((short)0,saved,false);
            test.later(4,()->visitCpu(p,done));
        });
    }

    private void visitCpu(PretendPlayer p,Runnable done) {
        check(cpu().pending()==2 && cpu().awaiting(BAR)==1 && cpu().reserved(BAR)==1,"restart keeps half the first receipt open");
        p.stand(x+5.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+5,y,z)));
        test.later(7,()->{
            screen("Work2","3   /   25%");
            var clock=p.text("CostMore");
            check(clock.startsWith("25%") && clock.contains("ETA ") && !clock.contains("—"),"progress survives restart "+clock);
            p.click("Traffic");
        });
        test.later(13,()->{
            check(p.text("ActionText").equals("Show in transit") && p.slots("Index").contains("1 "+IRON.getItemId())
                && p.slots("Index").contains("1 "+BAR.getItemId()),"held stock includes remaining input and partial return");
            p.click("Action");
        });
        test.later(19,()->{
            var rows=p.slots("Index");
            check(p.text("ActionText").equals("Show planned") && rows.contains("1 "+BAR.getItemId())
                && rows.stream().anyMatch(s->s.startsWith("500 ")) && !rows.contains("1 "+IRON.getItemId()),
                "in transit contains only the current receipt "+rows);
            p.click("Action");
        });
        test.later(25,()->{
            var rows=p.slots("Index");
            check(p.text("ActionText").equals("Show held stock") && rows.contains("2 "+BAR.getItemId())
                && rows.stream().anyMatch(s->s.startsWith("1000 ")),"planned excludes the current receipt "+rows);
            int i=rows.indexOf("2 "+BAR.getItemId());
            if (i>=0) p.click("Index",i,false);
        });
        test.later(32,()->{
            check(p.text("Reply").contains("Planned") && cpu().reserved(BAR)==1 && cpu().pending()==2,"forecast click cannot withdraw");
            check(deliver(1,500,false),"complete the first receipt");
            p.click("Traffic");
            test.when(()->cpu().pending()==1 && cpu().awaiting(BAR)==2,100,()->test.later(10,()->{
                check(p.text("CostMore").startsWith("50%") && paid(),"second batch advances to half "+p.text("CostMore"));
                screen("Work4","2   /   50%");
                check(at(4).port(UP).insert(BAR.withQuantity(2),false)==2,"pay only the bars in the second receipt");
                signals("01110","finish copper before the return port callback ends");
                test.later(12,()->{
                    signals("01110","copper delivered, water and the order still active");
                    check(at(4).fluidPort(UP).insert("Water",1000,false)==1000,"pay remaining water");
                    signals("00010","all delivery watchers release synchronously");
                });
                test.later(32,()->{
                    signals("00000","finished job releases all signals");
                    check(cpu().pending()==0 && !p.text("CostMore").contains("ETA")
                        && at(2).fluidPort(UP).amount()==2000
                        && BAR.withQuantity(4).equals(at(2).port(UP).extract(20,BAR::isStackableWith,true)),
                        "finish with exactly four bars and two buckets");
                    screen("Connected","");
                    p.dismiss();
                    test.later(4,()->fluidFirst(done));
                });
            }));
        });
    }
}
