package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.circuitry.transmission.DroneStation.Status;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Each world publishes readouts, never its live station or inventory. The destination claims a
 * single immutable consignment. Withdrawing an offer and accepting it are mutually exclusive. */
final class DroneExchange {
    private DroneExchange() {}

    record Peer(String world, long position, long key, long receipt) {}
    private record Address(String world, long position, long key) {}
    private record State(long updated, boolean stopped, boolean stowed, int channel, String filter, boolean occupied,
                         boolean fluid, String type, int volume, boolean outgoing, boolean landing, float progress,
                         float duration, ItemStack sample, int count, String liquid, int amount,
                         @Nullable Parcel offered, @Nullable UUID relayOperator, @Nullable UUID approved) {}

    private static final ConcurrentHashMap<Address, State> LIVE = new ConcurrentHashMap<>();
    private static final long EXPIRY = 3_000_000_000L;

    static String[] save(DroneStation pad) {
        return pad.remotes.stream().map(p -> p.position + "," + p.key + "," + p.receipt + "," + p.world).toArray(String[]::new);
    }

    static void restore(DroneStation pad, String[] data) {
        pad.remotes.clear();
        for (String record : data) {
            if (record == null) continue;
            var fields = record.split(",", 4);
            if (fields.length != 4 || fields[3].isBlank()) continue;
            try {
                long key = Long.parseLong(fields[1]);
                if (key != 0 && pad.indexOf(key) < 0) pad.remotes.add(new Peer(fields[3],
                    Long.parseLong(fields[0]), key, Long.parseLong(fields[2])));
            } catch (NumberFormatException ignored) {
                // A damaged address cannot become an implicit connection to a new pad.
            }
        }
    }

    /** Only snapshots cross threads, with the paid sender retaining escrow until receipt. */
    static final class Parcel {
        private final long ticket;
        private final int channel;
        private final List<DroneStation.Cargo> stacks;
        private final String fluid;
        private final int amount;
        private final float duration;
        private final List<String> stops;
        @Nullable private final UUID relayOperator;
        private boolean withdrawn, accepted;

        Parcel(DroneStation source, boolean direct) {
            ticket = source.ticket;
            channel = source.address();
            stacks = source.payload();
            stops = source.path;
            relayOperator = source.forwarding() ? source.relayOperator : null;
            fluid = source.liquid.fluid();
            amount = source.liquid.amount();
            duration = direct ? source.duration() : 0;
        }

        synchronized boolean withdraw() {
            withdrawn = true;
            return accepted;
        }

        synchronized boolean accepted() { return accepted; }

        synchronized boolean receive(DroneStation dest, Peer sender) {
            if (withdrawn || accepted) return false;
            if (sender.receipt == ticket) {
                accepted = true;
                return false;
            }
            if (dest.landing() || duration > 0 && dest.carrying()
                    || dest.address() != channel || !stacks.isEmpty() && !dest.output().isEmpty()
                    || amount > 0 && (!dest.fluidEnabled() || dest.take.insert(fluid, amount, true) != amount)) return false;
            for (var cargo : stacks) {
                if (!dest.filter().isEmpty() && !dest.filter().equals(cargo.stack().getItemId())) return false;
            }
            int index = dest.remotes.indexOf(sender);
            if (index < 0) return false;
            if (duration > 0) {
                dest.reserve(sender.key, ticket, duration, stacks, fluid, amount, stops);
            } else {
                dest.arriving(stops);
                for (var cargo : stacks) cargo.store(dest.output());
                if (amount > 0) dest.take.insert(fluid, amount, false);
            }
            dest.remotes.set(index, new Peer(sender.world, sender.position, sender.key, ticket));
            accepted = true;
            return true;
        }
    }

