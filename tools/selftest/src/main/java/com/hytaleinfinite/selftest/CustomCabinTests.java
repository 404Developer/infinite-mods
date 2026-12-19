package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.elevator.CabinFrames;
import com.hytaleinfinite.kinetic.elevator.CabinGlue;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.ElevatorStop;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.BlockMotion;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** Ordinary building blocks travel by their face bonds, including after a save between landings. */
record CustomCabinTests(SelfTest test, World world, int x, int y, int z) {
    private static final int LOW = 1, HIGH = 5, DRUM = 10;
    private static final long NO_EXTRA = Long.MIN_VALUE;
    private static final String STONE = "Rock_Stone", BASALT = "Rock_Basalt";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final ItemStack GOODS = new ItemStack("Ingredient_Bar_Iron", 17);
    private static final String ANCHOR = "Kinetic_Elevator_Anchor";
    private static final double EPS = 1e-5;

    private record Part(int dx, int layer, int dz, String id, Direction face) {
        int bit() { return dx + 4 + 9 * (dz + 4) + 81 * layer; }
        boolean custom() { return STONE.equals(id) || BASALT.equals(id); }
        boolean display() { return custom() || layer != 0 && !ANCHOR.equals(id); }
    }

    private record Display(Ref<EntityStore> ref, UUID uuid) {}

    private static final List<Part> CABIN = List.of(
        new Part(-1, 0, -1, BASALT, UP), new Part(0, 0, -1, STONE, EAST), new Part(1, 0, -1, STONE, UP),
        new Part(-1, 0, 0, STONE, NORTH), new Part(0, 0, 0, CONTROLS, UP), new Part(1, 0, 0, PLATFORM, UP),
        new Part(-1, 0, 1, BASALT, UP), new Part(0, 0, 1, STONE, UP), new Part(1, 0, 1, BASALT, WEST),
        new Part(0, 1, -1, BASALT, SOUTH), new Part(0, 2, -1, STONE, EAST),
        new Part(0, 3, -1, BASALT, WEST), new Part(0, 3, 0, ANCHOR, UP),
        new Part(0, 4, -1, STONE, NORTH), new Part(1, -1, 1, STONE, WEST), new Part(1, -2, 1, BASALT, SOUTH),
        new Part(-1, 1, 1, "Furniture_Crude_Torch", UP), new Part(1, 1, 1, "Deco_Lantern", UP));

    private static final List<Part> WIDE = wide();

    private static List<Part> wide() {
        var parts = new ArrayList<>(CABIN);
        for (int dx = -3; dx < -1; dx++)
            for (int dz = -1; dz <= 1; dz++) parts.add(new Part(dx, 0, dz, STONE, EAST));
        parts.add(new Part(-3, 0, 2, BASALT, UP));
        parts.add(new Part(-3, 1, 2, BASALT, UP));
        parts.add(new Part(-3, 2, 2, CHEST, UP));
        parts.add(new Part(-2, 1, 0, "Furniture_Crude_Door", UP));
        parts.add(new Part(-1, -1, -1, "Rock_Stone_Half", UP));
        parts.add(new Part(1, -1, -1, "Rock_Stone_Stairs", EAST));
        for (int h = 1; h <= 3; h++) parts.add(new Part(-3, h, -1, h == 3 ? ANCHOR : BASALT, h == 3 ? UP : SOUTH));
        return List.copyOf(parts);
    }

    private static final List<Part> CORNER = List.of(new Part(0, 0, 0, CONTROLS, UP),
        new Part(0, 0, -1, STONE, WEST), new Part(-1, 0, -1, BASALT, SOUTH));

