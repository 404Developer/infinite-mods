package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import static com.hytaleinfinite.selftest.TrailTests.*;

/** Five simultaneous fitting rules on the player page. Supply, store, then refill the belt. */
final class TrailTrip {
    private static final String ROCK="Rock_Stone", FIBRE="Ingredient_Fibre";
    private static final int DX=12, DZ=16;
    private final TrailTests t;
    private final PretendPlayer a;

    TrailTrip(TrailTests trail) { t=trail; a=t.player; }
    private void test(boolean ok,String name) { t.test(ok,"Return / "+name+" / "+a.text("Notice")); }
    private void setup() {
        t.clear();
        t.base(DX,DZ,1,4);
        t.stand(DX,DZ+3);
        test(Blocks.place(t.world,X+DX,Y,Z+DZ,"Stowage_Iron_Chest",Direction.UP),"Stock chest");
        var shell=new ItemStack("Stowage_Adamantite_Pack");
        var pack=Pack.read(shell);
        for (String name:new String[]{"Advanced_Deposit","Advanced_Restock","Refill","Input_Filter","Advanced_Output_Filter"})
            test(pack.fit(new ItemStack("Stowage_"+name)),"Install "+name);
        pack.items().setItemStackForSlot((short)0,new ItemStack(IRON,9),false);
        pack.items().setItemStackForSlot((short)1,new ItemStack(ROCK,5),false);
        test(pack.target(new ItemStack(IRON),2) && pack.target(new ItemStack(COPPER),7)
            && pack.target(new ItemStack(FIBRE),4),"Set three targets");
        t.put(0,pack.write(shell));
        t.put(1,new ItemStack(IRON,1));
        t.put(2,new ItemStack(COPPER,2));
        t.put(3,new ItemStack(ROCK,2));
        t.put(4,new ItemStack(FIBRE));
        t.open();
    }
    private int ironLimit() { return new ItemStack(IRON).getItem().getMaxStack(); }
    private void fill() {
        var port=t.port(DX,DZ);
        test(port.insert(new ItemStack(COPPER,8),false)==8 && port.insert(new ItemStack(FIBRE,9),false)==9,"Two supply stacks");
        test(port.insert(new ItemStack(IRON,ironLimit()),false)==ironLimit(),"Full matching iron stack");
        var rock=new ItemStack(ROCK);
        rock=rock.withQuantity(rock.getItem().getMaxStack());
        for(int i=0;i<200 && port.insert(rock,false)>0;i++) {}
        test(port.insert(new ItemStack(IRON),true)==0,"Chest full");
        t.open(DX,DZ);
    }
    private int stock(String item) {
        var stack=t.port(DX,DZ).extract(Integer.MAX_VALUE,s->item.equals(s.getItemId()),true);
        return ItemStack.isEmpty(stack)?0:stack.getQuantity();
    }
    private void supplies(int iron,int copper) {
        var bag=Pack.read(t.get(0));
        test(bag!=null && bag.total(new ItemStack(IRON))==iron && bag.total(new ItemStack(COPPER))==copper
            && bag.total(new ItemStack(ROCK))==5 && bag.total(new ItemStack(FIBRE))==0,
            "Target counts with both external filters applied");
    }

    void play(int step) {
        switch(step) {
            case 0 -> setup();
            case 4 -> a.click("Rig");
            case 8,56 -> a.click("Belt",1,false);
            case 12,36 -> a.click("Belt",3,false);
            case 16 -> a.click("RigSockets",1,false);
            case 20,32,44,60 -> a.click("Belt",2,false);
            case 24 -> a.click("Belt",4,false);
            case 28 -> a.click("RigSockets",2,false);
            // Keep automatic replenishment paused while the chest previews
            // the exact original nine bars and seven incoming copper.
            case 30 -> a.click("RigPause");
            case 40 -> a.click("RigSockets",3,false);
            case 52 -> a.click("RigSockets",4,false);
            case 64 -> a.dismiss();
            case 69 -> fill();
            case 73 -> a.click("Both");
            case 77 -> {
                supplies(9,0);
                test(stock(IRON)==ironLimit() && stock(COPPER)==8 && stock(FIBRE)==9,"Preview made no payment");
                a.click("Confirm");
            }
            case 82 -> {
                supplies(9,7);
                test(stock(IRON)==ironLimit() && stock(COPPER)==1 && stock(FIBRE)==9,"Full chest supplied but accepted no iron");
                var stack=t.port(DX,DZ).extract(7,s->IRON.equals(s.getItemId()),false);
                test(new ItemStack(IRON,7).equals(stack),"Free seven matching spaces");
                a.click("Both");
            }
            case 86 -> a.click("Confirm");
            case 91 -> {
                supplies(2,7);
                verify();
                a.dismiss();
            }
            case 96 -> t.open();
            case 99 -> a.click("Rig");
            case 102 -> a.click("RigSockets",2,false);
            case 105 -> a.click("RigPause");
            case 108 -> a.click("RigExit");
            case 111,113 -> a.click("Refill");
            case 116 -> {
                supplies(2,2);
                test(new ItemStack(COPPER,7).equals(t.get(2)) && new ItemStack(IRON).equals(t.get(1))
                    && new ItemStack(ROCK,2).equals(t.get(3)) && new ItemStack(FIBRE).equals(t.get(4)),
                    "Repeat refill tops up only a permitted belt stack to its target");
                a.dismiss();
            }
            case 119 -> t.clear();
        }
    }
    void verify() { test(stock(IRON)==ironLimit() && stock(COPPER)==1 && stock(FIBRE)==9,"Final stock against all five rules"); }
}
