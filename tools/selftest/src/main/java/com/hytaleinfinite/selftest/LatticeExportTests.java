package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

record LatticeExportTests(SelfTest test,World world,int x,int y,int z) {
    private static final String PRISM="Lattice_Prism",IRON="Ingredient_Bar_Iron",COPPER="Ingredient_Bar_Copper";
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice export • "+what); }
    private Device bus() { return Device.at(world,x,y,z); }
    private ItemPort storage() { return ItemLookup.find(world,x,y,z-5,null); }
    private int count(ItemPort port,String key) {
        var found=port.extract(100,s->s.getItemId().equals(key),true);
        return ItemStack.isEmpty(found) ? 0 : found.getQuantity();
    }
    private int vault(String key) { return count(ItemLookup.find(world,x,y-1,z,null),key); }

    void visit(PretendPlayer player,Runnable done) {
        var provider=Device.at(world,x,y,z-3);
        var slot=provider.bays().getItemStack((short)0);
        check(provider.online() && !ItemStack.isEmpty(slot) && slot.getFromMetadataOrNull("LatticeRecipe",com.hypixel.hytale.codec.Codec.STRING)!=null,
            "restock provider still has its instruction ("+provider.online()+", "+slot+")");
        var offered=com.hytaleinfinite.lattice.Crafting.craftable(bus());
        check(offered.values().stream().anyMatch(s->new ItemStack(PRISM).isStackableWith(s) && s.getQuantity()==4),
            "export bus sees the four-prism output ("+offered+")");
        bus().card().setItemStackForSlot((short)1,new ItemStack("Lattice_Capacity_Card"),false);
        bus().changed();
        player.stand(x+.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z)));
        test.later(4,()->{
            check(player.text("TrafficText").equals("Round robin") && player.text("ActionText").equals("Stock first"),
                "upgrade cards expose scheduling and stock preference");
            check(player.text("PaceText").equals("Rapid") && player.text("Cost").equals("8 items or 500 mB"),
                "the saved outlet starts with rapid rates");
            player.click("Pace");
        });
        test.later(7,()->{
            check(bus().adaptiveTransfers() && player.text("PaceText").equals("Adaptive")
                && player.text("Cost").equals("1 item or 125 mB"),"switch to adaptive timing and read both limits");
            player.click("Pace");
        });
        test.later(10,()->{
            check(!bus().adaptiveTransfers() && player.text("CostMore").equals("Every 0.2 s"),
                "switch back to rapid timing");
            player.click("Action");
        });
        test.later(13,()->player.click("Traffic"));
        test.later(16,()->{
            check(player.text("ActionText").equals("Craft only") && player.text("TrafficText").equals("First available"),
                "choose direct delivery of a fresh batch");
            player.click("Traffic");
        });
        test.later(20,()->{
            check(player.text("TrafficText").equals("Random"),"choose random order");
            player.click("Traffic");
        });
        test.later(24,()->{
            player.dismiss();
            check(vault(PRISM)==8 && count(storage(),PRISM)==0,"original vault balance after reload ("+vault(PRISM)+")");
            check(storage().insert(new ItemStack(PRISM,11),false)==11,"reserve eleven unrelated prisms");
            storage().insert(new ItemStack("Ingredient_Crystal_Cyan"),false);
            storage().insert(new ItemStack("Ingredient_Crystal_Blue"),false);
            test.when(()->vault(PRISM)>=12,80,()->{
                check(vault(PRISM)==12 && count(storage(),PRISM)==11 && count(storage(),"Ingredient_Crystal_Cyan")==0,
                    "only four new prisms go to the vault, all eleven old prisms remain in storage ("+vault(PRISM)+" in vault, "
                        +count(storage(),PRISM)+" stored, "+count(storage(),"Ingredient_Crystal_Cyan")+" cyan, "+bus().status()+")");
                schedule(()->mixed(player,done));
            });
        });
    }

    private void mixed(PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var inv=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        inv.clear();
        var bucket=new ItemStack(LiquidMeasure.WATER);
        inv.setItemStackForSlot((short)0,bucket,false);
        var drive=Device.at(world,x,y,z-6);
        drive.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        drive.changed();
        var inlet=Device.at(world,x+1,y,z-5);
        inlet.adaptiveTransfers(false);
        inlet.configure(Direction.EAST,null,0,0);
        var source=FluidLookup.find(world,x+2,y,z-5,Direction.WEST);
        var dest=FluidLookup.find(world,x+1,y,z,Direction.WEST);
        var holding=Device.at(world,x,y,z-5).fluidPort(Direction.UP);
        bus().configure(Direction.EAST,new ItemStack(COPPER),0,0);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z)));
        test.later(5,()->player.click("Storage",0,true));
        test.later(10,()->player.type("Amount","5^3"));
        test.later(15,()->player.click("Set"));
        test.later(20,()->{
            check(player.text("Value").contains("125") && player.text("Summary").contains("2 of 27")
                && bucket.equals(inv.getItemStack((short)0)),"sample the water inside a native bucket beside an item and set 125 per step");
            player.dismiss();
            check(inlet.online() && bus().online() && source.insert("Water",413,false)==413,"fill a tank beside the normal Import Bus");
            test.when(()->dest.amount()>0,45,()->{
                check(dest.amount()==125 && holding.amount()==288 && source.amount()==0,
                    "ordinary buses move liquid and obey a per-step cap ("+source.amount()+" + "+holding.amount()+" + "+dest.amount()+")");
                test.when(()->dest.amount()==413,60,()->{
                    check(dest.amount()==413 && holding.amount()==0 && source.amount()==0,
                        "normal Export Bus transfers the last partial step through a mixed filter");
                    bus().configure(Direction.DOWN,new ItemStack(IRON),0,0);
                    new LatticeMonitorTests(test,world,x,y+1,z-5).visit(player,done);
                });
            });
        });
    }

    private void schedule(Runnable done) {
        bus().eject(false);
        bus().configure(Direction.DOWN,new ItemStack(IRON),0,0);
        check(bus().addSample(new ItemStack(COPPER)),"two independent outputs");
        storage().insert(new ItemStack(IRON,24),false);
        storage().insert(new ItemStack(COPPER,16),false);
        test.when(()->vault(IRON)+vault(COPPER)>=16,55,()->{
            check(vault(IRON)==8 && vault(COPPER)==8,"round robin visits both materials");
            bus().access(1,false);
            test.when(()->vault(IRON)+vault(COPPER)>=32,55,()->{
                check(vault(IRON)==24 && vault(COPPER)==8,"first available continues the first key until empty");
                test.when(()->vault(COPPER)==16,35,()->{
                    check(vault(COPPER)==16 && count(storage(),IRON)==0 && count(storage(),COPPER)==0,
                        "an absent first material doesn't starve later filters");
                    done.run();
                });
            });
        });
    }
}
