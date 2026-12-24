package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.RotorWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import com.hytaleinfinite.kinetic.belt.CarriedBelt;
import com.hytaleinfinite.kinetic.motion.Chassis;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionGroup;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.AxialRotation.distance;

/** The bearing remembers a pattern of occupied cells. The actual blocks always stay in the world. */
final class BearingLoad {
    static final BearingLoad EMPTY = new BearingLoad(List.of());
    static final int MAX = BlockMotion.MAX_BLOCKS;
    static final int RADIUS = MAX - 1;
    static final int HEIGHT = MAX;
    private static final String GLUE = "Kinetic_Adhesive_Block";
    private static final String LINEAR = "Kinetic_Linear_Chassis";
    private final List<Piece> pieces;
    private final boolean hasControl;
    private final boolean hasSticker;
    private final boolean hasSpindle;
    final boolean workshop;

    // A nonzero group identifies pieces bonded together at attachment. It is local to this selection.
    /** The parent turns the axle around its spindle. Each platform keeps its offset from that axle. */
    private record Platform(long axle, int x, int z) {}

    private record Piece(int x, int y, int z, String block, int group, @Nullable Platform platform) {
        Piece(int x, int y, int z, String block, int group) { this(x, y, z, block, group, null); }

        long at(long pivot, int turn) {
            return at(AxialRotation.about(Direction.UP), pivot, turn);
        }

        long at(AxialRotation frame, long pivot, int turn) {
            long pos = orbit(frame, pivot, turn);
            return platform == null ? pos : frame.offset(pos, platform.x, 0, platform.z);
        }

        long orbit(AxialRotation frame, long pivot, int turn) {
            return switch (turn & 3) {
                case 1 -> frame.offset(pivot, z, y, -x);
                case 2 -> frame.offset(pivot, -x, y, -z);
                case 3 -> frame.offset(pivot, -z, y, x);
                default -> frame.offset(pivot, x, y, z);
            };
        }
    }

    private BearingLoad(List<Piece> pieces) {
        this.pieces = List.copyOf(pieces);
        workshop = pieces.stream().anyMatch(p -> MobileWorkshop.mounted(p.block));
        hasSpindle = pieces.stream().anyMatch(p -> CarriedBearing.spindle(p.block));
        hasSticker = pieces.stream().anyMatch(p -> LinearMotion.STICKER.equals(p.block));
        hasControl = pieces.stream().anyMatch(p -> LinearMotion.CONTROL.equals(p.block));
    }

    boolean paused(World world, long pivot, int index) {
        if (!hasControl) return false;
        long[] cells = new long[pieces.size()];
        var frame = AxialRotation.about(face(world, pivot));
        for (int i = 0; i < cells.length; i++) cells[i] = pieces.get(i).at(frame, pivot, index);
        return LinearMotion.paused(world, cells);
    }

    boolean carry(World world, long pivot, int index, java.util.function.LongPredicate include) {
        var frame = AxialRotation.about(face(world, pivot));
        for (Piece piece : pieces) {
            long cell = piece.at(frame, pivot, index);
            if (!piece.block.equals(block(world, cell)) || !include.test(cell)) return false;
        }
        return true;
    }

    int size() {
        return pieces.size();
    }

    String[] write() {
        return pieces.stream().map(p -> p.x + "," + p.y + "," + p.z + "," + p.block
            + (p.group == 0 ? "" : "," + p.group)).toArray(String[]::new);
    }

    /** Switching programs with a running deck treats its current cardinal pose as the closed door. */
    BearingLoad rebase(int turn) {
        if (turn == 0) {
            return this;
        }
        List<Piece> rotated = new ArrayList<>(size());
        for (Piece piece : pieces) {
            long offset = piece.at(0, turn);
            rotated.add(new Piece(BlockPos.x(offset), piece.y, BlockPos.z(offset), piece.block, piece.group));
        }
        return new BearingLoad(rotated);
    }

