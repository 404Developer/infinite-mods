package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.bearing.CarriedBearing;
import com.hytaleinfinite.kinetic.belt.CarriedBelt;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** A bounded flood of actual attachments. Ordinary touching faces alone never glue a whole wall together. */
public final class MotionGroup {
    private static final int PUSH = 16;
    private static final long[] NONE = new long[0];

    private final World world;
    private final long[] excluded;
    private boolean workshop;
    private boolean hoist;
    private boolean carriesHolds;
    private boolean hasTool;
    private LongSet clamps;
    private LongSet previous;
    private final LongLinkedOpenHashSet blocks = new LongLinkedOpenHashSet();
    private final LongArrayFIFOQueue pending = new LongArrayFIFOQueue();

    private MotionGroup(World world, long... excluded) {
        this.world = world;
        this.excluded = excluded;
    }

    /** The root and everything attached to it, or an empty array if any part cannot travel safely. */
    public static long[] discover(World world, long root, long... excluded) {
        MotionGroup group = new MotionGroup(world, excluded);
        return group.add(root) ? group.collect() : NONE;
    }

    /** Only this carriage can continue its masked load. Both kinds can carry fitted boxes. */
    static long[] carriage(World world, long car, long shaft, boolean workshop, @Nullable long[] previous) {
        MotionGroup group = new MotionGroup(world, shaft);
        group.carriesHolds = true;
        group.workshop = workshop;
        group.previous = previous == null ? null : new LongOpenHashSet(previous);
        if (!group.add(car)) return NONE;
        if (!workshop && group.blocks.size() > 1) {
            for (long part : group.blocks) {
                if (MobileWorkshop.CAR.equals(id(world, part))) {
                    group.workshop = true;
                    break;
                }
            }
        }
        return group.collect();
    }

    /** Only a piston pushing outward can pick up an unconnected row. A wing hitting terrain stops the whole load. */
    static long[] stroke(World world, long root, Direction direction, boolean pushing, @Nullable StrokeLoad previous) {
        MotionGroup group = new MotionGroup(world, BlockPos.offset(root, direction.opposite()));
        group.carriesHolds = true;
        group.hoist = !pushing && direction == Direction.DOWN && switch (id(world, group.excluded[0])) {
            case PULLEY, HOOK -> true;
            default -> false;
        };
        if (previous != null) {
            group.previous = previous.members();
        } else {
            // A parked arm still covers its real hardware. Only continue the rig rooted at
            // this attachment, never a neighbouring carriage or one of its masked wings.
            String name = id(world, root);
            if (!CARRIAGE.equals(name) && !MobileWorkshop.CAR.equals(name)) {
                long[] parked = GantryDisplays.parkedLoad(world, root);
                if (parked != null) group.previous = new LongOpenHashSet(parked);
            }
        }
        if (!group.add(root)) return NONE;
        long[] attached = group.collect();
        // A drill bit, even directly in line with the piston, must see its target as terrain.
        // Only the assembly attached to the nose may run jobs. A separate loose tool is a stop.
        if (!pushing || attached.length == 0 || group.hasTool) return attached;
        long pos = root;
        for (int i = 0; i < PUSH; i++) {
            if (!group.add(pos)) {
                return NONE;
            }
            // A long glued beam is one pickup. The push limit still bounds the loose row ahead.
            do {
                pos = BlockPos.offset(pos, direction);
            } while (group.blocks.contains(pos));
            if (empty(world, pos) || BlockMotion.path(world, pos)) {
                if (i == 0) return attached;
                long[] row = group.collect();
                return group.hasTool ? NONE : row;
            }
        }
        AssemblyIssue.fail(world, pos, "Loose push limit " + PUSH);
        return NONE;
    }

    private boolean excluded(long pos) {
        for (long skip : excluded) {
            if (pos == skip) {
                return true;
            }
        }
        return false;
    }

    static boolean glued(World world, long pos) {
        return Bonds.group(world, pos).length > 1;
    }

    /** Visit each glued component once. Every member can itself carry a chassis, pad or tool. */
    private boolean add(long pos) {
        if (blocks.contains(pos)) {
            return true;
        }
        // Keep the actual mount first, even when glue was applied from the far end.
        if (!include(pos)) {
            return false;
        }
        for (long member : Bonds.group(world, pos)) {
            if (member != pos && !include(member)) {
                return false;
            }
        }
        return true;
    }