    private void savedCells() {
        long old = 1L << 35 | 1L << 9 | 1;
        var legacy = new org.bson.BsonDocument("Custom", new org.bson.BsonInt64(old));
        var stop = ElevatorStop.CODEC.decode(legacy, new ExtraInfo());
        var saved = ElevatorStop.CODEC.encode(stop.clone(), new ExtraInfo()).asDocument();
        test.expect(saved.getInt64("Custom").getValue() == old && !saved.containsKey("ExtendedCustom"),
            "load a legacy floor, wall and roof without changing any slot");
        int[] extra = {36, 95, 97, 388, 1027};
        saved.put("ExtendedCustom", com.hypixel.hytale.codec.Codec.INT_ARRAY.encode(extra, new ExtraInfo()));
        stop = ElevatorStop.CODEC.decode(saved, new ExtraInfo());
        var again = ElevatorStop.CODEC.encode(stop.clone(), new ExtraInfo()).asDocument();
        test.expect(again.getInt64("Custom").getValue() == old && saved.get("ExtendedCustom").equals(again.get("ExtendedCustom")),
            "extra cabin cells survive the production codec without aliasing a core tile");
    }

    int schedule() {
        test.step(at(1), this::savedCells);
        var car = new Shaft(x + 6, CABIN);
        var corner = new Shaft(x + 18, CORNER);
        var wide = new Shaft(x + 6, WIDE);
        for (var shaft : List.of(car, corner, wide)) {
            test.step(0, shaft::clear);
            test.step(10, shaft::build);
            test.step(24, shaft::join);
            test.step(at(0), () -> shaft.call(HIGH));
        }
        test.step(at(26), corner::removePulley);
        test.step(at(46), corner::orphan);
        roundTrip(car);
        roundTrip(wide);
        return at(300);
    }

    private void roundTrip(Shaft car) {
        test.step(at(18), () -> {
            car.clearObstacle(LOW, "roof obstruction holds the complete build");
            if (car.outer()) car.helper(true);
        });
        if (car.outer()) test.step(at(24), () -> car.helper(false));
        car.watch(19, 150, true);
        test.step(at(55), car::save);
        test.step(at(70), car::resume);
        if (car.outer()) {
            test.step(at(76), car::cutCable);
            test.step(at(82), car::repair);
        }
        test.step(at(150), () -> {
            car.arrived(HIGH);
            car.place(car.outer() ? -3 : -1, HIGH - 1, car.outer() ? 2 : 1, STONE);
            car.call(LOW);
        });
        test.step(at(210), () -> car.clearObstacle(HIGH, "blocked custom tile holds the descending cabin"));
        car.watch(211, 300, false);
        test.step(at(300), () -> {
            car.arrived(LOW);
            long roof = car.pos(0, LOW + 3, 0);
            test.expect(Bonds.release(world, roof) == (car.outer() ? 40 : 21) && car.parts.stream().allMatch(part -> {
                long cell = car.pos(LOW, part);
                return Bonds.group(world, cell).length == 1 && part.id.equals(id(cell));
            }), "the returned assembly releases from its roof without losing blocks");
        });
    }

    private int at(int frame) {
        return 36 + Math.round(frame * world.getTps() / 30f);
    }

    private String id(long pos) {
        var type = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        return type == null ? "" : type.getId();
    }

    private final class Shaft {
        final int cx, cz;
        final List<Part> parts;
        final long pulley;
        final int custom, tiles;
        final Map<Integer, Display> props = new HashMap<>();
        int abandoned, crossed;
        long tick;
        double last, brake;
        String fault, replacement;

        Shaft(int cx, List<Part> parts) {
            this.cx = cx;
            this.parts = parts;
            this.cz = z + (outer() ? 22 : 12);
            pulley = pos(0, DRUM, 0);
            custom = (int) parts.stream().filter(Part::display).count();
            tiles = (int) parts.stream().filter(p -> p.layer == 0).count();
        }

        boolean outer() { return parts == WIDE; }

        long pos(int dx, int h, int dz) { return BlockPos.pack(cx + dx, y + h, cz + dz); }
        long pos(int floor, Part p) { return pos(p.dx, floor + p.layer, p.dz); }
        Elevator lift() { return Elevator.at(world, cx, y + DRUM, cz); }
        int floor(Elevator drive) { return Math.floorDiv(drive.step() - 1, Elevator.STEPS) - y; }

        void place(int dx, int h, int dz, String name) {
            test.place(cx + dx, y + h, cz + dz, name, UP);
        }

