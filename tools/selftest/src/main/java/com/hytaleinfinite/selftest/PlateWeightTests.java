package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** A weighted plate counts whatever lies on it once, however large the stack. Counting every item is a setting. */
final class PlateWeightTests {
    private static final String LIGHT = "Signals_Light_Weighted_Pressure_Plate", HEAVY = "Signals_Heavy_Weighted_Pressure_Plate",
        STONE = "Rock_Stone", DIRT = "Soil_Dirt";
    /** Different items, as equal ones that touch turn into one stack. */
    private static final List<String> THINGS = List.of(STONE, DIRT, "Ingredient_Stick", "Ingredient_Bar_Iron", "Ingredient_Bar_Copper",
        "Furniture_Crude_Torch", "Signals_Lever", "Signals_Wire", "Signals_Torch", "Signals_Lamp", "Signals_Repeater");
    /** Presses of F that reach the setting for every item in a stack. */
    private static final int EACH = 4;

    private record Case(String what, String plate, int presses, String sample, int stacks, int size, int due) {}

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Case> cases = List.of(
        new Case("a stack of twenty", LIGHT, 0, null, 1, 20, 1),
        new Case("three stacks of twenty", LIGHT, 0, null, 3, 20, 3),
        new Case("eleven single items", LIGHT, 0, null, 11, 1, 11),
        new Case("a stack of a hundred", HEAVY, 0, null, 1, 100, 1),
        new Case("ten single items", HEAVY, 0, null, 10, 1, 1),
        new Case("eleven single items", HEAVY, 0, null, 11, 1, 2),
        new Case("two stacks with one kind chosen", LIGHT, 0, DIRT, 2, 5, 1),
        new Case("a stack of seven, counting every item", LIGHT, EACH, null, 1, 7, 7),
        new Case("a stack of twenty, counting every item", LIGHT, EACH, null, 1, 20, 15),
        new Case("a stack of eleven, counting every item", HEAVY, EACH, null, 1, 11, 2),
        new Case("two stacks of five, counting every item of one kind", LIGHT, EACH, DIRT, 2, 5, 5));

    PlateWeightTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private int x(int n) { return x + 3 + n % 4 * 7; }
    private int z(int n) { return z + 3 + n / 4 * 7; }

    int schedule() {
        test.step(4, () -> {
            for (int n = 0; n < cases.size(); n++) {
                var c = cases.get(n);
                for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) test.place(x(n) + i, y - 1, z(n) + k, STONE, UP);
                test.place(x(n), y, z(n), c.plate, UP);
            }
        });
        test.step(10, () -> {
            for (int n = 0; n < cases.size(); n++) {
                var c = cases.get(n);
                long pos = BlockPos.pack(x(n), y, z(n));
                for (int i = 0; i < c.presses; i++) SensorInteraction.configure(world, pos, null, false);
                if (c.sample != null) SensorInteraction.configure(world, pos, new ItemStack(c.sample, 1), false);
                for (int i = 0; i < c.stacks; i++) {
                    DroppedItems.drop(world, x(n) + .5, y + .3 + .05 * i, z(n) + .5, new ItemStack(THINGS.get(i), c.size));
                }
            }
        });
        test.step(50, () -> {
            for (int n = 0; n < cases.size(); n++) {
                var c = cases.get(n);
                int level = SignalNetwork.of(world).strength(x(n), y, z(n));
                test.expect(level == c.due, c.what + " on the " + (c.plate.equals(LIGHT) ? "light" : "heavy") + " plate gives " + c.due + ", got " + level);
            }
            var store = world.getEntityStore().getStore();
            for (var drop : new ArrayList<>(DroppedItems.within(world, new Vector3d(x, y - 1, z), new Vector3d(x + 30, y + 3, z + 30)))) {
                store.removeEntity(drop, RemoveReason.REMOVE);
            }
        });
        return 52;
    }
}
