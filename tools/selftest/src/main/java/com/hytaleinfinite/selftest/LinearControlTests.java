package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionGroup;
import com.hytaleinfinite.kinetic.motion.MotionControl;
import com.hytaleinfinite.kinetic.motion.StopMode;
import com.hytaleinfinite.kinetic.motion.MotionPlacement;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** Real motors, inventory transfers and motion pictures, including a break between two committed cells. */
final class LinearControlTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String WALL = "Kinetic_Elevator_Pulley";
    private static final String STONE = "Rock_Stone";
    private static final String COBBLE = "Rock_Stone_Cobble";
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String BOX = MobileWorkshop.CHEST;
    private static final String TANK = MobileWorkshop.TANK;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private ItemPort original;
    private boolean stopped, inline, reversed, continuous, watchedHook, watchedGantry;
    private boolean reloadedDrill, watchedDrill;
    private Ref<EntityStore> hook;
    private List<Ref<EntityStore>> rack = List.of(), bench = List.of(), bridge = List.of(), tankRig = List.of();
    private double turnaround;

    LinearControlTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        stopModes();
        test.step(12, this::build);
        test.step(12, this::buildTools);
        test.step(21, this::start);
        test.step(21, this::startTools);
        test.step(21, () -> test.expect(MotionControl.configure(world, pos(4, 3, 19), StopMode.HOME)
                && LinearDrive.at(world, x + 2, y + 3, z + 19).stopMode() == StopMode.HOME
                && LinearDrive.at(world, x + 5, y + 3, z + 19).stopMode() == StopMode.HOME,
            "one middle shaft applies home mode to the entire gantry"));
        test.step(44, this::enable);
        test.step(65, this::unblock);
        test.step(65, this::unblockTools);
        for (int t = 66; t < 155; t++) test.step(t, this::watchTools);
        for (int t = 66; t < 155; t++) test.step(t, this::watch);
        test.step(92, this::restart);
        test.step(155, this::out);
        test.step(155, this::toolsOut);
        for (int t = 156; t < 220; t++) test.step(t, this::watchGantry);
        test.step(167, this::dismantle);
        test.step(225, this::returnTrip);
        test.step(225, this::toolsHome);
        test.step(305, this::home);
        test.step(370, this::finish);
        test.step(373, this::released);
        test.step(375, this::clear);
        // Taking down even an empty mobile tank returns one shell on the following world pass.
        test.step(382, () -> DroppedItems.collect(world, new Vector3d(x + 13, y, z + 3),
            new Vector3d(x + 20, y + 10, z + 10), ContainerPort.of(new SimpleItemContainer((short) 4))));
        return 383;
    }

    private long pos(int i, int h, int j) {
        return BlockPos.pack(x + i, y + h, z + j);
    }

    private void put(int i, int h, int j, String id, Direction face) {
        test.place(x + i, y + h, z + j, id, face);
    }

    private boolean is(int i, int h, int j, String name) {
        var type = Blocks.withoutState(Blocks.type(world, x + i, y + h, z + j));
        return type != null && name.equals(type.getId());
    }

    private void remove(int i, int h, int j) {
        Blocks.place(world, x + i, y + h, z + j, "air", UP);
    }

    private void clear() {
        for (int i = 1; i <= 25; i++) {
            for (int j = 1; j <= 22; j++) {
                for (int h = 10; h >= 1; h--) {
                    if (Blocks.type(world, x + i, y + h, z + j) != BlockType.EMPTY) remove(i, h, j);
                    if (Fluids.fluid(world, x + i, y + h, z + j) != null) Fluids.set(world, x + i, y + h, z + j, null, 0);
                }
            }
        }
    }

    private void wrench(int i, int h, int j, boolean crouch) {
        test.expect(LinearMotion.adjust(world, x + i, y + h, z + j, crouch) != null, "operate motion control at " + i + "/" + h + "/" + j);
    }

    private void speed(int i, int h, int j, int rpm) {
        test.expect(KineticSource.set(world, x + i, y + h, z + j, rpm), "set motion motor " + i + " to " + rpm);
    }

    private LinearDrive piston() { return LinearDrive.at(world, x + 5, y + 4, z + 6); }
    private LinearDrive drum() { return LinearDrive.at(world, x + 15, y + 9, z + 6); }

    private int count(int i, int h, int j, String id) {
        var box = MobileHold.at(world, x + i, y + h, z + j);
        return box == null ? -1 : box.contents().stream().filter(s -> id.equals(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private boolean faces(int i, int h, int j, Direction face) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x + i, y + h, z + j), 0, 1, 0)) == face;
    }

    /** No Work Carriage. Each head is bonded to the actual store on its own drive. */
    private void buildTools() {
        for (int i = 2; i <= 5; i++) {
            put(i, 3, 19, GANTRY, EAST);
            put(i, 3, 20, STONE, UP);
        }
        put(2, 4, 19, CARRIAGE, UP);
        put(2, 5, 19, BOX, UP);
        put(2, 5, 20, MobileWorkshop.DEPLOYER, DOWN);
        put(2, 5, 18, STICKY, SOUTH); // Competing nose on the very same chest.

        put(14, 6, 14, POLE, SOUTH);
        put(14, 6, 15, POLE, SOUTH);
        var base = new Vector3i(x + 14, y + 6, z + 16);
        test.expect(Blocks.place(world, base.x, base.y, base.z, STICKY, MotionPlacement.align(world, base, STICKY, SOUTH)),
            "fit drilling piston");
        put(15, 6, 16, CONTROL, EAST);
        put(14, 6, 17, BOX, UP);
        put(14, 6, 18, MobileWorkshop.DRILL, SOUTH);
        put(15, 6, 17, STONE, UP);
        put(15, 6, 18, WALL, UP);
        for (int j = 19; j <= 21; j++) put(14, 6, j, STONE, UP);

        test.expect(Blocks.place(world, x + 21, y + 9, z + 18, PULLEY, RotationTuple.NONE), "fit drilling pulley");
        put(21, 8, 18, BOX, UP);
        put(21, 7, 18, MobileWorkshop.DRILL, DOWN);
        for (int h = 4; h <= 6; h++) put(21, h, 18, STONE, UP);
    }

    private void startTools() {
        test.expect(Bonds.join(world, pos(2, 5, 19), pos(2, 5, 20)) == 1
                && Bonds.join(world, pos(14, 6, 17), pos(14, 6, 18)) == 1
                && Bonds.join(world, pos(14, 6, 17), pos(15, 6, 17)) == 1
                && Bonds.join(world, pos(21, 8, 18), pos(21, 7, 18)) == 1, "bond three working loads");
        var supply = ItemLookup.find(world, x + 2, y + 5, z + 19, UP);
        test.expect(MobileWorkshop.adjust(world, x + 21, y + 8, z + 18, true) != null
            && MobileHold.at(world, x + 21, y + 8, z + 18).waitForSpace(), "choose to wait for space on the pulley");
        var full = ItemLookup.find(world, x + 21, y + 8, z + 18, UP);
        int filled = 0;
        for (int i = 0; full != null && i < MobileHold.SLOTS; i++) filled += full.insert(new ItemStack(TANK, 1), false);
        test.expect(supply != null && supply.insert(new ItemStack(STONE, 5), false) == 5
            && filled == MobileHold.SLOTS, "stock the builder and fill every slot above the down drill");
        wrench(21, 9, 18, true);
        wrench(21, 9, 18, true);
        put(1, 3, 19, MOTOR, EAST);
        put(13, 6, 16, MOTOR, EAST);
        put(20, 9, 18, MOTOR, EAST);
        speed(1, 3, 19, 128);
        speed(13, 6, 16, 128);
        speed(20, 9, 18, 128);
    }

    private void unblockTools() {
        test.expect(is(2, 4, 19, CARRIAGE) && count(2, 5, 19, STONE) == 5 && is(2, 4, 20, BlockType.EMPTY_KEY),
            "two carriers cannot move or spend from the same builder");
        test.expect(poles(world, x + 14, y + 6, z + 16) == 2 && count(14, 6, 17, COBBLE) == 0 && is(14, 6, 19, STONE),
            "an obstructed wing prevents even the leading drill from cutting");
        test.expect(is(21, 6, 18, STONE) && count(21, 8, 18, TANK) == MobileHold.SLOTS,
            "a full pulley chest holds the drill above untouched rock");
        remove(2, 5, 18);
        remove(15, 6, 18);
        var full = ItemLookup.find(world, x + 21, y + 8, z + 18, UP);
        int taken = 0;
        while (full != null && taken < MobileHold.SLOTS) {
            var stack = full.extract(1, s -> TANK.equals(s.getItemId()), false);
            if (ItemStack.isEmpty(stack)) break;
            taken += stack.getQuantity();
        }
        test.expect(taken == MobileHold.SLOTS, "unload every shell to release the drill");
    }

    private void watchTools() {
        long bit = pos(14, 6, 18);
        if (!reloadedDrill && "Working".equals(MobileWorkshop.mountedAction(world, bit))) {
            reloadedDrill = true;
            test.expect(CabinGlueTests.reload(world, bit, ChunkStore.REGISTRY.getData().getComponentType("KineticMobileTool"), null),
                "reload a working piston bit during windup");
        }
        if (!watchedDrill && GantryDisplays.hidden(world, pos(21, 6, 18))) {
            watchedDrill = true;
            test.expect(GantryDisplays.entities(world, pos(21, 7, 18)).size() == 2 && faces(21, 6, 18, DOWN),
                "the descending drill and chest travel together with the bit pointing down");
        }
    }

    private void toolsOut() {
        var arm = LinearDrive.at(world, x + 14, y + 6, z + 16);
        var hoist = LinearDrive.at(world, x + 21, y + 9, z + 18);
        boolean paved = true;
        for (int i = 2; i <= 5; i++) paved &= is(i, 4, 20, STONE);
        test.expect(paved && is(5, 4, 19, CARRIAGE) && count(5, 5, 19, STONE) == 1
            && Bonds.linked(world, pos(5, 5, 19), pos(5, 5, 20)),
            "ordinary gantry places one paid block at each stop including the end");
        test.expect(GantryDisplays.mounted(world, pos(5, 4, 19)), "home mode leaves a remote carriage attached at the end");
        test.expect(reloadedDrill && arm.length() == 2 && is(14, 6, 20, MobileWorkshop.DRILL) && faces(14, 6, 20, SOUTH)
            && count(14, 6, 19, COBBLE) == 2 && is(14, 6, 21, STONE) && is(15, 6, 19, STONE),
            "inline piston drill cuts exactly two blocks after reload · " + arm.status() + " length " + arm.length());
        test.expect(watchedDrill && hoist.length() == 2 && count(21, 6, 18, COBBLE) == 2 && is(21, 4, 18, STONE),
            "pulley cuts two blocks and leaves the floor · " + hoist.status() + " length " + hoist.length());
        wrench(15, 6, 16, false);
        wrench(15, 6, 16, true);
        speed(1, 3, 19, -128);
        speed(20, 9, 18, -128);
    }

    private void toolsHome() {
        test.expect(poles(world, x + 14, y + 6, z + 16) == 2 && Bonds.group(world, pos(14, 6, 19)).length == 3
            && is(14, 6, 17, BlockType.EMPTY_KEY) && count(14, 6, 19, COBBLE) == 2,
            "dismantling the drill frame returns its poles and leaves the bonded take in place");
        test.expect(is(2, 4, 19, CARRIAGE) && count(2, 5, 19, STONE) == 1 && count(21, 8, 18, COBBLE) == 2
            && is(21, 7, 18, MobileWorkshop.DRILL) && faces(21, 7, 18, DOWN) && is(21, 6, 18, BlockType.EMPTY_KEY),
            "both reverse trips restore the original facing without repeated spending or cutting");
        test.expect(!GantryDisplays.mounted(world, pos(2, 4, 19)) && !GantryDisplays.mounted(world, pos(2, 5, 20))
                && Bonds.selectable(world, pos(2, 5, 19)), "the returning carriage releases its editable load only at home");
        for (int[] p : new int[][]{{2, 5, 19}, {14, 6, 19}, {21, 8, 18}}) {
            var port = ItemLookup.find(world, x + p[0], y + p[1], z + p[2], UP);
            if (port != null) port.extract(64, s -> true, false);
        }
    }

    private void stopModes() {
        test.step(12, () -> {
            for (int j = 1; j <= 3; j++) put(10, 7, j, POLE, SOUTH);
            var at = new Vector3i(x + 10, y + 7, z + 4);
            test.expect(Blocks.place(world, at.x, at.y, at.z, STICKY, MotionPlacement.align(world, at, STICKY, SOUTH)),
                "fit an independent landing test piston");
            put(9, 7, 4, MOTOR, EAST);
            put(11, 7, 4, CONTROL, EAST);
            put(10, 7, 5, STONE, UP);
            put(10, 8, 5, "Furniture_Crude_Candle", UP);
            put(10, 7, 7, WALL, UP);
            test.expect(Blocks.place(world, x + 19, y + 9, z + 3, PULLEY, RotationTuple.NONE), "fit home placement drum");
            put(18, 9, 3, MOTOR, EAST);
            put(19, 9, 4, CONTROL, SOUTH);
            put(19, 8, 3, STONE, UP);
        });
        test.step(21, () -> {
            test.expect("Place at stops".equals(MotionControl.placement(world, pos(11, 7, 4)))
                && "Place at stops".equals(MotionControl.placement(world, pos(19, 9, 4)))
                && "Place near start".equals(MotionControl.placement(world, pos(19, 9, 4))), "set independent landing modes on fixed panels");
            wrench(19, 9, 3, true);
            wrench(19, 9, 3, true);
            speed(9, 7, 4, 128);
            speed(18, 9, 3, 128);
        });
        test.step(67, () -> {
            var arm = LinearDrive.at(world, x + 10, y + 7, z + 4);
            var rope = LinearDrive.at(world, x + 19, y + 9, z + 3);
            var saved = LinearDrive.CODEC.decode(LinearDrive.CODEC.encode(arm.clone(), new ExtraInfo()), new ExtraInfo());
            test.expect(arm.placed() && arm.position() == 1 && saved.placed() && saved.stopMode() == StopMode.PLACE
                && parkedDisplays(world, x + 10, y + 7, z + 4).isEmpty() && is(10, 7, 6, STONE),
                "blocked piston places the physical load and saves its latch · " + arm.status() + " " + arm.position());
            test.expect(!rope.placed() && rope.length() == 2 && rope.stopMode() == StopMode.HOME,
                "a home-only pulley keeps its outlying load attached");
            remove(10, 7, 7);
            speed(18, 9, 3, -128);
        });
        test.step(90, () -> {
            test.expect(is(10, 7, 6, STONE), "constant power does not restart a placed piston when the obstruction clears");
            speed(9, 7, 4, 0);
        });
        test.step(101, () -> {
            var rope = LinearDrive.at(world, x + 19, y + 9, z + 3);
            test.expect(rope.placed() && rope.position() == 0 && is(19, 8, 3, STONE), "a home-only pulley places on its return");
            speed(9, 7, 4, 128);
        });
        test.step(138, () -> {
            var arm = LinearDrive.at(world, x + 10, y + 7, z + 4);
            test.expect(BlockMotion.attachedTo(world, pos(10, 8, 8), pos(10, 7, 8)),
                "the piston takes its candle along across both stops without glue");
            test.expect(arm.placed() && arm.length() == 3 && is(10, 7, 8, STONE),
                "restarting the shaft reassembles and lands the piston at its limit");
        });
    }

    private void build() {
        for (int j = 2; j <= 5; j++) put(5, 4, j, POLE, SOUTH);
        var base = new Vector3i(x + 5, y + 4, z + 6);
        test.expect(Blocks.place(world, base.x, base.y, base.z, STICKY, MotionPlacement.align(world, base, STICKY, SOUTH)),
            "fit sticky piston");
        var at = new Vector3i(x + 6, y + 4, z + 6);
        var facing = MotionPlacement.align(world, at, CONTROL, NORTH);
        test.expect(Direction.of(Blocks.rotate(facing, 0, 1, 0)) == EAST
            && Blocks.place(world, at.x, at.y, at.z, CONTROL, facing), "panel faces out from the side of a piston");
        put(5, 4, 7, STONE, UP);
        put(5, 5, 7, "Soil_Dirt", UP);
        put(6, 4, 7, BOX, UP);
        put(7, 4, 7, CONTROL, EAST);
        put(6, 4, 8, WALL, UP);

        for (int i : new int[]{15, 23}) {
            test.expect(Blocks.place(world, x + i, y + 9, z + 6, PULLEY, RotationTuple.NONE), "fit pulley");
        }
        put(15, 9, 7, CONTROL, SOUTH);
        put(15, 8, 6, STONE, UP);
        put(16, 8, 6, TANK, UP);
        put(16, 7, 6, WALL, UP);
        put(23, 4, 6, BOX, UP);
        test.expect(Blocks.place(world, x + 23, y + 9, z + 12, PULLEY, RotationTuple.NONE), "fit independent release test");
        put(23, 8, 12, STONE, UP);

        for (int i = 3; i <= 9; i++) put(i, 3, 15, GANTRY, EAST);
        put(5, 2, 15, CONTROL, DOWN);
        put(3, 4, 15, CARRIAGE, UP);
        put(3, 5, 15, STONE, UP);
        put(3, 5, 16, CONTROL, SOUTH);
        put(3, 3, 14, CARRIAGE, NORTH);
        int i = 10;
        for (String tool : new String[]{MobileWorkshop.PLOUGH, MobileWorkshop.ROLLER, MobileWorkshop.SAW, MobileWorkshop.DEPLOYER}) {
            put(i++, 3, 21, tool, SOUTH);
        }
    }

    private void start() {
        for (int i = 10; i <= 13; i++) {
            test.expect(BlockMotion.movable(world, pos(i, 3, 21)), "registered interactive mobile head travels at " + i);
        }
        test.expect(!BlockMotion.movable(world, pos(6, 4, 7)) && !BlockMotion.movable(world, pos(16, 8, 6)),
            "a generic block move cannot erase either hold");
        wrench(6, 4, 6, false);
        wrench(15, 9, 7, false);
        wrench(5, 2, 15, false);
        wrench(3, 5, 16, false);
        test.expect(BlockMotion.movable(world, pos(3, 5, 16)) && paused(world, new long[]{pos(3, 5, 16)})
                && !paused(world, new long[]{pos(7, 4, 7)}), "use interaction permits a latched panel to travel");
        for (int n = 0; n < 3; n++) {
            wrench(15, 9, 6, true);
            wrench(23, 9, 12, true);
        }
        test.expect(Bonds.join(world, pos(5, 5, 7), pos(6, 4, 7)) == 2 && Bonds.join(world, pos(15, 8, 6), pos(16, 8, 6)) == 1,
            "glue both offset holds to their frames");
        original = ItemLookup.find(world, x + 6, y + 4, z + 7, EAST);
        var single = ItemLookup.find(world, x + 23, y + 4, z + 6, UP);
        var tank = FluidLookup.find(world, x + 16, y + 8, z + 6, UP);
        test.expect(original != null && original.insert(new ItemStack(COPPER, 11), false) == 11
            && single != null && single.insert(new ItemStack(COPPER, 7), false) == 7
            && tank != null && tank.insert("Water", 2750, false) == 2750, "fill both boxes and the partly filled tank");
        put(4, 4, 6, MOTOR, EAST);
        put(14, 9, 6, MOTOR, EAST);
        put(22, 9, 6, MOTOR, EAST);
        put(22, 9, 12, MOTOR, EAST);
        put(2, 3, 15, MOTOR, EAST);
        speed(4, 4, 6, 128);
        speed(14, 9, 6, 128);
        speed(22, 9, 6, 128);
        speed(22, 9, 12, 128);
        speed(2, 3, 15, 128);
    }

    private void enable() {
        test.expect(piston().position() == 0 && drum().position() == 0 && piston().status().contains("control")
            && drum().status().contains("control") && is(3, 3, 14, CARRIAGE) && is(3, 4, 15, CARRIAGE),
            "manually stopped drives stay assembled at home");
        test.expect(Inspector.inspect(world, x + 15, y + 9, z + 7).stream().anyMatch(line -> line.contains("crouch")),
            "probe gives the disassembly gesture for a paused drum");
        rack = parkedDisplays(world, x + 5, y + 4, z + 6);
        bench = GantryDisplays.parked(world, pos(5, 4, 7));
        tankRig = GantryDisplays.parked(world, pos(15, 8, 6));
        var cable = parkedDisplays(world, x + 15, y + 9, z + 6);
        if (!cable.isEmpty()) hook = cable.getFirst();
        test.expect(rack.size() == 5 && cable.size() == 1 && scale(rack.getFirst()) == 0 && scale(hook) == 0
            && bench.size() == 2 && tankRig.size() == 1 && Bonds.selectable(world, pos(6, 4, 7)),
            "the two mounted loads are ready before their first stroke with the cap and hook stowed");
        wrench(6, 4, 6, false);
        wrench(15, 9, 7, false);
        wrench(5, 2, 15, false);
    }

    private boolean copper(int i, int h, int j, int amount) {
        var box = MobileHold.at(world, x + i, y + h, z + j);
        return box != null && !box.tank() && box.contents().size() == 1
            && COPPER.equals(box.contents().getFirst().getItemId()) && box.contents().getFirst().getQuantity() == amount;
    }

    private boolean water(int height) {
        var tank = MobileHold.at(world, x + 16, y + height, z + 6);
        return tank != null && tank.tank() && tank.amount() == 2750 && "Water".equals(tank.fluid())
            && Bonds.linked(world, pos(16, height, 6), pos(15, height, 6));
    }

    private void unblock() {
        test.expect(piston().length() == 0 && drum().length() == 0 && copper(6, 4, 7, 11) && water(8)
            && original != null && original.canInsert() && poles(world, x + 5, y + 4, z + 6) == 4,
            "blocked wings leave the original inventory installed and every pole available");
        test.expect(is(3, 4, 15, CARRIAGE) && !is(3, 3, 14, CARRIAGE), "one moving brake holds only its own car");
        remove(6, 4, 8);
        remove(16, 7, 6);
    }

    private static Vector3d center(Ref<EntityStore> ref) {
        return ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
    }

    private static float scale(Ref<EntityStore> ref) {
        var size = ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType());
        return size == null ? -1 : size.getScale();
    }

    private void watch() {
        double slide = piston().position();
        if (!stopped && slide > .15 && slide < .95) {
            int j = 7 + piston().length();
            long root = pos(5, 4, j);
            var pictures = GantryDisplays.scenery(world, root);
            inline = pictures.size() == 2 && GantryDisplays.entities(world, root).size() == 2
                && pictures.stream().allMatch(ref -> Math.abs(center(ref).z - (z + 7.5 + slide)) < 1e-5);
            test.expect(rack.equals(displays(world, x + 5, y + 4, z + 6)) && !rack.isEmpty()
                && scale(rack.getFirst()) == 2 && bench.equals(GantryDisplays.entities(world, root)),
                "the original cap, poles, chest and brake leave together without respawning");
            test.expect(!Bonds.selectable(world, root) && MotionGroup.discover(world, root).length == 0
                && GantryDisplays.hidden(world, pos(7, 4, j)), "a moving arm is unavailable to another drive or glue edit");
            wrench(7, 4, j, false);
            stopped = true;
        }
        double p = drum().position();
        if (p <= .1 || p > 3.9) return;
        var line = displays(world, x + 15, y + 9, z + 6);
        if (line.isEmpty()) return;
        if (hook == null) hook = line.getFirst();
        if (!reversed && p > 1.25 && p < 1.9) {
            turnaround = p;
            wrench(15, 9, 6, false);
            reversed = true;
            test.expect(Math.abs(drum().position() - turnaround) < 1e-6, "reversing the drum keeps its exact winding");
        } else if (reversed && !continuous && p < turnaround - .05) {
            continuous = true;
            test.expect(turnaround - p < .7 && hook.equals(line.getFirst()), "the same hook winds back without snapping");
            wrench(15, 9, 6, false);
        }
        if (watchedHook || !(p > 2.15 && p < 2.9)) return;
        watchedHook = true;
        boolean exact = line.size() == 3 && hook.equals(line.getFirst());
        for (int i = 0; i < line.size(); i++) {
            var ref = line.get(i);
            var component = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
            String expected = "Kinetic_Sliding_Pulley_" + (i == 0 ? "Hook" : "Rope") + "_Down";
            exact &= component != null && expected.equals(component.getItemStack().getItemId())
                && center(ref).distanceSquared(x + 15.5, y + 9.5 - p + i, z + 6.5) < 1e-8;
        }
        long root = pos(15, 8 - drum().length(), 6);
        var scenes = GantryDisplays.scenery(world, root);
        test.expect(exact && scenes.size() == 1 && GantryDisplays.entities(world, root).size() == 1
            && scale(hook) == 2 && tankRig.equals(GantryDisplays.entities(world, root))
            && Math.abs(center(scenes.getFirst()).y - (y + 8.5 - p)) < 1e-5, "cable, hook, stone and filled tank share one winding");
        var saved = LinearDrive.CODEC.decode(LinearDrive.CODEC.encode(drum(), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.loaded() && Math.abs(saved.clone().position() - p) < 1e-6, "reload preserves fractional cable travel");
        speed(14, 9, 6, 0);
        test.expect(CabinGlueTests.reload(world, pos(15, 9, 6),
            ChunkStore.REGISTRY.getData().getComponentType("KineticLinearDrive"), null), "reload only the active pulley drive");
        test.later(6, () -> {
            double held = drum().position();
            var restored = GantryDisplays.scenery(world, root);
            test.expect(held > 2 && held < 3 && water(5) && restored.size() == 1
                    && Math.abs(center(restored.getFirst()).y - (y + 8.5 - held)) < 1e-5
                    && GantryDisplays.hidden(world, pos(16, 5, 6)),
                "a saved partial hoist restores its moving picture from the real bonded tank");
            speed(14, 9, 6, 128);
        });
    }

    private void restart() {
        test.expect(stopped && inline && piston().position() == 1 && copper(6, 4, 8, 11) && original != null && !original.canInsert()
            && paused(world, new long[]{pos(7, 4, 8)}) && displays(world, x + 5, y + 4, z + 6).isEmpty()
            && Bonds.selectable(world, pos(5, 4, 8)), "the moving button stops and exposes its entire cargo for editing");
        test.expect(!rack.isEmpty() && rack.equals(parkedDisplays(world, x + 5, y + 4, z + 6))
            && bench.equals(GantryDisplays.parked(world, pos(5, 4, 8))) && bench.size() == 2
            && center(rack.getFirst()).distanceSquared(x + 5.5, y + 4.5, z + 7.5) < 1e-8
            && center(bench.getFirst()).distanceSquared(x + 6.5, y + 4.5, z + 8.5) < 1e-8
            && "SlidingPaused".equals(Blocks.state(world, x + 7, y + 4, z + 8)),
            "the manual stop seats the same cap and load at exact cell centres with a live red button");
        wrench(7, 4, 8, false);
    }

    private void out() {
        var line = parkedDisplays(world, x + 15, y + 9, z + 6);
        test.expect(reversed && continuous && watchedHook && line.size() == 4 && hook.equals(line.getFirst())
            && center(hook).distanceSquared(x + 15.5, y + 5.5, z + 6.5) < 1e-8 && drum().length() == 4
            && tankRig.equals(GantryDisplays.parked(world, pos(15, 4, 6)))
            && water(4) && is(15, 5, 6, HOOK) && is(15, 6, 6, ROPE), "hook settles at the selected stop with its full cargo");
        test.expect(rack.equals(parkedDisplays(world, x + 5, y + 4, z + 6))
            && bench.equals(GantryDisplays.parked(world, pos(5, 4, 11))),
            "a restart keeps all four pole identities through conversion to the extended rack");
        test.expect(piston().length() == 4 && copper(6, 4, 11, 11) && Bonds.group(world, pos(5, 4, 11)).length == 3
            && is(7, 4, 11, CONTROL), "piston resumes the same bonded load");
        test.expect(is(23, 5, 6, HOOK) && copper(23, 4, 6, 7), "a free hook lands without pushing the loose chest");
        test.expect(is(23, 5, 12, HOOK) && is(23, 4, 12, STONE), "an attached stone follows its own hook");
        remove(23, 4, 12);
        put(23, 4, 12, "Soil_Dirt", UP);
        speed(22, 9, 12, -128);
        test.expect(is(9, 3, 14, CARRIAGE) && is(3, 4, 15, CARRIAGE), "the second car completes its full trip independently");
        wrench(6, 4, 6, true);
        test.expect(piston().length() == 4, "dismantling requires an explicit stop first");
        wrench(6, 4, 6, false);
        wrench(3, 5, 16, false);
        put(16, 5, 6, WALL, UP);
        speed(14, 9, 6, -128);
        speed(22, 9, 6, -128);
    }

    private void watchGantry() {
        if (watchedGantry) return;
        for (int i = 4; i <= 9; i++) {
            long car = pos(i, 4, 15);
            if (Math.abs(gantryOffset(world, car)) < .2) continue;
            watchedGantry = true;
            bridge = GantryDisplays.entities(world, car);
            test.expect(GantryDisplays.entities(world, car).size() == 2 && GantryDisplays.hidden(world, pos(i, 5, 16))
                && GantryDisplays.scenery(world, car).size() == 1, "button and upright keep pace with the travelling car");
            return;
        }
    }

    private void dismantle() {
        wrench(6, 4, 6, true);
        wrench(6, 4, 6, true);
        test.expect(piston().length() == 0 && piston().stock() == 0 && poles(world, x + 5, y + 4, z + 6) == 4
            && is(5, 4, 10, BlockType.EMPTY_KEY) && copper(6, 4, 11, 11), "dismantling twice returns each actual pole just once");
        wrench(6, 4, 6, false);
    }

    private void returnTrip() {
        test.expect(rack.stream().noneMatch(Ref::isValid) && bench.stream().noneMatch(Ref::isValid),
            "dismantling retires every original rack and chest display even on an immediate rebuild");
        test.expect(bridge.size() == 2 && bridge.equals(GantryDisplays.parked(world, pos(9, 4, 15)))
            && center(bridge.getFirst()).distanceSquared(x + 9.5, y + 4.5, z + 15.5) < 1e-8,
            "the gantry and button keep their moving identities at the exact screw stop");
        test.expect(piston().length() == 4 && is(5, 4, 10, STICKY_HEAD) && copper(6, 4, 11, 11), "empty arm reassembles against the waiting load");
        test.expect(drum().position() == 4 && water(4) && is(16, 5, 6, WALL) && is(15, 5, 6, HOOK),
            "a blocked tank on return keeps its liquid, hook and bond");
        test.expect(copper(23, 8, 6, 7) && is(23, 4, 6, BlockType.EMPTY_KEY), "a chest can travel alone with no plain frame blocks");
        test.expect(is(23, 4, 12, "Soil_Dirt") && is(23, 5, 12, BlockType.EMPTY_KEY)
            && is(23, 8, 12, BlockType.EMPTY_KEY), "an ordinary replacement does not inherit the broken load's hook");
        test.expect(watchedGantry && is(9, 5, 16, CONTROL) && is(9, 4, 15, CARRIAGE), "moving panel reaches the end of its screw");
        remove(16, 5, 6);
        speed(4, 4, 6, -128);
        wrench(5, 3, 15, false);
    }

    private void home() {
        var line = parkedDisplays(world, x + 15, y + 9, z + 6);
        test.expect(line.size() == 1 && line.getFirst().equals(hook) && scale(hook) == 0
            && tankRig.equals(GantryDisplays.parked(world, pos(15, 8, 6)))
            && bridge.equals(GantryDisplays.parked(world, pos(3, 4, 15))),
            "the same hook stows at home while the tank, gantry and button stay attached");
        test.expect(drum().length() == 0 && water(8) && copper(6, 4, 7, 11) && piston().length() == 0
            && is(7, 4, 7, CONTROL) && is(3, 5, 16, CONTROL) && is(3, 3, 14, CARRIAGE),
            "reversing all drives restores loads, panels and both cars");
        test.expect(StopMode.PLACE.label().equals(MotionControl.placement(world, pos(5, 2, 15)))
            && LinearDrive.at(world, x + 9, y + 3, z + 15).stopMode() == StopMode.PLACE, "paper on the shaft brake switches to placement at stops");
        test.later(14, () -> test.expect(!GantryDisplays.mounted(world, pos(3, 4, 15)) && bridge.stream().noneMatch(Ref::isValid)
            && Bonds.selectable(world, pos(3, 5, 15)) && is(3, 5, 16, CONTROL), "the parked rig retires, revealing the carriage, block and control"));
        speed(14, 9, 6, 128);
    }

    private void finish() {
        wrench(15, 9, 7, false);
        wrench(15, 9, 7, true);
        test.expect(drum().length() == 0 && !drum().loaded() && water(4) && is(15, 5, 6, BlockType.EMPTY_KEY)
            && is(15, 8, 6, BlockType.EMPTY_KEY), "dismantle the cable while leaving the tank on its landing");
        var loose = DroppedItems.within(world, new Vector3d(x + 1, y, z + 1), new Vector3d(x + 26, y + 11, z + 23));
        test.expect(loose.isEmpty(), "neither cargo handoffs nor repeated dismantling dropped items · " + loose.stream()
            .map(ref -> ref.getStore().getComponent(ref, ItemComponent.getComponentType()).getItemStack())
            .map(s -> s.getQuantity() + "x " + s.getItemId()).toList());
        var tank = FluidLookup.find(world, x + 16, y + 4, z + 6, UP);
        var box = ItemLookup.find(world, x + 6, y + 4, z + 7, UP);
        var single = ItemLookup.find(world, x + 23, y + 8, z + 6, UP);
        var first = box == null ? null : box.extract(64, s -> true, false);
        var second = single == null ? null : single.extract(64, s -> true, false);
        test.expect(tank != null && tank.extract("Water", 2750, false) == 2750
            && first != null && first.getQuantity() == 11 && second != null && second.getQuantity() == 7,
            "unload the exact original inventories");
    }

    private void released() {
        test.expect(hook != null && !hook.isValid() && tankRig.stream().noneMatch(Ref::isValid)
            && parkedDisplays(world, x + 15, y + 9, z + 6).isEmpty()
            && !GantryDisplays.mounted(world, pos(16, 4, 6)) && Bonds.selectable(world, pos(16, 4, 6))
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 16, y + 4, z + 6)),
            "dismantling removes the hook and tank rig and restores the real editable tank");
    }
}
