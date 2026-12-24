package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.power.Windmills;
import java.util.function.BooleanSupplier;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A centred train carries its own stores. Reacquire the station port on every pulse. */
public final class TrainDock {
    private static final int ITEMS_PER_PULSE = 64;
    private static final int MB_PER_PULSE = 500;

    private TrainDock() {}

    public static boolean pause(World world, TrainJobs.Head head, Direction way, LongSet frame, List<MobileHold> holds,
                                BooleanSupplier valid, Runnable save) {
        return head.face().dy == 0 && way.dy == 0 && pause(world, head, way, frame,
            new Docking.Cargo(List.copyOf(holds), valid, save));
    }

    /** A station can reach across one or two unobstructed cells. Both carriers use
     * the same timing and apply the same checks before touching real inventory. */
    static boolean pause(World world, TrainJobs.Head head, Direction way, LongSet frame, Docking.Cargo cargo) {
        if (!world.isInThread()) return true;
        var arm = head.tool();
        var face = head.face();
        if (arm.done || !socket(head.name()) || !frame.contains(head.pos())) return false;
        long gap = offset(head.pos(), face);
        long peer = offset(gap, face);
        if (!loaded(world, head.pos()) || !loaded(world, gap) || !loaded(world, peer)) return arm.travel != null;
        if (frame.contains(gap) || !BlockMotion.clear(world, gap)) return disconnect(arm);
        boolean far = !head.name().equals(id(world, peer)) && !frame.contains(peer) && BlockMotion.clear(world, peer);
        if (far) {
            peer = offset(peer, face);
            if (!loaded(world, peer)) return arm.travel != null;
        }
        long rear = offset(peer, face);
        if (!head.name().equals(id(world, peer)) || face(world, peer) != face.opposite()
                || frame.contains(peer) || frame.contains(rear) || moving(world, peer)) return disconnect(arm);
        var station = MobileTool.at(world, peer);
        if (station == null || !loaded(world, rear)) {
            arm.status = "Waiting for station";
            return true;
        }
        boolean powered = SignalInputs.level(world, x(peer), y(peer), z(peer)) > 0;
        if (powered && !station.reverseSignal()) {
            disconnect(arm);
            station.status = "Disabled by signal";
            return false;
        }
        long tick = world.getTick();
        int tps = world.getTps(), extend = Math.max(1, tps / 5);
        if (arm.travel == null) {
            if (arm.until > tick && MobileTool.at(world, head.pos()) == arm) return true;
            arm.travel = way;
            arm.reversed = powered;
            arm.started = tick;
            arm.last = arm.next = tick + extend;
            play(world, head.pos(), "SFX_Kinetic_Dock");
        } else if (tick > arm.seen + 1) {
            // A signal brake or a sleeping chunk cannot consume an unfinished visit.
            long skipped = tick - arm.seen - 1;
            arm.started += skipped;
            arm.next += skipped;
            arm.last += skipped;
        }
        arm.seen = tick;
        boolean fluid = FLUID.equals(head.name());
        if (arm.travel != way || tick - arm.last >= KineticSettings.current().interfaceIdleTicks()) {
            if (arm.link != null) arm.link.close();
            arm.done = true;
            arm.show(Blocks.DEFAULT_STATE, 0);
            station.show(Blocks.DEFAULT_STATE, 0);
            arm.status = station.status = arm.transferred == 0 ? "No compatible transfer"
                : "Transferred " + arm.transferred + (fluid ? " mB" : " items");
            return false;
        }

        String action = tick < arm.started + extend ? "Extending" : "Linked";
        arm.dock(action, tick + 2, far);
        station.dock(action, tick + 2, far);
        if ("Linked".equals(action)) DockLink.connect(world, head, peer, station, cargo);
        if (tick >= arm.next) {
            arm.next = tick + Math.max(1, tps / 15);
            int moved = pulse(world, rear, face.opposite(), frame, cargo.holds(), arm, fluid);
            if (moved > 0) {
                arm.transferred += moved;
                arm.last = tick;
                cargo.save().run();
            }
        }
        arm.status = station.status = "Docked · " + arm.transferred + (fluid ? " mB" : " items");
        return true;
    }

