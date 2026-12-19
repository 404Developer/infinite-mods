package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.handling.HandlingUse;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two claws compete over one stack. Two other paths feed filtered funnels over real chests. */
record BeltArmTests(SelfTest test, World world, int x, int y, int z) {
    private static final String IRON = "Ingredient_Bar_Iron", STICK = "Ingredient_Stick";
    private static final String MOTOR = "Kinetic_Creative_Motor", DEPOT = "Kinetic_Depot";
    private static final String FUNNEL = "Kinetic_Filtered_Funnel", CHEST = "Furniture_Crude_Chest_Small";

    int schedule() {
        new CoveredArmTests(test, world, x, y, z + 22).schedule();
        test.step(2, this::clear);
        test.step(8, this::build);
        test.step(15, this::tune);
        test.step(23, this::send);
        test.step(53, this::openGates);
        test.step(82, this::checkGate);
        test.step(106, this::partial);
        test.step(154, this::done);
        test.step(162, this::arrivals);
        test.step(167, this::abandoned);
        test.step(228, this::released);
        test.step(234, this::clear);
        test.step(241, this::idleLine);
        test.step(248, this::recover);
        test.step(292, this::selectIngredient);
        test.step(355, this::staged);
        test.step(367, () -> KineticSource.set(world, x + 6, y, z + 4, 128));
        test.step(432, () -> test.expect(stock(7, 0, 12, 4) && Belts.things(world, x + 7, y, z + 4).isEmpty(),
            "the motor starts a preloaded stack and delivers it exactly once"));
        test.step(438, this::clear);
        return 440;
    }

    private void clear() {
        for (int i = 3; i <= 26; i++) for (int j = 3; j <= 13; j++) for (int h = 2; h >= -2; h--) {
            Blocks.place(world, x + i, y + h, z + j, "air", UP);
        }
    }

    private void put(int i, int h, int j, String id) { test.place(x + i, y + h, z + j, id, UP); }
    private ItemPort port(int i, int h, int j) { return ItemLookup.find(world, x + i, y + h, z + j, UP); }
    private BeltGate gate(int i, int j) { return BeltGate.at(world, x + i, y, z + j); }
    private HandlingUnit arm(int i) { return HandlingUnit.at(world, x + i, y, z + 7); }
    private ItemStack sample(int n) { return new ItemStack(IRON, n).withMetadata("BeltLot", Codec.INTEGER, 52); }

    private boolean stock(int i, int h, int j, int n) {
        var store = port(i, h, j);
        var stack = store == null ? null : store.extract(99, s -> true, true);
        return store != null && (n == 0 ? ItemStack.isEmpty(stack) : sample(n).equals(stack));
    }

    private void inlet(int i, int j) {
        put(i, -2, j, "Rock_Stone");
        put(i, -1, j, CHEST);
        test.expect(Blocks.place(world, x + i, y, z + j, FUNNEL, GatePlacement.towards(DOWN)),
            "fit a downward funnel above storage " + i + "/" + j);
    }

    private void build() {
        for (int i : new int[]{7, 15}) {
            test.place(x + i, y, z + 4, "Kinetic_Shaft", EAST);
            test.place(x + i, y, z + 11, "Kinetic_Shaft", EAST);
            var plan = BeltBuilder.plan(world, new Vector3i(x + i, y, z + 4), new Vector3i(x + i, y, z + 11));
            if (test.expect(plan.path() != null, "build pickup test line " + i)) BeltBuilder.build(world, plan);
            test.place(x + i - 1, y, z + 4, MOTOR, EAST);
        }
        put(7, 0, 12, CHEST);
        inlet(15, 12);
        inlet(18, 7);
        inlet(25, 12);
        inlet(25, 4);
        put(12, -2, 6, "Rock_Stone");
        put(12, -1, 6, CHEST);
        test.expect(Blocks.place(world, x + 12, y, z + 6, "Kinetic_Funnel", GatePlacement.towards(DOWN)),
            "fit a plain collecting funnel on storage");
        put(25, 1, 12, "Kinetic_Chute");
        put(25, 2, 12, "Kinetic_Item_Vault");
        test.place(x + 17, y, z + 4, MOTOR, EAST);
        put(18, 0, 4, Handling.EJECTOR);
        inlet(22, 5);
        inlet(22, 9);
        for (int i : new int[]{5, 9, 22}) {
            put(i, -1, 7, MOTOR);
            put(i, 0, 7, Handling.ARM);
        }
        put(4, 0, 9, DEPOT);
        put(10, 0, 9, DEPOT);
        put(21, 0, 7, DEPOT);
    }

