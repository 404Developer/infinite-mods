package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.transmission.DroneStation.Status;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** A forwarding rule refers to an existing reciprocal link. Selecting a route neither edits
 * that link nor changes the round-robin order of normal departures. */
public final class DroneRelay {
    private DroneRelay() {}

    public record Destination(String world, long position, long key) {
        public String label() {
            return (world.isEmpty() ? "" : world + " ") + BlockPos.toString(position);
        }
    }

    @Nullable public static Destination active(DroneStation pad) {
        return pad.relayOperator == null ? null : at(pad, pad.indexOf(pad.relayKey));
    }

    @Nullable public static Destination cycle(DroneStation pad, @Nullable Destination from, int step) {
        int index = from == null ? -1 : pad.indexOf(from.key);
        return at(pad, Math.floorMod(index + 1 + step, pad.routes() + 1) - 1);
    }

    @Nullable private static Destination at(DroneStation pad, int i) {
        if (i < 0) return null;
        if (i < pad.links.count()) return new Destination("", pad.links.position(i), pad.links.key(i));
        var peer = pad.remotes.get(i - pad.links.count());
        return new Destination(peer.world(), peer.position(), peer.key());
    }

    /** Confirm both endpoints on their owning worlds. An old preview cannot select a
     * different peer after a reorder, replacement, unpair or competing edit. */
    public static void apply(World world, long hit, long pos, DroneStation pad, @Nullable Destination choice,
                             UUID operator, BooleanSupplier viewing, Consumer<Boolean> done) {
        long before = pad.relayKey, contact = pad.relayContact;
        UUID actor = pad.relayOperator;
        var localTarget = choice != null && choice.world.isEmpty() ? station(world, choice.position) : null;
        BooleanSupplier current = () -> !pad.checking && !pad.interrupted && world.isAlive()
            && viewing.getAsBoolean() && LinkMarks.near(world, operator, hit)
            && base(world, hit) == pos && station(world, pos) == pad && ready(world, pos)
            && !pad.carrying() && !pad.landing() && pad.tools().isEmpty()
            && pad.relayKey == before && pad.relayContact == contact && Objects.equals(actor, pad.relayOperator)
            && (choice == null || choice.equals(at(pad, pad.indexOf(choice.key)))
                && (!choice.world.isEmpty() || localTarget != null && localTarget != pad && ready(world, choice.position)
                    && station(world, choice.position) == localTarget && localTarget.links.keyTo(pos) == choice.key));
        Consumer<Boolean> finish = granted -> {
            if (!granted || !current.getAsBoolean()
                    || !DroneGuard.edit(pad, () -> LinkMarks.permitted(world, hit, pos, operator, STATION))
                    || !current.getAsBoolean()) {
                done.accept(false);
                return;
            }
            pad.relayKey = choice == null ? 0 : choice.key;
            pad.relayOperator = choice == null ? null : operator;
            pad.relayContact = choice == null ? 0 : hit;
            changed(world, pos);
            done.accept(true);
        };
        if (!current.getAsBoolean() || !DroneGuard.edit(pad, () -> LinkMarks.use(world, hit, pos, operator, STATION))
                || !current.getAsBoolean()) {
            done.accept(false);
        } else if (choice == null) {
            finish.accept(true);
        } else if (choice.world.isEmpty()) {
            long to = choice.position;
            finish.accept(DroneGuard.edit(pad, () -> DroneGuard.edit(localTarget,
                () -> LinkMarks.use(world, to, to, operator, STATION))));
        } else {
            var remote = Universe.get().getWorld(choice.world);
            if (remote == null || !remote.isAlive() || remote == world) {
                done.accept(false);
                return;
            }
            String local = world.getName();
            CompletableFuture.supplyAsync(() -> {
                long to = choice.position;
                var target = station(remote, to);
                var back = new Destination(local, pos, choice.key);
                return target != null && ready(remote, to) && back.equals(at(target, target.indexOf(choice.key)))
                    && DroneGuard.edit(target, () -> LinkMarks.remoteUse(remote, to, to, operator))
                    && station(remote, to) == target && ready(remote, to) && back.equals(at(target, target.indexOf(choice.key)));
            }, remote).whenCompleteAsync((ok, failure) -> finish.accept(failure == null && Boolean.TRUE.equals(ok)
                && remote.isAlive() && Universe.get().getWorld(choice.world) == remote), world);
        }
    }

    /** The receiving thread separately checks a remote claim before accepting the offer. */
    @Nullable static Status hold(World world, long pos, DroneStation pad) {
        if (!pad.forwarding()) return null;
        var next = active(pad);
        if (next == null || pad.key(pad.selected()) != next.key) return Status.RESTRICTED;
        UUID actor = pad.relayOperator;
        long hit = pad.relayContact;
        var peer = next.world.isEmpty() ? station(world, next.position) : null;
        if (next.world.isEmpty() && peer == null || !DroneGuard.permitted(world, hit, pos, pad, actor, next.position, peer)
                || peer != null && (station(world, next.position) != peer || peer.links.keyTo(pos) != next.key)
                || hit != pad.relayContact || base(world, hit) != pos || station(world, pos) != pad
                || !actor.equals(pad.relayOperator) || !pad.forwarding() || !next.equals(active(pad)))
            return Status.RESTRICTED;
        if (pad.carrying()) return null;
        String level = next.world.isEmpty() ? world.getName() : next.world;
        return pad.arrivals.size() >= MAX_HOPS || pad.arrivals.contains(address(level, next.position))
            || pad.arrivals.contains(address(world.getName(), pos)) ? Status.CYCLE : null;
    }

    // A tray and its tank ship as one. Keep the union when deliveries of the same fluid mix.
    private static final int MAX_HOPS = 64;
    private static String address(String world, long pos) { return world + "/" + pos; }

    static List<String> restore(String[] data) {
        return Arrays.stream(data).filter(Objects::nonNull).distinct().limit(MAX_HOPS).toList();
    }

    static List<String> depart(String world, long pos, List<String> stops) {
        var path = new LinkedHashSet<>(stops);
        path.add(address(world, pos));
        return List.copyOf(path);
    }

    static List<String> join(List<String> here, List<String> incoming) {
        if (here.isEmpty()) return incoming;
        var path = new LinkedHashSet<>(here);
        for (String stop : incoming) {
            if (path.size() >= MAX_HOPS) break;
            path.add(stop);
        }
        return List.copyOf(path);
    }
}