    /** Keep all offsets relative. Missing or malformed data must never select a new load. */
    static BearingLoad read(String[] data) {
        if (data == null || data.length < 1 || data.length > MAX) {
            return EMPTY;
        }
        List<Piece> pieces = new ArrayList<>(data.length);
        LongOpenHashSet seen = new LongOpenHashSet();
        for (String entry : data) {
            if (entry == null) {
                return EMPTY;
            }
            String[] values = entry.split(",", 5);
            if (values.length < 4 || values[3].isEmpty()) {
                return EMPTY;
            }
            try {
                int dx = Integer.parseInt(values[0]);
                int dy = Integer.parseInt(values[1]);
                int dz = Integer.parseInt(values[2]);
                int group = values.length == 5 ? Integer.parseInt(values[4]) : 0;
                if (group < 0 || group > MAX || !inside(dx, dy, dz) || !seen.add(BlockPos.pack(dx, dy, dz))) {
                    return EMPTY;
                }
                pieces.add(new Piece(dx, dy, dz, values[3], group));
            } catch (NumberFormatException bad) {
                return EMPTY;
            }
        }
        Piece first = pieces.getFirst();
        return first.x == 0 && first.z == 0 ? new BearingLoad(pieces) : EMPTY;
    }

    private static boolean inside(int dx, int dy, int dz) {
        return dy >= 1 && dy <= HEIGHT && dx >= -RADIUS && dx <= RADIUS && dz >= -RADIUS && dz <= RADIUS
            && dx * dx + dz * dz <= RADIUS * RADIUS;
    }

    /** Find the next flat hand on a clock spindle. Only a marked hub can bridge an air gap. */
    static int nextHand(Bearing owner, World world, long pivot, int start) {
        var frame = AxialRotation.about(face(world, pivot));
        int extent = Math.min(16, KineticSettings.current().bearingHeight());
        for (int height = start; height <= extent; height++) {
            long root = frame.offset(pivot, 0, height, 0);
            if (Blocks.type(world, BlockPos.x(root), BlockPos.y(root), BlockPos.z(root)) == null) break;
            String center = block(world, root);
            if (center == null) continue;
            if (height == 1 || Bearings.CHASSIS.equals(center) || GLUE.equals(center)) return height;
            long[] hand = Bonds.group(world, root);
            if (hand.length == 0) {
                owner.problem(world, root, "Check the clock hand's glue joints");
                return -1;
            }
            if (hand.length > 1) return height;
        }
        return 0;
    }

