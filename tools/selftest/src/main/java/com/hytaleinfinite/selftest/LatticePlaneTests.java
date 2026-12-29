package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.Device;

record LatticePlaneTests(SelfTest test,World world,int x,int y,int z,int active,int blocked,boolean allowDrops) {
    LatticePlaneTests(SelfTest test,World world,int x,int y,int z) { this(test,world,x,y,z,2,120,true); }
    private static final String STONE="Rock_Stone";
    private void check(boolean ok,String label) { test.expect(ok,"Lattice planes • "+label); }
    private void put(int i,int j,int k,String id) { test.place(x+i,y+j,z+k,id,Direction.UP); }
    private Device at(int i,int j) { return Device.at(world,x+i,y+j,z); }
    private BlockType target() { return Blocks.type(world,x+2,y-1,z); }
    private boolean wet() { return Fluids.isSource(Fluids.fluid(world,x+2,y-1,z)); }

    void build() {
        put(0,0,0,"Lattice_Creative_Energy_Cell");
        put(1,0,0,"Lattice_Interface");
        put(2,0,0,"Lattice_Formation_Plane");
        put(3,0,0,"Lattice_Drive");
        put(3,-1,0,"Lattice_Annihilation_Plane");
        put(2,-2,0,STONE);
        put(2,-1,1,STONE);
        put(2,-1,-1,STONE);
        put(1,-1,0,STONE);
        at(3,-1).configure(Direction.WEST,null,0,1);
        test.later(45,this::insert);
    }

    private void insert() {
        var plate=at(2,0);
        var inlet=at(1,0).port(Direction.UP);
        var stone=new ItemStack(STONE,5);
        check(plate.online() && inlet.insert(stone,true)==1 && target()==BlockType.EMPTY,
            "preview one placement on a network without any mounted cells");
        try (var denied=MachinePermissions.register(c->c.world()==world && c.x()==x+2 && c.y()==y-1 && c.z()==z
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            check(inlet.insert(stone,true)==0 && inlet.insert(stone,false)==0 && target()==BlockType.EMPTY,
                "preview and commit both honor placement denial");
        }
        plate.configure(Direction.DOWN,stone,0,0);
        plate.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Inverter_Card"),false);
        check(inlet.insert(stone,false)==0 && target()==BlockType.EMPTY,"inverted filter refuses a matching block");
        plate.card().clear();
        check(inlet.insert(stone,false)==1 && target().getId().equals(STONE) && inlet.insert(stone,false)==0,
            "accept one block, then stop against the occupied face");
        plate.configure(Direction.DOWN,null,0,1);
        at(3,-1).configure(Direction.WEST,null,0,0);
        test.later(12,()->{
            check(target().getId().equals(STONE),"leave the source block in place when there is no room for its drops");
            check(at(3,-1).transferPeriod()==blocked,"blocked solid waits "+blocked+" ticks");
            at(3,0).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(3,0).changed();
            test.when(()->target()==BlockType.EMPTY,60,()->{
                check(target()==BlockType.EMPTY && !ItemStack.isEmpty(inlet.extract(10,s->true,false)),
                    "gather the ordinary block drop once a cartridge is mounted");
                check(at(3,-1).transferPeriod()==active,"new storage wakes a blocked plane at "+active+" ticks");
                var coral=new ItemStack("Plant_Coral_Block_Dead2");
                put(2,-1,0,coral.getItemId());
                test.when(()->target()==BlockType.EMPTY,60,()->{
                    check(target()==BlockType.EMPTY && coral.equals(inlet.extract(2,coral::isStackableWith,false)),
                        "solid block with only a soft gathering rule returns one dead coral");
                    water();
                });
            });
        });
    }

    private void water() {
        var plate=at(2,0);
        var intake=at(3,-1);
        var tank=at(1,0).fluidPort(Direction.UP);
        intake.access(2,false);
        plate.configure(Direction.DOWN,null,0,0);
        check(tank.insert("Water",999,false)==0 && tank.insert("Water",2000,true)==1000 && !wet(),
            "preview a whole source only");
        check(tank.insert("Water",2000,false)==1000 && wet(),"a bucket's worth places exactly one source");
        plate.configure(Direction.DOWN,null,0,1);
        test.later(12,()->{
            check(wet(),"keep the liquid source until all 1000 mB fit");
            check(intake.transferPeriod()==blocked,"blocked liquid waits "+blocked+" ticks");
            at(3,0).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            at(3,0).changed();
            test.when(()->!wet(),60,()->{
                check(!wet() && tank.extract("Water",2000,false)==1000,"liquid-only mode recovers the complete source");
                check(intake.transferPeriod()==active,"source pickup resumes at "+active+" ticks");
                drops();
            });
        });
    }

    private void drops() {
        var plate=at(2,0);
        var inlet=at(1,0).port(Direction.UP);
        var stack=new ItemStack("Ingredient_Bar_Iron",7).withMetadata(ItemEnergy.KEY,32L);
        plate.configure(Direction.DOWN,stack,0,0);
        plate.priority(8);
        plate.access(1,false);
        if (!allowDrops) {
            check(inlet.insert(stack,false)==7 && stack.equals(inlet.extract(8,s->true,false)),
                "zero entity limit routes all seven tagged items into the drive");
            at(3,-1).access(1,false);
            test.later(world.getTps(),()->check(ItemStack.isEmpty(inlet.extract(1,s->true,true)),
                "a disabled drop did not also spawn a world stack"));
            return;
        }
        check(inlet.insert(stack,false)==7 && ItemStack.isEmpty(inlet.extract(7,s->true,true)),
            "a higher priority plane drops a tagged stack ahead of the drive");
        plate.configure(Direction.DOWN,null,0,1);
        at(3,-1).access(1,false);
        test.when(()->!ItemStack.isEmpty(inlet.extract(7,s->true,true)),100,()->{
            var result=inlet.extract(8,s->true,false);
            check(stack.equals(result) && ItemStack.isEmpty(inlet.extract(1,s->true,true)),
                "drops-only mode gathers seven tagged items exactly once");
        });
    }
}
