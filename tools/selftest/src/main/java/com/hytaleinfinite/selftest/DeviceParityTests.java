package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.Tube;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** What a builder expects of hoppers and the other parts that act on the world, in every direction. */
final class DeviceParityTests {
    private static final String HOPPER = "Signals_Hopper";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String POWER = "Signals_Constant";
    private static final String STICK = "Ingredient_Stick";
    private static final Direction[] TURNS = {EAST, SOUTH, WEST, NORTH};

    private final SelfTest test;
    private final World world;
    private final int x, z;

    DeviceParityTests(SelfTest test, World world, int x, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.z = z;
    }

    int schedule() {
        return hoppers();
    }

    /** Sixteen rigs to a layer, each kind once in every direction. */
    private List<Rig> rigs(int kind, int y, int rise) {
        var rigs = new ArrayList<Rig>();
        for (int n = 0; n < 4; n++) {
            rigs.add(new Rig(test, world, x + 4 + n * 8, y + kind / 4 * rise, z + 4 + kind % 4 * 8, TURNS[n]));
        }
        return rigs;
    }

    // --- Hoppers --------------------------------------------------------------------------------

    private int stored(Rig rig, int a, int h, int l) {
        var tube = Tube.at(world, rig.x(a, l), rig.oy + h, rig.z(a, l));
        if (tube != null) return tube.contents().stream().mapToInt(ItemStack::getQuantity).sum();
        var port = ItemLookup.find(world, rig.x(a, l), rig.oy + h, rig.z(a, l), null);
        ItemStack found = port == null ? null : port.extract(99, s -> true, true);
        return found == null ? 0 : found.getQuantity();
    }

    private void supply(Rig rig, int a, int h, int l, int count) {
        var port = ItemLookup.find(world, rig.x(a, l), rig.oy + h, rig.z(a, l), null);
        if (port == null || port.insert(new ItemStack(STICK, count), false) != count) test.fail("could not stock " + rig.where(a, h, l));
    }

    private int hoppers() {
        List<List<Rig>> all = new ArrayList<>();
        for (int k = 0; k < 9; k++) all.add(rigs(k, 206, 8));
        boolean[][] seen = new boolean[4][2];
        test.step(4, () -> {
            for (var rig : all.get(0)) {
                rig.put(0, 1, 0, CHEST);
                rig.put(1, 0, 0, CHEST);
                supply(rig, 0, 1, 0, 3);
                rig.put(0, 0, 0, HOPPER, WEST);
            }
            for (var rig : all.get(1)) {
                rig.put(1, 0, 0, CHEST);
                rig.put(0, 0, 0, HOPPER, WEST);
                Vector3d at = rig.middle(0, 1.3, 0);
                DroppedItems.drop(world, at.x, at.y, at.z, new ItemStack(STICK, 2));
            }
            for (var rig : all.get(2)) {
                rig.put(1, -1, 0, CHEST);
                rig.put(1, 0, 0, HOPPER);
                rig.put(0, 0, 0, HOPPER, WEST);
                supply(rig, 0, 0, 0, 2);
            }
            for (var rig : all.get(3)) {
                rig.put(0, 1, 0, "Signals_Dropper", EAST);
                supply(rig, 0, 1, 0, 2);
            }
            for (var rig : all.get(4)) {
                // Facing open air, it keeps its items until the lock closes.
                rig.put(0, 1, 0, HOPPER, WEST);
                supply(rig, 0, 1, 0, 2);
                rig.put(0, 1, 1, POWER);
            }
            for (var rig : all.get(5)) {
                rig.aim(0, 1, 0, "Signals_Utility_Dispenser", EAST);
                supply(rig, 0, 1, 0, 2);
            }
            for (int k = 3; k <= 5; k += 2) {
                for (var rig : all.get(k)) {
                    rig.put(0, -1, 0, CHEST);
                    rig.put(0, 0, 0, HOPPER);
                }
            }
            for (var rig : all.get(6)) {
                rig.put(0, 0, 0, HOPPER, WEST);
                rig.put(1, 0, 0, HOPPER, EAST);
                supply(rig, 0, 0, 0, 1);
            }
            for (var rig : all.get(7)) {
                rig.put(2, 0, 0, POWER);
                rig.put(1, -1, 0, CHEST);
                rig.put(1, 0, 0, HOPPER);
            }
            for (var rig : all.get(8)) {
                rig.put(0, 0, 1, POWER);
                rig.put(1, 0, 0, CHEST);
                rig.put(0, 0, 0, HOPPER, WEST);
            }
        });
        // Once the locks have closed.
        test.step(10, () -> {
            for (var rig : all.get(4)) {
                test.expect(Tube.at(world, rig.x(0, 0), rig.oy + 1, rig.z(0, 0)).powered(), "lock the upper hopper facing " + rig.front);
                rig.put(0, -1, 0, CHEST);
                rig.put(0, 0, 0, HOPPER);
            }
            for (var rig : all.get(7)) {
                rig.put(0, 0, 0, HOPPER, WEST);
                supply(rig, 0, 0, 0, 2);
            }
            for (var rig : all.get(8)) {
                rig.put(0, 1, 0, CHEST);
                supply(rig, 0, 1, 0, 2);
            }
        });
        for (int tick = 5; tick < 100; tick++) {
            test.step(tick, () -> {
                for (int n = 0; n < 4; n++) for (int a = 0; a < 2; a++) seen[n][a] |= stored(all.get(6).get(n), a, 0, 0) == 1;
            });
        }
        test.step(100, () -> {
            count(all.get(0), 1, 0, 3, "a sideways hopper empties the chest above it");
            count(all.get(1), 1, 0, 2, "a sideways hopper catches loose items above it");
            count(all.get(2), 1, -1, 2, "a hopper feeds the side of another hopper");
            count(all.get(3), 0, -1, 2, "a hopper empties the dropper above it");
            count(all.get(4), 0, -1, 2, "a hopper empties the locked hopper above it");
            count(all.get(5), 0, -1, 2, "a hopper empties the dispenser above it");
            int swaps = 0;
            for (int n = 0; n < 4; n++) if (seen[n][0] && seen[n][1] && stored(all.get(6).get(n), 0, 0, 0) + stored(all.get(6).get(n), 1, 0, 0) == 1) swaps++;
            test.expect(swaps == 4, "two hoppers facing each other pass one item back and forth, " + swaps + " of 4");
            count(all.get(7), 1, 0, 2, "a locked hopper still takes what another hopper gives it");
            count(all.get(7), 1, -1, 0, "a locked hopper passes nothing on");
            count(all.get(8), 0, 1, 2, "a locked hopper leaves the chest above it alone");
        });
        return 101;
    }

    private void count(List<Rig> rigs, int a, int h, int due, String what) {
        var found = new ArrayList<Integer>();
        for (var rig : rigs) found.add(stored(rig, a, h, 0));
        test.expect(found.stream().allMatch(n -> n == due), what + ", " + found + " of " + due);
    }
}
