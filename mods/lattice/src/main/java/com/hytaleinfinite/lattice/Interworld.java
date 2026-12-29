package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.TreeMap;
import java.util.Set;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/** Publish formed endpoints, cartridge banks and port descriptions. The
 * segment identifies a routing generation. A world accesses its own ECS
 * components only. Physical port transfers run outside the registry lock. */
final class Interworld {
    private Interworld() {}
    private static final WorldCache<Notice> OPEN=new WorldCache<>();
    private static final long LEASE=3_000_000_000L;

    record Bank(DriveSlots slots,int priority) {}
    private record Radio(long pos,String address) {}

    // Supplies may span multiple independent data grids, including grids on
    // opposite sides of power fibre. Publish only the election key, never a Device.
    record Circuit(String world,Long generator,boolean relay) {
        boolean winsAgainst(Circuit other) {
            if (generator==null) return false;
            if (other.generator==null) return true;
            int order=world.compareTo(other.world);
            return order<0 || order==0 && generator<other.generator;
        }
    }
    private record End(String key,ChannelGraph segment,ChannelGraph.Plan plan,boolean energized,
                       boolean powered,Circuit circuit,List<Bank> banks,List<Power.Reserve> supply,List<Radio> radios,QuantumJobs.Board board) {}
    private record Notice(long tick,List<End> ends) {}

    static synchronized void close(World world) { OPEN.remove(world); }

    // A disappearing storage endpoint or a power loss affects this data
    // network. Other rings in the same world still have live reservations.
    static void close(Grid grid) { close(grid.world,java.util.Set.of(grid.segment)); }

    static synchronized void close(World world,java.util.Set<Object> segments) {
        var notice=OPEN.get(world);
        if (notice==null) return;
        var kept=notice.ends.stream().filter(e->!segments.contains(e.segment)).toList();
        if (kept.isEmpty()) close(world);
        else OPEN.put(world,new Notice(notice.tick,kept));
    }

    /** Retired circuits disappear synchronously at the edit. Keep the rest
     * through a world rebuild only if both the graph and reserves survived. */
    static synchronized void retain(World world,List<Device> chambers) {
        var notice=OPEN.get(world);
        if (notice==null) return;
        var active=new HashMap<ChannelGraph,Grid>();
        for (var d:chambers) if ((d.bridge==d || !d.chamber()) && d.grid!=null) active.put(d.grid.segment,d.grid);
        var kept=new ArrayList<End>();
        for (var end:notice.ends) {
            var g=active.get(end.segment);
            if (g!=null && g.retainedSupply(end.supply)) kept.add(end);
        }
        if (kept.isEmpty()) close(world);
        else if (kept.size()!=notice.ends.size()) OPEN.put(world,new Notice(notice.tick,List.copyOf(kept)));
    }

    static synchronized boolean foreign(World local,String key) {
        var own=OPEN.get(local);
        for (var end:table().getOrDefault(key,List.of())) {
            if (own==null || own.ends.stream().noneMatch(e->e==end)) return true;
        }
        return false;
    }

