package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.inventory.UpdatePlayerInventory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import org.bson.BsonDocument;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeTooltipTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0, HAND=7, SUPPLY=6;
    private boolean check(boolean ok,String text) {return test.expect(ok,"Lattice tooltip • "+text);}
    private Device at(int i) {return Device.at(world,x+i,y,z);}
    private void open(PretendPlayer p,int i) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+i,y,z)));
    }

    private static final class Seen {
        volatile String bay="",bar="",inventory="",supply="",supplyBar="";
        void watch(PretendPlayer p) {
            p.observePackets(packet->{
                if (packet instanceof UpdatePlayerInventory update && update.hotbar!=null && update.hotbar.items!=null) {
                    var virtual=update.hotbar.items.get((int)SUPPLY);
                    if (virtual!=null && virtual.metadata!=null && virtual.itemId.equals("Lattice_Creative_Cell")) {
                        var stack=new ItemStack(virtual.itemId,1,BsonDocument.parse(virtual.metadata));
                        var text=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
                        if (text!=null) supplyBar=String.join("\n",BlockScreen.tooltipLines("en-US",text.getDescription()));
                    }
                    var item=update.hotbar.items.get((int)HAND);
                    if (item!=null && item.metadata!=null && item.itemId.equals("Lattice_Item_Cell_1K")) {
                        var stack=new ItemStack(item.itemId,1,BsonDocument.parse(item.metadata));
                        var text=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
                        if (text!=null) inventory=String.join("\n",BlockScreen.tooltipLines("en-US",text.getDescription()));
                    }
                }
                if (packet instanceof CustomPage page && page.commands!=null) for (var c:page.commands) {
                    if (c.data==null || c.selector==null) continue;
                    if (c.selector.equals("#Bay1.Slots") && c.data.contains("Lattice_Creative_Cell")) supply=c.data;
                    if (c.selector.equals("#Bay0.Slots") && c.data.contains("Lattice_Item_Cell_1K")) bay=c.data;
                    if (c.selector.equals("#Hotbar.Slots") && c.data.contains("Lattice_Item_Cell_1K")) bar=c.data;
                }
            });
        }
    }

    void run(PretendPlayer a,PretendPlayer b,boolean resume,Runnable done) {
        if (!resume) {
            String[] blocks={"Cell_Workbench","Drive","Interface","Creative_Energy_Cell","Terminal"};
            for (int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],UP);
        }
        test.when(()->at(2)!=null && at(2).online() && at(4)!=null && at(4).online(),160,()->{
            if (!check(at(2)!=null && at(2).online() && at(4).online(),"load drive and terminal")) {done.run();return;}
            if (!resume) {
                at(0).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_1K").withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                    new ItemDisplayMetadata(Message.raw("Pearl archive"),null)),false);
                at(0).card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Void_Card"),false);
                check(CellWorkbench.apply(at(0)).equals("Upgrade installed"),"installed Void Card");
                var stack=at(0).bays().getItemStack(SLOT);
                at(0).bays().clear();
                at(0).changed();
                at(1).bays().setItemStackForSlot(SLOT,stack,false);
                at(1).changed();
                for (int i=0;i<6;i++) {
                    int amount=i<2 ? 9 : 10-i;
                    var key=new ItemStack("Ingredient_Bar_Iron",amount).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                        new ItemDisplayMetadata(Message.raw("Sample "+i),null));
                    check(at(2).port(UP).insert(key,false)==amount,"fill variant "+i);
                }
            }
            test.later(12,()->inspect(a,b,resume,done));
        });
    }

    private ItemStack creative() {
        var bench=at(0);
        bench.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Creative_Cell"),false);
        bench.changed();
        var water=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Water");
        var named=new ItemStack("Ingredient_Bar_Copper").withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Workshop copper"),null));
        for (var key:java.util.List.of(water,named,new ItemStack("Ingredient_Bar_Iron"))) {
            bench.configure(UP,key,0,0);
            check(CellWorkbench.apply(bench).endsWith("filters saved"),"add supply "+key.getItemId());
        }
        var result=bench.bays().getItemStack(SLOT);
        bench.bays().clear();
        bench.changed();
        return result;
    }

    private void inspect(PretendPlayer a,PretendPlayer b,boolean resume,Runnable done) {
        var cell=at(1).bays().getItemStack(SLOT);
        var raw=cell.toPacket().metadata;
        var supply=creative();
        var original=supply.toPacket().metadata;
        at(1).bays().setItemStackForSlot((short)1,supply,false);
        at(1).changed();
        var left=new Seen();
        var right=new Seen();
        left.watch(a);
        right.watch(b);
        var actor=a.ref().getReference();
        var bar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType()).getInventory();
        var before=bar.getItemStack(HAND);
        var oldSupply=bar.getItemStack(SUPPLY);
        bar.setItemStackForSlot(SUPPLY,supply,false);
        bar.setItemStackForSlot(HAND,cell,false);
        for (var p:new PretendPlayer[]{a,b}) {
            p.stand(x+2.5,y+1,z+.5);
            open(p,1);
        }
        Runnable verify=()->{
            check(left.supply.contains("Water") && left.supply.contains("+2 types") && !left.supply.contains("Workshop copper")
                && left.supplyBar.contains("Water") && left.supplyBar.contains("+2 types") && !left.supplyBar.contains("Workshop copper"),
                "one supply key in the bay and inventory "+left.supplyBar.replace('\n',' '));
            check(right.supply.contains("3 filters") && !right.supply.contains("Water") && !right.supply.contains("Workshop copper"),
                "hidden supply list retains only the count");
            check(original.equals(supply.toPacket().metadata) && original.equals(bar.getItemStack(SUPPLY).toPacket().metadata)
                && supply.equals(at(1).bays().getItemStack((short)1)),"virtual tooltip never changes the configured stack");
            check(left.bay.contains("Pearl archive") && left.bay.contains("Sample 0") && left.bay.contains("+5 types")
                && !left.bay.contains("Sample 1") && !left.bay.contains("Void"),"one entry, no cards");
            check(right.bay.contains("Pearl archive") && right.bay.contains("Void") && !right.bay.contains("Sample ")
                && !right.bay.contains("+5 types"),"second visitor sees only upgrades");
            check(left.bar.contains("+5 types") && !left.bar.contains("Void") && left.inventory.contains("+5 types")
                && !left.inventory.contains("Void"),"personal hotbar and native inventory "+left.inventory.replace('\n',' '));
            check(cell==at(1).bays().getItemStack(SLOT) && CellContents.read(cell).types()==6 && cell.toPacket().metadata.equals(raw)
                && bar.getItemStack(HAND).toPacket().metadata.equals(raw),"same cartridge, six types and original cached packet");
            a.dismiss();b.dismiss();
            a.observePackets(null);b.observePackets(null);
            bar.setItemStackForSlot(HAND,before,false);
            bar.setItemStackForSlot(SUPPLY,oldSupply,false);
            at(1).bays().removeItemStackFromSlot((short)1);
            at(1).changed();
            test.later(8,()->search(a,b,done));
        };
        if (resume) {test.later(18,verify);return;}
        test.later(12,()->{
            check(left.supply.equals(right.supply) && left.supply.contains("Water") && left.supply.contains("Workshop copper")
                && left.supplyBar.contains("Water") && left.supplyBar.indexOf("Water")<left.supplyBar.indexOf("Workshop copper")
                && !left.supplyBar.contains("2147483647") && !left.supplyBar.contains(" mB"),
                "mixed supply list in filter order, no simulated amounts "+left.supplyBar.replace('\n',' '));
            check(left.bay.equals(right.bay) && left.bay.contains("Sample 4") && !left.bay.contains("Sample 5")
                && left.bay.contains("+1 type") && left.bay.contains("Void"),"five largest under both profiles");
            check(left.inventory.contains("+1 type") && left.inventory.contains("Sample 4") && !left.inventory.contains("Sample 5"),
                "native tooltip starts at five "+left.inventory.replace('\n',' '));
            a.dismiss();b.dismiss();
        });
        test.later(17,()->{open(a,4);open(b,4);});
        test.later(23,()->{a.click("Options");b.click("Options");});
        test.later(30,()->{
            check(a.text("EntriesText").equals("5 entries") && a.text("ContentsText").equals("On")
                && a.text("UpgradesText").equals("On"),"personal settings start at five with both switches on");
            a.click("Upgrades");b.click("Contents");
        });
        test.later(32,()->{
            check(a.text("ModNamesText").equals("Off") && b.text("ModNamesText").equals("Off"),
                "mod names excluded from tooltip search by default");
            b.click("ModNames");
        });
        for(int n=1;n<=5;n++) test.later(30+4*n,()->a.click("Fewer"));
        test.later(55,()->{
            check(a.text("EntriesText").equals("32 entries") && b.text("EntriesText").equals("5 entries")
                && b.text("ContentsText").equals("Off") && a.text("ContentsText").equals("On"),"one wraps down to 32 independently");
            a.click("More");
        });
        test.later(61,()->{
            check(a.text("EntriesText").equals("1 entry") && a.text("UpgradesText").equals("Off")
                && b.text("ModNamesText").equals("On") && left.inventory.contains("+1 type"),"32 wraps up to one, no changes before Save");
            a.click("Save");b.click("Save");
        });
        test.later(73,()->{a.dismiss();b.dismiss();});
        test.later(79,()->{open(a,1);open(b,1);});
        test.later(95,verify);
    }

    private void search(PretendPlayer a,PretendPlayer b,Runnable done) {
        var empty=new ItemStack("Lattice_Item_Cell_1K").withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Spare pearl"),null));
        at(0).bays().setItemStackForSlot(SLOT,empty,false);
        at(0).card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Void_Card"),false);
        var status=CellWorkbench.apply(at(0));
        var spare=at(0).bays().getItemStack(SLOT);
        at(0).bays().clear();
        at(0).changed();
        var port=at(2).port(UP);
        if (!check(status.equals("Upgrade installed") && port.insert(spare,false)==1,
                "store an empty cartridge with a Void Card")) {done.run();return;}
        open(a,4);
        open(b,4);
        test.later(8,()->{
            a.type("Search","$sparepearl $void");
            b.type("Search","$sparepearl $void");
        });
        test.later(16,()->{
            check(a.text("Page").startsWith("0 results") && b.text("Page").startsWith("1 result")
                && b.slots("Index").contains("1 Lattice_Item_Cell_1K"),
                "search follows visible upgrades "+a.text("Page")+" / "+b.text("Page"));
            a.type("Search","$sparepearl");
        });
        test.later(24,()->{
            check(a.text("Page").startsWith("1 result") && a.slots("Index").contains("1 Lattice_Item_Cell_1K"),
                "custom names remain searchable with upgrades hidden");
            a.type("Search","$sparepearl $infinite");
            b.type("Search","$sparepearl $infinite");
        });
        test.later(32,()->{
            check(a.text("Page").startsWith("0 results") && b.text("Page").startsWith("1 result")
                && b.slots("Index").contains("1 Lattice_Item_Cell_1K"),
                "only the second visitor includes the mod name in tooltip search "+a.text("Page")+" / "+b.text("Page"));
            a.type("Search","@lattice $sparepearl");
        });
        test.later(40,()->{
            check(a.text("Page").startsWith("1 result") && a.slots("Index").contains("1 Lattice_Item_Cell_1K"),
                "explicit mod selector stays available independently");
            a.type("Search","$sparepearl $63types");
            b.type("Search","$sparepearl $infinitedocs");
        });
        test.later(48,()->{
            check(a.text("Page").startsWith("1 result") && a.slots("Index").contains("1 Lattice_Item_Cell_1K")
                && b.text("Page").startsWith("0 results"),
                "item detail is searchable without the repeated docs footer "+a.text("Page")+" / "+b.text("Page"));
            a.type("Search","");
            b.type("Search","");
        });
        test.later(56,()->{
            a.dismiss();
            b.dismiss();
            check(spare.equals(port.extract(1,spare::isStackableWith,false)),"search preserves the exact cartridge");
            test.later(8,done);
        });
    }
}
