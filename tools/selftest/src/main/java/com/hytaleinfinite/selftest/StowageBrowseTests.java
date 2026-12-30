package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;

/** Click exact displayed belt, storage and armour slots with an Adventure player. */
final class StowageBrowseTests {
    private static final short BODY = (short)ItemArmorSlot.Chest.getValue();
    private final World world;
    private final PretendPlayer player;
    private final BiConsumer<Boolean,String> check;
    private final ItemStack ore = new ItemStack("Ingredient_Bar_Copper");
    private final ItemStack torch = new ItemStack("Furniture_Crude_Torch");
    private ItemContainer belt, pockets, armour;

    StowageBrowseTests(World world, PretendPlayer player, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.player = player;
        this.check = check;
    }
    private void test(boolean ok, String message) {
        check.accept(ok, "All packs / " + message + " / " + player.text("Title") + " / " + player.text("Notice"));
    }
    private long stored(ItemContainer owner, int slot) {
        return Pack.read(owner.getItemStack((short)slot)).total(ore);
    }
    private void setup() {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte)0,ref,store);
        belt = bar.getInventory();
        pockets = store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        armour = store.getComponent(ref,InventoryComponent.Armor.getComponentType()).getInventory();
        belt.clear();
        pockets.clear();
        armour.clear();
        belt.setItemStackForSlot((short)0,new ItemStack(Pack.IRON),false);
        belt.setItemStackForSlot((short)5,ore.withQuantity(9),false);
        belt.setItemStackForSlot((short)7,new ItemStack("Stowage_Iron_Kit"),false);
        var shell = new ItemStack(Pack.FIELD);
        var pack = Pack.read(shell);
        for (short i=0;i<26;i++) pack.items().setItemStackForSlot(i,torch.withQuantity(100),false);
        pack.items().setItemStackForSlot((short)26,ore.withQuantity(ore.getItem().getMaxStack()-3),false);
        pockets.setItemStackForSlot((short)31,pack.write(shell),false);
        test(armour.setItemStackForSlot(BODY,new ItemStack("Stowage_Gold_Pack"),true).succeeded(),"Equip a third pack");
        player.open(StorePage.carried(world,player.ref()));
    }

    void play(int step) {
        switch(step) {
            case 0 -> setup();
            case 4 -> player.click("BrowsePacks");
            case 8 -> player.click("Belt",5,false);
            case 12 -> player.click("Pockets",31,false);
            case 16 -> {
                test(ore.withQuantity(6).equals(belt.getItemStack((short)5)) && stored(pockets,31)==ore.getItem().getMaxStack()
                    && player.text("Notice").contains("3 of 9"),"Only three belong in the last pocket-pack slot");
                player.click("Belt",5,true);
            }
            case 20 -> player.click("BrowseWorn");
            case 24 -> {
                test(stored(armour,BODY)==1 && ore.withQuantity(5).equals(belt.getItemStack((short)5)),
                    "Right-click pays one to the worn bag");
                player.click("Belt",5,false);
            }
            case 27 -> belt.setItemStackForSlot((short)5,ore.withQuantity(4),false);
            case 30 -> player.click("BrowseHere");
            case 34 -> {
                test(stored(belt,0)==0 && ore.withQuantity(4).equals(belt.getItemStack((short)5)),
                    "Changed supply invalidates a pending stash");
                player.click("Belt",7,false);
            }
            case 38 -> player.click("Pockets",31,false);
            case 42 -> {
                test("Field Pack".equals(player.text("Title")) && !ItemStack.isEmpty(belt.getItemStack((short)7))
                    && player.slots("Cargo").getFirst().contains("Torch"),"Kit stays unpaid while previewing the pocket pack");
                player.click("BrowseWorn");
            }
            case 46 -> {
                test("Gold Pack".equals(player.text("Title")),"Preview worn stock without changing the selected hotbar slot");
                player.click("Belt",5,false);
            }
            case 50 -> player.click("BrowseHere");
            case 54 -> {
                test(player.hasPage() && stored(armour,BODY)==5 && ItemStack.isEmpty(belt.getItemStack((short)5)),
                    "Use displayed pack and follow the payment");
                player.click("BrowseOpen");
            }
            case 58 -> player.click("Pockets",31,true);
            case 62 -> {
                test(player.hasPage() && "Field Pack".equals(player.text("Title")) && stored(armour,BODY)==5
                    && stored(belt,0)==0, "Right-click opens another pack independently of Nesting");
                player.click("Belt",0,true);
            }
            case 66 -> {
                test("Iron Pack".equals(player.text("Title")),"Return to the held pack");
                player.dismiss();
            }
            case 71 -> {
                belt.clear();
                pockets.clear();
                armour.clear();
            }
        }
    }
}
