package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import java.util.Arrays;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** Four independent elevator shafts. The fourth is kept at the bottom for a real passenger. */
final class ElevatorTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SIGNAL = "Signals_Constant";
    private static final String STONE = "Rock_Stone";
    private static final int LOW = 2, MID = 5, HIGH = 8, DRUM = 11;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Shaft queue, obstacle, broken, visitor;
    private double parked, paused;

    ElevatorTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        queue = new Shaft(5, 5);
        obstacle = new Shaft(18, 5);
        broken = new Shaft(5, 18);
        visitor = new Shaft(18, 18);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(14, this::install);
        test.step(26, this::configure);
        test.step(36, this::dispatch);
        test.step(at(60), this::brake);
        test.step(at(76), this::resume);
        test.step(at(98), () -> obstacle.put(1, DRUM, 0, SIGNAL));
        test.step(at(108), () -> paused = obstacle.lift().height());
        test.step(at(130), this::signalBrake);
        test.step(at(146), this::firstArrival);
        test.step(at(225), this::reverse);
        test.step(at(250), this::nextCall);
        test.step(at(302), this::clearBelow);
        test.step(at(353), this::heldInput);
        test.step(at(475), this::finish);
        return at(480);
    }

    /** Driving times and boarding pauses are in seconds. The setup steps are fixed ticks. */
    private int at(int frame) {
        return 36 + Math.round((frame - 36) * world.getTps() / 30f);
    }

    private void clear() {
        for (int i = 0; i <= 24; i++) {
            for (int k = 0; k <= 24; k++) {
                for (int h = 12; h >= 0; h--) {
                    if (Blocks.type(world, x + i, y + h, z + k) != BlockType.EMPTY) {
                        Blocks.place(world, x + i, y + h, z + k, "air", Direction.UP);
                    }
                    if (Fluids.fluid(world, x + i, y + h, z + k) != null) {
                        Fluids.set(world, x + i, y + h, z + k, null, 0);
                    }
                }
            }
        }
    }

    private final class Shaft {
        final int cx, cz;

        Shaft(int dx, int dz) {
            cx = x + dx;
            cz = z + dz;
        }

        void put(int dx, int h, int dz, String item) {
            test.expect(Blocks.place(world, cx + dx, y + h, cz + dz, item, RotationTuple.NONE), "fit " + item + " at elevator " + cx + ", " + h);
        }

        void build() {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    put(dx, LOW - 1, dz, dx == 0 && dz == 0 ? CONTROLS : PLATFORM);
                }
            }
            for (int h : new int[]{LOW, MID, HIGH}) {
                put(2, h, 0, CONTACT);
                put(2, h + 1, 0, INDICATOR);
                put(0, h, 2, GATE);
                put(0, h - 1, 2, STONE);
            }
            put(0, DRUM, 0, PULLEY);
            test.place(cx - 1, y + DRUM, cz, MOTOR, Direction.EAST);
            speed(0);
        }

        void speed(int rpm) {
            test.expect(KineticSource.set(world, cx - 1, y + DRUM, cz, rpm), "elevator motor accepts " + rpm + " RPM");
        }

        void press(int dx, int h, boolean crouch) {
            test.expect(Elevators.use(world, cx + dx, y + h, cz, crouch) != null, "elevator operator input at " + h);
        }

        Elevator lift() { return Elevator.at(world, cx, y + DRUM, cz); }
        int moving() { return displays(world, cx, y + DRUM, cz); }

        String state(int dx, int h, int dz) {
            return Blocks.state(world, cx + dx, y + h, cz + dz);
        }

        boolean is(int dx, int h, int dz, String name) {
            var type = Blocks.withoutState(Blocks.type(world, cx + dx, y + h, cz + dz));
            return type != null && name.equals(type.getId());
        }

        int quarter() {
            return (int) Math.round(4 * (lift().height() - y));
        }

        boolean surface(int h, double thickness) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    var boxes = Blocks.boxes(world, cx + dx, y + h, cz + dz);
                    if (!is(dx, h, dz, dx == 0 && dz == 0 ? CONTROLS : PLATFORM)
                        || boxes.length == 0 || Math.abs(boxes[0].max.y - thickness) > .001) {
                        return false;
                    }
                }
            }
            return true;
        }

        int panels() {
            int count = 0;
            for (int i = -1; i <= 1; i++) {
                for (int j = -1; j <= 1; j++) {
                    for (int h = 1; h < DRUM; h++) {
                        if (is(i, h, j, CONTROLS) || is(i, h, j, PLATFORM)) {
                            count++;
                        }
                    }
                }
            }
            return count;
        }

        void check(int h, String why) {
            var drive = lift();
            test.expect(drive != null && drive.stops() == 3 && drive.floor() == (h - LOW) / 3 + 1
                && drive.height() == y + h && surface(h - 1, 1) && panels() == 9 && moving() == 0,
                why + " · " + (drive == null ? "missing" : drive.status() + " at " + drive.height()));
            var source = SignalOutputs.source(Blocks.type(world, cx + 2, y + h + 1, cz));
            var signal = source == null ? null : source.sample(world, cx + 2, y + h + 1, cz);
            test.expect("Open".equals(state(0, h, 2)) && "On".equals(state(2, h, 0))
                && "On".equals(state(2, h + 1, 0)) && signal != null && signal.face() == Direction.SOUTH && signal.level() == 15,
                "gate, call lamp and directional indicator agree at landing Y " + (y + h));
            for (int other : new int[]{LOW, MID, HIGH}) {
                if (h != other) {
                    test.expect(Blocks.DEFAULT_STATE.equals(state(0, other, 2)), "other landing stays shut at " + other);
                }
            }
        }
    }

    private void install() {
        queue.build();
        obstacle.build();
        broken.build();
        visitor.build();
        obstacle.put(-1, LOW + 2, 1, STONE);
    }

    private void configure() {
        queue.check(LOW, "three numbered landings discovered with no shaft power");
        queue.press(0, LOW - 1, true);
        queue.press(0, LOW - 1, false);
        queue.press(2, HIGH, false);
        queue.press(2, MID, false);
        test.expect(Arrays.equals(queue.lift().calls(), new int[]{y + HIGH, y + MID}),
            "cabin selector skips to floor three and repeated calls coalesce in order");
        for (double cap : new double[]{1.25, 2.5, 5}) {
            test.expect(adjust(world, queue.cx, y + DRUM, queue.cz, false) != null && queue.lift().speedLimit() == cap,
                "wrench selects speed limit " + cap);
        }
        obstacle.press(2, HIGH, false);
        broken.press(2, HIGH, false);
    }

    private void dispatch() {
        queue.check(LOW, "calls wait for a turning shaft");
        queue.speed(64);
        obstacle.speed(-64);
        broken.speed(64);
        test.when(() -> broken.lift().height() > y + LOW + .2, 40, () -> {
            test.expect(broken.moving() == 9, "a pulley has a single transient picture for each panel");
            broken.put(0, DRUM, 0, "air");
        });
    }

    private void brake() {
        var drive = queue.lift();
        parked = drive.height();
        int q = queue.quarter(), panel = (q - 1) / 4;
        test.expect(parked > y + LOW && parked < y + MID && queue.moving() == 9
            && queue.surface(panel, q * .25 - panel) && queue.panels() == 9 && queue.state(0, panel, 0).startsWith("Sliding"),
            "the supporting surface follows the moving cabin at " + parked + " · " + drive.status());
        test.expect(Blocks.DEFAULT_STATE.equals(queue.state(0, LOW, 2)), "the gate closed before departure");
        queue.press(0, DRUM, false);
        var copy = Elevator.CODEC.decode(Elevator.CODEC.encode(drive, new ExtraInfo()), new ExtraInfo());
        test.expect(copy != null && copy.braked() && copy.height() == parked && copy.speedLimit() == 5
            && Arrays.equals(copy.calls(), new int[]{y + HIGH, y + MID}), "brake, floor height and calls round-trip while travelling");
    }

    private void resume() {
        test.expect(queue.lift().height() == parked && queue.lift().braked(), "manual brake holds exact position");
        queue.press(0, DRUM, false);
        test.expect(obstacle.is(-1, LOW + 2, 1, STONE) && obstacle.surface(LOW - 1, 1)
            && obstacle.lift().height() == y + LOW && obstacle.panels() == 9 && "Open".equals(obstacle.state(0, LOW, 2)),
            "headroom obstruction holds all nine panels and leaves the boarding gate open");
        obstacle.put(-1, LOW + 2, 1, "air");
        test.expect(broken.lift() == null && broken.panels() == 9 && broken.moving() == 0
            && !broken.state(0, LOW, 0).startsWith("Sliding"), "removing a running pulley restores real floor panels");
        broken.speed(0);
    }

    private void signalBrake() {
        test.expect(obstacle.lift().height() == paused && paused > y + LOW && paused < y + HIGH
            && obstacle.lift().status().contains("Signal"), "signal on the pulley holds a descending shaft drive under load");
        obstacle.put(1, DRUM, 0, "air");
    }

    private void firstArrival() {
        queue.check(HIGH, "express call arrives before the second queued destination");
        var read = SignalReadings.read(world, queue.cx, y + DRUM, queue.cz, SignalReadings.Kind.ACTIVITY);
        test.expect(read != null && read.level() == 15 && queue.lift().destination() == 2, "full height and next call agree");
    }

    private void reverse() {
        obstacle.check(HIGH, "negative RPM lifts to the selected floor too");
        obstacle.put(-1, HIGH - 2, 1, STONE);
        obstacle.press(2, LOW, false);
    }

    private void nextCall() {
        queue.check(MID, "queued lift waits for boarding then travels down");
        queue.put(3, LOW, 0, SIGNAL);
    }

    private void clearBelow() {
        test.expect(obstacle.surface(HIGH - 1, 1) && obstacle.is(-1, HIGH - 2, 1, STONE)
            && obstacle.panels() == 9 && obstacle.lift().height() == y + HIGH, "an object under one corner blocks descent");
        obstacle.put(-1, HIGH - 2, 1, "air");
    }

    private void heldInput() {
        queue.check(LOW, "rising signal at a call button summons the cabin");
        queue.press(0, LOW - 1, false);
    }

    private void finish() {
        queue.check(MID, "a held call signal does not summon the departing cabin twice");
        obstacle.check(LOW, "clearing the underside lets every panel return");
        test.expect(queue.lift().calls().length == 0 && Inspector.inspect(world, queue.cx, y + DRUM, queue.cz)
            .stream().anyMatch(s -> s.contains("3 stops")), "Probe reports stops on the idle elevator");
        queue.put(3, LOW, 0, "air");
        queue.speed(0);
        obstacle.speed(0);
        test.expect(DroppedItems.within(world, new Vector3d(x, y, z), new Vector3d(x + 24, y + 12, z + 24)).isEmpty(),
            "all platform changes and interruptions leave no loose parts");
    }

    void use(PretendPlayer player, Runnable then) {
        visitor.check(LOW, "passenger elevator is ready");
        double px = visitor.cx + .5, pz = visitor.cz + .5;
        player.stand(px, y + LOW, pz + 2);
        visitor.speed(64);
        visitor.press(0, LOW - 1, false);
        test.later(15, () -> {
            test.expect(visitor.lift().height() == y + LOW && "Open".equals(visitor.state(0, LOW, 2))
                && visitor.lift().destination() == 2, "an occupied doorway holds the car and the call");
            player.stand(px, y + LOW, pz);
            ride(player, MID, 140, () -> {
                player.stand(px + 1, y + MID, pz - 1);
                visitor.press(2, LOW, false);
                ride(player, LOW, 185, () -> {
                    visitor.speed(0);
                    test.later(6, then);
                });
            });
        });
    }

    private void ride(PretendPlayer player, int floor, int remaining, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var pos = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
        boolean settled = store.getComponent(ref, Teleport.getComponentType()) == null
            && store.getComponent(ref, PendingTeleport.getComponentType()) == null;
        int corner = floor == LOW ? 1 : 0;
        boolean correct = Math.abs(pos.x - visitor.cx - .5 - corner) < .01 && Math.abs(pos.z - visitor.cz - .5 + corner) < .01
            && Math.abs(pos.y - visitor.lift().height()) < .15;
        if (remaining <= 0 || !correct || visitor.lift().height() == y + floor && settled) {
            test.expect(correct && settled && Math.abs(pos.y - y - floor) < .01,
                "a live passenger travels with every step to " + (y + floor) + " · " + pos.y + " · " + visitor.lift().status());
            visitor.check(floor, "passenger lands safely");
            then.run();
        } else {
            test.later(1, () -> ride(player, floor, remaining - 1, then));
        }
    }
}
