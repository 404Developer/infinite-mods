package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.MountedUpdate;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.protocol.packets.player.ClientTeleport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** Dispatch, safety, an interrupted trip, glued cargo and a live passenger on independent shafts. */
final class ElevatorTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SIGNAL = "Signals_Constant";
    private static final String STONE = "Rock_Stone";
    private static final String ADHESIVE = "Kinetic_Adhesive_Block";
    private static final String ANCHOR = "Kinetic_Elevator_Anchor";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final int LOW = 2, MID = 5, HIGH = 8, DRUM = 11;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Shaft queue, obstacle, broken, visitor, cargo, protectedLoad;
    private double parked, paused, cargoHeight;
    private int cargoRoof;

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
        cargo = new Shaft(12, 12);
        protectedLoad = new Shaft(12, 5);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(14, this::install);
        test.step(26, this::configure);
        test.step(36, this::dispatch);
        test.step(at(60), this::brake);
        test.step(at(76), this::resume);
        test.step(at(88), this::unloadChest);
        test.step(at(98), () -> obstacle.put(1, DRUM, 0, SIGNAL));
        test.step(at(108), () -> paused = obstacle.lift().height());
        test.step(at(130), this::signalBrake);
        test.step(at(146), this::firstArrival);
        test.step(at(155), this::unblockRoof);
        test.step(at(170), this::restoreRoof);
        test.step(at(210), this::changedStops);
        test.step(at(225), this::reverse);
        test.step(at(250), this::nextCall);
        test.step(at(255), this::looseAnchor);
        test.step(at(273), this::loadedReturn);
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

        int panel() {
            return (lift().step() - 1) / Elevator.STEPS - y;
        }

        boolean supported() {
            int step = lift().step();
            double height = step / (double) Elevator.STEPS;
            return step == (int) Math.floor(lift().height() * 32 + 1e-7)
                && surface(panel(), height - y - panel());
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

        int count(int dx, int dz, String block) {
            int total = 0;
            for (int h = 1; h < DRUM; h++) {
                if (is(dx, h, dz, block)) total++;
            }
            return total;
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
        ElevatorDisplayTests.shapes(test);
        queue.build();
        obstacle.build();
        broken.build();
        visitor.build();
        cargo.build();
        protectedLoad.build();
        obstacle.put(-1, LOW + 2, 1, STONE);
        // A glued post runs up to the roof, then across the cable axis. Keep the doorway clear.
        cargo.put(0, LOW, -1, ADHESIVE);
        test.place(cargo.cx, y + LOW + 1, cargo.cz - 1, STONE, Direction.EAST);
        cargo.put(0, LOW + 2, -1, ADHESIVE);
        cargo.put(0, LOW + 2, 0, ANCHOR);
        cargo.put(0, HIGH + 1, -1, "Rock_Basalt");
        protectedLoad.put(-1, LOW, -1, ADHESIVE);
        protectedLoad.put(-1, LOW + 1, -1, CHEST);
    }

    private void configure() {
        savedHeights();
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
        var chest = ItemLookup.find(world, protectedLoad.cx - 1, y + LOW + 1, protectedLoad.cz - 1, Direction.UP);
        test.expect(chest != null && chest.insert(new ItemStack(STONE, 3), false) == 3, "load the chest on the adhesive post");
        protectedLoad.press(2, HIGH, false);
        protectedLoad.press(2, MID, false);
        cargo.press(2, HIGH, false);
    }

    /** Existing worlds can have a signed remainder either side of one of the four old panel shapes. */
    private void savedHeights() {
        boolean legacy = true;
        for (int i = 0; i < 4; i++) {
            int quarters = 4 * (y + LOW) + i;
            for (double travel : new double[]{-.12, 0, .12}) {
                var old = new BsonDocument("Quarter", new BsonInt32(quarters)).append("Travel", new BsonDouble(travel));
                var restored = Elevator.CODEC.decode(old, new ExtraInfo());
                legacy &= restored != null && restored.step() == quarters * 8 && restored.height() >= quarters / 4.0
                    && restored.height() < quarters / 4.0 + 1.0 / 32;
            }
        }
        test.expect(legacy, "old saves keep their supporting panel without starting inside or above a new step");

        boolean exact = true;
        for (int i = 1; i <= 32; i++) {
            int step = 32 * (y + LOW) + i;
            var data = new BsonDocument("SurfaceStep", new BsonInt32(step)).append("Travel", new BsonDouble(.0125));
            var restored = Elevator.CODEC.decode(data, new ExtraInfo());
            var copy = Elevator.CODEC.decode(Elevator.CODEC.encode(restored.clone(), new ExtraInfo()), new ExtraInfo());
            exact &= copy != null && copy.step() == step && copy.height() == step / 32.0 + .0125;
        }
        test.expect(exact, "all 32 floor heights and continuous offsets survive cloning and a save round trip");
    }

    private void dispatch() {
        queue.check(LOW, "calls wait for a turning shaft");
        queue.speed(64);
        obstacle.speed(-64);
        broken.speed(64);
        cargo.speed(64);
        protectedLoad.speed(64);
        test.when(() -> broken.lift().height() > y + LOW + .2, 40, () -> {
            test.expect(broken.moving() == 9, "a pulley has a single transient picture for each panel");
            broken.put(0, DRUM, 0, "air");
        });
    }

    private void brake() {
        var drive = queue.lift();
        parked = drive.height();
        int panel = queue.panel();
        test.expect(parked > y + LOW && parked < y + MID && queue.moving() == 9
            && queue.supported() && queue.panels() == 9 && queue.state(0, panel, 0).startsWith("Sliding"),
            "the supporting surface follows the moving cabin at " + parked + " · " + drive.status());
        test.expect(Blocks.DEFAULT_STATE.equals(queue.state(0, LOW, 2)), "the gate closed before departure");
        queue.press(0, DRUM, false);
        var copy = Elevator.CODEC.decode(Elevator.CODEC.encode(drive, new ExtraInfo()), new ExtraInfo());
        test.expect(copy != null && copy.braked() && copy.height() == parked && copy.step() == drive.step() && copy.speedLimit() == 5
            && Arrays.equals(copy.calls(), new int[]{y + HIGH, y + MID}), "brake, floor height and calls round-trip while travelling");
    }

    private void resume() {
        test.expect(queue.lift().height() == parked && queue.lift().braked() && queue.supported(), "manual brake holds exact position");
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

    private void unloadChest() {
        var shaft = protectedLoad;
        shaft.check(LOW, "a glued inventory prevents departure");
        var port = ItemLookup.find(world, shaft.cx - 1, y + LOW + 1, shaft.cz - 1, Direction.UP);
        var stack = port == null ? null : port.extract(10, s -> STONE.equals(s.getItemId()), false);
        test.expect(!ItemStack.isEmpty(stack) && stack.getQuantity() == 3 && shaft.count(-1, -1, CHEST) == 1
                && shaft.is(-1, LOW, -1, ADHESIVE) && shaft.lift().destination() == 3,
            "the chest stays accessible with its exact contents and the pending call survives");
        // Remove the first destination while blocked. The second request must still mean the same height.
        shaft.put(2, HIGH + 1, 0, "air");
        shaft.put(2, HIGH, 0, "air");
        shaft.put(-1, LOW + 1, -1, "air");
        shaft.put(-1, LOW, -1, "air");
    }

    private void changedStops() {
        var shaft = protectedLoad;
        var lift = shaft.lift();
        test.expect(lift.stops() == 2 && lift.floor() == 2 && lift.height() == y + MID && lift.calls().length == 0
                && shaft.surface(MID - 1, 1) && shaft.panels() == 9 && "Open".equals(shaft.state(0, MID, 2))
                && Blocks.DEFAULT_STATE.equals(shaft.state(0, HIGH, 2)),
            "a removed stop is skipped and the next queued contact still serves its own landing");
        shaft.put(2, HIGH, 0, CONTACT);
        shaft.put(2, HIGH + 1, 0, INDICATOR);
        shaft.put(0, MID + 2, 0, ANCHOR);
        shaft.press(2, LOW, false);
    }

    private void looseAnchor() {
        var shaft = protectedLoad;
        shaft.check(MID, "a roof anchor with no glued connection cannot travel");
        test.expect(shaft.lift().destination() == 1 && shaft.is(0, MID + 2, 0, ANCHOR),
            "the unconnected anchor holds the request at the restored three-stop shaft");
        shaft.put(0, MID + 2, 0, "air");
    }

    private void checkRoof(String label, boolean inTransit) {
        int feet = cargo.panel() + 1;
        test.expect(cargo.supported() && cargo.panels() == 9
                && cargo.is(0, feet, -1, ADHESIVE) && cargo.is(0, feet + 1, -1, STONE)
                && cargo.is(0, feet + 2, -1, ADHESIVE) && cargo.is(0, feet + 2, 0, ANCHOR)
                && cargo.count(0, -1, ADHESIVE) == 2 && cargo.count(0, -1, STONE) == 1 && cargo.count(0, 0, ANCHOR) == 1
                && Blocks.rotate(Blocks.rotation(world, cargo.cx, y + feet + 1, cargo.cz - 1), 0, 1, 0).x == 1,
            label + " keeps the rotated post, two adhesive blocks and one cable anchor at " + feet);
        var view = new ElevatorDisplayTests(world, cargo.cx, y, cargo.cz);
        String state = cargo.state(0, feet + 2, 0);
        test.expect((inTransit ? "Sliding" : Blocks.DEFAULT_STATE).equals(state)
                && view.roof(cargo.lift().height(), inTransit),
            label + " has a single visible anchor at the cable end · block state " + state + " at " + cargo.lift().height());
    }

    private void unblockRoof() {
        test.expect(cargo.is(0, HIGH + 1, -1, "Rock_Basalt") && cargo.panel() + 3 < HIGH + 1
                && cargo.lift().destination() == 3 && cargo.lift().height() < y + HIGH,
            "the roof stops below a solid overhang without eating it or forgetting the call");
        checkRoof("Obstructed cabin", true);
        var saved = Elevator.CODEC.encode(cargo.lift(), new ExtraInfo()).asDocument();
        var restored = Elevator.CODEC.decode(saved, new ExtraInfo());
        test.expect(restored != null && saved.containsKey("Bonded") && Integer.bitCount(saved.getInt32("Bonded").getValue()) == 4
                && saved.equals(Elevator.CODEC.encode(restored.clone(), new ExtraInfo())),
            "the interrupted journey retains precisely the four secured cargo positions on reload");
        // A new block touches the adhesive roof after departure. It must not be taken as cargo.
        cargoHeight = cargo.lift().height();
        cargoRoof = cargo.panel() + 3;
        cargo.put(-1, cargoRoof, -1, STONE);
        cargo.put(0, HIGH + 1, -1, "air");
    }

    private void restoreRoof() {
        test.expect(cargo.lift().height() == cargoHeight && cargo.is(-1, cargoRoof, -1, STONE)
                && cargo.count(-1, -1, STONE) == 1 && cargo.lift().destination() == 3,
            "nothing touching a moving adhesive roof joins the load after dispatch");
        cargo.put(-1, cargoRoof, -1, "air");
    }

    private void loadedReturn() {
        cargo.check(HIGH, "clearing the overhang lets the complete cabin rise to the highest stop");
        checkRoof("Raised cabin", false);
        cargo.press(2, LOW, false);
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
        cargo.check(LOW, "loaded cabin descends without losing any panels");
        checkRoof("Returned cabin", false);
        cargo.speed(0);
        protectedLoad.check(LOW, "removing the loose anchor lets the original call finish");
        protectedLoad.speed(0);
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
        var mounts = MountPlugin.getInstance();
        test.expect(mounts != null && MountedComponent.getComponentType() != null
                && MountedByComponent.getComponentType() != null,
            "native mount and passenger components are registered before boarding");
        double px = visitor.cx + .5, pz = visitor.cz + .5;
        player.stand(px, y + LOW, pz + 2);
        visitor.speed(64);
        visitor.press(0, LOW - 1, false);
        test.later(15, () -> {
            test.expect(visitor.lift().height() == y + LOW && "Open".equals(visitor.state(0, LOW, 2))
                && visitor.lift().destination() == 2, "an occupied doorway holds the car and the call");
            player.stand(px + 1.45, y + LOW, pz);
            test.later(15, () -> {
                test.expect(visitor.lift().height() == y + LOW && visitor.lift().destination() == 2
                        && !Elevators.riding(player.ref().getReference()) && visitor.surface(LOW - 1, 1),
                    "a passenger straddling the platform edge is never picked up");
                player.stand(px, y + LOW, pz);
                new Ride(player, MID, then).sample();
            });
        });
    }

    /** Let the boarding delay expire with a passenger immediately below the far corner. */
    private void beneath(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var bounds = ref.getStore().getComponent(ref, BoundingBox.getComponentType());
        double top = bounds == null ? 1.9 : bounds.getBoundingBox().max.y;
        double px = visitor.cx + 1.5, pz = visitor.cz - .5;
        player.stand(px, y + MID - 1 - top - .0001, pz);
        // At 30 TPS the return travels 1/48 block per tick. Some frames must move the rider
        // and the picture while the physical height remains on the same 1/32 boundary.
        visitor.speed(-8);
        visitor.press(2, LOW, false);
        test.later(2 * world.getTps() + 5, () -> {
            test.expect(visitor.lift().height() == y + MID && visitor.lift().destination() == 1
                    && !Elevators.riding(ref) && visitor.surface(MID - 1, 1),
                "a person underneath blocks descent and cannot be mistaken for a rider");
            player.stand(px, y + MID, pz);
            new Ride(player, LOW, then).sample();
        });
    }

    /** Compare the independent server, collision, display and passenger observations on every tick. */
    private final class Ride {
        private final PretendPlayer player;
        private final Ref<EntityStore> rider;
        private final Runnable then;
        private final int floor;
        private final boolean up;
        private final AtomicInteger teleports = new AtomicInteger();
        private final Set<Integer> sentMounts = ConcurrentHashMap.newKeySet();
        private final PacketFilter watcher;
        private final long start = world.getTick();
        private long previousTick = start;
        private double previous = visitor.lift().height();
        private Ref<EntityStore> seat;
        private int seatId;
        private double seenLow = Double.POSITIVE_INFINITY, seenHigh = Double.NEGATIVE_INFINITY;
        private int moving, fine, sameStep, hold, stable;
        private String fault;

        Ride(PretendPlayer player, int floor, Runnable then) {
            this.player = player;
            this.floor = floor;
            this.then = then;
            up = floor == MID;
            rider = player.ref().getReference();
            var id = player.ref().getUuid();
            var network = rider.getStore().getComponent(rider, NetworkId.getComponentType());
            int riderId = network == null ? -1 : network.getId();
            watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
                if (!id.equals(who.getUuid())) return;
                if (packet instanceof ClientTeleport) teleports.incrementAndGet();
                if (network != null && packet instanceof EntityUpdates entities && entities.updates != null) {
                    for (var entity : entities.updates) {
                        if (entity.networkId != riderId || entity.updates == null) continue;
                        for (var update : entity.updates) {
                            if (update instanceof MountedUpdate mount && mount.movementControllerType == MovementControllerType.Passenger) {
                                sentMounts.add(mount.mountedToEntity);
                            }
                        }
                    }
                }
            });
        }

        void sample() {
            try {
                observe();
            } catch (RuntimeException e) {
                fault = "could not observe the ride: " + e;
            }
            if (fault == null && stable < 6 && world.getTick() - start < 6L * world.getTps() + 30) {
                test.later(1, this::sample);
                return;
            }
            PacketAdapters.deregisterOutbound(watcher);
            var drive = visitor.lift();
            test.expect(fault == null && stable == 6 && moving > 0 && fine >= 4
                    && (up ? hold == -1 : world.getTps() <= 20 || sameStep >= 3)
                    && seat != null && !seat.isValid() && teleports.get() == 0,
                (up ? "ascending" : "descending") + " rider follows the deck and dismounts at " + (y + floor)
                    + " · " + moving + " moving frames, " + fine + " between steps, " + sameStep + " on unchanged support, " + stable + " at rest, "
                    + teleports.get() + " teleports · " + (fault == null ? drive.status() : fault));
            if (fault != null || stable != 6) {
                visitor.speed(0);
                // Do not carry a failed fixture's mount into the next visitor station.
                test.when(() -> !Elevators.riding(rider), world.getTps() * 3, then);
                return;
            }
            test.expect(seenHigh - seenLow > 1 && (sentMounts.isEmpty() || sentMounts.equals(Set.of(seatId))),
                "the viewer tracks one moving footing " + seatId + " from " + seenLow + " to " + seenHigh
                    + " · passenger parent updates " + sentMounts);
            visitor.check(floor, "passenger lands safely");
            if (up) {
                beneath(player, then);
            } else {
                visitor.speed(0);
                test.later(6, then);
            }
        }

        private void observe() {
            var drive = visitor.lift();
            var store = rider.getStore();
            var pos = store.getComponent(rider, TransformComponent.getComponentType()).getPosition();
            double feet = drive.height();
            var expected = new Vector3d(visitor.cx + (up ? .5 : 1.5), feet, visitor.cz + (up ? .5 : -.5));
            long elapsed = world.getTick() - previousTick;
            double advance = (feet - previous) * (up ? 1 : -1);
            if (store.getComponent(rider, Teleport.getComponentType()) != null
                    || store.getComponent(rider, PendingTeleport.getComponentType()) != null) {
                fault = "teleport in progress at " + feet;
            } else if (!pos.equals(expected, 1e-4) || !visitor.supported()) {
                fault = "rider " + pos + " at height " + feet + " above step " + drive.step();
            } else if (advance < -1e-7 || advance > elapsed * (up ? drive.speedLimit() : 8 / 12.8) / world.getTps() + 1e-6
                    || feet < y + LOW || feet > y + MID) {
                fault = "jump from " + previous + " to " + feet + " over " + elapsed + " ticks";
            } else if (feet == y + floor) {
                if (!Elevators.riding(rider)) released(feet);
            } else if (feet > y + LOW && feet < y + MID) {
                transit(feet, advance, expected);
            }
            previous = feet;
            previousTick = world.getTick();
        }

        private void transit(double feet, double advance, Vector3d expected) {
            var view = new ElevatorDisplayTests(world, visitor.cx, y, visitor.cz);
            var parent = view.seat(expected);
            if (parent == null) {
                fault = "expected one footing at " + expected;
            } else if (!mounted(parent)) {
                fault = "rider lost or replaced the passenger mount at " + feet;
            } else if (!view.floor(feet, up) || !view.openDeck(feet) || visitor.moving() != 9) {
                fault = "moving floor or cable disconnected at " + feet;
            } else if (!Blocks.DEFAULT_STATE.equals(visitor.state(0, LOW, 2))
                    || !Blocks.DEFAULT_STATE.equals(visitor.state(0, MID, 2))) {
                fault = "a landing opened during travel at " + feet;
            } else if (hold > 0) {
                if (!visitor.lift().braked() || advance != 0) fault = "manual brake drift at " + feet;
                if (--hold == 0) {
                    visitor.press(0, DRUM, false);
                    hold = -1;
                }
            } else if (advance > 0) {
                moving++;
                if (Math.abs(feet * 32 - Math.rint(feet * 32)) > 1e-5) fine++;
                if (visitor.lift().step() == Math.floor(previous * 32 + 1e-7)) sameStep++;
                if (up && hold == 0 && feet > y + LOW + .6) {
                    visitor.press(0, DRUM, false);
                    hold = 6;
                }
            } else {
                fault = "unexpected halt at " + feet + " · " + visitor.lift().status();
            }
        }

        private boolean mounted(Ref<EntityStore> parent) {
            if (!Elevators.riding(rider)) return false;
            var store = rider.getStore();
            var mount = store.getComponent(rider, MountedComponent.getComponentType());
            var aboard = store.getComponent(parent, MountedByComponent.getComponentType());
            var id = store.getComponent(parent, NetworkId.getComponentType());
            if (id == null || mount == null || !mount.isPassenger() || !parent.equals(mount.getMountedToEntity())
                    || aboard == null || !aboard.getPassengers().contains(rider)) return false;
            if (seat == null) {
                seat = parent;
                seatId = id.getId();
            }
            var item = player.item(seatId);
            var position = player.position(seatId);
            if (position != null && item != null && item.item != null && "Kinetic_Elevator_Footing".equals(item.item.itemId)) {
                seenLow = Math.min(seenLow, position.y);
                seenHigh = Math.max(seenHigh, position.y);
            }
            return parent.equals(seat) && id.getId() == seatId;
        }

        private void released(double feet) {
            var store = rider.getStore();
            var state = store.getComponent(rider, MovementStatesComponent.getComponentType()).getMovementStates();
            var velocity = store.getComponent(rider, Velocity.getComponentType());
            var view = new ElevatorDisplayTests(world, visitor.cx, y, visitor.cz);
            if (store.getComponent(rider, MountedComponent.getComponentType()) != null || !view.parked()
                    || !view.openDeck(feet) || state.passenger || state.falling || state.fallingFar || !state.onGround
                    || velocity != null && Math.abs(velocity.getY()) > .001) {
                fault = "landing left a seat, sliding floor or falling rider at " + feet;
            }
            stable++;
        }
    }
}
