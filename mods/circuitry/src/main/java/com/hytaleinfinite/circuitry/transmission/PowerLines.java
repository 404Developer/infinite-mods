package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Walk saved spans through sleeping relays. Only loaded, complete and active sites participate in distribution. */
final class PowerLines {
    private record Site(long position, TransmissionPole node, String idle) {}
    private static final Comparator<Site> BY_CAPACITY = Comparator
        .comparingLong((Site s) -> s.node.getCapacity()).thenComparingLong(Site::position);

    private PowerLines() {}

    /** A pull uses the same conducting group as the passive pass. Revisit its live spans on
     * every call, since a fan's quote and its actual withdrawal can be several ticks apart. */
    record Access(World world, LineGrid grid) {
        private boolean live(TransmissionPole outlet, long pos) {
            return world.isInThread() && pole(world, pos) == outlet && ready(world, pos) && !paused(world, pos);
        }

        long sharingLimit(TransmissionPole outlet, long pos, long limit) {
            if (limit <= 0 || !live(outlet, pos)) return 0;
            // During actual distribution no socket on this same line will accept a direct delivery.
            var meter = outlet.meter;
            meter.preview = true;
            try {
                return limit - EnergyLookup.previewToNeighbours(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), limit);
            } finally {
                meter.preview = false;
            }
        }

