package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A shared feed across explicitly paired seams. Arrows and finished goods stay local to each face. */
record CrafterInputs(World world, long origin, MechanicalCrafter owner) implements ItemPort {
    private static final int MAX = 81;

    private record Cell(long pos, MechanicalCrafter face) {
        void dirty(World world) {
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        }

        boolean open() {
            return !face.covered() && face.item() == null && !face.finished() && !face.busy;
        }
    }

    /** Null leaves the centre of the face free to turn the arrow. */
    @Nullable
    static String toggle(World world, long pos, MechanicalCrafter face, BlockHit hit) {
        var front = MechanicalCrafters.front(world, x(pos), y(pos), z(pos));
        Direction side = WrenchInteraction.nearestEnd(hit, d -> d.axis() != front.axis());
        if (side == null || hit.x() * side.dx + hit.y() * side.dy + hit.z() * side.dz < .32) return null;
        long next = offset(pos, side);
        int x = x(next), y = y(next), z = z(next);
        if (Blocks.sectionRef(world, x, y, z) == null) return "Load the neighbouring face first";
        var other = MechanicalCrafter.at(world, x, y, z);
        if (other == null || MechanicalCrafters.front(world, x, y, z) != front) return null;
        int here = bit(front, side), there = bit(front, side.opposite());
        boolean joined = (face.joins & here) != 0 && (other.joins & there) != 0;
        int old = face.joins, beside = other.joins;
        face.joins = joined ? old & ~here : old | here;
        other.joins = joined ? beside & ~there : beside | there;
        var cells = new CrafterInputs(world, pos, face).group();
        if (!joined && cells.isEmpty()) {
            face.joins = old;
            other.joins = beside;
            return "Load the full input group · up to 81 faces";
        }
        new Cell(pos, face).dirty(world);
        new Cell(next, other).dirty(world);
        MechanicalCrafters.sound(world, pos, "SFX_Kinetic_Shift");
        return joined ? "Input seam removed" : "Joined inputs · " + cells.size() + " faces";
    }

    private static int bit(Direction front, Direction side) {
        for (var arrow : MechanicalCrafter.Arrow.values()) {
            if (arrow.direction(front) == side) return 1 << arrow.ordinal();
        }
        return 0;
    }

    /** Resolve every transfer anew so old port handles notice breaks, reloads and changed seams. */
    private List<Cell> group() {
        if (MechanicalCrafter.at(world, x(origin), y(origin), z(origin)) != owner) return List.of();
        if (owner.joins == 0) return List.of(new Cell(origin, owner));
        Direction front = MechanicalCrafters.front(world, x(origin), y(origin), z(origin));
        var cells = new ArrayList<Cell>();
        var seen = new HashSet<Long>();
        cells.add(new Cell(origin, owner));
        seen.add(origin);
        for (int i = 0; i < cells.size(); i++) {
            var at = cells.get(i);
            for (var edge : MechanicalCrafter.Arrow.values()) {
                if ((at.face.joins & 1 << edge.ordinal()) == 0) continue;
                var side = edge.direction(front);
                long p = offset(at.pos, side);
                if (seen.contains(p)) continue;
                int x = x(p), y = y(p), z = z(p);
                if (Blocks.sectionRef(world, x, y, z) == null) return List.of();
                var face = MechanicalCrafter.at(world, x, y, z);
                if (face == null || MechanicalCrafters.front(world, x, y, z) != front
                    || (face.joins & bit(front, side.opposite())) == 0) continue;
                if (cells.size() == MAX) return List.of();
                seen.add(p);
                cells.add(new Cell(p, face));
            }
        }
        cells.sort(Comparator.comparingInt((Cell cell) -> y(cell.pos)).reversed()
            .thenComparingInt(cell -> x(cell.pos) * front.dz - z(cell.pos) * front.dx));
        return cells;
    }

    String describe() {
        var group = group();
        return group.isEmpty() ? "Waiting for all joined inputs" : "Joined inputs · "
            + group.stream().filter(Cell::open).count() + " open of " + group.size();
    }

    @Override
    public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
        var cells = group();
        int[] used = new int[cells.size()];
        for (var stack : stacks) {
            if (ItemStack.isEmpty(stack)) return false;
            int left = stack.getQuantity();
            for (int i = 0; i < cells.size() && left > 0; i++) {
                var face = cells.get(i).face;
                int room = face.roomFor(stack) - used[i];
                if (room <= 0) continue;
                int count = Math.min(room, left);
                used[i] += count;
                left -= count;
            }
            if (left > 0) return false;
        }
        return !stacks.isEmpty();
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (ItemStack.isEmpty(stack)) return 0;
        if (owner.joins == 0) return owner.insert(stack, simulate);
        int count = 0;
        for (var cell : group()) {
            int accepted = cell.face.insert(stack.withQuantity(stack.getQuantity() - count), simulate);
            if (accepted <= 0) continue;
            if (!simulate) cell.dirty(world);
            count += accepted;
            if (count == stack.getQuantity()) break;
        }
        return count;
    }

    @Override @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return owner.extract(max, filter, simulate);
    }
}
