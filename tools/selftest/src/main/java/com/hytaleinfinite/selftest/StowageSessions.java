package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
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
import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Two headless sessions exercise the real menu event and acknowledgement paths. */
final class StowageSessions {
    private static final ItemStack LIGHT = new ItemStack("Furniture_Crude_Torch");
    private static final ItemStack ORE = new ItemStack("Ore_Copper");
    private static final int FIRST = 936, SECOND = 937;
    private final World world;
    private final boolean resume;
    private final int x, y, z;
    private final BiConsumer<Boolean,String> check;
    private PretendPlayer a, b;
    private int step, pages;

    StowageSessions(World world, boolean resume, int x, int y, int z, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.resume = resume;
        this.x = x;
        this.y = y;
        this.z = z;
        this.check = check;
    }

    private void expect(boolean ok, String action) {
        check.accept(ok,"Sessions " + step + " / " + action + (ok || a==null ? "" : " / " + a.text("Shelf") + " / " + a.text("Notice")));
    }
    private ItemPort port() { return ItemLookup.find(world,x,y,z,UP); }
    private int left(ItemStack sample) {
        var result = port().extract(25,sample::isStackableWith,true);
        return ItemStack.isEmpty(result) ? 0 : result.getQuantity();
    }
    private static ItemContainer inventory(PretendPlayer player, boolean belt) {
        var ref = player.ref().getReference();
        if (belt) return ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
        return ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
    }

    private static int lights(PretendPlayer player, boolean belt) {
        var items = inventory(player,belt);
        int total = 0;
        for (short slot=0;slot<items.getCapacity();slot++) {
            var stack = items.getItemStack(slot);
            if (!ItemStack.isEmpty(stack) && LIGHT.isStackableWith(stack)) total += stack.getQuantity();
        }
        return total;
    }

    private void open(PretendPlayer who, boolean initial) {
        var ref = who.ref().getReference();
        if (initial) {
            Player.setGameMode(ref,GameMode.Adventure,ref.getStore());
            inventory(who,true).clear();
            inventory(who,false).clear();
        }
        who.keepUp(true);
        who.stand(x+.5,y,z+2.5);
        var page = StorePage.open(who.ref(),BlockModule.getBlockEntity(world,x,y,z));
        expect(page!=null,"Open a shared physical chest");
        who.open(page);
    }

    private void balances() {
        expect(lights(a,true)==5 && lights(a,false)==0,"Five replacement torches in the first player's hotbar");
        expect(lights(b,true)==0 && lights(b,false)==6,"Six originals in the second player's inventory");
        expect(left(LIGHT)==0 && left(ORE)==3,"No duplicate torch and no ore consumed");
    }

    private void remembered() {
        balances();
        expect(a.hasPage() && a.text("Shelf").contains("0 slots") && a.text("SideTitle").equals("Store controls")
            && a.text("OrderText").contains("Source"),"Personal search, tab and order after reconnection");
        expect(b.hasPage() && !b.text("Shelf").contains("Search"),"Second viewer keeps separate choices");
    }

    boolean tick() {
        if (step==0) {
            a = new PretendPlayer(FIRST);
            b = new PretendPlayer(SECOND);
            a.join();
            b.join();
        }
        if (step==1 && !(a.hasJoined() & b.hasJoined())) return false;
        if (step==179 && !resume && !a.hasJoined()) return false;
        if (resume) reload(); else edit();
        return ++step > (resume ? 115 : 216);
    }

