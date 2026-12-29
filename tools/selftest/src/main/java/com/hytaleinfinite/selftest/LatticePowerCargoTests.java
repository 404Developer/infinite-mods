package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.kinetic.workshop.ToolboxLinks;
import com.hytaleinfinite.kinetic.workshop.ToolboxPage;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.SpatialTransfer;
import org.joml.Vector3d;

/** Detached Circuitry buffers, inventories and side modes on a real save. */
record LatticePowerCargoTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final String IRON="Ingredient_Bar_Iron";
    private void check(boolean ok,String text) { test.expect(ok,"Lattice power cargo • "+text); }
    private void put(int a,int h,int b,String kind) { test.place(x+a,y+h,z+b,"Lattice_"+kind,Direction.UP); }
    private Device port() { return Device.at(world,x+1,y,z-1); }
    private boolean noDrops() {
        return DroppedItems.within(world,new Vector3d(x,y,z),new Vector3d(x+4,y+4,z+4)).isEmpty();
    }

    void run(boolean reload,Runnable done) {
        if (!reload) build();
        else machines();
        test.later(12,()->test.when(()->port()!=null && port().online(),120,()->{
            if (!test.expect(port()!=null && port().online(),"Lattice power cargo • powered port")) {
                done.run();
                return;
            }
            if (reload) {
                resume();
                test.later(15,()->{
                    swapBack();
                    done.run();
                });
            } else {
                var stage=depot();
                var pipe=stage.port(Direction.DOWN);
                check(pipe.insert(STOCK,false)==9,"lay a tagged stack on the depot");
                stage.claim(true);
                port().bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Spatial_Cell_2"),false);
                port().changed();
                var blocked=SpatialTransfer.swap(port(),null);
                check(blocked.equals("Stop machine or detach worktop") && stage==depot() && STOCK.equals(stage.held())
                    && ItemStack.isEmpty(pipe.extract(1,s->true,true)),"active stroke prevents transfer and pickup "+blocked);
                check(stage.make(2,java.util.List.of(COPPER),false),"complete the depot operation");
                test.later(12,()->{
                    capture();
                    check(stage.contents().isEmpty() && !pipe.canInsert() && !pipe.canExtract()
                        && pipe.insert(STOCK,false)==0 && ItemStack.isEmpty(pipe.extract(1,s->true,false)),
                        "retire old depot port");
                    done.run();
                });
            }
        }));
    }

    private void build() {
        for (int i=0;i<4;i++) {
            put(0,0,i,"Spatial_Pylon");
            put(3,3,i,"Spatial_Pylon");
        }
        put(0,0,-1,"Glass_Cable");
        put(1,0,-1,"Spatial_IO_Port");
        put(2,0,-1,"Creative_Energy_Cell");
        for (int j=0;j<4;j++) put(3,j,-1,"Glass_Cable");
        machines();
    }

    private static final String BOX="Kinetic_Toolbox_Cyan";
    private static final java.util.UUID LINK=java.util.UUID.fromString("b88f459c-32bd-4706-a98f-cdd7fb65dca0");
    private static final ItemStack STOCK=new ItemStack(IRON,9).withMetadata("Batch",Codec.INTEGER,271);
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper",3);
    private Depot depot() { return Depots.at(world,x+1,y+2,z+2); }
    private Toolbox box() { return Toolbox.at(world,x+2,y+2,z+2); }
    private org.bson.BsonValue label() {
        return ItemDisplayMetadata.CODEC.encode(new ItemDisplayMetadata(Message.raw("Workshop spares"),Message.raw("Nine")),
            new ExtraInfo());
    }

    private void machines() {
        test.place(x+2,y+2,z+2,BOX,Direction.UP);
        test.place(x+1,y+2,z+2,"Kinetic_Depot",Direction.UP);
        test.place(x+1,y+1,z+1,"Circuitry_High_Capacity_Battery",Direction.UP);
        test.place(x+1,y+2,z+1,"Circuitry_Battery",Direction.UP);
        test.place(x+1,y+1,z+2,"Circuitry_Cable",Direction.UP);
        test.place(x+2,y+1,z+1,"Circuitry_Pulverizer",Direction.UP);
        test.place(x+2,y+1,z+2,"Circuitry_Fuel_Generator",Direction.UP);
        check(BlockSides.setEnergy(world,x+1,y+1,z+1,Direction.SOUTH,SideMode.OFF)
            && BlockSides.setEnergy(world,x+2,y+1,z+2,Direction.WEST,SideMode.OFF),"disconnect both sides facing the cable");
    }
    private void capture() {
        var old=box();
        var shell=Toolbox.CODEC.encode(old,new ExtraInfo()).asDocument();
        shell.put("BoxId",Codec.UUID_STRING.encode(LINK,new ExtraInfo()));
        shell.put("Label",label());
        check(Toolbox.CODEC.decode(shell,new ExtraInfo()).restoreShell(world,BlockPos.pack(x+2,y+2,z+2))
            && old.insert(STOCK,false)==9 && old.insert(new ItemStack(IRON,3),false)==3
            && old.cycle()==SideMode.OFF,"named box with two different batches and blocked automation");
        var wire=EnergyLookup.find(world,x+1,y+1,z+2,Direction.UP);
        check(wire!=null && wire.insert(137,false)==137 && wire.getAmount()==137,
            "cable owns its 137 E "+(wire==null ? "no cable" : wire.getAmount()));
        var small=Batteries.at(world,x+1,y+2,z+1);
        var bank=Batteries.at(world,x+1,y+1,z+1);
        var mill=PoweredMachines.at(world,x+2,y+1,z+1);
        var source=Generators.at(world,x+2,y+1,z+2);
        bank.setEnergy(22111);
        small.setEnergy(256);
        bank.setOutputLimit(19);
        bank.socket().setItemStackForSlot(SLOT,new ItemStack("Circuitry_Phase_Crystal"),false);
        check(bank.outputLimit()==19 && small.outputLimit()==1000 && bank.contents().size()==1,"configured prior to lift");
        mill.restoreEnergy(4444);
        source.restoreEnergy(911);
        source.fuel().setItemStackForSlot(SLOT,new ItemStack("Ingredient_Charcoal",7),false);
        mill.input().setItemStackForSlot(SLOT,new ItemStack(IRON,5),false);
        mill.output().setItemStackForSlot(SLOT,new ItemStack("Ingredient_Bar_Copper",3),false);
        check(mill.getAmount()==4444 && source.getAmount()==911 && bank.getAmount()==22111 && source.contents().size()==1
            && mill.contents().size()==2,"loaded bank, generator and processor");
        port().bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Spatial_Cell_2"),false);
        port().changed();
        test.place(x+2,y+2,z+1,"Rock_Stone",Direction.UP);
        long pos=BlockPos.pack(x+2,y+2,z+2);
        check(Bonds.join(world,pos,BlockPos.offset(pos,Direction.NORTH))==1,"glue box to adjacent stone");
        var denied=SpatialTransfer.swap(port(),null);
        check(!denied.startsWith("Exchanged") && old==box() && old.contents().size()==2 && port().result().isEmpty()
            && bank.getAmount()==22111,"glue prevents capture without debit "+denied);
        check(Bonds.release(world,pos)==1,"release box");
        for (var motion:new String[]{"Open","Closing"}) {
            check(Blocks.setState(world,x+2,y+2,z+2,motion),"move lid to "+motion);
            var pending=SpatialTransfer.swap(port(),null);
            check(pending.equals("Close or detach storage in field") && old==box() && old.contents().size()==2 && port().result().isEmpty(),
                motion+" lid prevents capture "+pending);
            if (box()==null) return;
        }
        Blocks.setState(world,x+2,y+2,z+2,Blocks.DEFAULT_STATE);
        var msg=SpatialTransfer.swap(port(),null);
        check(msg.equals("Exchanged 8 blocks"),"five Circuitry devices and a Kinetic Toolbox "+msg);
        check(box()==null && old.contents().isEmpty(),"lift clears the old drawers");
        check(wire!=null && wire.getAmount()==0 && !wire.canInsert() && mill.getAmount()==0 && source.getAmount()==0 && bank.getAmount()==0 && bank.contents().isEmpty() && small.getAmount()==0 && source.contents().isEmpty()
            && mill.contents().isEmpty() && noDrops(),"stale energy, fuel and processing slots are empty");
    }

    private void resume() {
        var former=depot().port(Direction.UP);
        check(former.insert(new ItemStack(IRON,11),false)==11,"different stack on replacement depot");
        var original=box();
        check(original.insert(new ItemStack(IRON,7),false)==7,"load a different box in the same spot");
        var second=EnergyLookup.find(world,x+1,y+1,z+2,Direction.UP);
        check(second!=null && second.insert(17,false)==17 && second.getAmount()==17,"new cable holds a different 17 E");
        var spare=Batteries.at(world,x+1,y+1,z+1);
        spare.setEnergy(571);
        spare.setOutputLimit(0);
        var newFuel=Generators.at(world,x+2,y+1,z+2);
        newFuel.fuel().setItemStackForSlot(SLOT,new ItemStack("Ingredient_Charcoal",2),false);
        var other=PoweredMachines.at(world,x+2,y+1,z+1);
        other.output().setItemStackForSlot(SLOT,new ItemStack(IRON,12),false);
        var cell=port().result().getItemStack(SLOT);
        if (!test.expect(!ItemStack.isEmpty(cell) && noDrops(),"Lattice power cargo • charged machines in cell")) return;
        port().result().clear();
        check(original.insert(cell,false)==1,"put loaded cell in another box");
        port().bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Spatial_Cell_2"),false);
        port().changed();
        var denied=SpatialTransfer.swap(port(),null);
        check(denied.equals("Remove filled Spatial Cell from storage") && original==box() && port().result().isEmpty()
            && cell.equals(original.extract(1,cell::equals,false)) && original.contents().size()==1
            && spare.getAmount()==571,"refuse nested field without moving anything "+denied);
        port().bays().setItemStackForSlot(SLOT,cell,false);
        port().changed();
        var msg=SpatialTransfer.swap(port(),null);
        check(msg.equals("Exchanged 8 blocks"),"power and storage restored "+msg);
        check(!former.canInsert() && !former.canExtract() && depot()!=null && STOCK.withQuantity(7).equals(depot().held())
            && depot().contents().equals(java.util.List.of(COPPER,STOCK.withQuantity(7)))
            && COPPER.equals(depot().port(Direction.WEST).extract(3,s->true,true)),
            "depot restores tagged workpiece and finished products separately");
        check(!original.canExtract() && !original.canInsert() && original.insert(STOCK,false)==0
            && ItemStack.isEmpty(original.extract(7,s->true,false)),"retire both directions on old automation ports");
        if (!test.expect(box()!=null,"Lattice power cargo • restored toolbox")) return;
        var restored=Toolbox.CODEC.encode(box(),new ExtraInfo()).asDocument();
        check(box()!=original && BOX.equals(Blocks.type(world,x+2,y+2,z+2).getId()) && box().mode()==SideMode.OFF
            && STOCK.equals(box().first(0)) && new ItemStack(IRON,3).equals(box().first(1))
            && box().contents().size()==2 && label().equals(restored.get("Label"))
            && Codec.UUID_STRING.encode(LINK,new ExtraInfo()).equals(restored.get("BoxId")),
            "exact finish, name, link, sided access and tagged drawers");
        var wire=EnergyLookup.find(world,x+1,y+1,z+2,Direction.UP);
        check(wire!=null && wire.getAmount()==137 && BlockSides.energy(world,x+1,y+1,z+1,Direction.SOUTH)==SideMode.OFF
            && BlockSides.energy(world,x+2,y+1,z+2,Direction.WEST)==SideMode.OFF,"wire charge and both configured faces "+(wire==null?"none":wire.getAmount()));
        var small=Batteries.at(world,x+1,y+2,z+1);
        var bank=Batteries.at(world,x+1,y+1,z+1);
        var mill=PoweredMachines.at(world,x+2,y+1,z+1);
        var source=Generators.at(world,x+2,y+1,z+2);
        if (!test.expect(bank!=null && small!=null && mill!=null && source!=null,
                "Lattice power cargo • all machines are present")) return;
        check(spare.getAmount()==0 && other.contents().isEmpty() && newFuel.contents().isEmpty()
            && second!=null && second.getAmount()==0,"replaced ports no longer hold anything");
        check(bank.getAmount()==22111 && bank.outputLimit()==19 && bank.contents().size()==1,"battery settings "+bank.getAmount()+" "+bank.outputLimit()+" "+bank.contents());
        check(small.getAmount()==256 && small.outputLimit()==1000,"normal cell keeps 256 and its fixed limit");
        check(source.getAmount()==911 && new ItemStack("Ingredient_Charcoal",7).equals(source.fuel().getItemStack(SLOT)),"generator fuel");
        check(mill.getAmount()==4444 && new ItemStack(IRON,5).equals(mill.input().getItemStack(SLOT))
            && new ItemStack("Ingredient_Bar_Copper",3).equals(mill.output().getItemStack(SLOT)) && noDrops(),"processor inventory");
    }

    private void swapBack() {
        var wire=EnergyLookup.find(world,x+1,y+1,z+2,Direction.UP);
        check(wire!=null && wire.getAmount()==137,"cable holds charge past network rebuild "+(wire==null?0:wire.getAmount()));
        var cell=port().result().getItemStack(SLOT);
        port().result().clear();
        port().bays().setItemStackForSlot(SLOT,cell,false);
        port().changed();
        var msg=SpatialTransfer.swap(port(),null);
        check(msg.equals("Exchanged 8 blocks"),"swap back "+msg);
        var line=EnergyLookup.find(world,x+1,y+1,z+2,Direction.UP);
        var bank=Batteries.at(world,x+1,y+1,z+1);
        var mill=PoweredMachines.at(world,x+2,y+1,z+1);
        var source=Generators.at(world,x+2,y+1,z+2);
        check(depot()!=null && depot().contents().equals(java.util.List.of(new ItemStack(IRON,11))),
            "only the second depot stack returns");
        check(box()!=null && box().mode()==SideMode.BOTH && box().contents().size()==1
            && new ItemStack(IRON,7).equals(box().first(0))
            && !Toolbox.CODEC.encode(box(),new ExtraInfo()).asDocument().containsKey("BoxId"),
            "the replacement box returns with just its own seven bars and no borrowed link");
        check(bank!=null && bank.getAmount()==571 && bank.outputLimit()==0 && bank.contents().isEmpty(),"return second bank");
        check(line!=null && line.getAmount()==17 && new ItemStack(IRON,12).equals(mill.output().getItemStack(SLOT))
            && new ItemStack("Ingredient_Charcoal",2).equals(source.fuel().getItemStack(SLOT)) && noDrops(),
            "return exact second charges and slots "+(line==null?0:line.getAmount()));
    }

    void visit(PretendPlayer visitor,Runnable done) {
        var ref=visitor.ref().getReference();
        var bar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
        var original=bar.getItemStack(SLOT);
        int target=Math.ceilDiv(new ItemStack(IRON).getItem().getMaxStack(),2);
        bar.setItemStackForSlot(SLOT,new ItemStack(IRON,target),false);
        visitor.stand(x+2.5,y+2,z+4.5);
        var spot=new org.joml.Vector3i(x+2,y+2,z+2);
        var page=ToolboxPage.open(visitor.ref(),world,spot);
        if (!test.expect(page!=null,"Lattice power cargo • open second box")) {
            bar.setItemStackForSlot(SLOT,original,false);
            done.run();
            return;
        }
        visitor.open(page);
        test.later(6,()->visitor.click("Belt",0,false));
        test.later(13,()->visitor.click("Drawer0",0,true));
        test.later(4*world.getTps(),()->{
            var links=ref.getStore().getComponent(ref,ToolboxLinks.type());
            check(links!=null && links.size()==1 && visitor.hasPage(),"keep one drawer linked while open "+visitor.text("Notice"));
            var cell=port().result().getItemStack(SLOT);
            port().result().clear();
            port().bays().setItemStackForSlot(SLOT,cell,false);
            port().changed();
            String state=Blocks.state(world,spot.x,spot.y,spot.z);
            var open=SpatialTransfer.swap(port(),null);
            check("Open".equals(state) && open.equals("Close or detach storage in field"),
                "watching the drawers holds the lid and prevents swapping "+state+" / "+open);
            visitor.dismiss();
            test.later(3*world.getTps(),()->{
                String closed=SpatialTransfer.swap(port(),null);
                check(closed.equals("Exchanged 8 blocks"),"swap after closing the page "+closed);
                bar.setItemStackForSlot(SLOT,new ItemStack(IRON,target-1),false);
                test.later(2*world.getTps(),()->{
                    var live=ref.getStore().getComponent(ref,ToolboxLinks.type());
                    check((live==null || live.size()==0) && bar.getItemStack(SLOT).getQuantity()==target-1 && box()!=null
                        && new ItemStack(IRON,3).equals(box().first(1)) && STOCK.equals(box().first(0)),
                        "replacement cannot supply the old link");
                    bar.setItemStackForSlot(SLOT,original,false);
                    done.run();
                });
            });
        });
    }
}
