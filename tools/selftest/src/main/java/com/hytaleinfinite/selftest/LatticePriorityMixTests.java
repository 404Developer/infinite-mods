package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticePriorityMixTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"),COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final short ZERO=0;
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private int stock(int drive,ItemStack key) { return CellContents.read(at(drive).bays().getItemStack(ZERO)).count(key); }
    private int chest() {
        var offered=ItemLookup.find(world,x+4,y,z+1,UP).extract(100,IRON::isStackableWith,true);
        return amount(offered);
    }
    private static int amount(ItemStack item) { return ItemStack.isEmpty(item) ? 0 : item.getQuantity(); }
    private void check(boolean ok,String text) { test.expect(ok,"Lattice tiers • "+text); }
    private String counts() { return " "+stock(1,IRON)+" / "+chest()+" / "+stock(3,IRON); }
    void visit(Runnable done) {
        var types=new String[]{"Creative_Energy_Cell","Drive","Interface","Drive","Storage_Bus","Smart_Cable"};
        for(int i=0;i<types.length;i++) test.place(x+i,y,z,"Lattice_"+types[i],UP);
        test.place(x+4,y,z+1,"Lattice_Sky_Stone_Chest",UP);
        test.place(x+5,y,z+1,"Lattice_Storage_Bus",UP);
        test.place(x,y,z+2,"Lattice_Cell_Workbench",UP);
        test.later(12,()->{
            var bench=Device.at(world,x,y,z+2);
            bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
            for (var key:new ItemStack[]{IRON,COPPER}) {
                bench.configure(UP,key,0,0);
                check(CellWorkbench.apply(bench).endsWith("filters saved"),"partition "+key.getItemId());
            }
            bench.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Equal_Distribution_Card"),false);
            check(CellWorkbench.apply(bench).equals("Upgrade installed") && Containers.move(bench.bays(),ZERO,at(1).bays(),ZERO,1)==1,
                "install Equal Distribution and mount the cartridge");
            at(3).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(1).priority(8);
            at(3).priority(0);
            at(4).configure(SOUTH,IRON,0,0);
            at(4).priority(0);
            var second=Device.at(world,x+5,y,z+1);
            second.configure(WEST,IRON,0,0);
            second.priority(-7);
            test.when(()->at(2).online() && at(4).online(),50,()->exercise(done));
        });
    }
    private void exercise(Runnable done) {
        var bank=at(2).port(UP);
        check(bank.insert(IRON.withQuantity(4042),true)==4042 && stock(1,IRON)==0 && chest()==0 && stock(3,IRON)==0,
            "simulate split without changing stock");
        check(bank.insert(IRON.withQuantity(4042),false)==4042 && stock(1,IRON)==4032 && chest()==10 && stock(3,IRON)==0,
            "matching chest ahead of empty unfiltered cell on a tie"+counts());
        check(bank.insert(COPPER.withQuantity(4039),false)==4039 && stock(1,COPPER)==4032 && stock(3,COPPER)==7,
            "second share stops at 4032 and the rejected seven use the other cell");
        at(4).priority(-6);
        at(3).priority(-5);
        check(bank.insert(IRON.withQuantity(4),false)==4 && stock(3,IRON)==4 && chest()==10,
            "higher priority ahead of preference"+counts());
        at(4).priority(0);
        var offer=bank.extract(20,IRON::isStackableWith,true);
        check(amount(offer)==20 && stock(1,IRON)==4032 && chest()==10 && stock(3,IRON)==4,
            "preview reaches all three tiers without spending, got "+amount(offer)+counts());
        var result=bank.extract(20,IRON::isStackableWith,false);
        check(amount(result)==20 && stock(1,IRON)==4026 && chest()==0 && stock(3,IRON)==0 && stock(3,COPPER)==7,
            "one request spans four loose, ten chest and six partitioned bars, got "+amount(result)+counts());
        var tagged=IRON.withMetadata("LatticeLot",new org.bson.BsonString("unmixed"));
        at(4).configure(SOUTH,null,0,0);
        var second=Device.at(world,x+5,y,z+1);
        second.configure(WEST,null,0,0);
        check(second.online() && ItemLookup.find(world,x+4,y,z+1,UP).insert(tagged.withQuantity(3),false)==3
            && amount(bank.extract(16,tagged::isStackableWith,true))==3,"two buses see the same three tagged bars only once");
        var receipt=bank.extract(16,tagged::isStackableWith,false);
        check(tagged.withQuantity(3).equals(receipt) && ItemStack.isEmpty(bank.extract(16,tagged::isStackableWith,true))
            && stock(1,IRON)==4026,"a partial stack never borrows from an untagged lot");
        for(int i=0;i<6;i++) Blocks.place(world,x+i,y,z,"air",UP);
        Blocks.place(world,x+4,y,z+1,"air",UP);
        Blocks.place(world,x+5,y,z+1,"air",UP);
        Blocks.place(world,x,y,z+2,"air",UP);
        done.run();
    }
}
