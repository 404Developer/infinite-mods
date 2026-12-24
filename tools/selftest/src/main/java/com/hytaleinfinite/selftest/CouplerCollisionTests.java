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
import com.hytaleinfinite.kinetic.rail.CouplerTakeup;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailWrench;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Three straight runs above the wrench yard. Compare visible parts with native rotating hard contacts. */
final class CouplerCollisionTests {
    private static final int START = 10, END = 17, SHORT = 26, FAR = START - 5, REMOTE = SHORT - 6;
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
        test.step(313, this::clear);
        test.step(319, () -> test.expect(Containers.stacks(sweep()).stream().noneMatch(item ->
                RailWrenchTests.BOGIES.contains(item.getItemId()) || item.getItemId().contains("_Coupler_")),
            "retrieved bogies and withdrawn drawbars leave no duplicate parts"));
        return 320;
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
        final String prefix, lock;
        final Set<Ref<EntityStore>> reeling = new HashSet<>();
        Ref<EntityStore> movingLock;
        double lastRear = FAR + .5;
        int phases;
        String fault;

        Lane(int gauge) {
            this.gauge = gauge;
            prefix = switch (gauge) {
                case Rail.COMPACT -> "Kinetic_";
                case Rail.STANDARD -> "Kinetic_Standard_";
                case Rail.WIDE -> "Kinetic_Wide_";
                default -> throw new IllegalArgumentException();
            };
            lock = prefix + "Coupler_Lock";
            pin = y + (gauge == Rail.COMPACT ? 11.5 : 21) / 32;
            row = z + 5 + 10 * gauge;
            label = "coupler gauge " + gauge + " · ";
        }

        void schedule() {
            test.step(6 + gauge, this::build);
            test.step(12, () -> {
                for (int i : new int[]{FAR, START, REMOTE, SHORT}) stock(i, i, true);
            });
            test.step(15, this::outOfReach);
            test.step(18, this::reposition);
            test.step(22, this::link);
            test.step(28, () -> raised(START));
            for (int tick : new int[]{32, 38, 44}) test.step(tick, this::approach);
            test.step(72, this::settled);
            test.step(75, () -> wrench(START, false, REVERSED));
            test.step(78, () -> {
                test.expect(same(START - 1, moving), label + "reversing preserves every contact");
                wrench(START - 1, false, REVERSED);
            });
            test.step(81, () -> brake(START, RELEASED));
            for (int tick = 83; tick <= 180; tick++) test.step(tick, this::observe);
            test.step(182, this::split);
            test.step(186, () -> raised(END));
            test.step(209, this::retired);
            if (gauge != Rail.COMPACT) {
                broadPair(START + 2, true, true);
                broadPair(SHORT, gauge == Rail.STANDARD, gauge == Rail.WIDE);
            }
        }

        Rail rail(int i) { return Rail.at(world, x + i, y, row); }
        List<Ref<EntityStore>> contacts(int i) { return RailCouplers.entities(world, x + i, y, row); }

