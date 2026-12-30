package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

/** Five pages, one projection. Check paid cargo independently after placing the same pack. */
final class StowageLayoutTests {
    private static final int X=2075, Y=215, Z=2076;
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> test;
    private final ItemStack copper = new ItemStack("Ore_Copper"), torch = new ItemStack("Furniture_Crude_Torch");
    private ItemContainer bar;

    StowageLayoutTests(World world, PretendPlayer user, BiConsumer<Boolean,String> test) {
        this.world = world;
        this.user = user;
        this.test = test;
    }

    private void check(boolean yes, String label) { test.accept(yes, "Pack layout / " + label + " / " + user.text("Notice")); }
    private Pack bag() { return Pack.read(bar.getItemStack((short)0)); }
    private void seed() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var hot = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,store);
        bar = hot.getInventory();
        bar.clear();
        store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory().clear();
        store.getComponent(ref,InventoryComponent.Armor.getComponentType()).getInventory().clear();
        user.stand(X+.5,Y,Z+2.5);
        check(Blocks.place(world,X,Y-1,Z,"Rock_Stone",Direction.UP), "Support");
        var shell = new ItemStack("Stowage_Adamantite_Pack");
        var bag = Pack.read(shell);
        bag.items().setItemStackForSlot((short)119,copper.withQuantity(7),false);
        bag.items().setItemStackForSlot((short)85,torch.withQuantity(5),false);
        bag.items().setItemStackForSlot((short)41,torch.withQuantity(3),false);
        bag.protect(0);
        bar.setItemStackForSlot((short)0,bag.write(shell),false);
        user.open(StorePage.carried(world,user.ref()));
    }

    void play(int step) {
        switch (step) {
            case 0 -> seed();
            case 4, 112 -> user.click("Organise");
            case 8, 12, 16, 20 -> user.click("Next");
            case 24 -> user.click("Cargo",11,false);
            case 28 -> {
                check(user.text("LayoutSlot").contains("120"), "Last page selects real slot 120");
                user.click("LayoutMemory");
            }
            case 32 -> user.type("LayoutFind","ore_copper");
            case 38 -> {
                check(user.slots("Cargo").getFirst().equals("7 Ore_Copper"),"Search last page by ID");
                user.click("Cargo",0,false);
            }
            case 42 -> user.click("LayoutOne");
            case 46 -> {
                check(bag().units(119)==6 && bag().total(torch)==8, "One unit from the displayed position only");
                user.click("LayoutTake");
            }
            case 50 -> {
                check(bag().total(copper)==0 && user.text("LayoutSlot").contains("Sample only"), "Zero balance after withdrawal");
                user.click("LayoutTake");
            }
            case 54 -> {
                check(bag().total(copper)==0, "A sample cannot pay twice");
                user.type("LayoutFind","no_such_supply_789");
            }
            case 60 -> {
                check(user.text("Modules").contains("0 matching"), "Empty search");
                user.type("LayoutFind","crude torch");
            }
            case 66 -> user.click("Cargo",1,false);
            case 70 -> user.click("LayoutExclude");
            case 74 -> user.click("LayoutOrder");
            case 78 -> user.click("LayoutSort");
            case 82 -> {
                check(bag().units(85)==5 && bag().units(1)==3 && bag().units(0)==0 && bag().total(torch)==8,
                    "Whole pack sort keeps skip and protection across filtered pages");
                user.click("LayoutBack");
            }
            case 86 -> user.dismiss();
            case 92 -> check(PretendPlayer.placeHeld(user.ref().getReference(),new Vector3i(X,Y,Z),RotationTuple.NONE),
                "Place the organised pack");
            case 100 -> {
                var port = ItemLookup.find(world,X,Y,Z,Direction.UP);
                check(port!=null && port.insert(copper.withQuantity(4),false)==4, "Refill via a port");
            }
            case 108 -> user.open(StorePage.open(user.ref(),BlockModule.getBlockEntity(world,X,Y,Z)));
            case 116 -> user.type("LayoutFind","Copper");
            case 122 -> user.click("Cargo",0,false);
            case 126 -> {
                check(user.text("LayoutSlot").contains("120") && user.text("LayoutSlot").contains("4 stored"),
                    "Placed pack restores four to the remembered slot");
                user.dismiss();
            }
            case 132 -> verify();
        }
    }

    void verify() {
        var port=ItemLookup.find(world,X,Y,Z,Direction.UP);
        test.accept(port!=null && copper.withQuantity(4).equals(port.extract(25,copper::isStackableWith,true)),
            "Organised pack retains four real copper");
    }
}
