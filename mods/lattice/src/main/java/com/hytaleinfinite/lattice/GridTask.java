package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Objects;
import java.util.TreeSet;

/** A device callback on the Hytale world clock. Intervals and elapsed times
 * are native world ticks, including time asleep. A task stays with its block
 * through rewiring. The handler can check online() to handle loss of power.
 * Scheduling and cancellation must take place on the owning world thread. */
public final class GridTask implements AutoCloseable {
    public enum Rate { SLEEP, IDLE, SLOWER, SAME, FASTER, URGENT }
    @FunctionalInterface public interface Handler {
        Rate run(Device endpoint,long elapsed);
    }
    public record Status(boolean sleeping,boolean queued,boolean running,boolean closed,int interval,long due) {}

    /** Only awake tasks are sorted. Sleeping tasks are checked for block removal at rebuild. */
    static final class Queue {
        private long serial;
        private final HashSet<GridTask> members=new HashSet<>();
        private final TreeSet<GridTask> pending=new TreeSet<>(Comparator
            .comparingLong((GridTask task)->task.due).thenComparingLong(task->task.order));

        void dispatch(long tick) {
            while (!pending.isEmpty() && pending.first().due<=tick) pending.pollFirst().invoke(tick);
        }

        void prune() {
            if (members.isEmpty()) return;
            for (var task:members.toArray(GridTask[]::new)) if (!task.endpoint.attached()) task.close();
        }
    }

    private final Queue queue;
    private final Device endpoint;
    private final World world;
    private final long order;
    private final int min,max;
    private long last,due;
    private int interval;
    private Handler handler;
    private boolean running;

    GridTask(Queue queue,Device endpoint,int min,int max,int initial,boolean sleeping,Handler handler) {
        if (min<1 || max<min || initial<min || initial>max) throw new IllegalArgumentException("Invalid tick interval");
        this.handler=Objects.requireNonNull(handler);
        this.endpoint=endpoint;
        this.world=endpoint.grid.world;
        this.queue=queue;
        this.min=min;
        this.max=max;
        this.interval=initial;
        last=world.getTick();
        order=queue.serial++;
        queue.members.add(this);
        if (!sleeping) schedule(last+initial);
    }

    private void schedule(long time) {
        due=time;
        queue.pending.add(this);
    }

    private void thread() {
        if (!world.isInThread()) throw new IllegalStateException("Use the owning world thread");
    }

    public Status status() {
        thread();
        return new Status(handler!=null && due==0 && !running,due!=0,running,handler==null,interval,due);
    }

    public boolean sleep() {
        thread();
        if (handler==null || running || due==0) return false;
        queue.pending.remove(this);
        due=0;
        interval=max;
        return true;
    }

    /** Resume the current cadence. A missed deadline is served on the next world tick. */
    public boolean wake() {
        thread();
        if (handler==null || running || due!=0) return false;
        schedule(Math.max(world.getTick()+1,last+interval));
        return true;
    }

    /** Request a callback next tick even if a previous deadline is further away. */
    public boolean alert() {
        thread();
        if (handler==null || running) return false;
        if (due!=0) queue.pending.remove(this);
        schedule(world.getTick()+1);
        return true;
    }

    private void invoke(long tick) {
        due=0;
        if (!endpoint.attached()) { close(); return; }
        running=true;
        try {
            var result=Objects.requireNonNull(handler.run(endpoint,tick-last));
            if (handler==null) return;
            last=tick;
            interval=switch (result) {
                case SLEEP,IDLE -> max;
                case URGENT -> min;
                case SLOWER -> interval==max ? max : interval+1;
                case FASTER -> Math.max(min,interval-2);
                case SAME -> interval;
            };
            if (result!=Rate.SLEEP) schedule(tick+interval);
        } catch (RuntimeException failure) {
            close();
            System.getLogger(GridTask.class.getName()).log(System.Logger.Level.WARNING,
                "Stopped a failing Lattice device callback",failure);
        } finally { running=false; }
    }

    @Override public void close() {
        thread();
        if (handler==null) return;
        if (due!=0) queue.pending.remove(this);
        due=0;
        handler=null;
        queue.members.remove(this);
    }
}