    static void publish(World world,List<Device> chambers) {
        var ends=new ArrayList<End>();
        var boards=new HashMap<Grid,QuantumJobs.Board>();
        for (var d:chambers) {
            boolean trunk=!d.chamber();
            var keys=d.trunkKeys;
            if (!trunk) {
                if (d.bridge!=d) continue;
                String key=Quantum.key(d.socket);
                if (key.isEmpty() || d.socket!=d.bays().getItemStack((short)0)) continue;
                keys=List.of(key);
            }
            boolean online=trunk ? d.grid.live() : d.online();
            var banks=new ArrayList<Bank>();
            if (online) for (var rack:d.grid.racks) {
                if (rack.online() && !rack.separateCell()) banks.add(new Bank(rack.cells(),rack.priority));
            }
            var radios=new ArrayList<Radio>();
            for (var radio:d.grid.radios) if (radio.online()) {
                radios.add(new Radio(radio.pos,Handheld.worldKey(d.grid.world)));
                if (!radio.address.isEmpty()) radios.add(new Radio(radio.pos,radio.address));
            }
            // The carrier supplies the transport. Its outlet network can be
            // completely unpowered until this route brings power to it.
            for (var key:keys) ends.add(new End(key,d.grid.segment,d.grid.plan,trunk || d.grid.energized(),online,d.grid.circuit,
                List.copyOf(banks),d.grid.reserves(),List.copyOf(radios),
                online ? boards.computeIfAbsent(d.grid,g->g.orders.publish(g)) : null));
        }
        synchronized (Interworld.class) {
            if (ends.isEmpty()) { close(world); return; }
            OPEN.put(world,new Notice(System.nanoTime(),List.copyOf(ends)));
            var table=table();
            for (var d:chambers) {
                if (d.bridge!=d) continue;
                String key=Quantum.key(d.socket);
                if (key.isEmpty()) continue;
                var peers=table.get(key);
                if (peers==null || peers.size()<2) {
                    d.bridgeSignal=Quantum.Signal.PRIMED;
                    d.status="Waiting for pair "+key.substring(0,8);
                } else if (peers.size()>2) {
                    d.bridgeSignal=Quantum.Signal.CONFLICT;
                    d.status="Conflicting pair";
                } else if (!d.localPair && peers.getFirst().segment!=peers.getLast().segment) {
                    d.bridgeSignal=Quantum.Signal.PRIMED;
                    if (!peers.stream().allMatch(End::energized)) d.status="Power both worlds";
                    else if (!d.grid.fault.isEmpty()) d.status=d.grid.fault;
                    else if (d.grid.plan.bridges().contains(key) && peers.stream().allMatch(p->p.powered && p.plan.equals(d.grid.plan))) {
                        d.bridgeSignal=Quantum.Signal.LINKED;
                        d.status="Linked across worlds";
                    } else d.status="Routing channels";
                }
            }
        }
    }

    private static HashMap<String,List<End>> table() {
        long now=System.nanoTime();
        var result=new HashMap<String,List<End>>();
        OPEN.forEach((world,notice)->{
            if (world.isAlive() && now-notice.tick<LEASE)
                for (var end:notice.ends) result.computeIfAbsent(end.key,k->new ArrayList<>()).add(end);
        });
        return result;
    }

    static synchronized ChannelGraph.Plan plan(Grid grid) {
        return connected(grid,null);
    }

    private static List<End> peers(Grid grid) {
        if (grid.plan.bridges().isEmpty()) return List.of();
        var result=new ArrayList<End>();
        return grid.plan.equals(connected(grid,result)) ? result : List.of();
    }

    // A circuit can have several data grids joined only by Power Fibre.
    // Compare by identity since many supplies have no passive generator.
    private static java.util.IdentityHashMap<Circuit,List<End>> powerRoutes() {
        var routes=new java.util.IdentityHashMap<Circuit,List<End>>();
        for (var pair:table().values()) {
            if (pair.size()!=2) continue;
            var a=pair.getFirst();
            var b=pair.getLast();
            if (!a.powered || !b.powered || !a.plan.bridges().contains(a.key) || !a.plan.equals(b.plan)) continue;
            routes.computeIfAbsent(a.circuit,k->new ArrayList<>()).add(b);
            routes.computeIfAbsent(b.circuit,k->new ArrayList<>()).add(a);
        }
        return routes;
    }