        void clear() {
            for (int h = DRUM + 1; h >= 0; h--) {
                for (int i = -4; i <= 2; i++) for (int j = -2; j <= 3; j++) {
                    if (Blocks.type(world, cx + i, y + h, cz + j) != BlockType.EMPTY) place(i, h, j, "air");
                }
            }
        }

        void build() {
            for (Part p : parts) test.place(cx + p.dx, y + LOW + p.layer, cz + p.dz, p.id, p.face);
            int button = outer() ? -4 : 2;
            place(button, LOW + 1, 0, CONTACT);
            place(button, HIGH + 1, 0, CONTACT);
            if (outer()) {
                place(button, LOW + 2, 0, INDICATOR);
                place(0, LOW + 2, -4, CONTACT);
            }
            place(0, DRUM, 0, PULLEY);
            test.place(cx - 1, y + DRUM, cz, "Kinetic_Creative_Motor", EAST);
            if (outer()) {
                place(-3, DRUM, -1, PULLEY);
                place(-2, DRUM, 1, PULLEY);
                test.place(cx - 4, y + DRUM, cz - 1, "Kinetic_Creative_Motor", EAST);
            }
            if (parts == CORNER) place(1, LOW, 0, STONE); // Unselected pavement touches the controls.
            else place(outer() ? -3 : 0, LOW + (outer() ? 4 : 5), -1, STONE);
        }

        void join() {
            long first = pos(outer() ? 1 : -1, LOW, -1);
            long end = parts == CORNER ? pos(0, LOW, 0) : pos(outer() ? -3 : 1, LOW, outer() ? 2 : 1);
            int floor = Bonds.join(world, first, end);
            test.expect(floor == (outer() ? 23 : parts == CABIN ? 12 : 2), "join every selected floor face at " + cx + " returned " + floor);
            if (outer()) test.expect(Bonds.join(world, pos(-3, LOW, -1), pos(-3, LOW + 3, -1)) == 3,
                "select the outer column beyond the original cabin boundary");
            if (outer()) {
                test.expect(Bonds.join(world, pos(-2, LOW, 0), pos(-2, LOW + 1, 0)) == 1, "bond a full-height door by its lower hinge");
                for (int side : new int[]{-1, 1}) {
                    test.expect(Bonds.join(world, pos(side, LOW - 1, -1), pos(side, LOW, -1)) == 1,
                        "attach the partial cabin shape on side " + side);
                }
                var storage = BlockMotion.storage(world, pos(-3, LOW + 2, 2));
                test.expect(storage != null && Bonds.join(world, pos(-3, LOW, 2), pos(-3, LOW + 2, 2)) == 2,
                    "fasten a chest to an upper basalt shelf above the selected floor");
                if (storage != null) storage.setItemStackForSlot((short) 4, GOODS, false);
            }
            if (parts != CORNER) {
                int post = Bonds.join(world, pos(0, LOW, -1), pos(0, LOW + 3, 0));
                test.expect(post == 4 && CabinGlue.glued(world, pos(0, LOW, 0)) == 0,
                    "join the post and cable anchor around two air cells using only Assembly Glue, result " + post);
            }
            if (parts != CORNER) test.expect(Bonds.join(world, pos(0, LOW + 3, -1), pos(0, LOW + 4, -1)) == 1
                && Bonds.join(world, pos(1, LOW - 2, 1), pos(1, LOW, 1)) == 2, "extend a glued post above the roof and hang two blocks below the deck");
            if (parts != CORNER) for (int side : new int[]{-1, 1})
                test.expect(Bonds.join(world, pos(side, LOW, 1), pos(side, LOW + 1, 1)) == 1,
                    "bond the lamp to its moving support at " + side);
            test.expect(bonded(LOW), "exact selected faces are connected to the control at " + cx);
            if (outer()) test.expect(KineticSource.set(world, cx - 4, y + DRUM, cz - 1, 64), "drive the outer pulley");
            test.expect(KineticSource.set(world, cx - 1, y + DRUM, cz, 64), "power the custom cabin at " + cx);
        }

