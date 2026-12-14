package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Each tick: every battery gives energy to what's on those of its sides that export, and shows its
 * charge in the cells on its sides, lit from the bottom up. The battery's states {@code Charge_1}
 * to {@code Charge_8} each light that many rows; its default state lights none.
 */
public final class Batteries {
    public static final String LARGE = "Circuitry_Large_Battery";
    public static final String CAPACITOR = "Circuitry_Capacitor";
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

    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Battery b = at(world, x, y, z);
        if (b == null || !b.large() || !Assemblies.isReady(world, x, y, z)) {
            return;
        }
        lines.add(Integer.bitCount(b.expansionMask()) + " / 8 Capacitors · fit to the front or back");
        lines.add("In up to " + Format.number(b.inputLimit()) + " · out up to " + Format.number(b.outputLimit()) + " E per tick");
        if (b.getAmount() > b.fittedCapacity()) {
            lines.add("Charging paused until below " + Format.number(b.fittedCapacity()) + " E");
        }
    }

    /** Read the two 2 by 2 banks of sockets in model space, even if the controller is turned. */
    private static int sockets(World world, int x, int y, int z) {
        var rotation = Blocks.rotation(world, x, y, z);
        int mask = 0;
        for (int i = 0; i < Battery.SOCKETS; i++) {
            var offset = Blocks.rotate(rotation, i & 1, (i >> 1) & 1, i < 4 ? 1 : -1);
            int sx = x + offset.x;
            int sy = y + offset.y;
            int sz = z + offset.z;
            var type = Blocks.type(world, sx, sy, sz);
            if (type != null && CAPACITOR.equals(type.getId()) && socketOwner(world, sx, sy, sz) == BlockPos.pack(x, y, z)) {
                mask |= 1 << i;
            }
        }
        return mask;
    }

    /** A socket on a completed bank takes priority over a nearby processor. */
    public static boolean hasSocket(World world, int x, int y, int z) {
        return socketOwner(world, x, y, z) != Long.MAX_VALUE;
    }

    /** If two banks face the same capacitor, a stable position order gives it to just one. */
    private static long socketOwner(World world, int x, int y, int z) {
        long owner = Long.MAX_VALUE;
        for (Direction d : Direction.ALL) {
            if (d.dy != 0) {
                continue;
            }
            long pos = Blocks.base(world, x + d.dx, y, z + d.dz);
            if (pos >= owner) {
                continue;
            }
            int bx = BlockPos.x(pos);
            int by = BlockPos.y(pos);
            int bz = BlockPos.z(pos);
            Battery other = at(world, bx, by, bz);
            if (other != null && other.large() && Assemblies.isReady(world, bx, by, bz)
                    && Direction.of(Blocks.rotate(Blocks.rotation(world, bx, by, bz), 0, 0, 1)).axis() == d.axis()) {
                owner = pos;
            }
        }
        return owner;
    }

    public void tick(@Nonnull World world) {
        for (long pos : batteries.positions(world)) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Battery battery = at(world, x, y, z);
            if (battery == null || (battery.large() && !Assemblies.isReady(world, x, y, z))) {
                continue;
            }
            if (battery.large() && battery.checkSockets()) {
                battery.setExpansionMask(sockets(world, x, y, z));
            }
            battery.tick();
            long given = EnergyLookup.pushToNeighbours(world, x, y, z, battery.extract(battery.outputLimit(), true));
            if (given > 0) {
                battery.extract(given, false);
                BlockEntities.markChanged(world, x, y, z);
            }
            int rows = cells(battery.getAmount(), battery.getCapacity());
            Blocks.setState(world, x, y, z, rows == 0 && battery.large() ? Assembly.BUILT : state(rows));
        }
    }
}
