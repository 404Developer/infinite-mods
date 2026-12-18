package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.bearing.DoorDisplays;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** A lever drives a glued gate through both arcs. The stair at its tip starts facing east. */
record GlueDoorTests(SelfTest test, World world, int x, int y, int z) {
    // Bottom to top. The pivot column stays in place, the other columns swing from +Z to +/-X.
    private static final String[] LEAF = {"SwwS", "w..w", "ww.w", "w..w", "SwwT"};
    private static final int SIZE = 15;
    private static final String OBSTACLE = "Soil_Dirt";

    GlueDoorTests {
        x += 13;
        y += 1;
        z += 13;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(12, this::build);
        test.step(24, () -> drive(15));
        test.step(38, this::attach);
        test.step(54, () -> {
            settled(0, 0, "an idle low signal keeps the door shut");
            // The tip crosses this cell halfway through the turn. Neither endpoint occupies it.
            test.place(x + 2, y + 5, z + 2, OBSTACLE, UP);
            flip();
        });
        test.step(96, () -> {
            settled(0, BlockPos.pack(x + 2, y + 5, z + 2), "a high obstruction inside the arc stops opening");
            test.place(x + 2, y + 5, z + 2, "air", UP);
        });
        watch(97, 152, 1, true);
        test.step(156, () -> {
            reload(ChunkStore.REGISTRY.getData().getComponentType("KineticBearing"));
            drive(-15);
        });
        test.step(180, () -> {
            test.expectSpeed(x, y, z, -15, "the shaft reverses under the reloaded door");
            settled(1, 0, "a held signal keeps the saved door open despite shaft reversal");
            flip();
        });
        watch(181, 230, 1, false);
        test.step(234, this::flip);
        watch(235, 285, -1, true);
        test.step(290, () -> {
            flip();
            test.when(() -> bearing() != null && bearing().swing() < .75, 20, this::blockLanding);
        });
        test.step(332, () -> {
            settled(-1, BlockPos.pack(x, y + 5, z + 3), "the closing leaf preserves an occupied landing");
            test.place(x, y + 5, z + 3, "air", UP);
        });
        watch(333, 390, -1, false);
        test.step(394, () -> {
            test.expect(Bonds.release(world, pivotTop()) > 0, "remove the glue from the closed leaf");
            flip();
        });
        test.step(438, () -> {
            var part = bearing();
            test.expect(part != null && !part.attached() && part.state() == Bearing.State.CHANGED
                    && DoorDisplays.count(world, pivot()) == 0 && intact(0, 0),
                "a changed glue selection releases without moving a partial door");
        });
        return 440;
    }

    private long pivot() { return BlockPos.pack(x, y, z); }
    private long pivotTop() { return BlockPos.pack(x, y + 1, z); }
    private Bearing bearing() { return Bearing.at(world, x, y, z); }

    private long cell(int side, int r, int h) {
        return BlockPos.pack(x + side * r, y + h, z + (side == 0 ? r : 0));
    }

    private static String material(int r, int h) {
        return switch (LEAF[h - 1].charAt(r)) {
            case 'S' -> "Rock_Stone";
            case 'w' -> "Wood_Hardwood_Planks";
            case 'T' -> "Kinetic_Riveted_Stairs";
            default -> null;
        };
    }

    private static RotationTuple facing(int r, int h, int side) {
        int turns = side + (r == 3 && h == 5 ? 1 : 0);
        return RotationTuple.of(Rotation.ofDegrees((turns & 3) * 90), Rotation.None, Rotation.None);
    }

    private void clear() {
        for (int h = 6; h >= -1; h--) {
            for (int i = x - 5; i <= x + 5; i++) {
                for (int j = z - 2; j <= z + 5; j++) {
                    if (Blocks.type(world, i, y + h, j) != BlockType.EMPTY) Blocks.place(world, i, y + h, j, "air", UP);
                    if (Fluids.fluid(world, i, y + h, j) != null) Fluids.set(world, i, y + h, j, null, 0);
                }
            }
        }
    }

    private void build() {
        test.place(x, y - 1, z, "Kinetic_Creative_Motor", UP);
        test.place(x, y, z, Bearings.MECHANICAL, UP);
        test.place(x - 1, y - 1, z, "Rock_Stone", UP);
        test.place(x - 1, y, z, "Signals_Lever", UP);
        for (int h = 1; h <= LEAF.length; h++) {
            for (int r = 0; r < LEAF[h - 1].length(); r++) {
                String id = material(r, h);
                if (id != null && !Blocks.place(world, x, y + h, z + r, id, facing(r, h, 0))) {
                    test.fail("could not place door panel at radius " + r + ", height " + h);
                }
            }
        }
    }

