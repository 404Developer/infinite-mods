package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;

/** Storage templates are ghost keys. Disassembly returns only the real parts. */
record LatticeMediaTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron",COPPER="Ingredient_Bar_Copper";
    private static final String PORTABLE="Lattice_Portable_Item_Cell_4K",TANK="Lattice_Portable_Fluid_Cell_256K";
    private static final short SLOT=0;
    private void check(boolean ok,String what) { test.expect(ok,"Lattice media • "+what); }
    private Device node(int dx) { return Device.at(world,x+dx,y,z); }
    private void move(int a,int b) {
        if (Containers.move(node(a).bays(),SLOT,node(b).bays(),SLOT,1)!=1) throw new IllegalStateException("media transfer");
        node(a).changed();
        node(b).changed();
    }
    void build() {
        String[] blocks={"Cell_Workbench","Creative_Energy_Cell","Charger","Drive","Interface","IO_Port"};
        for (int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],Direction.UP);
    }
    void exercise() {
        var bench=node(0);
        var drive=node(3);
        var port=ItemLookup.find(world,x+4,y,z,null);
        drive.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Portable_Item_Cell_1K"),false);
        drive.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Portable_Fluid_Cell_16K"),false);
        drive.changed();
        check(port.insert(new ItemStack(IRON,9),false)==9 && port.insert(new ItemStack(COPPER,4),false)==4
            && FluidLookup.find(world,x+4,y,z,null).insert("Water",2211,false)==2211,"portable item and fluid media mount in a real drive");
        move(3,0);
        check(CellWorkbench.partition(bench,true).equals("2 filters saved") && CellWorkbench.remember(bench).equals("2 filters copied"),
            "read contents and save a two-key partition");
        bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Energy_Card"),false);
        check(CellWorkbench.apply(bench).equals("Upgrade installed"),"portable cells accept battery upgrades");
        var upgrade=new ItemStack("Lattice_Energy_Card");
        bench.card().setItemStackForSlot(SLOT,upgrade,false);
        check(CellWorkbench.apply(bench).equals("Upgrade installed") && bench.card().isEmpty(),"add a second portable battery");
        var first=bench.bays().getItemStack(SLOT);
        bench.bays().setItemStackForSlot(SLOT,ItemEnergy.with(first,339800,340000),false);
        bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Paintball_Light_Blue"),false);
        check(CellWorkbench.apply(bench).equals("Casing painted Light Blue") && ItemStack.isEmpty(bench.card().getItemStack(SLOT))
            && bench.bays().getItemStack(SLOT).getItemId().endsWith("_State_Light_Blue"),"paint a loaded cell with one paintball");
        bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Memory_4K"),false);
        check(CellWorkbench.apply(bench).equals("Upgraded to 4K") && bench.bays().getItemStack(SLOT).getItemId().equals("*"+PORTABLE+"_State_Light_Blue")
            && ItemEnergy.get(bench.bays().getItemStack(SLOT))==339800 && CellWorkbench.remember(bench).equals("2 filters copied")
            && bench.card().getItemStack(SLOT).getItemId().equals("Lattice_Memory_1K"),"trade 1K for 4K with loaded stock, battery and filters installed");
        check(CellWorkbench.apply(bench).startsWith("Use a larger") && bench.bays().getItemStack(SLOT).getItemId().equals("*"+PORTABLE+"_State_Light_Blue")
            && bench.card().getItemStack(SLOT).getItemId().equals("Lattice_Memory_1K"),"reject a downgrade without consuming either component");
        bench.card().clear();
        move(0,2);
        bench.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_1K"),false);
        check(CellWorkbench.partition(bench,false).equals("2 filters saved"),"paste a template into a different tier");
        move(0,3);
        check(port.insert(new ItemStack("Ingredient_Crystal_Cyan"),true)==0 && port.insert(new ItemStack(IRON),true)==1
            && ItemStack.isEmpty(port.extract(1,s->true,true)),"paste restricts insertion without copying items");
        exerciseTransfers(drive,node(5));
    }

    private void exerciseTransfers(Device drive,Device io) {
        var sample=new ItemStack(COPPER);
        try (var tx=drive.beginCellTransaction()) {
            check(tx.insert(sample,3000)==3000 && tx.fill("Water",128125)==128125 && tx.commit(),
                "fund a mixed I/O batch in the two installed cells");
        }
        io.access(0,false); // Both partial fills must be allowed out.
        io.configure(Direction.UP,null,0,1);
        io.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_1K"),false);
        io.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        io.changed();
        test.when(()->io.transferPeriod()==1,30,()->{
            var first=CellContents.read(io.bays().getItemStack(SLOT));
            check(first!=null && first.count(sample)==256,"first active tick fills 256 items without Speed Cards");
            test.when(()->!ItemStack.isEmpty(io.result().getItemStack((short)1)),60,()->{
                check(Blocks.state(world,x+5,y,z).equals("Fill"),"violet reader runs while filling a mixed batch");
                var items=CellContents.read(io.result().getItemStack(SLOT));
                var tank=CellContents.read(io.result().getItemStack((short)1));
                check(items!=null && items.count(sample)==3000 && tank!=null && tank.volume("Water")==130336
                    && io.bays().isEmpty(),"fill one item and one fluid cell in order");
                io.configure(Direction.UP,null,0,0);
                for(short i=0;i<3;i++) io.card().setItemStackForSlot(i,new ItemStack("Lattice_Speed_Card"),false);
                for(short i=0;i<2;i++) Containers.move(io.result(),i,io.bays(),i,1);
                io.changed();
                test.when(()->CellContents.read(drive.bays().getItemStack(SLOT)).count(sample)>0,30,()->{
                    var left=CellContents.read(io.bays().getItemStack(SLOT));
                    check(left!=null && left.count(sample)==952,"three Speed Cards deliver 2048 on the first unloading tick");
                    test.when(()->io.bays().isEmpty(),30,()->{
                        try (var tx=drive.beginCellTransaction()) {
                            check(tx.count(sample)==3000 && tx.volume("Water")==130336
                                && tx.extract(sample,3000)==3000 && tx.drain("Water",128125)==128125 && tx.commit(),
                                "return all 3000 bars and 130336 mB without changing the portable test stock");
                        }
                        check(Containers.stacks(io.result()).size()==2 && Containers.stacks(io.result()).stream()
                            .allMatch(s->CellContents.read(s).types()==0),"both finished cells are empty");
                        test.when(()->Blocks.state(world,x+5,y,z).equals("Unload"),15,()->{
                            check(Blocks.state(world,x+5,y,z).equals("Unload"),"cyan reader shows the last deposit");
                            test.when(()->Blocks.state(world,x+5,y,z).equals("Finished"),2*world.getTps(),()->{
                                check(Blocks.state(world,x+5,y,z).equals("Finished"),"green lower handle for finished cells");
                                io.card().clear();
                                io.result().clear();
                                io.changed();
                                test.when(()->Blocks.state(world,x+5,y,z).equals("Online"),20,()->check(
                                    Blocks.state(world,x+5,y,z).equals("Online"),"empty reader returns to powered idle"));
                            });
                        });
                    });
                });
            });
        });
    }
    void restart() {
        var charged=node(2).result().getItemStack(SLOT);
        check(!ItemStack.isEmpty(charged) && charged.getItemId().equals("*"+PORTABLE+"_State_Light_Blue") && ItemEnergy.get(charged)==340000,"charger and restart preserve the portable battery");
        var bench=node(0);
        bench.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_View_Cell"),false);
        check(CellWorkbench.partition(bench,false).equals("2 filters saved"),"saved workbench template survives a restart");
        bench.bays().clear();
        check(Containers.move(node(3).bays(),(short)1,bench.bays(),SLOT,1)==1
            && CellWorkbench.partition(bench,false).equals("Expected fluid filters"),"incompatible paste is rejected");
        check(CellWorkbench.partition(bench,true).equals("1 filters saved"),"auto-partition finds the stored fluid");
        bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Memory_256K"),false);
        check(CellWorkbench.apply(bench).equals("Upgraded to 256K") && bench.bays().getItemStack(SLOT).getItemId().equals(TANK)
            && bench.card().getItemStack(SLOT).getItemId().equals("Lattice_Memory_16K"),"upgrade a filled partitioned fluid cell across several tiers");
        bench.card().clear();
        for (String colour:"White Orange Magenta Light_Blue Yellow Lime Pink Gray Light_Gray Cyan Purple Blue Brown Green Red Black".split(" ")) {
            bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Lumen_Paintball_"+colour),false);
            var reply=CellWorkbench.apply(bench);
            var item=bench.bays().getItemStack(SLOT);
            check(reply.startsWith("Casing painted") && item.getItemId().equals("*"+TANK+"_State_"+colour)
                && item.getItem().getIcon().endsWith("_"+colour+".png") && item.getItem().getTexture().endsWith("_"+colour+".png")
                && item.getItem().getInteractions().containsKey(com.hypixel.hytale.protocol.InteractionType.Secondary)
                && item.getItem().getMaxStack()==1,"native fluid casing and inventory icon "+colour+" ("+reply+")");
        }
        bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Paintball_Black"),false);
        check(CellWorkbench.apply(bench).equals("Check casing colour") && !ItemStack.isEmpty(bench.card().getItemStack(SLOT)),
            "a redundant paint job costs nothing");
        bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Solvent"),false);
        check(CellWorkbench.apply(bench).equals("Casing cleaned") && bench.bays().getItemStack(SLOT).getItemId().equals(TANK)
            && CellWorkbench.remember(bench).equals("1 filters copied"),"solvent restores the original casing and keeps its partition");
        node(5).configure(Direction.DOWN,null,0,0);
        move(0,5);
        node(3).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        node(3).changed();
    }

    void visit(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var hot=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        var inv=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        short slot=hot.getActiveSlot();
        inv.clear();
        bar.setItemStackForSlot(slot,new ItemStack(PORTABLE),false);
        check(Handheld.open(player.ref(),bar,slot)==null,"an empty portable battery cannot open a session");
        bar.setItemStackForSlot(slot,node(2).result().getItemStack(SLOT),false);
        node(2).result().clear();
        node(2).changed();
        check(Handheld.disassemble(player.ref(),bar,slot).startsWith("Empty the cell") && ItemEnergy.get(bar.getItemStack(slot))==340000,
            "a loaded cell refuses disassembly without spending charge or stock");
        player.open(Handheld.open(player.ref(),bar,slot));
        test.later(4,()->{
            check(player.slots("Index").contains("9 "+IRON) && player.slots("Index").contains("4 "+COPPER)
                && ItemEnergy.get(bar.getItemStack(slot))==339990,"charged media opens, shows both keys and spends one session tick");
            player.click("Index",0,false);
        });
        test.later(8,()->player.click("Index",0,false));
        test.later(12,()->{
            check(player.slots("Index").stream().noneMatch(s->s.contains("Ingredient_Bar_"))
                && ItemEnergy.get(bar.getItemStack(slot))==339977,"withdraw both stacks for 13 E from the held battery");
            player.dismiss();
        });
        test.later(16,()->{
            var held=bar.getItemStack(slot);
            check(Handheld.disassemble(player.ref(),bar,slot).startsWith("Discharge") && bar.getItemStack(slot)==held,
                "an ordinary battery cannot take excess portable charge");
            bar.setItemStackForSlot(slot,ItemEnergy.with(held,200000,340000),false);
            long energy=ItemEnergy.get(bar.getItemStack(slot));
            var pockets=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            var filled=new java.util.ArrayList<Short>();
            var filler=new ItemStack("Lattice_Item_Cell_1K");
            for (short i=0;i<pockets.getCapacity();i++) if (ItemStack.isEmpty(pockets.getItemStack(i))) {
                pockets.setItemStackForSlot(i,filler,false);
                filled.add(i);
            }
            var intact=bar.getItemStack(slot);
            check(Handheld.disassemble(player.ref(),bar,slot).startsWith("Make room") && bar.getItemStack(slot)==intact,
                "no space leaves the active cell intact");
            for (short i:filled) pockets.removeItemStackFromSlot(i);
            String result=Handheld.disassemble(player.ref(),bar,slot);
            var all=Containers.stacks(InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK));
            check(result.equals("Cell disassembled") && bar.getItemStack(slot).getItemId().equals("Lattice_Memory_4K")
                && all.stream().anyMatch(s->s.getItemId().equals("Lattice_Energy_Cell") && ItemEnergy.get(s)==energy)
                && all.stream().filter(s->s.getItemId().equals("Lattice_Energy_Card")).mapToInt(ItemStack::getQuantity).sum()==2
                && all.stream().anyMatch(s->s.getItemId().equals("Lattice_Item_Housing"))
                && all.stream().anyMatch(s->s.getItemId().equals("Lattice_Terminal")),
                "recover the tier, housing, terminal, battery and both upgrades exactly once ("+result+")");
            var empty=node(5).result().getItemStack(SLOT);
            check(!ItemStack.isEmpty(empty) && empty.getItemId().equals(TANK)
                && FluidLookup.find(world,x+4,y,z,null).amount()==2211,"portable fluid cell empties through IO without loss");
            bar.setItemStackForSlot(slot,empty,false);
            node(5).result().clear();
            node(5).changed();
            check(Handheld.disassemble(player.ref(),bar,slot).equals("Cell disassembled")
                && bar.getItemStack(slot).getItemId().equals("Lattice_Memory_256K"),"a discharged, empty cell can be dismantled");
            done.run();
        });
    }
}
