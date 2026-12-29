package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.PaintLayer;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeTouchscreenTests(SelfTest test,World world,int x,int y,int z) {
    private static final String[] COLOURS={"White","Orange","Magenta","Light_Blue","Yellow","Lime","Pink",
        "Gray","Light_Gray","Cyan","Purple","Blue","Brown","Green","Red","Black"};
    private static final short SLOT=0;
    private static final ItemStack KEY=new ItemStack("Ingredient_Bar_Copper");

    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private String lid() { return Blocks.state(world,x,y,z); }
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice touchscreen • "+msg); }
    private boolean intact() {
        var cell=CellContents.read(at(0).bays().getItemStack(SLOT));
        return cell!=null && cell.count(KEY)==11 && !at(0).port(UP).canExtract();
    }

    void run(boolean resume,Runnable done) {
        if (resume) {
            test.when(()->at(0)!=null && at(0).online() && at(2)!=null && at(2).online() && lid().equals("Lit11"),160,()->{
                check(at(0)!=null && lid().equals("Lit11") && intact(),"restored colour, eleven copper and inlet-only policy");
                int a=x+1,h=y+2;
                check(paint(a,h,z,2,1,15) && Blocks.state(world,a,h,z).equals("Ink_Red_L15"),
                    "three saved marks and both hidden light sources survive a restart");
                check(mark(a,h,z,SOUTH,"Lattice_Solvent",false,true) && paint(a,h,z,2,0,15)
                    && Direction.UP.toWorld(Blocks.rotation(world,a,h,z))==WEST,
                    "cleaning after restart exposes the two luminous marks still on the other wall");
                done.run();
            });
            return;
        }
        test.place(x,y,z,"Lattice_Cell_Chest",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_Cell_Chest",UP);
        test.later(8,()->test.when(()->at(0).online() && at(2).online() && lid().equals("Lit0"),120,()->{
            var d=at(0);
            d.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_1K"),false);
            d.changed();
            check(lid().equals("Lit0") && d.port(UP).insert(KEY.withQuantity(11),false)==11 && intact(),"default powered lid and loaded cartridge "+lid());
            check(use("Lattice_Paintball_Red",false,100) && intact(),"100 E cannot recolour an installed chest");
            corner();
            int a=x+1,h=y+2;
            test.place(a,h+1,z,"Rock_Stone",UP); // shelter the saved marks from rain
            check(mark(a,h,z,EAST,"Lattice_Lumen_Paintball_Black",true,true)
                && mark(a,h,z,EAST,"Lattice_Lumen_Paintball_Cyan",true,true)
                && mark(a,h,z,SOUTH,"Lattice_Paintball_Red",true,true)
                && paint(a,h,z,2,1,15),"leave two covered luminous marks and a red mark for restart");
            cycle(0,done);
        }));
    }
    private void cycle(int index,Runnable done) {
        if (index==COLOURS.length) {
            check(use("Lattice_Paintball_Black",false),"matching colour spends no tool charge or paint");
            check(use("Lattice_Solvent",true),"solvent resets the tint");
            test.later(7,()->{
                check(lid().equals("Lit0") && intact(),"solvent returns cyan and keeps the stack");
                check(use("Lattice_Paintball_Blue",true) && use("Soil_Snow_Half",true,101)
                    && lid().equals("Lit0") && intact(),"a snow layer from cooled water cleans a blue lid for one dose");
                check(use("Rootstock_Purple_Pigment",true),"crop pigment on an active chest");
                test.later(8,()->power(done));
            });
            return;
        }
        var key="Lattice_Paintball_"+COLOURS[index];
        boolean painted=use(key,true,index==0 ? 101 : 400);
        test.later(5,()->{
            check(painted && lid().equals("Lit"+(index+1)) && intact(),key+" changes both lights for 100 E "+lid());
            cycle(index+1,done);
        });
    }
    private void power(Runnable done) {
        check(lid().equals("Lit11") && intact(),"purple visible before cutoff "+lid());
        test.place(x+1,y,z,"air",UP);
        test.when(()->!at(0).online() && Blocks.DEFAULT_STATE.equals(lid()),160,()->{
            check(Blocks.DEFAULT_STATE.equals(lid()) && intact(),"both moving lights turn off without power "+lid());
            test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
            test.when(()->at(0).online() && lid().equals("Lit11"),120,()->{
                check(lid().equals("Lit11") && intact(),"same colour and cartridge when power returns "+lid());
                done.run();
            });
        });
    }

    private boolean mark(int a,int h,int b,Direction front,String input,boolean shoot,boolean paid) {
        var loader=at(2);
        var id=shoot ? "Lattice_Matter_Cannon" : "Lattice_Colour_Applicator";
        int cost=shoot ? 1600 : 100;
        loader.bays().setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack(id),cost+1,shoot ? 200000 : 20000),false);
        loader.changed();
        if (loader.port(UP).insert(new ItemStack(input,2),false)!=2) return false;
        var slot=new SimpleItemContainer((short)1);
        var full=loader.bays().getItemStack(SLOT);
        loader.bays().clear();
        slot.setItemStackForSlot(SLOT,full,false);
        var result=DispensedItems.use(world,BlockPos.pack(a,h,b),front,slot,SLOT);
        var left=slot.getItemStack(SLOT);
        if (!paid) return result==DispensedItems.Result.BLOCKED && full.equals(left);
        return result==DispensedItems.Result.USED && ItemEnergy.get(left)==1 && CellContents.read(left).count(new ItemStack(input))==1;
    }

    private boolean paint(int a,int h,int b,int west,int north,int light) {
        var layer=PaintLayer.at(world,a,h,b);
        var lamp=Blocks.type(world,a,h,b).getLight();
        int power=lamp==null ? 0 : Math.max(lamp.red,Math.max(lamp.green,lamp.blue));
        return layer!=null && layer.count()==west+north && layer.count(WEST)==west && layer.count(NORTH)==north && power==light;
    }

    private void corner() {
        int a=x+1,h=y+2,b=z;
        String cyan="Lattice_Lumen_Paintball_Cyan", black="Lattice_Lumen_Paintball_Black";
        String clean="Lattice_Solvent", red="Lattice_Paintball_Red";
        test.place(a+1,h,b,"Rock_Stone",UP);
        test.place(a,h,b+1,"Rock_Stone",UP);
        try {
            check(mark(a,h,b,EAST,cyan,true,true) && paint(a,h,b,1,0,12),"one luminous wall mark emits twelve");
            check(mark(a,h,b,SOUTH,black,true,true) && paint(a,h,b,1,1,15),"two walls share full light even with black on top");
            check(mark(a,h,b,SOUTH,red,true,true) && paint(a,h,b,1,2,15),"ordinary paint cannot hide two luminous layers");
            try (var deny=MachinePermissions.register(c->c.world()==world && c.x()==a && c.y()==h && c.z()==b
                    && c.kind()==MachinePermissions.Kind.BREAK ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                check(mark(a+1,h,b,EAST,clean,false,false) && paint(a,h,b,1,2,15),"protected corner keeps every mark and dose");
            }
            check(mark(a+1,h,b,EAST,clean,false,true) && paint(a,h,b,0,2,12)
                && Blocks.state(world,a,h,b).startsWith("Ink_Red"),"clean the backing wall without erasing the visible face");
            check(mark(a+1,h,b,EAST,clean,false,false) && paint(a,h,b,0,2,12),"a second wipe on the clean wall spends nothing");
            check(mark(a,h,b,EAST,cyan,true,true) && paint(a,h,b,1,2,15),"another luminous layer restores full brightness");
            check(mark(a,h,b,EAST,clean,false,true) && paint(a,h,b,0,2,12)
                && Direction.UP.toWorld(Blocks.rotation(world,a,h,b))==NORTH,"wipe the visible layer and restore the other face");
            check(mark(a,h,b,SOUTH,clean,false,true) && Blocks.type(world,a,h,b)==BlockType.EMPTY,
                "one final wipe removes both marks on the same face");
            check(mark(a,h,b,SOUTH,red,true,true) && paint(a,h,b,0,1,0),"ordinary paint alone emits no light");
        } finally {
            test.place(a,h,b,"air",UP);
        }
    }

    private boolean use(String input,boolean changed) { return use(input,changed,400); }

    private boolean use(String input,boolean changed,int energy) {
        var loader=at(2);
        loader.bays().setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack("Lattice_Colour_Applicator"),energy,20000),false);
        loader.changed();
        if (loader.port(UP).insert(new ItemStack(input,2),false)!=2) return false;
        var full=loader.bays().getItemStack(SLOT);
        loader.bays().clear();
        var slot=new SimpleItemContainer((short)1);
        slot.setItemStackForSlot(SLOT,full,false);
        var before=Blocks.rotation(world,x,y,z);
        var result=DispensedItems.use(world,BlockPos.pack(x,y,z),DOWN,slot,SLOT);
        var after=slot.getItemStack(SLOT);
        if (!before.equals(Blocks.rotation(world,x,y,z))) return false;
        if (!changed) return result==DispensedItems.Result.BLOCKED && full.equals(after);
        return result==DispensedItems.Result.USED && ItemEnergy.get(after)==energy-100 && CellContents.read(after).count(new ItemStack(input))==1;
    }
}
