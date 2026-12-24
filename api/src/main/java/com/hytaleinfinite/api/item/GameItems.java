package com.hytaleinfinite.api.item;

import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The game's own blocks that hold items: chests and other containers, and the benches that work by
 * themselves, as the furnace does.
 */
final class GameItems {
    private GameItems() {}

    @Nullable
    static ItemPort find(World world, int x, int y, int z, @Nullable Direction side) {
        ItemContainerBlock chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
        if (chest != null) {
            // Loot that's still to be rolled, when a player first opens it, stays out of reach.
            String loot = chest.getDroplist();
            ItemContainer container = loot == null || loot.isBlank() ? chest.getItemContainer() : null;
            return container == null ? null : new ItemLookup.Saved(ContainerPort.of(container),
                world, x, y, z, ItemContainerBlock.getComponentType(), chest);
        }
        ProcessingBenchBlock bench = BlockModule.getComponent(ProcessingBenchBlock.getComponentType(), world, x, y, z);
        if (bench != null) {
            ItemPort port = bench(bench, side);
            return port == null ? null : new ItemLookup.Saved(new BenchPort(port, world, x, y, z),
                world, x, y, z, ProcessingBenchBlock.getComponentType(), bench);
        }
        return null;
    }

    /**
     * A furnace's port: what it makes comes out, and what goes in goes where it can be used. From
     * above that's something to work on first; from its sides, fuel first. Nothing goes in from
     * below.
     */
    @Nullable
    private static ItemPort bench(ProcessingBenchBlock bench, @Nullable Direction side) {
        ItemContainer input = bench.getInputContainer();
        ItemContainer fuel = bench.getFuelContainer();
        ItemContainer output = bench.getOutputContainer();
        List<ItemContainer> into = new ArrayList<>();
        if (side != Direction.DOWN) {
            boolean fuelFirst = side != null && side != Direction.UP;
            if (fuelFirst && fuel != null) {
                into.add(fuel);
            }
            if (input != null) {
                into.add(input);
            }
            if (!fuelFirst && fuel != null) {
                into.add(fuel);
            }
        }
        List<ItemContainer> outOf = output == null ? List.of() : List.of(output);
        return into.isEmpty() && outOf.isEmpty() ? null : new ContainerPort(List.copyOf(into), outOf);
    }

    /** A bench's port: putting things in, or making room in it, sets it to work (see {@link Benches}). */
    private record BenchPort(ItemPort port, World world, int x, int y, int z) implements ItemPort {
        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            int done = port.insert(stack, simulate);
            if (!simulate && done > 0) {
                Benches.changed(world, x, y, z);
            }
            return done;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            ItemStack taken = port.extract(max, filter, simulate);
            if (!simulate && taken != null) {
                Benches.changed(world, x, y, z);
            }
            return taken;
        }

        @Override
        public boolean canInsert() {
            return port.canInsert();
        }

        @Override
        public boolean canExtract() {
            return port.canExtract();
        }
    }
}
