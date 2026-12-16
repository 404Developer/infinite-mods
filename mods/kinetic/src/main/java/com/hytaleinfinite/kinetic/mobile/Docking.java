package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A station never owns cargo. Every pulse goes straight between two live storage ports. */
record Docking(World world, LongSet frame, List<Long> holds, Direction way) {
    private static final int STACK = 64;
    private static final int LIQUID = 500;

    /** Both ends wait through the extension. A finite visit prevents an endless supply locking a line. */
    boolean pause(long pos, String name, MobileTool arm) {
        Direction forward = face(world, pos);
        long gap = BlockPos.offset(pos, forward);
        long peer = BlockPos.offset(gap, forward);
        long rear = BlockPos.offset(peer, forward);
        if (!name.equals(id(world, peer)) || face(world, peer) != forward.opposite()
            || frame.contains(peer) || frame.contains(rear) || !BlockMotion.clear(world, gap)
            || GantryDisplays.hidden(world, peer) || GantryDisplays.hidden(world, rear)) {
            if (arm.travel != null) {
                arm.reset();
            }
            return false;
        }
        if (arm.done) {
            return false;
        }
        int x = BlockPos.x(rear), y = BlockPos.y(rear), z = BlockPos.z(rear);
        MobileTool other = MobileTool.at(world, peer);
        if (other == null || Blocks.sectionRef(world, x, y, z) == null) {
            arm.status = "Waiting for station";
            return true;
        }
        long tick = world.getTick();
        int extend = Math.max(1, world.getTps() / 5);
        if (arm.travel == null) {
            if (arm.until > tick) {
                return true;
            }
            arm.travel = way;
            arm.reversed = SignalInputs.level(world, BlockPos.x(peer), BlockPos.y(peer), BlockPos.z(peer)) > 0;
            arm.started = tick;
            arm.last = arm.next = tick + extend;
            play(world, pos, "SFX_Kinetic_Dock");
        } else if (tick > arm.seen + 1) {
            // Neither a signal brake nor loss of shaft power consumes transfer time.
            long stopped = tick - arm.seen - 1;
            arm.started += stopped;
            arm.last += stopped;
            arm.next += stopped;
        }
        arm.seen = tick;
        int idle = arm.transferred == 0 ? Math.max(extend, 3 * world.getTps() / 10) : 3 * world.getTps();
        if (arm.travel != way || tick - arm.started >= 5L * world.getTps() || tick - arm.last >= idle) {
            arm.done = true;
            arm.show(Blocks.DEFAULT_STATE, 0);
            other.show(Blocks.DEFAULT_STATE, 0);
            arm.status = other.status = arm.transferred == 0 ? "No compatible transfer · check rear storage"
                : "Transferred " + arm.transferred + (FLUID.equals(name) ? " mB" : " items");
            return false;
        }
        // The moving sleeve reaches its stop before the first pulse. Keep it latched
        // between pulses and during the final wait, even when one hold empties first.
        String action = tick < arm.started + extend ? "Extending" : "Linked";
        arm.show(action, tick + 2);
        other.show(action, tick + 2);
        if (tick >= arm.next) {
            int amount = pulse(rear, forward.opposite(), FLUID.equals(name), arm);
            if (amount > 0) {
                arm.last = tick;
                arm.transferred += amount;
            }
            arm.next = tick + Math.max(1, world.getTps() / 15);
        }
        arm.status = other.status = "Docked · " + arm.transferred + (FLUID.equals(name) ? " mB" : " items");
        return true;
    }

    private int pulse(long rear, Direction side, boolean liquid, MobileTool arm) {
        int x = BlockPos.x(rear), y = BlockPos.y(rear), z = BlockPos.z(rear);
        long base = Blocks.base(world, x, y, z);
        if (frame.contains(base) || Blocks.sectionRef(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)) == null) {
            return 0;
        }
        var tank = liquid ? FluidLookup.find(world, x, y, z, side) : null;
        var bin = liquid ? null : ItemLookup.find(world, x, y, z, side);
        if (tank == null && bin == null || bin != null && frame.contains(bin.storageBase(base))) {
            return 0;
        }
        // Drive every matching hold in one direction per visit. Never shuttle a station's output
        // straight back into another box on the same train.
        for (long pos : holds) {
            var hold = MobileHold.at(world, pos);
            if (hold == null || hold.tank != liquid || hold.inTransit || hold.retired) {
                continue;
            }
            boolean take = hold.loading != arm.reversed;
            if (arm.loading != null && arm.loading != take) {
                continue;
            }
            int moved;
            if (tank != null) {
                moved = take ? FluidLookup.move(tank, hold.liquid, LIQUID) : FluidLookup.move(hold.liquid, tank, LIQUID);
            } else {
                var box = hold.port(null);
                moved = take ? transfer(bin, box, pos) : transfer(box, bin, pos);
            }
            if (moved > 0) {
                arm.loading = take;
                changed(world, pos);
                return moved;
            }
        }
        return 0;
    }

    private int transfer(ItemPort from, ItemPort to, long at) {
        if (from == null || to == null || !from.canExtract() || !to.canInsert()) {
            return 0;
        }
        ItemStack offer = from.extract(STACK, s -> to.insert(s.withQuantity(Math.min(STACK, s.getQuantity())), true) > 0, true);
        if (ItemStack.isEmpty(offer)) {
            return 0;
        }
        int fit = Math.min(offer.getQuantity(), to.insert(offer, true));
        if (fit <= 0) {
            return 0;
        }
        var taken = from.extract(fit, s -> s.isStackableWith(offer), false);
        if (ItemStack.isEmpty(taken)) {
            return 0;
        }
        int sent = to.insert(taken, false);
        int left = taken.getQuantity() - sent;
        if (left > 0) {
            int returned = from.insert(taken.withQuantity(left), false);
            if (returned < left) {
                DroppedItems.drop(world, BlockPos.x(at) + .5, BlockPos.y(at) + 1, BlockPos.z(at) + .5,
                    taken.withQuantity(left - returned));
            }
        }
        return sent;
    }
}