    private void drive(int rpm) {
        test.expect(KineticSource.set(world, x, y - 1, z, rpm), "drive the signal door at " + rpm + " rpm");
    }

    private void flip() {
        test.expect(LeverInteraction.use(world, x - 1, y, z), "operate the door's adjacent lever");
    }

    private void blockLanding() {
        var part = bearing();
        test.expect(part != null && part.state() == Bearing.State.TURNING && part.swing() > 0 && part.swing() < 1
                && DoorDisplays.count(world, pivot()) == SIZE && intact(-1, 0),
            "the closing leaf is visible while the real blocks remain at the west stop");
        test.place(x, y + 5, z + 3, OBSTACLE, UP);
    }

    private void attach() {
        test.expectSpeed(x, y, z, 15, "the mechanical bearing is driven from below");
        test.expect(Bonds.join(world, pivotTop(), BlockPos.pack(x, y + 5, z + 3)) > 0,
            "join a five-high leaf with windows and no chassis");
        for (int i = 0; i < 4; i++) Bearings.cycle(world, x, y, z);
        test.expect(Bearings.toggle(world, x, y, z) && bearing().door() && bearing().size() == SIZE,
            "four wrench turns and F select the complete glued leaf");
    }

    /** Install the decoded open selection back on the real bearing before asking it to close. */
    private <T extends Component<ChunkStore>> void reload(ComponentType<ChunkStore, T> type) {
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        if (!test.expect(ref != null && ref.isValid() && type != null, "open door has a registered component")) return;
        var before = ref.getStore().getComponent(ref, type);
        if (!test.expect(before instanceof Bearing, "the open bearing is still loaded")) return;
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var data = codec.encode(before, new ExtraInfo());
        var copy = codec.decode(data, new ExtraInfo());
        if (!test.expect(copy instanceof Bearing b && b.door() && b.attached() && b.open() && b.index() == 1
                && b.size() == SIZE && data.equals(codec.encode(copy, new ExtraInfo())),
            "bearing codec preserves signal mode, glued cells, facing and open index")) return;
        ref.getStore().replaceComponent(ref, type, copy);
        test.expect(bearing() == copy && copy != before, "drive the decoded bearing for the return trip");
    }