    private void mark(int i, int bx, int bz, boolean deliver) {
        var wand = new ItemStack(Handling.WAND);
        if (bx != 0) wand = RoutingTools.mark(world, wand, BlockPos.pack(x + bx, y, z + bz));
        HandlingUse.adjust(world, x + i, y, z + 7, wand, deliver, false);
    }

    private void tune() {
        KineticSource.set(world, x + 17, y, z + 4, 256);
        for (var lip : java.util.List.of(gate(18, 7), gate(25, 12), gate(25, 4))) {
            lip.sample(0, new ItemStack(STICK));
            lip.amount(4);
            if (!lip.exact()) lip.toggleExact();
        }
        for (int i : new int[]{7, 15}) KineticSource.set(world, x + i - 1, y, z + 4, 128);
        for (int i : new int[]{5, 9, 22}) {
            KineticSource.set(world, x + i, y - 1, z + 7, 32);
            mark(i, 0, 0, false);
            mark(i, i == 22 ? 21 : 7, 7, false);
            mark(i, i == 22 ? 22 : i == 5 ? 4 : 10, 9, true);
        }
        mark(22, 22, 5, true);
        gate(22, 5).sample(0, new ItemStack(STICK));
        gate(22, 9).sample(0, new ItemStack(IRON));
        var exact = gate(15, 12);
        exact.amount(4);
        exact.toggleExact();
        exact.sample(0, new ItemStack(IRON));
        test.expect(arm(5).pickupCount() == 1 && arm(9).pickupCount() == 1 && arm(22).deliveryCount() == 2,
            "the wand accepts belt pickup and both filtered funnel targets");
    }

    private void send() {
        var supply = BlockMotion.storage(world, BlockPos.pack(x + 25, y + 2, z + 12));
        if (test.expect(supply != null, "inventory above an exact funnel and chute")) {
            supply.setItemStackForSlot((short) 0, sample(2));
            supply.setItemStackForSlot((short) 1, sample(3));
        }
        test.expect(port(18, 0, 4).insert(sample(7), false) == 7, "load a spring aimed into a filtered funnel");
        com.hytaleinfinite.api.item.DroppedItems.drop(world, x + 25.5, y + 1.2, z + 4.5, sample(7));
        var plain = port(12, 0, 6);
        test.expect(plain != null && plain.insert(sample(64), true) == 64 && stock(12, -1, 6, 0)
            && plain.insert(sample(17), false) == 17 && plain.insert(sample(5), false) == 5 && stock(12, -1, 6, 22),
            "plain funnel previews a stack and accepts two deliveries in one tick");
        com.hytaleinfinite.api.item.DroppedItems.drop(world, x + 12.5, y + 1.2, z + 6.5, sample(32));
        com.hytaleinfinite.api.item.DroppedItems.drop(world, x + 12.5, y + 1.2, z + 6.5, new ItemStack(STICK, 9));
        var mouth = port(15, 0, 12);
        test.expect(mouth != null && mouth.insert(sample(3), true) == 0 && mouth.insert(sample(4), true) == 4
            && mouth.insert(new ItemStack(STICK, 8), false) == 0 && stock(15, -1, 12, 0)
            && mouth.storageBase(BlockPos.pack(x + 15, y, z + 12)) == BlockPos.pack(x + 15, y - 1, z + 12),
            "exact funnel simulation leaves the chest untouched and identifies its backing store");
        test.expect(port(7, 0, 4).insert(sample(17), false) == 17 && port(15, 0, 4).insert(sample(9), false) == 9
            && port(21, 0, 7).insert(sample(11), false) == 11, "release three marked batches");
        test.when(this::reaching, 37, () -> {
            var positions = Belts.places(world, x + 7, y, z + 7);
            test.expect(reaching() && positions.size() == 1 && (arm(5).stage() == HandlingUnit.Stage.PICKUP)
                != (arm(9).stage() == HandlingUnit.Stage.PICKUP), "only one claw can claim the passing stack");
            test.later(6, () -> test.expect(!positions.isEmpty() && positions.equals(Belts.places(world, x + 7, y, z + 7)),
                "the selected stack stands still during the reach"));
        });
    }

