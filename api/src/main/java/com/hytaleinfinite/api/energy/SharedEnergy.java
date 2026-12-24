package com.hytaleinfinite.api.energy;

import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What blocks that share their energy hold between them, as if it were all in one: it goes in and
 * comes out so that each is as full as the others, for how much it can hold.
 */
final class SharedEnergy {
    /** Far less than the least there is to share, and more than sums of it are off by. */
    private static final double ROUNDING = 1.0e-6;

    private SharedEnergy() {}

    /** Puts in up to {@code amount}, and returns how much there was room for. */
    static long insert(@Nonnull List<EnergyStorage> blocks, long amount, boolean simulate) {
        return insert(blocks, amount, simulate, null);
    }

    static long insert(List<EnergyStorage> blocks, long amount, boolean simulate, @Nullable EnergyStorage.Delivery payment) {
        long left = amount;
        if (simulate) {
            for (EnergyStorage block : blocks) {
                left -= Math.min(left, block.insert(amount, true));
            }
            return amount - left;
        }
        double level = level(blocks, amount);
        for (EnergyStorage block : blocks) {
            long lacks = Math.min(left, -over(block, level));
            if (lacks > 0) left -= payment == null ? block.insert(lacks, false) : block.receive(lacks, payment);
        }
        // What's left by rounding, and what some had no room for.
        for (EnergyStorage block : blocks) {
            if (left > 0) left -= payment == null ? block.insert(left, false) : block.receive(left, payment);
        }
        return amount - left;
    }

    /** Takes out up to {@code amount}, and returns how much there was. */
    static long extract(@Nonnull List<EnergyStorage> blocks, long amount) {
        long left = amount;
        double level = level(blocks, -amount);
        for (EnergyStorage block : blocks) {
            long spare = Math.min(left, over(block, level));
            left -= spare > 0 ? block.extract(spare, false) : 0;
        }
        for (EnergyStorage block : blocks) {
            left -= left > 0 ? block.extract(left, false) : 0;
        }
        return amount - left;
    }

    /** Evens out what they hold, and returns how much had to move: no more than {@code most}. */
    static long even(@Nonnull List<EnergyStorage> blocks, long most) {
        double level = level(blocks, 0);
        long spare = 0;
        long lack = 0;
        for (EnergyStorage block : blocks) {
            long over = over(block, level);
            spare += over > 0 ? block.extract(over, true) : 0;
            lack += over < 0 ? block.insert(-over, true) : 0;
        }
        long moves = Math.min(most, Math.min(spare, lack));
        long moved = 0;
        for (EnergyStorage block : blocks) {
            long part = Math.min(moves - moved, over(block, level));
            moved += part > 0 ? block.extract(part, false) : 0;
        }
        long left = moved;
        for (EnergyStorage block : blocks) {
            long part = Math.min(left, -over(block, level));
            left -= part > 0 ? block.insert(part, false) : 0;
        }
        return moved;
    }

    /** How much one block can give another before they're as full as each other. */
    static long spare(@Nonnull EnergyStorage from, @Nonnull EnergyStorage to) {
        return Math.max(0, over(from, level(List.of(from, to), 0)));
    }

    /** How full they'd all be, as a share of what they can hold, with this much more between them. */
    private static double level(List<EnergyStorage> blocks, long more) {
        double energy = more;
        double capacity = 0;
        for (EnergyStorage block : blocks) {
            energy += block.getAmount();
            capacity += block.getCapacity();
        }
        return capacity <= 0 ? 0 : energy / capacity;
    }

    /** How much more a block holds than it would if it were this full, rounded down; less than 0 if it holds less. */
    private static long over(EnergyStorage block, double level) {
        return (long) Math.floor(block.getAmount() - level * block.getCapacity() + ROUNDING);
    }
}