    /** A hold uses its own transactional move, with the same attachment checks on every carrier. */
    public static boolean looseCargo(World world, long pos, String name) {
        MobileHold hold = MobileHold.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return hold != null && hold.tank() == MobileWorkshop.TANK.equals(name) && PistonRack.loose(world, pos);
    }

    private boolean include(long pos) {
        if (blocks.contains(pos)) return true;
        if (excluded(pos)) return AssemblyIssue.fail(world, pos, "Attached to the drive");
        int limit = KineticSettings.current().movingBlocks();
        if (blocks.size() >= limit) return AssemblyIssue.fail(world, pos, "Block limit " + limit);
        String name = id(world, pos);
        if (MountedMachines.SAW.equals(name) && !MountedMachines.emptySaw(world, pos))
            return AssemblyIssue.fail(world, pos, "Empty the saw table");
        if (CONTROL.equals(name) && MotionControl.fixed(world, pos))
            return AssemblyIssue.fail(world, pos, "Fixed control panel");
        if (carriesHolds && MobileWorkshop.cargo(name)) {
            if (!looseCargo(world, pos, name)) return AssemblyIssue.fail(world, pos, "Storage attached or in use");
        } else if (!(carriesHolds ? BlockMotion.carryable(world, pos) : BlockMotion.movable(world, pos))) {
            return AssemblyIssue.fail(world, pos, "Cannot move");
        }
        // Another drive can tick before this carriage has renewed its claims. Ordinary scenery
        // has a viewer mask only, so checking the hardware's Sliding state alone would miss it.
        if (previous == null || !previous.contains(pos)) {
            String state = Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            boolean section = isPart(name) || POLE.equals(name);
            if (!section && GantryDisplays.MASKS.contains(state) || GantryDisplays.sceneryMoving(world, pos)
                    || Bearings.swinging(world, pos)) {
                return AssemblyIssue.fail(world, pos, "Already moving");
            }
        }
        blocks.add(pos);
        hasTool |= MobileWorkshop.worker(name);
        pending.enqueue(pos);
        return true;
    }

