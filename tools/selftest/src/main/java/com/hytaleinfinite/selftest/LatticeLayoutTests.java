package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeLayoutTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String msg) {test.expect(ok,"Lattice stock defaults • "+msg);}
    private Device at(int dx) {return Device.at(world,x+dx,y,z);}
    private void open(PretendPlayer p,int dx) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+dx,y,z)));
    }
    void run(boolean restart,Runnable done) {
        var p=new PretendPlayer(52);
        p.join();
        test.when(p::hasJoined,60*world.getTps(),()->{
            if (!test.expect(p.hasJoined(),"Lattice stock defaults • owner joined")) {done.run();return;}
            p.keepUp(true);
            test.later(2*world.getTps(),()->{
                if (restart) resume(p,done);
                else visit(p,done);
            });
        });
    }
    private void visit(PretendPlayer p,Runnable done) {
        var q=new PretendPlayer(53);
        q.join();
        String[] blocks={"Creative_Energy_Cell","Terminal","Crafting_Terminal","Wireless_Access_Point","Cell_Workbench"};
        for (int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],UP);
        test.when(()->q.hasJoined() && at(1)!=null && at(1).online() && at(3).online(),60*world.getTps(),()->{
            if (!test.expect(q.hasJoined(),"Lattice stock defaults • second visitor joined")) {done.run();return;}
            q.keepUp(true);
            for (var viewer:java.util.List.of(p,q)) viewer.stand(x+1.5,y+1,z+2.5);
            test.later(2*world.getTps(),()->configure(p,q,done));
        });
    }
    private boolean chosen(PretendPlayer p) {
        return p.text("SourceText").equals("Liquids") && p.text("TrafficText").contains("Craftable") && p.text("SortText").equals("Count -");
    }
    private boolean defaults(PretendPlayer p) {
        return p.text("SourceText").equals("Items") && p.text("TrafficText").contains("Both") && p.text("SortText").equals("Name +");
    }
    private void configure(PretendPlayer p,PretendPlayer q,Runnable done) {
        open(p,1);
        open(q,1);
        test.later(8,()->{
            check(defaults(p) && defaults(q),"two visitors start with personal settings "+p.text("SourceText"));
            p.click("Options");
            q.click("Options");
        });
        test.later(16,()->p.click("Scope"));
        test.later(22,()->p.click("Sort"));
        test.later(28,()->p.click("View"));
        test.later(34,()->p.click("Start"));
        test.later(40,()->p.click("Start"));
        test.later(46,()->{
            check(p.text("ScopeText").equals("This terminal") && p.text("StartText").equals("Liquids")
                && p.text("ViewText").equals("Craftable") && p.text("SortText").equals("Count -"),"scope and three choices "+p.text("ScopeText"));
            p.click("Save");
        });
        test.later(55,()->{
            check(chosen(p),"save and return with shared layout "+p.text("SourceText")+p.text("TrafficText")+p.text("SortText"));
            q.click("Save");
        });
        test.later(64,()->{
            check(q.text("Note").contains("changed"),"stale settings cannot overwrite newer choices "+q.text("Note"));
            q.dismiss();
            p.dismiss();
        });
        test.later(72,()->{
            open(q,1);
            open(p,2);
        });
        test.later(80,()->{
            check(chosen(q) && defaults(p),"shared at one terminal, isolated from another "+q.text("SourceText")+p.text("SourceText"));
            q.dismiss();
            p.dismiss();
            test.later(8,()->radio(p,done));
        });
    }
    void resume(PretendPlayer p,Runnable done) {
        p.stand(x+1.5,y+1,z+2.5);
        test.when(()->at(1)!=null && at(1).online() && at(3).online(),160,()->{
            open(p,1);
            test.later(8,()->{
                check(chosen(p),"persistent shared stock defaults");
                p.click("Options");
            });
            test.later(15,()->p.click("Scope"));
            test.later(21,()->p.click("Save"));
            test.later(30,()->{
                check(p.text("SortText").equals("Name +") && p.text("TrafficText").contains("Both"),
                    "remove local defaults");
                p.dismiss();
            });
            test.later(37,()->open(p,1));
            test.later(45,()->{
                check(defaults(p),"default start page on reopening");
                p.dismiss();
                test.later(8,()->oldRadio(p,done));
            });
        });
    }

    private void oldRadio(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var hot=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        bar.setItemStackForSlot(slot,ItemStack.EMPTY,false);
        if (!test.expect(Containers.move(at(4).bays(),(short)0,bar,slot,1)==1,"Lattice stock defaults • recover the wireless terminal")) {
            done.run(); return;
        }
        at(4).changed();
        p.open(Handheld.open(p.ref(),bar,slot));
        test.later(10,()->{
            check(p.text("SourceText").equals("All"),"wireless layout survives a server restart");
            p.click("Options");
        });
        test.later(18,()->p.click("Scope"));
        test.later(23,()->p.click("Save"));
        test.later(30,p::dismiss);
        test.later(36,()->p.open(Handheld.open(p.ref(),bar,slot)));
        test.later(43,()->{
            check(defaults(p),"wireless layout cleared without losing pairing "+p.text("SourceText"));
            p.click("Options");
        });
        test.later(50,()->p.click("Start"));
        test.later(56,()->p.click("Start"));
        test.later(62,()->p.click("Save"));
        test.later(70,()->{
            check(p.text("SourceText").equals("Liquids"),"private opening page");
            p.dismiss();
        });
        test.later(78,()->open(p,2));
        test.later(85,()->{
            check(p.text("SourceText").equals("Liquids"),"unconfigured wired terminals follow personal settings");
            p.click("Options");
        });
        test.later(92,()->p.click("Defaults"));
        test.later(98,()->p.click("Save"));
        test.later(106,()->{
            p.dismiss();
            var stock=new LatticeStockPageTests(test,world,x,y-7,z);
            test.later(7,()->stock.visit(p,done));
        });
    }
    private void radio(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var hot=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var original=Handheld.pair(at(3),ItemEnergy.with(new ItemStack("Lattice_Wireless_Terminal"),5000,5000));
        bar.setItemStackForSlot(slot,original,false);
        p.open(Handheld.open(p.ref(),bar,slot));
        test.later(8,()->p.click("Options"));
        test.later(18,()->p.click("Scope"));
        test.later(23,()->p.click("Start"));
        test.later(28,()->p.click("Start"));
        test.later(33,()->p.click("Start"));
        test.later(38,()->{
            check(p.text("ScopeText").equals("This wireless terminal"),"wireless defaults only for this device");
            long energy=ItemEnergy.get(bar.getItemStack(slot));
            p.click("Save");
            test.later(10,()->{
                var changed=bar.getItemStack(slot);
                check(p.text("SourceText").equals("All") && ItemEnergy.get(changed)==energy
                        && Handheld.link(world,changed,x+1.5,y+1,z+2.5)==at(3),"wireless layout retains link and energy "+p.text("SourceText")+" "+ItemEnergy.get(changed)+"/"+energy);
                p.dismiss();
                test.later(8,()->p.open(Handheld.open(p.ref(),bar,slot)));
                test.later(17,()->{
                    check(p.text("SourceText").equals("All"),"wireless layout survives reopening");
                    p.dismiss();
                    test.later(8,()->{
                        check(Containers.move(bar,slot,at(4).bays(),(short)0,1)==1,"store the tuned radio intact");
                        at(4).changed();
                        done.run();
                    });
                });
            });
        });
    }
}
