package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

/** The signal input is held high across both server boots. */
record LatticeIOTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String what) { test.expect(ok,"Lattice IO • "+what); }
    private Device port() { return Device.at(world,x,y,z); }
    private ItemStack cell(int i) { return new ItemStack("Lattice_Item_Cell_1K").withMetadata("Order",Codec.INTEGER,i); }
    void build() {
        test.place(x-1,y,z,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x,y,z,"Lattice_IO_Port",Direction.UP);
        test.place(x+1,y,z,"Signals_Constant",Direction.UP);
        check(!SignalInputs.sampled(world,BlockPos.pack(x,y,z)) && SignalInputs.level(world,x,y,z)==0,
            "a newly placed port has no settled reading before the wiring step");
    }
    void enqueue() {
        check(SignalInputs.sampled(world,BlockPos.pack(x,y,z)) && SignalInputs.level(world,x,y,z)==15,
            "the settled reading sees the adjacent constant");
        var d=port();
        d.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Signal_Card"),false);
        d.configure(Direction.UP,null,3,0);
        d.access(0,false); // Keep a non-default release setting through the restart.
        var input=d.port(Direction.UP);
        var ingot=new ItemStack("Ingredient_Bar_Copper");
        var view=new ItemStack("Lattice_View_Cell");
        check(input.insert(ingot,true)==0 && input.insert(ingot,false)==0 && input.insert(view,false)==0
            && !input.canInsertAll(java.util.List.of(cell(1),ingot)) && d.bays().isEmpty(),"reject loose items, view cells and mixed batches");
        check(input.insert(new ItemStack("Lattice_Creative_Cell"),true)==1,"preview a Creative Cell");
        check(input.insert(new ItemStack("Lattice_Fluid_Cell_1K"),true)==1 && input.insert(cell(1),true)==1
            && input.canInsertAll(java.util.Collections.nCopies(6,cell(1)))
            && !input.canInsertAll(java.util.Collections.nCopies(7,cell(1))) && d.bays().isEmpty(),
            "six media previews fill no slots and cannot count one opening twice");
        int n=0;
        for (int i=1;i<=7;i++) n+=input.insert(cell(i),false);
        check(n==6 && d.bays().getCapacity()==6 && d.result().getCapacity()==6,"queue six cells and reject a seventh");
    }
    void restart() {
        var d=port();
        check(Containers.stacks(d.result()).equals(java.util.List.of(cell(1))) && Containers.stacks(d.bays()).size()==5
            && cell(2).equals(d.bays().getItemStack((short)0)),"high signal emits only the first cell across restart");
        d.configure(Direction.UP,null,1,0);
        test.later(60,()->{
            check(Containers.stacks(d.result()).size()==6 && d.bays().isEmpty() && cell(6).equals(d.result().getItemStack((short)5)),
                "continuous high finishes the full queue in insertion order");
            check(d.port(Direction.DOWN).insert(cell(7),false)==1,"feed another cell with a full output");
        });
        test.later(80,()->{
            check(Blocks.state(world,x,y,z).equals("Waiting"),"amber input light with a blocked output");
            var output=d.port(Direction.NORTH);
            check(cell(7).equals(d.bays().getItemStack((short)0)) && Containers.stacks(d.result()).size()==6,
                "backpressure keeps the new cell on the input side");
            check(cell(1).equals(output.extract(1,s->true,false)),"pipes withdraw only finished stock");
        });
        test.later(105,()->check(d.bays().isEmpty() && cell(2).equals(d.result().getItemStack((short)0))
            && cell(7).equals(d.result().getItemStack((short)5)),"freeing one output resumes without loss or a jump in queue"));
    }
    void visit(PretendPlayer player,Runnable done) {
        player.stand(x+.5,y+1,z+2.5);
        var actor=player.ref().getReference();
        var inv=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        inv.clear();
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z)));
        test.later(4,()->{
            check(player.text("TrafficText").equals("Skip blocked") && player.text("FaceText").equals("When done") && player.text("ActionText").equals("Signal high")
                && player.slots("Fit11").contains("1 Lattice_Item_Cell_1K")
                && player.slots("PortCard0").contains("1 Lattice_Signal_Card"),"show both rows, gate and upgrade");
            player.click("Traffic");
            player.click("Face");
        });
        test.later(8,()->player.click("Face"));
        test.later(12,()->player.click("Mode"));
        test.later(16,()->player.click("Action"));
        test.later(20,()->{
            check(player.text("TrafficText").equals("In order") && player.text("FaceText").equals("When full") && player.text("ModeText").equals("Fill")
                && player.text("ActionText").equals("Signal low"),"independent transfer, release and signal policies");
            player.click("Fit11",0,false);
        });
        test.later(24,()->{
            check(Containers.stacks(inv).contains(cell(7)) && Containers.stacks(port().result()).size()==5,
                "last output can be collected individually");
            player.dismiss();
            test.later(5,done);
        });
    }
}
