package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.longs.LongSet;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** Each paid section of the arm replaces one actual pole taken from the free end of the rack. */
final class PistonRack extends BlockTracker {
    private static final int TAKE = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES;
    private static final double EPSILON = 1e-9;

    PistonRack() {
        super(LinearDrive.type);
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                               @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        if (reason != RemoveReason.REMOVE) {
            return;
        }
        LinearDrive drive = buffer.getComponent(ref, LinearDrive.type);
        if (drive == null || drive.stock <= 0) {
            return;
        }
        var pos = BlockEntities.position(ref, buffer);
        if (pos != null) {
            World world = buffer.getExternalData().getWorld();
            long base = BlockPos.pack(pos.x, pos.y, pos.z);
            if (com.hytaleinfinite.api.world.StorageTransfer.moving(world, base)) return;
            // A real break can occur inside the block store. Wait for that mutation to finish.
            world.execute(() -> {
                LinearDrive current = LinearDrive.at(world, base);
                if (current != drive && (current == null || current.stock <= 0)) {
                    refund(world, base, drive);
                }
            });
        }
    }

    static int count(World world, long base, Direction back) {
        int n = 0;
        while (n < LinearDrive.MAX) {
            long pos = offset(base, back, n + 1);
            if (!aligned(world, pos, back)) {
                break;
            }
            n++;
        }
        return n;
    }

    private static boolean aligned(World world, long pos, Direction back) {
        return POLE.equals(id(world, pos)) && facing(world, pos).axis() == back.axis();
    }

    /** Never consume a pole supporting another build, containing fluid, or already being broken. */
    static boolean loose(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null || BlockMotion.occupied(world, pos) || Fluids.fluid(world, x, y, z) != null
            || Blocks.origin(world, x, y, z) != pos || Assemblies.base(world, pos) != pos || Assemblies.parts(world, pos).length != 0) {
            return false;
        }
        var health = world.getChunkStore().getStore().getComponent(section, BlockHealthModule.get().getBlockHealthSectionComponentType());
        int index = ChunkUtil.indexBlock(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
        if (health != null && (health.isDamaged(index) || health.isFragile(index))) {
            return false;
        }
        for (BlockFace face : BlockFace.VALUES) {
            var d = face.getDirection();
            long p = BlockPos.offset(pos, -d.x(), -d.y(), -d.z());
            if (!inBounds(world, p)) {
                continue;
            }
            int bx = BlockPos.x(p), by = BlockPos.y(p), bz = BlockPos.z(p);
            var neighbour = Blocks.type(world, bx, by, bz);
            if (neighbour == null || neighbour.isUnknown()) {
                return false;
            }
            if (neighbour.hasSupport() && BlockMotion.dependsOn(neighbour, Blocks.rotation(world, bx, by, bz).index(),
                    face, Blocks.type(world, x, y, z))) {
                return false;
            }
        }
        return true;
    }

    /** Stock disappears into the arm. A pole bonded to a player's build must stay in place. */
    private static boolean stockAvailable(World world, long pos) {
        return !MotionGroup.glued(world, pos) && loose(world, pos);
    }

