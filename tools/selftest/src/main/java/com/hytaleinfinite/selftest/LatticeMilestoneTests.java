package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.FieldGuide;
import com.hytaleinfinite.lattice.LatticeProgress;
import com.hytaleinfinite.lattice.Milestone;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeMilestoneTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String note) { return test.expect(ok,"Lattice milestones • "+note); }
    private LatticeProgress state(PretendPlayer player) { return LatticeProgress.of(player.ref()); }
    private InventoryComponent.Hotbar bar(PretendPlayer player) {
        var ref=player.ref().getReference();
        return ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
    }
    private void carry(PretendPlayer player,Runnable done,String... ids) {
        var hot=bar(player);
        var bag=hot.getInventory();
        short slot=(short)((hot.getActiveSlot()+1)%bag.getCapacity());
        var prior=bag.getItemStack(slot);
        for (int i=0;i<ids.length;i++) {
            var key=ids[i];
            test.later(i*3+1,()->bag.setItemStackForSlot(slot,new ItemStack(key.startsWith("Ingredient_") || key.startsWith("*") ? key : "Lattice_"+key),false));
        }
        test.later(3*ids.length+2,()->{
            if (ItemStack.isEmpty(prior)) bag.removeItemStackFromSlot(slot);
            else bag.setItemStackForSlot(slot,prior,false);
            test.later(3,done);
        });
    }

    // Exercise actual inventory notifications, including stacks consumed before a tick can see them.
    private void briefPickups(boolean reload,Runnable done) {
        var player=new PretendPlayer(88);
        player.join();
        test.when(player::hasJoined,60*world.getTps(),()->{
            if (!check(player.hasJoined(),"quick pickup visitor")) { done.run();return; }
            player.keepUp(true);
            player.stand(x+.5,y,z+2.5);
            test.later(12,()->{
                var inventory=bar(player).getInventory();
                if (reload) {
                    verifyBrief(player,true);
                    done.run();
                    return;
                }
                if (!check(state(player).count()==0 && inventory.isEmpty(),"empty quick pickup bar")) { done.run();return; }
                player.progressNotices.clear();
                var cable=new ItemStack("Lattice_Glass_Cable_Red");
                var controller=new ItemStack("Lattice_Controller");
                var press=new ItemStack("Lattice_Logic_Press");
                var tool=new ItemStack("Lattice_Network_Tool");
                var chest=new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short)4);
                check(inventory.addItemStack(cable).succeeded() && inventory.removeItemStack(cable).succeeded(),"spend a single red cable");
                check(inventory.addItemStacks(java.util.List.of(controller,press)).succeeded()
                    && inventory.removeItemStack(controller).succeeded() && inventory.removeItemStack(press).succeeded(),
                    "spend both items from one group");
                chest.setItemStackForSlot((short)0,tool,false);
                check(chest.moveItemStackFromSlot((short)0,inventory).succeeded()
                    && inventory.moveItemStackFromSlot((short)0,chest).succeeded()
                    && inventory.isEmpty(),"bring a Network Tool in and send it back");
                var guide=new ItemStack("Lattice_Guide");
                for (short i=0;i<inventory.getCapacity();i++) inventory.setItemStackForSlot(i,guide,false);
                var rejected=new ItemStack("Lattice_Portable_Item_Cell_1K");
                chest.setItemStackForSlot((short)1,rejected,false);
                var denied=chest.moveItemStackFromSlot((short)1,inventory);
                check(!denied.succeeded() && rejected.equals(chest.getItemStack((short)1)),"full bar rejects the portable cell");
                inventory.removeItemStackFromSlot((short)0);
                var io=new ItemStack("Lattice_IO_Port");
                var group=inventory.addItemStacks(java.util.List.of(io,rejected),false,false,true);
                check(group.succeeded() && io.equals(inventory.getItemStack((short)0)) && inventory.removeItemStack(io).succeeded(),
                    "one free slot accepts just the I/O Port");
                var compass=new ItemStack("Lattice_Meteorite_Compass");
                chest.setItemStackForSlot((short)2,compass,false);
                var put=chest.moveItemStackFromSlotToSlot((short)2,1,inventory,(short)0);
                check(put.succeeded() && compass.equals(inventory.getItemStack((short)0)),"move a compass to a particular slot");
                var back=new ItemStack("Lattice_Storage_Bus");
                chest.setItemStackForSlot((short)3,back,false);
                var swap=inventory.moveItemStackFromSlotToSlot((short)0,1,chest,(short)3);
                check(swap.succeeded() && back.equals(inventory.getItemStack((short)0)) && compass.equals(chest.getItemStack((short)3)),
                    "reverse move swaps in a Storage Bus");
                inventory.clear();
                test.later(12,()->{
                    verifyBrief(player,false);
                    done.run();
                });
            });
        });
    }

    private void verifyBrief(PretendPlayer player,boolean reload) {
        var ledger=state(player);
        var expected=java.util.EnumSet.of(Milestone.GLASS,Milestone.CONTROLLER,Milestone.TOOL,Milestone.IO,
            Milestone.COMPASS,Milestone.BUS);
        for (var key:expected) check(ledger.has(key),"brief acquisition "+key+" reload="+reload);
        check(ledger.count()==expected.size() && ledger.pressCount()==1 && !ledger.has(Milestone.PORTABLE)
            && !ledger.has(Milestone.PRESSES),"only accepted items count, once each "+ledger.count()+" presses "+ledger.pressCount());
        check(bar(player).getInventory().isEmpty(),"bar is empty after all quick actions");
        check(player.progressNotices.size()==(reload ? 0 : expected.size()),"one notice per quick pickup, none replayed "+player.progressNotices);
    }

    void save(PretendPlayer player,Runnable done) {
        var state=state(player);
        check(state!=null && state.count()==0 && state.alertsEnabled(),"new visitor defaults");
        player.progressNotices.clear();
        carry(player,()->{
            check(state(player).has(Milestone.CHARGER) && state(player).pressCount()==2
                && !state(player).has(Milestone.PRESSES) && state(player).count()==1,"two unique presses across four pickups");
            check(player.progressNotices.equals(java.util.List.of("lattice.progress.charger")),"charger awards once "+player.progressNotices);
            book(player,close->{
                check(player.text("Ordinal").equals("Group 1 / 5") && player.text("State1").equals("Done")
                    && player.text("AlertsText").equals("Key alerts") && player.text("ProgressTitle").contains("1 / 26"),
                    "first group and charger status "+player.text("ProgressTitle"));
                check(player.text("Goal1").contains("Charger") && player.text("ProgressTitle").contains("First crystals"),
                    "translated group and instruction "+player.text("Goal1"));
                player.click("Alerts");
                test.later(4,()->{
                    check(!state(player).alertsEnabled() && player.text("AlertsText").equals("Alerts off"),"opt out of alerts");
                    close.run();
                });
            },()->preferences(false,done));
        },"Charger","Logic_Press","Logic_Press","Name_Press","Silicon_Press","Charger");
    }

    private void book(PretendPlayer player,java.util.function.Consumer<Runnable> read,Runnable done) {
        player.keepUp(true);
        var hot=bar(player);
        var slot=hot.getActiveSlot();
        var prior=hot.getInventory().getItemStack(slot);
        hot.getInventory().setItemStackForSlot(slot,new ItemStack("Lattice_Guide"),false);
        player.open(FieldGuide.open(player.ref(),hot.getInventory(),slot));
        test.later(5,()->player.click("Progress"));
        test.later(10,()->read.accept(()->{
            player.dismiss();
            if (ItemStack.isEmpty(prior)) hot.getInventory().removeItemStackFromSlot(slot);
            else hot.getInventory().setItemStackForSlot(slot,prior,false);
            test.later(5,done);
        }));
    }

    void restore(PretendPlayer player,Runnable done) {
        var state=state(player);
        check(!state.alertsEnabled() && state.count()==1 && state.has(Milestone.CHARGER)
            && state.pressCount()==2 && !state.has(Milestone.PRESSES),"partial collection and alert choice survive restart");
        book(player,close->{
            player.click("Later");
            test.later(5,()->player.click("Later"));
            test.later(10,()->{
                check(player.text("State0").equals("2 / 4") && player.slots("Related").size()==8
                    && player.text("Ordinal").equals("Group 3 / 5"),"press progress and all four linked recipes "+player.text("Ordinal")+" "+player.text("State0")+" "+player.slots("Related"));
                player.click("Related",2,false);
            });
            test.later(15,()->{
                check(player.text("Identifier").equals("Lattice_Engineering_Press"),"press recipe from the checklist "+player.text("Identifier"));
                player.click("Progress");
            });
            test.later(20,()->{
                check(player.text("Ordinal").equals("Topic 1 / 125"),"unchanged topic when returning");
                close.run();
            });
        },()->preferences(true,()->items(player,done)));
    }

    void preferences(boolean reload,Runnable done) {
        briefPickups(reload,()->visitor(reload,false,()->visitor(reload,true,done)));
    }

    private void visitor(boolean reload,boolean all,Runnable done) {
        var p=new PretendPlayer(all ? 74 : 73);
        p.join();
        test.when(p::hasJoined,60*world.getTps(),()->{
            if (!check(p.hasJoined(),"notice visitor "+(all ? "all" : "key"))) { done.run(); return; }
            p.keepUp(true);
            p.stand(x+.5,y,z+2.5);
            test.later(7,()->book(p,close->{
                String expected=all && reload ? "All alerts" : "Key alerts";
                check(p.text("AlertsText").equals(expected) && state(p).alertsEnabled(),
                    "notice setting "+expected+" "+p.text("AlertsText"));
                if (reload || !all) { close.run(); return; }
                p.click("Alerts");
                test.later(5,()->p.click("Alerts"));
                test.later(11,()->{
                    check(p.text("AlertsText").equals("All alerts"),"opt into quiet milestones");
                    close.run();
                });
            },()->{
                check(state(p).count()==(reload ? 5 : 0),"independent checklist "+state(p).count());
                p.progressNotices.clear();
                carry(p,()->{
                    var actual=p.progressNotices;
                    var expected=reload ? java.util.Set.<String>of() : all
                        ? java.util.Set.of("lattice.progress.copper","lattice.progress.charger","lattice.progress.cell",
                            "lattice.progress.portable","lattice.progress.unit")
                        : java.util.Set.of("lattice.progress.charger");
                    check(state(p).count()==5 && actual.size()==expected.size() && expected.containsAll(actual),
                        "same five awards, selected notices only "+actual);
                    if (reload && all) newBuilder(p,done);
                    else done.run();
                },"Ingredient_Bar_Copper","Charger","Item_Cell_1K","Portable_Item_Cell_256K","Crafting_Unit","Crafting_Unit");
            }));
        });
    }

    private void newBuilder(PretendPlayer p,Runnable done) {
        // Keep the upper floor and its clearance free for the Work Area fixture.
        int level=y-3;
        test.place(x+1,level-1,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+1,level-1,z+1,"Rock_Stone",UP);
        test.place(x+1,level,z,"Lattice_Controller",UP);
        for (int i=2;i<=9;i++) test.place(x+i,level,z,"Lattice_Interface",UP);
        p.stand(x+1.5,level,z+3.5);
        test.later(20,()->{
            var end=Device.at(world,x+9,level,z);
            check(end!=null && end.online() && !state(p).has(Milestone.SMALL),"unowned eight-channel line");
            var pos=new Vector3i(x+1,level,z+1);
            boolean placed=PretendPlayer.place(p.ref(),new ItemStack("Lattice_Storage_Bus"),pos,RotationTuple.NONE);
            var bus=Device.at(world,pos.x,pos.y,pos.z);
            check(placed && bus!=null && p.ref().getUuid().equals(bus.builder()),"second builder adds the ninth device");
        });
        test.later(40,()->{
            var bus=Device.at(world,x+1,level,z+1);
            check(bus!=null && bus.online() && !state(p).has(Milestone.SMALL),
                "same channel bracket gives no retroactive credit");
            for (int i=8;i<=9;i++) test.place(x+i,level,z,"air",UP);
        });
        test.later(60,()->{
            check(!state(p).has(Milestone.SMALL),"below the first bracket");
            test.place(x+8,level,z,"Lattice_Interface",UP);
        });
        test.later(80,()->{
            check(state(p).has(Milestone.SMALL) && p.progressNotices.equals(java.util.List.of("lattice.progress.bus","lattice.progress.small")),
                "fresh crossing grants the builder one award "+p.progressNotices);
            done.run();
        });
    }

    private void items(PretendPlayer player,Runnable done) {
        player.progressNotices.clear();
        carry(player,()->{
            check(state(player).count()==1 && state(player).pressCount()==2,"fluid cells, extras and neighbours give no item goals");
            carry(player,()->{
                var ledger=state(player);
                check(ledger.has(Milestone.GLASS) && ledger.has(Milestone.PORTABLE) && ledger.count()==3,
                    "dyed Glass Cable and painted portable item cell count before the plain versions");
                remainingItems(player,done);
            },"Glass_Cable_Light_Blue",painted("Portable_Item_Cell_16K","Orange"));
        },"Fluid_Cell_1K","Portable_Fluid_Cell_4K","Interface","Logic_Press","Silicon_Press","Smart_Dense_Cable",
            "Covered_Cable_Light_Blue","Smart_Cable_Orange",painted("Portable_Fluid_Cell_16K","Orange"));
    }

    private static String painted(String cell,String colour) {
        return new ItemStack("Lattice_"+cell).getItem().getItemIdForState(colour);
    }

    private void remainingItems(PretendPlayer player,Runnable done) {
        carry(player,()->{
            var ledger=state(player);
            for (var step:Milestone.values()) {
                boolean physical=switch (step) {
                    case RECURSIVE,SMALL,MEDIUM,LARGE,EXPLORER -> false;
                    default -> true;
                };
                check(ledger.has(step)==physical,"acquisition "+step);
            }
            check(ledger.count()==21 && ledger.pressCount()==4 && player.progressNotices.isEmpty(),
                "twenty-one distinct inventory goals and muted notices "+ledger.count());
            network(player,done);
        },"Ingredient_Bar_Copper","Meteorite_Compass","Charged_Prism","Phase_Crystal","Growth_Accelerator",
          "Glass_Cable","Facade_Prism_Brick","Network_Tool","Storage_Bus","Controller","Item_Cell_256K","IO_Port",
          "Portable_Item_Cell_64K","Crafting_Terminal","Pattern_Terminal","Crafting_Unit","Network_Tunnel",
          "Quantum_Link","Spatial_IO_Port","Calculation_Press","Engineering_Press");
    }

    private void network(PretendPlayer player,Runnable done) {
        player.stand(x+.5,y+1,z+2.5);
        test.place(x,y-1,z,"Rock_Stone",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        for (int i=2;i<=7;i++) test.place(x+i,y,z,"Lattice_Interface",UP);
        boolean placed=PretendPlayer.place(player.ref(),new ItemStack("Lattice_Storage_Bus"),new Vector3i(x,y,z),RotationTuple.NONE);
        var bus=Device.at(world,x,y,z);
        if (!check(placed && bus!=null && player.ref().getUuid().equals(bus.builder()),"player placed bus has an owner")) {
            done.run();
            return;
        }
        bus.configure(UP,null,0,0);
        test.later(13,()->{
            check(bus.online() && !state(player).has(Milestone.SMALL) && !state(player).has(Milestone.RECURSIVE),
                "seven devices and empty face "+bus.networkStatus()+" "+state(player).count());
            test.place(x,y+1,z,"Lattice_Interface",UP);
            test.place(x+8,y,z,"Lattice_Interface",UP);
        });
        test.later(28,()->{
            check(bus.online() && state(player).has(Milestone.SMALL) && state(player).has(Milestone.RECURSIVE)
                && state(player).count()==23,"live eight-channel branch and adjacent interface "+bus.networkStatus()+" "+state(player).count());
            check(!state(player).has(Milestone.EXPLORER) && !state(player).has(Milestone.MEDIUM),
                "no room or larger network credit by proximity");
            done.run();
        });
    }
}
