package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.IntUnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Finds the fluid ports of loaded blocks. All lookups and transfers run on the world's thread. */
public final class FluidLookup {
    private static final List<ComponentType<ChunkStore, ? extends Component<ChunkStore>>> COMPONENTS =
        new CopyOnWriteArrayList<>();

    private static final System.Logger LOG = System.getLogger(FluidLookup.class.getName());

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

    /** Returns only the final receipt. A reserving sender keeps any refused volume
     * even if its output face cannot accept a return or its capacity has fallen. */
    public static int move(@Nonnull FluidPort from, @Nonnull FluidPort to, int max) {
        return move(from, to, max, () -> true);
    }

    /** Recheck the moving machine's own permissions and settings after the receiver quotes. */
    public static int move(@Nonnull FluidPort from, @Nonnull FluidPort to, int max, @Nonnull BooleanSupplier active) {
        if (max <= 0 || identity(from) == identity(to) || !from.canExtract() || !to.canInsert()) return 0;
        int limit = Math.min(max, from.amount());
        if (limit <= 0) return 0;
        return settle(from, to, from.fluid(), limit, active);
    }

    /** Move a particular liquid from a multi-output port. Its displayed amount
     * may describe a different liquid. Keep the selected ID for every step. */
    public static int move(@Nonnull FluidPort from, @Nonnull FluidPort to, @Nonnull String id, int max) {
        if (max <= 0 || identity(from) == identity(to) || !from.canExtract() || !to.canInsert()) return 0;
        return settle(from, to, id, max, () -> true);
    }

    private static int settle(FluidPort from, FluidPort to, String id, int limit, BooleanSupplier active) {
        if (id == null || id.isBlank()) return 0;
        int offered = from.extract(id, limit, true);
        if (offered <= 0 || offered > limit) return 0;
        int accepted = to.insert(id, offered, true);
        if (accepted <= 0 || accepted > offered || !active.getAsBoolean() || !to.canInsert() || !from.canExtract()) return 0;
        var payment = new Payment(to, id, accepted);
        int sent;
        try {
            sent = from.sendFluid(id, accepted, payment);
        } finally {
            payment.open = false;
        }
        if (sent == -1 && payment.paid < 0) return legacy(from, to, id, accepted, active);
        int paid = Math.max(0, payment.paid);
        if (paid != sent) LOG.log(System.Logger.Level.ERROR, "Inconsistent fluid reservation receipt for " + id);
        return paid;
    }

    /** One bounded callback. A delayed or repeated request must never issue a second payment. */
    private static final class Payment implements IntUnaryOperator {
        private final FluidPort to;
        private final String id;
        private final int limit;
        private boolean open = true;
        private int paid = -1;

        Payment(FluidPort to, String id, int limit) {
            this.to = to;
            this.id = id;
            this.limit = limit;
        }

        @Override public int applyAsInt(int amount) {
            if (!open) return 0;
            open = false;
            paid = 0;
            if (amount <= 0 || amount > limit || !to.canInsert()) return 0;
            int received = to.insert(id, amount, false);
            if (received >= 0 && received <= amount) paid = received;
            else LOG.log(System.Logger.Level.ERROR, "Invalid fluid receipt for " + id);
            return paid;
        }
    }

    // Existing third-party ports may lack reservations. Recheck the quote, respect the
    // original face on rollback and report any refusal. Never unwrap gates to force a refund.
    private static int legacy(FluidPort from, FluidPort to, String id, int accepted, BooleanSupplier active) {
        if (!to.canInsert()) return 0;
        int agreed = to.insert(id, accepted, true);
        if (agreed <= 0 || agreed > accepted || !active.getAsBoolean() || !to.canInsert() || !from.canExtract()) return 0;
        int taken = from.extract(id, agreed, false);
        if (taken <= 0) return 0;
        int paid = to.canInsert() ? to.insert(id, taken, false) : 0;
        if (paid < 0 || paid > taken) {
            LOG.log(System.Logger.Level.ERROR, "Invalid legacy fluid receipt for " + id);
            return 0;
        }
        if (paid < taken) {
            int missing = taken - paid;
            int returned = from.canInsert() ? StockTransfer.preserve(() -> from.insert(id, missing, false)) : 0;
            if (returned != missing) LOG.log(System.Logger.Level.ERROR,
                "Unreturned pump transfer of " + (missing - returned) + " mB of " + id
                + " from " + identity(from).getClass().getName() + " to " + identity(to).getClass().getName());
        }
        return paid;
    }

    /** Opaque identity shared by wrappers and faces of a single reservoir. Use the original port for I/O. */
    @Nonnull
    public static Object identity(@Nonnull FluidPort port) {
        FluidPort current = FluidStore.storage(port);
        while (current instanceof Saved saved) current = FluidStore.storage(saved.port());
        return current;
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

        @Override public int sendFluid(@Nonnull String id, int max, @Nonnull IntUnaryOperator receive) {
            return available() ? changed(port.sendFluid(id, max, receive), false) : 0;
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
