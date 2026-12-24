package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.mining.QuarryWork.Action;
import java.util.Collections;
import org.joml.Vector3i;

/** Pay for a full second of repeated Hunter pulses with live Speed fittings and a real chest slot. */
record HunterChargeTests(SelfTest test, World world, int x, int y, int z, PretendPlayer owner) {
    private static final String SPEED = "Circuitry_Speed_Module";
    private static final short CHEST = (short) ItemArmorSlot.Chest.getValue();

    void run(Runnable done) {
        stand();
        var old = armor().getItemStack(CHEST);
        Runnable restore = () -> {
            armor().setItemStackForSlot(CHEST, old, false);
            done.run();
        };
        Runnable limited = () -> trial(18, Equipment.PULSE, 1024, 20, 40_960, restore);
        Runnable fast = () -> trial(18, Equipment.PACK, 2048, 20, 40_960, limited);
        Runnable spliced = () -> trial(2, Equipment.PACK, 1024, 8, 8192, fast);
        trial(0, Equipment.PACK, 1024, 8, 8192, spliced);
    }

    private void stand() { owner.stand(x + .5, y + 1, z - 1.5); }

    private ItemContainer armor() {
        var ref = owner.ref().getReference();
        return ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
    }

    private void trial(int heart, Equipment gear, int pulse, int rate, long advertised, Runnable done) {
        String label = (heart == 0 ? "two Speed fittings" : heart + " Speed in a Heart") + " with " + gear;
        if (heart == 0) {
            test.expect(Blocks.place(world, x - 1, y, z + 1, SPEED, ModulePlacement.rotation(Direction.EAST))
                && Blocks.place(world, x + 1, y, z + 1, SPEED, ModulePlacement.rotation(Direction.WEST)), label);
        } else {
            var stack = new ItemStack("Circuitry_Heart_Module").withMetadata("CircuitryFittings", Codec.STRING,
                String.join(",", Collections.nCopies(heart, SPEED)) + (heart >= 18 ? ",Circuitry_Capacitor" : ""));
            test.expect(owner.place(stack, new Vector3i(x - 1, y, z + 1), ModulePlacement.rotation(Direction.EAST)), label);
        }
        test.later(6, () -> {
            long total = (long) (1 + rate) * pulse;
            long before = gear.capacity() - total - 73;
            armor().setItemStackForSlot(CHEST, Equipment.charged(new ItemStack(gear.id()), before), false);
            var laser = MiningMachines.at(world, x, y, z);
            laser.setEnergy(total + 99);
            test.expect(Inspector.inspect(world, x, y, z).stream().anyMatch(l -> l.contains(Format.number(advertised) + " E/s")),
                "the Hunter probe shows the recharge ceiling for " + label);
            test.expect(QuarryWork.configure(world, x, y, z, owner.ref(), Action.START), "authorize " + label);
            owner.stand(x + .5, y + .5, z + 6.5);
            test.when(() -> worn() > before, 90, () -> {
                test.expect(worn() == before + pulse && laser.getAmount() == total + 99 - pulse,
                    "the first pulse respects item limits for " + label + ", received " + (worn() - before));
                test.later(world.getTps(), () -> {
                    test.expect(worn() == before + total && laser.getAmount() == 99,
                        label + " accepts another " + (total - pulse) + " E in one second, received " + (worn() - before - pulse));
                    long[] observed = {-1, -1};
                    var pause = heart == 0 ? armor().registerChangeEvent(change -> {
                        if (observed[0] != -1 || worn() != gear.capacity()) return;
                        observed[0] = laser.getAmount();
                        if (!QuarryWork.configure(world, x, y, z, owner.ref(), Action.STOP)) return;
                        laser.setEnergy(0);
                        observed[1] = laser.insert(71, false);
                    }) : null;
                    test.later(world.getTps() / 2, () -> {
                        if (pause != null) pause.unregister();
                        long remaining = pause == null ? laser.getAmount() : observed[0];
                        test.expect(worn() == gear.capacity() && remaining == 26,
                            label + " accepts exactly the last 73 E and leaves the surplus, got " + remaining);
                        if (pause != null) {
                            test.expect(!laser.running() && !laser.working() && observed[1] == 71 && laser.getAmount() == 71,
                                "an armour listener can stop the Hunter and deposit 71 fresh E, got "
                                    + laser.getAmount() + " " + laser.status());
                        }
                        stand();
                        if (laser.running()) QuarryWork.configure(world, x, y, z, owner.ref(), Action.STOP);
                        laser.setEnergy(0);
                        test.place(x - 1, y, z + 1, "air", Direction.UP);
                        if (heart == 0) test.place(x + 1, y, z + 1, "air", Direction.UP);
                        test.later(6, done);
                    });
                });
            });
        });
    }

    private long worn() { return Equipment.energy(armor().getItemStack(CHEST)); }
}
