package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** One generator and the particular fittings on its live branches. All liquid stays in
 * the individual jackets. Replacing a branch invalidates its old aggregate ports. */
record BoilerRack(World world, long base, Component<ChunkStore> owner, long[] parts, List<Seat> seats) {
    record Seat(long pos, Direction support, SteamBoiler jacket, List<UpgradeRack.Contact> path) {}

    static boolean canFit(World world, long support) {
        var block = Blocks.withoutState(Blocks.type(world, x(support), y(support), z(support)));
        if (block == null || !UpgradeRack.extendsRack(MachineModule.kind(block.getId()))) return false;
        Long root = UpgradeRack.controller(world, support);
        if (root == null) return false;
        int x = x(root), y = y(root), z = z(root);
        var machine = Generators.at(world, x, y, z);
        boolean large = machine != null && machine.large();
        if (!large && CompactGenerators.at(world, x, y, z) == null) return false;
        var rack = UpgradeRack.previewGenerator(world, root);
        for (long pad : rack.pads()) {
            if (pad != support) continue;
            var face = large ? Generators.front(world, x, y, z) : CompactGenerators.socketFace(world, x, y, z);
            var installed = find(world, root, face, large, rack);
            return rack.used() + (installed == null ? 0 : installed.seats.size()) < rack.limit();
        }
        return false;
    }

    @Nullable static SteamBoiler.Jackets jackets(World world, long base, Direction face, boolean large, UpgradeRack modules) {
        var rack = find(world, base, face, large, modules);
        if (rack == null) return null;
        for (var seat : rack.seats) seat.jacket.connect(rack, seat);
        return new SteamBoiler.Jackets(rack.seats.size(), rack.available(null, "Heat", true));
    }

    @Nullable static BoilerRack find(World world, long base, Direction face, boolean large, UpgradeRack modules) {
        long near = BlockPos.offset(base, face);
        long far = large ? BlockPos.pack(x(base) - 3 * face.dx, y(base), z(base) - 3 * face.dz)
            : BlockPos.offset(near, Direction.UP);
        var seats = new ArrayList<Seat>(2);
        add(world, base, seats, near, face, false);
        add(world, base, seats, far, large ? face.opposite() : face, false);
        for (long pad : modules.pads()) {
            for (var side : Direction.ALL) {
                if (modules.used() + seats.size() >= modules.limit()) break;
                add(world, base, seats, BlockPos.offset(pad, side), side, true);
            }
        }
        if (seats.isEmpty()) return null;
        var owner = large ? Generators.at(world, x(base), y(base), z(base))
            : CompactGenerators.at(world, x(base), y(base), z(base));
        if (owner == null) return null;
        var rack = new BoilerRack(world, base, owner, Assemblies.parts(world, base), List.copyOf(seats));
        var previous = seats.getFirst().jacket.rack;
        return rack.equals(previous) ? previous : rack;
    }

    private static void add(World world, long base, List<Seat> seats, long pos, Direction face, boolean extension) {
        var jacket = SteamTurbines.boiler(world, x(pos), y(pos), z(pos));
        if (jacket == null || MachineModule.outward(world, x(pos), y(pos), z(pos)) != face) return;
        var support = face.opposite();
        var path = extension ? UpgradeRack.branch(world, BlockPos.offset(pos, support), support, base)
            : List.<UpgradeRack.Contact>of();
        if (path != null && (!extension || !path.isEmpty())) seats.add(new Seat(pos, support, jacket, path));
    }

    boolean paused(Seat seat) {
        return SignalInputs.level(world, x(seat.pos), y(seat.pos), z(seat.pos)) > 0;
    }

    boolean live() {
        int x = x(base), y = y(base), z = z(base);
        if (!Assemblies.isReady(world, x, y, z) || Assemblies.parts(world, base) != parts
            || owner != (owner instanceof Generator ? Generators.at(world, x, y, z) : CompactGenerators.at(world, x, y, z)))
            return false;
        for (var seat : seats) {
            long pos = seat.pos;
            if (seat.jacket.rack != this || seat.jacket.checking
                || SteamTurbines.boiler(world, x(pos), y(pos), z(pos)) != seat.jacket
                || MachineModule.outward(world, x(pos), y(pos), z(pos)) != seat.support.opposite()) return false;
            for (var step : seat.path) {
                if (!step.equals(UpgradeRack.Contact.read(world, step.pos(), step.face()))) return false;
            }
        }
        return true;
    }

    private boolean permits(long pos, Direction direction, String liquid, @Nullable UUID player) {
        var block = Blocks.type(world, x(pos), y(pos), z(pos));
        return block != null && MachinePermissions.check(new MachinePermissions.Contact(world, player,
            x(pos), y(pos), z(pos), direction, MachinePermissions.Kind.USE, SteamTurbines.BOILER,
            block, ItemStack.EMPTY, liquid)) != MachinePermissions.Decision.DENY;
    }

    private boolean permits(Seat seat, String liquid, @Nullable UUID player) {
        if (!permits(seat.pos, seat.support, liquid, player)) return false;
        for (var contact : seat.path) if (!permits(contact.pos(), contact.face(), liquid, player)) return false;
        return true;
    }

