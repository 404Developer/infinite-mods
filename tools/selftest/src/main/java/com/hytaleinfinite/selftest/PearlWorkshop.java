package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.Direction.UP;

/** One partner recipe, physical batches in a filtered hopper and a separate two-slot counted balance. */
final class PearlWorkshop {
    private static final int X = 2068, Z = 2075, Y = 221;
    private static final ItemStack PEARL = new ItemStack("Trial_Pearl");
    private static final ItemStack BUNDLE = new ItemStack("Trial_Bundle");
    private static final ItemStack DECOY = new ItemStack("Ore_Copper",7);
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer belt;

    PearlWorkshop(World world,PretendPlayer user,BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private void test(boolean yes,String detail) { check.accept(yes,"U05/U06/U09 / " + detail); }
    private void place(int x,int h,String id) {
        test(Blocks.place(world,X+x,Y+h,Z,id,UP),"Place " + id);
    }
    private ItemPort port(int x,int h) { return ItemLookup.find(world,X+x,Y+h,Z,UP); }
    private long count(int x,int h,ItemStack sample) {
        long[] amount = {0};
        for (var source : port(x,h).stockSources())
            source.visitStock((s,n) -> { if (s.isStackableWith(sample)) amount[0]+=n; });
        return amount[0];
    }
    private void open(int x) {
        user.stand(X+x+.5,Y,Z+2.5);
        var page=StorePage.open(user.ref(),BlockModule.getBlockEntity(world,X+x,Y,Z));
        test(page!=null,"Open the partner workshop");
        user.open(page);
    }
    private void prepare() {
        var ref=user.ref().getReference();
        var store=ref.getStore();
        var hot=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,store);
        InventoryComponent.getCombined(store,ref,InventoryComponent.HOTBAR_STORAGE_BACKPACK).clear();
        belt=hot.getInventory();
        String[] parts={"Stack_4","Advanced_Compactor","Advanced_Hopper","Stack_4","Compression"};
        for (int i=0;i<parts.length;i++) belt.setItemStackForSlot((short)(i+1),new ItemStack("Stowage_"+parts[i]),false);
        belt.setItemStackForSlot((short)6,PEARL,false);
        belt.setItemStackForSlot((short)7,BUNDLE,false);
        place(0,-1,"Trial_Bench");
        place(0,0,"Stowage_Gold_Barrel");
        place(0,1,"Stowage_Field_Barrel");
        place(1,0,Cabinet.CONTROLLER);
        place(5,0,"Stowage_Iron_Barrel");
        place(6,0,Cabinet.CONTROLLER);
    }
    private void seed() {
        test(user.text("RigOption0Text").equals("DOWN") && user.text("RigOption3Text").contains("16 items")
            && user.text("RigOption2Text").contains("10 ticks") && user.text("RigOption1Text").equals("Push out"),
            "Paid three fittings and set both face samples / " + user.text("Notice") + " " + user.text("Modules")
                + " " + user.text("RigOption0Text") + " " + user.text("RigOption1Text") + " " + user.text("RigOption2Text")
                + " " + user.text("RigOption3Text"));
        test(ItemStack.isEmpty(belt.getItemStack((short)3)) && PEARL.equals(belt.getItemStack((short)6))
            && BUNDLE.equals(belt.getItemStack((short)7)),"The samples cost no stock");
        user.dismiss();
        var supply=port(0,1);
        test(supply.insert(DECOY,false)==7,"Put non-matching copper at the head of the feed");
        for (int n=0;n<20;n++) test(supply.insert(PEARL.withQuantity(17),false)==17,"Supply 17 pearls");
        test(supply.insert(PEARL.withQuantity(3),false)==3,"343 items, four per bundle, three loose");
        test(port(5,0).insert(PEARL.withQuantity(17),false)==17 && port(5,0).insert(BUNDLE.withQuantity(2),false)==2,
            "Second barrel starts with 25 in mixed forms");
    }

