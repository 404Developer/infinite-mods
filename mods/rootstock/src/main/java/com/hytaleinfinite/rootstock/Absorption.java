package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** The grant and its timer belong to the player. Changing gear must not replenish a spent shield. */
public final class Absorption implements Component<EntityStore> {
    private static final int PERIOD=8*60*20;
    static ComponentType<EntityStore,Absorption> type;
    public static final BuilderCodec<Absorption> CODEC=BuilderCodec.builder(Absorption.class,Absorption::new)
        .append(new KeyedCodec<>("Remaining",Codec.INTEGER),(a,v)->a.remaining=Math.clamp(v,0,PERIOD),a->a.remaining).add()
        .append(new KeyedCodec<>("Shield",Codec.FLOAT),(a,v)->a.shield=Float.isFinite(v)?Math.clamp(v,0,100):0,a->a.shield).add()
        .build();
    private int remaining;
    private float shield;

    public void advance(int steps,int rank,boolean dead) {
        remaining=Math.max(0,remaining-steps);
        if(dead || remaining==0) shield=0;
        if(!dead && remaining==0 && rank>0) {
            remaining=PERIOD;
            shield=20*Math.min(rank,5);
        }
    }
    public float absorb(float damage) {
        if(remaining==0 || damage<=0 || !Float.isFinite(damage)) return damage;
        float used=Math.min(shield,damage);
        shield-=used;
        return damage-used;
    }
    @Override public Absorption clone() {
        var copy=new Absorption();
        copy.remaining=remaining;
        copy.shield=shield;
        return copy;
    }
}
