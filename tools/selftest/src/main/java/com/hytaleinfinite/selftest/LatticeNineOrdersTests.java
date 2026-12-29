package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Each request needs its own receipt, even when all nine use one farm. */
record LatticeNineOrdersTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack SAMPLE=new ItemStack("Lattice_Prism");
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private void put(int i,int k,String id) { test.place(x+i,y,z+k,"Lattice_"+id,UP); }
    private Device shelf() { return at(-1,4); }
    private Device farm() { return at(-1,12); }
    private Device input() { return at(-1,10); }
    private Device cpu(int i) { return at(1,i*2); }
    private int pending() {
        int n=0;
        for (int i=0;i<9;i++) n+=cpu(i).pending();
        return n;
    }
    private int stock() {
        int n=0;
        for (int i=0;i<9;i++) {
            var item=shelf().stockSlot(i).extract(99,SAMPLE::isStackableWith,true);
            if (!ItemStack.isEmpty(item)) n+=item.getQuantity();
        }
        return n;
    }
    private int extra() {
        var s=input().port(UP).extract(99,SAMPLE::isStackableWith,true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private void check(boolean ok,String name) {
        test.expect(ok,"Lattice nine • "+name+" pending "+pending()+" stocked "+stock()+" signal "+farm().signal()
            +" "+shelf().networkStatus());
    }
    void run(boolean resume) {
        if (resume) {
            test.later(50,this::restore);
            return;
        }
        for (int i=0;i<=16;i++) put(0,i,i==8 ? "Controller" : "Covered_Dense_Cable");
        for (int i=0;i<9;i++) put(1,i*2,"Crafting_Storage_1K");
        put(-1,4,"Interface");
        put(-1,6,"Drive");
        put(-1,8,"Creative_Energy_Cell");
        put(-1,10,"Interface");
        put(-1,12,"Level_Emitter");
        test.later(20,this::start);
    }
    private void start() {
        at(-1,6).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        at(-1,6).changed();
        for (var d:new Device[]{shelf(),farm()}) {
            d.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Crafting_Card"),false);
            d.changed();
        }
        farm().configure(WEST,SAMPLE,0,1);
        boolean ready=shelf().online();
        for (int i=0;i<9;i++) ready&=cpu(i).online() && shelf().requestStock(i,SAMPLE,false,1);
        check(ready,"one live controller and nine independent processors");
        test.when(()->pending()==9,140,()->test.later(12,
            ()->check(pending()==9 && stock()==0 && farm().signal()>0,"nine CPU orders reserved")));
    }
    private void restore() {
        check(pending()==9 && farm().signal()>0 && stock()==0,"nine orders restored");
        check(shelf().requestStock(4,null,false,0),"cancel the centre slot");
        test.later(18,()->{
            check(pending()==8 && input().port(UP).insert(SAMPLE.withQuantity(3),false)==3,"supply only three");
            test.later(20,this::interrupt);
        });
    }
    private void interrupt() {
        check(pending()==5 && stock()==3 && extra()==0 && farm().signal()>0,"three delivered and five outstanding");
        check(Blocks.place(world,x-1,y,z+8,"air",UP),"disconnect power");
        test.when(()->!shelf().online(),160,()->{
            check(!shelf().online() && pending()==5 && farm().signal()==0,"stop without losing requests");
            put(-1,8,"Creative_Energy_Cell");
            test.when(()->shelf().online() && farm().signal()>0,70,this::settle);
        });
    }
    private void settle() {
        check(pending()==5 && stock()==3 && farm().signal()>0 && input().port(UP).insert(SAMPLE.withQuantity(6),false)==6,
            "supply five and one extra after reattachment");
        test.later(26,()->{
            boolean exact=true;
            for (int i=0;i<9;i++) {
                var stack=shelf().stockSlot(i).extract(99,SAMPLE::isStackableWith,true);
                exact&=i==4 ? ItemStack.isEmpty(stack) : SAMPLE.equals(stack);
            }
            check(exact && pending()==0 && stock()==8 && extra()==1 && farm().signal()==0,"eight matched slots and one spare in the drive");
        });
    }
}