    static synchronized boolean elected(Circuit local) {
        var routes=powerRoutes();
        var queue=new ArrayDeque<Circuit>();
        var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Circuit,Boolean>());
        queue.add(local);
        while (!queue.isEmpty()) {
            var at=queue.remove();
            if (!seen.add(at)) continue;
            if (at.winsAgainst(local)) return false;
            for (var next:routes.getOrDefault(at,List.of())) queue.add(next.circuit);
        }
        return true;
    }

    static synchronized List<Bank> remote(Grid grid) {
        var result=new ArrayList<Bank>();
        for (var end:peers(grid)) result.addAll(end.banks);
        return result;
    }

    static List<Power.Reserve> power(Grid grid) { return power(grid,null); }

    // Sample supplies and device reports on the same traversal, even if a
    // second world removes a link while the player has the meter open.
    static synchronized List<Power.Reserve> power(Grid grid,List<NetworkMeter.Parts> reports) {
        var result=new java.util.LinkedHashSet<Power.Reserve>();
        ArrayDeque<Circuit> relays=null;
        for (var contact:grid.powerLinks) for (var end:peers(contact)) {
            result.addAll(end.supply);
            // A wire shares energy only. Keep data, device reports and
            // chunk tickets on the side of the inspected network.
            if (contact==grid && reports!=null && end.board!=null) reports.add(end.board.parts());
            if (end.circuit.relay) {
                if (relays==null) relays=new ArrayDeque<>();
                relays.add(end.circuit);
            }
        }
        // A remote fibre may reach another bridge outside the original
        // channel graph. Follow only negotiated pairs, once per supply.
        if (relays!=null) {
            var routes=powerRoutes();
            var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Circuit,Boolean>());
            seen.add(grid.circuit);
            while (!relays.isEmpty()) {
                var supply=relays.remove();
                if (!seen.add(supply)) continue;
                for (var end:routes.getOrDefault(supply,List.of())) {
                    result.addAll(end.supply);
                    relays.add(end.circuit);
                }
            }
        }
        result.removeAll(grid.reserves());
        return List.copyOf(result);
    }

    static synchronized List<QuantumJobs.Board> boards(Grid grid) {
        if (grid.plan.bridges().isEmpty()) return List.of();
        var boards=new ArrayList<QuantumJobs.Board>();
        for (var end:peers(grid)) if (end.board!=null) boards.add(end.board);
        return List.copyOf(boards);
    }

    static synchronized boolean recognizes(Grid grid,long pos,String key) {
        var radio=new Radio(pos,key);
        for (var end:peers(grid)) if (end.radios.contains(radio)) return true;
        return false;
    }

    // A fully powered network may have a channel fault. Keep the wiring together
    // until it is physically split, powered off or repaired with a controller.
    private static ChannelGraph.Plan connected(Grid grid,List<End> remote) {
        var local=new HashSet<String>();
        for (var d:grid.links) {
            if (!d.chamber()) local.addAll(d.trunkKeys);
            else if (!d.localPair && d.socket==d.bays().getItemStack((short)0))
                local.add(Quantum.key(d.socket));
        }
        if (local.isEmpty()) return grid.segment.isolated();

        var edges=new HashMap<ChannelGraph,List<End>>();
        for (var peers:new TreeMap<>(table()).values()) {
            if (peers.size()!=2) continue;
            var a=peers.getFirst();
            var b=peers.getLast();
            if (!a.energized || !b.energized || a.segment==b.segment) continue;
            if ((a.segment==grid.segment || b.segment==grid.segment) && !local.contains(a.key)) continue;
            edges.computeIfAbsent(a.segment,k->new ArrayList<>()).add(b);
            edges.computeIfAbsent(b.segment,k->new ArrayList<>()).add(a);
        }
        var seen=new HashSet<ChannelGraph>();
        var pending=new ArrayDeque<ChannelGraph>();
        var keys=new HashSet<String>();
        pending.add(grid.segment);
        seen.add(grid.segment);
        while (!pending.isEmpty()) {
            for (var next:edges.getOrDefault(pending.remove(),List.of())) {
                keys.add(next.key);
                if (seen.add(next.segment)) {
                    pending.add(next.segment);
                    if (remote!=null) {
                        if (!next.powered || !next.plan.equals(grid.plan)) return grid.segment.isolated();
                        remote.add(next);
                    }
                }
            }
        }
        return new ChannelGraph.Plan(Set.copyOf(seen),Set.copyOf(keys));
    }
}