    private void edit() {
        switch (step) {
            case 12 -> {
                expect(Blocks.place(world,x,y-1,z,"Rock_Stone",UP) && Blocks.place(world,x,y,z,Cabinet.CHEST,UP),"Place shared chest");
                expect(port().insert(ORE.withQuantity(3),false)==3 && port().insert(LIGHT.withQuantity(6),false)==6,"Fill two slots");
                open(a,true);
                open(b,true);
            }
            case 17 -> a.click("Settings");
            case 22 -> a.type("PresetName","Camp");
            case 27 -> a.click("Destination");
            case 32 -> a.click("KeepSearch");
            case 37 -> a.click("KeepTab");
            case 42 -> a.click("SortChoice");
            case 47 -> a.click("UseHere");
            case 52 -> a.click("SettingsBack");
            case 57 -> a.click("Controls");
            case 62 -> a.type("Find","Crude Torch");
            case 68 -> {
                expect(a.text("Shelf").contains("1 slot") && !b.text("Shelf").contains("Search"),"One personal result");
                a.keepUp(false);
                pages = a.pagesSent();
                b.click("Cargo",1,false);
            }
            case 76 -> {
                expect(lights(b,false)==6 && left(LIGHT)==0,"Second viewer took all six original torches");
                expect(port().insert(LIGHT.withQuantity(5),false)==5,"The same slot now holds a different stack");
            }
            case 116 -> {
                expect(a.pagesSent()>pages,"Delay confirmations after a real page update");
                a.click("Cargo",0,false);
            }
            case 123 -> {
                expect(left(LIGHT)==5 && lights(a,true)+lights(a,false)==0,"Unconfirmed filtered click cannot take replacement stock");
                a.keepUp(true);
            }
            case 130 -> a.click("Cargo",0,false);
            case 137 -> balances();
            case 145 -> a.disconnect();
            case 178 -> {
                expect(a.ref()==null || a.ref().getReference()==null,"First connection gone");
                a = new PretendPlayer(FIRST);
                a.join();
            }
            case 190 -> open(a,false);
            case 198 -> remembered();
            case 205 -> { a.disconnect(); b.disconnect(); }
        }
    }

    private void reload() {
        switch (step) {
            case 12 -> { open(a,false); open(b,false); }
            case 21 -> remembered();
            case 27 -> {
                var original = Cabinet.at(world,pack(x,y,z));
                expect(port().insert(LIGHT.withQuantity(4),false)==4,"Insert new matching stock after restart");
                expect(original.count(0)==7,"Three ore and four torches at the same chest");
            }
            case 65 -> {
                expect(a.text("Shelf").contains("1 slot"),"Search updates when automation refills a chest");
                a.click("Cargo",0,true);
                b.click("Cargo",1,false);
            }
            case 74 -> {
                int aCount = lights(a,true)-5, bCount = lights(b,false)-6;
                expect(aCount>=0 && aCount<=1 && bCount>=0 && bCount<=4 && aCount+bCount>0
                    && aCount+bCount+left(LIGHT)==4 && left(ORE)==3,"Competing one-item and stack clicks conserve every item");
                a.dismiss();
                b.dismiss();
            }
            case 82 -> {
                var before = Cabinet.at(world,pack(x,y,z));
                var expired = port();
                int remaining = left(LIGHT);
                if (remaining!=0) expect(LIGHT.withQuantity(remaining).equals(expired.extract(25,LIGHT::isStackableWith,false)),"Empty the light slot");
                expect(ORE.withQuantity(3).equals(expired.extract(25,ORE::isStackableWith,false)),"Empty the ore slot");
                expect(Blocks.place(world,x,y,z,"air",UP) && Blocks.place(world,x,y,z,Cabinet.CHEST,UP)
                    && !expired.canInsert() && Cabinet.at(world,pack(x,y,z))!=before,"Fresh placement at old coordinates");
            }
            case 88 -> open(a,false);
            case 94 -> {
                expect(!a.text("Shelf").contains("Search"),"Replacement does not inherit the old filter");
                a.click("Settings");
            }
            case 100 -> {
                expect(a.text("Modules").contains("Standard") && a.text("DestinationText").contains("Inventory"),
                    "Old override cannot follow coordinates");
                a.disconnect();
                b.disconnect();
            }
        }
    }
}
