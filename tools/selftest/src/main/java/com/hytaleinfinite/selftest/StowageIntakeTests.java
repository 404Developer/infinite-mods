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
import java.util.function.BiConsumer;

/** Only deliberate intake may ever destroy stock. Exercise the menu, cancellation and ordinary ports. */
final class StowageIntakeTests {
    private static final int X = 2052, Y = 215, Z = 2073;
    private static final String METAL = "Ore_Copper", OTHER = "Furniture_Crude_Torch";
    private final World world;
    private final PretendPlayer player;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer bar;

    StowageIntakeTests(World world, PretendPlayer player, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.player = player;
        this.check = check;
    }

    private void require(boolean ok, String message) { check.accept(ok, message + " / " + player.text("Notice")); }
    private void put(int x, int y, int z, String id) {
        require(Blocks.place(world, X+x,Y+y,Z+z,id,Direction.UP), "Place " + id);
    }
    private ItemPort tray(int level) { return ItemLookup.find(world,X,Y+level,Z,Direction.EAST); }
    private ItemPort controller() { return ItemLookup.find(world,X+1,Y,Z,Direction.EAST); }
    private long total(String id) {
        long[] result = {0};
        tray(0).visitStock((s,n) -> { if (id.equals(s.getItemId())) result[0]+=n; });
        return result[0];
    }
    private int count(int level,String key) {
        var sample = tray(level).extract(64,i -> key.equals(i.getItemId()),true);
        return ItemStack.isEmpty(sample) ? 0 : sample.getQuantity();
    }

