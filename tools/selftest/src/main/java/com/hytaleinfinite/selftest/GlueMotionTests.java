package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.LinearPart;
import com.hytaleinfinite.kinetic.motion.MotionGroup;
import com.hytaleinfinite.kinetic.motion.MotionPlacement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;
import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** Real drives move the same bent arm along X, Z and Y. Only its inner block touches the drive. */
final class GlueMotionTests {
    private static final int TRAVEL = 4;
    private static final String MOTOR = "Kinetic_Creative_Motor", STOP = "Kinetic_Elevator_Pulley";
    private static final String PLANKS = "Wood_Hardwood_Planks", BEAM = "Wood_Hardwood_Beam";
    private static final String ELBOW = "Rock_Basalt", TIP = "Rock_Stone_Brick", STONE = "Rock_Stone";
    private static final String COBBLE = "Rock_Stone_Cobble", BAR = "Ingredient_Bar_Iron";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Rig car, work, sticky, push, drum, pickup;
    private final List<Rig> rigs;
    private ItemPort oldChest;

    GlueMotionTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        car = new Rig(CARRIAGE, pos(4, 2, 4), EAST, SOUTH, 0);
        work = new Rig(CAR, pos(4, 2, 15), EAST, SOUTH, 0);
        sticky = new Rig(STICKY, pos(14, 4, 6), SOUTH, EAST, 0);
        push = new Rig(PISTON, pos(22, 4, 16), SOUTH, EAST, 0);
        drum = new Rig(PULLEY, pos(21, 9, 6), DOWN, EAST, 0);
        pickup = new Rig(PULLEY, pos(15, 9, 16), DOWN, EAST, TRAVEL);
        rigs = List.of(car, work, sticky, push, drum, pickup);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(9, this::build);
        test.step(18, this::start);
        test.step(55, this::unblock);
        watch(56, 147, 1);
        test.step(148, this::reverse);
        test.step(193, this::unblockReturn);
        watch(194, 257, -1);
        test.step(258, this::home);
        test.step(274, this::releasePole);
        test.step(314, this::releaseHead);
        test.step(370, this::finish);
        return 371;
    }

    private long pos(int dx, int dy, int dz) {
        return BlockPos.pack(x + dx, y + dy, z + dz);
    }

    private static long along(long p, Direction d, int n) {
        return BlockPos.offset(p, d.dx * n, d.dy * n, d.dz * n);
    }

    private void put(long p, String id, Direction face) {
        test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), id, face);
    }

    private boolean is(long p, String id) {
        var block = Blocks.withoutState(Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)));
        return block != null && id.equals(block.getId());
    }

    private void wrench(long p, boolean crouch) {
        test.expect(LinearMotion.adjust(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), crouch) != null,
            "linear wrench reaches " + BlockPos.toString(p));
    }

    private void clear() {
        for (int h = 10; h >= 1; h--) {
            for (int i = 2; i <= 25; i++) {
                for (int j = 1; j <= 23; j++) {
                    if (Blocks.type(world, x + i, y + h, z + j) != BlockType.EMPTY) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                    if (Fluids.fluid(world, x + i, y + h, z + j) != null) {
                        Fluids.set(world, x + i, y + h, z + j, null, 0);
                    }
                }
            }
        }
    }

    private void build() {
        // An interrupted run can return poles and chest contents just after removal.
        clear();
        DroppedItems.collect(world, new Vector3d(x, y, z), new Vector3d(x + 26, y + 11, z + 24),
            ContainerPort.of(new SimpleItemContainer((short) 16)));
        for (Rig r : rigs) r.build();
    }

    private final class Rig {
        final String kind, name;
        final long base, origin;
        final Direction way, side;
        final int start;
        int observed;
        final Set<Ref<EntityStore>> scenery = new HashSet<>();
        int seen;
        String fault;

        Rig(String kind, long base, Direction way, Direction side, int start) {
            this.kind = kind;
            name = kind + (start == 0 ? "" : " free hook");
            this.base = base;
            this.way = way;
            this.side = side;
            this.start = observed = start;
            origin = way == EAST ? along(base, UP, 2) : BlockPos.offset(base, way);
        }

        long root(int n) { return along(origin, way, n); }
        long bridge(int n) { return BlockPos.offset(root(n), side); }
        long elbow(int n) { return BlockPos.offset(bridge(n), side); }
        // The tip always occupies the elbow's next destination, including on the workshop.
        long tip(int n) { return BlockPos.offset(elbow(n), way); }
        long neighbour() { return BlockPos.offset(root(start), side.opposite()); }
        long motor() { return BlockPos.offset(base, WEST); }

        void speed(int rpm) {
            long p = motor();
            test.expect(KineticSource.set(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), rpm),
                name + " motor accepts " + rpm + " RPM");
        }

        void build() {
            put(motor(), MOTOR, EAST);
            speed(0);
            if (way == EAST) {
                for (int i = 0; i <= TRAVEL; i++) put(along(base, EAST, i), GANTRY, EAST);
                put(BlockPos.offset(base, UP), kind, UP);
            } else {
                var p = new Vector3i(BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
                if (way == SOUTH) {
                    for (int i = 1; i <= TRAVEL; i++) put(along(base, NORTH, i), POLE, NORTH);
                }
                var turn = way == SOUTH ? MotionPlacement.align(world, p, kind, SOUTH) : RotationTuple.NONE;
                test.expect(Blocks.place(world, p.x, p.y, p.z, kind, turn), name + " fits the cross shaft");
            }
            put(root(start), this == work ? CHEST : PLANKS, UP);
            put(bridge(start), BEAM, side);
            put(elbow(start), ELBOW, UP);
            put(tip(start), this == work ? DRILL : TIP, EAST);
            put(neighbour(), STONE, UP);
            if (start == 0) put(tip(1), STOP, UP);
        }

        boolean bonded(int n) {
            return Bonds.group(world, root(n)).length == 4
                && Bonds.linked(world, root(n), bridge(n)) && Bonds.linked(world, bridge(n), elbow(n))
                && Bonds.linked(world, elbow(n), tip(n));
        }

        boolean arm(int n) {
            long p = bridge(n);
            return is(p, BEAM) && Blocks.rotation(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)).index()
                == Blocks.rotationFacing(side) && is(elbow(n), ELBOW) && is(tip(n), this == work ? DRILL : TIP);
        }

        boolean whole(int n) {
            return is(root(n), this == work ? CHEST : PLANKS) && arm(n) && bonded(n)
                && is(neighbour(), STONE) && Bonds.group(world, neighbour()).length == 1;
        }

        void join() {
            int edges = Bonds.join(world, root(start), tip(start));
            test.expect(edges == 3 && whole(start),
                name + " joins exactly three edges across a box with gaps (" + edges + ")");
            if (this != work) {
                boolean rail = way == EAST;
                long anchor = rail ? BlockPos.offset(base, UP) : root(start);
                long[] load = MotionGroup.discover(world, anchor, base);
                test.expect(load.length == (rail ? 5 : 4) && load[0] == anchor,
                    name + " discovers the branch once and excludes the adjacent stone");
            }
        }

        void observe(int direction) {
            int n = observed + direction;
            if (n >= 0 && n <= TRAVEL && is(bridge(n), BEAM)) {
                String behind = direction < 0 || way == EAST ? BlockType.EMPTY_KEY : head();
                test.expect(whole(n) && is(bridge(observed), BlockType.EMPTY_KEY)
                        && is(root(observed), behind)
                        && is(direction > 0 ? elbow(observed) : tip(observed), BlockType.EMPTY_KEY),
                    name + " carries each bond through the overlap from " + observed + " to " + n);
                observed = n;
            }
            if (way == EAST && fault == null) sample(direction);
        }

        // Check the actual native block entities midway through each crossing, independent of load order.
        void sample(int direction) {
            long carriage = BlockPos.offset(root(observed), DOWN);
            double offset = gantryOffset(world, carriage);
            if (Math.abs(offset) < .05 || Math.abs(offset) > .95) return;
            if (seen == 0) {
                long span = bridge(observed);
                test.expect(GantryDisplays.sceneryMoving(world, span) && !GantryDisplays.hidden(world, span)
                        && !Bonds.selectable(world, span) && Bonds.release(world, span) < 0 && bonded(observed),
                    name + " protects the moving bridge from a mid-step glue release");
                test.expect(MotionGroup.discover(world, span).length == 0,
                    name + " denies a second drive access to the moving bridge");
            }
            seen |= 1 << observed;
            var surface = GantryDisplays.contacts(world, carriage);
            fault = MovingSurfaceChecks.check(surface);
            if (fault != null) return;
            long stone = elbow(observed);
            double left = BlockPos.x(stone) + offset;
            var edge = new Vector3d(left + .01, BlockPos.y(stone) + .5, BlockPos.z(stone) + .5);
            if (!MovingSurfaceChecks.solid(surface, edge) || MovingSurfaceChecks.solid(surface, edge.sub(.02, 0, 0))) {
                fault = "the elbow has a stale contact at offset " + offset;
                return;
            }
            var refs = GantryDisplays.scenery(world, carriage);
            scenery.addAll(refs);
            var cells = new HashSet<Long>();
            cells.add(bridge(observed));
            cells.add(elbow(observed));
            if (this == car) {
                cells.add(root(observed));
                cells.add(tip(observed));
            }
            if (!Double.isFinite(offset) || direction * offset >= 0 || refs.size() != cells.size()) {
                fault = refs.size() + " displays at offset " + offset;
                return;
            }
            for (var ref : refs) {
                if (!ref.isValid() || !cells.remove(picture(ref, offset))) {
                    fault = "wrong model, pose or duplicate display at step " + observed;
                    return;
                }
            }
        }

        private long picture(Ref<EntityStore> ref, double offset) {
            var store = world.getEntityStore().getStore();
            var model = store.getComponent(ref, BlockEntity.getComponentType());
            var pose = store.getComponent(ref, TransformComponent.getComponentType());
            if (model == null || pose == null || store.getComponent(ref, Intangible.getComponentType()) == null) return 0;
            long p = switch (model.getBlockTypeKey()) {
                case PLANKS -> root(observed);
                case BEAM -> bridge(observed);
                case ELBOW -> elbow(observed);
                case TIP -> tip(observed);
                default -> 0;
            };
            int i = BlockPos.x(p), h = BlockPos.y(p), j = BlockPos.z(p);
            if (p == 0 || !pose.getPosition().isFinite()
                    || pose.getPosition().distanceSquared(i + .5 + offset, h + .5, j + .5) > 1e-8) return 0;
            var expected = Blocks.rotation(world, i, h, j);
            var actual = pose.getRotation();
            return Math.cos(actual.yaw() - expected.yaw().getRadians()) > .999999
                && Math.cos(actual.pitch() - expected.pitch().getRadians()) > .999999
                && Math.cos(actual.roll() - expected.roll().getRadians()) > .999999 ? p : 0;
        }

        void checkPictures(int end) {
            int expected = ((1 << TRAVEL) - 1) << (end == 0 ? 0 : 1);
            boolean parked;
            if (this == work) {
                // The glued span must keep both original models at the exact endpoint, even during a cut.
                var cells = new HashSet<>(Set.of(bridge(end), elbow(end)));
                parked = scenery.size() == 2 && scenery.stream().allMatch(ref -> ref.isValid()
                    && cells.remove(picture(ref, 0))) && cells.isEmpty();
            } else {
                parked = scenery.stream().noneMatch(Ref::isValid);
            }
            test.expect(fault == null && seen == expected && parked
                    && GantryDisplays.contacts(world, BlockPos.offset(root(end), DOWN)).isEmpty()
                    && !GantryDisplays.sceneryMoving(world, bridge(end)) && Bonds.selectable(world, bridge(end)),
                name + " shows each moving block in place and " + (this == work ? "keeps both mounted parts" : "removes all scenery") + " at " + end
                    + " (cells " + Integer.toBinaryString(seen) + (fault == null ? "" : ", " + fault) + ")");
            seen = 0;
            fault = null;
            scenery.clear();
        }

        String head() { return way == DOWN ? HOOK : this == sticky ? STICKY_HEAD : HEAD; }

        boolean mechanism(int n) {
            if (way == EAST) {
                long carriage = BlockPos.offset(root(n), DOWN);
                return is(carriage, kind) && gantryOffset(world, carriage) == 0
                    && GantryDisplays.scenery(world, carriage).isEmpty()
                    && GantryDisplays.entities(world, carriage).isEmpty();
            }
            int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
            var drive = LinearDrive.at(world, bx, by, bz);
            if (drive == null || drive.tripped() || drive.length() != n) return false;
            if (way == SOUTH && (drive.stock() != n || poles(world, bx, by, bz) + n != TRAVEL)) return false;
            for (int i = 1; i <= TRAVEL; i++) {
                long p = along(base, way, i);
                var part = LinearPart.at(world, p);
                if (i <= n) {
                    if (part == null || part.index() != i || part.owner() != base
                        || !is(p, i == n ? head() : way == DOWN ? ROPE : ROD)) return false;
                } else if (part != null) return false;
            }
            return true;
        }

        void parked(int travel, int load, String stage) {
            test.expect(mechanism(travel) && whole(load) && observed == load,
                name + " " + stage + " with the complete arm at " + load + " (last observed " + observed + ")");
        }
    }

    private ItemPort chest(int n) {
        long p = work.root(n);
        return ItemLookup.find(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), UP);
    }

    private boolean cargo(int n, boolean mined) {
        long p = work.root(n);
        var hold = MobileHold.at(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
        if (hold == null) return false;
        var contents = hold.contents();
        return contents.size() == (mined ? 2 : 1)
            && contents.stream().anyMatch(s -> BAR.equals(s.getItemId()) && s.getQuantity() == 7
                && Integer.valueOf(91).equals(s.getFromMetadataOrNull("CargoLot", Codec.INTEGER)))
            && (!mined || contents.stream().anyMatch(s -> COBBLE.equals(s.getItemId()) && s.getQuantity() == 1));
    }

    private void start() {
        for (Rig r : rigs) r.join();
        var box = chest(0);
        var batch = new ItemStack(BAR, 7).withMetadata("CargoLot", Codec.INTEGER, 91);
        test.expect(box != null && box.insert(batch, false) == 7, "stock the glued mobile chest");
        for (int i = 0; i < 3; i++) wrench(drum.base, true); // Four cells for the attached load.
        for (Rig r : rigs) r.speed(128);
    }

    private void unblock() {
        for (Rig r : rigs) {
            if (r == pickup) {
                r.parked(TRAVEL, TRAVEL, "lands on the glued arm without pushing it down");
            } else {
                r.parked(0, 0, "cannot push past an obstruction touching only the tip");
                test.expect(is(r.tip(1), STOP), r.name + " leaves the blocker in place");
                put(r.tip(1), "air", UP);
            }
        }
        oldChest = chest(0);
        test.expect(cargo(0, false) && oldChest != null && oldChest.extract(1, s -> true, true) != null,
            "blocked workshop preserves the marked batch and grants access before departure");
        put(work.tip(1), STONE, UP);
    }

    private void watch(int first, int last, int direction) {
        for (int tick = first; tick <= last; tick++) {
            test.step(tick, () -> {
                for (Rig r : rigs) r.observe(direction);
            });
        }
    }

    private void reverse() {
        car.checkPictures(TRAVEL);
        work.checkPictures(TRAVEL);
        for (Rig r : rigs) {
            r.parked(TRAVEL, TRAVEL, "reaches its stop");
            if (r.way != EAST) {
                long head = along(r.base, r.way, TRAVEL);
                test.expect(!Bonds.selectable(world, BlockPos.offset(r.base, r.way))
                        && !Bonds.selectable(world, head) && Bonds.join(world, head, r.root(TRAVEL)) < 0
                        && r.bonded(TRAVEL), r.name + " keeps generated sections out of the glued load");
            }
            if (r != push) put(r.elbow(TRAVEL - 1), STOP, UP);
            if (r.way == EAST) wrench(along(r.base, EAST, 2), false);
            else r.speed(-128);
        }
        test.expect(cargo(TRAVEL, true) && is(work.tip(1), BlockType.EMPTY_KEY),
            "the outboard drill cuts one stone through the glued bridge and the chest keeps one drop");
        test.expect(oldChest != null && oldChest.extract(1, s -> true, false) == null
                && oldChest.insert(new ItemStack(BAR), false) == 0,
            "the pre-move inventory handle cannot take or add cargo");
    }

    private void unblockReturn() {
        for (Rig r : rigs) {
            if (r == push) {
                r.parked(0, TRAVEL, "retracts without pulling on its glued load");
            } else {
                r.parked(TRAVEL, TRAVEL, "waits with just the returning outer elbow blocked");
                test.expect(is(r.elbow(TRAVEL - 1), STOP), r.name + " leaves the return blocker intact");
                put(r.elbow(TRAVEL - 1), "air", UP);
            }
        }
        test.expect(cargo(TRAVEL, true), "blocked return cannot replay the drill stroke");
    }

    private void home() {
        car.checkPictures(0);
        work.checkPictures(0);
        for (Rig r : rigs) r.parked(0, r == push ? TRAVEL : 0, "completes the return");
        test.expect(cargo(0, true) && oldChest != null && !oldChest.canExtract(),
            "new chest at the same site owns the entire batch");
        test.expect(Bonds.release(world, car.tip(0)) == 3 && Bonds.group(world, car.root(0)).length == 1
                && MotionGroup.discover(world, BlockPos.offset(car.base, UP), car.base).length == 2,
            "releasing the outer tip separates the branch from the carriage and its top block");
        wrench(car.base, false);
        long tail = along(sticky.base, NORTH, TRAVEL);
        long anchor = BlockPos.offset(tail, EAST);
        put(anchor, STONE, UP);
        test.expect(Bonds.join(world, tail, anchor) == 1, "bond the last loose pole to a neighbouring build");
        sticky.speed(128);
    }

    private void releasePole() {
        long tail = along(sticky.base, NORTH, TRAVEL);
        long anchor = BlockPos.offset(tail, EAST);
        test.expect(sticky.mechanism(0) && sticky.whole(0) && is(tail, POLE)
                && is(anchor, STONE) && Bonds.linked(world, tail, anchor),
            "a powered piston cannot consume a pole bonded to a build");
        test.expect(Bonds.release(world, anchor) == 1, "release the pole without disturbing the load");
    }

    private void releaseHead() {
        test.expect(car.mechanism(TRAVEL) && is(car.root(TRAVEL), PLANKS) && is(car.root(0), BlockType.EMPTY_KEY)
                && car.arm(0) && is(car.bridge(TRAVEL), BlockType.EMPTY_KEY),
            "only the top block rides the unglued carriage");
        wrench(car.base, false);
        long tail = along(sticky.base, NORTH, TRAVEL);
        test.expect(sticky.mechanism(TRAVEL) && sticky.whole(TRAVEL)
                && is(tail, BlockType.EMPTY_KEY) && is(BlockPos.offset(tail, EAST), STONE),
            "sticky head takes its glued load out again without moving the former pole anchor");
        wrench(along(sticky.base, SOUTH, TRAVEL), true);
        sticky.speed(-128);
    }

    private void finish() {
        test.expect(sticky.mechanism(0) && sticky.whole(TRAVEL),
            "releasing the head leaves the arm assembled while all four poles return");
        test.expect(car.mechanism(0) && is(car.root(0), PLANKS) && car.arm(0)
                && Bonds.group(world, car.tip(0)).length == 1 && Bonds.group(world, car.root(0)).length == 1,
            "bringing the carriage back against the loose arm does not silently glue it again");
        for (Rig r : rigs) {
            if (r == car) continue;
            int n = r == sticky || r == push ? TRAVEL : 0;
            test.expect(r.whole(n) && Bonds.release(world, r.tip(n)) == 3,
                r.name + " still owns exactly the three original bonds");
        }
        var box = chest(0);
        test.expect(box != null && cargo(0, true) && box.extract(7, s -> BAR.equals(s.getItemId()), false) != null
                && box.extract(1, s -> COBBLE.equals(s.getItemId()), false) != null
                && box.extract(1, s -> true, true) == null, "the returned workshop can be completely unloaded once");
        test.expect(DroppedItems.within(world, new Vector3d(x, y, z), new Vector3d(x + 26, y + 11, z + 24)).isEmpty(),
            "glue motion, jams, pickup and releases shed no items");
        clear();
    }
}
