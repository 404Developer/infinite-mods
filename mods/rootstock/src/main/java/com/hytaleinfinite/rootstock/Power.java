package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;

public final class Power implements Component<ChunkStore>, EnergyStorage {
    static ComponentType<ChunkStore,Power> type;
    static final BuilderCodec<Power> CODEC=BuilderCodec.builder(Power.class,Power::new)
        .append(new KeyedCodec<>("CapacityMultiplier",Codec.INTEGER),(p,v)->p.multiplier=Math.clamp(v,1,7),p->p.multiplier).add()
        .append(new KeyedCodec<>("Energy",Codec.LONG),(p,v)->p.energy=Math.clamp(v,0,560000),p->p.energy).add()
        .build();
    private long energy;
    int multiplier=1;
    public long insert(long amount,boolean simulate) {
        long n=Math.min(Math.max(0,amount),Math.max(0,getCapacity()-energy));
        if(!simulate) energy+=n;
        return n;
    }
    public long extract(long amount,boolean simulate) { return 0; }
    public boolean canExtract() { return false; }
    public long getAmount() { return energy; }
    public long getCapacity() { return 80000L*multiplier; }
    boolean pay(long cost) {
        if(energy<cost) return false;
        energy-=cost;
        return true;
    }
    @Override public Power clone() {
        var p=new Power(); p.energy=energy; p.multiplier=multiplier; return p;
    }
}
