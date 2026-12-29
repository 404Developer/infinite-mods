package com.hytaleinfinite.lattice;

import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/** One fair-share queue per world. Workers see detached simulations only.
 * The world grants time without waiting for calculation or thread startup. */
final class CraftingPreviews {
    private static final ScopedValue<Task> ACTIVE=ScopedValue.newInstance();
    private final ArrayList<Task> queue=new ArrayList<>();

    Task submit(Callable<CraftingQuote.Fit> preview) {
        var task=new Task(preview);
        queue.add(task);
        return task;
    }

    void tick() {
        if (queue.isEmpty()) return;
        queue.removeIf(Task::isDone);
        if (queue.isEmpty()) return;
        long share=1000L*Math.max(1,1000L*LatticeSettings.craftingTime()/queue.size());
        for (var task:queue) task.grant(share);
    }

    /** Called between branches and in long scans. Live order validation and
     * inventory transactions on the world thread never participate. */
    static void checkpoint() {
        if (ACTIVE.isBound()) ACTIVE.get().checkpoint();
    }

    static final class Task extends FutureTask<CraftingQuote.Fit> {
        private final Thread worker;
        private boolean started;
        // Nonzero from the world grant through the end of the slice.
        private volatile long allowance;
        private long deadline;

        private Task(Callable<CraftingQuote.Fit> preview) {
            super(preview);
            worker=Thread.ofVirtual().inheritInheritableThreadLocals(false)
                .name("Lattice order preview").unstarted(this::calculate);
        }

        private void grant(long nanos) {
            if (allowance!=0 || isDone()) return;
            allowance=nanos;
            if (started) LockSupport.unpark(worker);
            else {
                started=true;
                worker.start();
            }
        }

        private void calculate() {
            ScopedValue.where(ACTIVE,this).run(()->{
                deadline=System.nanoTime()+allowance;
                run();
            });
        }

        private void checkpoint() {
            if (isCancelled()) throw new CancellationException();
            long now=System.nanoTime();
            if (now-deadline<0) return;
            allowance=0;
            // Do not keep a snapshot alive if the world stops mid-preview.
            long expiry=now+TimeUnit.SECONDS.toNanos(30);
            while (allowance==0) {
                if (isCancelled() || Thread.interrupted()) throw new CancellationException();
                long remaining=expiry-System.nanoTime();
                if (remaining<=0) throw new CancellationException();
                LockSupport.parkNanos(this,remaining);
            }
            deadline=System.nanoTime()+allowance;
        }
    }
}
