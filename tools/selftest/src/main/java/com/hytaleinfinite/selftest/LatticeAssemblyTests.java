package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;

record LatticeAssemblyTests(SelfTest test,World world,int x,int y,int z) {
    private static final String COPPER="Ingredient_Bar_Copper",PRISM="Lattice_Prism",FIBRE="Lattice_Glass_Fibre";
    private static final short ZERO=0;
    private void check(boolean ok,String what) { test.expect(ok,"Lattice assembler • "+what); }
    private Device machine() { return Device.at(world,x,y,z); }
    void build() {
        test.place(x-2,y,z,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x-1,y,z,"Lattice_Pattern_Terminal",Direction.UP);
        test.place(x,y,z,"Lattice_Assembler",Direction.UP);
        test.place(x,y,z+1,"Lattice_Sky_Stone_Chest",Direction.UP);
    }
    void prepare(String recipe) {
        var encoder=Device.at(world,x-1,y,z);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        var d=machine();
        var port=d.port(Direction.EAST);
        check(port.insert(new ItemStack(PRISM),true)==0,"a network assembler has no local bill");
        check(Crafting.encode(encoder,recipe) && Containers.move(encoder.result(),ZERO,d.bays(),ZERO,1)==1,"fit an encoded fibre pattern");
        encoder.changed();
        d.changed();
        check(port.canInsertAll(List.of(new ItemStack(PRISM),new ItemStack(COPPER,2))) && d.craftingGrid().isEmpty()
            && port.insert(new ItemStack("Ingredient_Bar_Iron"),false)==0,"batch preview and rejection of an unrelated material");
        check(port.insert(new ItemStack(PRISM),false)==1 && port.insert(new ItemStack(COPPER,2),false)==2
            && ItemStack.isEmpty(port.extract(16,s->true,true)),"feed through a pipe and protect pending ingredients");
    }
    void restart() {
        var output=ItemLookup.find(world,x,y,z+1,Direction.UP).extract(100,s->true,false);
        check(new ItemStack(FIBRE,4).equals(output) && !machine().bays().isEmpty()
            && Containers.stacks(machine().craftingGrid()).equals(List.of(new ItemStack(COPPER))),
            "push four fibre to an adjacent chest and keep one unused bar through restart");
    }
    void visit(PretendPlayer player,Runnable done) {
        player.stand(x+.5,y+1,z-1.5);
        var ref=player.ref().getReference();
        var items=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        items.clear();
        items.setItemStackForSlot(ZERO,new ItemStack("Lattice_Speed_Card"),false);
        items.setItemStackForSlot((short)1,new ItemStack(PRISM,2),false);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z)));
        test.later(4,()->{
            check(player.slots("Targets").contains("1 "+COPPER) && player.text("ModeText").equals("Auto push")
                && player.text("Detail").equals("10 ticks   /   100 E per tick"),"inspect saved tray and base rate");
            check(player.text("WorkStatus").equals("Needs ingredients") && player.seen().contains("#WorkTrack")
                && !player.seen().contains("#WorkFill"),"show the missing ingredient state after restart");
            check(player.text("FaceText").equals("All sides"),"assembler starts with all output sides");
            player.click("BackFace");
        });
        test.later(8,()->{
            check(player.text("FaceText").equals("EAST"),"right-click wraps to the last output side");
            player.click("Face");
        });
        test.later(12,()->{
            check(player.text("FaceText").equals("All sides"),"forward click restores all output sides");
            player.click("Mode");
        });
        test.later(16,()->player.click("Storage",0,false));
        test.later(20,()->player.click("Storage",1,false));
        test.when(()->player.slots("OnHand").contains("4 "+FIBRE),world.getTps()*3,()->{
            check(player.text("ModeText").equals("Keep output") && player.slots("Card").contains("1 Lattice_Speed_Card")
                && player.slots("Targets").contains("1 "+PRISM) && player.slots("OnHand").contains("4 "+FIBRE)
                && player.text("Detail").equals("8 ticks   /   169 E per tick"),
                "keep the second batch in the product tray and display unused material");
            check(player.text("WorkStatus").equals("Ready   100%") && player.seen().contains("#WorkFill"),
                "a completed tray fills the assembly meter");
            player.click("Action");
            test.later(4,()->player.click("Reset"));
            test.later(8,()->{
                check(machine().craftingGrid().isEmpty() && machine().result().isEmpty() && Containers.stacks(items).size()==2
                    && Containers.stacks(items).containsAll(List.of(new ItemStack(FIBRE,4),new ItemStack(PRISM))),
                    "collect products and recover leftover materials once");
                check(!player.seen().contains("#WorkFill") && player.text("WorkStatus").equals("Needs ingredients"),
                    "collecting the tray clears the assembly meter");
                player.dismiss();
                test.later(4,done);
            });
        });
    }
}
