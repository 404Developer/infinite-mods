package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.handling.HandlingUse;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;

import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;
import static com.hytaleinfinite.kinetic.handling.Handling.*;

record CoveredArmTests(SelfTest test, World world, int x, int y, int z) {
    private static final ItemStack GOGGLES = new ItemStack(WorkshopKit.GOGGLES);
    private static final String DEPOT = "Kinetic_Depot", CRAFTER = "Kinetic_Mechanical_Crafter";
    private static final String[] MACHINES = {"Kinetic_Burner", "Kinetic_Basin", DEPOT, CRAFTER};
    private static final String[] TOPS = {"Kinetic_Basin", "Kinetic_Mixer", "Kinetic_Press", CRAFTER};
    private static final ItemStack TOOL = new ItemStack(WAND), IRON = new ItemStack("Ingredient_Bar_Iron");

    void schedule() {
        test.step(7, this::build);
        test.step(17, this::start);
        test.step(24, () -> {
            int bx = x + 12;
            var arm = HandlingUnit.at(world, bx, y, z);
            var saved = HandlingUnit.CODEC.decode(HandlingUnit.CODEC.encode(arm, new ExtraInfo()), new ExtraInfo());
            var state = Blocks.state(world, bx, y, z);
            test.expect(saved.goggles() && state.startsWith("Goggles") && state.length() > 7,
                "arm goggles follow the moving gripper and save separately from the filter · " + state);
        });
        test.step(49, this::fullReach);
        test.step(137, this::check);
        test.step(140, () -> {
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 12, y, z)),
                "remove the folded arm's goggles without disturbing the route");
            test.place(x + 21, y + 2, z + 2, "Kinetic_Creative_Motor", WEST);
            KineticSource.set(world, x + 21, y + 2, z + 2, 256);
        });
        test.step(220, () -> {
            var output = ItemLookup.find(world, x + 20, y, z + 2, UP).extract(1, s -> true, true);
            test.expect(output != null && "Kinetic_Plate_Iron".equals(output.getItemId()),
                "the press takes over the arm's workpiece and releases one iron plate");
        });
        test.step(228, this::clear);
    }

    private void build() {
        for (int i = 0; i < 4; i++) {
            int bx = x + 12 + 4 * i;
            test.place(bx, y - 1, z, "Kinetic_Creative_Motor", UP);
            test.place(bx, y, z, ARM, UP);
            test.place(bx, y, z - 2, DEPOT, UP);
            test.place(bx, y, z + 2, MACHINES[i], UP);
            test.place(bx, y + (i == 1 || i == 2 ? 2 : 1), z + 2, TOPS[i], UP);
        }
    }

    private void start() {
        HandlingUse.adjust(world, x + 12, y, z, GOGGLES, true, false);
        for (int i = 0; i < 4; i++) {
            int bx = x + 12 + 4 * i;
            HandlingUse.adjust(world, bx, y, z, TOOL, false, false);
            select(bx, BlockPos.pack(bx, y, z - 2), false);
            select(bx, BlockPos.pack(bx, y, z + 2), true);
            var input = ItemLookup.find(world, bx, y, z - 2, UP);
            test.expect(input != null && input.insert(i == 0 ? new ItemStack("Ingredient_Charcoal") : IRON, false) == 1,
                "load the arm opposite a covered " + MACHINES[i]);
            KineticSource.set(world, bx, y - 1, z, 128);
        }
    }

    private void select(int bx, long point, boolean delivery) {
        HandlingUse.adjust(world, bx, y, z, RoutingTools.mark(world, TOOL, point), delivery, false);
    }

    private void check() {
        test.expect("Goggles".equals(Blocks.state(world, x + 12, y, z)),
            "the goggles stay on the folded gripper");
        HandlingUse.adjust(world, x + 12, y, z, GOGGLES, true, false);
        for (int i = 0; i < 4; i++) {
            int bx = x + 12 + 4 * i;
            var arm = HandlingUnit.at(world, bx, y, z);
            boolean landed = switch (i) {
                case 0 -> Burners.at(world, bx, y, z + 2).left() > 0;
                case 1 -> Basins.at(world, bx, y, z + 2).inputs().contains(IRON);
                case 2 -> IRON.equals(Depots.at(world, bx, y, z + 2).held());
                default -> !MechanicalCrafter.at(world, bx, y, z + 2).idle() && MechanicalCrafter.at(world, bx, y + 1, z + 2).idle();
            };
            test.expect(arm != null && arm.delivered() == 1 && landed, "arm serves " + MACHINES[i] + " below " + TOPS[i]);
        }
    }

    private void fullReach() {
        int bx = x + 5;
        test.place(bx, y, z, ARM, UP);
        HandlingUse.adjust(world, bx, y, z, TOOL, false, false);
        var points = new ArrayList<Long>();
        int outputs = 0;
        for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
            int squared = dx * dx + dy * dy + dz * dz;
            if (squared == 0 || squared >= 25) continue;
            if (!Blocks.place(world, bx + dx, y + dy, z + dz, DEPOT, UP)) continue;
            long pos = BlockPos.pack(bx + dx, y + dy, z + dz);
            points.add(pos);
            if (dx > 0) outputs++;
            select(bx, pos, dx > 0);
        }
        var unit = HandlingUnit.at(world, bx, y, z);
        var saved = HandlingUnit.CODEC.decode(HandlingUnit.CODEC.encode(unit, new ExtraInfo()), new ExtraInfo());
        test.expect(points.size() == 484 && saved.pickupCount() == points.size() - outputs && saved.deliveryCount() == outputs,
            "every position in reach can share one saved route · " + points.size() + " ports, "
                + saved.pickupCount() + " inputs, " + saved.deliveryCount() + " outputs");
        for (long pos : points) Blocks.place(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), "air", UP);
        Blocks.place(world, bx, y, z, "air", UP);
    }

    private void clear() {
        Blocks.place(world, x + 21, y + 2, z + 2, "air", UP);
        for (int i = 0; i < 4; i++) {
            int bx = x + 12 + 4 * i;
            for (int h = 2; h >= -1; h--) for (int j : new int[]{-2, 0, 2})
                Blocks.place(world, bx, y + h, z + j, "air", UP);
        }
    }
}