    private boolean reaching() {
        return arm(5).stage() == HandlingUnit.Stage.PICKUP || arm(9).stage() == HandlingUnit.Stage.PICKUP;
    }

    private void openGates() {
        var stored = port(12, -1, 6);
        test.expect(stock(12, -1, 6, 54) && new ItemStack(STICK, 9).equals(stored.extract(99,
            s -> STICK.equals(s.getItemId()), true)), "all loose stacks enter the plain mouth intact");
        var supply = BlockMotion.storage(world, BlockPos.pack(x + 25, y + 2, z + 12));
        var spring = HandlingUnit.at(world, x + 18, y, z + 4);
        test.expect(stock(25, -1, 12, 0) && supply != null && sample(2).equals(supply.getItemStack((short) 0))
            && sample(3).equals(supply.getItemStack((short) 1)), "the chute waits for a matching funnel before drawing any stock");
        test.expect(stock(18, -1, 7, 0) && sample(7).equals(spring.cargo()) && stock(25, -1, 4, 0),
            "the same filter blocks a spring and loose items");
        for (var lip : java.util.List.of(gate(18, 7), gate(25, 12), gate(25, 4))) lip.sample(0, sample(1));
    }

    private void partial() {
        var spring = HandlingUnit.at(world, x + 18, y, z + 4);
        test.expect(stock(25, -1, 12, 4) && stock(25, 2, 12, 1),
            "a chute gathers exactly four across two slots and leaves the short remainder in storage");
        test.expect(stock(18, -1, 7, 4) && sample(3).equals(spring.cargo()),
            "a spring inserts an exact batch and holds the unaccepted remainder");
        test.expect(stock(25, -1, 4, 4), "loose cargo also respects the exact amount · "
            + port(25, -1, 4).extract(64, s -> true, true));
        for (var lip : java.util.List.of(gate(18, 7), gate(25, 12), gate(25, 4))) lip.toggleExact();
    }

    private void done() {
        test.expect(stock(25, -1, 12, 5) && stock(25, 2, 12, 0) && stock(18, -1, 7, 7) && stock(25, -1, 4, 7),
            "switching the funnels to up-to releases all three remainders exactly once");
    }

    private void checkGate() {
        test.expect(stock(15, -1, 12, 8) && Belts.things(world, x + 15, y, z + 4).equals(java.util.List.of(sample(1))),
            "the belt end feeds two exact batches through a downward funnel and retains the remainder");
        gate(15, 12).toggleExact();
    }

    private void arrivals() {
        test.expect(stock(15, -1, 12, 9) && Belts.things(world, x + 15, y, z + 4).isEmpty(),
            "the final item moves only when exact mode is cleared");
        test.expect(arm(5).delivered() + arm(9).delivered() == 17 && stock(7, 0, 12, 0)
            && (stock(4, 0, 9, 17) && stock(10, 0, 9, 0) || stock(4, 0, 9, 0) && stock(10, 0, 9, 17)),
            "two competing arms move the marked stack exactly once");
        test.expect(arm(22).delivered() == 11 && stock(22, -1, 5, 0) && stock(22, -1, 9, 11),
            "a free arm sorts into the matching filter without jamming on the other funnel");
    }

