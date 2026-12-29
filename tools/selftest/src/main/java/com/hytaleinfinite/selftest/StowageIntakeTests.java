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
        check.accept(count(0,METAL)==6 && count(0,OTHER)==3, "Reload keeps paid stock without reviving the discarded piece");
    }
}
