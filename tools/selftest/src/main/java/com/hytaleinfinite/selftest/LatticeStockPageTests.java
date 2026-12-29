package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeStockPageTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String what) { test.expect(ok,"Lattice stock page • "+what); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private void open(PretendPlayer p,int dx) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+dx,y,z)));
    }
    void visit(PretendPlayer p,Runnable done) {
        test.place(x,y,z,"Lattice_Creative_Energy_Cell",UP);
        String[] other={"Terminal","Drive","Pattern_Terminal","Interface"};
        for (int i=0;i<other.length;i++) test.place(x+i+1,y,z,"Lattice_"+other[i],UP);
        p.stand(x+1.5,y+1,z+2.5);
        test.when(()->at(3)!=null && at(3).online(),120,()->prepare(p,done));
    }
    private void prepare(PretendPlayer p,Runnable done) {
        at(2).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        at(2).changed();
        test.later(8,()->selectRules(p,done));
    }
    private void selectRules(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.setItemStackForSlot((short)3,new ItemStack("Soil_Sand_Red",2),false);
        open(p,3);
        test.later(3,()->p.click("Tab0"));
        test.later(6,()->p.type("Search","Circuitry_Route_Resin_Soil_Sand"));
        test.later(12,()->p.click("Index",0,false));
        test.later(18,()->p.click("Mode"));
        test.later(24,()->p.click("Storage",3,false));
        test.later(30,()->p.click("Traffic"));
        test.later(36,()->{
            check(locked(p),"select resin with locked sand and stored Naphtha "+p.text("CostMore"));
            p.dismiss();
            test.later(8,()->verify(p,done));
        });
    }
    private boolean locked(PretendPlayer p) {
        return p.text("ModeText").equals("Locked materials") && p.text("TrafficText").equals("Stored liquid")
            && p.text("CostMore").contains("1000 mB Naphtha");
    }

    private void verify(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        open(p,1);
        test.later(6,()->p.click("Options"));
        test.later(15,()->p.click("Start"));
        test.later(21,()->p.click("Save"));
        test.later(29,p::dismiss);
        test.later(36,()->open(p,3));
        test.later(44,()->{
            check(p.text("SourceText").equals("Items"),"stock page above a saved draft");
            p.click("Storage",3,false);
        });
        test.later(51,()->{
            check(ItemStack.isEmpty(bag.getItemStack((short)3)) && p.slots("Index").contains("2 Soil_Sand_Red"),
                "locked ingredients never intercept stock deposits "+p.text("Reply"));
        });
        for (int i=1;i<=6;i++) test.later(51+6*i,()->p.click("Source"));
        test.later(95,()->{
            check(locked(p),"return to the saved selection "+p.text("SourceText")+" "+p.text("ViewText")+" "+p.text("TrafficText"));
            at(4).port(UP).insert(new ItemStack("Lattice_Blank_Pattern"),false);
            p.click("Action");
        });
        test.later(103,p::dismiss);
        test.later(110,()->open(p,3));
        test.later(118,()->{
            check(locked(p) && !at(3).result().isEmpty() && p.text("SourceText").equals("Recipes"),
                "active card takes precedence over opening page "+p.text("SourceText"));
            p.dismiss();
            test.later(8,done);
        });
    }
}