        void helper(boolean brake) {
            if (!brake) {
                test.expect(Elevators.serving(world, pos(-3, DRUM, -1)) == lift() && lift().floor() == 1
                    && lift().destination() == 2 && lift().status().equals("Auxiliary pulley braked"),
                    "a second pulley holds both ends and preserves the pending call");
            }
            Elevators.use(world, cx - 3, y + DRUM, cz - 1, false);
        }

        boolean bonded(int h) {
            var group = Bonds.group(world, pos(0, h, 0));
            var actual = new HashSet<Long>();
            for (long member : group) actual.add(member);
            if (group.length != parts.size() || actual.size() != parts.size()) return false;
            for (Part p : parts) {
                long here = pos(h, p);
                if (!actual.contains(here)) return false;
                for (Direction side : Direction.ALL) {
                    if (side.sign() < 0) continue;
                    long adjacent = BlockPos.offset(here, side);
                    if (actual.contains(adjacent) && !Bonds.linked(world, here, adjacent)) return false;
                }
            }
            return true;
        }

        void call(int h) {
            var drive = lift();
            if (outer() && h == HIGH) {
                var message = Elevators.use(world, cx, y + LOW + 2, cz - 4, false);
                test.expect(message != null && "kinetic.elevator.unlinked".equals(message.getMessageId()) && drive.stops() == 2,
                    "a distant call without an adjoining panel does not join the shaft");
            }
            test.expect(Elevators.use(world, cx + (outer() ? -4 : 2), y + h + 1, cz, false) != null && drive != null
                && drive.stops() == 2 && drive.destination() == (h == HIGH ? 2 : 1), "call the custom lift to " + h);
        }

        void clearObstacle(int h, String reason) {
            boolean up = h == LOW;
            var drive = lift();
            int dx = outer() ? -3 : up ? 0 : -1;
            int height = up ? LOW + (outer() ? 4 : 5) : HIGH - 1, dz = up ? -1 : outer() ? 2 : 1;
            test.expect(drive != null && drive.floor() == (up ? 1 : 2) && drive.destination() == (up ? 2 : 1)
                && STONE.equals(id(pos(dx, height, dz))), reason + " and keeps the call queued");
            parked(h, up ? "roof obstruction" : "blocked descent", pos(dx, height, dz));
            place(dx, height, dz, "air");
        }

        void watch(int start, int end, boolean up) {
            for (int t = at(start); t <= at(end); t++) test.step(t, () -> observe(up));
        }

        void observe(boolean up) {
            var drive = lift();
            if (drive == null || tick == world.getTick()) return;
            double height = drive.height();
            double rise = height - (y + LOW + 1);
            // Continue the controls and save sequence even if a display check fails.
            if (up && brake == 0 && rise > 1.25 && rise < HIGH - LOW) {
                brake = height;
                Elevators.use(world, cx, y + DRUM, cz, false);
            }
            if (tick != 0 && ((height - last) * (up ? 1 : -1) < -EPS
                || Math.abs(height - last) > drive.speedLimit() * (world.getTick() - tick) / world.getTps() + EPS)) {
                if (fault == null) fault = "jump from " + last + " to " + height;
            }
            last = height;
            tick = world.getTick();
            if (rise <= EPS || rise >= HIGH - LOW - EPS) return;
            crossed |= 1 << (int) rise;
            if (fault == null) fault = frame(drive);
        }

