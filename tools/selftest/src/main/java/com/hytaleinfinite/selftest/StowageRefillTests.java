package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;

/** Exercise the normal world timer and real pack controls, without invoking the refill helper. */
final class StowageRefillTests {
    private static final String TORCH = "Furniture_Crude_Torch", METAL = "Ore_Copper";
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer bar, pockets;
    private final ItemStack torch = new ItemStack(TORCH);

    StowageRefillTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private void test(boolean passes, String label) { check.accept(passes, label + " / " + user.text("Notice")); }

    private ItemStack stock(String fitting, int n) {
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack(fitting)) && bag.target(torch, 8), "Fit " + fitting + " and list eight torches");
        bag.items().setItemStackForSlot((short) 0, torch.withQuantity(n), false);
        return bag.write(shell);
    }

    private ItemStack at(int slot) { return bar.getItemStack((short)slot); }
    private long reserve() {
        return Pack.read(at(0)).total(torch) + Pack.read(pockets.getItemStack((short) 0)).total(torch);
    }

    void play(int step) {
        switch (step) {
            case 0 -> {
                var ref = user.ref().getReference();
                var store = ref.getStore();
                var hot = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                hot.setActiveSlot((byte)0, ref, store);
                bar = hot.getInventory();
                pockets = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
                bar.clear();
                pockets.clear();
                store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory().clear();
                bar.setItemStackForSlot((short) 0, stock(Pack.REFILL, 11), false);
                bar.setItemStackForSlot((short) 5, torch.withQuantity(8), false);
                user.open(StorePage.carried(world, user.ref()));
            }
            case 4, 24 -> user.click("Rig");
            case 8, 28 -> user.click("Belt", 5, false);
            case 12 -> {
                test(user.slots("RigSamples").size() == 6 && user.slots("RigSamples").getFirst().equals("1 " + TORCH),
                    "Six independent Refill slots");
                user.dismiss();
            }
            case 18 -> {
                var second = at(0);
                bar.setItemStackForSlot((short) 0, stock("Stowage_Advanced_Refill", 22), false);
                pockets.setItemStackForSlot((short) 0, second, false);
                user.open(StorePage.carried(world, user.ref()));
            }
            case 32 -> bar.setItemStackForSlot((short) 5, torch.withQuantity(3), false);
            case 39 -> {
                test(user.hasPage() && torch.withQuantity(8).equals(at(5)) && reserve() == 28,
                    "Two enabled packs make one automatic payment while open");
                bar.removeItemStackFromSlot((short) 5);
            }
            case 46 -> {
                test(user.hasPage() && torch.withQuantity(8).equals(at(5)) && reserve() == 20 && ItemStack.isEmpty(at(1)),
                    "Restore the exhausted slot before a free earlier slot / 2=" + at(1) + " 6=" + at(5) + " reserve=" + reserve());
                test(user.slots("RigSamples").size() == 12 && user.slots("RigSamples").getFirst().equals("1 " + TORCH),
                    "Twelve independent Advanced Refill slots");
                user.click("RigSamples", 0, true);
            }
            case 50 -> {
                test(user.text("Notice").contains("Hotbar 1"), "First destination is occupied by the pack");
                bar.setItemStackForSlot((short) 1, new ItemStack(METAL), false);
                user.click("RigSamples", 0, true);
            }
            case 57 -> {
                test(user.text("Notice").contains("Hotbar 2") && new ItemStack(METAL).equals(at(1)) && reserve() == 20,
                    "An occupied destination stays intact");
                bar.removeItemStackFromSlot((short) 1);
            }
            case 64 -> {
                test(user.hasPage() && torch.withQuantity(8).equals(at(1)) && torch.withQuantity(8).equals(at(5))
                    && reserve() == 12, "Only the paid target is replenished");
                user.click("RigPause");
            }
            case 70 -> {
                pockets.removeItemStackFromSlot((short) 0);
                bar.removeItemStackFromSlot((short) 1);
            }
            case 77 -> {
                test(ItemStack.isEmpty(at(1)) && Pack.read(at(0)).total(torch) == 1,
                    "Pausing Refill prevents further payment");
                user.click("RigPause");
            }
            case 84 -> {
                test(user.hasPage() && torch.equals(at(1)) && Pack.read(at(0)).total(torch) == 0,
                    "Resume moves one remaining torch without closing the pack");
                user.dismiss();
            }
            case 90 -> {
                var inner = Pack.read(at(0));
                inner.items().setItemStackForSlot((short)0,torch.withQuantity(23),false);
                var shell = new ItemStack(Pack.FIELD);
                var outer = Pack.read(shell);
                test(outer.fit(new ItemStack("Stowage_Nesting")),"Fit one Nesting socket");
                outer.items().setItemStackForSlot((short)0,inner.write(at(0)),false);
                bar.clear();
                bar.setItemStackForSlot((short)0,outer.write(shell),false);
                bar.setItemStackForSlot((short)1,torch.withQuantity(8),false);
                user.open(StorePage.carried(world,user.ref()));
            }
            case 95 -> user.click("Cargo",0,true);
            case 99 -> {
                test(user.hasPage() && "Iron Pack".equals(user.text("Title")), "Open child pack through its paid parent");
                bar.removeItemStackFromSlot((short)1);
            }
            case 107 -> {
                var child = Pack.read(Pack.read(at(0)).items().getItemStack((short)0));
                test(user.hasPage() && torch.withQuantity(8).equals(at(1)) && child.total(torch)==15,
                    "A nested Advanced Refill pays for the empty destination while its child menu stays open");
                user.click("Rig");
            }
            case 112 -> {
                test(user.hasPage() && user.slots("RigSamples").size()==12,
                    "Child controls follow the outer payment without a stale edit");
                user.dismiss();
            }
            case 116 -> {
                var bag = Pack.read(at(0));
                test(bag.protect(0),"Protect the child slot");
                bar.setItemStackForSlot((short)0,bag.write(at(0)),false);
                bar.removeItemStackFromSlot((short)1);
            }
            case 125 -> {
                var child = Pack.read(Pack.read(at(0)).items().getItemStack((short)0));
                test(ItemStack.isEmpty(at(1)) && child.total(torch)==15, "Protected child makes no automatic payment");
                bar.clear();
            }
        }
    }
}
