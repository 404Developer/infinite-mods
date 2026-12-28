package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ClearTransaction;

/** Single-slot Dock. Resolve permissions and the mounted handle in the world
 * before allowing consecutive writes to that file. Every inventory access
 * ends the run and sees a normal, up-to-date item, even during extraction. */
final class DiskTray extends SimpleItemContainer {
    private Writer current;

    DiskTray() { super((short)1); }
    DiskTray(SimpleItemContainer loaded) { super(loaded); }

    // The worker owns no block or inventory references. A revoked writer
    // must return to the world thread to recheck the mount and its identity.
    static final class Writer {
        private final String token,path;
        private final int capacity;
        private Drive disk;
        private boolean dirty;

        Writer(Drive disk,String token,String path,int capacity) {
            this.disk=disk;
            this.token=token;
            this.path=path;
            this.capacity=capacity;
        }

        synchronized int write(String handle,int offset,String bytes) {
            if (disk==null || !token.equals(handle)) return Wire.RECHECK;
            int end=disk.update(path,offset,bytes,capacity);
            if (end>=0 && !bytes.isEmpty()) dirty=true;
            return end;
        }

        synchronized ItemStack finish(ItemStack stack) {
            var saved=dirty?disk.attach(stack):stack;
            disk=null;
            return saved;
        }
    }

    synchronized Writer begin(ItemStack saved,Drive disk,String token,String path,int capacity) {
        if (current!=null || super.internal_getSlot((short)0)!=saved) return null;
        return current=new Writer(disk,token,path,capacity);
    }

    synchronized void finish() {
        if (current==null) return;
        var stack=super.internal_getSlot((short)0);
        var saved=current.finish(stack);
        current=null;
        if (saved!=stack) super.internal_setSlot((short)0,saved);
    }

    @Override protected synchronized ItemStack internal_getSlot(short slot) {
        finish();
        return super.internal_getSlot(slot);
    }
    @Override protected synchronized ItemStack internal_setSlot(short slot,ItemStack stack) {
        finish();
        return super.internal_setSlot(slot,stack);
    }
    @Override protected synchronized ItemStack internal_removeSlot(short slot) {
        finish();
        return super.internal_removeSlot(slot);
    }
    @Override protected synchronized ClearTransaction internal_clear() {
        finish();
        return super.internal_clear();
    }
    @Override public SimpleItemContainer clone() {
        finish();
        return super.clone();
    }
}
