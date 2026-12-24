package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.CollisionType;
import com.hypixel.hytale.protocol.EntityUpdate;
import com.hypixel.hytale.protocol.HitboxCollisionUpdate;
import com.hypixel.hytale.protocol.ModelUpdate;
import com.hypixel.hytale.protocol.MountedUpdate;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.TransformUpdate;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.protocol.packets.player.ClientTeleport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollision;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollisionConfig;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerInput;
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
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.elevator.LandingPage;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** Dispatch, safety, an interrupted trip, glued cargo and a walking visitor on independent shafts. */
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
        test.step(19, () -> visitor.press(0, DRUM, false));
        test.step(22, () -> {
            var lift = visitor.lift();
            var copy = Elevator.CODEC.decode(Elevator.CODEC.encode(lift, new ExtraInfo()), new ExtraInfo());
            var pos = BlockPos.pack(visitor.cx, y + DRUM, visitor.cz);
            test.expect(lift.detached() && copy != null && copy.detached() && lift.clone().detached()
                && lift.floor() == 0 && Elevators.loose(world, pos), "release an idle cabin and remember it after reload");
            visitor.press(2, HIGH, false);
            test.expect(lift.calls().length == 0, "a released pulley ignores landing calls");
            visitor.press(0, DRUM, false);
        });
        test.step(26, () -> test.expect(!visitor.lift().detached() && visitor.lift().floor() == 1,
            "a second use of the pulley reconnects the existing cabin"));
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
            return supported(false);
        }

        boolean supported(boolean riding) {
            int step = lift().step();
            double height = step / (double) Elevator.STEPS;
            return step == (int) Math.floor(lift().height() * 32 + 1e-7)
                && surface(panel(), height - y - panel(), riding);
        }

        boolean surface(int h, double thickness) {
            return surface(h, thickness, false);
        }

        /** Identify an unexpected block or filler immediately above or below the moving floor. */
        String obstruction() {
            for (int h : new int[]{panel() - 1, panel() + 1, panel() + 2}) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int px = cx + dx, py = y + h, pz = cz + dz;
                        var type = Blocks.type(world, px, py, pz);
                        long base = Blocks.base(world, px, py, pz);
                        boolean fluid = Fluids.fluid(world, px, py, pz) != null;
                        if (type != BlockType.EMPTY || base != BlockPos.pack(px, py, pz) || fluid) {
                            return " · cell " + px + "," + py + "," + pz + " contains "
                                + (type == null ? "unloaded" : type.getId()) + ", base Y " + BlockPos.y(base) + ", fluid " + fluid;
                        }
                    }
                }
            }
            return "";
        }

        private boolean surface(int h, double thickness, boolean riding) {
            String backing = "SlidingRide" + Math.round(thickness * Elevator.STEPS);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    var boxes = Blocks.boxes(world, cx + dx, y + h, cz + dz);
                    if (!is(dx, h, dz, dx == 0 && dz == 0 ? CONTROLS : PLATFORM)
                        || boxes.length == 0) {
                        return false;
                    }
                    if (riding) {
                        if (!backing.equals(state(dx, h, dz)) || boxes.length != 1
                                || !boxes[0].min.equals(new Vector3d(0, thickness - 1, 0), 1e-6)
                                || !boxes[0].max.equals(new Vector3d(1, thickness - 22.0 / 32, 1), 1e-6)) return false;
                    } else if (Math.abs(boxes[0].max.y - thickness) > .001) {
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
                && drive.height() == y + h && surface(h - 1, 1) && panels() == 9
                && (moving() == 0 || new ElevatorDisplayTests(world, cx, y, cz).parked(y + h)),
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
        visitor.put(0, LOW, -2, GATE);
        visitor.put(2, LOW, 1, Instruments.LINK);
        cargo.build();
        protectedLoad.build();
        obstacle.put(-1, LOW + 2, 1, STONE);
        // A glued post runs up to the roof, then across the cable axis. Keep the doorway clear.
        cargo.put(0, LOW, -1, ADHESIVE);
        test.place(cargo.cx, y + LOW + 1, cargo.cz - 1, STONE, Direction.EAST);
        cargo.put(0, LOW + 2, -1, ADHESIVE);
        cargo.put(0, LOW + 2, 0, ANCHOR);
        cargo.put(1, LOW + 2, -1, Instruments.BELL);
        InstrumentUse.adjust(world, cargo.cx + 1, y + LOW + 2, cargo.cz - 1, false, null, true);
        cargo.put(0, HIGH + 1, -1, "Rock_Basalt");
        protectedLoad.put(-1, LOW, -1, ADHESIVE);
        protectedLoad.put(-1, LOW + 1, -1, CHEST);
        protectedLoad.put(-1, LOW + 2, -1, STONE);
    }

    private void configure() {
        savedHeights();
        test.expect(Instruments.configure(world, visitor.cx + 2, y + LOW, visitor.cz + 1, 16,
            Instrument.Port.REAR, Instrument.Mode.FLOOR, 0, "", ""), "connect a floor report to the lower call contact");
        queue.check(LOW, "three numbered landings discovered with no shaft power");
        queue.press(0, LOW - 1, true);
        queue.press(0, LOW - 1, false);
        queue.press(2, HIGH, false);
        queue.press(2, MID, false);
        test.expect(Arrays.equals(queue.lift().calls(), new int[]{y + HIGH, y + MID}),
            "cabin selector skips to floor three and repeated calls coalesce in order");
        test.expect(queue.lift().speedLimit() == 39.8, "new pulleys use the full shaft speed");
        for (double cap : new double[]{1.25, 2.5, 5, 10, 20, 39.8, 1.25, 2.5, 5}) {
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
        shaft.check(LOW, "a low ceiling prevents departure above a loaded chest");
        var port = ItemLookup.find(world, shaft.cx - 1, y + LOW + 1, shaft.cz - 1, Direction.UP);
        var stack = port == null ? null : port.extract(10, s -> STONE.equals(s.getItemId()), false);
        test.expect(!ItemStack.isEmpty(stack) && stack.getQuantity() == 3 && shaft.count(-1, -1, CHEST) == 1
                && shaft.is(-1, LOW, -1, ADHESIVE) && shaft.lift().destination() == 3,
            "the chest stays accessible with its exact contents and the pending call survives");
        // Remove the first destination while blocked. The second request must still mean the same height.
        shaft.put(2, HIGH + 1, 0, "air");
        shaft.put(2, HIGH, 0, "air");
        shaft.put(-1, LOW + 2, -1, "air");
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
        var bell = Instrument.at(world, cargo.cx + 1, y + feet + 2, cargo.cz - 1);
        test.expect(bell != null && bell.tone() != Instrument.Tone.MIDDLE && (inTransit || bell.count() > 0),
            label + " preserves the tuned upper bell and rings on arrival · " + (bell == null ? -1 : bell.count()));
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
        test.expect(restored != null && saved.containsKey("Bonded") && Integer.bitCount(saved.getInt32("Bonded").getValue()) == 5
                && saved.equals(Elevator.CODEC.encode(restored.clone(), new ExtraInfo())),
            "the interrupted journey retains precisely the five secured cargo positions on reload");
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
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        var old = bar.getInventory().getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, ref, store);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(RailDispatch.TIMETABLE, 1), false);
        player.stand(visitor.cx + .5, y + LOW, visitor.cz + 2);
        var block = new Vector3i(visitor.cx + 2, y + LOW, visitor.cz);
        var link = Instrument.at(world, block.x, block.y, block.z + 1);
        test.expect(link != null && link.value() == 1 && link.text().equals("FLOOR 1"), "unnamed floor uses its number");
        Runnable proceed = () -> {
            if (player.hasPage()) player.dismiss();
            bar.getInventory().setItemStackForSlot(slot, old, false);
            if (active < 0) bar.setActiveSlot(active, ref, store);
            board(player, then);
        };
        var page = LandingPage.open(player.ref(), world, block);
        if (!test.expect(page != null, "open the landing sign with a timetable")) {
            proceed.run();
            return;
        }
        player.open(page);
        test.later(4, () -> {
            player.type("Entry", "Foundry");
            player.type("Code", "f1");
            player.click("Doors");
            player.click("Doors");
            player.click("Doors");
        });
        test.later(8, () -> player.click("Save"));
        test.later(13, () -> {
            test.expect("F1 · Foundry".equals(player.text("Current")) && link != null && link.value() == 1 && "FOUNDRY".equals(link.text()),
                "the sign names a contact and its linked board without changing the number");
            test.expect(Instruments.configure(world, block.x, block.y, block.z + 1, 16,
                Instrument.Port.REAR, Instrument.Mode.FLOOR_CODE, 0, "", ""), "switch to the compact landing code");
            test.expect("Doors  South".equals(player.text("DoorsText")) && Blocks.DEFAULT_STATE.equals(visitor.state(0, LOW, -2))
                && "Open".equals(visitor.state(0, LOW, 2)), "serve the south doors only at this landing");
            player.type("Entry", "invalid|two");
        });
        test.later(17, () -> player.click("Save"));
        test.later(21, () -> {
            test.expect("F1 · Foundry".equals(player.text("Current")), "a floor name cannot inject another display line");
            player.dismiss();
            test.expect(CabinGlueTests.reload(world, BlockPos.pack(block.x, block.y, block.z),
                ChunkStore.REGISTRY.getData().getComponentType("KineticElevatorStop"), null), "reload the named contact");
        });
        test.later(26, () -> {
            test.expect("Foundry".equals(visitor.lift().floorName(1)) && "F1".equals(visitor.lift().floorCode(1))
                && visitor.lift().calls().length == 0 && link != null && link.value() == 1 && "F1".equals(link.text()),
                "both names survive a component reload and the compact display keeps floor one");
            test.expect(Blocks.DEFAULT_STATE.equals(visitor.state(0, LOW, -2)) && "Open".equals(visitor.state(0, LOW, 2)),
                "the landing retains its selected door side after a contact reload");
            proceed.run();
        });
    }

    private void board(PretendPlayer player, Runnable then) {
        visitor.check(LOW, "walking visitor's elevator is ready");
        // Check both vertical setters in isolation before the engine consumes a walking input.
        var sample = new Velocity();
        sample.setX(1.5);
        sample.setZ(-.75);
        sample.setClient(2, 0, -1);
        var report = sample.getClientVelocity();
        sample.setY(-.625);
        sample.setClient(report.x, -.625, report.z);
        test.expect(sample.getVelocity().equals(new Vector3d(1.5, -.625, -.75), 1e-6)
                && sample.getClientVelocity().equals(new Vector3d(2, -.625, -1), 1e-6),
            "setting vertical speed preserves separate server and client horizontal samples");
        var ref = player.ref().getReference();
        var store = ref.getStore();
        if (!test.expect(store.getComponent(ref, PlayerInput.getComponentType()) != null
                && store.getComponent(ref, MovementStatesComponent.getComponentType()) != null
                && store.getComponent(ref, MovementManager.getComponentType()) != null
                && store.getComponent(ref, Velocity.getComponentType()) != null,
            "visitor has walking input, movement settings and velocity")) {
            then.run();
            return;
        }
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
                    "a walker straddling the platform edge prevents departure");
                waitForFeet(player, then);
            });
        });
    }

    /** A deliberate jump within contact tolerance must not be flattened into a boarding step. */
    private void waitForFeet(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        var before = new MovementStates(motion.getMovementStates());
        var jump = new MovementStates();
        jump.jumping = true;
        var at = new Vector3d(visitor.cx + .5, y + LOW + .08, visitor.cz + .5);
        player.stand(at.x, at.y, at.z);
        motion.setMovementStates(jump);
        test.later(Math.max(3, world.getTps() / 3), () -> {
            var pos = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
            test.expect(visitor.lift().height() == y + LOW && visitor.lift().destination() == 2
                    && !Elevators.riding(ref) && pos.equals(at, 1e-4) && motion.getMovementStates().jumping,
                "the car waits for the visitor to land without cancelling an intentional jump");
            motion.setMovementStates(before);
            player.stand(at.x, y + LOW, at.z + 2);
            new Ride(player, MID, then).sample();
        });
    }

    /** Let the boarding delay expire with a passenger immediately below the far corner. */
    private void beneath(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var bounds = ref.getStore().getComponent(ref, BoundingBox.getComponentType());
        double top = bounds == null ? 1.9 : bounds.getBoundingBox().max.y;
        double px = visitor.cx + 1.5, pz = visitor.cz - .5;
        // Shift selects the next destination without dispatching. Releasing Shift and using it calls the car.
        visitor.press(0, MID - 1, true);
        test.expect(visitor.lift().floor() == 2 && visitor.lift().calls().length == 0,
            "Shift and use on the controls select a stop without starting the lift");
        visitor.press(0, MID - 1, false);
        test.expect(Arrays.equals(visitor.lift().calls(), new int[]{y + LOW}),
            "using the controls after releasing Shift calls only the selected lower floor");
        player.stand(px, y + MID - 1 - top - .0001, pz);
        // At 30 TPS the return travels 1/48 block per tick. Some frames must move the rider
        // and the picture while the physical height remains on the same 1/32 boundary.
        visitor.speed(-8);
        test.later(2 * world.getTps() + 5, () -> {
            test.expect(visitor.lift().height() == y + MID && visitor.lift().destination() == 1
                    && !Elevators.riding(ref) && visitor.surface(MID - 1, 1),
                "a person underneath blocks descent and cannot be mistaken for a rider");
            player.stand(visitor.cx + .5, y + MID, visitor.cz + 2.5);
            new Ride(player, LOW, then).sample();
        });
    }

    /** A full block beside the shaft can receive a bystander, unlike the unsupported corner above. */
    private void clearUnderside(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        var before = new MovementStates(motion.getMovementStates());
        player.stand(visitor.cx + .5, y + LOW, visitor.cz + .5);
        var aboard = new MovementStates();
        aboard.onGround = true;
        motion.setMovementStates(aboard);
        visitor.press(2, MID, false);
        visitor.speed(64);
        test.when(() -> Elevators.riding(ref) && visitor.lift().height() > y + LOW + .2, 2 * world.getTps(), () -> {
            double launch = visitor.lift().height();
            var at = new Vector3d(visitor.cx + .5, launch + 1.1, visitor.cz + .5);
            var jump = new MovementStates();
            jump.jumping = true;
            motion.setMovementStates(jump);
            player.stand(at.x, at.y, at.z);
            test.later(2, () -> {
                var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                double rise = visitor.lift().height();
                test.expect(!Elevators.riding(ref) && rise > launch && motion.getMovementStates().jumping
                    && pose.getPosition().equals(at, 1e-4), "a jump clear of the moving deck releases the walker without braking or snapping");
                var flight = new MovementStates();
                flight.flying = true;
                motion.setMovementStates(flight);
                test.later(2, () -> {
                    test.expect(!Elevators.riding(ref) && visitor.lift().height() > rise && motion.getMovementStates().flying
                        && pose.getPosition().equals(at, 1e-4), "a flying visitor above the moving floor keeps control without stopping the trip");
                    motion.setMovementStates(aboard);
                    player.stand(at.x, visitor.lift().height(), at.z);
                    test.later(2, () -> {
                        test.expect(Elevators.riding(ref), "a landing walker can rejoin the moving floor");
                        player.stand(visitor.cx + 4.5, y + LOW, visitor.cz - .5);
                    });
                });
            });
        });
        test.later(3 * world.getTps(), () -> {
            visitor.check(MID, "return the car for underside clearance after the walker steps away");
            visitor.put(2, LOW - 1, -1, STONE);
            player.stand(visitor.cx + 1.5, y + LOW, visitor.cz - .5);
            var standing = new MovementStates();
            standing.onGround = true;
            motion.setMovementStates(standing);
            visitor.press(2, LOW, false);
            visitor.speed(-64);
            test.later(3 * world.getTps(), () -> {
                var p = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
                test.expect(visitor.lift().height() == y + LOW && !Elevators.riding(ref)
                    && Math.floor(p.x) == visitor.cx + 2 && Math.abs(p.y - y - LOW) < .01
                    && Math.floor(p.z) == visitor.cz - 1,
                    "the elevator steps a bystander onto the adjacent landing without boarding · " + p + " · " + visitor.lift().status());
                visitor.speed(0);
                motion.setMovementStates(before);
                player.stand(visitor.cx + .5, y + LOW, visitor.cz + 2.5);
                visitor.put(2, LOW - 1, -1, "air");
                test.later(5, then);
            });
        });
    }

    /** Simulate horizontal controls on the test player. Only the lift can supply a change in height. */
    private static final class Walker {
        private final Ref<EntityStore> ref;
        private final Player user;
        private final PlayerInput input;
        private final MovementStatesComponent motion;
        private final MovementManager manager;
        private final Velocity velocity;
        private final MovementSettings settings;
        private final MovementStates before;
        private final Vector3d oldVelocity, oldClient;
        private final double fall;
        private double x, z, vx, vz;
        private boolean shift;

        Walker(Ref<EntityStore> ref) {
            this.ref = ref;
            var store = ref.getStore();
            user = store.getComponent(ref, Player.getComponentType());
            input = store.getComponent(ref, PlayerInput.getComponentType());
            motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
            manager = store.getComponent(ref, MovementManager.getComponentType());
            velocity = store.getComponent(ref, Velocity.getComponentType());
            settings = new MovementSettings(manager.getSettings());
            before = new MovementStates(motion.getMovementStates());
            oldVelocity = new Vector3d(velocity.getVelocity());
            oldClient = velocity.getClientVelocity() == null ? new Vector3d() : new Vector3d(velocity.getClientVelocity());
            fall = user.getCurrentFallDistance();
            var pos = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
            x = pos.x;
            z = pos.z;
            var ready = new MovementStates();
            ready.idle = ready.horizontalIdle = ready.onGround = true;
            motion.setMovementStates(ready);
            velocity.setZero();
            velocity.setClient(0, 0, 0);
            user.setCurrentFallDistance(0);
        }

        void restore() {
            motion.setMovementStates(before);
            velocity.set(oldVelocity);
            velocity.setClient(oldClient);
            user.setCurrentFallDistance(fall);
        }

        void walk(double dx, double dz, int tps, boolean crouch) {
            x += dx;
            z += dz;
            vx = dx * tps;
            vz = dz * tps;
            shift = crouch;
            var state = new MovementStates(motion.getMovementStates());
            state.walking = dx != 0 || dz != 0;
            state.horizontalIdle = state.idle = !state.walking;
            state.crouching = shift;
            motion.setMovementStates(state);
            velocity.setClient(vx, velocity.getClientVelocity().y, vz);
            if (state.walking) input.queue(new PlayerInput.RelativeMovement(dx, 0, dz));
        }

        /** Server velocity reflects recent displacement and can lag the current direction of input. */
        int activeAxes() {
            return (Math.abs(velocity.getX()) > .001 ? 1 : 0) | (Math.abs(velocity.getZ()) > .001 ? 2 : 0);
        }

        String problem(double feet, double previous, double limit) {
            var store = ref.getStore();
            var state = motion.getMovementStates();
            var at = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
            var client = velocity.getClientVelocity();
            if (store.getComponent(ref, Teleport.getComponentType()) != null
                    || store.getComponent(ref, PendingTeleport.getComponentType()) != null) {
                return "teleport in progress";
            }
            if (state.passenger || state.mounting || state.sitting || user.getMountEntityId() > 0 || input.getMountId() > 0
                    || MountPlugin.getInstance() != null && store.getComponent(ref, MountedComponent.getComponentType()) != null) {
                return "the walker was mounted";
            }
            if (!at.equals(new Vector3d(x, feet, z), 1e-4)) {
                return "walker at " + at + " expected X " + x + ", Y " + feet + ", Z " + z;
            }
            if (!state.onGround || state.jumping || state.falling || state.fallingFar || user.getCurrentFallDistance() > .001) {
                return "walker left the ground or accumulated fall distance";
            }
            if (!settings.equals(manager.getSettings())) return "movement settings changed";
            if (state.crouching != shift || state.forcedCrouching || state.walking != (vx != 0 || vz != 0)) {
                return "walking input changed · walking " + state.walking + ", crouching " + state.crouching
                    + ", expected Shift " + shift;
            }
            if (client == null || !client.isFinite() || !velocity.getVelocity().isFinite()) return "invalid velocity";
            if (Math.abs(client.x - vx) > 1e-5 || Math.abs(client.z - vz) > 1e-5) {
                return "horizontal velocity changed from " + vx + ", " + vz + " to client " + client
                    + " and server " + velocity.getVelocity();
            }
            double direction = Math.signum(feet - previous);
            if (Math.abs(velocity.getY()) > limit + .001 || Math.abs(client.y) > limit + .001
                    || direction * velocity.getY() < -.001 || direction * client.y < -.001) {
                return "unexpected vertical speed · server " + velocity.getY() + ", client " + client.y + ", limit " + limit;
            }
            return null;
        }
    }

    /** Keep the initial entity updates even if the tracker publishes them before the first world sample. */
    private static final class SurfacePackets {
        private ModelUpdate model;
        private int collision = -1;
        private double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        private double drift;

        void receive(EntityUpdate entity, int x, int z) {
            for (var update : entity.updates) {
                if (update instanceof ModelUpdate shown) model = shown;
                if (update instanceof HitboxCollisionUpdate hard) collision = hard.hitboxCollisionConfigIndex;
                if (update instanceof TransformUpdate moved && moved.transform != null && moved.transform.position != null) {
                    var at = moved.transform.position;
                    drift = Math.max(drift, Math.max(Math.abs(at.x - x - .5), Math.abs(at.z - z - .5)));
                    low = Math.min(low, at.y);
                    high = Math.max(high, at.y);
                }
            }
        }
    }

    /** The hard surface is a separate, short-lived entity. The lower solid blocks are a fallback. */
    private final class Contact {
        private static final String MODEL = "Kinetic_Elevator_Surface";
        private static final String HARD = "HardCollision";
        private static final double DEPTH = .125;
        private final long pulley = BlockPos.pack(visitor.cx, y + DRUM, visitor.cz);
        private final Map<Integer, SurfacePackets> sent = new HashMap<>();
        private final int hardIndex = HitboxCollisionConfig.getAssetMap().getIndex(HARD);
        private Ref<EntityStore> surface;
        private volatile int network = -1;
        private long docked = -1;
        private int held, frames;

        synchronized void receive(EntityUpdate entity) {
            if (network >= 0 && entity.networkId != network) return;
            sent.computeIfAbsent(entity.networkId, ignored -> new SurfacePackets()).receive(entity, visitor.cx, visitor.cz);
        }

        private boolean bounds(Box box) {
            return box != null && box.min.equals(new Vector3d(-1.5, 0, -1.5), 1e-6)
                && box.max.equals(new Vector3d(1.5, DEPTH, 1.5), 1e-6);
        }

        private boolean packet(com.hypixel.hytale.protocol.Model model) {
            if (model == null || !MODEL.equals(model.assetId) || model.scale != 1 || model.hitbox == null) return false;
            var box = model.hitbox;
            return box.minX == -1.5 && box.minZ == -1.5 && box.minY == 0
                && box.maxX == 1.5 && box.maxZ == 1.5 && box.maxY == DEPTH;
        }

        private boolean hardContact(HitboxCollision hit) {
            if (hit == null || hardIndex < 0 || hit.getHitboxCollisionConfigIndex() != hardIndex
                    || !HARD.equals(hit.getHitboxCollisionConfigId())) return false;
            var config = HitboxCollisionConfig.getAssetMap().getAsset(hardIndex);
            if (config == null || !HARD.equals(config.getId()) || config.getCollisionType() != CollisionType.Hard
                    || !config.getAllowEntityAnchoring() || config.getRotateHitbox()) return false;
            var sent = config.toPacket();
            return sent.collisionType == CollisionType.Hard && sent.allowEntityAnchoring
                && !sent.rotateHitbox && !sent.rotateAnchoredEntities;
        }

        String inspect(double feet, boolean riding, boolean landed, boolean offDeck) {
            var live = Elevators.supports(world, pulley);
            if (landed && docked < 0) docked = world.getTick();
            if (offDeck && !live.isEmpty()) return "a walking surface appeared outside an occupied trip";
            if (live.isEmpty()) {
                if (riding || landed && world.getTick() - docked < 4) return "missing hard contact at the deck";
                if (surface != null && surface.isValid()) return "the detached surface is still live";
                return null;
            }
            if (live.size() != 1 || !live.getFirst().isValid()) return "expected one live 3x3 walking surface";
            if (landed && world.getTick() - docked >= 4) return "hard contact remained after landing";
            var ref = live.getFirst();
            if (surface == null) surface = ref;
            if (!surface.equals(ref) || ref.getStore() != world.getEntityStore().getStore()) return "the walking surface changed entity or world";
            var store = ref.getStore();
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            var box = store.getComponent(ref, BoundingBox.getComponentType());
            var model = store.getComponent(ref, ModelComponent.getComponentType());
            var id = store.getComponent(ref, NetworkId.getComponentType());
            if (id == null || network >= 0 && network != id.getId()) return "the walking surface lost its network identity";
            network = id.getId();
            if (transform == null || !transform.getPosition().equals(
                    new Vector3d(visitor.cx + .5, feet - DEPTH, visitor.cz + .5), 1e-6)) {
                return "hard contact is not centered at the continuous deck height";
            }
            if (box == null || !bounds(box.getBoundingBox()) || model == null || model.getModel() == null
                    || !MODEL.equals(model.getModel().getModelAssetId()) || !bounds(model.getModel().getBoundingBox())
                    || !packet(model.getModel().toPacket())) return "walking surface model or 3x3 hitbox mismatch";
            if (store.getComponent(ref, Intangible.getComponentType()) != null
                    || store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null
                    || !hardContact(store.getComponent(ref, HitboxCollision.getComponentType()))) {
                return "walking surface lacks temporary, hard, anchorable contact";
            }
            if (riding) frames++;
            if (landed) held++;
            return null;
        }

        synchronized void check(int moving) {
            test.expect(frames >= moving && held > 0 && surface != null && !surface.isValid()
                    && Elevators.supports(world, pulley).isEmpty(),
                "one hard walking surface " + network + " lasted " + frames + " travel and " + held + " dock frames then cleared");
            var wire = sent.get(network);
            if (test.expect(wire != null, "viewer receives entity updates for walking surface " + network)) {
                test.expect(wire.model != null && wire.model.entityScale == 1 && packet(wire.model.model)
                        && wire.collision == hardIndex && wire.drift <= .001 && wire.high - wire.low > 1
                        && wire.low >= y + LOW - DEPTH - .001 && wire.high <= y + MID - DEPTH + .001,
                    "viewer receives walking surface " + network + " · model "
                        + (wire.model != null && packet(wire.model.model)) + ", hard index " + wire.collision
                        + " of " + hardIndex + ", Y " + wire.low + " to " + wire.high + ", X/Z drift " + wire.drift
                        + ", entity scale " + (wire.model == null ? "missing" : wire.model.entityScale));
            }
        }
    }

    /** Compare the rider, solid support, visible floor and outbound movement on every frame. */
    private final class Ride {
        private final PretendPlayer player;
        private final Walker walker;
        private final Runnable then;
        private final int floor;
        private final boolean up;
        private final ElevatorDisplayTests.Travel travel = new ElevatorDisplayTests.Travel();
        private final Contact contact = new Contact();
        private final AtomicInteger teleports = new AtomicInteger(), mounts = new AtomicInteger();
        private final int pushes, moves;
        private final PacketFilter watcher;
        private final long start = world.getTick();
        private long previousTick = start;
        private double previous = visitor.lift().height();
        private double strideX, strideZ;
        private int settling, moving, fine, sameStep, hold, stable, visited, shifted;
        private int referenceAxes, movingAxes;
        private String fault;

        Ride(PretendPlayer player, int floor, Runnable then) {
            this.player = player;
            this.floor = floor;
            this.then = then;
            up = floor == MID;
            strideX = (up ? 2.1 : -2.1) / world.getTps();
            strideZ = (up ? -1.4 : 1.4) / world.getTps();
            walker = new Walker(player.ref().getReference());
            pushes = player.pushes().size();
            moves = player.moves().size();
            var id = player.ref().getUuid();
            var rider = walker.ref;
            var network = rider.getStore().getComponent(rider, NetworkId.getComponentType());
            int riderId = network == null ? -1 : network.getId();
            watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
                if (!id.equals(who.getUuid())) return;
                if (packet instanceof ClientTeleport) teleports.incrementAndGet();
                if (packet instanceof EntityUpdates entities && entities.updates != null) {
                    for (var entity : entities.updates) {
                        if (entity.updates == null) continue;
                        contact.receive(entity);
                        if (entity.networkId != riderId) continue;
                        for (var update : entity.updates) {
                            if (update instanceof MountedUpdate) mounts.incrementAndGet();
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
            if (fault == null && stable < 6 && world.getTick() - start < 9L * world.getTps() + 30) {
                test.later(1, this::sample);
                return;
            }
            PacketAdapters.deregisterOutbound(watcher);
            walker.restore();
            var drive = visitor.lift();
            test.expect(fault == null && stable == 6 && fine >= 4 && shifted > 0 && shifted < moving
                    && Integer.bitCount(visited) >= 3 && (up ? hold == -1 : world.getTps() <= 20 || sameStep >= 3),
                (up ? "ascending" : "descending") + " visitor walks across " + Integer.bitCount(visited)
                    + " panels and out at " + (y + floor) + " · " + moving + " moving frames, " + shifted + " crouched, "
                    + fine + " between steps, " + sameStep + " on unchanged support, " + stable + " at rest · "
                    + (fault == null ? drive.status() : fault + " at height " + drive.height()));
            test.expect(teleports.get() == 0 && mounts.get() == 0 && player.pushes().size() == pushes && player.moves().size() == moves,
                "visitor keeps control · " + teleports.get() + " teleports, " + mounts.get() + " mounts, "
                    + (player.pushes().size() - pushes) + " impulses, " + (player.moves().size() - moves) + " forced speeds");
            if (fault != null || stable != 6) {
                visitor.speed(0);
                then.run();
                return;
            }
            test.expect((movingAxes & referenceAxes) == referenceAxes,
                "server retains the horizontal axes active on stone · on foot " + referenceAxes + ", in motion " + movingAxes);
            travel.check(test);
            contact.check(moving);
            visitor.check(floor, "visitor stepped through the open gate");
            if (up) {
                beneath(player, then);
            } else {
                visitor.speed(0);
                test.later(6, () -> clearUnderside(player, then));
            }
        }

        private void observe() {
            var drive = visitor.lift();
            double feet = drive.height();
            long elapsed = world.getTick() - previousTick;
            double advance = (feet - previous) * (up ? 1 : -1);
            boolean landed = feet == y + floor;
            var view = new ElevatorDisplayTests(world, visitor.cx, y, visitor.cz);
            double limit = up ? drive.speedLimit() : 8 / 12.8;
            fault = walker.problem(feet, previous, landed || advance == 0 ? 0 : limit);
            if (fault != null) return;
            boolean riding = feet > y + LOW && feet < y + MID;
            fault = contact.inspect(feet, riding, landed, settling < 3);
            if (fault != null) return;
            if (!visitor.supported(riding) || view.hasFooting()) {
                fault = "missing solid support or a hidden seat on the deck";
            } else if (advance < -1e-7 || advance > elapsed * limit / world.getTps() + 1e-6
                    || feet < y + LOW || feet > y + MID) {
                fault = "jump from " + previous + " to " + feet + " over " + elapsed + " ticks";
            } else if (settling < 3) {
                referenceWalk(view, advance);
            } else if (landed) {
                disembark(view, feet);
            } else if (feet > y + LOW && feet < y + MID) {
                transit(view, feet, advance);
            }
            previous = feet;
            previousTick = world.getTick();
        }

        /** Take two reference steps on the fixed stone landing, then walk onto the deck. */
        private void referenceWalk(ElevatorDisplayTests view, double advance) {
            int from = up ? LOW : MID;
            if (!view.parked(y + from) || !travel.track(view, player) || advance != 0 || Elevators.riding(walker.ref) || settling > 0 && !visitor.lift().braked()
                    || !"Open".equals(visitor.state(0, from, 2))) {
                fault = "car moved during the parked walking check";
                return;
            }
            if (settling == 0) {
                visitor.press(0, DRUM, true);
                walker.walk(strideX, strideZ, world.getTps(), false);
            } else if (settling == 1) {
                referenceAxes |= walker.activeAxes();
                test.expect((int) Math.floor(walker.z) == visitor.cz + 2 && visitor.is(0, from - 1, 2, STONE),
                    "off-lift reference step on stone preserves position and walking speed");
                walker.walk(-strideX, -strideZ, world.getTps(), false);
            } else {
                referenceAxes |= walker.activeAxes();
                if (!reach(visitor.cx + (up ? .5 : 1.5), visitor.cz + (up ? .5 : -.5), true)) return;
                walker.walk(0, 0, world.getTps(), false);
                visitor.press(0, DRUM, false);
            }
            settling++;
        }

        private void transit(ElevatorDisplayTests view, double feet, double advance) {
            if (!Elevators.riding(walker.ref)) {
                fault = "lost support while walking";
            } else if (!view.floor(feet, up) || !view.openDeck(feet) || visitor.moving() != 9 || !travel.track(view, player)) {
                fault = "moving floor or cable disconnected";
            } else if (!Blocks.DEFAULT_STATE.equals(visitor.state(0, LOW, 2))
                    || !Blocks.DEFAULT_STATE.equals(visitor.state(0, MID, 2))) {
                fault = "a landing opened during travel";
            } else if (hold > 0) {
                if (!visitor.lift().braked() || advance != 0) fault = "manual brake drift";
                if (--hold == 0) {
                    visitor.press(0, DRUM, false);
                    hold = -1;
                }
            } else if (advance > 0) {
                moving++;
                movingAxes |= walker.activeAxes();
                if (walker.shift) shifted++;
                if (Math.abs(feet * 32 - Math.rint(feet * 32)) > 1e-5) fine++;
                if (visitor.lift().step() == Math.floor(previous * 32 + 1e-7)) sameStep++;
                if (up && hold == 0 && feet > y + LOW + .6) {
                    visitor.press(0, DRUM, false);
                    hold = 6;
                }
            } else {
                fault = "unexpected halt · " + visitor.lift().status() + visitor.obstruction();
            }
            if (fault != null) return;

            // Cross panel seams, turn at the edges and keep moving through the brake.
            double dx = walker.x - visitor.cx - .5;
            double dz = walker.z - visitor.cz - .5;
            visited |= 1 << (4 + (int) Math.round(dx) + 3 * (int) Math.round(dz));
            boolean shift = feet > y + LOW + .4 && feet < y + LOW + 1.5;
            double pace = shift ? .5 : 1;
            if (Math.abs(dx + strideX * pace) > 1) strideX = -strideX;
            if (Math.abs(dz + strideZ * pace) > 1) strideZ = -strideZ;
            walker.walk(strideX * pace, strideZ * pace, world.getTps(), shift);
        }

        private void disembark(ElevatorDisplayTests view, double feet) {
            if (Elevators.riding(walker.ref) || !view.parked(feet) || !travel.track(view, player) || !view.openDeck(feet)
                    || !"Open".equals(visitor.state(0, floor, 2))) {
                fault = "landing left the walker attached, a sliding floor or a closed gate";
                return;
            }
            if (reach(visitor.cx + .5, visitor.cz + 2.5, false)) {
                if (stable == 0) walker.walk(0, 0, world.getTps(), false);
                stable++;
            }
        }

        /** Enter along the center aisle. On the way out line up with the gate before crossing it. */
        private boolean reach(double x, double z, boolean entering) {
            double dx = x - walker.x, dz = z - walker.z;
            if (Math.abs(dx) < 1e-6 && Math.abs(dz) < 1e-6) return true;
            int tps = world.getTps();
            double stride = 3.0 / tps;
            if (entering ? Math.abs(dz) >= 1e-6 : Math.abs(dx) < 1e-6) {
                walker.walk(0, Math.clamp(dz, -stride, stride), tps, false);
            } else {
                walker.walk(Math.clamp(dx, -stride, stride), 0, tps, false);
            }
            return false;
        }
    }
}
