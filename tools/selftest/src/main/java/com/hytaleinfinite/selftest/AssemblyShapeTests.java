package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Physical shapes of actual fitted parts, including frames turned independently of their controller. */
record AssemblyShapeTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<Direction> FACES = List.of(SOUTH, EAST, NORTH, WEST);
    private static final List<String> CORES = List.of(Cores.FRAME, "Circuitry_Core_Copper", "Circuitry_Core_Steel",
        "Circuitry_Core_Silicon", "Circuitry_Core_Cobalt", "Circuitry_Core_Carbon", "Circuitry_Core_Prism");
    private static final int CONTROLLER = 7; // Layer, row, column in the 3 x 3 x 3 plan are 0, 2, 1.

    int schedule() {
        int ready = 3 * world.getTps() + 49;
        test.step(0, this::clear);
        test.step(6, this::placeControllers);
        test.step(14, this::fill);
        test.step(ready, this::built);
        test.step(ready + 40, this::removeParts);
        test.step(ready + 52 + 2 * world.getTps(), this::loose);
        test.step(ready + 54 + 2 * world.getTps(), this::clear);
        return ready + 55 + 2 * world.getTps();
    }

    private void clear() {
        for (int dx = 2; dx <= 24; dx++) {
            for (int dz = 21; dz <= 23; dz++) {
                for (int dy = 3; dy >= 1; dy--) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
        // The pole and terminal share the area cleared by MiningTests on startup.
        for (int dx : new int[]{13, 14, 15, 18}) {
            if (Blocks.type(world, x + dx, y + 1, z + 15) != BlockType.EMPTY) {
                Blocks.place(world, x + dx, y + 1, z + 15, "air", UP);
            }
        }
    }

    private Vector3i cell(int yaw, int index) {
        Direction front = FACES.get(yaw);
        int side = index % 3 - 1, forward = index / 3 % 3 - 1;
        return new Vector3i(x + 4 + 6 * yaw + side * front.dz + forward * front.dx,
            y + 1 + index / 9, z + 22 + forward * front.dz - side * front.dx);
    }

    private void put(Vector3i p, String id, Direction facing) {
        if (!Blocks.place(world, p.x, p.y, p.z, id, SignalPlacement.along(facing.dx, facing.dz))) {
            test.fail("could not place " + id + " facing " + facing + " at " + p);
        }
    }

    private void placeControllers() {
        for (int yaw = 0; yaw < 4; yaw++) {
            put(cell(yaw, CONTROLLER), MiningMachines.DRILL, FACES.get(yaw));
        }
        test.place(x + 14, y + 1, z + 15, Transmission.POLE, UP);
        test.place(x + 18, y + 1, z + 15, Transmission.TERMINAL, UP);
    }

    private void fill() {
        for (int yaw = 0; yaw < 4; yaw++) {
            var p = cell(yaw, CONTROLLER);
            test.expect(cube(Blocks.boxes(world, p.x, p.y, p.z))
                && Assemblies.of(world).missing(p.x, p.y, p.z).size() == 26,
                "loose " + FACES.get(yaw) + " drill has a full case and 26 frame sites");
            for (int i = 0; i < 27; i++) {
                if (i != CONTROLLER) {
                    put(cell(yaw, i), CORES.get(i % CORES.size()), FACES.get(i % 4));
                }
            }
        }
        test.expect(canUse(Blocks.type(world, x + 14, y + 1, z + 15)), "the unfinished pole offers its assembly guide");
        test.place(x + 13, y + 1, z + 15, Cores.FRAME, UP);
        test.place(x + 15, y + 1, z + 15, "Circuitry_Core_Prism", UP);
    }

    private static boolean canUse(BlockType block) {
        return block != null && block.getInteractionHint() != null && !block.getInteractionHint().isBlank()
            && block.getInteractions() != null && block.getInteractions().get(InteractionType.Use) != null;
    }

    private static boolean noPrompt(BlockType block) {
        // The server assigns its generic hint even to air. It has no prompt without a Use action.
        return block != null && (block.getInteractionHint() == null || block.getInteractionHint().isBlank()
            || block.getInteractionHint().equals(BlockType.EMPTY.getInteractionHint()))
            && (block.getInteractions() == null || block.getInteractions().get(InteractionType.Use) == null);
    }

    private static boolean cube(Box[] boxes) {
        return boxes.length == 1 && Math.abs(boxes[0].getVolume() - 1) < 1e-6;
    }

    private boolean openLane(Vector3i p, Direction front, int layer) {
        // The asset format requires positive dimensions. Even a tiny box must be outside the walking lane.
        double feet = .75 - layer;
        Box path = front.dx == 0 ? new Box(-.3, feet, .2, 1.3, feet + 1.8, .8)
            : new Box(.2, feet, -.3, .8, feet + 1.8, 1.3);
        var block = Blocks.type(world, p.x, p.y, p.z);
        if (!noPrompt(block) || Arrays.stream(Blocks.boxes(world, p.x, p.y, p.z)).anyMatch(path::isIntersecting)) {
            return false;
        }
        // Empty material has no physical boxes. Check its selection shape separately.
        var target = BlockBoundingBoxes.getAssetMap().getAsset(block.getInteractionHitboxTypeIndex());
        if (target == null) {
            return false;
        }
        Box box = target.get(Blocks.rotation(world, p.x, p.y, p.z).index()).getBoundingBox();
        return !path.isIntersecting(box) && box.max.x - box.min.x <= 1.0 / 32
            && box.max.y - box.min.y <= 1.0 / 32 && box.max.z - box.min.z <= 1.0 / 32;
    }

    /** Sample model texels in the controller's axes, using the installed part's world-oriented boxes. */
    private static boolean hit(Box[] boxes, Direction front, double side, double height, double forward) {
        double x = .5 + (side * front.dz + forward * front.dx) / 32;
        double z = .5 + (forward * front.dz - side * front.dx) / 32;
        return Arrays.stream(boxes).anyMatch(b -> b.containsPosition(x, height / 32, z));
    }

    static boolean deck(World world, int x, int y, int z, Direction front) {
        var block = Blocks.type(world, x, y, z);
        Box[] boxes = Blocks.boxes(world, x, y, z);
        var p = new Vector3i(x, y, z);
        var top = BlockHit.of(world, p, new Vector3d(x + .5, y + 2, z + .5), new Vector3d(0, -1, 0));
        var eye = new Vector3d(x + .5 + 2 * front.dx + 13.0 / 32 * front.dz, y + 15.0 / 32,
            z + .5 + 2 * front.dz - 13.0 / 32 * front.dx);
        var panel = BlockHit.of(world, p, eye, new Vector3d(-front.dx, 0, -front.dz));
        return canUse(block) && block.getInteractionHitboxTypeIndex() == block.getHitboxTypeIndex()
            && top.face() == UP && Math.abs(top.y() - .25) < 1e-6
            && panel.face() == front && Math.abs(panel.x() * front.dx + panel.z() * front.dz - 14.0 / 32) < 1e-6
            && hit(boxes, front, 0, 23.9, 0) && !hit(boxes, front, 0, 24.1, 0)
            && hit(boxes, front, 0, 2, -15) && !hit(boxes, front, 0, 12, -15)
            && hit(boxes, front, -12, 8, 15.5) && !hit(boxes, front, 12, 8, 15.5)
            && hit(boxes, front, 13, 15, 13.5) && !hit(boxes, front, 13, 15, 14.5);
    }

    /** One point on the machine and one in an opening, in model texels from the base centre. */
    private void surface(String name, double x1, double y1, double z1, double x2, double y2, double z2) {
        var block = BlockType.getAssetMap().getAsset("Circuitry_" + name);
        var shape = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        for (Direction front : FACES) {
            var turned = shape.get(SignalPlacement.along(front.dx, front.dz).index());
            Box[] boxes = turned.hasDetailBoxes() ? turned.getDetailBoxes() : new Box[] {turned.getBoundingBox()};
            test.expect(hit(boxes, front, x1, y1, z1) && !hit(boxes, front, x2, y2, z2)
                && block.getInteractionHitboxTypeIndex() == block.getHitboxTypeIndex(),
                name + " faces " + front + " with aligned contact surfaces and open space");
        }
    }

    private void built() {
        surface("Battery", 10, 30, 10, 0, 29.5, 0);
        surface("High_Capacity_Battery", 5, 31.5, 0, 0, 31.5, 0);
        surface("Fluid_Tank", 0, 31.5, 0, 11, 31, 11);
        surface("Creative_Power_Source", 12, 9, 12, 8, 9, 0);
        surface("Fuel_Generator", 0, 31, 0, 11, 25, -11);
        surface("Pulverizer", 11, 31, 0, 0, 27, 0);
        surface("Fluid_Pump", 3, 14, 15, 11, 4, 0);
        surface("Charge_Station", 0, 15.9, 0, 0, 16.1, 0);
        surface("Fertilizer", 13, 14, 0, 13, 17, 0);
        surface("Block_Placer", 0, 14, 15, 0, 6, 15);
        surface("Tree_Cutter", 0, 9, 15, 0, 4, 15);
        surface("Steam_Boiler", 0, 31.9, 0, 6, 31.9, 0);
        for (int side : new int[]{-1, 1}) {
            surface("Steam_Boiler", 0, 16, side * 15.9, 8, 16, side * 15.9);
            surface("Steam_Boiler", side * 15.9, 16, 0, side * 15.9, 16, 8);
        }
        surface("Transmission_Terminal", 0, 30, 0, 9, 24, 0);
        for (int yaw = 0; yaw < 4; yaw++) {
            var p = cell(yaw, CONTROLLER);
            var front = FACES.get(yaw);
            long owner = BlockPos.pack(p.x, p.y, p.z);
            test.expect(Assembly.BUILT.equals(Blocks.state(world, p.x, p.y, p.z)) && Assemblies.parts(world, owner).length == 26
                && deck(world, p.x, p.y, p.z, front), front + " drill follows the deck, bore, lip and readout");
            var gap = cell(yaw, 9);
            var placed = KineticPlacement.decide(world, BlockType.getAssetMap().getAsset("Rock_Stone"),
                gap, null, null, null, false);
            test.expect(Blocks.boxes(world, gap.x, gap.y, gap.z).length == 0
                && !Blocks.isClear(Blocks.type(world, gap.x, gap.y, gap.z))
                && KineticPlacement.IN_THE_WAY.equals(placed.refusal()), front + " walking lane protects fitted cores");
            var lane = cell(yaw, 10);
            var foot = cell(yaw, 0);
            var eye = new Vector3d(lane).add(.5, .5, .5);
            var aim = new Vector3d(foot).add(.5, .4, .5).sub(eye);
            test.expect(foot.equals(KineticPlacement.clicked(world, gap, eye, aim)),
                front + " aiming through the open frame hits the base");
            test.expect(BlockBreaking.hardness(world, gap.x, gap.y, gap.z) < 0
                && !BlockBreaking.shatter(world, gap.x, gap.y, gap.z)
                && BlockBreaking.hardness(world, foot.x, foot.y, foot.z) >= 0,
                front + " machines can break visible feet but cannot mine air in the frame");
            for (int i = 0; i < 27; i++) {
                if (i != CONTROLLER) {
                    inspectPart(yaw, i, owner);
                }
            }
        }
        long pole = BlockPos.pack(x + 14, y + 1, z + 15);
        var fitted = Blocks.type(world, x + 14, y + 1, z + 15);
        var terminal = Blocks.type(world, x + 18, y + 1, z + 15);
        var controller = Blocks.withoutState(fitted);
        test.expect(Assembly.BUILT.equals(Blocks.state(world, x + 14, y + 1, z + 15))
            && canUse(fitted) && canUse(terminal),
            "finished pole and terminal open a line readout (" + describe(fitted) + ", " + describe(terminal) + ")");
        test.expect(controller != null && List.of("Linked", "Paused", "Working", "Charged", "ChargedSolo").stream()
            .allMatch(state -> canUse(controller.getBlockForState(state))), "link and power changes preserve the line readout");
        for (int dx : new int[]{13, 15}) {
            Box[] post = Blocks.boxes(world, x + dx, y + 1, z + 15);
            test.expect(Blocks.base(world, x + dx, y + 1, z + 15) == pole
                && "BuiltPole".equals(Blocks.state(world, x + dx, y + 1, z + 15))
                && hit(post, SOUTH, 0, 22, 0) && !hit(post, SOUTH, 13, 22, 0)
                && noPrompt(Blocks.type(world, x + dx, y + 1, z + 15)), "narrow support without a dead prompt at " + dx);
        }
        test.expect(canUse(Blocks.type(world, x + 11, y + 1, z + 6)), "the laser's ordinary front frame still opens its menu");

        // Simulate parts saved with the generic shape, then allow one full assembly reconciliation.
        var old = cell(1, 26);
        test.expect(Blocks.setState(world, old.x, old.y, old.z, Assembly.BUILT)
            && Blocks.setState(world, x + 15, y + 1, z + 15, Assembly.BUILT), "restore older generic fitted parts");
    }

    private void inspectPart(int yaw, int i, long owner) {
        var p = cell(yaw, i);
        Direction front = FACES.get(yaw);
        int layer = i / 9, row = i / 3 % 3, col = i % 3;
        String expected = "BuiltDrill" + layer + row + col + "R" + Math.floorMod(yaw - i, 4);
        BlockType block = Blocks.type(world, p.x, p.y, p.z);
        String state = Blocks.state(world, p.x, p.y, p.z);
        Box[] boxes = Blocks.boxes(world, p.x, p.y, p.z);
        boolean gap = layer > 0 && row != 1;
        boolean shape = gap ? openLane(p, front, layer)
            : canUse(block) && Arrays.stream(boxes).anyMatch(box -> box.getVolume() > 0);
        if (layer == 0 && row != 1 && col != 1) {
            int side = 15 * (col - 1), edge = 15 * (row - 1);
            shape &= hit(boxes, front, 0, 23, 0) && !hit(boxes, front, 0, 25, 0)
                && !hit(boxes, front, side, 22, 0) && !hit(boxes, front, 0, 22, edge)
                && hit(boxes, front, -side, 22, 0) && hit(boxes, front, 0, 22, -edge);
        } else if (layer == 1 && row == 1 && col != 1) {
            int outer = 14 * (col - 1);
            shape &= hit(boxes, front, 0, 7, 0) && !hit(boxes, front, 0, 7, 14)
                && hit(boxes, front, -outer, 23, 0) && !hit(boxes, front, outer, 23, 0);
        } else if (layer > 0 && row == 1 && col == 1) {
            shape &= hit(boxes, front, 0, 9, 0) && !hit(boxes, front, 15, 9, 15);
        }
        if (!shape || !expected.equals(state) || Blocks.base(world, p.x, p.y, p.z) != owner
                || block == null || block.getInteractionHitboxTypeIndex() != block.getHitboxTypeIndex()
                || !CORES.get(i % CORES.size()).equals(Blocks.withoutState(block).getId())) {
            test.fail(front + " drill at " + p + " expected " + expected + " with correct shape, owner, tier and prompt, got "
                + state + " (" + describe(block) + ")");
        }
    }

    private static String describe(BlockType block) {
        if (block == null) {
            return "unloaded";
        }
        return "collision " + block.getHitboxTypeIndex() + ", selection " + block.getInteractionHitboxTypeIndex()
            + ", hint " + block.getInteractionHint() + ", actions " + block.getInteractions();
    }

    private void removeParts() {
        var old = cell(1, 26);
        test.expect(openLane(old, EAST, 2)
            && noPrompt(Blocks.type(world, x + 15, y + 1, z + 15)),
            "rechecking a saved assembly repairs both the walking gap and pole prompt");
        for (int yaw = 0; yaw < 4; yaw++) {
            put(cell(yaw, 26), "air", SOUTH);
        }
        test.place(x + 14, y + 1, z + 15, "air", UP);
    }

    private void loose() {
        for (int yaw = 0; yaw < 4; yaw++) {
            for (int i = 0; i < 26; i++) {
                var p = cell(yaw, i);
                String id = i == CONTROLLER ? MiningMachines.DRILL : CORES.get(i % CORES.size());
                BlockType block = Blocks.type(world, p.x, p.y, p.z);
                if (block == null || !id.equals(block.getId()) || !cube(Blocks.boxes(world, p.x, p.y, p.z))
                        || Blocks.base(world, p.x, p.y, p.z) != BlockPos.pack(p.x, p.y, p.z)) {
                    test.fail("folding the " + FACES.get(yaw) + " drill should restore " + id + " and its full collision at " + p);
                }
            }
        }
        for (int dx : new int[]{13, 15}) {
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + dx, y + 1, z + 15))
                && cube(Blocks.boxes(world, x + dx, y + 1, z + 15)), "the pole returns loose frame " + dx);
        }
    }
}
