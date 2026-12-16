package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.Bonds;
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
    static final int REACH = 8;
    private static final int PUSH = 16;
    private static final long[] NONE = new long[0];

    private final World world;
    private final long[] excluded;
    private boolean workshop;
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

    /** Only this carriage can continue its masked load. Only the work carriage can take fitted boxes. */
    static long[] carriage(World world, long car, long shaft, boolean workshop, @Nullable long[] previous) {
        MotionGroup group = new MotionGroup(world, shaft);
        group.workshop = workshop;
        group.previous = previous == null ? null : new LongOpenHashSet(previous);
        return group.add(car) ? group.collect() : NONE;
    }

    /** Only the piston nose can pick up an unconnected row. A wing hitting terrain stops the whole load. */
    static long[] push(World world, long root, Direction direction) {
        MotionGroup group = new MotionGroup(world, BlockPos.offset(root, direction.opposite()));
        long pos = root;
        for (int i = 0; i < PUSH; i++) {
            if (!group.add(pos)) {
                return NONE;
            }
            // A long glued beam is one pickup. The push limit still bounds the loose row ahead.
            do {
                pos = BlockPos.offset(pos, direction);
            } while (group.blocks.contains(pos));
            if (empty(world, pos)) {
                return group.collect();
            }
        }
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

    private boolean include(long pos) {
        if (excluded(pos) || blocks.size() >= BlockMotion.MAX_BLOCKS) {
            return false;
        }
        if (workshop && MobileWorkshop.cargo(id(world, pos))) {
            MobileHold hold = MobileHold.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (hold == null || hold.tank() != MobileWorkshop.TANK.equals(id(world, pos)) || !PistonRack.loose(world, pos)) {
                return false;
            }
        } else if (!BlockMotion.movable(world, pos)) {
            return false;
        }
        // Another drive can tick before this carriage has renewed its claims. Ordinary scenery
        // has a viewer mask only, so checking the hardware's Sliding state alone would miss it.
        if (previous == null || !previous.contains(pos)) {
            String state = Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (GantryDisplays.SLIDING.equals(state) || GantryDisplays.sceneryMoving(world, pos)
                    || Bearings.swinging(world, pos)) {
                return false;
            }
        }
        blocks.add(pos);
        pending.enqueue(pos);
        return true;
    }

    private long[] collect() {
        while (!pending.isEmpty()) {
            long pos = pending.dequeueLong();
            String name = id(world, pos);
            boolean chassis = CHASSIS.equals(name);
            boolean radial = RADIAL.equals(name);
            Direction forward = facing(world, pos);
            if (chassis && !row(pos, forward)) {
                return NONE;
            }
            for (Direction side : Direction.ALL) {
                long near = BlockPos.offset(pos, side);
                if (excluded(near) || blocks.contains(near)) {
                    continue;
                }
                String neighbour = id(world, near);
                if (neighbour.isEmpty()) {
                    return NONE;
                }
                if (BlockType.EMPTY_KEY.equals(neighbour)) {
                    continue;
                }
                if (CONTACT.equals(neighbour) && facing(world, near) == side.opposite()) {
                    continue;
                }
                if (STICKER.equals(neighbour)) {
                    LinearDrive pad = LinearDrive.at(world, near);
                    if (pad == null || pad.held && facing(world, near) == side.opposite()) {
                        return NONE;
                    }
                    continue;
                }
                boolean joins = ADHESIVE.equals(name) || ADHESIVE.equals(neighbour)
                    || (radial || RADIAL.equals(neighbour)) && side.dy == 0
                    || (CARRIAGE.equals(name) || MobileWorkshop.CAR.equals(name)) && forward == side
                    || workshop && MobileWorkshop.attachment(name) && MobileWorkshop.attachment(neighbour)
                        && (!MobileWorkshop.tool(name) || forward != side)
                        && (!MobileWorkshop.tool(neighbour) || facing(world, near) != side.opposite());
                if (CHASSIS.equals(neighbour)) {
                    Direction axle = facing(world, near);
                    joins |= axle == side.opposite() || chassis && axle.axis() == forward.axis() && side.axis() != axle.axis();
                }
                if (joins && !add(near)) {
                    return NONE;
                }
            }
        }
        return blocks.toLongArray();
    }

    private boolean row(long pos, Direction forward) {
        for (int i = 0; i < REACH; i++) {
            pos = BlockPos.offset(pos, forward);
            if (excluded(pos) || empty(world, pos)) {
                break;
            }
            if (!add(pos)) {
                return false;
            }
            // A drill caps its mounting row. The rock touching its tip is a job, never cargo.
            if (workshop && MobileWorkshop.attachment(id(world, pos))) {
                break;
            }
        }
        return true;
    }

    /** Check the wings before moving the rack. Only the retreating head can vacate an occupied destination. */
    static boolean canMove(World world, long[] payload, Direction way, long tip, LongSet claimed) {
        LongOpenHashSet sources = new LongOpenHashSet(payload);
        for (long pos : payload) {
            long next = BlockPos.offset(pos, way);
            if (claimed.contains(pos) || claimed.contains(next) || swept(world, next)
                || next != tip && !sources.contains(next) && !BlockMotion.clear(world, next)) {
                return false;
            }
        }
        return true;
    }

    /** Claim both ends for this tick. Commit the glue only once the rest of the mechanism is fitted. */
    static boolean move(World world, long[] payload, Direction way, LongSet claimed) {
        for (long pos : payload) {
            long next = BlockPos.offset(pos, way);
            if (claimed.contains(pos) || claimed.contains(next) || swept(world, next)) {
                return false;
            }
        }
        if (!BlockMotion.translate(world, payload, way)) {
            return false;
        }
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
        if (BlockMotion.translate(world, to, way.opposite())) {
            return true;
        }
        Bonds.relocate(world, payload, to);
        return false;
    }

    static boolean swept(World world, long pos) {
        return KineticNetworks.of(world).isSwept(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }
}