    private static boolean disconnect(MobileTool arm) {
        if (arm.travel != null) arm.reset();
        return false;
    }

    private static boolean loaded(World world, long pos) {
        return Blocks.sectionRef(world, x(pos), y(pos), z(pos)) != null;
    }

    private static boolean moving(World world, long pos) {
        return GantryDisplays.hidden(world, pos) || GantryDisplays.mounted(world, pos) || Windmills.carries(world, pos);
    }

    private static int pulse(World world, long rear, Direction side, LongSet frame,
                             List<MobileHold> holds, MobileTool arm, boolean fluid) {
        long base = Blocks.base(world, x(rear), y(rear), z(rear));
        if (frame.contains(base) || !loaded(world, base) || moving(world, rear) || socket(id(world, rear))
                || base != rear && moving(world, base)) return 0;
        var tank = fluid ? FluidLookup.find(world, x(rear), y(rear), z(rear), side) : null;
        var bin = fluid ? null : ItemLookup.find(world, x(rear), y(rear), z(rear), side);
        if (tank == null && bin == null) return 0;
        if (bin != null) {
            long storage = bin.storageBase(base);
            if (storage != base && (frame.contains(storage) || !loaded(world, storage) || moving(world, storage))) return 0;
        }

        // One direction per visit. A full first hold must not starve the next compatible one.
        for (var hold : holds) {
            if (hold.tank != fluid || hold.inTransit || hold.retired) continue;
            boolean take = hold.loading != arm.reversed;
            if (arm.loading != null && arm.loading != take) continue;
            int moved;
            if (tank != null) {
                if (take) {
                    moved = FluidLookup.move(tank, hold.liquid, MB_PER_PULSE);
                } else {
                    int before = hold.amount();
                    String id = hold.fluid();
                    moved = FluidLookup.move(hold.liquid, tank, MB_PER_PULSE);
                    // If a receiver closed during its commit, retain the undelivered volume aboard.
                    int rest = before - hold.amount() - moved;
                    if (rest > 0) hold.liquid.insert(id, rest, false);
                }
            } else {
                moved = take ? load(world, rear, bin, hold) : unload(hold, bin);
            }
            if (moved > 0) {
                arm.loading = take;
                return moved;
            }
        }
        return 0;
    }

    private static int unload(MobileHold hold, ItemPort bin) {
        if (!bin.canInsert()) return 0;
        for (short slot = 0; slot < hold.items.getCapacity(); slot++) {
            int sent = Containers.move(hold.items, slot, bin, ITEMS_PER_PULSE);
            if (sent > 0) return sent;
        }
        return 0;
    }

    private static int load(World world, long rear, ItemPort bin, MobileHold hold) {
        var box = hold.port(null);
        if (box == null || !bin.canExtract()) return 0;
        bin = bin.outputsOnly();
        ItemStack offer = bin.extract(ITEMS_PER_PULSE,
            stack -> box.insert(stack.withQuantity(Math.min(stack.getQuantity(), ITEMS_PER_PULSE)), true) > 0, true);
        if (ItemStack.isEmpty(offer)) return 0;
        int fit = Math.min(offer.getQuantity(), box.insert(offer, true));
        if (fit <= 0) return 0;
        ItemStack taken = bin.extract(fit, stack -> stack.isStackableWith(offer), false);
        if (ItemStack.isEmpty(taken)) return 0;
        int sent = box.insert(taken, false);
        int left = taken.getQuantity() - sent;
        if (left > 0) {
            // A station callback may have changed available space. Preserve the exact paid stack.
            int back = bin.canInsert() ? bin.insert(taken.withQuantity(left), false) : 0;
            if (back < left) DroppedItems.drop(world, x(rear) + .5, y(rear) + 1, z(rear) + .5,
                taken.withQuantity(left - back));
        }
        return sent;
    }
}
