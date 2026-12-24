package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Doff a named pack, refuel through the normal station socket, then put it back on without closing. */
record ChargeEquipmentTests(SelfTest test, World world, int x, int y, int z) {
    private static ItemContainer stash(ItemContainer inventory) {
        var saved = new SimpleItemContainer(inventory.getCapacity());
        Containers.copy(inventory, saved);
        inventory.clear();
        return saved;
    }

    private boolean contact(MachinePermissions.Contact c) {
        return c.world() == world && c.x() == x && c.y() == y && c.z() == z && c.kind() == MachinePermissions.Kind.USE;
    }

    void run(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var visit = new StorageScreenTests.Visit(player, () -> new ChargeSocketTests(test, world, x, y, z).run(player, then));
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        var hand = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
        var utility = hand.getInventory();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
        var savedArmor = stash(armor);
        var savedUtility = stash(utility);
        byte selected = hand.getActiveSlot();
        hand.setActiveSlot((byte) 1, ref, store);
        var pack = Equipment.fuelled(PackExchangeTests.pack(Equipment.PULSE, 725), 3999);
        var helmet = PackExchangeTests.labelled(new ItemStack(Equipment.HELMET.id()));
        var gloves = PackExchangeTests.labelled(new ItemStack(Equipment.GLOVES.id()));
        var greaves = PackExchangeTests.labelled(new ItemStack(Equipment.GREAVES.id()));
        var boots = PackExchangeTests.labelled(new ItemStack(Equipment.RUNNERS.id()));
        var grip = new ItemStack(WorkshopKit.GRIP);
        var second = new ItemStack(Equipment.VECTOR.id());
        var stick = new ItemStack("Ingredient_Stick");
        short chest = SuitMode.slot(Equipment.PULSE);
        armor.setItemStackForSlot(chest, pack);
        visit.give(10, helmet);
        visit.give(11, gloves);
        visit.give(12, boots);
        visit.give(13, second);
        visit.give(14, stick);
        bar.setItemStackForSlot((short) 5, grip);
        test.place(x, y, z, ChargeStations.ID, UP);
        test.later(4, () -> {
            var station = ChargeStations.at(world, x, y, z);
            test.expect(station != null && station.inlet().insert("Turbofuel", 1, false) == 1
                    && visit.open(world, ChargeStations.ID, new Vector3i(x, y, z)),
                "open the Charge Station with a nearly fuelled pack equipped");
        });
        test.later(10, () -> player.click("ChestGear", 0, false));
        test.later(16, () -> {
            test.expect(pack.equals(armor.getItemStack(chest)) && visit.count(pack.getItemId()) == 0,
                "a hidden gear click cannot strip equipment");
            player.click("Wear");
        });
        test.later(22, () -> {
            test.expect(player.seen().contains("#Equipment") && !player.seen().contains("#TopSide")
                    && player.slots("ChestGear").equals(List.of("1 " + pack.getItemId())),
                "Gear shows the actual equipped pack in place of side controls");
            player.click("ChestGear", 0, false);
        });
        test.later(28, () -> {
            test.expect(ItemStack.isEmpty(armor.getItemStack(chest)) && visit.count(pack.getItemId()) == 1,
                "the chest slot returns exactly one pack to inventory");
            player.click("Wear");
            player.click("Storage", 13, false);
        });
        test.later(34, () -> {
            test.expect(!player.seen().contains("#Equipment") && player.seen().contains("#TopSide")
                    && ItemStack.isEmpty(ChargeStations.at(world, x, y, z).input().getItemStack((short) 0))
                    && visit.deposit(pack.getItemId()),
                "Charge restores the side controls and rejects inventory clicks sent before the view changed");
        });
        test.later(42, () -> {
            var station = ChargeStations.at(world, x, y, z);
            var result = station.output().getItemStack((short) 0);
            test.expect(PackExchangeTests.named(result) && Equipment.fuel(result) == 4000 && Equipment.energy(result) == 725
                    && station.inlet().amount() == 0, "the socket spends exactly one mB and preserves the pack label and charge");
            player.click("Output", 0, false);
        });
        test.later(48, () -> player.click("Wear"));
        test.later(54, () -> {
            test.expect(visit.deposit(pack.getItemId()), "use the serviced pack from inventory in Gear");
            for (int i = 10; i <= 12; i++) player.click("Storage", i, false);
            player.click("Hotbar", 5, true);
        });
        test.later(60, () -> {
            var worn = armor.getItemStack(chest);
            test.expect(player.hasPage() && PackExchangeTests.named(worn) && Equipment.fuel(worn) == 4000
                    && Equipment.energy(worn) == 725 && SuitMode.of(worn) == SuitMode.of(pack)
                    && helmet.equals(armor.getItemStack(SuitMode.slot(Equipment.HELMET)))
                    && gloves.equals(armor.getItemStack(SuitMode.slot(Equipment.GLOVES)))
                    && boots.equals(armor.getItemStack(SuitMode.slot(Equipment.RUNNERS)))
                    && visit.count(pack.getItemId()) == 0 && Containers.stacks(armor).size() == 4,
                "all four armor positions equip through the open station without losing mode, charge, fuel or metadata");
            test.expect(hand.getActiveSlot() == 1 && grip.equals(utility.getItemStack((short) 1))
                    && ItemStack.isEmpty(utility.getItemStack((short) 0)) && visit.count(WorkshopKit.GRIP) == 0,
                "hotbar equipment uses the selected utility position only");
            player.click("Storage", 13, false);
            player.click("Storage", 14, false);
            player.click("ChestGear", 500, false);
            player.click("Offhand", 0, false);
        });
        test.later(66, () -> {
            test.expect(visit.count(second.getItemId()) == 1 && visit.count(stick.getItemId()) == 1
                    && Equipment.of(armor.getItemStack(chest)) == Equipment.PULSE
                    && Containers.stacks(utility).isEmpty() && visit.count(WorkshopKit.GRIP) == 1
                    && Containers.stacks(ChargeStations.at(world, x, y, z).input()).isEmpty()
                    && Containers.stacks(ChargeStations.at(world, x, y, z).output()).isEmpty(),
                "occupied positions, invalid indices and non-equipment leave both inventories intact");
            player.click("HeadGear", 0, false);
            player.click("HandGear", 0, false);
            player.click("LegGear", 0, false);
        });
        test.later(72, () -> {
            test.expect(Containers.stacks(armor).size() == 1 && visit.count(helmet.getItemId()) == 1
                    && visit.count(gloves.getItemId()) == 1 && visit.count(boots.getItemId()) == 1,
                "each remaining armor position withdraws to pockets without disturbing the chest");
            var registration = MachinePermissions.register(c -> {
                if (contact(c)) visit.give(14, greaves);
                return MachinePermissions.Decision.PASS;
            });
            player.click("Storage", 14, false);
            test.later(4, registration::close);
        });
        test.later(78, () -> {
            test.expect(visit.count(Equipment.GREAVES.id()) == 1 && Containers.stacks(armor).size() == 1,
                "an inventory replacement during approval cannot equip an unseen item");
            hand.setActiveSlot((byte) -1, ref, store);
            // A fresh meter between the preview and click must leave a player's label alone.
            Equipment.updateMeters(InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING));
            player.click("Storage", 14, true);
        });
        test.later(84, () -> {
            test.expect(Containers.stacks(armor).size() == 2 && greaves.equals(armor.getItemStack(SuitMode.slot(Equipment.GREAVES)))
                    && visit.deposit(WorkshopKit.GRIP),
                "a fresh view can equip the replacement and offer the grip again");
        });
        test.later(90, () -> {
            test.expect(hand.getActiveSlot() == 0 && grip.equals(utility.getItemStack((short) 0)),
                "an unselected offhand activates its first position on a successful equip");
            utility.setItemStackForSlot((short) 1, grip);
            var change = MachinePermissions.register(c -> {
                if (contact(c)) hand.setActiveSlot((byte) 1, ref, store);
                return MachinePermissions.Decision.PASS;
            });
            player.click("Offhand", 0, false);
            test.later(4, change::close);
        });
        test.later(96, () -> {
            test.expect(hand.getActiveSlot() == 1 && Containers.stacks(utility).size() == 2 && visit.count(WorkshopKit.GRIP) == 0,
                "changing the selected utility during approval cannot redirect a pending removal");
            var pockets = InventoryComponent.getCombined(store, ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            var saved = stash(pockets);
            for (short i = 0; i < pockets.getCapacity(); i++) pockets.setItemStackForSlot(i, stick, false);
            player.click("ChestGear", 0, false);
            test.later(4, () -> {
                test.expect(Equipment.of(armor.getItemStack(chest)) == Equipment.PULSE && visit.count(pack.getItemId()) == 0,
                    "a full inventory cannot duplicate or drop a worn pack");
                pockets.clear();
                Containers.copy(saved, pockets);
            });
        });
        test.later(104, () -> {
            player.stand(x + 25, y + 1, z + .5);
            player.click("ChestGear", 0, false);
        });
        test.later(110, () -> {
            test.expect(Equipment.of(armor.getItemStack(chest)) == Equipment.PULSE,
                "a distant player cannot use station equipment controls");
            player.stand(x + .5, y + 2, z + .5);
            var deny = MachinePermissions.register(c -> contact(c) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            player.click("ChestGear", 0, false);
            test.later(4, deny::close);
        });
        test.later(116, () -> {
            test.expect(!player.hasPage() && Equipment.of(armor.getItemStack(chest)) == Equipment.PULSE,
                "a changed station claim closes Gear and keeps the player's pack equipped");
            test.expect(visit.open(world, ChargeStations.ID, new Vector3i(x, y, z)), "reopen the permitted station");
        });
        test.later(122, () -> player.click("Wear"));
        test.later(128, () -> {
            var station = ChargeStations.at(world, x, y, z);
            var remount = MachinePermissions.register(c -> {
                if (contact(c)) {
                    test.place(x, y, z, "air", UP);
                    test.place(x, y, z, ChargeStations.ID, UP);
                }
                return MachinePermissions.Decision.PASS;
            });
            player.click("ChestGear", 0, false);
            test.later(4, () -> {
                remount.close();
                test.expect(!player.hasPage() && Equipment.of(armor.getItemStack(chest)) == Equipment.PULSE
                        && ChargeStations.at(world, x, y, z) != station,
                    "replacing the station during approval cancels the old page's action");
            });
        });
        test.later(134, () -> {
            armor.clear();
            utility.clear();
            Containers.copy(savedArmor, armor);
            Containers.copy(savedUtility, utility);
            hand.setActiveSlot(selected, ref, store);
            test.place(x, y, z, "air", UP);
            visit.finish();
        });
    }
}
