package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Treated;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A stack of things that rides a belt. */
final class BeltThing {
    static final BuilderCodec<BeltThing> CODEC = BuilderCodec.builder(BeltThing.class, BeltThing::new)
        .append(new KeyedCodec<>("Items", ItemStack.CODEC), (t, v) -> t.items = v, t -> t.items)
        .add()
        .append(new KeyedCodec<>("At", Codec.DOUBLE), (t, v) -> t.at = v, t -> t.at)
        .add()
        .append(new KeyedCodec<>("Aside", Codec.DOUBLE), (t, v) -> t.aside = v, t -> t.aside)
        .add()
        .append(new KeyedCodec<>("Done", Codec.INTEGER), (t, v) -> t.done = v, t -> t.done)
        .add()
        .append(new KeyedCodec<>("Treated", Treated.CODEC), (t, v) -> t.treated = v, t -> t.treated)
        .add()
        .build();

    ItemStack items = ItemStack.EMPTY;
    /** How far along the belt it is, in blocks: 0.5 in the middle of its first block. */
    double at;
    /** How far to the belt's right it is, in blocks, looking along it. */
    double aside;
    /** Which block of the belt it's on, if the machine over that one is done with it; else -1. */
    int done = -1;
    /** How far it's got with being treated where it lies: washed by air blown through water, say. */
    Treated treated = new Treated();

    /** For how many more ticks it waits where it is, for the machine over it to say it has something to do with it. */
    int waits;
    // An approaching mechanical arm owns a short, renewable hold. Neither ownership nor time survives unload.
    long gripper;
    long grippedUntil;
    /** Which block it was put on at, and through which side of that; null once nobody remembers. */
    int cameAt;
    @Nullable
    Direction cameThrough;
    /** Which of the belt's places to show things in is its own; -1 for none yet. */
    int slot = -1;

    BeltThing() {}

    BeltThing(@Nonnull ItemStack items, double at) {
        this.items = items;
        this.at = at;
    }

    /** Which block of the belt it's on. */
    int block() {
        return (int) Math.floor(at);
    }

    BeltThing copy() {
        BeltThing copy = new BeltThing(items, at);
        copy.aside = aside;
        copy.done = done;
        copy.waits = waits;
        copy.cameAt = cameAt;
        copy.cameThrough = cameThrough;
        copy.treated = new Treated(treated);
        return copy;
    }
}
