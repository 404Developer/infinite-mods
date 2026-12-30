package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import java.util.HashSet;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Two editors and a paid, explicitly marked 16 by 16 drawer plane at the old maximum range. */
final class NetworkRangeTests {
    private static final int X = 2050, Z = 2050, Y = 187;
    private static final Vector3i HUB = new Vector3i(X+8,Y,Z+8);
    private static final Vector3i FIRST = at(0), LAST = at(255);
    private static final Vector3i FULL = new Vector3i(X+16,Y+32,Z+15);
    private static final Vector3i FAR = new Vector3i(X+17,Y+33,Z+15);
    private static final ItemStack COPPER = new ItemStack("Ore_Copper");
    private static final String FITTING = "Stowage_Range_Fitting";
    private final World world;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer inventory;
    private ItemPort old;

    NetworkRangeTests(World world,PretendPlayer a,PretendPlayer b,BiConsumer<Boolean,String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.check = check;
    }

    private static Vector3i at(int n) { return new Vector3i(X+n%16,Y+32,Z+n/16); }
    private void test(boolean ok,String text) { check.accept(ok,"N02 / " + text); }
    private ItemPort port(Vector3i p) { return ItemLookup.find(world,p.x,p.y,p.z,UP); }
    private void put(Vector3i p,String id) {
        test(Blocks.place(world,p.x,p.y,p.z,id,UP),"Place " + id + " at " + p + " / " + Blocks.type(world,p.x,p.y,p.z));
    }
    private void open(PretendPlayer u,Vector3i p) {
        u.stand(p.x+.5,p.y,p.z+2.5);
        var page = NetworkPage.open(world,u.ref(),p);
        test(page!=null,"Linking Tool at " + p);
        u.open(page);
    }
    private void notice(String message) {
        String actual = a.text("Notice");
        test(actual.contains(message),"Expect " + message + " / " + actual);
    }
    private ItemContainer equip(PretendPlayer u,boolean pay) {
        var ref = u.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref,GameMode.Adventure,store);
        var belt = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        belt.setActiveSlot((byte)0,ref,store);
        var all = InventoryComponent.getCombined(store,ref,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        all.clear();
        belt.getInventory().setItemStackForSlot((short)0,new ItemStack(NetworkTool.LINK),false);
        if (pay) for (short i=1;i<=4;i++) belt.getInventory().setItemStackForSlot(i,new ItemStack(FITTING),false);
        return all;
    }
    private int fittings() {
        return Containers.stacks(inventory).stream().filter(s -> FITTING.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }
    private void audit() {
        var members = port(HUB).stockSources();
        test(members.size()==256,"All links / " + members.size());
        var keys = new HashSet<>();
        for (var member : members) {
            if (!keys.add(member.storageKey(0)) || !COPPER.equals(member.extract(1,i->true,true)))
                throw new AssertionError("Missing, duplicated or inaccessible drawer " + keys.size());
        }
        test(keys.size()==256,"All members are unique and readable");
    }

    void play(int tick) {
        if (tick>=1 && tick<=16) {
            for (int i=(tick-1)*16;i<tick*16;i++) put(at(i),Cabinet.DRAWER);
        }
        if (tick>=23 && tick<=38) {
            for (int i=(tick-23)*16;i<(tick-22)*16;i++) test(port(at(i)).insert(COPPER,false)==1,"Seed drawer " + i);
        }
        switch (tick) {
            case 0 -> {
                inventory = equip(a,true);
                equip(b,false);
                put(HUB,Cabinet.CONTROLLER);
                put(FULL,Cabinet.DRAWER);
                put(FAR,Cabinet.DRAWER);
            }
            case 40 -> { open(a,HUB); open(b,HUB); }
            case 45 -> { a.click("Select"); b.click("Select"); }
            case 50 -> { a.dismiss(); b.dismiss(); }
            case 55 -> open(a,FAR);
            case 60,165 -> a.click("Add");
            case 65 -> { notice("Outside the 8"); a.dismiss(); }
            case 68 -> open(a,HUB);
            case 70,75,80,240,245,250 -> a.click("RangeUp");
            case 85 -> {
                notice("limit");
                test(fittings()==3,"Only one range fitting spent");
                a.dismiss();
            }
            case 90 -> { open(a,FIRST); open(b,FIRST); }
            case 95 -> a.click("First");
            case 100,195,255,275 -> a.dismiss();
            case 105,200,260 -> open(a,LAST);
            case 110,120,130,135,265,270 -> a.click("AddBox");
            case 115 -> { notice("256 drawers"); b.click("Add"); }
            case 125 -> {
                test(port(HUB).stockSources().size()==1,"Another editor linked one member, stale preview spent nothing");
                b.dismiss();
            }
            case 140 -> {
                audit();
                old = port(HUB).stockSources().getFirst();
                a.dismiss();
            }
            case 145,220 -> open(a,HUB);
            case 150,225,230,235 -> a.click("RangeDown");
            case 155 -> {
                notice("distant");
                test(fittings()==3,"Cannot refund an active range fitting");
                a.dismiss();
            }
            case 160 -> open(a,FULL);
            case 170 -> {
                notice("link limit");
                audit();
                a.dismiss();
            }
            case 175 -> open(a,FIRST);
            case 180 -> a.click("First");
            case 185 -> a.click("Remove");
            case 190 -> a.click("Add");
            case 205,210 -> a.click("RemoveBox");
            case 215 -> {
                test(port(HUB).stockSources().isEmpty() && !old.canExtract() && old.extract(1,i->true,false)==null,
                    "All marked routes closed with no stale debit");
                a.dismiss();
            }
            case 239 -> test(fittings()==4,"Fitting refunded exactly once");
            case 280 -> {
                test(fittings()==3,"Resizing repaid exactly one fitting");
                audit();
                inventory.clear();
            }
        }
    }

    void verify() { audit(); }
}
