package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Follow the real carriage and its display entities on the same ticks, including each cell crossing. */
record GantryTravelTests(SelfTest test, World world, int x, int y, int z) {
    private static final int END = 4, RPM = 128, RETURN_RPM = 100;
    private static final double EPS = 1e-5;
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String STONE = "Rock_Stone";
    private static final RotationTuple BOX_TURN = RotationTuple.of(Rotation.ofDegrees(90), Rotation.None, Rotation.None);
    private static final List<Part> PARTS = List.of(
        new Part(CAR, 1, 0, UP), new Part(CHEST, 2, 0, UP), new Part(TANK, 3, 0, UP),
        new Part(DRILL, 2, -1, NORTH), new Part(SAW, 2, 1, SOUTH),
        new Part(FLUID, 3, -1, NORTH), new Part(HARVESTER, 3, 1, SOUTH));

    private record Part(String id, int h, int lane, Direction face) {}

    static String model(String id, Direction face, boolean full) {
        String suffix = face.name().charAt(0) + face.name().substring(1).toLowerCase(Locale.ROOT);
        return "Kinetic_Sliding_" + id.substring("Kinetic_".length())
            + (full && cargo(id) ? "_Full_" : "_") + suffix;
    }

    void schedule() {
        var poses = new Poses();
        test.step(8, this::collectShell); // A previously interrupted run can return a tank during clear().
        test.step(18, this::build);
        test.step(25, this::fill);
        watch(33, 84, 1, poses);
        test.step(84, () -> {
            drain(END);
            // The return step does not divide a cell evenly. Fractional travel must survive crossings.
            speed(RETURN_RPM);
        });
        watch(94, 145, -1, poses);
        test.step(146, () -> {
            speed(RPM);
            fill();
            test.place(x + 3, y + 3, z, STONE, UP);
        });
        watch(156, 305, 0, poses);
        test.step(184, () -> {
            test.expect(SignalInputs.level(world, x + 2, y, z) > 0, "gantry brake reaches the middle shaft");
            seated(1, true, "signal brake catches the first committed move");
        });
        test.step(197, () -> {
            seated(1, true, "brake holds the load and does not store up travel");
            remove(2, 0, 1);
        });
        test.step(229, () -> {
            seated(2, true, "blocked tank stops the whole frame");
            test.expect(is(3, 3, 0, STONE), "workshop leaves the obstruction intact");
            remove(3, 3, 0);
        });
        test.step(306, () -> {
            reverse();
            test.when(() -> {
                double offset = LinearMotion.gantryOffset(world, car(1));
                return offset < -.1 && offset > -.9;
            }, 20, () -> reloadDrive(ChunkStore.REGISTRY.getData().getComponentType("KineticLinearDrive")));
        });
        test.step(337, () -> {
            seated(1, true, "reload restores the committed load without replaying its move");
            reverse();
            speed(RPM);
        });
        test.step(366, () -> {
            seated(0, true, "reloaded drive returns the same cargo");
            speed(0);
            drain(0);
            var mounted = GantryDisplays.parked(world, car(0));
            remove(0, 3, 0);
            remove(0, 0, 0);
            test.later(4, () -> {
                test.expect(mounted.size() == PARTS.size() && mounted.stream().noneMatch(Ref::isValid)
                    && GantryDisplays.parked(world, car(0)).isEmpty(), "removing the supporting shaft retires the complete rig");
                for (Part p : PARTS) {
                    if (!TANK.equals(p.id)) test.expect(partAt(0, p, Blocks.DEFAULT_STATE), "unmasked " + p.id);
                }
            });
        });
        test.step(374, () -> {
            var bag = collectShell();
            var shell = bag.extract(2, s -> TANK.equals(s.getItemId()), false);
            test.expect(shell != null && shell.getQuantity() == 1 && MobileHold.stored(shell) == null
                && bag.extract(1, s -> true, true) == null, "dismantling returns just the empty tank shell");
        });
    }

