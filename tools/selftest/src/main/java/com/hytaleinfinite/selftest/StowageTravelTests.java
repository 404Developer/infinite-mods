package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Exercise liquid ports and the worn equipment slot with actual inventories and page input. */
final class StowageTravelTests {
    private static final long BASE = pack(2064, 202, 2060), MID = offset(BASE, Direction.UP), TOP = offset(MID, Direction.UP);
    private static final long DRAWER = offset(BASE, 2, 0, 0), SAFE = offset(BASE, 4, 0, 0);
    private static final long CAMP = offset(BASE, 3, 0, 0);
    private static final short CHEST = (short) ItemArmorSlot.Chest.getValue();
    private static final String TORCH = "Furniture_Crude_Torch", TANK = "Stowage_Field_Cistern";
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar, armor;
    private ItemPort oldPort;
    private java.util.UUID identity;

    StowageTravelTests(World world, PretendPlayer user, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private void put(long p, String id) {
        check.accept(Blocks.place(world, x(p), y(p), z(p), id, Direction.UP), "Place " + id);
    }

    private FluidPort port(long p) {
        return FluidLookup.find(world, x(p), y(p), z(p), Direction.SOUTH);
    }

    private List<FluidPort> drawers() {
        return FluidLookup.findAll(world, x(DRAWER), y(DRAWER), z(DRAWER), null);
    }

    /** Complement the 47 cabinet blocks in StoreTests with every pack and vessel on both boots. */
    private void catalogue(boolean create) {
        int[] slots = {27, 45, 54, 81, 108, 120};
        int[] volumes = {8_000, 12_000, 16_000, 32_000, 64_000, 128_000};
        for (int i = 0; i < StoreKind.TIERS.size(); i++) {
            var prefix = "Stowage_" + StoreKind.TIERS.get(i);
            long pos = pack(2060 + i, 202, 2071);
            var stock = new ItemStack(TORCH, i + 1);
            if (create) {
                put(offset(pos, Direction.DOWN), "Rock_Stone");
                put(pos, prefix + "_Pack");
            }
            var pipe = ItemLookup.find(world, x(pos), y(pos), z(pos), Direction.EAST);
            if (create) check.accept(pipe != null && pipe.insert(stock, false) == i + 1, "Fill " + prefix + " Pack");
            var reading = SignalReadings.read(world, x(pos), y(pos), z(pos), SignalReadings.Kind.ITEMS);
            check.accept(pipe != null && stock.equals(pipe.extract(100, s -> true, true)) && reading != null
                && reading.capacity() == slots[i] && reading.amount() > 0, "Placed pack and signal " + prefix);
            vessel(create, offset(pos, Direction.SOUTH), prefix + "_Cistern", 1, volumes[i]);
        }
        for (int cells : new int[]{1, 2, 4}) {
            vessel(create, pack(2060 + cells, 202, 2073), "Stowage_Fluid_Drawer" + (cells == 1 ? "" : "_" + cells),
                cells, 32_000 / cells);
        }
    }

    private void vessel(boolean create, long pos, String id, int count, int capacity) {
        if (create) {
            put(offset(pos, Direction.DOWN), "Rock_Stone");
            put(pos, id);
        }
        var cells = FluidLookup.findAll(world, x(pos), y(pos), z(pos), Direction.SOUTH);
        check.accept(cells.size() == count, "Liquid ports for " + id);
        for (int i = 0; i < count; i++) {
            var cell = cells.get(i);
            String liquid = i % 2 == 0 ? "Water" : "Lava";
            int amount = capacity - 100 * i;
            if (create) check.accept(cell.insert(liquid, amount, false) == amount, "Fill " + id + " cell " + i);
            check.accept(cell.capacity() == capacity && cell.amount() == amount && liquid.equals(cell.fluid()),
                "Liquid balance in " + id + " cell " + i);
        }
        var sides = List.of(Direction.SOUTH, Direction.EAST, Direction.NORTH, Direction.WEST);
        for (int i = 0; i < sides.size(); i++) {
            var side = FluidLookup.find(world, x(pos), y(pos), z(pos), sides.get(i));
            check.accept(side != null && FluidLookup.identity(side) == FluidLookup.identity(cells.get(i % count)),
                "Stable " + sides.get(i) + " cell of " + id);
        }
    }

    private void prepare() {
        catalogue(true);
        var actor = user.ref().getReference();
        var store = actor.getStore();
        var belt = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        belt.setActiveSlot((byte) 0, actor, store);
        bar = belt.getInventory();
        bar.clear();
        armor = store.getComponent(actor, InventoryComponent.Armor.getComponentType()).getInventory();
        for (long p : List.of(BASE, DRAWER, SAFE, CAMP)) put(offset(p, Direction.DOWN), "Rock_Stone");
        user.stand(x(BASE) + 2.5, y(BASE), z(BASE) + 2.5);
        for (long p : List.of(BASE, MID, TOP)) put(p, TANK);
        put(DRAWER, "Stowage_Fluid_Drawer_4");
        put(SAFE, "Furniture_Crude_Chest_Small");
        var pipe = port(TOP);
        check.accept(pipe.capacity() == 24_000 && FluidLookup.identity(pipe) == FluidLookup.identity(port(BASE)),
            "One physical column behind three faces");
        check.accept(pipe.insert("Water", 19_000, true) == 19_000 && port(BASE).amount() == 0
            && pipe.insert("Water", 19_000, false) == 19_000 && port(BASE).insert("Lava", 40, false) == 0,
            "Fill bottom first, reject mixing");
        var items = new ArrayList<ItemStack>();
        check.accept(ScatterOnBreak.collect(world, MID, () -> Blocks.place(world, x(MID), y(MID), z(MID),
            "air", Direction.UP), items::add) && items.size() == 1, "Lift the middle section once");
        check.accept(!pipe.canExtract() && port(BASE).amount() == 8_000 && port(TOP).amount() == 3_000,
            "Split without counting the lifted liquid. Old capability expires.");
        bar.setItemStackForSlot((short) 0, items.getFirst(), false);
        check.accept(PretendPlayer.placeHeld(actor, new Vector3i(x(MID), y(MID), z(MID)), RotationTuple.NONE),
            "Restore the loaded middle section by paid placement");
    }

    private void vessels() {
        check.accept(port(TOP).amount() == 19_000 && ItemStack.isEmpty(bar.getItemStack((short) 0)),
            "All 19,000 mB restored and no second vessel");
        var ports = drawers();
        check.accept(ports.size() == 4 && ports.get(0).insert("Lava", 700, false) == 700
            && ports.get(2).insert("Water", 7_750, false) == 7_750, "Two liquids in separate compartments");
        check.accept(FluidLookup.move(port(BASE), ports.get(2), 1_000) == 250
            && port(MID).amount() == 18_750 && ports.get(2).amount() == 8_000, "Route only the free 250 mB");
        bar.setItemStackForSlot((short) 0, new ItemStack(FluidContainers.WATER), false);
        var page = CisternPage.open(user.ref(), BlockModule.getBlockEntity(world, x(DRAWER), y(DRAWER), z(DRAWER)));
        check.accept(page != null, "Open fluid drawer");
        user.open(page);
    }

    private void wear() {
        check.accept(FluidContainers.WATER.equals(bar.getItemStack((short) 0).getItemId())
            && drawers().get(3).amount() == 0 && drawers().get(3).insert("Lava", 1, true) == 0,
            "Drain locked drawer back into the canister / " + user.text("Notice"));
        bar.setItemStackForSlot((short) 0, new ItemStack(Pack.TAG), false);
        bar.setItemStackForSlot((short) 1, new ItemStack(Pack.FIELD), false);
        bar.setItemStackForSlot((short) 2, new ItemStack(StoreKind.kit("Adamantite"), 2), false);
        bar.setItemStackForSlot((short) 3, new ItemStack(Pack.REFILL), false);
        bar.setItemStackForSlot((short) 4, new ItemStack(TORCH, 3), false);
        var copper = new ItemStack("Stowage_Copper_Pack");
        var pack = Pack.read(copper);
        pack.items().setItemStackForSlot((short) 0, new ItemStack(TORCH, 19), false);
        pack.target(new ItemStack(TORCH), 16);
        var worn = pack.write(copper);
        check.accept(Containers.holdsItems(worn) && armor.canAddItemStackToSlot(CHEST, worn, false, true)
            && armor.addItemStackToSlot(CHEST, worn, true, true).succeeded(), "Wear a loaded Copper Pack");
        var page = StorePage.carried(world, user.ref());
        check.accept(page != null, "Tag finds a worn pack before the hotbar");
        user.open(page);
    }

    void play(int step) {
        switch (step) {
            case 0 -> prepare();
            case 6 -> vessels();
            case 12 -> user.click("Cell4");
            case 18 -> user.click("Pour");
            case 24 -> {
                check.accept(drawers().get(3).amount() == 1000 && FluidContainers.EMPTY.equals(bar.getItemStack((short) 0).getItemId()),
                    "Pour from hand into reservoir four / " + user.text("Notice"));
                user.click("Lock");
            }
            case 30 -> user.click("Fill");
            // Escape is queued. Let it close the tank before opening the worn pack.
            case 33 -> user.dismiss();
            case 36 -> wear();
            case 42 -> user.click("Belt", 2, false);
            case 48 -> user.click("Belt", 3, false);
            case 54 -> user.click("Refill");
            case 60 -> {
                check.accept(bar.getItemStack((short) 2).getQuantity() == 1 && bar.getItemStack((short) 4).getQuantity() == 16
                    && Pack.read(armor.getItemStack(CHEST)).items().getCapacity() == 120,
                    "Spend a single kit on worn pack and refill the hotbar / " + user.text("Notice"));
                user.click("Guard");
            }
            case 66, 72, 84, 90 -> user.click("Next");
            case 78 -> user.click("Cargo", 10, false);
            case 96 -> user.click("Cargo", 11, false);
            case 102 -> user.dismiss();
            case 108 -> {
                bar.removeItemStackFromSlot((short) 0);
                check.accept(Containers.move(armor, CHEST, bar, (short) 0, 1) == 1 && ItemStack.isEmpty(armor.getItemStack(CHEST)),
                    "Take off the upgraded pack");
                var shell = bar.getItemStack((short) 0);
                var bag = Pack.read(shell);
                identity = bag.id();
                bag.items().setItemStackForSlot((short) 64, new ItemStack("Ore_Copper", 2), false);
                bar.setItemStackForSlot((short) 0, bag.write(shell), false);
                check.accept(PretendPlayer.placeHeld(user.ref().getReference(),
                    new Vector3i(x(CAMP), y(CAMP), z(CAMP)), RotationTuple.NONE), "Place a loaded upgraded pack");
            }
            case 114 -> {
                oldPort = ItemLookup.find(world, x(CAMP), y(CAMP), z(CAMP), Direction.UP);
                check.accept(oldPort != null && ItemStack.isEmpty(bar.getItemStack((short) 0)), "Only a placed pack exposes a port");
                check.accept(oldPort.extract(5, s -> "Ore_Copper".equals(s.getItemId()), false) == null
                    && oldPort.insert(new ItemStack(Pack.FIELD), true) == 0, "Protect slot 65 and prevent nesting");
                var stack = new ItemStack(TORCH, 2);
                check.accept(oldPort.insert(stack, true) == 2 && oldPort.insert(stack, false) == 2
                    && stack.equals(oldPort.extract(2, s -> TORCH.equals(s.getItemId()), false)), "Pipe in and recover two torches");
                var page = StorePage.open(user.ref(), BlockModule.getBlockEntity(world, x(CAMP), y(CAMP), z(CAMP)));
                check.accept(page != null, "Open placed pack");
                user.open(page);
            }
            case 120 -> user.click("Lift");
            case 126 -> {
                check.accept(!oldPort.canInsert() && oldPort.extract(1, s -> true, false) == null,
                    "Lift closes retained pipe handles / " + user.text("Notice"));
                var actor = user.ref().getReference();
                var pockets = actor.getStore().getComponent(actor, InventoryComponent.Storage.getComponentType()).getInventory();
                var slot = findPack(pockets);
                check.accept(slot != null && identity.equals(Pack.read(slot.get()).id()), "One owner after lifting");
                var safe = ItemLookup.find(world, x(SAFE), y(SAFE), z(SAFE), Direction.SOUTH);
                check.accept(Containers.move(pockets, slot.index(), safe, 1) == 1 && findPack(pockets) == null,
                    "Store exactly one lifted pack");
                verifyContents();
            }
            case 132 -> {
                bar.setItemStackForSlot((short) 0, new ItemStack(Pack.FIELD), false);
                check.accept(PretendPlayer.placeHeld(user.ref().getReference(),
                    new Vector3i(x(CAMP), y(CAMP), z(CAMP)), RotationTuple.NONE), "Place a second pack");
            }
            case 138 -> {
                var port = ItemLookup.find(world, x(CAMP), y(CAMP), z(CAMP), Direction.SOUTH);
                check.accept(!oldPort.canInsert() && port.insert(new ItemStack(TORCH, 7), false) == 7, "New independent pack");
                var drops = new ArrayList<ItemStack>();
                check.accept(ScatterOnBreak.collect(world, CAMP, () -> Blocks.place(world, x(CAMP), y(CAMP), z(CAMP),
                    "air", Direction.UP), drops::add) && drops.size() == 1
                    && Pack.read(drops.getFirst()).items().getItemStack((short) 0).getQuantity() == 7,
                    "Breaking drops one intact pack");
                bar.setItemStackForSlot((short) 0, drops.getFirst(), false);
                check.accept(PretendPlayer.placeHeld(user.ref().getReference(),
                    new Vector3i(x(CAMP), y(CAMP), z(CAMP)), RotationTuple.NONE), "Re-place the dropped pack");
            }
            case 144 -> verifyPlacedPack();
        }
    }

    private static com.hytaleinfinite.stowage.ReturnTrip.Slot findPack(ItemContainer inventory) {
        for (short i = 0; i < inventory.getCapacity(); i++) {
            var item = inventory.getItemStack(i);
            if (!ItemStack.isEmpty(item) && item.getItemId().equals("Stowage_Adamantite_Pack"))
                return new com.hytaleinfinite.stowage.ReturnTrip.Slot(inventory, i);
        }
        return null;
    }

    void verify() {
        catalogue(false);
        verifyContents();
        verifyPlacedPack();
    }

    private void verifyPlacedPack() {
        var placed = ItemLookup.find(world, x(CAMP), y(CAMP), z(CAMP), Direction.SOUTH);
        check.accept(placed != null && new ItemStack(TORCH, 7).equals(placed.extract(100, s -> true, true)),
            "The re-placed Field Pack still contains exactly seven torches");
    }

    private void verifyContents() {
        check.accept(port(TOP).amount() == 18_750 && port(BASE).capacity() == 24_000,
            "Column keeps its measured volume");
        var ports = drawers();
        check.accept(ports.size() == 4 && ports.get(0).amount() == 700 && ports.get(1).amount() == 0
            && ports.get(2).amount() == 8000 && ports.get(3).amount() == 0 && ports.get(3).insert("Water", 1, true) == 1
            && ports.get(3).insert("Lava", 1, true) == 0, "Distinct liquid types and empty lock survive");
        var reading = SignalReadings.read(world, x(DRAWER), y(DRAWER), z(DRAWER), SignalReadings.Kind.FLUID);
        check.accept(reading != null && reading.amount() == 8700 && reading.capacity() == 32_000,
            "Combined drawer fill signal");
        var safe = ItemLookup.find(world, x(SAFE), y(SAFE), z(SAFE), Direction.SOUTH);
        var bag = Pack.read(safe.extract(1, s -> "Stowage_Adamantite_Pack".equals(s.getItemId()), true));
        check.accept(bag != null && bag.fitted(Pack.REFILL) && bag.protectedSlot(64) && !bag.protectedSlot(0)
            && bag.protectedSlot(119) && bag.items().getItemStack((short) 0).getQuantity() == 6
            && new ItemStack("Ore_Copper", 2).equals(bag.items().getItemStack((short) 64)),
            "Slot 65 and 120 remain independent. Six torches still packed.");
    }
}