    private long[] collect() {
        while (!pending.isEmpty()) {
            long pos = pending.dequeueLong();
            String name = id(world, pos);
            if (carriesHolds && !BlockMotion.collectFurniture(world, pos, name, this::add)) return NONE;
            if (carriesHolds && !CarriedBelt.collect(world, pos, name, this::add)) return NONE;
            if (carriesHolds && CarriedBearing.spindle(name) && !CarriedBearing.collect(world, pos, this::add)) return NONE;
            if (carriesHolds && isActuator(name) && !NestedDrive.collect(world, pos, name, this::add)) return NONE;
            boolean chassis = CHASSIS.equals(name);
            boolean radial = RADIAL.equals(name);
            Direction forward = MountedMachines.HARVESTER.equals(name) ? MobileWorkshop.face(world, pos) : facing(world, pos);
            if (STICKER.equals(name)) {
                var sticker = LinearDrive.at(world, pos);
                if (sticker == null) {
                    AssemblyIssue.fail(world, pos, "Sticker unavailable");
                    return NONE;
                }
                long cargo = BlockPos.offset(pos, forward);
                if (sticker.held && !empty(world, cargo) && !BlockMotion.path(world, cargo) && !add(cargo)) return NONE;
            }
            if (chassis) {
                var setting = Chassis.get(world, pos, false);
                if (setting.faces().front() && !row(pos, forward, setting.limit())
                        || setting.faces().back() && !row(pos, forward.opposite(), setting.limit())) return NONE;
            }
            if (radial && !disc(pos, forward, Chassis.get(world, pos, true).limit())) return NONE;
            for (Direction side : Direction.ALL) {
                long near = BlockPos.offset(pos, side);
                if (excluded(near) || blocks.contains(near)) {
                    continue;
                }
                String neighbour = id(world, near);
                if (neighbour.isEmpty()) {
                    AssemblyIssue.fail(world, near, "Section unloaded");
                    return NONE;
                }
                if (BlockType.EMPTY_KEY.equals(neighbour)) {
                    continue;
                }
                if (hoist && side == Direction.UP && (HOOK.equals(neighbour) || PULLEY.equals(neighbour))) continue;
                if (carriesHolds && BlockMotion.attachedTo(world, near, pos)) {
                    if (!add(near)) return NONE;
                    continue;
                }
                if (CONTACT.equals(neighbour)) {
                    // Only its backing can carry it. Never pick up a facing partner at a stop.
                    if (carriesHolds && facing(world, near) == side && !add(near)) return NONE;
                    continue;
                }
                if (CONTROL.equals(neighbour)) {
                    // Only the mounting face travels. A drive panel beside a passing load stays put.
                    if (facing(world, near) == side && !add(near)) return NONE;
                    continue;
                }
                if (STICKER.equals(neighbour)) {
                    Direction normal = facing(world, near);
                    if (carriesHolds && normal == side && !add(near)) return NONE;
                    if (normal == side.opposite()) {
                        LinearDrive pad = LinearDrive.at(world, near);
                        if (pad == null || pad.held) {
                            // The cargo may be visited before the frame carrying this pad.
                            if (clamps == null) clamps = new LongOpenHashSet();
                            clamps.add(near);
                        }
                    }
                    continue;
                }
                // Take the complete nested screw, including every saddle riding on it.
                // Its own power comes through the outer carriage once that screw is braked.
                boolean nested = carriesHolds && GANTRY.equals(name) && (side.axis() == forward.axis()
                    ? Gantry.shaft(world, near, forward) : Gantry.rides(world, near, side));
                boolean joins = nested || ADHESIVE.equals(name) || ADHESIVE.equals(neighbour)
                    || RADIAL.equals(neighbour) && side.axis() != facing(world, near).axis()
                    || (CARRIAGE.equals(name) || MobileWorkshop.CAR.equals(name)) && forward == side
                    || workshop && MobileWorkshop.mounted(name) && MobileWorkshop.mounted(neighbour)
                        && (!MobileWorkshop.head(name) || forward != side)
                        && (!MobileWorkshop.head(neighbour) || MobileWorkshop.face(world, near) != side.opposite())
                        && !anotherCarriage(near);
                if (CHASSIS.equals(neighbour)) {
                    Direction axle = facing(world, near);
                    var faces = Chassis.get(world, near, false).faces();
                    joins |= axle == side.opposite() && faces.front() || axle == side && faces.back()
                        || chassis && axle.axis() == forward.axis() && side.axis() != axle.axis();
                }
                if (joins && !add(near)) {
                    return NONE;
                }
            }
        }
        if (clamps != null) for (long pad : clamps) {
            if (blocks.contains(pad)) continue;
            AssemblyIssue.fail(world, pad, "Locked by sticker");
            return NONE;
        }
        return blocks.toLongArray();
    }

    /** Side-by-side tools on independent cars can meet at a stop. Only an explicit bond joins their frames. */
    private boolean anotherCarriage(long pos) {
        for (Direction side : Direction.ALL) {
            long mount = BlockPos.offset(pos, side);
            if (mount != blocks.firstLong() && Gantry.rides(world, mount, side.opposite())) return true;
        }
        return false;
    }

    /** A radial chassis picks up connected cells in its own plane, out to its selected radius. */
    private boolean disc(long hub, Direction normal, int radius) {
        var queue = new LongArrayFIFOQueue();
        var visited = new LongOpenHashSet();
        queue.enqueue(hub);
        visited.add(hub);
        while (!queue.isEmpty()) {
            long current = queue.dequeueLong();
            for (Direction side : Direction.ALL) {
                if (side.axis() == normal.axis()) continue;
                long next = BlockPos.offset(current, side);
                if (excluded(next) || !visited.add(next)) continue;
                int x = BlockPos.x(next) - BlockPos.x(hub), y = BlockPos.y(next) - BlockPos.y(hub);
                int z = BlockPos.z(next) - BlockPos.z(hub);
                if (x * x + y * y + z * z > radius * radius || empty(world, next)) continue;
                String name = id(world, next);
                if (STICKER.equals(name) || CONTACT.equals(name) || BlockMotion.path(world, next)) continue;
                if (!add(next)) return false;
                if (!MobileWorkshop.head(name)) queue.enqueue(next);
            }
        }
        return true;
    }

    private boolean row(long pos, Direction forward, int reach) {
        for (int i = 0; i < reach; i++) {
            pos = BlockPos.offset(pos, forward);
            if (excluded(pos) || empty(world, pos) || BlockMotion.path(world, pos)) {
                break;
            }
            if (!add(pos)) {
                return false;
            }
            // A drill caps its mounting row. The rock touching its tip is a job, never cargo.
            String name = id(world, pos);
            if (CONTACT.equals(name) || STICKER.equals(name) || MobileWorkshop.head(name) || workshop && MobileWorkshop.cargo(name)) {
                break;
            }
        }
        return true;
    }

