package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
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
import com.hytaleinfinite.kinetic.motion.MotionPlacement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bson.BsonBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Powered work trains with independent cargo, real obstructions and an interrupted docking cycle. */
final class MobileWorkshopTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String BAR = "Ingredient_Bar_Iron";
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String DIRT = "Soil_Dirt";
    private static final String STONE = "Rock_Stone";
    private static final String LOG = "Wood_Oak_Trunk";
    private static final String WHEAT = "Plant_Crop_Wheat_Block";
    private static final String ANNUAL = "Plant_Crop_SelfTest_Block";
    private static final String SEED = "Plant_Seeds_Wheat";
    private static final String DEPOT = "Kinetic_Depot";
    private static final String BEAM = "Wood_Hardwood_Beam";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final GantryTravelTests.Poses poses = new GantryTravelTests.Poses();
    private ItemPort departedBox;
    private FluidPort departedTank;
    private boolean linked;
    private boolean working;
    private boolean sharedTravel, sharedSlip;
    private int interrupted;
    private boolean approaching;
    private boolean earlyTransfer;
    private int sliding;
    private boolean intact = true;
    private boolean landedWithCargo;
    private final SimpleItemContainer overflow = new SimpleItemContainer((short) 4);

    MobileWorkshopTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(8, this::collectOldCargo);
        test.step(10, this::build);
        test.step(17, this::supply);
        test.step(39, this::release);
        for (int tick = 25; tick <= 125; tick += 2) {
            test.step(tick, this::observe);
        }
        test.step(235, this::out);
        test.step(290, this::returnTrip);
        test.step(520, this::home);
        test.step(529, this::recovered);

        watchTools(2, 3, 10, EAST, 5, "Working", new Head(DRILL, 1, 1, 0, EAST), new Head(SAW, 0, 1, 1, SOUTH));
        watchTools(2, 3, 16, EAST, 7, "Working", new Head(HARVESTER, 0, 1, 1, SOUTH),
            new Head(DEPLOYER, 0, 1, -1, DOWN), new Head(DEPLOYER, 0, 1, -2, DOWN));
        // The slow drill picks up a parcel at its first stop. The same chest display must become full there.
        watchTools(16, 3, 17, EAST, 2, "Working", new Head(DRILL, 0, 1, 1, SOUTH));
        var ports = new Head[]{new Head(ITEMS, 0, 1, -1, NORTH), new Head(FLUID, 0, 2, -1, NORTH), new Head(TANK, 0, 2, 0, UP)};
        watchTools(2, 3, 5, EAST, 10, "Linked", ports);
        watchTools(12, 3, 5, WEST, 10, "Linked", ports);
        watchTools(22, 7, 14, SOUTH, 5, "", crossbar(DOWN));
        watchTools(22, 7, 19, NORTH, 5, "", crossbar(UP));
        return 530;
    }

    private record Head(String name, int dx, int dy, int dz, Direction face) {}

    // Keep the heads abreast so their working ends stay clear of the moving cargo.
    private static Head[] crossbar(Direction deployer) {
        return new Head[]{new Head(ITEMS, -2, 1, 0, WEST), new Head(FLUID, 2, 1, 0, EAST),
            new Head(SAW, -1, 1, 0, NORTH), new Head(DEPLOYER, 1, 1, 0, deployer)};
    }

    /** The committed cell leads its picture. Reversing travel changes the offset, never the mounting. */
    private void watchTools(int startX, int h, int startZ, Direction way, int length, String pause, Head... heads) {
        var parts = new ArrayList<>(List.of(heads));
        parts.add(new Head(CAR, 0, 0, 0, UP));
        parts.add(new Head(CHEST, 0, 1, 0, UP));
        class Trip {
            final GantryTravelTests.Handoff hardware = new GantryTravelTests.Handoff();
            final GantryTravelTests.Handoff timber = new GantryTravelTests.Handoff();
            final Map<Head, Ref<EntityStore>> mounts = new HashMap<>();
            String fault;
            int halves;
            int step;
            int latchedTicks;
            boolean moving;
            boolean sawPause, landed;

            void sample() {
                if (fault != null) return;
                while (step <= length) {
                    int i = startX + step * way.dx, j = startZ + step * way.dz;
                    if (!is(i, h, j, CAR)) {
                        step++;
                        continue;
                    }
                    long car = BlockPos.pack(x + i, y + h, z + j);
                    double offset = LinearMotion.gantryOffset(world, car);
                    double behind = -offset * way.sign();
                    var refs = GantryDisplays.entities(world, car);
                    moving = !refs.isEmpty();
                    if (!(behind >= -1e-6 && behind <= 1.000001) || !moving && offset != 0) {
                        fault = "missing display or reversed travel offset " + offset;
                        return;
                    }
                    if (!moving && hardware.stopped == 0 && !hardware.refs.isEmpty()) {
                        // Capture what the exposed tools are actually doing on the first still tick.
                        landed |= step == length;
                        for (Head head : heads) {
                            String action = state(i + head.dx, h + head.dy, j + head.dz);
                            sawPause |= step < length && pause.equals(action);
                        }
                    }
                    fault = hardware.sample(car, refs);
                    if (!moving && !hardware.refs.isEmpty() && !hardware.refs.equals(GantryDisplays.parked(world, car))) {
                        fault = "wrong parked load at " + step;
                    }
                    if (fault != null) return;
                    if (!hardware.refs.isEmpty() && hardware.refs.size() != parts.size()) {
                        fault = "expected " + parts.size() + " hardware displays, got " + hardware.refs.size();
                        return;
                    }
                    if (way.dz != 0) {
                        var scenery = GantryDisplays.scenery(world, car);
                        fault = timber.sample(car, scenery);
                        if (fault != null) return;
                        if (moving == scenery.isEmpty() || GantryDisplays.sceneryMoving(world, beamPos(j)) != moving
                            || !moving && !joined(j)) {
                            fault = "wrong beam mask or detached beam at " + j;
                            return;
                        }
                        if (!timber.refs.isEmpty() && (timber.refs.size() != 1 || !beamPose(timber.refs.getFirst(), j, offset))) {
                            fault = "missing or misaligned native beam at " + j + " offset " + offset;
                            return;
                        }
                    }
                    for (Head head : parts) {
                        int a = i + head.dx, b = h + head.dy, c = j + head.dz;
                        if (!is(a, b, c, head.name) || Blocks.rotation(world, x + a, y + b, z + c).index() != Blocks.rotationFacing(head.face)
                            || Blocks.type(world, x + a, y + b, z + c).getDrawType() != (moving || GantryDisplays.mounted(world,
                                BlockPos.pack(x + a, y + b, z + c)) ? DrawType.Empty : DrawType.Model)
                            || GantryDisplays.hidden(world, BlockPos.pack(x + a, y + b, z + c)) != moving
                            || "Sliding".equals(state(a, b, c)) != moving) {
                            fault = head.name + " mount or mask changed at " + a + "/" + b + "/" + c;
                            return;
                        }
                        if (!hardware.refs.isEmpty()) {
                            var center = new Vector3d(x + a + .5 - behind * way.dx, y + b + .5, z + c + .5 - behind * way.dz);
                            fault = checkTool(hardware, mounts, head, a, b, c, center);
                            if (fault != null) return;
                        }
                    }
                    if ("Linked".equals(pause) && !moving && i == 5 && !hardware.refs.isEmpty()) {
                        // Use the fixed ports as an independent clock. Once latched, neither
                        // model may replay the opening stroke or retract between transfers.
                        boolean both = true;
                        for (int level = 4; level <= 5; level++) {
                            boolean connected = "Linked".equals(state(i, level, 2));
                            String action = mountedAction(world, BlockPos.pack(x + i, y + level, z + 4));
                            boolean seated = "Linked".equals(action);
                            if (connected != (seated || "Extending".equals(action))
                                || connected && seated != (hardware.stopped > world.getTps() / 5)) {
                                fault = "dock height " + level + " played " + action + " on stop tick " + hardware.stopped;
                                return;
                            }
                            both &= seated;
                        }
                        if (both) latchedTicks++;
                    }
                    // Each committed cell needs observations on both sides of its midpoint.
                    if (step > 0 && behind > 1e-6 && behind < .999999) {
                        halves |= (behind > .5 ? 1 : 2) << (2 * (step - 1));
                    }
                    return;
                }
                fault = "carriage left its track";
            }

            String result() {
                if (fault != null) return fault;
                String progress = "step " + step + ", " + Integer.bitCount(halves) + "/" + (2 * length) + " half-blocks"
                    + (moving ? ", still moving" : "");
                if (step == length) return progress;
                var drive = LinearDrive.at(world, x + startX + step * way.dx, y + h - 1, z + startZ + step * way.dz);
                return progress + ", " + (drive == null ? "missing shaft" : drive.status());
            }
        }
        var trip = new Trip();
        int first = way.sign() > 0 ? 18 : 291, last = way.sign() > 0 ? 234 : 519;
        for (int tick = first; tick <= last; tick++) test.step(tick, trip::sample);
        if ("Linked".equals(pause)) {
            test.step(last, () -> test.expect(trip.fault == null && trip.latchedTicks >= 2 * world.getTps(),
                "both moving sleeves hold their seals through the " + way + " transfer and dwell for "
                    + trip.latchedTicks + " ticks, " + trip.result()));
        }
        test.step(last, () -> test.expect(trip.fault == null && !trip.moving && Integer.bitCount(trip.halves) == 2 * length
            && trip.step == length,
            "visible tool faces through both halves of " + way + " travel from " + startX + "/" + h + "/" + startZ
                + ", " + trip.result()));
        test.step(last, () -> test.expect(trip.fault == null && trip.landed && trip.hardware.refs.size() == parts.size()
                && (way.dz == 0 || trip.timber.refs.size() == 1)
                && (pause.isEmpty() || trip.sawPause) && (!"Working".equals(pause) || trip.hardware.workRestarts > 0),
            "same visible parts throughout the " + way + " workshop from " + startX + "/" + h + "/" + startZ
                + (pause.isEmpty() ? "" : " at " + pause + " and") + " at the end"
                + " (work restarts " + trip.hardware.workRestarts + ", " + trip.result() + ")"));
    }

    private long beamPos(int j) {
        return BlockPos.pack(x + 24, y + 7, z + j);
    }

    private boolean joined(int j) {
        long beam = beamPos(j);
        return is(24, 7, j, BEAM) && Bonds.linked(world, beam, BlockPos.offset(beam, UP));
    }

    // A native beam and an item display travel together, but only the item has a built-in half-turn.
    private boolean beamPose(Ref<EntityStore> ref, int j, double offset) {
        var store = world.getEntityStore().getStore();
        if (!ref.isValid() || ref.getStore() != store || !is(24, 7, j, BEAM)) return false;
        var model = store.getComponent(ref, BlockEntity.getComponentType());
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var scale = store.getComponent(ref, EntityScaleComponent.getComponentType());
        var mount = Blocks.rotation(world, x + 24, y + 7, z + j);
        return model != null && BEAM.equals(model.getBlockTypeKey()) && pose != null
            && (scale == null ? 1f : scale.getScale()) == 1f
            && pose.getPosition().distanceSquared(x + 24.5, y + 7.5, z + j + .5 + offset) < 1e-8
            && mount.index() == Blocks.rotationFacing(EAST)
            && Math.cos(pose.getRotation().yaw() - mount.yaw().getRadians()) > .999999
            && Math.cos(pose.getRotation().pitch() - mount.pitch().getRadians()) > .999999
            && Math.cos(pose.getRotation().roll() - mount.roll().getRadians()) > .999999;
    }

    private String checkTool(GantryTravelTests.Handoff hardware, Map<Head, Ref<EntityStore>> mounts,
                             Head head, int i, int h, int j, Vector3d center) {
        var storage = cargo(head.name) ? hold(i, h, j) : null;
        String model = GantryTravelTests.model(head.name, head.face, storage != null && storage.filled());
        Ref<EntityStore> match = null;
        var store = world.getEntityStore().getStore();
        for (var ref : hardware.refs) {
            if (!ref.isValid() || ref.getStore() != store) return "invalid workshop display";
            if (!model.equals(GantryTravelTests.visualId(ref))) continue;
            // The paver and planter have identical items but must follow separate mounting points.
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null || !transform.getPosition().equals(center, 1e-5)) continue;
            if (match != null) return "duplicate " + model + " at " + center;
            match = ref;
        }
        if (match == null) return "missing or displaced " + model + " at " + center;
        var old = mounts.put(head, match);
        if (old != null && old.isValid() && !old.equals(match)) return "swapped live displays at " + center;
        return poses.check(world, match, x + i, y + h, z + j, center, hardware.stopped == 0);
    }

    private void clear() {
        for (int i = 0; i <= 26; i++) {
            for (int j = 0; j <= 24; j++) {
                // Leave the upward deployer a clear target above the crossbar at height eight.
                for (int h = 9; h >= 1; h--) {
                    if (Blocks.type(world, x + i, y + h, z + j) != BlockType.EMPTY) {
                        remove(i, h, j);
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

    private void remove(int i, int h, int j) {
        Blocks.place(world, x + i, y + h, z + j, "air", UP);
    }

    private boolean is(int i, int h, int j, String name) {
        var type = Blocks.withoutState(Blocks.type(world, x + i, y + h, z + j));
        return type != null && name.equals(type.getId());
    }

    private String state(int i, int h, int j) {
        long pos = BlockPos.pack(x + i, y + h, z + j);
        return GantryDisplays.mounted(world, pos) ? displayState(world, pos) : Blocks.state(world, x + i, y + h, z + j);
    }

    private MobileHold hold(int i, int h, int j) {
        return MobileHold.at(world, x + i, y + h, z + j);
    }

    private int count(int i, int j, String item) {
        var chest = hold(i, 4, j);
        return chest == null ? -1 : chest.contents().stream().filter(s -> item.equals(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private int amount(int i, int h, int j) {
        var tank = hold(i, h, j);
        return tank == null ? -1 : tank.amount();
    }

    private FluidPort tank(int i, int h, int j) {
        return FluidLookup.find(world, x + i, y + h, z + j, UP);
    }

    private ItemPort box(int i, int j) {
        return ItemLookup.find(world, x + i, y + 4, z + j, DOWN);
    }

    private void drive(int start, int lane, int rpm) {
        test.expect(KineticSource.set(world, x + start - 1, y + 2, z + lane, rpm),
            "workshop motor on lane " + lane + " set to " + rpm);
    }

    private void rail(int start, int finish, int lane) {
        put(start - 1, 2, lane, MOTOR, EAST);
        for (int i = start; i <= finish; i++) {
            put(i, 2, lane, LinearMotion.GANTRY, EAST);
        }
        var fitted = MotionPlacement.align(world, new Vector3i(x + start, y + 3, z + lane), CAR, NORTH);
        test.expect(Direction.of(Blocks.rotate(fitted, 0, 1, 0)) == UP, "work carriage aligns across shaft on " + lane);
        put(start, 3, lane, CAR, UP);
        put(start, 4, lane, CHEST, UP);
    }

    private void coupling(int start, int dock, int h, String name) {
        put(start, h, 4, name, NORTH);
        put(dock, h, 2, name, SOUTH);
    }

    private void build() {
        rail(2, 12, 5);
        put(2, 5, 5, TANK, UP);
        coupling(2, 5, 4, ITEMS);
        coupling(2, 5, 5, FLUID);
        put(5, 4, 1, CHEST, UP);
        put(5, 5, 1, TANK, UP);
        put(2, 2, 6, "Signals_Constant", UP);

        rail(2, 10, 10);
        put(3, 4, 10, DRILL, EAST);
        put(4, 4, 10, STONE, UP);
        put(5, 4, 10, "Ore_Iron_Slate", UP);
        put(9, 4, 10, DEPOT, UP);
        put(2, 4, 11, SAW, SOUTH);
        put(6, 3, 12, DIRT, UP);
        for (int h = 4; h <= 6; h++) {
            put(6, h, 12, LOG, UP);
        }
        put(6, 7, 12, "Plant_Leaves_Oak", UP);

        rail(2, 9, 16);
        put(2, 4, 17, HARVESTER, SOUTH);
        put(2, 4, 15, DEPLOYER, DOWN);
        put(2, 4, 14, DEPLOYER, DOWN);
        put(4, 3, 18, DIRT, UP);
        put(5, 3, 18, DIRT, UP);
        put(4, 4, 18, WHEAT + "_Eternal", UP);
        put(5, 4, 18, WHEAT, UP);
        put(7, 3, 18, DIRT, UP);
        put(7, 4, 18, ANNUAL, UP);
        put(5, 2, 14, "Soil_Dirt_Tilled", UP);
        put(3, 2, 15, DIRT, UP);
        put(4, 2, 15, DIRT, UP);
        put(4, 3, 15, DEPOT, UP);

        rail(14, 20, 23);
        rail(14, 20, 24);
        put(15, 4, 23, DRILL, EAST);
        put(16, 4, 23, STONE, UP);
        rail(2, 9, 24);
        put(3, 3, 24, CAR, UP);
        put(3, 4, 24, DRILL, EAST);
        put(4, 4, 24, STONE, UP);
        rail(2, 8, 22);
        put(3, 4, 22, CHEST, UP);
        put(2, 5, 22, TANK, UP);
        put(4, 5, 22, STONE, UP);

        rail(16, 25, 5);
        put(16, 5, 5, TANK, UP);
        coupling(16, 19, 5, FLUID);
        put(19, 5, 1, TANK, UP);

        rail(16, 23, 12);
        put(16, 4, 11, ITEMS, NORTH);
        put(18, 4, 9, ITEMS, SOUTH);
        put(17, 4, 9, "Signals_Constant", UP);
        put(18, 4, 8, CHEST, UP);

        // Slow enough that the Moving animation expires before the first cell crossing.
        rail(16, 18, 17);
        put(16, 4, 18, DRILL, SOUTH);
        put(17, 4, 19, STONE, UP);

        rail(16, 22, 21);
        put(17, 4, 21, DRILL, EAST);
        put(18, 4, 21, STONE, UP);

        put(22, 6, 13, MOTOR, SOUTH);
        for (int j = 14; j <= 19; j++) put(22, 6, j, LinearMotion.GANTRY, SOUTH);
        put(22, 7, 14, CAR, UP);
        put(22, 8, 14, CHEST, UP);
        put(24, 7, 14, BEAM, EAST);
        for (Head head : crossbar(DOWN)) {
            put(22 + head.dx, 7 + head.dy, 14 + head.dz, head.name, head.face);
        }
        for (int i = 0; i <= 4; i++) {
            for (int j = 3; j <= 7; j++) {
                put(i, 1, j, DIRT, UP);
            }
        }
    }

    private void insert(int i, int lane, String id, int quantity) {
        var box = box(i, lane);
        test.expect(box != null && box.insert(new ItemStack(id, quantity), false) == quantity,
            "feed " + quantity + " " + id + " on lane " + lane);
    }

    private void fill(int i, int lane, String id, int n) {
        var tank = tank(i, 5, lane);
        test.expect(tank != null && tank.insert(id, n, false) == n, "fill workshop tank with " + n + " mB " + id);
    }

    private void supply() {
        test.expect(!BlockMotion.movable(world, BlockPos.pack(x + 2, y + 4, z + 5))
            && !BlockMotion.movable(world, BlockPos.pack(x + 2, y + 5, z + 5)),
            "general block motion refuses both fitted storage types");
        test.expect(BlockMotion.movable(world, BlockPos.pack(x + 3, y + 4, z + 10))
            && BlockMotion.movable(world, BlockPos.pack(x + 2, y + 4, z + 4)),
            "rebuildable mobile drill and coupling travel with a workshop");
        test.expect(MobileWorkshop.adjust(world, x + 18, y + 4, z + 9, true) != null,
            "configure the powered station to reverse transfer");
        insert(2, 5, BAR, 7);
        fill(2, 5, "Water", 1375);
        fill(5, 1, "Water", 7000);
        departedBox = box(2, 5);
        departedTank = tank(2, 5, 5);
        test.expect(departedTank != null && departedTank.insert("Lava", 1, false) == 0
            && departedTank.extract("Water", 1000, true) == 1000 && departedTank.amount() == 1375,
            "tank refuses mixing and its preview leaves an exact partial canister");
        insert(9, 10, BAR, 3);
        insert(2, 16, STONE, 3);
        insert(2, 16, SEED, 2);
        test.expect(Blocks.setState(world, x + 4, y + 4, z + 18, "StageFinal"), "ripen one perennial row");
        test.expect(Blocks.setState(world, x + 7, y + 4, z + 18, "StageFinal"), "ripen a crop giving three seeds");
        long split = BlockPos.pack(x + 14, y + 3, z + 23);
        test.expect(Bonds.join(world, split, BlockPos.offset(split, SOUTH)) > 0, "join two work cars on competing shafts");
        drive(14, 23, 128);
        drive(14, 24, 64);
        long pair = BlockPos.pack(x + 2, y + 3, z + 24);
        test.expect(Bonds.join(world, pair, BlockPos.offset(pair, EAST)) > 0,
            "bond two work carriages on one continuous screw");
        insert(2, 24, COPPER, 5);
        drive(2, 24, 128);
        insert(2, 22, COPPER, 4);
        insert(3, 22, BAR, 8);
        fill(2, 22, "Lava", 73);
        fill(16, 5, "Water", 8000);
        insert(18, 8, COPPER, 11);
        var full = box(16, 21);
        int filled = 0;
        for (int i = 0; full != null && i < MobileHold.SLOTS; i++) {
            filled += full.insert(new ItemStack(TANK, 1), false);
        }
        test.expect(filled == MobileHold.SLOTS && full.insert(new ItemStack(STONE), true) == 0,
            "a full mobile chest rejects additional work products");
        for (int lane : new int[]{5, 10, 16, 22}) {
            drive(2, lane, 128);
        }
        drive(16, 5, 128);
        drive(16, 12, 128);
        drive(16, 17, 32);
        drive(16, 21, 128);
        long beam = beamPos(14);
        test.expect(Bonds.join(world, beam, BlockPos.offset(beam, UP)) > 0 && joined(14),
            "glue a native beam below the east-facing fluid socket");
        test.expect(KineticSource.set(world, x + 22, y + 6, z + 13, 128), "start the crosswise workshop");
    }

    private void release() {
        test.expect(is(2, 3, 5, CAR) && count(2, 5, BAR) == 7 && amount(2, 5, 5) == 1375,
            "a powered shaft holds the entire loaded workshop under the brake");
        test.expect("Full".equals(state(2, 4, 5)) && "Full".equals(state(2, 5, 5)), "both loaded indicators light");
        var reading = SignalReadings.read(world, x + 2, y + 4, z + 5, SignalReadings.Kind.ITEMS);
        test.expect(reading != null && reading.level() > 0 && Inspector.inspect(world, x + 2, y + 5, z + 5)
            .stream().anyMatch(line -> line.contains("1,375")), "meter and Probe see stored supplies");
        remove(2, 2, 6);
    }

    private void observe() {
        for (int i = 2; i <= 8; i++) {
            if (!is(i, 3, 24, CAR) || !is(i + 1, 3, 24, CAR)) continue;
            long left = BlockPos.pack(x + i, y + 3, z + 24);
            double a = LinearMotion.gantryOffset(world, left);
            double b = LinearMotion.gantryOffset(world, BlockPos.offset(left, EAST));
            sharedTravel |= Math.abs(a) > .01;
            sharedSlip |= Math.abs(a - b) > 1e-7;
        }
        DroppedItems.collect(world, new Vector3d(x + 16, y, z + 20), new Vector3d(x + 21, y + 8, z + 23),
            ContainerPort.of(overflow));
        if ("Sliding".equals(state(5, 3, 5))) {
            approaching = true;
            earlyTransfer |= count(5, 1, BAR) != 0 || amount(5, 5, 1) != 7000
                || !"Sliding".equals(state(5, 4, 4)) || !"Sliding".equals(state(5, 5, 4))
                || "Linked".equals(state(5, 4, 2)) || "Linked".equals(state(5, 5, 2));
        }
        linked |= "Linked".equals(state(5, 4, 4)) && "Linked".equals(state(5, 4, 2))
            && "Linked".equals(state(5, 5, 4)) && "Linked".equals(state(5, 5, 2)) && is(5, 3, 5, CAR);
        working |= "Working".equals(state(3, 4, 10)) || "Working".equals(state(4, 4, 10));
        observePickup();
        int landed = amount(19, 5, 1);
        if (interrupted == 0 && landed > 0 && landed < 8000) {
            interrupted = landed;
            test.expect(LinearMotion.adjust(world, x + 19, y + 2, z + 5, false) != null,
                "reverse a second line during a live fluid transfer");
        }
    }

    private ItemStack parcel() {
        return new ItemStack(COPPER, 4).withMetadata("CargoLot", Codec.INTEGER, 73);
    }

    private boolean pickupPending(MobileHold hold) {
        return MobileHold.CODEC.encode(hold, new ExtraInfo()).asDocument()
            .getBoolean("CollectOnArrival", BsonBoolean.FALSE).getValue();
    }

    private void observePickup() {
        if ("Sliding".equals(state(17, 3, 17))) {
            if (sliding++ == 0) {
                var moving = hold(17, 4, 17);
                if (test.expect(moving != null, "the moving chest retains its physical storage")) {
                    var saved = MobileHold.CODEC.encode(moving, new ExtraInfo()).asDocument();
                    var pending = MobileHold.CODEC.decode(saved, new ExtraInfo()).clone();
                    saved.remove("CollectOnArrival");
                    var legacy = MobileHold.CODEC.decode(saved, new ExtraInfo());
                    test.expect(pickupPending(pending) && !pickupPending(legacy),
                        "saving mid-step keeps one pickup and older chests start without one");
                }
                // A drop reaches the lid while the picture is still approaching the new cell.
                DroppedItems.drop(world, x + 17.5, y + 5.15, z + 17.5, parcel());
                test.expect(MobileWorkshop.adjust(world, x + 17, y + 4, z + 18) != null
                    && Direction.of(Blocks.rotate(Blocks.rotation(world, x + 17, y + 4, z + 18), 0, 1, 0)) == SOUTH,
                    "wrenching a moving drill leaves its mounting direction intact");
            }
            intact &= "Sliding".equals(state(17, 4, 18)) && "Sliding".equals(state(17, 4, 17))
                && count(17, 17, COPPER) == 0 && is(17, 4, 19, STONE);
        }
        landedWithCargo |= "Working".equals(state(17, 4, 18)) && "Full".equals(state(17, 4, 17))
            && count(17, 17, COPPER) == 4;
    }

    private void checkPair(int rear) {
        long back = BlockPos.pack(x + rear, y + 3, z + 24);
        test.expect(is(rear, 3, 24, CAR) && is(rear + 1, 3, 24, CAR) && Bonds.linked(world, back, BlockPos.offset(back, EAST))
            && is(rear + 1, 4, 24, DRILL) && count(rear, 24, COPPER) == 5 && count(rear, 24, "Rock_Stone_Cobble") == 1,
            "both bonded carriages stop together with one drill drop and their original cargo at " + rear);
    }

    private void out() {
        checkPair(8);
        test.expect(sharedTravel && !sharedSlip, "both supporting carriages report the same displacement in flight");
        test.expect(is(14, 3, 23, CAR) && is(14, 3, 24, CAR) && is(16, 4, 23, STONE)
            && count(14, 23, "Rock_Stone_Cobble") == 0 && count(14, 24, "Rock_Stone_Cobble") == 0,
            "separate screws cannot service the same working frame or charge its tools");
        drive(14, 23, 0);
        drive(14, 24, 0);
        test.expect(approaching && !earlyTransfer, "neither dock extends or transfers while the workshop is approaching");
        test.expect(sliding >= 5 && intact, "the chest and drill stay masked past animation expiry until pickup");
        var cargo = hold(18, 4, 17);
        test.expect(landedWithCargo && cargo != null && !pickupPending(cargo) && cargo.contents().size() == 2
            && cargo.contents().stream().anyMatch(s -> COPPER.equals(s.getItemId()) && s.getQuantity() == 4
                && Integer.valueOf(73).equals(s.getFromMetadataOrNull("CargoLot", Codec.INTEGER)))
            && count(18, 17, "Rock_Stone_Cobble") == 1 && "Full".equals(state(18, 4, 17))
            && Blocks.DEFAULT_STATE.equals(state(18, 4, 18)),
            "arrival takes the marked parcel once, runs one stroke and parks with only real cargo"
                + " (landed=" + landedWithCargo + ", held=" + state(18, 4, 17) + ", tool=" + state(18, 4, 18)
                + ", copper=" + count(18, 17, COPPER) + ", cobble=" + count(18, 17, "Rock_Stone_Cobble") + ")");
        test.expect(linked && working, "both pairs extend across one air gap and the moving drill spins");
        test.expect(is(12, 3, 5, CAR) && count(5, 1, BAR) == 7 && count(12, 5, BAR) == 0,
            "station receives the exact cargo and releases the car");
        test.expect(amount(5, 5, 1) == 8000 && amount(12, 5, 5) == 375 && "default".equals(state(5, 5, 2)),
            "full dock tank leaves the unaccepted fraction aboard and retracts");
        test.expect(departedBox != null && departedBox.extract(1, s -> true, false) == null
            && departedBox.insert(new ItemStack(BAR), false) == 0 && departedTank != null
            && departedTank.extract("Water", 100, false) == 0 && departedTank.insert("Water", 100, false) == 0,
            "automation cannot reuse the old cargo ports");
        test.expect(interrupted > 0 && amount(19, 5, 1) == interrupted && amount(16, 5, 5) == 8000 - interrupted,
            "mid-transfer reversal conserves the entire 8000 mB");
        var depot = box(9, 10);
        var protectedItems = depot == null ? null : depot.extract(3, s -> true, true);
        test.expect(is(7, 3, 10, CAR) && is(8, 4, 10, DRILL) && is(9, 4, 10, DEPOT)
            && protectedItems != null && protectedItems.getQuantity() == 3,
            "a loaded machine stops the drill before its inventory can be touched");
        test.expect(count(7, 10, "Rock_Stone_Cobble") == 1 && count(7, 10, "Ore_Iron") == 1,
            "natural stone and ore reach the travelling chest");
        test.expect(count(7, 10, LOG) == 3 && is(6, 4, 12, BlockType.EMPTY_KEY),
            "the saw cuts an upright oak without pulling the soil");
        test.expect(count(9, 16, "Plant_Crop_Wheat_Item") >= 1 && "Stage1".equals(state(4, 4, 18))
            && is(5, 4, 18, WHEAT), "perennial crop regrows and immature wheat is untouched");
        test.expect(is(7, 4, 18, ANNUAL) && !"StageFinal".equals(state(7, 4, 18))
            && count(9, 16, "Plant_Seeds_SelfTest") == 2, "one newly harvested seed replants an annual and two ride home");
        test.expect(is(3, 3, 15, STONE) && is(4, 3, 15, DEPOT) && count(9, 16, STONE) == 2,
            "the paver spends one block and skips an occupied site");
        test.expect(is(5, 3, 14, WHEAT) && count(9, 16, SEED) == 1, "the planting head charges exactly one seed");
        test.expect(is(3, 3, 22, CAR) && count(3, 22, COPPER) == 4 && count(4, 22, BAR) == 8 && amount(3, 5, 22) == 73,
            "overlapping destinations preserve distinct boxes and a blocked wing holds the whole frame");
        remove(4, 5, 22);
        test.expect(count(23, 12, COPPER) == 11 && count(18, 8, COPPER) == 0,
            "power on the fixed port reverses the default transfer for that visit");
        test.expect(is(22, 3, 21, CAR) && !is(18, 4, 21, STONE) && count(22, 21, TANK) == MobileHold.SLOTS
            && overflow.countItemStacks(s -> "Rock_Stone_Cobble".equals(s.getItemId())) == 1,
            "an ordinary full chest lets the drill move on and leaves one cobble loose at the cut");
    }

    private void returnTrip() {
        test.expect(LinearMotion.adjust(world, x + 7, y + 2, z + 24, false) != null, "reverse both bonded carriages together");
        test.expect(is(8, 3, 22, CAR) && count(8, 22, COPPER) == 4 && count(9, 22, BAR) == 8 && amount(8, 5, 22) == 73,
            "a cleared obstruction permits the next paid step without replaying transfers");
        for (int h : new int[]{4, 5}) {
            var current = hold(12, h, 5);
            if (test.expect(current != null && MobileWorkshop.adjust(world, x + 12, y + h, z + 5) != null,
                "wrench selects loading on the travelling store at " + h)) {
                var copy = MobileHold.CODEC.decode(MobileHold.CODEC.encode(current, new ExtraInfo()), new ExtraInfo()).clone();
                test.expect(copy.loading() && copy.amount() == current.amount() && copy.fluid().equals(current.fluid())
                    && copy.tank() == current.tank(), "loading choice, type and liquid survive save and clone");
            }
        }
        test.expect(LinearMotion.adjust(world, x + 8, y + 2, z + 5, false) != null, "return to the first station");
        test.expect(is(22, 7, 19, CAR) && MobileWorkshop.adjust(world, x + 23, y + 8, z + 19) != null
            && Direction.of(Blocks.rotate(Blocks.rotation(world, x + 23, y + 8, z + 19), 0, 1, 0)) == UP,
            "turn the parked deployer from down to up before reversing");
        test.expect(LinearMotion.adjust(world, x + 22, y + 6, z + 16, false) != null,
            "return the crosswise workshop with the new setting");
        for (int lane : new int[]{10, 16, 22}) {
            drive(2, lane, 0);
        }
        drive(16, 5, 0);
        drive(16, 12, 0);
        drive(16, 17, 0);
        drive(16, 21, 0);
        test.expect(count(22, 21, "Rock_Stone_Cobble") == 0 && count(22, 21, TANK) == MobileHold.SLOTS,
            "no tank was displaced to make room for the loose drop");
    }

    private void home() {
        checkPair(2);
        Bonds.release(world, BlockPos.pack(x + 14, y + 3, z + 23));
        drive(2, 24, 0);
        Bonds.release(world, BlockPos.pack(x + 2, y + 3, z + 24));
        test.expect(KineticSource.set(world, x + 22, y + 6, z + 13, 0), "stop the crosswise workshop");
        test.expect(joined(14) && Bonds.release(world, beamPos(14)) > 0, "release the returned beam at the home stop");
        drive(2, 5, 0);
        test.expect(is(2, 3, 5, CAR) && count(2, 5, BAR) == 7 && count(5, 1, BAR) == 0,
            "reverse run reloads exactly the seven bars");
        test.expect(amount(2, 5, 5) == 8000 && amount(5, 5, 1) == 375, "reverse run leaves the excess at the dock");
        remove(2, 5, 5);
        remove(2, 4, 5);
    }

    private void collectOldCargo() {
        DroppedItems.collect(world, new Vector3d(x, y, z + 3), new Vector3d(x + 5, y + 8, z + 8),
            ContainerPort.of(new SimpleItemContainer((short) 64)));
        DroppedItems.collect(world, new Vector3d(x + 15, y, z + 16), new Vector3d(x + 20, y + 8, z + 20),
            ContainerPort.of(new SimpleItemContainer((short) 64)));
    }

    private void recovered() {
        int bars = 0, fluid = 0, tanks = 0;
        var store = world.getEntityStore().getStore();
        for (var ref : DroppedItems.within(world, new Vector3d(x, y, z + 3), new Vector3d(x + 5, y + 8, z + 8))) {
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            if (item == null || ItemStack.isEmpty(item.getItemStack())) {
                continue;
            }
            var stack = item.getItemStack();
            if (BAR.equals(stack.getItemId())) {
                bars += stack.getQuantity();
            } else if (TANK.equals(stack.getItemId())) {
                tanks += stack.getQuantity();
                var contents = MobileHold.stored(stack);
                if (contents != null && "Water".equals(contents.fluid())) {
                    fluid += contents.amount();
                }
            }
        }
        test.expect(bars == 7 && tanks == 1 && fluid == 8000, "removal returns one sealed tank and the exact chest cargo · "
            + bars + " bars, " + tanks + " tanks, " + fluid + " mB");
        collectOldCargo();
    }
}
