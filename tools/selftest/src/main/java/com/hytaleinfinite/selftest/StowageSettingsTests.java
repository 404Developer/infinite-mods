package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Two viewers share the tray, but the second gets new preferences only by reading a physical card. */
final class StowageSettingsTests {
    private static final long A = pack(2056, 202, 2064), B = offset(A, Direction.EAST), SAFE = offset(B, Direction.EAST);
    private static final String CARD = "Stowage_Store_Card", TORCH = "Furniture_Crude_Torch";
    private final World world;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer first, second;
    private ItemStack written;

    StowageSettingsTests(World world, PretendPlayer a, PretendPlayer b, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.check = check;
    }

    private ItemPort port(long p) { return ItemLookup.find(world, x(p), y(p), z(p), Direction.SOUTH); }

    private void open(PretendPlayer who, long p) {
        var page = StorePage.open(who.ref(), BlockModule.getBlockEntity(world, x(p), y(p), z(p)));
        check.accept(page != null, "Open settings store");
        who.open(page);
    }

    private ItemContainer prepare(PretendPlayer user) {
        var actor = user.ref().getReference();
        var hotbar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, actor, actor.getStore());
        hotbar.getInventory().clear();
        user.stand(x(A) + .5, y(A), z(A) + 2.5);
        return hotbar.getInventory();
    }

    private void build() {
        for (long p : new long[]{A, B, SAFE}) {
            check.accept(Blocks.place(world, x(p), y(p) - 1, z(p), "Rock_Stone", Direction.UP)
                && Blocks.place(world, x(p), y(p), z(p), p == SAFE ? "Furniture_Crude_Chest_Small" : Cabinet.CHEST,
                    Direction.UP), "Place settings workshop");
        }
        check.accept(port(A).insert(new ItemStack("Ore_Copper", 3), false) == 3
            && port(A).insert(new ItemStack(TORCH, 6), false) == 6, "Seed two search results");
        first = prepare(a);
        second = prepare(b);
        first.setItemStackForSlot((short) 0, new ItemStack(CARD), false);
        open(a, A);
        open(b, A);
    }

    void play(int step) {
        switch (step) {
            case 0 -> build();
            case 5 -> a.click("Settings");
            case 10 -> a.type("PresetName", "Trail kit");
            case 15 -> a.click("SortChoice");
            case 20 -> a.click("Destination");
            case 25 -> a.click("KeepSearch");
            case 30 -> a.click("KeepTab");
            case 35 -> a.click("UseHere");
            case 40 -> {
                check.accept(a.text("Modules").contains("Trail kit"), "Name override / " + a.text("Notice"));
                a.click("WriteCard");
            }
            case 45 -> {
                written = first.getItemStack((short) 0);
                check.accept(written != null && !written.equals(new ItemStack(CARD)) && a.text("CardInfo").contains("Trail kit"),
                    "Card holds the selected options / " + a.text("Notice"));
                a.click("WriteCard");
            }
            case 50 -> {
                check.accept(a.text("WriteCardText").equals("Replace preset") && first.getItemStack((short) 0) == written,
                    "An occupied card requires a second explicit click");
                a.click("SettingsBack");
            }
            case 55 -> a.click("Controls");
            case 60 -> a.type("Find", "Crude Torch");
            case 65 -> {
                check.accept(a.text("Shelf").contains("1 slot") && a.text("OrderText").contains("Source"),
                    "Chosen search and default sort");
                a.dismiss();
            }
            case 70 -> open(a, A);
            case 75 -> {
                check.accept(a.text("Shelf").contains("1 slot") && a.text("SideTitle").equals("Store controls")
                    && !b.text("Shelf").contains("Search"), "Restore private tab and search for the correct viewer");
                a.click("Cargo", 0, false);
            }
            case 80 -> {
                check.accept(new ItemStack(TORCH, 6).equals(first.getItemStack((short) 1))
                    && Cabinet.at(world, A).count(0) == 3, "Hotbar-first filtered withdrawal");
                a.dismiss();
                b.click("Settings");
            }
            case 85 -> {
                check.accept(b.text("Modules").contains("Standard") && b.text("DestinationText").contains("Inventory"),
                    "Second viewer still has their defaults");
                b.dismiss();
                check.accept(Containers.move(first, (short) 0, second, (short) 0, 1) == 1, "Give the card to the other player");
            }
            case 90 -> open(b, A);
            case 95 -> b.click("Settings");
            case 100 -> b.click("ReadCard");
            case 105 -> {
                check.accept(b.text("DestinationText").contains("Hotbar") && b.text("Modules").contains("Standard"),
                    "Reading is a preview only");
                b.click("SetDefault");
            }
            case 110 -> b.dismiss();
            case 115 -> open(b, B);
            case 120 -> b.click("Controls");
            case 125 -> {
                check.accept(b.text("OrderText").contains("Source") && !b.text("Shelf").contains("Search"),
                    "New default on another store carries no private search");
                b.click("Settings");
            }
            case 130 -> b.click("SortChoice");
            case 135 -> b.click("UseHere");
            case 140 -> {
                check.accept(b.text("Modules").contains("This store"), "Personal override");
                b.click("UseDefaults");
            }
            case 145 -> {
                check.accept(b.text("Modules").contains("My default") && b.text("SortChoiceText").contains("Source"),
                    "Revert the override");
                b.dismiss();
                check.accept(Containers.move(second, (short) 0, port(SAFE), 1) == 1, "Save a preset card across reboot");
            }
            case 150 -> {
                check.accept(port(B).insert(new ItemStack("Ore_Copper", 4), false) == 4
                    && port(B).insert(new ItemStack("Stowage_Field_Kit"), false) == 1, "Mixed tray for selector tests");
                open(a, B);
            }
            case 155 -> a.click("Controls");
            case 160 -> a.type("Find", "@stowage #tools kit");
            case 165 -> {
                check.accept(a.text("Shelf").contains("1 slot"), "Combined pack, category and name / " + a.text("Shelf"));
                a.type("Find", "@Stowage copper");
            }
            case 170 -> {
                check.accept(a.text("Shelf").contains("0 slots"), "Selectors must match the same stack");
                a.type("Find", "@STOWAGE #TOOLS kit");
            }
            case 175, 180, 185 -> a.click("Order");
            case 190 -> {
                check.accept(a.text("OrderText").contains("Tag"), "Choose tag order");
                a.click("Sort");
            }
            case 195 -> {
                check.accept(a.text("Shelf").contains("1 slot") && Cabinet.at(world, B).count(0) == 5,
                    "Sorting a filtered view preserves every stack");
                a.click("Cargo", 0, false);
            }
            case 200 -> {
                check.accept(Cabinet.at(world, B).contents().equals(java.util.List.of(new ItemStack("Ore_Copper", 4))),
                    "Filtered withdrawal after sort uses the new slot");
                a.dismiss();
                check.accept(new ItemStack("Ore_Copper", 4).equals(port(B).extract(4, stack -> true, false)), "Recover the rest");
                verify();
            }
        }
    }

    private static final long EXAMPLE = pack(2060,218,2066), COPY = pack(2062,218,2066);

    void template(int step) {
        switch (step) {
            case 0 -> {
                first=prepare(a);
                for (long p : new long[]{EXAMPLE,COPY}) {
                    check.accept(Blocks.place(world,x(p),y(p)-1,z(p),"Rock_Stone",Direction.UP)
                        && Blocks.place(world,x(p),y(p),z(p),p==EXAMPLE ? "Stowage_Gold_Barrel" : Cabinet.CHEST,Direction.UP),
                        "Place both slot transfer trays");
                }
                a.stand(x(EXAMPLE)+.5,y(EXAMPLE),z(EXAMPLE)+2.5);
                first.setItemStackForSlot((short)0,new ItemStack("Ore_Copper",4),false);
                open(a,EXAMPLE);
            }
            case 4 -> a.click("Controls");
            case 8 -> a.click("Arrange");
            case 12 -> a.click("Cargo",7,false);
            case 16 -> a.click("Reserve");
            case 20 -> a.click("Exclude");
            case 24 -> a.click("Exhibit");
            case 28 -> {
                check.accept(Cabinet.at(world,EXAMPLE).reserved(7) && Cabinet.at(world,EXAMPLE).excluded(7)
                    && first.getItemStack((short)0).getQuantity()==4, "Configure a filter without taking copper");
                a.dismiss();
                first.setItemStackForSlot((short)0,new ItemStack(CARD),false);
            }
            case 32 -> open(a,EXAMPLE);
            case 36,64 -> a.click("Settings");
            case 40 -> a.click("WriteCard");
            case 44 -> {
                written=first.getItemStack((short)0);
                a.click("WriteSlots");
            }
            case 48 -> {
                check.accept(written==first.getItemStack((short)0) && a.text("WriteSlotsText").contains("Confirm"),
                    "Preview slot capture before replacing a card");
                a.click("WriteSlots");
            }
            case 54 -> {
                check.accept(written!=first.getItemStack((short)0) && a.text("CardInfo").contains("Slot layout"),
                    "Named preferences and layout on the same card / " + a.text("Notice"));
                a.dismiss();
            }
            case 60 -> open(a,COPY);
            case 68,94,102 -> a.click("ReadSlots");
            case 72 -> {
                check.accept(a.text("ReadSlotsText").contains("Confirm") && !Cabinet.at(world,COPY).reserved(7),
                    "Import preview has no side effects");
                check.accept(port(COPY).insert(new ItemStack(TORCH,8),false)==8,"Concurrent delivery before confirmation");
            }
            case 78 -> a.click("ReadSlots");
            case 82 -> {
                check.accept(!Cabinet.at(world,COPY).reserved(7) && Cabinet.at(world,COPY).count(0)==8,
                    "A stale confirmation cannot replace settings / " + a.text("ReadSlotsText") + " / " + a.text("Notice"));
                a.dismiss();
            }
            case 86 -> open(a,COPY);
            case 90 -> a.click("Settings");
            case 98 -> check.accept(!Cabinet.at(world,COPY).reserved(7) && a.text("ReadSlotsText").contains("Confirm"),
                "Fresh preview required after the tray changed");
            case 107 -> {
                verifyTemplate(8);
                check.accept(port(COPY).insert(new ItemStack("Ore_Copper",2),false)==2,"Remembered sample accepts its own type");
                a.dismiss();
                first.clear();
            }
        }
    }

    void verifyTemplate(int expected) {
        var copy=Cabinet.at(world,COPY);
        check.accept(copy!=null && copy.reserved(7) && copy.excluded(7) && copy.displaySlot()==7
            && copy.remembered(7)!=null && copy.remembered(7).getItemId().equals("Ore_Copper")
            && copy.contents().contains(new ItemStack(TORCH,8)) && copy.count(0)==expected
            && Cabinet.at(world,EXAMPLE).contents().isEmpty(), "Imported reservations, exclusions and samples preserve stock");
    }

    void verify() {
        var saved = port(SAFE).extract(1, item -> CARD.equals(item.getItemId()), true);
        check.accept(saved != null && !new ItemStack(CARD).equals(saved) && Cabinet.at(world, A).count(0) == 3
            && Cabinet.at(world, B).count(0) == 0, "Card and balances survive independently");
    }
}
