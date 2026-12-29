package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.NetworkTool;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.lattice.Monitor;
import org.joml.Vector3i;

record LatticeMemoryTests(SelfTest test,World world,int x,int y,int z) {
    private static final String SPEED="Lattice_Speed_Card", FUZZY="Lattice_Fuzzy_Card", CRAFT="Lattice_Crafting_Card";
    private static final String BLANK="Lattice_Blank_Pattern", COPPER="Ingredient_Bar_Copper";
    private static final short ZERO=0;
    private void check(boolean ok,String what) { test.expect(ok,"Lattice tool • "+what); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private static int count(ItemContainer inv,String item) {
        return Containers.stacks(inv).stream().filter(s->s.getItemId().equals(item)).mapToInt(ItemStack::getQuantity).sum();
    }
    // Two buses, two Interfaces, two providers and a terminal.
    // All seven channels occupy all nine nodes at one E per 128 hops per tick.
    static final double DRAW_PER_STEP=6*4+2+7*9/32.0;

    static boolean nearRate(String label,boolean perTick) {
        String[] fields=label.trim().split("\\s+");
        if (fields.length!=3) return false;
        try {
            // At most one integer E of cable rounding across a window of 4-6 steps.
            double perSecond=Double.parseDouble(fields[1])*(perTick ? 20 : 1);
            return Math.abs(perSecond-DRAW_PER_STEP*5)<=1.35;
        } catch (NumberFormatException invalid) { return false; }
    }
    private void open(PretendPlayer p,int i) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+i,y,z)));
    }

    void build() {
        String[] line={"Resonance_Generator","Energy_Cell","Export_Bus","Export_Bus","Interface","Interface",
            "Pattern_Terminal","Pattern_Provider","Pattern_Provider"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        node(2).card().setItemStackForSlot(ZERO,new ItemStack(SPEED),false);
        node(2).card().setItemStackForSlot((short)1,new ItemStack(FUZZY),false);
        node(2).priority(87);
        node(2).configure(Direction.UP,new ItemStack(COPPER),21,0);
        node(2).addSample(new ItemStack("Ingredient_Bar_Iron"));
        node(3).card().setItemStackForSlot(ZERO,new ItemStack(CRAFT),false);
        node(4).requestStock(0,new ItemStack(COPPER),false,7);
        node(4).requestStock(1,new ItemStack("Infinite_Canister_Water"),true,700);
        node(4).card().setItemStackForSlot(ZERO,new ItemStack(FUZZY),false);
        node(4).priority(84);
    }

    @SuppressWarnings("deprecation")
    private void validate(ItemStack item) {
        ItemMetadataValidation.requireValid(item.getMetadata());
        check(item.getMetadata()!=null,"physical item passes server metadata checks");
    }

    void visit(PretendPlayer p,String recipe,Runnable done) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var bag=store.getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        var all=InventoryComponent.getCombined(store,actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var previous=new ItemStack[all.getCapacity()];
        for (short i=0;i<previous.length;i++) previous[i]=all.getItemStack(i);
        all.clear();
        p.stand(x+4.5,y+1,z+.5);
        bar.setItemStackForSlot(slot,new ItemStack("Lattice_Network_Tool"),false);
        bag.setItemStackForSlot(ZERO,new ItemStack("Lattice_Memory_Card"),false);
        bag.setItemStackForSlot((short)1,new ItemStack(SPEED),false);
        bag.setItemStackForSlot((short)2,new ItemStack(FUZZY),false);
        p.open(NetworkTool.open(p.ref(),bar,slot,new Vector3i(x,y,z)));
        test.later(5,()->{
            check(p.slots("Kit").size()==9 && p.slots("Parts").contains("2 Lattice_Export_Bus")
                && p.text("Channels").startsWith("7 / 7"),"nine physical slots with grouped parts and assigned channels ("+p.text("Channels")+")");
            p.click("Storage",1,false);
        });
        test.later(10,()->p.click("Storage",2,false));
        test.later(15,()->{
            check(p.slots("Kit").contains("1 "+SPEED) && p.slots("Kit").contains("1 "+FUZZY) && count(bag,SPEED)==0,
                "both cards leave pocket storage once ("+p.text("Reply")+")");
            validate(bar.getItemStack(slot));
            p.click("Kit",1,false);
        });
        test.later(21,()->p.click("Parts",p.slots("Parts").indexOf("2 Lattice_Export_Bus"),false));
        test.later(world.getTps()+10,()->{
            check(count(all,FUZZY)==1 && !p.slots("Kit").contains("1 "+FUZZY),"return one packed card");
            check(p.text("Supply").endsWith(" 400.00 E/s") && nearRate(p.text("Draw"),false)
                && p.text("Capacity").contains("204225 E stored"),"supply, load and capacity ("+p.text("Supply")+", "+p.text("Draw")+", "+p.text("Capacity")+")");
            check(p.text("Detail").contains("2 × Export Bus") && p.text("PartRate").endsWith("40.00 E/s"),
                "combined Export Bus upkeep excludes active work ("+p.text("PartRate")+")");
            p.click("Units");
        });
        test.later(world.getTps()+15,()->{
            check(p.text("Supply").endsWith(" 20.00 E/tick") && nearRate(p.text("Draw"),true),"toggle rate units");
            check(p.text("PartRate").endsWith(" 2.00 E/tick"),"selected component rates switch units");
            p.click("Units");
        });
        test.later(world.getTps()+21,()->{
            check(p.text("PartRate").endsWith(" 40.00 E/s"),"restore default rates before the next Controller");
            var packed=bar.getItemStack(slot);
            bar.setItemStackForSlot(slot,null,false);
            test.later(6,()->{
                check(!p.hasPage() && count(all,SPEED)==0,"unequipping the tool closes the page without loose duplicates");
                bag.setItemStackForSlot((short)4,packed,false);
                transfer(p,bag,all,recipe,()->{
                    for (short i=0;i<previous.length;i++) all.setItemStackForSlot(i,previous[i],false);
                    done.run();
                });
            });
        });
    }

    private void transfer(PretendPlayer p,ItemContainer bag,ItemContainer all,String recipe,Runnable done) {
        open(p,2);
        test.later(5,()->p.click("Storage",0,false));
        test.later(10,()->{
            validate(bag.getItemStack(ZERO));
            p.dismiss();
            bag.setItemStackForSlot((short)1,null,false);
            check(count(all,FUZZY)==0,"no spare fuzzy card");
        });
        test.later(14,()->open(p,3));
        test.later(18,()->p.click("Storage",0,true));
        test.later(23,()->{
            check(p.text("Reply").contains("Fuzzy") && count(node(3).card(),SPEED)==1 && count(node(3).card(),FUZZY)==0 && node(3).priority()==87,
                "missing fuzzy applies the first upgrade and settings ("+p.text("Reply")+")");
            bag.setItemStackForSlot((short)2,new ItemStack(FUZZY),false);
            p.click("ToolToggle");
        });
        test.later(29,()->{
            check(p.slots("ToolSlots").contains("1 "+CRAFT) && !p.slots("ToolSlots").contains("1 "+SPEED),
                "the tool pays for one speed and recovers the displaced card even with a partial paste");
            p.click("Storage",0,true);
        });
        test.later(35,()->{
            check(count(node(3).card(),SPEED)==1 && count(node(3).card(),FUZZY)==1 && count(node(2).card(),SPEED)==1
                && count(all,FUZZY)==0 && node(3).priority()==87,"pay from tool and pocket with source intact ("+p.text("Reply")+")");
            // The second paste paid only from loose stock. Keep the same tool open.
            check(p.text("ToolText").equals("Hide cards"),"the partial paste leaves the returned card accessible");
        });
        test.later(40,()->{
            check(p.slots("ToolSlots").contains("1 "+CRAFT),"return displaced card to tool");
            p.click("ToolSlots",0,false);
        });
        test.later(45,()->{
            check(count(node(3).card(),CRAFT)==1 && !p.slots("ToolSlots").contains("1 "+CRAFT),"fit directly from the tool tray");
            p.dismiss();
            test.place(x+9,y,z,"Lattice_Import_Bus",Direction.SOUTH);
            bag.setItemStackForSlot((short)1,new ItemStack(SPEED),false);
            bag.setItemStackForSlot((short)2,new ItemStack(FUZZY),false);
        });
        test.later(55,()->open(p,9));
        test.later(60,()->p.click("Storage",0,true));
        test.later(65,()->{
            check(p.text("Reply").contains("filters") && p.slots("Index").contains("1 "+COPPER)
                && p.slots("Index").contains("1 Ingredient_Bar_Iron") && node(9).threshold()==21
                && node(9).priority()!=87 && count(node(9).card(),SPEED)==1 && count(node(9).card(),FUZZY)==1
                && count(all,FUZZY)==0 && count(all,SPEED)==0,
                "Export to Import transfers common filters and paid upgrades only ("+p.text("Reply")+" "+p.slots("Index")+")");
            p.dismiss();
        });
        test.later(69,()->open(p,4));
        test.later(74,()->p.click("Storage",0,false));
        test.later(79,()->{
            p.dismiss();
            bag.setItemStackForSlot((short)2,new ItemStack(FUZZY),false);
        });
        test.later(83,()->open(p,5));
        test.later(88,()->p.click("Storage",0,true));
        test.later(94,()->{
            check(node(5).priority()==84 && count(node(5).card(),FUZZY)==1 && p.slots("Targets").contains("7 "+COPPER)
                && p.slots("Targets").contains("700 Infinite_Canister_Water") && node(5).bays().isEmpty(),
                "interface copies both targets and spends one upgrade without creating stock ("+p.slots("Targets")+")");
            p.dismiss();
            sharedLists(p,bag,all,()->patterns(p,bag,all,recipe,done));
        });
    }

    private void sharedLists(PretendPlayer p,ItemContainer bag,ItemContainer all,Runnable next) {
        var actor=p.ref().getReference();
        var hand=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hand.getInventory();
        short slot=hand.getActiveSlot();
        check(Containers.move(bag,ZERO,bar,slot,1)==1,"hold the saved Interface settings");
        var bus=new Vector3i(x+9,y,z);
        var pasted=Monitor.memory(p.ref(),world,bus,Direction.SOUTH,true);
        check(pasted.contains("filters") && node(9).threshold()==21 && count(node(9).card(),SPEED)==1,
            "Interface to Import keeps the bus setting and Speed Card ("+pasted+")");
        node(5).requestStock(8,new ItemStack("Rock_Stone"),false,12);
        var saved=Monitor.memory(p.ref(),world,bus,Direction.SOUTH,false);
        pasted=Monitor.memory(p.ref(),world,new Vector3i(x+5,y,z),Direction.UP,true);
        var targets=node(5).stockTargets();
        check(saved.equals("Settings saved") && pasted.contains("filters")
            && ResourceStack.item(new ItemStack(COPPER),1).equals(targets.get(0))
            && ResourceStack.fluid("Water",1).equals(targets.get(1)) && targets.get(8)==null
            && node(4).stockTargets().get(1).amount()==700 && node(5).priority()==84,
            "mixed filters round-trip as one bar and one mB, replacing stale requests only ("+pasted+")");
        test.place(x+3,y,z,"Lattice_Assembler",Direction.UP);
        test.later(12,()->{
            var source=node(3).card();
            for (short i=0;i<5;i++) source.setItemStackForSlot(i,new ItemStack(SPEED),false);
            node(9).card().clear();
            bag.setItemStackForSlot((short)1,new ItemStack(SPEED,8),false);
            var read=Monitor.memory(p.ref(),world,new Vector3i(x+3,y,z),Direction.UP,false);
            var wrote=Monitor.memory(p.ref(),world,bus,Direction.SOUTH,true);
            check(read.equals("Settings saved") && wrote.startsWith("Settings applied") && count(node(9).card(),SPEED)==4
                && count(source,SPEED)==5 && count(all,SPEED)==4,"five Assembler upgrades fit and spend only four on a bus ("+wrote+")");
            check(Containers.move(bar,slot,bag,ZERO,1)==1,"put the Memory Card back in storage");
            bag.setItemStackForSlot((short)1,null,false);
            next.run();
        });
    }

    private void patterns(PretendPlayer p,ItemContainer bag,ItemContainer all,String recipe,Runnable done) {
        var encoder=node(6);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack(BLANK,2),false);
        check(Crafting.encode(encoder,recipe),"encode the source recipe");
        var first=encoder.result().getItemStack(ZERO);
        encoder.result().clear();
        check(Crafting.encodeProcess(encoder,java.util.List.of(new ItemStack(COPPER)),java.util.List.of(new ItemStack("Ingredient_Bar_Gold"))),
            "encode a processing pattern");
        var second=encoder.result().getItemStack(ZERO);
        encoder.result().clear();
        node(7).bays().setItemStackForSlot(ZERO,first,false);
        node(7).bays().setItemStackForSlot((short)8,second,false);
        for (short i=0;i<3;i++) node(8).bays().setItemStackForSlot(i,first,false);
        test.later(4,()->open(p,7));
        test.later(9,()->p.click("Storage",0,false));
        test.later(14,()->{
            validate(bag.getItemStack(ZERO));
            p.dismiss();
            for (short i=0;i<all.getCapacity();i++) if (ItemStack.isEmpty(all.getItemStack(i)))
                all.setItemStackForSlot(i,new ItemStack("Rock_Stone",100),false);
        });
        test.later(18,()->open(p,8));
        test.later(23,()->p.click("Storage",0,true));
        test.later(28,()->{
            check(p.text("Reply").contains("room") && Containers.stacks(node(8).bays()).size()==3 && count(all,BLANK)==0,
                "a full pocket leaves the old provider untouched ("+p.text("Reply")+")");
            bag.setItemStackForSlot((short)1,null,false);
        });
        test.later(33,()->p.click("Storage",0,true));
        test.later(38,()->{
            var target=node(8).bays();
            check(Containers.stacks(target).size()==2 && first.equals(target.getItemStack(ZERO))
                && second.equals(target.getItemStack((short)8)) && count(all,BLANK)==1,"three patterns become two with one blank returned");
            target.clear();
        });
        test.later(43,()->p.click("Storage",0,true));
        test.later(48,()->{
            check(first.equals(node(8).bays().getItemStack(ZERO)) && Containers.stacks(node(8).bays()).size()==1
                && count(all,BLANK)==0 && p.text("Reply").contains("1 blank pattern"),
                "one blank restores one of two patterns and names the shortage ("+p.text("Reply")+")");
            bag.setItemStackForSlot((short)1,new ItemStack(BLANK),false);
        });
        test.later(53,()->p.click("Storage",0,true));
        test.later(59,()->{
            check(Containers.stacks(node(8).bays()).size()==2 && count(all,BLANK)==0 && first.equals(node(8).bays().getItemStack(ZERO))
                && second.equals(node(8).bays().getItemStack((short)8)),"retry spends only the outstanding blank and keeps both encoded recipes");
            p.dismiss();
            test.place(x+9,y,z,"Lattice_Smart_Cable",Direction.UP);
            bag.setItemStackForSlot((short)1,new ItemStack(BLANK,2),false);
            test.later(10,()->{
                var actor=p.ref().getReference();
                var hand=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
                var bar=hand.getInventory();
                short slot=hand.getActiveSlot();
                var at=new Vector3i(x+9,y,z);
                bar.setItemStackForSlot(slot,new ItemStack("Lattice_Pattern_Provider"),false);
                check(Monitor.use(p.ref(),world,at,Direction.NORTH,false) && ItemStack.isEmpty(bar.getItemStack(slot))
                    && node(9).part(Direction.NORTH)!=null && !p.hasPage(),"use on a cable face mounts one provider without opening a panel");
                node(9).configure(Direction.UP,null,0,0);
            });
            test.later(23,()->check(Monitor.use(p.ref(),world,new Vector3i(x+9,y,z),Direction.NORTH,false),
                "open the provider mounted on the north cable face"));
            test.later(29,()->p.click("Storage",0,true));
            test.later(35,()->{
                var fitted=node(9).part(Direction.NORTH);
                check(fitted!=null && first.equals(fitted.bays().getItemStack(ZERO)) && second.equals(fitted.bays().getItemStack((short)8))
                    && count(all,BLANK)==0 && count(node(9).bays(),"Lattice_Pattern_Provider")==1,
                    "paste onto a fitting without replacing its side or copying the substrate ("+p.text("Reply")+")");
                p.dismiss();
                test.later(5,()->cardInWorld(p,done));
            });
        });
    }

    private void cardInWorld(PretendPlayer p,Runnable done) {
        var actor=p.ref().getReference();
        var hand=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hand.getInventory();
        short slot=hand.getActiveSlot();
        var at=new Vector3i(x+9,y,z);
        bar.setItemStackForSlot(slot,new ItemStack("Lattice_Item_Tunnel",2),false);
        check(Monitor.use(p.ref(),world,at,Direction.WEST,false) && Monitor.use(p.ref(),world,at,Direction.SOUTH,false)
            && ItemStack.isEmpty(bar.getItemStack(slot)),"one housing per cable face");
        var source=node(9).part(Direction.WEST);
        var target=node(9).part(Direction.SOUTH);
        if (source==null || target==null) { done.run(); return; }
        for (String id:new String[]{"Lattice_Charged_Staff","Lattice_Portable_Item_Cell_1K","Lattice_Wireless_Terminal"}) {
            source.tune(new ItemStack("Lattice_Interface"));
            var sample=com.hytaleinfinite.api.energy.Rechargeable.find(new ItemStack(id)).add(100);
            bar.setItemStackForSlot(slot,sample,false);
            check(Monitor.use(p.ref(),world,at,Direction.WEST,false) && source.medium().equals("Power_Tunnel")
                && sample.equals(bar.getItemStack(slot)) && !p.hasPage(),"power attunement preserves "+id);
        }
        bar.setItemStackForSlot(slot,new ItemStack("Lattice_Memory_Card"),false);
        var saved=Monitor.memory(p.ref(),world,at,Direction.WEST,false);
        check(saved.equals("Settings saved") && source.threshold()>0,"save the input on the selected face ("+saved+")");
        var pasted=Monitor.memory(p.ref(),world,at,Direction.SOUTH,true);
        check(pasted.equals("Settings applied") && target.medium().equals("Power_Tunnel")
            && target.threshold()==source.threshold() && !p.hasPage(),"paste to another face without opening its panel ("+pasted+")");
        if (saved.equals("Settings saved")) validate(bar.getItemStack(slot));
        p.stand(x+20.5,y+1,z+.5);
        check(Monitor.memory(p.ref(),world,at,Direction.NORTH,false).equals("Access denied"),"reject a distant Memory Card action");
        p.stand(x+4.5,y+1,z+.5);
        test.later(5,done);
    }
}