    /** The attached coordinates are always spindle-local. Chassis can also pick up bonded branches. */
    @Nullable
    static BearingLoad attach(Bearing owner, World world, long pivot, int height, boolean clock) {
        Direction axis = face(world, pivot);
        var frame = AxialRotation.about(axis);
        long root = frame.offset(pivot, 0, height, 0);
        String center = block(world, root);
        if (center == null) return reject(owner, world, root, "Attach a block to the spindle");
        ArrayDeque<Long> queue = new ArrayDeque<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        Long2IntOpenHashMap groups = new Long2IntOpenHashMap();
        int groupCount = 0;
        List<Piece> selected = new ArrayList<>();
        var settings = KineticSettings.current();
        long[] hubGroup = Bonds.group(world, root);
        boolean glued = hubGroup.length > 1;
        int extent = glued && !clock ? settings.gluedBearingReach() + 1 : settings.bearingHeight();
        int radius = glued && !clock ? settings.gluedBearingReach() : settings.bearingRadius();
        // A glued hub takes only the selected group and its fixtures. It needs no scan down the spindle.
        int[] radial = new int[glued ? 0 : extent + 1];
        for (int i = height; !glued && i <= (clock ? height : extent); i++) {
            long hub = frame.offset(pivot, 0, i, 0);
            if (Bearings.CHASSIS.equals(block(world, hub))) radial[i] = Chassis.get(world, hub, true).limit();
        }
        queue.add(root);
        while (!queue.isEmpty()) {
            long pos = queue.removeFirst();
            if (!seen.add(pos)) {
                continue;
            }
            int dx = distance(pivot, pos, frame.right());
            int dy = distance(pivot, pos, axis);
            int dz = distance(pivot, pos, frame.forward());
            String name = block(world, pos);
            if (name == null) return reject(owner, world, pos, "Missing attached block");
            if (clock && dy != height) return reject(owner, world, pos, "Keep each clock hand flat");
            if (dy < 1 || dy > extent) return reject(owner, world, pos, "Build within " + extent + " blocks in front of the spindle");
            if (!inside(dx, dy, dz) || dx * dx + dz * dz > radius * radius)
                return reject(owner, world, pos, "Outside turning radius of " + radius);
            if (selected.size() >= settings.movingBlocks())
                return reject(owner, world, pos, "Assembly exceeds " + settings.movingBlocks() + " blocks");
            if (Bearings.swinging(world, pos) || GantryDisplays.sceneryMoving(world, pos) || GantryDisplays.hidden(world, pos))
                return reject(owner, world, pos, "Already moving");
            if (!available(world, pos)) return reject(owner, world, pos,
                MobileWorkshop.cargo(name) ? "Storage attached or in use" : "Cannot move");
            if (!groups.containsKey(pos)) {
                long[] members = pos == root ? hubGroup : Bonds.group(world, pos);
                if (members.length == 0 || members.length > MAX)
                    return reject(owner, world, pos, "Check the glue joint and connected blocks");
                if (members.length > 1) {
                    int group = ++groupCount;
                    for (long member : members) {
                        groups.put(member, group);
                        if (member != pos) {
                            queue.addLast(member);
                        }
                    }
                }
            }
            selected.add(new Piece(dx, dy, dz, name, groups.get(pos)));
            if (!BlockMotion.collectFurniture(world, pos, name, queue::add))
                return reject(owner, world, pos, "Check every part of the furniture");
            if (!CarriedBelt.collect(world, pos, name, queue::add))
                return reject(owner, world, pos, "Include the complete belt and its shafts");
            if (LinearMotion.STICKER.equals(name)) continue; // Its cargo is picked at each departure.
            boolean exact = glued;
            Direction end = !exact && LINEAR.equals(name) ? face(world, pos) : null;
            if (end != null && (!clock || end.axis() != axis.axis())) {
                var setting = Chassis.get(world, pos, false);
                if (setting.faces().front()) row(world, pivot, pos, axis, end, setting.limit(), queue);
                if (setting.faces().back()) row(world, pivot, pos, axis, end.opposite(), setting.limit(), queue);
            }
            for (Direction d : Direction.ALL) {
                boolean axial = d.axis() == axis.axis();
                if (CarriedBearing.spindle(name) && face(world, pos) == d) continue;
                if (clock && axial || dy == 1 && d == axis.opposite()) {
                    continue;
                }
                long next = BlockPos.offset(pos, d);
                if (seen.contains(next)) {
                    continue;
                }
                var type = Blocks.type(world, BlockPos.x(next), BlockPos.y(next), BlockPos.z(next));
                if (type == null) return reject(owner, world, next, "Cannot check the adjoining block");
                if (BlockMotion.attachedTo(world, next, pos)) {
                    queue.addLast(next);
                    continue;
                }
                // An explicitly glued build brings its fixtures without annexing nearby walls.
                if (exact || Blocks.isClear(type)) continue;
                String adjacent = Blocks.withoutState(type).getId();
                if (LinearMotion.CONTACT.equals(adjacent) || LinearMotion.STICKER.equals(adjacent)) {
                    if (face(world, next) == d) queue.addLast(next);
                    continue;
                }
                boolean hub = Bearings.CHASSIS.equals(name);
                if (GLUE.equals(name) || GLUE.equals(adjacent)
                    || !axial && (hub || radial[dy] > 0 && inRadius(pivot, next, frame, radial[dy]))
                    || axial && hub && Bearings.CHASSIS.equals(adjacent)
                    || LINEAR.equals(adjacent) && joinsLinear(world, next, d, end)) {
                    queue.addLast(next);
                }
            }
        }
        return new BearingLoad(selected);
    }

