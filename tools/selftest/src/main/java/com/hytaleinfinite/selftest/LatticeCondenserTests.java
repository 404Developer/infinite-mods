package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.MachineTransaction;

/** Full, partial and incompatible output stacks through the physical pack ports and a storage bus. */
record LatticeCondenserTests(SelfTest test,World world,int x,int y,int z) {
    private static final String BALL="Lattice_Matter_Ball", SINGULARITY="Lattice_Singularity",IRON="Ingredient_Bar_Iron";
    private void check(boolean ok,String what) { test.expect(ok,"Lattice condenser • "+what); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort port(int i) { return ItemLookup.find(world,x+i,y,z,Direction.UP); }
    private void memory(int i,int k) {
        node(i).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Memory_"+k+"K"),false);
        node(i).changed();
    }
    private int take(int i,String id,boolean preview) {
        var output=port(i).extract(100,s->s.getItemId().equals(id),preview);
        return ItemStack.isEmpty(output) ? 0 : output.getQuantity();
    }

    void build() {
        for (int i=0;i<=12;i+=2) test.place(x+i,y,z,"Lattice_Condenser",Direction.UP);
        String[] nodes={"Storage_Bus","Interface","Creative_Energy_Cell","Drive"};
        for (int i=0;i<nodes.length;i++) test.place(x+13+i,y,z,"Lattice_"+nodes[i],Direction.UP);
        node(13).configure(Direction.WEST,null,0,0);
        test.later(21,()->test.when(this::ready,2*world.getTps(),this::verify));
    }

    private boolean ready() {
        for (int i=0;i<=12;i+=2) if (node(i)==null || !node(i).online()) return false;
        return node(13).online() && node(14).online() && node(16).online();
    }

    private void verify() {
        check(ready(),"all seven condensers and the automation grid are online");
        int i=0;
        for (int tier:new int[]{1,4,16,64,256}) {
            memory(i,tier);
            var liquid=FluidLookup.find(world,x+i,y,z,null);
            check(liquid.capacity()==tier*8192*125,"exact "+tier+"K conversion limit ("+liquid.capacity()+" mB)");
            i+=2;
        }
        var tank=FluidLookup.find(world,x,y,z,null);
        check(tank.insert("Water",1000,true)==1000 && tank.capacity()==1024000
            && port(0).insert(new ItemStack(IRON,248),false)==248 && take(0,BALL,true)==0
            && tank.insert("Water",999,false)==999 && take(0,BALL,true)==0
            && tank.insert("Lava",1,false)==1 && take(0,BALL,false)==1 && tank.capacity()==1024000,
            "a bucket contributes exactly eight items, down to the last mB");
        memory(2,1);
        node(2).result().setItemStackForSlot((short)0,new ItemStack(BALL,63),false);
        check(port(2).insert(new ItemStack(IRON,512),false)==512 && take(2,BALL,true)==64 && node(2).condenserCredit()==256000
            && port(2).insert(new ItemStack(IRON),true)==0 && port(2).insert(new ItemStack(IRON),false)==0,
            "partial slot consumes one batch and rejects new material while full");
        check(take(2,BALL,false)==64 && take(2,BALL,false)==1 && take(2,BALL,true)==0,"taking the stack releases one retained batch");
        var feed=FluidLookup.find(world,x+4,y,z,null);
        check(feed.insert("Water",3200000,false)==3200000 && feed.insert("Water",125,true)==0
            && feed.insert("Water",125,false)==0 && take(4,BALL,true)==64 && node(4).condenserCredit()==36*256000 && take(4,BALL,false)==64 && take(4,BALL,false)==36,
            "one hundred batches split 64 and 36 with no lost overflow");
        node(6).configure(Direction.UP,null,0,1);
        var large=FluidLookup.find(world,x+6,y,z,null);
        check(large.insert("Water",64000000,false)==64000000 && take(6,SINGULARITY,true)==2,
            "64K holds the inputs for exactly two singularities in this operation");
        node(6).configure(Direction.UP,null,0,0);
        check(large.insert("Water",125,false)==0 && port(6).insert(new ItemStack(IRON),false)==0
            && take(6,SINGULARITY,false)==2 && large.insert("Water",125,true)==125,
            "changing recipes cannot consume input behind the wrong output");
        var last=FluidLookup.find(world,x+8,y,z,null);
        int largest=256*1024*8*125;
        check(last.insert("Water",Integer.MAX_VALUE,true)==largest && last.capacity()==largest,
            "maximum tank preview caps without integer overflow");
        memory(10,1);
        check(port(10).insert(new ItemStack(IRON,255),false)==255,"leave an incomplete product on disk");
        memory(12,64);
        var network=port(14);
        var fluid=FluidLookup.find(world,x+14,y,z,null);
        check(network.insert(new ItemStack(IRON,248),false)==248 && fluid.insert("Water",1000,false)==1000
            && take(14,BALL,true)==1,"storage bus handles mixed inputs and exposes its output");
        node(16).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        node(16).changed();
        check(network.insert(new ItemStack(BALL),false)==1 && take(12,BALL,true)==1 && take(14,BALL,true)==2
            && new ItemStack(BALL).equals(network.extract(1,s->s.getItemId().equals(BALL),false))
            && take(12,BALL,true)==1 && take(14,BALL,false)==1 && take(14,BALL,true)==0,"existing output never makes the condenser preferred over free cell space");
        node(13).priority(90);
        check(network.insert(new ItemStack(IRON,256),false)==256 && take(12,BALL,true)==1,"an explicit higher bus priority still wins");
        node(12).result().setItemStackForSlot((short)0,new ItemStack(BALL,64),false);
        check(network.insert(new ItemStack(IRON,7),false)==7 && take(14,IRON,false)==7
            && take(12,BALL,true)==64,"backpressure diverts the next input into ordinary storage");
    }

    void restart() {
        check(take(10,BALL,true)==0 && port(10).insert(new ItemStack(IRON),false)==1 && take(10,BALL,false)==1,
            "one missing unit completes the saved product");
        check(port(12).insert(new ItemStack(IRON),false)==0 && take(14,BALL,false)==64 && take(12,BALL,true)==0,
            "full output survives once and can be extracted through the bus after restart");
        comparePayments();
    }

    void visit(PretendPlayer player,Runnable done) {
        var d=node(10);
        var ref=player.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        short metal=7, bucket=8;
        var oldMetal=bag.getItemStack(metal);
        var oldBucket=bag.getItemStack(bucket);
        bag.setItemStackForSlot(metal,new ItemStack(IRON,64),false);
        bag.setItemStackForSlot(bucket,new ItemStack(LiquidMeasure.WATER),false);
        player.stand(x+10.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+10,y,z)));
        test.later(9,()->{
            check(player.seen().contains("#Focus") && player.seen().contains("#WorkTrack")
                && !player.seen().contains("#WorkFill") && d.condenserCredit()==0,"restored Memory has a separate empty inlet");
            check(player.release(100,metal,"Focus",0,IRON,64),"Feed subscribes to drag events");
        });
        test.later(18,()->{
            check(d.condenserCredit()==64000 && ItemStack.isEmpty(bag.getItemStack(metal))
                && player.text("WorkStatus").endsWith("25%") && player.seen().contains("#WorkFill"),
                "drag a quarter of a batch onto Feed");
            player.click("Storage",bucket,false);
        });
        test.later(27,()->{
            check(d.condenserCredit()==72000 && new ItemStack(LiquidMeasure.BUCKET).equals(bag.getItemStack(bucket)),
                "pour a Hytale bucket for eight units and keep the container");
            var pipe=FluidLookup.find(world,x+10,y,z,null);
            check(pipe.insert("Water",22999,false)==22999,"pump to one mB short");
        });
        test.later(36,()->{
            check(d.condenserCredit()==255992 && d.result().isEmpty() && player.text("WorkStatus").endsWith("99%")
                && player.text("Summary").contains("255.992") && player.text("Detail").contains("1 mB"),
                "fluid precision and remaining amount on the open page");
            check(FluidLookup.find(world,x+10,y,z,null).insert("Water",1,false)==1,"pump the last mB");
        });
        test.later(45,()->{
            check(d.condenserCredit()==0 && !player.seen().contains("#WorkFill")
                && player.text("WorkStatus").startsWith("Ready") && take(10,BALL,false)==1,
                "complete a single ball and clear the meter");
        });
        test.later(54,()->player.click("Mode"));
        test.later(63,()->player.click("Mode"));
        test.later(72,()->{
            check(player.text("WorkStatus").equals("Discard paused") && player.seen().contains("#Reset")
                && port(10).insert(new ItemStack(IRON),false)==0,"require an explicit disposal choice");
            player.click("Reset");
        });
        test.later(81,()->{
            check(player.text("WorkStatus").equals("Discarding excess"),"choose storage before overflow");
            try (var tx=new MachineTransaction()) {
                check(tx.open(d,null).insert(new ItemStack(IRON,16))==16 && d.condenserCredit()==0 && tx.commit()
                    && d.condenserCredit()==16000,"publish saved units only on commit");
            }
            var pipe=FluidLookup.find(world,x+10,y,z,null);
            check(pipe.insert("Water",Integer.MAX_VALUE,true)==Integer.MAX_VALUE && d.condenserCredit()==16000,
                "an overflow preview spends no room");
            check(pipe.insert("Water",Integer.MAX_VALUE,false)==Integer.MAX_VALUE && d.condenserCredit()==8192000
                && d.result().isEmpty(),"a full-size offer caps at one component without making products");
        });
        test.later(90,()->player.click("Action"));
        test.later(99,()->{
            check(port(10).insert(new ItemStack(IRON),false)==0 && d.condenserCredit()==8192000,
                "stop accepting inputs and retain the saved amount");
            player.click("Mode");
        });
        test.later(111,()->{
            check(d.condenserCredit()==0 && take(10,BALL,false)==32 && d.result().isEmpty(),
                "spend that amount once when balls are selected");
            player.dismiss();
            bag.setItemStackForSlot(metal,ItemStack.isEmpty(oldMetal) ? ItemStack.EMPTY : oldMetal,false);
            bag.setItemStackForSlot(bucket,ItemStack.isEmpty(oldBucket) ? ItemStack.EMPTY : oldBucket,false);
            test.later(5,done);
        });
    }

    private void comparePayments() {
        var machine=node(12);
        var network=port(14);
        var pipe=FluidLookup.find(world,x+14,y,z,null);
        var external=FluidLookup.find(world,x+12,y,z,null);
        var local=port(12);
        var ball=new ItemStack(BALL);
        node(16).bays().clear();
        node(16).changed();
        check(machine.condenserCredit()==0 && pipe.insert("Water",1000,false)==1000 && machine.condenserCredit()==8000
            && network.insert(ball,false)==1 && machine.condenserCredit()==9000
            && external.insert("Water",1000,true)==1000 && machine.condenserCredit()==9000
            && external.insert("Water",1000,false)==1000 && machine.condenserCredit()==17000
            && local.insert(ball,false)==1 && machine.condenserCredit()==18000,
            "item and bucket payments through network and machine, including simulated rollback");
        check(local.insert(new ItemStack(IRON,238),false)==238 && take(14,BALL,false)==1
            && machine.condenserCredit()==0 && local.insert(new ItemStack("RecoveryTest_Absent"),false)==0
            && external.insert("RecoveryTest_Absent",1000,false)==0,"finish one ball and reject missing resource keys");
        memory(12,1);
        boolean paid=true;
        for (int i=0;i<64;i++) paid&=network.insert(ball.withQuantity(256),false)==256;
        check(paid && take(14,BALL,true)==64 && machine.condenserCredit()==0 && network.insert(ball,false)==0
            && local.insert(new ItemStack(IRON),false)==0 && machine.condenserCredit()==0,
            "64 separate 256-unit payments close both inputs with zero credit");
        check(take(14,BALL,false)==64 && take(14,BALL,true)==0,"clear the full output before changing the recipe");
        memory(12,64);
        machine.configure(Direction.UP,null,0,1);
        int maximum=64*8192*125;
        check(pipe.insert("Water",Integer.MAX_VALUE,false)==maximum && take(14,SINGULARITY,true)==2
            && machine.condenserCredit()==12288000,"overfill 64K and make exactly two singularities");
        node(13).priority(0);
        node(16).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        node(16).changed();
        check(network.insert(new ItemStack(SINGULARITY),false)==1 && machine.condenserCredit()==12288000
            && com.hytaleinfinite.lattice.CellContents.read(node(16).bays().getItemStack((short)0))
                .count(new ItemStack(SINGULARITY))==1 && take(12,SINGULARITY,true)==2,
            "the finished singularity never makes a condenser preferred for that item");
    }
}