    private void build() {
        test.place(x - 1, y, z, "Kinetic_Creative_Motor", EAST);
        speed(0);
        for (int i = 0; i <= END; i++) {
            test.place(x + i, y, z, LinearMotion.GANTRY, i == 2 ? WEST : EAST);
        }
        for (Part p : PARTS) {
            if (CHEST.equals(p.id)) {
                test.expect(Blocks.place(world, x, y + p.h, z + p.lane, p.id, BOX_TURN), "mount the chest a quarter-turn sideways");
            } else {
                test.place(x, y + p.h, z + p.lane, p.id, p.face);
            }
        }
    }

    private void speed(int rpm) {
        test.expect(KineticSource.set(world, x - 1, y, z, rpm), "work carriage motor accepts " + rpm + " RPM");
    }

    private void reverse() {
        test.expect(LinearMotion.adjust(world, x + 2, y, z, false) != null, "wrench reverses the mixed-facing screw");
    }

    // Round-trip only the lead drive. Other tests run in the same section, so never unload the chunk.
    private <T extends Component<ChunkStore>> void reloadDrive(ComponentType<ChunkStore, T> type) {
        speed(0);
        var props = GantryDisplays.entities(world, car(1));
        var entity = BlockModule.getBlockEntity(world, x, y, z);
        var drive = type == null || entity == null || !entity.isValid() ? null : entity.getStore().getComponent(entity, type);
        if (test.expect(drive instanceof LinearDrive
            && props.size() == PARTS.size() && cargoAt(1, true), "save a loaded gantry while all seven parts are sliding")) {
            var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
            var copy = codec.decode(codec.encode(drive, new ExtraInfo()), new ExtraInfo());
            entity.getStore().replaceComponent(entity, type, copy);
            test.later(5, () -> test.expect(props.equals(GantryDisplays.parked(world, car(1))),
                "replacing just the lead drive stops all seven parts without changing their identity"));
        }
    }

    private boolean is(int i, int h, int lane, String id) {
        var block = Blocks.withoutState(Blocks.type(world, x + i, y + h, z + lane));
        return block != null && id.equals(block.getId());
    }

    private void remove(int i, int h, int lane) {
        Blocks.place(world, x + i, y + h, z + lane, "air", UP);
    }

    private ContainerPort collectShell() {
        var bag = ContainerPort.of(new SimpleItemContainer((short) 8));
        DroppedItems.collect(world, new Vector3d(x - 1, y - 1, z - 1), new Vector3d(x + END + 2, y + 5, z + 2), bag);
        return bag;
    }

    private void fill() {
        var box = ItemLookup.find(world, x, y + 2, z, DOWN);
        var tank = FluidLookup.find(world, x, y + 3, z, UP);
        test.expect(box != null && box.insert(new ItemStack(IRON, 7), false) == 7
            && tank != null && tank.insert("Water", 1375, false) == 1375, "stock a mixed load on the gantry");
    }

    private void drain(int i) {
        var box = ItemLookup.find(world, x + i, y + 2, z, DOWN);
        var tank = FluidLookup.find(world, x + i, y + 3, z, UP);
        test.expect(box != null && new ItemStack(IRON, 7).equals(box.extract(64, s -> true, false))
            && tank != null && tank.extract("Water", MobileHold.CAPACITY, false) == 1375 && cargoAt(i, false),
            "both ports yield exactly the load once at stop " + i);
    }

    private boolean cargoAt(int i, boolean full) {
        var box = MobileHold.at(world, x + i, y + 2, z);
        var tank = MobileHold.at(world, x + i, y + 3, z);
        return box != null && !box.tank() && tank != null && tank.tank()
            && (full ? box.contents().equals(List.of(new ItemStack(IRON, 7))) && tank.amount() == 1375
                && "Water".equals(tank.fluid()) : box.contents().isEmpty() && tank.amount() == 0);
    }

    private long car(int i) {
        return BlockPos.pack(x + i, y + 1, z);
    }

    private boolean partAt(int i, Part p, String state) {
        int a = x + i, b = y + p.h, c = z + p.lane;
        var type = Blocks.type(world, a, b, c);
        var turn = Blocks.rotation(world, a, b, c);
        boolean sliding = "Sliding".equals(state);
        long pos = BlockPos.pack(a, b, c);
        boolean mounted = GantryDisplays.mounted(world, pos);
        return is(i, p.h, p.lane, p.id) && (mounted ? !sliding && state.equals(displayState(world, pos))
            && "Sliding".equals(Blocks.state(world, a, b, c)) : state.equals(Blocks.state(world, a, b, c)))
            && Direction.of(Blocks.rotate(turn, 0, 1, 0)) == p.face && (!CHEST.equals(p.id) || BOX_TURN.equals(turn))
            && GantryDisplays.hidden(world, BlockPos.pack(a, b, c)) == sliding
            && type.getDrawType() == (sliding || mounted ? DrawType.Empty : DrawType.Model)
            && type.getHitboxTypeIndex() == Blocks.withoutState(type).getHitboxTypeIndex();
    }

