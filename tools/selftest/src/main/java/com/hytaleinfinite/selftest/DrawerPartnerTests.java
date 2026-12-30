package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;

/** Six independently rotated Trial devices. Fill the last gaps by hand, then leave timers on for a restart. */
final class DrawerPartnerTests {
    private static final int Y = 217, Z = 2061;
    private static final String BRINE = "Trial:Brine";
    private static final String[] UTILITY = {"Pusher","Puller","Pusher","Puller","Drip","Spring"};
    private static final int[] PERIODS = {10,30,100,10,30,100};
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private final ItemStack pearl = new ItemStack("Trial_Pearl").withMetadata("Workshop",Codec.STRING,"Quay");
    private final ItemStack stopper = new ItemStack("Trial_Stopper");

    DrawerPartnerTests(World world,PretendPlayer user,BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private void test(boolean ok,String text) { check.accept(ok,"F08 / " + text); }
    private int x(int i) { return 2050+4*i; }
    private ItemPort other(int i) { return ItemLookup.find(world,x(i),Y,Z-1,SOUTH); }
    private ItemPort control(int i) { return ItemLookup.find(world,x(i),Y,Z-1,NORTH); }
    private ItemPort shelf(int i) { return ItemLookup.find(world,x(i),Y,Z,SOUTH); }
    private int count(int i) { return Cabinet.at(world,pack(x(i),Y,Z)).count(0); }
    private FluidPort tank(int i) { return FluidLookup.find(world,x(i),Y,Z,SOUTH); }
    private FluidPort partner(int i) { return FluidLookup.find(world,x(i),Y,Z-1,SOUTH); }
    private int contents(int i) {
        var sample = other(i).extract(17,pearl::isStackableWith,true);
        return ItemStack.isEmpty(sample) ? 0 : sample.getQuantity();
    }

    private void build() {
        for (int i=0; i<UTILITY.length; i++) {
            for (int z : new int[]{Z-1,Z}) test(Blocks.place(world,x(i),Y-1,z,"Rock_Stone",UP),"Platform");
            test(Blocks.place(world,x(i),Y,Z-1,"Trial_Bench",UP)
                && Blocks.reorient(world,x(i),Y,Z-1,RotationTuple.VALUES[Blocks.rotationFacing(SOUTH)]),
                "Point supplier south " + i);
            test(Blocks.place(world,x(i),Y,Z,i<2 ? Cabinet.DRAWER : "Stowage_Fluid_Drawer",UP),"Drawer " + i);
        }
    }

    private void seed() {
        for (int n : new int[]{17,17,17,9}) test(other(0).insert(pearl.withQuantity(n),false)==n,"Fill receiving bench");
        test(shelf(0).insert(pearl.withQuantity(17),false)==17 && other(0).insert(pearl.withQuantity(17),true)==8,
            "Eight free spaces in a four-slot bench");
        test(other(1).insert(pearl.withQuantity(17),false)==17
            && shelf(1).stockInputs(pearl).getFirst().insertStock(pearl,539,false)==539,"Five free spaces in a drawer");
        test(tank(2).insert(BRINE,400,false)==400 && partner(2).insert(BRINE,1190,false)==1190,"60 mB free at bench");
        test(tank(3).insert(BRINE,31910,false)==31910 && partner(3).insert(BRINE,340,false)==340,"90 mB free at drawer");
        test(tank(4).insert("Lava",31991,false)==31991 && partner(4).insert("Lava",1000,false)==1000,"Lava catalyst");
        test(tank(5).insert("Water",31910,false)==31910 && partner(5).insert("Water",1000,false)==1000,"Water catalyst");
    }

    private void open(int i, ItemContainer belt) {
        user.stand(x(i)+.5,Y,Z+2.5);
        belt.setItemStackForSlot((short)0,new ItemStack("Stowage_Drawer_"+UTILITY[i]),false);
        var block = BlockModule.getBlockEntity(world,x(i),Y,Z);
        var page = i<2 ? StorePage.open(user.ref(),block) : CisternPage.open(user.ref(),block);
        test(page!=null,"Open rack " + i);
        user.open(page);
    }

    void play(int step, ItemContainer belt) {
        if (step==0) build();
        if (step==4) seed();
        if (step>=8 && step<8+UTILITY.length*42) {
            int i = (step-8)/42;
            switch ((step-8)%42) {
                case 0 -> open(i,belt);
                case 4 -> { if (i<2) user.click("Controls"); }
                case 8 -> { if (i<2) user.click("Arrange"); }
                case 12 -> user.click("UtilityFit");
                case 16 -> user.click("UtilityFace");
                case 20 -> user.click("UtilityRate");
                case 23 -> { if (PERIODS[i]>=30) user.click("UtilityRate"); }
                case 26 -> { if (PERIODS[i]==100) user.click("UtilityRate"); }
                case 28 -> {
                    test(user.text("UtilityRateText").equals("Every " + PERIODS[i] + " ticks")
                        && user.text("UtilityFaceText").endsWith("NORTH") && ItemStack.isEmpty(belt.getItemStack((short)0)),
                        "Paid socket, rate and side " + i + " / " + user.text("Notice"));
                    user.click("UtilityPulse");
                }
                case 32 -> user.click("UtilityRun");
                case 36 -> {
                    test(user.text("UtilityRunText").startsWith("Running"),"Start automatic utility " + i);
                    user.dismiss();
                }
            }
        }
        if (step==264) {
            full(9);
            test(pearl.withQuantity(4).equals(other(0).extract(4,pearl::isStackableWith,false))
                && control(0).insert(stopper,false)==1,"Open four spaces then seal the bench");
        }
        if (step==298) {
            test(count(0)==9 && other(0)==null && stopper.equals(control(0).extract(1,s -> true,false))
                && other(0).insert(pearl.withQuantity(17),true)==4,"Foreign claim held for at least three pulses");
        }
        if (step==335) full(5);
    }

    private void full(int left) {
        test(count(0)==left && other(0).insert(pearl,true)==0,"Pusher stops when full / " + count(0));
        test(count(1)==544 && contents(1)==12,"Only five transferred into 539 of 544");
        test(tank(2).amount()==340 && partner(2).amount()==1250,"Partial liquid push");
        test(tank(3).amount()==32000 && partner(3).amount()==250,"Partial liquid pull");
        test(tank(4).amount()==32000 && partner(4).amount()==1000 && tank(4).fluid().equals("Lava")
            && tank(5).amount()==32000 && partner(5).amount()==1000 && tank(5).fluid().equals("Water"),
            "Drip and spring stop at capacity and retain the catalysts");
    }

    void verify() {
        full(5);
        test(pearl.withQuantity(5).equals(other(0).extract(5,pearl::isStackableWith,false))
            && pearl.withQuantity(4).equals(shelf(1).extract(4,pearl::isStackableWith,false)),"Reopen item space");
        test(partner(2).extract(BRINE,203,false)==203 && tank(3).extract(BRINE,220,false)==220
            && tank(4).extract("Lava",46,false)==46 && tank(5).extract("Water",210,false)==210,"Reopen fluid space");
    }

    void resumed() {
        test(count(0)==0 && other(0).insert(pearl,true)==0 && count(1)==544 && contents(1)==8,
            "Restarted drawer timers deliver exactly five and four");
        test(tank(2).amount()==137 && partner(2).amount()==1250 && tank(3).amount()==32000
            && partner(3).amount()==30,"Restarted liquid timers deliver exactly 203 and 220 mB");
        test(tank(4).amount()==32000 && tank(5).amount()==32000 && partner(4).amount()==1000
            && partner(5).amount()==1000,"Restored catalysts and running generators");
    }
}
