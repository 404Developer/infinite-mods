package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Native projectile entities with repeatable paths. Only the normal pad systems can produce a pulse. */
final class TargetContactTests {
    private static final double FACE = 15.5 / 32;
    private static final double RADIUS = 1.0 / 32;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    TargetContactTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z + 22;
    }

    int schedule() {
        var south = new Lane(x + 3, SOUTH);
        var east = new Lane(x + 10, EAST);
        var north = new Lane(x + 17, NORTH);
        var west = new Lane(x + 24, WEST);
        var lanes = List.of(south, east, north, west);
        test.step(0, this::clear);
        // The long pulse can run alongside the short trials without changing their scores.
        var hold = new Lane(x + 6, SOUTH);
        test.step(5, hold::build);
        test.step(10, () -> test.expect("pulse1".equals(ControlInteraction.adjust(world, hold.pos(), true))
            && "pulse2".equals(ControlInteraction.adjust(world, hold.pos(), true)), "select a three-second pulse"));
        hold.run(18, "three-second pulse and release", 6, 3.0, direct(9.5 / 32, 0));
        for (int i = 0; i < lanes.size(); i++) {
            var lane = lanes.get(i);
            test.step(5, lane::build);
            test.step(10, lane::geometry);
            // Every strength, both signs of each screen axis, including true diagonal distances.
            for (int pass = 0; pass < 4; pass++) {
                int level = 15 - (4 * pass + i) % 15;
                double r = level == 15 ? 0 : (15.5 - level) / 32;
                Path path = switch (pass) {
                    case 0 -> direct(r, 0);
                    case 1 -> direct(0, -r);
                    case 2 -> direct(-.6 * r, .8 * r);
                    default -> direct(-r, 0);
                };
                lane.run(14 + 32 * pass, "ring " + level, level, path);
            }
            // Remove the rear receiver so a back approach can reach the actual cabinet.
            test.step(145, lane::removeDisplay);
            test.step(214, lane::display);
        }
        south.run(152, "behind the pad", 0, new Path(0, 0, -1.7, 0, 0, -.51));
        east.run(152, "past the edge", 0, new Path(.65, 0, 1.6, .65, 0, -.7));
        north.run(152, "parallel to the face", 0, new Path(-1, 0, .75, 1, 0, .75));
        west.run(152, "stops short", 0, new Path(0, 0, 1.6, 0, 0, .8));
        south.run(184, "departing", 0, new Path(0, 0, .54, 0, 0, 1.7));
        east.run(184, "side casing", 0, new Path(1.5, 0, 0, .45, 0, 0));
        north.run(184, "above the pad", 0, new Path(0, .65, 1.6, 0, .65, -.7));
        west.run(184, "stationary at contact", 0, new Path(0, 0, FACE + RADIUS, 0, 0, FACE + RADIUS));

        // Neither endpoint is central. The interpolated contact occurs exactly at the center.
        double touch = FACE + RADIUS;
        south.run(220, "fast diagonal crossing", 15, new Path(.375, .25, touch + .75, -.375, -.25, touch - .75));
        east.run(220, "stronger contact first", 15, direct(0, 0), direct(.36, 0));
        north.run(220, "stronger contact last", 15, direct(.36, 0), direct(0, 0));
        west.run(220, "small rebound", 15, direct(0, 0));
        test.step(230, west::bounce);
        test.step(233, west::touch);

        test.step(252, () -> test.expect("pulse1".equals(ControlInteraction.adjust(world, south.pos(), true)),
            "select one second for a fresh contact after release"));
        south.run(258, "one second after rearming", 8, 1.0, direct(7.5 / 32, 0));
        east.run(258, "through a cut corner", 0, new Path(.49, .49, 1.2, .49, .49, .38));
        north.run(258, "unmarked entity", 0, new Path(0, 0, 1.6, 0, 0, FACE + RADIUS, Kind.UNMARKED));
        west.run(258, "removed on contact", 12, new Path(.11, 0, 1.5, .11, 0, .42, Kind.INSTANT));

        test.step(286, () -> test.expect(Blocks.place(world, east.a + 1, y, z, "Rock_Stone", UP),
            "put a solid block in front of the east pad"));
        east.run(289, "behind a solid block", 0, new Path(0, 0, 1.9, 0, 0, .42));
        test.step(318, () -> {
            hold.cleanup();
            lanes.forEach(Lane::cleanup);
            clear();
        });
        return 318;
    }

    private void clear() {
        for (int a = x + 1; a <= x + 26; a++) {
            for (int b = z - 3; b <= z + 4; b++) {
                for (int h = y + 1; h >= y - 1; h--) {
                    if (Blocks.type(world, a, h, b) != BlockType.EMPTY) {
                        Blocks.place(world, a, h, b, "air", UP);
                    }
                }
            }
        }
    }

    private enum Kind { NORMAL, UNMARKED, INSTANT }

    private record Path(double u, double v, double from, double endU, double endV, double to, Kind kind) {
        Path(double u, double v, double from, double endU, double endV, double to) {
            this(u, v, from, endU, endV, to, Kind.NORMAL);
        }
    }

    private static Path direct(double u, double v) {
        return new Path(u, v, 1.6, u, v, FACE + RADIUS);
    }

    private final class Lane {
        final int a;
        final Direction front;
        final List<Ref<EntityStore>> balls = new ArrayList<>();

        Lane(int a, Direction front) {
            this.a = a;
            this.front = front;
        }

        long pos() { return BlockPos.pack(a, y, z); }

        void build() {
            var rotation = SignalPlacement.along(front.dx, front.dz);
            test.expect(Blocks.place(world, a, y, z, Controls.PAD, rotation), "target facing " + front);
            display();
        }

        void display() {
            test.expect(Blocks.place(world, a - front.dx, y, z - front.dz, "Signals_Display",
                SignalPlacement.along(front.dx, front.dz)), front + " rear signal display");
        }

        void removeDisplay() {
            test.expect(Blocks.place(world, a - front.dx, y, z - front.dz, "air", UP),
                front + " rear of the pad is exposed for misses");
        }

        Vector3d local(double u, double v, double depth) {
            return new Vector3d(front.dx * depth + front.dz * u, v, front.dz * depth - front.dx * u);
        }

        Vector3d point(double u, double v, double depth) {
            return local(u, v, depth).add(a + .5, y + .5, z + .5);
        }

        void geometry() {
            var normal = local(0, 0, 1);
            var middle = local(0, 0, FACE);
            var atImpact = local(6.5 / 32, 0, FACE + RADIUS);
            test.expect(Controls.contactScore(front, atImpact, normal, FACE + RADIUS) == 9
                    && Controls.contactScore(front, atImpact, local(1, 0, 0), FACE + RADIUS) == 0
                    && Controls.contactScore(front, local(0, 0, FACE + RADIUS + .01), normal, FACE + RADIUS) == 0,
                front + " corrects a body-centre report only within reach and on the front face");
            test.expect(Controls.contactScore(front, middle, normal) == 15
                && Controls.contactScore(front, local(3.0 / 32, 4.0 / 32, FACE), normal) == 11
                && Controls.contactScore(front, local(3.0 / 32, 4.01 / 32, FACE), normal) == 10
                && Controls.contactScore(front, local(-.47, 0, FACE), normal) == 1,
                front + " projectile contact grades exact radial boundaries");
            test.expect(Controls.contactScore(front, middle, local(0, 0, -1)) == 0
                && Controls.contactScore(front, middle, local(1, 0, 0)) == 0
                && Controls.contactScore(front, local(0, 0, -FACE), normal) == 0
                && Controls.contactScore(front, local(.49, .49, FACE), normal) == 0
                && Controls.contactScore(front, local(.55, 0, FACE), normal) == 0,
                front + " rejects side, back and out-of-bounds contacts");

            // Read the actual rotated shape a hair inside the face to allow for JSON rounding.
            var boxes = Blocks.boxes(world, a, y, z);
            int printed = 0;
            for (int i = 0; i < 32; i++) {
                for (int j = 0; j < 32; j++) {
                    double u = (i - 15.5) / 32, v = (j - 15.5) / 32;
                    var cell = local(u, v, FACE - .001).add(.5, .5, .5);
                    int expected = 0;
                    for (Box box : boxes) {
                        if (cell.x >= box.min.x && cell.x <= box.max.x && cell.y >= box.min.y && cell.y <= box.max.y
                                && cell.z >= box.min.z && cell.z <= box.max.z) {
                            expected = Math.max(1, 16 - (int) Math.ceil(Math.hypot(i - 15.5, j - 15.5)));
                            printed++;
                            break;
                        }
                    }
                    int actual = Controls.contactScore(front, local(u, v, FACE), normal);
                    if (actual != expected) {
                        test.fail(front + " target pixel " + i + "/" + j + " expected " + expected + ", got " + actual);
                        return;
                    }
                }
            }
            test.expect(printed == 1008, front + " scores every printed pixel and skips all sixteen corner pixels");
        }

        void spawn(Path p) {
            var entity = EntityStore.REGISTRY.newHolder();
            if (p.kind != Kind.UNMARKED) entity.addComponent(Projectile.getComponentType(), Projectile.INSTANCE);
            entity.addComponent(TransformComponent.getComponentType(),
                new TransformComponent(point(p.u, p.v, p.from), Rotation3f.ZERO));
            var bounds = new BoundingBox(new Box(-RADIUS, -RADIUS, -RADIUS, RADIUS, RADIUS, RADIUS));
            entity.addComponent(BoundingBox.getComponentType(), bounds);
            entity.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
            entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
            balls.add(world.getEntityStore().getStore().addEntity(entity, AddReason.SPAWN));
        }

        void move(int index, Vector3d at) {
            if (index >= balls.size()) {
                test.fail(front + " missing contact entity " + index);
                return;
            }
            var ref = balls.get(index);
            if (ref != null && ref.isValid()) {
                var t = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (t != null) {
                    t.setPosition(at);
                    if (t.getPosition().distanceSquared(at) < 1e-10) return;
                }
            }
            test.fail(front + " could not move contact entity " + index);
        }

        void bounce() { move(0, point(0, 0, .58)); }
        void touch() { move(0, point(0, 0, FACE + RADIUS)); }

        void cleanup() {
            for (var ref : balls) {
                if (ref != null && ref.isValid()) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
            balls.clear();
        }

        void run(int start, String label, int level, Path... paths) {
            run(start, label, level, .25, paths);
        }

        void run(int start, String label, int level, double seconds, Path... paths) {
            var pulse = new Observation();
            int stop = start + (seconds > .25 ? 22 + (int) Math.ceil(seconds * world.getTps()) : 27);
            boolean instant = paths[0].kind == Kind.INSTANT;
            int moveAt = instant ? start : start + 5;
            test.step(start, () -> {
                for (var path : paths) spawn(path);
            });
            test.step(moveAt, () -> {
                for (int i = 0; i < paths.length; i++) {
                    var path = paths[i];
                    move(i, point(path.endU, path.endV, path.to));
                }
                // A short-lived entity can be added, moved and removed between two ECS ticks.
                if (instant) cleanup();
            });
            for (int t = start + 1; t <= stop; t++) {
                boolean approaching = t <= moveAt;
                test.step(t, () -> pulse.read(level, approaching, instant ? 0 : paths.length));
            }
            test.step(stop, () -> {
                cleanup();
                boolean ok = pulse.matches(level, seconds);
                test.expect(ok, front + " target " + label + (ok ? "" : " " + pulse));
            });
        }

        /** Observe every tick, including the quiet period after the ball has stopped. */
        private final class Observation {
            boolean available = true, wrong, propagated, restarted;
            int rises, outputRises, inputRises, peak, current, output, input;
            double lastTime, longest, activeSeconds;

            void read(int level, boolean approaching, int entities) {
                var pad = Controls.at(world, pos());
                if (pad == null || balls.size() != entities || balls.stream().anyMatch(ref -> ref == null || !ref.isValid())) {
                    available = false;
                    return;
                }
                int value = pad.strength();
                int source = SignalNetwork.of(world).strength(a, y, z);
                int receiver = SignalInputs.level(world, a - front.dx, y, z - front.dz);
                if (source > 0 && output == 0) outputRises++;
                if (receiver > 0 && input == 0) inputRises++;
                output = source;
                input = receiver;
                if (value > 0 && current == 0) rises++;
                if (value > 0) activeSeconds += 1.0 / Math.max(1, world.getTps());
                if (value > 0 && current > 0 && pad.remaining() > lastTime + 1e-6) restarted = true;
                if (value != 0 && (approaching || value != level)
                        || output != 0 && output != level || input != 0 && input != level) wrong = true;
                if (value > 0 && output == level && input == level
                        && ("Power" + level).equals(Blocks.state(world, a, y, z))) propagated = true;
                current = value;
                peak = Math.max(peak, value);
                lastTime = pad.remaining();
                longest = Math.max(longest, lastTime);
            }

            boolean matches(int level, double seconds) {
                return available && !wrong && !restarted && peak == level && current == 0 && lastTime == 0
                    && rises == outputRises && rises == inputRises
                    && input == 0 && output == 0 && Blocks.DEFAULT_STATE.equals(Blocks.state(world, a, y, z))
                    && (level == 0 ? rises == 0 && longest == 0 : rises == 1 && propagated
                        && Math.abs(longest - seconds) < .08 && Math.abs(activeSeconds - seconds) < .1);
            }

            @Override public String toString() {
                return "(peak " + peak + ", pulses " + rises + "/" + outputRises + "/" + inputRises
                    + ", timer " + longest + ", active " + activeSeconds
                    + ", propagated " + propagated
                    + ", final " + current + "/" + output + "/" + input + ", present " + available
                    + ", wrong score " + wrong + ", refreshed " + restarted + ")";
            }
        }
    }
}
