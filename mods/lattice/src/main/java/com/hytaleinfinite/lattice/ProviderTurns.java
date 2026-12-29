package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hytaleinfinite.api.item.Containers;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** One cycle per exact pattern. Only the dispatching world inspects its machines.
 * Peers share opaque tickets, never a provider, inventory or pending payment. */
final class ProviderTurns {
    private static final AtomicLong NEXT=new AtomicLong();

    static final class Ticket {
        private final long id=NEXT.incrementAndGet();
        private volatile Cursor cursor;
    }

    static Ticket ticket(Device d,String id) {
        if (d.turns==null) d.turns=new HashMap<>();
        var known=d.turns.get(id);
        if (known!=null) return known;
        if (d.turns.size()>=d.bays().getCapacity()) {
            var installed=new java.util.HashSet<String>();
            for (var stack:Containers.stacks(d.bays())) {
                var pattern=Crafting.pattern(stack);
                if (pattern!=null) installed.add(pattern.getId());
            }
            d.turns.keySet().retainAll(installed);
        }
        return d.turns.computeIfAbsent(id,k->new Ticket());
    }

    private record Cursor(long[] members,int next) {
        boolean matches(List<Source> sources) {
            if (members.length!=sources.size()) return false;
            for (int i=0;i<members.length;i++) if (members[i]!=sources.get(i).ticket.id) return false;
            return true;
        }
    }

    record Source(Device provider,QuantumWorkshop.Offer peer,Ticket ticket,long network) {}
    private final ArrayList<Source> sources=new ArrayList<>();
    private final Ticket leader;
    private final long[] members;
    private final int first;

    ProviderTurns(Grid grid,CraftingRecipe recipe,List<Device> local,List<QuantumWorkshop.Offer> remote) {
        String id=recipe.getId();
        long home=grid.orders==null ? 0 : grid.orders.id;
        for (var d:local) if (Crafting.offers(d,recipe))
            sources.add(new Source(d,null,ticket(d,id),home));
        for (var offer:remote) {
            var ticket=offer.tickets.get(id);
            if (ticket!=null) sources.add(new Source(null,offer,ticket,offer.network));
        }
        // Every CPU sees the same ring, preserving priority order inside each
        // network. A locked provider keeps its seat even when it is skipped.
        if (!remote.isEmpty()) sources.sort(Comparator.comparingLong(Source::network));
        leader=sources.isEmpty() ? null : sources.getFirst().ticket;
        var previous=leader==null ? null : leader.cursor;
        if (previous!=null && previous.matches(sources)) {
            members=previous.members;
            first=previous.next;
        } else {
            members=new long[sources.size()];
            int start=0;
            for (int i=sources.size()-1;i>=0;i--) {
                members[i]=sources.get(i).ticket.id;
                if (sources.get(i).network==home) start=i;
            }
            first=start;
        }
    }

    int size() { return sources.size(); }
    Source at(int index) { return sources.get((first+index)%size()); }

    // A preview, an occupied port or a still-running head must not advance the cycle.
    Runnable after(int index) {
        var next=new Cursor(members,(first+index+1)%size());
        var owner=leader;
        return ()->owner.cursor=next;
    }
}
