package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.Drills;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.LinearPart;
import com.hytaleinfinite.kinetic.motion.MotionGroup;
import com.hytaleinfinite.kinetic.motion.MotionPlacement;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** Full machine circuits driven from real cross shafts. Each assertion observes the resulting world blocks. */
record LinearMotionTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SIGNAL = "Signals_Constant";
    private static final String FIXED = "Kinetic_Elevator_Pulley";
    private static final String STONE = "Rock_Stone";
    private static final String DIRT = "Soil_Dirt";
    private static final String GRASS = "Soil_Grass";

    int schedule() {
        test.step(0, this::clear);
        test.step(18, this::build);
        new MountedMachineTests(test, world, x + 19, y + 1, z + 22).schedule();
        nested();
        cranes();
        spindle();
        test.step(25, this::start);
        test.step(36, this::travelling);
        test.step(78, this::out);
        test.step(85, this::unlock);
        test.step(93, this::obstructed);
        test.step(146, this::released);
        test.step(199, this::home);
        test.step(250, this::rescued);
        test.step(293, this::breakage);
        test.step(300, this::tripped);
        test.step(343, this::restored);
        test.step(387, this::finish);
        // The mobile workshop occupies the clear space above the first piston.
        new GantryTravelTests(test, world, x + 3, y + 6, z + 5).schedule();
        return 388;
    }

    private void clear() {
        for (int i = 0; i <= 26; i++) {
            for (int j = 1; j <= 20; j++) {
                for (int h = 9; h >= 0; h--) {
                    if (Blocks.type(world, x + i, y + h, z + j) != BlockType.EMPTY) {
                        air(i, h, j);
                    }
                    if (Fluids.fluid(world, x + i, y + h, z + j) != null) {
                        Fluids.set(world, x + i, y + h, z + j, null, 0);
                    }
                }
            }
        }
    }

    private void put(int i, int h, int j, String name, Direction face) {
        test.place(x + i, y + h, z + j, name, face);
    }

    private void air(int i, int h, int j) {
        Blocks.place(world, x + i, y + h, z + j, "air", UP);
    }

    private boolean is(int i, int h, int j, String name) {
        var block = Blocks.withoutState(Blocks.type(world, x + i, y + h, z + j));
        return block != null && name.equals(block.getId());
    }

    private long pos(int i, int h, int j) {
        return BlockPos.pack(x + i, y + h, z + j);
    }

    private LinearDrive drive(int i, int h, int j) {
        return LinearDrive.at(world, x + i, y + h, z + j);
    }

    private void speed(int i, int h, int j, int rpm) {
        test.expect(KineticSource.set(world, x + i, y + h, z + j, rpm), "linear drive motor at " + i + " set to " + rpm);
    }

    private void wrench(int i, int h, int j, boolean crouch) {
        test.expect(LinearMotion.adjust(world, x + i, y + h, z + j, crouch) != null, "wrench reaches linear drive at " + i + ", " + j);
    }

    private boolean parked(int i, int h, int j) {
        long car = pos(i, h, j);
        return is(i, h, j, CARRIAGE) && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + i, y + h, z + j))
            && LinearMotion.gantryOffset(world, car) == 0 && GantryDisplays.entities(world, car).isEmpty();
    }

    private boolean crossing(int h, int j) {
        for (int i = 3; i <= 7; i++) {
            long car = pos(i, h, j);
            double gap = Math.abs(LinearMotion.gantryOffset(world, car));
            if (gap > .1 && gap < .9 && "Sliding".equals(Blocks.state(world, x + i, y + h, z + j))) {
                int models = GantryDisplays.entities(world, car).size();
                if (h == 3) return models == 1;
                return models == 2 && is(i, 5, 15, CHASSIS) && "Sliding".equals(Blocks.state(world, x + i, y + 5, z + 15))
                    && is(i, 5, 16, STONE) && !GantryDisplays.hidden(world, pos(i, 5, 16));
            }
        }
        return false;
    }

    private void rack(int i, String name, int poles) {
        for (int j = 1; j <= poles; j++) {
            put(i, 4, 5 - j, POLE, NORTH);
        }
        put(i - 1, 4, 5, MOTOR, EAST);
        var rotation = MotionPlacement.align(world, new Vector3i(x + i, y + 4, z + 5), name, SOUTH);
        test.expect(Direction.of(Blocks.rotate(rotation, 0, 1, 0)) == SOUTH
            && Direction.of(Blocks.rotate(rotation, 1, 0, 0)) == EAST
            && Blocks.place(world, x + i, y + 4, z + 5, name, rotation), "piston turns across its axle and away from the rack");
    }

    /** Build in player order, with the two rear poles and load in place before fitting the side motor. */
    private void sideMotor(int j, int side, String load) {
        var at = new Vector3i(x + 19, y + 4, z + j);
        var piston = MotionPlacement.align(world, at, PISTON, SOUTH);
        test.expect(Blocks.place(world, at.x, at.y, at.z, PISTON, piston), "place a horizontal two-pole piston");
        for (int d = 1; d <= 2; d++) {
            var rear = new Vector3i(at.x, at.y, at.z - d);
            var pole = MotionPlacement.align(world, rear, POLE, UP);
            test.expect(Blocks.place(world, rear.x, rear.y, rear.z, POLE, pole), "pole snaps to the rear axis");
        }
        put(19, 4, j + 1, load, UP);
        var motor = new Vector3i(at.x + side, at.y, at.z);
        var fit = KineticPlacement.decide(world, BlockType.getAssetMap().getAsset(MOTOR), motor,
            RotationTuple.NONE, null, new Vector3d(0, -1, 0), false);
        test.expect(fit.rotation() != null && Blocks.place(world, motor.x, motor.y, motor.z, MOTOR, fit.rotation()),
            "side motor finds the installed piston axle");
    }

    private void build() {
        for (Direction face : Direction.ALL) {
            var turn = MotionPlacement.align(world, new Vector3i(x + 21, y + 4, z + 11), PISTON, face);
            test.expect(Direction.of(Blocks.rotate(turn, 0, 1, 0)) == face
                && Direction.of(Blocks.rotate(turn, 1, 0, 0)).axis() != face.axis(), "cross shaft and piston nose facing " + face);
        }
        rack(3, PISTON, 3);
        put(3, 4, 6, STONE, UP);
        put(3, 4, 7, DIRT, UP);
        rack(9, STICKY, 3);
        for (int i : new int[]{9, 10}) {
            put(i, 4, 6, CHASSIS, SOUTH);
            put(i, 4, 7, i == 9 ? STONE : DIRT, UP);
        }
        put(8, 4, 7, STICKER, WEST);
        put(7, 4, 7, STONE, UP);
        wrench(8, 4, 7, false);
        put(10, 5, 7, CONTACT, UP);
        wrench(10, 5, 7, false); // The motor can already start on the placement tick.
        put(10, 6, 10, CONTACT, DOWN);
        put(11, 6, 10, "Signals_Display", UP);
        put(11, 4, 10, CONTACT, WEST);
        put(12, 4, 10, "Signals_Display", UP);
        rack(15, STICKY, 3);
        put(15, 4, 6, ADHESIVE, UP);
        put(15, 5, 6, STONE, UP);
        put(15, 5, 7, FIXED, UP);
        put(16, 4, 5, SIGNAL, UP);
        rack(22, PISTON, 0);
        put(22, 4, 6, FIXED, UP);
        sideMotor(5, -1, GRASS);
        sideMotor(11, 1, STONE);

        put(1, 3, 15, MOTOR, EAST);
        for (int i = 2; i <= 7; i++) {
            put(i, 3, 15, GANTRY, i == 4 ? WEST : EAST);
        }
        var fitted = MotionPlacement.align(world, new Vector3i(x + 2, y + 4, z + 15), CARRIAGE, NORTH);
        test.expect(Direction.of(Blocks.rotate(fitted, 0, 1, 0)) == UP, "carriage snaps to the top of a horizontal shaft");
        put(2, 4, 15, CARRIAGE, UP);
        put(2, 5, 15, CHASSIS, SOUTH);
        put(2, 5, 16, STONE, UP);
        put(2, 6, 15, STICKER, DOWN);
        put(2, 7, 15, SIGNAL, UP);
        put(2, 3, 14, CARRIAGE, NORTH);

        for (int i : new int[]{13, 19, 24}) {
            put(i - 1, 8, 16, MOTOR, EAST);
            test.expect(Blocks.place(world, x + i, y + 8, z + 16, PULLEY, RotationTuple.NONE), "pulley above a clear run");
        }
        put(13, 7, 16, CHASSIS, SOUTH);
        put(13, 7, 17, STONE, UP);
        put(13, 7, 18, DIRT, UP);
        put(19, 3, 16, CHASSIS, SOUTH);
        put(19, 3, 17, STONE, UP);
        put(24, 3, 16, STONE, UP);
        for (int i : new int[]{3, 7}) {
            put(i - 1, 8, 19, MOTOR, EAST);
            speed(i - 1, 8, 19, 0);
            test.expect(Blocks.place(world, x + i, y + 8, z + 19, PULLEY, RotationTuple.NONE), "shared hoist pulley");
        }
        for (int i = 3; i <= 7; i++) put(i, 7, 19, i == 4 ? MobileWorkshop.CHEST : i == 5 ? DIRT : STONE, UP);
        put(9, 2, 20, MOTOR, EAST);
        speed(9, 2, 20, 0);
        for (int i = 10; i <= 14; i++) put(i, 2, 20, GANTRY, i == 12 ? WEST : EAST);
        put(14, 1, 20, SIGNAL, UP);
        for (int i : new int[]{10, 12}) {
            put(i, 3, 20, i == 10 ? CARRIAGE : MobileWorkshop.CAR, UP);
            put(i, 4, 20, "Kinetic_Drill", UP);
        }
        put(18, 8, 20, MOTOR, EAST);
        test.expect(Blocks.place(world, x + 19, y + 8, z + 20, PULLEY, RotationTuple.NONE), "pulley above a removable block");
        put(19, 3, 20, STONE, UP);
        // An unused corner of the yard spans three fully loaded sections.
        for (int h = 2; h >= -y; h--) {
            if (!is(28, h, 28, BlockType.EMPTY_KEY)) air(28, h, 28);
        }
        put(27, 2, 28, MOTOR, EAST);
        test.expect(Blocks.place(world, x + 28, y + 2, z + 28, PULLEY, RotationTuple.NONE)
            && Fluids.set(world, x + 28, 1, z + 28, "Water_Source", 1), "long pulley across water above the world floor");

        // Inspect the layout before the first drive tick reserves room for the sliding head.
        test.expect(MotionGroup.discover(world, pos(9, 4, 6), pos(9, 4, 5)).length == 4,
            "two matching chassis select their own rows just once");
        test.expect(MotionGroup.discover(world, pos(15, 4, 6), pos(15, 4, 5)).length == 2,
            "adhesive carries a side block without swallowing the drive");
    }

    /** Two independent carriages feed their second axis through the same side outlet. */
    private void cranes() {
        test.step(18, () -> {
            for (int i : new int[]{8, 12}) {
                for (int a = i; a <= i + 2; a++) for (int j = 1; j <= 5; j++) for (int h = 10; h <= 13; h++) {
                    if (!is(a, h, j, BlockType.EMPTY_KEY)) air(a, h, j);
                }
                int h = i == 8 ? 13 : 11;
                put(i, h, 1, MOTOR, SOUTH);
                speed(i, h, 1, 0);
                for (int j = 2; j <= 5; j++) put(i, h, j, GANTRY, SOUTH);
                put(i + 1, h, 2, CARRIAGE, EAST);
                put(i, h - 1, 2, SIGNAL, UP);
            }
            test.expect(Blocks.place(world, x + 10, y + 13, z + 2, PULLEY, RotationTuple.NONE), "fit the crane drum");
            put(10, 12, 2, STONE, UP);
            put(14, 10, 2, POLE, UP);
            test.expect(Blocks.place(world, x + 14, y + 11, z + 2, STICKY, RotationTuple.NONE), "fit a telescoping lift");
            put(14, 12, 2, DIRT, UP);
        });
        test.step(25, () -> {
            wrench(10, 13, 2, true);
            wrench(10, 13, 2, true);
            speed(8, 13, 1, 128);
            speed(12, 11, 1, 128);
        });
        test.step(65, () -> {
            var rope = drive(10, 13, 2);
            var piston = drive(14, 11, 2);
            test.expect(rope.length() == 2 && rope.loaded() && is(10, 10, 2, STONE)
                && !BlockMotion.carry(world, new long[]{pos(10, 13, 2)}, EAST)
                && !BlockMotion.carry(world, new long[]{pos(10, 11, 2)}, EAST),
                "the lowered load cannot be split from its drum or hook · " + rope.status() + " · " + rope.position());
            test.expect(piston.length() == 1 && piston.stock() == 1 && is(14, 13, 2, DIRT),
                "the sticky piston spends one pole · " + piston.status() + " · " + piston.position());
            air(8, 12, 2);
            air(12, 10, 2);
        });
        test.step(115, () -> {
            var rope = drive(10, 13, 5);
            var hook = LinearPart.at(world, pos(10, 11, 5));
            var piston = drive(14, 11, 5);
            var head = LinearPart.at(world, pos(14, 12, 5));
            test.expect(rope != null && rope.limit() == 2 && rope.length() == 2 && rope.loaded()
                && hook != null && hook.owner() == pos(10, 13, 5) && is(10, 10, 5, STONE)
                && is(10, 11, 2, BlockType.EMPTY_KEY) && is(10, 10, 2, BlockType.EMPTY_KEY),
                "carriage carries the lowered hook, rebinds its owner and keeps the load · " + drive(8, 13, 2).issue());
            test.expect(piston != null && piston.stock() == 1 && head != null && head.owner() == pos(14, 11, 5)
                && is(14, 13, 5, DIRT) && is(14, 10, 2, BlockType.EMPTY_KEY) && is(14, 12, 2, BlockType.EMPTY_KEY),
                "moving a paid piston never refunds the old pole in transit · " + drive(12, 11, 2).issue());
            speed(8, 13, 1, -128);
            speed(12, 11, 1, -128);
            put(8, 12, 2, SIGNAL, UP);
            put(12, 10, 2, SIGNAL, UP);
        });
        test.step(165, () -> {
            test.expect(is(10, 13, 5, PULLEY) && is(10, 12, 5, STONE) && is(10, 10, 5, BlockType.EMPTY_KEY),
                "a transferred rope retracts its original load at the new address");
            test.expect(is(14, 11, 5, STICKY) && is(14, 12, 5, DIRT) && is(14, 10, 5, POLE)
                && drive(14, 11, 5).stock() == 0 && is(14, 10, 2, BlockType.EMPTY_KEY),
                "the new body returns the single paid pole to the new rear rack");
            air(8, 12, 2);
            air(12, 10, 2);
        });
        test.step(210, () -> {
            test.expect(is(10, 13, 2, PULLEY) && is(10, 12, 2, STONE) && is(14, 12, 2, DIRT)
                && is(14, 11, 2, STICKY) && is(14, 10, 2, POLE) && is(14, 10, 5, BlockType.EMPTY_KEY),
                "retracted drives take their head loads and rear poles back home");
            speed(8, 13, 1, 0);
            speed(12, 11, 1, 0);
        });
    }

    private void spindle() {
        test.step(18, () -> {
            for (int i = 2; i <= 5; i++) for (int j = 8; j <= 16; j++) for (int h = 10; h <= 14; h++) {
                if (!is(i, h, j, BlockType.EMPTY_KEY)) air(i, h, j);
            }
            put(2, 11, 10, MOTOR, SOUTH);
            speed(2, 11, 10, 0);
            for (int j = 11; j <= 14; j++) put(2, 11, j, GANTRY, SOUTH);
            put(3, 11, 11, CARRIAGE, EAST);
            put(4, 11, 11, Bearings.MECHANICAL, EAST);
            put(5, 11, 11, Bearings.CHASSIS, EAST);
            put(5, 11, 10, STONE, UP);
        });
        test.step(25, () -> {
            String mode = Bearings.cycle(world, x + 4, y + 11, z + 11);
            boolean selected = Bearings.toggle(world, x + 4, y + 11, z + 11);
            var bearing = Bearing.at(world, x + 4, y + 11, z + 11);
            test.expect("Quarter turn".equals(mode) && selected && bearing.size() == 2
                && !BlockMotion.carry(world, new long[]{pos(4, 11, 11)}, SOUTH),
                "a mounted spindle refuses to leave its selected arm behind · " + mode + " · " + selected
                + " · " + (bearing == null ? "missing" : bearing.size()) + " · hub " + is(5, 11, 11, Bearings.CHASSIS)
                + " · tip " + is(5, 11, 10, STONE) + " · free " + BlockMotion.carryable(world, pos(5, 11, 11)));
            speed(2, 11, 10, 128);
        });
        test.step(75, () -> {
            var bearing = Bearing.at(world, x + 4, y + 11, z + 14);
            test.expect(bearing != null && bearing.size() == 2 && "Quarter turn".equals(bearing.mode())
                && is(5, 11, 14, Bearings.CHASSIS) && is(5, 11, 13, STONE) && is(5, 11, 10, BlockType.EMPTY_KEY),
                "a gantry carries an assembled, indexed spindle · " + drive(2, 11, 11).issue()
                    + " · " + (bearing == null ? "missing" : bearing.mode() + " " + bearing.size()));
            put(2, 10, 11, SIGNAL, UP);
        });
        test.step(110, () -> {
            var bearing = Bearing.at(world, x + 4, y + 11, z + 14);
            test.expect(bearing != null && !bearing.attached() && is(5, 12, 14, STONE)
                && is(5, 11, 13, BlockType.EMPTY_KEY), "the relocated spindle spends one turn on its new drive · "
                    + (bearing == null ? "missing" : bearing.state()));
            speed(2, 11, 10, 0);
        });
    }

    private void nested() {
        test.step(18, () -> {
            for (int i = 17; i <= 21; i++) for (int j = 4; j <= 8; j++) {
                for (int h = 10; h <= 13; h++) if (!is(i, h, j, BlockType.EMPTY_KEY)) air(i, h, j);
            }
            put(17, 11, 4, MOTOR, EAST);
            speed(17, 11, 4, 0);
            for (int i = 18; i <= 21; i++) put(i, 11, 4, GANTRY, EAST);
            put(18, 11, 5, CARRIAGE, SOUTH);
            for (int j = 6; j <= 8; j++) put(18, 11, j, GANTRY, SOUTH);
            put(18, 12, 6, CARRIAGE, UP);
            put(18, 13, 6, STONE, UP);
            put(19, 11, 8, FIXED, UP);
        });
        test.step(25, () -> speed(17, 11, 4, 128));
        test.step(45, () -> {
            test.expect(is(18, 11, 5, CARRIAGE) && is(18, 11, 8, GANTRY) && is(18, 13, 6, STONE),
                "an obstruction on the far tip of a nested screw holds both axes");
            air(19, 11, 8);
        });
        test.step(85, () -> {
            var drive = drive(18, 11, 4);
            test.expect(is(21, 11, 5, CARRIAGE) && is(21, 11, 6, GANTRY) && is(21, 11, 8, GANTRY)
                && is(21, 12, 6, CARRIAGE) && is(21, 13, 6, STONE) && is(18, 11, 8, BlockType.EMPTY_KEY),
                "one gantry carries a perpendicular screw, carriage and payload · " + drive.status() + " · " + drive.issue());
            put(18, 10, 4, SIGNAL, UP);
        });
        test.step(146, () -> {
            var drive = drive(21, 11, 6);
            test.expect(is(21, 11, 5, CARRIAGE) && is(21, 12, 8, CARRIAGE) && is(21, 13, 8, STONE)
                && is(21, 13, 6, BlockType.EMPTY_KEY), "the braked parent powers the nested axis · "
                    + (drive == null ? "missing screw" : drive.status() + " · " + drive.issue()));
            speed(17, 11, 4, -128);
        });
        test.step(199, () -> {
            test.expect(is(21, 13, 6, STONE) && is(21, 13, 8, BlockType.EMPTY_KEY), "return the child independently");
            air(18, 10, 4);
        });
        test.step(250, () -> {
            test.expect(is(18, 11, 5, CARRIAGE) && is(18, 11, 8, GANTRY)
                && is(18, 12, 6, CARRIAGE) && is(18, 13, 6, STONE) && is(21, 13, 6, BlockType.EMPTY_KEY),
                "releasing the brake returns the whole machine without duplicate cargo");
            speed(17, 11, 4, 0);
        });
    }

    private void start() {
        wrench(11, 4, 10, true); // Opt into solid sensing.
        var turn = MotionPlacement.align(world, new Vector3i(x + 10, y + 5, z + 10), CONTACT, NORTH);
        test.expect(Direction.of(Blocks.rotate(turn, 0, 1, 0)) == UP,
            "a contact faces its existing partner even when placed from the side");
        test.expect(BlockMotion.movable(world, pos(2, 4, 15)) && !BlockMotion.movable(world, pos(2, 3, 15)),
            "only the gantry carriage is movable");
        for (int i : new int[]{2, 8, 14, 21}) {
            speed(i, 4, 5, 128);
        }
        for (int i = 0; i < 3; i++) {
            wrench(13, 8, 16, true);
        }
        for (int i : new int[]{12, 18, 23}) {
            speed(i, 8, 16, 128);
        }
        speed(1, 3, 15, 128);
        var box = ItemLookup.find(world, x + 4, y + 7, z + 19, UP);
        test.expect(box != null && box.insert(new ItemStack("Ingredient_Bar_Iron", 7), false) == 7,
            "stock a mobile chest between drums");
        int joined = Bonds.join(world, pos(3, 7, 19), pos(7, 7, 19));
        test.expect(joined == 4, "one glued beam under two hooks · " + joined + " faces");
        for (int i = 0; i < 3; i++) wrench(7, 8, 19, true);
        speed(2, 8, 19, 128);
        speed(6, 8, 19, 128);
        speed(18, 8, 20, 128);
        speed(27, 2, 28, 256);
        speed(9, 2, 20, 64);
        test.expect(drive(28, 2, 28).limit() == 384 && drive(3, 4, 5).limit() == 64,
            "new drums have 384 sections while a piston rack keeps its own limit");
        test.when(() -> crossing(3, 14), 24, () -> test.expect(crossing(3, 14),
            "the bare side carriage slides independently of the locked platform"));
    }

    private void travelling() {
        var ram = drive(3, 4, 5);
        test.expect(ram.length() >= 1 && ram.length() <= 2 && is(3, 4, 5 + ram.length(), HEAD),
            "a turning screw advances by timed single steps");
        test.expect(drive(2, 6, 15).gripping() && is(2, 4, 15, CARRIAGE),
            "the powered pad locks the load against a running gantry");
        var issue = drive(2, 3, 15).issue();
        test.expect(issue != null && issue.block().equals(STICKER) && issue.pos() == pos(2, 6, 15)
            && issue.reason().contains("sticker"), "a locked gantry identifies the actual pad · " + issue);
    }

    private void shared(int length, String label) {
        var a = drive(3, 8, 19);
        var b = drive(7, 8, 19);
        var chest = MobileHold.at(world, x + 4, y + 7 - length, z + 19);
        test.expect(chest != null && chest.contents().size() == 1 && chest.contents().getFirst().getQuantity() == 7,
            "one intact shared chest · " + label);
        test.expect(a.drums() == 2 && b.drums() == 2 && a.position() == length && b.position() == length
            && (length == 0 || is(3, 8 - length, 19, HOOK) && is(7, 8 - length, 19, HOOK))
            && is(3, 7 - length, 19, STONE) && is(5, 7 - length, 19, DIRT) && is(7, 7 - length, 19, STONE)
            && Bonds.group(world, pos(3, 7 - length, 19)).length == 5,
            label + " · " + a.position() + " " + a.status() + " / " + b.position() + " " + b.status());
    }

    private void output(int speed) {
        var networks = KineticNetworks.of(world);
        var source = networks.node(x + 9, y + 2, z + 20);
        var first = networks.node(x + 10, y + 4, z + 20);
        var second = networks.node(x + 12, y + 4, z + 20);
        test.expect(source != null && first != null && second != null && first.speed() == speed && second.speed() == speed
            && source.network().stress() == Math.abs(speed) * 8
            && (speed != 0) == (first.network() == source.network()) && (speed != 0) == (second.network() == source.network()),
            "braked screw shares power and stress with a drill on each carriage type at " + speed + " RPM · "
                + (source == null ? "no source" : source.network().stress() + " SU")
                + " · " + (first == null ? "missing" : first.speed()) + " / " + (second == null ? "missing" : second.speed()));
    }

    private void out() {
        output(64);
        speed(9, 2, 20, -64);
        shared(4, "two drums lower a bonded load once and respect the shorter travel limit");
        put(7, 8, 20, SIGNAL, UP);
        test.expect(drive(19, 4, 11).length() == 0 && drive(19, 4, 11).status().equals("Home"),
            "opposite motor at its starting speed holds the piston home · " + drive(19, 4, 11).status());
        wrench(19, 4, 11, false);
        test.expect(drive(3, 4, 5).length() == 3 && is(3, 4, 6, ROD) && is(3, 4, 7, ROD)
            && is(3, 4, 8, HEAD) && is(3, 4, 9, STONE) && is(3, 4, 10, DIRT),
            "three poles push a two-block row to its end stop in order");
        test.expect(is(9, 4, 8, STICKY_HEAD) && is(9, 4, 9, CHASSIS) && is(10, 4, 9, CHASSIS)
            && is(9, 4, 10, STONE) && is(10, 4, 10, DIRT), "sticky ram moves the whole platform");
        test.expect(is(8, 4, 10, STICKER) && drive(8, 4, 10).gripping() && is(7, 4, 10, STONE)
            && is(7, 4, 7, BlockType.EMPTY_KEY), "a gripping pad carries loose cargo on its face for three steps");
        put(8, 5, 10, SIGNAL, UP);
        test.expect(Blocks.state(world, x + 11, y + 4, z + 10).equals("On")
            && Blocks.state(world, x + 12, y + 4, z + 10).equals("Level15"), "a touching load lights the rear signal display");
        test.expect(is(10, 5, 10, CONTACT) && drive(10, 5, 10).reversed()
            && SignalInputs.level(world, x + 11, y + 6, z + 10) == 15,
            "the platform carries an inverted contact to a fixed facing receiver and lights its side display · "
                + is(10, 5, 10, CONTACT) + " · " + SignalInputs.level(world, x + 11, y + 6, z + 10));
        var read = SignalReadings.read(world, x + 9, y + 4, z + 5, SignalReadings.Kind.ACTIVITY);
        test.expect(read != null && read.level() == 15, "full piston travel is visible on a machine reader");
        test.expect(SignalInputs.level(world, x + 15, y + 4, z + 5) == 15 && drive(15, 4, 5).length() == 0,
            "a sustained control signal brakes the drive");
        test.expect(drive(22, 4, 5).length() == 0 && drive(22, 4, 5).status().contains("poles"), "no rack means no travel");
        test.expect(parked(7, 3, 14) && parked(2, 4, 15) && is(2, 5, 16, STONE),
            "one rail carries independent cars and stops each at the end");
        var drum = drive(13, 8, 16);
        test.expect(drum.length() == 4 && drum.loaded() && is(13, 7, 16, ROPE) && is(13, 4, 16, HOOK)
            && is(13, 3, 16, CHASSIS) && is(13, 3, 17, STONE) && is(13, 3, 18, DIRT),
            "a mounted load descends to the selected four-cell stop");
        var copy = LinearDrive.CODEC.decode(LinearDrive.CODEC.encode(drum, new ExtraInfo()), new ExtraInfo());
        test.expect(copy.loaded() && copy.limit() == 4 && copy.length() == 4 && copy.clone().loaded(),
            "save and clone retain wound length, load and stop");
        var rope = LinearPart.at(world, pos(13, 5, 16));
        var saved = LinearPart.CODEC.decode(LinearPart.CODEC.encode(rope, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.owner() == pos(13, 8, 16) && saved.index() == 3 && saved.clone().owner() == saved.owner(),
            "a loaded rope section keeps its exact owner and distance");
        test.expect(drive(19, 8, 16).length() == 4 && is(19, 4, 16, HOOK) && is(24, 4, 16, HOOK),
            "free hooks land on both a platform and ordinary stone");
        var latch = drive(24, 8, 16);
        var savedLatch = LinearDrive.CODEC.decode(LinearDrive.CODEC.encode(latch, new ExtraInfo()), new ExtraInfo());
        test.expect(latch.caught() && savedLatch.caught() && savedLatch.clone().caught(),
            "a free hook remembers landing on the same loose stone");
        test.expect(drive(19, 8, 20).caught(), "the second hook lands with a block to collect");
        air(19, 3, 20);
        put(19, 3, 20, DIRT, UP);
        test.expect(!drive(19, 8, 20).caught(), "replacing a landed block releases the hook");
        test.expect(Inspector.inspect(world, x + 13, y + 5, z + 16).stream().anyMatch(s -> s.contains("Travel 4 / 4")),
            "probing a middle rope section reports its drum travel");
        wrench(9, 4, 7, false);
        test.expect(drive(9, 4, 5).limit() == 2, "a section sets the precise next stop");
        air(16, 4, 5);
        put(22, 4, 4, POLE, SOUTH);
        put(5, 3, 16, SIGNAL, UP);
    }

    private void unlock() {
        // Allow the new source to reach the next signal step before releasing the mechanical lock.
        test.expect(SignalInputs.level(world, x + 5, y + 3, z + 15) == 15
            && drive(2, 3, 15).status().equals("Signal brake"), "the middle section has braked the whole screw");
        wrench(2, 6, 15, false);
    }

    private void obstructed() {
        speed(2, 8, 19, -128);
        speed(6, 8, 19, -128);
        test.expect(drive(15, 4, 5).length() == 0 && is(15, 4, 6, ADHESIVE) && is(15, 5, 6, STONE)
            && is(15, 5, 7, FIXED), "a blocked wing jams before any part moves");
        var issue = drive(15, 4, 5).issue();
        var report = Inspector.inspect(world, x + 15, y + 4, z + 5);
        test.expect(issue != null && issue.pos() == pos(15, 5, 7) && issue.block().equals(FIXED)
            && report.contains(issue.location()) && report.stream().anyMatch(s -> s.contains("Elevator Pulley")),
            "a jammed wing reports the obstructing block and its actual coordinates · " + report);
        test.expect(drive(22, 4, 5).issue() != null && drive(22, 4, 5).issue().pos() == pos(22, 4, 6),
            "an immovable root has its own attachment error");
        test.expect(drive(22, 4, 5).length() == 0 && is(22, 4, 6, FIXED), "a fixed pulley cannot be pushed by a new pole");
        test.expect(is(2, 4, 15, CARRIAGE), "the braked screw holds the carriage when the pad releases");
        test.expect(!drive(2, 6, 15).gripping(), "a held signal does not retrigger a sticker");
        air(15, 5, 7);
        air(22, 4, 6);
        air(5, 3, 16);
        wrench(11, 4, 10, false);
        test.when(() -> crossing(4, 15), 24, () -> test.expect(crossing(4, 15),
            "the released carriage and chassis slide together without masking ordinary stone"));
    }

    private void released() {
        output(-64);
        speed(9, 2, 20, 0);
        air(14, 1, 20);
        shared(4, "a signal on one pulley holds the entire returning load");
        put(5, 4, 19, FIXED, UP);
        air(7, 8, 20);
        test.expect(drive(19, 4, 5).length() == 2 && is(19, 4, 8, GRASS),
            "two rear poles push a grass block intact · " + drive(19, 4, 5).status());
        test.expect(is(15, 4, 9, ADHESIVE) && is(15, 5, 9, STONE) && is(22, 4, 6, HEAD),
            "both jammed drives restart without replacing the load");
        test.expect(drive(15, 4, 5).issue() == null && drive(22, 4, 5).issue() == null,
            "a clear path removes stale errors from both pistons");
        test.expect(parked(7, 4, 15) && is(7, 5, 15, CHASSIS) && is(7, 5, 16, STONE)
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 7, y + 5, z + 15)),
            "the released load crosses an opposite-facing screw segment");
        test.expect(Blocks.state(world, x + 12, y + 4, z + 10).equals(Blocks.DEFAULT_STATE),
            "an inverted contact suppresses the occupied output");
        test.expect(is(8, 4, 10, STICKER) && !drive(8, 4, 10).gripping(),
            "a station signal releases the pad on the stopped platform");
        put(13, 4, 17, FIXED, UP);
        speed(2, 4, 5, -128);
        wrench(9, 4, 5, false);
        speed(14, 4, 5, -128);
        wrench(4, 3, 15, false);
        speed(12, 8, 16, -128);
        speed(18, 8, 16, -128);
        speed(23, 8, 16, -128);
        speed(18, 8, 20, -128);
    }

    private void home() {
        output(0);
        put(12, 5, 20, "Rock_Calcite", UP);
        test.expect(Drills.sample(world, x + 12, y + 4, z + 20), "sample a material on the same drill that used the side output");
        air(12, 5, 20);
        put(13, 5, 20, "Rock_Calcite", UP);
        put(14, 5, 20, STONE, UP);
        speed(9, 2, 20, 128);
        shared(4, "an obstructed beam leaves both hooks and all bonds at the stop");
        air(5, 4, 19);
        speed(6, 8, 19, 128);
        test.expect(drive(19, 4, 11).length() == 2 && is(19, 4, 14, STONE),
            "one wrench reversal pushes stone two spaces · " + drive(19, 4, 11).status());
        test.expect(drive(3, 4, 5).length() == 0 && is(3, 4, 9, STONE) && is(3, 4, 10, DIRT),
            "normal retraction leaves the pushed row in place");
        test.expect(drive(9, 4, 5).length() == 0 && drive(9, 4, 5).reversed()
            && is(9, 4, 6, CHASSIS) && is(10, 4, 7, DIRT) && is(9, 4, 7, STONE),
            "wrench reversal pulls the chassis and both rows home");
        test.expect(is(8, 4, 7, STICKER) && !drive(8, 4, 7).gripping()
            && is(7, 4, 10, STONE) && is(7, 4, 7, BlockType.EMPTY_KEY),
            "the released pad goes home without dragging or duplicating its parcel");
        test.expect(is(15, 4, 6, ADHESIVE) && is(15, 5, 6, STONE), "negative rotation pulls back the adhesive assembly");
        test.expect(parked(2, 4, 15) && parked(2, 3, 14) && is(2, 5, 16, STONE),
            "wrenching the middle screw returns both cars");
        test.expect(drive(13, 8, 16).length() == 4 && is(13, 4, 16, HOOK) && is(13, 3, 17, STONE)
            && is(13, 4, 17, FIXED), "a blocked hoist restores its hook and every cargo block");
        test.expect(drive(19, 8, 16).length() == 0 && is(19, 7, 16, CHASSIS) && is(19, 7, 17, STONE)
            && is(24, 7, 16, STONE) && is(24, 3, 16, BlockType.EMPTY_KEY),
            "descending free hooks lift both marked loads and the plain blocks they land on");
        test.expect(drive(19, 8, 20).length() == 0 && is(19, 3, 20, DIRT) && is(19, 7, 20, BlockType.EMPTY_KEY),
            "the replacement stays where it was placed");
        var contact = SignalOutputs.source(Blocks.type(world, x + 11, y + 4, z + 10));
        test.expect(contact != null && contact.sample(world, x + 11, y + 4, z + 10).equals(SignalOutputs.Output.except(15, WEST)),
            "a clear inverted contact emits everywhere except the sensing face");
        test.expect(is(10, 5, 7, CONTACT) && drive(10, 5, 7).reversed()
            && SignalInputs.level(world, x + 11, y + 6, z + 10) == 0,
            "the contact rides home without picking up its partner and releases the side display");
        long a = pos(22, 1, 13), b = pos(23, 1, 13);
        put(22, 1, 13, CONTACT, EAST);
        put(23, 1, 13, STONE, UP);
        var pair = SignalOutputs.source(Blocks.type(world, x + 22, y + 1, z + 13));
        test.expect(pair != null && pair.sample(world, x + 22, y + 1, z + 13).level() == 0,
            "a new contact ignores an ordinary wall");
        air(23, 1, 13);
        put(23, 1, 13, CONTACT, UP);
        test.expect(pair != null && pair.sample(world, x + 22, y + 1, z + 13).level() == 0,
            "a contact ignores an unaligned partner");
        wrench(22, 1, 13, false);
        test.expect(!BlockMotion.carry(world, new long[]{a}, EAST) && drive(22, 1, 13).reversed(),
            "a refused landing leaves both settings alone");
        test.expect(BlockMotion.carry(world, new long[]{a, b}, EAST) && drive(23, 1, 13).reversed()
            && !drive(24, 1, 13).reversed(), "overlapping contacts keep their own settings");
        air(13, 4, 17);
        wrench(9, 4, 5, false);
        speed(14, 4, 5, 0);
    }

    private void rescued() {
        shared(4, "opposing drums do not tear a load apart");
        test.expect(drive(3, 8, 19).status().contains("Match pulley"), "report conflicting pulley directions");
        speed(6, 8, 19, 0);
        test.expect(is(13, 7, 16, CHASSIS) && is(13, 7, 17, STONE) && is(13, 7, 18, DIRT),
            "the hoist completes the same pickup after the obstruction is removed");
        test.expect(is(9, 4, 7, STICKY_HEAD) && is(10, 4, 9, DIRT), "a new stroke uses the two-cell stop");
        test.expect(drive(15, 4, 5).length() == 0, "zero RPM remains stationary");
        wrench(9, 4, 7, true);
        test.expect(drive(9, 4, 5).released(), "a crouching wrench releases the extended sticky face");
        speed(8, 4, 5, -128);
        speed(12, 8, 16, 128);
        speed(14, 4, 5, 128);
    }

    private void breakage() {
        test.expect(drive(9, 4, 5).length() == 0 && !drive(9, 4, 5).released() && is(9, 4, 8, CHASSIS)
            && is(10, 4, 9, DIRT), "empty return leaves the platform behind and resets the grip at home");
        test.expect(is(13, 6, 16, ROPE) && is(15, 4, 7, ROD), "both telescoping lines are extended before breakage");
        put(13, 6, 16, STONE, UP);
        air(15, 4, 5);
    }

    private void tripped() {
        shared(0, "the shared lift retracts through both former hook positions");
        test.expect(is(3, 3, 19, BlockType.EMPTY_KEY) && is(7, 3, 19, BlockType.EMPTY_KEY),
            "lifting a shared beam leaves no duplicate stones");
        var drum = drive(13, 8, 16);
        test.expect(drum.tripped() && drum.length() == 0 && is(13, 6, 16, STONE) && is(13, 4, 16, BlockType.EMPTY_KEY)
            && is(13, 3, 16, CHASSIS), "breaking a rope trips its motor and preserves the replacement and cargo");
        test.expect(is(15, 4, 6, BlockType.EMPTY_KEY) && is(15, 4, 8, BlockType.EMPTY_KEY)
            && is(15, 4, 9, ADHESIVE) && is(15, 5, 9, STONE), "base removal clears only its own generated sections");
        air(13, 6, 16);
        wrench(13, 8, 16, false);
    }

    private void restored() {
        test.expect(!drive(13, 8, 16).tripped() && is(13, 4, 16, HOOK) && is(13, 3, 16, CHASSIS),
            "a reset drum can lower a fresh hook to the waiting chassis");
        speed(12, 8, 16, -128);
    }

    private void finish() {
        var drill = Drills.at(world, x + 14, y + 4, z + 20);
        var observed = new StringBuilder();
        for (int i = 10; i <= 14; i++) {
            var at = Drills.at(world, x + i, y + 4, z + 20);
            var shaft = drive(i, 2, 20);
            observed.append(" [").append(i).append(" ").append(shaft.status()).append(" ")
                .append(shaft.issue()).append(" ").append(at == null ? "-" : at.material()).append(" ")
                .append(Blocks.type(world, x + i, y + 5, z + 20).getId()).append("]");
        }
        test.expect(drill != null && "Rock_Calcite".equals(drill.material()) && is(14, 3, 20, MobileWorkshop.CAR)
            && is(13, 5, 20, BlockType.EMPTY_KEY) && is(14, 5, 20, STONE),
            "a normal shaft drill travels with its carriage and cuts only sampled material · " + observed);
        DroppedItems.collect(world, new Vector3d(x + 9, 0, z + 19), new Vector3d(x + 16, y + 8, z + 22),
            ContainerPort.of(new SimpleItemContainer((short) 6)));
        var longLine = drive(28, 2, 28);
        var tip = LinearPart.at(world, pos(28, -y, 28));
        var saved = LinearDrive.CODEC.decode(LinearDrive.CODEC.encode(longLine, new ExtraInfo()), new ExtraInfo());
        test.expect(longLine.length() == y + 2 && saved.length() == y + 2 && longLine.position() == y + 2
            && tip != null && LinearPart.CODEC.decode(LinearPart.CODEC.encode(tip, new ExtraInfo()), new ExtraInfo()).index() == y + 2
            && is(28, -y, 28, HOOK) && is(28, 1 - y, 28, ROPE)
            && Fluids.isSource(Fluids.fluid(world, x + 28, 1, z + 28)),
            "a long cable crosses water and saves its hook at the world floor · " + longLine.position() + " " + longLine.status());
        air(28, 2, 28);
        air(27, 2, 28);
        Fluids.set(world, x + 28, 1, z + 28, null, 0);
        test.expect(is(13, 7, 16, CHASSIS) && is(13, 7, 18, DIRT) && is(13, 3, 16, BlockType.EMPTY_KEY),
            "the repaired hoist returns its original cargo without duplication");
        test.expect(DroppedItems.within(world, new Vector3d(x + 1, y, z + 1), new Vector3d(x + 26, y + 10, z + 19)).isEmpty(),
            "travel, direction changes and cleanup emit no dropped items");
        clear();
    }
}