    static LinkTool.Result connect(World world, long pos, DroneStation pad, World first, long from, long hit, long expires,
                                   WeakReference<?> expected, UUID player) {
        if (!first.isAlive() || first == world || expected.get() == null) return LinkTool.Result.MISSING;
        for (var peer : pad.remotes) {
            if (peer.world.equals(first.getName()) && peer.position == from) {
                remove(world, pos, pad, peer, true);
                return LinkTool.Result.UNLINKED;
            }
        }
        long key = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        var target = new Peer(first.getName(), from, key, 0);
        var back = new Peer(world.getName(), pos, key, 0);
        pad.remotes.add(target);
        if (!pad.carrying()) pad.route(pos);
        changed(world, pos);
        first.execute(() -> {
            var source = station(first, from);
            if (source == null || source.links != expected.get() || first.getTick() >= expires || !ready(first, from)
                    || !LinkTool.permitted(first, hit, from, player)) {
                forget(back);
                return;
            }
            source.remotes.add(back);
            if (!source.carrying()) source.route(from);
            changed(first, from);
        });
        return LinkTool.Result.LINKED;
    }

    private static void forget(Peer other) {
        var world = Universe.get().getWorld(other.world);
        if (world == null || !world.isAlive()) return;
        world.execute(() -> {
            var at = station(world, other.position);
            if (at == null) return;
            for (var peer : at.remotes) if (peer.key == other.key) {
                remove(world, other.position, at, peer, false);
                return;
            }
        });
    }

    static void remove(World world, long pos, DroneStation pad, Peer peer, boolean both) {
        LIVE.remove(new Address(world.getName(), pos, peer.key));
        if (pad.active == peer.key) pad.cancel();
        pad.remotes.remove(peer);
        if (both) forget(peer);
        if (!pad.carrying()) pad.cancel();
        changed(world, pos);
    }

    static void close(World world, long pos, DroneStation pad, boolean broken) {
        pad.settle();
        for (var peer : pad.remotes) {
            LIVE.remove(new Address(world.getName(), pos, peer.key));
            if (broken) forget(peer);
        }
    }

    @Nullable private static State lookup(Peer peer) {
        var remote = LIVE.get(new Address(peer.world, peer.position, peer.key));
        return remote == null || System.nanoTime() - remote.updated > EXPIRY ? null : remote;
    }

    /** A disconnected socket can be retired only after its loaded world confirms replacement. */
    private static void verify(World world, long pos, Peer peer) {
        if (Math.floorMod(world.getTick() ^ peer.key, 150) != 0) return;
        var other = Universe.get().getWorld(peer.world);
        if (other == null || !other.isAlive()) return;
        var back = new Peer(world.getName(), pos, peer.key, 0);
        other.execute(() -> {
            var pad = station(other, peer.position);
            if (pad == null ? gone(other, peer.position, true) : pad.indexOf(peer.key) < 0) forget(back);
        });
    }

    static void publish(World world, long pos, DroneStation pad, boolean ready) {
        boolean stop = !ready || paused(world, pos, pad);
        if (stop) pad.settle();
        for (var peer : List.copyOf(pad.remotes)) {
            var key = new Address(world.getName(), pos, peer.key);
            if (!ready) {
                LIVE.remove(key);
                continue;
            }
            boolean going = pad.active == peer.key && pad.carrying();
            // Keep permission callbacks on the world that owns the destination. A stale
            // acknowledgement alone never authorizes an actual delivery (see receive).
            var other = lookup(peer);
            UUID approved = other == null ? null : other.relayOperator;
            if (approved != null && (stop || !pad.stowed() || !DroneGuard.permitted(world, pos, pad, approved))) approved = null;
            if (pad.interrupted) return;
            UUID relay = pad.relayKey == peer.key && pad.forwarding() ? pad.relayOperator : null;
            boolean held = pad.landing() || pad.carrying() && pad.indexOf(pad.active) < 0;
            LIVE.put(key, new State(System.nanoTime(), stop, pad.stowed(), pad.address(), pad.filter(), held || !pad.output().isEmpty(),
                !held && pad.fluidEnabled(), pad.take.fluid(), pad.take.amount(), going,
                pad.landing() && pad.active == peer.key, pad.progress(), pad.duration(),
                pad.cargo(), pad.cargoCount(), pad.fluidType(), pad.fluidCargo(), going ? pad.parcel : null, relay, approved));
        }
    }