        /** Inspect physical support and real entity transforms separately from the saved drive height. */
        String frame(Elevator drive) {
            int h = floor(drive);
            if (Elevators.displays(world, cx, y + DRUM, cz) != tiles || CabinFrames.customCount(world, pulley) != custom) {
                return "wrong number of floor or cabin displays at " + drive.height() + " · "
                    + CabinFrames.customCount(world, pulley) + "/" + custom;
            }
            var walls = CabinFrames.contacts(world, pulley);
            if (parts.stream().anyMatch(p -> p.layer > 0 && p.custom())) {
                String issue = MovingSurfaceChecks.check(walls);
                if (issue != null) return issue;
            }
            for (Part p : parts) {
                if (!p.display()) continue;
                long cell = pos(h, p);
                String modelId;
                if (p.custom()) {
                    if (!p.id.equals(ElevatorStop.original(world, cell)) || ElevatorStop.rotation(world, cell) != Blocks.rotationFacing(p.face)
                        || !PLATFORM.equals(id(cell))) return "missing original block or rotation for " + p + " at " + h;
                    var type = Blocks.type(world, cx + p.dx, y + h + p.layer, cz + p.dz);
                    var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
                    int rotation = Blocks.rotation(world, cx + p.dx, y + h + p.layer, cz + p.dz).index();
                    var box = boxes == null ? null : boxes.get(rotation).getBoundingBox();
                    double top = p.layer == 0 ? drive.step() / (double) Elevator.STEPS - y - h : 1;
                    if (type.getDrawType() != DrawType.Empty || type.getMaterial() != BlockMaterial.Solid || box == null
                        || !box.min.equals(new Vector3d(), EPS) || !box.max.equals(new Vector3d(1, top, 1), EPS)) {
                        return "incorrect hidden support for " + p + " at " + drive.height();
                    }
                    modelId = p.id;
                } else {
                    var type = Blocks.type(world, cx + p.dx, y + h + p.layer, cz + p.dz);
                    if (type == null || !id(cell).equals(p.id)) return "lost fitting while sliding " + p;
                    modelId = type.getId();
                }
                var ref = CabinFrames.custom(world, pulley, p.dx, p.layer, p.dz);
                var store = world.getEntityStore().getStore();
                if (ref == null || !ref.isValid() || ref.getStore() != store) return "missing native display for " + p;
                var identity = store.getComponent(ref, UUIDComponent.getComponentType());
                if (identity == null) return "missing display identity for " + p;
                var previous = props.put(p.bit(), new Display(ref, identity.getUuid()));
                if (previous != null && replacement == null
                    && (!previous.ref.equals(ref) || !previous.uuid.equals(identity.getUuid()))) {
                    replacement = "replaced " + p + " at " + drive.height() + ", prior ref valid " + previous.ref.isValid()
                        + ", UUID retained " + previous.uuid.equals(identity.getUuid());
                }
                var model = store.getComponent(ref, BlockEntity.getComponentType());
                var pose = store.getComponent(ref, TransformComponent.getComponentType());
                var center = new Vector3d(cx + p.dx + .5, drive.height() + p.layer - .5, cz + p.dz + .5);
                if (p.custom() && p.layer != 0 && (!MovingSurfaceChecks.solid(walls, new Vector3d(center).add(.49, .49, 0))
                        || !MovingSurfaceChecks.solid(walls, new Vector3d(center).add(-.49, -.49, 0))
                        || MovingSurfaceChecks.solid(walls, new Vector3d(center).add(-.51, 0, 0))))
                    return "cabin collision slipped away from " + p + " at " + center;
                if ("Rock_Stone_Half".equals(p.id)
                    && (!MovingSurfaceChecks.solid(walls, new Vector3d(center).add(0, -.25, 0))
                    || MovingSurfaceChecks.solid(walls, new Vector3d(center).add(0, .25, 0))))
                    return "the half block lost its moving lower surface";
                var facing = Blocks.rotate(RotationTuple.get(Blocks.rotationFacing(p.face)), 1, 2, 3);
                if (model == null || !modelId.equals(model.getBlockTypeKey()) || pose == null || !pose.getPosition().equals(center, EPS)
                    || !pose.getRotation().transform(new Vector3d(1, 2, 3)).equals(new Vector3d(facing.x, facing.y, facing.z), EPS)) {
                    return "wrong native model or pose for " + p + " at " + center;
                }
                boolean usable = CHEST.equals(p.id) || "Furniture_Crude_Door".equals(p.id)
                    || MachineControls.at(BlockType.getAssetMap().getAsset(modelId)) != null;
            var actions = store.getComponent(ref, Interactions.getComponentType());
            if (usable != (store.getComponent(ref, Intangible.getComponentType()) == null)
                    || usable != (store.getComponent(ref, Interactable.getComponentType()) != null)
                    || usable && (actions == null || !"Kinetic_Moving_Use".equals(actions.getInteractionId(InteractionType.Use))
                    || store.getComponent(ref, BoundingBox.getComponentType()) == null)) return "wrong use target for " + p;
            if (store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null
                    || store.getComponent(ref, PropComponent.getComponentType()) == null
                    || store.getComponent(ref, ItemComponent.getComponentType()) != null) return "unsafe display for " + p;
            }
            return null;
        }

