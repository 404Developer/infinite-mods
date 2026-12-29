package com.hytaleinfinite.lattice;

import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort.StockStamp;
import com.hytaleinfinite.api.world.BlockPos;

/** Adaptive observation only. A real transfer always sees the current
 * inventory and checks the current access policy on its owning world. */
final class PortObservation {
    private final LatticeSettings.Polling rates;
    private long next,remoteRevision;
    private int period;
    private ResourceCounter seen;
    private StockStamp stamp;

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
        long target=BlockPos.offset(bus.pos,bus.face);
        var port=ItemLookup.find(bus.grid.world,BlockPos.x(target),BlockPos.y(target),BlockPos.z(target),bus.face.opposite());
        var stamp=port==null ? null : port.stockStamp();
        var earlier=watch.stamp;
        watch.stamp=stamp;
        if (stamp!=null) {
            boolean changed=watch.seen!=null || earlier!=null && !stamp.equals(earlier);
            watch.seen=null;
            watch.sampled(clock,changed);
            // A volatile permission or remote member wakes active consumers without walking
            // every member just to check an idle storage bus. Transfers never consult this hint.
            if (changed || stamp.dynamic()) bus.grid.observedStock();
            return;
        }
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
        boolean changed=earlier!=null || watch.seen!=null && (!now.sameStock(watch.seen) || revision!=watch.remoteRevision);
        watch.seen=now;
        watch.remoteRevision=revision;
        watch.sampled(clock,changed);
        if (changed) bus.grid.observedStock();
    }
}
