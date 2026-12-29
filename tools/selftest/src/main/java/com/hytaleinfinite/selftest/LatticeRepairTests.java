package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;

record LatticeRepairTests(SelfTest test,World world,int x,int y,int z) {
    private static final String TOOL="Lattice_Prism_Pickaxe", ID="Lattice_Repair/"+TOOL;
    private static final String BLANK="Lattice_Blank_Pattern", ENCODED="Lattice_Encoded_Pattern";
    private static final short ZERO=0;
    private void check(boolean ok,String text) { test.expect(ok,"Lattice repair • "+text); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private static ItemStack tool(int wear) { return new ItemStack(TOOL).withDurability(wear); }
    private static ItemStack custom(int hp) { return tool(hp).withMetadata("Stamp",Codec.INTEGER,24); }
    private ItemPort port(int i) { return node(i).port(Direction.NORTH); }
    private boolean available(ItemStack sample) { return sample.equals(port(2).extract(1,sample::isStackableWith,true)); }
    void build() {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider",
            "Assembler","Crafting_Storage_1K","Crafting_Terminal","Assembler"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        test.place(x,y,z-1,"Lattice_Controller",Direction.UP);
        test.place(x+4,y,z-1,"Lattice_Pattern_Provider",Direction.UP);
        test.later(47,()->test.when(()->node(7).online() && node(4).online(),2*world.getTps(),this::queue));
    }

    private void queue() {
        var writer=node(3);
        node(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        node(1).changed();
        writer.bays().setItemStackForSlot(ZERO,new ItemStack(BLANK,4),false);
        check(!Crafting.encode(writer,"Lattice_Repair/Ingredient_Bar_Copper") && writer.bays().getItemStack(ZERO).getQuantity()==4,
            "ordinary stackable items cannot be given a repair pattern");
        for (int i:List.of(4,8)) {
            check(Crafting.encode(writer,ID) && Containers.move(writer.result(),ZERO,node(i).bays(),ZERO,1)==1,
                "write the repair pattern into station "+i);
            node(i).changed();
        }
        var assembly=node(8);
        assembly.configure(Direction.UP,null,0,1);
        check(port(8).insert(new ItemStack("Lattice_Prism_Axe"),false)==0 && port(8).insert(tool(1),true)==1
            && assembly.craftingGrid().isEmpty() && port(8).insert(tool(1),false)==1 && port(8).insert(tool(1),false)==1,
            "the pattern accepts two worn picks and refuses an axe");
        for (var s:List.of(tool(500),custom(3),tool(120),tool(1),tool(50),tool(1)))
            check(port(2).insert(s,false)==1,"store tool with "+(int)s.getDurability()+" uses");
        String result=Crafting.request(node(7),ID,2);
        check(result.startsWith("Queued") && node(6).pending()==2 && node(6).reserved(tool(1))==2
            && node(6).reserved(tool(50))==1 && node(6).reserved(tool(120))==1
            && available(tool(500)) && available(custom(3)),"reserve only the four ordinary worn items ("+result+" / "+node(6).status()+")");
        check(Crafting.encode(writer,ID) && Containers.move(writer.result(),ZERO,node(5).bays(),ZERO,1)==1,"hold the CPU until restart");
        node(5).changed();
        test.later(26,()->{
            check(tool(27).equals(port(8).extract(1,s->true,false)) && assembly.craftingGrid().isEmpty(),
                "the fitted pattern uses actual durability, 1 + 1 + 25");
            port(8).insert(custom(340),false);
            port(8).insert(tool(190),false);
        });
        test.later(54,()->check(Containers.stacks(assembly.craftingGrid()).size()==2 && assembly.result().isEmpty(),
            "a different stamp keeps the tools separate"));
    }

    void restart() {
        check(node(6).pending()==2 && node(6).reserved(tool(1))==2 && node(6).reserved(tool(120))==1,
            "both exact pairs and the batch count survived shutdown");
        // A stale entry bears the real ID but is the wrong pattern family.
        var stale=Device.at(world,x+4,y,z-1);
        stale.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Processing_Pattern").withMetadata("LatticeRecipe",Codec.STRING,ID),false);
        stale.changed();
        // The stale provider is directly north. Keep that connection so it
        // really can compete for the same order while the real one is locked.
        node(4).configure(null,null,1,0);
        node(5).bays().clear();
        node(5).changed();
        var assembly=node(8);
        assembly.craftingGrid().setItemStackForSlot((short)1,custom(190),false);
        assembly.changed();
        test.later(22,()->{
            check(stale.online() && node(4).online() && stale.channelsTo(node(4))>=0 && node(6).pending()==2 && node(6).reserved(tool(1))==2
                && node(6).status().contains("locked"),"a mismatched pattern with the correct ID cannot bypass a locked provider ("+node(6).status()+")");
            node(4).configure(null,null,0,0);
        });
        test.later(86,()->{
            check(node(6).pending()==0 && available(tool(27)) && available(tool(195)) && available(tool(500)) && available(custom(3))
                && !available(tool(50)) && !available(tool(1)),"the second pair cannot consume the first batch's output ("+node(6).status()+")");
            check(custom(500).equals(port(8).extract(1,s->true,false)),"matching metadata survives and durability is capped");
        });
    }

    private void open(PretendPlayer p,int station) {
        p.stand(x+station+.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+station,y,z)));
    }

    void visit(PretendPlayer p,Runnable done) {
        var actor=p.ref().getReference();
        var carried=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        var saved=carried.clone();
        carried.clear();
        carried.setItemStackForSlot(ZERO,tool(500),false);
        carried.setItemStackForSlot((short)1,custom(1),false);
        carried.setItemStackForSlot((short)2,custom(2),false);
        open(p,3);
        test.later(3,()->p.click("Tab0"));
        test.later(6,()->p.click("Storage",0,true));
        test.later(11,()->{
            check(p.text("Summary").contains("5%") && tool(500).equals(carried.getItemStack(ZERO)),
                "right-click selects a tool without consuming it ("+p.text("Summary")+")");
            p.click("Action");
        });
        test.later(17,()->{
            var pattern=node(3).result().getItemStack(ZERO);
            check(!ItemStack.isEmpty(pattern) && ENCODED.equals(pattern.getItemId()) && node(3).bays().isEmpty()
                && ID.equals(pattern.getFromMetadataOrNull("LatticeRecipe",Codec.STRING)),"one blank paid for the selected repair");
            p.dismiss();
        });
        test.later(21,()->open(p,7));
        test.later(26,()->p.click("Source"));
        test.later(31,()->p.click("Source"));
        test.later(36,()->p.click("Traffic"));
        test.later(41,()->p.click("Storage",1,false));
        test.later(46,()->p.click("Storage",2,false));
        test.later(52,()->{
            check(p.slots("CraftResult").contains("1 "+TOOL) && p.text("Summary").contains("28"),
                "preview uses the selected pair, 1 + 2 + 25 ("+p.text("Summary")+")");
            p.click("CraftResult",0,false);
        });
        test.later(59,()->{
            check(node(7).craftingGrid().isEmpty() && Containers.stacks(carried).contains(custom(28))
                && Containers.stacks(carried).size()==2 && available(tool(27)) && available(tool(195)),
                "manual repair leaves the network and the sample untouched");
            p.dismiss();
            carried.clear();
            Containers.copy(saved,carried);
            test.later(5,done);
        });
    }
}