    /** Check the entire swept region, including the window holes and both vacated endpoints. */
    private boolean intact(int side, long blocker) {
        for (int h = 1; h <= LEAF.length; h++) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -1; dz <= 4; dz++) {
                    int r = side == 0 ? dz : dx * side;
                    boolean onLeaf = dx == side * r && dz == (side == 0 ? r : 0) && r >= 0 && r < 4;
                    String id = onLeaf ? material(r, h) : null;
                    var type = Blocks.type(world, x + dx, y + h, z + dz);
                    if (BlockPos.pack(x + dx, y + h, z + dz) == blocker) {
                        if (type == null || !OBSTACLE.equals(type.getId())) return false;
                    } else if (id == null) {
                        if (type != BlockType.EMPTY) return false;
                    } else if (type == null || !id.equals(type.getId())
                            || facing(r, h, side).index() != Blocks.rotation(world, x + dx, y + h, z + dz).index()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean glued(int side) {
        if (Bonds.group(world, pivotTop()).length != SIZE) return false;
        for (int h = 1; h <= LEAF.length; h++) {
            for (int r = 0; r < 4; r++) {
                if (material(r, h) == null) continue;
                long pos = cell(side, r, h);
                if (r > 0 && material(r - 1, h) != null && !Bonds.linked(world, pos, cell(side, r - 1, h))) return false;
                if (h > 1 && material(r, h - 1) != null && !Bonds.linked(world, pos, cell(side, r, h - 1))) return false;
            }
        }
        return true;
    }

    private void settled(int side, long blocker, String label) {
        var part = bearing();
        boolean open = side != 0, blocked = blocker != 0;
        boolean high = blocked ? !open : open;
        test.expect((SignalInputs.level(world, x, y, z) > 0) == high
                && part != null && part.attached() && part.door() && part.open() == open
                && part.index() == (side & 3) && part.size() == SIZE
                && part.state() == (blocked ? Bearing.State.BLOCKED : Bearing.State.ALIGNED)
                && DoorDisplays.count(world, pivot()) == 0 && DoorDisplays.contacts(world, pivot()).isEmpty(), label);
        test.expect(intact(side, blocker) && glued(side), label + " with every block, facing and bond in place");
    }

    private void watch(int start, int end, int side, boolean opening) {
        var swing = new Swing(side, opening);
        for (int tick = start; tick < end; tick++) test.step(tick, swing::sample);
        test.step(end, swing::finish);
    }

    private final class Swing {
        final int side;
        final boolean opening;
        final Set<Ref<EntityStore>> props = new HashSet<>();
        final Map<Integer, Ref<EntityStore>> byCell = new HashMap<>();
        int samples;
        int replacements;
        int firstReplacement;
        double previous;
        String error;

        Swing(int side, boolean opening) {
            this.side = side;
            this.opening = opening;
        }

        void sample() {
            var part = bearing();
            if (error != null || part == null || part.state() != Bearing.State.TURNING) return;
            double swing = part.swing();
            if (swing < .1 || swing > .9) return;
            double progress = opening ? swing : 1 - swing;
            if (progress == previous) return; // Two scheduled checks may run together after a section wakes.
            if (progress < previous || progress - previous > .2) {
                error = "jump from " + previous + " to " + progress;
                return;
            }
            error = frame(swing * side * Math.PI / 2);
            previous = progress;
            samples++;
        }

        private String frame(double angle) {
            var store = world.getEntityStore().getStore();
            if (DoorDisplays.count(world, pivot()) != SIZE) return "incomplete display";
            Set<Ref<EntityStore>> frame = new HashSet<>();
            double sin = Math.sin(angle), cos = Math.cos(angle);
            Set<Integer> seen = new HashSet<>();
            for (int i = 0; i < SIZE; i++) {
                var ref = DoorDisplays.at(world, pivot(), i);
                if (ref == null || !ref.isValid() || ref.getStore() != store || !frame.add(ref)
                        || store.getComponent(ref, Intangible.getComponentType()) == null
                        || store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null
                        || store.getComponent(ref, ItemComponent.getComponentType()) != null) {
                    return "duplicate, solid, saveable or collectible display";
                }
                var block = store.getComponent(ref, BlockEntity.getComponentType());
                var transform = store.getComponent(ref, TransformComponent.getComponentType());
                if (block == null || transform == null) return "missing block or transform";
                // Infer each display's cell from its pose, independent of the glue traversal order.
                var center = transform.getPosition();
                int h = (int) Math.floor(center.y - y);
                int r = (int) Math.round(Math.hypot(center.x - x - .5, center.z - z - .5));
                int tile = 4 * h + r;
                if (h < 1 || h > LEAF.length || r < 0 || r >= 4 || !seen.add(tile)
                        || !block.getBlockTypeKey().equals(material(r, h))) return "misplaced display " + i;
                var prior = byCell.put(tile, ref);
                if (prior != null && prior != ref) {
                    if (replacements == 0) firstReplacement = samples + 1;
                    replacements++;
                }
                if (center.distanceSquared(x + .5 + r * sin, y + h + .5, z + .5 + r * cos) > 1e-6) {
                    return "missed the hinge arc at radius " + r + ", height " + h;
                }
                var forward = transform.getRotation().transform(new Vector3d(0, 0, 1));
                boolean tip = r == 3 && h == 5;
                if (forward.distanceSquared(tip ? cos : sin, 0, tip ? -sin : cos) > 1e-6) {
                    return "wrong yaw at radius " + r + ", height " + h;
                }
            }
            var surfaces = DoorDisplays.contacts(world, pivot());
            String issue = MovingSurfaceChecks.check(surfaces);
            if (issue != null) return issue;
            for (int h = 1; h <= LEAF.length; h++) for (int r = 0; r < 4; r++) {
                if (r == 3 && h == 5) continue; // Partial stairs at the pointed tip.
                var center = new Vector3d(x + .5 + r * sin, y + h + .5, z + .5 + r * cos);
                boolean expected = material(r, h) != null;
                if (MovingSurfaceChecks.solid(surfaces, center) != expected) return "incorrect contact at " + r + ", " + h;
                if (expected && (!MovingSurfaceChecks.solid(surfaces, new Vector3d(center).add(.48 * cos, 0, -.48 * sin))
                    || MovingSurfaceChecks.solid(surfaces, new Vector3d(center).add(.52 * cos, 0, -.52 * sin))))
                    return "side face drift at " + r + ", " + h;
            }
            props.addAll(surfaces);
            props.addAll(frame);
            return null;
        }

        void finish() {
            String action = (opening ? "open " : "close from ") + (side > 0 ? "east" : "west");
            long remaining = props.stream().filter(Ref::isValid).count();
            String detail = replacements == 0 ? "" : ", " + replacements + " replacements starting on frame " + firstReplacement;
            if (remaining > 0) detail += ", " + remaining + " still live";
            if (error != null) detail += ", " + error;
            test.expect(error == null && samples >= 5 && previous >= .75 && replacements == 0 && remaining == 0,
                "continuous temporary door displays " + action + " over " + samples + " frames" + detail);
            settled(opening ? side : 0, 0, "the powered leaf can " + action);
        }
    }
}