    private void idleLine() {
        for (int j : new int[]{4, 11}) test.place(x + 7, y, z + j, "Kinetic_Shaft", EAST);
        var plan = BeltBuilder.plan(world, new Vector3i(x + 7, y, z + 4), new Vector3i(x + 7, y, z + 11));
        if (test.expect(plan.path() != null, "fit a horizontal belt without a motor")) BeltBuilder.build(world, plan);
        put(7, 0, 12, CHEST);
        put(5, -1, 7, MOTOR);
        put(5, 0, 7, Handling.ARM);
        put(4, -1, 9, "Rock_Stone");
        put(4, 0, 9, "Kinetic_Basin");
    }

    private Belts.Grasp gripper() {
        return Belts.grasp(world, x + 7, y, z + 7, BlockPos.pack(x + 5, y, z + 7));
    }

    private void recover() {
        var belt = gripper();
        test.expect(belt != null && belt.canInsert() && belt.insert(sample(4), true) == 4
            && Belts.things(world, x + 7, y, z + 4).isEmpty()
            && !port(7, 0, 7).canInsert(), "only the arm can stage this load without a moving feed");
        KineticSource.set(world, x + 5, y - 1, z + 7, 128);
        mark(5, 0, 0, false);
        mark(5, 4, 9, false);
        mark(5, 7, 7, true);
        test.expect(arm(5).wholeStack() && arm(5).pickupCount() == 1 && arm(5).deliveryCount() == 1,
            "map the basin and belt to an unfiltered arm");
        var basin = port(4, 0, 9);
        test.expect(basin.insert(new ItemStack(STICK, 2), false) == 2 && basin.insert(sample(4), false) == 4,
            "load two ingredients behind the arm");
    }

    private void selectIngredient() {
        test.expect(arm(5).delivered() == 0 && arm(5).cargo() == null && gripper().canInsert()
            && ItemStack.isEmpty(port(4, 0, 9).outputsOnly().extract(4, s -> true, true)),
            "a general pickup leaves the ingredients alone");
        HandlingUse.adjust(world, x + 5, y, z + 7, sample(1), false, false);
    }

    private void staged() {
        var belt = gripper();
        var source = port(4, 0, 9);
        test.expect(arm(5).delivered() == 4 && stock(7, 0, 7, 4)
            && !belt.canInsert() && belt.insert(sample(1), true) == 0 && belt.insert(sample(1), false) == 0,
            "a filtered arm preloads the stopped belt and the occupied segment rejects a second offer");
        test.expect(ItemStack.isEmpty(source.extract(4, s -> IRON.equals(s.getItemId()), true))
            && new ItemStack(STICK, 2).equals(source.extract(4, s -> STICK.equals(s.getItemId()), false)),
            "only the selected ingredient was removed");
        test.place(x + 6, y, z + 4, MOTOR, EAST);
    }

    private void abandoned() {
        test.expect(port(7, 0, 4).insert(sample(13), false) == 13, "feed a second batch to the claws");
        test.when(this::reaching, 35, () -> {
            test.expect(reaching(), "one claw starts a second reach");
            for (int i : new int[]{5, 9}) put(i, 0, 7, "air");
        });
    }

    private void released() {
        test.expect(stock(7, 0, 12, 13) && Belts.things(world, x + 7, y, z + 4).isEmpty(),
            "a removed claw releases the stack to the end chest without duplicating it");
        var old = port(15, 0, 12);
        put(15, 0, 12, "air");
        test.expect(old != null && old.insert(sample(1), false) == 0 && stock(15, -1, 12, 9),
            "a removed funnel cannot keep inserting into its former chest");
    }
}
