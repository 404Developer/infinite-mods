package com.hytaleinfinite.lattice;

/** Adaptive observation only. A real transfer always sees the current
 * inventory and checks the current access policy on its owning world. */
final class PortObservation {
    private final LatticeSettings.Polling rates;
    private long next,remoteRevision;
    private int period;
    private ResourceCounter seen;

    PortObservation(LatticeSettings.Polling rates) {
        this.rates=rates;
        period=rates.initial();
    }

    boolean due(long clock) { return clock>=next; }
    int period() { return period; }
    void sampled(long clock,boolean changed) {
        period=rates.adjust(period,changed);
        next=clock+period;
    }

    static void storage(Device bus,long clock) {
        if (!bus.online() || !Machines.enabled(bus)) {
            bus.observation=null;
            return;
        }
        var watch=bus.observation;
        if (watch==null) bus.observation=watch=new PortObservation(LatticeSettings.storagePolling());
        if (!watch.due(clock)) return;
        var now=new ResourceCounter();
        long revision=0;
        var items=ExternalStorage.at(bus,false);
        if (items!=null && items.remote()!=null) {
            // Never follow a cycle of Storage Buses. A peer's own changes
            // advance its local revision. Receiving a notification does not.
            revision=items.remote().revision();
        } else {
            if (items!=null) items.collect(now,false,false,true);
            var tanks=ExternalStorage.at(bus,true);
            if (tanks!=null && tanks.remote()==null) tanks.collect(now,true,false,true);
        }
        boolean changed=watch.seen!=null && (!now.sameStock(watch.seen) || revision!=watch.remoteRevision);
        watch.seen=now;
        watch.remoteRevision=revision;
        watch.sampled(clock,changed);
        if (changed) bus.grid.observedStock();
    }
}