    private static boolean take(World world, long pos, Direction back) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null || !aligned(world, pos, back) || !stockAvailable(world, pos)) {
            return false;
        }
        BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z, BlockType.EMPTY_ID,
            BlockType.EMPTY, 0, FillerBlockUtil.NO_FILLER, TAKE);
        return empty(world, pos);
    }

    private static boolean free(World world, long pos) {
        return BlockMotion.clear(world, pos) && !MotionGroup.swept(world, pos);
    }

    private static boolean returnPole(World world, long pos, Direction face) {
        if (!free(world, pos)) {
            return false;
        }
        Blocks.place(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), POLE, face);
        return aligned(world, pos, face);
    }

    /** Rebuild a free rear run. If someone filled it, return only the remaining paid poles as items. */
    static void refund(World world, long base, LinearDrive drive) {
        int owed = drive.stock();
        if (owed == 0) {
            return;
        }
        drive.stock = 0;
        Direction face = Direction.ALL[drive.rackFace];
        Direction back = face.opposite();
        int rear = count(world, base, back);
        while (owed > 0 && rear < LinearDrive.MAX && returnPole(world, offset(base, back, rear + 1), face)) {
            rear++;
            owed--;
        }
        if (owed > 0) {
            drop(world, base, owed);
        }
    }

    private static void drop(World world, long base, int poles) {
        DroppedItems.drop(world, BlockPos.x(base) + .5, BlockPos.y(base) + .5, BlockPos.z(base) + .5, new ItemStack(POLE, poles));
    }

    static void tick(Stroke arm, boolean paused, float rpm, LongSet claimed) {
        World world = arm.world();
        long base = arm.base();
        LinearDrive drive = arm.drive();
        Direction face = arm.face(), back = face.opposite();
        int rear = count(world, base, back);
        long beyond = offset(base, back, rear + 1);
        if (inBounds(world, beyond) && !loaded(world, beyond)) {
            AssemblyIssue.report(drive, world, beyond, "Rear rack unloaded");
            drive.status = "Waiting for the rear rack to load";
            return;
        }
        String end = id(world, beyond);
        if (rear > 0 && (PISTON.equals(end) || STICKY.equals(end)) && facing(world, beyond) == back) {
            AssemblyIssue.report(drive, world, beyond, "Opposing racks");
            drive.status = "Separate the two rear racks";
            return;
        }
        if (aligned(world, beyond, back) || drive.stock >= 0 && rear + drive.length > LinearDrive.MAX) {
            AssemblyIssue.report(drive, world, offset(base, back, Math.max(1, LinearDrive.MAX + 1 - drive.length)), "Too many poles · maximum 64");
            drive.status = "Remove extra poles · maximum 64 including the arm";
            return;
        }
        if (drive.stock < 0) {
            // Older saves counted a stationary rack twice. Exchange only the poles actually present.
            int credit = Math.min(rear, drive.length);
            for (int i = 0; i < credit; i++) {
                long tail = offset(base, back, rear - i);
                if (claimed.contains(tail) || !stockAvailable(world, tail)) {
                    drive.status = "Clear the original rear poles to resume";
                    return;
                }
            }
            drive.stock = 0;
            drive.travel = 0;
            drive.rackFace = face.ordinal();
            while (drive.stock < credit && take(world, offset(base, back, rear), back)) {
                claimed.add(offset(base, back, rear));
                drive.stock++;
                rear--;
            }
            changed(world, base);
        }
        // A player can take the last loose pole even while the motor is braked partway out.
        if (drive.travel > 0 && rear == 0) {
            drive.travel = 0;
            changed(world, base);
        }
        double rate = drive.distance(rpm, world.getTps());
        boolean moved = false;
        if (paused || rate == 0) {
            drive.status = paused ? "Signal brake" : "Stopped";
        } else {
            int before = drive.length;
            double previous = drive.travel;
            move(arm, rear, rate, claimed);
            if (drive.length != before) {
                rear = count(world, base, back);
            }
            moved = previous != drive.travel || before != drive.length;
            if (moved) {
                changed(world, base);
            }
        }
        // Keep the very same cap through an integer crossing in either direction.
        if (drive.travel != 0 || moved && drive.length > 0 && rear > 0 && drive.length < drive.stop(arm.name())) {
            PistonDisplays.show(world, base, face, drive, rear, STICKY.equals(arm.name()));
        }
    }

    private static void move(Stroke arm, int rear, double rate, LongSet claimed) {
        World world = arm.world();
        long base = arm.base();
        LinearDrive drive = arm.drive();
        Direction face = arm.face();
        double delta = drive.travel + rate;
        if (Math.abs(delta) < EPSILON) {
            delta = 0;
        }
        // A reversal first unwinds the fractional step already visible. Do not snap to a whole block.
        if (delta * rate <= 0) {
            drive.travel = delta;
            drive.status = rate > 0 ? "Extending" : "Retracting";
            return;
        }
        boolean outward = rate > 0;
        if (!outward && drive.length == 0) {
            drive.status = "Home";
            drive.travel = 0;
            arm.atLimit(claimed, false);
            return;
        }
        if (outward && (rear == 0 || drive.length >= drive.stop(arm.name()))) {
            drive.status = drive.length == 0 ? "Fit poles behind the piston" : "Travel limit";
            approachRest(drive, rate);
            arm.atLimit(claimed, true);
            return;
        }
        long next = offset(base, face, drive.length + 1);
        if ((outward || STICKY.equals(arm.name()) && !drive.release) && inBounds(world, next) && !loaded(world, next)) {
            AssemblyIssue.report(drive, world, next, "Section unloaded");
            drive.status = "Waiting for the load to come into view";
            return;
        }
        long tail = offset(base, face.opposite(), outward ? rear : rear + 1);
        if (outward && (claimed.contains(tail) || !stockAvailable(world, tail))
            || !outward && drive.stock > 0 && (rear == LinearDrive.MAX || claimed.contains(tail) || !free(world, tail))) {
            AssemblyIssue.report(drive, world, tail, "Rack blocked");
            drive.status = "Rear blocked · clear the end of the rack";
            approachRest(drive, rate);
            return;
        }
        boolean ready = outward ? arm.extend(claimed, true) : arm.retract(claimed, true);
        if (!ready) {
            approachRest(drive, rate);
            return;
        }
        // A solid load must leave room for the approaching cap before the visual advances into it.
        boolean push = outward && arm.payload(next);
        if (push || Math.abs(delta) >= 1 - EPSILON) {
            if (outward) {
                Direction old = facing(world, tail);
                if (!take(world, tail, face.opposite())) {
                    drive.status = "Rear pole blocked";
                    approachRest(drive, rate);
                    return;
                }
                if (!arm.extend(claimed, false)) {
                    if (!returnPole(world, tail, old)) {
                        drop(world, base, 1);
                    }
                    approachRest(drive, rate);
                    return;
                }
                drive.stock++;
                drive.rackFace = face.ordinal();
            } else {
                if (!arm.retract(claimed, false)) {
                    approachRest(drive, rate);
                    return;
                }
                if (drive.stock > 0) {
                    drive.stock--;
                    if (!returnPole(world, tail, face)) {
                        drop(world, base, 1);
                    }
                }
            }
            claimed.add(tail);
            int step = outward ? 1 : -1;
            drive.length += step;
            if (drive.length == 0) {
                drive.release = false;
            }
            delta -= step;
            if (Math.abs(delta) < EPSILON || delta < 0 && drive.length == 0
                || delta > 0 && (rear == 1 || drive.length == drive.stop(arm.name())) && outward) {
                delta = 0;
            }
            sound(world, offset(base, face, drive.length));
        }
        drive.travel = delta;
        drive.status = outward ? "Extending" : "Retracting";
    }

    static void approachRest(LinearDrive drive, double rate) {
        double remaining = Math.max(0, Math.abs(drive.travel) - Math.abs(rate));
        drive.travel = remaining < EPSILON ? 0 : Math.copySign(remaining, drive.travel);
    }
}
