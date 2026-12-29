package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Enchantments;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

record LatticeRuneTests(SelfTest test,World world,int x,int y,int z) {
    private static final String CLUSTER="Lattice_Prism_Cluster",PRISM="Lattice_Prism",STONE="Rock_Stone";
    private static final short ZERO=0;
    private Device at(int i,int row) { return Device.at(world,x+i,y,z+row); }
    private Device plane(int row) { return at(3,row); }
    private void check(boolean ok,String what) { test.expect(ok,"Lattice runes • "+what); }
    private boolean clear(int row) { return Blocks.type(world,x+4,y,z+row)==BlockType.EMPTY; }
    private void set(int row,String id) { test.place(x+4,y,z+row,id,Direction.UP); }
    private long energy(int row) { return EnergyLookup.find(world,x,y,z+row,Direction.UP).getAmount(); }
    private int collect(int row,String id) {
        var stacks=at(2,row).port(Direction.UP).extract(100,s->s.getItemId().equals(id),false);
        return ItemStack.isEmpty(stacks) ? 0 : stacks.getQuantity();
    }
    private void insert(int row,int index,ItemStack gear) {
        plane(row).bays().setItemStackForSlot((short)index,gear,false);
        plane(row).changed();
    }

    void build() {
        String[] rig={"Energy_Cell","Drive","Interface","Annihilation_Plane"};
        for (int row:new int[]{0,3}) for (int i=0;i<rig.length;i++) test.place(x+i,y,z+row,"Lattice_"+rig[i],Direction.UP);
        test.later(12,()->{
            for (int row:new int[]{0,3}) {
                EnergyLookup.find(world,x,y,z+row,Direction.UP).insert(1000,false);
                at(1,row).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
                at(1,row).changed();
                plane(row).configure(Direction.EAST,null,0,0);
            }
            test.when(()->plane(0).online() && plane(3).online(),90,this::ordinary);
        });
    }

    private void ordinary() {
        long baseline=energy(0)-energy(3);
        set(3,STONE);
        test.when(()->clear(3),60,()->{
            check(energy(0)-energy(3)-baseline==5 && collect(3,"Rock_Stone_Cobble")==1,
                "stone uses three and a half E plus one for cobble, prepaid to five");
            set(3,STONE);
            test.when(()->clear(3),60,()->{
                check(energy(0)-energy(3)-baseline==9 && collect(3,"Rock_Stone_Cobble")==1,
                    "two cuts pay exactly nine E");
                efficient();
            });
        });
    }

    private void efficient() {
        var page=new ItemStack(Enchantments.BOOK).withMetadata("CircuitryBookDesign",Codec.STRING,"circuitry:harvest")
            .withMetadata("CircuitryBookRank",Codec.INTEGER,95);
        insert(0,0,page);
        test.later(12,()->{
            check(energy(0)>0 && energy(0)<=1000 && clear(0),"idle plane has an ordinary 1000 E supply");
            long delta=energy(0)-energy(3);
            set(0,"Soil_Dirt");
            test.when(()->clear(0),60,()->{
                var supply=plane(0).networkEnergy();
                check(energy(0)>0 && supply.getAmount()>=energy(0) && supply.extract(1,true)==1
                    && energy(0)-energy(3)==delta-2 && plane(0).online(),
                    "rank 95 prepays the fractional cut and one stored block ("+(delta-energy(0)+energy(3))+" E)");
                // Both grids pay for their plane and interface while the full suite runs across two boots.
                for (int row:new int[]{0,3}) EnergyLookup.find(world,x,y,z+row,Direction.UP).insert(90_000,false);
                compare();
            });
        });
    }

    private void compare() {
        var gear=new ItemStack(Equipment.RAILGUN.id());
        for (int n=0;n<10;n++) gear=Glyph.HARVEST.raise(gear,true);
        check(Glyph.HARVEST.level(gear)==10 && plane(0).online() && plane(3).online(),"two identical battery grids and a rank ten Circuitry tool");
        insert(0,0,gear);
        long before=energy(0)-energy(3);
        set(0,STONE);
        set(3,STONE);
        test.when(()->clear(0) && clear(3),60,()->{
            long saved=energy(0)-energy(3)-before;
            check(clear(0) && clear(3) && saved==4 && energy(0)>0 && plane(0).online(),
                "high efficiency uses the prepaid fraction and keeps its source ("+saved+" E saved)");
            collect(3,STONE);
            insert(3,0,new ItemStack("Lattice_Silicon_Press"));
            insert(0,1,new ItemStack("Lattice_Engineering_Press"));
            set(3,STONE);
            set(0,CLUSTER);
            test.when(()->clear(0) && clear(3),60,()->{
                check(collect(3,STONE)==1 && collect(0,PRISM)==5,
                    "standalone dies recover a whole block or add a mineral");
                set(0,"Ore_Copper_Stone");
                test.when(()->clear(0),60,()->{
                    int ore=collect(0,"Ore_Copper");
                    check(clear(0) && ore>=2,"actual ore vein benefits from yield ("+ore+")");
                });
            });
        });
    }

    void visit(PretendPlayer p,Runnable done) {
        var machine=plane(0);
        var tool=machine.bays().getItemStack(ZERO);
        check(Glyph.HARVEST.level(tool)==10 && machine.online() && energy(0)>0,"the exact cutting tool and its charge survive restart ("+energy(0)+" E)");
        var actor=p.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var saved=new ItemStack[bag.getCapacity()];
        for (short i=0;i<saved.length;i++) saved[i]=bag.getItemStack(i);
        bag.clear();
        var page=new ItemStack(Enchantments.BOOK).withMetadata("CircuitryBookDesign",Codec.STRING,"circuitry:yield")
            .withMetadata("CircuitryBookRank",Codec.INTEGER,3);
        bag.setItemStackForSlot(ZERO,page,false);
        bag.setItemStackForSlot((short)1,new ItemStack("Lattice_Logic_Press"),false);
        p.stand(x+3.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(6,()->{
            check(p.text("Cost").contains("5.51 E") && p.text("Detail").contains("+1"),"live cost and yield ("+p.text("Cost")+" "+p.text("Detail")+")");
            p.click("Storage",0,false);
        });
        test.later(12,()->p.click("Storage",1,false));
        test.later(18,()->{
            check(page.equals(machine.bays().getItemStack((short)2)) && p.text("Detail").contains("+4") && p.text("Detail").contains("50% free"),
                "rune book and economy die fit through the console ("+p.text("Detail")+")");
            set(0,CLUSTER);
        });
        test.later(34,()->{
            check(clear(0) && collect(0,PRISM)==8,"four base prism, three book bonus, one die bonus");
            p.click("Bay0",0,false);
        });
        test.later(40,()->{
            check(Containers.stacks(bag).contains(tool) && p.text("Cost").contains("112.00 E"),
                "extract the unchanged tool once and restore the four-level stone price "+p.text("Cost"));
            p.dismiss();
            for (short i=0;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,saved[i],false);
            test.later(4,done);
        });
    }
}