    private void counted() {
        user.dismiss();
        var hub = port(6,0);
        test(count(6,0,PEARL)==25 && count(6,0,BUNDLE)==0,"Catalogue shows 25 pearls, no second currency");
        var source = hub.stockSources().getFirst();
        var input = hub.stockInputs(PEARL).getFirst();
        test(input.insertStock(PEARL,400,true)==315 && input.insertStock(PEARL,400,false)==315
            && input.insertStock(PEARL,1,false)==0,"Two scaled slots hold exactly 340 base units");
        test(source.extractStock(PEARL,400,true)==340 && source.extractStock(BUNDLE,100,true)==0
            && source.extractStock(BUNDLE,100,false)==0 && port(5,0).extract(100,BUNDLE::isStackableWith,false)==null
            && count(6,0,PEARL)==340,"Automated withdrawals see only canonical units, never a second currency");
    }

    private void paid() {
        var ref = user.ref().getReference();
        var inventory = InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        int bundles = 0;
        for (short i=0; i<inventory.getCapacity(); i++) {
            var item = inventory.getItemStack(i);
            if (!ItemStack.isEmpty(item) && item.isStackableWith(BUNDLE)) bundles+=item.getQuantity();
        }
        test(bundles==18 && count(6,0,PEARL)==272,"Withdrawing 17 bundles by hand costs 68, alongside one sample / "
            + bundles + " bundles, " + count(6,0,PEARL) + " pearls / " + user.text("Notice"));
        user.dismiss();
        var source = port(6,0).stockSources().getFirst();
        var input = port(5,0).stockInputs(BUNDLE).getFirst();
        test(source.extractStock(PEARL,270,false)==270 && source.extractStock(BUNDLE,1,false)==0
            && count(6,0,PEARL)==2 && input.insertStock(BUNDLE,33,false)==33
            && count(6,0,PEARL)==134,"Overlapping aggregate and direct routes never redeem claimed units twice");
    }

    private void inventory(int remaining) {
        long raw=count(0,1,PEARL), loose=count(0,0,PEARL), made=count(1,0,BUNDLE), shipped=count(0,-1,BUNDLE);
        test(raw==0 && loose==3 && made==remaining && shipped==4*17 && count(0,1,DECOY)==7
            && count(1,0,PEARL)==loose && count(0,-1,PEARL)==0,
            "Filtered flow finished / raw " + raw + " loose " + loose + " stored " + made + " sent " + shipped);
        test(count(6,0,PEARL)==134 && count(6,0,BUNDLE)==0 && port(6,0).stockSources().getFirst()
            .extractStock(PEARL,150,true)==134,"Unrelated compression group stays at 134 base units");
    }

    void play(int t) {
        switch (t) {
            case 0 -> prepare();
            case 6 -> open(0);
            case 10,92 -> user.click("Rig");
            case 14,18,22 -> user.click("Belt",(t-10)/4,false);
            case 24 -> user.click("RigSockets",2,false);
            case 26 -> user.click("RigConfig");
            case 30 -> user.click("Belt",6,false);
            case 34 -> user.click("RigOption2");
            case 38,42 -> user.click("RigOption3");
            case 46,50,54,58,62 -> user.click("RigOption0");
            case 66 -> user.click("Belt",7,false);
            case 73 -> seed();
            case 88 -> open(5);
            case 96 -> user.click("Belt",4,false);
            case 100 -> user.click("Belt",5,false);
            case 102 -> user.click("RigSockets",1,false);
            case 105 -> user.click("Cargo",0,false);
            case 112 -> counted();
            case 118 -> open(5);
            case 123 -> user.click("Cargo",1,false);
            case 127 -> paid();
            case 610 -> inventory(17);
        }
    }

    void verify() {
        inventory(17);
        test(BUNDLE.withQuantity(7).equals(port(0,-1).extract(7,BUNDLE::isStackableWith,false)),
            "Make room in the partner machine on restart");
    }

    void resumed() { inventory(10); }
}
