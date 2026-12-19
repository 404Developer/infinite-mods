package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.bearing.BlockMasks;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.glue.MovingHull;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.RotorWorkshop;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.MotionGroup;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * An explicit glued selection can use wooden spokes, a solid hub and several
 * sail planes. Its blocks never become items and never leave the saved world.
 * Reserve the swept cells while full-size transient blocks follow the shaft.
 */
final class WindmillRotor {
    static final WindmillRotor EMPTY = new WindmillRotor(new Part[0]);
    private static final WindmillRotor INVALID = new WindmillRotor(new Part[0]);
    private static final Map<World, Long2ObjectOpenHashMap<Frame>> FRAMES =
        Collections.synchronizedMap(new WeakHashMap<>());

    enum Status { RUNNING, DOCKED, UNLOADED, CHANGED }

    private record Part(int x, int y, int z, int rotation, String id) {
        long at(long pivot) {
            return BlockPos.offset(pivot, x, y, z);
        }

        boolean sameBlock(BlockType current) {
            if (id.equals(current.getId())) return true;
            var base = Blocks.withoutState(current);
            return (MobileWorkshop.cargo(base.getId()) || KineticTank.BLOCK.equals(base.getId())
                || BlockMotion.activeStorage(base.getId()) != null)
                && base == Blocks.withoutState(BlockType.getAssetMap().getAsset(id));
        }

        boolean allowed(Direction axis) {
            int depth = x * axis.dx + y * axis.dy + z * axis.dz;
            var limits = KineticSettings.current();
            int reach = limits.bearingRadius();
            return depth >= 1 && depth <= limits.bearingHeight()
                && x * x + y * y + z * z - depth * depth <= reach * reach;
        }
    }

    private final Part[] parts;
    private final boolean sheet;

    private WindmillRotor(Part[] parts) {
        this(parts, false);
    }

    private WindmillRotor(Part[] parts, boolean sheet) {
        this.parts = parts;
        this.sheet = sheet;
    }

    int size() { return parts.length; }

    String[] write() {
        if (this == INVALID) return new String[]{""};
        String[] rows = new String[parts.length];
        for (int i = 0; i < rows.length; i++) {
            var part = parts[i];
            rows[i] = part.x + "," + part.y + "," + part.z + "," + part.rotation + "," + part.id;
        }
        if (sheet) rows[0] = "sheet," + rows[0];
        return rows;
    }

