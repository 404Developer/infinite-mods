package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Loaded, reciprocal links form a line. A paused relay splits it without moving any saved charge. */
final class PowerLines {
    private record Site(long position, TransmissionPole node, String idle) {}
    private static final Comparator<Site> BY_CAPACITY = Comparator
        .comparingLong((Site s) -> s.node.getCapacity()).thenComparingLong(Site::position);

    private PowerLines() {}

    static void tick(World world, long[] positions, TransmissionDisplays displays) {
        if (positions.length == 0) {
            return;
        }
        Map<Long, Site> sites = new HashMap<>();
        for (long pos : positions) {
            var node = pole(world, pos);
            if (node == null) {
                continue;
            }
            boolean ready = ready(world, pos);
            node.beginTick(!ready || paused(world, pos));
            if (ready) {
                sites.put(pos, new Site(pos, node, Assemblies.idleState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))));
            }
        }
        Set<Long> visited = new HashSet<>();
        for (long pos : positions) {
            var site = sites.get(pos);
            if (site == null) {
                continue;
            }
            if (site.node.paused) {
                visit(world, site, sites, visited, null);
            } else if (visited.add(pos)) {
                List<Site> line = new ArrayList<>();
                line.add(site);
                for (int i = 0; i < line.size(); i++) {
                    visit(world, line.get(i), sites, visited, line);
                }
                distribute(world, line);
            }
        }
        // All pairs have been checked and every branch has this tick's delivery totals.
        for (long pos : positions) {
            var site = sites.get(pos);
            if (site != null) {
                show(world, site, sites, displays);
            }
        }
    }

    private static void visit(World world, Site site, Map<Long, Site> sites, Set<Long> visited, List<Site> line) {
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
            if (line != null && !far.node.paused) {
                site.node.connected++;
                if (visited.add(other)) {
                    line.add(far);
                }
            }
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
        for (Site site : line) {
            available += site.node.getAmount();
            capacity += site.node.getCapacity();
            site.node.beginDistribution();
        }
        // An attached cable may offer energy straight back to another pole on this line.
        // Keep the group closed to re-entry until every actual acceptance is accounted for.
        long sent = 0;
        try {
            long limit = Math.min(available, 5_000_000);
            int first = Math.floorMod(world.getTick(), line.size());
            for (int i = 0; i < line.size() && sent < limit; i++) {
                Site site = line.get((first + i) % line.size());
                long pos = site.position;
                long offer = Math.min(site.node.getCapacity(), limit - sent);
                sent += EnergyLookup.pushToNeighbours(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), offer);
            }
        } finally {
            // Fill small terminals first. Keeping the division remainder in the running balance
            // preserves the very last unit when a line is split, extended or reloaded.
            long left = available - sent;
            boolean transferring = sent > 0;
            line.sort(BY_CAPACITY);
            for (int i = 0; i < line.size(); i++) {
                Site site = line.get(i);
                var node = site.node;
                long share = Math.min(node.getCapacity(), left / (line.size() - i));
                boolean moved = node.getAmount() != share;
                transferring |= node.transferring || moved;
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
