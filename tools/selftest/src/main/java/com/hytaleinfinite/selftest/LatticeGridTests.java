package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;

record LatticeGridTests(SelfTest test,World world,int x,int y,int z) {
    private static final String COPPER="Ingredient_Bar_Copper", PRISM="Lattice_Prism", OUTPUT="Lattice_Glass_Fibre";
    private void check(boolean ok,String text) { test.expect(ok,"Lattice grid • "+text); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort stock() { return ItemLookup.find(world,x+2,y,z,null); }
    private int network(String id) {
        var s=stock().extract(99,i->i.getItemId().equals(id),true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private int count(ItemContainer bag,String id) {
        return Containers.stacks(bag).stream().filter(s->s.getItemId().equals(id)).mapToInt(ItemStack::getQuantity).sum();
    }
    private ItemContainer bag(PretendPlayer p) {
        var actor=p.ref().getReference();
        return InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
    }
    void build() {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Crafting_Terminal","Wireless_Access_Point"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        test.later(40,()->{
            node(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(1).changed();
            stock().insert(new ItemStack(PRISM,4),false);
            stock().insert(new ItemStack(COPPER,4),false);
            node(3).craftingGrid().setItemStackForSlot((short)0,new ItemStack(PRISM),false);
            node(3).craftingGrid().setItemStackForSlot((short)1,new ItemStack(COPPER),false);
            node(3).changed();
        });
    }

    private void wired(PretendPlayer player) {
        player.stand(x+3.5,y+1,z+1.5);
        player.keepUp(true);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        grid(player);
    }
    private void grid(PretendPlayer player) {
        test.later(4,()->player.click("Source"));
        test.later(8,()->player.click("Source"));
        test.later(12,()->player.click("Traffic"));
    }

    void visit(PretendPlayer player,Runnable done) {
        var shared=node(3).craftingGrid();
        check(count(shared,PRISM)==1 && count(shared,COPPER)==1,"real ingredients survived a restart");
        var other=new PretendPlayer(83);
        other.join();
        test.when(other::hasJoined,60*world.getTps(),()->{
            if (!test.expect(other.hasJoined(),"Lattice grid • second visitor joined")) { done.run(); return; }
            var bag=bag(player);
            var progress=com.hytaleinfinite.lattice.LatticeProgress.of(other.ref());
            check(progress!=null && progress.alertsEnabled() && progress.count()==0,
                "second visitor inherits neither milestones nor muted alerts");
            bag.clear();
            bag(other).clear();
            wired(player);
            wired(other);
            test.later(18,()->{
                check(player.slots("CraftResult").contains("4 "+OUTPUT) && other.slots("CraftResult").contains("4 "+OUTPUT),
                    "two players see the same output");
                for (short i=0;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,new ItemStack("Lattice_Item_Cell_1K"),false);
                player.click("Action");
            });
            test.later(23,()->{
                check(count(shared,COPPER)==1 && network(COPPER)==4 && player.text("Reply").contains("Make room"),
                    "full inventory refuses a craft before payment");
                bag.clear();
                player.click("CraftResult",0,false);
                other.click("CraftResult",0,false);
            });
            test.later(32,()->{
                int made=count(bag,OUTPUT)+count(bag(other),OUTPUT);
                check(made>=4 && made<=8 && made%4==0 && network(COPPER)==4-made/4 && network(PRISM)==4-made/4
                    && count(shared,COPPER)==1 && count(shared,PRISM)==1,"simultaneous output clicks consume exactly one of each per batch ("+made+")");
                other.dismiss();
                other.stand(x+.5,y+40,z+.5);
                player.click("Face");
            });
            test.later(38,()->{
                int made=count(bag,OUTPUT)+count(bag(other),OUTPUT);
                check(count(shared,PRISM)==0 && network(PRISM)==5-made/4 && network(COPPER)==5-made/4,"return the whole grid to storage");
                player.click("Traffic");
            });
            test.later(44,()->{
                check(count(shared,COPPER)==1 && count(shared,PRISM)==1,"refill remembers the recipe");
                misplaced(player,shared,bag,()->cleanup(player,other,shared,done));
            });
        });
    }

    private void cleanup(PretendPlayer player,PretendPlayer other,ItemContainer shared,Runnable done) {
        int initial=network("Rock_Stone");
        shared.setItemStackForSlot((short)7,new ItemStack("Rock_Stone",2),false);
        node(3).changed();
        other.stand(x+3.5,y+1,z+1.5);
        other.open(Console.open(other.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(5,()->other.click("Options"));
        test.later(11,()->{
            check(other.text("ThemeText").equals("Dark") && other.text("CleanupText").equals("Keep in grid"),
                "independent defaults for second visitor");
            other.click("Cleanup");
        });
        test.later(16,()->other.click("Save"));
        test.later(22,()->{ wired(player); grid(other); });
        test.later(40,()->{
            check(other.slots("CraftGrid").contains("2 Rock_Stone") && player.slots("CraftGrid").contains("2 Rock_Stone"),
                "both see the shared ingredients under different policies");
            other.dismiss();
        });
        test.later(46,()->{
            check(count(shared,"Rock_Stone")==2 && network("Rock_Stone")==initial,
                "closing one page cannot clear another visitor's grid");
            player.dismiss();
        });
        var rack=node(1).bays();
        var cell=rack.getItemStack((short)0);
        test.later(52,()->{
            check(count(shared,"Rock_Stone")==2,"the remaining player keeps the default close policy");
            rack.clear();
            node(1).changed();
            wired(other);
        });
        test.later(70,other::dismiss);
        test.later(76,()->{
            check(count(shared,"Rock_Stone")==2,"no storage space leaves both units in the tray");
            rack.setItemStackForSlot((short)0,cell,false);
            node(1).changed();
            wired(other);
        });
        test.later(94,other::dismiss);
        test.later(100,()->{
            check(shared.isEmpty() && network("Rock_Stone")==initial+2,"last viewer returns both to the network once");
            other.stand(x+.5,y+40,z+.5);
            bulk(player,shared,()->new LatticeLidTests(test,world,x+3,y+104,z-2).visit(player,other,()->
                new LatticeTerminalRaceTests(test,world,x+7,y+107,z+5).visit(player,other,done)));
        });
    }

    private void bulk(PretendPlayer player,ItemContainer tray,Runnable done) {
        var bag=bag(player);
        bag.clear();
        var rack=node(1).bays();
        var saved=rack.getItemStack((short)0);
        rack.setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        node(1).changed();
        for (String id:new String[]{PRISM,COPPER}) {
            tray.setItemStackForSlot((short)(id.equals(PRISM) ? 0 : 1),new ItemStack(id),false);
            stock().insert(new ItemStack(id,99),false);
        }
        node(3).changed();
        wired(player);
        test.later(18,()->player.click("More1"));
        test.later(23,()->player.shiftClick("CraftResult",0,false));
        test.later(26,()->test.when(()->network(OUTPUT)>=4,80,()->{
            check(count(bag,OUTPUT)==0 && network(OUTPUT)==4 && network(COPPER)==98 && network(PRISM)==98,
                "shift-left sends one paid batch to storage, independently of the selected count");
            stock().extract(4,s->s.getItemId().equals(OUTPUT),false);
            for (String id:new String[]{PRISM,COPPER}) stock().insert(new ItemStack(id),false);
            test.later(5,()->bulkContinue(player,tray,bag,saved,done));
        }));
    }

    private void bulkContinue(PretendPlayer player,ItemContainer tray,ItemContainer bag,ItemStack saved,Runnable done) {
        var rack=node(1).bays();
        player.click("CraftResult",0,true);
        test.later(3,()->test.when(()->count(bag,OUTPUT)>=100,80,()->{
            check(count(bag,OUTPUT)==100 && network(COPPER)==74 && network(PRISM)==74,
                "right result makes one full stack independently of the selected two batches ("+player.text("Reply")+")");
            player.click("Action");
            test.later(6,()->{
                check(count(bag,OUTPUT)==108 && network(COPPER)==72,"exact quantity still crafts two batches");
                bag.clear();
                bag.setItemStackForSlot((short)0,new ItemStack(OUTPUT,100),false);
                bag.setItemStackForSlot((short)1,new ItemStack(OUTPUT,10),false);
                for (short i=3;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,new ItemStack("Lattice_Item_Cell_1K"),false);
                player.click("GridBulk");
            });
            test.later(10,()->test.when(()->count(bag,OUTPUT)>=298 && player.text("GridBulkText").equals("Fill pack"),100,()->{
                check(count(bag,OUTPUT)==298 && network(COPPER)==25 && network(PRISM)==25
                    && count(tray,PRISM)==1 && count(tray,COPPER)==1,
                    "Fill pack stops with two places free before splitting the next four ("+count(bag,OUTPUT)+", "+player.text("Reply")+")");
                bag.clear();
                player.click("GridBulk");
                test.later(5,()->{
                    check(count(bag,OUTPUT)>0,"Fill pack starts again when space opens");
                    player.dismiss();
                    int made=count(bag,OUTPUT);
                    test.later(6,()->{
                        check(count(bag,OUTPUT)==made && made/4+network(COPPER)+count(tray,COPPER)==26,
                            "leaving the grid stops any pending batches with exact payment");
                        bag.clear();
                        tray.clear();
                        node(3).changed();
                        rack.setItemStackForSlot((short)0,saved,false);
                        node(1).changed();
                        done.run();
                    });
                });
            }));
        }));
    }

    private void misplaced(PretendPlayer player,ItemContainer shared,ItemContainer bag,Runnable done) {
        var rack=node(1).bays();
        var cell=rack.getItemStack((short)0);
        rack.clear();
        node(1).changed();
        for (short i=0;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,new ItemStack("Lattice_Item_Cell_1K"),false);
        var copper=shared.getItemStack((short)1);
        var prism=shared.getItemStack((short)0);
        shared.clear();
        shared.setItemStackForSlot((short)7,copper,false);
        shared.setItemStackForSlot((short)8,prism,false);
        node(3).changed();
        test.later(5,()->player.click("Traffic"));
        test.later(11,()->{
            check(new ItemStack(PRISM).equals(shared.getItemStack((short)0)) && new ItemStack(COPPER).equals(shared.getItemStack((short)1))
                && Containers.stacks(shared).size()==2 && player.slots("CraftResult").contains("4 "+OUTPUT),
                "rearrange the two misplaced ingredients with no drive and a full pack ("+player.text("Reply")+")");
            shared.setItemStackForSlot((short)6,new ItemStack("Rock_Stone",6),false);
            node(3).changed();
        });
        test.later(16,()->player.click("Traffic"));
        test.later(22,()->{
            check(count(shared,"Rock_Stone")==6 && count(shared,PRISM)==1 && count(shared,COPPER)==1
                && player.text("Reply").contains("room"),"a full pack refuses to displace an unused stack ("+player.text("Reply")+")");
            bag.clear();
            bag.setItemStackForSlot((short)1,shared.getItemStack((short)1),false);
            shared.setItemStackForSlot((short)1,null,false);
            node(3).changed();
        });
        test.later(27,()->player.click("Traffic"));
        test.later(33,()->{
            check(count(shared,"Rock_Stone")==0 && count(bag,"Rock_Stone")==6 && count(bag,COPPER)==0
                && count(shared,COPPER)==1 && player.slots("CraftResult").contains("4 "+OUTPUT),
                "use one missing ingredient from pockets and return the displaced stack ("+player.text("Reply")+")");
            rack.setItemStackForSlot((short)0,cell,false);
            node(1).changed();
            shared.setItemStackForSlot((short)4,new ItemStack(PRISM,2),false);
            shared.setItemStackForSlot((short)5,new ItemStack("Rock_Stone",3),false);
            node(3).changed();
        });
        test.later(39,()->player.click("Traffic"));
        test.later(45,()->{
            check(count(shared,PRISM)==3 && Containers.stacks(shared).size()==2 && count(bag,"Rock_Stone")==6
                && network("Rock_Stone")==3 && player.slots("CraftResult").contains("4 "+OUTPUT),
                "combine duplicates and put the unused material into the network once ("+player.text("Reply")+")");
            player.click("Mode");
        });
        test.later(51,()->{
            check(count(bag,COPPER)==1 && count(bag,PRISM)==3 && Containers.stacks(shared).isEmpty(),"clear grid to inventory");
            player.dismiss();
            test.later(5,()->portable(player,done));
        });
    }

    private void portable(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var hot=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var storage=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        bag(player).clear();
        storage.setItemStackForSlot((short)4,new ItemStack(COPPER),false);
        bar.setItemStackForSlot(slot,Handheld.pair(node(4),new ItemStack("Lattice_Wireless_Crafting_Terminal")),false);
        player.open(Handheld.open(player.ref(),bar,slot));
        grid(player);
        test.later(17,()->player.click("CraftGrid",8,false));
        test.later(21,()->player.click("Storage",4,false));
        test.later(25,()->{
            int prism=-1;
            var items=player.slots("Index");
            for (int i=0;i<items.size();i++) if (items.get(i).endsWith(" "+PRISM)) prism=i;
            check(prism>=0 && player.slots("CraftGrid").get(8).equals("1 "+COPPER),"choose an empty square and move an ingredient there");
            if (prism>=0) player.click("Index",prism,true);
        });
        test.later(30,()->player.dismiss());
        test.later(35,()->{
            player.open(Handheld.open(player.ref(),bar,slot));
            grid(player);
        });
        long[] energy={-1};
        test.later(52,()->{
            energy[0]=ItemEnergy.get(bar.getItemStack(slot));
            check(player.slots("CraftResult").contains("4 "+OUTPUT) && Containers.stacks(node(3).craftingGrid()).isEmpty(),
                "wireless tray survives closing separately from the block tray");
            player.click("Action");
        });
        test.later(59,()->{
            check(count(bag(player),OUTPUT)==4 && player.slots("CraftGrid").contains("1 "+PRISM),
                "wireless craft delivers and refills");
            check(energy[0]-ItemEnergy.get(bar.getItemStack(slot))==2,
                "automatic refill bills only the two replacement ingredients");
            player.click("Mode");
        });
        test.later(64,()->{
            player.dismiss();
            test.later(4,()->new LatticeRefitGridTests(test,world,x,y,z).visit(player,
                ()->new LatticeCrystalRepairTests(test,world,x,y,z).run(player,done)));
        });
    }
}
