package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Map;
import javax.annotation.Nullable;

/** Read a machine without transferring anything or generating the contents of unopened loot chests. */
public final class SignalReadings {
    // Control Notes persist the ordinal. Append new modes after the existing measurements.
    public enum Kind { AUTO, ITEMS, FLUID, ENERGY, ACTIVITY, PROGRESS }

    /** Inventory amounts use filled slot equivalents, so each stack counts against its own limit. */
    public record Reading(Kind kind, double amount, double capacity, int signalOverride) {
        public Reading(Kind kind, double amount, double capacity) {
            this(kind, amount, capacity, -1);
        }

        public double fraction() {
            return capacity > 0 ? Math.clamp(amount / capacity, 0.0, 1.0) : 0;
        }

        /** Keep zero and full distinct from every partial load, even in large tanks. */
        public int percent() {
            double fill = fraction();
            return fill <= 0 ? 0 : fill >= 1 ? 100 : Math.clamp(Math.round(fill * 100), 1, 99);
        }

        /** A dial with numbered stages can expose the exact stage without changing its measured fraction. */
        public int level() {
            if (signalOverride >= 0) return Math.min(signalOverride, SignalInputs.MAX);
            double fill = fraction();
            return fill <= 0 ? 0 : 1 + (int) Math.floor((SignalInputs.MAX - 1) * fill);
        }
    }

    @FunctionalInterface
    public interface Provider {
        /** Receives base coordinates and a specific kind. Return null to use the standard reading. */
        @Nullable Reading read(World world, int x, int y, int z, Kind kind);
    }

    private static final Map<String, Provider> PROVIDERS = Registrations.table();
    private static final Map<String, Kind> PRIMARY = Registrations.table();
    private static final Kind[] PREFERENCE = {Kind.ITEMS, Kind.FLUID, Kind.ENERGY, Kind.ACTIVITY, Kind.PROGRESS};

    private SignalReadings() {}

    public static void register(String block, Provider provider) {
        if (!Registrations.add(PROVIDERS, block, provider)) {
            throw new IllegalArgumentException("Readings already registered for " + block);
        }
    }

    /** Prefer a specific measurement for automatic readers. Explicit requests can still see every channel. */
    public static void register(String block, Provider provider, Kind primary) {
        register(block, provider);
        if (primary != Kind.AUTO) Registrations.add(PRIMARY, block, primary);
    }

    /** A supported empty store measures zero. An unavailable measurement returns null. */
    @Nullable
    public static Reading read(World world, int x, int y, int z, Kind kind) {
        long base = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
        BlockType type = Blocks.withoutState(Blocks.type(world, bx, by, bz));
        if (type == null || Blocks.isClear(type) || !Assemblies.isReady(world, bx, by, bz)) {
            return null;
        }
        Provider provider = PROVIDERS.get(type.getId());
        if (kind != Kind.AUTO) {
            return measure(world, bx, by, bz, kind, provider);
        }
        Kind primary = PRIMARY.get(type.getId());
        if (primary != null) {
            var reading = measure(world, bx, by, bz, primary, provider);
            if (reading != null) return reading;
        }
        for (Kind choice : PREFERENCE) {
            if (choice == primary) continue;
            Reading reading = measure(world, bx, by, bz, choice, provider);
            if (reading != null) {
                return reading;
            }
        }
        return null;
    }

    @Nullable
    private static Reading measure(World world, int x, int y, int z, Kind kind, @Nullable Provider provider) {
        if (provider != null) {
            Reading reading = provider.read(world, x, y, z, kind);
            if (reading != null) {
                return reading;
            }
        }
        return switch (kind) {
            case ITEMS -> {
                ItemContainerBlock chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
                if (chest == null) {
                    var bench = BlockModule.getComponent(ProcessingBenchBlock.getComponentType(), world, x, y, z);
                    yield bench == null ? null : benchInventory(bench);
                }
                if (chest.getDroplist() != null && !chest.getDroplist().isBlank()) {
                    yield new Reading(kind, 0, 1);
                }
                yield inventory(chest.getItemContainer());
            }
            case FLUID -> {
                var port = FluidLookup.find(world, x, y, z, null);
                yield port != null && port.capacity() > 0 ? new Reading(kind, port.amount(), port.capacity()) : null;
            }
            case ENERGY -> {
                var storage = EnergyLookup.find(world, x, y, z, null);
                yield storage != null && storage.getCapacity() > 0 ? new Reading(kind, storage.getAmount(), storage.getCapacity()) : null;
            }
            default -> null;
        };
    }

    /** A furnace has three inventories. Weigh each slot equally, even when the trays differ in size. */
    @Nullable
    private static Reading benchInventory(ProcessingBenchBlock bench) {
        var input = bench.getInputContainer();
        var fuel = bench.getFuelContainer();
        var output = bench.getOutputContainer();
        int slots = capacity(input) + capacity(fuel) + capacity(output);
        return slots == 0 ? null : new Reading(Kind.ITEMS, fill(input) + fill(fuel) + fill(output), slots);
    }

    private static int capacity(@Nullable ItemContainer items) {
        return items == null ? 0 : items.getCapacity();
    }

    private static double fill(@Nullable ItemContainer items) {
        return items == null ? 0 : filledSlots(items, items.getCapacity());
    }

    public static Reading inventory(@Nullable ItemContainer items) {
        if (items == null || items.getCapacity() == 0) {
            return new Reading(Kind.ITEMS, 0, 1);
        }
        return new Reading(Kind.ITEMS, filledSlots(items, items.getCapacity()), items.getCapacity());
    }

    /** Count only slots enabled on this machine. A full stack or a single unstackable item counts as one. */
    public static double filledSlots(ItemContainer items, int slots) {
        double filled = 0;
        for (short i = 0; i < Math.min(slots, items.getCapacity()); i++) {
            ItemStack stack = items.getItemStack(i);
            if (!ItemStack.isEmpty(stack)) {
                filled += Math.min(1.0, (double) stack.getQuantity() / Math.max(1, stack.getItem().getMaxStack()));
            }
        }
        return filled;
    }
}
