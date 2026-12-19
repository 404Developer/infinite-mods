package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.freight.Freight.*;

/** A retained pipe connection loses access as soon as its station unloads or is replaced. */
record FreightPort(World world, long pos, Freight station, @Nullable Direction side) implements ItemPort {
    @Nullable
    static ItemPort find(World world, int x, int y, int z, @Nullable Direction side) {
        Freight station = Freight.at(world, x, y, z);
        return station == null || station.kind() > POSTBOX ? null
            : new FreightPort(world, BlockPos.pack(x, y, z), station, side);
    }

    private boolean live() {
        return station.kind() <= POSTBOX && !station.reserving && !station.paused() && FreightSystem.at(world, pos) == station;
    }

    @Override
    public boolean canInsert() {
        if (!live()) {
            return false;
        }
        return side == null || switch (station.kind()) {
            case PACKAGER -> side != FreightSystem.front(world, pos).opposite();
            case REPACKAGER -> side != FreightSystem.front(world, pos);
            default -> true;
        };
    }

    private boolean sending(ItemStack stack) {
        // A physical connection may post outgoing mail on any face. A direct delivery has no
        // face and must still match the receiving address.
        return station.kind() == POSTBOX && side != null
            && !Parcel.matches(station.destination(), Parcel.destination(stack));
    }

    boolean acceptsMail(String destination) {
        return station.kind() == POSTBOX && station.cargo.size() < MAIL_SLOTS && Parcel.matches(station.destination(), destination);
    }

    boolean accepts(ItemStack stack) {
        if (sending(stack)) return station.outgoing.size() < MAIL_SLOTS && !Parcel.contents(stack).isEmpty();
        if (station.kind() == POSTBOX) {
            if (!acceptsMail(Parcel.destination(stack))) return false;
        } else if (!station.ready()
            || station.kind() == PORT && station.addressed() && !Parcel.matches(station.destination(), Parcel.destination(stack))) {
            return false;
        }
        var contents = Parcel.contents(stack);
        if (contents.isEmpty()) return false;
        if (station.kind() == PACKAGER) {
            return FreightSystem.canUnpack(world, pos, contents, stack);
        }
        if (station.kind() != REPACKAGER) return true;
        var label = OrderLabel.read(stack);
        return label == null || label.total() == 1 || label.accepts(station.fragments, stack);
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (!canInsert() || !accepts(stack)) {
            return 0;
        }
        if (!simulate) {
            receive(stack);
        }
        return 1;
    }

    /** Commit the exact stack removed by hand or by a rear intake on this world tick. */
    void receive(ItemStack stack) {
        if (sending(stack)) {
            station.outgoing.add(stack);
            station.start();
            station.receiptSound = "Shift";
            FreightSystem.changed(world, pos);
            return;
        }
        if (station.kind() == REPACKAGER) {
            var label = OrderLabel.read(stack);
            if (label != null && label.total() > 1) {
                station.fragments.add(stack);
                station.blocked = "";
                station.retry = 0;
                FreightSystem.changed(world, pos);
                stack = label.reunite(station.fragments);
                if (stack == null) return;
            }
        }
        if (station.relay()) station.consumePulse();
        station.cargo.add(stack);
        station.incoming = station.kind() == PACKAGER || station.kind() == REPACKAGER;
        if (station.kind() == PORT) {
            station.retry = 0;
            station.blocked = "";
        } else if (station.activity == 0) {
            station.start();
            station.receiptSound = station.kind() == POSTBOX ? "Deliver" : "Unpack";
        }
        FreightSystem.changed(world, pos);
    }

    @Override
    public boolean canExtract() {
        if (!live() || station.kind() == PORT) {
            return false;
        }
        if (side == null || station.kind() == POSTBOX) {
            return true;
        }
        Direction back = FreightSystem.front(world, pos).opposite();
        if (station.kind() == PACKAGER && !station.cargo.isEmpty() && !Parcel.box(station.cargo.getFirst())) {
            return side == back;
        }
        return side != back;
    }

    @Override
    @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (max <= 0 || station.activity > 0 || station.incoming || !canExtract()) {
            return null;
        }
        // A later order cannot jump the queue or travel out the front as unsealed returns.
        int limit = station.kind() == PACKAGER && !station.cargo.isEmpty() && Parcel.box(station.cargo.getFirst())
            ? 1 : station.cargo.size();
        for (int i = 0; i < limit; i++) {
            ItemStack stack = station.cargo.get(i);
            if (!filter.test(stack)) {
                continue;
            }
            int count = Math.min(max, stack.getQuantity());
            if (!simulate) {
                station.give(i, count);
                FreightSystem.changed(world, pos);
            }
            return stack.withQuantity(count);
        }
        return null;
    }
}
