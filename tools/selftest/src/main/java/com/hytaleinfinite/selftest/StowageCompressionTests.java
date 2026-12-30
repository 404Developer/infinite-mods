package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.StorePage;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.function.BiConsumer;

/** Three clickable views for one price chain. Keep the automation side canonical. */
final class StowageCompressionTests {
    private static final int X = 2065, Y = 215, Z = 2073;
    private static final String BAR = "Ingredient_Bar_Copper", BUNDLE = "Stowage_Copper_Bundle", CRATE = "Stowage_Copper_Crate";
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer pockets, belt;

    StowageCompressionTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private void test(boolean ok, String title) { check.accept(ok, title + " / " + user.text("Notice")); }
    private ItemPort port() { return ItemLookup.find(world,X,Y,Z,Direction.EAST); }
    private ItemPort divided() { return ItemLookup.find(world,X-2,Y,Z,Direction.EAST); }
    private Cabinet barrel() { return Cabinet.at(world,BlockPos.pack(X-2,Y,Z)); }
    private boolean only(long expected) {
        long[] stock = {0,0};
        for (var source : port().stockSources()) source.visitStock((s,n) -> stock[BAR.equals(s.getItemId())?0:1] += n);
        return stock[0]==expected && stock[1]==0;
    }
    private int pocket(String id) {
        int n = 0;
        for (short i = 0; i < pockets.getCapacity(); i++) {
            var item = pockets.getItemStack(i);
            if (!ItemStack.isEmpty(item) && id.equals(item.getItemId())) n += item.getQuantity();
        }
        return n;
    }

    void play(int step) {
        switch (step) {
            case 0 -> {
                var ref = user.ref().getReference();
                var store = ref.getStore();
                var hot = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
                hot.setActiveSlot((byte)0,ref,store);
                belt = hot.getInventory();
                pockets = store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
                belt.clear();
                pockets.clear();
                belt.setItemStackForSlot((short)1,new ItemStack("Stowage_Compression"),false);
                belt.setItemStackForSlot((short)2,new ItemStack("Stowage_Compactor"),false);
                test(Blocks.place(world,X,Y-1,Z,"Rock_Stone",Direction.UP)
                    && Blocks.place(world,X,Y-1,Z+2,"Rock_Stone",Direction.UP)
                    && Blocks.place(world,X,Y,Z,"Stowage_Iron_Barrel",Direction.UP), "Place compression barrel");
                user.stand(X+.5,Y,Z+2.5);
            }
            case 6 -> {
                test(port().insert(new ItemStack(BAR,19),false)==19 && port().insert(new ItemStack(BUNDLE,9),false)==9,
                    "Load exactly 100 copper in two forms");
                user.open(StorePage.open(user.ref(), BlockModule.getBlockEntity(world,X,Y,Z)));
            }
            case 10 -> user.click("Rig");
            case 14 -> user.click("Belt",1,false);
            case 18 -> user.click("Belt",2,false);
            case 22 -> {
                test(ItemStack.isEmpty(belt.getItemStack((short)1)) && !ItemStack.isEmpty(belt.getItemStack((short)2)),
                    "Refuse the conflicting processor with no charge");
                user.click("Cargo",0,false);
            }
            case 26 -> {
                test(only(100) && user.text("Notice").contains("100"), "Link three consecutive slots and report 100 once");
                user.click("RigSockets",0,true);
            }
            case 30 -> {
                test(only(100) && pocket("Stowage_Compression")==0, "Cannot remove a loaded group");
                user.click("RigExit");
            }
            case 34 -> user.click("Cargo",2,false);
            case 38 -> {
                test(only(19) && pocket(CRATE)==1, "One crate costs 81 base units");
                user.click("Cargo",1,true);
            }
            case 42 -> {
                test(only(10) && pocket(BUNDLE)==1, "One bundle costs nine base units");
                user.click("Cargo",0,true);
            }
            case 46 -> {
                test(only(9) && pocket(BAR)==1, "One bar costs one base unit");
                user.dismiss();
            }
            case 52 -> {
                var sample = new ItemStack(BUNDLE);
                var input = port().stockInputs(sample).getFirst();
                test(input.insertStock(sample,8,true)==8 && only(9) && input.insertStock(sample,8,false)==8
                    && only(81), "Eight bundles enter as an additional 72 bars");
                test(port().extract(1,s -> CRATE.equals(s.getItemId()),true)==null,
                    "An ordinary host cannot see a second crate balance");
            }
            case 60 -> {
                belt.clear();
                pockets.clear();
                belt.setItemStackForSlot((short)0,new ItemStack("Stowage_Gold_Kit"),false);
                belt.setItemStackForSlot((short)1,new ItemStack("Stowage_Compression"),false);
                test(Blocks.place(world,X-2,Y-1,Z,"Rock_Stone",Direction.UP)
                    && Blocks.place(world,X-2,Y,Z,"Stowage_Iron_Limited_Barrel_3",Direction.UP),"Three independent fronts");
                user.stand(X-1.5,Y,Z+2.5);
            }
            case 65 -> {
                test(divided().insert(new ItemStack(BAR,19),false)==19 && divided().insert(new ItemStack(BUNDLE,9),false)==9,
                    "Two forms before linking fronts");
                user.open(StorePage.open(user.ref(), BlockModule.getBlockEntity(world,X-2,Y,Z)));
            }
            case 70 -> user.click("Front0");
            case 74 -> user.click("Rig");
            case 78 -> user.click("Belt",1,false);
            case 82 -> user.click("Cargo",0,false);
            case 86 -> {
                test(barrel().count(0)==100 && barrel().count(1)==11 && barrel().count(2)==1,
                    "The barrel quotes three prices for 100 base units");
                user.click("RigExit");
            }
            case 90 -> user.click("Front2");
            case 94 -> user.click("Cargo",0,false);
            case 98 -> {
                test(barrel().count(0)==19 && pocket(CRATE)==1,"Third front paid exactly 81");
                user.click("Upgrade");
            }
            case 103 -> {
                test(barrel().spec().tier().equals("Gold") && barrel().count(1)==2,"Resize the linked fronts after paying a kit");
                user.click("Front1");
            }
            case 107 -> user.click("Cargo",0,true);
            case 111 -> {
                test(barrel().count(0)==10 && pocket(BUNDLE)==1 && pocket(CRATE)==1,"Second front debits one bundle once");
                user.dismiss();
                belt.clear();
                pockets.clear();
            }
        }
    }

    void verify() {
        long[] totals={0,0};
        for (var source : divided().stockSources()) source.visitStock((s,n) -> totals[BAR.equals(s.getItemId()) ? 0 : 1]+=n);
        check.accept(totals[0]==10 && totals[1]==0 && barrel().count(1)==1 && barrel().count(2)==0,
            "Upgraded barrel reload exposes exactly ten base units");
        check.accept(only(81), "Reload keeps a single 81-bar group");
        var source = port().stockSources().getFirst();
        var bar = new ItemStack(BAR);
        check.accept(source.extractStock(bar,82,true)==81 && only(81) && source.extractStock(bar,82,false)==81
            && only(0) && source.extractStock(bar,1,false)==0, "All three forms close together after the final withdrawal");
    }
}
