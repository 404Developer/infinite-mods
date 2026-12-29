package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;

record LatticeRefitGridTests(SelfTest test,World world,int x,int y,int z) {
    private static final String RADIO="Lattice_Wireless_Terminal";
    private static final String UPGRADED="Lattice_Wireless_Crafting_Terminal";
    private static final String CARD="Lattice_Energy_Card";
    private static final short ZERO=0;
    private Device at(int n) { return Device.at(world,x+n,y,z); }
    private ItemContainer tray() { return at(3).craftingGrid(); }
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice grid refit • "+text); }
    private void grid(PretendPlayer p) {
        test.later(4,()->p.click("Source"));
        test.later(8,()->p.click("Source"));
        test.later(12,()->p.click("Traffic"));
    }
    private void move(PretendPlayer p) {
        for (int i=0;i<3;i++) {
            int from=i;
            test.later(17+i*4,()->p.click("Storage",from,false));
        }
    }
    private static ItemStack find(ItemContainer items,String id) {
        return Containers.stacks(items).stream().filter(s->s.getItemId().equals(id)).findFirst().orElse(null);
    }
    private static boolean named(ItemStack item) {
        var tag=item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        return tag!=null && tag.getName()!=null && "Estuary".equals(tag.getName().getRawText());
    }
    void visit(PretendPlayer p,Runnable done) {
        var actor=p.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var storage=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        tray().clear();
        at(3).changed();
        p.stand(x+3.5,y+1,z+1.5);
        var original=Handheld.pair(at(4),new ItemStack(RADIO));
        if (!check(original!=null,"pair the normal wireless terminal")) { done.run(); return; }
        var named=original.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(Message.raw("Estuary"),null));
        storage.setItemStackForSlot(ZERO,named,false);
        storage.setItemStackForSlot((short)1,new ItemStack(CARD),false);
        storage.setItemStackForSlot((short)2,new ItemStack(CARD),false);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        grid(p);
        move(p);
        test.later(31,()->{
            check(p.slots("CraftResult").contains("1 "+RADIO) && bag.isEmpty(),"preview two battery cards "+p.slots("CraftGrid"));
            for (short i=0;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,new ItemStack("Lattice_Item_Cell_1K"),false);
            p.click("CraftResult",0,false);
        });
        test.later(37,()->{
            check(p.text("Reply").contains("Make room") && named.equals(find(tray(),RADIO))
                && Containers.stacks(tray()).size()==3,"full bag leaves both cards and paired radio in the tray");
            bag.clear();
            p.click("Action");
        });
        test.later(44,()->{
            var fitted=find(bag,RADIO);
            if (!check(fitted!=null && named(fitted) && tray().isEmpty() && ItemEnergy.get(fitted)==ItemEnergy.get(original)
                    && Rechargeable.find(fitted).capacity()==4_800_000,"fit two cards in one craft "+p.text("Reply"))) {
                p.dismiss(); done.run(); return;
            }
            var full=ItemEnergy.with(fitted,4_700_000,4_800_000)
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(Message.raw("Estuary"),null));
            bag.clear();
            tray().setItemStackForSlot((short)7,full,false);
            at(3).changed();
            test.later(9,()->upgrade(p,full,bag,done));
        });
    }

    private void upgrade(PretendPlayer p,ItemStack terminal,ItemContainer bag,Runnable done) {
        check(!p.slots("CraftResult").contains("1 "+CARD) && terminal.equals(tray().getItemStack((short)7)),
            "reject card removal while it holds charge");
        var chip=new ItemStack("Lattice_Calculation_Processor",2);
        tray().setItemStackForSlot((short)2,chip,false);
        tray().setItemStackForSlot((short)5,new ItemStack("Bench_WorkBench"),false);
        at(3).changed();
        test.later(10,()->{
            check(p.slots("CraftResult").contains("1 "+UPGRADED),"Workbench and Calculation Processor offer wireless crafting");
            p.click("CraftResult",0,true);
        });
        test.later(17,()->{
            var item=find(bag,UPGRADED);
            check(item!=null && named(item) && ItemEnergy.get(item)==4_700_000 && Rechargeable.find(item).capacity()==4_800_000
                && Handheld.link(world,item,x+3.5,y+1,z+1.5)==at(4),"wireless grid upgrade keeps name, pairing, energy and both cards");
            check(Containers.stacks(tray()).equals(java.util.List.of(chip.withQuantity(1))) && Containers.stacks(bag).size()==1,
                "one processor left and one result");
            var cases=new java.util.ArrayDeque<Upgrade>();
            int[] ranks={1,4,16,64,256};
            for (boolean portable:new boolean[]{false,true}) for (boolean liquid:new boolean[]{false,true})
                for (int old:ranks) for (int next:ranks) if (next>old) cases.add(new Upgrade(old,next,portable,liquid));
            refit(p,bag,cases,done);
        });
    }

    private record Upgrade(int old,int next,boolean portable,boolean liquid) {
        String id(int size) {
            return "Lattice_"+(portable ? "Portable_" : "")+(liquid ? "Fluid_" : "Item_")+"Cell_"+size+"K";
        }
    }

    private void refit(PretendPlayer p,ItemContainer bag,java.util.ArrayDeque<Upgrade> cases,Runnable done) {
        var bill=cases.pollFirst();
        if (bill==null) {
            p.dismiss();
            test.later(6,()->portable(p,bag,done));
            return;
        }
        bag.clear();
        tray().clear();
        var drive=at(1);
        var saved=drive.bays().getItemStack(ZERO);
        var sample=new ItemStack("Ingredient_Bar_Iron").withMetadata("Order",com.hypixel.hytale.codec.Codec.INTEGER,448);
        var cell=new ItemStack(bill.id(bill.old));
        if (bill.portable) cell=ItemEnergy.with(cell,7921,80000);
        drive.bays().setItemStackForSlot(ZERO,cell,false);
        drive.changed();
        try (var tx=at(2).beginCellTransaction()) {
            long moved=bill.liquid ? tx.fill("Water",67001) : tx.insert(sample,831);
            if (!check(moved==(bill.liquid ? 67001 : 831) && tx.commit(),"load "+bill.id(bill.old))) {
                done.run();
                return;
            }
            cell=drive.bays().getItemStack(ZERO);
        } finally {
            drive.bays().setItemStackForSlot(ZERO,saved,false);
            drive.changed();
        }
        short position=(short)(cases.size()%9);
        short part=(short)((position+4)%9);
        var upgrade=new ItemStack("Lattice_Memory_"+bill.next+"K",2);
        tray().setItemStackForSlot(position,cell,false);
        tray().setItemStackForSlot(part,upgrade,false);
        at(3).changed();
        var id=bill.id(bill.next);
        test.when(()->p.slots("CraftResult").contains("1 "+id),25,()->{
            p.click("CraftResult",0,false);
            test.when(()->find(bag,id)!=null,15,()->{
                var item=find(bag,id);
                var data=CellContents.read(item);
                boolean ok=data!=null && data.capacityBytes()==bill.next*1024 && data.types()==1
                    && (bill.liquid ? data.volume("Water")==67001 : data.count(sample)==831)
                    && ItemEnergy.get(item)==(bill.portable ? 7921 : 0)
                    && new ItemStack("Lattice_Memory_"+bill.old+"K").equals(tray().getItemStack(position))
                    && upgrade.withQuantity(1).equals(tray().getItemStack(part))
                    && Containers.stacks(tray()).size()==2 && Containers.stacks(bag).size()==1;
                if (!check(ok,bill.id(bill.old)+" to "+bill.next+"K keeps contents and returns the old memory "+p.text("Reply"))) {
                    p.dismiss(); done.run(); return;
                }
                refit(p,bag,cases,done);
            });
        });
    }

    private void portable(PretendPlayer p,ItemContainer bag,Runnable done) {
        var actor=p.ref().getReference();
        var hot=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var storage=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        tray().clear();
        at(3).changed();
        String tool="Lattice_Matter_Cannon", card="Lattice_Speed_Card";
        storage.setItemStackForSlot(ZERO,new ItemStack(tool),false);
        storage.setItemStackForSlot((short)1,new ItemStack(card),false);
        bar.setItemStackForSlot(slot,Handheld.pair(at(4),new ItemStack(UPGRADED)),false);
        p.open(Handheld.open(p.ref(),bar,slot));
        grid(p);
        test.later(17,()->p.click("Storage",0,false));
        test.later(22,()->p.click("Storage",1,false));
        test.later(29,()->{
            check(p.slots("CraftResult").contains("1 "+tool),"wireless preview for a cannon and Speed Card");
            p.click("CraftResult",0,false);
        });
        test.later(36,()->{
            int index=p.slots("Hotbar").indexOf("1 "+tool);
            String list=index>=0 ? "Hotbar" : "Storage";
            if (index<0) index=p.slots(list).indexOf("1 "+tool);
            if (check(index>=0 && find(bag,card)==null && tray().isEmpty(),"one upgrade on the portable grid "+p.text("Reply")))
                p.click(list,index,false);
        });
        test.later(43,()->{
            check(p.slots("CraftResult").contains("1 "+card),"a single upgraded device offers its first card");
            p.click("Action");
        });
        test.later(51,()->{
            check(p.slots("CraftGrid").getFirst().equals("1 "+tool) && find(bag,card)!=null && find(bag,tool)==null
                && tray().isEmpty() && !p.slots("CraftResult").contains("1 "+card),"wireless removal returns the device to its own slot");
            p.click("Mode");
        });
        test.later(57,()->{
            check(find(bag,tool)!=null && find(bag,card)!=null,"recover one device and one upgrade");
            p.dismiss();
            test.later(4,done);
        });
    }
}
