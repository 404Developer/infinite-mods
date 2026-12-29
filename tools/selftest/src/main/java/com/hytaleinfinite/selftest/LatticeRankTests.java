package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** Fifty independent suppliers with 25 priority levels. The small process
 * below checks pricing with no stock, complete stock, then partial lots. */
record LatticeRankTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack A=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack B=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack C=new ItemStack("Lattice_Prism");
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold");
    private static final short ZERO=0;
    private Device at(int dx,int dy,int dz) { return Device.at(world,x+dx,y+dy,z+dz); }
    private Device source(int i) { return at(i%2==0 ? -2 : 2,i/2,0); }
    private Device emitter(int i) { return at(-2,20+i,1); }
    private Device terminal() { return at(0,0,1); }
    private Device cpu() { return at(0,0,2); }
    private ItemPort stock() { return at(0,0,4).port(UP); }
    private Device provider() { return at(0,0,5); }
    private ItemPort machine() { return ItemLookup.find(world,x+1,y,z+5,WEST); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice rank • "+msg); }

    void run(boolean resume) {
        if (!resume) {
            String[] blocks={"Controller","Pattern_Terminal","Crafting_Storage_64K","Drive","Interface","Pattern_Provider","Sky_Stone_Chest"};
            for (int i=0;i<blocks.length;i++) test.place(x+(i==6 ? 1 : 0),y,z+Math.min(i,5),"Lattice_"+blocks[i],UP);
            test.place(x,y,z-1,"Lattice_Creative_Energy_Cell",UP);
            for (int dy=0;dy<25;dy++) for (int dir:List.of(-1,1)) {
                test.place(x+dir,y+dy,z,"Lattice_Smart_Dense_Cable",UP);
                test.place(x+2*dir,y+dy,z,"Lattice_Pattern_Provider",UP);
            }
            for (int i=0;i<3;i++) test.place(x-2,y+20+i,z+1,"Lattice_Level_Emitter",UP);
            test.later(7,()->{
                at(0,0,3).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_16K"),false);
                at(0,0,3).changed();
                terminal().bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",56),false);
                terminal().changed();
                provider().configure(EAST,null,0,0);
            });
        }
        test.later(18,()->test.when(()->source(49)!=null && source(49).online() && terminal().online(),75,()->{
            if (resume) remove();
            else install();
        }));
    }
    private String add(Device device,int index,ItemStack in,ItemStack out) {
        if (!Crafting.encodeProcess(terminal(),List.of(in),List.of(out))) return "";
        var id=terminal().result().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (Containers.move(terminal().result(),ZERO,device.bays(),(short)index,1)!=1) return "";
        terminal().changed();
        device.changed();
        return id;
    }
    private String id(int i) {
        return source(i).bays().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
    }
    private void install() {
        check(Crafting.ordersFor(terminal(),C).isEmpty() && !Crafting.canEmit(terminal(),GOLD)
            && Crafting.craftable(terminal()).isEmpty(),"empty providers have no outputs or emission");
        for (int i=0;i<50;i++) {
            var d=source(i);
            d.priority(i/2-12);
            String key=add(d,0,A.withMetadata("Serial",Codec.INTEGER,i),C);
            var patterns=Crafting.ordersFor(terminal(),C.withQuantity(3));
            if (!d.online() || key.isEmpty() || patterns.size()!=i+1 || !patterns.getFirst().equals(key)
                    && (i%2==0 || !patterns.getFirst().equals(id(i-1)))) {
                check(false,"install at position "+i+", listed "+patterns.size()+", "+d.status());
                return;
            }
        }
        check(Crafting.craftable(terminal()).size()==50,"fifty independent suppliers, 25 tied priority levels including negatives");
    }
    private void remove() {
        var patterns=Crafting.craftable(terminal());
        var ranks=new java.util.HashMap<String,Integer>();
        for (int i=0;i<50;i++) ranks.put(id(i),i/2-12);
        int last=13;
        for (String key:patterns.keySet()) {
            var priority=ranks.get(key);
            if (priority==null || priority>last) { check(false,"order after reboot"); return; }
            last=priority;
        }
        if (!check(patterns.size()==50 && last==-12,"restore all priorities from +12 to -12")) return;
        for (int i=0;i<50;i++) {
            String key=id(i);
            source(i).bays().clear();
            source(i).changed();
            var left=Crafting.ordersFor(terminal(),C);
            if (left.size()!=49-i || left.contains(key)) {
                check(false,"remove provider "+i);
                return;
            }
        }
        check(Crafting.craftable(terminal()).isEmpty(),"each removal retires only its own offer");
        var duplicate=add(source(0),0,B,C);
        if (!check(!duplicate.isEmpty() && duplicate.equals(add(source(1),0,B,C)) && duplicate.equals(add(source(2),0,B,C))
            && Crafting.craftable(terminal()).size()==1,"one recipe from three providers")) return;
        for (int i=0;i<3;i++) {
            emitter(i).card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
            emitter(i).configure(UP,GOLD,0,1);
        }
        check(Crafting.ordersFor(terminal(),C).equals(List.of(duplicate))
            && Crafting.ordersFor(terminal(),GOLD).size()==3 && Crafting.canEmit(terminal(),GOLD)
            && !Crafting.canEmit(terminal(),C) && !Crafting.canEmit(terminal(),GOLD.withMetadata("Serial",Codec.INTEGER,1)),
            "three emitters offer gold and three ordinary suppliers share one prism order");
        var routes=Crafting.localSources(terminal(),duplicate);
        if (!check(routes.size()==3 && routes.getFirst().priority()==-11,"all three sources in priority order")) return;
        var old=routes.iterator();
        old.next();
        for (int i=0;i<3;i++) {
            source(i).bays().clear();
            source(i).changed();
            emitter(i).card().clear();
            emitter(i).changed();
            check(Crafting.localSources(terminal(),duplicate).size()==2-i && Crafting.craftable(terminal()).containsKey(duplicate)==(i<2)
                && Crafting.canEmit(terminal(),GOLD)==(i<2) && Crafting.ordersFor(terminal(),GOLD).size()==2-i,
                "remove duplicate "+(i+1)+" without invalidating the other routes");
        }
        check(Crafting.craftable(terminal()).isEmpty() && Crafting.ordersFor(terminal(),C).isEmpty()
            && Crafting.localSources(terminal(),duplicate).isEmpty() && !Crafting.canEmit(terminal(),GOLD),
            "last removal retires orders, sources and emission");
        check(old.next()!=null && old.next()!=null && !old.hasNext()
            && !Crafting.request(terminal(),duplicate,1).startsWith("Queued"),"snapshot still readable, stale request refused");
        var primary=add(provider(),0,B.withQuantity(3),C);
        if (!check(!primary.isEmpty() && !add(provider(),1,A,B.withQuantity(4)).isEmpty()
            && !add(provider(),2,GOLD,C).isEmpty(),"three related contracts")) return;
        if (!check(Crafting.request(terminal(),primary,1).startsWith("Queued") && cpu().status().contains(A.getItemId())
            && Crafting.cancelJob(cpu()),"follow the missing intermediate back to copper")) return;
        if (!check(stock().insert(B.withQuantity(3),false)==3 && Crafting.request(terminal(),primary,1).startsWith("Queued")
            && cpu().reserved(B)==3 && cpu().reserved(A)==0 && Crafting.cancelJob(cpu()),
            "skip the child completely with three bars already present")) return;
        if (!check(B.withQuantity(3).equals(stock().extract(3,B::isStackableWith,false)) && stock().insert(A.withQuantity(3),false)==3
            && Crafting.request(terminal(),primary,4).startsWith("Queued") && cpu().reserved(A)==3
            && cpu().reserved(B)==0,"reserve three sets of four for four sets of three")) return;
        receipt(0,0);
    }
    private void receipt(int made,int paid) {
        if (made==4) {
            test.when(()->cpu().reserved(C)==0,80,()->check(paid==3 && cpu().pending()==0
                && C.withQuantity(4).equals(stock().extract(4,C::isStackableWith,false))
                && ItemStack.isEmpty(stock().extract(1,s->true,true)) && ItemStack.isEmpty(machine().extract(1,s->true,true)),
                "twelve pieces from three raw lots, four finished items and nothing lost"));
            return;
        }
        test.when(()->!ItemStack.isEmpty(machine().extract(1,s->true,true)),90,()->{
            boolean child=4*paid-3*made<3;
            var paidNow=machine().extract(9,s->true,false);
            var output=child ? B.withQuantity(4) : C;
            if (check((child ? A : B.withQuantity(3)).equals(paidNow)
                && provider().port(UP).insert(output,false)==output.getQuantity(),
                "paid "+paidNow.getQuantity()+" of "+paidNow.getItemId()))
                test.later(1,()->receipt(child ? made : made+1,child ? paid+1 : paid));
        });
    }
}
