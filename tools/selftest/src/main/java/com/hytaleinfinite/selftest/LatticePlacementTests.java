package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.NORTH;
import static com.hytaleinfinite.api.world.Direction.SOUTH;

/** Drives server page events and checks real inventory, storage and device contents. */
record LatticePlacementTests(SelfTest test,World world,int x,int y,int z) {
    private static final String STONE="Rock_Stone", ANCHOR="Lattice_Cable_Anchor",
        COVER="Lattice_Facade_Tile_Rock_Stone", CELL="Lattice_Item_Cell_1K",
        PRISM="Lattice_Prism", COPPER="Ingredient_Bar_Copper", WIRE="Lattice_Glass_Fibre";
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort stock() { return at(3).port(UP); }
    private void check(boolean ok,String text) { test.expect(ok,"Lattice placement • "+text); }
    private int count(String key) {
        var stack=stock().extract(100,s->s.getItemId().equals(key),true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }
    private boolean holds(ItemContainer items,int i,String id,int n) {
        var item=items.getItemStack((short)i);
        return n==0 ? ItemStack.isEmpty(item) : !ItemStack.isEmpty(item) && item.getItemId().equals(id) && item.getQuantity()==n;
    }
    private void open(PretendPlayer p,int node) {
        p.stand(x+node+.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+node,y,z)));
    }
    private int index(PretendPlayer p,String id) {
        for (int i=0;i<p.slots("Index").size();i++) if (p.slots("Index").get(i).endsWith(" "+id)) return i;
        return -1;
    }
    void visit(PretendPlayer p,Runnable done) {
        String[] line={"Creative_Energy_Cell","Drive","Crafting_Terminal","Interface","Pattern_Terminal","Inscriber","Glass_Cable"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],UP);
        test.later(12,()->{
            at(1).bays().setItemStackForSlot((short)0,new ItemStack(CELL),false);
            at(1).changed();
            test.when(()->at(2).online() && at(4).online(),150,()->{
                var ref=p.ref().getReference();
                var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
                var bar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
                var saved=bag.clone();
                var hot=bar.clone();
                bag.clear();bar.clear();
                p.keepUp(true);
                items(p,bag,bar,()->{
                    bag.clear();bar.clear();
                    Containers.copy(saved,bag);Containers.copy(hot,bar);
                    for (int i=0;i<line.length;i++) Blocks.place(world,x+i,y,z,"air",UP);
                    test.later(8,done);
                });
            });
        });
    }
    private void items(PretendPlayer p,ItemContainer bag,ItemContainer bar,Runnable done) {
        stock().insert(new ItemStack(ANCHOR,32),false);
        stock().insert(new ItemStack(STONE,8),false);
        bag.setItemStackForSlot((short)5,new ItemStack(COPPER,3),false);
        bag.setItemStackForSlot((short)6,new ItemStack(PRISM,3),false);
        open(p,2);
        test.later(8,()->{
            check(p.seen().contains("#Middle") && p.slots("Index").size()<=27 && p.slots("CraftGrid").size()==9
                && p.slots("Hotbar").size()==9 && index(p,STONE)>=0,"shared stock, grid and hotbar");
            int i=index(p,STONE);
            p.plainClick("Index",i,false);
            check(p.release(102,i,"Index",i,STONE,8),"drop back on the original stock icon");
            p.plainClick("Index",i,false);
        });
        test.later(12,()->{
            check(count(STONE)==8 && holds(bag,0,STONE,0) && holds(bar,0,STONE,0),"cancelled drag cannot quick-withdraw to inventory");
            p.drag(102,index(p,STONE),"Hotbar",7,STONE,false);
        });
        test.later(16,()->{
            check(count(STONE)==0 && holds(bar,7,STONE,8),"network to exact hotbar slot "+p.text("Reply"));
            p.drag(101,7,"Index",8,STONE,false);
        });
        test.later(24,()->{
            check(count(STONE)==8 && holds(bar,7,STONE,0),"hotbar to system "+p.text("Reply"));
            p.plainClick("Storage",5,false);
            p.release(100,5,"Storage",5,COPPER,3);
        });
        test.later(28,()->{
            check(holds(bag,5,COPPER,3) && count(COPPER)==0,"same inventory slot does not quick-deposit");
            p.drag(100,5,"CraftGrid",8,COPPER,false);
        });
        test.later(32,()->{
            check(holds(at(2).craftingGrid(),8,COPPER,3) && holds(bag,5,COPPER,0),"ingredient into lower right");
            p.plainClick("CraftGrid",8,false);
            p.release(103,8,"CraftGrid",8,COPPER,3);
        });
        test.later(36,()->{
            check(holds(at(2).craftingGrid(),8,COPPER,3),"same crafting square keeps the ingredient");
            p.drag(103,8,"CraftGrid",4,COPPER,false);
        });
        test.later(40,()->{
            check(holds(at(2).craftingGrid(),4,COPPER,3) && holds(at(2).craftingGrid(),8,COPPER,0),"reposition without loss");
            p.click("PickPlace");
        });
        test.later(48,()->p.click("Storage",6,false));
        test.later(56,()->{
            check(holds(bag,6,PRISM,3) && count(PRISM)==0,"two-click pick leaves source untouched");
            p.click("CraftGrid",1,false);
        });
        test.later(64,()->{
            check(holds(at(2).craftingGrid(),1,PRISM,3) && holds(bag,6,PRISM,0),"two-click place targets exact slot");
            check(p.release(104,0,"Storage",11,WIRE,4),"craft result lands through the inventory binding");
            p.drag(104,0,"Storage",11,WIRE,false,1); // same release with the alternate drag fields
        });
        test.later(72,()->{
            check(holds(bag,11,WIRE,4) && count(WIRE)==0,"drag result to chosen inventory slot "+p.text("Reply"));
            p.shiftClick("CraftResult",0,false);
        });
        test.later(80,()->{
            check(holds(bag,11,WIRE,4) && count(WIRE)==4 && holds(at(2).craftingGrid(),4,COPPER,1),
                "Shift-left sends exactly one batch to system "+p.text("Reply")+" "+p.slots("CraftGrid")+" "+count(WIRE));
            p.drag(103,4,"Storage",11,COPPER,false);
        });
        test.later(88,()->{
            check(holds(bag,11,WIRE,4) && holds(at(2).craftingGrid(),4,COPPER,1),"wrong item refuses merge");
            p.drag(103,4,"Storage",10,COPPER,false);
        });
        test.later(96,()->{
            check(holds(bag,10,COPPER,1) && holds(at(2).craftingGrid(),4,COPPER,0),"ingredient back to bag");
            p.drag(102,index(p,STONE),"CraftGrid",7,STONE,true);
        });
        test.later(104,()->{
            check(holds(at(2).craftingGrid(),7,STONE,1) && count(STONE)==7,"one from stock to specified grid slot");
            p.drag(103,7,"Index",1,STONE,false);
        });
        test.later(112,()->{
            check(count(STONE)==8 && holds(at(2).craftingGrid(),7,STONE,0),"return ingredient to stock");
            p.click("ChooseRecipe");
            order(p,bag,bar,done);
        });
    }
    private void order(PretendPlayer p,ItemContainer bag,ItemContainer bar,Runnable done) {
        test.later(8,()->p.type("Search","Stone Facade"));
        test.later(16,()->p.click("Pick0"));
        test.later(24,()->{
            check(p.seen().contains("#SendTo") && p.seen().contains("#SystemActive") && !p.seen().contains("#BagActive"),
                "recipe defaults to system");
            p.click("SendBag");
        });
        test.later(32,()->{
            check(p.seen().contains("#BagActive") && !p.seen().contains("#SystemActive"),"inventory visibly selected");
            p.click("Action");
        });
        test.later(40,()->{
            check(holds(bag,0,COVER,4) && count(COVER)==0 && count(ANCHOR)==28 && p.text("BrowseStockText").equals("Back to items"),
                "direct to inventory spends one bill "+p.text("Reply"));
            p.click("SendSystem");
        });
        test.later(48,()->p.click("Action"));
        test.later(56,()->{
            check(count(COVER)==4 && count(ANCHOR)==24 && count(STONE)==6 && p.text("BrowseStockText").equals("Show in storage"),
                "direct to system spends one bill "+p.text("Reply"));
            p.drag(105,0,"Storage",11,COVER,false);
        });
        test.later(64,()->{
            check(count(STONE)==6 && holds(bag,11,WIRE,4) && count(ANCHOR)==24,"incompatible destination costs nothing");
            check(p.release(105,0,"Hotbar",8,COVER,4),"recipe result lands through the hotbar binding");
        });
        test.later(72,()->{
            check(holds(bar,8,COVER,4) && count(COVER)==4 && count(ANCHOR)==20 && count(STONE)==5,
                "drag recipe overrides system destination "+p.text("Reply"));
            p.release(105,0,"Hotbar",8,STONE,4);
        });
        test.later(80,()->{
            check(holds(bar,8,COVER,4) && count(STONE)==5,"wrong drag identity cannot craft");
            p.drag(101,8,"Storage",0,COVER,false);
        });
        test.later(88,()->{
            check(holds(bar,8,COVER,0) && holds(bag,0,COVER,8),"bag and hotbar merge");
            p.dismiss();
            test.later(7,()->machines(p,bag,bar,done));
        });
    }
    private void machines(PretendPlayer p,ItemContainer bag,ItemContainer bar,Runnable done) {
        bag.setItemStackForSlot((short)3,new ItemStack(CELL),false);
        bag.setItemStackForSlot((short)4,new ItemStack("Lattice_Speed_Card"),false);
        open(p,1);
        test.later(8,()->check(p.release(100,3,"Bay5",0,CELL,1),"drive subscribes to drop"));
        test.later(16,()->{
            check(holds(at(1).bays(),5,CELL,1) && holds(bag,3,CELL,0),"drive accepts the exact cell bay "+p.text("Reply"));
            p.drag(100,4,"Bay6",0,"Lattice_Speed_Card",false);
        });
        test.later(24,()->{
            check(holds(at(1).bays(),6,CELL,0) && holds(bag,4,"Lattice_Speed_Card",1),"invalid drive payload stays in bag");
            p.drag(111,0,"Hotbar",6,CELL,false);
        });
        test.later(32,()->{
            check(holds(at(1).bays(),5,CELL,0) && holds(bar,6,CELL,1),"drive returns exact cell to hotbar");
            p.dismiss();
        });
        test.later(40,()->open(p,5));
        test.later(48,()->p.drag(100,4,"Card2",0,"Lattice_Speed_Card",false));
        test.later(56,()->{
            check(holds(at(5).card(),2,"Lattice_Speed_Card",1) && holds(bag,4,CELL,0),"put upgrade into chosen socket "+p.text("Reply"));
            p.drag(130,0,"Storage",3,"Lattice_Speed_Card",false);
        });
        test.later(64,()->{
            check(holds(bag,3,"Lattice_Speed_Card",1) && holds(at(5).card(),2,CELL,0),"upgrade out to specific square");
            p.dismiss();
        });
        test.later(72,()->open(p,4));
        test.later(80,()->check(p.text("SourceText").equals("Samples") && !p.seen().contains("#Side"),
            "new pattern terminal opens directly on the sample grid"));
        test.later(88,()->{
            check(p.seen().contains("#Samples") && p.seen().contains("#Middle") && index(p,STONE)>=0,"pattern grid and filtered stock visible together");
            p.drag(102,index(p,STONE),"Samples",6,STONE,false);
        });
        test.later(96,()->{
            check(count(STONE)==5 && p.slots("Samples").contains("1 "+STONE),"stock sample consumes nothing "+p.text("Reply"));
            p.drag(100,11,"Samples",4,WIRE,false);
        });
        test.later(104,()->{
            check(holds(bag,11,WIRE,4) && p.slots("Samples").contains("4 "+WIRE),"inventory sample consumes nothing "+p.text("Reply"));
            p.drag(139,4,"Storage",9,WIRE,false);
        });
        test.later(112,()->{
            check(holds(bag,9,WIRE,0) && !p.slots("Samples").contains("4 "+WIRE),"clearing a ghost sample cannot create items");
            p.click("Sort");
        });
        test.later(120,()->p.dismiss());
        test.later(128,()->rearrange(p,bag,()->tool(p,bag,bar,()->compact(p,bag,bar,done))));
    }

    private void rearrange(PretendPlayer p,ItemContainer bag,Runnable done) {
        var press=at(5);
        var trays=press.bays();
        String die="Lattice_Logic_Press",speed="Lattice_Speed_Card",gold="Ingredient_Bar_Gold";
        trays.setItemStackForSlot((short)0,new ItemStack(die),false);
        press.card().setItemStackForSlot((short)0,new ItemStack(speed),false);
        press.changed();
        open(p,5);
        test.later(8,()->check(p.release(106,0,"Bay2",0,die,1),"press destination bound"));
        test.later(16,()->{
            check(holds(trays,2,die,1) && holds(trays,0,die,0),"slide press to opposite end "+p.text("Reply"));
            p.drag(108,0,"Bay1",0,die,false);
        });
        test.later(24,()->{
            check(holds(trays,2,die,1) && holds(trays,1,die,0),"press cannot occupy the workpiece tray");
            p.drag(128,0,"Card1",0,speed,false);
        });
        test.later(32,()->{
            check(holds(press.card(),1,speed,1) && holds(press.card(),0,speed,0),"move a card between Inscriber sockets");
            for (short i=0;i<4;i++) press.card().setItemStackForSlot(i,new ItemStack(speed),false);
            trays.setItemStackForSlot((short)1,new ItemStack(gold),false);
            press.changed();
            test.when(()->press.pressStroke()>0,world.getTps()*3,()->{
                check(press.pressStroke()>0,"gold starts a real press stroke");
                p.click("Bay2",0,false);
                p.drag(107,0,"Storage",22,gold,false);
                test.later(5,()->{
                    check(p.seen().containsAll(java.util.List.of("#PressInputs","#PressTrack","#PressFill","#PressStatus"))
                        && p.text("PressStatus").startsWith("Pressing"),"live stroke and progress bar remain visible during clicks");
                    check(p.hasPage() && holds(trays,2,die,1) && holds(trays,1,gold,1) && holds(bag,22,gold,0),
                        "active stroke locks both click and drag without closing the page");
                    test.when(()->press.pressStroke()==0,world.getTps()*3,()->{
                        check(p.hasPage() && holds(press.result(),0,"Lattice_Logic_Print",1) && holds(trays,1,gold,0),
                            "exactly one print after retraction, same screen");
                        if (!p.hasPage()) open(p,5);
                        test.later(9,()->{
                            check(p.text("PressStatus").matches("Ready +100%") && p.seen().contains("#PressFill"),
                                "full bar and ready status on the open Inscriber");
                            prints(p,bag,done);
                        });
                    });
                });
            });
        });
    }

    private void prints(PretendPlayer p,ItemContainer bag,Runnable done) {
        var press=at(5);
        var trays=press.bays();
        String die="Lattice_Logic_Press",logic="Lattice_Logic_Print",silicon="Lattice_Silicon_Print";
        p.drag(108,0,"Storage",22,die,false);
        test.later(8,()->{
            check(holds(bag,22,die,1),"unlock both inputs after retraction");
            check(p.release(136,0,"Bay0",0,logic,1),"press result to first input bound");
        });
        test.later(16,()->{
            check(press.result().isEmpty() && holds(trays,0,logic,1),"reuse the output print without a trip through the bag");
            trays.setItemStackForSlot((short)2,new ItemStack(silicon,3),false);
            press.changed();
        });
        test.later(25,()->p.rightRelease(108,0,"Bay0",0,silicon));
        test.later(33,()->{
            check(holds(trays,2,silicon,3) && holds(trays,0,logic,1),"no partial exchange of unlike print stacks");
            p.release(108,0,"Bay0",0,silicon,3);
        });
        test.later(41,()->{
            check(holds(trays,2,logic,1) && holds(trays,0,silicon,3),"swap complete compatible print stacks");
            p.drag(106,0,"Output",0,silicon,false);
        });
        test.later(49,()->{
            check(press.result().isEmpty() && holds(trays,0,silicon,3),"prints cannot move back into output");
            p.drag(108,0,"Storage",23,logic,false);
        });
        test.later(57,()->p.rightRelease(106,0,"Bay2",0,silicon));
        test.later(65,()->{
            check(holds(bag,23,logic,1) && holds(trays,0,silicon,3) && holds(trays,2,silicon,0),
                "partial slide cannot leave duplicate prints in both trays");
            press.configure(UP,null,2,0);
            press.result().setItemStackForSlot((short)0,new ItemStack(logic,3),false);
            press.changed();
        });
        test.later(74,()->p.release(136,0,"Bay2",0,logic,3));
        test.later(82,()->{
            check(holds(trays,0,silicon,3) && holds(trays,2,logic,2) && holds(press.result(),0,logic,1),
                "result drag honors a two-item limit and leaves the excess in output");
            p.drag(136,0,"Bay2",0,logic,false);
        });
        test.later(90,()->{
            check(holds(trays,2,logic,2) && holds(press.result(),0,logic,1),"a full tray refuses another result");
            p.dismiss();
            test.later(8,()->covers(p,done));
        });
    }

    private void covers(PretendPlayer p,Runnable done) {
        var cable=at(6);
        var parts=cable.bays();
        parts.setItemStackForSlot((short)0,new ItemStack(ANCHOR),false);
        parts.setItemStackForSlot((short)3,new ItemStack("Lattice_Terminal"),false);
        parts.setItemStackForSlot((short)6,new ItemStack(COVER),false);
        parts.setItemStackForSlot((short)8,new ItemStack("Lattice_Facade"),false);
        cable.changed();
        var terminal=cable.part(SOUTH);
        open(p,6);
        test.later(8,()->check(p.release(122,0,"Fit7",0,COVER,1),"cover destination bound"));
        test.later(16,()->{
            check(holds(parts,0,ANCHOR,1) && holds(parts,7,COVER,1) && holds(parts,6,COVER,0),"slide a cover without disturbing an anchor");
            p.drag(123,0,"Fit8",0,COVER,false);
        });
        test.later(24,()->{
            check(holds(parts,8,COVER,1) && holds(parts,7,"Lattice_Facade",1),"exchange two finishes");
            p.drag(124,0,"Fit2",0,COVER,false);
        });
        test.later(32,()->{
            check(holds(parts,2,COVER,0) && holds(parts,8,COVER,1),"no cover in the part row");
            p.drag(116,0,"Fit2",0,ANCHOR,false);
        });
        test.later(40,()->{
            check(holds(parts,0,ANCHOR,0) && holds(parts,2,ANCHOR,1) && holds(parts,8,COVER,1),"move anchor underneath a finish");
            check(cable.displayedCover(NORTH).contains(COVER) && cable.displayedCover(UP).equals("Lattice_Facade"),
                "displayed finishes follow the new sides");
            p.drag(118,0,"Fit3",0,ANCHOR,false);
        });
        test.later(48,()->{
            check(terminal!=null && cable.part(SOUTH)==terminal && holds(parts,2,ANCHOR,1)
                && holds(parts,3,"Lattice_Terminal",1),"an anchor cannot replace a mounted terminal");
            p.dismiss();
            test.later(8,done);
        });
    }

    private void compact(PretendPlayer p,ItemContainer bag,ItemContainer bar,Runnable done) {
        bag.clear();
        bar.clear();
        var tray=at(2).craftingGrid();
        tray.clear();
        tray.setItemStackForSlot((short)2,new ItemStack(PRISM,25),false);
        tray.setItemStackForSlot((short)7,new ItemStack(COPPER,25),false);
        at(2).changed();
        open(p,2);
        test.later(8,()->{
            check(p.seen().contains("#Middle") && p.slots("CraftResult").contains("4 "+WIRE)
                && p.seen().contains("#ChooseRecipe"),"the Items tray offers four Glass Fibre");
            p.click("CraftResult",0,true);
        });
        // One stack needs 25 batches. The first world step handles at most 16.
        test.later(12,()->test.when(tray::isEmpty,90,()->{
            check(tray.isEmpty() && holds(bag,0,WIRE,100) && count(WIRE)==4,
                "compact result finishes a full stack over multiple steps "+p.text("Reply")+" bag="+bag.getItemStack((short)0)
                    +" bar="+bar.getItemStack((short)0)+" tray="+Containers.stacks(tray)+" stored="+count(WIRE));
            p.dismiss();
            test.later(6,()->split(p,bag,bar,done));
        }));
    }

    // Supplying a quantity on a drag must never pick up the whole source pile.
    private void split(PretendPlayer p,ItemContainer bag,ItemContainer bar,Runnable done) {
        bag.clear();
        bar.clear();
        int total=count(STONE);
        check(total>=5,"enough stone for a split stack");
        open(p,2);
        test.later(8,()->check(p.release(102,index(p,STONE),"Storage",0,STONE,2),"inventory subscribes to drop"));
        test.later(16,()->{
            check(holds(bag,0,STONE,2) && count(STONE)==total-2,"two from network to pack "+p.text("Reply"));
            p.drag(100,0,"Index",3,STONE,false);
        });
        test.later(24,()->{
            check(count(STONE)==total && holds(bag,0,STONE,0),"return split stack to storage");
            check(p.release(102,index(p,STONE),"CraftGrid",4,STONE,3),"crafting tray subscribes to drop");
        });
        test.later(32,()->{
            check(holds(at(2).craftingGrid(),4,STONE,3) && count(STONE)==total-3,"three from network to tray "+p.text("Reply"));
            check(p.release(103,4,"Index",3,STONE,3),"stock subscribes to drop");
        });
        test.later(40,()->{
            check(count(STONE)==total && holds(at(2).craftingGrid(),4,STONE,0),"return split tray stack");
            p.drag(102,index(p,STONE),"Hotbar",7,STONE,true,3);
        });
        test.later(48,()->{
            check(holds(bar,7,STONE,1) && count(STONE)==total-1,"right drag still takes one");
            p.dismiss();
        });
        test.later(56,()->{
            bag.setItemStackForSlot((short)8,new ItemStack(PRISM,7),false);
            open(p,4);
        });
        test.later(64,()->check(p.release(100,8,"Samples",5,PRISM,3),"encoder subscribes to drop"));
        test.later(72,()->{
            check(p.slots("Samples").get(5).equals("3 "+PRISM) && holds(bag,8,PRISM,7),
                "encoder samples only the selected three "+p.text("Reply"));
            p.dismiss();
        });
        test.later(80,()->open(p,3));
        test.later(88,()->p.drag(100,8,"Targets",4,PRISM,false,3));
        test.later(96,()->{
            check(p.slots("Targets").get(4).equals("3 "+PRISM) && holds(bag,8,PRISM,7),
                "request three without consuming samples "+p.text("Reply"));
            check(p.release(100,8,"OnHand",4,PRISM,2),"Interface subscribes to drop");
        });
        test.later(104,()->{
            check(p.slots("OnHand").get(4).equals("2 "+PRISM) && holds(bag,8,PRISM,5),
                "Interface accepts two of seven "+p.text("Reply"));
            p.drag(138,4,"Storage",8,PRISM,false);
        });
        test.later(112,()->{
            check(holds(bag,8,PRISM,7) && p.slots("OnHand").get(4).isEmpty(),"all seven back after splitting");
            p.dismiss();
        });
        test.later(120,()->{
            var ref=p.ref().getReference();
            var active=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getActiveSlot();
            bar.setItemStackForSlot(active,new ItemStack("Lattice_Network_Tool"),false);
            p.open(com.hytaleinfinite.lattice.NetworkTool.open(p.ref(),bar,active,null));
        });
        test.later(128,()->p.click("PickPlace"));
        test.later(136,()->p.click("Storage",8,true));
        test.later(144,()->p.click("Storage",9,false));
        test.later(152,()->{
            check(holds(bag,8,PRISM,6) && holds(bag,9,PRISM,1),"Network Tool remembers right pick "+p.text("Reply"));
            p.click("PickPlace");
        });
        test.later(160,()->p.click("Storage",8,false));
        test.later(168,()->p.click("Storage",9,true));
        test.later(176,()->{
            check(holds(bag,8,PRISM,5) && holds(bag,9,PRISM,2),"Network Tool respects right placement "+p.text("Reply"));
            p.dismiss();
        });
        test.later(184,()->refreshDrag(p,done));
    }

    // The live game reported a right release into square 2 while a page
    // update was in flight. A change to the actual tray must still block it.
    private void refreshDrag(PretendPlayer p,Runnable done) {
        open(p,2);
        int total=count(STONE);
        var tray=at(2).craftingGrid();
        test.later(8,()->p.release(102,index(p,STONE),"CraftGrid",2,STONE,3));
        test.later(16,()->{
            check(holds(tray,2,STONE,3),"right release starts with three in square 3");
            p.keepUp(false);
            int sent=p.pagesSent();
            // Source completion is a no-op that still receives a page reply.
            p.drag(103,2,"CraftGrid",2,STONE,false);
            test.later(5,()->{
                check(p.pagesSent()>sent,"held acknowledgement for an unchanged tray");
                check(p.rightRelease(103,2,"CraftGrid",1,STONE),"right release is bound to the tray");
            });
            test.later(12,()->{
                check(holds(tray,2,STONE,2) && holds(tray,1,STONE,1),"right release survives a cosmetic refresh");
                p.rightRelease(103,2,"CraftGrid",0,STONE);
            });
            test.later(19,()->{
                check(holds(tray,0,STONE,0),"no second transfer while changed tray slots await acknowledgement");
                p.keepUp(true);
            });
            test.later(25,()->{
                if (holds(tray,1,STONE,1)) p.drag(103,1,"CraftGrid",2,STONE,false);
            });
            test.later(33,()->{
                check(holds(tray,2,STONE,3),"confirmed tray accepts the merge");
                p.drag(103,2,"Index",13,STONE,false);
            });
            test.later(41,()->{
                check(count(STONE)==total && tray.isEmpty(),"right drag returns all Stone once");
                p.dismiss();
                test.later(6,done);
            });
        });
    }

    private void tool(PretendPlayer p,ItemContainer bag,ItemContainer bar,Runnable done) {
        var ref=p.ref().getReference();
        var hand=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var slot=hand.getActiveSlot();
        int other=slot==2 ? 3 : 2;
        bar.setItemStackForSlot(slot,new ItemStack("Lattice_Network_Tool"),false);
        p.open(com.hytaleinfinite.lattice.NetworkTool.open(p.ref(),bar,slot,null));
        test.later(8,()->check(p.release(100,3,"Kit",5,"Lattice_Speed_Card",1),"Network Tool subscribes to drop"));
        test.later(16,()->{
            check(holds(bag,3,CELL,0) && p.slots("Kit").size()==9 && p.slots("Kit").get(5).equals("1 Lattice_Speed_Card"),
                "Network Tool accepts the chosen card socket "+p.text("Reply"));
            p.drag(102,5,"Kit",8,"Lattice_Speed_Card",false);
        });
        test.later(24,()->{
            check(p.slots("Kit").size()==9 && p.slots("Kit").get(8).equals("1 Lattice_Speed_Card"),"move inside tool");
            p.drag(102,8,"Hotbar",slot,"Lattice_Speed_Card",false);
        });
        test.later(32,()->{
            check(holds(bar,slot,"Lattice_Network_Tool",1) && p.slots("Kit").contains("1 Lattice_Speed_Card"),"held tool cannot overwrite itself");
            p.drag(102,8,"Hotbar",other,"Lattice_Speed_Card",false);
        });
        test.later(40,()->{
            check(holds(bar,other,"Lattice_Speed_Card",1) && !p.slots("Kit").contains("1 Lattice_Speed_Card"),
                "tool returns one real card to the hotbar "+p.text("Reply"));
            p.dismiss();
        });
        test.later(48,done);
    }
}