    private boolean unchanged() {
        if (!live()) return false;
        // The assembly index may not know about a break until its next tick.
        for (long frame : parts) {
            if (!Blocks.state(world, x(frame), y(frame), z(frame)).startsWith(Assembly.BUILT)) return false;
        }
        int x = x(base), y = y(base), z = z(base);
        boolean large = owner instanceof Generator;
        var face = large ? Generators.front(world, x, y, z) : CompactGenerators.socketFace(world, x, y, z);
        return this == find(world, base, face, large, UpgradeRack.previewGenerator(world, base));
    }

    /** Pipes prefer their local jacket. Signals isolate branches but leave local contents
     * accessible. The hand gauge can still recover unspent water from a stopped generator. */
    private List<Seat> available(@Nullable Seat local, String liquid, boolean heat) {
        return available(local, liquid, heat, null);
    }

    private List<Seat> available(@Nullable Seat local, String liquid, boolean heat, @Nullable UUID player) {
        if (!live()) return List.of();
        var route = new ArrayList<Seat>(seats.size());
        if (local != null) route.add(local);
        boolean stopped = local != null && (local.jacket.paused() || paused(local));
        if (!stopped) {
            for (var seat : seats) {
                if (seat == local) continue;
                if ((heat || local != null) && (seat.jacket.paused() || paused(seat))) continue;
                route.add(seat);
            }
        }
        if (!MachinePermissions.registered() || route.isEmpty()) return route;
        boolean cross = local != null && route.size() > 1;
        if (player == null && !cross && route.stream().allMatch(s -> s.path.isEmpty())) return route;

        // A policy may itself inspect this tank, take down an extender or replace the controller.
        // Lock every member and verify the original complete quote before paying either side.
        long[] previous = new long[seats.size()];
        for (int i = 0; i < seats.size(); i++) {
            var seat = seats.get(i);
            previous[i] = stock(seat);
            seat.jacket.checking = true;
        }
        try {
            boolean common = permits(base, route.getFirst().support, liquid, player)
                && (local == null || permits(local, liquid, player));
            route.removeIf(seat -> {
                if (player == null && seat.path.isEmpty() && (seat == local || !cross)) return false;
                return !common || seat != local && !permits(seat, liquid, player);
            });
        } finally {
            for (var seat : seats) seat.jacket.checking = false;
        }
        if (!unchanged()) return List.of();
        for (int i = 0; i < seats.size(); i++) if (previous[i] != stock(seats.get(i))) return List.of();
        return route;
    }

    private long stock(Seat seat) {
        return ((long) seat.jacket.water().amount() << 16) | ((long) seat.jacket.steam().amount() << 1)
            | (paused(seat) ? 1 : 0);
    }

    interface Gauge extends FluidPort { BoilerRack rack(); }

    /** Authorize the complete route once before replacing the held vessel. No policy callback during payment. */
    @Nullable FluidPort handFeed(UUID player, boolean steam) {
        if (player == null || !unchanged()) return null;
        var seats = available(null, steam ? "Steam" : "Water", true, player);
        return seats.isEmpty() ? null : port(null, steam, seats);
    }

    /** Null selects the generator's read-only recovery gauge. */
    FluidPort port(@Nullable Seat local, boolean steam) {
        return port(local, steam, null);
    }

    private FluidPort port(@Nullable Seat local, boolean steam, @Nullable List<Seat> hand) {
        return new Gauge() {
            private final String id = steam ? "Steam" : "Water";
            private final long quote = hand == null ? 0 : world.getTick();
            private boolean spent;
            @Override public BoilerRack rack() { return BoilerRack.this; }
            private List<Seat> route() {
                return hand == null ? available(local, id, false) : hand;
            }
            private FluidPort store(Seat seat) {
                if (steam) return hand == null ? seat.jacket.steam() : seat.jacket.steamFill();
                return local == null && hand == null ? seat.jacket.waterReturn() : seat.jacket.water();
            }
            @Override public boolean canInsert() {
                return (local != null && !steam || hand != null && !spent && quote == world.getTick()) && live();
            }
            @Override public boolean canExtract() { return hand == null && (local == null || steam) && live(); }
            @Override public @Nonnull String fluid() { return amount() == 0 ? "" : id; }
            @Override public int amount() {
                int total = 0;
                for (var seat : route()) total += store(seat).amount();
                return total;
            }
            @Override public int capacity() {
                int total = 0;
                for (var seat : route()) total += store(seat).capacity();
                return total;
            }
            @Override public int insert(@Nonnull String fluid, int amount, boolean simulate) {
                return canInsert() && id.equals(fluid) ? transfer(amount, simulate, false) : 0;
            }
            @Override public int extract(@Nonnull String fluid, int amount, boolean simulate) {
                return canExtract() && id.equals(fluid) ? transfer(amount, simulate, true) : 0;
            }
            private int transfer(int amount, boolean simulate, boolean draw) {
                if (amount <= 0) return 0;
                int left = amount;
                if (hand != null && !simulate) spent = true;
                for (var seat : route()) {
                    var store = store(seat);
                    int moved = draw ? store.extract(id, left, simulate) : store.insert(id, left, simulate);
                    if (moved > 0 && !simulate) BlockEntities.markChanged(world, x(seat.pos), y(seat.pos), z(seat.pos));
                    left -= moved;
                    if (left == 0) break;
                }
                return amount - left;
            }
        };
    }
}
