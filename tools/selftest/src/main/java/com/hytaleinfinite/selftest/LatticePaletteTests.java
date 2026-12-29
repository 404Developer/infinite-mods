package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.lattice.Handheld;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.item.Containers;
import java.util.HashSet;

record LatticePaletteTests(SelfTest test) {
    private static final long BASE=Long.getLong("lattice.testApplicatorBase",20_000);
    private static final long FULL=17*BASE;
    private void check(boolean ok,String label) { test.expect(ok,"Lattice palette • "+label); }
    private void give(PretendPlayer player,String expected,Runnable next) {
        player.forgetMessages();
        var issued=CommandManager.get().handleCommand(player.ref(),"lattice palette");
        test.when(issued::isDone,100,()->{
            check(!issued.isCompletedExceptionally() && player.messages().stream().anyMatch(s->s.contains(expected)),
                "command reply "+player.messages());
            next.run();
        });
    }

    void visit(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var items=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var saved=new ItemStack[items.getCapacity()];
        for (short i=0;i<items.getCapacity();i++) saved[i]=items.getItemStack(i);
        var mode=actor.getStore().getComponent(actor,Player.getComponentType()).getGameMode();
        items.clear();
        if (mode!=GameMode.Adventure) Player.setGameMode(actor,GameMode.Adventure,actor.getStore());
        give(player,"Creative mode required",()->{
            check(items.isEmpty(),"no survival grant");
            Player.setGameMode(actor,GameMode.Creative,actor.getStore());
            for (short i=0;i<items.getCapacity();i++) items.setItemStackForSlot(i,new ItemStack("Rock_Stone"),false);
            give(player,"Inventory full",()->{
                var stacks=Containers.stacks(items);
                check(stacks.size()==saved.length && stacks.stream().allMatch(s->s.equals(new ItemStack("Rock_Stone"))),
                    "no spare slot, nothing overwritten");
                items.clear();
                give(player,"Colour Applicator loaded",()->{
                    var tools=Containers.stacks(items);
                    Runnable restore=()->{
                        items.clear();
                        for (short i=0;i<saved.length;i++) if (!ItemStack.isEmpty(saved[i])) items.setItemStackForSlot(i,saved[i],false);
                        Player.setGameMode(actor,mode,actor.getStore());
                        done.run();
                    };
                    if (tools.size()==1) {
                        inspect(tools.getFirst());
                        items.clear();
                        picker(player,tools.getFirst(),restore);
                    } else {
                        check(false,"expected one loaded tool, received "+tools.size());
                        restore.run();
                    }
                });
            });
        });
    }

