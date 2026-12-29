package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.Direction.*;

/** One automatic stock request must charge three crystals and repair all
 * grades inside a water cell. No pattern or chest contains a spare seed. */
record LatticePrismRepairTests(SelfTest test,World world,int x,int y,int z,Runnable done) {
    private static final short ZERO=0;
    private static final ItemStack PRISM=item("Prism"),CHARGE=item("Charged_Prism"),RAW=item("Prism_Block"),
        SEED=item("Flawed_Budding_Prism");
    private static ItemStack item(String key) { return new ItemStack("Lattice_"+key); }
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice Prism repair • "+what); }
    private void put(int i,int j,int k,String kind) { test.place(x+i,y+j,z+k,"Lattice_"+kind,UP); }
    private void wall(int i,int j,int k) { test.place(x+i,y+j,z+k,"Rock_Stone",UP); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private Device node(int i) { return at(0,0,i); }
    private Device cpu() { return node(4); }
    private Device stock() { return node(1); }
    private Device chute() { return node(8); }
    private Device bath() { return node(7); }
    private boolean ready() {
        return cpu()!=null && cpu().online() && bath().online() && node(0).online()
            && chute().online() && node(9).online() && at(0,-2,9).online() && at(0,-1,7).online();
    }

    void run(boolean resume) {
        if (resume) {
            test.when(this::ready,100,()->{
                check(ready() && paid() && stocked() && idle() && dryCount()==0
                    && chest()==0 && bath().returnSlotsUsed()==0,"restored repaired seed");
                done.run();
            });
            return;
        }
        String[] line={"Pattern_Provider","Interface","Creative_Energy_Cell","Drive","Crafting_Storage_1K",
            "Pattern_Terminal","Storage_Bus","Pattern_Provider","Interface","Formation_Plane"};
        for (int k=0;k<line.length;k++) put(0,0,k,line[k]);
        put(-1,0,3,"Crafting_Storage_4K");
        put(1,0,6,"Sky_Stone_Chest");
        put(0,0,-1,"Charger");
        put(0,0,-2,"Creative_Energy_Cell");
        put(-1,0,-1,"Glass_Cable");
        put(-1,0,0,"Storage_Bus");
        put(-2,0,0,"Creative_Energy_Cell");

        put(0,1,9,"Energy_Cell");
        wall(-1,-1,9);
        wall(1,-1,9);
        wall(0,-1,8);
        wall(0,-1,10);
        put(0,-2,9,"Annihilation_Plane");
        put(0,-2,8,"Creative_Energy_Cell");
        put(0,-2,7,"Glass_Cable");
        put(0,-1,7,"Storage_Bus");
        check(Fluids.set(world,x,y-1,z+9,"Water_Source",9),"fill the catch basin");

        put(1,0,1,"Glass_Cable");
        put(2,0,1,"Creative_Energy_Cell");
        put(3,0,1,"Formation_Plane");
        for (var dir:ALL) if (dir!=NORTH) wall(3+dir.dx,dir.dy,2+dir.dz);
        test.later(10,this::wire);
    }

    private void wire() {
        node(0).configure(NORTH,null,0,0);
        at(-1,0,0).configure(EAST,CHARGE,0,0);
        node(6).configure(EAST,PRISM,0,0);
        node(6).priority(10);
        bath().configure(SOUTH,null,0,0);
        node(9).configure(DOWN,null,0,0);
        node(9).access(1,false);
        at(0,-2,9).configure(UP,null,0,0);
        at(0,-1,7).configure(UP,SEED,0,0);
        var pipe=at(-1,0,-1);
        pipe.bays().setItemStackForSlot((short)EAST.ordinal(),item("Import_Bus"),false);
        pipe.changed();
        var supply=at(1,0,1);
        supply.bays().setItemStackForSlot((short)WEST.ordinal(),item("Import_Bus"),false);
        supply.changed();
        at(3,0,1).configure(SOUTH,SEED,0,1);
        node(3).bays().setItemStackForSlot(ZERO,item("Item_Cell_1K"),false);
        node(3).changed();
        test.when(()->chute().networkEnergy().getCapacity()>3000,60,()->{
            check(chute().networkEnergy().insert(3000,false)==3000,"prime only the drop subnet");
            test.later(38,()->test.when(this::ready,70,this::order));
        });
    }

    private boolean encode(Device d,List<ItemStack> inputs,ItemStack output) {
        var writer=node(5);
        writer.bays().setItemStackForSlot(ZERO,item("Blank_Pattern"),false);
        boolean done=Crafting.encodeProcess(writer,inputs,List.of(output))
            && Containers.move(writer.result(),ZERO,d.bays(),ZERO,1)==1;
        writer.changed();
        d.changed();
        return done;
    }
    private int chest() {
        var box=BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x+1,y,z+6);
        return Containers.stacks(box.getItemContainer()).stream().mapToInt(ItemStack::getQuantity).sum();
    }
    private int dryCount() {
        return DroppedItems.within(world,new Vector3d(x,y-1,z+9),new Vector3d(x+1,y,z+10)).size();
    }
    private boolean stocked() {
        return SEED.equals(stock().stockSlot(0).extract(2,s->true,true));
    }
    private boolean idle() { return cpu().pending()==0 && at(-1,0,3).pending()==0; }