    @Nullable
    long[] cells(World world, long pivot, Direction axis, int turn) {
        var frame = AxialRotation.about(axis);
        var result = new long[size()];
        for (int i = 0; i < result.length; i++) {
            var piece = pieces.get(i);
            result[i] = piece.at(frame, pivot, turn);
            if (!piece.block.equals(block(world, result[i]))) return null;
        }
        return result;
    }

    long cell(long pivot, Direction axis, int index) {
        return pieces.get(index).at(AxialRotation.about(axis), pivot, 0);
    }

    @Nullable private static BearingLoad reject(Bearing owner, World world, long pos, String reason) {
        owner.problem(world, pos, reason);
        return null;
    }

    private static void row(World world, long pivot, long pos, Direction axis, Direction toward, int reach, ArrayDeque<Long> queue) {
        for (int i = 0; i < reach; i++) {
            pos = BlockPos.offset(pos, toward);
            if (distance(pivot, pos, axis) <= 0 || block(world, pos) == null) break;
            queue.addLast(pos);
            if (MobileWorkshop.head(block(world, pos)) || LinearMotion.CONTACT.equals(block(world, pos))
                    || LinearMotion.STICKER.equals(block(world, pos))) break;
        }
    }

    private static boolean inRadius(long pivot, long pos, AxialRotation frame, int radius) {
        int x = distance(pivot, pos, frame.right()), z = distance(pivot, pos, frame.forward());
        return x * x + z * z <= radius * radius;
    }

    private static boolean joinsLinear(World world, long next, Direction side, @Nullable Direction end) {
        Direction axle = face(world, next);
        var faces = Chassis.get(world, next, false).faces();
        return axle == side.opposite() && faces.front() || axle == side && faces.back()
            || end != null && end.axis() == axle.axis() && side.axis() != axle.axis();
    }

    @Nullable
    private static String block(World world, long pos) {
        var type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (type != null) {
            String id = Blocks.withoutState(type).getId();
            if (LinearMotion.CONTROL.equals(id) || LinearMotion.CONTACT.equals(id) || LinearMotion.STICKER.equals(id)
                    || MobileWorkshop.mounted(id) || BlockMotion.registered(id)) return id;
        }
        return type == null || Blocks.isClear(type) && !BlockMotion.fixture(type) ? null : type.getId();
    }