        void build() {
            var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST).findFirst().orElseThrow();
            String id = Railways.track(gauge).get(Rail.STRAIGHT);
            for (int i = 3; i <= 27; i++) {
                if (i > END && i < REMOTE - 1) continue;
                test.place(x + i, y - 1, row, "Rock_Stone", UP);
                test.expect(Blocks.place(world, x + i, y, row, id, east), label + "eastbound track " + i);
            }
        }

        void stock(int i, int origin, boolean place) {
            stock(i, origin, place, false);
        }

        void stock(int i, int origin, boolean place, boolean large) {
            var frame = new ItemStack(CartWorks.bogie(gauge, large))
                .withMetadata("CouplerFrame", Codec.INTEGER, gauge * 100 + origin);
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

        boolean vacant(int first, int last) {
            for (int i = first; i <= last; i++) if (rail(i).occupied() || !contacts(i).isEmpty()) return false;
            return true;
        }

        void outOfReach() {
            test.expect(sized(START, false) && sized(FAR, false) && sized(SHORT, false) && sized(REMOTE, false),
                label + "isolated short bogies keep their own visible frame and running surface");
            test.expect(CartWorks.couplingRange(gauge) == 5 && contacts(START).isEmpty() && contacts(FAR).isEmpty()
                    && vacant(FAR + 1, START - 1), label + "unlinked frames have no invisible hardware");
            test.expect(CartWorks.couple(world, pack(x + SHORT, y, row)) == NO_ROOM,
                label + "six cells exceed coupling range");
            wrench(REMOTE, true, LINE);
            wrench(SHORT, true, LINE);
        }

        void reposition() {
            test.expect(rail(REMOTE).parked() && !rail(REMOTE).coupled() && rail(SHORT).parked()
                    && !rail(SHORT).coupled() && vacant(REMOTE + 1, SHORT - 1)
                    && contacts(REMOTE).isEmpty() && contacts(SHORT).isEmpty() && hardware().isEmpty(),
                label + "neither distant end can reserve a gap, move or show a latch");
            var hand = new SimpleItemContainer((short) 1);
            var frame = rail(REMOTE).frame();
            test.expect(frame != null && RailOrders.use(world, x + REMOTE, y, row, hand, (short) 0, true) == RECOVERED
                    && frame.equals(hand.getItemStack((short) 0)) && !rail(REMOTE).occupied()
                    && RailOrders.use(world, x + SHORT - 1, y, row, hand, (short) 0, true) == PARKED
                    && hand.isEmpty() && frame.equals(rail(SHORT - 1).frame()),
                label + "move the very same marked bogie by hand to test direct engagement");
        }

        boolean paired(int lead) {
            Rail a = rail(lead), b = rail(lead - 1);
            return a.coupled() && b.coupled() && a.length() == 2 && b.length() == 2
                && a.index() == 0 && b.index() == 1 && !a.spacer() && !b.spacer();
        }

        void link() {
            wrench(START, true, COUPLED);
            wrench(SHORT, true, COUPLED);
            test.expect(paired(START) && paired(SHORT) && vacant(FAR, START - 2)
                    && CouplerTakeup.progress(world, pack(x + SHORT, y, row)) == 1,
                label + "five-cell and touching pairs both commit adjacent stock without spacers");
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

        double chassisX(int i) {
            var deck = RailPlatforms.entities(world, x + i, y, row);
            var at = deck.size() == 1 ? pose(deck.getFirst()) : null;
            return at == null ? Double.NaN : at.getPosition().x - x;
        }

        /** The paid item, visible frame and hard walking surface must all agree, even in motion. */
        boolean sized(int i, boolean large) {
            var paid = rail(i).frame();
            var shown = WagonDisplays.shown(world, x + i, y, row);
            String frame = prefix + (large ? "Long_Bogie_Frame" : "Train_Bogie_Frame");
            String wheel = prefix + (large ? "Long_Bogie_Wheel" : "Bogie_Wheel");
            var deck = RailPlatforms.entities(world, x + i, y, row);
            var box = deck.size() == 1 ? Surface.read(deck.getFirst(), true) : null;
            int halfLength = gauge == Rail.COMPACT ? 9 : large ? 46 : 16;
            int halfWidth = switch (gauge) {
                case Rail.COMPACT -> 8;
                case Rail.STANDARD -> large ? 28 : 30;
                case Rail.WIDE -> large ? 36 : 40;
                default -> throw new IllegalArgumentException();
            };
            return paid != null && CartWorks.bogie(gauge, large).equals(paid.getItemId())
                && shown.stream().map(ItemStack::getItemId).toList().equals(List.of(frame, wheel, wheel))
                && box != null && Math.abs(box.half.x - halfLength / 32.0) < EPS
                && Math.abs(box.half.z - halfWidth / 32.0) < EPS;
        }

        /** At several points during the roll compare the actual chassis, lock and native surfaces. */
        void approach() {
            double progress = CouplerTakeup.progress(world, pack(x + START, y, row));
            double front = chassisX(START), rear = chassisX(START - 1);
            test.expect(progress > 0 && progress < 1 && paired(START) && vacant(FAR, START - 2)
                    && sized(START, false) && sized(START - 1, false)
                    && progress == CouplerTakeup.progress(world, pack(x + START - 1, y, row))
                    && Math.abs(front - START - .5) < EPS && rear > lastRear && rear < START - .5
                    && Math.abs(rear - (FAR + .5 + 4 * progress)) < .3,
                label + "only the pulled chassis advances · travel " + progress + ", x " + rear);
            lastRear = rear;

            var parts = hardware().stream().filter(p -> pose(p.ref).getPosition().x < x + 20).toList();
            for (var part : parts) reeling.add(part.ref);
            var locks = parts.stream().filter(p -> p.id.equals(lock)).toList();
            if (movingLock == null && locks.size() == 1) movingLock = locks.getFirst().ref;
            var at = movingLock == null ? null : pose(movingLock);
            var active = contacts(START);
            reeling.addAll(active);
            var surfaces = new ArrayList<Surface>();
            for (var ref : active) {
                var box = Surface.read(ref, true);
                if (box != null) surfaces.add(box);
            }
            test.expect(locks.size() == 1 && at != null && locks.getFirst().ref.equals(movingLock)
                    && surfaces.size() == active.size() && same(START - 1, Set.copyOf(active))
                    && at.getPosition().y > pin && matchLock(surfaces, at.getPosition())
                    && Math.abs(at.getPosition().x - x - (front + rear) / 2) < .15
                    && sections(parts, surfaces, progress <= .7 ? 4 : 2),
                label + "raised lock and solid telescoping sections follow the moving gap · travel " + progress);
        }

        void raised(int lead) {
            var parts = hardware();
            var locks = parts.stream().filter(p -> p.id.equals(lock)).toList();
            boolean solid = locks.size() == 2 && parts.stream().noneMatch(p -> p.id.endsWith("_Hook")
                && (lead == END || pose(p.ref).getPosition().x > x + 20));
            for (Part part : locks) {
                var center = pose(part.ref).getPosition();
                int column = center.x < x + 20 ? lead : SHORT;
                var physical = contacts(column).stream().map(ref -> Surface.read(ref, true)).toList();
                solid &= center.y > pin + EPS && physical.stream().anyMatch(box -> box != null
                    && box.center.equals(center, EPS) && box.half.equals(new Vector3d(5, 5, gauge == Rail.COMPACT ? 6 : 3).div(32), EPS));
            }
            test.expect(solid && vacant(FAR, START - 2), label + "both raised brass locks stay solid while "
                + (lead == START ? "closing" : "withdrawing"));
        }

        void settled() {
            moving = Set.copyOf(contacts(START));
            adjacent = Set.copyOf(contacts(SHORT));
            var parts = hardware();
            visuals = parts.stream().filter(p -> pose(p.ref).getPosition().x < x + 20).toList();
            boolean consistent = moving.size() == (gauge == Rail.COMPACT ? 3 : 6) && visuals.size() == 3
                && parts.size() == 6 && same(START, moving) && same(START - 1, moving);
            test.expect(consistent && aligned(START, true) && vacant(FAR, START - 2)
                    && CouplerTakeup.progress(world, pack(x + START, y, row)) == 1
                    && visuals.stream().anyMatch(p -> p.id.equals(lock) && p.ref.equals(movingLock)),
                label + "the raised lock seats on the same rod and sleeve as a touching pair");
            reeling.removeAll(moving);
            for (var part : visuals) reeling.remove(part.ref);
            test.expect(reeling.stream().noneMatch(Ref::isValid),
                label + "temporary displays and solid sections retire as soon as the gap closes");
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
            for (var part : visuals) {
                if (!part.id.equals(lock)) continue;
                var at = pose(part.ref);
                return at != null && at.getPosition().equals(new Vector3d(x + lockX, pin, row + .5), EPS)
                    && matchLock(boxes, at.getPosition()) && sections(visuals, boxes, 2);
            }
            return false;
        }

        /** Each telescoping stage contributes one solid steel bar and one wider sleeve. */
        boolean sections(List<Part> parts, List<Surface> boxes, int minimum) {
            int bars = 0, sleeves = 0, hooks = 0;
            for (var part : parts) {
                if (part.id.equals(lock)) continue;
                if (part.id.equals("Kinetic_Coupler_Hook")) {
                    hooks++;
                    continue;
                }
                var at = pose(part.ref);
                if (at == null) return false;
                if (part.id.equals("Kinetic_Coupler_Bar")) {
                    if (!match(boxes, at.getPosition(), 11, 2, 2)) return false;
                    bars++;
                } else if (part.id.equals("Kinetic_Coupler_Sleeve")) {
                    if (!match(boxes, at.getPosition(), 11, 3, 3)) return false;
                    sleeves++;
                } else return false;
            }
            return bars == sleeves && bars + sleeves >= minimum && boxes.size() == hooks;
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
                if (head.phase() == 0 && (!sized(i, false) || !sized(i - 1, false))) {
                    fault = "short bogie changed size in motion at " + i;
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
            test.expect(sized(END, false) && sized(END - 1, false) && sized(SHORT, false) && sized(SHORT - 1, false),
                label + "uncoupling leaves all short chassis intact");
            test.expect(contacts(END).isEmpty() && contacts(END - 1).isEmpty() && contacts(SHORT).isEmpty()
                    && moving.stream().noneMatch(Ref::isValid) && adjacent.stream().noneMatch(Ref::isValid)
                    && visuals.stream().noneMatch(p -> p.ref.isValid()) && hardware().isEmpty() && vacant(FAR, START - 2),
                label + "withdrawal retires every display and solid contact without reoccupying the approach");
            stock(END, START, false);
            stock(END - 1, FAR, false);
            stock(SHORT, SHORT, false);
            stock(SHORT - 1, REMOTE, false);
        }

        /** Reuse the two empty sidings for long pairs and both orientations of a mixed pair. */
        void broadPair(int front, boolean longFront, boolean longRear) {
            int rear = front - 1 - (longFront ? 1 : 0) - (longRear ? 1 : 0);
            int from = rear - 4; // Four unoccupied rails between the frame ends.
            double leftTip = rear + .5 + (longRear ? 46 : 16) / 32.0;
            double rightTip = front + .5 - (longFront ? 46 : 16) / 32.0;
            var center = new Vector3d(x + (leftTip + rightTip) / 2, pin, row + .5);
            var closed = new HashSet<Ref<EntityStore>>();
            String pair = label + (longFront && longRear ? "long pair" : "mixed pair");
            if (longFront && longRear) {
                test.step(211, () -> {
                    stock(front, front, true, true);
                    stock(from - 1, from - 1, true, true);
                });
                test.step(214, () -> {
                    test.expect(CartWorks.couple(world, pack(x + front, y, row)) == NO_ROOM
                            && CartWorks.couple(world, pack(x + from - 1, y, row)) == NO_ROOM,
                        pair + " cannot engage across five empty rails from either end");
                    stock(from - 1, from - 1, false, true);
                    stock(front, front, false, true);
                });
            }
            test.step(216, () -> {
                stock(front, front, true, longFront);
                stock(from, from, true, longRear);
            });
            test.step(222, () -> {
                test.expect(sized(front, longFront) && sized(from, longRear), pair + " starts at full size");
                wrench(front, true, COUPLED);
            });
            test.step(232, () -> {
                double progress = CouplerTakeup.progress(world, pack(x + front, y, row));
                double expected = from + .5 + (rear - from) * progress;
                test.expect(progress > 0 && progress < 1 && sized(front, longFront) && sized(rear, longRear)
                        && Math.abs(chassisX(front) - front - .5) < EPS && Math.abs(chassisX(rear) - expected) < .3
                        && vacant(from, rear - 1) && !contacts(front).isEmpty(),
                    pair + " rolls at the original size without leaving a contact behind");
            });
            test.step(272, () -> {
                closed.addAll(contacts(front));
                test.expect(sized(front, longFront) && sized(rear, longRear)
                        && Math.abs(chassisX(rear) - rear - .5) < EPS && flush(front, rear, center, closed),
                    pair + " has one solid brass lock between the frame ends without rods under the wheels");
                wrench(front, false, REVERSED);
            });
            test.step(279, () -> {
                test.expect(flush(front, rear, center, closed), pair + " keeps the same lock contacts on reversal");
                Long hit = aim(center, -1);
                if (test.expect(reserved(hit, front, rear) && reserved(aim(center, 1), front, rear),
                        pair + " exposes both side cheeks of the lock above the reserved rails")) {
                    var result = RailOrders.wrench(world, x(hit), y, row, true, true);
                    test.expect(result == UNLINKED, pair + " splits at the exposed cheek · " + result);
                }
            });
            test.step(305, () -> {
                test.expect(closed.stream().noneMatch(Ref::isValid) && vacant(rear + 1, front - 1)
                        && hardware().isEmpty() && sized(front, longFront) && sized(rear, longRear),
                    pair + " releases the reserved rails and keeps both original frame sizes");
                stock(front, front, false, longFront);
                stock(rear, from, false, longRear);
            });
        }

        Long aim(Vector3d center, int side) {
            return RailWrench.target(world, new Vector3d(center).add(0, 0, side * 3), new Vector3d(0, 0, -side));
        }

        boolean reserved(Long hit, int front, int rear) {
            return hit != null && (hit == pack(x + front - 1, y, row) || hit == pack(x + rear + 1, y, row));
        }

        boolean flush(int front, int rear, Vector3d center, Set<Ref<EntityStore>> closed) {
            if (closed.size() != 4) return false;
            for (int i = rear; i <= front; i++) {
                if (!same(i, closed) || !rail(i).coupled() || rail(i).spacer() != (i > rear && i < front)) return false;
            }
            var boxes = new ArrayList<Surface>();
            for (var ref : closed) {
                var box = Surface.read(ref, true);
                if (box == null) return false;
                boxes.add(box);
            }
            var parts = hardware().stream()
                .filter(p -> (pose(p.ref).getPosition().x < x + REMOTE) == (front < REMOTE)).toList();
            return parts.size() == 1 && lock.equals(parts.getFirst().id)
                && pose(parts.getFirst().ref).getPosition().equals(center, EPS) && matchLock(boxes, center);
        }
    }
}
