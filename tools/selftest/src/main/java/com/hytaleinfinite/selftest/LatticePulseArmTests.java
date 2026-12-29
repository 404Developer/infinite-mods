package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import static com.hytaleinfinite.api.world.Direction.*;

/** Switch an existing bus to Pulse with a lever already on. Test the two
 * transfer directions on independent grids, both mounted and freestanding. */
record LatticePulseArmTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final short ZERO=0;
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice pulse mode • "+label); }
    private int bx(int i) { return x+2+6*(i%2); }
    private int bz(int i) { return z+4*(i/2); }
    private boolean export(int i) { return i%2!=0; }
    private String kind(int i) { return export(i) ? "Export_Bus" : "Import_Bus"; }
    private String label(int i) { return (i<2 ? "block " : "mounted ")+kind(i); }
    private Device at(int i,int offset) { return Device.at(world,bx(i)+offset,y,bz(i)); }
    private ItemPort box(int i) { return ItemLookup.find(world,bx(i)+1,y,bz(i),WEST); }
    private Device bus(int i) {
        var host=at(i,0);
        return i<2 || host==null ? host : host.part(EAST);
    }

    void run(boolean resume,Runnable done) {
        if (resume) {
            test.when(()->ready(true,true),150,()->{
                verifySave("loaded");
                power(true);
                test.when(()->ready(true),120,()->test.later(24,()->{
                    verify(3,true,"held high after restoring power");
                    cycle(3,done);
                }));
            });
            return;
        }
        for (int i=0;i<4;i++) {
            int a=bx(i),b=bz(i);
            test.place(a-2,y,b,"Lattice_Creative_Energy_Cell",UP);
            test.place(a-1,y,b,"Lattice_Drive",UP);
            test.place(a,y,b,"Lattice_"+(i<2 ? kind(i) : "Smart_Cable"),UP);
            test.place(a+1,y,b,"Lattice_Sky_Stone_Chest",UP);
            test.place(a,y-1,b-1,"Rock_Stone",UP);
            check(Blocks.place(world,a,y,b-1,"Signals_Lever",SignalPlacement.along(0,1)),label(i)+" lever installed");
        }
        test.later(10,()->{
            for (int i=0;i<4;i++) {
                var drive=at(i,-1);
                drive.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
                drive.changed();
                if (i>=2) {
                    var cable=at(i,0);
                    cable.bays().setItemStackForSlot((short)EAST.ordinal(),new ItemStack("Lattice_"+kind(i)),false);
                    cable.changed();
                }
                var d=bus(i);
                d.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Signal_Card"),false);
                d.adaptiveTransfers(true);
                d.configure(EAST,IRON,0,2);
            }
            test.when(()->ready(false),120,()->{
                if (!check(ready(false),"all four buses active at Signal low")) { done.run(); return; }
                toggle();
                test.when(()->ready(true),60,()->arm(done));
            });
        });
    }

    private boolean ready(boolean high) { return ready(high,false); }

    private boolean ready(boolean high,boolean split) {
        for (int i=0;i<4;i++) {
            var d=bus(i);
            boolean powered=!split || !disconnected(i);
            if (d==null || d.online()!=powered || !d.adaptiveTransfers() || !SignalInputs.sampled(world,BlockPos.pack(bx(i),y,bz(i)))
                    || (SignalInputs.level(world,bx(i),y,bz(i))>0)!=high) return false;
        }
        return true;
    }

    private void toggle() {
        for (int i=0;i<4;i++) check(LeverInteraction.use(world,bx(i),y,bz(i)-1),label(i)+" toggle");
    }

    private void arm(Runnable done) {
        if (!check(ready(true),"all four levers high before arming")) { done.run(); return; }
        for (int i=0;i<4;i++) {
            bus(i).configure(EAST,IRON,0,3);
            if (export(i)) {
                try (var stock=at(i,-1).beginCellTransaction()) {
                    check(stock.insert(IRON,8)==8 && stock.commit(),label(i)+" loaded eight in cell");
                }
            } else check(box(i).insert(IRON.withQuantity(8),false)==8,label(i)+" loaded eight in chest");
        }
        test.later(24,()->{
            verify(0,true,"selecting Pulse during steady high");
            cycle(0,()->shortEdges(done));
        });
    }

    private void cycle(int moved,Runnable done) {
        toggle();
        test.later(18,()->{
            verify(moved,false,"falling edge");
            toggle();
            test.later(24,()->{
                verify(moved+1,true,"one fresh rising edge then sustained high");
                done.run();
            });
        });
    }

    private void shortEdges(Runnable done) {
        toggle();
        test.later(18,()->{
            verify(1,false,"ready for short pulses");
            for (int i=0;i<4;i++) {
                int a=bx(i),b=bz(i);
                var input=SignalInputs.receiver(Blocks.type(world,a,y,b));
                input.changed(world,a,y,b,0,15);
                input.changed(world,a,y,b,15,0);
                // Switching away before the scheduled transfer must cancel this edge.
                bus(i).configure(EAST,IRON,0,2);
                bus(i).configure(EAST,IRON,0,3);
                input.changed(world,a,y,b,0,15);
                input.changed(world,a,y,b,15,0);
                bus(i).changed();
            }
            verify(1,false,"no movement in the signal callback");
            test.later(22,()->{
                verify(2,false,"only the new short pulse survived the edits");
                power(false);
                test.when(()->ready(false,true),120,()->{
                    check(ready(false,true),"two grids offline before the last lever change");
                    toggle();
                    test.later(24,()->{
                        verifySave("saving");
                        done.run();
                    });
                });
            });
        });
    }

    // The block Import Bus and mounted Export Bus save an unpaid edge.
    // The other two receive the same edge with power and must never replay it.
    private boolean disconnected(int i) { return i==0 || i==3; }
    private void power(boolean on) {
        for (int i=0;i<4;i++) if (disconnected(i))
            test.place(bx(i)-2,y,bz(i),on ? "Lattice_Creative_Energy_Cell" : "air",UP);
    }
    private void verifySave(String step) {
        check(ready(true,true),step+" with all four levers high and two grids offline");
        for (int i=0;i<4;i++) count(i,disconnected(i) ? 2 : 3,step+(disconnected(i) ? " pending" : " spent"));
    }
    private void verify(int moved,boolean high,String step) {
        check(ready(high),step+" at "+(high ? "high" : "low"));
        for (int i=0;i<4;i++) count(i,moved,step);
    }
    private void count(int i,int moved,String step) {
        var stack=box(i).extract(64,IRON::isStackableWith,true);
        int chest=ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
        int cell=CellContents.read(at(i,-1).bays().getItemStack(ZERO)).count(IRON);
        check(chest+cell==8 && (export(i) ? chest : cell)==moved,
            label(i)+" "+step+" ("+chest+" chest, "+cell+" cell)");
    }
}