        void save() {
            var drive = lift();
            if (!test.expect(drive != null && drive.braked() && drive.height() == brake && crossed != 0,
                "manual brake holds a complete custom floor above its start")) return;
            int h = floor(drive);
            test.expect(Bonds.release(world, pos(0, h, 0)) < 0 && bonded(h),
                "a moving selection cannot be unglued while the brake holds it");
            // Other machines own bonds in this world. Decode an independent copy of the graph.
            var saved = Bonds.CODEC.encode(Bonds.snapshot(world), new ExtraInfo());
            var copy = Bonds.CODEC.decode(saved, new ExtraInfo());
            test.expect(copy != null && copy.has(pos(0, h, 0), pos(0, h, -1))
                && copy.has(pos(0, h + 3, -1), pos(0, h + 3, 0))
                && !copy.has(pos(0, LOW, 0), pos(0, LOW, -1)),
                "the glue save records the current moving floor and roof without their old faces");
            if (outer()) {
                test.expect(Elevators.serving(world, pos(-2, DRUM, 1)) == drive,
                    "a spare pulley follows a clear floor column without a roof anchor or second motor");
                test.expect(new ElevatorDisplayTests(world, cx - 3, y, cz - 1).cable(drive.height(), true)
                    && new ElevatorDisplayTests(world, cx, y, cz).cable(drive.height(), true),
                    "both roof cables meet their own anchors at the same height");
                test.expect(new ElevatorDisplayTests(world, cx - 2, y, cz + 1).cable(drive.height(), false),
                    "the spare cable ends at the moving deck without a false anchor");
            }
            var registry = ChunkStore.REGISTRY.getData();
            var type = registry.getComponentType("KineticElevatorStop");
            boolean loaded = CabinGlueTests.reload(world, pulley, registry.getComponentType("KineticElevator"), null);
            for (Part p : parts) {
                if (p.layer == 0 || p.custom()) loaded &= CabinGlueTests.reload(world, pos(h, p), type, null);
            }
            test.expect(loaded, "reload the drive, controls, platform and every disguised block through their save codecs");
        }

        void resume() {
            var drive = lift();
            test.expect(drive != null && drive.braked() && drive.height() == brake && drive.destination() == 2
                && bonded(floor(drive)) && nativeCount() == custom, "saved brake, queued call and complete custom cabin survive together");
            if (outer()) test.expect(KineticSource.set(world, cx - 4, y + DRUM, cz - 1, 0), "stop the second winding drum");
            if (drive != null && drive.braked()) Elevators.use(world, cx, y + DRUM, cz, false);
        }

        void cutCable() {
            test.expect(lift().height() > brake && lift().destination() == 2 && lift().status().equals("Ascending"),
                "the main drive pulls both unpowered auxiliary cables");
            brake = lift().height();
            place(-3, DRUM, -1, "air");
        }

        void repair() {
            test.expect(lift().height() == brake && lift().destination() == 2 && lift().status().startsWith("Fit a pulley"),
                "a missing auxiliary pulley holds the cabin until repaired");
            place(-3, DRUM, -1, PULLEY);
            test.expect(KineticSource.set(world, cx - 4, y + DRUM, cz - 1, -64),
                "restart the second pulley on a reversed axle");
        }