    @SuppressWarnings("deprecation")
    private void picker(PretendPlayer p,ItemStack tool,Runnable done) {
        var actor=p.ref().getReference();
        var hotbar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hotbar.getInventory();
        short slot=hotbar.getActiveSlot();
        bar.setItemStackForSlot(slot,tool,false);
        p.open(Handheld.open(p.ref(),bar,slot));
        test.later(7,()->{
            check(p.slots("Index").size()==36 && p.slots("Index").contains("128 Lattice_Solvent")
                && p.text("Page").contains("Ctrl-click to select"),"four rows with direct selection • "+p.text("Page"));
            check(p.text("Index.AreItemsDraggable").equals("true") && !p.seen().contains("#DragMode"),
                "ordinary pickup is ready with no gesture switch");
            p.type("Search","Red");
        });
        test.later(14,()->{
            int red=p.slots("Index").indexOf("128 Lattice_Lumen_Paintball_Red");
            check(red>=0 && red<2,"search narrows palette to both reds");
            if (red>=0) p.click("Index",red,false);
        });
        test.later(21,()->{
            var held=bar.getItemStack(slot);
            check(p.text("StockStatus").contains("Red Lumen Paintball") && held.getMetadata().getInt32("LatticeRound",null)!=null
                && held.getMetadata().getInt32("LatticeRound").getValue()==30,"select actual Lumen round from filtered page • "+p.text("StockStatus"));
            check(ItemEnergy.get(held)==FULL && held.getMetadata().getDocument("LatticeCell").equals(tool.getMetadata().getDocument("LatticeCell")),
                "selection leaves all 4224 rounds and full battery intact");
            p.click("Next");
        });
        test.later(27,()->{
            check(p.text("StockStatus").contains("Red Paintball") && !p.text("StockStatus").contains("Lumen"),
                "next follows the filtered list to ordinary Red");
            p.click("Next");
        });
        test.later(33,()->{
            check(p.text("StockStatus").contains("Red Lumen Paintball"),"forward arrow wraps inside Red");
            p.click("Previous");
        });
        test.later(39,()->{
            check(p.text("StockStatus").contains("Red Paintball"),"back arrow wraps to ordinary Red");
            p.type("Search","Solvent");
        });
        test.later(45,()->{
            check(p.slots("Index").getFirst().equals("128 Lattice_Solvent"),"one matching paint");
            p.click("Previous");
        });
        test.later(51,()->{
            check(p.text("StockStatus").contains("Solvent") && !p.seen().contains("#Previous") && !p.seen().contains("#Next"),
                "single remaining match selected even if the old selection was filtered out");
            p.type("Search","missingpaint");
        });
        test.later(57,()->{
            p.click("Next");
        });
        test.later(63,()->{
            check(p.text("StockStatus").contains("Solvent") && p.text("Page").contains("No matching"),
                "empty search never changes the selection");
            p.type("Search","");
        });
        test.later(69,()->{
            p.control(true,com.hypixel.hytale.protocol.InputActionTrigger.Started);
        });
        test.later(75,()->{
            check(p.text("Index.AreItemsDraggable").equals("false") && p.text("Storage.AreItemsDraggable").equals("false"),
                "right Ctrl suppresses native pickup across palette and inventory");
            p.control(true,com.hypixel.hytale.protocol.InputActionTrigger.Canceled);
        });
        test.later(81,()->{
            check(p.text("Index.AreItemsDraggable").equals("true") && p.text("Hotbar.AreItemsDraggable").equals("true")
                && p.seen().contains("#Next"),"cancelled modifier restores drag");
            p.click("Next");
        });
        test.later(87,()->{
            int wash=p.slots("Index").indexOf("128 Lattice_Solvent");
            if (wash>=0) p.click("Index",wash,false);
        });
        test.later(94,()->{
            check(p.text("StockStatus").contains("Solvent") && p.seen().contains("#Pinned0"),
                "select and mark Solvent without cycling • "+p.text("StockStatus"));
            int red=p.slots("Index").indexOf("128 Lattice_Paintball_Red");
            if (red>=0) p.click("Index",red,true);
        });
        test.later(101,()->{
            check(p.slots("Index").contains("127 Lattice_Paintball_Red") && p.text("StockStatus").contains("Solvent"),
                "right click still unloads one dose");
            p.dismiss();
        });
        test.later(108,()->{
            check(Handheld.activate(p.ref(),true).contains("Paintball White") && ItemEnergy.get(bar.getItemStack(slot))==FULL,
                "cycle resumes from the selected paint");
            p.open(Handheld.open(p.ref(),bar,slot));
        });
        test.later(115,()->{
            int red=p.slots("Index").indexOf("127 Lattice_Paintball_Red");
            bar.setItemStackForSlot(slot,new ItemStack("Rock_Stone"),false);
            if (red>=0) p.click("Index",red,false);
        });
        test.later(122,()->{
            check(bar.getItemStack(slot).equals(new ItemStack("Rock_Stone")),"stale selection leaves replacement alone");
            if (p.hasPage()) p.dismiss();
            test.later(4,done);
        });
    }

    @SuppressWarnings("deprecation")
    private void inspect(ItemStack stack) {
        var power=Rechargeable.find(stack);
        var empty=Rechargeable.find(new ItemStack("Lattice_Colour_Applicator"));
        check(empty!=null && empty.capacity()==BASE && empty.stored()==0,"normal unmodified tool stays empty with base capacity");
        check(stack.getItemId().equals("Lattice_Colour_Applicator") && power!=null && ItemEnergy.get(stack)==FULL
            && power.capacity()==17*empty.capacity() && power.accepts(1)==0,"full "+FULL+" E with both upgrade slots in use");
        var data=stack.getMetadata();
        ItemMetadataValidation.requireValid(data);
        var cell=data.getDocument("LatticeCell");
        var cards=cell.getDocument("Rules").getArray("Cards");
        check(cards.size()==2 && cards.stream().allMatch(card->card.asString().getValue().equals("Lattice_Energy_Card")),
            "two real Energy Cards are stored on the supplied device");
        var types=cell.getArray("Items");
        var counts=cell.getArray("Counts");
        var paints=new HashSet<String>();
        boolean ok=types.size()==33 && counts.size()==33;
        for (int i=0;i<types.size();i++) {
            var id=types.get(i).asDocument().getString("Id").getValue();
            paints.add(id);
            ok&=counts.get(i).asNumber().intValue()==128;
        }
        check(ok && paints.size()==33 && paints.contains("Lattice_Solvent")
            && paints.stream().filter(id->id.startsWith("Lattice_Paintball_")).count()==16
            && paints.stream().filter(id->id.startsWith("Lattice_Lumen_Paintball_")).count()==16,
            "all 33 loads validated with 128 rounds each");
    }
}