    static boolean available(World world, long pos, DroneStation pad) {
        boolean found = false;
        for (var peer : pad.remotes) {
            var remote = lookup(peer);
            if (remote == null) verify(world, pos, peer);
            else if (!remote.stopped) found = true;
        }
        return found;
    }

    /** Reserve at most one receiving hatch. Conflicting parcels stay at the sending pad until clear. */
    static boolean receive(World world, long pos, DroneStation pad) {
        if (pad.interrupted || station(world, pos) != pad || paused(world, pos, pad) || pad.receiving()
                || pad.carrying() && pad.indexOf(pad.active) < 0) return false;
        for (var peer : List.copyOf(pad.remotes)) {
            var state = lookup(peer);
            if (state != null && state.landing && !pad.carrying()) {
                pad.select(pos, pad.indexOf(peer.key));
                pad.preview(state.progress, state.duration, state.sample, state.count, state.liquid, state.amount, state.stopped);
                return true;
            }
            if (state == null || !state.outgoing || state.stopped || state.channel != pad.address()) continue;
            if (state.offered != null && state.offered.relayOperator != null) {
                boolean accepted = DroneGuard.permitted(world, pos, pad, state.offered.relayOperator);
                if (pad.interrupted) return false;
                var current = lookup(peer);
                if (!accepted || current == null || current.stopped || !current.outgoing
                        || current.offered != state.offered || current.channel != pad.address()) continue;
            }
            if (state.offered != null && state.offered.receive(pad, peer)) {
                changed(world, pos);
                if (pad.landing()) {
                    pad.select(pos, pad.indexOf(peer.key));
                } else {
                    sound(world, pos, "Drone_Land");
                    if (!pad.carrying()) pad.status = Status.IDLE;
                }
                return true;
            }
            if (!pad.carrying() && state.offered == null) {
                pad.select(pos, pad.indexOf(peer.key));
                pad.inbound(state.progress, state.duration, state.sample, state.count, state.liquid, state.amount);
                pad.status = Status.RECEIVING;
                return true;
            }
        }
        return false;
    }

    static boolean dispatch(World world, long pos, DroneStation pad, int index) {
        var peer = pad.remotes.get(index - pad.links.count());
        var remote = lookup(peer);
        if (remote == null) {
            verify(world, pos, peer);
            pad.status = Status.UNLOADED;
        } else if (remote.stopped || paused(world, pos, pad)) {
            pad.status = Status.PAUSED;
        } else if (!remote.stowed) {
            pad.status = Status.STOWING;
        } else if (pad.direct() && remote.outgoing && !pad.carrying()) {
            return false;
        } else if (pad.address() != remote.channel) {
            pad.status = Status.ADDRESS;
        } else {
            var hold = DroneRelay.hold(world, pos, pad);
            if (pad.interrupted) return false;
            if (hold != null) pad.status = hold;
            else if (pad.forwarding() && !pad.relayOperator.equals(remote.approved)) pad.status = Status.RESTRICTED;
            else pad.status = pad.check(remote.filter, remote.occupied, remote.fluid, remote.type, remote.volume);
        }
        if (pad.status != Status.FLYING) {
            if (pad.parcel != null) pad.settle();
            return false;
        }
        if (!pad.carrying()) {
            pad.launch(world.getName(), pos);
            sound(world, pos, "Drone_Launch");
        }
        // Two simultaneous launches must never wait on each other's occupied manifest.
        // In that race finish these two paid trips with the normal paired handshake.
        if (remote.outgoing && pad.parcel != null && pad.parcel.duration > 0) {
            pad.settle();
            if (!pad.carrying()) {
                changed(world, pos);
                return true;
            }
        }
        if (pad.parcel == null) {
            boolean direct = pad.direct() && !remote.outgoing && pad.progress() == 0;
            if (direct || pad.advance(world.getTps())) pad.parcel = new Parcel(pad, direct);
            changed(world, pos);
        }
        return true;
    }
}