        void arrived(int h) {
            var drive = lift();
            test.expect(replacement == null && props.size() == custom,
                "keep the same native displays on the trip to " + h + " · " + (replacement == null ? props.size() : replacement));
            test.expect(fault == null && crossed == (1 << (HIGH - LOW)) - 1 && props.size() == custom
                && drive != null && drive.floor() == (h == HIGH ? 2 : 1) && drive.height() == y + h + 1,
                "ordinary walls and floor follow the entire trip to " + h + " · " + (fault == null
                    ? "segments " + crossed + ", " + (drive == null ? "missing drive" : drive.status()) : fault));
            parked(h, "arrival at " + h, NO_EXTRA);
            int old = h == HIGH ? LOW : HIGH;
            test.expect(!Bonds.linked(world, pos(0, old, 0), pos(0, old, -1)), "no glue remains at the previous landing");
            fault = replacement = null;
            tick = crossed = 0;
            props.clear();
        }

        void removePulley() {
            var drive = lift();
            if (drive == null) {
                test.expect(false, "missing drive over the custom corner");
                return;
            }
            abandoned = floor(drive);
            String issue = frame(drive);
            test.expect(abandoned > LOW && abandoned < HIGH && issue == null && STONE.equals(id(pos(1, LOW, 0))),
                "a glued corner rises without picking up adjacent pavement" + (issue == null ? "" : " · " + issue));
            place(0, DRUM, 0, "air");
        }

        void orphan() {
            test.expect(lift() == null && STONE.equals(id(pos(1, LOW, 0))), "the broken pulley leaves the landing alone");
            parked(abandoned, "removing the pulley between floors", pos(1, LOW, 0));
        }

        void parked(int h, String why, long extra) {
            var errors = new ArrayList<String>();
            var expected = new HashSet<Long>();
            if (extra != NO_EXTRA) expected.add(extra);
            for (Part p : parts) {
                long cell = pos(h, p);
                expected.add(cell);
                if (!p.id.equals(id(cell)) || !ElevatorStop.original(world, cell).isEmpty()
                    || Blocks.state(world, cx + p.dx, y + h + p.layer, cz + p.dz).startsWith("Sliding")
                    || Blocks.rotation(world, cx + p.dx, y + h + p.layer, cz + p.dz).index() != Blocks.rotationFacing(p.face)) {
                    errors.add("not restored " + p);
                }
            }
            if (outer()) {
                expected.add(pos(-2, h + 2, 0));
                if (Blocks.origin(world, cx - 2, y + h + 2, cz) != pos(-2, h + 1, 0)
                    || !"Furniture_Crude_Door".equals(id(pos(-2, h + 2, 0)))) errors.add("door lost its upper half");
            }
            for (int level = -1; level < DRUM; level++) {
                for (int i = outer() ? -3 : -1; i <= 1; i++) for (int j = -1; j <= (outer() ? 2 : 1); j++) {
                    long cell = pos(i, level, j);
                    if (!expected.contains(cell) && !BlockType.EMPTY_KEY.equals(id(cell))) {
                        errors.add("extra " + id(cell) + " at " + BlockPos.toString(cell));
                    }
                }
            }
            if (outer()) {
                var store = BlockMotion.storage(world, pos(-3, h + 2, 2));
                if (store == null || !GOODS.equals(store.getItemStack((short) 4))) errors.add("missing goods in slot four");
            }
            if (!bonded(h)) errors.add("broken bonds");
            if (!CabinFrames.contacts(world, pulley).isEmpty() || CabinFrames.customCount(world, pulley) != 0 || nativeCount() != 0 || Elevators.displays(world, cx, y + DRUM, cz) != 0
                || props.values().stream().anyMatch(d -> d.ref.isValid())) errors.add("stale displays");
            test.expect(errors.isEmpty(), why + " restores all materials, rotations and bonds"
                + (errors.isEmpty() ? "" : " · " + errors));
        }

        /** Count independently so a missing entry in the renderer cannot hide a leftover block. */
        int nativeCount() {
            int[] count = {0};
            Query<EntityStore> query = Query.and(BlockEntity.getComponentType(), TransformComponent.getComponentType());
            world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                    if (Math.abs(at.x - cx - .5) < 3.6 && Math.abs(at.z - cz - .5) < 2.6
                        && at.y >= y - 2 && at.y < y + DRUM) count[0]++;
                }
            });
            return count[0];
        }
    }
}
