package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Finish;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.ArrayList;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Pay for two visible surfaces. Save in armour, wash, re-dye and place twice with the same real payload. */
final class AppearanceTests {
    private static final int USER = 952;
    private static final long CAMP = pack(2053,157,2053), HOME = offset(CAMP, 4,0,0);
    private static final short CHEST = (short) ItemArmorSlot.Chest.getValue();
    private static final String FIELD = "*Stowage_Field_Red_Pack_State_TrimBlue";
    private static final String IRON = "*Stowage_Iron_Red_Pack_State_TrimBlue";
    private static final String ID = "TrialIdentity";
    private static final ItemStack ORE = new ItemStack("Ore_Copper", 7);
    private final World world;
    private final PanelTests panels;
    private final BiConsumer<Boolean,String> check;
    private PretendPlayer user = new PretendPlayer(USER);
    private ItemContainer bar, armour;
    private int origin = -1;
    private ItemPort stale;
    private boolean complete;

    AppearanceTests(World world, BiConsumer<Boolean,String> check) {
        this.world = world;
        panels = new PanelTests(world,check);
        this.check = check;
    }

    private void test(boolean valid, String what) {
        check.accept(valid, "Two-tone " + what + (valid ? "" : " / " + user.text("Notice")));
    }

    private void inventory() {
        var ref = user.ref().getReference();
        var hot = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,ref.getStore());
        bar = hot.getInventory();
        armour = ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
    }
    private ItemStack slot(int n) { return bar.getItemStack((short)n); }
    private void put(int n, ItemStack item) { bar.setItemStackForSlot((short)n,item,false); }
    private void open() {
        var page = StorePage.carried(world,user.ref());
        test(page != null, "Open carried or worn pack");
        user.open(page);
    }

    private void start() {
        inventory();
        bar.clear();
        user.keepUp(true);
        for (long p : new long[]{CAMP,HOME}) {
            test(Blocks.place(world,x(p),y(p)-1,z(p),"Rock_Stone",UP),"Support native pack placement");
        }
        user.stand(x(CAMP)+.5,y(CAMP),z(CAMP)+2.5);
        var blank = new ItemStack(Pack.FIELD);
        var pack = Pack.read(blank);
        test(pack.fit(new ItemStack(Pack.DEPOSIT)) && pack.protect(4) && pack.target(ORE,13), "Loaded shell");
        pack.items().setItemStackForSlot((short)0,ORE,false);
        pack.items().setItemStackForSlot((short)4,ORE.withQuantity(9),false);
        put(0, pack.write(blank.withMetadata(ID,Codec.STRING,pack.id().toString())));
        put(1, new ItemStack(Finish.RED,2));
        put(2, new ItemStack(Finish.BLUE).withMetadata("Reserve",Codec.STRING,"special"));
        put(4, new ItemStack(Finish.CLOTH,2));
        put(5, new ItemStack(Pack.KIT));
        open();
    }

    private void payload(ItemStack shell, String expected) {
        var bag = Pack.read(shell);
        test(bag != null && shell.getQuantity() == 1 && expected.equals(shell.getItemId())
            && bag.id().toString().equals(shell.getFromMetadataOrNull(ID,Codec.STRING))
            && bag.fitted(Pack.DEPOSIT) && bag.protectedSlot(4) && bag.units(4) == 9
            && ORE.equals(bag.items().getItemStack((short)0)), "Retain identity, slot plan, supplies and fitting " + expected);
    }

    private void place(long p) {
        payload(slot(0),IRON);
        user.stand(x(p)+.5,y(p),z(p)+2.5);
        test(PretendPlayer.placeHeld(user.ref().getReference(),new Vector3i(x(p),y(p),z(p)),RotationTuple.NONE)
            && ItemStack.isEmpty(slot(0)), "Native placement consumes one dyed shell");
    }

    private ItemPort placed(long p) {
        var block = Blocks.type(world,x(p),y(p),z(p));
        var port = ItemLookup.find(world,x(p),y(p),z(p),EAST);
        test(block != null && IRON.equals(block.getId()) && port != null && port.extractStock(ORE,100,true) == 7,
            "Placed state has one visible stock balance and excludes protected cargo");
        return port;
    }

    private ItemStack lift(long p) {
        var drops = new ArrayList<ItemStack>();
        test(ScatterOnBreak.collect(world,p,() -> Blocks.place(world,x(p),y(p),z(p),"air",UP),drops::add)
            && drops.size() == 1, "Return precisely one shell");
        payload(drops.getFirst(),IRON);
        return drops.getFirst();
    }

    void play(int tick) {
        panels.play(tick);
        if (tick == 0) user.join();
        if (complete) return;
        if (tick == 259) throw new AssertionError("Appearance trial timed out");
        if (origin < 0) {
            if (!user.hasJoined()) return;
            origin = tick + 12;
        }
        if (tick - origin == 106 && !user.hasJoined()) {
            origin++;
            return;
        }
        switch (tick-origin) {
            case 0 -> start();
            case 5, 128 -> user.click("Rig");
            case 10, 133, 138, 143, 148, 153, 158, 168 -> user.click("RigDye");
            case 15, 20, 25 -> user.click("RigTrim");
            case 30 -> {
                test(user.text("Notice").contains("Red Flower") && user.text("Notice").contains("Blue Flower")
                    && user.text("RigTrimText").contains("Indigo"), "One combined quote");
                user.click("RigApply");
            }
            case 35 -> {
                payload(slot(0),Pack.FIELD);
                test(slot(1).getQuantity() == 2 && slot(2).getQuantity() == 1, "A named ingredient pays neither half");
                put(3,new ItemStack(Finish.BLUE));
            }
            case 40, 45, 163, 173 -> user.click("RigApply");
            case 50 -> {
                payload(slot(0),FIELD);
                test(slot(1).getQuantity() == 1 && ItemStack.isEmpty(slot(3)) && slot(2).getQuantity() == 1,
                    "Paid exactly once after retry and repeat");
                user.click("RigExit");
            }
            case 55 -> user.click("Belt",5,false);
            case 60 -> {
                test(ItemStack.isEmpty(slot(5)), "Higher kit paid");
                payload(slot(0),IRON);
                user.dismiss();
            }
            case 67 -> {
                test(Containers.move(bar,(short)0,armour,CHEST,1) == 1, "Native wearable chest slot");
                payload(armour.getItemStack(CHEST),IRON);
                put(0,new ItemStack(Pack.TAG));
            }
            case 75 -> user.disconnect();
            case 105 -> {
                user = new PretendPlayer(USER);
                user.join();
            }
            case 122 -> {
                test(user.hasJoined(), "Return as the same player");
                inventory();
                user.keepUp(true);
                payload(armour.getItemStack(CHEST),IRON);
                open();
            }
            case 167 -> {
                payload(armour.getItemStack(CHEST),"*Stowage_Iron_Pack_State_TrimBlue");
                test(slot(4).getQuantity() == 1 && slot(1).getQuantity() == 1, "Wash the body alone for one fibre");
            }
            case 178 -> {
                test(ItemStack.isEmpty(slot(1)) && slot(4).getQuantity() == 1, "Dye only the washed surface");
                payload(armour.getItemStack(CHEST),IRON);
                user.dismiss();
            }
            case 185 -> {
                put(0,ItemStack.EMPTY);
                test(Containers.move(armour,CHEST,bar,(short)0,1) == 1, "Unequip without a duplicate");
                place(CAMP);
            }
            case 192 -> stale = placed(CAMP);
            case 198 -> {
                put(0,lift(CAMP));
                test(!stale.canExtract(), "Retire the old placement");
            }
            case 204 -> place(HOME);
            case 212 -> {
                placed(HOME);
                user.disconnect();
                complete = true;
            }
        }
    }

    void verify() {
        panels.verify();
        placed(HOME);
        lift(HOME);
    }
}
