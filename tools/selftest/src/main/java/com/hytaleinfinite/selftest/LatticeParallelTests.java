package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.BlockFrame;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.Direction.*;

/** Run the same cuboid CPU with and without a physical destination. */
record LatticeParallelTests(SelfTest test,World world,int x,int y,int z,boolean presses) {
    private static final short ZERO=0;
    private static final ItemStack PRISM=new ItemStack("Lattice_Prism");
    private static final ItemStack DUST=new ItemStack("Lattice_Prism_Dust");
    private static final ItemStack STOP=new ItemStack("Rock_Stone");
    private static final ItemStack KEY=new ItemStack("Ingredient_Crystal_Cyan").withMetadata("Lot",Codec.INTEGER,997);
    private boolean check(boolean ok,String message) { return test.expect(ok,"Lattice parallel • "+message); }
    private void put(int i,int h,int k,String id) { test.place(x+i,y+h,z+k,"Lattice_"+id,UP); }
    private Device at(int i,int h,int k) { return Device.at(world,x+i,y+h,z+k); }
    private Device cpu() { return at(1,1,0); }
    private Device press(int k) { return at(4,0,k); }
    private ItemPort stock() { return at(7,0,0).port(UP); }
    private int count(ItemStack key) {
        var item=stock().extract(100,key::isStackableWith,true);
        return ItemStack.isEmpty(item) ? 0 : item.getQuantity();
    }

    void run(boolean resume) {
        if (!resume) {
            for (int i=0;i<3;i++) for (int j=0;j<3;j++) for (int k=-1;k<=1;k++) {
                String kind=j==0 ? "Crafting_Accelerator" : i==2 && j==1 && k==0 ? "Crafting_Monitor" :
                    "Crafting_Storage_"+(j!=2 ? 64 : i==2 && k<0 ? 16 : i==2 && k>0 ? 4 : i==0 && k<0 ? 1 : 64)+"K";
                put(i,j,k,kind);
            }
            put(3,0,0,"Glass_Cable");
            put(4,0,0,"Pattern_Provider");
            put(5,0,0,"Glass_Cable");
            put(6,0,0,"Drive");
            put(6,-1,0,"Creative_Energy_Cell");
            put(7,0,0,"Interface");
            put(7,1,0,"Pattern_Terminal");
            put(8,0,0,"Crafting_Terminal");
            if (presses) {
                // Both presses take power through their backs from the central provider.
                for (int side:new int[]{-1,1}) {
                    var facing=BlockFrame.facing(side<0 ? NORTH : SOUTH,0);
                    check(Blocks.place(world,x+4,y,z+side,"Lattice_Inscriber",facing.rotation()),
                        "face the tray away from the central provider on side "+side);
                }
            } else test.place(x+2,y-1,z,"Rock_Stone",UP);
        } else if (!presses) return;
        test.when(()->cpu()!=null && cpu().online() && at(7,1,0).online(),130,()->{
            if (!check(cpu()!=null && cpu().online() && cpu().craftingThreads()==10
                    && cpu().craftingMemory()==917*1024,"ten threads on 917 KiB for "+(presses ? "distribution" : "removal"))) return;
            if (presses) check(press(-1).online() && press(1).online(),"both presses have power behind the tray");
            if (resume) finish();
            else start();
        });
    }

    private void start() {
        at(6,0,0).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_64K"),false);
        at(6,0,0).changed();
        var writer=at(7,1,0);
        var provider=at(4,0,0);
        provider.access(1,true);
        if (presses) for (int side:new int[]{-1,1}) {
            press(side).configure(UP,null,0,1);
            press(side).eject(true);
        }
        var input=presses ? PRISM : KEY;
        var output=presses ? DUST : STOP;
        writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        if (!check(Crafting.encodeProcess(writer,List.of(input),List.of(output))
                && Containers.move(writer.result(),ZERO,provider.bays(),ZERO,1)==1,"fit the single input process")) return;
        provider.changed();
        var id=provider.bays().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        int batches=presses ? 10 : 1;
        if (!check(stock().insert(input.withQuantity(batches),false)==batches
                && Crafting.request(at(8,0,0),id,batches).startsWith("Queued")
                && cpu().reserved(input)==batches && count(input)==0,"reserve exactly "+batches+" input units")) return;
        if (!presses) test.later(1,this::cut);
        else test.when(()->cpu().awaiting(DUST)>0,90,()->{
            check(split(),"first dispatch puts five prisms in each middle slot with ten dust outstanding");
            for (int side:new int[]{-1,1}) {
                press(side).result().setItemStackForSlot(ZERO,STOP,false);
                press(side).eject(false);
            }
        });
    }

