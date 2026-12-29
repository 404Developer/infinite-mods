package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;

/** Opposite switch polarities on a single cable and an independently powered upper subnet. */
record LatticeSwitchTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack KEY=new ItemStack("Ingredient_Bar_Copper",7);
    private void check(boolean pass,String text) { test.expect(pass,"Lattice switches • "+text); }
    private Device node(int dx,int dy) { return Device.at(world,x+dx,y+dy,z); }
    private void fit(Direction face,String part) {
        node(0,0).bays().setItemStackForSlot((short)face.ordinal(),new ItemStack("Lattice_"+part),false);
    }

    void build() {
        test.place(x,y,z,"Lattice_Smart_Cable",Direction.UP);
        test.place(x,y,z+1,"Lattice_Drive",Direction.UP);
        test.place(x,y,z+2,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x-1,y,z,"Lattice_Interface",Direction.UP);
        test.place(x+1,y,z,"Lattice_Interface",Direction.UP);
        test.place(x,y+1,z,"Lattice_Interface",Direction.UP);
        test.place(x,y-1,z-1,"Rock_Stone",Direction.UP);
        check(Blocks.place(world,x,y,z-1,"Signals_Lever",SignalPlacement.along(0,1)),"install a control for both faces");
        test.place(x+4,y,z,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x+5,y,z,"Lattice_Toggle_Bus",Direction.UP);
        test.place(x+6,y,z,"Lattice_Terminal",Direction.UP);
        test.later(8,()->{
            var drive=Device.at(world,x,y,z+1);
            drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            drive.changed();
            fit(Direction.WEST,"Inverted_Toggle_Bus");
            fit(Direction.EAST,"Toggle_Bus");
            fit(Direction.UP,"Power_Fibre");
            node(0,0).changed();
        });
    }

    private boolean isolated() {
        var upper=node(0,1);
        return upper.online() && upper.port(Direction.UP).insert(KEY,true)==0
            && ItemStack.isEmpty(upper.port(Direction.UP).extract(10,s->true,true));
    }
    private boolean visible(int dx) {
        var stack=node(dx,0).port(Direction.UP).extract(10,KEY::isStackableWith,true);
        return !ItemStack.isEmpty(stack) && stack.getQuantity()==7;
    }
    private void flip() { check(LeverInteraction.use(world,x,y,z-1),"change the common signal"); }

    void verify() {
        check(node(-1,0).online() && !node(1,0).online() && !node(6,0).online()
            && node(-1,0).port(Direction.UP).insert(KEY,false)==7,"only the inverted switch connects without a signal");
        check(isolated(),"mounted fibre powers the upper interface without granting access to the drive");
        flip();
        test.place(x+5,y,z-1,"Signals_Constant",Direction.UP);
        test.later(18,()->{
            check(node(1,0).online() && !node(-1,0).online() && node(6,0).online() && visible(1) && !visible(-1),
                "signal connects the normal fitting and block, disconnects the inverted fitting");
            check(isolated(),"changing adjacent branches still isolates data");
        });
    }

    void restart() {
        check(node(6,0).online() && visible(1) && !visible(-1) && isolated(),"both control and isolation survive restart");
        flip();
        test.later(20,()->check(visible(-1) && !visible(1) && isolated(),"the other face sees the same seven bars after switching back"));
    }
}
