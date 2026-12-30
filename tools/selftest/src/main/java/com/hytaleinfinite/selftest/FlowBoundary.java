package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.Blocks;
import java.util.concurrent.CompletableFuture;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** The pipe, the receiver and only the top section of its live supply unload together. */
final class FlowBoundary {
    private static final long LOWER=pack(2282,159,2057), TOP=offset(LOWER,UP), SINK=offset(TOP,2,0,0);
    private static final int TOTAL=94_133;
    private static final String TYPE="Stowage_Cobalt_Cistern";
    private final FlowTrials t;
    private CompletableFuture<Ref<ChunkStore>> bottom, top;
    private CompletableFuture<Void> save;
    private WorldChunk chunk;
    private FluidPort old, detached;
    private int sent;
    private ChunkSection base, upper;

    FlowBoundary(FlowTrials t) { this.t=t; }

    private ChunkSection pin(CompletableFuture<Ref<ChunkStore>> section) {
        if(!section.isDone() || !section.join().isValid()) return null;
        var ref=section.join();
        var loaded=ref.getStore().getComponent(ref,ChunkSection.getComponentType());
        loaded.addKeepLoaded();
        return loaded;
    }

    private void awake(CompletableFuture<Ref<ChunkStore>> section, ChunkSection loaded) {
        if(loaded==null) return;
        loaded.resetActiveTimer();
        OldTorchTests.near(section);
    }

    void play(int step) {
        var chunks=t.world.getChunkStore();
        if(step>1 && step<=480) {
            if(base==null) base=pin(bottom);
            if(upper==null && (step<=245 || step>325)) upper=pin(top);
            if(chunk==null && base!=null) {
                chunk=chunks.getChunkComponent(ChunkUtil.indexChunkFromBlock(x(LOWER),z(LOWER)), WorldChunk.getComponentType());
                chunk.addKeepLoaded();
            }
            awake(bottom,base);
            awake(top,upper);
        }
        switch(step) {
            case 1 -> {
                bottom=chunks.getChunkSectionReferenceAtBlockAsync(x(LOWER),y(LOWER),z(LOWER));
                top=chunks.getChunkSectionReferenceAtBlockAsync(x(TOP),y(TOP),z(TOP));
            }
            case 180 -> {
                t.test(base!=null && upper!=null,"Two sections loaded for a live split");
                t.put(LOWER,TYPE);
                t.place(TOP,TYPE);
                t.put(offset(TOP,EAST),"Circuitry_Fluid_Pipe");
                t.put(SINK,TYPE);
                old=t.tank(LOWER);
                t.test(old.capacity()==128_000 && old.insert("Lava",TOTAL,false)==TOTAL,"Paid split bank");
                t.pull(TOP,true);
            }
            case 245 -> {
                t.test(t.tank(SINK)!=null,"Active destination at top of bank");
                sent=t.tank(SINK).amount();
                t.test(sent>0 && sent<TOTAL-64_000 && old.amount()+sent==TOTAL,"Pull at top before unload");
                save=OldTorchTests.save(t.world,top.join(),x(TOP),y(TOP),z(TOP));
                upper.removeKeepLoaded();
                upper=null;
                chunks.removeSection(top.join(),RemoveReason.UNLOAD);
                detached=t.tank(LOWER);
                t.test(!old.canExtract() && detached.amount()==64_000 && detached.capacity()==64_000,
                    "Old handle retires at the split and the untouched lower section stays full");
            }
            case 325 -> {
                t.test(save.isDone() && !save.isCompletedExceptionally() && detached.amount()==64_000
                    && Blocks.sectionRef(t.world,x(TOP),y(TOP),z(TOP))==null,"No forced load or debit");
                top=chunks.getChunkSectionReferenceAtBlockAsync(x(TOP),y(TOP),z(TOP));
            }
            case 414 -> {
                t.test(top.isDone() && top.join().isValid(),"Reload saved section");
                t.test(upper!=null,"Upper reservoir awake");
            }
            case 480 -> {
                t.pull(TOP,false);
                int after=t.tank(SINK).amount();
                t.test(after>sent && after+t.tank(LOWER).amount()==TOTAL && t.tank(LOWER).capacity()==128_000
                    && !old.canExtract() && !detached.canExtract() && "Lava".equals(t.tank(SINK).fluid()),
                    "Restored pipe resumes and neither old handle follows the joined column");
                base.removeKeepLoaded();
                upper.removeKeepLoaded();
                chunk.removeKeepLoaded();
            }
        }
    }
}
