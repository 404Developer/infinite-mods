package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.SpatialTransfer;
import org.joml.Vector3d;

record LatticeCargoTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final String IRON="Ingredient_Bar_Iron";
    private void check(boolean ok,String text) { test.expect(ok,"Lattice cargo • "+text); }
    private void put(int a,int h,int b,String kind) { test.place(x+a,y+h,z+b,"Lattice_"+kind,Direction.UP); }
    private Device port() { return Device.at(world,x+1,y,z-1); }
    private Device drive() { return Device.at(world,x+1,y+2,z+2); }
    private boolean noDrops() {
        return DroppedItems.within(world,new Vector3d(x,y,z),new Vector3d(x+4,y+4,z+4)).isEmpty();
    }

    void build() {
        for (int i=0;i<4;i++) {
            put(0,0,i,"Spatial_Pylon");
            put(3,3,i,"Spatial_Pylon");
        }
        put(0,0,-1,"Glass_Cable");
        put(1,0,-1,"Spatial_IO_Port");
        put(2,0,-1,"Creative_Energy_Cell");
        for (int j=0;j<4;j++) put(3,j,-1,"Glass_Cable");
        put(1,1,1,"Sky_Stone_Chest");
        put(2,1,1,"Sky_Stone_Tank");
        put(1,2,2,"Drive");
        put(2,1,2,"Energy_Cell");
        test.place(x+1,y+2,z+1,"Circuitry_Fluid_Tank",Direction.UP);
        test.place(x+2,y+2,z+2,"Kinetic_Burner",Direction.UP);
        test.place(x+1,y+1,z+2,"Signals_Dropper",Direction.UP);
        test.place(x+2,y+2,z+1,"Signals_Utility_Dispenser",Direction.UP);
    }

    private long dropper() { return BlockPos.pack(x+1,y+1,z+2); }
    private long dispenser() { return BlockPos.pack(x+2,y+2,z+1); }
    private boolean loaded() {
        var first=StorageTransfer.watch(world,dropper());
        var second=StorageTransfer.watch(world,dispenser());
        return first!=null && second!=null && first.live()!=null && second.live()!=null
            && new ItemStack(IRON,3).equals(first.live().getItemStack((short)8))
            && new ItemStack(IRON,5).equals(second.live().getItemStack((short)4))
            && new ItemStack("Ingredient_Bar_Copper",2).equals(second.live().getItemStack((short)7))
            && BlockMotion.storageSetting(world,dispenser())==3;
    }
    void capture() {
        var first=StorageTransfer.watch(world,dropper());
        var second=StorageTransfer.watch(world,dispenser());
        if (!test.expect(first!=null && second!=null,"Lattice cargo • accessible dropper and dispenser")) return;
        var drop=first.live();
        var feed=second.live();
        drop.setItemStackForSlot((short)8,new ItemStack(IRON,3),false);
        feed.setItemStackForSlot((short)4,new ItemStack(IRON,5),false);
        feed.setItemStackForSlot((short)7,new ItemStack("Ingredient_Bar_Copper",2),false);
        check(BlockMotion.restoreStorageSetting(world,dispenser(),3) && loaded(),"fill feed, returns and dropper");
        var industry=FluidLookup.find(world,x+1,y+2,z+1,null);
        var burner=Burners.at(world,x+2,y+2,z+2);
        var chest=ItemLookup.find(world,x+1,y+1,z+1,null);
        var tank=FluidLookup.find(world,x+2,y+1,z+1,null);
        var battery=EnergyLookup.find(world,x+2,y+1,z+2,null);
        check(chest.insert(new ItemStack(IRON,11),false)==11 && tank.insert("Water",7451,false)==7451
            && battery.insert(3500,false)==3500,"fill a chest, a tank and an isolated battery");
        check(industry!=null && industry.insert("Water",43127,false)==43127 && burner!=null
            && burner.feed(new ItemStack("Kinetic_Ember_Cake"),false) && burner.left()==160,
            "charge a Circuitry tank and Kinetic burner");
        var borrowed=FluidTank.at(world,x+1,y+2,z+1).port(null);
        check(borrowed.insert(new ItemStack("Infinite_Canister_Water"),false)==1,"queue one water canister");
        drive().bays().setItemStackForSlot((short)6,new ItemStack("Lattice_Item_Cell_4K"),false);
        drive().priority(75);
        port().bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Spatial_Cell_2"),false);
        port().changed();
        try (var denied=MachinePermissions.register(contact->contact.world()==world && contact.x()==x+1
                && contact.y()==y+2 && contact.z()==z+2 && contact.kind()==MachinePermissions.Kind.USE
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            String result=SpatialTransfer.swap(port(),null);
            var preview=chest.extract(99,s->true,true);
            check(result.equals("Access denied") && !ItemStack.isEmpty(preview) && preview.getQuantity()==11
                && drive().priority()==75 && battery.getAmount()==3500 && tank.amount()==7451 && loaded() && industry.amount()==43127 && burner.left()==160 && noDrops(),
                "denying access to one machine prevents the entire lift ("+result+")");
        }
        var oldDrive=drive();
        var message=SpatialTransfer.swap(port(),null);
        check(message.equals("Exchanged 8 blocks") && drive()==null && Blocks.isClear(Blocks.type(world,x+1,y+1,z+1)),
            "lift the drive and chest shells ("+message+")");
        check(ItemStack.isEmpty(chest.extract(1,s->true,true)),"a previously obtained chest handle cannot withdraw anything");
        check(industry.amount()==0 && !borrowed.canExtract() && !borrowed.canInsert() && Burners.at(world,x+2,y+2,z+2)==null,
            "old Circuitry tank is empty and Kinetic burner detached");
        check(first.live()==null && second.live()==null && drop.isEmpty() && feed.isEmpty(),
            "removed Signals machines release every old slot");
        check(tank.amount()==0 && battery.getAmount()==0 && ItemStack.isEmpty(oldDrive.bays().getItemStack((short)6)),
            "no stale fluid, power or drive handle retains transferable cargo");
        var loose=DroppedItems.within(world,new Vector3d(x,y,z),new Vector3d(x+4,y+4,z+4));
        check(loose.isEmpty(),"no loose drops ("+loose.stream().map(ref->ref.getStore().getComponent(ref,
            com.hypixel.hytale.server.core.modules.entity.item.ItemComponent.getComponentType()).getItemStack().getItemId()).toList()+")");
    }

    void resume() {
        var from=port().result().getItemStack(SLOT);
        if (!test.expect(!ItemStack.isEmpty(from) && noDrops(),"Lattice cargo • cell still owns the load after restart")) return;
        port().result().clear();
        port().bays().setItemStackForSlot(SLOT,from,false);
        port().changed();
        String message=SpatialTransfer.swap(port(),null);
        if (!test.expect(message.equals("Exchanged 8 blocks"),"Lattice cargo • restore shells and components ("+message+")")) return;
        var industry=FluidLookup.find(world,x+1,y+2,z+1,null);
        var burner=Burners.at(world,x+2,y+2,z+2);
        var chest=ItemLookup.find(world,x+1,y+1,z+1,null);
        var tank=FluidLookup.find(world,x+2,y+1,z+1,null);
        var battery=EnergyLookup.find(world,x+2,y+1,z+2,null);
        var iron=chest==null ? null : chest.extract(12,s->s.getItemId().equals(IRON),false);
        check(!ItemStack.isEmpty(iron) && iron.getQuantity()==11 && ItemStack.isEmpty(chest.extract(1,s->true,true))
            && tank!=null && tank.amount()==7451 && tank.fluid().equals("Water"),"recover exactly the stored items and mB");
        check(industry!=null && industry.amount()==43127 && industry.fluid().equals("Water")
            && burner!=null && burner.left()==160,"43,127 mB and 160 s of fuel returned exactly");
        var exchange=FluidTank.at(world,x+1,y+2,z+1).exchange();
        check(exchange.contents().equals(java.util.List.of(new ItemStack("Infinite_Canister_Water")))
            && exchange.step(industry) && industry.amount()==44127 && !exchange.step(industry),
            "only the returned tank processes the queued canister, once");
        check(loaded() && noDrops(),"dropper, dispensing mode and returns survive without a movement pulse");
        var stack=drive()==null ? null : drive().bays().getItemStack((short)6);
        check(!ItemStack.isEmpty(stack) && stack.getItemId().equals("Lattice_Item_Cell_4K")
            && drive().priority()==75 && battery!=null && battery.getAmount()==3500 && noDrops(),
            "drive settings, slot index and battery power survive the move");
    }
}
