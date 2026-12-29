package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Choose an item, the contents of an item, and a registered add-on fluid
 * in an empty workshop. Only stock actually paid in can leave the grid. */
record LatticeFilterCatalogueTests(SelfTest test,World world,int x,int y,int z) {
    private static final String BAR="Ingredient_Bar_Iron",COOLANT="SelfTest_Coolant";
    private void check(boolean ok,String name) { test.expect(ok,"Lattice catalogue • "+name); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    void visit(PretendPlayer player,Runnable done) {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Export_Bus","Sky_Stone_Chest"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],UP);
        test.place(x+3,y-1,z,"Lattice_Sky_Stone_Tank",UP);
        test.later(18,()->{
            at(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            at(1).changed();
            at(3).card().setItemStackForSlot((short)0,new ItemStack("Lattice_Speed_Card"),false);
            at(3).configure(EAST,null,0,0);
            player.stand(x+3.5,y+1,z+.5);
            var actor=player.ref().getReference();
            var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            bag.clear();
            player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
            test.later(4,()->player.click("Source"));
            test.later(8,()->player.click("Source"));
            test.later(12,()->player.type("Search","*ingredient_bar_iron"));
            test.later(16,()->{
                check(player.text("SourceText").equals("Catalogue") && player.slots("Index").getFirst().equals("1 "+BAR),
                    "find an iron bar without owning one");
                player.click("Index",0,false);
            });
            test.later(20,()->{
                check(player.text("Summary").contains("1 of 18") && player.text("Reply").startsWith("Filter added"),
                    "add one plain item filter");
                player.type("Search","*infinite_canister_water");
            });
            test.later(24,()->player.click("Index",0,true));
            test.later(28,()->{
                check(player.text("Summary").contains("2 of 18") && player.text("Reply").endsWith("Water"),
                    "right-click a virtual canister for its fluid");
                player.type("Search","*container_bucket_state_filled_water");
            });
            test.later(32,()->{
                var row=player.slots("Index").getFirst();
                check(row.equals("1 *Container_Bucket_State_Filled_Water"),"find the actual filled bucket ("+row+")");
                player.click("Index",0,true);
            });
            test.later(36,()->{
                check(player.text("Summary").contains("2 of 18") && player.text("Reply").equals("Already listed or full"),
                    "a bucket cannot add the same fluid twice ("+player.text("Reply")+", "+player.text("Summary")+")");
                player.click("Source");
            });
            test.later(40,()->player.type("Search","Test Coolant"));
            test.later(44,()->{
                check(player.text("SourceText").equals("Fluids") && player.slots("Index").getFirst().equals("1 Infinite_Canister_Sample"),
                    "resolve a registered liquid with no source block");
                player.click("Index",0,false);
            });
            test.later(48,()->{
                check(player.text("Summary").contains("3 of 18") && player.text("Reply").endsWith("Test Coolant"),
                    "the registered liquid has its own filter");
                player.type("Search","");
            });
            test.later(52,()->player.click("Source"));
            test.later(56,()->{
                var box=ItemLookup.find(world,x+4,y,z,WEST);
                var tank=FluidLookup.find(world,x+3,y-1,z,UP);
                check(player.text("SourceText").equals("Filters") && player.slots("Index").stream().filter(s->!s.isEmpty()).count()==3
                    && bag.isEmpty() && ItemStack.isEmpty(box.extract(64,s->true,true)) && tank.amount()==0
                    && ItemStack.isEmpty(at(2).port(UP).extract(64,s->true,true)),
                    "no free items or liquid in the player, network or targets");
                check(at(2).port(UP).insert(new ItemStack(BAR,3),false)==3,"pay in three real bars");
                test.when(()->!ItemStack.isEmpty(box.extract(64,s->true,true)),world.getTps()*4,()->{
                    var received=box.extract(64,s->true,false);
                    check(!ItemStack.isEmpty(received) && received.getItemId().equals(BAR) && received.getQuantity()==3,
                        "only three paid bars reach the chest");
                    player.click("Face");
                    test.later(4,()->{
                        check(player.text("FaceText").equals("DOWN") && at(2).fluidPort(UP).insert(COOLANT,375,false)==375,
                            "turn to the tank and deposit 375 mB of coolant");
                        test.when(()->tank.amount()>0,world.getTps()*4,()->{
                            check(tank.amount()==375 && tank.fluid().equals(COOLANT) && bag.isEmpty() && at(2).fluidPort(UP).amount()==0,
                                "only the paid coolant reaches the tank");
                            player.dismiss();
                            test.later(5,done);
                        });
                    });
                });
            });
        });
    }
}
