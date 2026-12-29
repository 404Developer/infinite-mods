package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;

/** A readout, never a source of stock. The quote includes intermediates,
 * secondary products and returned containers. A bucket and a single item
 * count equally. Time spent with the world unloaded is excluded. */
final class JobProgress {
    static final BuilderCodec<JobProgress> CODEC=BuilderCodec.builder(JobProgress.class,JobProgress::new)
        .append(new KeyedCodec<>("Order",Codec.STRING),(p,v)->p.order=v,p->p.order).add()
        .append(new KeyedCodec<>("Total",Codec.LONG),(p,v)->p.total=Math.max(0,v),p->p.total).add()
        .append(new KeyedCodec<>("ElapsedNanos",Codec.LONG),(p,v)->{
            p.saved=Math.max(0,v);
            p.started=System.nanoTime();
        },JobProgress::elapsed).add()
        .append(new KeyedCodec<>("Dispatches",new com.hypixel.hytale.codec.codecs.map.MapCodec<>(
            Codec.LONG,java.util.HashMap::new)),(p,v)->p.dispatches=new java.util.HashMap<>(v),p->p.dispatches).add()
        .append(new KeyedCodec<>("Remaining",JobInventory.CODEC),(p,v)->p.remaining=v,p->p.remaining).add().build();

    String order=java.util.UUID.randomUUID().toString();
    // Exact per-recipe allowance from the paid plan. Two recipes can
    // produce the same key, so output counts cannot safely authorize work.
    java.util.Map<String,Long> dispatches=new java.util.HashMap<>();
    void dispatched(String id) { dispatches.computeIfPresent(id,(key,n)->Math.max(0,n-1)); }

    // Only routes picked by the original quote can start out of order. A
    // batch boundary switches the final recipe and is never a child task.
    private List<String> suppliers;
    private int cursor;
    List<String> suppliers(JobInventory stock) {
        if (suppliers==null) suppliers=stock.routes.entrySet().stream()
            .filter(e->!e.getKey().startsWith("@batch/")).map(java.util.Map.Entry::getValue)
            .filter(dispatches::containsKey).distinct().sorted().toList();
        return suppliers;
    }
    String nextSupplier() {
        var id=suppliers.get(cursor++);
        if (cursor==suppliers.size()) cursor=0;
        return id;
    }

    private JobInventory remaining=new JobInventory();
    private long total,saved,started=System.nanoTime();

    private JobProgress() {}
    JobProgress(JobInventory products) {
        remaining=products.copy();
        total=weight();
    }
    JobProgress copy() {
        var copy=new JobProgress(remaining);
        copy.order=order;
        copy.dispatches.putAll(dispatches);
        copy.total=total;
        copy.saved=saved;
        // Placing a spatial snapshot resumes its clock at the destination.
        if (!frozen) copy.started=started;
        return copy;
    }

    private boolean frozen;
    void freezeForTransfer() {
        saved=elapsed();
        frozen=true;
    }
    void freezeAtSavedTime() { frozen=true; }
    void matchTransferTime(JobProgress snapshot) {
        saved=snapshot.saved;
        frozen=true;
    }

    private long elapsed() {
        return frozen ? saved : saved+Math.clamp(System.nanoTime()-started,0,Long.MAX_VALUE-saved);
    }
    private long weight() {
        long value=0;
        for (var entry:remaining.entries)
            value+=entry.amount()*(FluidParcel.fluid(entry.sample())==null ? 1000L : 1L);
        return value;
    }

    void received(ItemStack sample,int count) { remaining.change(sample,count,false); }

    /** Display-only split between unallocated stock, active outputs and later
     * recipes. Waiting for a shared Assembler does not open an external receipt. */
    record Contents(List<Storage.Entry> held,List<Storage.Entry> machines,
                    List<Storage.Entry> assembling,List<Storage.Entry> planned) {
        List<Storage.Entry> incoming(QuantumProcess transit) {
            var due=transit==null ? machines : transit.outstanding(machines);
            if (assembling.isEmpty()) return due;
            if (due.isEmpty()) return assembling;
            var both=new JobInventory();
            both.entries.addAll(due);
            for (var e:assembling) both.change(e.sample(),(int)e.amount(),true);
            return List.copyOf(both.entries);
        }
    }

    static Contents contents(Device cpu) {
        List<Storage.Entry> held=cpu==null || cpu.reserved==null ? List.of() : List.copyOf(cpu.reserved.entries);
        List<Storage.Entry> machines=cpu==null || cpu.expected==null ? List.of() : List.copyOf(cpu.expected.entries);
        if (cpu==null || cpu.pending<=0 || cpu.schedule==null)
            return new Contents(held,machines,List.of(),List.of());
        var planned=cpu.schedule.remaining.copy();
        for (var e:machines) planned.change(e.sample(),(int)e.amount(),false);
        var parts=QuantumWorkshop.assigned(cpu);
        if (parts.isEmpty()) return new Contents(held,machines,List.of(),List.copyOf(planned.entries));
        var unused=new JobInventory();
        unused.entries.addAll(held);
        var working=new JobInventory();
        for (var part:parts) part.describe(cpu.grid,unused,working);
        for (var e:working.entries) planned.change(e.sample(),(int)e.amount(),false);
        return new Contents(List.copyOf(unused.entries),machines,List.copyOf(working.entries),List.copyOf(planned.entries));
    }

    private static String duration(long seconds) {
        if (seconds<60) return seconds+"s";
        if (seconds<3600) return seconds/60+"m "+seconds%60+"s";
        if (seconds<86_400) return seconds/3600+"h "+seconds/60%60+"m";
        return seconds/86_400+"d "+seconds/3600%24+"h";
    }
    int parts(int scale) {
        return total==0 ? 0 : (int)((total-Math.min(total,weight()))*scale/total);
    }
    static String light(Device cpu) {
        if (cpu==null) return com.hytaleinfinite.api.world.Blocks.DEFAULT_STATE;
        if (cpu.pending==0) return cpu.reserved==null ? "Connected" : "Returning";
        return cpu.schedule==null ? "Waiting" : "Work"+Math.min(7,cpu.schedule.parts(8));
    }

    static String line(Device cpu) {
        if (cpu.schedule==null || cpu.pending<=0 || cpu.schedule.total==0) return "";
        var clock=cpu.schedule;
        long left=Math.min(clock.total,clock.weight()),done=clock.total-left;
        double seconds=clock.elapsed()/1e9;
        String eta=done==0 ? "—" : duration((long)Math.ceil(seconds*left/done));
        return done*100/clock.total+"%   "+duration((long)seconds)+"   ETA "+eta;
    }
}