        long draw(TransmissionPole outlet, long start, long limit, boolean simulate,
                  @Nullable EnergyLookup.OutputBudget budget) {
            if (limit <= 0 || !live(outlet, start)) return 0;
            long taken = outlet.takeShare(limit, simulate, budget);
            if (taken == limit || outlet.meter.size() == 1) return taken;
            var seen = new HashSet<Long>();
            var pending = new ArrayDeque<Long>();
            pending.add(start);
            seen.add(start);
            while (taken < limit && !pending.isEmpty()) {
                long pos = pending.removeFirst();
                var links = grid.outgoing(pos);
                if (links == null || gone(world, pos, false)) continue;
                var local = pole(world, pos);
                if (pos != start && awake(world, pos)) {
                    if (local == null || paused(world, pos)) continue;
                    if (ready(world, pos)) {
                        if (local.meter != outlet.meter || !local.available()) continue;
                        long n = local.takeShare(limit - taken, simulate, budget);
                        if (n > 0 && !simulate) changed(world, pos);
                        taken += n;
                        if (taken == limit) break;
                    } else if (!sleepingPart(world, pos)) continue;
                }
                // Unloaded sockets may relay the last confirmed spans but can never donate.
                for (int i = 0; i < links.count(); i++) {
                    long other = links.position(i), key = links.key(i);
                    if (seen.contains(other) || !grid.reciprocal(pos, other, key)
                            || local != null && local.links.keyTo(other) != key) continue;
                    var far = pole(world, other);
                    if (far != null && far.links.keyTo(pos) != key) continue;
                    seen.add(other);
                    pending.addLast(other);
                }
            }
            return taken;
        }
    }

    static void tick(World world, long[] positions, TransmissionDisplays displays) {
        if (positions.length == 0) {
            return;
        }
        Map<Long, Site> sites = new HashMap<>();
        var grid = LineGrid.of(world);
        var access = new Access(world, grid);
        for (long pos : positions) {
            var node = pole(world, pos);
            if (node == null) {
                continue;
            }
            if (!awake(world, pos)) continue;
            boolean ready = ready(world, pos);
            node.beginTick(access, pos, !ready || paused(world, pos), world.getTps());
            if (ready) {
                sites.put(pos, new Site(pos, node, Assemblies.idleState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))));
            } else if (paused(world, pos) || !sleepingPart(world, pos)) {
                grid.remember(pos, null);
            }
        }
        for (var site : sites.values()) {
            validate(world, site, sites);
            grid.remember(site.position, site.node.paused ? null : site.node.links);
        }
        Set<Long> visited = new HashSet<>();
        var queue = new ArrayDeque<Long>();
        for (long pos : positions) {
            var site = sites.get(pos);
            if (site == null || site.node.paused || !visited.add(pos)) continue;
            List<Site> line = new ArrayList<>();
            queue.add(pos);
            while (!queue.isEmpty()) {
                long at = queue.removeFirst();
                var live = sites.get(at);
                if (live != null) line.add(live);
                var links = grid.outgoing(at);
                if (links == null) continue;
                for (int i = 0; i < links.count(); i++) {
                    long other = links.position(i);
                    if (!grid.reciprocal(at, other, links.key(i))) continue;
                    if (!sites.containsKey(other) && gone(world, other, false)) {
                        grid.remember(other, null);
                        continue;
                    }
                    if (live != null) {
                        live.node.linked = true;
                        live.node.connected++;
                    }
                    if (visited.add(other)) queue.addLast(other);
                }
            }
            distribute(world, line);
        }
        // All pairs have been checked and every branch has this tick's delivery totals.
        for (long pos : positions) {
            var site = sites.get(pos);
            if (site != null) {
                show(world, site, sites, displays);
            }
        }
    }

    // A pole may straddle a chunk edge. Keep its last confirmed spans while a fitted post sleeps.
    private static boolean sleepingPart(World world, long pos) {
        for (long part : Assemblies.parts(world, pos)) if (!awake(world, part)) return true;
        return false;
    }

    private static void validate(World world, Site site, Map<Long, Site> sites) {
        var links = site.node.links;
        for (int i = links.count() - 1; i >= 0; i--) {
            long other = links.position(i);
            var far = sites.get(other);
            if (far == null) {
                if (gone(world, other, false)) {
                    links.forget(other);
                    changed(world, site.position);
                }
                continue;
            }
            if (site.position == other || far.node.links.keyTo(site.position) != links.key(i) || distance(site.position, other) > RANGE) {
                links.forget(other);
                changed(world, site.position);
                continue;
            }
            site.node.linked = true;
        }
    }

    private static void show(World world, Site site, Map<Long, Site> sites, TransmissionDisplays displays) {
        long pos = site.position;
        var node = site.node;
        Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), node.appearance(site.idle));
        for (int i = 0; i < node.links(); i++) {
            long other = node.links.position(i);
            if (pos >= other) {
                continue;
            }
            var far = sites.get(other);
            if (far != null) {
                // A paused peer keeps the wire dark even if this side still has charge.
                boolean live = node.energized() && far.node.energized();
                displays.span(world, pos, node.terminal(), other, far.node.terminal(), node.links.key(i),
                    live, live && node.working());
            }
        }
    }

    private static void distribute(World world, List<Site> line) {
        long available = 0;
        long capacity = 0;
        long input = 0, pulled = 0;
        int deposits = 0;
        var meter = line.getFirst().node.meter;
        boolean unchanged = meter.size() == line.size();
        for (Site site : line) {
            unchanged &= site.node.meter == meter;
            input += site.node.portIn;
            deposits += site.node.deposits;
            pulled += site.node.portOut;
            available += site.node.getAmount();
            capacity += site.node.getCapacity();
            site.node.beginDistribution();
        }
        // Each conducting group owns one history. On a split or merge the former group's totals
        // cannot describe either new network, even if the number of loaded poles happens to match.
        if (!unchanged) meter = new TransmissionPole.Meter(line.size());
        // An attached cable may offer energy straight back to another pole on this line.
        // Keep the group closed to re-entry until every actual acceptance is accounted for.
        long sent = 0;
        try {
            long limit = Math.min(available, 5_000_000);
            int first = Math.floorMod(world.getTick(), line.size());
            for (int i = 0; i < line.size() && sent < limit; i++) {
                Site site = line.get((first + i) % line.size());
                long pos = site.position;
                long offer = Math.min(site.node.remaining(), limit - sent);
                sent += EnergyLookup.pushToNeighbours(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), offer);
            }
        } finally {
            // Fill small terminals first. Keeping the division remainder in the running balance
            // preserves the very last unit when a line is split, extended or reloaded.
            long left = available - sent;
            meter.history().tick(world.getTps(), left, input, pulled + sent, deposits);
            boolean transferring = sent > 0;
            line.sort(BY_CAPACITY);
            for (int i = 0; i < line.size(); i++) {
                Site site = line.get(i);
                var node = site.node;
                long share = Math.min(node.getCapacity(), left / (line.size() - i));
                boolean moved = node.getAmount() != share;
                transferring |= node.transferring || moved;
                node.meter = meter;
                node.finishDistribution(share, line.size(), available - sent, capacity, sent);
                if (moved) {
                    changed(world, site.position);
                }
                left -= share;
            }
            // A port transfer or redistribution can leave an intermediate pole's share unchanged.
            if (transferring) {
                for (Site site : line) {
                    site.node.transferring = true;
                }
            }
        }
    }
}
