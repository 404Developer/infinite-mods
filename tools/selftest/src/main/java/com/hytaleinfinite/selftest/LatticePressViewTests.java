package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticePressViewTests(SelfTest test,World world,int x,int y,int z) {
    private static final String LOGIC="Lattice_Logic_Print", SILICON="Lattice_Silicon_Print",COPPER="Ingredient_Bar_Copper";
    private void put(int dx,int dy,int dz,String id) { test.place(x+dx,y+dy,z+dz,"Lattice_"+id,UP); }
    private Device at(int dx,int dy,int dz) { return Device.at(world,x+dx,y+dy,z+dz); }
    private void check(boolean ok,String label) { test.expect(ok,"Lattice isolated slots • "+label); }
    void visit(PretendPlayer p,Runnable done) {
        put(0,0,0,"Creative_Energy_Cell");
        put(-1,0,0,"Interface");
        put(0,0,1,"Terminal");
        put(2,0,0,"Inscriber");
        put(1,0,0,"Storage_Bus");
        put(2,0,-1,"Storage_Bus");
        put(1,0,-1,"Glass_Cable");
        for (int side:new int[]{1,-1}) {
            put(1,side,0,"Glass_Cable");
            put(2,side,0,"Storage_Bus");
        }
        test.later(8,()->{
            at(2,0,0).configure(DOWN,null,5,1);
            at(1,0,0).configure(EAST,new ItemStack(COPPER),0,0);
            at(2,0,-1).configure(SOUTH,new ItemStack(COPPER),0,0);
            at(2,1,0).configure(DOWN,new ItemStack(LOGIC),0,0);
            at(2,-1,0).configure(UP,new ItemStack(SILICON),0,0);
            test.when(()->at(2,1,0).online() && at(2,-1,0).online() && at(0,0,1).online(),200,
                ()->test.later(9,()->inspect(p,done)));
        });
    }
    private void inspect(PretendPlayer p,Runnable done) {
        var press=at(2,0,0);
        var net=at(-1,0,0).port(UP);
        var logic=new ItemStack(LOGIC,5);
        var silicon=new ItemStack(SILICON,5);
        var copper=new ItemStack(COPPER,3);
        check(at(2,1,0).online() && at(2,-1,0).online() && at(1,0,0).online() && at(2,0,-1).online(),"four buses online");
        check(net.canInsertAll(java.util.List.of(logic,silicon))
            && !net.canInsertAll(java.util.List.of(logic,silicon,logic.withQuantity(1))),
            "independent five-item limits in batch reservation");
        check(net.insert(logic,true)==5 && net.insert(silicon,true)==5 && press.bays().isEmpty(),"simulate both ends without writing");
        int n=net.insert(logic,false)+net.insert(silicon,false);
        check(n==10,"send ten items to two ends, got "+n);
        // Seed regardless of the previous assertion to check reads independently.
        press.bays().setItemStackForSlot((short)0,logic,false);
        press.bays().setItemStackForSlot((short)2,silicon,false);
        press.result().setItemStackForSlot((short)0,copper,false);
        press.changed();
        p.stand(x+.5,y+1,z+2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x,y,z+1)));
        test.later(8,()->{
            var rows=p.slots("Index");
            check(rows.contains("5 "+LOGIC) && rows.contains("5 "+SILICON) && rows.contains("3 "+COPPER),"total separate ends but count the shared output once "+rows);
            p.dismiss();
            check(logic.equals(net.extract(20,logic::isStackableWith,true))
                && silicon.equals(net.extract(20,silicon::isStackableWith,true)),"preview both ends");
            var product=net.extract(20,copper::isStackableWith,true);
            check(!ItemStack.isEmpty(product) && product.getQuantity()==3,"do not preview the same product twice");
            check(logic.equals(net.extract(20,logic::isStackableWith,false))
                && silicon.equals(net.extract(20,silicon::isStackableWith,false)) && press.bays().isEmpty(),"withdraw ten exactly once");
            test.later(5,()->tunnels(done));
        });
    }
    private void tunnels(Runnable done) {
        put(-2,0,3,"Creative_Energy_Cell");
        put(-2,0,4,"Interface");
        put(-1,0,4,"Storage_Bus");
        put(0,0,4,"Item_Tunnel");
        put(1,0,4,"Creative_Energy_Cell");
        put(2,0,4,"Inscriber");
        for (int side:new int[]{1,-1}) {
            put(1,side,4,"Glass_Cable");
            put(2,side,4,"Item_Tunnel");
        }
        test.later(7,()->{
            at(2,0,4).configure(DOWN,null,5,1);
            at(-1,0,4).configure(EAST,null,0,0);
            at(0,0,4).configure(WEST,null,72,0);
            at(2,1,4).configure(DOWN,null,72,1);
            at(2,-1,4).configure(UP,null,72,1);
            for (var port:new Device[]{at(0,0,4),at(2,1,4),at(2,-1,4)}) port.eject(true);
            test.when(()->at(-1,0,4).online() && at(2,1,4).online() && at(2,-1,4).online(),200,
                ()->test.later(9,()->{
                    var net=at(-2,0,4).port(UP);
                    var logic=new ItemStack(LOGIC,5);
                    var silicon=new ItemStack(SILICON,5);
                    check(net.canInsertAll(java.util.List.of(logic,silicon))
                        && !net.canInsertAll(java.util.List.of(logic,silicon,logic.withQuantity(1))),"two tunnel receivers reserve distinct slots");
                    check(net.insert(logic,true)==5 && net.insert(silicon,true)==5 && at(2,0,4).bays().isEmpty(),"preview both remote ends");
                    int inserted=net.insert(logic,false)+net.insert(silicon,false);
                    var bays=at(2,0,4).bays();
                    check(inserted==10 && java.util.Set.of(logic,silicon).equals(new java.util.HashSet<>(com.hytaleinfinite.api.item.Containers.stacks(bays))),"split ten through one sender, got "+inserted);
                    filters(done);
                }));
        });
    }
    private void filters(Runnable done) {
        put(6,0,0,"Inscriber");
        test.place(x+6,y+1,z,"Circuitry_Item_Filter",DOWN);
        test.place(x+6,y-1,z,"Circuitry_Item_Filter",UP);
        test.place(x+5,y,z,"Circuitry_Item_Filter",EAST);
        test.place(x+7,y,z,"Circuitry_Item_Filter",WEST);
        test.later(10,()->{
            var d=at(6,0,0);
            d.configure(DOWN,null,5,1);
            long base=BlockPos.pack(x+6,y,z);
            var top=ItemLookup.find(world,x+6,y+1,z,UP);
            var bottom=ItemLookup.find(world,x+6,y-1,z,DOWN);
            var left=ItemLookup.find(world,x+5,y,z,WEST);
            var right=ItemLookup.find(world,x+7,y,z,EAST);
            if (top==null || bottom==null || left==null || right==null) {
                check(false,"four Circuitry filters mounted");
            } else {
                var first=top.storageKey(BlockPos.offset(base,UP));
                var last=bottom.storageKey(BlockPos.offset(base,DOWN));
                check(!first.equals(last) && first.equals(d.port(UP).storageKey(base))
                    && last.equals(d.port(DOWN).storageKey(base)),"Circuitry filters preserve separate ends");
                check(left.storageKey(BlockPos.offset(base,WEST)).equals(right.storageKey(BlockPos.offset(base,EAST))),
                    "Circuitry filters on lateral faces agree on one tray");
                var logic=new ItemStack(LOGIC,5);
                var silicon=new ItemStack(SILICON,5);
                check(top.insert(logic,true)==0 && bottom.insert(silicon,true)==0,"empty filter lists reject prints");
                for (int dy:new int[]{1,-1}) ItemFilter.at(world,x+6,y+dy,z).remember(dy>0 ? logic : silicon);
                check(top.insert(logic,false)==5 && bottom.insert(silicon,false)==5 && top.insert(logic,true)==0,
                    "insert across both filters with independent limits");
                d.configure(DOWN,null,5,0);
                check(top.storageKey(BlockPos.offset(base,UP)).equals(bottom.storageKey(BlockPos.offset(base,DOWN))),
                    "retained filters follow a press switching to combined mode");
            }
            done.run();
        });
    }
}