    private void prepare() {
        var ref = player.ref().getReference();
        var hot = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,ref.getStore());
        bar = hot.getInventory();
        bar.clear();
        ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory().clear();
        bar.setItemStackForSlot((short)1,new ItemStack("Stowage_Advanced_Disposal"),false);
        bar.setItemStackForSlot((short)2,new ItemStack(METAL,7),false);
        bar.setItemStackForSlot((short)3,new ItemStack(OTHER,3),false);
        put(0,-1,0,"Rock_Stone");
        put(0,-1,2,"Rock_Stone");
        put(0,0,0,"Stowage_Field_Barrel");
        player.stand(X+.5,Y,Z+2.5);
    }

    private static final String FIBRE = "Ingredient_Fibre", BALE = "Stowage_Fibre_Bale",
        FELT = "Stowage_Pressed_Felt", BAR = "Ingredient_Bar_Copper", BUNDLE = "Stowage_Copper_Bundle";

    private ItemPort press() { return ItemLookup.find(world,X+3,Y,Z,Direction.EAST); }
    private int stock(String id) {
        var sample = press().extract(64,i -> id.equals(i.getItemId()),true);
        return ItemStack.isEmpty(sample) ? 0 : sample.getQuantity();
    }

    void play(int step) {
        switch (step) {
            case 0 -> prepare();
            case 6 -> player.open(StorePage.open(player.ref(),BlockModule.getBlockEntity(world,X,Y,Z)));
            case 10 -> player.click("Rig");
            case 14 -> player.click("Belt",1,false);
            case 18 -> player.click("Belt",2,false);
            case 22 -> player.click("RigConfig");
            case 26 -> player.click("RigOption0");
            case 30 -> player.click("RigOption2");
            case 34 -> player.click("RigOption5");
            case 38 -> {
                require(player.text("RigReviewRule").contains("Exact stack")
                    && player.text("RigOption4Text").contains("Confirm deletion")
                    && bar.getItemStack((short)2).getQuantity()==7, "Review lists exact stack without charging");
                player.click("RigOption5");
            }
            case 42 -> {
                require(player.text("Modules").contains("Disarmed"), "Repeated review cancels");
                player.click("RigOption5");
            }
            case 46 -> player.click("RigOption4");
            case 50 -> {
                require(player.text("Modules").contains("Armed"), "Distinct button confirms the reviewed rule");
                player.click("RigExit");
            }
            case 54 -> player.click("Belt",2,true);
            case 58 -> {
                require(player.text("Notice").contains("Discarded 1") && count(0,METAL)==0
                    && bar.getItemStack((short)2).getQuantity()==6, "One manual payment reported as discarded");
                player.click("Belt",3,false);
            }
            case 62 -> {
                require(count(0,OTHER)==3, "Unselected items stored normally");
                player.dismiss();
            }
            case 76 -> {
                player.stand(X+3.5,Y,Z+2.5);
                put(3,-1,0,"Rock_Stone");
                put(3,-1,2,"Rock_Stone");
                put(3,0,0,"Stowage_Field_Barrel");
                bar.setItemStackForSlot((short)1,new ItemStack("Stowage_Advanced_Compactor"),false);
            }
            case 82 -> player.open(StorePage.open(player.ref(),BlockModule.getBlockEntity(world,X+3,Y,Z)));
            case 86 -> player.click("Rig");
            case 90 -> player.click("Belt",1,false);
            case 94 -> player.click("RigConfig");
            case 98 -> {
                require(player.text("RigOption2Text").contains("Compact now"), "Press configuration");
                require(press().insert(new ItemStack(FIBRE,17),true)==17 && stock(FIBRE)==0 && stock(BALE)==0,
                    "Quoted conversion does not create anything");
                require(press().insert(new ItemStack(FIBRE,17),false)==17 && stock(FIBRE)==1 && stock(BALE)==4
                    && stock(FELT)==0, "Real four-to-one input defaults to reversible recipes");
                player.dismiss();
            }
            case 106 -> player.open(StorePage.open(player.ref(),BlockModule.getBlockEntity(world,X+3,Y,Z)));
            case 110 -> player.click("Rig");
            case 114 -> player.click("RigConfig");
            case 118 -> player.click("RigOption3");
            case 122 -> {
                require(stock(FIBRE)==5 && stock(BALE)==3, "Unpack one bale through the screen");
                player.click("RigOption4");
            }
            case 126 -> {
                require(player.text("RigOptionHint").contains("irreversible"), "Display irreversible recipe setting");
                player.click("RigOption2");
            }
            case 130 -> {
                require(stock(FIBRE)==1 && stock(BALE)==0 && stock(FELT)==1, "Explicit one-way recipe leaves the odd fibre");
                player.dismiss();
            }
            case 136 -> require(press().insert(new ItemStack(BAR,19),false)==19 && stock(BAR)==1
                && stock(BUNDLE)==2, "Two real nine-price batches, one left");
            case 140 -> {
                player.stand(X+.5,Y,Z+2.5);
                put(1,-1,0,"Rock_Stone");
                put(1,0,0,"Stowage_Store_Controller");
                var metal = new ItemStack(METAL);
                int max = metal.getItem().getMaxStack();
                for (int i=0; i<25; i++) require(tray(0).insert(metal.withQuantity(max),false)==max, "Fill paid barrel");
                require(tray(0).insert(metal.withQuantity(max-8),false)==max-8 && total(METAL)==26L*max-2
                    && controller().insert(metal.withQuantity(7),true)==2, "Existing manual consent excludes automation");
                player.open(StorePage.open(player.ref(),BlockModule.getBlockEntity(world,X,Y,Z)));
            }
            case 144 -> player.click("Rig");
            case 148 -> player.click("RigConfig");
            case 152 -> player.click("RigOption3");
            case 156 -> player.click("RigOption5");
            case 160 -> {
                require(player.text("Notice").contains("PERMANENT LOSS") && player.text("RigReviewRule").contains("ports")
                    && controller().insert(new ItemStack(METAL,7),true)==2, "Fresh warning does not authorise loss");
                player.click("RigOption4");
            }
            case 164 -> {
                require(player.text("RigOptionHint").contains("Armed"), "Port overflow armed");
                player.dismiss();
            }
            case 170 -> {
                var stack = new ItemStack(METAL,7);
                long capacity = 26L*stack.getItem().getMaxStack();
                bar.setItemStackForSlot((short)4,stack,false);
                require(controller().canInsertAll(java.util.List.of(stack)) && controller().insert(stack,true)==7
                    && total(METAL)==capacity-2, "Exact controller simulation leaves two spaces");
                require(com.hytaleinfinite.api.item.Containers.move(bar,(short)4,controller(),7)==7
                    && ItemStack.isEmpty(bar.getItemStack((short)4)) && total(METAL)==capacity,
                    "Controller stores two, then discards five with consent");
                var inputs=controller().stockInputs(stack);
                require(inputs.size()==1 && inputs.getFirst().insertStock(stack,17,true)==17
                    && total(METAL)==capacity, "One overflow outlet visible to a bulk stock route");
            }
            case 68 -> {
                var item = bar.getItemStack((short)2);
                require(tray(0).insert(item,true)==6 && count(0,METAL)==0
                    && com.hytaleinfinite.api.item.Containers.move(bar,(short)2,tray(0),6)==6
                    && ItemStack.isEmpty(bar.getItemStack((short)2)) && count(0,METAL)==6,
                    "Automation sees only genuine storage on the same port");
            }
        }
    }

    void verify() {
        check.accept(stock(FIBRE)==1 && stock(BALE)==0 && stock(FELT)==1 && stock(BAR)==1 && stock(BUNDLE)==2,
            "Reload preserves compacted stock and unprocessed remainders");
        check.accept(total(METAL)==26L*new ItemStack(METAL).getItem().getMaxStack() && count(0,OTHER)==3
            && controller().insert(new ItemStack(METAL,7),true)==7, "Reload keeps real stock and the reviewed overflow rule");
    }
}
