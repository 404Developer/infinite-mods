package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.concurrent.atomic.AtomicBoolean;

/** Private cartridge or pattern store. A peer can exchange complete, immutable items.
 * It cannot dispatch inventory events, call into a world or retain a device. */
final class DriveSlots extends SimpleItemContainer {
    // SimpleItemContainer compares its contents. Two identical, separately
    // mounted Drives must remain distinct during a network transaction.
    final Object identity=new Object();
    private final java.util.concurrent.atomic.AtomicLong revision=new java.util.concurrent.atomic.AtomicLong();
    long version() { return revision.get(); }
    void revise() { revision.incrementAndGet(); }
    private final AtomicBoolean received=new AtomicBoolean();

    DriveSlots(short count,SimpleItemContainer source) {
        super(count);
        if (source!=null) Containers.copy(source,this);
    }

    SimpleItemContainer snapshot() {
        lockForRead();
        try { return new SimpleItemContainer(this); }
        finally { unlockForRead(); }
    }

    ItemStack read(short slot) {
        lockForRead();
        try { return internal_getSlot(slot); }
        finally { unlockForRead(); }
    }

    // Read only the item IDs under one lock, without copying any stored items.
    int upkeep() {
        lockForRead();
        try {
            int total=0;
            for (short i=0;i<getCapacity();i++) total+=Cell.upkeep(internal_getSlot(i));
            return total;
        } finally { unlockForRead(); }
    }

    boolean acquire() { return lock.writeLock().tryLock(); }
    void release() { lock.writeLock().unlock(); }
    boolean refresh() { return received.getAndSet(false); }

    // Under write lock. Only the owning world handles change notifications.
    void exchange(short slot,ItemStack next,boolean remote) {
        internal_setSlot(slot,next);
        if (remote) { revise(); received.set(true); }
    }
}
