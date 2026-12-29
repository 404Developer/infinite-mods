package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Short-lived, world-thread access to mounted Lattice cells, including linked banks.
 * A local chest exposes just its own cartridge. External inventories and machines
 * cannot roll back their effects and are outside this snapshot. Amounts are item
 * counts or mB. Operations return the amount accepted, which may be partial.
 * Check those amounts before committing. Closing without commit discards changes. */
public final class CellTransaction implements AutoCloseable {
    private final Device endpoint;
    private final Grid grid;
    private final boolean local;
    private final CellTransaction parent;
    private CellTransaction child;
    private Storage.Batch items,tanks;
    private boolean closed;

    CellTransaction(Device endpoint) {
        this.endpoint=endpoint;
        grid=endpoint.grid;
        if (grid==null || !grid.world.isInThread() || !endpoint.online() || !endpoint.attached())
            throw new IllegalStateException("Open a transaction on the world thread of an online device");
        parent=null;
        local=endpoint.localCell();
        var storage=endpoint.storage();
        items=storage.new Batch(false);
        tanks=storage.new Batch(true);
    }

    private CellTransaction(CellTransaction parent) {
        this.parent=parent;
        endpoint=parent.endpoint;
        grid=parent.grid;
        local=parent.local;
        items=parent.items.fork();
        tanks=parent.tanks.fork();
    }

    private void active() {
        if (closed || child!=null || !grid.world.isInThread())
            throw new IllegalStateException("Transaction closed, suspended or used from another thread");
    }

    /** Suspend this transaction while the caller tries an optional set of changes. */
    public CellTransaction nested() {
        active();
        return child=new CellTransaction(this);
    }

    /** Detached working totals. Editing them does not change the pending transaction. */
    public ResourceCounter balances() {
        active();
        var counter=items.stock();
        tanks.fluids().forEach(counter::addFluid);
        return counter;
    }

    public Map<ItemStack,Long> items() {
        active();
        var out=new LinkedHashMap<ItemStack,Long>();
        for (var e:items.entries()) out.put(e.sample(),e.amount());
        return Collections.unmodifiableMap(out);
    }

    public Map<String,Long> fluids() {
        active();
        return Collections.unmodifiableMap(tanks.fluids());
    }

    public long count(ItemStack key) {
        active();
        return ItemStack.isEmpty(key) ? 0 : items.stock().count(key);
    }

    public long volume(String id) {
        active();
        return tanks.fluids().getOrDefault(id,0L);
    }

    /** Bulk transfers visit each eligible mount once, even for a Long.MAX_VALUE
     * offer. The accepted amount includes intentional Void Card disposal. */
    public int insert(ItemStack key,int count) { return (int)item(false,null,-1,key,count,true); }
    public long insert(ItemStack key,long count) { return item(false,null,-1,key,count,true); }
    public int extract(ItemStack key,int count) { return (int)item(false,null,-1,key,count,false); }
    public long extract(ItemStack key,long count) { return item(false,null,-1,key,count,false); }
    public int fill(String id,int amount) { return (int)fluid(false,null,-1,id,amount,true); }
    public long fill(String id,long amount) { return fluid(false,null,-1,id,amount,true); }
    public int drain(String id,int amount) { return (int)fluid(false,null,-1,id,amount,false); }
    public long drain(String id,long amount) { return fluid(false,null,-1,id,amount,false); }

    /** Indexed operations only address a single local drive or chest bay.
     * An empty bay, wrong resource, or a drive outside this view returns zero. */
    public int insert(Device drive,int bay,ItemStack key,int count) { return (int)item(true,drive,bay,key,count,true); }
    public long insert(Device drive,int bay,ItemStack key,long count) { return item(true,drive,bay,key,count,true); }
    public int extract(Device drive,int bay,ItemStack key,int count) { return (int)item(true,drive,bay,key,count,false); }
    public long extract(Device drive,int bay,ItemStack key,long count) { return item(true,drive,bay,key,count,false); }
    public int fill(Device drive,int bay,String id,int amount) { return (int)fluid(true,drive,bay,id,amount,true); }
    public long fill(Device drive,int bay,String id,long amount) { return fluid(true,drive,bay,id,amount,true); }
    public int drain(Device drive,int bay,String id,int amount) { return (int)fluid(true,drive,bay,id,amount,false); }
    public long drain(Device drive,int bay,String id,long amount) { return fluid(true,drive,bay,id,amount,false); }

    private long item(boolean indexed,Device drive,int bay,ItemStack key,long count,boolean add) {
        active();
        if (count<=0 || !IndexEntry.known(key) || !Cell.storable(key)) return 0;
        return !indexed ? items.changeCells(key,null,count,add)
            : items.indexed(drive,bay,key,null,count,add);
    }

    private long fluid(boolean indexed,Device drive,int bay,String id,long amount,boolean add) {
        active();
        if (amount<=0 || !IndexEntry.knownFluid(id)) return 0;
        return !indexed ? tanks.changeCells(null,id,amount,add)
            : tanks.indexed(drive,bay,null,id,amount,add);
    }

    // Try the joint terminal debit without skipping an earlier external supplier.
    // The caller discards this snapshot if either reservation is short.
    boolean reserveVessel(ItemStack empty,String id,int amount) {
        active();
        return amount>0 && IndexEntry.known(empty) && IndexEntry.knownFluid(id)
            && items.reserve(empty,null,1)==1 && tanks.reserve(null,id,amount)==amount;
    }

    /** Consume this transaction. A child commit merges into its parent only.
     * An outer commit returns false without writing if a mounted cartridge
     * changed, a drive became unavailable, or the grid was replaced. */
    public boolean commit() {
        active();
        if (parent!=null) {
            parent.items=items;
            parent.tanks=tanks;
            close();
            return true;
        }
        closed=true;
        return endpoint.grid==grid && endpoint.online() && endpoint.attached() && endpoint.localCell()==local
            && items.commitWith(tanks);
    }

    @Override public void close() {
        if (closed) return;
        if (!grid.world.isInThread()) throw new IllegalStateException("Close on the owning world thread");
        for (var t=this;t!=null;t=t.child) t.closed=true;
        if (parent!=null) parent.child=null;
    }
}
