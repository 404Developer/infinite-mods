package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Evidence kept with a provider whose machine accepted a linked shipment.
 * Ordinary providers can have several orders in flight. These are counts of
 * outstanding returns, never another inventory or an exclusive lock. */
final class DispatchRecord {
    private static final int LIMIT=256;
    private static final BuilderCodec<DispatchRecord> ENTRY=BuilderCodec.builder(DispatchRecord.class,DispatchRecord::new)
        .append(new KeyedCodec<>("Claim",Codec.UUID_STRING),(r,v)->r.claim=v,r->r.claim).add()
        .append(new KeyedCodec<>("Target",Codec.LONG),(r,v)->r.target=v,r->r.target).add()
        .append(new KeyedCodec<>("Outstanding",JobInventory.CODEC),(r,v)->r.due=v,r->r.due).add().build();
    static final ArrayCodec<DispatchRecord> CODEC=new ArrayCodec<>(ENTRY,n->{
        if (n>LIMIT) throw new IllegalArgumentException("Too many outstanding dispatches");
        return new DispatchRecord[n];
    });

    private UUID claim;
    long target;
    JobInventory due;

    private DispatchRecord() {}

    DispatchRecord shifted(int dx,int dy,int dz) {
        var copy=new DispatchRecord();
        copy.claim=claim;
        copy.target=com.hytaleinfinite.api.world.BlockPos.offset(target,dx,dy,dz);
        copy.due=due.copy();
        return copy;
    }

    static DispatchRecord find(Device provider,UUID claim) {
        if (claim!=null) for (var r:provider.dispatched) if (claim.equals(r.claim)) return r;
        return null;
    }

    // Never change a record in an existing snapshot. Device clones can share it.
    static void save(Device d,UUID claim,long target,JobInventory due) {
        var old=find(d,claim);
        if (old!=null && old.target==target && old.due.entries.equals(due.entries)) return;
        var list=new ArrayList<>(d.dispatched);
        list.remove(old);
        if (due.entries.isEmpty()) SettledClaims.remember(d,claim);
        else {
            var next=new DispatchRecord();
            next.claim=claim;
            next.target=target;
            next.due=due.copy();
            if (list.size()>=LIMIT) list.removeFirst();
            list.add(next);
        }
        d.dispatched=List.copyOf(list);
        d.changed();
    }

    static void retire(Device d,QuantumJobs.Board board) {
        for (var entry:d.dispatched) {
            boolean paid=board.settled().stream().anyMatch(keys->keys.contains(entry.claim));
            if (!paid && !board.released().take(entry.claim)) continue;
            if (paid) SettledClaims.remember(d,entry.claim);
            var remaining=new ArrayList<>(d.dispatched);
            remaining.remove(entry);
            d.dispatched=List.copyOf(remaining);
            d.changed();
        }
    }
}