    static WindmillRotor read(String[] rows) {
        if (rows == null || rows.length == 0) return EMPTY;
        if (rows.length > BlockMotion.MAX_BLOCKS) return INVALID;
        boolean sheet = rows[0] != null && rows[0].startsWith("sheet,");
        var pieces = new Part[rows.length];
        var seen = new LongOpenHashSet();
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] == null) return INVALID;
            var fields = (sheet && i == 0 ? rows[i].substring(6) : rows[i]).split(",", 5);
            if (fields.length != 5 || fields[4].isEmpty()) return INVALID;
            try {
                int x = Integer.parseInt(fields[0]), y = Integer.parseInt(fields[1]), z = Integer.parseInt(fields[2]);
                int rotation = Integer.parseInt(fields[3]);
                if (x < -128 || x > 128 || y < -128 || y > 128 || z < -128 || z > 128
                    || rotation < 0 || rotation >= RotationTuple.VALUES.length
                    || !seen.add(BlockPos.pack(x, y, z))) return INVALID;
                pieces[i] = new Part(x, y, z, rotation, fields[4]);
            } catch (NumberFormatException bad) {
                return INVALID;
            }
        }
        return new WindmillRotor(pieces, sheet);
    }

    /** Take fixtures with the surface that supports them. Never take a whole second glued group by accident. */
    @Nullable
    private static long[] withFixtures(World world, long[] selected, @Nullable Windmill mill) {
        int limit = KineticSettings.current().movingBlocks();
        if (selected == null || selected.length == 0) return null;
        if (selected.length > limit) {
            if (mill != null) mill.problem(world, selected[limit], "Rotor exceeds " + limit + " blocks");
            return null;
        }
        var members = new LongOpenHashSet(selected);
        var order = new LongArrayList(selected);
        for (int i = 0; i < order.size(); i++) {
            long pos = order.getLong(i);
            for (Direction d : Direction.ALL) {
                long near = BlockPos.offset(pos, d);
                if (members.contains(near) || !BlockMotion.attachedTo(world, near, pos)) continue;
                if (members.size() >= limit || Bonds.group(world, near).length != 1) {
                    if (mill != null) mill.problem(world, near, members.size() >= limit
                        ? "Rotor exceeds " + limit + " blocks" : "Fixture belongs to another glued build");
                    return null;
                }
                members.add(near);
                order.add(near);
            }
        }
        for (int i = 0; i < order.size(); i++) {
            long pos = order.getLong(i);
            var type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (!BlockMotion.fixture(type)) continue;
            boolean backed = false;
            for (Direction d : Direction.ALL) {
                long near = BlockPos.offset(pos, d);
                if (members.contains(near) && BlockMotion.attachedTo(world, pos, near)) {
                    backed = true;
                    break;
                }
            }
            if (!backed) {
                if (mill != null) mill.problem(world, pos, "Include the supporting block");
                return null;
            }
        }
        return order.toLongArray();
    }

    @Nullable
    static WindmillRotor select(Windmill mill, World world, long pivot, Direction front, long[] group, boolean sheet) {
        group = withFixtures(world, group, mill);
        if (group == null) return null;
        var pieces = new Part[group.length];
        for (int i = 0; i < group.length; i++) {
            long pos = group[i];
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var type = Blocks.type(world, x, y, z);
            var rotation = Blocks.rotation(world, x, y, z);
            if (type == null || rotation == null || !Bonds.selectable(world, pos)
                || !eligible(world, pos, front)) {
                mill.problem(world, pos, "Cannot mount this block on the rotor");
                return null;
            }
            var part = new Part(x - BlockPos.x(pivot), y - BlockPos.y(pivot), z - BlockPos.z(pivot),
                rotation.index(), type.getId());
            if (!part.allowed(front)) {
                mill.problem(world, pos, "Outside the rotor's radius or depth");
                return null;
            }
            pieces[i] = part;
        }
        return new WindmillRotor(pieces, sheet);
    }

    private static boolean eligible(World world, long pos, Direction front) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (Bearings.swinging(world, pos) || GantryDisplays.hidden(world, pos)
            || GantryDisplays.sceneryMoving(world, pos) || KineticNetworks.of(world).isCarried(x, y, z)) return false;
        var type = Blocks.type(world, x, y, z);
        if (type == null || Fluids.fluid(world, x, y, z) != null) return false;
        var base = Blocks.withoutState(type);
        if (MobileWorkshop.cargo(base.getId())) return MotionGroup.looseCargo(world, pos, base.getId());
        if (MobileWorkshop.head(base.getId())) {
            if (MountedMachines.SAW.equals(base.getId()) && !MountedMachines.emptySaw(world, pos))
                return false;
            return MobileTool.at(world, pos) != null && BlockMotion.carryable(world, pos);
        }
        var block = KineticBlock.of(base);
        if (block != null) {
            return block.carried() && (!type.isState() || "Kinetic_Sail".equals(base.getId()) && Windmills.shaded(world, pos))
                && block.front(Blocks.rotation(world, x, y, z)).axis() == front.axis();
        }
        // The original cells stay put beneath the rotating displays. Inventories never need to be copied.
        return BlockMotion.carryable(world, pos);
    }

    long[] positions(long pivot) {
        long[] out = new long[size()];
        for (int i = 0; i < parts.length; i++) out[i] = parts[i].at(pivot);
        return out;
    }

    long[] sails(World world, long pivot) {
        var sails = new LongArrayList();
        for (var part : parts) {
            long pos = part.at(pivot);
            var type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            var block = KineticBlock.of(Blocks.withoutState(type));
            if (block != null && block.carried() || Windmills.wool(world, pos)) sails.add(pos);
        }
        return sails.toLongArray();
    }

    static boolean loaded(World world, long[] cells) {
        for (long pos : cells) {
            if (Blocks.sectionRef(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == null) return false;
        }
        return true;
    }

    private static boolean reserved(World world, long[] cells) {
        var networks = KineticNetworks.of(world);
        for (long pos : cells) {
            if (networks.isSwept(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))) return true;
        }
        return false;
    }

    /** Publish a complete frame only after rechecking the live group and all reserved space. */
    Status run(World world, long pivot, Direction front, Windmill mill) {
        if (this == INVALID || size() < Windmills.least() || mill.sailCount() < Windmills.least()) {
            return Status.CHANGED;
        }
        var rigs = FRAMES.computeIfAbsent(world, w -> new Long2ObjectOpenHashMap<>());
        var frame = rigs.get(pivot);
        var networks = KineticNetworks.of(world);
        if (frame == null) {
            if (size() > KineticSettings.current().movingBlocks()) return Status.CHANGED;
            for (var part : parts) if (!part.allowed(front)) return Status.CHANGED;
            long[] cells = positions(pivot);
            long[] sweep = networks.sweep(BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot), cells);
            if (!loaded(world, cells) || !loaded(world, sweep)) return Status.UNLOADED;
            if (reserved(world, cells) || reserved(world, sweep)) return Status.CHANGED;
            frame = new Frame(world, this, front, cells, sweep);
            rigs.put(pivot, frame);
        }
        if (frame.rotor != this || frame.axis != front) return Status.CHANGED;
        int x = BlockPos.x(pivot), y = BlockPos.y(pivot), z = BlockPos.z(pivot);
        if (world.getTick() >= frame.checkAt) {
            if (!loaded(world, frame.cells) || !loaded(world, frame.sweep)) return Status.UNLOADED;
            if (!mill.through && networks.inTheWay(frame.sweep).length != 0 || !frame.matches(world, pivot, mill)) return Status.CHANGED;
            if (frame.checkAt == 0) {
                long[] all = Arrays.copyOf(frame.sweep, frame.sweep.length + frame.cells.length);
                System.arraycopy(frame.cells, 0, all, frame.sweep.length, frame.cells.length);
                networks.reserveOrbit(pivot, all);
            }
            frame.checkAt = world.getTick() + Math.max(1, world.getTps() / 5);
        }
        double turns = networks.angleNow(x, y, z);
        double angle = (turns - mill.pickup) * Math.TAU;
        double stop = frame.docked ? frame.stop : frame.workshop == null ? Double.NaN : frame.workshop.alignment(angle);
        if (!frame.show(world, pivot, Double.isFinite(stop) ? stop : angle))
            return loaded(world, frame.cells) ? Status.CHANGED : Status.UNLOADED;
        if (Double.isFinite(stop)) {
            var mounted = frame;
            if (frame.workshop.dock(world, pivot, front, stop, () -> rigs.get(pivot) == mounted)) {
                frame.stop = stop;
                frame.docked = true;
                return Status.DOCKED;
            }
            if (frame.docked) {
                // A second source on the output shaft may have advanced it while the head was latched.
                mill.pickup = turns - stop / Math.TAU;
                mill.pickup -= Math.floor(mill.pickup);
                BlockEntities.markChanged(world, x, y, z);
                frame.docked = false;
            }
        }
        return Status.RUNNING;
    }

    static void keep(World world, long[] positions) {
        var rigs = FRAMES.get(world);
        if (rigs == null || rigs.isEmpty()) return;
        var loaded = new LongOpenHashSet(positions);
        for (long pivot : rigs.keySet().toLongArray()) {
            var mill = loaded.contains(pivot)
                ? Windmills.at(world, BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot)) : null;
            if (mill == null || !mill.isTurning() || rigs.get(pivot).rotor != mill.rotor) clear(world, pivot);
        }
    }

    @SuppressWarnings("deprecation")
    static void clear(World world, long pivot) {
        var rigs = FRAMES.get(world);
        var frame = rigs == null ? null : rigs.remove(pivot);
        if (frame == null) return;
        KineticNetworks.of(world).reserveOrbit(pivot, new long[0]);
        if (frame.workshop != null) frame.workshop.depart();
        frame.mask.restore(world);
        if (world.getEntityStore().getStore().isProcessing()) world.execute(() -> frame.remove(world));
        else frame.remove(world);
    }

    static List<Ref<EntityStore>> contacts(World world, long pivot) {
        var rigs = FRAMES.get(world);
        var frame = rigs == null ? null : rigs.get(pivot);
        return frame == null ? List.of() : frame.hull.entities(world);
    }

    static boolean docked(World world, long pivot) {
        var rigs = FRAMES.get(world);
        var frame = rigs == null ? null : rigs.get(pivot);
        return frame != null && frame.docked;
    }

    static boolean carries(World world, long source) {
        if (!KineticNetworks.of(world).isSwept(BlockPos.x(source), BlockPos.y(source), BlockPos.z(source))) return false;
        var rigs = FRAMES.get(world);
        if (rigs != null) for (var rig : rigs.values()) {
            for (long cell : rig.cells) if (cell == source) return true;
        }
        return false;
    }

    static int shown(World world, long pivot) {
        var rigs = FRAMES.get(world);
        var frame = rigs == null ? null : rigs.get(pivot);
        if (frame == null) return 0;
        int count = 0;
        for (var prop : frame.props) if (prop.live(world) != null) count++;
        return count;
    }

    @Nullable
    static Ref<EntityStore> at(World world, long pivot, long source) {
        var rigs = FRAMES.get(world);
        var frame = rigs == null ? null : rigs.get(pivot);
        if (frame != null) {
            for (int i = 0; i < frame.cells.length; i++) {
                if (frame.cells[i] == source) return frame.props[i].live(world);
            }
        }
        return null;
    }

    private static final class Frame {
        final WindmillRotor rotor;
        final Direction axis;
        final long[] cells;
        final long[] sweep;
        final BlockMasks.Frame mask;
        final BlockProp[] props;
        final MovingHull hull = new MovingHull();
        final String[] ids;
        final int[] turns;
        @Nullable final RotorWorkshop workshop;
        boolean docked;
        double stop;
        long checkAt;

        Frame(World world, WindmillRotor rotor, Direction axis, long[] cells, long[] sweep) {
            this.rotor = rotor;
            this.axis = axis;
            this.cells = cells;
            this.sweep = sweep;
            workshop = RotorWorkshop.create(world, cells);
            mask = new BlockMasks.Frame(cells, true);
            ids = new String[cells.length];
            turns = new int[cells.length];
            props = new BlockProp[cells.length];
            Arrays.setAll(props, i -> new BlockProp());
        }

        boolean matches(World world, long pivot, Windmill mill) {
            long hub = BlockPos.offset(pivot, axis);
            var members = withFixtures(world, rotor.sheet ? Windmills.sheet(world, pivot, axis) : Bonds.group(world, hub), null);
            if (members == null || members.length != cells.length) return false;
            var joined = new LongOpenHashSet(members);
            for (int i = 0; i < cells.length; i++) {
                long pos = cells[i];
                Part part = rotor.parts[i];
                if (rotor.sheet && Bonds.group(world, pos).length != 1) return false;
                if (!part.allowed(axis) || !joined.remove(pos) || !eligible(world, pos, axis)) return false;
            }
            return Arrays.equals(rotor.sails(world, pivot), mill.sails(BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot)));
        }

        boolean show(World world, long pivot, double angle) {
            double x = BlockPos.x(pivot) + .5, y = BlockPos.y(pivot) + .5, z = BlockPos.z(pivot) + .5;
            var rotation = switch (axis.axis()) {
                case 0 -> new Matrix3d().rotationX(angle);
                case 1 -> new Matrix3d().rotationY(angle);
                default -> new Matrix3d().rotationZ(angle);
            };
            for (int i = 0; i < cells.length; i++) {
                long pos = cells[i];
                int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
                var section = Blocks.section(world, bx, by, bz);
                var block = Blocks.type(world, bx, by, bz);
                Part part = rotor.parts[i];
                if (section == null || block == null || !part.sameBlock(block)
                    || section.getRotationIndex(bx, by, bz) != part.rotation) return false;
                if (MobileWorkshop.socket(part.id)) {
                    var state = MobileWorkshop.mountedAction(world, pos);
                    var extended = block.getBlockForState("Extending".equals(state) ? "Linked" : state);
                    if (extended != null) block = extended;
                }
                ids[i] = block.getId();
                turns[i] = part.rotation;
                var center = new Vector3d(part.x, part.y, part.z).mul(rotation).add(x, y, z);
                if (!props[i].move(world, block.getId(), part.rotation, center, axis.axis() == 1 ? angle : 0)) return false;
                if (axis.axis() != 1) {
                    var ref = props[i].live(world);
                    if (ref == null) return false;
                    var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                    if (pose == null) return false;
                    pose.setRotation(compose(rotation, RotationTuple.get(part.rotation)));
                }
            }
            if (!hull.show(world, pivot, cells, ids, turns, new Vector3d(x, y, z),
                    new Quaterniond().setFromNormalized(rotation), Map.of(), i -> props[i].live(world))) return false;
            mask.hide(world);
            if (workshop != null) workshop.turn(world, pivot, axis.axis(), angle,
                () -> FRAMES.get(world) != null && FRAMES.get(world).get(pivot) == this);
            return true;
        }

        void remove(World world) {
            hull.remove(world);
            for (var prop : props) prop.remove(world);
        }
    }

    /** Apply the shaft's turn outside the block's original yaw, pitch and roll.
     * At vertical pitch fold the roll into yaw to keep the model basis stable. */
    static Rotation3f compose(Matrix3d axis, RotationTuple block) {
        var m = new Matrix3d(axis).rotateYXZ(block.yaw().getRadians(), block.pitch().getRadians(), block.roll().getRadians());
        double plane = Math.hypot(m.m20, m.m22);
        double pitch = Math.atan2(-m.m21, plane);
        double yaw = plane < 1e-7 ? Math.atan2(-m.m02, m.m00) : Math.atan2(m.m20, m.m22);
        double roll = plane < 1e-7 ? 0 : Math.atan2(m.m01, m.m11);
        return new Rotation3f((float) pitch, (float) yaw, (float) roll);
    }
}
