package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.UUID;
import static com.hytaleinfinite.api.world.BlockPos.pack;

/** A placed shell owns the balance. Ports never cache cargo or keep a detached cell alive. */
final class PackPorts {
    private PackPorts() {}

    static void register() {
        FluidLookup.registerComponent(PlacedPack.type);
        EnergyLookup.registerProvider((world, x, y, z, face) -> {
            var owner = BlockEntities.get(PlacedPack.type, world, x, y, z);
            if (owner == null || !owner.live(world, pack(x, y, z), face, null)) return null;
            var cell = PackUnit.of(Pack.read(owner.slot().get()), Fitting.CELL);
            if (cell == null || !cell.allows(face) || !cell.input() && !cell.output()) return null;
            return new Power(owner, world, pack(x, y, z), face, cell.id);
        });
        Registrations.undo(Rechargeable.register(PackPorts::charger));
    }

    /** A charger can only credit a fitted cell. Its result is still the original pack with all cargo. */
    static Rechargeable charger(ItemStack shell) {
        if (!Pack.isPack(shell)) return null;
        var cell = PackUnit.of(Pack.read(shell), Fitting.CELL);
        if (cell == null || !cell.input()) return null;
        return new Rechargeable(cell.stored, cell.capacity(), cell.rate(), false, amount -> {
            var bag = Pack.read(shell);
            var copy = PackUnit.of(bag, Fitting.CELL);
            if (copy == null || amount < copy.stored || amount > copy.capacity()) return null;
            copy.stored = amount;
            return copy.save(bag) ? bag.write(shell) : null;
        });
    }

    /** One operation per pulse in socket order. A completed container never immediately reverses. */
    static ItemStack service(Slot slot, java.util.function.BooleanSupplier live) {
        var original = slot.get();
        var bag = Pack.read(original);
        if (bag == null) return null;
        for (short i=0; i<bag.sockets().getCapacity(); i++) {
            var type = Fitting.type(bag.sockets().getItemStack(i));
            var unit = PackUnit.of(bag, type);
            if (unit != null && unit.automatic && unit.service(bag, (short) unit.slot, true)) {
                var next = bag.write(original);
                return next != null && live.getAsBoolean() && slot.replace(original, next) ? next : null;
            }
        }
        return null;
    }

    private record Power(PlacedPack owner, World world, long pos, Direction face, UUID token) implements EnergyStorage {
        private PackUnit cell(Pack pack) {
            if (!owner.live(world, pos, face, null)) return null;
            var u = PackUnit.of(pack, Fitting.CELL);
            return u != null && token.equals(u.id) && u.allows(face) ? u : null;
        }
        private PackUnit current() { return cell(Pack.read(owner.slot().get())); }
        @Override public long getAmount() { var c = current(); return c == null ? 0 : c.stored; }
        @Override public long getCapacity() { var c = current(); return c == null ? 0 : c.capacity(); }
        @Override public boolean canInsert() { var c = current(); return c != null && c.input(); }
        @Override public boolean canExtract() { var c = current(); return c != null && c.output(); }
        @Override public long insert(long n, boolean simulate) { return transfer(n, true, simulate); }
        @Override public long extract(long n, boolean simulate) { return transfer(n, false, simulate); }
        private long transfer(long n, boolean into, boolean simulate) {
            var shell = owner.slot().get();
            var bag = Pack.read(shell);
            var c = cell(bag);
            if (c == null || n <= 0 || !(into ? c.input() : c.output())) return 0;
            long moved = Math.min(Math.min(n, c.rate()), into ? c.capacity() - c.stored : c.stored);
            if (moved <= 0) return 0;
            c.stored += into ? moved : -moved;
            if (!c.save(bag)) return 0;
            var result = bag.write(shell);
            return result != null && cell(Pack.read(shell)) != null && owner.slot().get() == shell
                && (simulate || owner.updateLevels(shell, result)) ? moved : 0;
        }
    }

    /** A single tank object is shared by all its faces for FluidLookup.identity. */
    static final class Tank implements FluidPort {
        private final PlacedPack owner;
        private final World world;
        private final long pos;
        private boolean sending;

        boolean sending() { return sending; }

        Tank(PlacedPack owner, World world, long pos) {
            this.owner = owner;
            this.world = world;
            this.pos = pos;
        }

        FluidPort view(Direction face) {
            var u = current();
            if (u == null || !u.allows(face) || !u.input() && !u.output()) return null;
            var id = u.id;
            int flow = u.flow;
            return FluidStore.gated(this, () -> {
                var current = current();
                return current != null && id.equals(current.id) && current.flow == flow && current.allows(face)
                    && owner.live(world, pos, face, null);
            }, u.input(), u.output());
        }

        private PackUnit current() {
            return owner.live(world, pos, null, null) ? PackUnit.of(Pack.read(owner.slot().get()), Fitting.TANK) : null;
        }
        @Override public String fluid() { var u = current(); return u == null ? "" : u.liquid; }
        @Override public int amount() { var u = current(); return u == null ? 0 : (int) u.stored; }
        @Override public int capacity() { var u = current(); return u == null ? 0 : u.capacity(); }
        @Override public int insert(String liquid, int n, boolean simulate) { return transfer(liquid, n, true, simulate); }
        @Override public int extract(String liquid, int n, boolean simulate) { return transfer(liquid, n, false, simulate); }

        /** Reserve the shell during settlement. Its output face may be unable to take a refund. */
        @Override public int sendFluid(String liquid, int max, java.util.function.IntUnaryOperator receive) {
            if (sending || max <= 0 || !owner.live(world, pos, null, null)) return 0;
            var shell = owner.slot().get();
            var bag = Pack.read(shell);
            var unit = PackUnit.of(bag, Fitting.TANK);
            if (unit == null || !unit.output() || unit.stored <= 0 || !unit.liquid.equals(liquid)) return 0;
            long before = unit.stored;
            int offered = (int) Math.min(before, max);
            var full = level(shell, bag, unit, liquid, before - offered);
            if (full == null || !owner.live(world, pos, null, null) || owner.slot().get() != shell) return 0;
            sending = true;
            try {
                int paid = receive.applyAsInt(offered);
                if (paid <= 0 || paid > offered) return 0;
                var after = paid == offered ? full : level(shell, bag, unit, liquid, before - paid);
                if (after == null || !owner.updateLevels(shell, after))
                    throw new IllegalStateException("Reserved Stowage pack changed while settling a fluid delivery");
                return paid;
            } finally {
                sending = false;
            }
        }

        private static ItemStack level(ItemStack shell, Pack bag, PackUnit unit, String liquid, long amount) {
            unit.stored = amount;
            unit.liquid = amount == 0 ? "" : liquid;
            return unit.save(bag) ? bag.write(shell) : null;
        }

        private int transfer(String liquid, int n, boolean into, boolean simulate) {
            if (!owner.live(world, pos, null, null) || n <= 0 || !PackUnit.fluid(liquid)) return 0;
            var shell = owner.slot().get();
            var bag = Pack.read(shell);
            var u = PackUnit.of(bag, Fitting.TANK);
            if (u == null || !(into ? u.input() : u.output()) || u.stored > 0 && !u.liquid.equals(liquid)) return 0;
            int moved = (int) Math.min(n, into ? u.capacity() - u.stored : u.stored);
            if (moved <= 0) return 0;
            var result = level(shell, bag, u, liquid, u.stored + (into ? moved : -moved));
            return result != null && owner.live(world, pos, null, null) && owner.slot().get() == shell
                && (simulate || owner.updateLevels(shell, result)) ? moved : 0;
        }
    }
}
