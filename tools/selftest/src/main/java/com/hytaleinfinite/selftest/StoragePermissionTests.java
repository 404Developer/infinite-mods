package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.circuitry.equipment.ChargeStation;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.storage.BulkStore;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Protect the direct block actions independently of menu and pipe access. */
record StoragePermissionTests(SelfTest test, World world, int x, int y, int z) {
    private static final String[] HOSTS = {PortableTank.SMALL, FluidTank.BLOCK, ChargeStations.ID, PortableTank.LARGE};
    private static final ItemStack WATER = new ItemStack(FluidContainers.WATER);
    private static final ItemStack EMPTY = new ItemStack(FluidContainers.EMPTY);

    private ChargeStation station() { return ChargeStations.at(world, x, y, z); }

    private boolean target(MachinePermissions.Contact contact, int px) {
        return contact.world() == world && contact.x() == px && contact.y() == y && contact.z() == z
            && contact.kind() == MachinePermissions.Kind.USE;
    }

    void run(PretendPlayer player, Runnable then) {
        var visit = new StorageScreenTests.Visit(player, then);
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var before = motion.getMovementStates();
        var previous = bar.getActiveSlot();
        if (previous < 0) bar.setActiveSlot((byte) 0, ref, store);
        player.stand(x + .5, y + 2, z + .5);
        for (int i = 0; i < HOSTS.length; i++) test.place(x - 2 + i, y, z, HOSTS[i], UP);
        test.place(x + 2, y, z, BulkStore.SMALL, UP);
        test.later(5, () -> {
            for (int i = 0; i < HOSTS.length; i++) hand(player, bar, x - 2 + i, HOSTS[i]);
            var stick = new ItemStack("Ingredient_Stick", 3);
            bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), stick);
            try (var denied = MachinePermissions.register(c -> target(c, x + 2) ? Decision.DENY : Decision.PASS)) {
                test.expect(!StorageUse.use(world, ref, new Vector3i(x + 2, y, z), false)
                    && BulkStore.at(world, x + 2, y, z).count() == 0
                    && stick.equals(bar.getInventory().getItemStack(bar.getActiveSlot())), "a denied bulk hand cannot deposit");
            }
        });
        test.later(10, () -> pad(player, bar, motion));
        test.later(54, () -> {
            player.stand(x + .5, y + 2, z + .5);
            motion.setMovementStates(before);
            if (previous >= 0) bar.setActiveSlot(previous, ref, store);
            for (int dx = -2; dx <= 2; dx++) test.place(x + dx, y, z, "air", UP);
            visit.finish();
        });
    }

    private void hand(PretendPlayer player, InventoryComponent.Hotbar bar, int px, String id) {
        var ref = player.ref().getReference();
        var pos = new Vector3i(px, y, z);
        var slot = bar.getActiveSlot();
        var items = bar.getInventory();
        var use = new BareControlTests(test, world, player, bar, slot, pos);
        var port = FluidLookup.find(world, px, y, z, UP);
        boolean[] checked = {false};
        items.setItemStackForSlot(slot, WATER);
        try (var veto = MachinePermissions.register(c -> {
            if (!target(c, px)) return Decision.PASS;
            checked[0] = player.ref().getUuid().equals(c.builder()) && WATER.equals(c.hand()) && id.equals(c.action())
                && !StorageUse.use(world, ref, pos, false);
            return Decision.DENY;
        })) {
            test.expect(!StorageUse.use(world, ref, pos, false) && checked[0] && port.amount() == 0 && WATER.equals(items.getItemStack(slot)),
                id + " rejects denied and recursive paid deposits");
        }
        if (port.amount() > 0) port.extract("Water", port.amount(), false);
        items.setItemStackForSlot(slot, WATER);
        test.expect(use.use() && port.amount() == 1000 && EMPTY.equals(items.getItemStack(slot)),
            id + " accepts a permitted canister exactly once");
        try (var veto = MachinePermissions.register(c -> target(c, px) ? Decision.DENY : Decision.PASS)) {
            test.expect(!StorageUse.use(world, ref, pos, false) && port.amount() == 1000 && EMPTY.equals(items.getItemStack(slot)),
                id + " a denied pickup cannot withdraw existing stock");
        }
        if (port.amount() == 0) port.insert("Water", 1000, false);
        items.setItemStackForSlot(slot, EMPTY);
        test.expect(StorageUse.use(world, ref, pos, false) && port.amount() == 0 && WATER.equals(items.getItemStack(slot)),
            id + " returns the paid canister");
        try (var changed = MachinePermissions.register(c -> {
            if (target(c, px)) port.insert("Water", 1, false);
            return Decision.PASS;
        })) {
            test.expect(!StorageUse.use(world, ref, pos, false) && port.amount() == 1 && WATER.equals(items.getItemStack(slot)),
                id + " a policy changing the stock cancels the pending deposit");
        }
        port.extract("Water", port.amount(), false);
        items.setItemStackForSlot(slot, WATER);
        try (var changed = MachinePermissions.register(c -> {
            if (target(c, px)) items.setItemStackForSlot(slot, EMPTY);
            return Decision.PASS;
        })) {
            test.expect(!StorageUse.use(world, ref, pos, false) && port.amount() == 0 && EMPTY.equals(items.getItemStack(slot)),
                id + " rejects a swapped hand after authorization");
        }
        items.setItemStackForSlot(slot, WATER);
        var owner = BlockModule.getBlockEntity(world, px, y, z);
        try (var changed = MachinePermissions.register(c -> {
            if (target(c, px)) {
                test.place(px, y, z, "air", UP);
                test.place(px, y, z, id, UP);
            }
            return Decision.ALLOW;
        })) {
            test.expect(!StorageUse.use(world, ref, pos, false) && owner != BlockModule.getBlockEntity(world, px, y, z)
                && WATER.equals(items.getItemStack(slot)), id + " a same-kind replacement invalidates the pending hand transfer");
        }
    }

    private void pad(PretendPlayer player, InventoryComponent.Hotbar bar, MovementStatesComponent motion) {
        var grounded = new MovementStates();
        grounded.onGround = true;
        motion.setMovementStates(grounded);
        var slot = bar.getActiveSlot();
        var items = bar.getInventory();
        items.setItemStackForSlot(slot, new ItemStack(Equipment.DRILL.id()));
        station().setEnergy(6000);
        player.stand(x + .5, y + .5, z + .5);
        var checked = new boolean[5];
        int start = (int) world.getTick();
        var gate = MachinePermissions.register(c -> {
            if (!target(c, x)) return Decision.PASS;
            int age = (int) world.getTick() - start;
            if (age < 5) {
                checked[0] = player.ref().getUuid().equals(c.builder())
                    && !StorageUse.use(world, player.ref().getReference(), new Vector3i(x, y, z), false);
                return Decision.DENY;
            }
            if (age < 10) {
                checked[1] = true;
                items.setItemStackForSlot(slot, new ItemStack(Equipment.FORESTRY.id()));
            } else if (age < 15) {
                checked[2] = true;
                player.stand(x + 1.5, y + 2, z + .5);
            } else if (age < 21 && !checked[3]) {
                checked[3] = true;
                test.place(x, y, z + 1, "Signals_Constant", UP);
            } else if (age >= 33 && !checked[4]) {
                checked[4] = true;
                test.place(x, y, z, "air", UP);
                test.place(x, y, z, ChargeStations.ID, UP);
            }
            return Decision.ALLOW;
        });
        test.later(4, () -> test.expect(checked[0] && station().getAmount() == 6000
            && Equipment.energy(items.getItemStack(slot)) == 0, "a denied player on the pad receives no energy"));
        test.later(9, () -> test.expect(checked[1] && station().getAmount() == 6000
            && Equipment.energy(items.getItemStack(slot)) == 0, "a policy cannot redirect charging into a replacement tool"));
        test.later(14, () -> test.expect(checked[2] && station().getAmount() == 6000
            && Equipment.energy(items.getItemStack(slot)) == 0, "the pad rechecks the player's feet after authorization"));
        test.later(16, () -> player.stand(x + .5, y + .5, z + .5));
        test.later(21, () -> {
            test.expect(checked[3] && station().getAmount() == 6000 && Equipment.energy(items.getItemStack(slot)) == 0,
                "a pause signal fitted by the claim callback cancels this tick's payment");
            test.place(x, y, z + 1, "air", UP);
        });
        test.later(30, () -> {
            long got = Equipment.energy(items.getItemStack(slot));
            test.expect(got > 0 && station().getAmount() == 6000 - got, "authorized pad delivery debits just the gained energy");
            var old = station();
            old.setEnergy(5000);
            items.setItemStackForSlot(slot, new ItemStack(Equipment.DRILL.id()));
            player.stand(x + .5, y + 2, z + .5);
            test.later(4, () -> player.stand(x + .5, y + .5, z + .5));
            test.later(9, () -> {
                gate.close();
                test.expect(checked[4] && old != station() && old.getAmount() == 5000
                    && Equipment.energy(items.getItemStack(slot)) == 0, "a remount during authorization cannot spend detached stock");
            });
        });
    }
}
