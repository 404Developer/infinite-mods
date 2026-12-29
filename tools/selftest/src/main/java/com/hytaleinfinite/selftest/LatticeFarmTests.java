package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.lattice.Device;
import org.joml.Vector3d;

record LatticeFarmTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold");
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final String GRASS="Plant_Grass_Lush";
    private void check(boolean ok,String s) { test.expect(ok,"Lattice pasture • "+s); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private Device plate() { return node(3).part(Direction.EAST); }
    private BlockType tuft() { return Blocks.type(world,x+4,y,z); }
    private int paid(ItemStack key) {
        var receipt=node(2).port(Direction.UP).extract(99,key::isStackableWith,true);
        return ItemStack.isEmpty(receipt) ? 0 : receipt.getQuantity();
    }

    void build() {
        String[] row={"Creative_Energy_Cell","Drive","Interface","Glass_Cable"};
        for (int i=0;i<row.length;i++) test.place(x+i,y,z,"Lattice_"+row[i],Direction.UP);
        test.place(x+4,y-1,z,"Soil_Grass",Direction.UP);
        test.place(x+4,y,z-1,FieldMachines.FERTILIZER,Direction.UP);
        test.later(10,()->{
            node(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(1).changed();
            node(3).bays().setItemStackForSlot((short)Direction.EAST.ordinal(),new ItemStack("Lattice_Annihilation_Plane"),false);
            node(3).changed();
            test.when(()->plate()!=null && plate().online(),60,()->test.later(12,this::wake));
        });
    }

    private void wake() {
        var head=FieldMachines.at(world,x+4,y,z-1);
        var grass=new ItemStack(GRASS);
        plate().bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Silicon_Press"),false);
        plate().changed();
        head.setEnergy(10000);
        check(tuft()==BlockType.EMPTY && head.inlet().insert("Water",240,false)==240,"fertilize directly in front of an idle unfiltered plane");
        test.when(()->paid(grass)==1,220,()->{
            check(tuft()==BlockType.EMPTY && head.inlet().amount()==0 && "Soil_Grass".equals(Blocks.type(world,x+4,y-1,z).getId())
                && grass.equals(node(2).port(Direction.UP).extract(1,grass::isStackableWith,false)),
                "the plane wakes for new vegetation and stores the tuft without a filter change");
            grow();
        });
    }

    private void grow() {
        var head=FieldMachines.at(world,x+4,y,z-1);
        plate().bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Silicon_Press"),false);
        plate().configure(Direction.EAST,IRON,0,0);
        head.setEnergy(10000);
        check(plate().online() && head.inlet().insert("Water",250,false)==250,"supply a real Fertilizer above grass soil");
        test.when(()->tuft()!=BlockType.EMPTY,200,()->{
            check(GRASS.equals(tuft().getId()) && head.inlet().amount()==10 && head.getAmount()==7360,
                "one 240 mB dose grows a tuft ("+tuft().getId()+", "+head.status()+")");
            test.later(12,()->{
                check(GRASS.equals(tuft().getId()),"bar filter leaves the tuft untouched");
                plate().configure(Direction.EAST,null,0,0);
                test.when(()->tuft()==BlockType.EMPTY,60,()->{
                    check(tuft()==BlockType.EMPTY && paid(new ItemStack(GRASS))==1 && "Soil_Grass".equals(Blocks.type(world,x+4,y-1,z).getId()),
                        "a mounted plane recovers the intact tuft without cutting the soil ("+tuft().getId()+", "+plate().status()+")");
                    drops();
                });
            });
        });
    }

    private void drops() {
        plate().configure(Direction.EAST,IRON,0,0);
        plate().addSample(COPPER);
        var near=DroppedItems.spawn(world,new Vector3d(x+4.06,y+.1,z+.35),new Vector3d(),IRON.withQuantity(3));
        var far=DroppedItems.spawn(world,new Vector3d(x+4.77,y+.1,z+.55),new Vector3d(),COPPER.withQuantity(4));
        var rejected=DroppedItems.spawn(world,new Vector3d(x+4.06,y+.1,z+.72),new Vector3d(),GOLD);
        test.later(23,()->{
            check(near!=null && !near.isValid() && far!=null && far.isValid() && rejected!=null && rejected.isValid()
                && paid(IRON)==3 && paid(COPPER)==0 && paid(GOLD)==0,"only accepted stacks touching the face enter gather mode");
            plate().access(1,false);
        });
        test.later(47,()->{
            check(paid(IRON)==3 && paid(COPPER)==4 && paid(GOLD)==0 && rejected!=null && rejected.isValid(),
                "drops-only reaches the rest of the square and keeps both filters");
            plate().configure(Direction.EAST,null,0,0);
        });
        test.later(65,()->check(paid(GOLD)==1,"clearing the filter releases the last item once"));
    }
}
