package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyStorage;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Deferred power offers from a pack generator or cable on the owning world
 * thread. Each endpoint quotes its remaining demand. Several endpoints may
 * feed the same reserve. Only pay for the amount reported by the deposit
 * callback at commit time. Closing an open order releases all offers. */
public final class EnergyOrder implements AutoCloseable {
    public record Receipt(long offered,long delivered,Map<Device,Long> accepted) {
        public Receipt { accepted=Map.copyOf(accepted); }
        public long unused() { return offered-delivered; }
    }
    private record Offer(Grid grid,long amount) {}
    private final Map<Device,Offer> offers=new LinkedHashMap<>();

    private static final class Delivery implements java.util.function.LongUnaryOperator {
        final Device device;
        final Grid grid;
        long remaining,delivered;
        Delivery(Device device,Grid grid,long demand) {
            this.device=device;
            this.grid=grid;
            remaining=demand;
        }

        @Override public long applyAsLong(long amount) {
            if (amount<=0 || remaining<=0 || !grid.world.isInThread() || device.grid!=grid
                    || !grid.current() || !device.attached()) return 0;
            long moved=grid.deposit(Math.min(amount,remaining),false);
            remaining-=moved;
            delivered+=moved;
            return moved;
        }
    }
    private World world;
    private long offered;
    private boolean closed;

    private void check() {
        if (closed || world!=null && !world.isInThread())
            throw new IllegalStateException("Order closed or used outside the owning world");
    }

    /** Zero and negative requests, along with unavailable receivers, quote zero. */
    public long offer(Device endpoint,long amount) {
        check();
        if (amount<=0 || endpoint==null || endpoint.grid==null) return 0;
        var grid=endpoint.grid;
        if (!grid.world.isInThread() || world!=null && grid.world!=world)
            throw new IllegalArgumentException("One world per order");
        if (!grid.current() || !endpoint.attached()) return 0;
        var prior=offers.get(endpoint);
        if (prior!=null && prior.grid!=grid) return 0;
        long allocated=prior==null ? 0 : prior.amount;
        long room=grid.deposit(Long.MAX_VALUE,true)-allocated;
        long next=Math.min(amount,Math.min(room,Long.MAX_VALUE-offered));
        if (next<=0) return 0;
        world=grid.world;
        offers.put(endpoint,new Offer(grid,allocated+next));
        offered+=next;
        return next;
    }

    /** Fractional producers retain any part smaller than one Infinite energy unit. */
    public long offer(Device endpoint,double amount) {
        return offer(endpoint,Double.isFinite(amount) ? (long)amount : 0L);
    }

    public long pending() { return offered; }

    /** Resolve in offer order. The supplier may have less energy left than
     * was requested. It must complete its payment synchronously. No surplus
     * is carried over to the next order. */
    public Receipt commit(EnergyStorage.Delivery payment) {
        check();
        Objects.requireNonNull(payment);
        var work=new LinkedHashMap<>(offers);
        long requested=offered;
        close();
        var accepted=new LinkedHashMap<Device,Long>();
        long delivered=0;
        for (var entry:work.entrySet()) {
            var device=entry.getKey();
            var offer=entry.getValue();
            var grid=offer.grid;
            long room=device.grid==grid && grid.current() && device.attached()
                ? grid.deposit(offer.amount,true) : 0;
            var delivery=new Delivery(device,grid,room);
            if (room>0) {
                try { payment.deliver(room,delivery); }
                finally { delivery.remaining=0; }
            }
            accepted.put(device,delivery.delivered);
            delivered+=delivery.delivered;
        }
        return new Receipt(requested,delivered,accepted);
    }

    @Override public void close() {
        closed=true;
        offers.clear();
        offered=0;
    }
}
