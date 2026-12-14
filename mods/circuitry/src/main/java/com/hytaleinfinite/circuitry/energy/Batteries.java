package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Each tick: every battery gives energy to what's on those of its sides that export, and shows its
 * charge in the cells on its sides, lit from the bottom up. The battery's states {@code Charge_1}
 * to {@code Charge_8} each light that many rows; its default state lights none.
 */
public final class Batteries {
    public static final String HIGH_CAPACITY = "Circuitry_High_Capacity_Battery";
    /** Rows of cells on each side of a battery. */
    public static final int CELLS = 8;
    /** What a battery's states are called, before the rows they light. */
    public static final String CHARGE_STATE = "Charge_";

    private static ComponentType<ChunkStore, Battery> type;

    private final BlockTracker batteries;

    public Batteries(@Nonnull ComponentType<ChunkStore, Battery> componentType, @Nonnull BlockTracker batteries) {
        type = componentType;
        this.batteries = batteries;
    }

    /** The battery at a block, or null if there's none. */
    @Nullable
    public static Battery at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /**
     * Rows lit for a charge: one for each eighth, rounded up, so any energy at all lights the first;
     * all of them only once the battery is full.
     */
    public static int cells(long energy, long capacity) {
        if (energy <= 0 || capacity <= 0) {
            return 0;
        }
        if (energy >= capacity) {
            return CELLS;
        }
        double rows = Math.ceil((double) energy * CELLS / capacity);
        return (int) Math.max(1, Math.min(CELLS - 1, rows));
    }

    /** The state that lights {@code cells} rows. */
    public static String state(int cells) {
        return cells <= 0 ? Blocks.DEFAULT_STATE : CHARGE_STATE + Math.min(cells, CELLS);
    }

    public void tick(@Nonnull World world) {
        for (long pos : batteries.positions(world)) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Battery battery = at(world, x, y, z);
            if (battery == null) {
                continue;
            }
            battery.tick();
            long given = EnergyLookup.pushToNeighbours(world, x, y, z, Math.min(battery.getAmount(), battery.maxTransfer()));
            if (given > 0) {
                battery.extract(given, false);
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, state(cells(battery.getAmount(), battery.getCapacity())));
        }
    }
}
