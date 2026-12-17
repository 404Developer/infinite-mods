package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.elevator.CabinGlue;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.Elevators;

/** A long, loaded shaft across section boundaries and a second shaft with a blocked side panel. */
final class ExpressLiftTests {
    private static final int LOW = 144, HIGH = 284, MOTOR = 287, JAM = 227;
    private final SelfTest test;
    private final World world;
    private final int x, z;
    private double previous = LOW, fastest;
    private boolean smooth = true;

    ExpressLiftTests(SelfTest test, World world, int x, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.z = z;
    }

    private void clear(int cx) {
        for (int y = LOW - 2; y <= MOTOR; y++) for (int dx = -2; dx <= 2; dx++) {
            if (Blocks.type(world, cx + dx, y, z) != BlockType.EMPTY) {
                Blocks.place(world, cx + dx, y, z, "air", RotationTuple.NONE);
            }
        }
    }

    private void build(int cx) {
        test.place(cx, LOW - 1, z, Elevators.CONTROLS, Direction.UP);
        test.place(cx + 1, LOW - 1, z, Elevators.PLATFORM, Direction.UP);
        test.place(cx + 2, LOW, z, Elevators.CONTACT, Direction.UP);
        test.place(cx + 2, HIGH, z, Elevators.CONTACT, Direction.UP);
        test.place(cx, MOTOR, z, Elevators.PULLEY, Direction.UP);
        test.place(cx - 1, MOTOR, z, "Kinetic_Creative_Motor", Direction.EAST);
        int rpm = Math.min(512, KineticSettings.current().maxRotationSpeed());
        test.expect(KineticSource.set(world, cx - 1, MOTOR, z, rpm), "drive a 140-block lift at " + rpm);
    }

    private final ItemStack cargo = new ItemStack("Ingredient_Bar_Copper", 7);
    private boolean gatesClosed = true;

    private boolean gate(int bottom, boolean open) {
        for (int y = bottom; y <= bottom + 1; y++) {
            var type = Blocks.withoutState(Blocks.type(world, x + 1, y, z));
            if (type == null || !Elevators.GATE.equals(type.getId())
                || open != "Open".equals(Blocks.state(world, x + 1, y, z))) return false;
        }
        return true;
    }

    void schedule() {
        new LiftRiderTests(test, world, x, LOW, z + 12).schedule();
        test.step(1, () -> {
            clear(x);
            clear(x + 9);
        });
        test.step(12, () -> {
            build(x);
            build(x + 9);
            test.place(x - 1, LOW - 1, z, Elevators.PLATFORM, Direction.UP);
            test.place(x - 1, LOW, z, "Furniture_Crude_Chest_Small", Direction.UP);
            test.place(x + 1, LOW, z, Elevators.GATE, Direction.EAST);
            test.place(x + 1, LOW + 1, z, Elevators.GATE, Direction.EAST);
            test.place(x + 10, JAM, z, "Rock_Calcite", Direction.UP);
        });
        test.step(24, () -> {
            var start = BlockPos.pack(x - 1, LOW, z);
            var storage = BlockMotion.storage(world, start);
            if (test.expect(storage != null, "a closed chest stands directly on the west cabin panel · " + Blocks.type(world, x - 1, LOW, z).getId())) {
                storage.setItemStackForSlot((short) 4, cargo, false);
                var undo = new boolean[1];
                test.expect(!StorageTransfer.carry(world, java.util.Map.of(start, BlockPos.pack(x - 1, HIGH, z)),
                    () -> true, () -> undo[0] = true) && undo[0] && cargo.equals(storage.getItemStack((short) 4)),
                    "a missing landing container rolls back the exact occupied slot");
            }
            test.expect(CabinGlue.apply(world, BlockPos.pack(x, LOW - 1, z), false) == 3,
                "join a chest and a pair of gates to an express deck");
            test.expect(gate(LOW, true), "the double cabin gate opens while boarding");
            for (int cx : new int[]{x, x + 9}) {
                var drive = Elevator.at(world, cx, MOTOR, z);
                test.expect(drive != null && drive.stops() == 2 && drive.floor() == 1 && drive.speedLimit() == 39.8
                    && Elevators.use(world, cx + 2, HIGH, z, false) != null && drive.destination() == 2,
                    "a distant contact is reachable from the lower landing");
            }
        });
        int end = 24 + world.getTps() * 13;
        for (int i = 25; i < end; i++) test.step(i, () -> {
            var lift = Elevator.at(world, x, MOTOR, z);
            if (lift == null) {
                smooth = false;
                return;
            }
            double next = lift.height();
            fastest = Math.max(fastest, (next - previous) * world.getTps());
            smooth &= next >= previous && next <= HIGH && lift.stops() == 2;
            if (next > LOW && next < HIGH) {
                int sill = Math.floorDiv(lift.step() - 1, Elevator.STEPS) + 1;
                gatesClosed &= gate(sill, false);
            }
            previous = next;
        });
        test.step(end, () -> {
            var lift = Elevator.at(world, x, MOTOR, z);
            var jammed = Elevator.at(world, x + 9, MOTOR, z);
            double cap = Math.min(39.8, KineticSettings.current().maxRotationSpeed() / 12.8);
            test.expect(lift != null && lift.floor() == 2 && smooth && previous == HIGH && Math.abs(fastest - cap) < .001,
                "cross every shaft section and respect the live speed cap · " + fastest + " / " + cap + " at " + previous + " · " + (lift == null ? "missing" : lift.status()));
            test.expect(gatesClosed && gate(HIGH, true) && Blocks.type(world, x + 1, LOW, z) == BlockType.EMPTY
                && Blocks.type(world, x + 1, LOW + 1, z) == BlockType.EMPTY,
                "both cabin gates stay closed in motion and reopen at the highest stop without leaving copies");
            var west = BlockMotion.storage(world, BlockPos.pack(x - 1, HIGH, z));
            test.expect(west != null && ItemStack.isEmpty(west.getItemStack((short) 0))
                && cargo.equals(west.getItemStack((short) 4)) && Blocks.type(world, x - 1, LOW, z) == BlockType.EMPTY,
                "the chest and its exact occupied slot arrive on the far side of nine sections");
            if (west != null) west.clear();
            test.expect(jammed != null && jammed.height() > LOW + 64 && jammed.height() <= JAM - 2
                && "Rock_Calcite".equals(Blocks.type(world, x + 10, JAM, z).getId()) && jammed.destination() == 2,
                "a single high obstacle halts the whole moving deck before contact · "
                    + (jammed == null ? "missing" : jammed.height() + " " + jammed.status()));
            clear(x);
            clear(x + 9);
        });
    }
}
