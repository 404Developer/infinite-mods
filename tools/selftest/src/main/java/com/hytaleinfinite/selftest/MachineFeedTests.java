package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

/** Fit and configure gravity feed, a liquid bridge and an independent pump on a real pack. */
final class MachineFeedTests {
    private static final int X = 2070, Y = 210, Z = 2070;
    private static final String METAL = "Ore_Copper", OTHER = "Furniture_Crude_Torch";
    private final World world;
    private final PretendPlayer player;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer bar;

    MachineFeedTests(World world, PretendPlayer player, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.player = player;
        this.check = check;
    }

    private void require(boolean ok, String message) { check.accept(ok, message + " / " + player.text("Notice")); }
    private void put(int x, int y, int z, String id) {
        require(Blocks.place(world, X+x,Y+y,Z+z,id,Direction.UP), "Place " + id);
    }
    private FluidPort fluid(int x, int y, int z) {
        return FluidLookup.find(world,X+x,Y+y,Z+z,Direction.SOUTH);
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
        bar.setItemStackForSlot((short)1,new ItemStack("Stowage_Advanced_Hopper"),false);
        bar.setItemStackForSlot((short)2,new ItemStack("Stowage_Advanced_Pump"),false);
        bar.setItemStackForSlot((short)3,new ItemStack(METAL),false);
        bar.setItemStackForSlot((short)4,new ItemStack(LiquidMeasure.WATER),false);
        for (int i = 0; i < 8; i++) {
            put(i,-1,2,"Rock_Stone");
            if (i>0) put(i,-1,0,"Rock_Stone");
        }
        player.stand(X+.5,Y,Z+2.5);
        for (int j=-1; j<=1; j++) put(0,j,0,"Stowage_Field_Barrel");
        put(3,0,0,"Stowage_Field_Barrel");
        put(3,1,0,"Stowage_Field_Cistern");
        put(3,0,-1,"Stowage_Field_Cistern");
    }

    private void open(int x) {
        player.stand(X+x+.5,Y,Z+2.5);
        var page = StorePage.open(player.ref(),BlockModule.getBlockEntity(world,X+x,Y,Z));
        require(page != null, "Accessible fitting host at " + (X+x));
        player.open(page);
    }

    void play(int step) {
        switch (step) {
            case 0 -> prepare();
            case 6 -> open(0);
            case 10, 43, 107 -> player.click("Rig");
            case 14 -> player.click("Belt",1,false);
            case 18, 51, 115 -> player.click("RigConfig");
            case 22 -> player.click("Belt",3,false);
            case 26, 55 -> player.click("RigOption3");
            case 30 -> {
                require(player.text("RigOption3Text").contains("4 items"), "Set four-item batch");
                require(tray(1).insert(new ItemStack(OTHER,2),false)==2 && tray(1).insert(new ItemStack(METAL,4),false)==4,
                    "Offer selected and unselected items");
                player.dismiss();
            }
            case 39 -> open(3);
            case 47 -> player.click("Belt",2,false);
            case 59 -> player.click("Belt",4,false);
            case 63, 71, 75, 119 -> player.click("RigOption1");
            case 67 -> player.click("RigOption0");
            case 79 -> {
                require(player.text("RigOption1Text").equals("Push out"), "North face pumps out");
                require(fluid(3,1,0).insert("Water",1000,false)==1000
                    && fluid(3,0,-1).insert("Water",7750,false)==7750, "Pay measured input and preload output");
                player.dismiss();
            }
            case 99 -> {
                player.stand(X+6.5,Y,Z+2.5);
                var shell = new ItemStack(Pack.IRON);
                var pack = Pack.read(shell);
                require(pack.fit(new ItemStack("Stowage_Reservoir")) && pack.fit(new ItemStack("Stowage_Pump")), "Fit pack pump and tank");
                bar.setItemStackForSlot((short)0,pack.write(shell),false);
                player.open(StorePage.carried(world,player.ref()));
            }
            case 111 -> player.click("RigSockets",1,false);
            case 123 -> player.dismiss();
            case 128 -> require(PretendPlayer.placeHeld(player.ref().getReference(),new Vector3i(X+6,Y,Z),RotationTuple.NONE),
                "Place pack below tank");
            case 134 -> put(6,1,0,"Stowage_Field_Cistern");
            case 140 -> require(fluid(6,1,0).insert("Water",500,false)==500, "Supply pump above pack");
            case 220 -> verify();
        }
    }

    void verify() {
        check.accept(count(1,OTHER)==2 && count(1,METAL)==0 && count(0,METAL)==0 && count(-1,METAL)==4
            && count(-1,OTHER)==0, "Gravity feed observes the top face sample");
        check.accept(fluid(3,1,0).amount()==750 && fluid(3,0,-1).amount()==8000, "Bridge fills only remaining volume");
        check.accept(fluid(6,1,0).amount()==0 && fluid(6,0,0).amount()==500, "Pack pump paid for two 250 mB pulses");
    }
}
