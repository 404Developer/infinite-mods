package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Objects;
import org.bson.BsonDocument;

/** Detached data for pack integrations and configuration menus. TYPE stores
 * filter keys, REQUEST stores positive targets, and STORAGE limits each slot
 * to its configured capacity. These slots never mint physical inventory. */
public final class ResourceSlots {
    public enum Mode { TYPE, REQUEST, STORAGE }
    public enum Medium { ANY, ITEMS, FLUIDS }
    private final Medium medium;
    private final Mode mode;
    private final ResourceStack[] slots;
    private final long limit;
    private final Runnable listener;
    private boolean batching,dirty;

    public ResourceSlots(int size,Mode mode,long limit,Runnable listener) {
        this(size,mode,Medium.ANY,limit,listener);
    }

    public ResourceSlots(int size,Mode mode,Medium medium,long limit,Runnable listener) {
        this.medium=Objects.requireNonNull(medium);
        if (size<0 || size>65536 || limit<=0) throw new IllegalArgumentException("Invalid inventory dimensions");
        this.mode=Objects.requireNonNull(mode);
        this.slots=new ResourceStack[size];
        this.limit=limit;
        this.listener=listener;
    }

    public int size() { return slots.length; }
    public Mode mode() { return mode; }
    public Medium medium() { return medium; }

    private boolean allowed(ResourceStack entry) {
        return switch (medium) {
            case ITEMS -> entry.type()==ResourceStack.Type.ITEM;
            case FLUIDS -> entry.type()==ResourceStack.Type.FLUID;
            case ANY -> true;
        };
    }

    /** A zero-count key suitable for comparisons without materializing stock. */
    public ResourceStack key(int index) {
        var entry=get(index);
        return entry!=null && entry.available() ? entry.withAmount(0) : null;
    }
    public boolean isEmpty() {
        for (var stack:slots) if (stack!=null) return false;
        return true;
    }
    public ResourceStack get(int index) { return slots[index]; }
    public long amount(int index) { return slots[index]==null ? 0 : slots[index].amount(); }
    /** Normalized item-only view. Fluids and missing assets are never items. */
    public ItemStack item(int index) { return slots[index]==null ? null : slots[index].item(); }

    public ItemStack display(int index) {
        var entry=get(index);
        return entry==null ? null : entry.item()!=null ? entry.item() : entry.wrap();
    }

    /** Accept a ghost slot edit. A physical canister is an item. Only a
     * wrapped fluid key represents liquid. Invalid edits leave the slot alone. */
    public boolean edit(int index,ItemStack icon) {
        if (mode==Mode.STORAGE) throw new IllegalStateException("Storage has no ghost slots");
        var old=get(index);
        if (old!=null && !old.available()) return false;
        if (ItemStack.isEmpty(icon)) {
            set(index,null);
            return true;
        }
        ResourceStack next;
        try {
            next=IndexEntry.marker(icon.getItemId()) ? ResourceStack.unwrap(icon)
                : ResourceStack.item(icon,icon.getQuantity());
        } catch (IllegalArgumentException malformed) {
            return false;
        }
        if (next==null || !next.available() || !allowed(next) || mode==Mode.REQUEST && next.amount()>limit) return false;
        set(index,next);
        return true;
    }

    public void set(int index,ResourceStack entry) {
        Objects.checkIndex(index,size());
        if (entry!=null && entry.available()) {
            if (!allowed(entry)) return;
            if (mode==Mode.TYPE) entry=entry.withAmount(0);
            else if (entry.amount()<=0) entry=mode==Mode.REQUEST && slots[index]==null ? entry.withAmount(1) : null;
            else if (entry.amount()>limit) throw new IllegalArgumentException("Slot over capacity");
        }
        if (Objects.equals(slots[index],entry)) return;
        slots[index]=entry;
        if (batching) dirty=true;
        else if (listener!=null) listener.run();
    }

    public void beginBatch() {
        if (batching) throw new IllegalStateException("Batch already open");
        batching=true;
    }

    public void endBatch() {
        if (!batching) throw new IllegalStateException("No batch open");
        batching=false;
        if (dirty) {
            dirty=false;
            if (listener!=null) listener.run();
        }
    }

    private void batch(Runnable work) {
        if (batching) { work.run(); return; }
        beginBatch();
        try { work.run(); } finally { endBatch(); }
    }

    public void clear() { batch(()->{ for (int i=0;i<size();i++) set(i,null); }); }

    public long insert(int index,ResourceStack entry,boolean simulate) {
        return indexed(index,entry,true,simulate);
    }

    public long extract(int index,ResourceStack entry,boolean simulate) {
        return indexed(index,entry,false,simulate);
    }

    private long indexed(int index,ResourceStack entry,boolean add,boolean simulate) {
        if (mode!=Mode.STORAGE) throw new IllegalStateException("Configuration entries are not stock");
        var old=get(index);
        if (entry==null || !entry.available() || !allowed(entry) || entry.amount()<=0
            || (old==null ? !add : !entry.sameKey(old))) return 0;
        long current=amount(index);
        long moved=Math.min(entry.amount(),add ? limit-current : current);
        if (!simulate && moved>0) set(index,entry.withAmount(add ? current+moved : current-moved));
        return moved;
    }

    public long insert(ResourceStack entry,boolean simulate) { return transfer(entry,true,simulate); }
    public long extract(ResourceStack entry,boolean simulate) { return transfer(entry,false,simulate); }

    private long transfer(ResourceStack entry,boolean add,boolean simulate) {
        if (mode!=Mode.STORAGE) throw new IllegalStateException("Configuration entries are not stock");
        if (entry==null || !entry.available() || !allowed(entry) || entry.amount()<=0) return 0;
        boolean own=!simulate && !batching;
        if (own) beginBatch();
        long left=entry.amount();
        try {
            // Top up matching stacks before opening a second slot.
            for (int pass=0;pass<(add ? 2 : 1) && left>0;pass++)
                for (int i=0;i<size() && left>0;i++) {
                    if (pass==0 ? !entry.sameKey(slots[i]) : slots[i]!=null) continue;
                    left-=indexed(i,entry.withAmount(left),add,simulate);
                }
            return entry.amount()-left;
        } finally { if (own) endBatch(); }
    }

    public BsonDocument save() {
        var data=new BsonDocument();
        for (int i=0;i<size();i++) if (slots[i]!=null) data.put(Integer.toString(i),slots[i].save());
        return data;
    }

    public void write(BsonDocument parent,String key) {
        if (isEmpty()) parent.remove(key);
        else parent.put(key,save());
    }

    public void read(BsonDocument parent,String key) { read(parent.getDocument(key,new BsonDocument())); }

    /** Missing indices clear the corresponding slot. Extra indices are ignored.
     * Validate the entire replacement before notifying or changing any slot. */
    public void read(BsonDocument data) {
        var next=new ResourceSlots(size(),mode,medium,limit,null);
        for (int i=0;i<size();i++) {
            String key=Integer.toString(i);
            if (data.containsKey(key)) next.set(i,ResourceStack.read(data.getDocument(key)));
        }
        batch(()->{ for (int i=0;i<size();i++) set(i,next.get(i)); });
    }
}
