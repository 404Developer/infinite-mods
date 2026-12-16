package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Three straight runs above the wrench yard. Compare visible parts with native rotating hard contacts. */
final class CouplerCollisionTests {
    private static final int START = 10, END = 17, SHORT = 25;
    private static final double EPS = 1e-5;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    CouplerCollisionTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 2;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::sweep);
        for (int gauge = Rail.COMPACT; gauge <= Rail.WIDE; gauge++) new Lane(gauge).schedule();
        test.step(180, this::clear);
        test.step(186, () -> test.expect(Containers.stacks(sweep()).stream().noneMatch(item ->
                CartWorks.BOGIE.equals(item.getItemId()) || item.getItemId().contains("_Coupler_")),
            "retrieved bogies and withdrawn drawbars leave no duplicate parts"));
        return 187;
    }

    private void clear() {
        for (int i = x + 3; i <= x + 27; i++) for (int j = z + 3; j <= z + 27; j++) {
            if (Math.abs((j - z) % 10 - 5) > 2) continue;
            for (int h = y + 3; h >= y - 1; h--) {
                if (Blocks.type(world, i, h, j) != BlockType.EMPTY) Blocks.place(world, i, h, j, "air", UP);
                if (Fluids.fluid(world, i, h, j) != null) Fluids.set(world, i, h, j, null, 0);
            }
        }
    }

    private SimpleItemContainer sweep() {
        var bin = new SimpleItemContainer((short) 64);
        DroppedItems.collect(world, new Vector3d(x + 1, y - 2, z + 1), new Vector3d(x + 30, y + 5, z + 30),
            ContainerPort.of(bin));
        return bin;
    }

    private static TransformComponent pose(Ref<EntityStore> ref) {
        return ref.isValid() ? ref.getStore().getComponent(ref, TransformComponent.getComponentType()) : null;
    }

    /** The native origin is the bottom centre. Our rails run east, so the final boxes are axis-aligned. */
    private record Surface(Ref<EntityStore> ref, Vector3d center, Vector3d half) {
        static Surface read(Ref<EntityStore> ref, boolean checkProfile) {
            var at = pose(ref);
            if (at == null) return null;
            var model = ref.getStore().getComponent(ref, ModelComponent.getComponentType());
            if (model == null || model.getModel() == null) return null;
            var box = model.getModel().getBoundingBox();
            if (box == null || checkProfile && RailPlatformTests.hard(ref, box.max.x, box.max.y, box.max.z) != null) return null;
            var center = at.getRotation().transform(new Vector3d(0, box.max.y / 2, 0)).add(at.getPosition());
            var half = at.getRotation().transform(new Vector3d(box.max.x, box.max.y / 2, box.max.z)).absolute();
            return new Surface(ref, center, half);
        }

        boolean covers(Vector3d point) {
            return Math.abs(point.x - center.x) <= half.x + EPS && Math.abs(point.y - center.y) <= half.y + EPS
                && Math.abs(point.z - center.z) <= half.z + EPS;
        }
    }

    private record Part(Ref<EntityStore> ref, String id) {}

    /** Each visible section must account for its own solid box, including all four pieces of a broad lock. */
    private static boolean match(List<Surface> boxes, Vector3d center, int dx, int dy, double dz) {
        var half = new Vector3d(dx, dy, dz).div(32);
        for (int i = 0; i < boxes.size(); i++) {
            var box = boxes.get(i);
            if (box.center.equals(center, EPS) && box.half.equals(half, EPS)) {
                boxes.remove(i);
                return true;
            }
        }
        return false;
    }

    private final class Lane {
        final int gauge, row;
        final double pin;
        final String label;
        Set<Ref<EntityStore>> moving = Set.of(), adjacent = Set.of();
        List<Part> visuals = List.of();
        final String lock;
        int phases;
        String fault;

        Lane(int gauge) {
            this.gauge = gauge;
            lock = switch (gauge) {
                case Rail.COMPACT -> "Kinetic_Coupler_Lock";
                case Rail.STANDARD -> "Kinetic_Standard_Coupler_Lock";
                case Rail.WIDE -> "Kinetic_Wide_Coupler_Lock";
                default -> throw new IllegalArgumentException();
            };
            pin = y + (gauge == Rail.COMPACT ? 11.5 : 21) / 32;
            row = z + 5 + 10 * gauge;
            label = "coupler gauge " + gauge + " · ";
        }

        void schedule() {
            test.step(6 + gauge, this::build);
            test.step(12, () -> {
                for (int i : new int[]{5, 7, START, START - 1, SHORT, SHORT - 1}) stock(i, i, true);
            });
            test.step(16, this::link);
            test.step(22, () -> raised(START));
            test.step(37, this::settled);
            test.step(39, () -> wrench(START, false, REVERSED));
            test.step(42, () -> {
                test.expect(same(START - 1, moving), label + "reversing preserves every contact");
                wrench(START - 1, false, REVERSED);
            });
            test.step(45, () -> brake(START, RELEASED));
            for (int tick = 47; tick <= 144; tick++) test.step(tick, this::observe);
            test.step(146, this::split);
            test.step(150, () -> raised(END));
            test.step(173, this::retired);
        }

        Rail rail(int i) { return Rail.at(world, x + i, y, row); }
        List<Ref<EntityStore>> contacts(int i) { return RailCouplers.entities(world, x + i, y, row); }

        void build() {
            var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST).findFirst().orElseThrow();
            String id = Railways.track(gauge).get(Rail.STRAIGHT);
            for (int i = 3; i <= 27; i++) {
                if (i > END && i < SHORT - 3) continue;
                test.place(x + i, y - 1, row, "Rock_Stone", UP);
                test.expect(Blocks.place(world, x + i, y, row, id, east), label + "eastbound track " + i);
            }
        }

        void stock(int i, int origin, boolean place) {
            var frame = new ItemStack(CartWorks.BOGIE).withMetadata("CouplerFrame", Codec.INTEGER, gauge * 100 + origin);
            var hand = new SimpleItemContainer((short) 1);
            if (place) hand.setItemStackForSlot((short) 0, frame);
            var actual = RailOrders.use(world, x + i, y, row, hand, (short) 0, true);
            test.expect(place ? actual == PARKED && hand.isEmpty() && frame.equals(rail(i).frame())
                    : actual == RECOVERED && !rail(i).occupied() && frame.equals(hand.getItemStack((short) 0)),
                label + (place ? "park" : "recover") + " marked frame " + origin + " at " + i + " · " + actual);
        }

        void brake(int i, RailOrders.Result expected) {
            var result = RailOrders.use(world, x + i, y, row, new SimpleItemContainer((short) 1), (short) 0, false);
            test.expect(result == expected, label + "brake expected " + expected + " got " + result);
        }

        void wrench(int i, boolean crouch, RailOrders.Result expected) {
            var result = RailOrders.wrench(world, x + i, y, row, crouch);
            test.expect(result == expected, label + "wrench expected " + expected + " got " + result);
        }

        boolean apart() {
            return rail(5).parked() && !rail(5).coupled() && rail(7).parked() && !rail(7).coupled()
                && !rail(6).occupied() && contacts(5).isEmpty() && contacts(6).isEmpty() && contacts(7).isEmpty();
        }

        boolean paired(int lead) {
            Rail a = rail(lead), b = rail(lead - 1);
            return a.coupled() && b.coupled() && a.length() == 2 && b.length() == 2
                && a.index() == 0 && b.index() == 1 && !a.spacer() && !b.spacer();
        }

        void link() {
            test.expect(CartWorks.couplingRange(gauge) == 1 && contacts(START).isEmpty() && contacts(SHORT).isEmpty()
                    && contacts(START - 1).isEmpty() && apart(), label + "only neighboring sockets can engage");
            test.expect(CartWorks.couple(world, pack(x + 7, y, row)) == NO_ROOM,
                label + "one empty rail puts the far frame out of reach");
            wrench(7, true, LINE);
            wrench(5, true, LINE);
            wrench(START, true, COUPLED);
            wrench(SHORT, true, COUPLED);
            test.expect(paired(START) && paired(SHORT) && apart(), label + "only the two touching pairs join");
        }

        List<Part> hardware() {
            var parts = new ArrayList<Part>();
            var query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType());
            world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    var p = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                    if (p.x < x + 2 || p.x > x + 28 || Math.abs(p.y - pin) > 1 || Math.abs(p.z - row - .5) > 2) continue;
                    var id = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack().getItemId();
                    if (id.contains("_Coupler_")) parts.add(new Part(chunk.getReferenceTo(i), id));
                }
            });
            return parts;
        }

        boolean same(int i, Set<Ref<EntityStore>> expected) {
            var active = contacts(i);
            return active.size() == expected.size() && active.containsAll(expected) && expected.stream().allMatch(Ref::isValid);
        }

        void raised(int lead) {
            var parts = hardware();
            var locks = parts.stream().filter(p -> p.id.equals(lock)).toList();
            boolean solid = locks.size() == 2 && parts.stream().noneMatch(p -> p.id.endsWith("_Hook"));
            for (Part part : locks) {
                var center = pose(part.ref).getPosition();
                int column = center.x < x + 20 ? lead : SHORT;
                var physical = contacts(column).stream().map(ref -> Surface.read(ref, true)).toList();
                solid &= center.y > pin + EPS && physical.stream().anyMatch(box -> box != null
                    && box.center.equals(center, EPS) && box.half.equals(new Vector3d(5, 5, gauge == Rail.COMPACT ? 6 : 3).div(32), EPS));
            }
            test.expect(solid && apart(), label + "both raised brass locks stay solid while "
                + (lead == START ? "closing" : "withdrawing"));
        }

        void settled() {
            moving = Set.copyOf(contacts(START));
            adjacent = Set.copyOf(contacts(SHORT));
            var parts = hardware();
            visuals = parts.stream().filter(p -> pose(p.ref).getPosition().x < x + 20).toList();
            boolean consistent = moving.size() == (gauge == Rail.COMPACT ? 3 : 6) && visuals.size() == 3
                && parts.size() == 6 && same(START, moving) && same(START - 1, moving);
            test.expect(consistent && aligned(START, true) && apart(),
                label + "the rod, sleeve and brass latch have matching hard surfaces only on touching pairs");
            test.expect(same(SHORT - 1, adjacent) && adjacent.stream().noneMatch(moving::contains) && jaws(),
                label + "the separate short lock blocks its housing and jaws while leaving air above the tie");
        }

        boolean jaws() {
            int count = gauge == Rail.COMPACT ? 3 : 6;
            if (adjacent.size() != count) return false;
            var shapes = adjacent.stream().map(ref -> Surface.read(ref, true)).toList();
            var lock = new Vector3d(x + SHORT, pin, row + .5);
            if (shapes.stream().anyMatch(s -> s == null) || shapes.stream().noneMatch(s -> s.covers(lock))) return false;
            if (gauge == Rail.COMPACT) return true;
            double width = (gauge == Rail.STANDARD ? 30 : 40) / 32.0;
            for (int sign : new int[]{-1, 1}) {
                var tie = new Vector3d(lock).add(0, 0, sign * width / 2);
                var above = new Vector3d(tie).add(0, 3.0 / 32, 0);
                var jaw = new Vector3d(lock).add(0, 3.0 / 32, sign * (width + 2.5 / 32));
                if (shapes.stream().noneMatch(s -> s.covers(tie)) || shapes.stream().anyMatch(s -> s.covers(above))
                        || shapes.stream().noneMatch(s -> s.covers(jaw))) return false;
            }
            return true;
        }

        /** Match the real item displays one-to-one, independently of the order used for collision. */
        boolean aligned(double lockX, boolean profiles) {
            var boxes = new ArrayList<Surface>();
            for (var ref : moving) {
                var surface = Surface.read(ref, profiles);
                if (surface == null) return false;
                boxes.add(surface);
            }
            boolean locked = false;
            for (var part : visuals) {
                var at = pose(part.ref);
                if (at == null) return false;
                var center = at.getPosition();
                if (part.id.equals(lock)) {
                    locked = center.equals(new Vector3d(x + lockX, pin, row + .5), EPS);
                    if (!matchLock(boxes, center)) return false;
                } else if (part.id.equals("Kinetic_Coupler_Bar")) {
                    if (!match(boxes, center, 11, 2, 2)) return false;
                } else if (part.id.equals("Kinetic_Coupler_Sleeve")) {
                    if (!match(boxes, center, 11, 3, 3)) return false;
                } else return false;
            }
            return locked && boxes.isEmpty();
        }

        boolean matchLock(List<Surface> boxes, Vector3d center) {
            if (gauge == Rail.COMPACT) return match(boxes, center, 5, 5, 6);
            int reach = gauge == Rail.STANDARD ? 30 : 40;
            double cheek = (reach + 2.5) / 32;
            return match(boxes, center, 5, 5, 3) && match(boxes, center, 1, 1, reach)
                && match(boxes, new Vector3d(center).add(0, 0, cheek), 5, 5, 2.5)
                && match(boxes, new Vector3d(center).sub(0, 0, cheek), 5, 5, 2.5);
        }

        void observe() {
            if (fault != null) return;
            for (int i = START; i <= END; i++) {
                var head = rail(i);
                if (head == null || head.index() != 0) continue;
                double mid = i + head.phase() / 12.0;
                if (!paired(i) || !same(i, moving) || !same(i - 1, moving) || !aligned(mid, false)) {
                    fault = "misaligned contacts at " + i + ", phase " + head.phase();
                }
                phases |= 1 << (head.phase() + 6);
                return;
            }
            fault = "no leading frame";
        }

        void split() {
            test.expect(fault == null && phases == 4095 && rail(END).index() == 0 && rail(END).phase() == 0,
                label + "solid parts follow the same displays through all twelve phases · " + phases + " " + fault);
            if (!rail(END).parked()) brake(END, PARKED);
            wrench(END, true, UNLINKED);
            wrench(SHORT, true, UNLINKED);
        }

        void retired() {
            test.expect(contacts(END).isEmpty() && contacts(END - 1).isEmpty() && contacts(SHORT).isEmpty()
                    && moving.stream().noneMatch(Ref::isValid) && adjacent.stream().noneMatch(Ref::isValid)
                    && visuals.stream().noneMatch(p -> p.ref.isValid()) && hardware().isEmpty() && apart(),
                label + "withdrawal retires every display and solid contact while spaced frames stay separate");
            stock(5, 5, false);
            stock(7, 7, false);
            stock(END, START, false);
            stock(END - 1, START - 1, false);
            stock(SHORT, SHORT, false);
            stock(SHORT - 1, SHORT - 1, false);
        }
    }
}
