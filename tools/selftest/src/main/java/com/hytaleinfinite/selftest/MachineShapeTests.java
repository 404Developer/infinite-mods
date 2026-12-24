package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Place every machine in four orientations with independently turned parts, then dismantle each one. */
record MachineShapeTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<Direction> FACES = List.of(SOUTH, EAST, NORTH, WEST);
    private static final List<String> GRADES = List.of(Cores.FRAME, "Circuitry_Core_Copper", "Circuitry_Core_Steel",
        "Circuitry_Core_Silicon", "Circuitry_Core_Cobalt", "Circuitry_Core_Carbon", "Circuitry_Core_Prism");

    // Positions in model texels from the controller's floor centre. Front is +Z.
    private record Point(double x, double y, double z, boolean solid) {}
    private record Plan(String name, int parts, Point... samples) {}

    private static Point hit(double x, double y, double z) { return new Point(x, y, z, true); }
    private static Point gap(double x, double y, double z) { return new Point(x, y, z, false); }

    private static final List<Plan> PLANS = List.of(
        new Plan("Assembler", 3, hit(0, 16, 8), hit(2, 43, 0), hit(-42, 27, 0), gap(-42, 31, 0), gap(-32, 47, 13)),
        new Plan("Centrifuge", 1, hit(0, 14, 10), hit(11, 44, 11), gap(14, 44, 0), hit(0, 62, 0)),
        new Plan("Powered_Furnace", 1, hit(0, 12, 8), hit(0, 46, 9), gap(0, 46, 12), gap(11, 62, 0)),
        new Plan("Foundry", 3, hit(-10, 15, 0), hit(4, 50, 0), hit(26, 43, 12), gap(-9, 38, 10), gap(22, 61, 0)),
        new Plan("Grinder", 7, hit(0, 16, 10), hit(-41, 40, -20), hit(-12, 54, -14), gap(0, 46, 0), gap(-38, 40, -38)),
        new Plan("Large_Generator", 17, hit(10, 11, 15), hit(32, 29, 13), gap(32, 31, 13), hit(32, 60, 0),
            gap(44, 60, 0), hit(0, 55, -64), gap(12, 55, -64)),
        new Plan("Bio_Generator", 1, hit(0, 17, 15), hit(0, 62, 0), gap(8, 62, 0), gap(14, 55, 14)),
        new Plan("Lava_Generator", 1, hit(0, 17, 15), hit(6, 59, 0), gap(0, 59, 0), gap(14, 55, 14)),
        new Plan("Refinery", 9, hit(8, 14, 10), hit(1, 27, 9), gap(1, 30, 9), hit(32, 46, -62), gap(-10, 42, -39)),
        new Plan("Refinery_Chamber", 5, hit(1, 13, -9), hit(0, 13, -76), gap(1, 13, 11), gap(11, 13, -39), hit(11, 24, -39)),
        new Plan("Industrial_Chiller", 1, hit(11, 7, 14), hit(47, 18, 0), hit(8, 20, 11), gap(8, 24, 11), gap(26, 20, -11)),
        new Plan("Steam_Turbine", 3, hit(14, 12, -1), hit(-39, 40, -1), hit(-6, 43, -9), gap(-1, 43, 0), gap(-4, 59, 0)),
        new Plan("Block_Breaker", 2, hit(0, 6, 0), gap(0, 13, 0), hit(-32, 20, 0), hit(40, 21, 0), gap(42, 24, -13)),
        new Plan("Mining_Laser", 1, hit(0, 6, 32), hit(0, 22, 46), gap(0, 11.5, 46), hit(0, 22, 0), gap(0, 14, 12)),
        new Plan("Solar_Panel", 15, hit(0, 16, 0), gap(0, 16, -32), hit(31, 2, -34), gap(31, 25, -34),
            hit(0, 55, -43), gap(0, 40, -43)),
        new Plan("Drone_Station", 11, hit(0, 10, 5), hit(0, 31, -32), gap(0, 40, -32), hit(34, 60, 4), hit(-36, 60, -42)),
        new Plan("Large_Battery", 3, hit(-15, 16, 0), hit(-15, 48, 32), gap(-14, 31, 0), gap(-14, 33, 32)),
        new Plan("Transmission_Pole", 2, hit(0, 8, 14), gap(0, 22, 12), hit(12, 17, 0), gap(12, 20, 0), hit(-32, 22, 0)),
        new Plan("Deep_Drill", 26, hit(0, 23, 0), gap(0, 25, 0), hit(-32, 39, -32), gap(-32, 39, -18), hit(0, 73, -32)),
        new Plan("Research_Station", 3, hit(0, 10, 14), hit(40, 42, 2), hit(17, 42, 0),
            gap(44, 56, 1), gap(9, 45, 12), gap(27, 28, -12)),
        new Plan("Augmentation_Station", 10, hit(0, 8, 2), hit(32, 29, 0), hit(-32, 37, -31),
            gap(0, 15, 2), gap(11, 25, -10), gap(44, 57, 2)),
        new Plan("Atomic_Forge", 8, hit(0, 24, 0), hit(0, 20, 30), hit(30, 16, 30),
            gap(13, 27, 13), gap(24, 26, 26), gap(43, 6, 43)),
        new Plan("Crystal_Reactor", 8, hit(0, 18, -32), gap(15, 16, -32), hit(0, 10, -9), gap(42, 21, 9)),
        new Plan("Prism_Ring", 8, hit(22, 15, -32), gap(-15, 16, -32), hit(0, 10, -9), gap(45, 18, -14)),
        new Plan("Quantum_Research", 3, hit(16, 2.667, -6.667), hit(38, 17.333, 3.333), gap(31.333, 5.333, 3.333), gap(38.667, 36, 0)),
        new Plan("Archive", 5, hit(0, 30, 1), hit(32, -30, 12), gap(32, 30, 2), gap(45, 18, 14)),
        new Plan("Tainted_Refinery", 9, hit(0, 15, -12), hit(-32, 51, 32), hit(-32, 42, 64),
            gap(12, 60, 12), gap(-18, 56, 5), gap(-42, 53, 64)),
        new Plan("Module_Splicer", 4, hit(0, 10, 15), hit(-32, 25, 32), hit(32, 26, -3),
            gap(0, 18, 32), gap(-45, 29, 45), gap(0, 23, 14)),
        new Plan("Arcane_Research_Station", 3, hit(0, 10, 14), hit(40, 42, 2), hit(17, 42, 0),
            gap(44, 56, 1), gap(9, 45, 12), gap(27, 28, -12))
    );

    static List<String> names() {
        return PLANS.stream().map(Plan::name).toList();
    }

    int schedule() {
        // Two floors and two rounds. Stagger the last part placements so the fits start on different ticks.
        int settle = 6 * world.getTps() + 18;
        int round = 2 * settle + PLANS.size() * 2 + 14;
        test.step(0, this::clear);
        for (int yaw = 0; yaw < 4; yaw++) {
            for (int i = 0; i < PLANS.size(); i++) {
                var machine = new Fixture(i, yaw);
                int start = 5 + yaw / 2 * round + 2 * i + yaw % 2;
                test.step(start, machine::place);
                test.step(start + 4, machine::fit);
                test.step(start + settle, machine::inspect);
                test.step(start + settle + 3, machine::repair);
                test.step(start + 2 * settle + 3, machine::repaired);
            }
        }
        return 2 * round;
    }

    private void clear() {
        for (int dy : new int[]{8, 7, 6, 3, 2, 1}) {
            for (int dx = 0; dx <= 29; dx++) {
                for (int dz = 1; dz <= 29; dz++) {
                    var type = Blocks.type(world, x + dx, y + dy, z + dz);
                    if (type != null && type != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private record Cell(Vector3i pos, String id, Direction facing) {}

    private final class Fixture {
        private final Plan plan;
        private final Cell controller;
        private final long owner;
        private final int index, yaw;
        private final List<Cell> parts = new ArrayList<>();
        private Cell removed;
        private Box[] resting;
        private String ports;

        Fixture(int index, int yaw) {
            this.index = index;
            this.yaw = yaw;
            plan = PLANS.get(index);
            int floor = y + 1 + yaw % 2 * 5;
            int height = plan.name.equals("Archive") ? 1 : 0;
            var p = new Vector3i(x + 2 + index % 6 * 5, floor + height, z + 3 + index / 6 * 6);
            controller = new Cell(p, "Circuitry_" + plan.name, FACES.get(yaw));
            owner = BlockPos.pack(p.x, p.y, p.z);
        }

        private String label() {
            return plan.name + " facing " + controller.facing;
        }

        private void put(Cell cell) {
            var p = cell.pos;
            if (!Blocks.place(world, p.x, p.y, p.z, cell.id, SignalPlacement.along(cell.facing.dx, cell.facing.dz))) {
                test.fail(label() + " could not place " + cell.id + " at " + p);
            }
        }

        void place() {
            put(controller);
            // The bare lab stations already have shaped feet and cutouts before any frames are fitted.
            resting = boxes(controller);
        }

        void fit() {
            var p = controller.pos;
            var sites = Assemblies.of(world).missing(p.x, p.y, p.z);
            var bill = AssemblyCard.parts(plan.name, p, controller.facing);
            test.expect(AssemblyCard.matches(bill, sites) && !Assemblies.isReady(world, p.x, p.y, p.z),
                label() + " needs exactly the parts on its rotated plan");
            if (!test.expect(sites.size() == plan.parts && sites.stream().allMatch(Assemblies.Missing::clear),
                    label() + " has room for every required part (" + plan.parts + ")")) {
                return;
            }
            for (var site : sites) {
                int n = index + parts.size();
                String id = Cores.FRAME.equals(site.part()) ? GRADES.get((n + yaw * 2) % GRADES.size()) : site.part();
                long pos = site.pos();
                var cell = new Cell(new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)), id, FACES.get(n % 4));
                parts.add(cell);
                put(cell);
            }
        }

        void inspect() {
            var p = controller.pos;
            if (!test.expect(Assemblies.isReady(world, p.x, p.y, p.z) && Assemblies.parts(world, owner).length == plan.parts,
                    label() + " finishes with every fitted cell")) {
                return;
            }
            check(controller);
            ports = AssemblyCard.ports(world, owner);
            test.expect(ports.equals(AssemblyCard.expectedPorts(plan.name)), "outer ports " + label() + " " + ports);
            for (Cell part : parts) {
                check(part);
            }
            for (Point sample : plan.samples) {
                sample(sample);
            }
            if (plan.name.equals("Deep_Drill")) {
                walk(-41, 41, 24, 0);
                walk(-41, 41, 24, -64);
            } else if (plan.name.equals("Drone_Station")) {
                walk(-10, 41, 32, -32);
            }

            // Break a reachable part, leaving the controller and all other parts in place.
            removed = parts.stream().filter(cell -> boxes(cell).length > 0).findFirst().orElse(null);
            if (removed == null) {
                test.fail(label() + " has no reachable fitted part");
                return;
            }
            var q = removed.pos;
            test.place(q.x, q.y, q.z, "air", UP);
        }

        private Box[] boxes(Cell cell) {
            var p = cell.pos;
            return Blocks.boxes(world, p.x, p.y, p.z);
        }

        private void check(Cell cell) {
            var p = cell.pos;
            BlockType block = Blocks.type(world, p.x, p.y, p.z);
            BlockType base = Blocks.withoutState(block);
            String state = Blocks.state(world, p.x, p.y, p.z);
            Box[] boxes = boxes(cell);
            boolean visible = boxes.length > 0;
            // Only the two upper front and rear rows of the drill are completely open fitted cells.
            int row = (p.x - controller.pos.x) * controller.facing.dx + (p.z - controller.pos.z) * controller.facing.dz;
            boolean open = plan.name.equals("Deep_Drill") && p.y > controller.pos.y && row != -1;
            boolean pole = plan.name.equals("Transmission_Pole");
            boolean menu = visible && (!pole || cell == controller);
            var built = base == null ? null : base.getBlockForState(Assembly.BUILT);
            boolean valid = base != null && cell.id.equals(base.getId()) && Blocks.base(world, p.x, p.y, p.z) == owner
                && Blocks.origin(world, p.x, p.y, p.z) == BlockPos.pack(p.x, p.y, p.z)
                && Direction.of(Blocks.rotate(Blocks.rotation(world, p.x, p.y, p.z), 0, 0, 1)) == cell.facing
                && block.getHitboxTypeIndex() != base.getHitboxTypeIndex() && !Blocks.isClear(block)
                && block.getInteractionHitboxTypeIndex() == block.getHitboxTypeIndex()
                && (cell == controller ? built != null && built.getHitboxTypeIndex() == block.getHitboxTypeIndex()
                    : state.startsWith(Assembly.BUILT) && !state.equals(Assembly.BUILT))
                && visible != open && menuMatches(block, menu, pole ? "transmission" : "machine");
            if (visible) {
                valid &= Arrays.stream(boxes).allMatch(MachineShapeTests::inside) && targetsTop(p, boxes);
            } else {
                valid &= Blocks.reservedPart(block);
            }
            if (!valid) {
                test.fail(label() + " incorrect ownership, shape or selection on " + cell.id + " at " + p
                    + " (" + state + ", " + boxes.length + " boxes, owner " + BlockPos.toString(Blocks.base(world, p.x, p.y, p.z))
                    + ", hint " + (block == null ? "unloaded" : block.getInteractionHint()) + ")");
            }
        }

        /** Aim vertically onto the highest surface in this cell and compare the actual selection height. */
        private boolean targetsTop(Vector3i p, Box[] boxes) {
            Box top = boxes[0];
            for (Box box : boxes) {
                if (box.max.y > top.max.y) {
                    top = box;
                }
            }
            var eye = new Vector3d(p.x + (top.min.x + top.max.x) / 2, p.y + 2, p.z + (top.min.z + top.max.z) / 2);
            var hit = BlockHit.of(world, p, eye, new Vector3d(0, -1, 0));
            return hit.face() == UP && Math.abs(hit.y() + .5 - top.max.y) < 1e-5;
        }

        private Vector3d point(double side, double height, double forward) {
            var f = controller.facing;
            return new Vector3d(.5 + (side * f.dz + forward * f.dx) / 32, height / 32,
                .5 + (forward * f.dz - side * f.dx) / 32);
        }

        private void sample(Point sample) {
            var at = point(sample.x, sample.y, sample.z);
            var p = controller.pos;
            int dx = (int) Math.floor(at.x), dy = (int) Math.floor(at.y), dz = (int) Math.floor(at.z);
            var boxes = Blocks.boxes(world, p.x + dx, p.y + dy, p.z + dz);
            boolean solid = Arrays.stream(boxes).anyMatch(box -> box.containsPosition(at.x - dx, at.y - dy, at.z - dz));
            if (solid != sample.solid) {
                test.fail(label() + " missed a model sample " + sample);
            }
        }

        /** Sweep a 0.6 by 1.8 player across the deck from left to right, just above its surface. */
        private void walk(double left, double right, double floor, double forward) {
            var a = point(left, floor + .01, forward - 9.6);
            var b = point(right, floor + 57.61, forward + 9.6);
            var path = new Box(new Vector3d(a).min(b), new Vector3d(a).max(b));
            var p = controller.pos;
            boolean clear = true;
            for (Cell part : parts) {
                var q = part.pos;
                for (Box box : boxes(part)) {
                    clear &= !path.isIntersecting(box.offset(q.x - p.x, q.y - p.y, q.z - p.z));
                }
            }
            test.expect(clear && Arrays.stream(boxes(controller)).noneMatch(path::isIntersecting),
                label() + " leaves a walking lane at " + forward);
        }

        void repair() {
            boolean restored = removed != null && Assemblies.parts(world, owner).length == 0;
            for (Cell part : parts) {
                restored &= independent(part);
            }
            test.expect(restored && independent(controller), label() + " returns independent blocks with their original collision");
            if (removed == null) return;
            var p = controller.pos;
            var missing = Assemblies.of(world).missing(p.x, p.y, p.z);
            test.expect(missing.size() == 1 && missing.getFirst().clear() && missing.getFirst().accepts(removed.id)
                    && missing.getFirst().pos() == BlockPos.pack(removed.pos.x, removed.pos.y, removed.pos.z)
                    && !Assemblies.isReady(world, p.x, p.y, p.z),
                label() + " identifies only the lost part before repair");
            put(removed);
        }

        void repaired() {
            var p = controller.pos;
            test.expect(removed != null && Assemblies.isReady(world, p.x, p.y, p.z)
                    && Assemblies.parts(world, owner).length == plan.parts
                    && Assemblies.of(world).missing(p.x, p.y, p.z).isEmpty()
                    && ports.equals(AssemblyCard.ports(world, owner)),
                label() + " recovers all linked cells and outside ports after repair");
            if (removed != null) check(removed);
            for (Cell part : parts) {
                remove(part);
            }
            remove(controller);
        }

        private boolean independent(Cell cell) {
            var p = cell.pos;
            var block = Blocks.type(world, p.x, p.y, p.z);
            if (Blocks.base(world, p.x, p.y, p.z) != BlockPos.pack(p.x, p.y, p.z)) {
                return false;
            }
            if (cell == removed) {
                return block == BlockType.EMPTY && boxes(cell).length == 0;
            }
            if (block == null || !cell.id.equals(block.getId())
                    || !Blocks.DEFAULT_STATE.equals(Blocks.state(world, p.x, p.y, p.z))) {
                return false;
            }
            Box[] boxes = boxes(cell);
            Box[] expected = resting;
            if (cell != controller) {
                // A loose prism rod has its own shape. All parts must recover their original facing and geometry.
                var base = BlockType.getAssetMap().getAsset(cell.id);
                var facing = SignalPlacement.along(cell.facing.dx, cell.facing.dz);
                if (base == null || Blocks.rotation(world, p.x, p.y, p.z).index() != facing.index()) {
                    return false;
                }
                var shape = BlockBoundingBoxes.getAssetMap().getAsset(base.getHitboxTypeIndex());
                if (shape == null) {
                    return boxes.length == 1 && Math.abs(boxes[0].getVolume() - 1) < 1e-6;
                }
                var variant = shape.get(facing.index());
                expected = variant.hasDetailBoxes() ? variant.getDetailBoxes() : new Box[] {variant.getBoundingBox()};
            }
            if (boxes.length == 0 || boxes.length != expected.length) {
                return false;
            }
            for (int i = 0; i < expected.length; i++) {
                if (!inside(boxes[i]) || !boxes[i].min.equals(expected[i].min) || !boxes[i].max.equals(expected[i].max)) {
                    return false;
                }
            }
            return true;
        }

        private void remove(Cell cell) {
            var p = cell.pos;
            if (Blocks.type(world, p.x, p.y, p.z) != BlockType.EMPTY) {
                test.place(p.x, p.y, p.z, "air", UP);
            }
        }
    }

    private static boolean inside(Box box) {
        return box.getVolume() > 0 && box.min.x >= -1e-6 && box.min.y >= -1e-6 && box.min.z >= -1e-6
            && box.max.x <= 1.000001 && box.max.y <= 1.000001 && box.max.z <= 1.000001;
    }

    private static boolean menuMatches(BlockType block, boolean expected, String key) {
        String hint = block.getInteractionHint();
        boolean use = block.getInteractions() != null && block.getInteractions().get(InteractionType.Use) != null;
        if (expected) {
            return use && ("circuitry.interactionHints." + key).equals(hint);
        }
        return !use && (hint == null || hint.isBlank() || hint.equals(BlockType.EMPTY.getInteractionHint()));
    }
}
