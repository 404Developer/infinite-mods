package com.hytaleinfinite.lattice;

import com.hytaleinfinite.api.item.Containers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Permissions published by a workshop do not contain world, device or inventory references.
 * The owner expires each offer before its next machine step. Only the routing lock can
 * consume a one-shot permission or withdraw one during a configuration change. */
final class QuantumWorkshop {
    private QuantumWorkshop() {}

    static final class Offer {
        final Map<String,ProviderTurns.Ticket> tickets;
        final long network;
        final int throughput,mode;
        final boolean high,available;
        private volatile boolean expired,spent;
        private boolean assembled,ready,requested;
        private String order="";
        private SharedWork.Component component;
        private long processor;
        private String processorWorld="";

        Offer(long network,Map<String,ProviderTurns.Ticket> tickets,int throughput,int mode,boolean high,boolean available) {
            this.network=network;
            this.tickets=Map.copyOf(tickets);
            this.throughput=throughput;
            this.mode=mode;
            this.high=high;
            this.available=available;
        }
        // Continue planning against the published board while its owner
        // replaces it. Debits always require the exact, still-live offer.
        boolean offered() { return available && !spent; }
        boolean live() { return offered() && !expired; }
        boolean once() { return mode==3 || mode==ProviderRules.AFTER_PULSE; }
        boolean locked() { return mode==ProviderRules.AFTER_PULSE && spent; }
    }

    static void retire(Device d) {
        var offer=d.offer;
        if (offer==null) return;
        synchronized (Interworld.class) {
            offer.expired=true;
            d.offer=null;
        }
        // Only the owning world updates the machine or changes its model.
        if (offer.throughput>0) {
            if (offer.assembled) {
                if (d.sharedWork!=null && d.sharedWork.remote && d.sharedWork.order.equals(offer.order)) {
                    SharedWork.clear(d);
                    Assembler.ran(d);
                }
            } else if (offer.requested && d.sharedWork==null && Assembler.free(d)) {
                d.sharedWork=SharedWork.peer(offer.processor,offer.processorWorld,offer.order,offer.component);
                d.persist();
            }
            return;
        }
        if (offer.spent) {
            d.pulse=false;
            if (offer.locked()) {
                d.waitPulse=true;
                d.signalWasHigh=offer.high;
                d.changed();
            }
        }
    }

    static List<Offer> publish(Grid grid) {
        var next=new ArrayList<Offer>();
        for (var d:Crafting.providers(grid)) {
            retire(d);
            var keys=new java.util.HashMap<String,ProviderTurns.Ticket>();
            for (var s:Containers.stacks(d.bays())) {
                var r=Crafting.pattern(s);
                if (r!=null) keys.put(r.getId(),ProviderTurns.ticket(d,r.getId()));
            }
            if (keys.isEmpty()) continue;
            boolean high=d.setting==ProviderRules.AFTER_PULSE && Machines.signal(grid.world,d.pos);
            var offer=new Offer(grid.orders.id,keys,0,d.setting,high,ProviderRules.open(d));
            // A disabled provider still belongs to the rotation. Its ticket
            // identifies the position but cannot authorize a remote craft.
            if (offer.available) d.offer=offer;
            next.add(offer);
        }
        for (var d:grid.assemblers) {
            retire(d);
            if (!d.online() || !Assembler.free(d) || d.sharedWork!=null && !d.sharedWork.remote) continue;
            var offer=new Offer(grid.orders.id,Map.of(),1+d.upgrades("Speed"),0,false,true);
            if (d.sharedWork!=null) {
                offer.order=d.sharedWork.order;
                offer.component=d.sharedWork.component;
                offer.processor=d.sharedWork.processor;
                offer.processorWorld=d.sharedWork.processorWorld;
                offer.ready=d.sharedWork.progress==100;
            }
            next.add(d.offer=offer);
        }
        return List.copyOf(next);
    }

    static List<Offer> peers(Grid grid) {
        if (grid.links.isEmpty()) return List.of();
        return Interworld.boards(grid).stream().flatMap(b->b.offers().stream()).toList();
    }

    static int local(Grid grid) {
        int total=0;
        for (var d:grid.assemblers) if (d.online() && (d.sharedWork==null || !d.sharedWork.remote) && Assembler.free(d)) total+=1+d.upgrades("Speed");
        return total;
    }

    static int capacity(Grid grid) {
        // The published board describes installed capacity until the peer
        // replaces it. A single-use offer can expire during that replacement.
        // Only planning uses the count. Dispatch still requires a live offer.
        int total=local(grid);
        if (!grid.links.isEmpty()) for (var board:Interworld.boards(grid))
            for (var offer:board.offers()) total+=offer.throughput;
        return total;
    }

