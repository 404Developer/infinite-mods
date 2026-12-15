package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.Saw;
import com.hytaleinfinite.kinetic.machine.Saws;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A row of harvesting heads, a tree saw, and two table saws passing one log between them. */
record FieldTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SAW = "Kinetic_Mechanical_Saw";
    private static final String HEAD = "Kinetic_Harvester";
    private static final String OAK = "Wood_Oak_Trunk";
    private static final String STRIPPED = "Kinetic_Stripped_Hardwood";
    private static final String PLANKS = "Wood_Hardwood_Planks";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String WHEAT = "Plant_Crop_Wheat_Block";
    private static final String ETERNAL = WHEAT + "_Eternal";
    private static final String SEED_CROP = "Plant_Crop_SelfTest_Block";

    int schedule(int t) {
        test.step(0, this::clear);
        test.step(t, this::place);
        test.step(t + 5, this::ready);
        test.step(t + 13, this::harvest);
        test.step(t + 25, this::drive);
        test.step(t + 52, this::pause);
        test.step(t + 68, this::resume);
        test.step(t + 130, this::products);
        test.step(t + 145, this::reverse);
        test.step(t + 199, this::finished);
        return t + 200;
    }

    private void clear() {
        for (int a = -1; a <= 9; a++) {
            for (int b = -3; b <= 10; b++) {
                // Leave the floor under the crushers two blocks above the crop row.
                for (int dy = -1; dy <= (b < 2 ? 5 : 1); dy++) {
                    Blocks.place(world, x + a, y + dy, z + b, "air", Direction.UP);
                }
            }
        }
        DroppedItems.collect(world, new Vector3d(x - 1, y - 1, z - 3), new Vector3d(x + 10, y + 2, z + 11), new ItemPort() {
            public int insert(ItemStack stack, boolean simulate) { return stack.getQuantity(); }
            public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) { return null; }
        });
    }

    private void place() {
        for (int lane : new int[]{0, 3}) {
            test.place(x, y, z + lane, MOTOR, Direction.EAST);
            test.place(x + 1, y, z + lane, SAW, Direction.EAST);
            test.place(x + 2, y - 1, z + lane, "Soil_Dirt", Direction.UP);
        }
        for (int h = 0; h < 4; h++) {
            test.place(x + 2, y + h, z, OAK, Direction.UP);
        }
        test.place(x + 2, y + 4, z, "Plant_Leaves_Oak", Direction.UP);
        test.place(x + 2, y, z + 3, "Rock_Stone", Direction.UP);
        // Harvested stacks scatter. Leave a margin around the beds for them to land on.
        for (int a = 0; a <= 6; a++) {
            for (int b = 6; b <= 10; b++) {
                test.place(x + a, y - 1, z + b, "Soil_Dirt", Direction.UP);
            }
        }
        for (int a = 1; a <= 5; a++) {
            test.place(x + a, y, z + 7, HEAD, Direction.UP);
            test.place(x + a, y, z + 8, a == 2 ? ETERNAL : a >= 4 ? SEED_CROP : WHEAT, Direction.UP);
        }
        for (int i = 0; i < 2; i++) {
            test.place(x + 6, y, z - i, MOTOR, Direction.EAST);
            test.place(x + 7, y, z - i, SAW, Direction.UP);
        }
        test.place(x + 7, y, z - 2, "Kinetic_Depot", Direction.UP);
        test.place(x + 7, y, z + 1, "Kinetic_Depot", Direction.UP);
    }

    private ItemPort port(int dz) {
        return ItemLookup.find(world, x + 7, y, z + dz, Direction.UP);
    }

    private Saw table(int dz) {
        return Saws.at(world, x + 7, y, z + dz);
    }

    private void ready() {
        for (int a : new int[]{1, 2, 4}) {
            test.expect(Blocks.setState(world, x + a, y, z + 8, "StageFinal"), "ripen crop " + a);
        }
        test.expect(Blocks.setState(world, x + 5, y, z + 8, "SingleSeed"), "ripen a crop yielding just one seed");
        for (int i : new int[]{0, 3}) {
            KineticSource.set(world, x, y, z + i, 128);
        }
        KineticSource.set(world, x + 6, y, z, 0);
        KineticSource.set(world, x + 6, y, z - 1, 64);
        test.expect(ItemLookup.find(world, x + 1, y, z, Direction.UP) == null, "a tree saw has no table inventory");
        var table = KineticPlacement.decide(world, BlockType.getAssetMap().getAsset(SAW),
            new Vector3i(x + 7, y, z), null, null, new Vector3d(0, -1, 0), false);
        test.expect(table.rotation() != null && Direction.of(Blocks.rotate(table.rotation(), 0, 1, 0)) == Direction.UP,
            "looking down beside a motor gives the upright saw");
        test.expect(MachineRecipes.of(SAW).stream().filter(r -> r.getId().startsWith("Kinetic_Stripping_")
            || r.getId().startsWith("Kinetic_Sawing_")).count() == 22, "two saw passes for eleven wood families");
        ItemStack logs = new ItemStack(OAK, 8);
        test.expect(port(0) != null && port(0).insert(logs, true) == 1 && table(0).contents().isEmpty(),
            "the feeder will take just one log, without taking it in a simulation");
        test.expect(port(0).insert(logs, false) == 1 && port(0).insert(logs, false) == 0, "one job at a time");
        test.expect(port(-2).insert(new ItemStack("Ingredient_Bar_Iron", 1), false) == 1, "block the discharge depot");
    }

    private void harvest() {
        test.expect(Blocks.state(world, x + 1, y, z + 8).equals("StageFinal"), "a stationary harvester leaves ripe grain alone");
        DroppedItems.drop(world, x + 1.5, y + .25, z + 8.5, new ItemStack("Plant_Seeds_Wheat", 4));
        test.place(x, y, z + 7, MOTOR, Direction.EAST);
    }

    private int drops(String id, int a, int b) {
        int total = 0;
        var store = world.getEntityStore().getStore();
        for (var ref : DroppedItems.within(world, new Vector3d(x - 1, y - 1, z + a), new Vector3d(x + 7, y + 6, z + b + 1))) {
            ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
            ItemStack stack = item == null ? null : item.getItemStack();
            if (stack != null && stack.getItemId().equals(id)) {
                total += stack.getQuantity();
            }
        }
        return total;
    }

    private void drive() {
        test.expectSpeed(x + 5, y, z + 7, 16, "five heads share one drive");
        test.expect(Blocks.type(world, x + 1, y, z + 8).getId().equals(WHEAT), "ordinary wheat starts over on the same soil");
        test.expect(Blocks.withoutState(Blocks.type(world, x + 2, y, z + 8)).getId().equals(ETERNAL)
            && Blocks.state(world, x + 2, y, z + 8).equals("Stage1"), "eternal wheat keeps its own regrowth stage");
        test.expect(Blocks.type(world, x + 3, y, z + 8).getId().equals(WHEAT), "young grain is left alone");
        int grain = drops("Plant_Crop_Wheat_Item", 6, 10);
        test.expect(grain >= 3, "the ripe plants give their produce, gathered " + grain);
        test.expect(Blocks.type(world, x + 4, y, z + 8).getId().equals(SEED_CROP), "the seed-bearing crop is replanted");
        int left = drops("Plant_Seeds_SelfTest", 6, 10);
        test.expect(Blocks.type(world, x + 5, y, z + 8).getId().equals(SEED_CROP), "the single seed crop restarts too");
        test.expect(left == 2, "one seed per bed from harvests of three and one, left " + left);
        test.expect(drops("Plant_Seeds_Wheat_Eternal", 6, 10) >= 1, "a different seed in the harvest is kept");
        test.expect(drops("Plant_Seeds_Wheat", 6, 10) == 4, "no seeds are taken from loose items on the ground");
        test.expectSpeed(x + 7, y, z, 0, "stopped table");
        test.expect(table(0).contents().getFirst().getItemId().equals(OAK), "the log waits for rotation");
        KineticSource.set(world, x + 6, y, z, 64);
    }

    private void pause() {
        test.expectSpeed(x + 7, y, z, 64, "the side of the table takes rotation");
        KineticSource.set(world, x + 6, y, z, 0);
    }

    private void resume() {
        Saw saved = Saw.CODEC.decode(Saw.CODEC.encode(table(0)));
        test.expect(saved.contents().size() == 1 && saved.contents().getFirst().getItemId().equals(STRIPPED),
            "a cut log on a paused table survives saving without being processed twice " + saved.contents());
        test.expect(port(0).extract(10, stack -> true, false) == null, "the load stays on the table until it reaches the exit");
        KineticSource.set(world, x + 6, y, z, 64);
    }

    private void products() {
        test.expect(Blocks.isClear(Blocks.type(world, x + 2, y, z)) && Blocks.isClear(Blocks.type(world, x + 2, y + 3, z)),
            "cutting the base brings down the unsupported trunk");
        test.expect(Blocks.type(world, x + 2, y, z + 3).getId().equals("Rock_Stone"), "a saw leaves stone intact");
        test.expect(table(0).contents().isEmpty(), "the first saw hands its load to the second");
        ItemStack result = port(-1).extract(10, stack -> true, true);
        test.expect(result != null && result.getItemId().equals(PLANKS) && result.getQuantity() == 6,
            "a full depot holds all six matching boards on the second table " + result);
        port(-2).extract(1, stack -> true, false);
    }

    private void reverse() {
        ItemStack made = Depots.at(world, x + 7, y, z - 2).held();
        test.expect(made != null && made.getItemId().equals(PLANKS) && made.getQuantity() == 6 && table(-1).contents().isEmpty(),
            "clearing the depot releases one batch, exactly once");
        KineticSource.set(world, x + 6, y, z, -64);
        Vector3i p = new Vector3i(x + 7, y, z);
        List<ItemStack> hand = new ArrayList<>();
        test.expect(Saws.use(world, p, new ItemStack(OAK, 2), hand) == 1, "put one log on the saw by hand");
        Saws.use(world, p, null, hand);
        test.expect(hand.size() == 1 && hand.getFirst().getQuantity() == 1 && table(0).contents().isEmpty(), "an empty hand clears the table");
        DroppedItems.drop(world, p.x + .5, p.y + .95, p.z + .5, new ItemStack("Ingredient_Bar_Iron", 1));
    }

    private void finished() {
        ItemStack back = Depots.at(world, x + 7, y, z + 1).held();
        test.expect(back != null && back.getItemId().equals("Ingredient_Bar_Iron"),
            "reversed rotation sends a dropped item with no cutting recipe to the other side " + back);
    }
}
