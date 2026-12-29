package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PatternDispatch;
import com.hytaleinfinite.lattice.PatternDispatch.Lock;
import com.hytaleinfinite.lattice.PatternDispatch.Result;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.List;

/** An independent machine orders one lot at a time from a real provider.
 * No CPU serialises the requests or hides a missed lock transition. */
record LatticeDispatchTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack INPUT=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack PRODUCT=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack OTHER=new ItemStack("Ingredient_Bar_Gold");
    private static final short ZERO=0;

    void run(boolean resume) {
        for (var rig:List.of(new Rig(y,false),new Rig(y+3,true))) {
            if (resume) test.later(44,rig::restored);
            else rig.build();
        }
    }

    private final class Rig {
        final int level;
        final boolean mounted;
        Rig(int level,boolean mounted) { this.level=level; this.mounted=mounted; }

        private void check(boolean ok,String label) {
            test.expect(ok,"Lattice dispatch "+(mounted ? "part" : "block")+" • "+label);
        }
        private Device at(int i) { return Device.at(world,x+i,level,z); }
        private Device provider() { return mounted ? at(3).part(Direction.SOUTH) : at(3); }
        private Lock lock() { return PatternDispatch.lock(provider()); }
        private int remaining() {
            var stack=PatternDispatch.remaining(provider());
            return ItemStack.isEmpty(stack) ? 0 : stack.isStackableWith(PRODUCT) ? stack.getQuantity() : -1;
        }
        private int machine(boolean take) {
            var chest=ItemLookup.find(world,x+3,level,z+1,Direction.UP);
            var s=chest.extract(99,INPUT::isStackableWith,!take);
            return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
        }
        private long stock(ItemStack key) {
            try (var cells=at(1).beginCellTransaction()) { return cells.count(key); }
        }
        private boolean send() { return PatternDispatch.send(provider(),0,false)==Result.SENT; }
        private boolean locked(Lock expected) {
            return lock()==expected && PatternDispatch.send(provider(),0,false)==Result.LOCKED
                && PatternDispatch.send(provider(),0,true)==Result.LOCKED;
        }
        private void mode(int n) { provider().configure(Direction.SOUTH,null,n,0); }
        private boolean lever() { return LeverInteraction.use(world,x+3,level,z-1); }
        private void build() {
            String[] row={"Creative_Energy_Cell","Drive","Pattern_Terminal",mounted ? "Glass_Cable" : "Pattern_Provider"};
            for (int i=0;i<row.length;i++) test.place(x+i,level,z,"Lattice_"+row[i],Direction.UP);
            test.place(x+3,level,z+1,"Lattice_Sky_Stone_Chest",Direction.UP);
            test.place(x+3,level-1,z-1,"Rock_Stone",Direction.UP);
            test.place(x+4,level-1,z,"Rock_Stone",Direction.UP);
            check(Blocks.place(world,x+3,level,z-1,"Signals_Lever",SignalPlacement.along(0,1))
                && Blocks.place(world,x+4,level,z,"Signals_Button",SignalPlacement.along(0,1)),"fit lever and button");
            test.later(9,()->{
                if (mounted) {
                    at(3).bays().setItemStackForSlot((short)Direction.SOUTH.ordinal(),new ItemStack("Lattice_Pattern_Provider"));
                    at(3).changed();
                }
                at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
                at(1).changed();
            });
            test.later(48,this::start);
        }

        private void start() {
            var writer=at(2);
            writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
            check(Crafting.encodeProcess(writer,List.of(INPUT),List.of(PRODUCT.withQuantity(2)))
                && Containers.move(writer.result(),ZERO,provider().bays(),ZERO,1)==1,"install one input for two primary products");
            provider().access(1,false);
            mode(5);
            check(PatternDispatch.send(provider(),0,false)==Result.NO_STOCK && lock()==Lock.OPEN,
                "missing payment never arms the pulse lock");
            try (var cells=at(1).beginCellTransaction()) {
                check(cells.insert(INPUT,14)==14 && cells.commit(),"stock fourteen payments");
            }
            check(PatternDispatch.send(provider(),0,true)==Result.READY && machine(false)==0
                && stock(INPUT)==14 && lock()==Lock.OPEN,"preview leaves stock, chest and lock unchanged");
            check(send() && locked(Lock.NEXT_PULSE) && machine(false)==1,"first dispatch free, immediate duplicate refused");
            test.later(6,()->{
                at(3).changed();
                check(locked(Lock.NEXT_PULSE) && lever(),"a neighbour update cannot release the first shipment");
            });
            test.later(13,()->{
                check(lock()==Lock.OPEN && send() && locked(Lock.NEXT_PULSE) && lever(),"lever releases exactly one shipment");
            });
            test.later(21,()->{
                check(locked(Lock.NEXT_PULSE) && LeverInteraction.use(world,x+4,level,z),"falling edge stays locked, press button");
            });
            test.later(27,()->check(lock()==Lock.OPEN && send() && locked(Lock.NEXT_PULSE)
                && machine(true)==3,"button releases third shipment and relocks"));
            test.later(59,this::steady);
        }

        private void steady() {
            mode(2);
            check(lock()==Lock.OPEN && send() && send() && lock()==Lock.OPEN && lever(),"two shipments before high");
            test.later(8,()->{
                check(locked(Lock.SIGNAL_HIGH) && provider().status().equals("Waiting for a low signal") && lever(),
                    "high blocks both send and preview");
            });
            test.later(16,()->{
                check(send() && send() && lock()==Lock.OPEN && machine(true)==4,"high gate delivered four in two pairs");
                mode(1);
                check(locked(Lock.SIGNAL_LOW) && provider().status().equals("Waiting for a high signal") && lever(),
                    "low blocks both send and preview");
            });
            test.later(24,()->check(send() && send() && lock()==Lock.OPEN && lever(),"two shipments while high"));
            test.later(32,()->{
                check(locked(Lock.SIGNAL_LOW) && machine(true)==2 && lever(),"low gate delivered only the high pair");
                mode(5);
            });
            test.later(40,()->check(lock()==Lock.OPEN && send() && locked(Lock.NEXT_PULSE),"free first shipment starting high"));
            test.later(47,()->check(locked(Lock.NEXT_PULSE) && lever(),"held high is not a new edge"));
            test.later(55,()->check(locked(Lock.NEXT_PULSE) && lever(),"falling after initial high stays locked"));
            test.later(63,()->check(send() && locked(Lock.NEXT_PULSE) && lever(),"second shipment after new rising edge"));
            test.later(71,()->check(locked(Lock.NEXT_PULSE) && LeverInteraction.use(world,x+4,level,z),"second falling stays locked"));
            test.later(77,()->{
                check(send() && locked(Lock.NEXT_PULSE) && machine(true)==3,"three shipments from high start");
                result();
            });
        }

        private void restored() {
            check(locked(Lock.PRIMARY) && remaining()==2 && machine(false)==1 && stock(INPUT)==1,
                "freshly loaded provider still requires both copper despite a second payment");
            check(at(3).port(Direction.SOUTH).insert(PRODUCT.withQuantity(2),false)==2,"return saved order");
            test.later(15,()->check(lock()==Lock.OPEN && send() && machine(true)==2 && stock(INPUT)==0
                && locked(Lock.PRIMARY),"saved order unlocks only once"));
        }

        private void result() {
            mode(6);
            var inlet=at(3).port(Direction.SOUTH);
            check(send() && locked(Lock.PRIMARY) && remaining()==2,"primary arm requires two copper");
            check(inlet.insert(PRODUCT,true)==1 && remaining()==2 && provider().returnSlotsUsed()==0,
                "simulated primary never occupies a return slot");
            check(inlet.insert(OTHER,false)==1 && locked(Lock.PRIMARY) && remaining()==2,"gold cannot release copper");
            check(inlet.insert(PRODUCT,false)==1 && provider().returnSlotsUsed()==1 && remaining()==2
                && stock(PRODUCT)==0 && locked(Lock.PRIMARY),"queued primary still owes two until storage accepts");
            test.later(14,()->{
                check(remaining()==1 && locked(Lock.PRIMARY) && stock(PRODUCT)==1,"first flush owes one copper");
                check(inlet.insert(PRODUCT,false)==1 && locked(Lock.PRIMARY),"second queued copper still locked");
            });
            test.later(28,()->{
                check(lock()==Lock.OPEN && remaining()==0 && stock(PRODUCT)==2 && provider().returnSlotsUsed()==0,
                    "second flush clears the primary lock");
                check(send() && remaining()==2 && locked(Lock.PRIMARY) && machine(true)==2,
                    "next primary contract relocks with full count");
                check(stock(INPUT)==0 && stock(OTHER)==1,"all manual shipments paid once");
                try (var cells=at(1).beginCellTransaction()) {
                    check(cells.insert(PRODUCT,Long.MAX_VALUE)>100 && cells.commit(),"fill the only drive");
                }
                check(inlet.insert(PRODUCT.withQuantity(2),false)==2,"two returns buffered against a full drive");
                test.later(14,()->{
                    check(provider().returnSlotsUsed()==1 && remaining()==2 && locked(Lock.PRIMARY),
                        "a blocked flush leaves both units due");
                    try (var cells=at(1).beginCellTransaction()) {
                        check(cells.extract(PRODUCT,2)==2 && cells.commit(),"make space for two returns");
                    }
                });
                test.later(28,()->{
                    check(lock()==Lock.OPEN && remaining()==0 && provider().returnSlotsUsed()==0,
                        "exactly two free spaces unlock the held lot");
                    try (var cells=at(1).beginCellTransaction()) {
                        check(cells.extract(PRODUCT,100)==100 && cells.insert(INPUT,2)==2 && cells.commit(),
                            "stage two payments for restart");
                    }
                    check(send() && locked(Lock.PRIMARY) && remaining()==2 && machine(false)==1 && stock(INPUT)==1,
                        "full primary lock before shutdown");
                });
            });
        }
    }
}