    // Copy only immutable descriptions of work assigned to this exact order.
    // A peer can publish the same head across several links. Its offer must
    // be counted only while the result is still waiting for the CPU.
    static List<SharedWork.Component> assigned(Device cpu) {
        if (cpu.pending<=0 || cpu.schedule==null || cpu.grid==null) return List.of();
        var parts=new ArrayList<SharedWork.Component>();
        for (var d:cpu.grid.assemblers) {
            var work=d.sharedWork;
            if (work!=null && !work.remote && work.component!=null && work.belongs(cpu)) parts.add(work.component);
        }
        if (!cpu.grid.links.isEmpty()) synchronized (Interworld.class) {
            for (var board:Interworld.boards(cpu.grid)) for (var peer:board.offers()) {
                if (peer.assembled || peer.component==null || peer.processor!=cpu.pos
                        || !cpu.schedule.order.equals(peer.order)) continue;
                parts.add(peer.component);
            }
        }
        return parts;
    }

    static Device next(Grid grid) {
        int size=grid.assemblers.size();
        for (int i=0;i<size;i++) {
            var d=grid.assemblers.get(grid.nextAssembler++);
            if (grid.nextAssembler>=size) grid.nextAssembler=0;
            if (!d.online() || !Assembler.free(d) || d.sharedWork!=null) continue;
            retire(d);
            if (d.sharedWork==null) return d;
        }
        return null;
    }

    /** A CPU has one thread budget, shared by all reachable workshops. */
    static String commit(Grid grid,Crafting.Plan plan) {
        boolean assembly=plan.providers!=null && plan.steps>(plan.machine==null ? 0 : 1);
        if (!assembly && plan.permissions.isEmpty()) return Crafting.pay(grid,plan);
        if (grid.links.isEmpty() && plan.permissions.isEmpty()) return assemble(grid,plan,List.of());
        synchronized (Interworld.class) {
            var all=Interworld.boards(grid).stream().flatMap(b->b.offers().stream()).toList();
            if (plan.used!=null && !ProviderRules.open(plan.used)) return "Provider locked";
            if (!all.containsAll(plan.permissions) || plan.permissions.stream().anyMatch(o->!o.live()))
                return "Provider link changed";
            String result=assembly ? assemble(grid,plan,all) : Crafting.pay(grid,plan);
            if (result.isEmpty()) for (var offer:plan.permissions) if (offer.once()) offer.spent=true;
            return result;
        }
    }

    private static String assemble(Grid grid,Crafting.Plan plan,List<Offer> peers) {
        var cpu=plan.owner;
        if (cpu.schedule==null) {
            // Older saves may predate the persistent progress display.
            cpu.schedule=new JobProgress(new JobInventory());
            cpu.persist();
        }
        var order=cpu.schedule.order;
        String recipe=plan.primary.getId();
        int assigned=0;
        var others=new ArrayList<SharedWork.Component>();
        Device local=null;
        Offer remote=null;
        for (var d:grid.assemblers) {
            if (!d.online() || d.sharedWork==null || d.sharedWork.remote || !d.sharedWork.belongs(cpu)) continue;
            var component=d.sharedWork.component;
            if (component!=null && !component.matches(recipe)) {
                others.add(component);
                continue;
            }
            assigned++;
            if (local==null && d.sharedWork.progress==100) local=d;
        }
        for (var peer:peers) {
            if (peer.assembled || peer.throughput<=0 || !order.equals(peer.order)) continue;
            // A peer can be between retiring its offer and publishing the next one.
            // Its head is still assigned, but this snapshot cannot pay out.
            if (peer.component!=null && !peer.component.matches(recipe)) {
                others.add(peer.component);
                continue;
            }
            assigned++;
            if (remote==null && peer.ready && peer.live()) remote=peer;
        }
        // Only assign work the CPU can fund now. A later copy of the final
        // recipe may still need ingredients from an earlier component run.
        long remaining=cpu.schedule.dispatches.getOrDefault(recipe,plan.intermediate ? 1L : (long)cpu.pending);
        if (!plan.intermediate) remaining=Math.min(remaining,cpu.pending);
        if (plan.used!=null && plan.used.setting>=3 || plan.permissions.stream().anyMatch(p->p.mode>=3))
            remaining=Math.min(remaining,1);
        if (plan.blocked!=null) {
            String stalled=plan.blocked.primary.getId();
            if (others.stream().noneMatch(c->c.matches(stalled)))
                others.add(plan.blocked.batch.component(stalled));
        }
        // A running head no longer consumes a start.
        int need=Math.min(plan.batch.fundedCopies(remaining,others)-assigned,cpu.assemblyStarts);
        var component=need>0 ? plan.batch.component(recipe) : null;
        while (need>0) {
            var d=next(grid);
            if (d==null) break;
            SharedWork.start(d,cpu,component);
            cpu.assemblyStarts--;
            need--;
        }
        for (var peer:peers) {
            if (need<=0) break;
            if (!peer.live() || peer.assembled || peer.throughput<=0 || !peer.order.isEmpty()) continue;
            peer.order=order;
            peer.component=component;
            peer.processor=cpu.pos;
            peer.processorWorld=grid.world.getName();
            peer.requested=true;
            cpu.assemblyStarts--;
            need--;
        }
        if (local==null && remote==null) return plan.localHeads ? "Waiting for assembler" : "Waiting for linked assembler";
        String result=Crafting.pay(grid,plan);
        if (result.isEmpty()) {
            if (local!=null) SharedWork.clear(local);
            else remote.assembled=true;
        }
        return result;
    }
}