    static boolean tools(World world, long[] cells) {
        for (long pos : cells) {
            if (MobileWorkshop.worker(id(world, pos))) return true;
        }
        return false;
    }

    /** Reject competing carriers before any timed action, pickup or inventory transfer. */
    static boolean singleCarrier(World world, long[] load, long mount, LongSet tips) {
        return supportedOnlyBy(world, load, mount, tips, LongSet.of());
    }

    static boolean supportedOnlyBy(World world, long[] load, long mount, LongSet tips, LongSet partners) {
        for (long pos : load) {
            String name = id(world, pos);
            if ((CARRIAGE.equals(name) || MobileWorkshop.CAR.equals(name)) && pos != mount && !partners.contains(pos)) return false;
            for (Direction side : Direction.ALL) {
                long near = BlockPos.offset(pos, side);
                if (near == mount || tips.contains(near) || partners.contains(near)) continue;
                String other = id(world, near);
                if (other.isEmpty()) return false;
                if (isActuator(other) && travel(world, near, other) == side.opposite()) return false;
                if ((HEAD.equals(other) || STICKY_HEAD.equals(other) || HOOK.equals(other)
                        || CARRIAGE.equals(other) || MobileWorkshop.CAR.equals(other))
                        && facing(world, near) == side.opposite()) return false;
            }
        }
        return true;
    }

    /** Check the wings before moving the rack or retreating the supporting hooks. */
    static boolean canMove(World world, long[] payload, Direction way, long tip, LongSet claimed) {
        return canMove(world, payload, way, tip, claimed, LongSet.of());
    }

    static boolean canMove(World world, long[] payload, Direction way, long tip, LongSet claimed, LongSet retreating) {
        LongOpenHashSet sources = new LongOpenHashSet(payload);
        var passage = new BlockMotion.Passage(world, payload, way);
        for (long pos : payload) {
            long next = BlockPos.offset(pos, way);
            if (claimed.contains(pos)) return AssemblyIssue.fail(world, pos, "Already moving");
            if (claimed.contains(next) || swept(world, next)) return AssemblyIssue.fail(world, next, "Another moving load");
            if (next == tip || retreating.contains(next) || sources.contains(next) ? passage.occupied(next) : !passage.landing(pos, next)) {
                return AssemblyIssue.fail(world, next, BlockMotion.occupied(world, next) ? "Someone in the way" : "Path blocked");
            }
        }
        return true;
    }

    /** Claim both ends for this tick. Commit the glue only once the rest of the mechanism is fitted. */
    static boolean move(World world, long[] payload, Direction way, LongSet claimed) {
        // Holds are detached inside translate. Validate their destinations while every
        // inventory is still installed, including overlap between two adjacent holds.
        if (payload.length == 0 || !canMove(world, payload, way, payload[0], claimed)) return false;
        if (!MobileWorkshop.translate(world, payload, way))
            return AssemblyIssue.fail(world, payload[0], "Check support and attachments");
        for (long pos : payload) {
            claimed.add(pos);
            claimed.add(BlockPos.offset(pos, way));
        }
        return true;
    }

    private static long[] shifted(long[] payload, Direction way) {
        long[] to = new long[payload.length];
        for (int i = 0; i < payload.length; i++) {
            to[i] = BlockPos.offset(payload[i], way);
        }
        return to;
    }

    /** The display must follow the same ordered destination cells as the bonds. */
    static long[] commit(World world, long[] payload, Direction way) {
        long[] to = shifted(payload, way);
        Bonds.relocate(world, payload, to);
        return to;
    }

    /** A refused cap normally rolls back without touching glue. If the return path closed, keep the landed bonds. */
    static boolean rollback(World world, long[] payload, Direction way) {
        long[] to = shifted(payload, way);
        if (canMove(world, to, way.opposite(), to[0], new LongOpenHashSet())
                && MobileWorkshop.translate(world, to, way.opposite())) {
            return true;
        }
        Bonds.relocate(world, payload, to);
        GantryDisplays.reveal(world, to);
        return false;
    }

    static boolean swept(World world, long pos) {
        return KineticNetworks.of(world).isSwept(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }
}
