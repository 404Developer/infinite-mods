package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

record LatticeResearchTests(SelfTest test,World world,int x,int y,int z) {
    private static final String MONEY="Ingredient_Life_Essence";
    private void check(boolean ok,String text) { test.expect(ok,"Lattice researcher • "+text); }
    private Device dock() { return Device.at(world,x,y,z); }

    void build() {
        test.place(x-1,y,z,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x,y,z,"Lattice_Charger",Direction.UP);
        test.later(17,()->{
            var result=dock().invite();
            check(result.equals("Researcher called"),"call a researcher to a powered charger ("+result+")");
        });
        test.later(40,()->check(dock().researcherPresent(),"spawn an interactable worker"));
    }

    private int count(ItemContainer inventory,String item) {
        return Containers.stacks(inventory).stream().filter(s->s.getItemId().equals(item)).mapToInt(ItemStack::getQuantity).sum();
    }

    private void open(PretendPlayer player) {
        player.stand(x+.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z)));
        test.later(4,()->player.click("Action"));
    }

    void visit(PretendPlayer player,Runnable done) {
        if (!test.expect(dock().researcherPresent(),"Lattice researcher • worker returns on restart")) {
            done.run();
            return;
        }
        var actor=player.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        bag.clear();
        open(player);
        test.later(10,()->{
            check(player.text("Rank").equals("Rank 1 / 5") && player.slots("Offers").contains("4 Lattice_Prism")
                && player.slots("Offers").contains("1 Lattice_Meteorite_Compass") && player.slots("Payment").contains("3 "+MONEY),
                "show two starting offers with their actual payment");
            player.click("Trade");
        });
        test.later(14,()->{
            check(player.text("Reply").equals("Not enough materials") && player.text("Stock").contains("8 left")
                && count(bag,"Lattice_Prism")==0,"a failed trade costs nothing");
            bag.setItemStackForSlot((short)0,new ItemStack(MONEY,1),false);
            bag.setItemStackForSlot((short)1,new ItemStack(MONEY,47),false);
        });
        for (int i=0;i<8;i++) test.later(18+i*4,()->player.click("Trade"));
        test.later(50,()->{
            check(player.text("Rank").equals("Rank 3 / 5") && count(bag,MONEY)==24 && count(bag,"Lattice_Prism")==32
                && player.slots("Offers").contains("4 Lattice_Phase_Crystal"),"split-stack payment and two rank unlocks");
            player.click("Trade");
        });
        test.later(54,()->{
            check(count(bag,MONEY)==24 && count(bag,"Lattice_Prism")==32 && player.text("Reply").equals("Sold out for today"),
                "exhausted offers cannot charge a ninth payment");
            player.click("Offers",1,false);
        });
        for (int i=0;i<8;i++) test.later(58+i*4,()->player.click("Trade"));
        test.later(90,()->{
            check(player.text("Rank").equals("Rank 5 / 5") && count(bag,"Lattice_Meteorite_Compass")==8
                && count(bag,MONEY)==8 && player.slots("Offers").contains("5 Ingredient_Tree_Sap"),"the ninth offer unlocks at rank five");
            player.dismiss();
            dock().invite();
        });
        test.later(101,()->{
            check(!dock().researcherPresent(),"dismissing the researcher removes the entity");
            dock().invite();
        });
        test.later(112,()->open(player));
        test.later(122,()->{
            check(player.text("Stock").contains("0 left") && player.text("Rank").equals("Rank 5 / 5"),
                "recalling a worker retains its rank and stock");
            var clock=actor.getStore().getResource(WorldTimeResource.getResourceType());
            clock.setGameTime(clock.getGameTime().plusSeconds(86400),world,actor.getStore());
            player.click("Trade");
        });
        test.later(132,()->{
            check(count(bag,MONEY)==5 && count(bag,"Lattice_Prism")==36 && player.text("Stock").contains("7 left"),
                "a new game day refreshes exhausted offers");
            player.dismiss();
            test.later(4,done);
        });
    }
}