    private void seated(int stop, boolean full, String reason) {
        var faults = new ArrayList<String>();
        if (!cargoAt(stop, full)) faults.add("cargo");
        for (int i = 0; i <= END; i++) {
            if (LinearMotion.gantryOffset(world, car(i)) != 0 || !GantryDisplays.entities(world, car(i)).isEmpty()) {
                faults.add("live display at " + i);
            }
            for (Part p : PARTS) {
                String state = full && cargo(p.id) ? "Full" : Blocks.DEFAULT_STATE;
                if (i == stop ? !partAt(i, p, state) : is(i, p.h, p.lane, p.id)) {
                    faults.add(p.id + " at " + i + " in state " + Blocks.state(world, x + i, y + p.h, z + p.lane));
                }
            }
        }
        // Check the entity store independently. An orphan no longer has an entry in the renderer.
        var expected = GantryDisplays.parked(world, car(stop));
        if (!expected.isEmpty() && expected.size() != PARTS.size()) faults.add("incomplete parked load");
        Query<EntityStore> query = Query.and(Query.or(ItemComponent.getComponentType(), ModelComponent.getComponentType()),
            TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int n = 0; n < chunk.size(); n++) {
                var at = chunk.getComponent(n, TransformComponent.getComponentType()).getPosition();
                if (at.x >= x && at.x < x + END + 1 && at.y >= y + 1 && at.y < y + 4 && at.z >= z - 1 && at.z < z + 2) {
                    if (!expected.contains(chunk.getReferenceTo(n))) faults.add("stray display at " + at);
                }
            }
        });
        test.expect(faults.isEmpty(), reason + " at " + stop + (faults.isEmpty() ? "" : ", " + faults));
    }

    /** Positive travels loaded, negative returns empty, zero interrupts a second loaded run. */
    private void watch(int start, int end, int sign, Poses poses) {
        var run = new Run(sign, poses);
        test.step(start, () -> {
            seated(sign < 0 ? END : 0, run.full, "ready for the next trip");
            run.before = GantryDisplays.parked(world, car(sign < 0 ? END : 0));
            if (sign <= 0 || !world.getPlayerRefs().isEmpty()) {
                test.expect(run.before.size() == PARTS.size(), "all seven parts ready before starting");
            }
            run.tick = world.getTick();
            if (sign > 0) speed(RPM);
            else reverse();
        });
        for (int t = start + 1; t <= end; t++) {
            test.step(t, run::observe);
        }
        test.step(end, run::finish);
    }

    static String visualId(Ref<EntityStore> ref) {
        var store = ref.getStore();
        var model = store.getComponent(ref, ModelComponent.getComponentType());
        if (model != null) return model.getModel().getModelAssetId().replace("Kinetic_Mounted_", "Kinetic_Sliding_");
        var item = store.getComponent(ref, ItemComponent.getComponentType());
        return item == null || ItemStack.isEmpty(item.getItemStack()) ? "" : item.getItemStack().getItemId();
    }

    /** A stop may last one frame or several seconds. Keep testing the original visible references throughout. */
    static final class Handoff {
        List<Ref<EntityStore>> refs = List.of();
        private long lastCar;
        int stopped;
        int restarts;
        int workRestarts;

        String sample(long car, List<Ref<EntityStore>> live) {
            if (!live.isEmpty()) {
                if (!refs.isEmpty() && (live.size() != refs.size() || !live.containsAll(refs) || !refs.stream().allMatch(Ref::isValid))) {
                    return "replaced displays after " + stopped + " stopped ticks";
                }
                if (stopped > 0) restarts++;
                if (stopped > 2) workRestarts++;
                stopped = 0;
                refs = live;
                lastCar = car;
            } else if (!refs.isEmpty()) {
                if (car != lastCar) return "missing moving frame before landing";
                stopped++;
                for (var ref : refs) {
                    if (!ref.isValid()) return "lost a display on landing tick " + stopped;
                    var scale = ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType());
                    if (scale != null && scale.getScale() <= 0) return "invisible on landing tick " + stopped;
                }
            }
            return null;
        }
    }

    /**
     * A correct item ID and a matching sideways axis still allow a reversed tool.
     * Compare the actual visible boxes at the working end, mount and four sides.
     * Read each model pair once. Only the entity transform is sampled every frame.
     */
    static final class Poses {
        private record Models(String placed, String sliding) {}
        private record Mark(String name, Vector3d block, Vector3d entity) {}
        private final Map<Models, List<Mark>> models = new HashMap<>();

        private static Vector3d point(BsonDocument p) {
            return new Vector3d(p.getNumber("x").doubleValue(), p.getNumber("y").doubleValue(), p.getNumber("z").doubleValue());
        }

        private static void collect(BsonArray nodes, Vector3d origin, Quaterniond parent, Map<String, Vector3d> boxes) {
            for (var value : nodes) {
                var node = value.asDocument();
                String name = node.getString("name").getValue();
                if ("Head".equals(name)) throw new IllegalStateException("Head can turn independently of its mount");
                var at = parent.transform(point(node.getDocument("position"))).add(origin);
                var q = node.getDocument("orientation");
                var turn = new Quaterniond(parent).mul(new Quaterniond(q.getNumber("x").doubleValue(),
                    q.getNumber("y").doubleValue(), q.getNumber("z").doubleValue(), q.getNumber("w").doubleValue())).normalize();
                var shape = node.getDocument("shape");
                if ("box".equals(shape.getString("type").getValue()) && shape.getBoolean("visible").getValue()) {
                    // Use the actual contact surfaces. A centred box can shrink without moving its centre.
                    var offset = point(shape.getDocument("offset"));
                    var half = point(shape.getDocument("settings").getDocument("size"))
                        .mul(point(shape.getDocument("stretch"))).mul(.5);
                    for (int i = 0; i < 8; i++) {
                        var corner = new Vector3d((i & 1) == 0 ? -half.x : half.x, (i & 2) == 0 ? -half.y : half.y,
                            (i & 4) == 0 ? -half.z : half.z).add(offset);
                        boxes.put(name + "/" + i, turn.transform(corner).add(at));
                    }
                }
                if (node.containsKey("children")) collect(node.getArray("children"), at, turn, boxes);
            }
        }

        private static Map<String, Vector3d> boxes(String path) {
            try (var stream = GantryDisplays.class.getResourceAsStream("/Common/" + path)) {
                if (stream == null) throw new IllegalStateException("missing model " + path);
                var body = BsonDocument.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                var boxes = new HashMap<String, Vector3d>();
                collect(body.getArray("nodes"), new Vector3d(), new Quaterniond(), boxes);
                return boxes;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private static List<Mark> marks(String rest, String travel) {
            var block = boxes(rest);
            var item = boxes(travel);
            if (block.isEmpty() || !block.keySet().equals(item.keySet())) {
                throw new IllegalStateException("different visible parts in " + rest + " and " + travel);
            }
            var marks = new ArrayList<Mark>();
            for (Direction side : Direction.ALL) {
                var tip = block.entrySet().stream().max(Comparator.comparingDouble(
                    p -> p.getValue().dot(side.dx, side.dy, side.dz))).orElseThrow();
                // A placed model starts on the floor. The travelling one has a centre pivot.
                var local = new Vector3d(tip.getValue()).sub(0, 16, 0).div(32);
                var prop = item.get(tip.getKey());
                // Apply the entity's horizontal convention before its live rotation and scale.
                var visual = new Vector3d(-prop.x, prop.y, -prop.z).div(64);
                marks.add(new Mark(tip.getKey(), local, visual));
            }
            return marks;
        }

        String check(World world, Ref<EntityStore> ref, int x, int y, int z, Vector3d center, boolean moving) {
            var store = ref.getStore();
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            var scale = store.getComponent(ref, EntityScaleComponent.getComponentType());
            var nativeModel = store.getComponent(ref, ModelComponent.getComponentType());
            String model = nativeModel != null ? nativeModel.getModel().getModel()
                : store.getComponent(ref, ItemComponent.getComponentType()).getItemStack().getItem().getModel();
            if (transform == null || !transform.getPosition().equals(center, EPS) || scale == null) {
                return "missing scale or wrong position for " + model + " at " + center;
            }
            double renderedScale = scale.getScale() * (nativeModel == null ? 1 : nativeModel.getModel().getScale());
            String name = Blocks.withoutState(Blocks.type(world, x, y, z)).getId();
            if (tool(name)) {
                var animation = store.getComponent(ref, ActiveAnimationComponent.getComponentType());
                if (nativeModel == null || animation == null) return "missing animated model for " + name;
                String clip = animation.getActiveAnimations()[AnimationSlot.Action.getValue()];
                String expected = moving ? (socket(name) ? Blocks.DEFAULT_STATE : "Moving")
                    : mountedAction(world, BlockPos.pack(x, y, z));
                if (!expected.equals(clip == null ? Blocks.DEFAULT_STATE : clip)) {
                    return "expected " + expected + " for " + name + " but playing " + clip;
                }
                if (socket(name) && clip != null) {
                    var set = nativeModel.getModel().getAnimationSetMap().get(clip);
                    if (set == null || set.getAnimations().length != 1
                        || set.getAnimations()[0].isLooping() != ("Linked".equals(clip) || "LinkedFar".equals(clip))) {
                        return "expected a single stroke followed by a held latch for " + model + " at " + clip;
                    }
                }
            }
            var mount = Blocks.rotation(world, x, y, z);
            var right = Blocks.rotate(mount, 1, 0, 0);
            var work = Blocks.rotate(mount, 0, 1, 0);
            var front = Blocks.rotate(mount, 0, 0, 1);
            List<Mark> marks;
            try {
                var placed = Blocks.withoutState(Blocks.type(world, x, y, z)).getCustomModel();
                marks = models.computeIfAbsent(new Models(placed, model), pair -> marks(pair.placed, pair.sliding));
            } catch (RuntimeException e) {
                return "cannot compare " + model + " (" + e + ")";
            }
            for (Mark m : marks) {
                var p = m.block;
                var expected = new Vector3d(center).add(right.x * p.x + work.x * p.y + front.x * p.z,
                    right.y * p.x + work.y * p.y + front.y * p.z, right.z * p.x + work.z * p.y + front.z * p.z);
                // Also validate the pose a parked display will use on its next restart.
                var visible = transform.getRotation().transform(new Vector3d(m.entity))
                    .mul(renderedScale).add(transform.getPosition());
                if (!(visible.distanceSquared(expected) <= EPS * EPS)) {
                    return model + " " + m.name + " expected " + expected + " but displayed at " + visible;
                }
            }
            return null;
        }
    }

    private final class Run {
        final int sign;
        final boolean full;
        final Poses poses;
        final Map<String, Ref<EntityStore>> props = new HashMap<>();
        final Handoff handoff = new Handoff();
        List<Ref<EntityStore>> before = List.of();
        long tick;
        double previous, furthest;
        int halves, landings;
        boolean braked, turned;
        String fault;

        Run(int sign, Poses poses) {
            this.sign = sign;
            this.poses = poses;
            full = sign >= 0;
            previous = sign < 0 ? END : 0;
        }

        void observe() {
            long now = world.getTick();
            if (now == tick || sign != 0 && fault != null) return;
            int i = 0;
            while (i <= END && !is(i, 1, 0, CAR)) i++;
            if (i > END) {
                if (fault == null) fault = "missing carriage";
                return;
            }
            double offset = LinearMotion.gantryOffset(world, car(i));
            double position = i + offset;
            // Keep operating the controls after a rendering failure so the later checks still run.
            if (sign == 0 && !braked && position > .1 && position < .5) {
                braked = true;
                test.place(x + 2, y, z + 1, "Signals_Constant", UP);
            }
            if (sign == 0 && !turned && position > 2.1 && position < 2.5) {
                turned = true;
                reverse();
            }
            if (fault != null) return;
            if (!cargoAt(i, full)) {
                fault = "changed cargo at " + i;
                return;
            }
            double step = (sign < 0 ? RETURN_RPM : RPM) / 25.6 / world.getTps();
            double delta = position - previous;
            boolean between = position > EPS && position < END - EPS;
            if (!Double.isFinite(offset) || Math.abs(offset) > 1 + EPS || position < -EPS || position > END + EPS
                || Math.abs(delta) > step * (now - tick) + EPS || sign * delta < -EPS
                || sign != 0 && between && previous > EPS && previous < END - EPS && now == tick + 1
                    && Math.abs(sign * delta - step) > EPS) {
                fault = "uneven step " + previous + " to " + position + " over " + (now - tick) + " ticks";
                return;
            }
            var refs = GantryDisplays.entities(world, car(i));
            if (!refs.isEmpty() && !before.isEmpty() && !refs.containsAll(before)) {
                fault = "replaced a mounted part on departure";
                return;
            }
            fault = handoff.sample(car(i), refs);
            if (fault != null) return;
            if (Math.abs(offset) > EPS || !refs.isEmpty() || sign != 0 && between) {
                fault = pose(i, position, refs, true);
                if (fault != null) return;
                if (now == tick + 1 && between && Math.abs(Math.abs(delta) - step) < EPS) {
                    halves |= 1 << (int) (2 * position);
                }
            } else if (handoff.stopped > 0) {
                if (!handoff.refs.equals(GantryDisplays.parked(world, car(i)))) {
                    fault = "wrong parked displays at " + i;
                    return;
                }
                fault = pose(i, i, handoff.refs, false);
                if (fault != null) return;
                landings |= 1 << i;
            }
            furthest = Math.max(furthest, position);
            previous = position;
            tick = now;
        }

        String pose(int i, double position, List<Ref<EntityStore>> refs, boolean moving) {
            if (refs.size() != PARTS.size()) return refs.size() + " props at " + position;
            var store = world.getEntityStore().getStore();
            Map<String, Ref<EntityStore>> frame = new HashMap<>();
            for (var ref : refs) {
                if (!ref.isValid() || ref.getStore() != store || store.getComponent(ref, ItemComponent.getComponentType()) != null
                    && store.getComponent(ref, PreventPickup.getComponentType()) == null
                    || store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null) {
                    return "missing, collectible or saveable gantry prop";
                }
                frame.put(visualId(ref), ref);
            }
            for (Part p : PARTS) {
                String model = model(p.id, p.face, full);
                var ref = frame.get(model);
                String state = moving ? "Sliding" : displayState(world, BlockPos.pack(x + i, y + p.h, z + p.lane));
                if (ref == null || !partAt(i, p, state)) return "missing prop or wrong block state for " + model + " at " + i;
                var center = new Vector3d(x + position + .5, y + p.h + .5, z + p.lane + .5);
                String error = poses.check(world, ref, x + i, y + p.h, z + p.lane, center, moving);
                if (error != null) return error;
                var old = props.put(model, ref);
                if (old != null && !old.equals(ref) && (sign != 0 || old.isValid())) return "respawned " + model + " at " + position;
            }
            return null;
        }

        void finish() {
            boolean covered = sign == 0 ? braked && turned && Math.abs(furthest - 3) < EPS : halves == (1 << (2 * END)) - 1;
            String detail = sign == 0 ? "brake and mid-cell reversal, furthest " + furthest
                : (full ? "loaded" : "empty") + " crossing, " + Integer.bitCount(halves) + " half-blocks";
            test.expect(fault == null && covered && props.size() == PARTS.size() && props.values().stream().allMatch(Ref::isValid),
                "continuous gantry travel through " + detail + (fault == null ? "" : ", " + fault));
            // The interrupted run brakes at 1, hits the obstruction at 2, turns at 3 and returns to 0.
            int expected = sign == 0 ? 0b1111 : 1 << (sign > 0 ? END : 0);
            test.expect(fault == null && handoff.refs.size() == PARTS.size() && landings == expected && (sign != 0 || handoff.restarts >= 2),
                "one visible model per part through " + detail + ", stops " + Integer.toBinaryString(landings)
                    + ", rapid restarts " + handoff.restarts + (fault == null ? "" : ", " + fault));
            seated(sign > 0 ? END : 0, full, "gantry holds all seven displays at the endpoint");
        }
    }
}