    static Direction face(World world, long pos) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Direction.of(Blocks.rotate(rotation, 0, 1, 0));
    }

    /** A moving carriage still owns its solid source cells while scenery is in flight. */
    private static boolean available(World world, long pos) {
        if (GantryDisplays.sceneryMoving(world, pos) || GantryDisplays.hidden(world, pos)) return false;
        String name = block(world, pos);
        if (name == null) return false;
        return MobileWorkshop.cargo(name) ? MotionGroup.looseCargo(world, pos, name) : BlockMotion.carryable(world, pos);
    }

    private static boolean docked(World world, long from, Map<Long, Long> moves) {
        for (Direction d : Direction.ALL) {
            long pos = BlockPos.offset(from, d);
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var type = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (type != null && LinearMotion.STICKER.equals(type.getId()) && !moves.containsKey(pos)
                    && face(world, pos) == d.opposite()) {
                var dock = LinearDrive.at(world, x, y, z);
                if (dock == null || dock.gripping()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Keep loose cargo out of the permanently saved deck. Each arm takes a fresh grip at a
     * physical landing, with the same bounds and whole glue joints as the original assembly. */
    Turn plan(World world, long pivot, int index, int step, boolean clock) {
        var loaded = hasSticker ? loaded(world, pivot, index, clock) : this;
        if (loaded != null && loaded.hasSpindle) loaded = loaded.platforms(world, pivot, index);
        if (loaded != null) return loaded.new Turn(world, pivot, index, step);
        var blocked = new Turn(world, pivot, index, step);
        blocked.valid = false;
        return blocked;
    }

    /** An attached parallel spindle carries its own stationary platform. Read the selection afresh
     * at a real landing, preserving its own glue groups without merging them into the wheel. */
    @Nullable private BearingLoad platforms(World world, long pivot, int index) {
        var frame = AxialRotation.about(face(world, pivot));
        var current = new ArrayList<>(pieces);
        var members = new LongOpenHashSet();
        int group = 0;
        for (Piece piece : pieces) {
            members.add(piece.at(frame, pivot, index));
            group = Math.max(group, piece.group);
        }
        var settings = KineticSettings.current();
        boolean glued = !pieces.isEmpty() && pieces.getFirst().group != 0;
        int radius = glued ? settings.gluedBearingReach() : settings.bearingRadius();
        int height = glued ? radius + 1 : settings.bearingHeight();
        for (Piece mount : pieces) {
            if (!CarriedBearing.spindle(mount.block)) continue;
            long axle = mount.at(frame, pivot, index);
            var bearing = CarriedBearing.at(world, axle);
            if (bearing == null) return null;
            if (!bearing.attached()) continue;
            if (face(world, axle).axis() != frame.axis().axis() || bearing.door()
                    || current.size() + bearing.size() > settings.movingBlocks()) return null;
            var cells = new it.unimi.dsi.fastutil.longs.LongArrayList();
            if (!bearing.carry(world, axle, cells::add)) return null;
            var joints = new Long2IntOpenHashMap();
            for (long pos : cells) {
                int x = distance(axle, pos, frame.right());
                int y = distance(pivot, pos, frame.axis());
                int z = distance(axle, pos, frame.forward());
                var name = block(world, pos);
                if (name == null || !members.add(pos) || !available(world, pos)
                        || y > height || y < 1 || CarriedBearing.spindle(name)
                        || Math.hypot(mount.x, mount.z) + Math.hypot(x, z) > radius) return null;
                if (!joints.containsKey(pos)) {
                    long[] bond = Bonds.group(world, pos);
                    if (bond.length == 0 || bond.length > cells.size()) return null;
                    int joint = bond.length > 1 ? ++group : 0;
                    if (joint > MAX) return null;
                    for (long member : bond) joints.put(member, joint);
                }
                current.add(new Piece(mount.x, y, mount.z, name, joints.get(pos), new Platform(axle, x, z)));
            }
        }
        return current.size() == size() ? this : new BearingLoad(current);
    }

    @Nullable
    private BearingLoad loaded(World world, long pivot, int index, boolean clock) {
        var frame = AxialRotation.about(face(world, pivot));
        var members = new LongOpenHashSet();
        var current = new ArrayList<>(rebase(index).pieces);
        int group = 0;
        for (Piece piece : current) {
            members.add(piece.at(frame, pivot, 0));
            group = Math.max(group, piece.group);
        }
        var settings = KineticSettings.current();
        boolean glued = !clock && !pieces.isEmpty() && pieces.getFirst().group != 0;
        int radius = glued ? settings.gluedBearingReach() : settings.bearingRadius();
        int height = glued ? radius + 1 : settings.bearingHeight();
        for (int i = 0; i < current.size(); i++) {
            Piece piece = current.get(i);
            if (!LinearMotion.STICKER.equals(piece.block)) continue;
            long pad = piece.at(frame, pivot, 0);
            var drive = LinearDrive.at(world, BlockPos.x(pad), BlockPos.y(pad), BlockPos.z(pad));
            if (drive == null || !drive.gripping()) continue;
            long cargo = BlockPos.offset(pad, face(world, pad));
            if (members.contains(cargo) || BlockMotion.path(world, cargo)) continue;
            var bonded = Bonds.group(world, cargo);
            if (bonded.length == 0 || bonded.length + current.size() > settings.movingBlocks()) return null;
            int joint = bonded.length > 1 ? ++group : 0;
            if (joint > MAX) return null;
            for (long pos : bonded) {
                int x = distance(pivot, pos, frame.right());
                int y = distance(pivot, pos, frame.axis());
                int z = distance(pivot, pos, frame.forward());
                var name = block(world, pos);
                if (name == null || !members.add(pos) || !inside(x, y, z) || clock && y != piece.y
                        || y > height || x * x + z * z > radius * radius
                        || !available(world, pos)) return null;
                current.add(new Piece(x, y, z, name, joint));
            }
        }
        return current.size() == size() ? this : new BearingLoad(current).rebase(-index);
    }

    enum Result { CLEAR, MOVED, BLOCKED, EDITED, WORKING }

    /** A world-free plan, used for both the drive's preview and the final atomic block write. */
    final class Turn {
        private final long pivot;
        private final AxialRotation frame;
        private final int step;
        private final long[] from = new long[size()];
        private final long[] to = new long[size()];
        private final int[] rotations = new int[size()];
        private final String[] ids = new String[size()];
        private final Map<Long, Long> moves = HashMap.newHashMap(size());
        private final Map<Long, Long> platforms = hasSpindle ? new HashMap<>() : Map.of();
        private final LongOpenHashSet swept = new LongOpenHashSet();
        private final LongOpenHashSet landings = new LongOpenHashSet();
        private final LongOpenHashSet gripping = hasSticker ? new LongOpenHashSet() : null;
        private boolean valid;
        @Nullable private RotorWorkshop rotor;
        private long nextCheck;

        Turn(World world, long pivot, int index, int step) {
            this.pivot = pivot;
            frame = AxialRotation.about(face(world, pivot));
            this.step = step;
            for (int i = 0; i < size(); i++) {
                Piece piece = pieces.get(i);
                long cell = piece.at(frame, pivot, index);
                from[i] = cell;
                to[i] = piece.at(frame, pivot, index + step);
                if (!insideFrame(cell) || !insideFrame(to[i])) {
                    return; // An offset crossed a signed packed-coordinate boundary.
                }
                if (Blocks.sectionRef(world, BlockPos.x(to[i]), BlockPos.y(to[i]), BlockPos.z(to[i])) == null) return;
                var facing = Blocks.rotation(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                if (facing == null) return;
                rotations[i] = facing.index();
                ids[i] = piece.block;
                long clearance = cell;
                if (LinearMotion.STICKER.equals(piece.block)) {
                    var pad = LinearDrive.at(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                    if (pad == null) return;
                    if (pad.gripping()) gripping.add(cell);
                    else clearance = BlockPos.offset(cell, face(world, cell));
                }
                if (piece.platform != null) platforms.put(cell, piece.platform.axle);
                if (moves.put(cell, to[i]) != null || !landings.add(to[i])) return;
                // A negative arc traverses the positive arc from its other end.
                long start = piece.orbit(AxialRotation.about(Direction.UP), 0, step > 0 ? index : index + step);
                for (long offset : arc(BlockPos.x(start), BlockPos.z(start))) {
                    int dx = BlockPos.x(offset), dz = BlockPos.z(offset);
                    if (piece.platform != null) {
                        dx += piece.platform.x;
                        dz += piece.platform.z;
                    }
                    long at = frame.offset(pivot, dx, piece.y, dz);
                    if (distance(pivot, at, frame.right()) != dx || distance(pivot, at, frame.forward()) != dz
                        || distance(pivot, at, frame.axis()) != piece.y) {
                        return;
                    }
                    // A released pad retracts from its working face. Its full-cube sweep
                    // would otherwise catch the corner of the parcel it just put down.
                    if (at != clearance || at == cell || at == to[i]) swept.add(at);
                }
            }
            if (workshop) rotor = RotorWorkshop.create(world, from);
            valid = true;
        }

        private boolean insideFrame(long pos) {
            return inside(distance(pivot, pos, frame.right()), distance(pivot, pos, frame.axis()),
                distance(pivot, pos, frame.forward()));
        }

        boolean show(World world, long view, double turns) {
            return valid && DoorDisplays.show(world, view, from, ids, rotations, turns, frame.axis(), platforms);
        }

        int direction() {
            return step;
        }

        long[] cells() {
            return from;
        }

        /** Check the entire connected component once per group, including formerly loose pieces. */
        private Result bindings(World world) {
            Long2IntOpenHashMap groups = new Long2IntOpenHashMap();
            int[] count = new int[MAX + 1];
            for (int i = 0; i < size(); i++) {
                int group = pieces.get(i).group;
                groups.put(from[i], group);
                count[group]++;
            }
            for (int i = 0; i < size(); i++) {
                int group = pieces.get(i).group;
                if (group != 0 && count[group] == 0) {
                    continue;
                }
                long[] members = Bonds.group(world, from[i]);
                if (members.length == 0) {
                    return blocked(world, from[i], "Check the glue joint");
                }
                if (members.length != (group == 0 ? 1 : count[group]) || group != 0 && members.length == 1) {
                    return Result.EDITED;
                }
                for (long member : members) {
                    if (!moves.containsKey(member) || groups.get(member) != group) {
                        return Result.EDITED;
                    }
                }
                count[group] = 0;
            }
            return Result.CLEAR;
        }

        private Result blocked(World world, long at, String reason) {
            var bearing = Bearing.at(world, BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot));
            if (bearing != null) bearing.problem(world, at, reason);
            return Result.BLOCKED;
        }

        /** A full sweep before starting and before landing. Never remove a rider's floor. */
        private Result check(World world, LongOpenHashSet touched, boolean service) {
            for (int i = 0; i < size(); i++) {
                long cell = from[i];
                long behind = BlockPos.offset(cell, frame.axis().opposite());
                if (LinearMotion.STICKER.equals(ids[i])) {
                    var pad = LinearDrive.at(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                    if (pad == null || pad.gripping() != gripping.contains(cell)) return blocked(world, cell, "Sticker changed");
                    long cargo = BlockPos.offset(cell, face(world, cell));
                    if (pad.gripping() && !moves.containsKey(cargo) && !BlockMotion.path(world, cargo)) return blocked(world, cargo, "Sticker cannot take this load");
                }
                if (platforms.containsKey(cell)) {
                    long axle = platforms.get(cell);
                    var child = CarriedBearing.at(world, axle);
                    if (child == null || !child.attached()) return Result.EDITED;
                }
                if (docked(world, cell, moves) || !available(world, cell)
                    || cell != to[i] && !moves.containsKey(behind) && Bearing.at(world, BlockPos.x(behind), BlockPos.y(behind), BlockPos.z(behind)) != null) {
                    return blocked(world, cell, "Load occupied, in use or attached to another drive");
                }
            }
            Result bonds = bindings(world);
            if (bonds != Result.CLEAR) {
                return bonds;
            }
            // The head may need to cut a target on the edge of this very arc.
            // Never spin until the real work, docking and full sweep have all succeeded.
            if (service && workshop) {
                var visit = WorkshopStep.rotary(world, from, touched, pivot, frame.axis(), step);
                if (!visit.ready()) {
                    touched.addAll(swept);
                    return visit.blocked() ? blocked(world, pivot, visit.status()) : Result.WORKING;
                }
            }
            var networks = KineticNetworks.of(world);
            var bearing = Bearing.at(world, BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot));
            boolean through = bearing != null && bearing.throughTerrain();
            var riders = BlockMotion.clearance(world, moves, frame.axis(), step, platforms, swept);
            if (riders == null) return blocked(world, pivot, "No safe path for riders or bystanders");
            if (frame.axis().dy == 0) for (long cell : from) {
                if (platforms.containsKey(cell)) continue;
                long above = BlockPos.offset(cell, Direction.UP);
                if (!moves.containsKey(above) && riders.occupied(above))
                    return blocked(world, above, "No safe floor for this passenger");
            }
            for (long cell : swept) {
                // The intermediate arc is visual. Keep real landing cells, riders, other
                // rotors and unloaded sections protected in either clearance mode.
                boolean transit = through && !landings.contains(cell);
                if (networks.isSwept(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell))
                    || transit && Blocks.section(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) == null
                    || (moves.containsKey(cell) || transit
                        ? riders.occupied(cell) : !riders.path(cell))) {
                    return blocked(world, cell, "Turning arc obstructed");
                }
            }
            return Result.CLEAR;
        }

        Result advance(World world, LongOpenHashSet touched, boolean commit) {
            return advance(world, touched, commit, null, false, 0, 0);
        }

        Result advance(World world, LongOpenHashSet touched, boolean commit, @Nullable Turn landed, boolean service,
                       double start, double end) {
            if (!valid) return blocked(world, pivot, "Check connected spindles, stickers and reach");
            for (int i = 0; i < size(); i++) {
                long cell = from[i];
                var section = Blocks.section(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                if (section == null) return blocked(world, cell, "Section unloaded");
                if (!ids[i].equals(block(world, cell))
                    || rotations[i] != section.getRotationIndex(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell))) {
                    return Result.EDITED;
                }
            }
            for (long cell : swept) {
                if (touched.contains(cell) && (landed == null || !landed.swept.contains(cell))) {
                    return blocked(world, cell, "Turning arcs overlap");
                }
            }
            // A large leaf can cross hundreds of cells. Bound the spatial queries during preview.
            if (commit || service && workshop || world.getTick() >= nextCheck) {
                Result ready = check(world, touched, service);
                if (ready != Result.CLEAR) {
                    return ready;
                }
                nextCheck = world.getTick() + Math.max(1, world.getTps() / 5);
            }
            if (rotor != null && start != end) {
                var bearing = Bearing.at(world, BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot));
                if (bearing == null || !bearing.attached()) return Result.EDITED;
                var protectedCells = new LongOpenHashSet(landings);
                protectedCells.addAll(touched);
                rotor.bearing(world, pivot, frame.axis(), start, end, platforms, protectedCells,
                    () -> bearing.attached() && Bearing.at(world, BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot)) == bearing);
                if (!bearing.attached()) return Result.EDITED;
            }
            if (commit) {
                boolean moved = workshop ? MobileWorkshop.rotate(world, from, moves, frame.axis(), step, platforms, swept)
                    : BlockMotion.carry(world, moves, frame.axis(), step, platforms, swept);
                if (!moved) return blocked(world, pivot, "Cannot place the rotating load");
                Bonds.relocate(world, from, to);
                DoorDisplays.landed(world, pivot, from, to);
            }
            touched.addAll(swept);
            return commit ? Result.MOVED : Result.CLEAR;
        }
    }

    // Only finite local offsets are cached. No references to a world or a block survive a tick here.
    private static final Map<Long, long[]> SWEEPS = new ConcurrentHashMap<>();

    private static long[] arc(int x, int z) {
        // A long arm may have thousands of distinct radii. Keep its large arcs local to this turn.
        if (x * x + z * z > 64 * 64) return sweep(x, z);
        return SWEEPS.computeIfAbsent(BlockPos.pack(x, 0, z), key -> sweep(x, z));
    }

    /** Test rotated unit footprints against nearby cells on all four separating axes. */
    private static long[] sweep(int x, int z) {
        LongOpenHashSet cells = new LongOpenHashSet();
        double reach = Math.hypot(x, z) + Math.sqrt(.5);
        int samples = (int) Math.ceil(32 * reach);
        double slice = (Math.PI / 2) / samples;
        // The furthest corner can travel at most this distance from each sampled midpoint.
        double margin = reach * slice / 2;
        for (int i = 0; i < samples; i++) {
            double angle = (i + .5) * slice;
            double c = Math.cos(angle), s = Math.sin(angle);
            double cx = x * c + z * s, cz = z * c - x * s;
            double extent = (1 + c + s) / 2 + margin;
            for (int u = (int) Math.ceil(cx - extent); u <= cx + extent; u++) {
                for (int v = (int) Math.ceil(cz - extent); v <= cz + extent; v++) {
                    double a = u - cx, b = v - cz;
                    if (Math.abs(a * c - b * s) <= extent && Math.abs(a * s + b * c) <= extent) {
                        cells.add(BlockPos.pack(u, 0, v));
                    }
                }
            }
        }
        return cells.toLongArray();
    }
}
