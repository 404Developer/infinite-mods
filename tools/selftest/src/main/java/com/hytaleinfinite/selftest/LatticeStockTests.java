package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

/** A higher priority cable interface and a second, independently powered network. */
record LatticeStockTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron", COPPER="Ingredient_Bar_Copper";
    private void check(boolean pass,String label) { test.expect(pass,"Lattice interface • "+label); }
    private Device node(int dx) { return Device.at(world,x+dx,y,z); }
    private void put(int dx,int dy,String id) { test.place(x+dx,y+dy,z,"Lattice_"+id,Direction.UP); }
    private ItemPort port(int dx) { return ItemLookup.find(world,x+dx,y+(dx==7 ? 1 : 0),z,Direction.SOUTH); }
    private FluidPort liquid(int dx) { return FluidLookup.find(world,x+dx,y+(dx==7 ? 1 : 0),z,Direction.SOUTH); }
    private int count(int dx,String id) {
        var s=port(dx).extract(100,item->item.getItemId().equals(id),true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private static ItemStack vessel(String id) { return FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),id); }
    void build() {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Interface","Smart_Cable","Interface"};
        for (int i=0;i<line.length;i++) put(i,0,line[i]);
        put(5,1,"Storage_Bus");
        put(6,1,"Creative_Energy_Cell");
        put(7,1,"Interface");
        test.later(9,()->{
            node(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            node(1).changed();
            node(4).bays().setItemStackForSlot((short)Direction.SOUTH.ordinal(),new ItemStack("Lattice_Interface"),false);
            node(4).changed();
            var high=node(4).part(Direction.SOUTH);
            high.priority(150);
            high.requestStock(0,new ItemStack(IRON),false,7);
            node(3).requestStock(0,new ItemStack(IRON),false,8);
            node(5).requestStock(0,new ItemStack(COPPER),false,5);
            node(5).requestStock(1,vessel("Water"),true,2550);
            node(5).requestStock(2,vessel("Lava"),true,1350);
        });
    }
    private void filtering() {
        var face=node(5);
        var copper=face.stockSlot(0);
        var empty=face.stockSlot(3);
        var ingot=new ItemStack(COPPER);
        var iron=new ItemStack(IRON);
        var tanks=face.fluidPorts(Direction.NORTH);
        check(copper.insert(ingot,true)==1 && copper.insert(iron,true)==0 && empty.insert(iron,true)==1
            && empty.insert(ingot,true)==1 && face.stockSlot(1).insert(ingot,true)==0
            && face.stockSlot(-1)==null && face.stockSlot(9)==null,"indexed slot respects both the item and liquid targets");
        check(tanks.size()==9 && tanks.get(0).insert("Water",1,true)==0 && tanks.get(1).insert("Water",1,true)==1
            && tanks.get(1).insert("Lava",1,true)==0 && tanks.get(2).capacity()==16000 && tanks.get(3).insert("Water",1,true)==1,
            "water cannot enter an item or lava slot and the free slot accepts both media");
        var inbound=port(5);
        check(inbound.insert(iron,false)==1 && ItemStack.isEmpty(copper.extract(1,s->true,true))
            && iron.equals(empty.extract(1,s->true,true)) && inbound.insert(ingot,false)==1
            && ingot.equals(copper.extract(1,s->true,false)) && iron.equals(empty.extract(1,s->true,false)),
            "incoming iron skips the copper target and the next copper fills it without displacing iron");
        check(inbound.canInsertAll(java.util.List.of(ingot,iron)) && count(5,COPPER)==0
            && inbound.insert(ingot,false)==1 && ingot.equals(copper.extract(1,s->true,false)) && count(5,COPPER)==0,
            "an automatic deposit chooses the matching target before the free slot");
        check(liquid(5).insert("Lava",117,false)==117 && tanks.get(2).amount()==117 && tanks.get(3).amount()==0
            && tanks.get(2).extract("Lava",117,false)==117,"fluid insertion uses the matching reservoir first");
        var fitted=node(4).part(Direction.SOUTH);
        check(fitted.stockSlot(0).insert(iron,true)==1 && fitted.stockSlot(0).insert(ingot,true)==0
            && fitted.stockSlot(1).insert(ingot,true)==1,"mounted interfaces retain their own slot rules");
        check(empty.insert(ingot,false)==1 && tanks.get(3).insert("Water",1,true)==0 && ingot.equals(empty.extract(1,s->true,false))
            && tanks.get(3).insert("Water",1,false)==1 && empty.insert(iron,true)==0 && tanks.get(3).extract("Water",1,false)==1,
            "the same physical slot cannot hold an item and fluid together");
    }

    void exercise() {
        filtering();
        check(port(2).insert(new ItemStack(IRON,11),false)==11 && port(2).insert(new ItemStack(COPPER,17),false)==17
            && liquid(2).insert("Water",6000,false)==6000 && liquid(2).insert("Lava",2000,false)==2000,"network can supply requests");
        test.later(26,this::inspect);
    }
    private void inspect() {
        check(count(4,IRON)==7 && count(3,IRON)==4 && count(2,IRON)==0,
            "higher priority cable interface gets scarce stock before the full block");
        check(ItemLookup.find(world,x+4,y,z,Direction.NORTH)==null,"only the mounted face exposes its inventory");
        check(count(5,COPPER)==5 && count(7,COPPER)==5 && count(2,COPPER)==12,
            "external bus reads the stock buffer instead of its entire parent grid");
        var tanks=FluidLookup.findAll(world,x+5,y,z,Direction.UP);
        check(tanks.size()==9 && tanks.get(1).amount()==2550 && tanks.get(2).amount()==1350
            && liquid(7).extract("Lava",5000,true)==1350 && liquid(7).extract("Water",5000,true)==2550,
            "one interface exposes distinct water and lava reservoirs");
        check(liquid(2).extract("Water",10000,true)==3450 && liquid(2).extract("Lava",10000,true)==650,
            "requested volumes came out of the drive exactly once");
    }
    void restart() {
        inspect();
        var out=port(7).extract(2,s->s.getItemId().equals(COPPER),false);
        check(!ItemStack.isEmpty(out) && out.getQuantity()==2 && count(5,COPPER)==3
            && liquid(7).extract("Lava",300,false)==300,"real item and fluid withdrawals on the secondary grid");
        check(port(5).insert(new ItemStack(IRON,3),true)==3 && count(5,IRON)==0
            && port(5).insert(new ItemStack(IRON,3),false)==3,"unrequested stock can enter free slots");
    }
    void visit(PretendPlayer player,Runnable done) {
        check(count(5,COPPER)==5 && count(2,COPPER)==10 && count(5,IRON)==0 && count(3,IRON)==7
            && liquid(7).extract("Lava",5000,true)==1350 && liquid(2).extract("Lava",5000,true)==350,
            "replenishment and excess return balance after restart");
        var actor=player.ref().getReference();
        var inv=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        inv.setItemStackForSlot((short)6,new ItemStack(COPPER,7),false);
        inv.setItemStackForSlot((short)5,vessel("Water"),false);
        player.stand(x+5.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+5,y,z)));
        test.later(4,()->{
            check(player.slots("Targets").getFirst().equals("5 "+COPPER) && player.slots("OnHand").getFirst().equals("5 "+COPPER),
                "separate requests and actual inventory in the interface");
            player.type("Amount","7/3");
        });
        test.later(8,()->player.click("Set"));
        test.later(20,()->{
            check(count(5,COPPER)==3 && count(2,COPPER)==12,"lowering a target returns only excess");
            player.click("Targets",3,false);
        });
        test.later(24,()->player.click("Storage",6,false));
        test.later(36,()->{
            check(count(2,COPPER)==5 && count(5,COPPER)==3,"second copper target withdrew seven from the drive");
            check(player.slots("OnHand").get(3).equals("7 "+COPPER) && inv.getItemStack((short)6).getQuantity()==7,
                "the screen shows fresh stock without spending a sample ("+player.slots("OnHand")+")");
            player.click("Targets",4,false);
        });
        test.later(40,()->player.click("Storage",5,true));
        test.later(52,()->{
            check(liquid(7).extract("Water",5000,true)==3550 && inv.getItemStack((short)5).equals(vessel("Water")),
                "right-click filled vessel requests a bucket");
            player.click("Action");
        });
        test.later(64,()->{
            check(liquid(7).extract("Water",5000,true)==2550 && liquid(2).extract("Water",5000,true)==3450,
                "clearing the request returns liquid to the drive");
            player.click("Mode");
        });
        test.later(68,()->player.click("OnHand",3,true));
        test.later(80,()->{
            check(player.text("ModeText").equals("Local only") && player.slots("OnHand").get(3).equals("6 "+COPPER),
                "manual mode keeps a local inventory without automatic refilling");
            player.dismiss();
            test.later(4,done);
        });
    }
}
