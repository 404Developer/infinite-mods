package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Monitor;
import org.joml.Vector3i;

record LatticeMonitorTests(SelfTest test,World world,int x,int y,int z) {
    private static final String PRISM="Lattice_Prism", CYAN="Ingredient_Crystal_Cyan", BLUE="Ingredient_Crystal_Blue";
    private boolean check(boolean ok,String note) { return test.expect(ok,"Lattice monitor • "+note); }
    private Device display() { return Device.at(world,x,y,z); }
    private Device outlet() { return Device.at(world,x,y-1,z); }
    private int count(String id) {
        var found=outlet().port(Direction.UP).extract(99,s->s.getItemId().equals(id),true);
        return ItemStack.isEmpty(found) ? 0 : found.getQuantity();
    }
    private boolean use(PretendPlayer p,boolean settings) {
        return Monitor.use(p.ref(),world,new Vector3i(x,y,z),null,settings);
    }

    void visit(PretendPlayer p,Runnable done) {
        if (!check(Blocks.place(world,x,y,z,"Lattice_Conversion_Monitor",Direction.UP),"install next to an active processor")) { done.run(); return; }
        p.stand(x+.5,y,z+1.5);
        var ref=p.ref().getReference();
        var hand=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var inv=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        var bar=hand.getInventory();
        short slot=hand.getActiveSlot();
        bar.clear();
        inv.clear();
        test.when(()->display()!=null && display().online(),80,()->{
            if (!check(display()!=null && display().online() && count(PRISM)==11,"existing inventory is in range")) { done.run(); return; }
            var sample=new ItemStack(PRISM,2);
            bar.setItemStackForSlot(slot,sample,false);
            check(use(p,false) && !p.hasPage() && sample.equals(bar.getItemStack(slot)),"first use sets the sample for free");
            check(use(p,false) && !p.hasPage() && count(PRISM)==13 && ItemStack.isEmpty(bar.getItemStack(slot)),"held stack goes straight into storage");
            check(use(p,false) && !p.hasPage() && count(PRISM)==0,"empty hand withdraws one stack without a page");
            inv.setItemStackForSlot((short)8,new ItemStack(PRISM,3),false);
            inv.setItemStackForSlot((short)9,new ItemStack(BLUE),false);
            use(p,true);
            test.later(5,()->p.click("Traffic"));
            test.later(9,()->{
                check(p.text("TrafficText").equals("Unlock sample"),"lock the displayed key");
                p.click("Action");
            });
            test.later(14,()->{
                check(count(PRISM)==16 && count(BLUE)==0 && !ItemStack.isEmpty(inv.getItemStack((short)9)),
                    "bulk storage takes every matching stack and leaves other items alone");
                p.dismiss();
                test.later(5,()->{
                    use(p,false);
                    bar.clear();
                    check(count(PRISM)==0 && use(p,false) && p.hasPage(),"no stored product opens the order page");
                    test.when(()->display().monitorCaption().equals("Craft"),world.getTps(),()->{
                        check(display().monitorCaption().equals("Craft"),"empty craftable sample reads Craft ("+display().monitorCaption()+")");
                        order(p,done);
                    });
                });
            });
        });
    }

    private void order(PretendPlayer p,Runnable done) {
        test.later(5,()->{
            check(p.text("ActionText").equals("Request batches") && p.slots("Index").contains("4 "+PRISM),
                "offer just the matching four-prism pattern");
            outlet().port(Direction.NORTH).insert(new ItemStack(CYAN,2),false);
            outlet().port(Direction.NORTH).insert(new ItemStack(BLUE,2),false);
            p.click("Plus");
        });
        test.later(10,()->{
            check(p.hasPage() && p.text("Value").contains("2 batches"),"set two batches on the active order page ("+p.text("Value")+")");
            p.click("Action");
        });
        test.later(14,()->{
            check(p.text("Reply").startsWith("Queued"),"order two batches at the display ("+p.text("Reply")+")");
            p.dismiss();
            test.when(()->count(PRISM)==8,100,()->{
                check(count(PRISM)==8 && count(BLUE)==0 && count(CYAN)==0,"the processor delivers eight real prisms");
                var recipe=Crafting.craftable(display()).keySet().stream().findFirst().orElse("");
                display().eject(false);
                display().configure(Direction.UP,new ItemStack(LiquidMeasure.WATER),0,1);
                check(!Crafting.request(display(),recipe,1).startsWith("Queued"),"a changed sample rejects a stale order");
                var ref=p.ref().getReference();
                var hand=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
                short slot=hand.getActiveSlot();
                var bar=hand.getInventory();
                bar.setItemStackForSlot(slot,new ItemStack(LiquidMeasure.WATER),false);
                var liquid=outlet().fluidPort(Direction.UP);
                check(use(p,false) && liquid.amount()==1000 && bar.getItemStack(slot).getItemId().equals(LiquidMeasure.BUCKET),
                    "pour a native bucket at the display");
                check(use(p,false) && liquid.amount()==0 && bar.getItemStack(slot).getItemId().equals(LiquidMeasure.WATER),
                    "collect a native bucket at the display");
                done.run();
            });
        });
    }
}
