package com.hytaleinfinite.lattice;

import java.util.Objects;
import java.util.function.Consumer;

/** Availability notifications for integrations that suspend work when there
 * is too little energy or free space. Subscribe and use the grid on its world
 * thread. Query the initial state directly. Repeated changes in one tick are
 * coalesced, and listeners run outside the shared power lock. */
public final class PowerWatch implements AutoCloseable {
    public enum Kind { SUPPLY, RECEIVE }
    public record Event(Kind kind,long stored,long room) {}

    private final Device endpoint;
    private final long supplyAt,roomAt;
    private volatile Consumer<Event> listener;
    private boolean supplied=true,receiving=true;
    private long stored,room;
    private Event supply,receive;

    PowerWatch(Device endpoint,long supplyAt,long roomAt,Consumer<Event> listener) {
        if (supplyAt<=0 || roomAt<=0) throw new IllegalArgumentException("Use positive whole energy units");
        this.endpoint=endpoint;
        this.supplyAt=supplyAt;
        this.roomAt=roomAt;
        this.listener=Objects.requireNonNull(listener);
        sample(true);
    }

    public boolean closed() { return listener==null; }
    @Override public void close() { listener=null; }

    void changed(Grid grid) {
        if (!closed() && endpoint.grid!=null && endpoint.grid.supplyGroup()==grid.supplyGroup()) sample(false);
    }

    private void sample(boolean initial) {
        var grid=endpoint.grid;
        if (grid==null || !grid.current()) return;
        long available,space;
        synchronized (Interworld.class) {
            available=grid.energy();
            space=grid.deposit(Long.MAX_VALUE,true);
        }
        if (stored==available && room==space) return;
        stored=available;
        room=space;
        if (initial) return;
        boolean source=available>=supplyAt, sink=space>=roomAt;
        if (source && !supplied) supply=new Event(Kind.SUPPLY,available,space);
        if (sink && !receiving) receive=new Event(Kind.RECEIVE,available,space);
        supplied=source;
        receiving=sink;
    }

    void dispatch() {
        if (closed()) return;
        if (!endpoint.attached()) { close(); return; }
        sample(false);
        if (!endpoint.grid.current()) return;
        var grants=supply;
        var accepts=receive;
        supply=receive=null;
        try {
            if (grants!=null) notify(grants);
            if (accepts!=null) notify(accepts);
        } catch (RuntimeException failure) {
            close();
            System.getLogger(PowerWatch.class.getName()).log(System.Logger.Level.WARNING,
                "Stopped a failing grid power listener",failure);
        }
    }

    private void notify(Event event) {
        var active=listener;
        if (active!=null) active.accept(event);
    }
}
