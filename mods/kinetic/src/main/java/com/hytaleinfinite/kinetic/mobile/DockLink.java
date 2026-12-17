package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A live connection to the cargo. Never copy inventory into a fixed socket or save a remote reference. */
final class DockLink {
    private final World world;
    private final long head, peer;
    private final Direction face;
    private final MobileTool arm, station;
    private final Docking.Cargo cargo;
    private final ItemPort items;
    private final List<FluidPort> tanks;

    private DockLink(World world, TrainJobs.Head from, long peer, MobileTool station, Docking.Cargo cargo) {
        this.world = world;
        this.head = from.pos();
        this.face = from.face();
        this.peer = peer;
        this.arm = from.tool();
        this.station = station;
        this.cargo = cargo;
        List<ItemContainer> boxes = new ArrayList<>();
        var reservoirs = new ArrayList<FluidPort>();
        for (var hold : cargo.holds()) {
            if (hold.tank && FLUID.equals(from.name())) reservoirs.add(new Tank(hold));
            if (!hold.tank && ITEMS.equals(from.name())) boxes.add(hold.items);
        }
        items = boxes.isEmpty() ? null : new Chest(new ContainerPort(boxes, boxes));
        tanks = List.copyOf(reservoirs);
    }

    static void connect(World world, TrainJobs.Head from, long peer, MobileTool station, Docking.Cargo cargo) {
        var previous = station.link;
        if (previous != null && previous.arm == from.tool() && previous.peer == peer && previous.head == from.pos()
                && previous.face == from.face() && previous.cargo.holds().equals(cargo.holds())) return;
        if (previous != null) previous.close();
        if (from.tool().link != null) from.tool().link.close();
        var link = new DockLink(world, from, peer, station, cargo);
        station.link = link;
        link.arm.link = link;
    }

    void close() {
        if (arm.link == this) arm.link = null;
        if (station.link == this) station.link = null;
    }

    private boolean live() {
        if (!world.isInThread() || arm.link != this || station.link != this || arm.done
                || arm.travel == null || world.getTick() > arm.seen + 1 || MobileTool.at(world, peer) != station
                || !cargo.valid().getAsBoolean() || !station.reverseSignal() && SignalInputs.level(world, x(peer), y(peer), z(peer)) > 0)
            return false;
        for (long gap = offset(head, face); gap != peer; gap = offset(gap, face)) {
            if (!BlockMotion.clear(world, gap)) return false;
        }
        for (var hold : cargo.holds()) if (hold.retired || hold.inTransit) return false;
        return true;
    }

    private void moved(int amount, boolean simulate) {
        if (simulate || amount <= 0) return;
        arm.last = world.getTick();
        arm.transferred += amount;
        cargo.save().run();
    }

    @Nullable SignalReadings.Reading reading(SignalReadings.Kind kind) {
        boolean liquid = kind == SignalReadings.Kind.FLUID;
        if (liquid ? tanks.isEmpty() : kind != SignalReadings.Kind.ITEMS || items == null) return null;
        if (!live()) return null;
        double amount = 0, capacity = 0;
        for (var hold : cargo.holds()) {
            if (hold.tank != liquid) continue;
            capacity += liquid ? MobileHold.CAPACITY : hold.items.getCapacity();
            amount += liquid ? hold.amount() : SignalReadings.filledSlots(hold.items, hold.items.getCapacity());
        }
        return new SignalReadings.Reading(kind, amount, capacity);
    }

    @Nullable ItemPort items(MobileTool end) {
        return station == end && items != null && live() ? items : null;
    }

    List<FluidPort> tanks(MobileTool end) {
        return station == end && !tanks.isEmpty() && live() ? tanks : List.of();
    }

    private final class Chest implements ItemPort {
        private final ContainerPort boxes;
        Chest(ContainerPort boxes) { this.boxes = boxes; }
        @Override public boolean canInsert() { return live(); }
        @Override public boolean canExtract() { return live(); }
        @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) { return live() && boxes.canInsertAll(stacks); }
        @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (!live()) return 0;
            int n = boxes.insert(stack, simulate);
            moved(n, simulate);
            return n;
        }
        @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            if (!live()) return null;
            var stack = boxes.extract(max, filter, simulate);
            if (!ItemStack.isEmpty(stack)) moved(stack.getQuantity(), simulate);
            return stack;
        }
    }

    private final class Tank implements FluidPort {
        private final MobileHold hold;
        Tank(MobileHold hold) { this.hold = hold; }
        @Override public boolean canInsert() { return live(); }
        @Override public boolean canExtract() { return live(); }
        @Override public int capacity() { return live() ? MobileHold.CAPACITY : 0; }
        @Override public int amount() { return live() ? hold.amount() : 0; }
        @Override public @Nonnull String fluid() { return live() ? hold.fluid() : ""; }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            if (!live()) return 0;
            int n = hold.liquid.insert(id, amount, simulate);
            moved(n, simulate);
            return n;
        }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
            if (!live()) return 0;
            int n = hold.liquid.extract(id, amount, simulate);
            moved(n, simulate);
            return n;
        }
    }
}