    private boolean split() {
        for (int side:new int[]{-1,1}) {
            var trays=press(side).bays();
            if (!PRISM.withQuantity(5).equals(trays.getItemStack((short)1)) || Containers.stacks(trays).size()!=1) return false;
        }
        return cpu().reserved(PRISM)==0 && cpu().awaiting(DUST)==10 && count(PRISM)==0 && count(DUST)==0;
    }

    private void finish() {
        check(split(),"reload keeps both five-item inputs and one open ten-item receipt");
        for (int side:new int[]{-1,1}) {
            var machine=press(side);
            check(STOP.equals(machine.result().getItemStack(ZERO)),"output blocker survived on side "+side);
            machine.result().clear();
            for (short i=0;i<4;i++) machine.card().setItemStackForSlot(i,new ItemStack("Lattice_Speed_Card"),false);
            machine.eject(true);
        }
        test.when(()->cpu().pending()==0 && count(DUST)==10,360,()->{
            check(count(DUST)==10 && cpu().pending()==0 && cpu().awaiting(DUST)==0 && count(PRISM)==0
                && press(1).result().isEmpty() && press(-1).result().isEmpty()
                && press(1).bays().isEmpty() && press(-1).bays().isEmpty(),
                "both presses return ten actual dust with no second payment");
            test.when(()->press(1).pressStroke()==0 && press(-1).pressStroke()==0,60,this::cancel);
        });
    }

    private void cancel() {
        var id=at(4,0,0).bays().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        if (!check(stock().insert(PRISM.withQuantity(12),false)==12
                && Crafting.request(at(8,0,0),id,12).startsWith("Queued"),"queue twelve with ten threads")) return;
        test.when(()->cpu().awaiting(DUST)>0,90,()->{
            check(cpu().awaiting(DUST)==10 && cpu().reserved(PRISM)==2 && Crafting.cancelJob(cpu())
                && cpu().pending()==0 && cpu().awaiting(DUST)==0 && !Crafting.cancelJob(cpu()),"cancel immediately while ten paid batches finish");
            test.when(()->cpu().pending()==0 && count(DUST)==20,360,()->{
                check(count(DUST)==20 && count(PRISM)==2 && cpu().reserved(PRISM)==0
                    && cpu().awaiting(DUST)==0 && cpu().pending()==0,
                    "cancellation keeps the ten paid returns and releases two prisms");
            });
        });
    }

    private int drops() {
        int n=0;
        for (var ref:DroppedItems.within(world,new Vector3d(x-1,y-2,z-2),new Vector3d(x+5,y+4,z+3))) {
            var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
            if (item!=null && KEY.isStackableWith(item.getItemStack())) n+=item.getItemStack().getQuantity();
        }
        return n;
    }

    private void cut() {
        if (!check(cpu().reserved(KEY)==1 && drops()==0 && Blocks.place(world,x+3,y,z,"air",UP)
                && Blocks.place(world,x+2,y,z,"air",UP),"cut the cable and break the adjacent accelerator on the following tick")) return;
        test.later(2,()->{
            check(drops()==1 && count(KEY)==0,"one lot 997 crystal drops while the other 26 CPU blocks still stand");
            for (int i=0;i<3;i++) for (int j=0;j<3;j++) for (int k=-1;k<=1;k++)
                if (!(i==2 && j==0 && k==0)) test.place(x+i,y+j,z+k,"air",UP);
            test.later(2,()->check(drops()==1 && count(KEY)==0,"dismantling the other 26 blocks cannot duplicate the crystal"));
        });
    }
}
