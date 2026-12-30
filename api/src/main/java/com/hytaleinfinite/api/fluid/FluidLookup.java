package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Finds the fluid ports of loaded blocks. All lookups and transfers run on the world's thread. */
public final class FluidLookup {
    private static final List<ComponentType<ChunkStore, ? extends Component<ChunkStore>>> COMPONENTS =
        new CopyOnWriteArrayList<>();

    private FluidLookup() {}

    public static void registerComponent(@Nonnull ComponentType<ChunkStore, ? extends Component<ChunkStore>> type) {
        com.hytaleinfinite.api.Registrations.add(COMPONENTS, type);
    }

    @Nullable
    private static Direction face(FluidPorts ports, World world, int x, int y, int z, @Nullable Direction side) {
        return side != null && ports.localFluidFaces() ? side.toLocal(Blocks.rotation(world, x, y, z)) : side;
    }

    /** Resolves the controller for a multi-block machine and saves changes made through this port. */
    @Nullable
    public static FluidPort find(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        long base = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
        if (!Assemblies.isReady(world, bx, by, bz)) {
            return null;
        }
        for (ComponentType<ChunkStore, ? extends Component<ChunkStore>> type : COMPONENTS) {
            if (BlockEntities.get(type, world, bx, by, bz) instanceof FluidPorts ports) {
                var local = face(ports, world, bx, by, bz, side);
                FluidPort port = ports.fluidPort(local);
                return port == null ? null : new Saved(port, world, bx, by, bz, type, ports, side, local);
            }
        }
        return null;
    }

    /** Every reservoir behind a shared coupling. The returned ports have the same save behavior as find. */
    @Nonnull
    public static List<FluidPort> findAll(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        long base = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
        if (!Assemblies.isReady(world, bx, by, bz)) return List.of();
        for (var type : COMPONENTS) {
            if (BlockEntities.get(type, world, bx, by, bz) instanceof FluidPorts ports) {
                var local = face(ports, world, bx, by, bz, side);
                var raw = ports.fluidPorts(local);
                if (raw.isEmpty()) return List.of();
                if (raw.size() == 1) return List.of(new Saved(raw.getFirst(), world, bx, by, bz, type, ports, side, local));
                var result = new ArrayList<FluidPort>(raw.size());
                for (var port : raw) result.add(new Saved(port, world, bx, by, bz, type, ports, side, local));
                return result;
            }
        }
        return List.of();
    }

    /** Moves only what both ports agree to, with no intermediate buffer. */
    public static int move(@Nonnull FluidPort from, @Nonnull FluidPort to, int max) {
        if (max <= 0 || !from.canExtract() || !to.canInsert() || from.amount() <= 0 || identity(from) == identity(to)) {
            return 0;
        }
        String id = from.fluid();
        int offered = from.extract(id, Math.min(max, from.amount()), true);
        int accepted = offered > 0 ? to.insert(id, offered, true) : 0;
        if (accepted <= 0) {
            return 0;
        }
        int taken = from.extract(id, accepted, false);
        return taken > 0 ? to.insert(id, taken, false) : 0;
    }

    /** Opaque identity shared by wrappers and faces of a single reservoir. Use the original port for I/O. */
    @Nonnull
    public static Object identity(@Nonnull FluidPort port) {
        return FluidStore.storage(port instanceof Saved saved ? saved.port() : port);
    }

    /** Use the physical provider's bank identity behind saved, directional and permission wrappers. */
    @Nonnull
    public static Object storageKey(@Nonnull FluidPort port, long adjacentBase) {
        return ((FluidPort) identity(port)).storageKey(adjacentBase);
    }

    /** A saved coupling is valid only while the same component serves the same local face.
     * Turning a block in place can preserve its component and change the exposed reservoir. */
    private record Saved(FluidPort port, World world, int x, int y, int z,
                         ComponentType<ChunkStore, ? extends Component<ChunkStore>> type, FluidPorts owner,
                         @Nullable Direction side, @Nullable Direction localSide) implements FluidPort {
        private boolean available() {
            return BlockEntities.get(type, world, x, y, z) == owner && Assemblies.isReady(world, x, y, z)
                && face(owner, world, x, y, z, side) == localSide;
        }

        @Override @Nonnull public String fluid() { return available() ? port.fluid() : ""; }
        @Override public int amount() { return available() ? port.amount() : 0; }
        @Override public int capacity() { return available() ? port.capacity() : 0; }
        @Override public boolean canInsert() { return available() && port.canInsert(); }
        @Override public boolean canExtract() { return available() && port.canExtract(); }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            if (!available()) return 0;
            return changed(port.insert(id, amount, simulate), simulate);
        }

        @Override
        public int extract(@Nonnull String id, int amount, boolean simulate) {
            if (!available()) return 0;
            return changed(port.extract(id, amount, simulate), simulate);
        }

        @Override public Balance balance(java.util.UUID actor) {
            return available() ? port.balance(actor) : null;
        }

        @Override public boolean exchange(java.util.UUID actor, Balance expected, String id, int after) {
            if (!expected.accepts(id, after) || !(after > expected.amount() ? canInsert() : canExtract())
                    || !available() || !port.exchange(actor, expected, id, after)) return false;
            BlockEntities.markChanged(world, x, y, z);
            return true;
        }

        private int changed(int moved, boolean simulate) {
            if (moved > 0 && !simulate) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return moved;
        }
    }
}
