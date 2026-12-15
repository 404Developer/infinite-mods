package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.LinearPart;
import com.hytaleinfinite.kinetic.motion.MotionPlacement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** Follow the actual sliding heads and rack ends, then interrupt the same machines in flight. */
final class PistonTravelTests {
    private static final String STONE = "Rock_Stone";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STICK = "Ingredient_Stick";
    private static final String MODEL = "Kinetic_Sliding_";
    private static final double EPS = 1e-5;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Rig south, north, up, down, east, west, jam;
    private final List<Rig> axes;
    private double braked, stopped;
    private List<Ref<EntityStore>> removed;

    PistonTravelTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        south = new Rig(5, 7, SOUTH, PISTON);
        up = new Rig(11, 7, UP, STICKY);
        down = new Rig(17, 7, DOWN, PISTON);
        north = new Rig(23, 7, NORTH, STICKY);
        east = new Rig(6, 18, EAST, PISTON);
        west = new Rig(16, 18, WEST, STICKY);
        jam = new Rig(24, 18, SOUTH, PISTON);
        axes = List.of(south, up, down, north, east, west);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(8, this::clear); // An interrupted previous run may have returned poles after the first pass.
        test.step(14, this::build);
        sweep(21, 105, 1);
        test.step(105, this::unblock);
        test.step(111, this::legacy);
        test.step(119, () -> south.seated(2, 2, "old extended save takes up its original two poles"));
        sweep(120, 204, -1);
        test.step(138, this::blockReturn);
        test.step(165, this::freeReturn);
        test.step(210, this::interrupt);
        test.step(283, this::paused);
        test.step(296, this::afterReload);
        test.step(308, this::resume);
        test.step(375, this::finish);
        test.step(405, this::refund);
        test.step(415, this::checkForStrays);
        return 416;
    }

    private void clear() {
        for (int i = x + 1; i <= x + 26; i++) {
            for (int j = z + 1; j <= z + 26; j++) {
                for (int h = y + 9; h >= y; h--) {
                    if (Blocks.type(world, i, h, j) != BlockType.EMPTY) {
                        Blocks.place(world, i, h, j, "air", UP);
                    }
                    if (Fluids.fluid(world, i, h, j) != null) {
                        Fluids.set(world, i, h, j, null, 0);
                    }
                }
            }
        }
    }

    private final class Rig {
        final Vector3i base;
        final Direction face, axle;
        final String name, head, suffix;
        final int rpm;
        double previous;
        long tick;
        int quarters;
        String fault;
        Ref<EntityStore> movingHead;

        Rig(int i, int j, Direction face, String name) {
            base = new Vector3i(x + i, y + 4, z + j);
            this.face = face;
            axle = face.axis() == 0 ? SOUTH : EAST;
            this.name = name;
            head = STICKY.equals(name) ? STICKY_HEAD : HEAD;
            suffix = "_" + face.name().charAt(0) + face.name().substring(1).toLowerCase(Locale.ROOT);
            rpm = face.dy == 0 ? 64 : 32;
        }

        Vector3i at(int n) {
            return new Vector3i(base).add(n * face.dx, n * face.dy, n * face.dz);
        }

        void put(int n, String id) {
            var p = at(n);
            test.place(p.x, p.y, p.z, id, POLE.equals(id) ? face.opposite() : UP);
        }

        boolean is(int n, String id) {
            var p = at(n);
            var block = Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z));
            return block != null && id.equals(block.getId());
        }

        void build() {
            put(-1, POLE);
            put(-2, POLE);
            test.place(base.x - axle.dx, base.y, base.z - axle.dz, "Kinetic_Creative_Motor", axle);
            speed(0);
            var rot = MotionPlacement.align(world, base, name, face);
            test.expect(Direction.of(Blocks.rotate(rot, 0, 1, 0)) == face
                && Direction.of(Blocks.rotate(rot, 1, 0, 0)) == axle
                && Blocks.place(world, base.x, base.y, base.z, name, rot), face + " piston snaps across the motor shaft");
        }

        LinearDrive drive() { return LinearDrive.at(world, base.x, base.y, base.z); }
        List<Ref<EntityStore>> props() { return LinearMotion.displays(world, base.x, base.y, base.z); }

        void speed(int speed) {
            test.expect(KineticSource.set(world, base.x - axle.dx, base.y, base.z - axle.dz, speed),
                face + " piston motor accepts " + speed + " RPM");
        }

        void wrench(boolean crouch) {
            test.expect(LinearMotion.adjust(world, base.x, base.y, base.z, crouch) != null,
                face + " piston responds to the wrench");
        }

        boolean section(int n, String id, boolean sliding) {
            var p = at(n);
            String state = sliding ? "Sliding" : Blocks.DEFAULT_STATE;
            var type = Blocks.type(world, p.x, p.y, p.z);
            if (!is(n, id) || !state.equals(Blocks.state(world, p.x, p.y, p.z))
                || type.getDrawType() != (sliding ? DrawType.Empty : DrawType.Model)
                || type.getHitboxTypeIndex() != Blocks.withoutState(type).getHitboxTypeIndex()) {
                return false;
            }
            var direction = Direction.of(Blocks.rotate(Blocks.rotation(world, p.x, p.y, p.z), 0, 1, 0));
            if (n < 0) {
                return direction != null && direction.axis() == face.axis();
            }
            var part = LinearPart.at(world, BlockPos.pack(p.x, p.y, p.z));
            return direction == face && part != null && part.owner() == BlockPos.pack(base.x, base.y, base.z) && part.index() == n;
        }

        // An advancing loaded head may already own its landing cell. Count real cells separately from the pose.
        boolean rack(int total, boolean sliding) {
            int length = drive().length(), rear = total - length;
            if (drive().stock() != length || rear != LinearMotion.poles(world, base.x, base.y, base.z)) {
                return false;
            }
            for (int i = 1; i <= total; i++) {
                if (i <= rear ? !section(-i, POLE, sliding) : !is(-i, BlockType.EMPTY_KEY)) {
                    return false;
                }
                if (i <= length ? !section(i, i == length ? head : ROD, sliding) : is(i, HEAD) || is(i, STICKY_HEAD) || is(i, ROD)) {
                    return false;
                }
            }
            return true;
        }

        void seated(int length, int total, String why) {
            LinearDrive d = drive();
            test.expect(d.length() == length && near(d.position(), length) && props().isEmpty() && rack(total, false),
                face + " " + why + " at " + d.position() + ", " + d.stock() + " fed, " + d.status());
        }

        String pose(double position, int total) {
            var refs = props();
            if (refs.size() != total + 1 || !rack(total, true)) {
                return refs.size() + " props for " + total + " poles, " + drive().length() + " committed, "
                    + drive().stock() + " fed, " + LinearMotion.poles(world, base.x, base.y, base.z) + " behind";
            }
            var store = world.getEntityStore().getStore();
            for (int i = 0; i <= total; i++) {
                var ref = refs.get(i);
                if (!ref.isValid() || ref.getStore() != store || store.getComponent(ref, PreventPickup.getComponentType()) == null
                    || store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null) {
                    return "missing, collectible or saved display " + i;
                }
                var item = store.getComponent(ref, ItemComponent.getComponentType());
                var transform = store.getComponent(ref, TransformComponent.getComponentType());
                var scale = store.getComponent(ref, EntityScaleComponent.getComponentType());
                String part = i == 0 ? head : i <= position ? ROD : POLE;
                String id = MODEL + part.substring("Kinetic_".length()) + suffix;
                double offset = position - i;
                var centre = new Vector3d(base.x + .5 + face.dx * offset, base.y + .5 + face.dy * offset, base.z + .5 + face.dz * offset);
                if (item == null || !id.equals(item.getItemStack().getItemId()) || scale == null || !near(scale.getScale(), 2)
                    || transform == null || !transform.getPosition().equals(centre, EPS)) {
                    return "expected " + id + " at " + centre + " in slot " + i;
                }
            }
            return null;
        }

        void observe(int sign) {
            if (drive() == null) {
                fault = "drive disappeared";
                return;
            }
            double p = drive().position();
            long now = world.getTick();
            double step = rpm / 25.6 / world.getTps();
            double advance = sign * (p - previous);
            if (advance < -EPS || advance > step * (now - tick) + EPS || !(p >= 0 && p <= 2)) {
                fault = "jump from " + previous + " to " + p;
            } else if (p > EPS && p < 2 - EPS) {
                if (now == tick + 1 && near(advance, step)) {
                    quarters |= 1 << (int) (p * 2);
                }
                fault = pose(p, 2);
                if (fault == null) {
                    var cap = props().getFirst();
                    if (movingHead != null && !movingHead.equals(cap)) {
                        fault = "head was respawned mid-stroke";
                    }
                    movingHead = cap;
                }
            }
            previous = p;
            tick = now;
        }
    }

    private static boolean near(double a, double b) { return Math.abs(a - b) < EPS; }

    private void build() {
        // Keep any stray drops in the test area until the conservation checks.
        for (int i = 2; i <= 25; i++) {
            for (int j = 3; j <= 22; j++) {
                test.place(x + i, y, z + j, STONE, UP);
            }
        }
        axes.forEach(Rig::build);
        up.put(1, STONE);
        jam.build();
        jam.put(1, STONE);
        jam.put(2, CHEST);
    }

    private ItemPort chest() {
        var p = jam.at(2);
        return ItemLookup.find(world, p.x, p.y, p.z, WEST);
    }

    /** Require matching per-tick displacements in both halves of each block, including on the return. */
    private void sweep(int start, int end, int sign) {
        test.step(start, () -> {
            if (sign > 0) {
                var port = chest();
                test.expect(port != null && port.insert(new ItemStack(STICK, 11), false) == 11, "stock the chest in the load path");
                jam.speed(128);
            }
            for (Rig r : axes) {
                r.previous = r.drive().position();
                r.tick = world.getTick();
                r.fault = null;
                r.movingHead = null;
                r.quarters = 0;
                r.speed(sign * r.rpm);
            }
        });
        for (int t = start + 1; t <= end; t++) {
            test.step(t, () -> {
                for (Rig r : axes) {
                    if (r.fault == null) {
                        r.observe(sign);
                    }
                }
            });
        }
        test.step(end, () -> {
            for (Rig r : axes) {
                test.expect(r.fault == null && r.quarters == 15 && r.movingHead != null && !r.movingHead.isValid(),
                    r.face + " rack slides continuously at " + sign * r.rpm + " RPM, sampling all four half-blocks "
                        + Integer.bitCount(r.quarters) + "/4" + (r.fault == null ? "" : " at " + r.previous + " " + r.fault));
                r.seated(sign > 0 ? 2 : 0, 2, sign > 0 ? "has a static end cap and a clear rear" : "returned both poles");
            }
            test.expect(up.is(sign > 0 ? 3 : 1, STONE) && !up.is(2, STONE) && !up.is(sign > 0 ? 1 : 3, STONE),
                "sticky vertical head carries its single stone intact");
            checkForStrays();
        });
    }

    private void unblock() {
        south.speed(0);
        jam.seated(0, 2, "keeps the rack home at a fixed load");
        var b = jam.base;
        test.expect(Inspector.inspect(world, b.x, b.y, b.z).stream().anyMatch(line -> line.contains("Clear the path")),
            "the Probe explains how to clear an obstructed load");
        var port = chest();
        var contents = port == null ? null : port.extract(64, s -> STICK.equals(s.getItemId()), false);
        test.expect(jam.is(1, STONE) && jam.is(2, CHEST) && contents != null && contents.getQuantity() == 11
            && port.extract(64, s -> true, true) == null, "a blocked push preserves the stone, chest and exactly eleven sticks");
        jam.put(2, "air");
    }

    private void blockReturn() {
        jam.seated(2, 2, "resumes after clearing the chest");
        test.expect(jam.is(3, STONE), "the blocked load finishes its original push");
        jam.put(-1, "Kinetic_Shaft");
        jam.speed(-128);
    }

    private void freeReturn() {
        var d = jam.drive();
        test.expect(jam.is(-1, "Kinetic_Shaft") && jam.is(1, ROD) && jam.is(2, HEAD) && jam.is(3, STONE)
            && d.stock() == 2 && near(d.position(), 2) && jam.props().isEmpty(),
            "blocked return retains both poles and preserves the obstruction, " + d.status());
        jam.put(-1, "air");
    }

    // Decode the registered block data in place. Other fixtures keep running in this section.
    private <T extends Component<ChunkStore>> void load(Vector3i p, ComponentType<ChunkStore, T> type, BsonDocument data) {
        var entity = BlockModule.getBlockEntity(world, p.x, p.y, p.z);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var component = codec.decode(data, new ExtraInfo());
        if (test.expect(entity != null && entity.isValid() && component != null, "reload piston component at " + p)) {
            entity.getStore().replaceComponent(entity, type, component);
        }
    }

    private void legacy() {
        // An old fully extended machine kept the same two poles behind it and had no stock counter.
        var registry = ChunkStore.REGISTRY.getData();
        var b = south.base;
        for (int i = 1; i <= 2; i++) {
            south.put(-i, POLE);
            load(south.at(i), registry.getComponentType("KineticLinearPart"),
                new BsonDocument("Owner", new BsonInt64(BlockPos.pack(b.x, b.y, b.z))).append("Index", new BsonInt32(i)));
        }
        load(b, registry.getComponentType("KineticLinearDrive"), new BsonDocument("Length", new BsonInt32(2))
            .append("Limit", new BsonInt32(64)).append("Travel", new BsonDouble(.4)));
        test.expect(south.is(-1, POLE) && south.is(-2, POLE) && south.is(1, ROD) && south.is(2, HEAD)
            && south.drive().stock() == 0, "restore an old extended piston with all its original rear poles");
    }

    private void interrupt() {
        jam.seated(0, 2, "winds home after the rear obstruction clears");
        test.expect(jam.is(3, STONE), "the plain piston leaves its cargo at the far end");
        east.put(-3, POLE);
        for (Rig r : axes) {
            r.speed(64);
            test.when(() -> r.drive().position() >= 1.2, 45, () -> interrupt(r));
        }
    }

    private void interrupt(Rig r) {
        double p = r.drive().position();
        test.expect(p >= 1.2 && p < 1.8 && r.pose(p, r == east ? 3 : 2) == null,
            r.face + " piston is moving through its second block at " + p);
        if (r == south) {
            test.place(r.base.x + 1, r.base.y, r.base.z, "Signals_Constant", UP);
        } else if (r == west) {
            r.speed(0);
        } else if (r == up) {
            removed = List.copyOf(r.props());
            r.put(0, "air");
        } else if (r == north) {
            r.put(1, STONE);
        } else if (r == down) {
            r.put(-2, POLE);
        } else {
            r.put(-2, "air");
        }
    }

    private void paused() {
        down.seated(3, 3, "uses the pole added in motion");
        east.seated(2, 2, "stops one cell earlier when the free pole is removed");
        test.expect(up.is(0, BlockType.EMPTY_KEY) && up.is(1, BlockType.EMPTY_KEY) && up.is(2, BlockType.EMPTY_KEY)
            && up.is(3, STONE) && up.section(-1, POLE, false) && up.section(-2, POLE, false)
            && up.props().isEmpty() && removed != null && !removed.isEmpty() && removed.stream().noneMatch(Ref::isValid),
            "breaking the moving lift removes every display, leaves cargo in place and returns both poles");
        north.seated(0, 2, "refunds both poles on a broken head");
        test.expect(north.is(1, STONE) && north.drive().tripped(), "broken head trips its drive without removing the replacement");

        braked = south.drive().position();
        stopped = west.drive().position();
        test.expect(south.drive().status().contains("brake") && braked > 1 && braked < 2 && south.pose(braked, 2) == null,
            "a signal holds the rack between cells at " + braked);
        test.expect(stopped > 1 && stopped < 2 && west.pose(stopped, 2) == null,
            "a stopped shaft holds the sticky head between cells at " + stopped);

        // Only this machine's transient entities disappear on reload. Keep the shared section awake.
        var saved = LinearDrive.CODEC.encode(south.drive(), new ExtraInfo()).asDocument();
        var front = south.at(1);
        var part = LinearPart.at(world, BlockPos.pack(front.x, front.y, front.z));
        var savedPart = LinearPart.CODEC.encode(part, new ExtraInfo()).asDocument();
        for (var ref : List.copyOf(south.props())) {
            if (ref.isValid()) {
                ref.getStore().removeEntity(ref, RemoveReason.UNLOAD);
            }
        }
        var registry = ChunkStore.REGISTRY.getData();
        load(south.base, registry.getComponentType("KineticLinearDrive"), saved);
        load(front, registry.getComponentType("KineticLinearPart"), savedPart);
        test.expect(near(south.drive().position(), braked) && south.drive().stock() == 1,
            "saved fractional travel and the fed pole survive decoding");
    }

    private void afterReload() {
        test.expect(near(south.drive().position(), braked) && south.pose(braked, 2) == null,
            "the braked drive rebuilds its lost displays in exactly the same pose");
        south.wrench(false);
        test.expect(south.drive().reversed() && near(south.drive().position(), braked),
            "reversing with the wrench preserves the visible travel");
        north.put(1, "air");
        north.wrench(false);
        north.wrench(true);
    }

    private void resume() {
        test.expect(near(south.drive().position(), braked) && south.pose(braked, 2) == null
            && near(west.drive().position(), stopped) && west.pose(stopped, 2) == null,
            "neither a reverse command nor elapsed time winds a paused drive");
        test.place(south.base.x + 1, south.base.y, south.base.z, "air", UP);
        west.speed(-64);
        down.speed(-128);
        east.speed(-128);
        firstReturn(south, braked);
        firstReturn(west, stopped);
    }

    private void firstReturn(Rig r, double before) {
        long start = world.getTick();
        test.when(() -> r.drive().position() < before - EPS, 12, () -> {
            double p = r.drive().position();
            double limit = (world.getTick() - start) * 2.5 / world.getTps();
            test.expect(p < before && before - p <= limit + EPS && r.pose(p, 2) == null,
                r.face + " reverses from " + before + " to " + p + " without a jump");
        });
    }

    private void finish() {
        south.seated(0, 2, "returns on a wrench reversal");
        west.seated(0, 2, "returns on a change of shaft direction");
        down.seated(0, 3, "returns the added pole");
        east.seated(0, 2, "does not recreate the removed pole");
        north.seated(1, 2, "restarts at the new one-cell stop");
        var b = south.base;
        var probe = String.join(" ", Inspector.inspect(world, b.x, b.y, b.z)).toLowerCase(Locale.ROOT);
        test.expect(probe.contains("home") && probe.contains("reversed") && probe.contains("wrench"),
            "the Probe explains how to restart a reversed piston at home");
        test.expect(!north.drive().tripped() && north.drive().limit() == 1 && east.is(-3, BlockType.EMPTY_KEY),
            "the safety stop can be reset and a removed pole stays removed");
        north.put(-2, "Kinetic_Shaft");
        north.put(0, "air");
    }

    private void refund() {
        // One pole is still fitted, one fed into the head. Only the latter has to drop.
        var b = north.base;
        var bag = ContainerPort.of(new SimpleItemContainer((short) 4));
        int returned = DroppedItems.collect(world, new Vector3d(b.x - 1, y, b.z - 1),
            new Vector3d(b.x + 2, b.y + 2, b.z + 2), bag);
        var pole = bag.extract(64, s -> POLE.equals(s.getItemId()), true);
        test.expect(returned == 1 && pole != null && pole.getQuantity() == 1 && north.section(-1, POLE, false)
            && north.is(-2, "Kinetic_Shaft") && north.is(1, BlockType.EMPTY_KEY),
            "when the rear is full, dismantling refunds just the one fed pole, got " + returned);
        checkForStrays();
        clear();
    }

    private void checkForStrays() {
        var low = new Vector3d(x + 1, y, z + 1);
        var high = new Vector3d(x + 27, y + 10, z + 27);
        var leftovers = new ArrayList<String>();
        Query<EntityStore> items = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(items, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var p = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (p.x >= low.x && p.x < high.x && p.y >= low.y && p.y < high.y && p.z >= low.z && p.z < high.z) {
                    String id = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack().getItemId();
                    if (id.startsWith(MODEL)) {
                        leftovers.add(id);
                    }
                }
            }
        });
        test.expect(leftovers.isEmpty() && DroppedItems.within(world, low, high).isEmpty(),
            "no sliding models or loose items remain at rest " + leftovers);
    }
}