    private boolean paid() {
        return Blocks.type(world,x+3,y,z+2).getId().equals(SEED.getItemId());
    }

    private void order() {
        check(ready() && at(-1,0,3).online(),"three active process networks plus the planting and charging pipes");
        var ingredients=List.of(RAW,CHARGE.withQuantity(3));
        var port=chute().port(NORTH);
        check(port.insert(RAW,true)==1 && port.insert(CHARGE.withQuantity(3),true)==3 && dryCount()==0,
            "the two single offers fit");
        var energy=chute().networkEnergy();
        long before=energy.getAmount();
        check(port.canInsertAll(ingredients) && dryCount()==0 && energy.getAmount()==before,"joint preview spends nothing");
        energy.extract(before-1,false);
        check(port.insert(RAW,true)==1 && port.insert(CHARGE,true)==1 && port.canInsertAll(ingredients)
            && energy.getAmount()==1 && dryCount()==0,"online plane accepts both previews without billing the sender twice");
        check(port.canInsertAll(java.util.Collections.nCopies(128,RAW)) && energy.getAmount()==1,
            "all 128 available drop slots fit with no additional placement fee");
        check(!port.canInsertAll(java.util.Collections.nCopies(129,RAW)) && dryCount()==0 && energy.getAmount()==1,
            "the 129th drop is still refused before changing stock");
        energy.insert(20000,false);
        try (var denied=MachinePermissions.register(c->c.world()==world && c.x()==x && c.y()==y-1 && c.z()==z+9
                && CHARGE.isStackableWith(c.hand()) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            check(!port.canInsertAll(ingredients) && dryCount()==0,"deny only the second ingredient");
        }
        check(encode(node(0),List.of(PRISM),CHARGE) && encode(bath(),ingredients,SEED),
            "encode one charging sheet and one combined repair sheet");
        var network=stock().port(UP);
        check(network.insert(PRISM.withQuantity(6),false)==6 && network.insert(RAW.withQuantity(2),false)==2 && chest()==6,
            "two complete payments, each of three crystals in external storage and one spent block in the drive");
        var inlet=at(1,0,1).part(WEST);
        inlet.configure(WEST,SEED,0,0);
        stock().card().setItemStackForSlot(ZERO,item("Crafting_Card"),false);
        stock().changed();
        check(stock().requestStock(0,SEED,false,1),"keep one seed on hand");
        test.when(()->!idle(),3*world.getTps(),()->{
            check(!idle(),"automatic request reached CPU "+cpu().status());
            test.when(this::stocked,90*world.getTps(),this::deliver);
        });
    }

    private void deliver() {
        check(stocked() && chest()==3 && idle() && dryCount()==0 && bath().returnSlotsUsed()==0,
            "water returned the final grade. CPU "+cpu().status()+" stock "+stock().status()+" in water "+dryCount()
                +" crystals "+chest()+" planes "+node(9).status()+" / "+at(0,-2,9).status()+" provider "+bath().status());
        check(stock().status().isEmpty(),"filled slot clears previous order status "+stock().status());
        check(Fluids.isWater(Fluids.fluid(world,x,y-1,z+9)),"source retained");
        at(3,0,1).configure(SOUTH,SEED,0,0);
        test.when(this::paid,90,()->{
            check(paid() && !stocked(),"take only the first seed");
            test.when(()->stocked() && idle(),90*world.getTps(),()->{
                check(paid() && stocked() && idle() && chest()==0 && dryCount()==0,"repaired on demand");
                check(stock().status().isEmpty(),"second refill clears order status "+stock().status());
                done.run();
            });
        });
    }
}
